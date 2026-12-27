package com.vasmarfas.networkhelm.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.AppWindow
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Box
import com.composables.icons.lucide.ChartLine
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronLeft
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.EllipsisVertical
import com.composables.icons.lucide.GitCompare
import com.composables.icons.lucide.History
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.List
import com.composables.icons.lucide.Lock
import com.composables.icons.lucide.LockOpen
import com.composables.icons.lucide.LogOut
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.PanelLeft
import com.composables.icons.lucide.Redo
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.MessageSquare
import com.composables.icons.lucide.Network
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.Shield
import com.composables.icons.lucide.Undo
import com.composables.icons.lucide.Wrench
import com.composables.icons.lucide.X
import com.composeunstyled.AnchorAlignment
import com.composeunstyled.AnchorSide
import com.composeunstyled.Text
import com.composeunstyled.UnstyledDropdownMenu
import com.composeunstyled.UnstyledIcon
import com.vasmarfas.networkhelm.LocalToolContent
import com.vasmarfas.networkhelm.app.LocalAppSettings
import com.vasmarfas.networkhelm.app.LocalSettings
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.DeviceInfo
import com.vasmarfas.networkhelm.model.Filter
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.LinkState
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.model.SafeModeKind
import com.vasmarfas.networkhelm.model.closedBy
import com.vasmarfas.networkhelm.model.lacks
import com.vasmarfas.networkhelm.offline.openConfig
import com.vasmarfas.networkhelm.packs.MenuEntry
import com.vasmarfas.networkhelm.routeros.schema.label
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.session.SafeMode
import com.vasmarfas.networkhelm.transport.tcpListening
import com.vasmarfas.networkhelm.ui.chart.ChartPanelView
import com.vasmarfas.networkhelm.ui.chart.LocalCharts
import com.vasmarfas.networkhelm.ui.chart.bits
import com.vasmarfas.networkhelm.ui.files.FileWindow
import com.vasmarfas.networkhelm.ui.files.LocalFileExchange
import com.vasmarfas.networkhelm.ui.files.LocalTransfers
import com.vasmarfas.networkhelm.ui.games.NardyView
import com.vasmarfas.networkhelm.ui.games.nardyFound
import com.vasmarfas.networkhelm.ui.kit.Button
import com.vasmarfas.networkhelm.ui.kit.DropdownItem
import com.vasmarfas.networkhelm.ui.kit.Hint
import com.vasmarfas.networkhelm.ui.kit.IconButton
import com.vasmarfas.networkhelm.ui.kit.LocalCompact
import com.vasmarfas.networkhelm.ui.kit.LocalFold
import com.vasmarfas.networkhelm.ui.kit.LocalTouchScreen
import com.vasmarfas.networkhelm.ui.kit.MenuPanel
import com.vasmarfas.networkhelm.ui.kit.WindowKeyScope
import com.vasmarfas.networkhelm.ui.kit.ScrollArea
import com.vasmarfas.networkhelm.ui.kit.Select
import com.vasmarfas.networkhelm.ui.kit.TabStrip
import com.vasmarfas.networkhelm.ui.kit.TextField
import com.vasmarfas.networkhelm.ui.kit.ToolbarButton
import com.vasmarfas.networkhelm.ui.kit.dense
import com.vasmarfas.networkhelm.ui.kit.hand
import com.vasmarfas.networkhelm.ui.kit.menuTarget
import com.vasmarfas.networkhelm.ui.log.LocalLogWindows
import com.vasmarfas.networkhelm.ui.log.LogEntryView
import com.vasmarfas.networkhelm.ui.sync.SyncMark
import com.vasmarfas.networkhelm.ui.table.marked
import com.vasmarfas.networkhelm.ui.terminal.LocalTerminal
import com.vasmarfas.networkhelm.ui.terminal.TelnetView
import com.vasmarfas.networkhelm.ui.terminal.TerminalView
import com.vasmarfas.networkhelm.ui.theme.Theme
import com.vasmarfas.networkhelm.ui.theme.ThemeIcon
import com.vasmarfas.networkhelm.ui.theme.on
import com.vasmarfas.networkhelm.ui.theme.tintOf
import com.vasmarfas.networkhelm.ui.workspace.WindowState
import com.vasmarfas.networkhelm.ui.workspace.Workspace
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.apply_held
import networkhelm.app.shared.generated.resources.chart_panels
import networkhelm.app.shared.generated.resources.chart_panels_hint
import networkhelm.app.shared.generated.resources.compare_file
import networkhelm.app.shared.generated.resources.compare_hint
import networkhelm.app.shared.generated.resources.compare_platforms
import networkhelm.app.shared.generated.resources.compare_title
import networkhelm.app.shared.generated.resources.compare_window
import networkhelm.app.shared.generated.resources.error_not_config
import networkhelm.app.shared.generated.resources.migration_title
import networkhelm.app.shared.generated.resources.link_closed
import networkhelm.app.shared.generated.resources.link_lost
import networkhelm.app.shared.generated.resources.main_about
import networkhelm.app.shared.generated.resources.main_apply
import networkhelm.app.shared.generated.resources.main_back
import networkhelm.app.shared.generated.resources.main_close_all
import networkhelm.app.shared.generated.resources.main_close_all_windows
import networkhelm.app.shared.generated.resources.main_collapse_menu
import networkhelm.app.shared.generated.resources.main_connections
import networkhelm.app.shared.generated.resources.main_expand_menu
import networkhelm.app.shared.generated.resources.openwrt_panels
import networkhelm.app.shared.generated.resources.main_disconnect
import networkhelm.app.shared.generated.resources.main_journal
import networkhelm.app.shared.generated.resources.main_journal_hint
import networkhelm.app.shared.generated.resources.main_more
import networkhelm.app.shared.generated.resources.main_offline
import networkhelm.app.shared.generated.resources.main_redo
import networkhelm.app.shared.generated.resources.main_reload_structure
import networkhelm.app.shared.generated.resources.main_router_version_changed
import networkhelm.app.shared.generated.resources.assistant_title
import networkhelm.app.shared.generated.resources.fleet_title
import networkhelm.app.shared.generated.resources.main_safe_mode
import networkhelm.app.shared.generated.resources.main_search
import networkhelm.app.shared.generated.resources.main_undo
import networkhelm.app.shared.generated.resources.main_unencrypted
import networkhelm.app.shared.generated.resources.main_view_native
import networkhelm.app.shared.generated.resources.main_view_native_hint
import networkhelm.app.shared.generated.resources.main_view_routeros
import networkhelm.app.shared.generated.resources.main_view_routeros_hint
import networkhelm.app.shared.generated.resources.main_view_winbox
import networkhelm.app.shared.generated.resources.main_view_winbox_hint
import networkhelm.app.shared.generated.resources.main_windows
import networkhelm.app.shared.generated.resources.main_windows_hint
import networkhelm.app.shared.generated.resources.menu_locked_device_mode
import networkhelm.app.shared.generated.resources.menu_locked_policy
import networkhelm.app.shared.generated.resources.prepare_title
import networkhelm.app.shared.generated.resources.safe_held
import networkhelm.app.shared.generated.resources.safe_hint_reboot
import networkhelm.app.shared.generated.resources.safe_hint_rollback
import networkhelm.app.shared.generated.resources.safe_keep
import networkhelm.app.shared.generated.resources.safe_leave_question
import networkhelm.app.shared.generated.resources.safe_rollback
import networkhelm.app.shared.generated.resources.safe_stranded
import networkhelm.app.shared.generated.resources.search_title
import networkhelm.app.shared.generated.resources.settings_close
import networkhelm.app.shared.generated.resources.settings_title
import networkhelm.app.shared.generated.resources.tools_title
import networkhelm.app.shared.generated.resources.update_app
import networkhelm.app.shared.generated.resources.update_router
import networkhelm.app.shared.generated.resources.update_router_changes
import networkhelm.app.shared.generated.resources.update_router_installed
import networkhelm.app.shared.generated.resources.update_router_title
import networkhelm.app.shared.generated.resources.update_router_update
import networkhelm.app.shared.generated.resources.window_loading
import networkhelm.app.shared.generated.resources.initial_interfaces
import networkhelm.app.shared.generated.resources.initial_interfaces_error
import networkhelm.app.shared.generated.resources.workspace_create
import networkhelm.app.shared.generated.resources.workspace_main
import networkhelm.app.shared.generated.resources.workspace_copy
import networkhelm.app.shared.generated.resources.workspace_name
import networkhelm.app.shared.generated.resources.workspace_new
import networkhelm.app.shared.generated.resources.workspace_new_name
import networkhelm.app.shared.generated.resources.workspace_remove
import networkhelm.app.shared.generated.resources.workspace_rename
import networkhelm.app.shared.generated.resources.workspace_rename_action

