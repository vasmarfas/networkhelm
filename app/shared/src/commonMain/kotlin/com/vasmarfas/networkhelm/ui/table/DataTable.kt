package com.vasmarfas.networkhelm.ui.table

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.draganddrop.dragAndDropSource
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropTransferData
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Flag
import com.composables.icons.lucide.GripVertical
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.UnstyledDropdownMenu
import com.composeunstyled.UnstyledIcon
import com.vasmarfas.networkhelm.model.naturalOrder
import com.vasmarfas.networkhelm.nettools.Ipv4
import com.vasmarfas.networkhelm.ui.kit.HorizontalScrollBar
import com.vasmarfas.networkhelm.ui.kit.ListScrollBar
import com.vasmarfas.networkhelm.ui.kit.LocalCompact
import com.vasmarfas.networkhelm.ui.kit.MenuPanel
import com.vasmarfas.networkhelm.ui.kit.StayAtTop
import com.vasmarfas.networkhelm.ui.kit.arrow
import com.vasmarfas.networkhelm.ui.kit.dense
import com.vasmarfas.networkhelm.ui.kit.hand
import com.vasmarfas.networkhelm.ui.theme.Palette
import com.vasmarfas.networkhelm.ui.theme.Theme
import com.vasmarfas.networkhelm.ui.theme.ThemeIcon
import com.vasmarfas.networkhelm.ui.theme.evangelionActive
import com.vasmarfas.networkhelm.ui.theme.lit
import com.vasmarfas.networkhelm.ui.theme.tintOf
import com.vasmarfas.networkhelm.ui.workspace.resizeIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.colour_badge
import kotlin.math.abs
import kotlin.math.roundToInt

class TableColumn<T>(
    val key: String,
    val title: String,
    val width: Dp?,
    val shown: (String) -> String = { it },
    val widest: String? = null,
    val icon: (T, String) -> ThemeIcon? = { _, _ -> null },
    val value: (T) -> String,
)

class SortKey(val column: String, val ascending: Boolean)

enum class RowTone { Normal, Faded }

@Stable
class TableState<K> {
    internal var displayed: List<K> = emptyList()
    var sort by mutableStateOf<List<SortKey>>(emptyList())
    var selected by mutableStateOf<Set<K>>(emptySet())
    internal var selecting by mutableStateOf(false)
    var anchor by mutableStateOf<K?>(null)
    val widths = mutableStateMapOf<String, Dp>()

    fun clearSelection() {
        selected = emptySet()
        anchor = null
        selecting = false
    }

    fun toggle(column: String, add: Boolean) {
        val next = SortKey(column, sort.firstOrNull { it.column == column }?.ascending != true)
        val others = if (add) sort.filterNot { it.column == column } else emptyList()
        val at = sort.indexOfFirst { it.column == column }.takeIf { add && it >= 0 } ?: others.size
        sort = others.toMutableList().also { it.add(at.coerceAtMost(it.size), next) }
    }
}

