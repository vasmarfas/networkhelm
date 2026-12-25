package com.vasmarfas.networkhelm.miknative

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.DeviceInfo
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.routeros.RouterOsSession
import com.vasmarfas.networkhelm.routeros.api.ApiEncoding
import com.vasmarfas.networkhelm.routeros.console.CONSOLES
import com.vasmarfas.networkhelm.routeros.console.connectRouterOsKnown
import com.vasmarfas.networkhelm.routeros.console.knownName
import com.vasmarfas.networkhelm.routeros.console.rememberRouterOs
import com.vasmarfas.networkhelm.routeros.schema.MemorySchemaCache
import com.vasmarfas.networkhelm.routeros.schema.SchemaCache
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.session.Stage
import com.vasmarfas.networkhelm.session.TextStore
import com.vasmarfas.networkhelm.session.stage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

// the stream of port 8291 first; a router that does not answer it keeps the console of MAC-Telnet
suspend fun connectMacTelnetHost(
    destination: MacAddress,
    user: String,
    password: String,
    link: MacBroadcastInterface,
    encoding: ApiEncoding,
    scope: CoroutineScope,
    schemaCache: SchemaCache = MemorySchemaCache(),
    radius: Boolean = false,
    known: TextStore? = null,
): DeviceSession {
    stage(Stage.LoggingIn)
    fun info(product: String) = DeviceInfo(Platform.Ssh, destination.format(), product, "", "", emptySet(), setOf("read", "write"))
    // every console logs in again, so an account of RADIUS keeps one, as over TCP 8291
    val consoles = if (radius) 1 else CONSOLES
    val connect: suspend () -> NativeConnection = { connectMacNative(destination, user, password, scope, link.mac, destinationAddress = link.broadcast, radius = radius, encoding = encoding) }
    val stream = try {
        NativeSsh.open(connect, password, radius = radius)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }
    if (stream != null) {
        // the windows go over the stream itself, whatever port the service of WinBox has on the router
        val side = stream.side(DEFAULT_PORT)
        val name = knownName(destination.format(), 0, user)
        if (known != null) {
            val session = try {
                connectRouterOsKnown(stream, known, name, side, DEFAULT_PORT, scope, schemaCache, encoding, null, consoles)
            } catch (e: DeviceException) {
                // a known router the quick login fails on logs in over the console, as at the first login; a lost link fails the console as well
                if (e.category == ErrorCategory.ConnectionLost) {
                    stream.close()
                    throw e
                }
                null
            } catch (e: Exception) {
                stream.close()
                throw e
            }
            if (session != null) return session
        }
        val session = consoleHost(stream, user, encoding, scope, info("RouterOS (MAC)"), schemaCache, native = side, consoles = consoles)
        if (known != null && session is RouterOsSession) scope.launch { rememberRouterOs(session, known, name, side, DEFAULT_PORT) }
        return session
    }
    val ssh = connectMacTelnet(destination, user, password, scope, link.mac, destinationAddress = link.broadcast, terminalType = "xterm-256color", radius = radius)
    return consoleHost(ssh, user, encoding, scope, info("RouterOS (MAC-Telnet)"), schemaCache, consoles = consoles)
}