@Composable
fun MainScreen(
    tab: RouterTab,
    onDisconnect: () -> Unit,
    onDetach: ((WindowState) -> Unit)? = null,
    onAbout: () -> Unit = {},
    onSettings: () -> Unit = {},
    onTools: () -> Unit = {},
    onSecure: (suspend () -> Unit)? = null,
    onSearch: () -> Unit = {},
    others: List<RouterTab> = emptyList(),
    updateVersion: String? = null,
    onUpdate: () -> Unit = {},
    leaves: Boolean = false,
    onStay: () -> Unit = {},
    connections: Boolean = false,
    onConnections: (() -> Unit)? = null,
    active: Boolean = true,
    onFleet: (() -> Unit)? = null,
    alerts: Int = 0,
    onAssistant: (() -> Unit)? = null,
) {
    val palette = Theme.palette
    val winBox = LocalSettings.current.winBoxMode
    LaunchedEffect(tab, winBox) { tab.winBoxMode(winBox) }
    LaunchedEffect(tab) { tab.openMenu() }
    LaunchedEffect(tab) { tab.keepLayout() }
    LaunchedEffect(tab) {
        tab.session.structure.collect {
            tab.loadMenu()
            tab.recall.revision++
        }
    }
    LaunchedEffect(tab) { tab.session.ssh?.reach() }
    LaunchedEffect(tab, tab.updating) {
        tab.checkRouterUpdate()
        while (tab.updating) {
            delay(5_000)
            tab.checkRouterUpdate()
        }
    }
    val link by remember(tab) { tab.session.link }.collectAsState(LinkState.Up)
    var interrupted by remember(tab) { mutableStateOf(false) }
    LaunchedEffect(tab, link) {
        if (link != LinkState.Up) interrupted = true
        else if (interrupted) {
            tab.checkVersion()
            interrupted = false
        }
    }
    val safeMode = tab.session.safeMode
    // the mode of a session behind the gateway fails with the gateway, which the banner of the link tells of
    val safe by remember(tab) { safeMode?.active?.catch { emit(false) } ?: flowOf(false) }.collectAsState(false)
    var leaving by remember { mutableStateOf(false) }
    LaunchedEffect(leaves) { if (leaves) leaving = true }
    var problem by remember { mutableStateOf<String?>(null) }
    var naming by remember { mutableStateOf<Pair<Naming, TextFieldState>?>(null) }
    val scope = rememberCoroutineScope()
    DisposableEffect(tab, scope) {
        tab.tableScope = scope
        onDispose {
            if (tab.tableScope === scope) {
                tab.tableScope = null
                tab.specs.values.forEach { it.stopReading() }
            }
        }
    }

    // Safe Mode rolls the changes back when the session ends, so leaving with it on asks first
    fun leave(how: suspend (SafeMode) -> Unit) {
        leaving = false
        scope.launch {
            try {
                safeMode?.let { how(it) }
                onDisconnect()
            } catch (e: DeviceException) {
                problem = e.message
                onStay()
            }
        }
    }

    val exchange = LocalFileExchange.current
    fun compare(other: RouterTab?) {
        problem = null
        scope.launch {
            val platform = tab.session.device.platform
            val name: String
            val before: suspend () -> String
            if (other != null) {
                name = other.title
                before = { other.session.export() }
            } else {
                val file = exchange.pick().firstOrNull() ?: return@launch
                val opened = try {
                    withContext(Dispatchers.Default) { openConfig(file.name, file.read()) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // a file the system does not give is told in the words of the system
                    problem = e.message ?: e.toString()
                    return@launch
                }
                if (opened == null || opened.device.platform != platform) {
                    problem = getString(if (opened == null) Res.string.error_not_config else Res.string.compare_platforms, file.name)
                    return@launch
                }
                name = file.name
                before = { opened.export() }
            }
            tab.openComparison(getString(Res.string.compare_window, name, tab.title)).run(platform, before) { tab.session.export() }
        }
    }

    val search = remember { FocusRequester() }
    val compact = LocalCompact.current
    val store = LocalAppSettings.current
    val collapsed = !compact && store != null && LocalSettings.current.menuCollapsed
    var focusMenu by remember { mutableStateOf(false) }
    fun collapse(narrow: Boolean) {
        scope.launch { store?.arrange { it.copy(menuCollapsed = narrow) } }
    }
    fun findMenu() {
        if (collapsed) collapse(false)
        focusMenu = true
    }
    LaunchedEffect(focusMenu, collapsed, compact) {
        if (focusMenu && !collapsed) {
            focusMenu = false
            if (!compact) search.requestFocus()
        }
    }
    val shortcut: (KeyEvent) -> Boolean = { event ->
        if (event.type != KeyEventType.KeyDown || event.key != Key.F) {
            false
        } else {
            // AltGr comes as Ctrl with Alt, and with it the key is a character of the layout
            when {
                (event.isCtrlPressed && !event.isAltPressed || event.isMetaPressed) && event.isShiftPressed -> true.also { onSearch() }
                event.isAltPressed && !event.isCtrlPressed && !event.isMetaPressed && !event.isShiftPressed && !compact -> true.also { findMenu() }
                else -> false
            }
        }
    }
    WindowKeyScope(active && !leaving && naming == null, shortcut) {
        val fold = LocalFold.current
        val density = LocalDensity.current
        var origin by remember { mutableStateOf(Offset.Zero) }
        // a window keeps what it shows while the layout of a phone and the wide one take turns, as when a foldable folds
        val secure by rememberUpdatedState(onSecure)
        val shown = remember(tab) { HashMap<Long, @Composable () -> Unit>() }
        val content: (WindowState) -> @Composable () -> Unit = { window ->
            if (window === tab.workspace.tool) {
                { LocalToolContent.current?.invoke(window) }
            } else {
                shown.getOrPut(window.id) { movableContentOf { CompositionLocalProvider(LocalCharts provides tab.charts) { WindowContent(tab, window, secure) } } }
            }
        }
        SideEffect { shown.keys.retainAll(tab.workspace.windows.mapTo(HashSet<Long>()) { it.id }) }
        val bar = LocalSettings.current.resourceBar
        val barAbove = LocalSettings.current.barAbove
        val bars: @Composable () -> Unit = {
            Toolbar(tab, problem, { problem = it }, onAbout, onSettings, onTools, onSearch, onFleet, onAssistant, alerts, others, updateVersion, onUpdate, ::compare, { naming = it to TextFieldState(if (it == Naming.Rename) tab.workspaceName else "") }, connections, onConnections) {
                if (safe) leaving = true else onDisconnect()
            }
            if (bar && barAbove) ResourceBar(tab)
            safeMode?.let { held -> Stranded(held) { problem = it } }
            DockerGroupNotice(tab)
        }
        val below: @Composable () -> Unit = {
            // below the windows, which stand from the top: a strip above them moved every window under the pointer
            if (link != LinkState.Up) {
                Text(
                    stringResource(if (link == LinkState.Reconnecting) Res.string.link_lost else Res.string.link_closed),
                    Modifier.fillMaxWidth().background(palette.danger).padding(horizontal = 12.dp, vertical = 4.dp).testTag("link-strip"),
                    color = palette.on(palette.danger),
                )
            }
            if (link == LinkState.Up) tab.changedVersion?.let { version ->
                Text(
                    stringResource(Res.string.main_router_version_changed, version),
                    Modifier.fillMaxWidth().background(palette.warning).padding(horizontal = 12.dp, vertical = 4.dp),
                    color = palette.on(palette.warning),
                )
            }
            if (bar && !barAbove && WindowInsets.ime.getBottom(LocalDensity.current) == 0) ResourceBar(tab)
        }
        val titleTabs: @Composable (WindowState, Color) -> Unit = { window, colour ->
            tab.specs[window.id]?.takeIf { it.selector || it.tabs.size > 1 }?.let { spec ->
                if (spec.selector) Box(Modifier.fillMaxHeight(), contentAlignment = Alignment.CenterStart) { ModeSelect(spec, tab.session) }
                else TabStrip(spec.tabs.map { it.title }, spec.selected, { spec.select(it, tab.session, scope) }, Modifier.fillMaxHeight(), titleText = colour)
            } ?: ContainersTitleTabs(tab, window, colour)
        }
        val windows: @Composable (Modifier) -> Unit = { modifier ->
            Workspace(tab.workspace, modifier, onDetach, detachable = { it.id in tab.specs }, onCopy = tab::copy, copyable = { it.id in tab.specs }, inTitle = titleTabs.takeUnless { Theme.classic }, fitted = LocalTouchScreen.current || fold != null) { window ->
                content(window)()
            }
        }
        BoxWithConstraints(Modifier.fillMaxSize().background(palette.workspace).onGloballyPositioned { origin = it.positionInWindow() }) {
            val width = maxWidth
            // half open on a table: the windows above the fold, the bars and the menu below it, under the hand
            val across = fold?.takeIf { !it.vertical && it.halfOpened }?.let { with(density) { (it.bounds.top - origin.y).toDp() to (it.bounds.bottom - origin.y).toDp() } }
                ?.takeIf { (top, bottom) -> top >= FOLD_PART && maxHeight - bottom >= FOLD_PART }
            if (across != null) {
                Column(Modifier.fillMaxSize().testTag("tabletop")) {
                    val front = tab.workspace.active
                    Box(Modifier.fillMaxWidth().height(across.first)) {
                        if (!compact) windows(Modifier.fillMaxSize()) else if (front != null) PhoneWindow(content(front), Modifier.fillMaxSize())
                    }
                    Spacer(Modifier.height(across.second - across.first))
                    bars()
                    if (compact && front != null) PhoneTitle(tab, front)
                    LeftMenu(tab, search, Modifier.weight(1f).fillMaxWidth())
                    below()
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    bars()
                    if (compact) {
                        Phone(tab, content, Modifier.weight(1f).fillMaxWidth())
                    } else {
                        // a group opened downward puts its items into the menu itself, so the menu needs their width
                        val menu = if (LocalSettings.current.menuBelow) 240.dp else 200.dp
                        // upright as a book: the menu up to the fold, the windows beyond it
                        val book = fold?.takeIf { it.vertical }?.let { with(density) { (it.bounds.left - origin.x).toDp() to (it.bounds.right - origin.x).toDp() } }
                            ?.takeIf { (left, right) -> left >= menu && width - right >= FOLD_WINDOWS }
                        Row(Modifier.weight(1f).fillMaxWidth()) {
                            val narrow = collapsed && book == null
                            LeftMenu(
                                tab, search, Modifier.width(if (narrow) 48.dp else book?.first ?: menu).fillMaxHeight().testTag("left-menu"),
                                collapsed = narrow,
                                onCollapse = if (book == null && store != null) ::collapse else null,
                                onSearch = ::findMenu,
                            )
                            if (book != null) Spacer(Modifier.width(book.second - book.first))
                            windows(Modifier.weight(1f).fillMaxHeight())
                        }
                    }
                    below()
                }
            }
        }
        if (leaving) {
            Confirm(
                stringResource(Res.string.safe_leave_question),
                stringResource(Res.string.safe_keep),
                onCancel = {
                    leaving = false
                    onStay()
                },
                alternative = stringResource(Res.string.safe_rollback) to { leave { it.rollback() } },
            ) { leave { it.commit() } }
        }
        naming?.let { (purpose, name) ->
            val chosen = name.text.toString().trim()
            val taken = purpose != Naming.New && chosen in tab.workspaceNames
            Confirm(
                stringResource(if (purpose == Naming.Rename) Res.string.workspace_new_name else Res.string.workspace_name),
                stringResource(if (purpose == Naming.Rename) Res.string.workspace_rename_action else Res.string.workspace_create),
                onCancel = { naming = null },
                content = { TextField(name, Modifier.fillMaxWidth().testTag("workspace-name"), error = taken) },
                typing = true,
            ) {
                naming = null
                if (chosen.isNotEmpty() && !taken) {
                    scope.launch {
                        when (purpose) {
                            Naming.New -> tab.showWorkspace(chosen)
                            Naming.Copy -> tab.copyWorkspace(chosen)
                            Naming.Rename -> tab.renameWorkspace(chosen)
                        }
                    }
                }
            }
        }
    }
}

private enum class Naming { New, Copy, Rename }

@Composable
private fun WindowContent(tab: RouterTab, window: WindowState, onSecure: (suspend () -> Unit)?) {
    OpenWrtWindow(tab, window) { NativeWindowContent(tab, window, onSecure) }
}

@Composable
private fun NativeWindowContent(tab: RouterTab, window: WindowState, onSecure: (suspend () -> Unit)?) {
    val close = { tab.workspace.close(window) }
    tab.specs[window.id]?.let { spec ->
        LaunchedEffect(spec) { tab.expand(spec) }
        CompositionLocalProvider(LocalLogWindows provides tab.logWindows, LocalTransfers provides tab.transfers) {
            PathWindow(tab.session, spec, tab.tables, tab::openItem, tab::open, tabsInTitle = !Theme.classic && !LocalCompact.current, describing = tab.describing, onShown = { window.shown = true }, onFit = { tab.workspace.fit(window, it) }, onClose = close)
        }
    }
    tab.items[window.id]?.let { item ->
        ItemForm(tab.session, item, { window.title = it }, close, { values -> tab.openItem(item.title, item.path, null, prefill = values) }, tab::open, { window.shown = true }) {
            tab.workspace.fit(window, it)
        }
    }
    tab.files[window.id]?.let { FileWindow(tab.session, it, window, close) }
    tab.clients[window.id]?.let { ClientWindow(tab, it) }
    tab.logEntries[window.id]?.let { LogEntryView(it, window, tab.logWindows) }
    if (window.id == tab.journalWindow) JournalView(tab.journal, tab.session.device.platform, tab::nativeTitle)
    tab.charts.panels[window.id]?.let { ChartPanelView(tab.charts, it) }
    if (window.id == tab.tunnelsWindow) TunnelsView(tab)
    if (window.id == tab.dashboardWindow) {
        when (tab.session.device.platform) {
            Platform.Keenetic -> KeeneticDashboardView(tab)
            Platform.Ssh -> LinuxDashboardView(tab)
            else -> DashboardView(tab)
        }
    }
    if (window.id == tab.topologyWindow) TopologyView(tab)
    if (window.id == tab.vpnPanelWindow) LinuxVpnPanelView(tab)
    if (window.id == tab.nardyWindow) NardyView(tab.nardy)
    if (window.id == tab.encodingWindow) CommentMigrationView(tab)
    tab.comparisons[window.id]?.let { CompareView(tab, it) }
    if (window.id == tab.prepareWindow) PrepareView(tab.session, onSecure)
    if (window.id == tab.dhcpSetupWindow) DhcpSetupView(tab.session)
    if (window.id in tab.terminals) {
        val ssh = tab.session.terminalSession
        val terminal = LocalTerminal.current
        val sudo = if (tab.session.device.platform == Platform.Ssh) tab.sudo.orEmpty() else null
        if (ssh != null && terminal != null) {
            TerminalView(
                ssh,
                tab.consoles,
                window.id,
                startup = tab.terminalStarts[window.id],
                sudo = sudo,
                atPrompt = tab.session.device.platform == Platform.RouterOs,
                snippet = tab.terminalSnippets[window.id],
                onSnippet = { tab.terminalSnippets -= window.id },
                terminal = terminal,
            )
        }
    }
    if (window.id in tab.telnets) {
        val ssh = tab.session.ssh
        val terminal = LocalTerminal.current
        if (ssh != null && terminal != null) TelnetView(ssh, tab.consoles, window.id, terminal, tab.telnetCalls[window.id])
    }
    tab.containers[window.id]?.let { LinuxDockerContainerView(tab, window.id, it.container, it.tab, tab.sudo.orEmpty()) }
    tab.dockers[window.id]?.let { LinuxDockerView(tab, it) }
    tab.proxies[window.id]?.let { LinuxProxyView(tab, it) }
    tab.vpns[window.id]?.let { LinuxVpnView(tab, it) }
}

@Composable
private fun Phone(tab: RouterTab, content: (WindowState) -> @Composable () -> Unit, modifier: Modifier) {
    val front = tab.workspace.active
    Column(modifier) {
        if (front == null) {
            LeftMenu(tab, remember { FocusRequester() }, Modifier.weight(1f).fillMaxWidth())
            tab.workspace.tool?.let { tool ->
                ToolbarButton(tool.title, Lucide.AppWindow, { tab.workspace.bringToFront(tool) }, Modifier.fillMaxWidth().testTag("tool-restore"))
            }
        } else {
            PhoneTitle(tab, front)
            PhoneWindow(content(front), Modifier.weight(1f).fillMaxWidth())
        }
    }
}

@Composable
private fun PhoneTitle(tab: RouterTab, front: WindowState) {
    Row(
        Modifier.fillMaxWidth().height(Theme.metrics.title + if (dense) 0.dp else 6.dp).background(Theme.palette.raised).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        IconButton(Lucide.ArrowLeft, stringResource(Res.string.main_back), { tab.workspace.close(front) }, Modifier.testTag("back"))
        Text(front.title, Modifier.weight(1f), style = Theme.type.strong, singleLine = true, overflow = TextOverflow.Ellipsis)
        tab.workspace.tool?.takeUnless { it === front }?.let { tool ->
            ToolbarButton(tool.title, Lucide.AppWindow, { tab.workspace.bringToFront(tool) }, Modifier.widthIn(max = 148.dp).testTag("tool-return"))
        }
    }
}

@Composable
private fun PhoneWindow(content: @Composable () -> Unit, modifier: Modifier) {
    BoxWithConstraints(modifier.background(Theme.palette.surface)) {
        // a phone on its side has less height than the bars of a window, which then scrolls under the bars of the app
        val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        val tall = if (typing) maxHeight else maxOf(maxHeight, WINDOW_HEIGHT)
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Box(Modifier.fillMaxWidth().height(tall)) { content() }
        }
    }
}

