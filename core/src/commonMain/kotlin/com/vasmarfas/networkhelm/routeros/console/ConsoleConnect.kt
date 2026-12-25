package com.vasmarfas.networkhelm.routeros.console

import com.vasmarfas.networkhelm.model.Capabilities
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.DeviceInfo
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.model.SafeModeKind
import com.vasmarfas.networkhelm.routeros.RouterOsSession
import com.vasmarfas.networkhelm.routeros.RouterOsVersion
import com.vasmarfas.networkhelm.routeros.api.ApiConnectionClosedException
import com.vasmarfas.networkhelm.routeros.api.ApiEncoding
import com.vasmarfas.networkhelm.routeros.api.ApiTrapException
import com.vasmarfas.networkhelm.routeros.api.call
import com.vasmarfas.networkhelm.routeros.readDevice
import com.vasmarfas.networkhelm.routeros.schema.MemorySchemaCache
import com.vasmarfas.networkhelm.routeros.schema.SchemaCache
import com.vasmarfas.networkhelm.session.NativeSide
import com.vasmarfas.networkhelm.session.Stage
import com.vasmarfas.networkhelm.session.stage
import com.vasmarfas.networkhelm.ssh.SshSession
import com.vasmarfas.networkhelm.uidefs.WebAccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

internal const val CONSOLE_COLUMNS = 4000
internal const val CONSOLE_ROWS = 100

internal val SERIALIZING = RouterOsVersion(7, 17)
// the first version whose print as-value gives the states of a row, as disabled, without being asked for them
internal val STATING = RouterOsVersion(7, 20)
private const val SERIALIZE_TRIES = 3

suspend fun connectRouterOsConsole(
    ssh: SshSession,
    user: String,
    scope: CoroutineScope,
    schemaCache: SchemaCache = MemorySchemaCache(),
    dialects: List<Dialect> = Dialect.entries,
    encoding: ApiEncoding = ApiEncoding.Utf8,
    web: WebAccess? = null,
    native: NativeSide? = null,
    consoles: Int = CONSOLES,
): RouterOsSession? {
    stage(Stage.Console)
    val open = suspend { ssh.shell("xterm-256color", CONSOLE_COLUMNS, CONSOLE_ROWS) }
    if (dialects.isEmpty()) return null
    val first = try {
        ConsoleTerminal.open(open, encoding)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        if (e is DeviceException && e.category != ErrorCategory.ConnectionLost) throw e
        ConsoleTerminal.open(open, encoding)
    }
    val version = first.version
    val order = if (version != null && version < SERIALIZING && dialects == Dialect.entries) dialects.asReversed() else dialects
    for ((index, dialect) in order.withIndex()) {
        val client = ConsoleClient(size = consoles, dialect = dialect, encoding = encoding, alive = { ssh.connected }, first = first.takeIf { index == 0 }, shortPages = ssh.macTransport, open = open)
        val session = try {
            val detected = when {
                dialect == Dialect.Serialize -> deviceAtOnce(client, user, encoding)
                version?.major == 6 -> classicDevice6(client, user, encoding)
                else -> null
            }
            val resource = if (dialect == Dialect.Classic && detected == null) classicResource(client) else null
            if (detected != null || resource != null || dialect == Dialect.Serialize && understandsSerialize(client)) {
                stage(Stage.Device)
                if (native?.sessionPort != null && (dialect == Dialect.Serialize || detected != null)) scope.launch { client.keep() }
                else client.warm(scope)
                val device = detected ?: readDevice(client, user, resource)
                RouterOsSession(client, device, capabilities(device, dialect), ConsoleFilesSsh(ssh, ConsoleFiles(client, dialect, encoding)), schemaCache, scope = scope, web = web, native = native)
            } else {
                null
            }
        } catch (e: Exception) {
            client.close()
            throw e
        }
        if (session != null) return session
        client.close()
    }
    return null
}

