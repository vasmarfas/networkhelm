package com.vasmarfas.networkhelm.ui.chart

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.vasmarfas.networkhelm.app.Storage
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.session.peek
import com.vasmarfas.networkhelm.ui.workspace.WorkspaceState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlin.time.Clock

private val COLORS = listOf(0xFF3B82F6, 0xFF22C55E, 0xFFF59E0B, 0xFFEF4444, 0xFFA855F7, 0xFF14B8A6, 0xFFEC4899, 0xFF84CC16).map { Color(it) }

internal fun lineColor(index: Int) = COLORS[index % COLORS.size]

// the panels open on every router, so that a value of one router goes onto a panel of another
internal val openPanels = mutableStateListOf<ChartPanel>()

@Stable
class ChartLine internal constructor(probe: Probe, internal val owner: ChartWindows, color: Color, rate: Boolean) {
    var probe by mutableStateOf(probe)
        internal set
    var color by mutableStateOf(color)
    var rate by mutableStateOf(rate)

    // the router has no row of this name, the one of a template
    var missing by mutableStateOf(false)
        internal set

    // what the router said when the row was looked for
    var note by mutableStateOf<String?>(null)
        internal set
    internal var panel: ChartPanel? = null
    val samples = Samples(counter(probe.property), if (probe.bits) 8.0 else 1.0)
    private val lock = Mutex()
    private var taken = 0L

    val unit: String get() = if (rate) rateUnit(probe.unit, probe.bits) else probe.shownUnit

    val problem: String? get() = note ?: owner.sources.problems[probe.source]

    fun values(data: Samples.Data): DoubleArray = if (rate) data.rates else data.values

    // the sample at the time or the newest one, null where the line has nothing within three rounds of it
    fun at(time: Long?, period: Long): Double? {
        val data = samples.data
        val index = if (time == null) data.size - 1 else data.from(time + 1) - 1
        if (index < 0 || time != null && time - data.times[index] > period * 3) return null
        return values(data)[index].takeIf { !it.isNaN() }
    }

    // two panels may hold the line for a moment while it moves between them
    internal suspend fun sample(at: Long) = lock.withLock {
        val round = owner.sources.rounds.value[probe.source] ?: return@withLock
        if (round.arrived == taken) return@withLock
        taken = round.arrived
        val value = round.rows[probe.row]?.get(probe.property)?.let { probe.reading(it) } ?: return@withLock
        samples.add(at, value, round.arrived)
    }
}

@Stable
class ChartBox {
    val lines = mutableStateListOf<ChartLine>()

    val title: String get() = lines.joinToString(", ") { it.probe.label }
}

@Stable
class ChartPanel internal constructor(val id: Long, title: String, internal val owner: ChartWindows) {
    var title by mutableStateOf(title)
        internal set
    val charts = mutableStateListOf<ChartBox>()
    var period by mutableStateOf(1000L)
        private set

    // the length of the view in milliseconds, null for all that was recorded
    var span by mutableStateOf<Long?>(60_000L)

    // the end of the view while it stands still. The recording goes on
    var paused by mutableStateOf<Long?>(null)
    var cursor by mutableStateOf<Long?>(null)
    var stacked by mutableStateOf(false)
    val marks = mutableStateListOf<Mark>()
    var clock by mutableStateOf(Clock.System.now().toEpochMilliseconds())
        private set

    // the panel a chart taken out to a window of its own goes back to
    var home: ChartPanel? = null
        internal set
    private var ticker: Job? = null

    val lines: List<ChartLine> get() = charts.flatMap { it.lines }

    val mixed: Boolean get() = lines.map { it.owner }.distinct().size > 1

    fun titleOf(line: ChartLine): String = if (mixed) "${line.owner.router} ${line.probe.label}" else line.probe.label