@Composable
fun <T, K : Any> DataTable(
    rows: List<T>,
    columns: List<TableColumn<T>>,
    key: (T) -> K,
    modifier: Modifier = Modifier,
    state: TableState<K> = remember { TableState() },
    onOpen: (T) -> Unit = {},
    onOpenColumn: ((T, String) -> Unit)? = null,
    onSelection: (Set<K>) -> Unit = {},
    caption: (T) -> String? = { null },
    notice: (T) -> String? = { null },
    flags: ((T) -> String)? = null,
    tone: (T) -> RowTone = { RowTone.Normal },
    highlight: String = "",
    follow: Boolean = false,
    detail: Boolean = false,
    category: ((T) -> String)? = null,
    // with onFold the categories fold by their headers, which count their rows, and the rows of none come last under uncategorized
    folded: Set<String> = emptySet(),
    onFold: ((String) -> Unit)? = null,
    uncategorized: String = "—",
    onMove: ((List<K>, K?) -> Unit)? = null,
    onMoveColumn: ((String, Int) -> Unit)? = null,
    onKey: (KeyEvent) -> Boolean = { false },
    picker: (@Composable () -> Unit)? = null,
    dragOut: (() -> DragAndDropTransferData?)? = null,
    separators: Boolean = false,
    numbers: ((T) -> String)? = null,
    menu: (@Composable (close: () -> Unit) -> Unit)? = null,
    onCell: (K, String?) -> Unit = { _, _ -> },
    focus: FocusRequester = remember { FocusRequester() },
    uniqueOrder: List<K>? = null,
    // what the table says with no row at all, as a list the router gave empty
    empty: String? = null,
    collapseDetails: Boolean = true,
    numberByIndex: Boolean = false,
    sortRevision: Any? = null,
    flagLegend: List<Pair<Char, String>> = emptyList(),
    parents: Map<K, K> = emptyMap(),
) {
    val palette = Theme.palette
    val metrics = Theme.metrics
    val eva = evangelionActive()
    val classic = Theme.classic
    val grid = palette.grid ?: palette.line
    val rowLine = if (eva) palette.line.copy(alpha = 0.55f) else grid
    val divider = if (separators) Modifier.drawBehind { drawLine(grid, Offset(size.width - 0.5f, 0f), Offset(size.width - 0.5f, size.height), 1f) } else Modifier
    val currentColumns by rememberUpdatedState(columns)
    val sort = state.sort
    val foldable = onFold != null && category != null
    val flat = if (rows.isEmpty() || sort.isEmpty() && category == null) rows else produceState(rows, rows, sort, columns.map { it.key }, sortRevision, category, foldable) {
        value = withContext(Dispatchers.Default) {
            val sorted = sorted(rows, currentColumns, sort)
            when {
                category == null -> sorted
                foldable -> sorted.sortedWith(compareBy<T> { category(it).isEmpty() }.then(compareBy(naturalOrder) { category(it) }))
                else -> sorted.sortedWith(compareBy(naturalOrder) { category(it) })
            }
        }
    }.value
    val tree = if (parents.isEmpty() || category != null) null else remember(flat, key, parents) { nestedRows(flat, key, parents) }
    val all = tree?.first ?: flat
    val shown = if (foldable && folded.isNotEmpty()) remember(all, folded, category) { all.filter { category(it) !in folded } } else all
    val (counts, groups, positions) = remember(all, foldable, category) {
        val counts = if (foldable) all.groupingBy(category).eachCountTo(linkedMapOf()) else emptyMap()
        val groups = counts.keys.toList()
        Triple(counts, groups, groups.indices.associateBy { groups[it] })
    }
    // the headers drawn above a row: of the folded categories since the row before, then of its own; the last row has those after it
    fun headersAbove(index: Int): List<String> {
        val group = category ?: return emptyList()
        val own = group(shown[index])
        if (index > 0 && group(shown[index - 1]) == own) return emptyList()
        if (!foldable) return listOf(own)
        val from = if (index == 0) 0 else positions.getValue(group(shown[index - 1])) + 1
        val to = positions.getValue(own) + 1
        // for a frame the rows may keep their order from before the categories
        return if (from < to) groups.subList(from, to) else listOf(own)
    }
    fun headersBelow(index: Int): List<String> {
        if (!foldable || index != shown.lastIndex) return emptyList()
        return groups.subList(positions.getValue(category(shown[index])) + 1, groups.size)
    }
    val (order, rowKeys) = if (uniqueOrder != null && shown === rows) uniqueOrder to uniqueOrder else remember(shown, key) {
        val keys = shown.map(key)
        keys to uniqueKeys(keys)
    }
    val indexed = numberByIndex && sort.isEmpty() && category == null && shown === rows && order === rowKeys
    SideEffect { state.displayed = order }
    val measurer = rememberTextMeasurer()
    val body = if (eva) Theme.type.mono else Theme.type.body
    val normalCell = body.copy(color = palette.text)
    val heading = if (eva) Theme.type.section else body
    val density = LocalDensity.current
    val widths = state.widths.toMap()
    val automatic = columns.filter { it.width == null && it.key !in widths }
    val indent = 14.dp
    val levels = remember(tree) { tree?.second?.values?.maxOrNull()?.coerceAtMost(6) ?: 0 }
    val fitted = remember(automatic.map { Triple(it.key, it.title, it.widest) }, rows.isEmpty(), body, heading, density, metrics.icon, levels) {
        val sample = rows.take(100)
        automatic.associate { column ->
            val values = sample.map { column.value(it) }
            // in a proportional font a value is not the widest for being the longest, so the few longest are measured
            val longest = values.distinct().map(column.shown).distinct().sortedByDescending { it.length }.take(8)
            val address = longest.firstOrNull {
                it.length in 7..21 && '.' in it && Ipv4.parse(it.substringBefore('/').substringBefore(':')) != null
            }
            val full = when {
                address == null -> null
                ':' in address -> "255.255.255.255:65535"
                '/' in address -> "255.255.255.255/32"
                else -> "255.255.255.255"
            }
            val label = measurer.measure(column.title + " \u25b2", heading, maxLines = 1, softWrap = false).size.width
            val value = (listOfNotNull(column.widest, full) + longest).maxOfOrNull { measurer.measure(it, body, maxLines = 1, softWrap = false).size.width }
            val px = maxOf(label, value ?: 0)
            val icon = if (sample.indices.any { column.icon(sample[it], values[it]) != null }) metrics.icon + 4.dp else 0.dp
            val extra = if (column == columns.first()) indent * levels else 0.dp
            column.key to (with(density) { px.toDp() } + 16.dp + icon + extra).coerceIn(56.dp, 360.dp)
        }
    }
    fun width(column: TableColumn<T>) = widths[column.key] ?: column.width ?: fitted.getValue(column.key)
    val notify by rememberUpdatedState(onSelection)
    val currentKeys by rememberUpdatedState(rowKeys)
    var exact by remember(state) { mutableStateOf<Set<Any>?>(null) }
    var cursor by remember(state) { mutableStateOf<Any?>(null) }
    var reported by remember(state) { mutableStateOf<Set<K>?>(null) }
    fun selection(): Set<Any> = exact?.takeIf { reported == state.selected } ?: state.selected
    fun anchor(): Any? = cursor?.takeIf { sourceKey<K>(it) == state.anchor } ?: state.anchor
    fun choose(selection: Set<Any>, anchor: Any?) {
        exact = selection.takeIf { keys -> keys.any { it is DuplicateKey } }
        cursor = anchor as? DuplicateKey
        val ids = selection.mapTo(LinkedHashSet(selection.size)) { sourceKey<K>(it) }
        reported = ids
        state.selected = ids
        state.anchor = anchor?.let { sourceKey(it) }
        notify(ids)
    }
    LaunchedEffect(rowKeys) {
        if (selection().isEmpty() && anchor() == null) return@LaunchedEffect
        val present = if (selection().size <= 3) rowKeys else rowKeys.toSet()
        if (!present.containsAll(selection()) || anchor()?.let { it !in present } == true) {
            choose(selection().filterTo(LinkedHashSet()) { it in present }, anchor()?.takeIf { it in present })
        }
    }
    val flagStyle = Theme.type.small
    val flagWidth = remember(flagLegend, measurer, flagStyle, density) {
        if (flagLegend.isEmpty()) 38.dp else with(density) {
            val sample = flagLegend.joinToString("") { it.first.toString() }
            maxOf(38.dp, measurer.measure(sample, flagStyle, maxLines = 1).size.width.toDp() + 10.dp)
        }
    }
    val numberWidth = if (onMove != null) 52.dp else 40.dp
    val lead = (if (flags != null) flagWidth else 0.dp) + if (numbers != null) numberWidth else 0.dp
    val total = columns.fold(lead) { sum, column -> sum + width(column) } + 28.dp
    var viewport by remember { mutableIntStateOf(0) }
    val room = with(density) { viewport.toDp() }
    // the last column takes the room the others leave, so a long value is not cut beside empty space
    fun drawn(column: TableColumn<T>) = width(column) + if (!detail && column == columns.lastOrNull()) (room - total).coerceAtLeast(0.dp) else 0.dp
    val drawnWidths = if (detail) emptyList() else columns.map { drawn(it) }
    val cellModifiers = drawnWidths.map { Modifier.width(it).fillMaxHeight().then(divider).padding(horizontal = 6.dp) }
    val textHeight = remember(measurer, body, density) {
        with(density) { measurer.measure("0", body, maxLines = 1).size.height.toDp() }
    }
    val mark = SpanStyle(background = palette.warning.copy(alpha = 0.35f))
    val list = rememberLazyListState()
    StayAtTop(list, rowKeys.firstOrNull())
    var dragY by remember { mutableStateOf<Float?>(null) }
    val dropAt by remember { derivedStateOf { dragY?.let { gap(list, it) } } }
    var menuAt by remember { mutableStateOf<Offset?>(null) }
    val withMenu by rememberUpdatedState(menu != null)
    val pointed by rememberUpdatedState(onCell)
    val columnAt by rememberUpdatedState { x: Float ->
        val ends = columns.runningFold(lead) { end, column -> end + drawn(column) }.drop(1)
        if (detail) null else columns.getOrNull(ends.indexOfFirst { with(density) { it.toPx() } > x })?.key
    }
    val rowPx = with(density) { metrics.row.toPx() }
    LaunchedEffect(list, rowPx) {
        snapshotFlow { dragY }.collectLatest { y ->
            val band = rowPx * 1.5f
            val height = list.layoutInfo.viewportSize.height
            val depth = when {
                y == null -> return@collectLatest
                y < band -> y - band
                y > height - band -> y - (height - band)
                else -> return@collectLatest
            }
            val step = (depth / band).coerceIn(-2f, 2f) * rowPx / 4
            while (list.scrollBy(step) != 0f) withFrameNanos {}
        }
    }
    var seen by remember { mutableIntStateOf(0) }
    LaunchedEffect(shown.size) {
        val last = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
        if (follow && shown.isNotEmpty() && last >= seen - 2) list.scrollToItem(shown.lastIndex)
        seen = shown.size
    }
    val currentRows by rememberUpdatedState(shown)
    val currentOrder by rememberUpdatedState(order)
    val currentAbove by rememberUpdatedState({ index: Int -> headersAbove(index) })
    val currentBelow by rememberUpdatedState({ index: Int -> headersBelow(index) })
    val currentFold by rememberUpdatedState(onFold)
    val move by rememberUpdatedState(onMove)
    val open by rememberUpdatedState(onOpen)
    val openColumn by rememberUpdatedState(onOpenColumn)
    fun openRow(row: T, cells: Boolean, x: Float) {
        val take = openColumn
        val column = if (take != null && cells && !detail) columnAt(x) else null
        if (take != null && column != null) take(row, column) else open(row)
    }
    val phone by rememberUpdatedState(LocalCompact.current)
    val sideways = rememberScrollState()
    val leadPx = with(density) {
        (if (numbers == null) 0 else numberWidth.roundToPx()) + if (flags == null) 0 else flagWidth.roundToPx()
    }
    val ends = remember(drawnWidths, density, leadPx) {
        with(density) {
            var x = leadPx
            IntArray(drawnWidths.size) { i ->
                x += drawnWidths[i].roundToPx()
                x
            }
        }
    }
    val visibleColumns by remember(ends, sideways) {
        derivedStateOf { columnRange(ends, sideways.value, viewport) }
    }
    var columnMark by remember(ends, onMoveColumn != null) { mutableIntStateOf(-1) }
    fun dragColumn(index: Int, shift: Float, drop: Boolean) {
        if (shift == 0f) {
            columnMark = -1
            return
        }
        fun edge(gap: Int) = if (gap == 0) leadPx else ends[gap - 1]
        var gap = if (shift > 0f) index + 1 else index
        val x = edge(gap) + shift
        while (gap < ends.size && x > (edge(gap) + edge(gap + 1)) / 2f) gap++
        while (gap > 0 && x < (edge(gap) + edge(gap - 1)) / 2f) gap--
        val at = if (gap > index) gap - 1 else gap
        columnMark = if (drop || at == index) -1 else edge(gap)
        if (drop && at != index) onMoveColumn?.invoke(columns[index].key, at)
    }
    fun step(to: Int) = rowKeys.getOrNull(to.coerceIn(0, (order.size - 1).coerceAtLeast(0)))?.let { choose(setOf(it), it) }
    fun page() = (list.layoutInfo.visibleItemsInfo.size - 1).coerceAtLeast(1)
    fun anchorIndex() = anchor()?.let { rowKeys.indexOf(it) } ?: -1
    // the row a press finds stays where it is, though the edge cuts it: the second press of a double click would meet the next one
    var pressed by remember { mutableStateOf<Any?>(null) }
    LaunchedEffect(anchor()) {
        val at = anchorIndex()
        val stays = pressed == anchor()
        pressed = null
        if (at < 0 || stays) return@LaunchedEffect
        val visible = list.layoutInfo.visibleItemsInfo
        val top = visible.firstOrNull()?.index ?: return@LaunchedEffect
        val bottom = visible.lastOrNull()?.index ?: return@LaunchedEffect
        if (at in 0 until top) list.scrollToItem(at)
        if (at >= bottom) list.scrollToItem((at - (bottom - top) + 1).coerceAtLeast(0))
    }
    val headerFrame = if (eva) Modifier.border(1.dp, palette.accent) else Modifier.drawWithContent {
        drawContent()
        drawLine(palette.line, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), 1f)
        if (!classic) drawLine(palette.line, Offset(0f, 0.5f), Offset(size.width, 0.5f), 1f)
    }
    Column(modifier) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Box(
                Modifier.fillMaxSize()
                    .background(palette.surface)
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        // AltGr comes as Ctrl with Alt, and the letter it types is no shortcut
                        val ctrl = event.isCtrlPressed && !event.isAltPressed || event.isMetaPressed
                        when {
                            ctrl && event.key == Key.A -> choose(rowKeys.toSet(), rowKeys.firstOrNull())
                            event.key == Key.DirectionDown -> step(anchorIndex() + 1)
                            event.key == Key.DirectionUp -> step(anchorIndex() - 1)
                            event.key == Key.PageDown -> step(anchorIndex() + page())
                            event.key == Key.PageUp -> step(anchorIndex() - page())
                            event.key == Key.MoveHome -> step(0)
                            event.key == Key.MoveEnd -> step(order.lastIndex)
                            event.key == Key.Spacebar -> anchor()?.let { key -> choose(if (key in selection()) selection() - key else selection() + key, key) }
                            event.key == Key.Enter -> shown.getOrNull(anchorIndex())?.let(onOpen)
                            else -> return@onPreviewKeyEvent onKey(event)
                        }
                        true
                    }
                    .focusRequester(focus)
                    .focusable()
                    .testTag("table")
                    .layout { measurable, constraints ->
                        // LazyColumn composes the first rows during measure, before onSizeChanged
                        if (constraints.hasFixedWidth) viewport = constraints.maxWidth
                        val placeable = measurable.measure(constraints)
                        if (!constraints.hasFixedWidth) viewport = placeable.width
                        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                    }
                    .then(if (detail) Modifier else Modifier.horizontalScroll(sideways)),
            ) {
                Column(if (detail) Modifier.fillMaxWidth() else Modifier.width(maxOf(room, total))) {
                    if (!detail) {
                        val headerDivider = when {
                            eva -> Modifier.evaDivider(palette)
                            classic -> Modifier.sunkenEnd(palette)
                            separators -> Modifier.drawBehind { drawLine(palette.line, Offset(size.width - 0.5f, 0f), Offset(size.width - 0.5f, size.height), 1f) }
                            else -> Modifier
                        }
                        val insertion = if (onMoveColumn == null) Modifier else Modifier.drawWithContent {
                            drawContent()
                            if (columnMark < 0) return@drawWithContent
                            val px = 1.dp.toPx()
                            val x = columnMark.toFloat().coerceAtLeast(1.5f * px)
                            drawLine(palette.raised, Offset(x, 0f), Offset(x, size.height), 5f * px)
                            drawLine(palette.accent, Offset(x, 0f), Offset(x, size.height), 3f * px)
                            drawRect(palette.accent, Offset(x - 4f * px, 0f), Size(8f * px, 3f * px))
                            drawRect(palette.accent, Offset(x - 4f * px, size.height - 3f * px), Size(8f * px, 3f * px))
                        }
                        Row(Modifier.fillMaxWidth().height(metrics.row).background(palette.raised).then(insertion).then(headerFrame), verticalAlignment = Alignment.CenterVertically) {
                            if (numbers != null) {
                                Box(
                                    Modifier.width(numberWidth).fillMaxHeight().then(headerDivider).clickable { state.sort = emptyList() }.hand().padding(horizontal = 6.dp),
                                    contentAlignment = Alignment.CenterEnd,
                                ) {
                                    Text(if (sort.isEmpty()) "# \u25b2" else "#", style = heading, color = if (eva) palette.accent else palette.muted, singleLine = true)
                                }
                            }
                            if (flags != null) {
                                Box(Modifier.width(flagWidth).fillMaxHeight().then(headerDivider), contentAlignment = Alignment.Center) {
                                    if (flagLegend.isNotEmpty()) FlagLegend(flagLegend)
                                    else if (!classic) UnstyledIcon(Lucide.Flag, null, Modifier.size(12.dp), tint = if (eva) palette.accent else palette.muted)
                                }
                            }
                            columns.forEachIndexed { index, column ->
                                key(column.key) {
                                    DisableSelection {
                                        Header(column, drawn(column), state, separators, { state.widths[column.key] = it }, onMoveColumn?.let { { shift, drop -> dragColumn(index, shift, drop) } })
                                    }
                                }
                            }
                        }
                    }
                    // every category folded: the headers stand alone, and no row carries them
                    if (foldable && shown.isEmpty()) {
                        for (header in groups) CategoryHeader(header.ifEmpty { uncategorized }, counts[header], true, Modifier.clickable { onFold(header) }.hand())
                    }
                    LazyColumn(
                        // empty drag picture: the default one draws the list through a recording that leaves the rows out
                        Modifier.fillMaxSize().arrow().then(if (dragOut != null && onMove == null) Modifier.dragAndDropSource({}) { _: Offset -> dragOut() } else Modifier).pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    if (event.type != PointerEventType.Press || !event.buttons.isSecondaryPressed || !withMenu) continue
                                    val press = event.changes.firstOrNull() ?: continue
                                    val y = press.position.y.roundToInt()
                                    val index = list.layoutInfo.visibleItemsInfo.firstOrNull { y >= it.offset && y < it.offset + it.size }?.index
                                    val id = index?.let(currentKeys::getOrNull) ?: continue
                                    pressed = id
                                    press.consume()
                                    focus.requestFocus()
                                    if (id !in selection()) choose(setOf(id), id)
                                    pointed(sourceKey(id), columnAt(press.position.x))
                                    menuAt = press.position
                                }
                            }
                        }.pointerInput(Unit) {
                            var lastPress = 0L
                            var lastRow: Any? = null
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                // a pen touches with no button held, like a finger
                                val touch = down.type != PointerType.Mouse
                                if (!touch && !currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
                                val y = down.position.y.roundToInt()
                                val item = list.layoutInfo.visibleItemsInfo.firstOrNull { y >= it.offset && y < it.offset + it.size }
                                if (item == null) {
                                    // an empty list has no row to press, and its keys work all the same
                                    if (!touch) {
                                        down.consume()
                                        focus.requestFocus()
                                    }
                                    return@awaitEachGesture
                                }
                                val index = item.index
                                val id = currentKeys.getOrNull(index) ?: return@awaitEachGesture
                                // a header of a category above the row, or after the last one, folds that category
                                val inside = y - item.offset
                                val above = currentAbove(index)
                                val below = currentBelow(index)
                                val end = item.size - below.size * rowPx
                                val header = when {
                                    currentFold == null -> null
                                    inside < above.size * rowPx -> above.getOrNull((inside / rowPx).toInt())
                                    inside >= end -> below.getOrNull(((inside - end) / rowPx).toInt())
                                    else -> null
                                }
                                if (header != null) {
                                    down.consume()
                                    if (waitForUpOrCancellation(PointerEventPass.Initial)?.also { it.consume() } != null) currentFold?.invoke(header)
                                    return@awaitEachGesture
                                }
                                pressed = id
                                val cells = y >= item.offset + end - rowPx
                                if (touch) {
                                    var scrolled = false
                                    val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                        waitForUpOrCancellation().also { if (it == null) scrolled = true }
                                    }
                                    when {
                                        up != null -> {
                                            up.consume()
                                            focus.requestFocus()
                                            if (state.selecting) {
                                                val picked = if (id in selection()) selection() - id else selection() + id
                                                choose(picked, id)
                                                state.selecting = picked.isNotEmpty()
                                                return@awaitEachGesture
                                            }
                                            val again = id == lastRow && down.uptimeMillis - lastPress < viewConfiguration.doubleTapTimeoutMillis
                                            lastPress = up.uptimeMillis
                                            lastRow = id
                                            choose(setOf(id), id)
                                            // the rows may have moved while the finger was down
                                            if (phone || again) currentRows.getOrNull(currentKeys.indexOf(id))?.let { openRow(it, cells, down.position.x) }
                                        }
                                        !scrolled -> {
                                            if (id !in currentKeys) return@awaitEachGesture
                                            if (!withMenu) {
                                                choose(if (id in selection()) selection() - id else selection() + id, id)
                                            } else {
                                                lastRow = null
                                                focus.requestFocus()
                                                if (!state.selecting || id !in selection()) choose(setOf(id), id)
                                                state.selecting = true
                                                pointed(sourceKey(id), columnAt(down.position.x))
                                                menuAt = down.position
                                            }
                                            waitForUpOrCancellation(PointerEventPass.Initial)?.consume()
                                        }
                                    }
                                    return@awaitEachGesture
                                }
                                // consumed, or the workspace behind takes the keyboard back on release
                                down.consume()
                                focus.requestFocus()
                                val again = id == lastRow && down.uptimeMillis - lastPress < 400
                                lastPress = down.uptimeMillis
                                lastRow = id
                                if (again) {
                                    currentRows.getOrNull(index)?.let { openRow(it, cells, down.position.x) }
                                    return@awaitEachGesture
                                }
                                val modifiers = currentEvent.keyboardModifiers
                                val ctrl = modifiers.isCtrlPressed || modifiers.isMetaPressed
                                val shift = modifiers.isShiftPressed
                                val keep = !ctrl && !shift && id in selection() && selection().size > 1
                                if (!keep) select(selection(), anchor(), id, currentKeys, ctrl, shift).let { (selection, anchor) -> choose(selection, anchor) }
                                val moving = move
                                var dragged = false
                                while (true) {
                                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) {
                                        if (dragged) dragY = change.position.y
                                        break
                                    }
                                    if (moving == null || (!dragged && abs(change.position.y - down.position.y) < viewConfiguration.touchSlop)) continue
                                    dragged = true
                                    change.consume()
                                    dragY = change.position.y
                                }
                                val target = dropAt
                                dragY = null
                                if (dragged) lastRow = null
                                when {
                                    dragged && target != null -> moveTo(currentOrder, state.selected, target)?.let { (ids, before) -> move?.invoke(ids, before) }
                                    keep -> choose(setOf(id), id)
                                }
                            }
                        },
                        state = list,
                    ) {
                        itemsIndexed(shown, key = { index, _ -> if (rowKeys === order) order[index] else index }, contentType = { _, _ -> detail }) { index, row ->
                            DisableSelection {
                                val selected = rowKeys[index] in selection()
                                val inset = indent * (tree?.second?.get(order[index])?.coerceAtMost(6) ?: 0)
                                val color = when (tone(row)) {
                                    RowTone.Normal -> palette.text
                                    RowTone.Faded -> palette.faint
                                }
                                Column(
                                    Modifier.drawWithContent {
                                        drawContent()
                                        drawLine(rowLine, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), 1f)
                                        val at = dropAt ?: return@drawWithContent
                                        val line = 2.dp.toPx()
                                        if (at == index) drawRect(palette.accent, Offset.Zero, Size(size.width, line))
                                        if (at == index + 1 && index == shown.lastIndex) drawRect(palette.accent, Offset(0f, size.height - line), Size(size.width, line))
                                    },
                                ) {
                                    for (header in headersAbove(index)) CategoryHeader(header.ifEmpty { uncategorized }, counts[header].takeIf { foldable }, header in folded)
                                    val edge = palette.selectionEdge
                                    val background = when {
                                        !selected -> Modifier.background(palette.surface)
                                        edge == null -> Modifier.background(palette.selection)
                                        else -> Modifier.drawBehind {
                                            drawRect(palette.selection)
                                            drawRect(edge, size = Size(3.dp.toPx(), size.height))
                                        }
                                    }
                                    caption(row)?.let {
                                        Text(
                                            marked(it, highlight, mark),
                                            Modifier.fillMaxWidth().then(background).padding(start = 6.dp, top = 3.dp, bottom = 1.dp),
                                            style = Theme.type.strong,
                                            color = if (selected) palette.text else palette.muted,
                                        )
                                    }
                                    notice(row)?.let {
                                        Text(
                                            marked(it, highlight, mark),
                                            Modifier.fillMaxWidth().then(background).padding(start = 6.dp, top = 3.dp, bottom = 1.dp).testTag("row-notice"),
                                            style = Theme.type.strong,
                                            color = palette.danger,
                                        )
                                    }
                                    if (detail) {
                                        Row(Modifier.fillMaxWidth().heightIn(min = metrics.row).then(background).padding(vertical = 3.dp)) {
                                            if (flags != null) Flags(flags(row), flagWidth)
                                            val limited = collapseDetails && dense && (!selected || state.selecting)
                                            FlowRow(Modifier.weight(1f).padding(start = 6.dp + inset, end = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), maxLines = if (limited) 2 else Int.MAX_VALUE) {
                                                for (column in columns) {
                                                    val value = column.shown(column.value(row))
                                                    if (value.isEmpty()) continue
                                                    val text = buildAnnotatedString {
                                                        withStyle(SpanStyle(color = palette.muted)) { append(column.title + " ") }
                                                        if (highlight.isEmpty()) append(value) else append(marked(value, highlight, mark))
                                                    }
                                                    Text(text, style = body, color = color, singleLine = limited, overflow = TextOverflow.Ellipsis)
                                                }
                                            }
                                        }
                                    } else {
                                        Row(Modifier.fillMaxWidth().height(metrics.row).then(background), verticalAlignment = Alignment.CenterVertically) {
                                            if (numbers != null) {
                                                Row(Modifier.width(numberWidth).fillMaxHeight().then(divider).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                                    if (onMove != null) UnstyledIcon(Lucide.GripVertical, null, Modifier.size(12.dp), tint = palette.faint)
                                                    Text(if (indexed) index.toString() else numbers(row), Modifier.weight(1f).testTag("number"), style = body, color = if (eva && selected && color == palette.text) palette.accent else color, singleLine = true, textAlign = TextAlign.End)
                                                }
                                            }
                                            if (flags != null) Flags(flags(row), flagWidth, Modifier.fillMaxHeight().then(divider))
                                            val range = visibleColumns
                                            for (i in columns.indices) {
                                                val column = columns[i]
                                                if (i !in range) {
                                                    // offscreen text stays accessible without measuring a paragraph
                                                    Spacer(cellModifiers[i].wrapContentHeight().height(textHeight).semantics {
                                                        text = marked(column.shown(column.value(row)), highlight, mark)
                                                    })
                                                    continue
                                                }
                                                val value = column.value(row)
                                                val icon = column.icon(row, value)
                                                val shownValue = column.shown(value)
                                                val status = if (eva && shownValue.isNotEmpty() && column.key in statusColumns) {
                                                    if (color != palette.text) color else palette.tintOf(icon) ?: when (shownValue.lowercase()) {
                                                        "active", "bound", "connected", "established", "online", "running", "up" -> palette.success
                                                        "down", "error", "failed", "offline", "unreachable" -> palette.danger
                                                        "connecting", "pending", "searching", "waiting" -> palette.warning
                                                        else -> palette.accent
                                                    }
                                                } else null
                                                val cell = if (i == 0 && inset > 0.dp) cellModifiers[i].padding(start = inset) else cellModifiers[i]
                                                if (icon == null && status == null && highlight.isEmpty()) {
                                                    val style = if (color == palette.text) normalCell else body.copy(color = color)
                                                    BasicText(shownValue, cell.wrapContentHeight(), style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    continue
                                                }
                                                Row(cell, verticalAlignment = Alignment.CenterVertically) {
                                                    if (icon != null) UnstyledIcon(icon.vector, null, Modifier.padding(end = 4.dp).size(metrics.icon).testTag("cell-icon"), tint = palette.tintOf(icon)?.takeIf { color == palette.text } ?: color)
                                                    val label = if (status == null) Modifier else Modifier.drawBehind {
                                                        val pad = 3.dp.toPx()
                                                        drawRect(status.copy(alpha = 0.12f), Offset(-pad, 0f), Size(size.width + 2 * pad, size.height))
                                                    }
                                                    Text(marked(shownValue, highlight, mark), label, style = body, color = status ?: color, singleLine = true, overflow = TextOverflow.Ellipsis)
                                                }
                                            }
                                        }
                                    }
                                    for (header in headersBelow(index)) CategoryHeader(header.ifEmpty { uncategorized }, counts[header], true)
                                }
                            }
                        }
                    }
                }
                val at = menuAt
                if (at != null && menu != null) {
                    val top = if (detail) 0 else with(density) { metrics.row.roundToPx() }
                    Box(Modifier.offset { IntOffset(at.x.roundToInt(), at.y.roundToInt() + top) }) {
                        UnstyledDropdownMenu(
                            expanded = true,
                            onExpandedChange = { if (!it) menuAt = null },
                            panel = { MenuPanel { menu { menuAt = null } } },
                            anchor = { Box(Modifier.size(1.dp)) },
                        )
                    }
                }
            }
            ListScrollBar(list, Modifier.align(Alignment.CenterEnd).padding(top = if (detail) 0.dp else metrics.row))
            if (empty != null && rows.isEmpty()) Text(empty, Modifier.align(Alignment.Center).padding(16.dp).testTag("table-empty"), color = palette.muted, style = Theme.type.small)
            // the button of the columns stays at the end of the header while the columns scroll under it
            if (picker != null && !detail) {
                Box(
                    Modifier.align(Alignment.TopEnd).height(metrics.row).background(palette.raised).then(headerFrame),
                    contentAlignment = Alignment.Center,
                ) { picker() }
            }
        }
        if (!detail) HorizontalScrollBar(sideways, viewport)
    }
}