@Composable
private fun Toolbar(
    tab: RouterTab,
    problem: String?,
    onProblem: (String?) -> Unit,
    onAbout: () -> Unit,
    onSettings: () -> Unit,
    onTools: () -> Unit,
    onSearch: () -> Unit,
    onFleet: (() -> Unit)?,
    onAssistant: (() -> Unit)?,
    alerts: Int,
    others: List<RouterTab>,
    updateVersion: String?,
    onUpdate: () -> Unit,
    onCompare: (RouterTab?) -> Unit,
    onName: (Naming) -> Unit,
    connections: Boolean,
    onConnections: (() -> Unit)?,
    onDisconnect: () -> Unit,
) {
    val palette = Theme.palette
    var windows by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val compact = LocalCompact.current
    fun act(block: suspend () -> Unit) {
        onProblem(null)
        scope.launch {
            try {
                block()
            } catch (e: DeviceException) {
                onProblem(e.message)
            }
        }
    }
    fun closeAll() = tab.workspace.windows.toList().forEach(tab.workspace::close)
    Row(
        Modifier.fillMaxWidth().height(Theme.metrics.title + if (dense) 0.dp else 6.dp).background(palette.raised).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val connectionsTitle = stringResource(Res.string.main_connections)
        // a phone keeps the panel in its menu: the bar has no room for one more button before Disconnect
        if (!compact) onConnections?.let { IconButton(Lucide.PanelLeft, connectionsTitle, it, Modifier.testTag("connections"), active = connections) }
        UnstyledDropdownMenu(
            expanded = windows,
            onExpandedChange = { windows = it },
            panel = {
                MenuPanel {
                    for (window in tab.workspace.windows.reversed()) {
                        DropdownItem(onClick = {
                            tab.workspace.bringToFront(window)
                            windows = false
                        }, selected = window == tab.workspace.active) { Text(trail(tab.trail(window), palette.muted), maxLines = 1) }
                    }
                    if (tab.workspace.windows.isNotEmpty()) {
                        DropdownItem(onClick = {
                            closeAll()
                            windows = false
                        }) { Text(stringResource(Res.string.main_close_all), color = palette.muted) }
                    }
                    Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(palette.line))
                    val main = stringResource(Res.string.workspace_main)
                    for (name in listOf("") + tab.workspaceNames) {
                        DropdownItem(onClick = {
                            windows = false
                            act { tab.showWorkspace(name) }
                        }, selected = name == tab.workspaceName) { Text(name.ifEmpty { main }, maxLines = 1) }
                    }
                    DropdownItem(onClick = {
                        windows = false
                        onName(Naming.New)
                    }) { Text(stringResource(Res.string.workspace_new), color = palette.muted) }
                    DropdownItem(onClick = {
                        windows = false
                        onName(Naming.Copy)
                    }) { Text(stringResource(Res.string.workspace_copy), color = palette.muted) }
                    if (tab.workspaceName.isNotEmpty()) {
                        DropdownItem(onClick = {
                            windows = false
                            onName(Naming.Rename)
                        }) { Text(stringResource(Res.string.workspace_rename, tab.workspaceName), color = palette.muted) }
                        DropdownItem(onClick = {
                            windows = false
                            act { tab.removeWorkspace() }
                        }) { Text(stringResource(Res.string.workspace_remove, tab.workspaceName), color = palette.muted) }
                    }
                }
            },
            anchor = {
                val count = tab.workspace.windows.size
                val named = tab.workspaceName.takeIf { it.isNotEmpty() }?.let { " · $it" }.orEmpty()
                Hint(stringResource(Res.string.main_windows_hint)) {
                    ToolbarButton(if (compact) "$count" else "${stringResource(Res.string.main_windows)} $count$named", Lucide.AppWindow, { windows = true }, Modifier.testTag("windows"))
                }
            },
        )
        // the button keeps its place when the last window goes: a second tap there would otherwise land on Undo, which the router takes at once
        IconButton(Lucide.X, stringResource(Res.string.main_close_all_windows), ::closeAll, Modifier.testTag("close-all"), enabled = tab.workspace.windows.isNotEmpty())
        val canWrite = tab.session.device.canWrite
        var stepped by remember(tab) { mutableIntStateOf(0) }
        if (canWrite && tab.session.device.platform == Platform.RouterOs) {
            val undo = stringResource(Res.string.main_undo)
            val redo = stringResource(Res.string.main_redo)
            // how many changes made in this tab the router can take back, and how many it can do again: counted after a change made here and after each undo
            // or redo, not at the login, which would open the console only for it. The router keeps the last 100 actions of every session since it started,
            // so the count runs from the first change of this tab, found as the undoable record as deep as the journal is long at the first read
            var first by remember(tab) { mutableStateOf<String?>(null) }
            val edits by tab.journal.records.collectAsState()
            val steps by produceState<Pair<Int, Int>?>(null, tab.session, edits.size, stepped) {
                if (edits.isEmpty() && stepped == 0) return@produceState
                val rows = historyRows(tab.session) ?: return@produceState
                if (first == null) first = rows.filter { it["undoable"] == "true" }.getOrNull(edits.size - 1)?.id
                val at = rows.indexOfFirst { it.id == first }
                val mine = if (first == null) emptyList() else if (at >= 0) rows.take(at + 1) else rows
                value = mine.count { it["undoable"] == "true" } to rows.count { it["redoable"] == "true" }
            }
            IconButton(Lucide.Undo, undo, { act { tab.session.run(MenuPath.Root, "undo", emptyMap()).collect(); stepped++ } }, Modifier.testTag("undo"), hint = { historyHint(tab.session, undo, "undoable", newest = true) })
            steps?.first?.takeIf { it > 0 }?.let { Text("$it", Modifier.testTag("undo-count"), style = Theme.type.small, color = palette.muted) }
            IconButton(Lucide.Redo, redo, { act { tab.session.run(MenuPath.Root, "redo", emptyMap()).collect(); stepped++ } }, Modifier.testTag("redo"), hint = { historyHint(tab.session, redo, "redoable", newest = false) })
            steps?.second?.takeIf { it > 0 }?.let { Text("$it", Modifier.testTag("redo-count"), style = Theme.type.small, color = palette.muted) }
        }
        tab.session.safeMode?.takeIf { canWrite }?.let { safeMode ->
            val draft = tab.session.capabilities.safeMode == SafeModeKind.ApplyRollback
            val active by remember(safeMode) { safeMode.active.catch { emit(false) } }.collectAsState(false)
            val actions by remember(safeMode, active) { if (active || draft) safeMode.actions.catch { emit(0) } else flowOf(0) }.collectAsState(0)
            val title = stringResource(if (draft) Res.string.main_apply else Res.string.main_safe_mode)
            val held = stringResource(if (draft) Res.string.apply_held else Res.string.safe_held)
            if (active) {
                val keep = stringResource(Res.string.safe_keep)
                ActionsMenu(if (compact) "$actions" else "$title $actions", Lucide.Shield, listOf(keep, stringResource(Res.string.safe_rollback)), { true }, modifier = Modifier.testTag("safe-mode"), active = true, lit = palette.success) {
                    act {
                        if (it == keep) safeMode.commit() else {
                            safeMode.rollback()
                            stepped++
                        }
                    }
                }
            } else {
                val how = when (tab.session.capabilities.safeMode) {
                    SafeModeKind.CommitConfirm -> stringResource(Res.string.safe_hint_reboot)
                    SafeModeKind.ApiSession, SafeModeKind.SshConsole -> stringResource(Res.string.safe_hint_rollback)
                    else -> null
                }
                Hint(how.orEmpty(), enabled = how != null) {
                    val label = when {
                        draft && compact -> "$actions"
                        draft -> "$title $actions"
                        else -> title
                    }
                    // off, the shield is red, as a change made now cannot be taken back by a lost connection
                    ToolbarButton(label, Lucide.Shield, { act { if (!safeMode.enter()) onProblem(held) } }, Modifier.testTag("safe-mode"), iconOnly = compact && !draft, tint = palette.danger.takeIf { !draft })
                }
            }
        }
        val journal = stringResource(Res.string.main_journal)
        val chartsTitle = stringResource(Res.string.chart_panels)
        val compare = stringResource(Res.string.compare_title)
        val file = stringResource(Res.string.compare_file)
        if (!compact) {
            Hint(stringResource(Res.string.main_journal_hint)) { ToolbarButton(journal, Lucide.History, { tab.openJournal(journal) }) }
            Hint(stringResource(Res.string.chart_panels_hint)) { ToolbarButton(chartsTitle, Lucide.ChartLine, { tab.charts.openPanel(chartsTitle) }, Modifier.testTag("charts")) }
            if (tab.session.capabilities.export) {
                Hint(stringResource(Res.string.compare_hint)) { ActionsMenu(compare, Lucide.GitCompare, others + null, { true }, { it?.title ?: file }, Modifier.testTag("compare"), onRun = onCompare) }
            }
        }
        if (!tab.session.capabilities.encrypted) {
            val prepare = stringResource(Res.string.prepare_title)
            val opens = tab.session.device.platform == Platform.RouterOs
            val unencrypted = stringResource(Res.string.main_unencrypted)
            val mark = Modifier.clip(RoundedCornerShape(Theme.metrics.radius)).background(palette.warning)
                .then(if (opens) Modifier.clickable { tab.openPrepare(prepare) }.hand() else Modifier)
            // on a phone the words would push the buttons that end the session off the bar
            if (compact) {
                Hint(unencrypted) { UnstyledIcon(Lucide.LockOpen, unencrypted, mark.padding(4.dp).size(16.dp).testTag("unencrypted"), tint = palette.on(palette.warning)) }
            } else {
                Text(unencrypted, mark.padding(horizontal = 8.dp, vertical = 2.dp).testTag("unencrypted"), color = palette.on(palette.warning), style = Theme.type.small)
            }
        }
        val offline = tab.session.capabilities.offline
        if (offline) {
            Text(
                stringResource(Res.string.main_offline),
                Modifier.clip(RoundedCornerShape(Theme.metrics.radius)).background(palette.selection).padding(horizontal = 8.dp, vertical = 2.dp).testTag("offline"),
                style = Theme.type.small,
            )
        }
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            tab.routerUpdate?.let { version -> RouterUpdateChip(tab, version, compact) }
            updateVersion?.let { next ->
                UpdateChip("NetworkHelm $next", stringResource(Res.string.update_app, next), palette.accent, compact, Modifier.testTag("app-update"), onUpdate)
            }
            problem?.let { Text(deviceMessage(it), color = palette.danger, style = Theme.type.small, singleLine = true, overflow = TextOverflow.Ellipsis) }
        }
        if (tab.session.device.platform == Platform.OpenWrt) {
            tab.viewProblem?.let { Text(deviceMessage(it), color = palette.danger, style = Theme.type.small, singleLine = true, overflow = TextOverflow.Ellipsis) }
            val views = MenuView.entries.filter { it != MenuView.Native || tab.session.capabilities.nativeMenu }
            Select(tab.view, views, { viewLabel(it) }, { view -> scope.launch { tab.changeView(view) } }, Modifier.width(if (compact) 140.dp else 150.dp).testTag("view"), hint = { viewHint(it) })
        }
        val search = stringResource(Res.string.search_title)
        val about = stringResource(Res.string.main_about)
        val settings = stringResource(Res.string.settings_title)
        val tools = stringResource(Res.string.tools_title)
        val reload = stringResource(Res.string.main_reload_structure)
        val devices = stringResource(Res.string.fleet_title) + if (alerts > 0) " ($alerts)" else ""
        val assistant = stringResource(Res.string.assistant_title)
        val reloads = tab.session.device.platform == Platform.RouterOs
        SyncMark()
        if (compact) {
            val more = buildList<Pair<String, () -> Unit>> {
                onConnections?.let { add(connectionsTitle to it) }
                add(journal to { tab.openJournal(journal) })
                add(chartsTitle to { tab.charts.openPanel(chartsTitle) })
                if (tab.session.capabilities.export) for (other in others + null) add("$compare: ${other?.title ?: file}" to { onCompare(other) })
                if (reloads) add(reload to { act { tab.reloadStructure() } })
                add(search to onSearch)
                if (onFleet != null) add(devices to onFleet)
                if (onAssistant != null) add(assistant to onAssistant)
                add(tools to onTools)
                add(about to onAbout)
                add(settings to onSettings)
            }
            ActionsMenu(stringResource(Res.string.main_more), Lucide.EllipsisVertical, more, { true }, { it.first }, Modifier.testTag("more"), iconOnly = true) { it.second() }
        } else {
            if (reloads) IconButton(Lucide.RefreshCw, reload, { act { tab.reloadStructure() } }, Modifier.testTag("reload-structure"))
            IconButton(Lucide.Search, search, onSearch, Modifier.testTag("router-search"))
            if (onAssistant != null) IconButton(Lucide.MessageSquare, assistant, onAssistant, Modifier.testTag("router-assistant"))
            if (onFleet != null) {
                IconButton(Lucide.Network, devices, onFleet, Modifier.testTag("router-fleet"))
                if (alerts > 0) Text(alerts.toString(), style = Theme.type.strong, color = Theme.palette.danger)
            }
            IconButton(Lucide.Wrench, tools, onTools, Modifier.testTag("tools"))
            // the buttons a finger takes are wider, and on a tablet the words of these two would push Disconnect off the bar
            val touch = LocalTouchScreen.current
            ToolbarButton(about, Lucide.Info, onAbout, Modifier.testTag("about"), iconOnly = touch)
            ToolbarButton(settings, Lucide.Settings, onSettings, Modifier.testTag("settings"), iconOnly = touch)
        }
        val disconnect = stringResource(if (offline) Res.string.settings_close else Res.string.main_disconnect)
        if (compact) IconButton(Lucide.LogOut, disconnect, onDisconnect, Modifier.testTag("disconnect")) else ToolbarButton(disconnect, Lucide.LogOut, onDisconnect, Modifier.testTag("disconnect"))
    }
}

