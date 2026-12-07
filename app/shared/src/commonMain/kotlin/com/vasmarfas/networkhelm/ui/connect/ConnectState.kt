package com.vasmarfas.networkhelm.ui.connect

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.text.intl.Locale
import com.vasmarfas.networkhelm.app.Access
import com.vasmarfas.networkhelm.app.BOOK_FORMAT
import com.vasmarfas.networkhelm.app.DeviceKind
import com.vasmarfas.networkhelm.app.Book
import com.vasmarfas.networkhelm.app.BookFormatException
import com.vasmarfas.networkhelm.app.SavedRouter
import com.vasmarfas.networkhelm.app.SavedRouters
import com.vasmarfas.networkhelm.app.SealedBook
import com.vasmarfas.networkhelm.app.Secrets
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.app.SshConfig
import com.vasmarfas.networkhelm.app.folderOf
import com.vasmarfas.networkhelm.app.formatAddress
import com.vasmarfas.networkhelm.app.isMacAddress
import com.vasmarfas.networkhelm.app.parseAddress
import com.vasmarfas.networkhelm.app.parseCsv
import com.vasmarfas.networkhelm.app.passwordKey
import com.vasmarfas.networkhelm.app.savedRouterOf
import com.vasmarfas.networkhelm.app.seal
import com.vasmarfas.networkhelm.app.snmpPrivacyKey
import com.vasmarfas.networkhelm.app.sshImport
import com.vasmarfas.networkhelm.app.sshKeyKey
import com.vasmarfas.networkhelm.app.sshPassphraseKey
import com.vasmarfas.networkhelm.app.unseal
import com.vasmarfas.networkhelm.demo.demoHosts
import com.vasmarfas.networkhelm.miknative.RomonTarget
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.offline.openConfig
import com.vasmarfas.networkhelm.openwrt.OpenWrtLogin
import com.vasmarfas.networkhelm.routeros.LoginTimeoutException
import com.vasmarfas.networkhelm.routeros.RouterOsLogin
import com.vasmarfas.networkhelm.routeros.RouterOsVersion
import com.vasmarfas.networkhelm.routeros.api.ApiEncoding
import com.vasmarfas.networkhelm.routeros.api.ApiTrapException
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.session.Login
import com.vasmarfas.networkhelm.session.Stage
import com.vasmarfas.networkhelm.session.Stages
import com.vasmarfas.networkhelm.session.keep
import com.vasmarfas.networkhelm.session.keeneticCloud
import com.vasmarfas.networkhelm.session.recognize
import com.vasmarfas.networkhelm.snmp.AuthProtocol
import com.vasmarfas.networkhelm.snmp.PrivProtocol
import com.vasmarfas.networkhelm.snmp.SnmpUser
import com.vasmarfas.networkhelm.ssh.Hop
import com.vasmarfas.networkhelm.ssh.Jump
import com.vasmarfas.networkhelm.ssh.JumpedSession
import com.vasmarfas.networkhelm.ssh.SshAuth
import com.vasmarfas.networkhelm.ssh.sshKeyEncrypted
import com.vasmarfas.networkhelm.transport.BrowserBlockedException
import com.vasmarfas.networkhelm.transport.TrustPolicy
import com.vasmarfas.networkhelm.transport.TrustRequest
import com.vasmarfas.networkhelm.transport.openTcp
import com.vasmarfas.networkhelm.ui.chart.byteCount
import com.vasmarfas.networkhelm.ui.files.FileExchange
import com.vasmarfas.networkhelm.ui.files.LocalFile
import com.vasmarfas.networkhelm.winbox.WinBoxBookException
import com.vasmarfas.networkhelm.winbox.WinBoxSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64
import kotlin.time.TimeSource
import org.jetbrains.compose.resources.getString
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.connect_file_too_big

sealed interface Problem {
    data object Address : Problem

    data object Port : Problem

    data object Rejected : Problem

    class Login(val message: String) : Problem

    class Refused(val host: String, val port: Int) : Problem

    class Timeout(val host: String) : Problem

    class UnknownHost(val host: String) : Problem

    class Unreachable(val host: String) : Problem

    data object LocalNetwork : Problem

    // no common TLS: API-SSL without a certificate offers only anonymous TLS, which Android lacks
    class Handshake(val host: String) : Problem

    class Unsupported(val message: String) : Problem

    // a page in a browser got no answer it may read: the device is out of reach, or the browser refused it
    class Browser(val host: String, val routerOs: Boolean) : Problem

    data object MacTelnetUnsupported : Problem

    data object MacTelnetNoInterface : Problem
    data object OwnMac : Problem

    data object Tcp8291Unsupported : Problem

    data object NoRest : Problem

    class Other(val host: String, val message: String) : Problem

    class SavedList(val message: String) : Problem

    class Secrets(val message: String) : Problem

    data object BookPassword : Problem

    data object BookInvalid : Problem

    class BookFile(val message: String) : Problem

    data object WinBoxFile : Problem

    class ThroughMissing(val address: String) : Problem

    data object ThroughCircle : Problem

    data object RomonFindSix : Problem

    class NotConfig(val file: String) : Problem

    class Unreadable(val file: String, val message: String) : Problem

    // an SNMP agent answers a wrong community with silence, the same as no agent at all
    class NoSnmp(val host: String, val v3: Boolean) : Problem

    data object SnmpThrough : Problem

    class NoUpnp(val host: String) : Problem

    data object UpnpThrough : Problem
}

sealed interface Sealing {
    data object Export : Sealing

    class Open(val book: SealedBook) : Sealing
}

class TrustQuestion(val request: TrustRequest, private val answer: CompletableDeferred<Boolean>) {
    fun answer(trusted: Boolean) = answer.complete(trusted)
}

