package com.vasmarfas.networkhelm.routeros.console

import com.vasmarfas.networkhelm.model.DeviceInfo
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.LinkState
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.packs.PackNative
import com.vasmarfas.networkhelm.routeros.api.ApiEncoding
import com.vasmarfas.networkhelm.routeros.schema.MemorySchemaCache
import com.vasmarfas.networkhelm.session.NativeObjects
import com.vasmarfas.networkhelm.session.NativeSide
import com.vasmarfas.networkhelm.session.RouterMark
import com.vasmarfas.networkhelm.session.Stage
import com.vasmarfas.networkhelm.session.Stages
import com.vasmarfas.networkhelm.session.TextStore
import com.vasmarfas.networkhelm.ssh.ExecResult
import com.vasmarfas.networkhelm.ssh.SftpClient
import com.vasmarfas.networkhelm.ssh.ShellChannel
import com.vasmarfas.networkhelm.ssh.SshSession
import com.vasmarfas.networkhelm.transport.ByteStream
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KnownDeviceTest {

    // the console of a known login opens only when a line is asked of it
    private class Ssh : SshSession {
        var shells = 0
        override var connected = true
        override suspend fun exec(command: String): ExecResult = error("no exec")
        override suspend fun process(command: String): ByteStream = error("no process")
        override suspend fun shell(term: String, columns: Int, rows: Int): ShellChannel {
            shells++
            error("no console")
        }
        override suspend fun sftp(): SftpClient = error("no sftp")
        override suspend fun forward(host: String, port: Int): ByteStream = error("no forward")
        override fun close() = Unit
    }

    private class Store : TextStore {
        val kept = HashMap<String, String>()
        override suspend fun read(name: String) = kept[name]
        override suspend fun write(name: String, text: String) {
            kept[name] = text
        }
    }

    private fun side(mark: RouterMark?) = NativeSide {
        object : NativeObjects {
            override suspend fun read(spec: PackNative, limit: Int?): List<Item>? = null
            override suspend fun mark() = mark
            override fun close() = Unit
        }
    }

    private val device = DeviceInfo(
        Platform.RouterOs, "CHR-local", "7.25", "x86_64", "CHR", setOf("routeros", "container"), setOf("read", "write", "policy"), mapOf("mode" to "advanced"), "id-1",
    )

    private suspend fun CoroutineScope.known(ssh: Ssh, store: Store, mark: RouterMark?) =
        connectRouterOsKnown(ssh, store, "k", side(mark), 8291, this, MemorySchemaCache(), ApiEncoding.Utf8, null, CONSOLES)

    @Test
    fun aKnownNativeSessionNoticesALostLinkBeforeOpeningAnyConsole() = runTest {
        val ssh = Ssh()
        val native = object : NativeSide by side(null) {
            override val sessionPort = 8291
        }
        val session = knownRouterOs(ssh, device, Dialect.Serialize, this, native = native)
        try {
            delay(1_100)
            assertEquals(LinkState.Up, session.link.first())
            ssh.connected = false
            delay(1_000)
            assertEquals(LinkState.Reconnecting, session.link.first())
            assertEquals(0, ssh.shells)
        } finally {
            session.close()
        }
    }

    @Test
    fun aRouterOfTheSameBuildGivesTheDeviceOfItsLastConsoleWithItsIdentityOfNow() = runTest {
        val ssh = Ssh()
        val store = Store()
        assertNull(known(ssh, store, RouterMark("build", "CHR-local")), "nothing is known before a login over the console")
        rememberRouterOs(knownRouterOs(ssh, device, Dialect.Serialize, this), store, "k", side(RouterMark("build", "CHR-local")), 8291)
        val seen = mutableListOf<Stage>()
        val session = assertNotNull(withContext(Stages { seen += it }) { known(ssh, store, RouterMark("build", "Renamed")) })
        assertEquals(listOf<Stage>(Stage.Device), seen)
        assertEquals("Renamed", session.device.identity)
        assertEquals(listOf("7.25", "x86_64", "CHR", "id-1"), listOf(session.device.version, session.device.architecture, session.device.board, session.device.id))
        assertEquals(device.packages, session.device.packages)
        assertEquals(device.policies, session.device.policies)
        assertEquals(device.deviceMode, session.device.deviceMode)
        assertTrue(session.capabilities.menuContents, "the dialect of 7.17 describes the menus")
        assertEquals(0, ssh.shells, "no console at the login")
    }

    @Test
    fun aForcedReloadMakesTheNextLoginCheckTheConsoleAgain() = runTest {
        val ssh = Ssh()
        val store = Store()
        val mark = RouterMark("build", "CHR-local")
        val first = knownRouterOs(ssh, device, Dialect.Serialize, this)
        rememberRouterOs(first, store, "k", side(mark), 8291)
        val quick = assertNotNull(known(ssh, store, mark))
        quick.forgetStructure()
        assertNull(known(ssh, store, mark))
        rememberRouterOs(first, store, "k", side(mark), 8291)
        first.forgetStructure()
        assertNull(known(ssh, store, mark))
    }

    @Test
    fun anotherBuildOrRightsOrNoMarkGoTheWayOfTheConsole() = runTest {
        val ssh = Ssh()
        val store = Store()
        val ap = DeviceInfo(Platform.RouterOs, "lab-ap", "7.12.1 (stable)", "arm", "cAP ac", setOf("routeros"), setOf("read"))
        rememberRouterOs(knownRouterOs(ssh, ap, Dialect.Classic, this), store, "k", side(RouterMark("build", "CHR-local")), 8291)
        assertNull(known(ssh, store, RouterMark("build with another package", "CHR-local")))
        assertNull(known(ssh, store, null), "a router that refuses a part of its mark")
        assertTrue("\"Classic\"" in store.kept.getValue("k"), "the classic dialect stays")
        assertTrue(assertNotNull(known(ssh, store, RouterMark("build", "CHR-local"))).capabilities.menuContents, "and describes the menus on RouterOS 7")
        store.kept["k"] = "{"
        assertNull(known(ssh, store, RouterMark("build", "CHR-local")), "a file that does not read")
    }

    @Test
    fun anIncompatibleSavedDialectIsProbedAgain() = runTest {
        val ssh = Ssh()
        val store = Store()
        val mark = RouterMark("build", "lab")
        rememberRouterOs(knownRouterOs(ssh, device, Dialect.Classic, this), store, "k", side(mark), 8291)
        assertNull(known(ssh, store, mark))
        rememberRouterOs(knownRouterOs(ssh, device, Dialect.Serialize, this), store, "k", side(mark), 8291)
        val saved = store.kept.getValue("k")
        for (version in listOf("7.12.1", "unknown", "799999999999.0")) {
            store.kept["k"] = saved.replace("7.25", version)
            assertNull(known(ssh, store, mark))
        }
    }

    @Test
    fun aDeviceKeptADayAgoIsReadOverTheConsoleAgainForTheModeTheMarkLeavesOut() = runTest {
        val ssh = Ssh()
        val store = Store()
        val kept = Instant.parse("2026-12-01T10:00:00Z")
        fun at(time: Instant) = object : Clock {
            override fun now() = time
        }
        val mark = RouterMark("build", "CHR-local")
        rememberRouterOs(knownRouterOs(ssh, device, Dialect.Serialize, this), store, "k", side(mark), 8291, at(kept))
        assertNotNull(connectRouterOsKnown(ssh, store, "k", side(mark), 8291, this, MemorySchemaCache(), ApiEncoding.Utf8, null, CONSOLES, at(kept + 23.hours)))
        assertNull(connectRouterOsKnown(ssh, store, "k", side(mark), 8291, this, MemorySchemaCache(), ApiEncoding.Utf8, null, CONSOLES, at(kept + 25.hours)))
    }
}
