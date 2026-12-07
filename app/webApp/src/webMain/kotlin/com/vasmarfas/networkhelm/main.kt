package com.vasmarfas.networkhelm

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import com.vasmarfas.networkhelm.app.WebApp
import com.vasmarfas.networkhelm.ui.terminal.LocalTerminal
import com.vasmarfas.networkhelm.ui.terminal.WebTerminal

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    ComposeViewport {
        CompositionLocalProvider(LocalTerminal provides { channel, modifier -> WebTerminal(channel, modifier) }) {
            WebApp()
        }
    }
}
