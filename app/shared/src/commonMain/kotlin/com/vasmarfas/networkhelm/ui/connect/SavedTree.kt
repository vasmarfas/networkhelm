package com.vasmarfas.networkhelm.ui.connect

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Folder
import com.composables.icons.lucide.FolderOpen
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plug
import com.composables.icons.lucide.Server
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.UnstyledDropdownMenu
import com.composeunstyled.UnstyledIcon
import com.vasmarfas.networkhelm.app.LocalAppSettings
import com.vasmarfas.networkhelm.app.LocalSettings
import com.vasmarfas.networkhelm.app.SavedOrder
import com.vasmarfas.networkhelm.app.SavedRouter
import com.vasmarfas.networkhelm.app.SavedRouters
import com.vasmarfas.networkhelm.app.folderOf
import com.vasmarfas.networkhelm.model.naturalOrder
import com.vasmarfas.networkhelm.ui.kit.Button
import com.vasmarfas.networkhelm.ui.kit.DropdownItem
import com.vasmarfas.networkhelm.ui.kit.Hint
import com.vasmarfas.networkhelm.ui.kit.IconButton
import com.vasmarfas.networkhelm.ui.kit.ListScrollBar
import com.vasmarfas.networkhelm.ui.kit.LocalCompact
import com.vasmarfas.networkhelm.ui.kit.LocalSubmit
import com.vasmarfas.networkhelm.ui.kit.MenuPanel
import com.vasmarfas.networkhelm.ui.kit.Select
import com.vasmarfas.networkhelm.ui.kit.StayAtTop
import com.vasmarfas.networkhelm.ui.kit.TextField
import com.vasmarfas.networkhelm.ui.kit.arrow
import com.vasmarfas.networkhelm.ui.kit.touchTarget
import com.vasmarfas.networkhelm.ui.table.CommentMode
import com.vasmarfas.networkhelm.ui.table.TableLayout
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import com.vasmarfas.networkhelm.ui.table.marked
import com.vasmarfas.networkhelm.ui.theme.Theme
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.connect
import networkhelm.app.shared.generated.resources.connect_address
import networkhelm.app.shared.generated.resources.connect_clear_filter
import networkhelm.app.shared.generated.resources.connect_comment
import networkhelm.app.shared.generated.resources.connect_remove
import networkhelm.app.shared.generated.resources.connect_tree_edit
import networkhelm.app.shared.generated.resources.connect_tree_filter
import networkhelm.app.shared.generated.resources.connect_tree_nothing
import networkhelm.app.shared.generated.resources.connect_tree_opened
import networkhelm.app.shared.generated.resources.connect_tree_order
import networkhelm.app.shared.generated.resources.connect_tree_path
import networkhelm.app.shared.generated.resources.connect_tree_rename
import networkhelm.app.shared.generated.resources.connect_user
import networkhelm.app.shared.generated.resources.list_cancel

// the folders opened by hand, shared by the connection screen and the panel beside the windows of a router
private const val TREE = "connect/tree"

private val INDENT = 16.dp

// a saved router picked in the panel beside the windows: the connection screen takes it into its form and connects it, unless it is to be edited.
// typed: an address no saved router has, from the command line, which the form takes as if it were typed there
class Picked(val router: SavedRouter, val connect: Boolean, val typed: Boolean = false)

// a row of the tree: a folder by its path, or a router with the path of its folder
internal class SavedRow(val depth: Int, val folder: String, val router: SavedRouter? = null, val count: Int = 0, val open: Boolean = false) {
    val key: Any = router?.let { it.address to it.user } ?: folder
}

// the saved routers in the folders of their groups, built once for a list: a letter of the filter only walks the folders
internal class SavedFolders(routers: List<SavedRouter>, order: SavedOrder, words: (SavedRouter) -> String) {
    private val folders = HashMap<String, MutableList<String>>()
    private val held = HashMap<String, MutableList<Pair<SavedRouter, String>>>()
    private val counts = HashMap<String, Int>()

