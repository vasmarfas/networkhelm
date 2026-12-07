package com.vasmarfas.networkhelm.journal

import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.Platform

fun addValues(schema: MenuSchema, row: Item): Map<String, String> = row.values.filter { (name, value) ->
    val argument = schema.argument(name)
    argument != null && !argument.readOnly && value.isNotEmpty() && value != argument.default && !(name == "disabled" && value in OFF)
}

private val OFF = setOf("false", "no", "0")

// the address of the API of a router as curl takes it: an IPv6 address in brackets, the port where it is not that of the scheme
fun apiAddress(tls: Boolean, host: String, port: Int): String =
    (if (tls) "https://" else "http://") + (if (':' in host) "[$host]" else host) + if (port == (if (tls) 443 else 80)) "" else ":$port"

fun addCommands(
    platform: Platform,
    path: MenuPath,
    schema: MenuSchema,
    rows: List<Item>,
    hostCommand: (MenuPath, EditKind, List<String>, Map<String, String?>) -> String? = { _, _, _, _ -> null },
): String {
    if ("add" !in schema.commands) return ""
    val commands = rows.filter { it["dynamic"] != "true" }.mapNotNull {
        applyCommand(platform, path, EditKind.Add, emptyList(), addValues(schema, it), hostCommand = hostCommand)
    }
    if (commands.isEmpty()) return ""
    val written = platform == Platform.OpenWrt && commands.any { it.startsWith("uci ") }
    return (commands + listOfNotNull("uci commit ${path.segments.first()}".takeIf { written })).joinToString("\n")
}

fun addScript(
    platform: Platform,
    path: MenuPath,
    schema: MenuSchema,
    rows: List<Item>,
    hostCommand: (MenuPath, EditKind, List<String>, Map<String, String?>) -> String? = { _, _, _, _ -> null },
    hostApply: (MenuPath) -> String? = { null },
): String {
    val commands = addCommands(platform, path, schema, rows, hostCommand)
    if (commands.isEmpty()) return ""
    val lines = commands.lines()
    return when (platform) {
        Platform.RouterOs -> listOf(path.cli) + lines.map { it.removePrefix(path.cli + " ") }
        // uci -q delete fails where the option is not there yet, so the script goes on past an error, and reload_config restarts what reads the files
        Platform.OpenWrt -> listOf("#!/bin/sh") + lines + "reload_config"
        Platform.Vyos -> listOf("configure") + lines + listOf("commit", "save", "exit")
        else -> listOf("#!/bin/sh", "set -e") + lines + listOfNotNull(hostApply(path))
    }.joinToString("\n")
}
