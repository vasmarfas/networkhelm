package com.vasmarfas.networkhelm.ui.fleet

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.vasmarfas.networkhelm.FakeRouter
import com.vasmarfas.networkhelm.Shell
import com.vasmarfas.networkhelm.ShellTheme
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.app.SavedRouter
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.demo.demoHosts
import com.vasmarfas.networkhelm.journal.EditKind
import com.vasmarfas.networkhelm.journal.EditRecord
import com.vasmarfas.networkhelm.model.Argument
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.transport.MemoryTrustStore
import com.vasmarfas.networkhelm.ui.theme.Evangelion
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Clock

@OptIn(ExperimentalTestApi::class)
class FleetTest {
    private val services = Services(MemoryStorage(), MemoryTrustStore(), neighbors = null)
    private val path = MenuPath.parse("system/identity")
    private val before = mapOf("name" to "lab")
    private val after = mapOf("name" to "office")
    private val record = EditRecord(Clock.System.now(), "demo", path, EditKind.Set, emptyList(), before, after)

    @Test
    fun regroupIsAtomicAndKeepsCredentialsAndNestedPaths() = runTest {
        val shell = Shell(services, this)
        val first = SavedRouter("lab", "admin", group = "home", via = "router")
        val other = first.copy(user = "test")
        shell.saved.save(first)
        shell.saved.save(other)
        shell.saved.regroup(setOf(first), " branch / / upstairs ")
        val moved = first.copy(group = "branch/upstairs")
        assertEquals(setOf(moved, other), shell.saved.routers.value.toSet())
        assertFailsWith<IllegalArgumentException> { shell.saved.regroup(setOf(first, other), "archive") }
        assertEquals(setOf(moved, other), shell.saved.routers.value.toSet())
    }

    @Test
    fun queuedWorkIsBoundedAndClosingATabDoesNotLeaveAResult() = runTest {
        val shell = Shell(services, this)
        repeat(12) { shell.add(FakeRouter(), "node-$it") }
        val fleet = shell.fleet
        val closed = shell.routers.last()
        var running = 0
        var maximum = 0
        fleet.run(fleet.active()) {
            running++
            maximum = maxOf(maximum, running)
            delay(20)
            running--
            Result.Ready
        }
        delay(1)
        shell.disconnect(closed)
        delay(90)
        assertEquals(4, maximum)
        assertFalse(fleet.running)
        assertEquals(0, fleet.pendingCount)
        assertEquals(11, fleet.results.size)
        assertFalse(closed in fleet.results)
        assertTrue(fleet.results.values.all { it == Result.Ready })
    }

    @Test
    fun timeoutAndPauseEndTheQueue() = runTest {
        val shell = Shell(services, this)
        repeat(8) { shell.add(FakeRouter(), "node-$it") }
        val fleet = shell.fleet
        fleet.run(fleet.active()) { delay(30_000); Result.Ready }
        delay(25_001)
        fleet.stop()
        delay(1)
        assertFalse(fleet.running)
        assertEquals(4, fleet.results.values.count { it == Result.Timeout })
        assertEquals(4, fleet.results.values.count { it == Result.Stopped })
    }

    @Test
    fun mapUnderstandsArpFromOtherPlatforms() = runTest {
        val row = Item("3", mapOf("ip_address" to "192.0.2.3", "mac_address" to "02:00:00:11:22:33"))
        val device = FakeRouter(platform = Platform.Pfsense, rows = mapOf("diagnostics/arp" to listOf(row)))
        val peer = requireNotNull(device.neighbors()).single()
        assertEquals("192.0.2.3", peer.address)
        assertEquals("02:00:00:11:22:33", peer.mac)
    }

