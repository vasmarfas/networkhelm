package com.vasmarfas.networkhelm.miknative

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.DeviceInfo
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.routeros.RouterOsSession
import com.vasmarfas.networkhelm.routeros.api.ApiEncoding
import com.vasmarfas.networkhelm.routeros.console.CONSOLES
import com.vasmarfas.networkhelm.routeros.console.connectRouterOsConsole
import com.vasmarfas.networkhelm.routeros.console.connectRouterOsKnown
import com.vasmarfas.networkhelm.routeros.console.knownName
import com.vasmarfas.networkhelm.routeros.console.rememberRouterOs
import com.vasmarfas.networkhelm.routeros.schema.MemorySchemaCache
import com.vasmarfas.networkhelm.routeros.schema.SchemaCache
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.session.NativeSide
import com.vasmarfas.networkhelm.session.SshHostSession
import com.vasmarfas.networkhelm.session.Stage
import com.vasmarfas.networkhelm.session.TextStore
import com.vasmarfas.networkhelm.session.stage
import com.vasmarfas.networkhelm.ssh.Jump
import com.vasmarfas.networkhelm.ssh.SshSession
import com.vasmarfas.networkhelm.transport.openTcp
import com.vasmarfas.networkhelm.uidefs.WebAccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

// known is where the device of a login over the console waits for the next login. With via the host is the RoMON agent,
// and the session is that of the router behind it
suspend fun connectNativeHost(
    host: String,
    port: Int,
    user: String,
    password: String,
    encoding: ApiEncoding,
    scope: CoroutineScope,
    radius: Boolean = false,
    schemaCache: SchemaCache = MemorySchemaCache(),
    known: TextStore? = null,
    via: RomonTarget? = null,
): DeviceSession {
    stage(Stage.LoggingIn)
    val native = connectNative(host, user, password, scope, port, via, radius, encoding)
    val direct = host != Jump.LOOPBACK && via == null
    val side = native.side(port, direct)
    val web = WebAccess(host) { webPort -> openTcp(host, webPort) }.takeIf { direct }
    // one console for an account of RADIUS, so that it takes two sessions of the server with the login of the windows
    val consoles = if (radius) 1 else CONSOLES
    val name = knownName(host, port, user)
    // a router behind another one comes at a port of the tunnel that changes with every login
    val kept = known?.takeIf { direct }
    if (kept != null) {
        val session = try {
            connectRouterOsKnown(native, kept, name, side, port, scope, schemaCache, encoding, web, consoles)
        } catch (e: DeviceException) {
            // a known router the quick login fails on logs in over the console, as at the first login; a lost link fails the console as well
            if (e.category == ErrorCategory.ConnectionLost) {
                native.close()
                throw e
            }
            null
        } catch (e: Exception) {
            native.close()
            throw e
        }
        if (session != null) return session
    }
    val session = consoleHost(native, via?.user ?: user, encoding, scope, DeviceInfo(Platform.Ssh, "RouterOS", "TCP 8291", "", "", emptySet(), setOf("read", "write")), schemaCache, web, side, consoles)
    if (kept != null && session is RouterOsSession) scope.launch { rememberRouterOs(session, kept, name, side, port) }
    return session
}

suspend fun connectNativeHost(host: String, port: Int, user: String, password: String, scope: CoroutineScope): DeviceSession =
    connectNativeHost(host, port, user, password, ApiEncoding.Utf8, scope)

suspend fun consoleHost(
    ssh: SshSession,
    user: String,
    encoding: ApiEncoding,
    scope: CoroutineScope,
    fallback: DeviceInfo,
    schemaCache: SchemaCache = MemorySchemaCache(),
    web: WebAccess? = null,
    native: NativeSide? = null,
    consoles: Int = CONSOLES,
): DeviceSession {
    return try {
        connectRouterOsConsole(ssh, user, scope, schemaCache, encoding = encoding, web = web, native = native, consoles = consoles) ?: SshHostSession(ssh, fallback)
    } catch (e: Exception) {
        ssh.close()
        throw e
    }
}
