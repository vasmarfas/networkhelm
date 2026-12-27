package com.vasmarfas.networkhelm.miknative

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.LINK_LOST
import com.vasmarfas.networkhelm.packs.PackNative
import com.vasmarfas.networkhelm.routeros.api.ApiEncoding
import com.vasmarfas.networkhelm.session.Backoff
import com.vasmarfas.networkhelm.session.NativeObjects
import com.vasmarfas.networkhelm.session.NativeSide
import com.vasmarfas.networkhelm.ssh.ExecResult
import com.vasmarfas.networkhelm.ssh.SftpClient
import com.vasmarfas.networkhelm.ssh.ShellChannel
import com.vasmarfas.networkhelm.ssh.SshLink
import com.vasmarfas.networkhelm.ssh.SshSession
import com.vasmarfas.networkhelm.transport.ByteStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.concurrent.Volatile
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

class NativeSsh private constructor(
    connection: NativeConnection,
    private val password: String,
    private val open: suspend () -> NativeConnection,
    private val backoff: Backoff,
    private val radius: Boolean,
) : SshSession {
    private class Link(val connection: NativeConnection) : SshLink() {
        override val connected get() = connection.alive
    }

    private val lock = Mutex()

    @Volatile
    private var link = Link(connection)

    @Volatile
    private var closed = false

    override suspend fun exec(command: String): ExecResult = throw unsupported("commands with an exit status")

    override suspend fun process(command: String): ByteStream = throw unsupported("processes")

    override suspend fun shell(term: String, columns: Int, rows: Int): ShellChannel {
        val link = live()
        return try {
            NativeTerminal.open(link, password, term, columns, rows)
        } catch (e: DeviceException) {
            // the console logs in once more, and a RADIUS server that allows the account one session refuses that login.
            // A refusal without words is the router giving no console, a refusal in words is the text of the router; the category stays
            if (!radius || e.category != ErrorCategory.PermissionDenied && e.category != ErrorCategory.General) throw e
            val words = if (e.category == ErrorCategory.PermissionDenied && e.message != NO_TELNET_RIGHT) "" else ": ${e.message}"
            throw DeviceException(e.category, "the console did not open$words. Over TCP 8291 the console logs in once more, and a RADIUS server that allows the account one session refuses that login. Allow the account two sessions or connect over the API or SSH", e)
        }
    }

    override suspend fun sftp(): SftpClient = NativeFiles(live())

    override suspend fun forward(host: String, port: Int): ByteStream = throw unsupported("tunnels")

    override val canForward = false

    override val macTransport = connection.macTransport

    override val fileStore = true

    override val connected get() = link.connected

    override val writeContext: SshLink? get() = link.takeIf { !closed && it.connected }

    // the windows go over the connection of the console as WinBox keeps one for everything, so the router computes one login; the console closes it
    fun side(port: Int? = null, direct: Boolean = false) = object : NativeSide {
        override val sessionPort = port
        override val directTcp = direct

        override suspend fun open(port: Int): NativeObjects {
            val owner = live()
            val objects = NativeObjectModel(owner, owned = false, directTcp = direct)
            return object : NativeObjects by objects {
                override suspend fun change(spec: PackNative, id: String?, values: Map<String, String?>) {
                    pinned(owner)
                    objects.change(spec, id, values)
                }
            }
        }
    }

    override fun close() {
        closed = true
        link.connection.close()
    }

    private suspend fun pinned(owner: NativeConnection): Boolean {
        val expected = currentCoroutineContext()[SshLink] ?: return false
        if (expected !== writeContext || owner !== link.connection) throw DeviceException(ErrorCategory.ConnectionLost, LINK_LOST)
        return true
    }

    private suspend fun live(): NativeConnection = lock.withLock {
        if (pinned(link.connection)) return@withLock link.connection
        if (!link.connected && !closed) {
            backoff.lost(DeviceException(ErrorCategory.ConnectionLost, "the router closed the connection"))
            link = try {
                Link(backoff.opening(open))
            } catch (e: CancellationException) {
                throw e
            } catch (e: DeviceException) {
                throw e
            } catch (e: Exception) {
                // a connection the network does not let through is the link lost for the console, the files and the windows alike
                throw DeviceException(ErrorCategory.ConnectionLost, LINK_LOST, e)
            }
        }
        if (closed) {
            link.connection.close()
            throw DeviceException(ErrorCategory.ConnectionLost, "the session is closed")
        }
        link.connection
    }

    private fun unsupported(what: String) = DeviceException(ErrorCategory.Unsupported, "the native channel has no $what")

    companion object {
        suspend fun open(open: suspend () -> NativeConnection, password: String, time: TimeSource = TimeSource.Monotonic, radius: Boolean = false): NativeSsh {
            // the console is the session itself, so after a reboot of the router it has to be back within half a minute;
            // only an open that got as far as the login costs the router anything
            val backoff = Backoff(time, 30.seconds) { it is DeviceException }
            return NativeSsh(backoff.opening(open), password, open, backoff, radius)
        }
    }
}

suspend fun connectNative(
    host: String,
    user: String,
    password: String,
    scope: CoroutineScope,
    port: Int = DEFAULT_PORT,
    via: RomonTarget? = null,
    radius: Boolean = false,
    encoding: ApiEncoding = ApiEncoding.Utf8,
): NativeSsh = NativeSsh.open(
    {
        val connection = NativeConnection.open(host, user, password, scope, port, radius, encoding)
        try {
            via?.let { connection.relay(it) }
        } catch (e: Exception) {
            connection.close()
            throw e
        }
        connection
    },
    via?.password ?: password,
    radius = radius,
)