// a descending first key reads the rows backwards, so that equal ones come out reversed too, as the reverse of the ascending order
internal fun <T> sorted(rows: List<T>, columns: List<TableColumn<T>>, sort: List<SortKey>): List<T> {
    if (rows.size < 2) return rows
    val keyed = sort.mapNotNull { key ->
        columns.firstOrNull { it.key == key.column }?.let { column -> key.ascending to rows.map { cellKey(column.value(it)) } }
    }
    val first = keyed.firstOrNull() ?: return rows
    val indices = MutableList(rows.size) { if (first.first) it else rows.lastIndex - it }
    indices.sortWith { a, b ->
        var result = 0
        for (i in keyed.indices) {
            val (ascending, cells) = keyed[i]
            result = cells[a].compareTo(cells[b])
            if (result != 0) {
                if (!ascending) result = -result
                break
            }
        }
        result
    }
    return indices.map { rows[it] }
}

private fun gap(list: LazyListState, y: Float): Int {
    val items = list.layoutInfo.visibleItemsInfo
    val item = items.firstOrNull { y < it.offset + it.size } ?: return (items.lastOrNull()?.index ?: -1) + 1
    return if (y < item.offset + item.size / 2f) item.index else item.index + 1
}

private val statusColumns = setOf("state", "status", "link-status", "oper-state", "tcp-state", "connection-state", "dhcp-status")

