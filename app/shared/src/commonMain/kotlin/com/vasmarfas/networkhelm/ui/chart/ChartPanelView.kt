package com.vasmarfas.networkhelm.ui.chart

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Bookmark
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Flag
import com.composables.icons.lucide.ImageDown
import com.composables.icons.lucide.LayoutGrid
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Rows3
import com.composables.icons.lucide.SquareArrowOutUpRight
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.Undo2
import com.composables.icons.lucide.X
import com.composables.icons.lucide.ZoomIn
import com.composables.icons.lucide.ZoomOut
import com.composeunstyled.Text
import com.composeunstyled.UnstyledDropdownMenu
import com.vasmarfas.networkhelm.ui.files.LocalFileExchange
import com.vasmarfas.networkhelm.ui.kit.Button
import com.vasmarfas.networkhelm.ui.kit.DropdownItem
import com.vasmarfas.networkhelm.ui.kit.Hint
import com.vasmarfas.networkhelm.ui.kit.IconButton
import com.vasmarfas.networkhelm.ui.kit.LocalCompact
import com.vasmarfas.networkhelm.ui.kit.MenuPanel
import com.vasmarfas.networkhelm.ui.kit.MenuSeparator
import com.vasmarfas.networkhelm.ui.kit.ScrollArea
import com.vasmarfas.networkhelm.ui.kit.Segments
import com.vasmarfas.networkhelm.ui.kit.Select
import com.vasmarfas.networkhelm.ui.kit.TextField
import com.vasmarfas.networkhelm.ui.kit.ToolbarButton
import com.vasmarfas.networkhelm.ui.kit.fadedEdges
import com.vasmarfas.networkhelm.ui.kit.hand
import com.vasmarfas.networkhelm.ui.main.ActionsMenu
import com.vasmarfas.networkhelm.ui.main.Confirm
import com.vasmarfas.networkhelm.ui.main.deviceMessage
import com.vasmarfas.networkhelm.ui.theme.Theme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlin.math.abs
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.chart_back
import networkhelm.app.shared.generated.resources.chart_csv
import networkhelm.app.shared.generated.resources.chart_empty
import networkhelm.app.shared.generated.resources.chart_export
import networkhelm.app.shared.generated.resources.chart_grid
import networkhelm.app.shared.generated.resources.chart_json
import networkhelm.app.shared.generated.resources.chart_line_closed
import networkhelm.app.shared.generated.resources.chart_line_missing
import networkhelm.app.shared.generated.resources.chart_line_move
import networkhelm.app.shared.generated.resources.chart_line_new
import networkhelm.app.shared.generated.resources.chart_line_rate
import networkhelm.app.shared.generated.resources.chart_line_remove
import networkhelm.app.shared.generated.resources.chart_line_total
import networkhelm.app.shared.generated.resources.chart_mark
import networkhelm.app.shared.generated.resources.chart_mark_question
import networkhelm.app.shared.generated.resources.chart_own_window
import networkhelm.app.shared.generated.resources.chart_pause
import networkhelm.app.shared.generated.resources.chart_period
import networkhelm.app.shared.generated.resources.chart_period_seconds
import networkhelm.app.shared.generated.resources.chart_png
import networkhelm.app.shared.generated.resources.chart_png_failed
import networkhelm.app.shared.generated.resources.chart_remove
import networkhelm.app.shared.generated.resources.chart_resume
import networkhelm.app.shared.generated.resources.chart_span_all
import networkhelm.app.shared.generated.resources.chart_span_hour
import networkhelm.app.shared.generated.resources.chart_span_minutes
import networkhelm.app.shared.generated.resources.chart_stack
import networkhelm.app.shared.generated.resources.chart_template_name
import networkhelm.app.shared.generated.resources.chart_template_open
import networkhelm.app.shared.generated.resources.chart_template_remove
import networkhelm.app.shared.generated.resources.chart_template_save
import networkhelm.app.shared.generated.resources.chart_templates
import networkhelm.app.shared.generated.resources.chart_zoom_in
import networkhelm.app.shared.generated.resources.chart_zoom_out
import networkhelm.app.shared.generated.resources.log_save_failed