// the chip opens a card under itself that tells the versions and sends to the window of updates, which downloads nothing by itself
@Composable
private fun RouterUpdateChip(tab: RouterTab, version: String, compact: Boolean) {
    val palette = Theme.palette
    var open by remember { mutableStateOf(false) }
    val go = {
        open = false
        tab.openUpdate()
    }
    UnstyledDropdownMenu(
        expanded = open,
        onExpandedChange = { open = it },
        panel = {
            MenuPanel {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp).testTag("router-update-card"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(Res.string.update_router_title, version), style = Theme.type.strong)
                    tab.routerInstalled?.let { Text(stringResource(Res.string.update_router_installed, it), color = palette.muted, style = Theme.type.small) }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(Res.string.update_router_update),
                            Modifier.clip(RoundedCornerShape(Theme.metrics.radius)).background(palette.success).clickable(onClick = go).hand().padding(horizontal = 14.dp, vertical = 5.dp).testTag("router-update-open"),
                            color = palette.on(palette.success),
                        )
                        IconButton(Lucide.List, stringResource(Res.string.update_router_changes), go, Modifier.testTag("router-update-changes"))
                    }
                }
            }
        },
        anchor = { UpdateChip("RouterOS $version", stringResource(Res.string.update_router, version), palette.success, compact, Modifier.testTag("router-update")) { open = true } },
    )
}

