package com.vasmarfas.networkhelm.routeros.console

import com.vasmarfas.networkhelm.model.duration
import com.vasmarfas.networkhelm.routeros.api.ApiEncoding
import com.vasmarfas.networkhelm.routeros.api.ApiTrapException
import com.vasmarfas.networkhelm.routeros.api.micros
import com.vasmarfas.networkhelm.routeros.api.routerTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.abs

private val ESCAPES = Regex("\u001b(?:\\[[0-9;?]*[ -/]*[@-~]|[()*+][0-9A-Za-z]|[=>78DEHMNOZc])")
private val SINCE_EPOCH = Regex("(19[7-9][0-9])-(\\d\\d)-(\\d\\d) (\\d\\d):(\\d\\d):(\\d\\d)")
private val MAPPED = Regex("::ffff:(\\d{1,3}(\\.\\d{1,3}){3})")
internal val PROMPT = Regex("\\[[^\\]\\n]*\\] (<SAFE>|>) ?$")

private val ECHOED = Regex("^(\\S+ )?\\d\\d:\\d\\d:\\d\\d echo: ")
private val BUSY = Regex("^Console does not respond\\.$|^Restart console [^\n]*\\[y/N\\] ?$|^Console responded, action cancelled$")

internal fun clean(raw: String): String = raw.replace(ESCAPES, "").replace("\r", "")

// a stray byte is read as cp1251, in which RouterOS 6 keeps text typed in WinBox 3 on Russian Windows
internal fun decode(bytes: ByteArray, from: Int, to: Int): String = buildString(to - from) {
    var at = from
    while (at < to) {
        val first = bytes[at].toInt() and 0xFF
        val size = when {
            first < 0x80 -> 1
            first in 0xC2..0xDF -> 2
            first in 0xE0..0xEF -> 3
            first in 0xF0..0xF4 -> 4
            else -> 0
        }
        val sequence = if (size < 2 || at + size > to) null else try {
            bytes.decodeToString(at, at + size, throwOnInvalidSequence = true)
        } catch (_: CharacterCodingException) {
            null
        }
        when {
            size == 1 -> append(first.toChar())
            sequence != null -> append(sequence)
            else -> append(ApiEncoding.Windows1251.decode(byteArrayOf(bytes[at])))
        }
        at += if (sequence != null) size else 1
    }
}

internal class Answer(val ok: Boolean, val text: String, val word: String? = null)

// a console that names no word it refuses, as 7.22 does for detail of /system/identity/print, tells where the line stopped:
// the column counts from the start of the typed line, before the line of the call
private val STOPPED = Regex("expected end of command \\(line 1 column (\\d+)\\)")

internal fun stoppedAt(text: String, line: String, before: Int): String? {
    val at = (STOPPED.find(text)?.groupValues?.get(1)?.toIntOrNull() ?: return null) - 1 - before
    if (at !in line.indices) return null
    if (line[at] == '=') return line.substring(0, at).substringAfterLast(' ') + "="
    return line.substring(at).takeWhile { !it.isWhitespace() && it != ']' && it != ';' }.substringBefore('=').ifEmpty { null }
}

internal fun answer(raw: String, begin: String, end: String): Answer {
    val lines = clean(raw).split('\n').filterNot { ECHOED.containsMatchIn(it) || BUSY.containsMatchIn(it) }
    val from = lines.indexOf(begin)
    val to = lines.lastIndexOf(end)
    if (from >= 0 && to > from) return Answer(true, lines.subList(from + 1, to).joinToString("\n"))
    val body = lines.subList(from + 1, lines.size).dropLastWhile { it.isBlank() }.let { if (it.lastOrNull()?.let(PROMPT::containsMatchIn) == true) it.dropLast(1) else it }
    return Answer(false, (if (from >= 0) body.joinToString("\n") else body.lastOrNull { it.isNotBlank() }.orEmpty()).trim())
}

internal fun trap(message: String): ApiTrapException {
    val category = when {
        message.startsWith("no such") || message.startsWith("bad command name") || message.startsWith("syntax error") ||
            message.startsWith("expected end of command") -> 0
        message.startsWith("invalid ") || message.startsWith("input does not match") || message.startsWith("expected") ||
            message.startsWith("bad parameter") || message.startsWith("missing") -> 1
        message.startsWith("failure:") -> 4
        else -> null
    }
    return ApiTrapException(category, message)
}

internal fun rows(text: String, onRedundantPlain: (() -> Unit)? = null): List<Map<String, String>> {
    val tables = text.lines().filter { it.isNotBlank() }.map(::table).ifEmpty { listOf(table(text)) }
    if (tables.size == 1) return tables.single()
    if (onRedundantPlain != null) {
        val detail = tables[1].associateBy { it[".id"] }
        val plain = tables.first()
        if (plain.isNotEmpty() && plain.all { row -> detail[row[".id"]]?.keys?.containsAll(row.keys) == true }) onRedundantPlain()
    }
    val joined = LinkedHashMap<String, MutableMap<String, String>>()
    for (table in tables) table.forEachIndexed { at, row ->
        joined.getOrPut(row[".id"] ?: "#$at") { LinkedHashMap() }.putAll(row)
    }
    return joined.values.toList()
}