private val SPANS = listOf(60_000L, 600_000L, 3_600_000L, null)

private val PERIODS = listOf(1_000L, 2_000L, 5_000L, 10_000L, 30_000L, 60_000L)

private val UNSAFE = Regex("[\\\\/:*?\"<>|]+")

// a line dragged by its name onto another chart of the panel
private class Dragging {
    val bounds = HashMap<ChartBox, Rect>()
    var line by mutableStateOf<ChartLine?>(null)
    var from by mutableStateOf<ChartBox?>(null)
    var over by mutableStateOf<ChartBox?>(null)

    fun move(at: Offset) {
        over = bounds.entries.firstOrNull { it.value.contains(at) }?.key
    }

    fun end(panel: ChartPanel) {
        val moved = line
        val source = from
        val target = over
        if (moved != null && source != null && target != null && target !== source && target in panel.charts) panel.move(moved, source, target)
        line = null
        from = null
        over = null
    }
}

@Composable
internal fun ChartPanelView(charts: ChartWindows, panel: ChartPanel) {
    val palette = Theme.palette
    val compact = LocalCompact.current
    val scope = rememberCoroutineScope()
    val exchange = LocalFileExchange.current
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val zone = remember { TimeZone.currentSystemDefault() }
    var problem by remember { mutableStateOf<String?>(null) }
    var marking by remember { mutableStateOf<TextFieldState?>(null) }
    var naming by remember { mutableStateOf<TextFieldState?>(null) }
    LaunchedEffect(charts) { charts.loadTemplates() }
    val unmade = stringResource(Res.string.chart_png_failed)
    val titleStyle = Theme.type.strong.copy(color = palette.text)
    val small = Theme.type.small.copy(color = palette.muted)

    fun trying(block: suspend () -> Unit) {
        scope.launch {
            problem = try {
                block()
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                getString(Res.string.log_save_failed, e.message ?: e.toString())
            }
        }
    }

    fun save(extension: String, bytes: ByteArray?) {
        if (bytes == null) {
            problem = unmade
            return
        }
        val name = panel.title.replace(UNSAFE, " ").trim().ifEmpty { "chart" } + "." + extension
        trying { exchange.save(name, bytes) }
    }

    fun png(boxes: List<ChartBox>) = save("png", pngOf(picture(panel, boxes, (1000 * density.density).roundToInt(), density, measurer, titleStyle, small, palette, zone)))

    Box(Modifier.fillMaxSize().background(palette.surface)) {
        Column(Modifier.fillMaxSize()) {
            val bar = rememberScrollState()
            DisableSelection {
                Row(
                    Modifier.fillMaxWidth().background(palette.raised).fadedEdges(bar, palette.raised, palette.muted).horizontalScroll(bar).padding(horizontal = 6.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val paused = panel.paused != null
                    ToolbarButton(
                        stringResource(if (paused) Res.string.chart_resume else Res.string.chart_pause),
                        if (paused) Lucide.Play else Lucide.Pause,
                        { panel.paused = if (paused) null else panel.clock },
                        Modifier.testTag("chart-pause"),
                        active = paused,
                        iconOnly = compact,
                    )
                    Segments(panel.span, SPANS, { span ->
                        when (span) {
                            null -> stringResource(Res.string.chart_span_all)
                            3_600_000L -> stringResource(Res.string.chart_span_hour)
                            else -> stringResource(Res.string.chart_span_minutes, (span / 60_000).toInt())
                        }
                    }, { panel.span = it }, Modifier.testTag("chart-span"))
                    IconButton(Lucide.ZoomIn, stringResource(Res.string.chart_zoom_in), { panel.zoom(0.5) })
                    IconButton(Lucide.ZoomOut, stringResource(Res.string.chart_zoom_out), { panel.zoom(2.0) })
                    Hint(stringResource(Res.string.chart_period)) {
                        Select(panel.period, PERIODS, { stringResource(Res.string.chart_period_seconds, (it / 1000).toInt()) }, { panel.changePeriod(it) }, Modifier.width(76.dp).testTag("chart-period"))
                    }
                    ToolbarButton(stringResource(Res.string.chart_mark), Lucide.Flag, { marking = TextFieldState() }, Modifier.testTag("chart-mark"), iconOnly = compact)
                    IconButton(
                        if (panel.stacked) Lucide.LayoutGrid else Lucide.Rows3,
                        stringResource(if (panel.stacked) Res.string.chart_grid else Res.string.chart_stack),
                        { panel.stacked = !panel.stacked },
                    )
                    val exports = listOf<Pair<String, () -> Unit>>(
                        stringResource(Res.string.chart_png) to { png(panel.charts.toList()) },
                        stringResource(Res.string.chart_csv) to { save("csv", csv(panel.columns(), panel.marks.toList(), zone).encodeToByteArray()) },
                        stringResource(Res.string.chart_json) to { save("json", json(panel.columns(), panel.marks.toList(), zone).encodeToByteArray()) },
                    )
                    ActionsMenu(stringResource(Res.string.chart_export), Lucide.Download, exports, { panel.charts.isNotEmpty() }, { it.first }, Modifier.testTag("chart-export"), iconOnly = compact) { it.second() }
                    val templates = buildList<Pair<String, () -> Unit>> {
                        if (panel.charts.isNotEmpty()) add(stringResource(Res.string.chart_template_save) to { naming = TextFieldState(panel.title) })
                        for (template in charts.templates) add(stringResource(Res.string.chart_template_open, template.name) to { charts.fill(panel, template) })
                    }
                    if (templates.isNotEmpty()) {
                        ActionsMenu(stringResource(Res.string.chart_templates), Lucide.Bookmark, templates, { true }, { it.first }, Modifier.testTag("chart-templates"), iconOnly = compact) { it.second() }
                    }
                    if (panel.home?.let { it in openPanels } == true) ToolbarButton(stringResource(Res.string.chart_back), Lucide.Undo2, { charts.putBack(panel) }, iconOnly = compact)
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (panel.charts.isEmpty()) {
                    EmptyPanel(charts, panel) { name -> trying { charts.removeTemplate(name) } }
                } else {
                    ChartGrid(charts, panel) { png(listOf(it)) }
                }
            }
            problem?.let {
                Text(it, Modifier.fillMaxWidth().background(palette.raised).padding(horizontal = 8.dp, vertical = 2.dp).testTag("chart-problem"), style = Theme.type.small, color = palette.danger)
            }
        }
        marking?.let { text ->
            val fallback = stringResource(Res.string.chart_mark)
            Confirm(stringResource(Res.string.chart_mark_question), stringResource(Res.string.chart_mark), onCancel = { marking = null }, typing = true, content = {
                TextField(text, Modifier.width(280.dp).testTag("chart-mark-text"))
            }) {
                panel.mark(text.text.toString().trim().ifEmpty { fallback })
                marking = null
            }
        }
        naming?.let { text ->
            Confirm(stringResource(Res.string.chart_template_name), stringResource(Res.string.chart_template_save), onCancel = { naming = null }, typing = true, content = {
                TextField(text, Modifier.width(280.dp).testTag("chart-template-name"))
            }) {
                val name = text.text.toString().trim()
                naming = null
                if (name.isNotEmpty()) trying { charts.saveTemplate(name, panel) }
            }
        }
    }
}

@Composable
private fun EmptyPanel(charts: ChartWindows, panel: ChartPanel, onRemove: (String) -> Unit) {
    val palette = Theme.palette
    ScrollArea(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(Res.string.chart_empty), Modifier.testTag("chart-empty"), color = palette.muted)
        if (charts.templates.isEmpty()) return@ScrollArea
        Text(stringResource(Res.string.chart_templates), Modifier.padding(top = 8.dp), style = Theme.type.strong)
        for (template in charts.templates) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(template.name, { charts.fill(panel, template) }, Modifier.testTag("chart-template"))
                IconButton(Lucide.Trash2, stringResource(Res.string.chart_template_remove), { onRemove(template.name) })
            }
        }
    }
}

