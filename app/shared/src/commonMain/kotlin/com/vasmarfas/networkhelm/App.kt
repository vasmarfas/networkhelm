package com.vasmarfas.networkhelm

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.composables.icons.lucide.ChevronLeft
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Network
import com.composables.icons.lucide.Package
import com.composables.icons.lucide.Server
import com.composables.icons.lucide.SquareTerminal
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.vasmarfas.networkhelm.app.BackgroundTabs
import com.vasmarfas.networkhelm.app.LocalAppSettings
import com.vasmarfas.networkhelm.app.LocalSettings
import com.vasmarfas.networkhelm.app.LocalSnippets
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.app.canSetLanguage
import com.vasmarfas.networkhelm.app.defaultMemoryLimit
import com.vasmarfas.networkhelm.app.usedMemory
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.packs.MenuEntry
import com.vasmarfas.networkhelm.packs.bundledMenu
import com.vasmarfas.networkhelm.packs.bundledPacks
import com.vasmarfas.networkhelm.ui.about.AboutDialog
import com.vasmarfas.networkhelm.ui.about.AppUpdateDialog
import com.vasmarfas.networkhelm.ui.about.StartGuide
import com.vasmarfas.networkhelm.ui.about.appIcon
import com.vasmarfas.networkhelm.ui.connect.ConnectScreen
import com.vasmarfas.networkhelm.ui.connect.ConnectState
import com.vasmarfas.networkhelm.ui.connect.RouterVersionsDialog
import com.vasmarfas.networkhelm.ui.fleet.showDevice
import com.vasmarfas.networkhelm.ui.connect.SavedTree
import com.vasmarfas.networkhelm.ui.connect.TrustDialog
import com.vasmarfas.networkhelm.ui.connect.problemText
import com.vasmarfas.networkhelm.ui.games.NARDY_WINDOW
import com.vasmarfas.networkhelm.ui.games.NardyDialog
import com.vasmarfas.networkhelm.ui.kit.Checkbox
import com.vasmarfas.networkhelm.ui.kit.CompactHeight
import com.vasmarfas.networkhelm.ui.kit.CompactWidth
import com.vasmarfas.networkhelm.ui.kit.HintHost
import com.vasmarfas.networkhelm.ui.kit.IconButton
import com.vasmarfas.networkhelm.ui.kit.LocalCompact
import com.vasmarfas.networkhelm.ui.kit.LocalTouchScreen
import com.vasmarfas.networkhelm.ui.kit.LocalUiDensity
import com.vasmarfas.networkhelm.ui.kit.SizedBox
import com.vasmarfas.networkhelm.ui.kit.TabStrip
import com.vasmarfas.networkhelm.ui.kit.ToolbarButton
import com.vasmarfas.networkhelm.ui.kit.UiDensity
import com.vasmarfas.networkhelm.ui.kit.deviceDensity
import com.vasmarfas.networkhelm.ui.kit.hand
import com.vasmarfas.networkhelm.ui.kit.scrim
import com.vasmarfas.networkhelm.ui.kit.touchTarget
import com.vasmarfas.networkhelm.ui.main.LocalChangelog
import com.vasmarfas.networkhelm.ui.main.LocalDockerRegistries
import com.vasmarfas.networkhelm.ui.main.LocalDockerTemplates
import com.vasmarfas.networkhelm.ui.main.MainScreen
import com.vasmarfas.networkhelm.ui.main.RouterTab
import com.vasmarfas.networkhelm.ui.main.RouterSearchDialog
import com.vasmarfas.networkhelm.ui.settings.BrowserAccessDialog
import com.vasmarfas.networkhelm.ui.settings.SettingsDialog
import com.vasmarfas.networkhelm.ui.sync.LocalSync
import com.vasmarfas.networkhelm.ui.sync.SyncDialog
import com.vasmarfas.networkhelm.ui.terminal.SnippetLibrary
import com.vasmarfas.networkhelm.ui.terminal.SnippetPanel
import com.vasmarfas.networkhelm.ui.terminal.typeSnippet
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import com.vasmarfas.networkhelm.ui.theme.Theme
import com.vasmarfas.networkhelm.ui.theme.TouchMetrics
import com.vasmarfas.networkhelm.ui.tools.ToolsDialog
import com.vasmarfas.networkhelm.ui.tools.wifiStacks
import com.vasmarfas.networkhelm.ui.workspace.resizeIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import networkhelm.app.shared.generated.resources.connect_hosts
import networkhelm.app.shared.generated.resources.snippets_edit
import networkhelm.app.shared.generated.resources.snippets_everywhere
import networkhelm.app.shared.generated.resources.snippets_everywhere_hint
import networkhelm.app.shared.generated.resources.snippets_no_console
import networkhelm.app.shared.generated.resources.snippets_run_hint
import networkhelm.app.shared.generated.resources.snippets_title
import networkhelm.app.shared.generated.resources.versions_title
import networkhelm.app.shared.generated.resources.fleet_title
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.files_download
import networkhelm.app.shared.generated.resources.form_close
import networkhelm.app.shared.generated.resources.main_collapse_connections
import networkhelm.app.shared.generated.resources.main_connect_another
import networkhelm.app.shared.generated.resources.main_connect_another_short
import networkhelm.app.shared.generated.resources.main_download_client
import networkhelm.app.shared.generated.resources.main_expand_connections
import networkhelm.app.shared.generated.resources.main_tab_apart
import networkhelm.app.shared.generated.resources.main_tab_rejoin
import networkhelm.app.shared.generated.resources.main_web_version
import networkhelm.app.shared.generated.resources.nardy_title
import networkhelm.app.shared.generated.resources.openwrt_web_external_error
import networkhelm.app.shared.generated.resources.windows_legacy_notice
import kotlin.time.Duration.Companion.seconds

