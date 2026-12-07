package com.vasmarfas.networkhelm.ui.chart

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.packs.PackPath
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.time.Instant

// one value a chart follows: a property of a row of a menu, of its record of settings, or of what a monitor reports on a row.
// A row of a list is read by its id on its router, another router finds its own row by the value of key
@Serializable
data class Probe(
    val path: String,
    val property: String,
    val title: String,
    val id: String? = null,
    val key: String? = null,
    val name: String? = null,
    // a value of two halves, upload/download of a queue, gives the one at this place
    val half: Int? = null,
    val monitor: String? = null,
    val argument: String? = null,
    val unit: String = "",
    // a counter of bytes whose change a second its window gives in bits
    val bits: Boolean = false,
) {
    val row: String get() = if (monitor != null) name.orEmpty() else id.orEmpty()

    // a row of a list known by its name only, as a value of a joined menu or of a template, gets its id from the router first
    val unresolved: Boolean get() = monitor == null && id == null

    val label: String get() = listOfNotNull(name ?: id?.takeIf { it.isNotEmpty() }, title).joinToString(" ")

    val shownUnit: String get() = if (unit == KIBI) BYTES else unit
}

internal const val BITS = "bps"
internal const val BYTES = "B"
internal const val KIBI = "KiB"
internal const val PERCENT = "%"
internal const val MILLIS = "ms"

private val AMOUNT = Regex("(-?\\d+(?:\\.\\d+)?) ?([A-Za-z%/]*)")

// a value of the router as a number with the unit it is written in: rates in bits a second, sizes in bytes, times in milliseconds
internal fun amount(value: String): Pair<Double, String>? {
    val text = value.trim()
    microseconds(text)?.let { return it / 1000.0 to MILLIS }
    val parts = AMOUNT.matchEntire(text)?.groupValues ?: return null
    val number = parts[1].toDouble()
    val bits = BIT_UNITS.indexOf(parts[2])
    if (bits >= 0) return number * 1000.0.pow(bits) to BITS
    val bytes = SIZE_UNITS.indexOf(parts[2])
    if (bytes >= 0) return number * 1024.0.pow(bytes) to BYTES
    return number to parts[2]
}

private val BYTE_NAME = Regex("(.+-)?bytes?(-.+)?|.+-memory|.+-hdd-space")

// the unit of a number of the router, the one it is written with or the one its name or its window gives, or null for what is no number
internal fun unitOf(property: String, value: String, pack: PackPath? = null): String? {
    val written = amount(value)?.second ?: return null
    if (written.isNotEmpty()) return written
    val source = pack?.pairs?.entries?.firstOrNull { property in it.value }?.key ?: property
    return when {
        source in pack?.bits.orEmpty() || source.endsWith("bits-per-second") || source == "tx-rate" || source == "rx-rate" -> BITS
        source in pack?.kibi.orEmpty() -> KIBI
        source in pack?.bytes.orEmpty() || BYTE_NAME.matches(source) -> BYTES
        source == "cpu-load" -> PERCENT
        source == "cpu-frequency" -> "MHz"
        else -> ""
    }
}

internal fun Probe.reading(value: String): Double? {
    val part = if (half == null) value else value.split('/', ',').getOrNull(half) ?: return null
    val (number, written) = amount(part) ?: return null
    return if (written.isEmpty() && unit == KIBI) number * 1024 else number
}

private val COUNTER = Regex("(.+-)?(bytes?|packets?|errors?|drops?|dropped|hits|sent|received|resends|retransmits|requests|accepts|rejects|timeouts|replies|sects?|downs)(-.+)?")

// a value that only grows, as bytes and packets, is charted as its change a second
internal fun counter(property: String): Boolean =
    COUNTER.matches(property) && !property.startsWith("queued-") && !property.startsWith("limit-") && !property.endsWith("per-second") && !property.endsWith("rate")

internal fun rateUnit(unit: String, bits: Boolean): String = if (bits) BITS else "${if (unit == KIBI) BYTES else unit}/s"

// a number for an axis or a legend, in its unit as the windows write it
internal fun shown(value: Double, unit: String): String = when {
    value.isNaN() -> ""
    unit == BITS -> bits(value)
    unit == BYTES -> byteSize(value)
    unit == "$BYTES/s" -> byteSize(value) + "/s"
    unit.isEmpty() -> brief(value)
    unit.startsWith("/") -> brief(value) + unit
    else -> "${brief(value)} $unit"
}

private val THOUSANDS = listOf("", "k", "M", "G", "T")

// numbers up to 10 000 are written whole, bigger ones in thousands, millions and so on
internal fun brief(value: Double): String {
    var scaled = value
    var step = 0
    if (abs(value) >= 10_000) {
        while (abs(scaled) >= 1000 && step < THOUSANDS.lastIndex) {
            scaled /= 1000
            step++
        }
    }
    val places = when {
        abs(scaled) >= 100 -> 0
        abs(scaled) >= 10 -> 1
        else -> 2
    }
    return decimal(scaled, places) + THOUSANDS[step]
}

// at most this many decimals and no zeros at their end, never with an exponent
internal fun decimal(value: Double, places: Int): String {
    val scale = 10.0.pow(places).toLong()
    val scaled = (abs(value) * scale).roundToLong()
    val fraction = (scaled % scale).toString().padStart(places, '0').trimEnd('0')
    val sign = if (value < 0 && scaled != 0L) "-" else ""
    return sign + (scaled / scale) + if (fraction.isEmpty()) "" else ".$fraction"
}

