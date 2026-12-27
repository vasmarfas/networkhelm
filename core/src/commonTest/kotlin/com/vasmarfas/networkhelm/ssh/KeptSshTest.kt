package com.vasmarfas.networkhelm.ssh

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.LINK_LOST
import com.vasmarfas.networkhelm.model.LinkState
import com.vasmarfas.networkhelm.session.outliving
import com.vasmarfas.networkhelm.transport.ByteStream
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class KeptSshTest {

    // a host that keeps every login and drops its connection when told to
    private class Host(private val scope: TestScope) {
        val sessions = mutableListOf<Exec>()
        val ran = mutableListOf<String>()
        var logins = 0
        var refusal: Exception? = null

        suspend fun connect() = KeptSsh.open(scope.testScheduler.timeSource) {
            logins++
            refusal?.let { throw it }
            Exec(ran).also(sessions::add)
        }
    }

    private class Exec(private val ran: MutableList<String>) : SshSession {
        override var connected = true
        var closed = false

        override suspend fun exec(command: String): ExecResult {
            ran += command
            if (command == "cut") connected = false
            if (command == "cut" || command == "refused") throw DeviceException(if (connected) ErrorCategory.General else ErrorCategory.ConnectionLost, "$command by the host")
            return ExecResult(command, "", 0)
        }

        override suspend fun process(command: String) = object : ByteStream {
            override suspend fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (connected) return -1
                throw DeviceException(ErrorCategory.ConnectionLost, "session is down")
            }

            override suspend fun write(bytes: ByteArray) = Unit
            override fun close() = Unit
        }

        override suspend fun shell(term: String, columns: Int, rows: Int): ShellChannel = error("no shell")
        override suspend fun sftp(): SftpClient = error("no sftp")
        override suspend fun forward(host: String, port: Int): ByteStream = error("no forward")
        override fun close() {
            closed = true
        }
    }

    @Test
    fun theNextCallOpensALostConnectionAgain() = runTest {
        val host = Host(this)
        val ssh = host.connect()
        assertEquals("a", ssh.exec("a").output)
        host.sessions.single().connected = false
        assertEquals("b", ssh.exec("b").output)
        assertEquals("c", ssh.exec("c").output)
        assertEquals(2, host.logins)
        assertEquals(listOf(true, false), host.sessions.map { it.closed })
    }

    @Test
    fun aCommandCutOffFailsAndRunsNoSecondTime() = runTest {
        val host = Host(this)
        val ssh = host.connect()
        val lost = assertFailsWith<DeviceException> { ssh.exec("cut") }
        assertEquals(ErrorCategory.ConnectionLost to LINK_LOST, lost.category to lost.message)
        assertEquals("a", ssh.exec("a").output)
        assertEquals(listOf("cut", "a"), host.ran)
    }

    @Test
    fun aStreamCutOffFailsAndOneThatEndsDoesNot() = runTest {
        val host = Host(this)
        val ssh = host.connect()
        val stream = ssh.process("journalctl -f")
        assertEquals(-1, stream.read(ByteArray(1), 0, 1))
        host.sessions.single().connected = false
        assertEquals(LINK_LOST, assertFailsWith<DeviceException> { stream.read(ByteArray(1), 0, 1) }.message)
    }

    @Test
    fun aCommandTheHostRefusesIsNoLostConnection() = runTest {
        val host = Host(this)
        val ssh = host.connect()
        assertEquals("refused by the host", assertFailsWith<DeviceException> { ssh.exec("refused") }.message)
        assertTrue(ssh.connected)
        assertEquals(1, host.logins)
    }

    // the logins are spaced, and nobody but the state has to ask for them
    @Test
    fun whoeverWatchesTheStateHasTheConnectionOpenedAgain() = runTest {
        val host = Host(this)
        val ssh = host.connect()
        val states = mutableListOf<LinkState>()
        backgroundScope.launch { ssh.status.collect { states += it } }
        advanceTimeBy(5.minutes)
        assertEquals(1, host.logins)
        assertEquals(listOf(LinkState.Up), states)

        host.refusal = IllegalStateException("connect timed out")
        host.sessions.last().connected = false
        advanceTimeBy(10.minutes)
        assertEquals(listOf(LinkState.Up, LinkState.Reconnecting), states)
        assertTrue(host.logins in 15..25, "${host.logins} logins in ten minutes")
        assertEquals(LINK_LOST, assertFailsWith<DeviceException> { ssh.exec("a") }.message)
        assertTrue(host.ran.isEmpty())

        host.refusal = null
        advanceTimeBy(31.seconds)
        assertEquals(listOf(LinkState.Up, LinkState.Reconnecting, LinkState.Up), states)
        assertEquals("a", ssh.exec("a").output)
    }

    @Test
    fun aRefusedLoginEndsTheSession() = runTest {
        val host = Host(this)
        val ssh = host.connect()
        val states = mutableListOf<LinkState>()
        backgroundScope.launch { ssh.status.collect { states += it } }
        runCurrent()
        host.refusal = DeviceException(ErrorCategory.PermissionDenied, "Auth fail")
        host.sessions.last().connected = false
        advanceTimeBy(10.minutes)
        assertEquals(LinkState.Closed, states.last())
        assertEquals(2, host.logins)
        assertEquals("the session is closed", assertFailsWith<DeviceException> { ssh.exec("a") }.message)
        assertFalse(ssh.connected)
    }

    @Test
    fun aSessionClosedWhileItOpensAgainStaysClosed() = runTest {
        val sessions = mutableListOf<Exec>()
        val ssh = KeptSsh.open(testScheduler.timeSource) {
            if (sessions.isNotEmpty()) delay(5.seconds)
            Exec(mutableListOf()).also(sessions::add)
        }
        sessions.single().connected = false
        val call = async { runCatching { ssh.exec("a") } }
        runCurrent()
        ssh.close()
        assertEquals("the session is closed", call.await().exceptionOrNull()?.message)
        assertEquals(listOf(true, true), sessions.map { it.closed })
    }

    @Test
    fun aListGoesOnOnceTheConnectionIsBack() = runTest {
        val host = Host(this)
        val ssh = host.connect()
        var reads = 0
        val list = flow {
            reads++
            emit(ssh.exec("ip addr $reads").output)
            if (reads == 1) ssh.exec("cut")
            awaitCancellation()
        }
        assertEquals(listOf("ip addr 1", "ip addr 2"), list.outliving(ssh.status).take(2).toList())
        assertEquals(2, host.logins)

        // a failure of another kind ends the list, as does a session that does not come back by itself
        assertEquals("refused by the host", assertFailsWith<DeviceException> { flow { emit(ssh.exec("refused")) }.outliving(ssh.status).toList() }.message)
        assertEquals("cut by the host", assertFailsWith<DeviceException> { flow { emit(Exec(host.ran).exec("cut")) }.outliving(host.sessions.last().status).toList() }.message)
    }
}
