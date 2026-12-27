package com.vasmarfas.networkhelm.ui.fleet

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.vasmarfas.networkhelm.Shell
import com.vasmarfas.networkhelm.app.SavedRouter
import com.vasmarfas.networkhelm.app.Settings
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.session.watchSettings
import com.vasmarfas.networkhelm.ui.connect.ConnectState
import com.vasmarfas.networkhelm.ui.connect.Problem
import com.vasmarfas.networkhelm.ui.connect.TrustQuestions
import com.vasmarfas.networkhelm.ui.connect.unattendedRoute
import com.vasmarfas.networkhelm.ui.main.MenuView
import com.vasmarfas.networkhelm.ui.main.RouterTab
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.time.TimeSource

private const val FLEET_LIMIT = 4
private val readingFields = listOf(
    "version", "architecture-name", "board-name", "cpu-load", "load", "cpu_count", "cpu_load_avg",
    "total-memory", "free-memory", "memory-usage", "total-hdd-space", "free-hdd-space", "disk_usage", "uptime",
)

internal enum class FleetPage { Dashboard, Saved, Devices, Map, Events, History, Copies }
internal enum class Result { Waiting, Reading, Ready, Failed, Manual, Timeout, Missing, Changed, Stopped, Unsupported, Saved, Applied, Unverified, Same, Disconnected, Denied, Incomplete }
internal enum class Alarm { Offline, Cpu, Memory, Disk, Access, Recovered }
internal data class Reading(val values: Item, val elapsed: Long, val at: Instant) {
    val cpu = percent("cpu-load")
    val memory = used("memory") ?: percent("memory-usage")
    val disk = used("hdd-space") ?: percent("disk_usage")

    fun details() = readingFields.mapNotNull { name -> values[name]?.let { "$name=$it" } }.joinToString("   ")

    private fun percent(name: String) = values[name]?.removeSuffix("%")?.toDoubleOrNull()?.takeIf { it in 0.0..100.0 }

    private fun used(name: String): Double? {
        val total = values["total-$name"]?.toLongOrNull() ?: return null
        val free = values["free-$name"]?.toLongOrNull() ?: return null
        return if (total > 0 && free in 0..total) (total - free) * 100.0 / total else null
    }
}

internal data class FleetEvent(val device: String, val at: Instant, val alarm: Alarm)
internal data class Peer(val device: String, val address: String, val mac: String, val port: String, val source: MenuPath, val item: Item)
internal data class DeviceSample(val reading: Reading? = null, val failed: Boolean = false, val history: List<Reading> = emptyList()) {
    fun alarms(limit: Int): Set<Alarm> = buildSet {
        if (failed) add(Alarm.Offline) else {
            if ((reading?.cpu ?: 0.0) >= limit) add(Alarm.Cpu)
            if ((reading?.memory ?: 0.0) >= limit) add(Alarm.Memory)
            if ((reading?.disk ?: 0.0) >= limit) add(Alarm.Disk)
        }
    }
}

internal suspend fun DeviceSession.neighbors(limit: Int = Int.MAX_VALUE): List<Peer>? {
    val paths = when (device.platform) {
        Platform.RouterOs, Platform.Snmp -> listOf("ip/neighbor", "ip/arp", "ipv6/neighbor")
        Platform.SwOs -> listOf("interface/bridge/host")
        Platform.Ssh -> listOf("ip/arp", "ipv6/neighbor")
        Platform.OpenWrt -> listOf("status/neighbors", "status/neighbors6")
        Platform.Keenetic -> listOf("show/ip/arp")
        Platform.Opnsense, Platform.Pfsense -> listOf("diagnostics/arp")
        Platform.Upnp -> listOf("ip/dhcp-server/lease")
        Platform.Vyos -> listOf("status/arp", "status/dhcp-leases")
    }
    val result = mutableListOf<Peer>()
    var available = false
    for (name in paths) {
        val path = MenuPath.parse(name)
        try {
            val rows = watch(path).filterIsInstance<ListEvent.Snapshot>().firstOrNull()?.items ?: continue
            available = true
            for (row in rows) {
                val mac = row["mac-address"] ?: row["mac"] ?: row["mac_address"] ?: row["hwaddress"].orEmpty()
                val address = row["address"] ?: row["ip"] ?: row["ip_address"] ?: row["ip-address"].orEmpty()
                val label = row["identity"] ?: row["host-name"] ?: row["hostname"].orEmpty()
                val port = row["interface"] ?: row["on-interface"] ?: row["bridge-port"] ?: row["intf_description"].orEmpty()
                if (mac.isNotBlank() || label.isNotBlank() || address.isNotBlank()) result.add(Peer(label, address, mac, port, path, row))
                if (result.size >= limit) return result
            }
        } catch (e: DeviceException) {
            if (e.category != ErrorCategory.MissingItem && e.category != ErrorCategory.Unsupported) throw e
        }
    }
    return result.takeIf { available }
}