// the panel of connections takes 265 dp, and the toolbar of a router window needs about 930 dp beside it
private val PANEL_WIDE = 1280.dp

@Composable
fun App(services: Services) {
    val scope = rememberCoroutineScope()
    App(remember { Shell(services, scope) })
}

@Composable
fun ShellTheme(shell: Shell, relocalize: Boolean = true, content: @Composable () -> Unit) {
    val settings = shell.settings.current
    // a density the user picks moves the rows, menus, fields and bars of any theme by a step, a touch screen raises them to its target after that.
    // The compact step stops at a line of the theme's text with a pixel or two around it, or at what the theme has if that is lower
    val step = when (settings.density) {
        UiDensity.Compact -> (-4).dp
        UiDensity.Spacious -> 4.dp
        else -> 0.dp
    }
    val file = shell.settings.drawnTheme()
    val theme = remember(file, step, settings.rowSpacing) {
        val least = (file.fontSize + 7).dp
        fun Dp.stepped() = if (step < 0.dp) maxOf(this + step, minOf(this, least)) else this + step
        file.copy(metrics = file.metrics.run { copy(row = row.stepped() + settings.rowSpacing.dp, menuItem = menuItem.stepped(), control = control.stepped(), title = title.stepped(), toolbar = toolbar.stepped()) })
    }
    key(settings.language.takeIf { relocalize && canSetLanguage }) {
        CompositionLocalProvider(LocalSettings provides settings, LocalAppSettings provides shell.settings, LocalSnippets provides shell.snippets, LocalChangelog provides shell.services.changelog, LocalDockerTemplates provides shell.dockerTemplates, LocalDockerRegistries provides shell.dockerRegistries, LocalSync provides shell.syncAccess, LocalUiDensity provides (settings.density ?: UiDensity.Normal)) {
            NetworkHelmTheme(theme, theme.isDark(settings.dark, isSystemInDarkTheme()), settings.scale, content)
        }
    }
}

// shown: false while the window of the desktop that holds the app is not on the screen yet, the routers come once it is
@Composable
fun App(shell: Shell, tabsInTitle: Boolean = false, shown: Boolean = true) {
    LaunchedEffect(shell) { shell.loadSettings() }
    LaunchedEffect(shell) {
        var first = true
        snapshotFlow { shell.routers.getOrNull(shell.selected) == null }.collect { connecting ->
            if (first || connecting) shell.saved.load()
            first = false
        }
    }
    if (shown) LaunchedEffect(shell) {
        withContext(Dispatchers.Default) {
            bundledPacks()
            bundledMenu()
        }
    }
    LaunchedEffect(shell) { shell.snippets.load() }
    LaunchedEffect(shell) { shell.dockerTemplates.load() }
    LaunchedEffect(shell) { shell.synchronisation.run() }
    val front = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.RESUMED)
    LaunchedEffect(shell, front) { shell.synchronisation.front(front) }
    LaunchedEffect(shell) { shell.tables.keep() }
    LaunchedEffect(shell) { shell.services.browserAccess?.resume() }
    val read = shell.settings.loaded
    LaunchedEffect(shell, read, shell.settings.current.checkUpdates) { if (read) shell.checkRelease() }
    ShellTheme(shell) {
        // the keyboard takes its room inside: counted in the height, it turns a tablet to the layout of a phone, which makes the field anew and hides the keyboard
        SizedBox(Modifier.fillMaxSize().background(Theme.palette.workspace).windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))) { size ->
            if (!shown) return@SizedBox
            val compact = size.width < CompactWidth || size.height < CompactHeight
            val density = shell.settings.current.density ?: deviceDensity(compact, LocalTouchScreen.current)
            CompositionLocalProvider(LocalCompact provides compact, LocalUiDensity provides density) { TouchMetrics(touchTarget) { HintHost { Box(Modifier.imePadding()) { Routers(shell, tabsInTitle) } } } }
        }
    }
}

