package com.vasmarfas.networkhelm.ui.kit

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent

// window-wide key handlers for desktop frames, which fire even when no widget holds the focus
class WindowKeys {
    internal var blocked = 0
    private val handlers = ArrayList<(KeyEvent) -> Boolean>()

    fun add(handler: (KeyEvent) -> Boolean): () -> Unit {
        handlers += handler
        return { val _ = handlers.remove(handler) }
    }

    fun dispatch(event: KeyEvent): Boolean {
        if (blocked > 0) return false
        for (i in handlers.lastIndex downTo 0) if (handlers[i](event)) return true
        return false
    }
}

val LocalWindowKeys = staticCompositionLocalOf<WindowKeys?> { null }

@Composable
internal fun BlockWindowKeys() {
    val keys = LocalWindowKeys.current ?: return
    DisposableEffect(keys) {
        keys.blocked++
        onDispose { keys.blocked-- }
    }
}

@Composable
internal fun WindowKeyHandler(keys: WindowKeys?, enabled: Boolean, handler: (KeyEvent) -> Boolean) {
    val current by rememberUpdatedState(handler)
    DisposableEffect(keys, enabled) {
        if (keys == null || !enabled) return@DisposableEffect onDispose {}
        val remove = keys.add { current(it) }
        onDispose(remove)
    }
}

@Composable
internal fun WindowKeyScope(enabled: Boolean, handler: (KeyEvent) -> Boolean, content: @Composable BoxScope.() -> Unit) {
    val window = LocalWindowKeys.current
    val keys = window ?: remember { WindowKeys() }
    WindowKeyHandler(keys, enabled, handler)
    CompositionLocalProvider(LocalWindowKeys provides keys) {
        val modifier = Modifier.fillMaxSize()
        Box(if (window == null) modifier.onPreviewKeyEvent(keys::dispatch) else modifier, content = content)
    }
}
