package com.vasmarfas.networkhelm.ui.main

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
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
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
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
import com.vasmarfas.networkhelm.session.ConnectionPage
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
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

    private fun SkikoComposeUiTest.connections(shows: String = "sshd (4402)", owner: LifecycleOwner? = null, session: (DeviceSession) -> DeviceSession = { it }) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val demo = assertNotNull(demoRouter(demoHosts.getValue(Platform.Ssh)))
        val tab = RouterTab(session(demo), "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides (owner ?: LocalLifecycleOwner.current)) {
                NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) }
            }
        }
        tab.open(MenuEntry("Firewall", "firewall"))
        shown("Connections")
        onAllNodesWithText("Connections").onLast().performClick()
        shown(shows)
    }

    @Test
    fun pagingAndSearchingAskTheHostForTheChosenPage() = runDesktopComposeUiTest(1600, 800) {
        connections("192.0.2.10") { demo ->
            object : DeviceSession by demo {
                override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> = flow {
                    if (path != MenuPath.parse("firewall/connection")) {
                        emitAll(demo.watch(path, filter, properties))
                        return@flow
                    }
                    val address = when (filter) {
                        null -> "192.0.2.10"
                        Filter.Equals(".connection-page", "1 ") -> "192.0.2.11"
                        Filter.Equals(".connection-page", "0 tcp") -> "192.0.2.12"
                        Filter.Equals(".connection-page", "0 udp") -> "192.0.2.13"
                        else -> error("unexpected filter $filter")
                    }
                    emit(ListEvent.Snapshot(listOf(Item(address, mapOf("src-address" to address))), total = 190469))
                }
            }
        }
        onNodeWithTag("connections-next").performClick()
        shown("192.0.2.11")
        onNodeWithText("4097-8192 / 190469").assertExists()
        picture("linux-connections-page")
        onNodeWithTag("connections-search").performTextReplacement("tcp")
        onNodeWithTag("connections-submit").performClick()
        shown("192.0.2.12")
        onNodeWithTag("connections-search").performClick().performTextReplacement("udp")
        onNodeWithTag("connections-search").performKeyInput { pressKey(Key.Enter) }
        shown("192.0.2.13")
    }

    @Test
    fun pausingAndLeavingTheAppStopTheConnectionDump() = runDesktopComposeUiTest(1600, 800) {
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        }
        val reads = AtomicInteger()
        val stopped = AtomicInteger()
        connections("192.0.2.11", owner) { demo ->
            object : DeviceSession by demo {
                override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> {
                    if (path != ConnectionPage.path) return demo.watch(path, filter, properties)
                    return flow {
                        val address = "192.0.2.${10 + reads.incrementAndGet()}"
                        try {
                            emit(ListEvent.Snapshot(listOf(Item(address, mapOf("src-address" to address))), total = 190469))
                            awaitCancellation()
                        } finally {
                            stopped.incrementAndGet()
                        }
                    }
                }
            }
        }
        onNodeWithText("Live").performClick()
        waitUntil(timeoutMillis = 5_000) { stopped.get() == 1 }
        onNodeWithText("192.0.2.11").assertExists()
        onNodeWithTag("connections-next").performClick()
        shown("192.0.2.12")
        waitUntil(timeoutMillis = 5_000) { stopped.get() == 2 }
        onNodeWithText("Paused").performClick()
        shown("192.0.2.13")
        owner.lifecycle.currentState = Lifecycle.State.CREATED
        waitUntil(timeoutMillis = 5_000) { stopped.get() == 3 }
        onNodeWithText("192.0.2.13").assertExists()
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        shown("192.0.2.14")
    }

    @Test
    fun aConnectionThatDisappearedDuringConfirmationIsNotRemoved() = runDesktopComposeUiTest(1600, 800) {
        fun snapshot(address: String) = ListEvent.Snapshot(listOf(Item(address, mapOf("src-address" to address))))
        val rows = MutableStateFlow(snapshot("192.0.2.10"))
        val removed = mutableListOf<List<String>>()
        connections("192.0.2.10") { demo ->
            object : DeviceSession by demo {
                override suspend fun describe(path: MenuPath): MenuSchema {
                    val schema = demo.describe(path)
                    return if (path == ConnectionPage.path) MenuSchema(path, schema.kind, schema.children, schema.commands + "remove", schema.arguments) else schema
                }

                override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?) =
                    if (path == ConnectionPage.path) rows else demo.watch(path, filter, properties)

                override suspend fun remove(path: MenuPath, ids: List<String>) {
                    removed += ids
                }
            }
        }
        onNodeWithText("192.0.2.10").performClick()
        onNodeWithTag("table").performKeyInput { pressKey(Key.Delete) }
        shown("Remove 1 item?")
        rows.value = snapshot("192.0.2.11")
        shown("192.0.2.11")
        onNodeWithTag("confirm").performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals(emptyList(), removed)
        onNodeWithText("192.0.2.11").performClick()
        onNodeWithTag("table").performKeyInput { pressKey(Key.Delete) }
        shown("Remove 1 item?")
        onNodeWithTag("confirm").performKeyInput { pressKey(Key.Enter) }
        waitUntil(timeoutMillis = 5_000) { removed.isNotEmpty() }
        assertEquals(listOf(listOf("192.0.2.11")), removed)
    }

    @Test
    fun theConnectionsAreFilteredByTheirDirection() = runDesktopComposeUiTest(1600, 800) {
        connections()
        onNodeWithText("Install conntrack").assertDoesNotExist()
        onNodeWithText("Install conntrack-tools").assertDoesNotExist()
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
        connections("The host does not expose /proc/net/nf_conntrack") { demo ->
            object : DeviceSession by demo {
                private val table = MenuPath.parse("firewall/connection")
                private var installed = false
                override val structure = MutableSharedFlow<Unit>()

                override suspend fun describe(path: MenuPath): MenuSchema {
                    val schema = demo.describe(path)
                    return if (path == table && !installed) MenuSchema(path, schema.kind, schema.children, schema.commands + "install", schema.arguments) else schema
                }

                override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> = flow {
                    if (path == table && !installed) throw DeviceException(ErrorCategory.Unsupported, "The host does not expose /proc/net/nf_conntrack. Install the Netfilter utility conntrack on this Linux host to read connections.")
                    emitAll(demo.watch(path, filter, properties))
                }

                override fun run(path: MenuPath, command: String, arguments: Map<String, String>): Flow<Item> = flow {
                    installed = command == "install"
                    structure.emit(Unit)
                    emit(Item("", mapOf("output" to "Setting up conntrack")))
                }
            }
        }
        onNodeWithText("Remove").assertDoesNotExist()
        onNodeWithText("Install conntrack").performClick()
        shown("Install the Netfilter utility conntrack on")
        onAllNodesWithText("Install conntrack").onLast().performClick()
        shown("Setting up conntrack")
        onNodeWithTag("output-cross").performClick()
        shown("sshd (4402)")
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("Install conntrack").fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun aConnectionFillsARuleOfUfw() = runDesktopComposeUiTest(1600, 800) {
        connections()
        onAllNodesWithText("198.51.100.77").onFirst().performMouseInput { rightClick() }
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
    fun theFlagHeaderExplainsTheConnectionFlags() = runDesktopComposeUiTest(1600, 800) {
        connections()
        onNodeWithText("SCFs").assertExists()
        onNodeWithTag("flag-legend").performClick()
        shown("Flow Offload")
        onNodeWithText("Hardware Offload").assertExists()
        onNodeWithText("Source NAT").assertExists()
        onNodeWithText("Destination NAT").assertExists()
        picture("linux-connection-flags")
    }

    @Test
    fun theOffloadFilterOffersBothValues() = runDesktopComposeUiTest(1600, 800) {
        connections()
        onNodeWithTag("filter").performClick()
        onNodeWithTag("filter-column").performClick()
        onNodeWithText("Flow Offload").performScrollTo().performClick()
        onNodeWithTag("filter-value").performClick()
        onNodeWithText("yes").performClick()
        shown("1 of 15 items")
        onNodeWithText("SCFs").assertExists()
        onNodeWithTag("filter-value").performClick()
        onNodeWithText("no").performClick()
        shown("14 of 15 items")
        onNodeWithText("SCFs").assertDoesNotExist()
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
        assertEquals(2, onAllNodesWithText("Reply Src. Address").fetchSemanticsNodes().size)
        assertEquals(2, onAllNodesWithText("Office users,Remote").fetchSemanticsNodes().size)
        onNodeWithText("Flags").performClick()
        shown("Flow Offload")
        onNodeWithText("Hardware Offload").assertExists()
        picture("linux-connection-status")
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
