package com.vasmarfas.networkhelm.ui.main

import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.vasmarfas.networkhelm.app.Snippet
import com.vasmarfas.networkhelm.app.Storage
import com.vasmarfas.networkhelm.app.parseAddress
import com.vasmarfas.networkhelm.app.swOsPage
import com.vasmarfas.networkhelm.journal.EditJournal
import com.vasmarfas.networkhelm.journal.JournalingSession
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.model.closedBy
import com.vasmarfas.networkhelm.openwrt.OpenWrtPanel
import com.vasmarfas.networkhelm.openwrt.OpenWrtPanels
import com.vasmarfas.networkhelm.openwrt.RouterOsLayer
import com.vasmarfas.networkhelm.packs.DEFAULT_MENU_PRIO
import com.vasmarfas.networkhelm.packs.Menu
import com.vasmarfas.networkhelm.packs.MenuEntry
import com.vasmarfas.networkhelm.packs.NATIVE_PATHS
import com.vasmarfas.networkhelm.packs.Pack
import com.vasmarfas.networkhelm.packs.PackFieldsSession
import com.vasmarfas.networkhelm.packs.PackForm
import com.vasmarfas.networkhelm.packs.PackLink
import com.vasmarfas.networkhelm.packs.PackPath
import com.vasmarfas.networkhelm.packs.PackTab
import com.vasmarfas.networkhelm.packs.bundledMenu
import com.vasmarfas.networkhelm.packs.opensTable
import com.vasmarfas.networkhelm.packs.packName
import com.vasmarfas.networkhelm.packs.tablesWindow
import com.vasmarfas.networkhelm.packs.withTablesAsTabs
import com.vasmarfas.networkhelm.packs.worded
import com.vasmarfas.networkhelm.routeros.ReadyWindows
import com.vasmarfas.networkhelm.routeros.RouterOsLogin
import com.vasmarfas.networkhelm.routeros.RouterOsVersion
import com.vasmarfas.networkhelm.routeros.cliValue
import com.vasmarfas.networkhelm.routeros.schema.label
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.session.Stage
import com.vasmarfas.networkhelm.session.Stages
import com.vasmarfas.networkhelm.session.keep
import com.vasmarfas.networkhelm.session.peek
import com.vasmarfas.networkhelm.session.stage as reportStage
import com.vasmarfas.networkhelm.session.watchSettings
import com.vasmarfas.networkhelm.sync.recordId
import com.vasmarfas.networkhelm.ui.chart.ChartWindows
import com.vasmarfas.networkhelm.ui.files.FILE_WINDOW
import com.vasmarfas.networkhelm.ui.files.FileSpec
import com.vasmarfas.networkhelm.ui.files.TransferQueues
import com.vasmarfas.networkhelm.ui.form.FormState
import com.vasmarfas.networkhelm.ui.games.NARDY_WINDOW
import com.vasmarfas.networkhelm.ui.games.NardyGame
import com.vasmarfas.networkhelm.ui.log.LogEntryWindow
import com.vasmarfas.networkhelm.ui.log.LogRequest
import com.vasmarfas.networkhelm.ui.log.LogWindows
import com.vasmarfas.networkhelm.ui.log.isLog
import com.vasmarfas.networkhelm.ui.sync.RouterFiles
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import com.vasmarfas.networkhelm.ui.terminal.Consoles
import com.vasmarfas.networkhelm.ui.terminal.TelnetCall
import com.vasmarfas.networkhelm.ui.workspace.WindowState
import com.vasmarfas.networkhelm.ui.workspace.WorkspaceState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

internal const val RECALLED_ROWS = 2_000
private const val LARGE_ROWS = 10_000
private const val RECALL_LIMIT = 20_000
private val LARGE_AGE = 10.seconds

class Recall(private val time: TimeSource = TimeSource.Monotonic) {
    internal var revision by mutableIntStateOf(0)
    val schemas = HashMap<MenuPath, MenuSchema>()
    val rows = linkedMapOf<String, List<Item>>()
    private val savedAt = HashMap<String, TimeMark>()
    internal var access: String? = null
    internal var loginMs: Long? = null
    internal var menuMs: Long? = null
    internal var descriptionsMs: Long? = null
    internal var checkingMs: Long? = null
    internal var sources = emptyMap<String, String>()
    private class Recent(val key: String, val items: List<Item>, val at: TimeMark)
    private var large: Recent? = null

    fun previous(key: String): List<Item>? {
        if (large?.at?.let { it.elapsedNow() >= LARGE_AGE } == true) large = null
        return rows[key] ?: large?.takeIf { it.key == key }?.items
    }

    fun age(key: String): Long? {
        if (previous(key) == null) return null
        return (savedAt[key] ?: large?.takeIf { it.key == key }?.at)?.elapsedNow()?.inWholeMilliseconds
    }

    fun keep(key: String, items: List<Item>) {
        rows.remove(key)
        if (items.size <= RECALLED_ROWS) {
            rows[key] = items
            savedAt[key] = time.markNow()
            var total = rows.values.sumOf { it.size }
            while (total > RECALL_LIMIT || rows.size > 64) {
                val oldest = rows.keys.first()
                total -= rows.remove(oldest).orEmpty().size
                savedAt.remove(oldest)
            }
        } else {
            savedAt.remove(key)
        }
        if (items.size in (RECALLED_ROWS + 1)..LARGE_ROWS) {
            large = Recent(key, items, time.markNow())
        } else if (large?.let { it.key == key || it.at.elapsedNow() >= LARGE_AGE } == true) large = null
    }

    fun clear() {
        schemas.clear()
        rows.clear()
        savedAt.clear()
        sources = emptyMap()
        large = null
    }
}

internal const val FILTERED_ROWS = "filtered-rows"

internal fun PackLink.entry(element: String?, values: Map<String, String>, targetNames: Map<String, String> = emptyMap()): MenuEntry {
    val arguments = argument?.let { name -> element?.takeIf { it.isNotEmpty() }?.let { mapOf(name to it) } }.orEmpty()
    val start = autostart && !item && (argument == null || arguments.isNotEmpty()) && values.size == fill.size
    val name = values["name"]
    val filled = if (window == "terminal" && path == "container" && values["command"]?.startsWith("/container/shell ") == true &&
        !name.isNullOrBlank() && !name.startsWith('*') && !name.all(Char::isDigit) && name.none(Char::isISOControl)
    ) values + ("command" to "/container/shell number=${cliValue(name)}") else values
    return MenuEntry(title, path.ifEmpty { null }, window = window, arguments = arguments, fill = filled, start = start, item = item, targetNames = targetNames)
}

class WindowTab(
    val title: String,
    val path: MenuPath,
    val shown: PackPath? = null,
    val labels: Map<String, String> = emptyMap(),
    val form: PackForm? = null,
    val prefill: Map<String, String> = emptyMap(),
    val recall: Recall? = null,
    val start: Boolean = false,
    val targetNames: Map<String, String> = emptyMap(),
) {
    internal var samples: List<Item>? = null
}

@Stable
class WindowSpec(val title: String, tabs: List<WindowTab>, start: Int, val automatic: Boolean = false, val selector: Boolean = false) {
    var tabs by mutableStateOf(tabs)
    var selected by mutableIntStateOf(start)
    internal val filters = mutableMapOf<WindowTab, TableFilters>()
    private var pending: TableStart? = null

    internal fun keepFilters(previous: WindowSpec) {
        if (previous.filters.isEmpty()) return
        val available = previous.tabs.toMutableList()
        for (tab in tabs) {
            val old = available.firstOrNull {
                it.path == tab.path && it.shown?.where == tab.shown?.where && it.shown?.quick == tab.shown?.quick
            } ?: continue
            available.remove(old)
            previous.filters[old]?.let { filters[tab] = it }
        }
    }

    internal fun select(index: Int, session: DeviceSession, scope: CoroutineScope?) {
        if (selected == index) return
        selected = index
        if (scope != null) prepare(session, scope) else stopReading()
    }

    internal fun prepare(session: DeviceSession, scope: CoroutineScope) {
        stopReading()
        val tab = tabs.getOrNull(selected) ?: return
        val pack = tab.shown ?: return
        val native = pack.native ?: return
        if (native.single || native.query != null || native.log || pack.files || pack.isLog || pack.where.isNotEmpty()) return
        if (tab.path.segments.firstOrNull() != NATIVE_PATHS || !session.nativeStands(tab.path)) return
        if (session.device.closedBy(tab.path) != null || session.device.platform != Platform.RouterOs) return
        pending = TableStart(session, tab, scope)
    }

    internal fun takeRead(session: DeviceSession, tab: WindowTab): TableStart? {
        val read = pending ?: return null
        if (read.session !== session || read.tab !== tab || !read.waiting) return null
        pending = null
        read.claim()
        return read
    }

    internal fun stopReading() {
        pending?.cancel()
        pending = null
    }
}

