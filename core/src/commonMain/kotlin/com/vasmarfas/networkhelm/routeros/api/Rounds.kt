package com.vasmarfas.networkhelm.routeros.api

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.session.QUERY_END
import com.vasmarfas.networkhelm.session.QUERY_PASS
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlin.math.roundToLong
import kotlin.math.sqrt
import kotlin.time.TimeSource

private val SNAPSHOTS = setOf("monitor", "monitor-traffic")
// the seconds a round takes: profile prints nothing in its first two seconds and torch in its first
private val TIMED = mapOf("profile" to 3L, "torch" to 2L, "quick" to 3L, "ping-speed" to 3L, "bandwidth-test" to 5L)
private val SCANS = setOf("ip-scan", "mac-scan", "scan", "discover")
private const val FIRST_SCAN = 3L

// REST gives a command up after a minute
private const val LONGEST_SCAN = 48L
private val CLOCK = Regex("(\\d+):(\\d\\d):(\\d\\d)(?:\\.(\\d{1,6}))?")
private val SECONDS = Regex("(\\d+)\\.(\\d{1,6})s?")
private val SPAN = Regex("(\\d+)(ms|us|[dhms]?)")
private val UNITS = mapOf("us" to 1L, "ms" to 1_000L, "" to 1_000_000L, "s" to 1_000_000L, "m" to 60_000_000L, "h" to 3_600_000_000L, "d" to 86_400_000_000L)
private const val ROUND_MILLIS = 1_000L
private const val RETRIES = 5
private const val DURATION = "=duration="
private const val COUNT = "=count="
private const val INTERVAL = "=interval="

// the console and REST answer when a command ends, so one that goes on until it is stopped is asked a round at a time;
// a table a round comes under the next .section, as the API sends them, and a ping a round is counted here
internal fun rounds(words: List<String>, call: suspend (List<String>) -> List<Map<String, String>>): Flow<ApiReply>? {
    val verb = words.first().substringAfterLast('/')
    return when {
        verb in SNAPSHOTS && "=once=" !in words -> snapshots(words, call)
        verb in TIMED -> timed(words, TIMED.getValue(verb), call)
        verb in SCANS && words.none { it.startsWith(DURATION) } -> scans(words, call)
        words.first() == "/ping" || words.first() == "/tool/ping" -> ping(words, call)
        words.first() == "/tool/traceroute" -> trace(words, call)
        else -> null
    }
}

// a round takes at most a tenth of the router's time, as the reads of a list do
private fun snapshots(words: List<String>, call: suspend (List<String>) -> List<Map<String, String>>) = flow {
    var round = 0
    while (true) {
        val asked = TimeSource.Monotonic.markNow()
        val rows = call(words + "=once=")
        val spent = asked.elapsedNow().inWholeMilliseconds
        emitTable(rows, round++)
        delay(maxOf(ROUND_MILLIS, spent * 9))
    }
}

private fun timed(words: List<String>, seconds: Long, call: suspend (List<String>) -> List<Map<String, String>>): Flow<ApiReply>? {
    val given = words.firstOrNull { it.startsWith(DURATION) }
    val limit = given?.let { micros(it.removePrefix(DURATION)) ?: return null }?.takeIf { it > 0 }
    val step = seconds * 1_000_000
    val arguments = words.filterNot { it.startsWith(DURATION) }
    val asked = arguments + "$DURATION$seconds"
    return flow {
        var round = 0
        var left = limit
        while (left == null || left >= step) {
            emitTable(afterTheLastRun(asked, call), round++)
            left = left?.minus(step)
        }
        if (left > 0) {
            val last = if (left % 1_000_000 == 0L) (left / 1_000_000).toString() else routerTime(left)
            emitTable(afterTheLastRun(arguments + "$DURATION$last", call), round)
        }
    }
}

