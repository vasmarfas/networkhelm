package com.vasmarfas.networkhelm.ui.chart

import androidx.compose.runtime.mutableStateMapOf
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.Filter
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.session.rounds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Clock

// a menu, or a monitor, that the lines of one router read together
internal data class Source(val path: String, val monitor: String?, val argument: String?)

internal val Probe.source: Source get() = Source(path, monitor, argument)

internal class Round(val rows: Map<String, Map<String, String>>, val arrived: Long)

private data class Asked(val rows: List<String>, val properties: List<String>, val period: Long)

private const val RETRY = 5_000L

// what one router is asked for the lines of every panel: all the values of a menu, or of a monitor, in one read a round.
// A counter is streamed where the router streams it and the round is a second, else it is read again every round
internal class ChartSources(private val session: () -> DeviceSession, scope: CoroutineScope) {
    private val needs = MutableStateFlow<Map<ChartLine, Long>>(emptyMap())
    val rounds = MutableStateFlow<Map<Source, Round>>(emptyMap())
    val problems = mutableStateMapOf<Source, String>()

    init {
        scope.launch {
            val running = HashMap<Source, Job>()
            needs.map { lines -> lines.keys.map { it.probe.source }.toSet() }.distinctUntilChanged().collect { sources ->
                for (source in sources - running.keys) running[source] = launch { feed(source) }
                for (gone in running.keys - sources) running.remove(gone)?.cancel()
                rounds.update { it.filterKeys { source -> source in sources } }
            }
        }
    }

    fun join(line: ChartLine, period: Long) = needs.update { it + (line to period) }

    fun leave(line: ChartLine) = needs.update { it - line }

    private suspend fun feed(source: Source) {
        needs.map { lines ->
            val mine = lines.filterKeys { it.probe.source == source }
            Asked(mine.keys.map { it.probe.row }.distinct().sorted(), mine.keys.map { it.probe.property }.distinct().sorted(), mine.values.minOrNull() ?: 1000L)
        }.distinctUntilChanged().collectLatest { asked ->
            if (asked.rows.isEmpty()) return@collectLatest
            // the lines of a template come one by one
            delay(100)
            while (true) {
                try {
                    read(source, asked).collect { round ->
                        rounds.update { it + (source to Round(round, Clock.System.now().toEpochMilliseconds())) }
                        if (source in problems) problems.remove(source)
                    }
                    delay(asked.period)
                } catch (e: DeviceException) {
                    problems[source] = e.message.orEmpty()
                    delay(RETRY)
                }
            }
        }
    }

    private fun read(source: Source, asked: Asked): Flow<Map<String, Map<String, String>>> {
        val device = session()
        val monitor = source.monitor
        if (monitor != null) {
            val command = MenuPath.parse(monitor)
            val argument = source.argument
            val arguments = if (argument == null) emptyMap() else mapOf(argument to asked.rows.joinToString(","))
            // the report of a monitor of one row may name it in no field
            return device.run(command.parent ?: MenuPath.Root, command.segments.last(), arguments)
                .rounds { if (argument == null || asked.rows.size == 1) asked.rows.first() else it["name"] }
        }
        val path = MenuPath.parse(source.path)
        return flow {
            var streamed = false
            if (asked.period == 1000L) {
                val filter = asked.rows.filter { it.isNotEmpty() }.map { Filter.Equals(".id", it) }.let { if (it.size > 1) Filter.Or(it) else it.firstOrNull() }
                device.counters(path, asked.properties, filter).collect {
                    streamed = true
                    emit(it)
                }
            }
            if (streamed) return@flow
            while (true) {
                emit(asked.rows.mapNotNull { id -> device.get(path, id.ifEmpty { null }, asked.properties)?.let { id to it.values } }.toMap())
                delay(asked.period)
            }
        }
    }
}
