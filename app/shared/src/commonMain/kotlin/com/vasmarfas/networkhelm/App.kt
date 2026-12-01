package com.vasmarfas.networkhelm

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.app.LocalAppSettings
import com.vasmarfas.networkhelm.app.LocalSettings
import com.vasmarfas.networkhelm.app.LocalSnippets
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.ui.about.AboutDialog
import com.vasmarfas.networkhelm.ui.about.appIcon
import com.vasmarfas.networkhelm.ui.connect.ConnectScreen
import com.vasmarfas.networkhelm.ui.connect.ConnectState
import com.vasmarfas.networkhelm.ui.connect.SavedTree
import com.vasmarfas.networkhelm.ui.connect.TrustDialog
import com.vasmarfas.networkhelm.ui.connect.problemText
import com.vasmarfas.networkhelm.ui.kit.CompactHeight
import com.vasmarfas.networkhelm.ui.kit.CompactWidth
import com.vasmarfas.networkhelm.ui.kit.HintHost
import com.vasmarfas.networkhelm.ui.kit.LocalCompact
import com.vasmarfas.networkhelm.ui.kit.TabStrip
import com.vasmarfas.networkhelm.ui.kit.scrim
import com.vasmarfas.networkhelm.ui.kit.touchTarget
import com.vasmarfas.networkhelm.ui.main.LocalChangelog
import com.vasmarfas.networkhelm.ui.main.LocalDockerRegistries
import com.vasmarfas.networkhelm.ui.main.LocalDockerTemplates
import com.vasmarfas.networkhelm.ui.main.MainScreen
import com.vasmarfas.networkhelm.ui.main.RouterSearchDialog
import com.vasmarfas.networkhelm.ui.settings.BrowserAccessDialog
import com.vasmarfas.networkhelm.ui.settings.SettingsDialog
import com.vasmarfas.networkhelm.ui.sync.LocalSync
import com.vasmarfas.networkhelm.ui.sync.SyncDialog
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import com.vasmarfas.networkhelm.ui.theme.Theme
import com.vasmarfas.networkhelm.ui.theme.TouchMetrics
import com.vasmarfas.networkhelm.ui.tools.ToolsDialog
import com.vasmarfas.networkhelm.ui.tools.wifiStacks
import com.vasmarfas.networkhelm.ui.workspace.resizeIcon
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.main_connect_another
import networkhelm.app.shared.generated.resources.main_connect_another_short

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
    val theme = shell.settings.drawnTheme().let { it.copy(metrics = it.metrics.copy(row = it.metrics.row + settings.rowSpacing.dp)) }
    key(settings.language.takeIf { relocalize }) {
        CompositionLocalProvider(LocalSettings provides settings, LocalAppSettings provides shell.settings, LocalSnippets provides shell.snippets, LocalChangelog provides shell.services.changelog, LocalDockerTemplates provides shell.dockerTemplates, LocalDockerRegistries provides shell.dockerRegistries, LocalSync provides shell.syncAccess) {
            NetworkHelmTheme(theme, theme.isDark(settings.dark, isSystemInDarkTheme()), settings.scale, content)
        }
    }
}

@Composable
fun App(shell: Shell, tabsInTitle: Boolean = false) {
    LaunchedEffect(shell) { shell.settings.load() }
    LaunchedEffect(shell) { shell.saved.load() }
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
        BoxWithConstraints(Modifier.fillMaxSize().background(Theme.palette.workspace).windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))) {
            val compact = maxWidth < CompactWidth || maxHeight < CompactHeight
            CompositionLocalProvider(LocalCompact provides compact) { TouchMetrics(touchTarget) { HintHost { Box(Modifier.imePadding()) { Routers(shell, tabsInTitle) } } } }
        }
    }
}

@Composable
fun TitleBarContent(shell: Shell, modifier: Modifier, tabs: Modifier) {
    Row(modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
        Image(appIcon(), null, Modifier.padding(horizontal = 10.dp).size(16.dp))
        if (shell.routers.isEmpty()) Text("NetworkHelm", style = Theme.type.strong, maxLines = 1) else RouterTabs(shell, tabs)
    }
}

@Composable
fun TitleBarName(name: String, modifier: Modifier) {
    Text(name, modifier, style = Theme.type.strong, maxLines = 1)
}

@Composable
private fun RouterTabs(shell: Shell, modifier: Modifier = Modifier) {
    TabStrip(
        shell.routers.map { it.title } + stringResource(if (LocalCompact.current) Res.string.main_connect_another_short else Res.string.main_connect_another),
        shell.selected,
        { shell.selected = it },
        modifier,
    )
}