    fun add(lines: List<ChartLine>, to: ChartBox? = null) {
        val box = to ?: ChartBox().also { charts += it }
        for (line in lines) {
            line.color = lineColor(box.lines.size)
            box.lines += line
            line.panel = this
            line.owner.attach(line, period)
        }
    }

    fun changePeriod(value: Long) {
        period = value
        for (line in lines) if (!line.probe.unresolved) line.owner.sources.join(line, value)
    }

    fun remove(line: ChartLine, box: ChartBox) {
        box.lines.remove(line)
        detach(line)
        if (box.lines.isEmpty()) charts.remove(box)
    }

    fun remove(box: ChartBox) {
        charts.remove(box)
        box.lines.forEach(::detach)
    }

    // a line goes to another chart of the panel, or to a new one
    fun move(line: ChartLine, from: ChartBox, to: ChartBox?) {
        if (from === to) return
        from.lines.remove(line)
        val target = to ?: ChartBox().also { charts.add(charts.indexOf(from) + 1, it) }
        line.color = lineColor(target.lines.size)
        target.lines += line
        if (from.lines.isEmpty()) charts.remove(from)
    }

    fun mark(text: String) {
        marks += Mark(clock, text)
    }

    fun zoom(factor: Double) {
        val now = span ?: frame().let { it.end - it.start }
        span = (now * factor).toLong().coerceIn(10_000L, 30 * 86_400_000L)
    }

    internal fun frame(): Frame {
        val end = paused ?: clock
        val first = lines.mapNotNull { line -> line.samples.data.takeIf { it.size > 0 }?.times?.first() }.minOrNull()
        return Frame(span?.let { end - it } ?: minOf(first ?: end, end - 60_000), end, period, cursor, marks.toList())
    }

    internal fun columns(): List<Column> = lines.map { line ->
        val data = line.samples.data
        Column(listOfNotNull(titleOf(line), line.unit.takeIf { it.isNotEmpty() }?.let { "($it)" }).joinToString(" "), data.times, line.values(data), data.size)
    }

    internal fun start() {
        ticker = owner.scope.launch {
            while (true) {
                val step = period
                val now = Clock.System.now().toEpochMilliseconds()
                delay(step - now % step)
                val at = (now / step + 1) * step
                for (line in lines) line.sample(at)
                clock = at
            }
        }
    }

    internal fun stop() {
        ticker?.cancel()
        lines.forEach(::detach)
        openPanels.remove(this)
    }

    private fun detach(line: ChartLine) {
        line.panel = null
        line.owner.sources.leave(line)
    }
}

internal class Frame(val start: Long, val end: Long, val period: Long, val cursor: Long?, val marks: List<Mark>)

@Serializable
class SavedLine(val probe: Probe, val rate: Boolean)

@Serializable
class ChartTemplate(val name: String, val charts: List<List<SavedLine>>, val period: Long = 1000L, val stacked: Boolean = false)

private const val TEMPLATES = "chart-templates.json"

private const val RETRY = 5_000L

private val json = Json { ignoreUnknownKeys = true }

private val serializer = ListSerializer(ChartTemplate.serializer())

// the chart panels of the windows of one router, and what this router is asked for its lines on panels of any router
@Stable
class ChartWindows(private val workspace: WorkspaceState, private val storage: Storage, private val session: () -> DeviceSession) {
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    internal val sources = ChartSources(session, scope)
    val panels = mutableStateMapOf<Long, ChartPanel>()
    var closed by mutableStateOf(false)
        private set
    var templates by mutableStateOf(emptyList<ChartTemplate>())
        private set
    private val saving = Mutex()

    val router: String get() = session().device.identity

    fun lines(probes: List<Probe>): List<ChartLine> = probes.mapIndexed { index, probe -> ChartLine(probe, this, lineColor(index), counter(probe.property) || probe.bits) }

