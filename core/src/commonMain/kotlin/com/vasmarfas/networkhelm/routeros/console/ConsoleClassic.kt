package com.vasmarfas.networkhelm.routeros.console

import com.vasmarfas.networkhelm.model.duration
import com.vasmarfas.networkhelm.routeros.api.routerTime

private const val FIELD = "\"\\01\".\$k.\"\\02\".[:typeof \$v].\"\\02\".[:tostr \$v]"
private const val PRINTED = "do={:put ($FIELD)};:put \"\\03\""
private const val TOGETHER = 4_000

internal fun recordLine(source: String) = ":foreach k,v in=[$source] $PRINTED"

// a tool gives a list of rows, a monitor of one interface its fields alone
internal fun tableLine(source: String) = "${rowsOf(source)}{:foreach k,v in=\$r $PRINTED}"

// a :put costs the console more than most inspections, so the rows of one go out together
internal fun inspectionLine(source: String) =
    ":local s \"\";${rowsOf(source)}{:foreach k,v in=\$r do={:set s (\$s.$FIELD.\"\\n\")};:set s (\$s.\"\\03\\n\");" +
        ":if ([:len \$s]>$TOGETHER) do={:put \$s;:set s \"\"}};:put \$s"

private fun rowsOf(source: String) = ":local a [$source];:if ([:typeof (\$a->0)]!=\"array\") do={:set a {\$a}};:foreach r in=\$a do="

private const val PROPERTY = '\u0001'
private const val TYPE = '\u0002'
private const val END = "\u0003"
private val PING_COLUMN = Regex("\\S+")
private val TIME = Regex("(?:(\\d+)w)?(?:(\\d+)d)?(\\d\\d):(\\d\\d):(\\d\\d)(?:\\.(\\d+))?")

internal class Records(val rows: List<Map<String, String>>, val flags: Set<String>)

// the right edge of SEQ stays put even on a line without a host
internal fun pingRows(text: String): List<Map<String, String>> {
    val lines = text.lines()
    val header = lines.firstOrNull { it.trimStart().startsWith("SEQ ") } ?: throw trap(text.trim().ifEmpty { "the console gave no answer" })
    val columns = PING_COLUMN.findAll(header.substringAfter("SEQ")).map { it.value.lowercase() to it.range.first }.toList()
    return lines.mapNotNull { line ->
        val trimmed = line.trimStart()
        val seq = trimmed.takeWhile { it.isDigit() }
        if (seq.isEmpty()) return@mapNotNull null
        val body = trimmed.drop(seq.length)
        buildMap<String, String> {
            put("seq", seq)
            for ((i, column) in columns.withIndex()) {
                val (name, start) = column
                if (start >= body.length) break
                val end = columns.getOrNull(i + 1)?.second ?: body.length
                val value = body.substring(start, minOf(end, body.length)).trim()
                if (value.isNotEmpty()) put(name, value)
            }
        }
    }.ifEmpty { throw trap(text.trim()) }
}

internal fun records(text: String): Records {
    val rows = ArrayList<Map<String, String>>()
    val flags = HashSet<String>()
    var row = LinkedHashMap<String, String>()
    var name: String? = null
    var type = ""
    val value = StringBuilder()
    fun close() {
        name?.let { property ->
            // the clock tells the time of day, any other time is a span
            convert(type.takeIf { property != "time" }, value.toString())?.let { row[property] = if (property == ".id") it.consoleId() else it }
        }
        name = null
    }
    for (line in text.split('\n')) {
        when {
            line.startsWith(PROPERTY) -> {
                close()
                val (property, kind, first) = line.substring(1).split(TYPE, limit = 3).let { Triple(it[0], it.getOrElse(1) { "" }, it.getOrElse(2) { "" }) }
                name = property
                type = kind
                if (kind == "bool") flags += property
                value.clear().append(first)
            }
            line == END -> {
                close()
                if (row.isNotEmpty()) rows += row
                row = LinkedHashMap()
            }
            name != null -> value.append('\n').append(line)
        }
    }
    return Records(rows, flags)
}

private fun convert(type: String?, value: String): String? = when (type) {
    "nil", "nothing" -> null
    "array" -> value.split(';').joinToString(",") { unmapped(it) }
    "time" -> TIME.matchEntire(value)?.let { time ->
        val (weeks, days, hours, minutes, seconds, fraction) = time.destructured
        val whole = (weeks.toLongOrNull() ?: 0) * 604_800 + (days.toLongOrNull() ?: 0) * 86_400 + hours.toLong() * 3_600 + minutes.toLong() * 60 + seconds.toLong()
        val micros = fraction.padEnd(6, '0').take(6).toLong()
        if (micros == 0L) duration(whole) else (if (whole == 0L) "" else duration(whole)) + routerTime(micros)
    } ?: value
    else -> unmapped(value)
}

// on RouterOS 6 a count of a menu without a list is a syntax error, and of a non-menu a bad command name
internal fun probed(message: String): String = when {
    message.startsWith("expected end of command") || message.startsWith("bad parameter count-only") -> "unknown parameter"
    message.startsWith("bad parameter print") -> "no such command"
    message.startsWith("bad command name") -> "no such command or directory (${message.removePrefix("bad command name ").substringBefore(' ')})"
    else -> message
}
