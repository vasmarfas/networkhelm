@file:JvmName("DesktopTerminalKt")

package com.vasmarfas.networkhelm.ui.terminal

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import com.vasmarfas.networkhelm.app.LocalSettings
import com.vasmarfas.networkhelm.ssh.ShellChannel
import com.vasmarfas.networkhelm.ui.kit.isShiftInsert
import com.vasmarfas.networkhelm.ui.kit.rememberCopier
import com.vasmarfas.networkhelm.ui.theme.Theme
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction

internal actual val terminalScrollback = true
internal actual val supportsCopyOnSelect = true

private class DesktopConsole(shell: ShellChannel, lines: Int) {
    val modes = (shell as? KeptShell)?.modes ?: TerminalMouse()
    val reader = SshProcessHandle(shell)
    val keys = Channel<ByteArray>(Channel.UNLIMITED)
    val screen = TerminalScreen(120, 40, lines) { keys.trySend(it.encodeToByteArray()) }
    var display by mutableStateOf(screen, neverEqualPolicy())
    var start by mutableIntStateOf(-1)
    var end by mutableIntStateOf(-1)

    fun scroll(delta: Int) {
        screen.scroll(delta)
        start = -1
        end = -1
        display = screen
    }

    fun send(text: String) {
        scroll(-screen.offset)
        keys.trySend(text.encodeToByteArray())
    }
}

@Composable
fun DesktopTerminal(shell: ShellChannel, modifier: Modifier) {
    val kept = shell as? KeptShell
    val settings = LocalSettings.current
    val lines = settings.terminalLines
    val copyOnSelect = settings.terminalCopyOnSelect
    val opened = remember(shell) { kept?.screen == null }
    val console = remember(shell) {
        kept?.screen as? DesktopConsole ?: DesktopConsole(shell, lines).also {
            if (kept != null) {
                kept.screen = it
                kept.release = { it.keys.close() }
            }
        }
    }
    val screen = console.screen
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    var focused by remember { mutableStateOf(false) }
    val palette = terminalPalette()
    val font = Theme.type.mono
    val bold = remember(font) { font.copy(fontWeight = FontWeight.Bold) }
    val measurer = rememberTextMeasurer(cacheSize = 512)
    val metrics = measurer.measure("M", font).size
    val width = metrics.width.coerceAtLeast(1)
    val height = metrics.height.coerceAtLeast(1)
    var area by remember { mutableStateOf(IntSize.Zero) }
    val copier = rememberCopier()
    val paste = terminalPaste { console.send(screen.paste(it)) }
    fun copy() {
        val text = screen.selection(console.start, console.end)
        if (text.isNotEmpty()) copier.copy(text)
    }

    LaunchedEffect(console, area, width, height) {
        if (area.width < width || area.height < height) return@LaunchedEffect
        val columns = area.width / width
        val rows = area.height / height
        if (columns != screen.columns || rows != screen.rows) {
            screen.resize(columns, rows)
            console.scroll(0)
            shell.resize(columns, rows)
        }
    }
    LaunchedEffect(console, lines) {
        screen.limit = lines
        console.display = screen
    }
    LaunchedEffect(console) {
        if (opened || kept?.keyboard == true) focus.requestFocus()
        launch { for (bytes in console.keys) shell.write(bytes) }
        while (true) {
            val text = console.reader.read() ?: break
            if (kept == null) console.modes.read(text)
            screen.write(text)
            console.display = screen
            yield()
        }
    }

    Canvas(
        modifier.clipToBounds().onSizeChanged { area = it }
            .focusRequester(focus)
            .onFocusChanged { change ->
                focused = change.isFocused
                // a layout swap disposes this scope before the next frame and the new layout restores the focus
                if (kept != null) scope.launch {
                    withFrameNanos { }
                    kept.keyboard = focused
                }
            }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val shortcut = event.isMetaPressed || event.isCtrlPressed && event.isShiftPressed
                when {
                    event.isShiftInsert || shortcut && event.key == Key.V -> paste()
                    shortcut && event.key == Key.C || event.isCtrlPressed && event.key == Key.Insert -> copy()
                    event.isShiftPressed && event.key == Key.PageUp -> console.scroll(screen.rows)
                    event.isShiftPressed && event.key == Key.PageDown -> console.scroll(-screen.rows)
                    else -> console.send(event.terminalKey(console.modes) ?: return@onPreviewKeyEvent false)
                }
                true
            }
            .focusable()
            .pointerInput(console, width, height, copyOnSelect, copier) {
                awaitPointerEventScope {
                    var selecting = false
                    var anchor = -1
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.first()
                        val column = (change.position.x / width).toInt().coerceIn(0, screen.columns - 1)
                        val row = (change.position.y / height).toInt().coerceIn(0, screen.rows - 1)
                        val index = row * screen.columns + column
                        val report = console.modes.wanted && !event.keyboardModifiers.isShiftPressed && screen.offset == 0
                        when (event.type) {
                            PointerEventType.Scroll -> {
                                val delta = change.scrollDelta.y
                                if (delta == 0f) continue
                                if (report) console.keys.trySend(console.modes.wheel(column + 1, row + 1, down = delta > 0))
                                else console.scroll(if (delta > 0) -3 else 3)
                            }
                            PointerEventType.Press -> {
                                focus.requestFocus()
                                selecting = false
                                when {
                                    event.buttons.isSecondaryPressed -> if (console.start >= 0) copy() else paste()
                                    !event.buttons.isPrimaryPressed -> continue
                                    report -> console.keys.trySend(console.modes.click(column + 1, row + 1))
                                    else -> {
                                        console.scroll(0)
                                        anchor = index
                                        selecting = true
                                    }
                                }
                            }
                            PointerEventType.Move, PointerEventType.Release -> {
                                if (!selecting) continue
                                if (index != anchor || console.start >= 0) {
                                    console.start = anchor
                                    console.end = index
                                }
                                if (event.type == PointerEventType.Release) {
                                    if (copyOnSelect) copy()
                                    selecting = false
                                }
                            }
                            else -> continue
                        }
                        change.consume()
                    }
                }
            },
    ) {
        val buffer = console.display
        val selected = minOf(console.start, console.end)..maxOf(console.start, console.end)
        val cellSize = Size(width.toFloat(), height.toFloat())
        drawRect(palette.surface)
        for (y in 0 until buffer.rows) {
            for (x in 0 until buffer.columns) {
                val cell = buffer[x, y]
                val style = cell.style
                val ink = style.foreground?.let { Color(it or 0xff000000.toInt()) } ?: palette.text
                val paper = style.background?.let { Color(it or 0xff000000.toInt()) } ?: palette.surface
                val cursor = focused && buffer.cursorVisible && buffer.offset == 0 && x == buffer.column && y == buffer.row
                val inverse = style.reverse != cursor
                val foreground = if (inverse) paper else ink
                val background = when {
                    y * buffer.columns + x in selected -> palette.selection
                    inverse -> ink
                    else -> paper
                }
                val at = Offset(x * cellSize.width, y * cellSize.height)
                if (background != palette.surface) drawRect(background, at, cellSize)
                if (style.hidden) continue
                if (cell.text.isNotBlank()) {
                    val glyph = measurer.measure(cell.text, if (style.bold) bold else font)
                    drawText(glyph, color = foreground, topLeft = at)
                }
                if (style.underline) drawRect(foreground, at + Offset(0f, height - 2f), Size(cellSize.width, 1f))
            }
        }
    }
}