@Stable
class ItemSpec(
    val title: String,
    val path: MenuPath,
    id: String?,
    val shown: PackPath?,
    val form: PackForm?,
    val labels: Map<String, String>,
    val name: String? = null,
    val prefill: Map<String, String> = emptyMap(),
    val order: List<String> = emptyList(),
    val listed: Map<String, String> = emptyMap(),
) {
    var id by mutableStateOf(id)

    // what was typed into the form stays with its window while the window is not drawn:
    // minimized, under another one on a phone, behind the tab of another router
    internal var edits: FormState? = null
    internal var selectedTab by mutableIntStateOf(0)
    internal var pinnedTabs by mutableStateOf(emptySet<Int>())
}

@Serializable
data class SavedWindow(
    val title: String,
    val tabs: List<SavedTab>,
    val selected: Int,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val maximized: Boolean = false,
    val minimized: Boolean = false,
)

@Serializable
data class SavedTab(val title: String, val path: String)

// workspace names go inside the file; the gateway accepts only ASCII letters in file names
@Serializable
class SavedWorkspaces(val current: String = "", val layouts: Map<String, List<SavedWindow>> = emptyMap())

@Serializable
data class SavedTunnel(val localPort: Int, val host: String, val port: Int)

@Serializable
data class SavedSize(val width: Float, val height: Float)

enum class MenuView { WinBox, Native, RouterOs }