// the end of an axis: 1, 2, 2.5 or 5 times a power of ten at or above the value. Sizes in bytes count in KiB, MiB and GiB first
internal fun niceTop(value: Double, unit: String): Double {
    if (value <= 0) return 1.0
    val base = if (unit == BYTES || unit == "$BYTES/s") 1024.0.pow(floor(log(value, 1024.0)).coerceAtLeast(0.0)) else 1.0
    val rest = value / base
    val power = 10.0.pow(floor(log10(rest)))
    return listOf(1.0, 2.0, 2.5, 5.0, 10.0).first { it * power >= rest } * power * base
}

internal const val SAMPLES = 200_000

// the samples of one line: the time of each on the clock of its panel, the value read and its change a second since the sample before,
// worked out with the times the router answered at. The arrays are copied only to grow or to drop their older half, so a drawing
// reads what was published while the panel adds to it
@Stable
class Samples(private val counter: Boolean, private val rateScale: Double = 1.0, private val limit: Int = SAMPLES) {
    class Data(val times: LongArray, val values: DoubleArray, val rates: DoubleArray, val size: Int)

    var data by mutableStateOf(Data(LongArray(0), DoubleArray(0), DoubleArray(0), 0))
        private set
    private var arrived = 0L

    fun add(time: Long, value: Double, at: Long) {
        val now = data
        val last = now.size - 1
        val rate = when {
            last < 0 || at <= arrived -> Double.NaN
            // a counter that went down was reset, as by a reboot
            counter && value < now.values[last] -> Double.NaN
            else -> (value - now.values[last]) * 1000.0 / (at - arrived) * rateScale
        }
        val drop = if (now.size >= limit) limit / 2 else 0
        val kept = now.size - drop
        val grow = drop > 0 || kept == now.times.size
        val room = if (grow) minOf(limit, maxOf(64, kept * 2)) else now.times.size
        val times = if (grow) now.times.copyOfRange(drop, now.size).copyOf(room) else now.times
        val values = if (grow) now.values.copyOfRange(drop, now.size).copyOf(room) else now.values
        val rates = if (grow) now.rates.copyOfRange(drop, now.size).copyOf(room) else now.rates
        times[kept] = time
        values[kept] = value
        rates[kept] = rate
        arrived = at
        data = Data(times, values, rates, kept + 1)
    }
}

// the index of the first sample at or after the time
internal fun Samples.Data.from(time: Long): Int {
    var low = 0
    var high = size
    while (low < high) {
        val middle = (low + high) / 2
        if (times[middle] < time) low = middle + 1 else high = middle
    }
    return low
}

@Serializable
class Mark(val time: Long, val text: String)

// a line of an export: its title with the unit, and its samples in that unit
class Column(val title: String, val times: LongArray, val values: DoubleArray, val size: Int)

// the times of all lines and marks in order, with a cell for each line that has a sample then
internal fun table(columns: List<Column>, marks: List<Mark>): List<Pair<Long, List<Double?>>> {
    val cells = columns.map { column -> HashMap<Long, Double>().apply { for (at in 0 until column.size) if (!column.values[at].isNaN()) put(column.times[at], column.values[at]) } }
    val times = (columns.flatMap { column -> (0 until column.size).map { column.times[it] } } + marks.map { it.time }).distinct().sorted()
    return times.map { time -> time to cells.map { it[time] } }
}

// two lines of one name, from two routers, get a number in the head of the table
private fun unique(titles: List<String>): List<String> =
    titles.mapIndexed { index, title -> titles.take(index + 1).count { it == title }.let { if (it == 1) title else "$title ($it)" } }

internal fun stamp(time: Long, zone: TimeZone): String {
    val local = Instant.fromEpochMilliseconds(time).toLocalDateTime(zone)
    return "${local.date} " + listOf(local.hour, local.minute, local.second).joinToString(":") { it.toString().padStart(2, '0') }
}

private fun csvCell(text: String) = if (text.any { it == ',' || it == '"' || it == '\n' }) "\"" + text.replace("\"", "\"\"") + "\"" else text

internal fun csv(columns: List<Column>, marks: List<Mark>, zone: TimeZone): String = buildString {
    val marked = marks.isNotEmpty()
    appendLine((listOf("time") + unique(columns.map { it.title }) + listOfNotNull("mark".takeIf { marked })).joinToString(",", transform = ::csvCell))
    for ((time, cells) in table(columns, marks)) {
        val note = marks.filter { it.time == time }.joinToString(" | ") { it.text }.takeIf { marked }
        appendLine((listOf(stamp(time, zone)) + cells.map { it?.let { value -> decimal(value, 3) }.orEmpty() } + listOfNotNull(note)).joinToString(",", transform = ::csvCell))
    }
}

internal fun json(columns: List<Column>, marks: List<Mark>, zone: TimeZone): String = buildString {
    fun quoted(text: String) = JsonPrimitive(text).toString()
    append("{\"columns\":[")
    (listOf("time") + unique(columns.map { it.title })).joinTo(this, ",", transform = ::quoted)
    append("],\"rows\":[")
    table(columns, marks).joinTo(this, ",") { (time, cells) ->
        (listOf(quoted(stamp(time, zone))) + cells.map { it?.let { value -> decimal(value, 3) } ?: "null" }).joinToString(",", "[", "]")
    }
    append("],\"marks\":[")
    marks.joinTo(this, ",") { "{\"time\":${quoted(stamp(it.time, zone))},\"text\":${quoted(it.text)}}" }
    append("]}")
}

// what a template keeps of a probe: a row with a name is found again by it on any router
internal fun Probe.portable(): Probe = if (key != null && monitor == null) copy(id = null) else this

// the probe on this router, its row found by the value that names it, or null where the router has no such row
internal fun Probe.on(rows: List<Item>): Probe? {
    if (!unresolved) return this
    val named = key ?: return null
    return rows.firstOrNull { it[named] == name }?.let { copy(id = it.id) }
}
