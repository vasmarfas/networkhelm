package com.vasmarfas.networkhelm.ui.workspace

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.min
import kotlin.math.absoluteValue

private val MinSize = DpSize(160.dp, 90.dp)

@Stable
class WindowState internal constructor(val id: Long, title: String, position: DpOffset, size: DpSize) {
    var title by mutableStateOf(title)
    var position by mutableStateOf(position)
    var size by mutableStateOf(size)
    var minimized by mutableStateOf(false)
    var maximized by mutableStateOf(false)

    // a window of a router shows once its content stands at its size, not while the router fills it in
    var shown by mutableStateOf(true)

    var closeGuard: (() -> Boolean)? = null

    var sized = false
        internal set

    // x: -1 for the left edge, 1 for the right; y: -1 for the top edge, 1 for the bottom; 0 leaves that size alone. The left and the
    // top edge stop at the edge of the workspace
    fun resize(x: Int, y: Int, dx: Dp, dy: Dp) {
        sized = true
        val width = when (x) {
            1 -> max(MinSize.width, size.width + dx)
            -1 -> max(MinSize.width, size.width - dx).coerceAtMost(size.width + position.x)
            else -> size.width
        }
        val height = when (y) {
            1 -> max(MinSize.height, size.height + dy)
            -1 -> max(MinSize.height, size.height - dy).coerceAtMost(size.height + position.y)
            else -> size.height
        }
        position = DpOffset(if (x == -1) position.x + size.width - width else position.x, if (y == -1) position.y + size.height - height else position.y)
        size = DpSize(width, height)
    }
}

@Stable
class WorkspaceState(private val closed: (Long) -> Unit = {}) {
    val windows = mutableStateListOf<WindowState>()
    private var nextId = 0L

    val active: WindowState? get() = windows.lastOrNull { !it.minimized }

    var viewport by mutableStateOf<DpSize?>(null)

    fun open(title: String, position: DpOffset, size: DpSize): WindowState {
        val room = viewport?.let { DpSize(max(MinSize.width, it.width - position.x - 8.dp), max(MinSize.height, it.height - position.y - 8.dp)) }
        val fitted = if (room == null) size else DpSize(min(size.width, room.width), min(size.height, room.height))
        return WindowState(nextId++, title, position, fitted).also { windows += it }
    }

    fun fit(window: WindowState, more: Dp) {
        val area = viewport
        // less than a dp is the rounding of pixels, and following it would make the window tremble
        if (area == null || window.sized || window.maximized || more.value.absoluteValue < 1f) return
        val room = max(MinSize.height, area.height - window.position.y - 8.dp)
        window.size = DpSize(window.size.width, (window.size.height + more).coerceIn(MinSize.height, room))
    }

    private class Kept(val position: DpOffset, val size: DpSize, val left: Pair<DpOffset, DpSize>)

    private val kept = HashMap<Long, Kept>()

    // a window the area no longer holds, at a fold or a turn of a tablet, moves back in and shrinks to the area if it is still bigger. It
    // gets its place and size back once the area grows again, unless it was moved or resized in between
    fun keepInside(area: DpSize) {
        for (window in windows) {
            if (window.maximized) continue
            val before = kept[window.id]?.takeIf { it.left == window.position to window.size }
            val wanted = before?.size ?: window.size
            val from = before?.position ?: window.position
            val size = DpSize(min(wanted.width, max(MinSize.width, area.width)), min(wanted.height, max(MinSize.height, area.height)))
            val position = DpOffset(from.x.coerceIn(0.dp, max(0.dp, area.width - size.width)), from.y.coerceIn(0.dp, max(0.dp, area.height - size.height)))
            if (size != window.size) window.size = size
            if (position != window.position) window.position = position
            if (size == wanted && position == from) kept -= window.id else kept[window.id] = Kept(from, wanted, position to size)
        }
    }

    fun close(window: WindowState) {
        if (window.closeGuard?.invoke() == false) {
            // what keeps a minimized window open is seen only in the window
            if (window.minimized) bringToFront(window)
            return
        }
        windows -= window
        kept -= window.id
        closed(window.id)
    }

    fun bringToFront(window: WindowState) {
        window.minimized = false
        // a window that stands wholly beyond the area, as one a layout of a larger screen left there, comes back into the area
        val area = viewport
        val at = window.position
        if (area != null && !window.maximized && (at.x >= area.width || at.y >= area.height || at.x + window.size.width <= 0.dp || at.y + window.size.height <= 0.dp)) {
            window.position = DpOffset(at.x.coerceIn(0.dp, max(0.dp, area.width - window.size.width)), at.y.coerceIn(0.dp, max(0.dp, area.height - window.size.height)))
        }
        if (windows.lastOrNull() !== window) {
            windows -= window
            windows += window
        }
    }

    fun minimize(window: WindowState) {
        window.minimized = true
        windows -= window
        windows.add(0, window)
    }

    fun switchToPrevious() {
        if (windows.size >= 2) bringToFront(windows[windows.size - 2])
    }

    fun raiseBottom() {
        if (windows.size >= 2) bringToFront(windows.first())
    }
}