@Composable
private fun Routers(shell: Shell, tabsInTitle: Boolean) {
    val tab = shell.routers.getOrNull(shell.selected)
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().background(Theme.palette.workspace)) {
            if (shell.routers.isNotEmpty() && !tabsInTitle) {
                Row(Modifier.fillMaxWidth().background(Theme.palette.raised)) { RouterTabs(shell) }
            }
            if (tab == null) {
                // another copy of the app may have saved routers since this one read the list
                LaunchedEffect(Unit) { shell.saved.load() }
                ConnectScreen(
                    shell.services,
                    shell.saved,
                    shell.scope,
                    shell.tables,
                    shell.questions,
                    onAbout = { shell.about = true },
                    onSettings = { shell.settingsShown = true },
                    onTools = { shell.toolsShown = true },
                    probe = shell.settings.current.probe,
                    picked = shell.picked,
                    onPicked = { shell.picked = null },
                ) { session, address, login ->
                    shell.add(session, address, login)
                }
            } else {
                val compact = LocalCompact.current
                // the panel and its button come with the first saved router
                val listed = shell.saved.routers.collectAsState().value.isNotEmpty()
                val ui = rememberCoroutineScope()
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val wide = maxWidth >= PANEL_WIDE
                    val docked = listed && !compact && (shell.settings.current.connectionPanel ?: wide)
                    Row(Modifier.fillMaxSize()) {
                        if (docked) DockedConnections(shell)
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            key(tab) {
                                MainScreen(
                                    tab,
                                    onDisconnect = { shell.disconnect(tab) },
                                    onDetach = if (shell.canDetach) { window -> shell.detach(tab, window) } else null,
                                    onAbout = { shell.about = true },
                                    onSettings = { shell.settingsShown = true },
                                    onTools = { shell.toolsShown = true },
                                    onSecure = if (tab.login != null) { { shell.secure(tab) } } else null,
                                    onSearch = { shell.searchShown = true },
                                    others = shell.routers.filter { it !== tab && it.session.device.platform == tab.session.device.platform },
                                    release = shell.release,
                                    leaves = shell.leaving === tab,
                                    onStay = shell::stay,
                                    connections = if (compact) shell.connectionsShown else docked,
                                    onConnections = if (!listed) null else ({
                                        if (compact) {
                                            shell.connectionsShown = !shell.connectionsShown
                                        } else {
                                            ui.launch { shell.settings.arrange { it.copy(connectionPanel = !(it.connectionPanel ?: wide)) } }
                                        }
                                    }),
                                )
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
        }
        if (tab != null) shell.questions.question?.let { TrustDialog(it) }
        if (shell.about) AboutDialog { shell.about = false }
        if (shell.settingsShown) {
            SettingsDialog(shell.settings, shell.services.browserAccess, onBrowserAccess = {
                shell.settingsShown = false
                shell.accessShown = true
            }, onSync = if (shell.services.syncLock == null) null else ({
                shell.settingsShown = false
                shell.syncShown = true
            }), syncOn = shell.synchronisation.setup.collectAsState().value != null, themeEditor = shell.themeEditor, updates = shell.services.releases != null, rendering = shell.services.renderChoice, tables = shell.tables) { shell.settingsShown = false }
        }
        if (shell.toolsShown) ToolsDialog(router = tab?.session?.takeIf { it.device.platform == Platform.RouterOs && wifiStacks(it.device.packages).isNotEmpty() }) { shell.toolsShown = false }
        if (shell.accessShown) shell.services.browserAccess?.let { BrowserAccessDialog(it) { shell.accessShown = false } }
        if (shell.searchShown) RouterSearchDialog(shell.search, shell.routers, shell::open) { shell.searchShown = false }
        if (shell.syncShown) SyncDialog(shell.synchronisation, onClose = { shell.syncShown = false })
        shell.syncQuestions.question?.let { TrustDialog(it) }
    }
}

// the saved routers beside the windows, the tree of the connection screen with a filter of its own. The panel edits the list through a state
// of its own, and a router it opens goes through the connection screen, as one picked there
@Composable
private fun Connections(shell: Shell, modifier: Modifier) {
    val palette = Theme.palette
    val state = remember { ConnectState(shell.services, shell.saved, shell.scope, shell.questions) }
    Column(modifier.background(palette.surface).testTag("connections-panel")) {
        state.problem?.let { Text(problemText(it), Modifier.padding(horizontal = 8.dp, vertical = 4.dp), color = palette.danger, style = Theme.type.small) }
        SavedTree(
            shell.saved,
            shell.tables,
            state,
            onOpen = { shell.pick(it, connect = true) },
            onEdit = { shell.pick(it, connect = false) },
            modifier = Modifier.weight(1f),
            opened = { router -> shell.routers.any { it.address == router.address && (it.login?.user ?: router.user) == router.user } },
        )
    }
}

// the edge of the panel gives it the width it is dragged to, and the settings keep the width once the edge is let go
@Composable
private fun DockedConnections(shell: Shell) {
    val ui = rememberCoroutineScope()
    var dragged by remember { mutableStateOf<Dp?>(null) }
    val width = dragged ?: (shell.settings.current.connectionPanelWidth ?: 260f).dp
    val shown by rememberUpdatedState(width)
    Connections(shell, Modifier.width(width).fillMaxHeight())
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
