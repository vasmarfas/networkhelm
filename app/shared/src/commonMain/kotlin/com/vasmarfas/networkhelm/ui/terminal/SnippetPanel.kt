package com.vasmarfas.networkhelm.ui.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Code
import com.composables.icons.lucide.EllipsisVertical
import com.composables.icons.lucide.Folder
import com.composables.icons.lucide.FolderOpen
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.vasmarfas.networkhelm.app.Snippet
import com.vasmarfas.networkhelm.app.Snippets
import com.vasmarfas.networkhelm.model.naturalOrder
import com.vasmarfas.networkhelm.ssh.ShellChannel
import com.vasmarfas.networkhelm.ui.kit.ScrollArea
import com.vasmarfas.networkhelm.ui.kit.TextField
import com.vasmarfas.networkhelm.ui.main.ActionsMenu
import com.vasmarfas.networkhelm.ui.theme.Theme
import com.vasmarfas.networkhelm.ui.workspace.resizeIcon
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.seconds
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.snippets_edit
import networkhelm.app.shared.generated.resources.snippets_filter
import networkhelm.app.shared.generated.resources.snippets_none
import networkhelm.app.shared.generated.resources.snippets_panel_left
import networkhelm.app.shared.generated.resources.snippets_panel_menu
import networkhelm.app.shared.generated.resources.snippets_panel_right

internal val PANEL_WIDTH = 240.dp
internal val PANEL_LEAST = 160.dp

private val ESCAPES = mapOf('r' to "\r", 'n' to "\n", 't' to "\t", 'e' to "\u001b", 'b' to "\b", '\\' to "\\")

// what a snippet types, cut at its pauses: a line break and \r are Enter, \n a line feed, \t Tab, \e Escape, \b Backspace, \\ a
// backslash and \p a pause. A backslash before any other letter stays as it is
internal fun snippetParts(text: String): List<String> {
    val parts = mutableListOf(StringBuilder())
    val typed = text.replace("\r\n", "\n")
    var at = 0
    while (at < typed.length) {
        val char = typed[at]
        val code = typed.getOrNull(at + 1)?.takeIf { char == '\\' && (it == 'p' || it in ESCAPES) }
        when (code) {
            null -> parts.last().append(if (char == '\n') '\r' else char)
            'p' -> parts += StringBuilder()
            else -> parts.last().append(ESCAPES.getValue(code))
        }
        at += if (code == null) 1 else 2
    }
    return parts.map { it.toString() }
}

// nothing is typed during a pause, which lasts a second. Without keys a snippet types its text, a line break as Enter
internal suspend fun typeSnippet(channel: ShellChannel, text: String, keys: Boolean) {
    (if (keys) snippetParts(text) else listOf(text.replace("\r\n", "\n").replace('\n', '\r'))).forEachIndexed { index, part ->
        if (index > 0) delay(1.seconds)
        if (part.isNotEmpty()) channel.write(part.encodeToByteArray())
    }
}

internal class SnippetRow(val depth: Int, val folder: String, val snippet: Snippet?) {
    val key: Any get() = snippet ?: folder
}

// the folders with the folders above them
internal fun folderPaths(folders: Collection<String>): Set<String> =
    folders.flatMapTo(LinkedHashSet()) { folder -> folder.split('/').runningReduce { path, name -> "$path/$name" }.filter { it.isNotEmpty() } }

// a folder comes before what lies in it, the folders of a level by name before its snippets, which keep their order. A filter keeps the
// snippets whose title, text or folder holds it, with their folders open
internal fun snippetRows(snippets: List<Snippet>, open: Set<String>, filter: String): List<SnippetRow> {
    val text = filter.trim()
    val shown = if (text.isEmpty()) snippets else snippets.filter { snippet -> listOf(snippet.title, snippet.text, snippet.folder).any { it.contains(text, ignoreCase = true) } }
    val folders = folderPaths(shown.map { it.folder })
    val rows = ArrayList<SnippetRow>()
    fun walk(parent: String, depth: Int) {
        for (folder in folders.filter { it.substringBeforeLast('/', "") == parent }.sortedWith(naturalOrder)) {
            rows += SnippetRow(depth, folder, null)
            if (text.isNotEmpty() || folder in open) walk(folder, depth + 1)
        }
        shown.filter { it.folder == parent }.mapTo(rows) { SnippetRow(depth, parent, it) }
    }
    walk("", 0)
    return rows
}