// a scan begins anew with each round and gives what it found when its time is over, so each round looks twice as far as the one before
private fun scans(words: List<String>, call: suspend (List<String>) -> List<Map<String, String>>) = flow {
    var seconds = FIRST_SCAN
    var round = 0
    var shown = false
    while (true) {
        val rows = afterTheLastRun(words + "$DURATION$seconds", call)
        if (shown && rows.isEmpty()) {
            emit(ApiReply("!re", mapOf(".id" to QUERY_END, QUERY_PASS to round.toString()), null))
        } else emitTable(rows, round)
        shown = rows.isNotEmpty()
        round++
        seconds = minOf(seconds * 2, LONGEST_SCAN)
    }
}

// a round sends one probe to each hop, and the figures of a hop are counted here over all rounds
private fun trace(words: List<String>, call: suspend (List<String>) -> List<Map<String, String>>): Flow<ApiReply> {
    val asked = words.filterNot { it.startsWith(COUNT) } + "${COUNT}1"
    return flow {
        val count = words.firstOrNull { it.startsWith(COUNT) }?.let { pingCount(it.removePrefix(COUNT)) }
        val hops = mutableListOf<Hop>()
        var round = 0
        while (count == null || round < count) {
            val started = TimeSource.Monotonic.markNow()
            lastTable(call(asked)).filter { it["sent"] != "0" }.forEachIndexed { place, row ->
                if (place == hops.size) hops += Hop()
                hops[place].add(row)
            }
            emitTable(hops.map { it.row() }, round++)
            if (count == null || round < count) delay((ROUND_MILLIS - started.elapsedNow().inWholeMilliseconds).coerceAtLeast(0))
        }
    }
}

// the times and the loss of a hop are kept in tenths, as the router writes them
private class Hop {
    private val addresses = linkedSetOf<String>()
    private var latest = emptyMap<String, String>()
    private var sent = 0L
    private var received = 0L
    private var sum = 0L
    private var squares = 0L
    private var best = Long.MAX_VALUE
    private var worst = 0L

    fun add(row: Map<String, String>) {
        latest = row
        addresses += row["address"].orEmpty().split(',').filter { it.isNotEmpty() }
        sent++
        val time = row["last"]?.toDoubleOrNull()?.let { (it * 10).roundToLong() } ?: return
        received++
        sum += time
        squares += time * time
        best = minOf(best, time)
        worst = maxOf(worst, time)
    }

    fun row(): Map<String, String> {
        val counted = mapOf("address" to addresses.joinToString(","), "sent" to "$sent", "loss" to tenths((sent - received) * 1000.0 / sent))
        if (received == 0L) return latest + counted
        val average = sum.toDouble() / received
        val deviation = sqrt((squares.toDouble() / received - average * average).coerceAtLeast(0.0))
        return latest + counted + mapOf("avg" to tenths(average), "best" to tenths(best.toDouble()), "worst" to tenths(worst.toDouble()), "std-dev" to tenths(deviation))
    }

    private fun tenths(value: Double) = value.roundToLong().let { if (it % 10 == 0L) "${it / 10}" else "${it / 10}.${it % 10}" }
}

// a console closed in the middle of a round leaves the run to end by itself, and the router takes no second one meanwhile
private suspend fun afterTheLastRun(words: List<String>, call: suspend (List<String>) -> List<Map<String, String>>): List<Map<String, String>> {
    repeat(RETRIES) {
        try {
            return call(words)
        } catch (e: ApiTrapException) {
            if ("already running" !in e.message.orEmpty()) throw e
        }
        delay(ROUND_MILLIS)
    }
    return call(words)
}

internal fun pingCount(value: String) = ValueType.Integer(scaled = true).number(value)?.takeIf { it > 0 }
    ?: throw DeviceException(ErrorCategory.ArgumentValue, "Enter a positive packet count or leave it blank for continuous ping.")

internal fun pingInterval(value: String) = micros(value)?.takeIf { it > 0 }?.let { (it / 1_000).coerceAtLeast(1) }
    ?: throw DeviceException(ErrorCategory.ArgumentValue, "Enter a positive interval, for example 200ms or 1s.")

