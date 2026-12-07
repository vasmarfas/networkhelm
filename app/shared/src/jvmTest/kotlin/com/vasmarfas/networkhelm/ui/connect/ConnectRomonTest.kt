package com.vasmarfas.networkhelm.ui.connect

import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.vasmarfas.networkhelm.app.Access
import com.vasmarfas.networkhelm.app.MemorySecrets
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.app.SavedRouter
import com.vasmarfas.networkhelm.app.SavedRouters
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.app.passwordKey
import com.vasmarfas.networkhelm.model.Capabilities
import com.vasmarfas.networkhelm.model.DeviceInfo
import com.vasmarfas.networkhelm.model.Filter
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.model.SafeModeKind
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.session.SafeMode
import com.vasmarfas.networkhelm.ssh.SshSession
import com.vasmarfas.networkhelm.transport.MemoryTrustStore
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ConnectRomonTest {

    private class Router(identity: String, private val found: List<Item> = emptyList(), version: String = "7.26") : DeviceSession {
        val ran = mutableListOf<String>()
        var closed = false
        override val device = DeviceInfo(Platform.RouterOs, identity, version, "x86_64", "CHR", setOf("routeros"), setOf("read", "write"))
        override val capabilities = Capabilities(true, true, true, SafeModeKind.ApiSession, terminal = false, files = false, export = true)
        override suspend fun describe(path: MenuPath): MenuSchema = error("not used")
        override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> = emptyFlow()
        override suspend fun get(path: MenuPath, id: String?, properties: List<String>?): Item? = null
        override suspend fun count(path: MenuPath, filter: Filter?) = 0
        override suspend fun add(path: MenuPath, values: Map<String, String>) = error("not used")
        override suspend fun set(path: MenuPath, id: String?, changes: Map<String, String?>) = Unit
        override suspend fun remove(path: MenuPath, ids: List<String>) = Unit
        override suspend fun move(path: MenuPath, ids: List<String>, before: String?) = Unit
        override fun run(path: MenuPath, command: String, arguments: Map<String, String>): Flow<Item> {
            ran += "$path/$command $arguments"
            return found.asFlow()
        }
        override suspend fun export(path: MenuPath) = ""
        override val safeMode: SafeMode? = null
        override val ssh: SshSession? = null
        override fun close() {
            closed = true
        }
    }

    private fun SkikoComposeUiTest.picture(name: String) {
        val directory = File("build/screenshots").also { it.mkdirs() }
        ImageIO.write(captureToImage().toAwtImage(), "png", File(directory, "$name.png"))
    }

    @Test
    fun aRouterTheAgentFindsIsReachedThroughPort8291OfTheAgentAndSavedWithIt() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        val secrets = MemorySecrets()
        runBlocking {
            saved.save(SavedRouter("192.0.2.31:8292", "rd-test", Access.Tcp8291, comment = "CHR"))
            saved.save(SavedRouter("192.0.2.40", "rd-test", Access.Ssh))
            secrets.put(passwordKey("192.0.2.31:8292", "rd-test"), "rd-test-agent")
        }
        val agent = Router("rd-test-agent", listOf(Item("", mapOf("address" to "00:00:5E:00:53:A3", "identity" to "rd-test-b", "version" to "7.26", "board" to "CHR"))))
        var agentLogin = emptyList<Any>()
        var romonLogin = emptyList<Any>()
        val services = Services(
            storage,
            MemoryTrustStore(),
            null,
            secrets,
            connectMacTelnet = { _, _, _, _, _, _, _ -> error("not over MAC-Telnet") },
            connectTcp8291 = { host, port, user, pass, _, _, _ ->
                agentLogin = listOf(host, port, user, pass)
                agent
            },
            connectRomon = { host, port, user, pass, target, _, _ ->
                romonLogin = listOf(host, port, user, pass, target.id, target.user, target.password)
                Router("rd-test-b")
            },
        )
        var opened = false
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, saved, rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> opened = true } } }
        onNodeWithTag("address").performTextInput("02:00:00:00:00:01")
        waitUntil { onAllNodes(hasText("MAC-Telnet (UDP 20561)")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("via").performClick()
        // a Linux host is a hop of ProxyJump only
        onNodeWithText("192.0.2.40, ProxyJump (ssh -J)").assertExists()
        assertTrue(onAllNodes(hasText("192.0.2.40, RoMON agent")).fetchSemanticsNodes().isEmpty())
        onNodeWithText("192.0.2.31:8292, RoMON agent").performClick()
        val tcp8291 = hasText("TCP 8291 (WinBox port)") and hasAnyAncestor(hasTestTag("protocol"))
        onNode(tcp8291).assertExists()
        onNodeWithTag("port").assertDoesNotExist()
        onNodeWithTag("radius").assertDoesNotExist()

        onNodeWithTag("romon-find").performClick()
        waitUntil(timeoutMillis = 5_000) { agent.closed && onAllNodes(hasTestTag("romon-found")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(listOf<Any>("192.0.2.31", 8292, "rd-test", "rd-test-agent"), agentLogin)
        assertEquals(listOf("tool/romon/discover {duration=5s}"), agent.ran)
        onNodeWithTag("romon-found").performClick()
        onNodeWithTag("address").assertTextEquals("00:00:5E:00:53:A3")
        onNode(tcp8291).assertExists()
        onNodeWithTag("user").performTextClearance()
        onNodeWithTag("user").performTextInput("rd-test")
        onNodeWithTag("password").performTextInput("rd-test-target")
        picture("connect-romon")

        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 5_000) { saved.routers.value.size == 3 }
        assertEquals(SavedRouter("00:00:5E:00:53:A3", "rd-test", Access.Tcp8291, via = "192.0.2.31:8292", romon = true), saved.routers.value.single { it.romon })
        onNodeWithText("Connect").performClick()
        waitUntil(timeoutMillis = 5_000) { opened }
        assertEquals(listOf<Any>("192.0.2.31", 8292, "rd-test", "rd-test-agent", "00:00:5E:00:53:A3", "rd-test", "rd-test-target"), romonLogin)
    }

    @Test
    fun anAgentOnRouterOs6IsAskedNothingAndFindSaysTheIdIsTyped() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        val secrets = MemorySecrets()
        runBlocking {
            saved.save(SavedRouter("192.0.2.32", "rd-test", Access.Tcp8291))
            secrets.put(passwordKey("192.0.2.32", "rd-test"), "rd-test-agent")
        }
        val agent = Router("rd-test-six", version = "6.49.23 (stable)")
        val services = Services(
            storage,
            MemoryTrustStore(),
            null,
            secrets,
            connectMacTelnet = { _, _, _, _, _, _, _ -> error("not over MAC-Telnet") },
            connectTcp8291 = { _, _, _, _, _, _, _ -> agent },
            connectRomon = { _, _, _, _, _, _, _ -> error("no login while finding") },
        )
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, saved, rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } } }
        onNodeWithTag("address").performTextInput("02:00:00:00:00:02")
        waitUntil { onAllNodes(hasText("MAC-Telnet (UDP 20561)")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("via").performClick()
        onNodeWithText("192.0.2.32, RoMON agent").performClick()
        onNodeWithTag("romon-find").performClick()
        waitUntil(timeoutMillis = 5_000) { agent.closed && onAllNodes(hasText("Find needs RouterOS 7 on the agent", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(emptyList<String>(), agent.ran)
        assertTrue(onAllNodes(hasTestTag("romon-found")).fetchSemanticsNodes().isEmpty())
        assertTrue(onAllNodes(hasText("Nothing found", substring = true)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun aSavedRouterBehindAnAgentOpensThroughItWithBothPasswords() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        val secrets = MemorySecrets()
        runBlocking {
            saved.save(SavedRouter("192.0.2.31", "rd-test", Access.ApiSsl))
            saved.save(SavedRouter("0:0:5e:0:53:a4", "admin", Access.Tcp8291, via = "192.0.2.31", romon = true))
            secrets.put(passwordKey("192.0.2.31", "rd-test"), "rd-test-agent")
            secrets.put(passwordKey("0:0:5e:0:53:a4", "admin"), "rd-test-target")
        }
        var romonLogin = emptyList<Any>()
        val services = Services(
            storage,
            MemoryTrustStore(),
            null,
            secrets,
            connectTcp8291 = { _, _, _, _, _, _, _ -> error("not over port 8291 of the router") },
            connectRomon = { host, port, user, pass, target, _, _ ->
                romonLogin = listOf(host, port, user, pass, target.id, target.user, target.password)
                Router("rd-test-c")
            },
        )
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, saved, rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } } }
        val row = hasText("0:0:5e:0:53:a4") and hasAnyAncestor(hasTestTag("table"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
        onNode(row).performMouseInput { doubleClick() }
        waitUntil(timeoutMillis = 5_000) { romonLogin.isNotEmpty() }
        // an agent saved for the API is reached on its port 8291, the RoMON id is written as RouterOS takes it
        assertEquals(listOf<Any>("192.0.2.31", 8291, "rd-test", "rd-test-agent", "00:00:5e:00:53:a4", "admin", "rd-test-target"), romonLogin)
        onNodeWithText("192.0.2.31, RoMON agent").assertExists()
    }
}