    @Test
    fun changesAreCheckedAgainAndOnlyVerifiedWritesSucceed() = runTest {
        val shell = Shell(services, this)
        var values = before
        var supported = false
        var current = CoroutineName("first")
        val fake = object : DeviceSession by FakeRouter() {
            override val writeContext get() = current
            override fun supportsWritePlan(path: MenuPath) = supported

            override suspend fun describe(path: MenuPath) =
                MenuSchema(path, NodeKind.Settings, emptyList(), listOf("set"), listOf(Argument("name", ValueType.Text())))

            override suspend fun get(path: MenuPath, id: String?, properties: List<String>?) = Item("", values)
            override suspend fun set(path: MenuPath, id: String?, changes: Map<String, String?>) {
                values = changes.mapValues { it.value.orEmpty() }
            }
        }
        shell.add(fake, "lab")
        val tab = shell.routers.single()
        assertEquals(Result.Unsupported, shell.fleet.prepare(tab, record, undo = false))
        supported = true
        assertEquals(Result.Ready, shell.fleet.prepare(tab, record, undo = false))
        current = CoroutineName("next")
        assertEquals(Result.Changed, shell.fleet.applyChecked(shell.fleet.edits.single()))
        shell.fleet.edits.clear()
        assertEquals(Result.Ready, shell.fleet.prepare(tab, record, undo = false))
        val pending = shell.fleet.edits.single()
        assertEquals(before, values)
        values = mapOf("name" to "manual")
        assertEquals(Result.Changed, shell.fleet.applyChecked(pending))
        assertEquals("manual", values["name"])
        values = before
        assertEquals(Result.Applied, shell.fleet.applyChecked(pending))
        assertTrue(shell.fleet.unverified.isEmpty())
        assertEquals(after, values)
        val withExtra = record.copy(before = before + ("password" to "never copied"))
        assertEquals(Result.Ready, shell.fleet.prepare(tab, withExtra, undo = true))
        assertEquals(before, shell.fleet.edits.last().changes)
        assertEquals(Result.Applied, shell.fleet.applyChecked(shell.fleet.edits.last()))
        assertEquals(before, values)
        shell.disconnect(tab)
        assertTrue(shell.fleet.edits.isEmpty())
    }

    @Test
    fun hiddenJumpTargetIsRejectedWhenPlanningAndAgainBeforeWriting() = runTest {
        val shell = Shell(services, this)
        val filter = MenuPath.parse("ip/firewall/filter")
        val fields = listOf("action", "jump-target").map { Argument(it, ValueType.Text()) }
        val schema = MenuSchema(filter, NodeKind.List, emptyList(), listOf("set"), fields)
        val router = FakeRouter(schemas = mapOf(filter.toString() to schema))
        val identity = mapOf("chain" to "input")
        val target = record.copy(path = filter, ids = listOf("*1"), identity = identity,
            before = mapOf("jump-target" to "old"), after = mapOf("jump-target" to "new"))
        var action = "jump"
        val fake = object : DeviceSession by router {
            override suspend fun get(path: MenuPath, id: String?, properties: List<String>?) =
                Item("*1", identity + mapOf("action" to action, "jump-target" to "new"))
        }
        shell.add(fake, "lab")
        val tab = shell.routers.single()
        val both = target.copy(before = target.before + ("action" to "passthrough"), after = target.after + ("action" to "jump"))
        assertEquals(Result.Unsupported, shell.fleet.prepare(tab, both, undo = true))
        assertEquals(Result.Ready, shell.fleet.prepare(tab, target, undo = true))
        action = "passthrough"
        assertEquals(Result.Changed, shell.fleet.applyChecked(shell.fleet.edits.single()))
        assertTrue(router.changed.isEmpty())
        assertEquals(Result.Unsupported, shell.fleet.prepare(tab, target, undo = true))
        shell.disconnect(tab)
    }