@Stable
class Renewal {
    var failure by mutableStateOf<String?>(null)
        internal set
    var busy by mutableStateOf(false)
        internal set
    internal var answer = CompletableDeferred<String?>()

    fun change(password: String) {
        answer.complete(password)
    }

    fun skip() {
        answer.complete(null)
    }
}

@Stable
class TrustQuestions {
    private val lock = Mutex()
    var question by mutableStateOf<TrustQuestion?>(null)
        private set

    suspend fun ask(request: TrustRequest): Boolean = lock.withLock {
        val answer = CompletableDeferred<Boolean>()
        question = TrustQuestion(request, answer)
        try {
            answer.await()
        } finally {
            question = null
        }
    }
}

@Stable
class ConnectState(
    private val services: Services,
    private val saved: SavedRouters,
    private val scope: CoroutineScope,
    private val questions: TrustQuestions,
) {
    val secretProtection get() = services.secrets.protection

    val address = TextFieldState()
    val port = TextFieldState()
    val user = TextFieldState("admin")
    val password = TextFieldState()
    val group = TextFieldState()
    val comment = TextFieldState()
    var kind by mutableStateOf(DeviceKind.RouterOs)
        private set
    var protocol by mutableStateOf(
        when {
            services.standalone -> Access.RestSsl
            services.connectTcp8291 != null -> Access.Tcp8291
            else -> Access.ApiSsl
        },
    )
    var detected by mutableStateOf<DeviceKind?>(null)
        private set
    private var kindPicked = false
    private var protocolPicked = false
    private var proposed = false
    var encoding by mutableStateOf(ApiEncoding.Utf8)
    var remember by mutableStateOf(false)
    var connecting by mutableStateOf<String?>(null)
        private set

    // how far the login is, under the address being connected to: the stages done with their milliseconds, then the one going on
    var stage by mutableStateOf<Stage?>(null)
        private set
    var stagesDone by mutableStateOf<List<Pair<Stage, Long>>>(emptyList())
        private set
    private var stageStarted = TimeSource.Monotonic.markNow()

    private fun enter(next: Stage?) {
        if (next == stage) return
        stage?.let { stagesDone = stagesDone + (it to stageStarted.elapsedNow().inWholeMilliseconds) }
        stage = next
        stageStarted = TimeSource.Monotonic.markNow()
    }
    var renewing by mutableStateOf<Renewal?>(null)
        private set
    var problem by mutableStateOf<Problem?>(null)
    var imported by mutableStateOf<Pair<Int, Int>?>(null)
        private set
    var shut by mutableStateOf(if (services.standalone) BROWSER_SHUT else emptySet())
        private set
    val standalone: Boolean get() = services.standalone
    var sealing by mutableStateOf<Sealing?>(null)
    var winBox by mutableStateOf<WinBoxBook?>(null)
    var key by mutableStateOf<Pair<String, ByteArray>?>(null)
    val passphrase = TextFieldState()
    val keyEncrypted: Boolean get() = key?.second?.let(::sshKeyEncrypted) == true
    var agent by mutableStateOf(false)
    var radius by mutableStateOf(false)
    var via by mutableStateOf("")
    // via is the RoMON agent, and the address is the RoMON id of the router behind it
    var romon by mutableStateOf(false)
        private set
    val romonAvailable: Boolean get() = services.connectRomon != null
    // the routers the agent found over RoMON by their RoMON id, null before a search
    var romonFound by mutableStateOf<List<Item>?>(null)
        private set
    var romonFinding by mutableStateOf(false)
        private set
    val sshAddress = TextFieldState()
    val agentAvailable: Boolean get() = services.sshAgent
    var snmpAuth by mutableStateOf(AuthProtocol.Sha1)
    var snmpPriv by mutableStateOf(PrivProtocol.Aes)
    val privacy = TextFieldState()
    val snmpPrivacy: String? get() = privacy.text.toString().takeIf { protocol == Access.Snmp3 && password.text.isNotEmpty() && it.isNotEmpty() }
    val networkInterfaces: List<String> = orderedLinks(services.networkInterfaces?.invoke().orEmpty())
    var selectedInterface by mutableStateOf(networkInterfaces.firstOrNull().orEmpty())
    val typedMac: Boolean get() = services.typedMac
    val ownMac = TextFieldState()
    private val chosenPort: Int? get() = port.text.toString().toIntOrNull()?.takeIf { it in 1..65535 }
    val portInvalid: Boolean get() = port.text.isNotEmpty() && chosenPort == null
    val portHint: Int get() = parseAddress(address.text.toString())?.port ?: protocol.defaultPort

    fun fullAddress(): String {
        val typed = address.text.toString().trim()
        val target = parseAddress(typed)
        val chosen = chosenPort
        return if (target == null || chosen == null || protocol == Access.MacTelnet) typed else formatAddress(target.host, chosen)
    }

    init {
        if (services.typedMac) scope.launch { services.storage.read(OWN_MAC)?.let(ownMac::setTextAndPlaceCursorAtEnd) }
        if (networkInterfaces.size > 1) scope.launch { services.storage.read(LINK)?.let { kept -> keptLink(networkInterfaces, kept)?.let { selectedInterface = it } } }
    }

    // the scope of the form lives as long as the app, so what follows the fields runs in the effect of the screen and ends with it
    suspend fun follow() {
        coroutineScope {
            launch {
                snapshotFlow { address.text.toString() }.collect { text ->
                    val isMac = isMacAddress(text.trim())
                    if (isMac && services.connectMacTelnet != null && !romon) {
                        kind = DeviceKind.RouterOs
                        protocol = Access.MacTelnet
                    } else if (protocol == Access.MacTelnet && !isMac) {
                        protocol = firstOpen(DeviceKind.RouterOs)
                    }
                }
            }
            snapshotFlow { protocol }.collect { chosen ->
                if (chosen == Access.Snmp) {
                    if (password.text.isEmpty()) {
                        password.setTextAndPlaceCursorAtEnd(DEFAULT_COMMUNITY)
                        proposed = true
                    }
                } else if (proposed) {
                    // the community that was put in is not a password for the other protocols
                    if (password.text.toString() == DEFAULT_COMMUNITY) password.setTextAndPlaceCursorAtEnd("")
                    proposed = false
                }
            }
        }
    }

    private var attempt: Job? = null
    private var declined = false

    // the address and the user whose secrets the form has seen in the store: a secret of another router may be one
    // the store failed to give, so an unticked box takes none of them out
    private var recalled: Pair<String, String>? = null

    fun fill(router: SavedRouter): Job {
        address.setTextAndPlaceCursorAtEnd(router.address)
        port.setTextAndPlaceCursorAtEnd("")
        user.setTextAndPlaceCursorAtEnd(router.user)
        password.setTextAndPlaceCursorAtEnd("")
        key = null
        passphrase.setTextAndPlaceCursorAtEnd("")
        agent = router.agent
        radius = router.radius
        via = router.via
        romon = router.romon
        romonFound = null
        sshAddress.setTextAndPlaceCursorAtEnd(router.ssh)
        snmpAuth = router.snmpAuth
        snmpPriv = router.snmpPriv
        privacy.setTextAndPlaceCursorAtEnd("")
        group.setTextAndPlaceCursorAtEnd(router.group)
        comment.setTextAndPlaceCursorAtEnd(router.comment)
        kind = router.protocol.kind
        protocol = router.protocol
        kindPicked = true
        protocolPicked = true
        encoding = router.encoding
        remember = false
        recalled = null
        problem = null
        return scope.launch {
            secretly { secrets ->
                val stored = secrets.get(passwordKey(router.address, router.user))
                val storedKey = secrets.get(sshKeyKey(router.address, router.user))
                val storedPassphrase = secrets.get(sshPassphraseKey(router.address, router.user))
                val storedPrivacy = secrets.get(snmpPrivacyKey(router.address, router.user))
                if (address.text.toString() == router.address && user.text.toString() == router.user) {
                    if (stored != null) password.setTextAndPlaceCursorAtEnd(stored)
                    key = storedKey?.let(::sshKeyOf)
                    if (storedPassphrase != null) passphrase.setTextAndPlaceCursorAtEnd(storedPassphrase)
                    if (storedPrivacy != null) privacy.setTextAndPlaceCursorAtEnd(storedPrivacy)
                    remember = stored != null || storedKey != null
                    recalled = router.address to router.user
                }
            }
        }
    }

    fun fillAddress(text: String) {
        address.setTextAndPlaceCursorAtEnd(text)
        port.setTextAndPlaceCursorAtEnd("")
        if (isMacAddress(text.trim())) {
            kind = DeviceKind.RouterOs
            protocol = Access.MacTelnet
        }
        leaveRomon()
        problem = null
    }

    // RoMON reaches the router over port 8291 of the agent, with the RoMON id of the router in the address
    fun pickVia(address: String, romon: Boolean) {
        via = address
        this.romon = romon && address.isNotEmpty()
        romonFound = null
        if (this.romon) {
            kindPicked = true
            protocolPicked = true
            kind = DeviceKind.RouterOs
            protocol = Access.Tcp8291
            port.setTextAndPlaceCursorAtEnd("")
        }
    }

    private fun leaveRomon() {
        if (romon && protocol != Access.Tcp8291) pickVia("", false)
    }

    fun pick(kind: DeviceKind) {
        kindPicked = true
        this.kind = kind
        if (protocol !in kind.protocols) {
            protocolPicked = false
            protocol = firstOpen(kind)
            port.setTextAndPlaceCursorAtEnd("")
        }
        leaveRomon()
    }

    fun pick(protocol: Access) {
        kindPicked = true
        protocolPicked = true
        kind = protocol.kind
        if (protocol != this.protocol) port.setTextAndPlaceCursorAtEnd("")
        this.protocol = protocol
        leaveRomon()
    }

    // MAC-Telnet is not probed and takes a MAC address, so it is never the answer for an address that gave none
    private fun offered(access: Access) = access != Access.MacTelnet && (access != Access.Tcp8291 || services.connectTcp8291 != null)

    private fun firstOpen(kind: DeviceKind) =
        kind.protocols.firstOrNull { offered(it) && it.defaultPort !in shut } ?: kind.protocols.firstOrNull(::offered) ?: kind.protocols.first()

    suspend fun probe() {
        if (services.standalone) return
        try {
            snapshotFlow { address.text.toString() to port.text.toString() }.collectLatest { (text, own) ->
                shut = emptySet()
                detected = null
                if (text.isBlank()) {
                    kindPicked = false
                    protocolPicked = false
                }
                if (isMacAddress(text.trim())) return@collectLatest
                val target = parseAddress(text)?.takeIf { it.port == null && own.isEmpty() } ?: return@collectLatest
                // the ports of the cloud are not the router's, and the name already tells it
                if (keeneticCloud(target.host)) {
                    detected = DeviceKind.Keenetic
                    if (!kindPicked) kind = DeviceKind.Keenetic
                    if (!protocolPicked) protocol = Access.KeeneticSsl
                    return@collectLatest
                }
                delay(700)
                val ports = Access.entries.filter { it != Access.Snmp && it != Access.Snmp3 && it != Access.Upnp && it != Access.MacTelnet }.map { it.defaultPort }.distinct()
                val answered = coroutineScope { ports.map { port -> async { port to answers(target.host, port) } }.awaitAll() }
                shut = answered.filter { it.second == false }.map { it.first }.toSet()
                val found = recognize(target.host, answered.filter { it.second == true }.map { it.first }.toSet(), PROBE_TIMEOUT)?.let { DeviceKind.of(it) }
                detected = found
                if (found != null && !kindPicked) kind = found
                if (!protocolPicked) protocol = firstOpen(kind)
            }
        } finally {
            shut = emptySet()
        }
    }

    private suspend fun answers(host: String, port: Int): Boolean? = try {
        openTcp(host, port, PROBE_TIMEOUT).close()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: DeviceException) {
        if (e.category == ErrorCategory.Unsupported) null else false
    } catch (e: Exception) {
        false
    }

    fun connect(onConnected: (DeviceSession, String, RouterOsLogin?) -> Unit) {
        if (portInvalid) {
            problem = Problem.Port
            return
        }
        val typed = fullAddress()
        val isMac = isMacAddress(typed)
        val target = parseAddress(typed)
        if (target == null && !isMac) {
            problem = Problem.Address
            return
        }
        val access = protocol
        if ((access == Access.MacTelnet || romon) && !isMac) {
            problem = Problem.Address
            return
        }
        if (access == Access.MacTelnet && services.connectMacTelnet == null) {
            problem = Problem.MacTelnetUnsupported
            return
        }
        if (access == Access.MacTelnet && services.typedMac && !isMacAddress(ownMac.text.toString().trim())) {
            problem = Problem.OwnMac
            return
        }
        if (access == Access.MacTelnet && services.networkInterfaces?.invoke()?.isEmpty() == true) {
            problem = Problem.MacTelnetNoInterface
            return
        }
        if (access == Access.Tcp8291 && (if (romon) services.connectRomon else services.connectTcp8291) == null) {
            problem = Problem.Tcp8291Unsupported
            return
        }
        // a demo host lives in the page itself, SSH of the demo Linux host as well
        if (services.standalone && access.defaultPort in BROWSER_SHUT && target?.host?.lowercase() !in demoHosts.values) {
            problem = Problem.Unsupported("a page in a browser can send HTTP requests only")
            return
        }
        // RoMON goes to port 8291 of the agent, through the via of the agent
        val romonAgent = if (romon) saved.routers.value.firstOrNull { it.address == via } else null
        if (romon && romonAgent == null) {
            problem = Problem.ThroughMissing(via)
            return
        }
        val reached = romonAgent?.let { parseAddress(it.address) }
        val host = reached?.host ?: target?.host ?: typed
        val port = (if (romonAgent == null) target?.port else reached?.port?.takeIf { romonAgent.protocol == Access.Tcp8291 }) ?: access.defaultPort
        val name = user.text.toString()
        val secret = password.text.toString()
        val chosen = key
        val phrase = passphrase.text.toString().takeIf { keyEncrypted }
        val byAgent = agent && services.sshAgent
        val asRadius = radius
        val through = romonAgent?.via ?: via
        val hidden = snmpPrivacy
        val snmp = SnmpUser(name, snmpAuth.takeIf { secret.isNotEmpty() }, secret, snmpPriv.takeIf { hidden != null }, hidden.orEmpty())
        problem = null
        declined = false
        // the attempt before ends here, so that its completion leaves the state of this one alone
        attempt?.cancel()
        attempt = null
        connecting = typed
        stagesDone = emptyList()
        stage = null
        enter(Stage.Connecting)
        val job = scope.launch(Stages(::enter)) {
            var jump: Jump? = null
            try {
                if ((access == Access.Snmp || access == Access.Snmp3) && through.isNotEmpty()) throw ThroughFailure(Problem.SnmpThrough)
                if (access == Access.Upnp && port == Access.Upnp.defaultPort && through.isNotEmpty()) throw ThroughFailure(Problem.UpnpThrough)
                val trust = TrustPolicy(services.trust, ::ask)
                var agentPassword = ""
                if (romonAgent != null) secretly { secrets -> agentPassword = secrets.get(passwordKey(romonAgent.address, romonAgent.user)).orEmpty() }
                jump = if (through.isEmpty()) null else Jump.open(hops(through), trust, scope + Dispatchers.Default)
                val reach = jump?.let { trust.through(it.leads) } ?: trust
                val toHost = if (jump == null) host else Jump.LOOPBACK
                val toPort = jump?.tunnel(host, port) ?: port
                val sshBeside = access.routerOs != null || access == Access.OpenWrtUbus || access == Access.OpenWrtUbusSsl
                val sshPort = if (jump == null || !sshBeside) 22 else jump.tunnel(host, 22)
                val routerOs = access.routerOs
                val webPort = if (jump == null || routerOs == null) null else jump.tunnel(host, 80)
                val nativePort = if (jump == null || routerOs == null) null else jump.tunnel(host, 8291)
                val openWrt = access.openWrt
                fun loginWith(password: String) = routerOs?.let { RouterOsLogin(toHost, name, password, it, toPort, encoding, chosen?.second, byAgent, sshPort, phrase, webPort, nativePort) }
                suspend fun openWith(password: String): DeviceSession {
                    val login = loginWith(password)
                    return when {
                        access == Access.MacTelnet -> {
                            val connector = services.connectMacTelnet
                                ?: throw DeviceException(ErrorCategory.Unsupported, "MAC-Telnet")
                            connector(typed, name, password, if (services.typedMac) ownMac.text.toString().trim() else selectedInterface.ifEmpty { null }, encoding, asRadius, scope + Dispatchers.Default)
                        }
                        romonAgent != null -> {
                            val connector = services.connectRomon
                                ?: throw DeviceException(ErrorCategory.Unsupported, "RoMON")
                            connector(toHost, toPort, romonAgent.user, agentPassword, RomonTarget(romonId(typed), name, password), encoding, scope + Dispatchers.Default)
                        }
                        access == Access.Tcp8291 -> {
                            val connector = services.connectTcp8291
                                ?: throw DeviceException(ErrorCategory.Unsupported, "TCP 8291")
                            connector(toHost, toPort, name, password, encoding, asRadius, scope + Dispatchers.Default)
                        }
                        login != null -> services.connect(login, reach, scope + Dispatchers.Default)
                        openWrt != null -> services.connectOpenWrt(OpenWrtLogin(toHost, name, password, openWrt, toPort, chosen?.second, byAgent, sshPort, phrase), reach)
                        else -> services.connectLogin(other(access, toHost, toPort, name, password, chosen?.second, byAgent, phrase, snmp), reach)
                    }
                }
                val first = openWith(secret)
                if (access == Access.MacTelnet && services.typedMac) services.storage.keep(OWN_MAC, ownMac.text.toString().trim())
                if (access == Access.MacTelnet && !services.typedMac && selectedInterface.isNotEmpty()) services.storage.keep(LINK, selectedInterface)
                val renewed = try {
                    val new = if (first.passwordExpired) renew(first, secret) else null
                    remembered(typed, name, new ?: secret, chosen, phrase, hidden)
                    // the form has the password the router now takes, also when the login with it does not get through
                    new?.also(password::setTextAndPlaceCursorAtEnd)
                } catch (e: Throwable) {
                    first.close()
                    throw e
                }
                // a session logs in again with the password it was opened with: for its console over the WinBox port and MAC-Telnet,
                // for SSH beside the API and after a break of the link, so one opened with the old password gives way to a new one
                val session = if (renewed == null) first else {
                    first.close()
                    openWith(renewed)
                }
                onConnected(jump?.let { JumpedSession(session, it) } ?: session, typed, loginWith(renewed ?: secret).takeIf { jump == null })
            } catch (e: CancellationException) {
                jump?.close()
                throw e
            } catch (e: ThroughFailure) {
                problem = e.problem
            } catch (e: Exception) {
                jump?.close()
                if (isActive) problem = problemOf(e, access, host, port)
            }
        }
        attempt = job
        job.invokeOnCompletion {
            if (attempt === job) {
                connecting = null
                stage = null
                stagesDone = emptyList()
            }
        }
    }

    private suspend fun renew(session: DeviceSession, old: String): String? {
        val renewal = Renewal().also { renewing = it }
        try {
            while (true) {
                renewal.busy = false
                val new = renewal.answer.await() ?: return null
                renewal.busy = true
                renewal.failure = null
                renewal.answer = CompletableDeferred()
                try {
                    session.changePassword(old, new)
                    return new
                } catch (e: DeviceException) {
                    if (e.category == ErrorCategory.ConnectionLost) throw e
                    renewal.failure = e.message
                }
            }
        } finally {
            renewing = null
        }
    }

    // the job ends only when its socket call does, so the window does not wait for it
    fun stop() {
        attempt?.cancel()
        attempt = null
        connecting = null
        stage = null
        stagesDone = emptyList()
    }

    private suspend fun hops(via: String): List<Hop> {
        val chain = mutableListOf<SavedRouter>()
        var next = via
        while (next.isNotEmpty()) {
            val entry = saved.routers.value.firstOrNull { it.address == next } ?: throw ThroughFailure(Problem.ThroughMissing(next))
            if (entry in chain) throw ThroughFailure(Problem.ThroughCircle)
            chain += entry
            next = entry.via
        }
        return chain.asReversed().map { entry -> hop(entry) }
    }

    private suspend fun hop(entry: SavedRouter): Hop {
        val target = parseAddress(entry.address) ?: throw ThroughFailure(Problem.ThroughMissing(entry.address))
        val sshAlone = entry.protocol == Access.Ssh || entry.protocol == Access.OpenWrtSsh
        var password = ""
        var key: ByteArray? = null
        var phrase: String? = null
        secretly { secrets ->
            password = secrets.get(passwordKey(entry.address, entry.user)).orEmpty()
            key = secrets.get(sshKeyKey(entry.address, entry.user))?.let(::sshKeyOf)?.second
            phrase = secrets.get(sshPassphraseKey(entry.address, entry.user))
        }
        return Hop(target.host, if (sshAlone) target.port ?: 22 else 22, entry.user, SshAuth.of(password, key, entry.agent && services.sshAgent, phrase))
    }

    private class ThroughFailure(val problem: Problem) : Exception()

    private fun other(access: Access, host: String, port: Int, user: String, secret: String, key: ByteArray?, agent: Boolean, phrase: String?, snmp: SnmpUser): Login = when (access) {
        Access.Opnsense -> Login.Opnsense(host, user, secret, port)
        Access.Pfsense -> Login.Pfsense(host, user, secret, port)
        Access.KeeneticSsl, Access.Keenetic -> {
            val ssh = parseAddress(sshAddress.text.toString())
            Login.Keenetic(host, user, secret, access == Access.KeeneticSsl, port, Locale.current.language, ssh?.host.orEmpty(), ssh?.port ?: 22)
        }
        Access.KeeneticSsh -> Login.Keenetic(host, user, secret, false, port, Locale.current.language, tunnel = true)
        Access.Vyos -> Login.Vyos(host, secret, port)
        Access.Snmp -> Login.Snmp(host, secret, port)
        Access.Snmp3 -> Login.Snmp(host, "", port, snmp)
        Access.Upnp -> Login.Upnp(host, port, user, secret)
        else -> Login.Ssh(host, port, user, secret, key, agent, phrase)
    }

    suspend fun save() {
        if (portInvalid) {
            problem = Problem.Port
            return
        }
        val ssh = if (protocol.kind == DeviceKind.Keenetic) sshAddress.text.toString().trim() else ""
        val router = SavedRouter(fullAddress(), user.text.toString(), protocol, folderOf(group.text.toString()), comment.text.toString().trim(), encoding, agent, via, romon, snmpAuth, snmpPriv, ssh, radius)
        if (parseAddress(router.address) == null && !isMacAddress(router.address)) {
            problem = Problem.Address
            return
        }
        keeping {
            saved.save(router)
            remembered(router.address, router.user, password.text.toString(), key, passphrase.text.toString().takeIf { keyEncrypted }, snmpPrivacy)
        }
    }

    suspend fun remove(router: SavedRouter) {
        keeping {
            saved.remove(router)
            secretly { secrets ->
                secrets.delete(passwordKey(router.address, router.user))
                secrets.delete(sshKeyKey(router.address, router.user))
                secrets.delete(sshPassphraseKey(router.address, router.user))
                secrets.delete(snmpPrivacyKey(router.address, router.user))
            }
        }
    }

    suspend fun rename(folder: String, path: String) = keeping { saved.rename(folder, path) }

    suspend fun move(router: SavedRouter, folder: String) = keeping { saved.save(router.copy(group = folder)) }

    // a list whose file is not read or not written stays as it was, and the screen tells why in the words of the system
    private suspend fun keeping(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            problem = Problem.SavedList(saved.failure?.message ?: e.message ?: e.toString())
        }
    }

    // a file the system does not give is a problem of the screen, told in the words of the system; a file of hundreds of
    // megabytes dropped here by mistake is not read, it would run the memory out
    private suspend fun contents(file: LocalFile): ByteArray? {
        if ((file.size ?: 0L) > FILE_LIMIT) {
            problem = Problem.Unreadable(file.name, getString(Res.string.connect_file_too_big, byteCount(FILE_LIMIT.toDouble())))
            return null
        }
        return try {
            file.read()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            problem = Problem.Unreadable(file.name, e.message ?: e.toString())
            null
        }
    }

    suspend fun openFiles(files: List<LocalFile>, onOpened: (DeviceSession, String, RouterOsLogin?) -> Unit) {
        for (file in files) {
            // an address book of WinBox dropped on the window or opened as a configuration is imported
            if (file.name.endsWith(".cdb", ignoreCase = true) || file.name.endsWith(".wbx", ignoreCase = true)) {
                import(listOf(file))
                continue
            }
            val bytes = contents(file) ?: continue
            val session = withContext(Dispatchers.Default) { openConfig(file.name, bytes) }
            if (session == null) problem = Problem.NotConfig(file.name) else onOpened(session, file.name, null)
        }
    }

    suspend fun takeKey(file: LocalFile) {
        key = file.name to (contents(file) ?: return)
        passphrase.clearText()
    }

    suspend fun import(files: List<LocalFile>) {
        if (files.isEmpty()) return
        var taken = 0
        var skipped = 0
        val sessions = mutableListOf<WinBoxSession>()
        keeping {
            for (file in files) {
                val bytes = contents(file) ?: continue
                val book = try {
                    services.readWinBoxBook(bytes)
                } catch (e: WinBoxBookException) {
                    problem = Problem.WinBoxFile
                    continue
                }
                if (book != null) {
                    sessions += book
                    continue
                }
                if (file.name.endsWith(".cdb", ignoreCase = true) || file.name.endsWith(".wbx", ignoreCase = true)) {
                    problem = Problem.WinBoxFile
                    continue
                }
                // Excel writes UTF-8 with a byte order mark at the start, or cp1251 on a Russian Windows
                val text = ApiEncoding.Utf8.decode(bytes).removePrefix("﻿")
                if (text.trimStart().startsWith("{")) {
                    val book = sealedBook(text)
                    if (book == null) problem = Problem.BookInvalid else sealing = Sealing.Open(book)
                    continue
                }
                val rows = parseCsv(text)
                val header = rows.firstOrNull()?.map { it.trim().lowercase() } ?: continue
                for (row in rows.drop(1)) {
                    fun cell(name: String) = header.indexOf(name).takeIf { it >= 0 }?.let { row.getOrNull(it)?.trim() }
                    val address = cell("address")?.takeIf { parseAddress(it) != null }
                    if (address == null) {
                        skipped++
                        continue
                    }
                    val user = cell("user").orEmpty().ifEmpty { "admin" }
                    val kind = cell("protocol")?.let { name -> Access.entries.firstOrNull { it.name.equals(name, ignoreCase = true) } }
                    val known = saved.routers.value.firstOrNull { it.address == address && it.user == user } ?: SavedRouter(address, user)
                    saved.save(known.copy(protocol = kind ?: known.protocol, group = cell("group") ?: known.group, comment = cell("comment") ?: known.comment))
                    cell("password")?.takeIf { it.isNotEmpty() }?.let { secret -> secretly { secrets -> secrets.put(passwordKey(address, user), secret) } }
                    taken++
                }
            }
        }
        if (sessions.isNotEmpty()) {
            winBox = winBoxBook(sessions)
            if (taken + skipped == 0) return
        }
        imported = taken to skipped
    }

    // ~/.ssh/config where the app sees the files of the computer, with its Include and IdentityFile, or a file the user picks
    suspend fun importSsh(exchange: FileExchange) {
        val home = services.sshHome
        val file = home?.files?.invoke(SSH_CONFIG)?.firstOrNull() ?: exchange.pick().firstOrNull() ?: return
        val text = contents(file)?.decodeToString() ?: return
        suspend fun files(path: String) = home?.files?.invoke(path).orEmpty()
        val found = sshImport(SshConfig.read(text) { path -> files(path).mapNotNull { contents(it)?.decodeToString() } }, home?.user.orEmpty())
        var taken = 0
        keeping {
            for (router in found.routers) {
                val known = saved.routers.value.firstOrNull { it.address == router.address && it.user == router.user }
                saved.save(known?.copy(via = known.via.ifEmpty { router.via }, comment = known.comment.ifEmpty { router.comment }) ?: router)
                taken++
                val identity = found.identities[router.address to router.user]?.let { files(it).firstOrNull() } ?: continue
                val bytes = contents(identity) ?: continue
                val key = sshKeyKey(router.address, router.user)
                // a key the user chose for the router stays
                secretly { secrets -> if (secrets.get(key) == null) secrets.put(key, identity.name + ":" + Base64.encode(bytes)) }
            }
        }
        imported = taken to found.skipped
    }

    // the agent in via lists the routers it reaches over RoMON for five seconds, as the Discovery of RouterOS does
    suspend fun findRomon() {
        val romonAgent = saved.routers.value.firstOrNull { it.address == via }
        if (romonAgent == null) {
            problem = Problem.ThroughMissing(via)
            return
        }
        val connector = services.connectTcp8291 ?: return
        val reached = parseAddress(romonAgent.address) ?: return
        val port = reached.port?.takeIf { romonAgent.protocol == Access.Tcp8291 } ?: Access.Tcp8291.defaultPort
        var password = ""
        secretly { secrets -> password = secrets.get(passwordKey(romonAgent.address, romonAgent.user)).orEmpty() }
        problem = null
        romonFinding = true
        val found = LinkedHashMap<String, Item>()
        romonFound = emptyList()
        var jump: Jump? = null
        try {
            jump = if (romonAgent.via.isEmpty()) null else Jump.open(hops(romonAgent.via), TrustPolicy(services.trust, ::ask), scope + Dispatchers.Default)
            val toHost = if (jump == null) reached.host else Jump.LOOPBACK
            val session = connector(toHost, jump?.tunnel(reached.host, port) ?: port, romonAgent.user, password, romonAgent.encoding, romonAgent.radius, scope + Dispatchers.Default)
            try {
                // the console of RouterOS 6 lists no RoMON neighbours, neither as rows nor as text
                if ((RouterOsVersion.parse(session.device.version)?.major ?: 7) < 7) {
                    romonFound = null
                    problem = Problem.RomonFindSix
                    return
                }
                session.run(MenuPath.parse("tool/romon"), "discover", mapOf("duration" to "5s")).collect { item ->
                    val id = item["address"] ?: return@collect
                    found[id] = item
                    romonFound = found.values.toList()
                }
            } finally {
                session.close()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ThroughFailure) {
            problem = e.problem
        } catch (e: Exception) {
            problem = problemOf(e, Access.Tcp8291, reached.host, port)
        } finally {
            jump?.close()
            romonFinding = false
        }
    }

    private fun winBoxBook(sessions: List<WinBoxSession>): WinBoxBook {
        val known = saved.routers.value
        val rows = sessions.mapNotNull { session ->
            savedRouterOf(session)?.let { router -> WinBoxBook.Row(session, router, known.any { it.address == router.address && it.user == router.user }) }
        }
        return WinBoxBook(rows, sessions.size - rows.size)
    }

    suspend fun importWinBox(book: WinBoxBook) {
        winBox = null
        var taken = 0
        keeping {
            for (row in book.rows.filter { it.ticked }) {
                val router = row.router
                val known = saved.routers.value.firstOrNull { it.address == router.address && it.user == router.user }
                saved.save(known?.copy(group = router.group.ifEmpty { known.group }, comment = router.comment.ifEmpty { known.comment }) ?: router)
                if (book.passwords && row.session.password.isNotEmpty()) secretly { secrets -> secrets.put(passwordKey(router.address, router.user), row.session.password) }
                taken++
            }
        }
        imported = taken to book.rows.size - taken + book.unusable
    }

    suspend fun export(password: String, exchange: FileExchange) {
        sealing = null
        val routers = saved.routers.value
        val passwords = HashMap<String, String>()
        secretly { secrets ->
            for (router in routers) {
                for (key in listOf(passwordKey(router.address, router.user), snmpPrivacyKey(router.address, router.user))) {
                    secrets.get(key)?.let { passwords[key] = it }
                }
            }
        }
        val plain = Json.encodeToString(Book.serializer(), Book(routers, passwords)).encodeToByteArray()
        try {
            val sealed = withContext(Dispatchers.Default) { seal(plain, password) }
            exchange.save("networkhelm-routers.json", Json.encodeToString(SealedBook.serializer(), sealed).encodeToByteArray())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            problem = Problem.BookFile(e.message.orEmpty())
        }
    }

    suspend fun open(book: SealedBook, password: String) {
        sealing = null
        val plain = try {
            withContext(Dispatchers.Default) { unseal(book, password) }
        } catch (e: BookFormatException) {
            problem = Problem.BookInvalid
            return
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // a platform without the cipher of a book, as Android before 8.0 or a page without HTTPS, says so with an exception of its own
            problem = Problem.BookFile(e.message.orEmpty())
            return
        }
        if (plain == null) {
            problem = Problem.BookPassword
            return
        }
        val contents = try {
            Json.decodeFromString(Book.serializer(), plain.decodeToString())
        } catch (e: SerializationException) {
            problem = Problem.BookInvalid
            return
        }
        keeping {
            for (router in contents.routers) saved.save(router)
            secretly { secrets -> for ((key, value) in contents.passwords) secrets.put(key, value) }
            imported = contents.routers.size to 0
        }
    }

    private fun sealedBook(text: String): SealedBook? {
        if (!text.trimStart().startsWith("{")) return null
        return try {
            Json.decodeFromString(SealedBook.serializer(), text).takeIf { it.format == BOOK_FORMAT }
        } catch (e: SerializationException) {
            null
        }
    }

    private suspend fun remembered(address: String, user: String, password: String, key: Pair<String, ByteArray>?, phrase: String?, privacy: String?) = secretly { secrets ->
        val passwordKey = passwordKey(address, user)
        val sshKey = sshKeyKey(address, user)
        val phraseKey = sshPassphraseKey(address, user)
        val privacyKey = snmpPrivacyKey(address, user)
        val seen = recalled == address to user
        if (remember) secrets.put(passwordKey, password) else if (seen) secrets.delete(passwordKey)
        if (remember && key != null) secrets.put(sshKey, key.first + ":" + Base64.encode(key.second)) else if (seen) secrets.delete(sshKey)
        if (remember && key != null && phrase != null) secrets.put(phraseKey, phrase) else if (seen) secrets.delete(phraseKey)
        if (remember && privacy != null) secrets.put(privacyKey, privacy) else if (seen) secrets.delete(privacyKey)
        if (remember) recalled = address to user
    }

    private fun sshKeyOf(stored: String) = stored.substringBeforeLast(':') to Base64.decode(stored.substringAfterLast(':'))

    private suspend fun secretly(block: suspend (Secrets) -> Unit) {
        try {
            block(services.secrets)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            problem = Problem.Secrets(e.message.orEmpty())
        }
    }

    private suspend fun ask(request: TrustRequest) = questions.ask(request).also { if (!it) declined = true }

    private fun problemOf(e: Exception, access: Access, host: String, port: Int): Problem {
        if (access == Access.MacTelnet && services.connectMacTelnet == null) return Problem.MacTelnetUnsupported
        if (generateSequence<Throwable>(e) { it.cause }.any { it is BrowserBlockedException }) return Problem.Browser(host, access.routerOs != null)
        // RouterOS 6 has no REST, and its web server answers a POST with 501
        if (access.routerOs?.rest == true && e is ApiTrapException) return Problem.NoRest
        if (e is DeviceException) {
            when (e.category) {
                ErrorCategory.PermissionDenied -> return if (declined) Problem.Rejected else Problem.Login(e.message.orEmpty())
                ErrorCategory.Unsupported -> return Problem.Unsupported(e.message.orEmpty())
                else -> Unit
            }
        }
        // a connection the platform does not let out only times out, so the permission is looked at first
        if (!services.localNetwork()) return Problem.LocalNetwork
        val causes = generateSequence<Throwable>(e) { it.cause }.mapNotNull { it::class.simpleName }.toList()
        if ((access == Access.Snmp || access == Access.Snmp3) && (e is DeviceException && e.category == ErrorCategory.ConnectionLost || "PortUnreachableException" in causes)) {
            return Problem.NoSnmp(host, access == Access.Snmp3)
        }
        if (access == Access.Upnp && (e is DeviceException && e.category in setOf(ErrorCategory.ConnectionLost, ErrorCategory.MissingItem) || "PortUnreachableException" in causes)) {
            return Problem.NoUpnp(host)
        }
        return when {
            "SSLHandshakeException" in causes -> Problem.Handshake(host)
            "ConnectException" in causes -> Problem.Refused(host, port)
            "SocketTimeoutException" in causes || generateSequence<Throwable>(e) { it.cause }.any { it is LoginTimeoutException } -> Problem.Timeout(host)
            "UnknownHostException" in causes -> Problem.UnknownHost(host)
            "NoRouteToHostException" in causes -> Problem.Unreachable(host)
            else -> Problem.Other(host, e.message ?: e::class.simpleName.orEmpty())
        }
    }
}