private fun Modifier.evaDivider(palette: Palette): Modifier = drawWithContent {
    drawContent()
    drawLine(palette.accent, Offset(size.width - 0.5f, 0f), Offset(size.width - 0.5f, size.height), 1f)
}

private fun Modifier.sunkenEnd(palette: Palette): Modifier = drawWithContent {
    drawContent()
    val px = 1.dp.toPx()
    drawLine(palette.line, Offset(size.width - px * 1.5f, px * 2), Offset(size.width - px * 1.5f, size.height - px * 2), px)
    drawLine(palette.lit, Offset(size.width - px / 2, px * 2), Offset(size.width - px / 2, size.height - px * 2), px)
}

@Composable
private fun <T> Header(column: TableColumn<T>, width: Dp, state: TableState<*>, separators: Boolean, onResize: (Dp) -> Unit, onDrag: ((Float, Boolean) -> Unit)?) {
    val palette = Theme.palette
    val eva = evangelionActive()
    val density = LocalDensity.current
    val position = state.sort.indexOfFirst { it.column == column.key }
    val mark = when {
        position < 0 -> ""
        else -> (if (state.sort[position].ascending) " ▲" else " ▼") + if (state.sort.size > 1) "${position + 1}" else ""
    }
    var shift by remember { mutableStateOf(false) }
    var dragged by remember { mutableFloatStateOf(0f) }
    val drag by rememberUpdatedState(onDrag)
    val classic = Theme.classic
    val divider = when {
        eva -> Modifier.evaDivider(palette)
        classic -> Modifier.sunkenEnd(palette)
        separators -> Modifier.drawWithContent {
            drawContent()
            drawLine(palette.line, Offset(size.width - 0.5f, 0f), Offset(size.width - 0.5f, size.height), 1f)
        }
        else -> Modifier
    }
    Box(Modifier.width(width).fillMaxHeight().zIndex(if (dragged != 0f) 1f else 0f).then(divider)) {
        Text(
            column.title + mark,
            Modifier
                .fillMaxSize()
                .pointerInput(column.key) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.type == PointerEventType.Press) shift = event.keyboardModifiers.isShiftPressed
                        }
                    }
                }
                .pointerInput(column.key, onDrag != null) {
                    if (onDrag == null) return@pointerInput
                    // a mouse starts a drag after a pixel, and the drag cancels the click that sorts: the column moves after the slop of a finger
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var moving = false
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (change.isConsumed) break
                                val travel = change.position.x - down.position.x
                                if (!moving) {
                                    if (!change.pressed) break
                                    if (abs(travel) <= viewConfiguration.touchSlop) continue
                                    moving = true
                                }
                                val near = change.position.y in -size.height.toFloat()..size.height * 2f
                                dragged = if (near) travel else 0f
                                if (!change.pressed) {
                                    if (event.type == PointerEventType.Release && near) drag?.invoke(dragged, true)
                                    break
                                }
                                drag?.invoke(dragged, false)
                                change.consume()
                            }
                        } finally {
                            if (moving) {
                                dragged = 0f
                                drag?.invoke(0f, false)
                            }
                        }
                    }
                }
                .clickable { state.toggle(column.key, shift) }
                .hand()
                // after the pointer handlers, so that only the drawing follows the pointer and the drag keeps its own frame
                .offset { IntOffset(dragged.roundToInt(), 0) }
                .background(if (dragged != 0f || eva && position >= 0) palette.selection else palette.raised)
                .padding(horizontal = 6.dp, vertical = if (classic) 0.dp else 3.dp),
            style = if (eva) Theme.type.section else Theme.type.body,
            color = if (eva) palette.accent else palette.muted,
            singleLine = true,
            overflow = TextOverflow.Ellipsis,
        )
        val current by rememberUpdatedState(width)
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .width(8.dp)
                .fillMaxHeight()
                .pointerHoverIcon(resizeIcon(1, 0))
                .testTag("resize-${column.key}")
                .pointerInput(column.key) { detectTapGestures(onDoubleTap = { state.widths.remove(column.key) }) }
                .pointerInput(column.key) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val start = current
                        var moved = 0f
                        horizontalDrag(down.id) { change ->
                            moved += change.positionChange().x
                            change.consume()
                            onResize((start + with(density) { moved.toDp() }).coerceAtLeast(40.dp))
                        }
                    }
                },
        )
    }
}

