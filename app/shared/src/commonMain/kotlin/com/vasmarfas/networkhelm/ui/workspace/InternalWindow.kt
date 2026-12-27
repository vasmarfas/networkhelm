package com.vasmarfas.networkhelm.ui.workspace

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.CopyPlus
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Maximize2
import com.composables.icons.lucide.Minimize2
import com.composables.icons.lucide.Minus
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.UnstyledButton
import com.composeunstyled.UnstyledIcon
import com.vasmarfas.networkhelm.ui.kit.Hint
import com.vasmarfas.networkhelm.ui.kit.Selectable
import com.vasmarfas.networkhelm.ui.kit.hand
import com.vasmarfas.networkhelm.ui.theme.Theme
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.main_window_copy

internal val ResizeGrip = 6.dp
private const val REVEAL_MILLIS = 150L

internal val LocalWindowFrame = staticCompositionLocalOf<WindowFrame?> { null }

internal class WindowFrame {
    var pressed: (() -> Unit)? = null

    // a press on the frame starts no selection of text, even when a title button took it
    val press = Modifier.pointerInput(this) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false).consume()
            pressed?.invoke()
        }
    }
}

@Composable
internal fun InternalWindow(
    window: WindowState,
    active: Boolean,
    viewport: DpSize,
    scroll: () -> Pair<Int, Int>,
    onFocus: (holding: Boolean) -> Unit,
    onMinimize: () -> Unit,
    onDetach: (() -> Unit)?,
    onCopy: (() -> Unit)?,
    onClose: () -> Unit,
    inTitle: (@Composable (WindowState, Color) -> Unit)?,
    content: @Composable (WindowState) -> Unit,
) {
    val density = LocalDensity.current
    val palette = Theme.palette
    val material = Theme.material
    val radius = if (material) 12.dp else Theme.metrics.radius
    val inactiveTitle = palette.inactiveTitle
    val titleColor = if ((!material || palette.title == null) && (active || inactiveTitle != null)) palette.onAccent else palette.text
    val size = if (window.maximized) viewport else window.size
    val frame = remember(window) { WindowFrame() }
    var holding by remember { mutableStateOf(false) }
    // a router that answers slowly shows the window as it is filled in after a while
    LaunchedEffect(window) {
        if (!window.shown) {
            delay(REVEAL_MILLIS)
            window.shown = true
        }
    }
    Box(
        Modifier
            .alpha(if (window.shown) 1f else 0f)
            .offset {
                if (window.maximized) {
                    val (x, y) = scroll()
                    IntOffset(x, y)
                } else {
                    IntOffset(window.position.x.roundToPx(), window.position.y.roundToPx())
                }
            }
            .size(size)
            .shadow(if (active) 8.dp else 2.dp, RoundedCornerShape(radius))
            .background(if (Theme.classic) palette.raised else palette.surface, RoundedCornerShape(radius))
            .border(1.dp, palette.frame ?: if (active && palette.title == null) palette.accent else palette.line, RoundedCornerShape(radius))
            .onFocusChanged { holding = it.hasFocus }
            .pointerInput(window) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    onFocus(holding)
                }
            },
    ) {
        Column(Modifier.fillMaxSize()) {
            FrameGestures {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(Theme.metrics.title)
                        .background(if (active) palette.title ?: palette.accent else inactiveTitle ?: palette.raised, RoundedCornerShape(topStart = radius, topEnd = radius))
                        .then(frame.press)
                        .pointerInput(window) {
                            detectTapGestures(onDoubleTap = { window.maximized = !window.maximized })
                        }
                        .pointerInput(window) {
                            fun move(change: PointerInputChange, drag: Offset) {
                                if (window.maximized) return
                                change.consume()
                                val moved = window.position + with(density) { DpOffset(drag.x.toDp(), drag.y.toDp()) }
                                window.position = DpOffset(moved.x.coerceAtLeast(0.dp), moved.y.coerceAtLeast(0.dp))
                            }
                            // only a press nothing in the title took moves the window: a mouse starts a drag after a pixel, and the drag would cancel the click of a tab
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                var over = Offset.Zero
                                val start = awaitTouchSlopOrCancellation(down.id) { change, slop ->
                                    change.consume()
                                    over = slop
                                } ?: return@awaitEachGesture
                                move(start, over)
                                drag(start.id) { move(it, it.positionChange()) }
                            }
                        }
                        .padding(start = if (material) 12.dp else 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val titleWidth = if (inTitle == null) Modifier.weight(1f) else Modifier.padding(end = 8.dp).widthIn(max = size.width * 2 / 3)
                    val titleStyle = when {
                        Theme.classic -> Theme.type.body
                        material -> Theme.type.strong.copy(fontSize = 14.sp, lineHeight = 20.sp)
                        else -> Theme.type.strong
                    }
                    // the row of a window stands after the name of its window in a chip, Interface > ether1, as WinBox shows it
                    val row = window.title.substringAfterLast(" > ", "")
                    DisableSelection {
                        if (row.isEmpty()) {
                            Text(window.title, titleWidth, style = titleStyle, color = titleColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        } else {
                            Row(titleWidth.clearAndSetSemantics { text = AnnotatedString(window.title) }, verticalAlignment = Alignment.CenterVertically) {
                                Text(window.title.substringBeforeLast(" > ") + " >", style = titleStyle, color = titleColor, maxLines = 1)
                                Text(
                                    row,
                                    Modifier.padding(start = 6.dp).background(palette.accent.copy(alpha = 0.3f), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp),
                                    style = titleStyle,
                                    color = titleColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    inTitle?.let { Row(Modifier.weight(1f).fillMaxHeight()) { DisableSelection { it(window, titleColor) } } }
                    onCopy?.let { copy ->
                        val description = stringResource(Res.string.main_window_copy)
                        Hint(description) { TitleButton(Lucide.CopyPlus, titleColor, copy, description) }
                    }
                    onDetach?.let { TitleButton(Lucide.ExternalLink, titleColor, it) }
                    TitleButton(Lucide.Minus, titleColor, onMinimize)
                    TitleButton(if (window.maximized) Lucide.Minimize2 else Lucide.Maximize2, titleColor, onClick = { window.maximized = !window.maximized })
                    TitleButton(Lucide.X, titleColor, onClose)
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                CompositionLocalProvider(LocalWindowFrame provides frame) { Selectable { content(window) } }
            }
        }
        if (!window.maximized) {
            ResizeHandle(frame.press.align(Alignment.CenterStart).width(ResizeGrip).fillMaxHeight(), window, x = -1, y = 0)
            ResizeHandle(frame.press.align(Alignment.CenterEnd).width(ResizeGrip).fillMaxHeight(), window, x = 1, y = 0)
            ResizeHandle(frame.press.align(Alignment.BottomCenter).height(ResizeGrip).fillMaxWidth(), window, x = 0, y = 1)
            ResizeHandle(frame.press.align(Alignment.BottomStart).size(ResizeGrip * 2), window, x = -1, y = 1)
            ResizeHandle(frame.press.align(Alignment.BottomEnd).size(ResizeGrip * 2), window, x = 1, y = 1)
            // the top edge is a strip above the title, which is dragged below it
            ResizeHandle(frame.press.align(Alignment.TopCenter).height(ResizeGrip).fillMaxWidth(), window, x = 0, y = -1)
            ResizeHandle(frame.press.align(Alignment.TopStart).size(ResizeGrip * 2), window, x = -1, y = -1)
            ResizeHandle(frame.press.align(Alignment.TopEnd).size(ResizeGrip * 2), window, x = 1, y = -1)
        }
    }
}

internal expect fun resizeIcon(x: Int, y: Int): PointerIcon

@Composable
private fun TitleButton(icon: ImageVector, tint: Color, onClick: () -> Unit, description: String? = null) {
    UnstyledButton(onClick = onClick, indication = LocalIndication.current, modifier = Modifier.widthIn(min = 28.dp).fillMaxHeight().hand()) {
        UnstyledIcon(icon, description, Modifier.size(Theme.metrics.icon), tint = tint)
    }
}

@Composable
private fun ResizeHandle(modifier: Modifier, window: WindowState, x: Int, y: Int) {
    val density = LocalDensity.current
    FrameGestures {
        Spacer(
            modifier.pointerHoverIcon(resizeIcon(x, y)).pointerInput(window) {
                detectDragGestures { change, drag ->
                    change.consume()
                    with(density) { window.resize(x, y, drag.x.toDp(), drag.y.toDp()) }
                }
            },
        )
    }
}

// the title and the edges are dragged on purpose: they keep the slop of a phone where the lists of a Quest get a wider one
@Composable
private fun FrameGestures(content: @Composable () -> Unit) {
    val inherited = LocalViewConfiguration.current
    val slop = with(LocalDensity.current) { 8.dp.toPx() }
    val frame = remember(inherited, slop) {
        if (inherited.touchSlop <= slop) inherited else object : ViewConfiguration by inherited { override val touchSlop = slop }
    }
    CompositionLocalProvider(LocalViewConfiguration provides frame, content = content)
}