    @Test
    fun dependentFieldsAreCheckedAgainBeforeTheWriteAndInterruptedWritesStayUnverified() = runTest {
        val shell = Shell(services, this)
        var mode = "manual"
        var writes = 0
        val field = Argument("name", ValueType.Text(), depends = listOf(mapOf("mode" to "manual")))
        val fake = object : DeviceSession by FakeRouter() {
            override suspend fun describe(path: MenuPath) =
                MenuSchema(path, NodeKind.Settings, emptyList(), listOf("set"), listOf(field))

            override suspend fun get(path: MenuPath, id: String?, properties: List<String>?) = Item("", before + ("mode" to mode))
            override suspend fun set(path: MenuPath, id: String?, changes: Map<String, String?>) {
                writes++
                delay(35_000)
            }
        }
        shell.add(fake, "lab")
        val fleet = shell.fleet
        val tab = shell.routers.single()
        assertEquals(Result.Ready, fleet.prepare(tab, record, undo = false))
        val pending = fleet.edits.single()
        mode = "auto"
        assertEquals(Result.Changed, fleet.applyChecked(pending))
        assertEquals(0, writes)
        mode = "manual"
        fleet.run(listOf(tab)) { fleet.applyChecked(pending) }
        delay(25_001)
        assertEquals(Result.Unverified, fleet.results[tab])
        assertEquals(1, writes)
        fleet.run(listOf(tab)) { fleet.prepare(tab, record, undo = true) }
        delay(1)
        assertEquals(pending, fleet.unverified[tab])
        assertEquals(Result.Unverified, fleet.applyChecked(pending))
        assertEquals(1, writes)
        assertEquals(Result.Changed, fleet.recheck(pending))
        assertTrue(fleet.unverified.isEmpty())
        fleet.run(listOf(tab)) { fleet.applyChecked(pending) }
        delay(1)
        fleet.stop()
        delay(1)
        assertEquals(Result.Unverified, fleet.results[tab])
        assertEquals(2, writes)
        assertEquals(pending, fleet.unverified[tab])
        shell.disconnect(tab)
        assertTrue(fleet.unverified.isEmpty())
    }

    @Test
    fun noReplayOfSecretsOrIncompleteValues() {
        assertFalse(record.copy(secret = setOf("name")).reversible())
        assertFalse(record.copy(before = emptyMap()).reversible())
        assertFalse(record.copy(after = mapOf("name" to null)).reversible())
        assertFalse(record.copy(kind = EditKind.Remove).reversible())
        val schema = MenuSchema(path, NodeKind.Settings, emptyList(), listOf("set"), listOf(Argument("name", ValueType.Secret)))
        assertFalse(schema.permits(after))
    }

    @Test
    fun savedCopiesAreReadFromTheSecretStore() = runTest {
        val shell = Shell(services, this)
        val text = "/system identity\nset name=lab\n"
        val router = object : DeviceSession by FakeRouter() {
            override suspend fun export(path: MenuPath) = text
        }
        shell.add(router, "demo")
        assertEquals(Result.Saved, shell.fleet.copies.save(shell.routers.single()))
        assertFalse(services.storage.read("config-copies-v1.json").orEmpty().contains(text))
        val other = ConfigLibrary(services)
        other.load()
        val entry = other.entries.single()
        assertEquals(text, other.read(entry))
        other.remove(entry)
        assertTrue(other.entries.isEmpty())
        assertEquals(null, other.read(entry))
    }

    private fun SkikoComposeUiTest.display(label: String, eva: Boolean = false) {
        val shell = Shell(services, TestScope())
        val resources = Item("", mapOf("cpu-load" to "36", "total-memory" to "1000", "free-memory" to "385", "uptime" to "3d 15:10:01"))
        val row = Item("*1", mapOf("address" to "192.0.2.10", "mac-address" to "02:00:00:00:00:12", "interface" to "ether3"))
        for ((i, platform) in listOf(Platform.RouterOs, Platform.Ssh, Platform.Keenetic).withIndex()) {
            shell.add(FakeRouter(platform = platform, rows = mapOf("ip/arp" to listOf(row))), "192.0.2.${i + 1}")
            val tab = shell.routers.last()
            shell.fleet.samples[tab] = DeviceSample(Reading(resources, 7L + i, Clock.System.now()))
            shell.fleet.peers[tab] = listOf(Peer("ap-west", "192.0.2.10", row["mac-address"].orEmpty(), "ether3", MenuPath.parse("ip/arp"), row))
        }
        setContent {
            if (eva) NetworkHelmTheme(Evangelion, dark = false) { FleetScreen(shell) }
            else ShellTheme(shell) { FleetScreen(shell) }
        }
        onNodeWithTag("fleet-select").performClick()
        waitForIdle()
        assertEquals(3, shell.fleet.selected.size)
        val dir = File("build/screenshots").also { it.mkdirs() }
        ImageIO.write(captureToImage().toAwtImage(), "png", File(dir, "fleet-$label.png"))
        for (page in FleetPage.entries) {
            if (label == "compact") {
                onNodeWithTag("fleet-sections").performClick()
                onNodeWithTag("fleet-section-" + page.name).performScrollTo().performClick()
            } else {
                onNodeWithTag("fleet-" + page.name).performScrollTo().performClick()
            }
            waitForIdle()
            assertEquals(page, shell.fleet.page)
            if (page == FleetPage.Map) ImageIO.write(captureToImage().toAwtImage(), "png", File(dir, "map-$label.png"))
            if (label == "desktop") ImageIO.write(captureToImage().toAwtImage(), "png", File(dir, "page-${page.name}.png"))
            onNodeWithTag("fleet-mode").performClick()
            waitForIdle()
            onNodeWithTag("fleet-mode").performClick()
        }
    }

