package com.vasmarfas.networkhelm.routeros.console

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.DeviceInfo
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.routeros.RouterOsSession
import com.vasmarfas.networkhelm.routeros.RouterOsVersion
import com.vasmarfas.networkhelm.routeros.api.ApiEncoding
import com.vasmarfas.networkhelm.routeros.schema.SchemaCache
import com.vasmarfas.networkhelm.session.NativeSide
import com.vasmarfas.networkhelm.session.Stage
import com.vasmarfas.networkhelm.session.TextStore
import com.vasmarfas.networkhelm.session.keep
import com.vasmarfas.networkhelm.session.peek
import com.vasmarfas.networkhelm.session.stage
import com.vasmarfas.networkhelm.ssh.SshSession
import com.vasmarfas.networkhelm.uidefs.WebAccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

@Serializable
private class KnownDevice(
    val build: String,
    val dialect: Dialect,
    val platform: Platform,
    val version: String,
    val architecture: String,
    val board: String,
    val packages: Set<String>,
    val policies: Set<String>,
    val mode: Map<String, String>,
    val id: String?,
    val at: Long = 0,
)

// the mark leaves out the mode of the device, so a login a day after the one over the console reads the device over the console again
private val KEPT = 1.days

private val knownJson = Json { ignoreUnknownKeys = true }

private suspend fun NativeSide.mark(port: Int) = open(port).let { objects ->
    try {
        objects.mark()
    } finally {
        objects.close()
    }
}

fun knownName(host: String, port: Int, user: String) = "known-${"$host:$port $user".hashCode().toUInt().toString(16)}.json"

// a router logged in before over its console gives the device of then while its build, packages and the rights of the user stay as they were
suspend fun connectRouterOsKnown(
    ssh: SshSession,
    known: TextStore,
    name: String,
    native: NativeSide,
    port: Int,
    scope: CoroutineScope,
    schemaCache: SchemaCache,
    encoding: ApiEncoding,
    web: WebAccess?,
    consoles: Int,
    clock: Clock = Clock.System,
): RouterOsSession? {
    // a store that cannot be read leaves the login to the console, as one that has nothing
    val saved = known.peek(name)?.let { text ->
        try {
            knownJson.decodeFromString(KnownDevice.serializer(), text)
        } catch (e: IllegalArgumentException) {
            // a file another version wrote is written again after the next login over the console
            null
        }
    } ?: return null
    val version = try {
        RouterOsVersion.parse(saved.version)
    } catch (e: NumberFormatException) {
        null
    } ?: return null
    if (saved.platform != Platform.RouterOs || version.major !in 6..7) return null
    val expected = if (version >= SERIALIZING) Dialect.Serialize else Dialect.Classic
    if (saved.dialect != expected) return null
    if (clock.now() - Instant.fromEpochMilliseconds(saved.at) >= KEPT) return null
    stage(Stage.Device)
    val mark = native.mark(port) ?: return null
    if (mark.build != saved.build) return null
    val device = DeviceInfo(saved.platform, mark.identity, saved.version, saved.architecture, saved.board, saved.packages, saved.policies, saved.mode, saved.id)
    return knownRouterOs(ssh, device, saved.dialect, scope, schemaCache, encoding, web, native, consoles).also {
        it.forgetLogin = { known.keep(name, "") }
    }
}

// the device a login over the console read, for the next login of the same router. The router asks for a new password through
// the console, so a login with an expired one goes through the console again, also after the user skipped the question
suspend fun rememberRouterOs(session: RouterOsSession, known: TextStore, name: String, native: NativeSide, port: Int, clock: Clock = Clock.System) {
    if (session.passwordExpired) return
    val mark = try {
        native.mark(port)
    } catch (e: DeviceException) {
        // a channel that went down leaves the device to the console of the next login
        null
    } ?: return
    val device = session.device
    val dialect = session.dialect ?: return
    val kept = KnownDevice(mark.build, dialect, device.platform, device.version, device.architecture, device.board, device.packages, device.policies, device.deviceMode, device.id, clock.now().toEpochMilliseconds())
    known.keep(name, knownJson.encodeToString(KnownDevice.serializer(), kept))
    session.forgetLogin = { known.keep(name, "") }
}
