package com.vasmarfas.networkhelm.ui.main

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.demo.demoHosts
import com.vasmarfas.networkhelm.demo.demoRouter
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Filter
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.packs.MenuEntry
import com.vasmarfas.networkhelm.packs.bundledPacks
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

// the tracked connections of the demo host; pictures of the windows go to build/screenshots, to look at
@OptIn(ExperimentalTestApi::class)
class LinuxFirewallWindowsTest {

    private fun SkikoComposeUiTest.picture(name: String) {
        val directory = File("build/screenshots").also { it.mkdirs() }
        ImageIO.write(captureToImage().toAwtImage(), "png", File(directory, "$name.png"))
    }

    private fun SkikoComposeUiTest.shown(text: String) =
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    private fun SkikoComposeUiTest.typed(field: String) = onAllNodes(hasAnyAncestor(hasTestTag("field-$field")) and SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText))
        .fetchSemanticsNodes().map { it.config.getOrNull(SemanticsProperties.EditableText)?.text }

    private fun SkikoComposeUiTest.connections(shows: String = "sshd (4402)", session: (DeviceSession) -> DeviceSession = { it }) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val demo = assertNotNull(demoRouter(demoHosts.getValue(Platform.Ssh)))
        val tab = RouterTab(session(demo), "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Firewall", "firewall"))
        shown("Connections")
        onAllNodesWithText("Connections").onLast().performClick()
        shown(shows)
    }

    @Test
    fun theConnectionsAreFilteredByTheirDirection() = runDesktopComposeUiTest(1600, 800) {
        connections()
        picture("linux-connections")
        onNodeWithTag("quick").performClick()
        onAllNodesWithText("out").onLast().performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("sshd (4402)")).fetchSemanticsNodes().isEmpty() }
        onNodeWithText("rsync (20117)").assertExists()
        assertEquals(2, onAllNodesWithText("tailscaled (1102)").fetchSemanticsNodes().size)
        picture("linux-connections-out")
    }

    // the kernels of Alpine and Fedora list no connections in /proc, so nothing can be read before conntrack is there
    @Test
    fun conntrackIsInstalledFromTheListThatNeedsIt() = runDesktopComposeUiTest(1600, 800) {
        connections("this needs conntrack") { demo ->
            object : DeviceSession by demo {
                private val table = MenuPath.parse("firewall/connection")
                private var installed = false

                override suspend fun describe(path: MenuPath): MenuSchema {
                    val schema = demo.describe(path)
                    return if (path == table) MenuSchema(path, schema.kind, schema.children, schema.commands + "install", schema.arguments) else schema
                }

                override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> = flow {
                    if (path == table && !installed) throw DeviceException(ErrorCategory.Unsupported, "this needs conntrack, which the host lacks: the button Install conntrack adds it")
                    emitAll(demo.watch(path, filter, properties))
                }

                override fun run(path: MenuPath, command: String, arguments: Map<String, String>): Flow<Item> = flow {
                    installed = command == "install"
                    emit(Item("", mapOf("output" to "Setting up conntrack")))
                }
            }
        }
        onNodeWithText("Remove").assertDoesNotExist()
        onNodeWithText("Install conntrack").performClick()
        onAllNodesWithText("Install conntrack").onLast().performClick()
        shown("Setting up conntrack")
        shown("sshd (4402)")
    }

    @Test
    fun aConnectionFillsARuleOfUfw() = runDesktopComposeUiTest(1600, 800) {
        connections()
        onNodeWithText("198.51.100.77").performMouseInput { rightClick() }
        shown("New UFW Rule")
        picture("linux-connection-menu")
        onNodeWithText("New UFW Rule").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("field-to-port")).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        picture("linux-connection-rule")
        assertEquals(listOf<String?>("443"), typed("to-port"))
        assertEquals(listOf<String?>("198.51.100.77"), typed("from"))
        onNode(hasText("tcp") and hasAnyAncestor(hasTestTag("field-protocol"))).assertExists()
    }

    @Test
    fun theFormOfAConnectionAndTheSettingsOfTheKernel() = runDesktopComposeUiTest(1600, 1000) {
        connections()
        onNodeWithText("10.8.0.2").performMouseInput { doubleClick() }
        shown("Connection <10.8.0.2->192.168.10.5>")
        waitForIdle()
        picture("linux-connection")
        // in the table and in the form
        assertEquals(2, onAllNodesWithText("0x10").fetchSemanticsNodes().size)
        onNodeWithText("Statistics").performClick()
        waitForIdle()
        picture("linux-connection-statistics")
        onAllNodesWithText("Tracking").onLast().performClick()
        shown("Hash Buckets")
        waitForIdle()
        picture("linux-tracking")
        assertEquals(listOf<String?>("262144"), typed("max-entries"))
    }
}