internal class Fleet(private val shell: Shell) {
    var page by mutableStateOf(if (shell.saved.routers.value.isEmpty()) FleetPage.Devices else FleetPage.Dashboard)
    var opened = false
    var sectionsShown by mutableStateOf(false)
    var detailed by mutableStateOf(false)
    var running by mutableStateOf(false)
        private set
    var monitoring by mutableStateOf(false)
        private set
    val limit get() = shell.settings.current.fleetLimit.coerceIn(1, 100)
    val period get() = shell.settings.current.fleetPeriod.coerceIn(15, 300)
    val showCpu get() = shell.settings.current.fleetCpu
    val showMemory get() = shell.settings.current.fleetMemory
    val showBoard get() = shell.settings.current.fleetBoard
    var pendingCount by mutableStateOf(0)
        private set
    var totalCount by mutableStateOf(0)
        private set
    val tabQuery = TextFieldState()
    val selected = mutableStateListOf<RouterTab>()
    val saved = mutableStateListOf<SavedRouter>()
    val samples = mutableStateMapOf<RouterTab, DeviceSample>()
    val results = mutableStateMapOf<RouterTab, Result>()
    val health = mutableStateMapOf<RouterTab, Result>()
    val mapResults = mutableStateMapOf<RouterTab, Result>()
    val copyResults = mutableStateMapOf<RouterTab, Result>()
    val savedResults = mutableStateMapOf<SavedRouter, Result>()
    val problems = mutableStateMapOf<SavedRouter, Problem>()
    val peers = mutableStateMapOf<RouterTab, List<Peer>>()
    val events = mutableStateListOf<FleetEvent>()
    val watching = mutableStateListOf<RouterTab>()
    val copies = ConfigLibrary(shell.services)
    val layouts = FleetLayouts(shell.services.storage, shell.scope)
    val profiles = FleetProfiles(shell, this)
    val edits = mutableStateListOf<PendingEdit>()
    val unverified = mutableStateMapOf<RouterTab, PendingEdit>()
    private var job: Job? = null
    private var poll: Job? = null
    private val slots = Semaphore(FLEET_LIMIT)

    fun configure(edit: (Settings) -> Settings) {
        shell.scope.launch { shell.settings.arrange(edit) }
    }

    fun forget(tab: RouterTab) {
        selected.remove(tab)
        results.remove(tab)
        health.remove(tab)
        mapResults.remove(tab)
        copyResults.remove(tab)
        samples.remove(tab)
        peers.remove(tab)
        edits.removeAll { it.tab === tab }
        unverified.remove(tab)
        if (watching.remove(tab) && watching.isEmpty()) pause()
    }

    fun stop() {
        job?.cancel()
    }

    fun stopAll() {
        stop()
        pause()
        profiles.pause()
    }

    fun pause() {
        poll?.cancel()
        watching.clear()
        monitoring = false
    }

    fun monitor(tabs: List<RouterTab>) {
        pause()
        watching.addAll(tabs.distinct().filter { it in active() && !it.session.capabilities.offline })
        if (watching.isEmpty()) return
        monitoring = true
        poll = shell.scope.launch {
            while (isActive) {
                if (!running) parallel(watching.toList()) { tab ->
                    if (tab in watching && tab in active()) {
                        val result = attempt { check(tab) }
                        if (tab in watching) checked(tab, result)
                    }
                }
                delay(period * 1000L)
            }
        }
    }

    fun active() = shell.routers + shell.apart

    internal suspend fun attempt(work: suspend () -> Result): Result = try {
        withTimeoutOrNull(25_000) { work() } ?: Result.Timeout
    } catch (e: CancellationException) {
        throw e
    } catch (e: DeviceException) {
        when (e.category) {
            ErrorCategory.Unsupported, ErrorCategory.MissingItem -> Result.Unsupported
            ErrorCategory.ConnectionLost -> Result.Disconnected
            ErrorCategory.PermissionDenied -> Result.Denied
            else -> Result.Failed
        }
    } catch (e: Exception) {
        Result.Failed
    }

    internal suspend fun <T> parallel(targets: List<T>, work: suspend (T) -> Unit) = coroutineScope {
        val queue = targets.iterator()
        val take = Mutex()
        repeat(minOf(targets.size, FLEET_LIMIT)) {
            launch {
                while (isActive) {
                    val target = take.withLock { if (queue.hasNext()) queue.next() else return@launch }
                    slots.withPermit { work(target) }
                }
            }
        }
    }