private fun ping(words: List<String>, call: suspend (List<String>) -> List<Map<String, String>>): Flow<ApiReply> {
    val asked = words.filterNot { it.startsWith(COUNT) } + "${COUNT}1"
    return flow {
        val count = words.firstOrNull { it.startsWith(COUNT) }?.let { pingCount(it.removePrefix(COUNT)) }
        val pause = words.firstOrNull { it.startsWith(INTERVAL) }?.let { pingInterval(it.removePrefix(INTERVAL)) } ?: ROUND_MILLIS
        var sent = 0L
        var received = 0L
        var total = 0L
        var shortest = Long.MAX_VALUE
        var longest = 0L
        while (count == null || sent < count) {
            val started = TimeSource.Monotonic.markNow()
            val reply = call(asked).firstOrNull().orEmpty()
            val time = reply["time"]?.let(::micros)
            val row = LinkedHashMap(reply)
            row.remove(".id")
            row["seq"] = (sent++).toString()
            if (time != null) {
                received++
                total += time
                shortest = minOf(shortest, time)
                longest = maxOf(longest, time)
                row["time"] = routerTime(time)
            }
            row["sent"] = sent.toString()
            row["received"] = received.toString()
            row["packet-loss"] = ((sent - received) * 100 / sent).toString()
            if (received > 0) {
                row["min-rtt"] = routerTime(shortest)
                row["avg-rtt"] = routerTime(total / received)
                row["max-rtt"] = routerTime(longest)
            }
            emit(ApiReply("!re", row, null))
            if (count == null || sent < count) delay((pause - started.elapsedNow().inWholeMilliseconds).coerceAtLeast(0))
        }
    }
}

// REST gives every second of a run under its own .section; the last one is the table of the round
private fun lastTable(rows: List<Map<String, String>>): List<Map<String, String>> {
    val last = rows.mapNotNull { it[".section"]?.toIntOrNull() }.maxOrNull() ?: return rows
    return rows.filter { it[".section"]?.toIntOrNull() == last }
}

private suspend fun FlowCollector<ApiReply>.emitTable(rows: List<Map<String, String>>, round: Int) {
    for (row in lastTable(rows)) emit(ApiReply("!re", row + (".section" to round.toString()), null))
}

// 61us and 1ms234us as the API writes a time, 00:00:00.000061 as the console prints it
internal fun micros(time: String): Long? {
    fun add(total: Long, digits: String, unit: Long): Long? {
        val value = digits.toLongOrNull() ?: return null
        if (value > (Long.MAX_VALUE - total) / unit) return null
        return total + value * unit
    }
    CLOCK.matchEntire(time)?.let { clock ->
        val (hours, minutes, seconds, fraction) = clock.destructured
        val rest = (minutes.toLong() * 60 + seconds.toLong()) * 1_000_000 + fraction.padEnd(6, '0').toLong()
        return add(rest, hours, UNITS.getValue("h"))
    }
    SECONDS.matchEntire(time)?.let {
        val (seconds, fraction) = it.destructured
        return add(fraction.padEnd(6, '0').toLong(), seconds, UNITS.getValue("s"))
    }
    if (time.isEmpty()) return null
    var total = 0L
    var position = 0
    for (part in SPAN.findAll(time)) {
        if (part.range.first != position) return null
        total = add(total, part.groupValues[1], UNITS.getValue(part.groupValues[2])) ?: return null
        position += part.value.length
    }
    return total.takeIf { position == time.length }
}

internal fun routerTime(micros: Long): String = buildString {
    var rest = micros
    for ((unit, size) in listOf("s" to 1_000_000L, "ms" to 1_000L, "us" to 1L)) {
        val part = rest / size
        rest %= size
        if (part > 0) append(part).append(unit)
    }
    if (isEmpty()) append("0us")
}
