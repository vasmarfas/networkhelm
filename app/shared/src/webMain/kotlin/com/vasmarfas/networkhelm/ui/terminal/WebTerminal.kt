@file:OptIn(ExperimentalWasmJsInterop::class, ExperimentalComposeUiApi::class)

package com.vasmarfas.networkhelm.ui.terminal

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.HtmlElementView
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.app.LocalSettings
import com.vasmarfas.networkhelm.ssh.ShellChannel
import com.vasmarfas.networkhelm.ui.theme.Theme
import com.vasmarfas.networkhelm.ui.theme.evangelionActive
import com.vasmarfas.networkhelm.ui.workspace.LocalWindowFrame
import kotlinx.browser.document
import kotlinx.browser.window
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.await
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.terminal_failed
import org.jetbrains.compose.resources.stringResource
import org.w3c.dom.HTMLDivElement
import org.w3c.dom.HTMLElement
import kotlin.js.Promise
import kotlin.math.roundToInt

// xterm.js draws the console in an element of the page, which takes the keys only while it lies over the canvas. It lies beneath the
// canvas and shows through a cleared hole, so the windows and menus drawn over the console cover it, and rises while it holds the keyboard
@Composable
fun WebTerminal(shell: ShellChannel, modifier: Modifier) {
    val palette = terminalPalette()
    val cursor = if (evangelionActive()) palette.success else palette.text
    val lines = LocalSettings.current.terminalLines
    val size = with(LocalDensity.current) { Theme.type.mono.fontSize.toPx() } / window.devicePixelRatio.toFloat()
    // the console of a window lives as long as the console, so the window comes back as it was left
    val kept = shell as? KeptShell
    val opened = remember(kept) { kept?.screen == null }
    val screen = remember(shell) { kept?.screen as? WebScreen ?: WebScreen().also { if (kept != null) { kept.screen = it; kept.release = it::release } } }
    DisposableEffect(screen) { onDispose { if (kept == null) screen.release() } }
    val focus = remember { FocusRequester() }
    val manager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    // a console that lost the keyboard to the page gives up the focus of Compose too, so the next request moves the keyboard back
    SideEffect { screen.left = { if (focused) manager.clearFocus() } }
    val failure = screen.failure
    if (failure != null) {
        Box(modifier.padding(12.dp)) { Text(stringResource(Res.string.terminal_failed, failure), color = palette.muted) }
        return
    }
    val xterm = screen.xterm
    val frame = LocalWindowFrame.current
    DisposableEffect(frame, xterm) {
        frame?.pressed = { xterm?.keepFocus() }
        onDispose {
            frame?.pressed = null
            xterm?.cancelPress()
        }
    }
    LaunchedEffect(screen) {
        if (screen.xterm != null) return@LaunchedEffect
        val modules = try {
            xtermModules().await<JsAny>()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            screen.failure = e.message ?: e.toString()
            return@LaunchedEffect
        }
        if (screen.released) return@LaunchedEffect
        screen.xterm = openXterm(
            modules,
            screen.host,
            { screen.keys.trySend(it.encodeToByteArray()) },
            { text -> screen.keys.trySend(ByteArray(text.length) { text[it].code.toByte() }) },
            { columns, rows -> shell.resize(columns, rows) },
            { screen.left() },
        )
        if (opened) focus.requestFocus()
    }
    LaunchedEffect(xterm) {
        if (xterm == null) return@LaunchedEffect
        launch { for (bytes in screen.keys) shell.write(bytes) }
        val buffer = ByteArray(8192)
        while (true) {
            val read = shell.read(buffer, 0, buffer.size)
            if (read < 0) break
            xterm.write(buildString(read) { for (i in 0 until read) append((buffer[i].toInt() and 0xFF).toChar()) })
        }
    }
    LaunchedEffect(xterm, palette, cursor, size, lines) { xterm?.style(palette.text.css(), palette.surface.css(), palette.selection.css(), cursor.css(), size.toDouble(), lines) }
    Box(
        modifier.focusRequester(focus)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) screen.xterm?.focus()
            }
            .focusable()
            .pointerHoverIcon(PointerIcon.Text)
            .pointerInput(screen) {
                var scrolled = 0f
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        when (event.type) {
                            // on release: the press gives the keyboard to the canvas
                            PointerEventType.Release -> {
                                focus.requestFocus()
                                screen.xterm?.focus()
                            }
                            PointerEventType.Scroll -> {
                                scrolled += event.changes.first().scrollDelta.y
                                val moved = (scrolled / WHEEL_LINE).toInt()
                                if (moved != 0) {
                                    scrolled -= moved * WHEEL_LINE
                                    screen.xterm?.scroll(moved)
                                }
                                event.changes.forEach { it.consume() }
                            }
                        }
                    }
                }
            }
            .drawBehind { drawRect(Color.Black, blendMode = BlendMode.Clear) },
    ) {
        // the element is placed in pixels of the page, and the theme scales the density of Compose
        CompositionLocalProvider(LocalDensity provides Density(window.devicePixelRatio.toFloat())) {
            HtmlElementView({ screen.host }, Modifier.fillMaxSize(), update = { host ->
                host.style.backgroundColor = palette.surface.css()
                lower(host)
            })
        }
    }
}

