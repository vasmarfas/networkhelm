package com.vasmarfas.networkhelm

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeightIn
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.awt.SwingWindow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.vasmarfas.networkhelm.app.ClearTypeLayer
import com.vasmarfas.networkhelm.app.EndWithTabHost
import com.vasmarfas.networkhelm.app.Launch
import com.vasmarfas.networkhelm.app.ResizeEdges
import com.vasmarfas.networkhelm.app.WindowFailures
import com.vasmarfas.networkhelm.app.WorkspaceBackground
import com.vasmarfas.networkhelm.app.applicationDirectory
import com.vasmarfas.networkhelm.app.desktopServices
import com.vasmarfas.networkhelm.app.launches
import com.vasmarfas.networkhelm.app.quit
import com.vasmarfas.networkhelm.app.rememberFrameState
import com.vasmarfas.networkhelm.app.rememberShown
import com.vasmarfas.networkhelm.app.reportStartupFailure
import com.vasmarfas.networkhelm.app.trainTables
import com.vasmarfas.networkhelm.ui.about.appIcon
import com.vasmarfas.networkhelm.ui.chart.LocalCharts
import com.vasmarfas.networkhelm.ui.kit.HintHost
import com.vasmarfas.networkhelm.ui.kit.LocalWindowKeys
import com.vasmarfas.networkhelm.ui.kit.TextMenus
import com.vasmarfas.networkhelm.ui.kit.WindowKeys
import com.vasmarfas.networkhelm.ui.main.PathWindow
import com.vasmarfas.networkhelm.ui.main.RouterTab
import com.vasmarfas.networkhelm.ui.settings.BrowserAccessMark
import com.vasmarfas.networkhelm.ui.terminal.DesktopTerminal
import com.vasmarfas.networkhelm.ui.terminal.LocalTerminal
import com.vasmarfas.networkhelm.ui.theme.Theme
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.delay
import org.jetbrains.jewel.foundation.util.JewelLogger
import org.jetbrains.jewel.window.DecoratedWindow
import org.jetbrains.jewel.window.TitleBar
import org.jetbrains.jewel.window.newFullscreenControls
import org.jetbrains.jewel.window.utils.clientRegion
import java.awt.GraphicsEnvironment
import java.awt.MouseInfo
import java.awt.Window.Type
import java.io.File
import kotlin.concurrent.thread
import kotlin.math.roundToInt

fun main(args: Array<String>) {
    if (System.getProperty("networkhelm.appcds") == "verify") {
        val launcher = File(System.getProperty("jpackage.app-path"))
        check(launcher.parentFile == File(System.getProperty("user.dir"))) { "user.dir must point to the launcher directory" }
        return
    }
    try {
        val directory = applicationDirectory()
        val launches = launches(args.toList(), directory) ?: return
        if (System.getProperty("os.name").startsWith("Windows")) {
            thread(isDaemon = true, name = "window-theme") {
                JewelLogger.getInstance("NetworkHelm")
                GraphicsEnvironment.getLocalGraphicsEnvironment().availableFontFamilyNames
                darkFrame
                lightFrame
            }
        }
        startApplication(directory, launches)
    } catch (e: Throwable) {
        reportStartupFailure(e)
        throw e
    }
}

