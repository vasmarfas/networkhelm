package com.vasmarfas.networkhelm.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.window.ApplicationScope
import kotlinx.coroutines.future.await
import kotlin.concurrent.thread
import kotlin.system.exitProcess

private const val QUIT_MILLIS = 2_000L

// a read from a socket does not see cancellation: an open session would keep the process after its last window
fun ApplicationScope.quit() {
    thread(isDaemon = true) {
        Thread.sleep(QUIT_MILLIS)
        exitProcess(0)
    }
    exitApplication()
}

// MobaRTE takes the window of the copy in its tab along when it ends, and the process would stay without a window
@Composable
fun ApplicationScope.EndWithTabHost() {
    val host = tabHost ?: return
    LaunchedEffect(host) {
        host.onExit().await()
        quit()
    }
}