@Composable
private fun UpdateChip(text: String, hint: String, color: Color, compact: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Hint(hint) {
        if (compact) {
            ToolbarButton(hint, Lucide.Download, onClick, modifier, iconOnly = true, tint = color)
        } else {
            Text(
                text,
                modifier.clip(RoundedCornerShape(Theme.metrics.radius)).background(color).clickable(onClick = onClick).hand().padding(horizontal = 10.dp, vertical = 3.dp),
                color = Theme.palette.on(color),
                style = Theme.type.small,
                singleLine = true,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun InitialInterfaces(tab: RouterTab, text: String) {
    val session = tab.session
    var failed by remember(session) { mutableStateOf(false) }
    val rows by produceState<List<Item>>(emptyList(), session) {
        delay(700)
        if (tab.menu != null) return@produceState
        value = try {
            withContext(Dispatchers.Default) { session.initialInterfaces() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = true
            emptyList()
        }
    }
    if (failed) Text(stringResource(Res.string.initial_interfaces_error), Modifier.padding(12.dp), style = Theme.type.small, color = Theme.palette.muted)
    if (rows.isEmpty()) return
    val shown = remember(rows, text) { rows.filter { it["name"]?.contains(text, true) == true } }
    val palette = Theme.palette
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).testTag("initial-interfaces")) {
        Text(stringResource(Res.string.initial_interfaces, shown.size), style = Theme.type.strong)
        LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(shown.size) { i ->
                val row = shown[i]
                Column(Modifier.fillMaxWidth().background(palette.surface).padding(6.dp)) {
                    Text(row["name"].orEmpty(), style = Theme.type.body)
                    val rx = row["rx-bits-per-second"]?.toDoubleOrNull()
                    val tx = row["tx-bits-per-second"]?.toDoubleOrNull()
                    if (rx != null) Text("Rx  " + bits(rx), style = Theme.type.small, color = palette.success)
                    if (tx != null) Text("Tx  " + bits(tx), style = Theme.type.small, color = palette.accent)
                }
            }
        }
    }
}

internal fun withServicePages(menu: List<MenuEntry>, paths: List<String>): List<MenuEntry> {
    val services = listOf("MagiTrickle", "Mihomo").mapNotNull { title ->
        val page = "admin/services/${title.lowercase()}"
        if (page in paths) MenuEntry(title, page = page) else null
    }
    if (services.isEmpty()) return menu
    fun managed(entry: MenuEntry) = services.any { it.page == entry.page || it.title.equals(entry.title, ignoreCase = true) }
    val current = menu.firstOrNull { it.title == "Services" && it.items.isNotEmpty() }
    val items = current?.items.orEmpty().filterNot(::managed) + services
    val group = MenuEntry("Services", items = items, icon = current?.icon)
    val kept = menu.filterNot(::managed)
    return if (current == null) kept + group else kept.map { if (it === current) group else it }
}

@Composable
private fun LeftMenu(
    tab: RouterTab,
    search: FocusRequester,
    modifier: Modifier,
    collapsed: Boolean = false,
    onCollapse: ((Boolean) -> Unit)? = null,
    onSearch: () -> Unit = {},
) {
    val palette = Theme.palette
    val query = remember { TextFieldState() }
    val text = if (collapsed) "" else query.text.toString().trim()
    val band = palette.band?.takeIf { Theme.classic && !LocalCompact.current && !collapsed }
    val terminal = LocalTerminal.current != null && tab.session.terminalSession != null
    val pages = tab.panels?.pages.orEmpty()
    val panels = if (pages.isEmpty()) emptyList() else {
        val title = stringResource(Res.string.openwrt_panels)
        remember(title, pages) {
            val counts = pages.groupingBy { it.title }.eachCount()
            val items = pages.sortedBy { it.path }.map { page ->
                val parent = page.path.substringBeforeLast('/').substringAfterLast('/')
                val label = if (counts[page.title] == 1) page.title else "$parent / ${page.title}"
                MenuEntry(label, page = page.path)
            }
            listOf(MenuEntry(title, items = items))
        }
    }
    val encoding = stringResource(Res.string.migration_title)
    val entries = remember(tab.menu, pages, encoding, tab.session) {
        tab.menu?.let { items ->
            val menu = withServicePages(items, pages.map { it.path })
            if (tab.session.device.platform != Platform.RouterOs) menu else {
                val entry = MenuEntry(encoding, window = "encoding")
                val tools = menu.firstOrNull { it.title == "Tools" && it.items.isNotEmpty() }
                if (tools == null) menu + MenuEntry("Tools", items = listOf(entry)) else menu.map {
                    if (it === tools) MenuEntry(it.title, it.path, it.items + entry, it.requires, prio = it.prio, icon = it.icon) else it
                }
            }
        }
    }
    val menu = entries?.filter { it.window != "terminal" || terminal }?.filter { it.window != "tunnels" || tab.session.ssh?.canForward == true && tcpListening }?.plus(panels)
    val typed = remember(text) { consolePath(text) }
    val deeper by produceState<Pair<String, MenuEntry>?>(null, typed) {
        value = null
        val path = typed ?: return@produceState
        value = try {
            tab.session.outline(path).takeIf { it.kind != NodeKind.Directory }?.let { "/$path" to MenuEntry(label(path.segments.last()), path.toString()) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }
    val results = listOfNotNull(deeper, nardyFound(text)) + if (menu != null && text.length >= 2) found(tab, menu, text) else emptyList()
    var selected by remember(tab, text) { mutableStateOf(results.firstOrNull()) }
    fun chosen() = selected?.let { (title, entry) ->
        results.indexOfFirst { (name, item) -> name == title && item.path == entry.path && item.window == entry.window && item.page == entry.page }
    } ?: 0
    val browser = LocalUriHandler.current
    val open: (MenuEntry) -> Unit = { entry ->
        val page = entry.page
        if (page != null && tab.panels == null) tab.webPage(page).takeIf { it.isNotEmpty() }?.let(browser::openUri) else tab.open(entry)
    }
    Row(modifier) {
        if (band != null) Band(band)
        Column(Modifier.weight(1f).fillMaxHeight().background(palette.raised).padding(vertical = 6.dp)) {
            if (collapsed) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(Lucide.ChevronRight, stringResource(Res.string.main_expand_menu), { onCollapse?.invoke(false) }, Modifier.testTag("menu-expand"))
                    IconButton(Lucide.Search, stringResource(Res.string.main_search), onSearch, Modifier.testTag("menu-find"))
                }
            } else Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextField(
                    query,
                    Modifier.weight(1f).focusRequester(search).testTag("menu-search").onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (event.key) {
                            Key.DirectionDown -> selected = results.getOrNull((chosen() + 1).coerceAtMost(results.lastIndex))
                            Key.DirectionUp -> selected = results.getOrNull((chosen() - 1).coerceAtLeast(0))
                            Key.Enter, Key.NumPadEnter -> open((results.getOrNull(chosen()) ?: return@onPreviewKeyEvent false).second)
                            Key.Escape -> if (text.isEmpty()) return@onPreviewKeyEvent false else query.clearText()
                            else -> return@onPreviewKeyEvent false
                        }
                        true
                    },
                    // Alt+F reaches the field only beside the workspace, so a narrow window does not name it
                    placeholder = stringResource(Res.string.main_search) + if (LocalCompact.current) "" else "  Alt+F",
                )
                if (onCollapse != null) IconButton(Lucide.ChevronLeft, stringResource(Res.string.main_collapse_menu), { onCollapse(true) }, Modifier.testTag("menu-collapse"))
            }
            Spacer(Modifier.height(6.dp))
            val stage = tab.stage
            if (menu == null) {
                if (!collapsed) Text(stage?.let { stageText(it) } ?: stringResource(Res.string.window_loading), Modifier.padding(horizontal = 12.dp).testTag("stage"), color = palette.muted, style = Theme.type.small)
                stage?.let(::stageShare)?.let { Meter(it, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) }
                if (!collapsed && tab.session.device.platform == Platform.RouterOs) InitialInterfaces(tab, text)
                return@Column
            }
            ScrollArea(Modifier.weight(1f)) {
                if (text.length >= 2) {
                    val picked = chosen()
                    results.forEachIndexed { index, (title, entry) ->
                        MenuRow(title, false, active = index == picked, highlight = text, icon = menuIcon(title.substringBefore(" > ")), locked = locked(tab.session.device, entry)) { open(entry) }
                    }
                } else {
                    for (entry in menu) key(entry.title, entry.path, entry.window) {
                        MenuItem(entry, tab.session.device, open, collapsed)
                    }
                }
            }
            if (stage != null) {
                if (!collapsed) Text(stageText(stage), Modifier.padding(horizontal = 12.dp).padding(top = 4.dp).testTag("stage"), color = palette.muted, style = Theme.type.small, maxLines = 1)
                stageShare(stage)?.let { Meter(it, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) }
            }
        }
    }
}

