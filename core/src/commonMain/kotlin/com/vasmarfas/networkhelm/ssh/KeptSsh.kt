package com.vasmarfas.networkhelm.ssh

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.LINK_LOST
import com.vasmarfas.networkhelm.model.LinkState
import com.vasmarfas.networkhelm.session.Backoff
import com.vasmarfas.networkhelm.transport.ByteStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.concurrent.Volatile
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

// a session whose connection is opened again after a loss. What ran over the lost one fails: only its caller knows whether it may run twice
class KeptSsh private constructor(first: SshSession, private val backoff: Backoff, private val open: suspend () -> SshSession) : SshSession {
    private val lock = Mutex()
    private val state = MutableStateFlow(LinkState.Up)

    @Volatile
    private var session = first

    override val connected get() = state.value != LinkState.Closed && session.connected

    // a window whose read has failed asks no more, so whoever watches the state has the connection opened again
    override val status: Flow<LinkState> = channelFlow {
        launch { state.collect(::send) }
        while (state.value != LinkState.Closed) {
            try {
                live()
            } catch (e: DeviceException) {
                // the state tells it, and the backoff spaces the logins
            }
            delay(1.seconds)
        }
    }

    override suspend fun exec(command: String): ExecResult = over { it.exec(command) }

    override suspend fun exec(command: String, input: String): ExecResult = over { it.exec(command, input) }

    override suspend fun process(command: String): ByteStream = over { ssh ->
        val stream = ssh.process(command)
        object : ByteStream by stream {
            override suspend fun read(buffer: ByteArray, offset: Int, length: Int) = telling(ssh) { stream.read(buffer, offset, length) }

            override suspend fun write(bytes: ByteArray) = telling(ssh) { stream.write(bytes) }
        }
    }

    override suspend fun shell(term: String, columns: Int, rows: Int): ShellChannel = over { it.shell(term, columns, rows) }

    override suspend fun sftp(): SftpClient = over { it.sftp() }

    override suspend fun forward(host: String, port: Int): ByteStream = over { it.forward(host, port) }

    override fun close() {
        state.value = LinkState.Closed
        session.close()
    }

    private suspend fun <T> over(call: suspend (SshSession) -> T): T = live().let { ssh -> telling(ssh) { call(ssh) } }

    private suspend fun <T> telling(ssh: SshSession, call: suspend () -> T): T = try {
        call()
    } catch (e: DeviceException) {
        if (ssh.connected) throw e
        if (ssh === session) turn(LinkState.Reconnecting)
        throw DeviceException(ErrorCategory.ConnectionLost, LINK_LOST, e)
    }

    private suspend fun live(): SshSession = lock.withLock {
        if (state.value != LinkState.Closed && !session.connected) {
            turn(LinkState.Reconnecting)
            backoff.lost(DeviceException(ErrorCategory.ConnectionLost, "the host closed the connection"))
            val next = try {
                backoff.opening(open)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // a refused login does not change by itself, and every failed one lands in the log of the host
                if (e is DeviceException && e.category == ErrorCategory.PermissionDenied) {
                    turn(LinkState.Closed)
                    throw e
                }
                throw DeviceException(ErrorCategory.ConnectionLost, LINK_LOST, e)
            }
            session.close()
            session = next
            turn(LinkState.Up)
        }
        if (state.value == LinkState.Closed) {
            session.close()
            throw DeviceException(ErrorCategory.ConnectionLost, "the session is closed")
        }
        session
    }

    private fun turn(to: LinkState) = state.update { if (it == LinkState.Closed) it else to }

    companion object {
        suspend fun open(time: TimeSource = TimeSource.Monotonic, open: suspend () -> SshSession): KeptSsh {
            val backoff = Backoff(time, 30.seconds)
            return KeptSsh(backoff.opening(open), backoff, open)
        }
    }
}