// the header of a category; where the categories fold, it is one row high, as the press on it is told by its place, and counts the rows
@Composable
private fun CategoryHeader(name: String, count: Int?, folded: Boolean, modifier: Modifier = Modifier) {
    val palette = Theme.palette
    if (count == null) {
        Text(name, modifier.fillMaxWidth().background(palette.raised).padding(horizontal = 6.dp, vertical = 3.dp), style = Theme.type.strong)
        return
    }
    Row(modifier.fillMaxWidth().height(Theme.metrics.row).background(palette.raised).padding(horizontal = 6.dp).testTag("category"), verticalAlignment = Alignment.CenterVertically) {
        UnstyledIcon(if (folded) Lucide.ChevronRight else Lucide.ChevronDown, null, Modifier.size(12.dp), tint = palette.muted)
        Text(name, Modifier.padding(start = 4.dp), style = Theme.type.strong, singleLine = true)
        Text("$count", Modifier.padding(start = 8.dp), color = palette.muted, singleLine = true)
    }
}

@Composable
private fun FlagLegend(legend: List<Pair<Char, String>>) {
    val palette = Theme.palette
    val body = Theme.type.body
    var expanded by remember { mutableStateOf(false) }
    UnstyledDropdownMenu(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        panel = {
            MenuPanel {
                for ((letter, meaning) in legend) {
                    Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
                        Text(letter.toString(), Modifier.width(22.dp), style = body, color = palette.accent)
                        Text(meaning, style = body, color = palette.text)
                    }
                }
            }
        },
        anchor = {
            Box(Modifier.fillMaxSize().testTag("flag-legend").clickable { expanded = true }.hand(), contentAlignment = Alignment.Center) {
                UnstyledIcon(Lucide.Flag, stringResource(Res.string.colour_badge), Modifier.size(12.dp), tint = palette.muted)
            }
        },
    )
}