    fun openPanel(title: String, charts: List<List<ChartLine>> = emptyList(), from: ChartPanel? = null): ChartPanel {
        val shift = (workspace.windows.size % 8) * 24
        val size = if (charts.size == 1 || from != null) DpSize(640.dp, 380.dp) else DpSize(920.dp, 620.dp)
        val window = workspace.open(title, DpOffset((60 + shift).dp, (40 + shift).dp), size)
        val panel = ChartPanel(window.id, title, this)
        if (from != null) {
            panel.changePeriod(from.period)
            panel.span = from.span
            panel.paused = from.paused
            panel.marks += from.marks
            panel.home = from
        }
        panels[window.id] = panel
        openPanels += panel
        for (lines in charts) panel.add(lines)
        panel.start()
        return panel
    }

    // a chart goes to a window of its own with its samples, and comes back to its panel
    fun takeOut(panel: ChartPanel, box: ChartBox) {
        val own = openPanel(box.title, from = panel)
        panel.charts.remove(box)
        own.charts += box
        for (line in box.lines) line.panel = own
    }

    fun putBack(panel: ChartPanel) {
        val home = panel.home?.takeIf { it in openPanels } ?: return
        for (box in panel.charts.toList()) {
            panel.charts.remove(box)
            home.charts += box
            for (line in box.lines) {
                line.panel = home
                if (!line.probe.unresolved) line.owner.sources.join(line, home.period)
            }
        }
        workspace.windows.firstOrNull { it.id == panel.id }?.let(workspace::close)
    }

    internal fun attach(line: ChartLine, period: Long) {
        if (!line.probe.unresolved) return sources.join(line, period)
        scope.launch {
            while (line.panel != null) {
                try {
                    val rows = session().watch(MenuPath.parse(line.probe.path)).filterIsInstance<ListEvent.Snapshot>().first().items
                    val found = line.probe.on(rows)
                    line.note = null
                    if (found == null) {
                        line.missing = true
                    } else {
                        line.probe = found
                        line.panel?.let { sources.join(line, it.period) }
                    }
                    return@launch
                } catch (e: DeviceException) {
                    line.note = e.message
                    delay(RETRY)
                }
            }
        }
    }

    fun close(id: Long) {
        panels.remove(id)?.stop()
    }

    // the session of the router ends: its panels close, and its lines on the panels of other routers stand still
    fun closeAll() {
        closed = true
        for (panel in panels.values.toList()) panel.stop()
        panels.clear()
        scope.cancel()
    }

    suspend fun loadTemplates() {
        templates = readTemplates()
    }

    private suspend fun readTemplates(): List<ChartTemplate> = storage.peek(TEMPLATES)?.let { text ->
        try {
            json.decodeFromString(serializer, text)
        } catch (e: IllegalArgumentException) {
            // a file of an older build: the templates start again
            null
        }
    }.orEmpty()

    suspend fun saveTemplate(name: String, panel: ChartPanel) {
        val template = ChartTemplate(name, panel.charts.map { box -> box.lines.map { SavedLine(it.probe.portable(), it.rate) } }, panel.period, panel.stacked)
        change { all -> (all.filter { it.name != name } + template).sortedBy { it.name.lowercase() } }
    }

    suspend fun removeTemplate(name: String) = change { all -> all.filter { it.name != name } }

    // the file is read again first, as the panels of another router may have changed it
    private suspend fun change(edit: (List<ChartTemplate>) -> List<ChartTemplate>) = saving.withLock {
        val changed = edit(readTemplates())
        storage.write(TEMPLATES, json.encodeToString(serializer, changed))
        templates = changed
    }

    fun fill(panel: ChartPanel, template: ChartTemplate) {
        panel.changePeriod(template.period)
        panel.stacked = template.stacked
        if (panel.charts.isEmpty()) {
            panel.title = template.name
            workspace.windows.firstOrNull { it.id == panel.id }?.title = template.name
        }
        for (chart in template.charts) panel.add(chart.map { ChartLine(it.probe, this, Color.Unspecified, it.rate) })
    }
}