// onApart: a tab dragged off the strip or sent by its menu to a window of its own
@Composable
fun TitleBarContent(shell: Shell, modifier: Modifier, tabs: Modifier, onApart: ((RouterTab) -> Unit)? = null) {
    Row(modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
        Image(appIcon(), null, Modifier.padding(horizontal = 10.dp).size(16.dp))
        if (shell.routers.isEmpty() && !shell.homing) Text("NetworkHelm", style = Theme.type.strong, color = Theme.palette.text, maxLines = 1) else RouterTabs(shell, tabs, onApart)
    }
}

// the title of a router in a window of its own: its tab goes back to the main window by its menu, or dragged off the strip and let go
// over that window, which onDragOut checks
@Composable
fun ApartTitleBarContent(shell: Shell, tab: RouterTab, modifier: Modifier, tabs: Modifier, onDragOut: () -> Unit) {
    val rejoin = stringResource(Res.string.main_tab_rejoin)
    Row(modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
        Image(appIcon(), null, Modifier.padding(horizontal = 10.dp).size(16.dp))
        TabStrip(listOf(tab.title), 0, {}, tabs, menu = { listOf(rejoin to { shell.rejoin(tab) }) }, onDragOut = { onDragOut() }, onPull = { index -> shell.pulled = if (index != null) tab else null })
    }
}

@Composable
fun TitleBarName(name: String, modifier: Modifier) {
    Text(name, modifier, style = Theme.type.strong, color = Theme.palette.text, maxLines = 1)
}

@Composable
private fun RouterTabs(shell: Shell, modifier: Modifier = Modifier, onApart: ((RouterTab) -> Unit)? = null) {
    val apart = stringResource(Res.string.main_tab_apart)
    // a tab carried back from a window of its own over this one shows where it lands
    val homing = shell.pulled?.takeIf { shell.homing && it in shell.apart }
    TabStrip(
        shell.routers.map { it.title } + listOfNotNull(homing?.title) + stringResource(if (LocalCompact.current) Res.string.main_connect_another_short else Res.string.main_connect_another),
        shell.selected,
        { shell.selected = it.coerceAtMost(shell.routers.size) },
        modifier,
        also = if (homing != null) setOf(shell.routers.size) else emptySet(),
        menu = if (onApart == null) null else { index -> shell.routers.getOrNull(index)?.let { tab -> listOf(apart to { onApart(tab) }) }.orEmpty() },
        onDragOut = if (onApart == null) null else { index -> shell.routers.getOrNull(index)?.let(onApart) },
        onMove = shell::move,
        movable = shell.routers.size,
        onPull = if (onApart == null) null else { index -> shell.pulled = index?.let(shell.routers::getOrNull) },
    )
}

