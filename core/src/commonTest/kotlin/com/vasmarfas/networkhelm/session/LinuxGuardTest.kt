package com.vasmarfas.networkhelm.session

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.LINK_LOST
import com.vasmarfas.networkhelm.ssh.ExecResult
import com.vasmarfas.networkhelm.ssh.SftpClient
import com.vasmarfas.networkhelm.ssh.ShellChannel
import com.vasmarfas.networkhelm.ssh.SshSession
import com.vasmarfas.networkhelm.transport.ByteStream
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class LinuxGuardTest {

    // a host whose session may end with the change, as one that sends its answers into a new tunnel does
    private class Cut(private val end: ExecResult = ExecResult("", "", 0), private val result: ExecResult = ExecResult("", "", 0)) : SshSession {
        val ran = mutableListOf<String>()
        var alive = true

        override suspend fun exec(command: String): ExecResult {
            if (!alive) throw IllegalStateException("session is down")
            ran += command
            return when {
                command == "id -u" -> ExecResult("0\n", "", 0)
                command.startsWith("B=\$(mktemp") -> ExecResult("4242 /tmp/networkhelm-vpn.Ab12Cd\n", "", 0)
                command.startsWith("B=") -> result
                command.startsWith("kill") -> end
                else -> ExecResult("", "", 0)
            }
        }

        override suspend fun process(command: String): ByteStream = error("no process")
        override suspend fun shell(term: String, columns: Int, rows: Int): ShellChannel = error("no shell")
        override suspend fun sftp(): SftpClient = error("no sftp")
        override suspend fun forward(host: String, port: Int): ByteStream = error("no forward")
        override fun close() = Unit
    }

    @Test
    fun aChangeThatCutsTheSessionTellsThatTheHostPutsItBackItself() = runTest {
        val host = Cut()
        val guard = LinuxGuard(host, Root(host, null), null)
        val failed = assertFailsWith<DeviceException> {
            guard.guarded(LinuxGuard.Backup("vpn", "cp -a /etc/wireguard \"\$B/wg\"", "cp -a \"\$1/wg\" /etc")) {
                host.alive = false
                throw IllegalStateException("session is down")
            }
        }
        assertEquals(ErrorCategory.ConnectionLost, failed.category)
        assertEquals("the host stopped answering. Check the rollback after 60 s", failed.message)
        assertTrue(host.ran.none { it.startsWith("kill") }, "${host.ran}")
    }

    @Test
    fun aConnectionThatIsBackBeforeTheHostIsLetTheChangeBeTakenBackAtOnce() = runTest {
        val host = Cut()
        val failed = assertFailsWith<DeviceException> {
            LinuxGuard(host, Root(host, null), null).guarded(LinuxGuard.Backup("vpn", "true", "tailscale down")) { throw DeviceException(ErrorCategory.ConnectionLost, LINK_LOST) }
        }
        assertEquals("the connection was lost during the change: what the host had is back", failed.message)
        assertTrue(host.ran.last().startsWith("kill 4242"), "${host.ran}")
    }

    @Test
    fun aRestoreThatFailsIsToldWithThePlaceOfTheCopy() = runTest {
        val host = Cut(ExecResult("", "cp: cannot stat\n", 1))
        val files = LinuxGuard.Backup("vpn", "cp -a /etc/wireguard \"\$B/wg\"", "cp -a \"\$1/wg\" /etc")
        val failed = assertFailsWith<DeviceException> { LinuxGuard(host, Root(host, null), null).guarded(files) { throw IllegalStateException("wg-quick failed") } }
        assertEquals("the host did not put back what it had before the change and keeps it in /tmp/networkhelm-vpn.Ab12Cd: wg-quick failed\ncp: cannot stat", failed.message)

        // the change made no network, so there is none to take away
        val undone = LinuxGuard.Backup("vpn", "true", "docker network rm rdtest")
        assertEquals("no such driver", assertFailsWith<IllegalStateException> { LinuxGuard(host, Root(host, null), null).guarded(undone) { throw IllegalStateException("no such driver") } }.message)
    }

    @Test
    fun aChangeTheHostTookBackUnderWayIsNoSuccess() = runTest {
        val host = Cut(ExecResult("", "rm: cannot remove '/tmp/networkhelm-vpn.Ab12Cd/armed'\n", 1), ExecResult("restored\n", "", 0))
        val failed = assertFailsWith<DeviceException> { LinuxGuard(host, Root(host, null), null).guarded(LinuxGuard.Backup("vpn", "true", "tailscale down"), 90) { } }
        assertEquals("the change took longer than 90 s, and the host put back what it had", failed.message)
    }

    @Test
    fun aMissingMarkerDoesNotConfirmTheRollback() = runTest {
        val host = Cut(ExecResult("", "", 75))
        val failed = assertFailsWith<DeviceException> {
            LinuxGuard(host, Root(host, null), null).guarded(LinuxGuard.Backup("vpn", "true", "tailscale down")) {
                throw DeviceException(ErrorCategory.ConnectionLost, LINK_LOST)
            }
        }
        assertEquals("rollback not confirmed. Check /tmp/networkhelm-vpn.Ab12Cd on the host", failed.message)
    }
}