@Composable
private fun ChartGrid(charts: ChartWindows, panel: ChartPanel, onPicture: (ChartBox) -> Unit) {
    val dragging = remember(panel) { Dragging() }
    SideEffect { dragging.bounds.keys.retainAll(panel.charts.toSet()) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val gap = 6.dp
        val columns = if (panel.stacked || maxWidth < 640.dp || panel.charts.size < 2) 1 else 2
        val rows = (panel.charts.size + columns - 1) / columns
        // the charts share the height of the window down to a size that still reads, and scroll below it
        val height = maxOf(220.dp, (maxHeight - gap * (rows + 1)) / rows)
        ScrollArea(Modifier.fillMaxSize(), contentPadding = PaddingValues(gap), verticalArrangement = Arrangement.spacedBy(gap)) {
            for (line in panel.charts.toList().chunked(columns)) {
                Row(Modifier.fillMaxWidth().height(height), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    for (box in line) {
                        key(box) {
                            val target = dragging.over === box && dragging.from !== box
                            ChartCard(charts, panel, box, dragging, target, Modifier.weight(1f).fillMaxHeight()) { onPicture(box) }
                        }
                    }
                    if (line.size < columns) Spacer(Modifier.weight((columns - line.size).toFloat()))
                }
            }
        }
    }
}