@Composable
private fun Flags(letters: String, width: Dp, modifier: Modifier = Modifier) {
    Box(modifier.width(width), contentAlignment = Alignment.Center) {
        if (letters.isNotEmpty()) {
            val eva = evangelionActive()
            val badge = if (eva) Modifier.background(Theme.palette.badge) else Modifier.background(Theme.palette.badge, RoundedCornerShape(3.dp))
            Text(
                letters,
                badge.padding(horizontal = 3.dp),
                style = Theme.type.small,
                color = if (eva) Theme.palette.accent else Theme.palette.muted,
                singleLine = true,
            )
        }
    }
}

internal fun columnRange(ends: IntArray, left: Int, viewport: Int): IntRange {
    if (viewport <= 0 || ends.isEmpty() || ends.last() <= viewport) return ends.indices
    // one extra column on each side for horizontal scrolling
    val first = ends.indexOfFirst { it > left }
    val last = ends.indexOfFirst { it >= left + viewport }
    if (first < 0) return ends.lastIndex..ends.lastIndex
    val end = if (last < 0) ends.lastIndex else minOf(ends.lastIndex, last + 1)
    return maxOf(0, first - 1)..end
}

internal fun marked(text: String, highlight: String, mark: SpanStyle): AnnotatedString {
    if (highlight.isEmpty()) return AnnotatedString(text)
    var at = text.indexOf(highlight, ignoreCase = true)
    if (at < 0) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        while (at >= 0) {
            addStyle(mark, at, at + highlight.length)
            at = text.indexOf(highlight, at + highlight.length, ignoreCase = true)
        }
    }
}

private data class DuplicateKey(val key: Any, val occurrence: Int)

@Suppress("UNCHECKED_CAST")
private fun <K : Any> sourceKey(value: Any): K = (if (value is DuplicateKey) value.key else value) as K

private fun <K : Any> uniqueKeys(keys: List<K>): List<Any> {
    val seen = HashSet<K>(keys.size)
    var result: MutableList<Any>? = null
    val counts = HashMap<K, Int>()
    keys.forEachIndexed { index, value ->
        if (!seen.add(value)) {
            val count = (counts[value] ?: 1) + 1
            counts[value] = count
            val copy = result ?: keys.toMutableList<Any>().also { result = it }
            copy[index] = DuplicateKey(value, count)
        }
    }
    return result ?: keys
}