@Composable
private fun Routers(shell: Shell, tabsInTitle: Boolean) {
    val tab = shell.routers.getOrNull(shell.selected)
    var windowsDownload by remember(shell) { mutableStateOf(shell.services.standardWindowsDownload) }
    val focus = LocalFocusManager.current
    var nardy by remember { mutableStateOf(false) }
    val nardyTitle = stringResource(Res.string.nardy_title)
    // a tab kept behind the front one would keep what had the keys in it, and they would go into a window not shown
    LaunchedEffect(tab) { focus.clearFocus() }
    val settings = shell.settings.current
    if (settings.backgroundTabs == BackgroundTabs.Memory) {
        val limit = settings.backgroundMemory ?: defaultMemoryLimit
        LaunchedEffect(limit) {
            if (limit == null) return@LaunchedEffect
            while (true) {
                delay(MEMORY_ROUND)
                shell.trim(usedMemory(), limit * MEGABYTE)
            }
        }
    }
    val modal = (tab != null && shell.questions.question != null) || shell.about || shell.updatesShown || nardy || shell.settingsShown || shell.toolsShown ||
        (shell.accessShown && shell.services.browserAccess != null) || shell.searchShown || shell.versionsShown || shell.syncShown || shell.snippetsShown ||
        shell.syncQuestions.question != null || shell.guideShown
    Box(Modifier.fillMaxSize()) {
        ToolArea(shell) {
            val standalone = shell.services.standalone
            if (!tabsInTitle && (standalone || shell.routers.isNotEmpty())) {
                Row(Modifier.fillMaxWidth().background(Theme.palette.raised), verticalAlignment = Alignment.CenterVertically) {
                    if (shell.routers.isEmpty()) {
                        UnstyledIcon(Lucide.Globe, null, Modifier.padding(horizontal = 10.dp).size(16.dp), tint = Theme.palette.muted)
                        Text(stringResource(Res.string.main_web_version), Modifier.weight(1f), style = Theme.type.strong, color = Theme.palette.text, maxLines = 1)
                    } else RouterTabs(shell, if (standalone) Modifier.weight(1f) else Modifier)
                    if (standalone) {
                        val browser = LocalUriHandler.current
                        val language = LocalLocale.current.language
                        ToolbarButton(
                            stringResource(if (LocalCompact.current) Res.string.files_download else Res.string.main_download_client),
                            Lucide.Download,
                            { browser.openUri("download.html?lang=$language") },
                            Modifier.padding(horizontal = 6.dp, vertical = 3.dp).testTag("download-client"),
                            lit = Theme.palette.accent,
                        )
                    }
                }
            }
            if (tab == null) windowsDownload?.let { url ->
                val browser = LocalUriHandler.current
                var failed by remember { mutableStateOf(false) }
                Row(
                    Modifier.fillMaxWidth().background(Theme.palette.raised).padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(if (failed) Res.string.openwrt_web_external_error else Res.string.windows_legacy_notice),
                        Modifier.weight(1f),
                        color = if (failed) Theme.palette.danger else Theme.palette.text,
                    )
                    ToolbarButton(stringResource(Res.string.files_download), Lucide.Download, {
                        try {
                            browser.openUri(url)
                            windowsDownload = null
                        } catch (e: Exception) {
                            failed = true
                        }
                    }, Modifier.testTag("standard-windows-download"), iconOnly = LocalCompact.current)
                    IconButton(Lucide.X, stringResource(Res.string.form_close), { windowsDownload = null }, Modifier.testTag("dismiss-legacy"))
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                // the routers stay composed under the connection screen, so the tabs kept read on
                if (shell.routers.isNotEmpty()) Shown(tab != null) { RouterArea(shell, tab, active = tab != null && !modal) }
                if (tab == null) {
                    ConnectScreen(
                        shell.services,
                        shell.saved,
                        shell.scope,
                        shell.tables,
                        shell.questions,
                        onAbout = { shell.about = true },
                        onSettings = { shell.settingsShown = true },
                        onTools = { shell.toolsShown = true },
                        onVersions = { shell.versionsShown = true },
                        onFleet = { shell.showFleet() },
                        onAssistant = { shell.showAssistant() },
                        updateVersion = shell.updateLabel,
                        onUpdate = { shell.updatesShown = true },
                        probe = settings.probe,
                        picked = shell.picked,
                        onPicked = { shell.picked = null },
                        onLogin = { protocol, duration ->
                            shell.routers.lastOrNull()?.recall?.let {
                                it.access = protocol
                                it.loginMs = duration
                            }
                        },
                        active = !modal,
                    ) { session, address, login ->
                        shell.add(session, address, login)
                    }
                }
            }
        }
        if (tab != null) shell.questions.question?.let { TrustDialog(it) }
        if (shell.updatesShown) AppUpdateDialog(shell.updates) { shell.updatesShown = false }
        if (shell.about) AboutDialog(onUpdates = if (!shell.updates.canCheck && shell.updates.store == null) null else ({
            shell.about = false
            shell.updatesShown = true
        }), onGuide = {
            shell.about = false
            shell.guideStep = 0
        }, onNardy = {
            shell.about = false
            if (tab == null) nardy = true else tab.open(MenuEntry(nardyTitle, window = NARDY_WINDOW))
        }) { shell.about = false }
        if (nardy) NardyDialog { nardy = false }
        if (shell.settingsShown) {
            SettingsDialog(shell.settings, shell.services.browserAccess, onBrowserAccess = {
                shell.settingsShown = false
                shell.accessShown = true
            }, onGuide = {
                shell.settingsShown = false
                shell.guideStep = 0
            }, onSync = if (shell.services.syncLock == null) null else ({
                shell.settingsShown = false
                shell.syncShown = true
            }), syncOn = shell.synchronisation.setup.collectAsState().value != null, themeEditor = shell.themeEditor, updates = shell.updates, rendering = shell.services.renderChoice, tables = shell.tables) { shell.settingsShown = false }
        }
        if (shell.toolsShown) ToolsDialog(router = tab?.session?.takeIf { it.device.platform == Platform.RouterOs && wifiStacks(it.device.packages).isNotEmpty() }) { shell.toolsShown = false }
        if (shell.accessShown) shell.services.browserAccess?.let { BrowserAccessDialog(it) { shell.accessShown = false } }
        if (shell.searchShown) {
            val active = shell.routers + shell.apart
            RouterSearchDialog(shell.search, shell.searchScope?.filter { it in active } ?: active, shell::open, onClient = { router ->
                shell.showDevice(router)
            }) {
                shell.searchShown = false
                shell.searchScope = null
            }
        }
        if (shell.versionsShown) RouterVersionsDialog(shell.versions, shell.saved, shell.tables) { shell.versionsShown = false }
        if (shell.syncShown) SyncDialog(shell.synchronisation, onClose = { shell.syncShown = false })
        if (shell.snippetsShown) SnippetLibrary(shell.snippets) { shell.snippetsShown = false }
        shell.guideStep?.let { StartGuide(shell, it) }
        shell.syncQuestions.question?.let { TrustDialog(it) }
    }
}