// a wheel step of 100 pixels scrolls three lines, as the console does when it holds the keyboard
private const val WHEEL_LINE = 33f

private class WebScreen {
    val host = document.createElement("div") as HTMLDivElement
    val keys = Channel<ByteArray>(Channel.UNLIMITED)
    var xterm by mutableStateOf<Xterm?>(null)
    var failure by mutableStateOf<String?>(null)
    var left: () -> Unit = {}
    var released = false

    fun release() {
        released = true
        xterm?.dispose()
    }
}

private external interface Xterm : JsAny {
    fun write(text: String)

    fun focus()

    fun keepFocus()

    fun cancelPress()

    fun scroll(lines: Int)

    fun style(foreground: String, background: String, selection: String, cursor: String, size: Double, lines: Int)

    fun dispose()
}

private fun Color.css() = "rgba(${(red * 255).roundToInt()}, ${(green * 255).roundToInt()}, ${(blue * 255).roundToInt()}, $alpha)"

// the page fetches xterm.js with the first console, so a page that never opens one does not load it
private fun xtermModules(): Promise<JsAny> = js("Promise.all([import('@xterm/xterm'), import('@xterm/addon-fit'), import('@xterm/xterm/css/xterm.css')])")

private fun lower(host: HTMLElement): Unit = js("{ if (host.parentElement && !host.contains(document.activeElement)) host.parentElement.style.zIndex = '-1'; }")

// Ctrl+V pastes and Ctrl+C copies a selection, as in the console of Windows. The bytes come as Latin-1 text, xterm.js decodes UTF-8 itself
private fun openXterm(modules: JsAny, host: HTMLElement, typed: (String) -> Unit, binary: (String) -> Unit, resized: (Int, Int) -> Unit, left: () -> Unit): Xterm = js("""(() => {
    if (!document.getElementById('networkhelm-xterm')) document.head.appendChild(Object.assign(document.createElement('style'), { id: 'networkhelm-xterm', textContent: modules[2].default }));
    var term = new modules[0].Terminal({ cols: 120, rows: 40, cursorBlink: true, fontFamily: '"JetBrains Mono", Consolas, "DejaVu Sans Mono", Menlo, monospace' });
    var fit = new modules[1].FitAddon();
    term.loadAddon(fit);
    term.attachCustomKeyEventHandler(e => {
        if (e.type !== 'keydown' || e.altKey) return true;
        if (e.ctrlKey || e.metaKey) return !(e.code === 'KeyV' || e.code === 'KeyC' && term.hasSelection());
        return !(e.shiftKey && e.key === 'Insert');
    });
    term.onData(typed);
    term.onBinary(binary);
    term.onResize(size => resized(size.cols, size.rows));
    term.open(host);
    term.element.style.padding = '4px';
    var refit = () => { if (host.isConnected && host.clientWidth > 0 && host.clientHeight > 0) fit.fit(); };
    var observer = new ResizeObserver(refit);
    observer.observe(host);
    var press = null;
    var enter = () => { if (host.parentElement) host.parentElement.style.zIndex = ''; };
    var leave = e => {
        if (host.contains(e.relatedTarget)) return;
        if (host.parentElement) host.parentElement.style.zIndex = '-1';
        if (!press) left();
    };
    // The canvas takes the pointer before Compose knows which window received the press.
    var outside = e => {
        if (!e.isPrimary || host.contains(e.target) || !host.contains(document.activeElement)) return;
        press = { down: e, keep: false };
        document.activeElement.blur();
    };
    var finish = e => {
        if (!press || press.down.pointerId !== e.pointerId) return;
        var saved = press;
        press = null;
        if (saved.keep && host.isConnected && document.hasFocus() &&
            (document.activeElement === saved.down.target || document.activeElement === document.body)) term.focus();
        else if (!host.contains(document.activeElement)) left();
    };
    var cancel = () => {
        if (!press) return;
        press = null;
        left();
    };
    host.addEventListener('focusin', enter);
    host.addEventListener('focusout', leave);
    document.addEventListener('pointerdown', outside, true);
    document.addEventListener('pointerup', finish, true);
    document.addEventListener('pointercancel', cancel, true);
    window.addEventListener('blur', cancel);
    return {
        write: text => term.write(Uint8Array.from(text, c => c.charCodeAt(0))),
        focus: () => term.focus(),
        keepFocus: () => {
            if (!press) return;
            press.keep = true;
            if (press.down.cancelable) press.down.preventDefault();
        },
        cancelPress: () => { press = null; },
        scroll: lines => term.scrollLines(lines),
        style: (foreground, background, selection, cursor, size, lines) => {
            term.options.theme = { foreground: foreground, background: background, cursor: cursor, cursorAccent: background, selectionBackground: selection };
            term.options.fontSize = size;
            term.options.scrollback = lines;
            term.element.querySelector('.xterm-viewport').style.backgroundColor = background;
            refit();
        },
        dispose: () => {
            press = null;
            host.removeEventListener('focusin', enter);
            host.removeEventListener('focusout', leave);
            document.removeEventListener('pointerdown', outside, true);
            document.removeEventListener('pointerup', finish, true);
            document.removeEventListener('pointercancel', cancel, true);
            window.removeEventListener('blur', cancel);
            observer.disconnect();
            term.dispose();
        }
    };
})()""")
