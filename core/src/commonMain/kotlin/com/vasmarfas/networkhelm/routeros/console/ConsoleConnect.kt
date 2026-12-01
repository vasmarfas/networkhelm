package com.vasmarfas.networkhelm.routeros.console

import com.vasmarfas.networkhelm.model.Capabilities
import com.vasmarfas.networkhelm.model.DeviceInfo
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

internal const val CONSOLE_COLUMNS = 4000
internal const val CONSOLE_ROWS = 100

private val SERIALIZING = RouterOsVersion(7, 17)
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
    for (dialect in dialects) {
        val client = ConsoleClient(size = consoles, dialect = dialect, encoding = encoding, alive = { ssh.connected }, open = { ssh.shell("xterm-256color", CONSOLE_COLUMNS, CONSOLE_ROWS) })
        val session = try {
            if (understood(client, dialect)) {
                stage(Stage.Device)
                client.warm(scope)
                val device = (if (dialect == Dialect.Serialize) deviceAtOnce(client, user, encoding) else null) ?: readDevice(client, user)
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
    val client = ConsoleClient(size = consoles, dialect = dialect, encoding = encoding, alive = { ssh.connected }, open = { ssh.shell("xterm-256color", CONSOLE_COLUMNS, CONSOLE_ROWS) })
    return RouterOsSession(client, device, capabilities(device, dialect), ConsoleFilesSsh(ssh, ConsoleFiles(client, dialect, encoding)), schemaCache, scope = scope, web = web, native = native)
}

internal suspend fun understood(client: ConsoleClient, dialect: Dialect): Boolean = when (dialect) {
    // a router of 7.17 or later whose console missed a line is asked again: the classic dialect leaves its menus undescribed
    Dialect.Serialize -> identified(client) || answers { serializes(client) } && (1 until SERIALIZE_TRIES).any { identified(client) }
    Dialect.Classic -> answers { RouterOsVersion.parse(client.call("/system/resource/print").rows.firstOrNull()?.get("version").orEmpty())?.major in 6..7 }
}

private suspend fun identified(client: ConsoleClient) = answers { client.call("/system/identity/print").rows.isNotEmpty() }

private suspend fun answers(probe: suspend () -> Boolean) = try {
    probe()
} catch (e: ApiTrapException) {
    false
}

private suspend fun serializes(client: ConsoleClient) =
    RouterOsVersion.parse(client.call(listOf("/execute", "=script=:put [/system resource get version]")).done["ret"].orEmpty())?.let { it >= SERIALIZING } == true

// one line asks what readDevice asks in seven, so a slow router pays one line. The console has answered in the dialect of 7.17 by then,
// and a line it refuses or does not answer leaves the long way to readDevice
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
    return DeviceInfo(
        platform = Platform.RouterOs,
        identity = json["identity"]?.let(::text).orEmpty(),
        version = version,
        architecture = json["architecture"]?.let(::text).orEmpty(),
        board = json["board"]?.let(::text).orEmpty(),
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
        menuContents = dialect == Dialect.Serialize,
    )
}
