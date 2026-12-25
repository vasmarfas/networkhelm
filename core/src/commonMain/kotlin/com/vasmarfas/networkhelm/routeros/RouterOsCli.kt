package com.vasmarfas.networkhelm.routeros

import com.vasmarfas.networkhelm.journal.EditKind
import com.vasmarfas.networkhelm.journal.EditRecord
import com.vasmarfas.networkhelm.model.MenuPath

fun EditRecord.toCli(): String = cli(path, kind, ids, after, moveBefore)

fun cli(path: MenuPath, kind: EditKind, ids: List<String>, values: Map<String, String?>, moveBefore: String? = null): String {
    val menu = path.cli
    val target = ids.joinToString(",").let { if (it.isEmpty()) "" else " $it" }
    return when (kind) {
        EditKind.Add -> "$menu add" + arguments(path, values)
        EditKind.Set -> buildList {
            val (written, cleared) = path.setFields(values)
            if (written.isNotEmpty()) add("$menu set$target" + arguments(path, written, clear = true))
            cleared.forEach { add("$menu unset$target value-name=$it") }
        }.joinToString("\n")
        EditKind.Remove -> "$menu remove$target"
        EditKind.Move -> "$menu move$target" + (moveBefore?.let { " destination=$it" } ?: "")
    }
}

private val FIREWALL_RULES = setOf("filter", "mangle", "nat", "raw")
private val INTERFACE_MATCHERS = setOf("in-interface", "out-interface", "in-interface-list", "out-interface-list")

internal fun MenuPath.setFields(values: Map<String, String?>): Pair<Map<String, String?>, List<String>> {
    val firewall = segments.size == 3 && (segments[0] == "ip" || segments[0] == "ipv6") &&
        segments[1] == "firewall" && segments[2] in FIREWALL_RULES
    val written = linkedMapOf<String, String?>()
    val cleared = mutableListOf<String>()
    for ((name, value) in values) {
        when {
            firewall && name in INTERFACE_MATCHERS && value.isNullOrEmpty() -> written[name] = null
            value == null -> cleared.add(name)
            else -> written[name] = value
        }
    }
    return written to cleared
}

private fun arguments(path: MenuPath, values: Map<String, String?>, clear: Boolean = false) = values.entries.joinToString("") { (name, value) ->
    when {
        clear && value == null -> " !$name"
        name in BARE[path.toString()].orEmpty() -> if (value == "false" || value == "no") " !$name" else " $name"
        else -> " $name=${cliValue(switched(name, value.orEmpty()))}"
    }
}

// words without a value: the console stops at fib=yes
private val BARE = mapOf(
    "ip/route" to setOf("blackhole"),
    "ipv6/route" to setOf("blackhole"),
    "routing/gmp" to setOf("exclude"),
    "routing/isis/interface-template" to setOf("passive", "ptp", "ptp.hello-3way"),
    "routing/ospf/area" to setOf("no-summaries"),
    "routing/ospf/interface-template" to setOf("passive"),
    "routing/table" to setOf("fib"),
)

// a row has a switch as true or false, where the console stops with a syntax error: it takes yes or no
private fun switched(name: String, value: String) = when {
    name in FREE_TEXT -> value
    value == "true" -> "yes"
    value == "false" -> "no"
    else -> value
}

private val FREE_TEXT = setOf("comment", "content", "name", "password", "text", "value")

fun cliValue(value: String): String {
    if (value.isNotEmpty() && value.all { it.isLetterOrDigit() || it in PLAIN }) return value
    return buildString(value.length + 2) {
        append('"')
        for (c in value) {
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '$' -> append("\\$")
                '?' -> append("\\?")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(c)
            }
        }
        append('"')
    }
}

private const val PLAIN = "._-:/,+*@!%"