private fun table(text: String): List<Map<String, String>> = when (val json = Json.parseToJsonElement(text.trim())) {
    is JsonArray -> json.mapNotNull { (it as? JsonObject)?.let(::row) }
    is JsonObject -> listOf(row(json))
    else -> emptyList()
}

private val LITERAL = setOf(
    "invalid-before", "invalid-after", "last-logged-in", "last-logged-out", "last-link-up-time", "last-link-down-time",
    "creation-time", "last-modified", "build-time", "next-run", "last-started",
    "name", "comment", "identity", "description", "ssid", "source", "script", "password", "message",
)

internal fun row(json: JsonObject): Map<String, String> = buildMap {
    for ((key, element) in json) text(element, key in LITERAL)?.let { put(key, it) }
}

// :serialize writes a time of a day or more as the date that many seconds after 1970
internal fun text(json: JsonElement, literal: Boolean = true): String? = when (json) {
    is JsonNull -> null
    is JsonArray -> json.joinToString(",") { text(it, literal).orEmpty() }
    is JsonObject -> json.toString()
    is JsonPrimitive -> when {
        json.isString && literal -> json.content
        json.isString -> sinceEpoch(unmapped(json.content))
        '.' in json.content && !json.content.contains('e', ignoreCase = true) && json.content.toDoubleOrNull() != null -> json.content.trimEnd('0').trimEnd('.')
        else -> json.content
    }
}

// each number of a list divided by the scale, the fraction without its trailing zeros: 2412500 under 1000 is 2412.5
internal fun unscaled(value: String, scale: Int): String = value.split(',').joinToString(",") { part ->
    val number = part.toLongOrNull() ?: return@joinToString part
    val fraction = (number % scale).toString().removePrefix("-").padStart(scale.toString().length - 1, '0').trimEnd('0')
    val sign = if (number < 0 && number / scale == 0L) "-" else ""
    sign + (number / scale) + if (fraction.isEmpty()) "" else ".$fraction"
}

// :serialize, and get of RouterOS 6, give the number the router keeps where print has a word for it, and an offset of the clock in seconds
internal fun word(menu: String, name: String, value: String): String? = when (name.substringAfterLast('.')) {
    "mtu", "max-mtu", "max-mru" -> "auto".takeIf { value == "0" }
    "mrru", "sae-max-failure-rate" -> "disabled".takeIf { value == "0" }
    "max-sessions" -> "unlimited".takeIf { value == "0" }
    "horizon", "bridge-horizon" -> "none".takeIf { value == "0" }
    "dscp" -> "inherit".takeIf { value == "256" }
    "cpu", "metric-bgp", "metric-other-ospf" -> "auto".takeIf { value == LARGEST }
    "compute-checksum-from-offset" -> "no-checksum".takeIf { value == LARGEST }
    "sae-anti-clogging-threshold" -> "disabled".takeIf { value == LARGEST }
    "transition-request-count" -> "unlimited".takeIf { value == LARGEST }
    "ttl" -> "auto".takeIf { value == "0" && menu == "/interface/vxlan" }
    "bandwidth-limit" -> "disabled".takeIf { value == "0" && menu == "/interface/traffic-eng" }
    "vlan-id" -> "none".takeIf { value == "0" && menu.startsWith("/interface/wifi") }
    "src-port", "dst-port" -> "any".takeIf { value == "0" && menu == "/ip/ipsec/policy" }
    "gmt-offset", "time-zone", "dst-delta" -> value.toIntOrNull()?.takeIf { menu.startsWith("/system/clock") }?.let(::offset)
    // 00:00:00.100 is 100ms
    else -> value.takeIf { menu in FINE && ':' in it && '.' in it }?.let(::micros)?.let(::routerTime)
}

private const val LARGEST = "4294967295"

private fun offset(seconds: Int): String {
    val minutes = abs(seconds) / 60
    return (if (seconds < 0) "-" else "+") + "${minutes / 60}".padStart(2, '0') + ":" + "${minutes % 60}".padStart(2, '0')
}

// :put writes the elements of an array one after another, each starting where a key comes again
internal fun pairs(text: String): List<Map<String, String>> {
    val rows = ArrayList<Map<String, String>>()
    var row = LinkedHashMap<String, String>()
    for (piece in text.trim().split(';').filter { it.isNotEmpty() }) {
        val key = piece.substringBefore('=')
        if (key in row) {
            rows += row
            row = LinkedHashMap()
        }
        row[key] = piece.substringAfter('=', "")
    }
    if (row.isNotEmpty()) rows += row
    return rows
}

internal fun unmapped(text: String): String =MAPPED.matchEntire(text)?.groupValues?.get(1) ?: text

private fun sinceEpoch(text: String): String {
    val (year, month, day, hour, minute, second) = (SINCE_EPOCH.matchEntire(text) ?: return text).destructured
    return duration(days(year.toInt(), month.toInt(), day.toInt()) * 86_400 + hour.toLong() * 3_600 + minute.toLong() * 60 + second.toLong())
}

internal fun days(year: Int, month: Int, day: Int): Long {
    val shifted = if (month <= 2) year - 1 else year
    val era = shifted / 400
    val yearOfEra = shifted - era * 400
    val dayOfYear = (153 * (month + (if (month > 2) -3 else 9)) + 2) / 5 + day - 1
    val dayOfEra = yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear
    return era * 146_097L + dayOfEra - 719_468
}
