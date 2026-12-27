package com.vasmarfas.networkhelm.ui.main

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.ui.editor.EditorState
import com.vasmarfas.networkhelm.ui.theme.Theme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// what was typed into a window and what runs in it stay with the window while it is not drawn, minimized or under another one on a
// phone, and when it moves to a window of the system
@Stable
internal abstract class KeptWindow {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val fields = HashMap<String, TextFieldState>()
    private val works = HashMap<String, WindowWork>()
    val editors = mutableStateMapOf<String, EditorState>()

    fun field(name: String, text: String = "") = fields.getOrPut(name) { TextFieldState(text) }

    fun work(name: String) = works.getOrPut(name) { WindowWork(scope) }

    fun close() = scope.cancel()
}

// one thing at a time a window asks of the host, and what came of it
@Stable
internal class WindowWork(private val scope: CoroutineScope) {
    val said = mutableStateListOf<String>()
    var running by mutableStateOf(false)
        private set
    var done by mutableStateOf<String?>(null)
        private set
    var problem by mutableStateOf<String?>(null)
        private set

    // a change cut in the middle would stay half made, so it goes on to its end after the window closed too; what only streams stops
    fun start(stops: Boolean = false, step: suspend () -> String?) {
        if (running) return
        running = true
        said.clear()
        done = null
        problem = null
        scope.launch {
            try {
                done = if (stops) step() else withContext(NonCancellable) { step() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                problem = e.message ?: e.toString()
            } finally {
                running = false
            }
        }
    }
}

@Composable
internal fun Outcome(work: WindowWork) {
    val palette = Theme.palette
    work.problem?.let { Text(deviceMessage(it), Modifier.padding(horizontal = 12.dp), color = palette.danger, style = Theme.type.small) }
    work.done?.let { Text(it, Modifier.padding(horizontal = 12.dp), color = palette.success, style = Theme.type.small) }
}