@Composable
private fun Band(colour: Color) {
    Box(Modifier.width(16.dp).fillMaxHeight().background(colour), contentAlignment = Alignment.BottomCenter) {
        Text("NetworkHelm", Modifier.padding(bottom = 10.dp).sideways(), color = Theme.palette.on(colour), style = Theme.type.small, maxLines = 1)
    }
}

private fun Modifier.sideways() = layout { measurable, _ ->
    val placeable = measurable.measure(Constraints())
    layout(placeable.height, placeable.width) {
        placeable.placeWithLayer(-(placeable.width - placeable.height) / 2, (placeable.width - placeable.height) / 2) { rotationZ = -90f }
    }
}

@Composable
private fun menuIcon(title: String): ThemeIcon = Theme.icons["menu/$title"] ?: ThemeIcon(Lucide.Box, null)

internal fun trail(steps: List<String>, muted: Color): AnnotatedString = buildAnnotatedString {
    steps.forEachIndexed { index, step ->
        if (index > 0) withStyle(SpanStyle(color = muted)) { append(" › ") }
        withStyle(if (index == steps.lastIndex) SpanStyle(fontWeight = FontWeight.SemiBold) else SpanStyle(color = muted)) { append(step) }
    }
}

@Composable
private fun Stranded(safeMode: SafeMode, onProblem: (String?) -> Unit) {
    val stranded by remember(safeMode) { safeMode.stranded.catch { emit(false) } }.collectAsState(false)
    if (!stranded) return
    val palette = Theme.palette
    val scope = rememberCoroutineScope()
    fun settle(keep: Boolean) {
        scope.launch {
            try {
                safeMode.settle(keep)
            } catch (e: DeviceException) {
                onProblem(e.message)
            }
        }
    }
    val banner = Modifier.fillMaxWidth().background(palette.warning).padding(horizontal = 12.dp, vertical = 4.dp).testTag("safe-stranded")
    val buttons: @Composable () -> Unit = {
        Button(stringResource(Res.string.safe_rollback), { settle(false) }, primary = true)
        Button(stringResource(Res.string.safe_keep), { settle(true) })
    }
    // a narrow window has no room for the words beside the two buttons
    if (LocalCompact.current) {
        Column(banner, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(Res.string.safe_stranded), color = palette.on(palette.warning))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { buttons() }
        }
    } else {
        Row(banner, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.safe_stranded), Modifier.weight(1f), color = palette.on(palette.warning))
            buttons()
        }
    }
}

