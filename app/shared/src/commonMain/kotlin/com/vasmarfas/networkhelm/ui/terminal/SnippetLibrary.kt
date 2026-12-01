package com.vasmarfas.networkhelm.ui.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowDown
import com.composables.icons.lucide.ArrowUp
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Code
import com.composables.icons.lucide.FilePlus
import com.composables.icons.lucide.Folder
import com.composables.icons.lucide.FolderOpen
import com.composables.icons.lucide.FolderPen
import com.composables.icons.lucide.FolderPlus
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Trash2
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.vasmarfas.networkhelm.app.Snippet
import com.vasmarfas.networkhelm.app.Snippets
import com.vasmarfas.networkhelm.app.folderOf
import com.vasmarfas.networkhelm.model.naturalOrder
import com.vasmarfas.networkhelm.ui.kit.Button
import com.vasmarfas.networkhelm.ui.kit.Checkbox
import com.vasmarfas.networkhelm.ui.kit.ListScrollBar
import com.vasmarfas.networkhelm.ui.kit.LocalCompact
import com.vasmarfas.networkhelm.ui.kit.TextField
import com.vasmarfas.networkhelm.ui.kit.ToolbarButton
import com.vasmarfas.networkhelm.ui.kit.dialogPanel
import com.vasmarfas.networkhelm.ui.kit.hand
import com.vasmarfas.networkhelm.ui.kit.scrim
import com.vasmarfas.networkhelm.ui.kit.touchTarget
import com.vasmarfas.networkhelm.ui.main.ActionsMenu
import com.vasmarfas.networkhelm.ui.main.Confirm
import com.vasmarfas.networkhelm.ui.theme.Theme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.form_ok
import networkhelm.app.shared.generated.resources.list_cancel
import networkhelm.app.shared.generated.resources.list_move_down
import networkhelm.app.shared.generated.resources.list_move_up
import networkhelm.app.shared.generated.resources.list_remove
import networkhelm.app.shared.generated.resources.snippets_choose_folder
import networkhelm.app.shared.generated.resources.snippets_folder
import networkhelm.app.shared.generated.resources.snippets_hint
import networkhelm.app.shared.generated.resources.snippets_keys
import networkhelm.app.shared.generated.resources.snippets_library_hint
import networkhelm.app.shared.generated.resources.snippets_move
import networkhelm.app.shared.generated.resources.snippets_name
import networkhelm.app.shared.generated.resources.snippets_new
import networkhelm.app.shared.generated.resources.snippets_new_folder
import networkhelm.app.shared.generated.resources.snippets_new_folder_path
import networkhelm.app.shared.generated.resources.snippets_no_folder
import networkhelm.app.shared.generated.resources.snippets_none
import networkhelm.app.shared.generated.resources.snippets_one
import networkhelm.app.shared.generated.resources.snippets_open
import networkhelm.app.shared.generated.resources.snippets_remove_folder
import networkhelm.app.shared.generated.resources.snippets_rename_folder
import networkhelm.app.shared.generated.resources.snippets_rename_folder_path
import networkhelm.app.shared.generated.resources.snippets_title
import networkhelm.app.shared.generated.resources.snippets_unreadable
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs

// a snippet of the list being arranged: the id keeps it apart from an equal one while it moves
private class Arranged(val id: Int, snippet: Snippet) {
    var snippet by mutableStateOf(snippet)
}

private class LibraryRow(val depth: Int, val folder: String, val item: Arranged?) {
    val key: Any get() = item?.id ?: folder
}

// as in the panel: the folders of a level by name before its snippets, which keep the order of the list
private fun libraryRows(items: List<Arranged>, made: Collection<String>, open: Set<String>): List<LibraryRow> {
    val folders = folderPaths(items.map { it.snippet.folder } + made)
    val rows = ArrayList<LibraryRow>()
    fun walk(parent: String, depth: Int) {
        for (folder in folders.filter { it.substringBeforeLast('/', "") == parent }.sortedWith(naturalOrder)) {
            rows += LibraryRow(depth, folder, null)
            if (folder in open) walk(folder, depth + 1)
        }
        items.filter { it.snippet.folder == parent }.mapTo(rows) { LibraryRow(depth, parent, it) }
    }
    walk("", 0)
    return rows
}

// a folder typed as " AAA / cao/" is AAA/cao, as the group of a router
private fun cleanFolder(typed: CharSequence) = folderOf(typed.toString())

// a renamed folder takes the folders inside it along
private fun renamed(path: String, from: String, to: String) = when {
    path == from -> to
    path.startsWith("$from/") -> listOf(to, path.removePrefix("$from/")).filter { it.isNotEmpty() }.joinToString("/")
    else -> path
}