    internal fun <T> batch(targets: List<T>, marks: MutableMap<T, Result>, onResult: (T, Result) -> Unit = { _, _ -> }, work: suspend (T) -> Result) {
        if (running || targets.isEmpty()) return
        val queue = targets.distinct()
        totalCount = queue.size
        pendingCount = queue.size
        running = true
        marks.clear()
        for (target in queue) marks[target] = Result.Waiting
        job = shell.scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                parallel(queue) { target ->
                    if (target in marks) {
                        marks[target] = Result.Reading
                        val result = attempt { work(target) }
                        currentCoroutineContext().ensureActive()
                        if (target in marks) {
                            if (result != Result.Timeout || marks[target] != Result.Unverified) marks[target] = result
                            onResult(target, result)
                        }
                    }
                    pendingCount--
                }
            } finally {
                for (target in queue) {
                    if (marks[target] == Result.Waiting || marks[target] == Result.Reading) marks[target] = Result.Stopped
                }
                running = false
                pendingCount = 0
            }
        }
    }

    fun run(tabs: List<RouterTab>, marks: MutableMap<RouterTab, Result> = results, work: suspend (RouterTab) -> Result) = batch(tabs, marks) { tab ->
        if (tab in active()) work(tab) else Result.Missing
    }

    fun connect(targets: List<SavedRouter>) {
        if (running) return
        problems.clear()
        val book = shell.saved.routers.value
        batch(targets, savedResults) { router ->
            if (router !in shell.saved.routers.value) return@batch Result.Missing
            val route = router.unattendedRoute(book) ?: return@batch Result.Manual
            if (router.unattendedRoute(shell.saved.routers.value) != route) return@batch Result.Manual
            var opened = false
            coroutineScope {
                val form = ConnectState(shell.services, shell.saved, shell.scope, TrustQuestions(), this, unattended = true)
                form.connectSaved(router) { session, address, login ->
                    val before = shell.selected
                    val atLogin = before == shell.routers.size
                    shell.add(session, address, login)
                    selected.add(shell.routers.last())
                    shell.selected = if (atLogin) shell.routers.size else before
                    opened = true
                }
                form.problem?.let { problems[router] = it }
                when {
                    opened -> Result.Ready
                    form.problem != null -> Result.Failed
                    else -> Result.Manual
                }
            }
        }
    }

    fun refresh(tabs: List<RouterTab>) = batch(tabs, health, ::checked) { tab ->
        if (tab in active()) check(tab) else Result.Missing
    }

    private fun checked(tab: RouterTab, result: Result) {
        if (tab !in active() || result == Result.Missing) return
        health[tab] = result
        if (result == Result.Disconnected || result == Result.Timeout) record(tab, null)
    }

    private suspend fun check(tab: RouterTab): Result {
        val session = tab.session
        if (session.capabilities.offline) return Result.Unsupported
        val path = if (session.device.platform == Platform.OpenWrt && tab.view != MenuView.RouterOs) "status/resource" else "system/resource"
        val start = TimeSource.Monotonic.markNow()
        val item = session.watchSettings(MenuPath.parse(path)).first()
        if (tab !in active() || tab.session !== session) return Result.Missing
        record(tab, Reading(item, start.elapsedNow().inWholeMilliseconds, Clock.System.now()))
        return Result.Ready
    }

    private fun record(tab: RouterTab, reading: Reading?) {
        samples[tab] = record(tab.title, samples[tab] ?: DeviceSample(), reading)
    }

    internal fun record(title: String, last: DeviceSample, reading: Reading?): DeviceSample {
        val sample = if (reading == null) last.copy(failed = true) else DeviceSample(reading, history = (last.history + reading).takeLast(40))
        val old = last.alarms(limit)
        val current = sample.alarms(limit)
        val changed = if (old.isNotEmpty() && current.isEmpty()) setOf(Alarm.Recovered) else current - old
        for (alarm in changed) event(title, alarm)
        return sample
    }

    internal fun event(title: String, alarm: Alarm) {
        events.add(0, FleetEvent(title, Clock.System.now(), alarm))
        while (events.size > 200) events.removeAt(events.lastIndex)
    }

    fun map(tabs: List<RouterTab>) = run(tabs, mapResults) { tab ->
        peers.remove(tab)
        val session = tab.session
        val neighbors = session.neighbors() ?: return@run Result.Unsupported
        if (tab !in active() || session !== tab.session) return@run Result.Missing
        peers[tab] = neighbors
        Result.Ready
    }
}