@Composable
private fun RouterArea(shell: Shell, tab: RouterTab?, active: Boolean) {
    val compact = LocalCompact.current
    // the panel and its button come with the first saved router
    val listed = shell.saved.routers.collectAsState().value.isNotEmpty()
    val ui = rememberCoroutineScope()
    SizedBox(Modifier.fillMaxSize()) { size ->
        val wide = size.width >= PANEL_WIDE
        val docked = listed && !compact && (shell.settings.current.connectionPanel ?: wide)
        Row(Modifier.fillMaxSize()) {
            if (docked) DockedConnections(shell)
            Box(Modifier.weight(1f).fillMaxHeight()) {
                for (each in keptTabs(shell, tab)) {
                    key(each) {
                        Shown(each === tab) {
                            MainScreen(
                                each,
                                onDisconnect = { shell.disconnect(each) },
                                onDetach = if (shell.canDetach) { window -> shell.detach(each, window) } else null,
                                onAbout = { shell.about = true },
                                onSettings = { shell.settingsShown = true },
                                onTools = { shell.toolsShown = true },
                                onSecure = if (each.login != null) { { shell.secure(each) } } else null,
                                onSearch = { shell.searchShown = true },
                                onFleet = { shell.showFleet() },
                                onAssistant = { shell.showAssistant() },
                                alerts = shell.fleetAlerts,
                                others = (shell.routers + shell.apart).filter { it !== each && it.session.device.platform == each.session.device.platform },
                                updateVersion = shell.updateLabel,
                                onUpdate = { shell.updatesShown = true },
                                leaves = shell.leaving === each,
                                onStay = shell::stay,
                                connections = if (compact) shell.connectionsShown else docked,
                                onConnections = if (!listed) null else ({
                                    if (compact) {
                                        shell.connectionsShown = !shell.connectionsShown
                                    } else {
                                        ui.launch { shell.settings.arrange { it.copy(connectionPanel = !(it.connectionPanel ?: wide)) } }
                                    }
                                }),
                                active = active && each === tab && !(listed && compact && shell.connectionsShown),
                            )
                        }
                    }
                }
                // on a phone the panel slides over the window, and a press beside it closes it
                if (listed && compact && shell.connectionsShown) {
                    Box(Modifier.fillMaxSize().scrim(Theme.palette.workspace.copy(alpha = 0.6f), onDismiss = { shell.connectionsShown = false })) {
                        Connections(shell, Modifier.width(300.dp).fillMaxHeight().pointerInput(Unit) { detectTapGestures { } })
                    }
                }
            }
        }
    }
}

