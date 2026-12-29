package com.vasmarfas.networkhelm

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.vasmarfas.networkhelm.app.ClearTypeLayer
import com.vasmarfas.networkhelm.app.EndWithTabHost
import com.vasmarfas.networkhelm.app.Launch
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
import com.vasmarfas.networkhelm.ui.kit.HintHost
import com.vasmarfas.networkhelm.ui.kit.LocalWindowKeys
import com.vasmarfas.networkhelm.ui.kit.TextMenus
import com.vasmarfas.networkhelm.ui.kit.WindowKeys
import com.vasmarfas.networkhelm.ui.main.PathWindow
import com.vasmarfas.networkhelm.ui.terminal.DesktopTerminal
import com.vasmarfas.networkhelm.ui.terminal.LocalTerminal
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.delay
import java.awt.GraphicsEnvironment
import java.io.File

fun main(args: Array<String>) {
    try {
        // JBR 17 turns its HiDPI scaling off before Windows 8.1 by os.version but still divides the coordinates by the system dpi
        val version = System.getProperty("os.version")
        if (version == "6.1" || version == "6.2") {
            System.setProperty("os.version", "6.3")
            GraphicsEnvironment.getLocalGraphicsEnvironment()
            System.setProperty("os.version", version)
        }
        val directory = applicationDirectory()
        val launches = launches(args.toList(), directory) ?: return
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
        val tab = shell.routers.getOrNull(shell.selected)
        val frame = rememberFrameState(shell.services.storage)
        val keys = remember { WindowKeys() }
        Window(
            onCloseRequest = { shell.quit { quit() } },
            state = frame,
            title = tab?.let { "${it.session.device.identity} (${it.address}) — NetworkHelm" } ?: "NetworkHelm",
            icon = appIcon(),
            onPreviewKeyEvent = keys::dispatch,
        ) {
            LaunchedEffect(shell) {
                for (launch in launches) {
                    shell.open(launch)
                    frame.isMinimized = false
                    window.toFront()
                }
            }
            ClearTypeLayer()
            ShellTheme(shell, relocalize = false) { WorkspaceBackground() }
            CompositionLocalProvider(LocalTerminal provides { channel, modifier -> DesktopTerminal(channel, modifier) }, LocalWindowKeys provides keys) {
                MenuLook(shell) { App(shell, shown = rememberShown()) }
            }
        }
        for (window in shell.detached) {
            key(window) {
                Window(
                    onCloseRequest = { shell.attach(window) },
                    state = rememberWindowState(size = window.size),
                    title = "${window.spec.title} — ${window.tab.session.device.identity}",
                    icon = appIcon(),
                ) {
                    ClearTypeLayer()
                    ShellTheme(shell) {
                        WorkspaceBackground()
                        MenuLook(shell) {
                            HintHost {
                                PathWindow(window.tab.session, window.spec, shell.tables, window.tab::openItem, window.tab::open) {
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

@Composable
private fun MenuLook(shell: Shell, content: @Composable () -> Unit) {
    val dark = shell.settings.theme.isDark(shell.settings.current.dark, isSystemInDarkTheme())
    TextMenus(dark, content)
}