private const val PROBE_TIMEOUT = 1_500
private const val DEFAULT_COMMUNITY = "public"
private const val OWN_MAC = "own-mac"
private const val LINK = "mac-telnet-link"

// MAC-Telnet goes out of a network card of the computer: the bridges and cards of containers, virtual machines and tunnels go last,
// each part in the order of the system
private val VirtualLink = Regex(
    "^(docker|br-|veth|virbr|vnet|vmnet|vboxnet|bridge\\d|lo\\b|tun|tap|wg|zt|cni|flannel|podman|lxc|lxd|tailscale|utun|awdl|llw)" +
        "|hyper-v|vethernet|virtual|vmware|virtualbox|wintun|wireguard|zerotier|tailscale|loopback|tap-",
    RegexOption.IGNORE_CASE,
)

internal fun orderedLinks(labels: List<String>): List<String> = labels.sortedBy { VirtualLink.containsMatchIn(it.substringBefore(", ")) }

// a label is the name of the card, its address and MAC: the address may change, the name stays
internal fun keptLink(labels: List<String>, kept: String): String? =
    labels.firstOrNull { it == kept } ?: labels.firstOrNull { it.substringBefore(", ") == kept.substringBefore(", ") }
private const val FILE_LIMIT = 32L * 1024 * 1024

private val BROWSER_SHUT = setOf(8728, 8729, 8291, 20561, 22, 161, 1900)

private const val SSH_CONFIG = "~/.ssh/config"

// the RoMON id in the form RoMON takes it, two digits between colons
private fun romonId(mac: String) = mac.trim().split(':', '-', '.').joinToString(":") { it.padStart(2, '0') }