// a router in a window of its own on a desktop. The dialogs of the app, the settings and the search among them, show in the main window
@Composable
fun ApartRouter(shell: Shell, tab: RouterTab) {
    ShellTheme(shell) {
        SizedBox(Modifier.fillMaxSize().background(Theme.palette.workspace)) { size ->
            val compact = size.width < CompactWidth || size.height < CompactHeight
            CompositionLocalProvider(LocalCompact provides compact) {
                TouchMetrics(touchTarget) {
                    HintHost {
                        ToolArea(shell, tab) {
                            MainScreen(
                                tab,
                                onDisconnect = { shell.disconnect(tab) },
                                onDetach = { window -> shell.detach(tab, window) },
                                onAbout = { shell.about = true },
                                onSettings = { shell.settingsShown = true },
                                onTools = { shell.toolsShown = true },
                                onSecure = if (tab.login != null) { { shell.secure(tab) } } else null,
                                onSearch = { shell.searchShown = true },
                                onFleet = { shell.showFleet(tab) },
                                onAssistant = { shell.showAssistant(tab) },
                                alerts = shell.fleetAlerts,
                                others = (shell.routers + shell.apart).filter { it !== tab && it.session.device.platform == tab.session.device.platform },
                                updateVersion = shell.updateLabel,
                                onUpdate = { shell.updatesShown = true },
                                leaves = shell.leaving === tab,
                                onStay = shell::stay,
                            )
                        }
                    }
                }
            }
        }
    }
}

// the tabs composed at once: the front one, and as the settings say the others, all of them or those the memory still holds. Where the
// memory is not measured every tab is kept
private fun keptTabs(shell: Shell, front: RouterTab?): List<RouterTab> = when (shell.settings.current.backgroundTabs) {
    BackgroundTabs.Unload -> listOfNotNull(front)
    BackgroundTabs.Keep -> shell.routers
    BackgroundTabs.Memory -> if (defaultMemoryLimit == null) shell.routers else shell.routers.filter { it === front || it in shell.live }
}

// what stays composed, with its effects running, while it is not shown: it is laid out, drawn and seen by accessibility only when shown
@Composable
internal fun Shown(shown: Boolean, content: @Composable () -> Unit) {
    Layout({ Box(if (shown) Modifier else Modifier.clearAndSetSemantics {}) { content() } }) { measurables, constraints ->
        val placeable = if (shown) measurables.single().measure(constraints) else null
        layout(placeable?.width ?: constraints.minWidth, placeable?.height ?: constraints.minHeight) { placeable?.place(0, 0) }
    }
}

private val MEMORY_ROUND = 15.seconds
private const val MEGABYTE = 1024L * 1024