// a router whose build was seen over its console gives the device it gave then, and the console opens at the first line asked of it
internal fun knownRouterOs(
    ssh: SshSession,
    device: DeviceInfo,
    dialect: Dialect,
    scope: CoroutineScope,
    schemaCache: SchemaCache = MemorySchemaCache(),
    encoding: ApiEncoding = ApiEncoding.Utf8,
    web: WebAccess? = null,
    native: NativeSide? = null,
    consoles: Int = CONSOLES,
): RouterOsSession {
    val client = ConsoleClient(size = consoles, dialect = dialect, encoding = encoding, alive = { ssh.connected }, shortPages = ssh.macTransport, open = { ssh.shell("xterm-256color", CONSOLE_COLUMNS, CONSOLE_ROWS) })
    if (native?.sessionPort != null) scope.launch { client.keep() }
    return RouterOsSession(client, device, capabilities(device, dialect), ConsoleFilesSsh(ssh, ConsoleFiles(client, dialect, encoding)), schemaCache, scope = scope, web = web, native = native)
}

private suspend fun classicResource(client: ConsoleClient): Map<String, String>? {
    repeat(2) {
        val row = try {
            client.call("/system/resource/print").rows.firstOrNull()
        } catch (e: ApiTrapException) {
            null
        } ?: return@repeat
        if (RouterOsVersion.parse(row["version"].orEmpty())?.major in 6..7 && "architecture-name" in row && "board-name" in row) return row
    }
    return null
}

// retry on 7.17 and later to keep menu descriptions on a missing reply
internal suspend fun understandsSerialize(client: ConsoleClient) =
    identified(client) || answers { serializes(client) } && (1 until SERIALIZE_TRIES).any { identified(client) }

private suspend fun identified(client: ConsoleClient) = answers { client.call("/system/identity/print").rows.isNotEmpty() }

private suspend fun answers(probe: suspend () -> Boolean) = try {
    probe()
} catch (e: ApiTrapException) {
    false
}

private suspend fun serializes(client: ConsoleClient) =
    RouterOsVersion.parse(client.call(listOf("/execute", "=script=:put [/system resource get version]")).done["ret"].orEmpty())?.let { it >= SERIALIZING } == true

// a complete answer also identifies the console, without probing print flags on system identity
internal suspend fun deviceAtOnce(client: ConsoleClient, user: String, encoding: ApiEncoding): DeviceInfo? {
    val answer = try {
        client.call(listOf("/execute", "=script=" + deviceScript(quoted(user.substringBefore('+'), encoding)))).done["ret"]
    } catch (e: ApiTrapException) {
        null
    } catch (e: ApiConnectionClosedException) {
        null
    } ?: return null
    val json = try {
        Json.parseToJsonElement(answer) as? JsonObject
    } catch (e: SerializationException) {
        null
    } ?: return null
    val version = json["version"]?.let(::text) ?: return null
    if (RouterOsVersion.parse(version)?.let { it >= SERIALIZING } != true) return null
    val identity = json["identity"]?.let(::text) ?: return null
    val architecture = json["architecture"]?.let(::text) ?: return null
    val board = json["board"]?.let(::text) ?: return null
    return DeviceInfo(
        platform = Platform.RouterOs,
        identity = identity,
        version = version,
        architecture = architecture,
        board = board,
        packages = (json["packages"] as? JsonArray)?.mapNotNull(::text)?.toSet().orEmpty(),
        policies = json["policy"]?.let(::text).orEmpty().split(',').filter { it.isNotEmpty() && !it.startsWith("!") }.toSet(),
        deviceMode = (json["mode"] as? JsonObject)?.let(::row).orEmpty(),
        id = json["id"]?.let(::text)?.takeIf { it.isNotEmpty() },
    )
}