@Composable
private fun ChartCard(charts: ChartWindows, panel: ChartPanel, box: ChartBox, dragging: Dragging, target: Boolean, modifier: Modifier, onPicture: () -> Unit) {
    val palette = Theme.palette
    val shape = RoundedCornerShape(Theme.metrics.radius)
    Column(
        modifier.clip(shape).border(if (target) 2.dp else 1.dp, if (target) palette.accent else palette.line, shape)
            .onGloballyPositioned { dragging.bounds[box] = it.boundsInWindow() }.testTag("chart-card"),
    ) {
        DisableSelection {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(box.title, Modifier.weight(1f), style = Theme.type.strong, singleLine = true, overflow = TextOverflow.Ellipsis)
                if (panel.charts.size > 1) IconButton(Lucide.SquareArrowOutUpRight, stringResource(Res.string.chart_own_window), { charts.takeOut(panel, box) })
                IconButton(Lucide.ImageDown, stringResource(Res.string.chart_png), onPicture)
                IconButton(Lucide.X, stringResource(Res.string.chart_remove), { panel.remove(box) })
            }
        }
        Plot(panel, box, Modifier.weight(1f).fillMaxWidth())
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (line in box.lines.toList()) key(line) { LineChip(panel, box, line, dragging) }
        }
    }
}

@Composable
private fun Plot(panel: ChartPanel, box: ChartBox, modifier: Modifier) {
    val palette = Theme.palette
    val measurer = rememberTextMeasurer()
    val style = Theme.type.small.copy(color = palette.muted)
    val zone = remember { TimeZone.currentSystemDefault() }
    val layout = remember { PlotLayout() }
    Canvas(
        modifier.pointerInput(panel) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull() ?: continue
                    val mouse = change.type == PointerType.Mouse
                    when (event.type) {
                        PointerEventType.Move, PointerEventType.Enter -> if (mouse && !change.pressed) panel.cursor = layout.timeAt(change.position.x)
                        PointerEventType.Exit -> if (mouse) panel.cursor = null
                        // the wheel scrolls the charts, with Ctrl it zooms the time
                        PointerEventType.Scroll -> if (event.keyboardModifiers.isCtrlPressed || event.keyboardModifiers.isMetaPressed) {
                            panel.zoom(if (change.scrollDelta.y > 0) 1.25 else 0.8)
                            change.consume()
                        }
                    }
                }
            }
        }.pointerInput(panel) {
            // a finger points at a time, a mouse drags the time aside and holds the view still
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val mouse = down.type == PointerType.Mouse
                if (!mouse) panel.cursor = layout.timeAt(down.position.x)
                val frame = panel.frame()
                val perPixel = layout.millisPerPixel
                var panning = false
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    val shift = change.position.x - down.position.x
                    if (!mouse) {
                        panel.cursor = layout.timeAt(change.position.x)
                    } else if (panning || abs(shift) > viewConfiguration.touchSlop) {
                        if (!panning && panel.span == null) panel.span = frame.end - frame.start
                        panning = true
                        panel.paused = minOf(panel.clock, frame.end - (shift * perPixel).toLong())
                        panel.cursor = null
                        change.consume()
                    }
                }
            }
        }.testTag("chart-plot"),
    ) {
        val inset = 6.dp.toPx()
        plot(box.lines.toList(), panel.frame(), Rect(inset, inset, size.width - inset, size.height), measurer, style, palette, zone, layout)
    }
}