// a click on a folder opens or closes it, a double click on a snippet or Enter on the chosen one types it
@Composable
internal fun SnippetPanel(snippets: Snippets, left: Boolean, onSend: (Snippet) -> Unit, onSide: () -> Unit, onEdit: () -> Unit, modifier: Modifier = Modifier) {
    val palette = Theme.palette
    val all by snippets.all.collectAsState()
    val filter = remember { TextFieldState() }
    var open by remember { mutableStateOf(emptySet<String>()) }
    var chosen by remember { mutableStateOf<Any?>(null) }
    val focus = remember { FocusRequester() }
    val send by rememberUpdatedState(onSend)
    val filtering = filter.text.isNotBlank()
    val rows = snippetRows(all, open, filter.text.toString())
    fun activate(row: SnippetRow) {
        val snippet = row.snippet
        if (snippet != null) send(snippet) else open = if (row.folder in open) open - row.folder else open + row.folder
    }
    val side = stringResource(if (left) Res.string.snippets_panel_right else Res.string.snippets_panel_left)
    val edit = stringResource(Res.string.snippets_edit)
    DisableSelection {
        Column(modifier.background(palette.surface)) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextField(filter, Modifier.weight(1f).testTag("snippets-filter"), placeholder = stringResource(Res.string.snippets_filter))
                ActionsMenu(stringResource(Res.string.snippets_panel_menu), Lucide.EllipsisVertical, listOf(side to onSide, edit to onEdit), { true }, { it.first }, Modifier.testTag("snippets-panel-menu"), iconOnly = true) {
                    it.second()
                }
            }
            if (all.isEmpty()) Text(stringResource(Res.string.snippets_none), Modifier.padding(8.dp), color = palette.muted, style = Theme.type.small)
            ScrollArea(
                Modifier.weight(1f).fillMaxWidth().testTag("snippets-tree").focusRequester(focus).onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val at = rows.indexOfFirst { it.key == chosen }
                    when (event.key) {
                        Key.Enter, Key.NumPadEnter -> rows.getOrNull(at)?.let(::activate)
                        Key.DirectionDown -> rows.getOrNull(at + 1)?.let { chosen = it.key }
                        Key.DirectionUp -> rows.getOrNull(at - 1)?.let { chosen = it.key }
                        else -> return@onPreviewKeyEvent false
                    }
                    true
                }.focusable(),
            ) {
                for (row in rows) {
                    val snippet = row.snippet
                    val opened = snippet == null && (filtering || row.folder in open)
                    Row(
                        Modifier.fillMaxWidth().height(Theme.metrics.row).background(if (row.key == chosen) palette.selection else Color.Transparent)
                            .testTag(if (snippet == null) "panel-folder-${row.folder}" else "panel-snippet-${snippet.title}")
                            .semantics(mergeDescendants = true) {
                                onClick {
                                    activate(row)
                                    true
                                }
                            }
                            .pointerInput(row.key) {
                                detectTapGestures(
                                    onPress = {
                                        chosen = row.key
                                        focus.requestFocus()
                                    },
                                    onDoubleTap = if (snippet != null) ({ activate(row) }) else null,
                                    onTap = if (snippet == null) ({ activate(row) }) else null,
                                )
                            }
                            .padding(start = 4.dp + 14.dp * row.depth, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(Modifier.size(14.dp), contentAlignment = Alignment.Center) {
                            if (snippet == null) UnstyledIcon(if (opened) Lucide.ChevronDown else Lucide.ChevronRight, null, Modifier.size(14.dp), tint = palette.muted)
                        }
                        val icon = when {
                            snippet != null -> Lucide.Code
                            opened -> Lucide.FolderOpen
                            else -> Lucide.Folder
                        }
                        UnstyledIcon(icon, null, Modifier.size(Theme.metrics.icon), tint = palette.muted)
                        Text(snippet?.title ?: row.folder.substringAfterLast('/'), color = palette.text, singleLine = true, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

// the edge between the panel and the console, the width it is dragged to is kept once the drag ends
@Composable
internal fun PanelEdge(onDrag: (Dp) -> Unit, onDone: () -> Unit) {
    val move by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onDone)
    Box(
        Modifier.width(5.dp).fillMaxHeight().background(Theme.palette.line).pointerHoverIcon(resizeIcon(1, 0)).testTag("snippets-edge")
            .pointerInput(Unit) {
                detectHorizontalDragGestures(onDragEnd = { end() }) { change, amount ->
                    change.consume()
                    move(amount.toDp())
                }
            },
    )
}