private val history = MenuPath.parse("system/history")
private val WINDOW_HEIGHT = 360.dp

// the least part of the screen on each side of a fold the layout follows
private val FOLD_PART = 120.dp
private val FOLD_WINDOWS = 320.dp

// the line --- marks where a session began and is no change
private suspend fun historyRows(session: DeviceSession): List<Item>? = try {
    session.watch(history, null, listOf("action", "undoable", "redoable")).filterIsInstance<ListEvent.Snapshot>().first().items.filter { it["action"] != "---" }
} catch (e: DeviceException) {
    null
}

// print gives the newest record first: undo takes the newest it can undo, redo the oldest it can redo
@Composable
private fun historyHint(session: DeviceSession, name: String, flag: String, newest: Boolean): String {
    val record by produceState<Item?>(null, session) {
        value = try {
            session.watch(history, Filter.Equals(flag, "true"), listOf("action", "by")).filterIsInstance<ListEvent.Snapshot>().first().items
                .let { if (newest) it.firstOrNull() else it.lastOrNull() }
        } catch (e: DeviceException) {
            null
        }
    }
    val known = record ?: return name
    val action = known["action"] ?: return name
    return known["by"]?.let { "$name: $action ($it)" } ?: "$name: $action"
}

private fun consolePath(text: String): MenuPath? {
    if (!text.startsWith("/") && '/' !in text) return null
    return MenuPath.parse(text).takeIf { path -> path.segments.isNotEmpty() && path.segments.all { segment -> segment.all { it.isLetterOrDigit() || it == '-' || it == '.' } } }
}