private val CURSOR_KEYS = mapOf(
    Key.DirectionUp to 'A', Key.DirectionDown to 'B', Key.DirectionRight to 'C', Key.DirectionLeft to 'D', Key.MoveHome to 'H', Key.MoveEnd to 'F',
)
private val FUNCTION_KEYS = listOf(Key.F1, Key.F2, Key.F3, Key.F4)
private val NUMBERED_KEYS = mapOf(
    Key.Insert to 2, Key.Delete to 3, Key.PageUp to 5, Key.PageDown to 6,
    Key.F5 to 15, Key.F6 to 17, Key.F7 to 18, Key.F8 to 19, Key.F9 to 20, Key.F10 to 21, Key.F11 to 23, Key.F12 to 24,
)
private val LETTERS = listOf(
    Key.A, Key.B, Key.C, Key.D, Key.E, Key.F, Key.G, Key.H, Key.I, Key.J, Key.K, Key.L, Key.M,
    Key.N, Key.O, Key.P, Key.Q, Key.R, Key.S, Key.T, Key.U, Key.V, Key.W, Key.X, Key.Y, Key.Z,
)

private fun KeyEvent.terminalKey(modes: TerminalMouse): String? {
    if (isMetaPressed) return null
    val modifier = 1 + (if (isShiftPressed) 1 else 0) + (if (isAltPressed) 2 else 0) + (if (isCtrlPressed) 4 else 0)
    CURSOR_KEYS[key]?.let { return if (modifier == 1) modes.cursorKey(it) else "\u001b[1;$modifier$it" }
    NUMBERED_KEYS[key]?.let { return if (modifier == 1) "\u001b[$it~" else "\u001b[$it;$modifier~" }
    val function = FUNCTION_KEYS.indexOf(key)
    if (function >= 0) {
        val final = 'P' + function
        return if (modifier == 1) "\u001bO$final" else "\u001b[1;$modifier$final"
    }
    val letter = LETTERS.indexOf(key)
    val text = when (key) {
        Key.Enter, Key.NumPadEnter -> "\r"
        Key.Tab -> if (isShiftPressed) "\u001b[Z" else "\t"
        Key.Backspace -> if (isCtrlPressed) "\b" else "\u007f"
        Key.Escape -> "\u001b"
        Key.Spacebar -> if (isCtrlPressed) "\u0000" else " "
        else -> when {
            isCtrlPressed && !isAltPressed && letter >= 0 -> (letter + 1).toChar().toString()
            utf16CodePoint in 1..0xfffe -> utf16CodePoint.toChar().toString()
            letter >= 0 -> ((if (isShiftPressed) 'A' else 'a') + letter).toString()
            else -> return null
        }
    }
    return if (isAltPressed && !isCtrlPressed) "\u001b$text" else text
}

internal class SshProcessHandle(private val shell: ShellChannel) {
    private var closed = false
    private val decoder = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPLACE).onUnmappableCharacter(CodingErrorAction.REPLACE)
    private val bytes = ByteBuffer.allocate(16 * 1024)
    private val chars = CharBuffer.allocate(16 * 1024)

    fun isAlive() = !closed

    // a UTF-8 sequence split between two reads stays in the buffer until the rest arrives
    suspend fun read(): String? {
        if (closed) return null
        val count = shell.read(bytes.array(), bytes.position(), bytes.remaining())
        closed = count < 0
        if (!closed) bytes.position(bytes.position() + count)
        bytes.flip()
        chars.clear()
        decoder.decode(bytes, chars, closed)
        bytes.compact()
        chars.flip()
        return if (closed && !chars.hasRemaining()) null else chars.toString()
    }
}