// an account of RADIUS has no local user, and its group stands among the active users
private fun deviceScript(user: String) = listOf(
    ":local u $user",
    ":local g \"\"",
    ":do {:set g [/user/get [find name=\$u] group]} on-error={}",
    ":if (\$g = \"\") do={:do {:set g [/user/active/get ([/user/active/find name=\$u]->0) group]} on-error={}}",
    ":local p \"\"",
    ":do {:set p [/user/group/get [find name=\$g] policy]} on-error={}",
    ":local k [:toarray \"\"]",
    ":do {:foreach i in=[/system/package/find] do={:local e [/system/package/get \$i]; :if ((\$e->\"disabled\") != true && (\$e->\"available\") != true) do={:set k (\$k, (\$e->\"name\"))}}} on-error={}",
    ":local m [:toarray \"\"]",
    ":do {:set m [/system/device-mode/get]} on-error={}",
    ":local l \"\"",
    ":do {:local c [/system/license/get]; :if ([:len (\$c->\"software-id\")] > 0) do={:set l (\$c->\"software-id\")} else={:set l (\$c->\"system-id\")}} on-error={}",
    ":put [:serialize to=json options=json.no-string-conversion value={\"version\"=[/system/resource/get version]; \"architecture\"=[/system/resource/get architecture-name]; \"board\"=[/system/resource/get board-name]; \"identity\"=[/system/identity/get name]; \"policy\"=\$p; \"packages\"=\$k; \"mode\"=\$m; \"id\"=\$l}]"
).joinToString("; ")

private fun capabilities(device: DeviceInfo, dialect: Dialect): Capabilities {
    val version = RouterOsVersion.parse(device.version)
    return Capabilities(
        subscriptions = false,
        streamingCommands = false,
        cancel = false,
        safeMode = SafeModeKind.SshConsole,
        terminal = true,
        files = true,
        export = version != null && version.major >= 7,
        menuContents = dialect == Dialect.Serialize || version != null && version.major >= 7,
    )
}

private suspend fun classicDevice6(client: ConsoleClient, user: String, encoding: ApiEncoding): DeviceInfo? {
    suspend fun ask(script: String) = try {
        client.call("/execute", "=script=$script").done["ret"]?.takeIf { it.isNotBlank() }
    } catch (e: ApiTrapException) {
        null
    }

    return try {
        val login = quoted(user.substringBefore('+'), encoding)
        val facts = ":put [/system resource get]; :put [/system identity get name]; :put [/system license get]"
        val installed = ":foreach i in=[/system package find where disabled=no] do={:put [/system package get \$i name]}"
        val batch = ask(
            "{\r" + facts.replace("; ", "\r") + "\r" +
                ":local g [/user get [find name=$login] group]\r" +
                ":put [/user group get [find name=\$g] policy]\r" +
                installed.replace("do={", "do={\r") + "\r}"
        )?.lines()?.takeIf { it.size >= 5 }
        val lines = batch?.take(3) ?: ask(facts)?.lines() ?: return null
        if (lines.size != 3 || lines[1].isBlank()) return null
        val resource = pairs(lines[0]).singleOrNull() ?: return null
        val version = resource["version"] ?: return null
        if (RouterOsVersion.parse(version)?.major != 6) return null
        val architecture = resource["architecture-name"]?.takeIf { it.isNotBlank() } ?: return null
        val board = resource["board-name"]?.takeIf { it.isNotBlank() } ?: return null
        val license = pairs(lines[2]).singleOrNull() ?: return null
        val id = license["software-id"]?.ifBlank { null } ?: license["system-id"] ?: return null
        if (id.isBlank() || id.any { it.isWhitespace() }) return null
        val packages = batch?.drop(4) ?: ask(installed)?.lines() ?: return null
        val name = Regex("[A-Za-z0-9._-]+")
        if (!packages.all(name::matches)) return null
        val policy = if (batch != null) batch[3].split(';') else {
            val group = ask(":put [/user get [find name=$login] group]")
                ?: ask(":put [/user active get ([find name=$login]->0) group]") ?: return null
            if ('\n' in group) return null
            ask(":put [/user group get [find name=${quoted(group, encoding)}] policy]")?.split(';') ?: return null
        }
        if (!policy.all { name.matches(it.removePrefix("!")) }) return null
        val rights = policy.filterNot { it.startsWith("!") }.toSet()
        if (rights.isEmpty()) return null
        DeviceInfo(Platform.RouterOs, lines[1], version, architecture, board, packages.toSet(), rights, id = id)
    } catch (e: ApiConnectionClosedException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }
}