@Composable
private fun LineChip(panel: ChartPanel, box: ChartBox, line: ChartLine, dragging: Dragging) {
    val palette = Theme.palette
    var open by remember { mutableStateOf(false) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val value = line.at(panel.cursor ?: panel.paused, panel.period)?.let { shown(it, line.unit) }
    val trouble = when {
        line.owner.closed -> stringResource(Res.string.chart_line_closed)
        line.missing -> stringResource(Res.string.chart_line_missing, line.probe.name.orEmpty())
        else -> line.problem?.let { deviceMessage(it) }
    }
    UnstyledDropdownMenu(
        expanded = open,
        onExpandedChange = { open = it },
        panel = {
            MenuPanel {
                fun pick(action: () -> Unit) {
                    open = false
                    action()
                }
                if (counter(line.probe.property) || line.probe.bits) {
                    DropdownItem({ pick { line.rate = true } }, selected = line.rate) { Text(stringResource(Res.string.chart_line_rate)) }
                    DropdownItem({ pick { line.rate = false } }, selected = !line.rate) { Text(stringResource(Res.string.chart_line_total)) }
                    MenuSeparator()
                }
                if (box.lines.size > 1) DropdownItem({ pick { panel.move(line, box, null) } }) { Text(stringResource(Res.string.chart_line_new)) }
                for (other in panel.charts.toList()) {
                    if (other !== box) DropdownItem({ pick { panel.move(line, box, other) } }) { Text(stringResource(Res.string.chart_line_move, other.title)) }
                }
                DropdownItem({ pick { panel.remove(line, box) } }, Modifier.testTag("chart-line-remove")) { Text(stringResource(Res.string.chart_line_remove)) }
            }
        },
        anchor = {
            Hint(trouble.orEmpty(), enabled = trouble != null) {
                Row(
                    Modifier.onGloballyPositioned { origin = it.positionInWindow() }.pointerInput(line, box) {
                        // a press opens the menu. A mouse that moves past the slop of a finger drags the line onto another chart
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            val mouse = down.type == PointerType.Mouse
                            var moved = false
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                val far = (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                                if (!change.pressed) {
                                    if (moved) dragging.end(panel) else open = true
                                    break
                                }
                                if (change.isConsumed || far && !mouse) break
                                if (far && !moved) {
                                    moved = true
                                    dragging.line = line
                                    dragging.from = box
                                }
                                if (moved) {
                                    dragging.move(origin + change.position)
                                    change.consume()
                                }
                            }
                            if (moved && dragging.line === line) dragging.end(panel)
                        }
                    }.hand().padding(vertical = 2.dp).testTag("chart-line"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(Modifier.size(8.dp).background(line.color))
                    DisableSelection {
                        Text(
                            listOfNotNull(panel.titleOf(line), value).joinToString(": "),
                            style = Theme.type.small,
                            color = if (trouble != null) palette.danger else palette.text,
                            singleLine = true,
                        )
                    }
                }
            }
        },
    )
}