@Stable
class RouterTab(
    session: DeviceSession,
    val address: String,
    packs: Collection<Pack>,
    private val storage: Storage,
    val tables: TableLayouts,
    val journal: EditJournal = EditJournal(),
    val login: RouterOsLogin? = null,
    private val routerFiles: RouterFiles = RouterFiles(storage),
    // the password sudo takes on a Linux host, for its terminals: the session the tab holds is wrapped and gives none
    val sudo: String? = null,
    private val tablesAsTabs: () -> Boolean = { false },
) {
    private val base: DeviceSession = if (session.capabilities.menuContents || session.device.platform != Platform.RouterOs) session else PackFieldsSession(session, packs)
    private val journalSession = session as? JournalingSession
    internal val writer get() = journalSession.takeIf { session === base }
    private val layer by lazy { RouterOsLayer(base) }

    var session by mutableStateOf(base)
        private set

    val title: String get() = "${session.device.identity} ($address)"
    private val running = RouterOsVersion.parse(session.device.version)
    private val bundled = packs
    private var plainPacks by mutableStateOf(shown(session.device.platform))
    private val packs by derivedStateOf { arranged(plainPacks) }
    private val owners by derivedStateOf {
        val index = mutableMapOf<MenuPath, MutableList<Pack>>()
        for (pack in this@RouterTab.packs) {
            for (tab in pack.window.tabs) {
                if (running?.within(tab.since, tab.until) != false) index.getOrPut(MenuPath.parse(tab.path)) { mutableListOf() }.add(pack)
            }
        }
        index
    }
    internal val recall = Recall()
    internal var tableScope: CoroutineScope? = null
    val workspace = WorkspaceState { id ->
        panelWindows -= id
        webShown -= id
        specs.remove(id)?.stopReading()
        items -= id
        clients -= id
        files -= id
        logEntries -= id
        comparisons -= id
        terminals -= id
        terminalStarts -= id
        terminalSnippets -= id
        telnets -= id
        telnetCalls -= id
        containers -= id
        dockers.remove(id)?.close()
        proxies.remove(id)?.close()
        vpns.remove(id)?.close()
        consoles.close(id)
        charts.close(id)
    }
    val charts: ChartWindows = ChartWindows(workspace, storage) { session }
    val specs = mutableStateMapOf<Long, WindowSpec>()
    internal var panels by mutableStateOf<OpenWrtPanels?>(null)
        private set
    internal val panelWindows = mutableStateMapOf<Long, OpenWrtPanel>()
    internal val webShown = mutableStateMapOf<Long, Boolean>()
    val items = mutableStateMapOf<Long, ItemSpec>()
    internal val clients = mutableStateMapOf<Long, ClientSpec>()
    val files = mutableStateMapOf<Long, FileSpec>()
    val logEntries = mutableStateMapOf<Long, LogEntryWindow>()
    val logWindows = LogWindows(::openLogEntry, ::showInLog)
    val terminals = mutableStateListOf<Long>()
    val terminalStarts = mutableStateMapOf<Long, String>()
    val terminalSnippets = mutableStateMapOf<Long, Snippet>()
    val telnets = mutableStateListOf<Long>()
    val telnetCalls = mutableStateMapOf<Long, TelnetCall>()
    internal val containers = mutableStateMapOf<Long, ContainerCall>()
    internal val dockers = mutableStateMapOf<Long, DockerCall>()
    internal val proxies = mutableStateMapOf<Long, ProxyCall>()
    internal val vpns = mutableStateMapOf<Long, VpnCall>()

    internal fun closeKept() = (dockers.values + proxies.values + vpns.values).forEach { it.close() }

    val consoles = Consoles()
    val transfers = TransferQueues()
    var menu by mutableStateOf<List<MenuEntry>?>(null)

    // the router's own words for the bundled windows and the texts of its dashboard
    var words by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var view by mutableStateOf(MenuView.WinBox)
        private set
    var viewProblem by mutableStateOf<String?>(null)
        private set

    // what the tab reads after the login, shown under the menu
    var stage by mutableStateOf<Stage?>(null)
        private set

    // the windows of the WinBox port come with the descriptions the menu reads after the saved windows came back
    val describing: Boolean get() = stage != null && stage !is Stage.Warming
    var journalWindow by mutableStateOf<Long?>(null)
    var prepareWindow by mutableStateOf<Long?>(null)
    var dhcpSetupWindow by mutableStateOf<Long?>(null)
    val comparisons = mutableStateMapOf<Long, Comparison>()
    var tunnelsWindow by mutableStateOf<Long?>(null)
    var dashboardWindow by mutableStateOf<Long?>(null)
    var topologyWindow by mutableStateOf<Long?>(null)
    var vpnPanelWindow by mutableStateOf<Long?>(null)
    var nardyWindow by mutableStateOf<Long?>(null)
    var encodingWindow by mutableStateOf<Long?>(null)
        private set
    internal val migration by lazy {
        val device = base.device
        CommentMigration(storage, recordId(address, device.id.orEmpty(), device.identity, device.board, login?.user.orEmpty()))
    }
    val tunnels = Tunnels()
    val nardy = NardyGame()
    var savedTunnels by mutableStateOf(emptyList<SavedTunnel>())
        private set
    var workspaceName by mutableStateOf("")
        private set
    var workspaceNames by mutableStateOf(emptyList<String>())
        private set

    private val router = (session.device.id ?: address).map { if (it.isLetterOrDigit() || it in ".-_") it else '_' }.joinToString("")
    // the windows of the mode of WinBox keep a layout of their own: a window of one mode has no description in the other
    private val layoutKind get() = if (view == MenuView.RouterOs) "-routeros" else if (own) "-winbox" else ""
    private val layoutFile get() = "workspace-$router$layoutKind.json"
    private val workspacesFile get() = "workspaces-$router$layoutKind.json"
    private val viewFile = "view-$router.txt"
    private val tunnelsFile = "tunnels-$router.json"
    private val sizesFile = "window-sizes-$router.json"

    // the size the user gave a window, by its title and first tab, for the next time it opens, as WinBox keeps it
    private var sizes = emptyMap<String, SavedSize>()
    private var keptSizes = emptyMap<String, SavedSize>()
    private var restored = false
    private var switching = false
    private var loads = 0
    private var own = false
    private var winBox: Boolean? = null

    private var hidden = emptyList<String>()

    private val grows get() = base.device.platform == Platform.RouterOs && base.capabilities.menuContents

    // a snippet started from the panel of connections: a new console of the router, which types it once the prompt shows
    fun runSnippet(snippet: Snippet) {
        val shift = (workspace.windows.size % 8) * 24
        val id = workspace.open("Terminal: ${snippet.title}", DpOffset((40 + shift).dp, (30 + shift).dp), DpSize(760.dp, 440.dp)).id
        terminals += id
        terminalSnippets[id] = snippet
    }

    fun open(entry: MenuEntry) {
        if (entry.window == "encoding" && session.device.platform == Platform.RouterOs) {
            encodingWindow = single(encodingWindow, entry.title, DpSize(820.dp, 560.dp))
            return
        }
        val page = entry.page
        if (page != null && panels != null) {
            val panel = panels?.pages?.firstOrNull { it.path == page } ?: return
            val web = page != "admin/services/magitrickle" && page != "admin/services/mihomo"
            val matched = workspace.windows.lastOrNull { window ->
                window.id in specs && panelPath(window.id)?.let { panels?.pageFor(it)?.path } == page
            }
            if (matched != null) {
                workspace.bringToFront(matched)
                webShown[matched.id] = web
                return
            }
            panelEntries(panel).firstOrNull { it.path?.contains('/') == true && !it.start && !it.item && it.window == null }?.let {
                open(it)
                val active = workspace.active
                if (active != null && panelPath(active.id)?.let { key -> panels?.pageFor(key)?.path } == page) {
                    webShown[active.id] = web
                    return
                }
            }
            val existing = workspace.windows.lastOrNull { panelWindows[it.id]?.path == page }
            val id = single(existing?.id, entry.title, DpSize(960.dp, 680.dp))
            panelWindows[id] = panel
            webShown[id] = web
            return
        }
        if (entry.window == CLIENT_WINDOW) {
            val target = clientEntry(entry.title, entry.arguments)?.arguments ?: return
            val client = ClientSpec(target)
            val shown = workspace.windows.firstOrNull { clients[it.id]?.key == client.key }
            if (shown != null) {
                workspace.bringToFront(shown)
                return
            }
            val shift = (workspace.windows.size % 8) * 24
            val title = "${entry.title}: ${client.key}"
            clients[workspace.open(title, DpOffset((96 + shift).dp, (52 + shift).dp), DpSize(620.dp, 560.dp)).id] = client
            return
        }
        if (entry.window == FILE_WINDOW) {
            openFile(FileSpec(entry.arguments["name"] ?: return, entry.arguments["id"]?.ifEmpty { null }, entry.arguments["size"]?.toLongOrNull(), entry.arguments["type"].orEmpty()))
            return
        }
        if (entry.window == "dhcp-setup") {
            dhcpSetupWindow = single(dhcpSetupWindow, entry.title, DpSize(560.dp, 480.dp))
            return
        }
        if (entry.window == "tunnels") {
            tunnelsWindow = single(tunnelsWindow, entry.title, DpSize(760.dp, 360.dp))
            return
        }
        if (entry.window == "dashboard") {
            dashboardWindow = single(dashboardWindow, entry.title, DpSize(980.dp, 680.dp))
            return
        }
        if (entry.window == "topology") {
            topologyWindow = single(topologyWindow, entry.title, DpSize(860.dp, 560.dp))
            return
        }
        if (entry.window == "vpn-panel") {
            vpnPanelWindow = single(vpnPanelWindow, entry.title, DpSize(1000.dp, 720.dp))
            return
        }
        if (entry.window == NARDY_WINDOW) {
            nardyWindow = single(nardyWindow, entry.title, DpSize(760.dp, 620.dp))
            return
        }
        if (entry.window == "terminal") {
            val shift = (workspace.windows.size % 8) * 24
            val id = workspace.open(entry.fill["name"]?.let { "${entry.title}: $it" } ?: "Terminal", DpOffset((40 + shift).dp, (30 + shift).dp), DpSize(760.dp, 440.dp)).id
            terminals += id
            // a terminal opened from a row starts with the command the row names: the console of a guest of Proxmox
            entry.fill["command"]?.let { terminalStarts[id] = it }
            return
        }
        if (entry.window == "telnet" || entry.window == "mac-telnet") {
            val shift = (workspace.windows.size % 8) * 24
            val id = workspace.open(entry.title, DpOffset((40 + shift).dp, (30 + shift).dp), DpSize(760.dp, 440.dp)).id
            telnets += id
            entry.fill.values.firstOrNull()?.let { telnetCalls[id] = TelnetCall(it, entry.window == "mac-telnet") }
            return
        }
        if (openContainers(entry)) return
        val kind = entry.window
        if (kind != null && kind.startsWith("container-")) {
            val container = entry.fill.values.firstOrNull() ?: return
            val shift = (workspace.windows.size % 8) * 24
            containers[workspace.open("${entry.title}: $container", DpOffset((40 + shift).dp, (30 + shift).dp), DpSize(920.dp, 560.dp)).id] = ContainerCall(container, kind.removePrefix("container-"))
            return
        }
        if (kind != null && kind.startsWith("docker-")) {
            val target = entry.fill.values.firstOrNull().orEmpty()
            val shift = (workspace.windows.size % 8) * 24
            val title = if (target.isEmpty()) entry.title else "${entry.title}: $target"
            dockers[workspace.open(title, DpOffset((40 + shift).dp, (30 + shift).dp), DpSize(900.dp, 560.dp)).id] = DockerCall(kind.removePrefix("docker-"), target)
            return
        }
        if (kind != null && kind.startsWith("proxy-")) {
            val shift = (workspace.windows.size % 8) * 24
            proxies[workspace.open(entry.title, DpOffset((40 + shift).dp, (30 + shift).dp), DpSize(900.dp, 560.dp)).id] = ProxyCall(kind.removePrefix("proxy-"))
            return
        }
        if (kind == "vpn-form") {
            val target = entry.path ?: return
            val shift = (workspace.windows.size % 8) * 24
            vpns[workspace.open(entry.title, DpOffset((40 + shift).dp, (30 + shift).dp), DpSize(760.dp, 640.dp)).id] = VpnCall(target)
            return
        }
        val path = MenuPath.parse(entry.path ?: return)
        val pack = owner(entry, path)
        val title = pack?.window?.title ?: entry.title
        val values = filled(path, entry.fill)
        val given = entry.arguments + values
        val start = entry.start && values.size == entry.fill.size
        if (entry.item) {
            openItem(pack?.window?.tabs?.firstOrNull { MenuPath.parse(it.path) == path }?.title ?: title, path, null, null, given)
            return
        }
        val open = workspace.windows.firstOrNull { window -> specs[window.id]?.let { it.title == title && it.tabs.any { tab -> tab.path == path } } == true }
        if (open != null && given.isEmpty() && !start) {
            webShown.remove(open.id)
            specs[open.id]?.let { spec ->
                spec.select(spec.tabs.indexOfFirst { it.path == path }, session, tableScope)
            }
            workspace.bringToFront(open)
            return
        }
        if (entry.window != FILTERED_ROWS) open?.let(workspace::close)
        val spec = if (pack != null) {
            packSpec(pack, path, given, start, entry.targetNames)
        } else {
            WindowSpec(title, listOf(windowTab(title, path.toString(), prefill = given, start = start)), 0, automatic = true)
        }
        val shift = (workspace.windows.size % 8) * 24
        if (given.isEmpty() && !start) tableScope?.let { spec.prepare(session, it) }
        val columns = spec.tabs.getOrNull(spec.selected)?.shown?.columns?.size ?: 0
        val strip = if (spec.selector) 0 else (spec.tabs.sumOf { it.title.length * 7 + 26 } + title.length * 9 + 150).coerceAtMost(1100)
        val height = if (spec.tabs.getOrNull(spec.selected)?.shown?.log == true) 560.dp else 440.dp
        val kept = sizes[sizeKey(spec)]?.let { DpSize(it.width.dp, it.height.dp) }
        place(spec, DpOffset((16 + shift).dp, (16 + shift).dp), kept ?: DpSize(maxOf(760, columns * 120 + 60, strip).dp, height)).sized = kept != null
    }

    private fun packSpec(pack: Pack, path: MenuPath, arguments: Map<String, String>, start: Boolean = false, targetNames: Map<String, String> = emptyMap()): WindowSpec {
        val tabs = pack.window.tabs.filter { running?.within(it.since, it.until) != false }
            .map {
                if (MenuPath.parse(it.path) == path) windowTab(it.title, it.path, pack, arguments, start, targetNames)
                else windowTab(it.title, it.path, pack)
            }
        return WindowSpec(pack.window.title, withoutOwnLinks(tabs), tabs.indexOfFirst { it.path == path }, selector = pack.window.selector)
    }

    // a button that opens a table the window already holds as a tab gives way to the tab
    private fun withoutOwnLinks(tabs: List<WindowTab>): List<WindowTab> {
        val paths = tabs.map { it.path.toString() }.toSet()
        return tabs.map { tab ->
            val shown = tab.shown ?: return@map tab
            val kept = shown.links.filterNot { it.opensTable && it.path in paths }
            if (kept.size == shown.links.size) tab else WindowTab(tab.title, tab.path, shown.copy(links = kept), tab.labels, tab.form, tab.prefill, tab.recall, tab.start, tab.targetNames)
        }
    }

    // a link names the fields it fills by their labels in WinBox, which are the labels of the pack or the ones a property gets by its name
    private fun filled(path: MenuPath, fill: Map<String, String>): Map<String, String> {
        if (fill.isEmpty()) return emptyMap()
        val tab = windowTab("", path.toString())
        val request = tab.shown?.native?.query?.request
        val properties = request?.map { it.name } ?: (tab.form?.tabs.orEmpty().flatMap { it.properties } + tab.shown?.columns.orEmpty() + tab.labels.keys).distinct()
        return fill.mapNotNull { (title, value) ->
            val name = properties.singleOrNull { (tab.labels[it] ?: label(it)).equals(title, ignoreCase = true) }
                ?: request?.singleOrNull { it.name == title }?.name
            name?.let { it to value }
        }.toMap()
    }

    fun trail(window: WindowState): List<String> {
        val spec = specs[window.id] ?: return listOf(window.title)
        val shown = spec.tabs.getOrNull(spec.selected)
        val pack = packs.firstOrNull { it.window.title == spec.title && it.window.tabs.any { tab -> tab.path == shown?.path.toString() } }
        return (pack?.menu ?: listOf(spec.title)) + listOfNotNull(shown?.title?.takeIf { spec.tabs.size > 1 })
    }

    fun placeOf(path: MenuPath): List<String> {
        for (pack in packs) {
            val shown = pack.window.tabs.firstOrNull { MenuPath.parse(it.path) == path } ?: continue
            val trail = pack.menu + listOfNotNull(shown.title.takeIf { pack.window.tabs.size > 1 })
            if (trail.isNotEmpty()) return trail
        }
        return path.segments.map(::label)
    }

    // windows made of the descriptions of the router have no console path, so a tab is found by the names of its menu and of the tab itself
    fun packPath(menu: List<String>, tab: String): MenuPath? =
        packs.firstOrNull { it.menu == menu }?.window?.tabs?.firstOrNull { it.title == tab }?.path?.let(MenuPath::parse)

    fun tabs(entry: MenuEntry): List<PackTab> {
        val pack = owner(entry, MenuPath.parse(entry.path ?: return emptyList())) ?: return emptyList()
        return pack.window.tabs.filter { running?.within(it.since, it.until) != false }.takeIf { it.size > 1 }.orEmpty()
    }

    private fun owner(entry: MenuEntry, path: MenuPath): Pack? {
        val matches = owners[path] ?: return null
        return matches.firstOrNull { it.menu.lastOrNull() == entry.title } ?: matches.first()
    }

    internal val panelHost get() = parseAddress(address)?.host.orEmpty()
    internal val panelSession get() = base
    internal val isOpenWrt get() = base.device.platform == Platform.OpenWrt && !base.capabilities.offline

    internal fun panelPath(id: Long): String? {
        val spec = specs[id]
        return when {
            spec != null -> spec.tabs.getOrNull(spec.selected)?.path?.toString()
            id in items -> items[id]?.path?.toString()
            id in terminals -> "terminal"
            id == dashboardWindow -> "status/resource"
            id in logEntries -> "status/log"
            id in files -> "status/files"
            else -> null
        }
    }

    internal fun panelEntries(panel: OpenWrtPanel): List<MenuEntry> = flatten(menu.orEmpty()).flatMap { entry ->
        listOf(entry) + tabs(entry).filter { it.path != entry.path }.map { MenuEntry(it.title, it.path) }
    }.filter { entry ->
        val path = entry.path ?: return@filter false
        entry.page == null && (panels?.pageFor(path)?.path == panel.path || path in panel.configs)
    }.distinctBy { it.path }

    fun webPage(page: String): String {
        if (session.device.platform == Platform.SwOs) return swOsPage(address).orEmpty()
        val pages = panels ?: OpenWrtPanels(base.capabilities.encrypted, null, listOf(OpenWrtPanel("", page)))
        return pages.url(panelHost, page).orEmpty()
    }

    fun openJournal(title: String) {
        journalWindow = single(journalWindow, title, DpSize(760.dp, 360.dp))
    }

    fun openPrepare(title: String) {
        prepareWindow = single(prepareWindow, title, DpSize(640.dp, 440.dp))
    }

    fun openComparison(title: String): Comparison {
        val shift = (workspace.windows.size % 8) * 24
        return Comparison().also { comparisons[workspace.open(title, DpOffset((60 + shift).dp, (40 + shift).dp), DpSize(860.dp, 520.dp)).id] = it }
    }

    fun openLogEntry(entry: LogEntryWindow) {
        val shown = workspace.windows.firstOrNull { window -> logEntries[window.id]?.let { it.path == entry.path && it.row.first.id == entry.row.first.id } == true }
        if (shown != null) {
            workspace.bringToFront(shown)
            return
        }
        while (logEntries.size >= LOG_ENTRY_WINDOWS) {
            val oldest = logEntries.keys.min()
            workspace.close(workspace.windows.first { it.id == oldest })
        }
        val shift = (workspace.windows.size % 8) * 24
        logEntries[workspace.open(entry.title, DpOffset((90 + shift).dp, (50 + shift).dp), DpSize(640.dp, 460.dp)).id] = entry
    }

    fun showInLog(path: MenuPath, id: String) {
        val window = workspace.windows.firstOrNull { open -> specs[open.id]?.tabs?.any { it.path == path } == true }
        if (window == null) {
            open(MenuEntry("Log", path.toString()))
        } else {
            specs[window.id]?.let { spec -> spec.select(spec.tabs.indexOfFirst { it.path == path }, session, tableScope) }
            workspace.bringToFront(window)
        }
        logWindows.request = LogRequest(path, id)
    }

    private fun openFile(spec: FileSpec) {
        val open = workspace.windows.firstOrNull { window -> files[window.id]?.path == spec.path }
        if (open != null) {
            workspace.bringToFront(open)
            return
        }
        val shift = (workspace.windows.size % 8) * 24
        files[workspace.open(spec.name, DpOffset((70 + shift).dp, (30 + shift).dp), DpSize(900.dp, 600.dp)).id] = spec
    }

    private fun single(id: Long?, title: String, size: DpSize): Long {
        val open = workspace.windows.firstOrNull { it.id == id }
        if (open != null) {
            workspace.bringToFront(open)
            return open.id
        }
        return workspace.open(title, DpOffset(120.dp, 60.dp), size).id
    }

    fun openItem(title: String, path: MenuPath, id: String?, name: String? = null, prefill: Map<String, String> = emptyMap(), order: List<String> = emptyList(), listed: Map<String, String> = emptyMap()) {
        val open = workspace.windows.firstOrNull { window ->
            items[window.id]?.let { it.path == path && (id != null && it.id == id || name != null && it.name == name) } == true
        }
        if (open != null) {
            workspace.bringToFront(open)
            return
        }
        val tab = windowTab(title, path.toString())
        val shift = (workspace.windows.size % 8) * 24
        val kept = sizes["item|$path"]?.let { DpSize(it.width.dp, it.height.dp) }
        val window = workspace.open(title, DpOffset((80 + shift).dp, (40 + shift).dp), kept ?: DpSize(720.dp, 540.dp))
        window.sized = kept != null
        window.shown = false
        items[window.id] = ItemSpec(title, path, id, tab.shown, tab.form, tab.labels, name, prefill, order, listed)
    }

    suspend fun expand(spec: WindowSpec) {
        if (!spec.automatic) {
            val tabs = spec.tabs
            val paths = tabs.map { it.path }
            val lacking = if (tabs.size > 1) lacking(paths) else emptySet()
            val added = beside(paths - lacking).map { windowTab(label(it.segments.last()), it.toString()) }
            if (spec.tabs !== tabs || lacking.isEmpty() && added.isEmpty()) return
            val shown = tabs.getOrNull(spec.selected) ?: return
            val kept = tabs.filter { it == shown || it.path !in lacking }
            spec.tabs = kept + added
            spec.selected = kept.indexOf(shown)
            return
        }
        if (!spec.automatic || spec.tabs.size != 1) return
        val first = spec.tabs.single()
        val own = describedOrNull(first.path) ?: return
        val around = first.path.parent?.takeIf { it.segments.size >= 2 }?.let { directory ->
            describedOrNull(directory)?.takeIf { it.kind == NodeKind.Directory }?.children?.map(directory::child)
        }.orEmpty()
        val packed = packs.flatMap { pack -> pack.window.tabs.map { it.path } }.toSet()
        val found = coroutineScope {
            (own.children.map(first.path::child) + around).filter { it != first.path && it.toString() !in packed }
                .map { path -> async { path.takeIf { describedOrNull(it)?.kind.let { kind -> kind == NodeKind.List || kind == NodeKind.Settings } } } }
                .awaitAll().filterNotNull()
        }
        val head = if (around.isEmpty()) first else windowTab(label(first.path.segments.last()), first.path.toString(), prefill = first.prefill, targetNames = first.targetNames)
        if (head !== first) spec.filters.remove(first)?.let { spec.filters[head] = it }
        val tabs = (if (own.kind == NodeKind.Directory) emptyList() else listOf(head)) + found.map { windowTab(label(it.segments.last()), it.toString()) }
        if (tabs.isNotEmpty()) spec.tabs = tabs
    }

    private suspend fun beside(tabs: List<MenuPath>): List<MenuPath> {
        if (!grows) return emptyList()
        val root = rootOf(tabs) ?: return emptyList()
        if (root.segments.firstOrNull() == NATIVE_PATHS) return emptyList()
        val children = describedOrNull(root)?.children ?: return emptyList()
        val known = claimed(menu.orEmpty())
        return coroutineScope {
            children.map(root::child).filter { it !in tabs && !known.covers(it) && !hides(it) }
                .map { path -> async { path.takeIf { describedOrNull(it)?.kind.let { kind -> kind == NodeKind.List || kind == NodeKind.Settings } } } }
                .awaitAll().filterNotNull()
        }
    }

    private fun rootOf(tabs: List<MenuPath>): MenuPath? {
        if (tabs.size == 1) return tabs.single()
        val shared = tabs.map { it.segments }.reduceOrNull { left, right -> left.zip(right).takeWhile { (a, b) -> a == b }.map { it.first } }.orEmpty()
        return shared.takeIf { it.isNotEmpty() }?.let(::MenuPath)
    }

    private fun claimed(entries: List<MenuEntry>): Set<String> = buildSet {
        for (pack in packs) {
            for (tab in pack.window.tabs) add(tab.path)
            for ((path, shown) in pack.paths) {
                add(path)
                for (link in shown.links) add(link.path)
                shown.open?.paths?.values?.let(::addAll)
            }
        }
        for (entry in flatten(entries)) entry.path?.let(::add)
    }

    private fun Set<String>.covers(path: MenuPath) = path.toString().let { name -> any { it == name || it.startsWith("$name/") } }

    private fun hides(path: MenuPath) = path.toString().let { name -> hidden.any { name == it || name.startsWith("$it/") } }

    private suspend fun describedOrNull(path: MenuPath) = try {
        session.outline(path)
    } catch (e: DeviceException) {
        null
    }

    private suspend fun lacking(paths: List<MenuPath>): Set<MenuPath> = coroutineScope {
        val parents = if (session.capabilities.menuContents) {
            paths.mapNotNull { it.parent }.distinct().filterNot { it.segments.firstOrNull() == NATIVE_PATHS }
        } else emptyList()
        val listed = parents.associateWith { parent -> async { describedOrNull(parent)?.let { it.children + it.commands } } }
        paths.map { path ->
            async {
                path.takeIf {
                    path.parent?.let { listed[it]?.await() }?.contains(path.segments.last()) != true && try {
                        !session.has(path)
                    } catch (e: DeviceException) {
                        false
                    }
                }
            }
        }.awaitAll().filterNotNull().toSet()
    }

    internal fun windowTab(title: String, path: String, owner: Pack? = null, prefill: Map<String, String> = emptyMap(), start: Boolean = false, targetNames: Map<String, String> = emptyMap()): WindowTab {
        val pack = owner?.takeIf { path in it.paths } ?: packs.firstOrNull { path in it.paths }
        val shown = pack?.paths?.get(path)
        return WindowTab(title, MenuPath.parse(path), shown, pack?.labels.orEmpty() + owner?.labels.orEmpty() + shown?.labels.orEmpty(), shown?.form?.let { pack.forms[it] }, prefill, recall, start, targetNames)
    }

    fun place(spec: WindowSpec, position: DpOffset, size: DpSize): WindowState =
        workspace.open(spec.title, position, size).also {
            specs[it.id] = spec
            it.shown = false
        }

    // a twin of a window of a table or a tool with a state of its own: a second Ping goes to an address of its own and does not start by itself
    fun copy(window: WindowState) {
        val spec = specs[window.id] ?: return
        val tabs = spec.tabs.map { if (it.start) WindowTab(it.title, it.path, it.shown, it.labels, it.form, it.prefill, it.recall, targetNames = it.targetNames) else it }
        place(WindowSpec(spec.title, tabs, spec.selected, spec.automatic, spec.selector), window.position + DpOffset(24.dp, 24.dp), window.size).sized = window.sized
    }

    suspend fun keepLayout() {
        if (!restored) {
            routerFiles.opened(router)
            sizes = readSizes()
            keptSizes = sizes
            snapshotFlow { menu }.first { it != null }
            readWorkspaces()
            restoreLayout()
            restored = true
        }
        snapshotFlow { layout() to resized() }.drop(1).collectLatest { (layout, given) ->
            // a window closed before the wait is over leaves its size all the same
            sizes = sizes + given
            delay(500)
            if (!switching) saveLayout(layout)
            if (sizes != keptSizes) {
                keptSizes = sizes
                storage.keep(sizesFile, json.encodeToString(sizesSerializer, sizes))
            }
        }
    }

    private fun sizeKey(spec: WindowSpec) = "${spec.title}|${spec.tabs.firstOrNull()?.path}"

    private fun resized(): Map<String, SavedSize> = workspace.windows.filter { it.sized }.mapNotNull { window ->
        if (specs[window.id]?.tabs?.any { it.samples != null } == true) return@mapNotNull null
        (specs[window.id]?.let(::sizeKey) ?: items[window.id]?.let { "item|${it.path}" })?.let { it to SavedSize(window.size.width.value, window.size.height.value) }
    }.toMap()

    private suspend fun readSizes(): Map<String, SavedSize> = storage.read(sizesFile)?.let { text ->
        try {
            json.decodeFromString(sizesSerializer, text)
        } catch (e: IllegalArgumentException) {
            null
        }
    }.orEmpty()

    suspend fun showWorkspace(name: String) {
        if (name == workspaceName) return
        switching = true
        try {
            saveLayout(layout())
            for (window in workspace.windows.toList()) workspace.close(window)
            changeWorkspaces { saved -> SavedWorkspaces(name, if (name.isEmpty() || name in saved.layouts) saved.layouts else saved.layouts + (name to emptyList())) }
            restoreLayout()
        } finally {
            switching = false
        }
    }

    suspend fun copyWorkspace(name: String) {
        if (name == workspaceName || name in workspaceNames) return
        val layout = layout()
        saveLayout(layout)
        changeWorkspaces { SavedWorkspaces(name, it.layouts + (name to layout)) }
    }

    suspend fun renameWorkspace(name: String) {
        val old = workspaceName.takeIf { it.isNotEmpty() } ?: return
        if (name == old || name in workspaceNames) return
        changeWorkspaces { SavedWorkspaces(name, it.layouts - old + (name to layout())) }
    }

    suspend fun removeWorkspace() {
        val name = workspaceName.takeIf { it.isNotEmpty() } ?: return
        switching = true
        try {
            for (window in workspace.windows.toList()) workspace.close(window)
            changeWorkspaces { SavedWorkspaces("", it.layouts - name) }
            restoreLayout()
        } finally {
            switching = false
        }
    }

    private suspend fun saveLayout(layout: List<SavedWindow>) {
        if (workspaceName.isEmpty()) {
            storage.keep(layoutFile, json.encodeToString(layoutSerializer, layout))
        } else {
            changeWorkspaces { SavedWorkspaces(workspaceName, it.layouts + (workspaceName to layout)) }
        }
    }

    private suspend fun restoreLayout() {
        val saved = if (workspaceName.isNotEmpty()) {
            workspaces().layouts[workspaceName].orEmpty()
        } else {
            val text = storage.read(layoutFile) ?: return
            try {
                json.decodeFromString(layoutSerializer, text)
            } catch (e: IllegalArgumentException) {
                // a layout from an older build or a cut file: the router opens with an empty workspace
                emptyList()
            }
        }
        // a window still open, as one a close guard kept, stands for one saved window. A window saved twice at one place comes back once
        val open = workspace.windows.toMutableList()
        for (window in saved.distinct()) restore(window, open)
    }

    private suspend fun workspaces(): SavedWorkspaces = storage.read(workspacesFile)?.let { text ->
        try {
            json.decodeFromString(SavedWorkspaces.serializer(), text)
        } catch (e: IllegalArgumentException) {
            null
        }
    } ?: SavedWorkspaces()

    private suspend fun readWorkspaces() {
        val saved = workspaces()
        workspaceNames = saved.layouts.keys.sorted()
        workspaceName = saved.current.takeIf { it in saved.layouts }.orEmpty()
    }

    private suspend fun writeWorkspaces(saved: SavedWorkspaces) {
        storage.keep(workspacesFile, json.encodeToString(SavedWorkspaces.serializer(), saved))
        workspaceNames = saved.layouts.keys.sorted()
        workspaceName = saved.current
    }

    // another copy of the app, or the records of another device, may have changed the file since this one read it
    private suspend fun changeWorkspaces(change: (SavedWorkspaces) -> SavedWorkspaces) = routerFiles.change { writeWorkspaces(change(workspaces())) }

    suspend fun readTunnels() {
        savedTunnels = storage.read(tunnelsFile)?.let { text ->
            try {
                json.decodeFromString(tunnelsSerializer, text)
            } catch (e: IllegalArgumentException) {
                null
            }
        }.orEmpty()
    }

    // another copy of the app, or the records of another device, may have kept or forgotten a tunnel of the same router since this one
    // read them
    suspend fun keepTunnel(tunnel: SavedTunnel) = changeTunnels { listOf(tunnel) + (it - tunnel) }

    suspend fun forgetTunnel(tunnel: SavedTunnel) = changeTunnels { it - tunnel }

    private suspend fun changeTunnels(change: (List<SavedTunnel>) -> List<SavedTunnel>) = routerFiles.change {
        readTunnels()
        writeTunnels(change(savedTunnels))
    }

    private suspend fun writeTunnels(tunnels: List<SavedTunnel>) {
        savedTunnels = tunnels
        storage.keep(tunnelsFile, json.encodeToString(tunnelsSerializer, tunnels))
    }

    private fun restore(saved: SavedWindow, open: MutableList<WindowState>) {
        if (restoreContainers(saved)) return
        // a window of the WinBox port may bear the title of a pack of the app, as CAPsMAN bears that of the pack for RouterOS 6
        val owner = packs.firstOrNull { pack -> pack.window.title == saved.title && pack.window.tabs.any { tab -> saved.tabs.any { it.path == tab.path } } }
        val peers = "network/wireguard_*"
        val oldWireguard = owner != null && owner.window.tabs.any { it.path == peers } &&
            saved.tabs.map { it.path } == listOf("network/interface", "status/wireguard")
        val tabs = if (oldWireguard) {
            withoutOwnLinks(owner.window.tabs.map { windowTab(it.title, it.path, owner) })
        } else {
            withoutOwnLinks(saved.tabs.map { windowTab(it.title, it.path, owner) })
        }
        if (tabs.isEmpty()) return
        val paths = tabs.map { it.path }
        val twin = open.firstOrNull { window -> specs[window.id]?.let { it.title == saved.title && it.tabs.map(WindowTab::path) == paths } == true }
        if (twin != null) {
            open -= twin
            return
        }
        val selected = if (oldWireguard && saved.selected == 1) tabs.indexOfFirst { it.path.toString() == peers } else saved.selected
        val spec = WindowSpec(saved.title, tabs, selected.coerceIn(tabs.indices), automatic = owner == null, selector = owner?.window?.selector == true)
        val window = place(spec, DpOffset(saved.x.dp, saved.y.dp), DpSize(saved.width.dp, saved.height.dp))
        window.maximized = saved.maximized
        if (saved.minimized) workspace.minimize(window)
    }

    private fun layout(): List<SavedWindow> = workspace.windows.mapNotNull { window ->
        val spec = specs[window.id] ?: return@mapNotNull containersLayout(window)
        if (spec.tabs.any { it.samples != null }) return@mapNotNull null
        SavedWindow(
            spec.title,
            spec.tabs.map { SavedTab(it.title, it.path.toString()) },
            spec.selected,
            window.position.x.value,
            window.position.y.value,
            window.size.width.value,
            window.size.height.value,
            window.maximized,
            window.minimized,
        )
    }

    private var loaded = false
    private var cut = false
    private var reading: Job? = null
    private val reloading = Mutex()
    internal var changedVersion by mutableStateOf<String?>(null)
        private set

    // the menu is read once for a tab, so a return from the tab of another router finds the windows as they were left
    // and asks the router nothing; a read cut short by the link, or by the tab let go meanwhile, is made again. The warming goes
    // after the menu and the windows, and a return to the tab goes on with it from the cache
    suspend fun openMenu() {
        if (changedVersion != null || reloading.isLocked) return
        if (!loaded) readAnew()
        if (loaded) menuWork { warm() }
    }

    private suspend fun menuWork(block: suspend () -> Unit) = coroutineScope {
        val job = currentCoroutineContext()[Job]
        reading = job
        try {
            block()
        } finally {
            if (reading == job) reading = null
        }
    }

    private suspend fun readAnew() {
        loaded = false
        cut = false
        loadMenu()
        loaded = !cut
    }

    suspend fun loadMenu() {
        stage = Stage.Menu
        val start = TimeSource.Monotonic.markNow()
        var current: Stage = Stage.Menu
        var since = start
        var descriptions = 0L
        var checking = 0L
        fun enter(next: Stage) {
            val now = TimeSource.Monotonic.markNow()
            val elapsed = (now - since).inWholeNanoseconds
            when (current) {
                is Stage.Descriptions -> descriptions += elapsed
                is Stage.Checking -> checking += elapsed
                else -> Unit
            }
            since = now
            current = next
            stage = next
        }
        try {
            menuWork { withContext(Stages(::enter)) { readMenu() } }
        } finally {
            enter(Stage.Menu)
            recall.menuMs = start.elapsedNow().inWholeMilliseconds
            recall.descriptionsMs = descriptions.takeIf { it > 0 }?.div(1_000_000)
            recall.checkingMs = checking.takeIf { it > 0 }?.div(1_000_000)
            stage = null
        }
    }

    // the schemas of the windows of the menu are asked right after the login, once for a version of RouterOS and its packages, as WinBox takes
    // its descriptions at the first login to a version: a window then opens at once from the cache of the version. A schema keeps the console
    // of the router busy, which held a MIPS router at 92 %, so after each one the warming rests four times as long as it took: it takes at
    // most a fifth of the console, and a window opened meanwhile does not wait behind it
    private suspend fun warm() {
        if (!grows || !session.warmable) return
        val device = base.device
        val warmed = "warmed-" + "${device.version} ${device.architecture} ${device.packages.sorted().joinToString(" ")}".map { if (it.isLetterOrDigit() || it in ".-_") it else '_' }.joinToString("") + ".txt"
        if (storage.read(warmed) != null) return
        val paths = flatten(menu.orEmpty()).mapNotNull { it.path }.distinct().map(MenuPath::parse).filter { !session.nativeStands(it) }
        try {
            paths.forEachIndexed { at, path ->
                stage = Stage.Warming(at + 1, paths.size)
                val began = TimeSource.Monotonic.markNow()
                try {
                    session.describe(path)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // a schema the router does not give is asked again when its window opens, and shows its error there
                    if ((e as? DeviceException)?.category == ErrorCategory.ConnectionLost) return
                }
                delay(began.elapsedNow() * WARM_REST)
            }
        } finally {
            stage = null
        }
        storage.keep(warmed, device.version)
    }

    private suspend fun readMenu() {
        recall.clear()
        own = false
        view = storage.read(viewFile)?.let { name -> MenuView.entries.firstOrNull { it.name == name } } ?: MenuView.WinBox
        viewProblem = null
        if (view == MenuView.RouterOs && base.device.platform == Platform.OpenWrt) {
            session = layer
            plainPacks = layer.windows(shown(Platform.RouterOs))
            loadMenu(bundledMenu(Platform.RouterOs))
            return
        }
        session = base
        // a menu read without the router's words stays in the words of the packs
        words = try {
            base.words(storage)
        } catch (e: DeviceException) {
            emptyMap()
        }
        val native = if (view == MenuView.Native) {
            try {
                base.nativeMenu()
            } catch (e: DeviceException) {
                viewProblem = e.message
                null
            }
        } else {
            null
        }
        if (native == null) {
            view = MenuView.WinBox
            if (ownMenu()) return
        }
        plainPacks = shown(base.device.platform).map { it.worded(words) }
        if (native == null) {
            loadMenu(bundledMenu(base.device.platform).worded(words))
            return
        }
        plainPacks = plainPacks + native.packs.filter { own -> plainPacks.none { it.menu == own.menu } }
        loadMenu(native.menu, native = true)
    }

    // with the forms from the descriptions the menu is the router's own, each entry a window of its descriptions placed by their priority as WinBox places
    // them, beside the windows of the app the descriptions have not, as New Terminal; the console is asked nothing for it
    private suspend fun ownMenu(): Boolean {
        if (base.device.platform != Platform.RouterOs || !base.ownWindows()) return false
        val load = ++loads
        fun apps(entries: List<MenuEntry>): List<MenuEntry> = entries.mapNotNull { entry ->
            when {
                running?.within(entry.since, entry.until) == false || lacksPackage(entry.requires) -> null
                entry.items.isNotEmpty() -> apps(entry.items).takeIf { it.isNotEmpty() }?.let { MenuEntry(entry.title, entry.path, it, entry.requires, prio = entry.prio, icon = entry.icon) }
                entry.window != null && entry.path == null || entry.window in OWN_WINDOWS -> entry
                else -> null
            }
        }
        fun show(made: List<Pack>) {
            own = true
            hidden = emptyList()
            plainPacks = made
            respec(made)
            menu = withPacks(apps(bundledMenu(Platform.RouterOs).items), made.filterNot { it.hidden })
        }
        val caller = currentCoroutineContext().minusKey(Job)
        val ready = ReadyWindows { packs ->
            withContext(caller) {
                if (load == loads && menu == null) show(packs)
            }
        }
        val made = try {
            withContext(Dispatchers.Default + ready) { base.packs(storage) }
        } catch (e: DeviceException) {
            if (load != loads) return true
            cut = true
            return false
        }
        if (load != loads) return true
        if (made.isEmpty()) return false
        show(made)
        return true
    }

    // the menu and the tab of a window of the WinBox port, for the lines of the journal
    fun nativeTitle(path: MenuPath): String? = path.takeIf { it.segments.firstOrNull() == NATIVE_PATHS }?.toString()?.let { key ->
        plainPacks.firstNotNullOfOrNull { pack -> pack.window.tabs.firstOrNull { it.path == key }?.let { tab -> (pack.menu + tab.title).distinct().joinToString(" > ") } }
    }

    // the windows open before the router's packs came take them
    private fun respec(made: List<Pack>, partial: Boolean = false) {
        if (!partial) recall.sources = buildMap {
            for (pack in made) for (tab in pack.window.tabs) {
                if (tab.path.startsWith("native/")) {
                    val path = relatedPath(tab.path)
                    if (path != tab.path) put(path, tab.path)
                }
            }
        }
        if (specs.isEmpty()) return
        val windows = arranged(made)
        for ((id, spec) in specs.entries.toList()) {
            val shown = spec.tabs.getOrNull(spec.selected) ?: continue
            val path = shown.path.toString()
            val pack = windows.firstOrNull { pack ->
                pack.window.title == spec.title && pack.window.tabs.any { it.path == path && running?.within(it.since, it.until) != false }
            }
            if (partial && pack == null) continue
            spec.stopReading()
            specs[id] = when {
                pack != null -> packSpec(pack, shown.path, shown.prefill, targetNames = shown.targetNames)
                spec.automatic -> WindowSpec(spec.title, spec.tabs.map { windowTab(it.title, it.path.toString(), prefill = it.prefill, targetNames = it.targetNames) }, spec.selected, automatic = true)
                else -> continue
            }.also { it.keepFilters(spec) }
        }
    }

    private val sectionsFile by lazy {
        val device = base.device
        if (device.platform != Platform.RouterOs || running?.major != 6 || base.capabilities.menuContents) null else {
            val key = listOf(address, device.id, device.identity, device.version, device.architecture, device.board,
                device.packages.sorted(), device.policies.sorted(), login?.user, login?.protocol)
            "sections-${recordId(key.joinToString("\n"))}.txt"
        }
    }

    suspend fun reloadStructure() {
        if (!reloading.tryLock()) return
        try {
            reading?.cancelAndJoin()
            loaded = false
            cut = false
            base.forgetStructure()
            sectionsFile?.let { storage.keep(it, "") }
            specs.values.forEach { it.stopReading() }
            recall.clear()
            recall.revision++
            checkVersion()
            if (changedVersion != null) return
            readAnew()
        } finally {
            reloading.unlock()
        }
    }

    internal suspend fun checkVersion() {
        if (base.device.platform != Platform.RouterOs || base.capabilities.offline || running == null) return
        val version = try {
            base.get(MenuPath.parse("system/resource"), null, listOf("version"))?.get("version")
        } catch (e: DeviceException) {
            return
        } ?: return
        val current = RouterOsVersion.parse(version) ?: return
        changedVersion = version.takeIf { current != running }
    }

    var routerUpdate by mutableStateOf<String?>(null)
        private set

    var routerInstalled by mutableStateOf<String?>(null)
        private set

    private val update = MenuPath.parse("system/package/update")

    // the router's word on versions changes in this window, so the card in the toolbar asks again as the window comes and goes
    val updating: Boolean get() = workspace.windows.any { window -> specs[window.id]?.tabs?.any { it.path == update } == true }

    // the router tells what it found on its last check; a user who cannot read that state has nothing to be told
    suspend fun checkRouterUpdate() {
        if (base.device.platform != Platform.RouterOs) return
        val state = try {
            base.watchSettings(update).firstOrNull()
        } catch (e: DeviceException) {
            return
        } ?: return
        val installed = state["installed-version"] ?: return
        val version = RouterOsVersion.parse(installed) ?: return
        if (running != null && version != running) checkVersion()
        val latest = state["latest-version"] ?: return
        routerInstalled = installed
        routerUpdate = RouterOsVersion.newer(installed, latest)
    }

    fun openUpdate() = open(MenuEntry("Check For Updates", update.toString()))

    // the box of the mode of WinBox turned while connected: the windows of the other mode come back as that mode left them
    suspend fun winBoxMode(on: Boolean) {
        val before = winBox
        winBox = on
        base.winBoxMode(on)
        if (before == null || before == on) return
        val crossing = if (on) base.device.platform == Platform.RouterOs && base.ownWindows() else own
        if (!crossing) return
        switching = true
        try {
            saveLayout(layout())
            restored = false
            for (window in workspace.windows.toList()) workspace.close(window)
            menu = null
            readAnew()
            readWorkspaces()
            restoreLayout()
            restored = true
        } finally {
            switching = false
        }
    }

    suspend fun changeView(view: MenuView) {
        val crossing = (view == MenuView.RouterOs) != (this.view == MenuView.RouterOs)
        switching = true
        try {
            if (crossing) {
                saveLayout(layout())
                restored = false
                for (window in workspace.windows.toList()) workspace.close(window)
            }
            storage.keep(viewFile, view.name)
            menu = null
            readAnew()
            if (crossing) {
                readWorkspaces()
                restoreLayout()
                restored = true
            }
        } finally {
            switching = false
        }
    }

    private fun shown(platform: Platform) = bundled.filter { it.platform == platform.packName && running?.within(it.since, it.until) != false }

    private fun arranged(packs: List<Pack>) = if (tablesAsTabs()) packs.map(Pack::withTablesAsTabs) else packs + packs.mapNotNull(Pack::tablesWindow)

    suspend fun loadMenu(source: Menu, native: Boolean = false) {
        val load = ++loads
        val entries = if (session.device.platform == Platform.SwOs && swOsPage(address) != null) {
            source.items + MenuEntry("SwOS Web", page = "")
        } else source.items
        hidden = source.hidden
        fun supported(entry: MenuEntry) = running?.within(entry.since, entry.until) != false &&
            (entry.window != "telnet" || session.ssh != null) && !lacksPackage(entry.requires)
        val paths = flatten(entries).filter(::supported).mapNotNull { it.path?.let(MenuPath::parse) }.distinct()
        val parents = if (session.capabilities.menuContents) paths.mapNotNull { it.parent }.distinct() else emptyList()
        val counted = Mutex()
        var checked = 0
        val known = coroutineScope {
            parents.map { parent ->
                async {
                    val found = try {
                        session.outline(parent).let { (it.children + it.commands).toSet() }
                    } catch (e: DeviceException) {
                        if (e.category == ErrorCategory.MissingItem) emptySet() else null
                    }
                    counted.withLock { reportStage(Stage.Checking(++checked, parents.size)) }
                    parent to found
                }
            }.awaitAll().toMap()
        }

        val lacking = mutableSetOf<MenuPath>()
        fun visible(entry: MenuEntry): MenuEntry? {
            if (!supported(entry)) return null
            if (entry.items.isNotEmpty()) {
                val children = entry.items.mapNotNull(::visible)
                return if (children.isEmpty()) null else MenuEntry(entry.title, entry.path, children, entry.requires, prio = entry.prio, icon = entry.icon)
            }
            if (entry.page != null || entry.window != null && entry.path == null) return entry
            val path = entry.path?.let(MenuPath::parse) ?: return null
            val siblings = path.parent?.let { known[it] } ?: return entry.takeIf { path !in lacking }
            return entry.takeIf { path.segments.last() in siblings }
        }
        suspend fun available(path: MenuPath) = try {
            session.has(path)
        } catch (e: DeviceException) {
            null
        }
        if (load != loads) return
        if (!native && base.device.platform == Platform.RouterOs && !session.capabilities.menuContents) {
            // leave the other consoles free for a window opened while the router checks the bundled menu
            if (menu == null) menu = entries.mapNotNull(::visible)
            val file = sectionsFile
            val now = Clock.System.now().epochSeconds
            val cached = file?.let { storage.peek(it) }?.lines().orEmpty()
            val checkedAt = cached.firstOrNull()?.toLongOrNull()?.takeIf { now - it in 0L until 600L }
            val confirmed = if (checkedAt == null) mutableSetOf() else cached.drop(1).toMutableSet()
            val before = confirmed.size
            val pending = paths.filterNot { it.toString() in confirmed }
            for ((index, path) in pending.withIndex()) {
                if (load != loads) return
                val began = TimeSource.Monotonic.markNow()
                when (available(path)) {
                    true -> confirmed += path.toString()
                    false -> lacking += path
                    null -> Unit
                }
                if (load != loads) return
                reportStage(Stage.Checking(index + 1, pending.size))
                if (file != null && index < pending.lastIndex) delay(minOf(began.elapsedNow() * WARM_REST, 80.milliseconds))
            }
            if (file != null && load == loads && confirmed.size > before) {
                storage.keep(file, (listOf(checkedAt ?: now) + confirmed).joinToString("\n"))
            }
        } else {
            lacking += coroutineScope {
                paths.filter { path -> path.parent?.let { known[it] } == null }.map { path ->
                    async { path.takeIf { available(it) == false } }
                }.awaitAll().filterNotNull()
            }
        }
        val windowed = packs.filter { pack -> pack.window.tabs.any { MenuPath.parse(it.path) in paths } }.flatMap { pack -> pack.window.tabs.map { MenuPath.parse(it.path) } }
        val named = flatten(entries).mapNotNull { it.path?.substringBefore('/') }.toSet() + windowed.map { it.segments.first() } + source.hidden
        val extra = if (native) emptyList() else describedOrNull(MenuPath.Root)?.children.orEmpty().filter { it !in named }.map { MenuEntry(label(it), it) }
        val offered = entries.mapNotNull(::visible)
        val shown = if (native || !grows) offered else withNew(offered, claimed(entries))
        if (load != loads) return
        menu = shown + apart(extra)
        if (isOpenWrt) {
            val available = try {
                base.openWrtPanels()
            } catch (e: DeviceException) {
                if (load == loads) viewProblem = e.message
                null
            }
            if (load != loads) return
            panels = available
        }
        if (native) return

        val initial = plainPacks
        val made = try {
            if (grows) {
                val caller = currentCoroutineContext().minusKey(Job)
                val ready = ReadyWindows { partial ->
                    withContext(caller) {
                        if (load == loads) {
                            plainPacks = initial.filter { pack -> partial.none { it.menu == pack.menu } } + partial
                            respec(partial, partial = true)
                        }
                    }
                }
                withContext(Dispatchers.Default + ready) { session.packs(storage) }
            } else session.packs(storage)
        } catch (e: DeviceException) {
            // a lost connection shows in the link strip, and the menu stays without them
            cut = true
            return
        }
        if (made.isEmpty() || load != loads) return
        val own = made.filter { pack -> initial.none { it.menu == pack.menu || it.window.tabs.any { tab -> tab.path == pack.window.tabs.firstOrNull()?.path } } }
        plainPacks = if (grows) initial.filter { pack -> made.none { it.menu == pack.menu } } + made else initial + own
        respec(made)
        val configs = own.flatMap { pack -> pack.window.tabs.map { it.path.substringBefore('/') } }.toSet()
        val moved = movedInto(made)
        val wired = rewired(shown.filterNot { it.items.isEmpty() && it.title in moved }, null, own)
        val listed = flatten(wired).mapNotNull { it.path }.toSet()
        menu = withPacks(wired, own.filter { it.window.tabs.firstOrNull()?.path !in listed && !it.hidden }) + apart(extra.filter { it.path !in configs })
    }

    // /cmr stands in every RouterOS for its client, so the path of an entry does not tell whether the package it needs is installed
    private fun lacksPackage(requires: String?): Boolean {
        val name = requires?.removeSuffix(" package")?.takeIf { it != requires } ?: return false
        return base.device.platform == Platform.RouterOs && name !in base.device.packages
    }

    // the router's description may put an entry of the bundled top level into a group, as CAPsMAN under Wireless, and it stands only there;
    // a window its buttons open, as CAPs Scanner, stands under it and makes no group of it
    private fun movedInto(made: List<Pack>): Set<String> {
        val places = made.filterNot { it.hidden }.map { it.menu }
        val groups = places.filter { it.size > 1 }.flatMap { it.dropLast(1) }.toSet()
        return places.filter { it.size > 1 }.map { it.last() }.toSet() - places.filter { it.size == 1 }.map { it.first() }.toSet() - groups
    }

    // an entry of the bundled menu whose window the router describes as tables of the object model opens that window
    private fun rewired(entries: List<MenuEntry>, group: String?, own: List<Pack>): List<MenuEntry> = entries.map { entry ->
        val pack = own.firstOrNull { it.menu == listOfNotNull(group, entry.title) }?.takeIf { it.window.tabs.firstOrNull()?.path?.startsWith("$NATIVE_PATHS/") == true }
        when {
            entry.items.isNotEmpty() -> MenuEntry(entry.title, entry.path, rewired(entry.items, entry.title, own), entry.requires, entry.window, entry.since, entry.until, entry.page, entry.arguments, entry.prio, icon = entry.icon)
            pack != null && entry.path != null -> MenuEntry(entry.title, pack.window.tabs.first().path, entry.items, entry.requires, entry.window, entry.since, entry.until, entry.page, entry.arguments, entry.prio, icon = entry.icon)
            else -> entry
        }
    }

    // RouterOS has top-level menus that WinBox shows nowhere, such as /suggestion
    private fun apart(found: List<MenuEntry>) =
        if (found.isEmpty() || base.device.platform != Platform.RouterOs) found else listOf(MenuEntry("More", items = found))

    private suspend fun withNew(groups: List<MenuEntry>, known: Set<String>): List<MenuEntry> {
        val windows = packs.mapNotNull { pack -> rootOf(pack.window.tabs.map { MenuPath.parse(it.path) }) }.toSet()
        return coroutineScope {
            groups.map { group ->
                async {
                    val directory = directoryOf(group)?.takeIf { it !in windows } ?: return@async group
                    val found = describedOrNull(directory)?.children.orEmpty().map(directory::child).filter { !known.covers(it) && !hides(it) }
                        .map { path -> async { path.takeIf { holdsWindow(it) } } }.awaitAll().filterNotNull()
                    if (found.isEmpty()) group else MenuEntry(group.title, group.path, group.items.withEntries(found.map { MenuEntry(label(it.segments.last()), it.toString()) }), group.requires, prio = group.prio, icon = group.icon)
                }
            }.awaitAll()
        }
    }

    private fun directoryOf(group: MenuEntry): MenuPath? {
        val firsts = flatten(group.items).mapNotNull { it.path?.let(MenuPath::parse)?.segments?.firstOrNull() }
        val top = firsts.groupingBy { it }.eachCount().maxByOrNull { it.value } ?: return null
        return MenuPath(listOf(top.key)).takeIf { top.value * 2 > firsts.size }
    }

    private suspend fun holdsWindow(path: MenuPath): Boolean {
        val schema = describedOrNull(path) ?: return false
        fun shows(kind: NodeKind?) = kind == NodeKind.List || kind == NodeKind.Settings
        return when (schema.kind) {
            NodeKind.List, NodeKind.Settings -> true
            NodeKind.Command -> false
            NodeKind.Directory -> coroutineScope { schema.children.map { child -> async { shows(describedOrNull(path.child(child))?.kind) } }.awaitAll().any { it } }
        }
    }

    private fun List<MenuEntry>.withEntries(added: List<MenuEntry>): List<MenuEntry> = added.fold(this) { items, entry ->
        val at = items.indexOfFirst { it.title > entry.title }
        if (at < 0) items + entry else items.take(at) + entry + items.drop(at)
    }

    // the icon of a title in the router's words is the one of the title the pack has
    private fun english(title: String): String? = words.entries.firstOrNull { it.value == title }?.key

    private fun withPacks(entries: List<MenuEntry>, own: List<Pack>): List<MenuEntry> {
        val (alone, grouped) = own.partition { pack -> pack.menu.size == 1 && entries.none { it.title == pack.menu.first() } }
        val added = grouped.groupBy({ it.menu.first() }, { MenuEntry(it.menu.last(), it.window.tabs.first().path, icon = english(it.menu.last())) }).mapValues { (_, items) -> items.sortedBy { it.title } }
        val grown = entries.map { entry ->
            val more = added[entry.title] ?: return@map entry
            // a window of the top level that gets a group, as Wireless with CAPsMAN, stands in that group under its own title
            if (entry.items.isEmpty() && entry.path != null) {
                val own = MenuEntry(entry.title, entry.path, requires = entry.requires, window = entry.window, page = entry.page, arguments = entry.arguments, icon = entry.icon)
                MenuEntry(entry.title, items = (more + own).sortedBy { it.title }, since = entry.since, until = entry.until, prio = entry.prio, icon = entry.icon)
            } else {
                MenuEntry(entry.title, entry.path, entry.items + more, entry.requires, entry.window, entry.since, entry.until, prio = entry.prio, icon = entry.icon)
            }
        }
        val groups = added.filterKeys { group -> entries.none { it.title == group } }.map { (group, items) ->
            MenuEntry(group, items = items, prio = grouped.filter { it.menu.first() == group }.mapNotNull { it.prio }.minOrNull(), icon = english(group))
        }
        return (groups + alone.map { MenuEntry(it.menu.first(), it.window.tabs.first().path, prio = it.prio, icon = english(it.menu.first())) }).fold(grown) { menu, entry -> menu.placed(entry) }
    }

    // WinBox sorts the top level by the priority the router's descriptions give, and by title among equals
    private fun List<MenuEntry>.placed(entry: MenuEntry): List<MenuEntry> {
        val prio = entry.prio ?: DEFAULT_MENU_PRIO
        val at = indexOfFirst { other -> (other.prio ?: DEFAULT_MENU_PRIO).let { it > prio || it == prio && other.title > entry.title } }
        return if (at < 0) this + entry else take(at) + entry + drop(at)
    }

    private fun flatten(entries: List<MenuEntry>): List<MenuEntry> = entries.flatMap { listOf(it) + flatten(it.items) }

    private companion object {
        const val LOG_ENTRY_WINDOWS = 8
        const val WARM_REST = 4

        // the windows of the app the router's menu keeps beside its own, though they show a menu of the console
        val OWN_WINDOWS = setOf("dashboard", "topology")
        val layoutSerializer = ListSerializer(SavedWindow.serializer())
        val tunnelsSerializer = ListSerializer(SavedTunnel.serializer())
        val sizesSerializer = MapSerializer(String.serializer(), SavedSize.serializer())
        val json = Json { ignoreUnknownKeys = true }
    }
}