    init {
        val key: (SavedRouter) -> String = when (order) {
            SavedOrder.Address -> SavedRouter::address
            SavedOrder.Comment -> { router -> router.comment.trim() }
            SavedOrder.User -> { router -> router.user.trim() }
        }
        for (router in routers.sortedWith(compareBy(naturalOrder, key).thenBy(naturalOrder, SavedRouter::address).thenBy(naturalOrder, SavedRouter::user))) {
            val folder = folderOf(router.group)
            held.getOrPut(folder) { ArrayList() } += router to words(router)
            for (path in lineOf(folder)) counts[path] = (counts[path] ?: 0) + 1
        }
        for (path in counts.keys.sortedWith(compareBy(naturalOrder) { it.substringAfterLast('/') })) {
            folders.getOrPut(path.substringBeforeLast('/', "")) { ArrayList() } += path
        }
    }

    // a search opens matching folders except those closed by hand meanwhile
    fun rows(expanded: Set<String>, filter: String, shut: Set<String> = emptySet()): List<SavedRow> {
        val find = filter.trim().lowercase()
        val found = if (find.isEmpty()) null else HashMap<String, Int>().also { counted ->
            for ((folder, list) in held) {
                val matching = list.count { find in it.second }
                if (matching > 0) for (path in lineOf(folder)) counted[path] = (counted[path] ?: 0) + matching
            }
        }
        val out = ArrayList<SavedRow>()
        fun walk(folder: String, depth: Int) {
            for (child in folders[folder].orEmpty()) {
                val count = if (found == null) counts.getValue(child) else found[child] ?: continue
                val open = if (found == null) child in expanded else child !in shut
                out += SavedRow(depth, child, count = count, open = open)
                if (open) walk(child, depth + 1)
            }
            for ((router, words) in held[folder].orEmpty()) {
                if (found == null || find in words) out += SavedRow(depth, folder, router)
            }
        }
        walk("", 0)
        return out
    }
}

// the folder and the folders above it, the top one first
internal fun lineOf(folder: String): List<String> = if (folder.isEmpty()) emptyList() else folder.split('/').runningReduce { path, name -> "$path/$name" }

@Composable
internal fun SavedFilter(query: TextFieldState, placeholder: String, results: FocusRequester?, modifier: Modifier) {
    TextField(
        query,
        modifier.onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            if (event.key == Key.DirectionDown) return@onPreviewKeyEvent results?.requestFocus() == true
            val clear = event.key == Key.Escape && query.text.isNotEmpty()
            if (clear) query.clearText()
            clear
        },
        placeholder = placeholder,
        trailing = {
            if (query.text.isNotEmpty()) {
                IconButton(Lucide.X, stringResource(Res.string.connect_clear_filter), { query.clearText() }, Modifier.testTag("saved-clear"))
            }
        },
    )
}