private fun found(tab: RouterTab, entries: List<MenuEntry>, text: String, prefix: String = ""): List<Pair<String, MenuEntry>> = entries.flatMap { entry ->
    val title = prefix + entry.title
    if (entry.items.isNotEmpty()) return@flatMap found(tab, entry.items, text, "$title > ")
    val tabs = tab.tabs(entry).filter { it.path != entry.path }.map { "$title > ${it.title}" to MenuEntry(entry.title, it.path) }
    val words = text.split(' ', '>').filter { it.isNotEmpty() }
    (listOf(title to entry) + tabs).filter { (place, _) -> words.all { place.contains(it, ignoreCase = true) } }
}

@Composable
private fun locked(device: DeviceInfo, entry: MenuEntry): String? {
    val path = entry.path?.let(MenuPath::parse) ?: return null
    device.closedBy(path)?.let { return stringResource(Res.string.menu_locked_device_mode, it) }
    val lacking = device.lacks(path).ifEmpty { return null }
    return stringResource(Res.string.menu_locked_policy, lacking.joinToString(", "))
}

@Composable
private fun MenuItem(entry: MenuEntry, device: DeviceInfo, open: (MenuEntry) -> Unit, collapsed: Boolean) {
    if (entry.items.isEmpty()) {
        MenuRow(entry.title, false, icon = menuIcon(entry.icon ?: entry.title), locked = locked(device, entry), collapsed = collapsed) { open(entry) }
        return
    }
    val palette = Theme.palette
    // a group left open in the menu of a phone would come back as an open menu in a wide window
    val inline = !collapsed && (LocalCompact.current || LocalSettings.current.menuBelow)
    var expanded by remember(inline) { mutableStateOf(false) }
    if (inline) {
        MenuRow(entry.title, true, active = expanded, icon = menuIcon(entry.icon ?: entry.title), open = expanded) { expanded = !expanded }
        if (expanded) for (child in entry.items) MenuRow(child.title, false, inner = true, locked = locked(device, child)) { open(child) }
        return
    }
    UnstyledDropdownMenu(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        side = AnchorSide.End,
        alignment = AnchorAlignment.Start,
        panel = {
            MenuPanel {
                for (child in entry.items) {
                    val reason = locked(device, child)
                    DropdownItem(onClick = {
                        open(child)
                        expanded = false
                    }) {
                        Hint(reason.orEmpty(), enabled = reason != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(child.title, color = if (reason != null) palette.muted else Color.Unspecified)
                                if (reason != null) UnstyledIcon(Lucide.Lock, reason, Modifier.padding(start = 6.dp).size(12.dp), tint = palette.muted)
                            }
                        }
                    }
                }
            }
        },
        anchor = { MenuRow(entry.title, true, active = expanded, icon = menuIcon(entry.icon ?: entry.title), collapsed = collapsed) { expanded = true } },
    )
}

@Composable
private fun MenuRow(title: String, group: Boolean, active: Boolean = false, inner: Boolean = false, highlight: String = "", icon: ThemeIcon? = null, locked: String? = null, open: Boolean = false, collapsed: Boolean = false, onClick: () -> Unit) {
    val palette = Theme.palette
    if (collapsed && icon != null) {
        Hint(if (locked == null) title else "$title\n$locked") {
            Box(
                Modifier.fillMaxWidth().height(menuTarget ?: maxOf(32.dp, Theme.metrics.menuItem)).testTag("menu-icon-$title")
                    .background(if (active) palette.selection else palette.raised).clickable(onClick = onClick).hand(),
                contentAlignment = Alignment.Center,
            ) {
                UnstyledIcon(icon.vector, title, Modifier.size(Theme.metrics.icon), tint = if (locked != null) palette.muted else palette.tintOf(icon) ?: palette.text)
                if (group) UnstyledIcon(Lucide.ChevronRight, null, Modifier.align(Alignment.CenterEnd).size(12.dp), tint = palette.muted)
                if (locked != null) UnstyledIcon(Lucide.Lock, locked, Modifier.align(Alignment.BottomEnd).size(12.dp), tint = palette.muted)
            }
        }
        return
    }
    val divider = if (Theme.classic) Modifier.drawBehind { drawLine(palette.divider ?: palette.line, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), 1.dp.toPx()) } else Modifier
    val pill = if (Theme.material) Modifier.background(palette.raised).padding(horizontal = 8.dp).clip(RoundedCornerShape(50)) else Modifier
    Hint(locked.orEmpty(), enabled = locked != null) {
        Row(
            Modifier.fillMaxWidth().height(menuTarget ?: Theme.metrics.menuItem)
                .then(pill)
                .background(if (active) palette.selection else palette.raised)
                .then(divider)
                .clickable(onClick = onClick).hand().padding(start = if (inner) 28.dp else if (icon != null) 10.dp else 14.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val tint = palette.tintOf(icon).takeIf { locked == null } ?: if (Theme.classic && locked == null) palette.accent else palette.muted
            if (icon != null) UnstyledIcon(icon.vector, null, Modifier.padding(end = 9.dp).size(Theme.metrics.icon), tint = tint)
            Text(
                marked(title, highlight, SpanStyle(background = palette.warning.copy(alpha = 0.35f))),
                Modifier.weight(1f),
                color = if (locked != null) palette.muted else Color.Unspecified,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (locked != null) UnstyledIcon(Lucide.Lock, locked, Modifier.size(12.dp).testTag("menu-locked"), tint = palette.muted)
            if (group) UnstyledIcon(if (open) Lucide.ChevronDown else Lucide.ChevronRight, null, Modifier.size(14.dp), tint = Theme.palette.muted)
        }
    }
}

@Composable
private fun viewLabel(view: MenuView) = stringResource(
    when (view) {
        MenuView.WinBox -> Res.string.main_view_winbox
        MenuView.Native -> Res.string.main_view_native
        MenuView.RouterOs -> Res.string.main_view_routeros
    },
)

@Composable
private fun viewHint(view: MenuView) = stringResource(
    when (view) {
        MenuView.WinBox -> Res.string.main_view_winbox_hint
        MenuView.Native -> Res.string.main_view_native_hint
        MenuView.RouterOs -> Res.string.main_view_routeros_hint
    },
)