// the saved routers beside the windows, the tree of the connection screen with a filter of its own. The panel edits the list through a state
// of its own, and a router it opens goes through the connection screen, as one picked there
@Composable
private fun Connections(shell: Shell, modifier: Modifier, collapsed: Boolean = false, onCollapse: ((Boolean) -> Unit)? = null) {
    val palette = Theme.palette
    val state = remember { ConnectState(shell.services, shell.saved, shell.scope, shell.questions) }
    var page by remember { mutableIntStateOf(0) }
    val panel = modifier.background(palette.surface).testTag("connections-panel")
    if (collapsed && onCollapse != null) {
        Column(panel.padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            IconButton(Lucide.ChevronRight, stringResource(Res.string.main_expand_connections), { onCollapse(false) }, Modifier.testTag("connections-expand"))
            IconButton(Lucide.Server, stringResource(Res.string.connect_hosts), { page = 0; onCollapse(false) }, Modifier.testTag("connections-hosts"))
            IconButton(Lucide.SquareTerminal, stringResource(Res.string.snippets_title), { page = 1; onCollapse(false) }, Modifier.testTag("connections-snippets"))
            IconButton(Lucide.Network, stringResource(Res.string.fleet_title), { shell.showFleet() }, Modifier.testTag("connections-fleet"))
            IconButton(Lucide.Package, stringResource(Res.string.versions_title), { shell.versionsShown = true }, Modifier.testTag("connections-versions"))
        }
    }
    Shown(!collapsed) {
        Column(panel) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TabStrip(listOf(stringResource(Res.string.connect_hosts), stringResource(Res.string.snippets_title)), page, { page = it }, Modifier.weight(1f).testTag("connections-tabs"))
                IconButton(Lucide.Network, stringResource(Res.string.fleet_title), { shell.showFleet() }, Modifier.testTag("connections-fleet"))
                IconButton(Lucide.Package, stringResource(Res.string.versions_title), { shell.versionsShown = true }, Modifier.testTag("connections-versions"))
                if (onCollapse != null) IconButton(Lucide.ChevronLeft, stringResource(Res.string.main_collapse_connections), { onCollapse(true) }, Modifier.testTag("connections-collapse"))
            }
            if (page == 0) {
                state.problem?.let { Text(problemText(it), Modifier.padding(horizontal = 8.dp, vertical = 4.dp), color = palette.danger, style = Theme.type.small) }
                SavedTree(
                    shell.saved,
                    shell.tables,
                    state,
                    onOpen = { shell.pick(it, connect = true) },
                    onEdit = { shell.pick(it, connect = false) },
                    modifier = Modifier.weight(1f),
                    opened = { router -> (shell.routers + shell.apart).any { it.address == router.address && (it.login?.user ?: router.user) == router.user } },
                )
            } else {
                ConnectionSnippets(shell, Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
}

// a snippet of the panel opens a new console of the router in the tab and is typed there once the prompt shows, or goes at once into
// every console open in the tabs, as the command to all sessions of SecureCRT
@Composable
private fun ConnectionSnippets(shell: Shell, modifier: Modifier) {
    val tab = shell.routers.getOrNull(shell.selected)
    val runs = tab?.session?.ssh != null
    var everywhere by remember { mutableStateOf(false) }
    val edit = stringResource(Res.string.snippets_edit)
    Column(modifier) {
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Checkbox(everywhere, { everywhere = it }, Modifier.testTag("snippets-everywhere"))
            Text(stringResource(Res.string.snippets_everywhere), Modifier.clickable { everywhere = !everywhere }.hand(), style = Theme.type.small)
        }
        Text(
            stringResource(
                when {
                    everywhere -> Res.string.snippets_everywhere_hint
                    runs -> Res.string.snippets_run_hint
                    else -> Res.string.snippets_no_console
                },
            ),
            Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            color = Theme.palette.muted,
            style = Theme.type.small,
        )
        SnippetPanel(shell.snippets, { snippet ->
            when {
                everywhere -> for (console in (shell.routers + shell.apart).flatMap { it.consoles.open }) shell.scope.launch { typeSnippet(console, snippet.text, snippet.keys) }
                tab != null && runs -> {
                    tab.runSnippet(snippet)
                    shell.connectionsShown = false
                }
            }
        }, listOf(edit to { shell.snippetsShown = true }), Modifier.weight(1f).fillMaxWidth())
    }
}

// the edge of the panel gives it the width it is dragged to, and the settings keep the width once the edge is let go
@Composable
private fun DockedConnections(shell: Shell) {
    val ui = rememberCoroutineScope()
    var dragged by remember { mutableStateOf<Dp?>(null) }
    val width = dragged ?: (shell.settings.current.connectionPanelWidth ?: 260f).dp
    val shown by rememberUpdatedState(width)
    val collapsed = shell.settings.current.connectionPanelCollapsed
    Connections(shell, Modifier.width(if (collapsed) 48.dp else width).fillMaxHeight(), collapsed) { narrow ->
        ui.launch { shell.settings.arrange { it.copy(connectionPanelCollapsed = narrow) } }
    }
    if (collapsed) return
    Box(
        Modifier.width(5.dp).fillMaxHeight().pointerHoverIcon(resizeIcon(1, 0)).testTag("connections-edge").pointerInput(Unit) {
            detectHorizontalDragGestures(onDragEnd = { dragged?.let { kept -> ui.launch { shell.settings.arrange { it.copy(connectionPanelWidth = kept.value) } } } }) { change, drag ->
                change.consume()
                dragged = (shown + drag.toDp()).coerceIn(180.dp, 520.dp)
            }
        },
    ) {
        Box(Modifier.align(Alignment.Center).width(1.dp).fillMaxHeight().background(Theme.palette.line))
    }
}