@Composable
internal fun SavedTree(
    saved: SavedRouters,
    tables: TableLayouts,
    state: ConnectState,
    onOpen: (SavedRouter) -> Unit,
    onEdit: (SavedRouter) -> Unit,
    modifier: Modifier = Modifier,
    onPick: (SavedRouter) -> Unit = {},
    opened: (SavedRouter) -> Boolean = { false },
    filterModifier: Modifier = Modifier,
) {
    val palette = Theme.palette
    val metrics = Theme.metrics
    val compact = LocalCompact.current
    val ui = rememberCoroutineScope()
    val routers by saved.routers.collectAsState()
    val order = LocalSettings.current.savedOrder
    val labels = savedLabels()
    val store = LocalAppSettings.current
    val folders = remember(routers, order, labels) { SavedFolders(routers, order, labels::words) }
    val query = state.savedFilter
    val text = query.text.toString().trim()
    var shut by remember(text) { mutableStateOf(emptySet<String>()) }
    val expanded = tables[TREE]?.expanded.orEmpty().toSet()
    val rows = remember(folders, expanded, text, shut) { folders.rows(expanded, text, shut) }
    var selected by remember { mutableStateOf<Any?>(null) }
    var menuAt by remember { mutableStateOf<Pair<SavedRow, Offset>?>(null) }
    var renaming by remember { mutableStateOf<Pair<String, TextFieldState>?>(null) }
    var dragY by remember { mutableStateOf<Float?>(null) }
    val list = rememberLazyListState()
    StayAtTop(list, rows.firstOrNull()?.key)
    val focus = remember { FocusRequester() }
    val currentRows by rememberUpdatedState(rows)
    val phone by rememberUpdatedState(compact)
    val mark = SpanStyle(background = palette.warning.copy(alpha = 0.35f))
    val rowHeight = touchTarget ?: metrics.row + 2.dp
    val comments = LocalSettings.current.comments
    fun rowAt(y: Float) = list.layoutInfo.visibleItemsInfo.firstOrNull { y >= it.offset && y < it.offset + it.size }?.let { currentRows.getOrNull(it.index) }
    // the folder a router dragged with the mouse goes into: the folder under the pointer, or the folder of the router under it
    val target by remember { derivedStateOf { dragY?.let { rowAt(it)?.folder } } }
    fun toggle(folder: String) {
        if (text.isNotEmpty()) {
            shut = if (folder in shut) shut - folder else shut + folder
        } else {
            val kept = tables[TREE] ?: TableLayout()
            tables[TREE] = kept.copy(expanded = if (folder in kept.expanded) kept.expanded - folder else kept.expanded + folder)
        }
    }
    val choose by rememberUpdatedState { row: SavedRow ->
        selected = row.key
        if (row.router != null) onPick(row.router)
    }
    // a folder opens and closes with one press: the second press of a double click leaves it as the first one made it
    val press by rememberUpdatedState { row: SavedRow, opens: Boolean, again: Boolean ->
        val router = row.router
        choose(row)
        if (router == null) {
            if (!again) toggle(row.folder)
        } else if (opens) {
            onOpen(router)
        }
    }
    val drop by rememberUpdatedState { router: SavedRouter, folder: String ->
        if (folderOf(router.group) != folder) ui.launch { state.move(router, folder) }
    }
    LaunchedEffect(selected) {
        val at = rows.indexOfFirst { it.key == selected }.takeIf { it >= 0 } ?: return@LaunchedEffect
        val shown = list.layoutInfo.visibleItemsInfo
        val first = shown.firstOrNull()?.index ?: return@LaunchedEffect
        val last = shown.lastOrNull()?.index ?: return@LaunchedEffect
        if (at <= first) list.scrollToItem(at) else if (at >= last) list.scrollToItem((at - (last - first) + 1).coerceAtLeast(0))
    }
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            SavedFilter(query, stringResource(Res.string.connect_tree_filter), focus.takeIf { rows.isNotEmpty() }, filterModifier.weight(1f).testTag("tree-filter"))
            val orders = mapOf(
                SavedOrder.Address to stringResource(Res.string.connect_address),
                SavedOrder.Comment to stringResource(Res.string.connect_comment),
                SavedOrder.User to stringResource(Res.string.connect_user),
            )
            Hint(stringResource(Res.string.connect_tree_order)) {
                Select(order, SavedOrder.entries, { orders.getValue(it) }, { chosen -> ui.launch { store?.arrange { it.copy(savedOrder = chosen) } } }, Modifier.width(108.dp).testTag("tree-order"))
            }
        }
        renaming?.let { (folder, name) ->
            val path = folderOf(name.text.toString())
            val confirm = {
                renaming = null
                if (path.isNotEmpty() && path != folder) {
                    val kept = tables[TREE] ?: TableLayout()
                    tables[TREE] = kept.copy(expanded = kept.expanded.map { if (it == folder || it.startsWith("$folder/")) path + it.removePrefix(folder) else it }.distinct())
                    ui.launch { state.rename(folder, path) }
                }
            }
            val typing = remember { FocusRequester() }
            LaunchedEffect(folder) { typing.requestFocus() }
            Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(Res.string.connect_tree_path), color = palette.muted, style = Theme.type.small)
                CompositionLocalProvider(LocalSubmit provides confirm) { TextField(name, Modifier.fillMaxWidth().focusRequester(typing).testTag("tree-rename")) }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(stringResource(Res.string.list_cancel), { renaming = null })
                    Button(stringResource(Res.string.connect_tree_rename), confirm, Modifier.testTag("tree-rename-apply"), enabled = path.isNotEmpty() && path != folder, primary = true)
                }
            }
        }
        Box(
            Modifier.weight(1f).fillMaxWidth().background(palette.surface)
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val at = rows.indexOfFirst { it.key == selected }
                    val row = rows.getOrNull(at)
                    when (event.key) {
                        Key.DirectionDown -> rows.getOrNull(at + 1)?.let { choose(it) }
                        Key.DirectionUp -> rows.getOrNull(at - 1)?.let { choose(it) }
                        Key.Enter, Key.NumPadEnter -> {
                            val router = row?.router
                            when {
                                router != null -> onOpen(router)
                                row != null -> toggle(row.folder)
                                else -> return@onPreviewKeyEvent false
                            }
                        }
                        // the right arrow opens a closed folder, the left one closes an open folder
                        Key.DirectionRight, Key.DirectionLeft -> {
                            if (row == null || row.router != null || row.open != (event.key == Key.DirectionLeft)) return@onPreviewKeyEvent false
                            toggle(row.folder)
                        }
                        else -> return@onPreviewKeyEvent false
                    }
                    true
                }
                .focusRequester(focus)
                .focusable()
                .testTag("tree-rows"),
        ) {
            LazyColumn(
                Modifier.fillMaxSize()
                    .arrow()
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                if (event.type != PointerEventType.Press || !event.buttons.isSecondaryPressed) continue
                                val click = event.changes.firstOrNull() ?: continue
                                val row = rowAt(click.position.y) ?: continue
                                click.consume()
                                focus.requestFocus()
                                choose(row)
                                menuAt = row to click.position
                            }
                        }
                    }
                    .pointerInput(Unit) {
                        var lastPress = 0L
                        var lastRow: Any? = null
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            // a pen touches with no button held, like a finger
                            val touch = down.type != PointerType.Mouse
                            if (!touch && !currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
                            val row = rowAt(down.position.y) ?: return@awaitEachGesture
                            if (touch) {
                                var scrolled = false
                                val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                    waitForUpOrCancellation().also { if (it == null) scrolled = true }
                                }
                                when {
                                    up != null -> {
                                        up.consume()
                                        focus.requestFocus()
                                        val again = row.key == lastRow && down.uptimeMillis - lastPress < viewConfiguration.doubleTapTimeoutMillis
                                        lastPress = up.uptimeMillis
                                        lastRow = row.key
                                        press(row, phone || again, again)
                                    }
                                    // a long press opens the menu, as the right button does
                                    !scrolled -> {
                                        choose(row)
                                        menuAt = row to down.position
                                        waitForUpOrCancellation()?.consume()
                                    }
                                }
                                return@awaitEachGesture
                            }
                            down.consume()
                            focus.requestFocus()
                            val again = row.key == lastRow && down.uptimeMillis - lastPress < 400
                            lastPress = down.uptimeMillis
                            lastRow = row.key
                            press(row, again, again)
                            // shortcut: no scrolling at the edges while a router is dragged, as DataTable has, so the folder has to be in view
                            val router = row.router ?: return@awaitEachGesture
                            var dragged = false
                            while (true) {
                                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                if (!dragged && abs(change.position.y - down.position.y) < viewConfiguration.touchSlop) continue
                                dragged = true
                                change.consume()
                                dragY = change.position.y
                            }
                            val into = target
                            dragY = null
                            if (dragged && into != null) drop(router, into)
                        }
                    },
                state = list,
            ) {
                items(rows, key = { it.key }) { row ->
                    val router = row.router
                    val background = when {
                        router == null && row.folder == target -> palette.accent.copy(alpha = 0.22f)
                        row.key == selected -> palette.selection
                        else -> palette.surface
                    }
                    DisableSelection {
                        Column(Modifier.fillMaxWidth()) {
                            // the comment of a router stands as the setting of tables puts it: above the router, beside it or nowhere
                            val caption = router?.comment?.takeIf { it.isNotEmpty() && comments == CommentMode.Above }
                            if (caption != null) {
                                Text(
                                    marked(caption, text, mark),
                                    Modifier.fillMaxWidth().background(background).padding(start = 4.dp + INDENT * row.depth + 16.dp, top = 3.dp, end = 10.dp).testTag("tree-comment"),
                                    style = Theme.type.strong,
                                    color = if (row.key == selected || order == SavedOrder.Comment) palette.text else palette.muted,
                                    singleLine = true,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Row(
                                Modifier.fillMaxWidth().height(rowHeight).background(background).padding(start = 4.dp + INDENT * row.depth, end = 10.dp)
                                    .testTag(if (router == null) "tree-folder-${row.folder}" else "tree-router-${router.address}"),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (router == null) {
                                    UnstyledIcon(if (row.open) Lucide.ChevronDown else Lucide.ChevronRight, null, Modifier.size(14.dp), tint = palette.muted)
                                    UnstyledIcon(if (row.open) Lucide.FolderOpen else Lucide.Folder, null, Modifier.padding(start = 2.dp, end = 6.dp).size(metrics.icon), tint = palette.muted)
                                    Text(marked(row.folder.substringAfterLast('/'), text, mark), Modifier.weight(1f, fill = false), singleLine = true, overflow = TextOverflow.Ellipsis)
                                    Text("${row.count}", Modifier.padding(start = 6.dp), color = palette.faint, style = Theme.type.small, singleLine = true)
                                } else {
                                    UnstyledIcon(Lucide.Server, null, Modifier.padding(start = 16.dp, end = 6.dp).size(metrics.icon), tint = palette.muted)
                                    val comment = router.comment.takeIf { comments == CommentMode.InColumn && it.isNotBlank() }
                                    val first = when (order) {
                                        SavedOrder.Comment -> comment
                                        SavedOrder.User -> router.displayUser(labels.apiKey).takeIf { it.isNotBlank() }
                                        SavedOrder.Address -> null
                                    }
                                    val next = if (first == null) comment else router.address
                                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                        Text(marked(first ?: router.address, text, mark), singleLine = true, overflow = TextOverflow.Ellipsis)
                                        if (next != null) {
                                            Text(marked(next, text, mark), Modifier.weight(1f).padding(start = 8.dp), color = palette.muted, singleLine = true, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    if (opened(router)) UnstyledIcon(Lucide.Plug, stringResource(Res.string.connect_tree_opened), Modifier.size(12.dp).testTag("tree-opened"), tint = palette.success)
                                }
                            }
                        }
                    }
                }
            }
            ListScrollBar(list, Modifier.align(Alignment.CenterEnd))
            if (rows.isEmpty() && text.isNotEmpty()) {
                Text(stringResource(Res.string.connect_tree_nothing), Modifier.align(Alignment.Center).padding(16.dp), color = palette.muted, style = Theme.type.small)
            }
            menuAt?.let { (row, at) ->
                Box(Modifier.offset { IntOffset(at.x.roundToInt(), at.y.roundToInt()) }) {
                    UnstyledDropdownMenu(
                        expanded = true,
                        onExpandedChange = { if (!it) menuAt = null },
                        panel = {
                            MenuPanel {
                                val router = row.router
                                if (router == null) {
                                    DropdownItem(onClick = {
                                        menuAt = null
                                        renaming = row.folder to TextFieldState(row.folder)
                                    }) { Text(stringResource(Res.string.connect_tree_rename)) }
                                } else {
                                    SavedMenu(router, onOpen, onEdit, { ui.launch { state.remove(it) } }) { menuAt = null }
                                }
                            }
                        },
                        anchor = { Box(Modifier.size(1.dp)) },
                    )
                }
            }
        }
    }
}

// the menu of a saved router, in the tree and in the table
@Composable
internal fun SavedMenu(router: SavedRouter, onOpen: (SavedRouter) -> Unit, onEdit: (SavedRouter) -> Unit, onRemove: (SavedRouter) -> Unit, close: () -> Unit) {
    DropdownItem(onClick = {
        close()
        onOpen(router)
    }) { Text(stringResource(Res.string.connect)) }
    DropdownItem(onClick = {
        close()
        onEdit(router)
    }) { Text(stringResource(Res.string.connect_tree_edit)) }
    DropdownItem(onClick = {
        close()
        onRemove(router)
    }) { Text(stringResource(Res.string.connect_remove)) }
}