    @Test
    fun allChangesRemainVisibleAfterTheFirstFifty() = runDesktopComposeUiTest(1200, 850) {
        val shell = Shell(services, TestScope())
        for (host in listOf("west", "east")) {
            val router = object : DeviceSession by FakeRouter() {
                override suspend fun export(path: MenuPath) = buildString {
                    appendLine("/ip pool")
                    repeat(60) { appendLine("add name=pool$it comment=$host") }
                }
            }
            shell.add(router, host)
        }
        shell.fleet.detailed = true
        setContent { ShellTheme(shell) { Column { Copies(shell, shell.routers) } } }
        waitForIdle()
        onNodeWithTag("fleet-compare").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("fleet-differences").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("fleet-differences").performScrollToNode(hasText("*60  comment"))
    }

    @Test
    fun aFilteredSelectionStaysFilteredOnTheMap() = runDesktopComposeUiTest(1200, 850) {
        val shell = Shell(services, TestScope())
        shell.add(FakeRouter(), "west.example")
        shell.add(FakeRouter(), "east.example")
        val f = shell.fleet
        setContent { ShellTheme(shell) { FleetScreen(shell) } }
        onNodeWithTag("fleet-select").performClick()
        onNodeWithTag("fleet-filter").performTextInput("west.example")
        onNodeWithTag("fleet-Map").performScrollTo().performClick()
        onNodeWithTag("fleet-read-map").performClick()
        runOnIdle {
            assertEquals(2, f.selected.size)
            assertEquals(setOf(shell.routers.first()), f.mapResults.keys.toSet())
        }
        onNodeWithTag("fleet-Devices").performScrollTo().performClick()
        onNodeWithTag("fleet-device-1").assertDoesNotExist()
    }

    @Test
    fun localDemosDoNotNeedSavedLogins() = runDesktopComposeUiTest(390, 844) {
        val shell = Shell(services, TestScope())
        setContent { ShellTheme(shell) { FleetScreen(shell) } }
        for ((platform, host) in demoHosts) {
            runOnIdle { shell.fleetShown = true }
            onNodeWithTag("fleet-demo-$host").performScrollTo().performClick()
            runOnIdle {
                assertFalse(shell.fleetShown)
                val tab = shell.routers.single()
                assertEquals(platform, tab.session.device.platform)
                assertEquals(host, tab.address)
                assertTrue(shell.saved.routers.value.isEmpty())
                shell.disconnect(tab)
            }
        }
    }

    @Test
    fun wideFleet() = runDesktopComposeUiTest(1360, 850) {
        val locale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ru"))
            display("desktop")
        } finally {
            Locale.setDefault(locale)
        }
    }

    @Test
    fun evaFleet() = runDesktopComposeUiTest(1360, 850) { display("eva", eva = true) }

    @Test
    fun narrowFleet() = runDesktopComposeUiTest(390, 844) { display("compact") }
}