private fun startApplication(directory: File, launches: ReceiveChannel<Launch>) = application {
    val scope = rememberCoroutineScope()
    val shell = remember { Shell(desktopServices(directory), scope, canDetach = true) }
    val archive = System.getProperty("networkhelm.appcds")
    if (archive != null) {
        LaunchedEffect(Unit) {
            if (archive == "train") shell.trainTables() else delay(5000)
            exitApplication()
        }
    }
    EndWithTabHost()
    WindowFailures {
        ShellTheme(shell, relocalize = false) {
            Frame(shell.settings.current.scale) {
                val tab = shell.routers.getOrNull(shell.selected)
                val frame = rememberFrameState(shell.services.storage)
                val main = remember { mutableStateOf<ComposeWindow?>(null) }
                // what brings forward the window of a router that left the main window for one of its own
                val apart = remember { HashMap<RouterTab, () -> Unit>() }
                fun front() {
                    frame.isMinimized = false
                    main.value?.toFront()
                }
                LaunchedEffect(shell) {
                    for (launch in launches) {
                        val raise = shell.open(launch)?.let { apart[it] }
                        if (raise != null) raise() else front()
                    }
                }
                val keys = remember { WindowKeys() }
                DecoratedWindow(
                    onCloseRequest = { shell.quit { quit() } },
                    state = frame,
                    title = tab?.let(::frameTitle) ?: "NetworkHelm",
                    icon = appIcon(),
                    onPreviewKeyEvent = keys::dispatch,
                ) {
                    SideEffect { main.value = window }
                    val shown = rememberShown()
                    ClearTypeLayer()
                    WorkspaceBackground()
                    TitleBar(Modifier.requiredHeightIn(min = 32.dp).newFullscreenControls(), style = titleBarStyle(shell)) {
                        ShellTheme(shell) { TitleBarContent(shell, Modifier.align(Alignment.Start), Modifier.clientRegion("routers"), shell::separate) }
                        shell.services.browserAccess?.let { access ->
                            ShellTheme(shell) { BrowserAccessMark(access, Modifier.align(Alignment.End).clientRegion("access")) { shell.accessShown = true } }
                        }
                    }
                    CompositionLocalProvider(LocalTerminal provides { channel, modifier -> DesktopTerminal(channel, modifier) }, LocalWindowKeys provides keys) {
                        ResizeEdges { MenuLook(shell) { App(shell, tabsInTitle = true, shown = shown) } }
                    }
                }
                // the dialogs of the app show in the main window, whichever window opened them
                val dialog = shell.about || shell.settingsShown || shell.toolsShown || shell.searchShown || shell.syncShown || shell.accessShown || shell.snippetsShown
                LaunchedEffect(dialog) { if (dialog) front() }
                LaunchedEffect(shell.toolRequest) { if (shell.toolRequest > 0) front() }
                LaunchedEffect(shell.searchTarget) {
                    shell.searchTarget?.let { router ->
                        apart[router]?.invoke()
                        shell.searchTarget = null
                    }
                }
                shell.pulled?.takeUnless { shell.homing }?.let { TabGhost(shell, it.title) }
                // the tab of a window of its own carried over the main window lands in its strip when let go
                val carried = shell.pulled?.takeIf { it in shell.apart }
                LaunchedEffect(carried) {
                    shell.homing = false
                    if (carried == null) return@LaunchedEffect
                    while (true) {
                        val at = MouseInfo.getPointerInfo()?.location
                        shell.homing = at != null && main.value?.bounds?.contains(at) == true
                        delay(POINTER_ROUND)
                    }
                }
                for (router in shell.apart) {
                    key(router) {
                        // the window takes the place where the tab was let go, under the pointer
                        val state = remember {
                            val at = MouseInfo.getPointerInfo()?.location
                            WindowState(position = at?.let { WindowPosition((it.x - 120).dp, (it.y - 16).dp) } ?: WindowPosition.PlatformDefault, size = frame.size * 0.8f)
                        }
                        val apartKeys = remember { WindowKeys() }
                        DecoratedWindow(
                            onCloseRequest = { shell.rejoin(router) },
                            state = state,
                            title = frameTitle(router),
                            icon = appIcon(),
                            onPreviewKeyEvent = apartKeys::dispatch,
                        ) {
                            DisposableEffect(window) {
                                apart[router] = {
                                    state.isMinimized = false
                                    window.toFront()
                                }
                                onDispose { apart.remove(router) }
                            }
                            val leaves = shell.leaving === router
                            LaunchedEffect(leaves) { if (leaves) apart[router]?.invoke() }
                            ClearTypeLayer()
                            WorkspaceBackground()
                            TitleBar(Modifier.requiredHeightIn(min = 32.dp).newFullscreenControls(), style = titleBarStyle(shell)) {
                                ShellTheme(shell) {
                                    ApartTitleBarContent(shell, router, Modifier.align(Alignment.Start), Modifier.clientRegion("router")) {
                                        val at = MouseInfo.getPointerInfo()?.location
                                        if (at != null && main.value?.bounds?.contains(at) == true) shell.rejoin(router)
                                    }
                                }
                            }
                            CompositionLocalProvider(LocalTerminal provides { channel, modifier -> DesktopTerminal(channel, modifier) }, LocalWindowKeys provides apartKeys) {
                                ResizeEdges { MenuLook(shell) { ApartRouter(shell, router) } }
                            }
                        }
                    }
                }
                for (window in shell.detached) {
                    key(window) {
                        val name = "${window.spec.title} — ${window.tab.session.device.identity}"
                        // what a detached window opens goes to the workspace of the window of its router, which would stay behind it
                        fun shown() {
                            val raise = apart[window.tab]
                            if (raise != null) {
                                raise()
                            } else {
                                shell.routers.indexOf(window.tab).takeIf { it >= 0 }?.let { shell.selected = it }
                                front()
                            }
                        }
                        DecoratedWindow(
                            onCloseRequest = { shell.attach(window) },
                            state = rememberWindowState(size = window.size),
                            title = name,
                            icon = appIcon(),
                        ) {
                            ClearTypeLayer()
                            TitleBar(Modifier.requiredHeightIn(min = 32.dp).newFullscreenControls(), style = titleBarStyle(shell)) {
                                ShellTheme(shell) { TitleBarName(name, Modifier.align(Alignment.CenterHorizontally)) }
                            }
                            ShellTheme(shell) {
                                WorkspaceBackground()
                                MenuLook(shell) {
                                    ResizeEdges {
                                        HintHost {
                                            CompositionLocalProvider(LocalCharts provides window.tab.charts) {
                                                PathWindow(
                                                    window.tab.session,
                                                    window.spec,
                                                    shell.tables,
                                                    { title, path, id, named, prefill, order, listed ->
                                                        window.tab.openItem(title, path, id, named, prefill, order, listed)
                                                        shown()
                                                    },
                                                    { entry ->
                                                        window.tab.open(entry)
                                                        shown()
                                                    },
                                                ) {
                                                    shell.detached.remove(window)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// a tab dragged off a strip follows the pointer beyond the windows, a little below it so that the pointer stays over what is under
// it. A utility window keeps out of the taskbar and takes no focus
@Composable
private fun TabGhost(shell: Shell, title: String) {
    val scale = shell.settings.current.scale
    SwingWindow(
        create = {
            ComposeWindow().apply {
                type = Type.UTILITY
                isUndecorated = true
                isAlwaysOnTop = true
                focusableWindowState = false
                setSize((GHOST_WIDTH * scale).roundToInt(), (GHOST_HEIGHT * scale).roundToInt())
                MouseInfo.getPointerInfo()?.location?.let { setLocation(it.x + GHOST_SHIFT, it.y + GHOST_SHIFT) }
            }
        },
        dispose = ComposeWindow::dispose,
    ) {
        LaunchedEffect(window) {
            while (true) {
                MouseInfo.getPointerInfo()?.location?.let { window.setLocation(it.x + GHOST_SHIFT, it.y + GHOST_SHIFT) }
                delay(POINTER_ROUND)
            }
        }
        ShellTheme(shell) {
            val palette = Theme.palette
            Row(
                Modifier.fillMaxSize().background(palette.raised).border(1.dp, palette.accent).padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Image(appIcon(), null, Modifier.size(16.dp))
                TitleBarName(title, Modifier)
            }
        }
    }
}

private const val POINTER_ROUND = 16L
private const val GHOST_WIDTH = 220
private const val GHOST_HEIGHT = 34
private const val GHOST_SHIFT = 14

private fun frameTitle(tab: RouterTab) = "${tab.session.device.identity} (${tab.address}) \u2014 NetworkHelm"

@Composable
private fun MenuLook(shell: Shell, content: @Composable () -> Unit) {
    val dark = shell.settings.theme.isDark(shell.settings.current.dark, isSystemInDarkTheme())
    TextMenus(dark, content)
}
