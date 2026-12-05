package com.vasmarfas.networkhelm

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.requiredHeightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.vasmarfas.networkhelm.app.ClearTypeLayer
import com.vasmarfas.networkhelm.app.ResizeEdges
import com.vasmarfas.networkhelm.app.WindowFailures
import com.vasmarfas.networkhelm.app.WorkspaceBackground
import com.vasmarfas.networkhelm.app.desktopServices
import com.vasmarfas.networkhelm.app.quit
import com.vasmarfas.networkhelm.app.rememberFrameState
import com.vasmarfas.networkhelm.app.reportStartupFailure
import com.vasmarfas.networkhelm.ui.about.appIcon
import com.vasmarfas.networkhelm.ui.kit.HintHost
import com.vasmarfas.networkhelm.ui.kit.TextMenus
import com.vasmarfas.networkhelm.ui.main.PathWindow
import com.vasmarfas.networkhelm.ui.settings.BrowserAccessMark
import com.vasmarfas.networkhelm.ui.terminal.BossTerminal
import com.vasmarfas.networkhelm.ui.terminal.LocalTerminal
import kotlinx.coroutines.delay
import org.jetbrains.jewel.window.DecoratedWindow
import org.jetbrains.jewel.window.TitleBar
import org.jetbrains.jewel.window.newFullscreenControls
import org.jetbrains.jewel.window.utils.clientRegion

fun main() {
    try {
        startApplication()
    } catch (e: Throwable) {
        reportStartupFailure(e)
        throw e
    }
}

private fun startApplication() = application {
    val scope = rememberCoroutineScope()
    val shell = remember { Shell(desktopServices(), scope, canDetach = true) }
    if (System.getProperty("networkhelm.appcds") != null) {
        LaunchedEffect(Unit) {
            delay(5000)
            exitApplication()
        }
    }
    WindowFailures {
        ShellTheme(shell, relocalize = false) {
            Frame(shell.settings.current.scale) {
                val tab = shell.routers.getOrNull(shell.selected)
                val frame = rememberFrameState(shell.services.storage)
                val main = remember { mutableStateOf<ComposeWindow?>(null) }
                DecoratedWindow(
                    onCloseRequest = { shell.quit { quit() } },
                    state = frame,
                    title = tab?.let { "${it.session.device.identity} (${it.address}) — NetworkHelm" } ?: "NetworkHelm",
                    icon = appIcon(),
                ) {
                    SideEffect { main.value = window }
                    ClearTypeLayer()
                    WorkspaceBackground()
                    TitleBar(Modifier.requiredHeightIn(min = 32.dp).newFullscreenControls(), style = titleBarStyle(shell)) {
                        ShellTheme(shell) { TitleBarContent(shell, Modifier.align(Alignment.Start), Modifier.clientRegion("routers")) }
                        shell.services.browserAccess?.let { access ->
                            ShellTheme(shell) { BrowserAccessMark(access, Modifier.align(Alignment.End).clientRegion("access")) { shell.accessShown = true } }
                        }
                    }
                    CompositionLocalProvider(LocalTerminal provides { channel, modifier -> BossTerminal(channel, modifier) }) {
                        ResizeEdges { MenuLook(shell) { App(shell, tabsInTitle = true) } }
                    }
                }
                for (window in shell.detached) {
                    key(window) {
                        val name = "${window.spec.title} — ${window.tab.session.device.identity}"
                        // what a detached window opens goes to the workspace of the main window, which would stay behind it
                        fun shown() {
                            shell.routers.indexOf(window.tab).takeIf { it >= 0 }?.let { shell.selected = it }
                            frame.isMinimized = false
                            main.value?.toFront()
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

@Composable
private fun MenuLook(shell: Shell, content: @Composable () -> Unit) {
    val dark = shell.settings.theme.isDark(shell.settings.current.dark, isSystemInDarkTheme())
    TextMenus(dark, content)
}