private fun inside(path: String, folder: String) = path == folder || path.startsWith("$folder/")

// the snippets as a tree to arrange: a snippet dragged onto a folder moves into it and onto another snippet stands before that one, the
// arrows move it among the snippets of its folder, a double click or Edit opens it alone. Nothing is written before OK
@Composable
internal fun SnippetLibrary(snippets: Snippets, onClose: () -> Unit) {
    val palette = Theme.palette
    val scope = rememberCoroutineScope()
    val compact = LocalCompact.current
    val opened = remember { snippets.all.value }
    val items = remember { opened.mapIndexed { index, snippet -> Arranged(index, snippet) }.toMutableStateList() }
    var next by remember { mutableIntStateOf(opened.size) }
    // folders made here, which last only once a snippet goes into them
    val made = remember { mutableStateListOf<String>() }
    var open by remember { mutableStateOf(folderPaths(opened.map { it.folder })) }
    var chosen by remember { mutableStateOf<Any?>(null) }
    var editing by remember { mutableStateOf<Arranged?>(null) }
    var fresh by remember { mutableStateOf(false) }
    // the folder being renamed, an empty one while a new folder is named
    var naming by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf<String?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    val list = rememberLazyListState()
    var dragY by remember { mutableStateOf<Float?>(null) }
    val rows = libraryRows(items, made, open)
    val shown by rememberUpdatedState(rows)
    fun rowAt(y: Float) = list.layoutInfo.visibleItemsInfo.firstOrNull { y >= it.offset && y < it.offset + it.size }?.let { shown.getOrNull(it.index) }
    val target = dragY?.let(::rowAt)
    val row = rows.firstOrNull { it.key == chosen }
    val item = row?.item
    val folder = row?.let { it.item?.snippet?.folder ?: it.folder }.orEmpty()
    val folders = folderPaths(items.map { it.snippet.folder } + made).sortedWith(naturalOrder)
    val rowHeight = touchTarget ?: Theme.metrics.row
    val unreadable = stringResource(Res.string.snippets_unreadable)
    val noFolder = stringResource(Res.string.snippets_no_folder)

    fun edit(which: Arranged, new: Boolean) {
        fresh = new
        editing = which
    }
    fun drop(moved: Arranged, on: LibraryRow) {
        if (on.item === moved) return
        items.remove(moved)
        val before = on.item
        if (before == null) {
            moved.snippet = moved.snippet.copy(folder = on.folder)
            items += moved
            open = open + folderPaths(listOf(on.folder))
        } else {
            moved.snippet = moved.snippet.copy(folder = before.snippet.folder)
            items.add(items.indexOf(before), moved)
        }
        chosen = moved.id
    }
    fun step(moved: Arranged, by: Int) {
        val same = items.filter { it.snippet.folder == moved.snippet.folder }
        val other = same.getOrNull(same.indexOf(moved) + by) ?: return
        val at = items.indexOf(moved)
        val to = items.indexOf(other)
        items[at] = other
        items[to] = moved
    }

    Box(Modifier.fillMaxSize().scrim(palette.workspace.copy(alpha = 0.6f)).testTag("snippet-library"), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxHeight(0.9f).padding(12.dp).dialogPanel(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.snippets_title), style = Theme.type.strong)
            Text(stringResource(Res.string.snippets_library_hint), color = palette.muted, style = Theme.type.small)
            Box(Modifier.weight(1f).fillMaxWidth().border(1.dp, palette.line, RoundedCornerShape(Theme.metrics.radius))) {
                if (rows.isEmpty()) Text(stringResource(Res.string.snippets_none), Modifier.padding(8.dp), color = palette.muted, style = Theme.type.small)
                LazyColumn(
                    Modifier.fillMaxSize().testTag("library-tree").pointerInput(Unit) {
                        // a mouse drags a snippet, a finger scrolls the list and moves a snippet with the buttons below
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            if (down.type != PointerType.Mouse) return@awaitEachGesture
                            val moved = rowAt(down.position.y)?.item ?: return@awaitEachGesture
                            var dragged = false
                            while (true) {
                                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                if (!dragged && abs(change.position.y - down.position.y) < viewConfiguration.touchSlop) continue
                                dragged = true
                                change.consume()
                                dragY = change.position.y
                            }
                            val on = dragY?.let(::rowAt)
                            dragY = null
                            if (dragged && on != null) drop(moved, on)
                        }
                    },
                    state = list,
                ) {
                    items(rows, key = { it.key }) { line ->
                        val snippet = line.item?.snippet
                        val folded = line.item == null && line.folder !in open
                        val background = when {
                            target != null && target.key == line.key && dragY != null -> palette.accent.copy(alpha = 0.22f)
                            line.key == chosen -> palette.selection
                            else -> Color.Transparent
                        }
                        DisableSelection {
                            Row(
                                Modifier.fillMaxWidth().height(rowHeight).background(background)
                                    .testTag(if (snippet == null) "library-folder-${line.folder}" else "library-snippet-${snippet.title}")
                                    .pointerInput(line.key) {
                                        // a press chooses at once: a tap waits out the time of a double one where the row has one
                                        detectTapGestures(
                                            onPress = { chosen = line.key },
                                            onTap = if (line.item == null) ({ open = if (line.folder in open) open - line.folder else open + line.folder }) else null,
                                            onDoubleTap = if (line.item != null) ({ edit(line.item, false) }) else null,
                                        )
                                    }
                                    .padding(start = 4.dp + 16.dp * line.depth, end = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Box(Modifier.size(14.dp), contentAlignment = Alignment.Center) {
                                    if (snippet == null) UnstyledIcon(if (folded) Lucide.ChevronRight else Lucide.ChevronDown, null, Modifier.size(14.dp), tint = palette.muted)
                                }
                                val icon = when {
                                    snippet != null -> Lucide.Code
                                    folded -> Lucide.Folder
                                    else -> Lucide.FolderOpen
                                }
                                UnstyledIcon(icon, null, Modifier.size(Theme.metrics.icon), tint = palette.muted)
                                Text(snippet?.title ?: line.folder.substringAfterLast('/'), color = palette.text, singleLine = true, overflow = TextOverflow.Ellipsis)
                                if (snippet != null && snippet.name.isNotEmpty()) {
                                    Text(snippet.text.lineSequence().first(), Modifier.weight(1f), color = palette.muted, style = Theme.type.small, singleLine = true, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
                ListScrollBar(list, Modifier.align(Alignment.CenterEnd))
            }
            failure?.let { Text(it, color = palette.danger, style = Theme.type.small) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                ToolbarButton(stringResource(Res.string.snippets_new), Lucide.FilePlus, {
                    val added = Arranged(next++, Snippet("", "", folder, keys = true))
                    items += added
                    edit(added, true)
                }, Modifier.testTag("snippet-add"), iconOnly = compact)
                ToolbarButton(stringResource(Res.string.snippets_new_folder), Lucide.FolderPlus, { naming = "" }, Modifier.testTag("snippet-new-folder"), iconOnly = compact)
                ToolbarButton(stringResource(Res.string.snippets_open), Lucide.Pencil, { item?.let { edit(it, false) } }, Modifier.testTag("snippet-open"), enabled = item != null, iconOnly = true)
                ToolbarButton(stringResource(Res.string.snippets_rename_folder), Lucide.FolderPen, { naming = row?.folder }, Modifier.testTag("snippet-rename-folder"), enabled = row != null && item == null, iconOnly = true)
                ToolbarButton(stringResource(Res.string.list_move_up), Lucide.ArrowUp, { item?.let { step(it, -1) } }, Modifier.testTag("snippet-up"), enabled = item != null, iconOnly = true)
                ToolbarButton(stringResource(Res.string.list_move_down), Lucide.ArrowDown, { item?.let { step(it, 1) } }, Modifier.testTag("snippet-down"), enabled = item != null, iconOnly = true)
                if (item != null) {
                    ActionsMenu(stringResource(Res.string.snippets_move), Lucide.Folder, listOf("") + folders, { it != item.snippet.folder }, { it.ifEmpty { noFolder } }, Modifier.testTag("snippet-move"), iconOnly = true) {
                        item.snippet = item.snippet.copy(folder = it)
                        items.remove(item)
                        items += item
                        open = open + folderPaths(listOf(it))
                    }
                }
                ToolbarButton(stringResource(Res.string.list_remove), Lucide.Trash2, {
                    when {
                        item != null -> items.remove(item)
                        row != null && items.none { inside(it.snippet.folder, row.folder) } -> made.removeAll { inside(it, row.folder) }
                        row != null -> removing = row.folder
                    }
                }, Modifier.testTag("snippet-remove"), enabled = row != null, iconOnly = true)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                Button(stringResource(Res.string.list_cancel), onClose)
                Button(stringResource(Res.string.form_ok), {
                    val kept = items.map { it.snippet }.filter { it.name.isNotEmpty() || it.text.isNotBlank() }
                    scope.launch {
                        try {
                            snippets.save(opened, kept)
                            onClose()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: IllegalStateException) {
                            failure = unreadable
                        } catch (e: Exception) {
                            failure = e.message ?: e.toString()
                        }
                    }
                }, Modifier.testTag("snippet-library-ok"), primary = true)
            }
        }
        editing?.let { which ->
            SnippetEditor(which.snippet, folders, onCancel = {
                if (fresh) items.remove(which)
                editing = null
            }) { done ->
                which.snippet = done
                open = open + folderPaths(listOf(done.folder))
                chosen = which.id
                editing = null
            }
        }
        naming?.let { renaming ->
            val path = remember(renaming) { TextFieldState(renaming) }
            Confirm(
                if (renaming.isEmpty()) stringResource(Res.string.snippets_new_folder_path) else stringResource(Res.string.snippets_rename_folder_path, renaming),
                stringResource(Res.string.form_ok),
                onCancel = { naming = null },
                content = { TextField(path, Modifier.width(320.dp).testTag("snippet-folder-path"), placeholder = stringResource(Res.string.snippets_folder)) },
                typing = true,
            ) {
                val typed = cleanFolder(path.text)
                if (renaming.isEmpty()) {
                    if (typed.isNotEmpty()) {
                        made += typed
                        open = open + folderPaths(listOf(typed))
                        chosen = typed
                    }
                } else if (typed.isNotEmpty() || folders.none { it != renaming && !inside(it, renaming) }) {
                    items.forEach { it.snippet = it.snippet.copy(folder = renamed(it.snippet.folder, renaming, typed)) }
                    for (at in made.indices) made[at] = renamed(made[at], renaming, typed)
                    open = open.map { renamed(it, renaming, typed) }.toSet()
                    chosen = typed
                }
                naming = null
            }
        }
        removing?.let { gone ->
            Confirm(stringResource(Res.string.snippets_remove_folder, gone), stringResource(Res.string.list_remove), onCancel = { removing = null }) {
                items.removeAll { inside(it.snippet.folder, gone) }
                made.removeAll { inside(it, gone) }
                chosen = null
                removing = null
            }
        }
    }
}

// one snippet alone: its name, folder, text and whether its sequences are keys
@Composable
private fun SnippetEditor(snippet: Snippet, folders: List<String>, onCancel: () -> Unit, onDone: (Snippet) -> Unit) {
    val palette = Theme.palette
    val shape = RoundedCornerShape(Theme.metrics.radius)
    val name = remember { TextFieldState(snippet.name) }
    val folder = remember { TextFieldState(snippet.folder) }
    val text = remember { TextFieldState(snippet.text) }
    var keys by remember { mutableStateOf(snippet.keys) }
    val noFolder = stringResource(Res.string.snippets_no_folder)
    Box(Modifier.fillMaxSize().scrim(palette.workspace.copy(alpha = 0.6f)).testTag("snippet-editor"), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 560.dp).padding(12.dp).dialogPanel(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.snippets_one), style = Theme.type.strong)
            TextField(name, Modifier.fillMaxWidth().testTag("snippet-name"), placeholder = stringResource(Res.string.snippets_name))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextField(folder, Modifier.weight(1f).testTag("snippet-folder"), placeholder = stringResource(Res.string.snippets_folder))
                ActionsMenu(stringResource(Res.string.snippets_choose_folder), Lucide.Folder, listOf("") + folders, { true }, { it.ifEmpty { noFolder } }, iconOnly = true) {
                    folder.setTextAndPlaceCursorAtEnd(it)
                }
            }
            BasicTextField(
                text,
                Modifier.fillMaxWidth().heightIn(min = 96.dp).background(palette.surface, shape).border(1.dp, palette.line, shape).padding(6.dp).testTag("snippet-text"),
                textStyle = Theme.type.mono.copy(color = palette.text),
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                cursorBrush = SolidColor(palette.accent),
                lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 5),
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Checkbox(keys, { keys = it }, Modifier.testTag("snippet-keys"))
                Text(stringResource(Res.string.snippets_keys), Modifier.clickable { keys = !keys }.hand(), color = palette.muted)
            }
            Text(stringResource(Res.string.snippets_hint), color = palette.muted, style = Theme.type.small)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                Button(stringResource(Res.string.list_cancel), onCancel)
                Button(stringResource(Res.string.form_ok), { onDone(Snippet(name.text.toString().trim(), text.text.toString(), cleanFolder(folder.text), keys)) }, Modifier.testTag("snippet-editor-ok"), primary = true)
            }
        }
    }
}
