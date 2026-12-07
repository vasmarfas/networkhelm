package com.vasmarfas.networkhelm.ui.connect

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.vasmarfas.networkhelm.app.Access
import com.vasmarfas.networkhelm.app.SavedRouter
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.app.parseAddress
import com.vasmarfas.networkhelm.app.passwordKey
import com.vasmarfas.networkhelm.appVersion
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.nettools.publicHttp
import com.vasmarfas.networkhelm.routeros.RouterOsLogin
import com.vasmarfas.networkhelm.routeros.RouterOsVersion
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.session.watchSettings
import com.vasmarfas.networkhelm.transport.TrustPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

enum class VersionState { Checking, Current, Available, Unknown, Updating, Rebooting, NotUpdated, Unreachable, Denied, Untrusted, Unsupported, Through, Failed, Stopped }

data class RouterVersion(
    val state: VersionState,
    val installed: String? = null,
    val channel: String? = null,
    val architecture: String? = null,
    val latest: String? = null,
    // the status of the router or the error of the link, as they came
    val message: String? = null,
)

// the versions of the saved routers, each read in a session of its own, so the routers learn nothing of each other
@Stable
class RouterVersions(
    private val services: Services,
    private val scope: CoroutineScope,
    // a channel file of the vendor's site, none where the platform has no HTTP of its own: there the routers ask the site themselves
    val newest: (suspend (file: String) -> String?)? = vendorFile(),
) {
    private val found = mutableStateMapOf<Pair<String, String>, RouterVersion>()
    var running by mutableStateOf(false)
        private set
    private var job: Job? = null

    fun of(router: SavedRouter): RouterVersion? = found[router.address to router.user]

    fun check(routers: List<SavedRouter>) {
        val site = Site(newest)
        start(routers) { checkRouter(it, site) }
    }

    fun update(routers: List<SavedRouter>, firmware: Boolean) = start(routers) { updateRouter(it, firmware) }

    fun stop() {
        job?.cancel()
    }

    private fun start(routers: List<SavedRouter>, work: suspend (SavedRouter) -> Unit) {
        if (running) return
        running = true
        job = scope.launch {
            try {
                val slots = Semaphore(AT_ONCE)
                coroutineScope { for (router in routers) launch { slots.withPermit { work(router) } } }
            } finally {
                for (router in routers) if (of(router)?.state in BUSY) mark(router, VersionState.Stopped)
                running = false
            }
        }
    }

    private suspend fun checkRouter(router: SavedRouter, site: Site) {
        mark(router, VersionState.Checking)
        attempt(router, CHECK_LIMIT) { session ->
            val read = read(session).copy(message = null)
            found[router.address to router.user] = read
            val offered = newestFile(read.installed, read.channel)?.let { site.newest(it) }
            val answer = if (offered == null) asked(session) else null
            val latest = if (offered != null) latestOf(offered, read.latest) else answer?.get("latest-version")?.ifEmpty { null } ?: read.latest
            val verdict = verdict(read.installed, latest)
            read.copy(state = verdict, latest = latest, message = answer?.get("status")?.takeIf { verdict == VersionState.Unknown })
        }
    }

    private suspend fun updateRouter(router: SavedRouter, firmware: Boolean) {
        val key = router.address to router.user
        mark(router, VersionState.Updating)
        var goal: String? = null
        val installed = attempt(router, INSTALL_LIMIT) { session ->
            val before = read(session)
            // the router installs what its own check finds, so that check names the version, not the site
            val answer = asked(session)
            val latest = answer?.get("latest-version")?.ifEmpty { null } ?: before.latest
            val ready = before.copy(state = VersionState.Updating, latest = latest, message = answer?.get("status") ?: before.message)
            val verdict = verdict(before.installed, latest)
            if (verdict != VersionState.Available) return@attempt ready.copy(state = verdict, message = ready.message.takeIf { verdict == VersionState.Unknown })
            goal = latest
            found[key] = ready
            install(router, session, ready)
        }
        val target = goal ?: return
        val done = if (installed.state == VersionState.Rebooting || installed.state == VersionState.Unreachable) {
            settle(router) { session ->
                val now = read(session).copy(latest = target)
                if (verdict(now.installed, target) == VersionState.Current) now.copy(state = VersionState.Current, message = null) else now.copy(state = VersionState.NotUpdated)
            }
        } else {
            installed
        }
        if (firmware && done.state == VersionState.Current) firmware(router, done)
    }

    // the router downloads the packages and reboots, which ends the session. The demo reboots nothing and has the new version at once
    private suspend fun install(router: SavedRouter, session: DeviceSession, ready: RouterVersion): RouterVersion {
        val failed = try {
            session.run(UPDATE, "install", emptyMap()).firstOrNull { row ->
                val status = row["status"]
                if (status != null) found[router.address to router.user] = ready.copy(message = status)
                status?.startsWith("ERROR", ignoreCase = true) == true
            }
        } catch (e: DeviceException) {
            if (e.category != ErrorCategory.ConnectionLost) throw e
            return ready.copy(state = VersionState.Rebooting, message = null)
        }
        if (failed != null) return ready.copy(state = VersionState.Failed, message = failed["status"])
        val after = try {
            read(session).copy(latest = ready.latest)
        } catch (e: DeviceException) {
            if (e.category != ErrorCategory.ConnectionLost) throw e
            return ready.copy(state = VersionState.Rebooting, message = null)
        }
        return when {
            verdict(after.installed, ready.latest) == VersionState.Current -> after.copy(state = VersionState.Current, message = null)
            after.message?.startsWith("ERROR", ignoreCase = true) == true -> after.copy(state = VersionState.Failed)
            else -> after.copy(state = VersionState.Rebooting)
        }
    }

    // RouterBOOT of the new RouterOS goes in with one more reboot. A router without RouterBOARD, or with the new one already, stays as it is
    private suspend fun firmware(router: SavedRouter, updated: RouterVersion) {
        var rebooted = false
        attempt(router, CHECK_LIMIT) { session ->
            val board = board(session)
            if (board?.get("routerboard") !in ValueType.Flag.on || board?.get("current-firmware") == board?.get("upgrade-firmware")) return@attempt updated
            found[router.address to router.user] = updated.copy(state = VersionState.Updating, message = "RouterBOOT ${board?.get("upgrade-firmware")}")
            session.run(ROUTERBOARD, "upgrade", emptyMap()).collect()
            try {
                session.run(SYSTEM, "reboot", emptyMap()).collect()
            } catch (e: DeviceException) {
                if (e.category != ErrorCategory.ConnectionLost) throw e
            }
            rebooted = true
            updated.copy(state = VersionState.Rebooting)
        }
        if (rebooted) {
            settle(router) { session ->
                val board = board(session)
                val current = board?.get("current-firmware")
                if (current == board?.get("upgrade-firmware")) updated else updated.copy(state = VersionState.NotUpdated, message = "current-firmware: $current")
            }
        }
    }

    private suspend fun board(session: DeviceSession): Item? = try {
        session.watchSettings(ROUTERBOARD).firstOrNull()
    } catch (e: DeviceException) {
        // a router on x86 may have no such menu
        if (e.category != ErrorCategory.MissingItem) throw e
        null
    }

    // after a reboot the router is opened again every round, until it reads what was installed or the rounds run out
    private suspend fun settle(router: SavedRouter, read: suspend (DeviceSession) -> RouterVersion): RouterVersion {
        var last = of(router) ?: RouterVersion(VersionState.Rebooting)
        repeat(ROUNDS) {
            found[router.address to router.user] = last.copy(state = VersionState.Rebooting)
            delay(ROUND)
            last = attempt(router, CHECK_LIMIT, read)
            if (last.state == VersionState.Current) return last
        }
        return last
    }

    // what the router says of its versions before anything is asked of the vendor
    private suspend fun read(session: DeviceSession): RouterVersion {
        val state = session.watchSettings(UPDATE).firstOrNull()
        return RouterVersion(
            VersionState.Checking,
            state?.get("installed-version") ?: session.device.version,
            state?.get("channel"),
            session.device.architecture,
            state?.get("latest-version")?.ifEmpty { null },
            state?.get("status")?.ifEmpty { null },
        )
    }

    // the router asks the vendor itself: the command streams its status until the answer, which the settings hold after it
    private suspend fun asked(session: DeviceSession): Item? = withTimeoutOrNull(ASK_LIMIT) {
        session.run(UPDATE, "check-for-updates", emptyMap()).firstOrNull { answered(it["status"]) } ?: settled(session)
    }

    private suspend fun settled(session: DeviceSession): Item? {
        while (true) {
            val state = session.watchSettings(UPDATE).firstOrNull()
            if (state == null || answered(state["status"])) return state
            delay(1.seconds)
        }
    }

    // one session to the router, closed at the end: the row takes what the work ends with, and a failure keeps the versions the row knew
    private suspend fun attempt(router: SavedRouter, limit: Duration, work: suspend (DeviceSession) -> RouterVersion): RouterVersion {
        var asked = false
        // a certificate not accepted yet is refused: a question for every router of a long list would stop the run
        val trust = TrustPolicy(services.trust) {
            asked = true
            false
        }
        val outcome = try {
            // shortcut: a router behind a jump host is not opened (the jump lives in ConnectState), move the jump out of there to check such routers
            if (router.via.isNotEmpty()) {
                marked(router, VersionState.Through, null)
            } else {
                withTimeoutOrNull(limit) {
                    val session = open(router, trust)
                    try {
                        work(session)
                    } finally {
                        session.close()
                    }
                } ?: marked(router, VersionState.Unreachable, null)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: DeviceException) {
            val state = when (e.category) {
                ErrorCategory.PermissionDenied -> if (asked) VersionState.Untrusted else VersionState.Denied
                ErrorCategory.Unsupported -> VersionState.Unsupported
                ErrorCategory.ConnectionLost -> VersionState.Unreachable
                else -> VersionState.Failed
            }
            marked(router, state, e.message)
        } catch (e: Exception) {
            marked(router, VersionState.Unreachable, e.message ?: e::class.simpleName)
        }
        found[router.address to router.user] = outcome
        return outcome
    }

    // the way the connection screen opens a saved router, without the questions it asks a person
    private suspend fun open(router: SavedRouter, trust: TrustPolicy): DeviceSession {
        val access = router.protocol
        val routerOs = access.routerOs
        // shortcut: MAC-Telnet goes out of the first interface and is left out on iOS, where the MAC is typed, keep both with the saved router to lift that
        val macTelnet = services.connectMacTelnet.takeIf { !services.typedMac }
        val tcp8291 = services.connectTcp8291
        // a page in a browser sends HTTP requests only
        if (services.standalone && routerOs?.rest != true) throw DeviceException(ErrorCategory.Unsupported, access.name)
        val password = services.secrets.get(passwordKey(router.address, router.user)).orEmpty()
        val target = parseAddress(router.address)
        val host = target?.host ?: router.address
        val port = target?.port ?: access.defaultPort
        val background = scope + Dispatchers.Default
        return when {
            access == Access.MacTelnet && macTelnet != null -> macTelnet(router.address, router.user, password, null, router.encoding, router.radius, background)
            access == Access.Tcp8291 && tcp8291 != null -> tcp8291(host, port, router.user, password, router.encoding, router.radius, background)
            routerOs != null -> services.connect(RouterOsLogin(host, router.user, password, routerOs, port, router.encoding), trust, background)
            else -> throw DeviceException(ErrorCategory.Unsupported, access.name)
        }
    }

    private fun mark(router: SavedRouter, state: VersionState) {
        found[router.address to router.user] = marked(router, state, null)
    }

    private fun marked(router: SavedRouter, state: VersionState, message: String?) =
        (of(router) ?: RouterVersion(state)).copy(state = state, message = message)
}

// a channel file is asked once a run, however many routers follow the channel
private class Site(private val fetch: (suspend (String) -> String?)?) {
    private val lock = Mutex()
    private val answers = HashMap<String, String?>()

    suspend fun newest(file: String): String? = lock.withLock {
        if (file !in answers) answers[file] = fetch?.invoke(file)?.let(::newestVersion)
        answers[file]
    }
}

// the file of the vendor's site that names the newest version of a channel for the major version the router runs
internal fun newestFile(installed: String?, channel: String?): String? {
    if (channel == null || !CHANNEL.matches(channel)) return null
    return when (installed?.let(RouterOsVersion::parse)?.major) {
        7 -> "NEWESTa7.$channel"
        6 -> "NEWEST6.$channel"
        else -> null
    }
}

// a channel file holds the version and the time it came out, 7.25.2 1764000000
internal fun newestVersion(text: String): String? = text.trim().substringBefore(' ').takeIf { RouterOsVersion.parse(it) != null }

// the router's own word wins where it names a version above the site's
internal fun latestOf(site: String, router: String?): String = router?.takeIf { RouterOsVersion.newer(site, it) != null } ?: site

internal fun verdict(installed: String?, latest: String?): VersionState = when {
    installed == null || latest == null || RouterOsVersion.parse(installed) == null || RouterOsVersion.parse(latest) == null -> VersionState.Unknown
    RouterOsVersion.newer(installed, latest) != null -> VersionState.Available
    else -> VersionState.Current
}

// the status of a check that has ended, with an answer or an error
private fun answered(status: String?) =
    status != null && (status.contains("up to date", ignoreCase = true) || status.contains("new version", ignoreCase = true) || status.startsWith("ERROR", ignoreCase = true))

private fun vendorFile(): (suspend (String) -> String?)? {
    val http = publicHttp("NetworkHelm/$appVersion") ?: return null
    return { file ->
        try {
            http.get(VENDOR + file, timeoutMillis = 6_000, limit = 1024).takeIf { it.status == 200 }?.body?.decodeToString()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }
}

private const val VENDOR = "https://upgrade.mikrotik.com/routeros/"
private val CHANNEL = Regex("[a-z-]{1,20}")
private val UPDATE = MenuPath.parse("system/package/update")
private val ROUTERBOARD = MenuPath.parse("system/routerboard")
private val SYSTEM = MenuPath.parse("system")
private const val AT_ONCE = 4
private val CHECK_LIMIT = 45.seconds
private val ASK_LIMIT = 30.seconds
private val INSTALL_LIMIT = 15.minutes

// a router downloads the packages and comes back in a few minutes, a slow one in ten
private val ROUND = 15.seconds
private const val ROUNDS = 40
private val BUSY = setOf(VersionState.Checking, VersionState.Updating, VersionState.Rebooting)
