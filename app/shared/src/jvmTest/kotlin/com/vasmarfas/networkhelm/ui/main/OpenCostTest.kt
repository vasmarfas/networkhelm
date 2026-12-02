package com.vasmarfas.networkhelm.ui.main

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.vasmarfas.networkhelm.FakeRouter
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.model.Argument
import com.vasmarfas.networkhelm.model.Filter
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.packs.MenuEntry
import com.vasmarfas.networkhelm.packs.bundledPacks
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.session.Stage
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import com.vasmarfas.networkhelm.ui.workspace.WindowState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class OpenCostTest {

    private class Counting(private val router: FakeRouter) : DeviceSession by router {
        val described = mutableListOf<String>()
        val outlined = mutableListOf<String>()
        val watched = mutableListOf<Pair<String, Filter?>>()

        override suspend fun describe(path: MenuPath): MenuSchema = router.describe(path).also { described += path.toString() }

        override suspend fun outline(path: MenuPath): MenuSchema = router.describe(path).also { outlined += path.toString() }

        override suspend fun has(path: MenuPath): Boolean = router.has(path).also { outlined += path.toString() }

        override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> {
            watched += path.toString() to filter
            return router.watch(path, filter, properties)
        }
    }

    private val interfaces = listOf(Item("*1", mapOf("name" to "ether1", "type" to "ether", "running" to "true")))

    @Test
    fun aWindowWithTabsDescribesOnlyTheTabItShows() = runDesktopComposeUiTest(1280, 800) {
        Locale.setDefault(Locale.ENGLISH)
        val router = Counting(FakeRouter(mapOf("interface" to interfaces)))
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        waitUntil(timeoutMillis = 10_000) { tab.menu != null }
        val menuDescribed = router.described.toList()
        assertTrue(menuDescribed.isEmpty(), "the menu is built from outlines: $menuDescribed")
        tab.open(MenuEntry("Interfaces", "interface"))
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("1 item")).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        assertEquals(setOf("interface"), router.described.toSet(), "the other tabs and the kinds of New are outlined: ${router.described}")
        assertTrue(router.outlined.size > 5, "the tabs are checked: ${router.outlined}")
    }

    @Test
    fun theDialogOfAnElementWatchesItOnce() = runDesktopComposeUiTest(1280, 800) {
        Locale.setDefault(Locale.ENGLISH)
        val router = Counting(FakeRouter(mapOf("ip/address" to listOf(Item("*1", mapOf("address" to "192.0.2.1/24", "interface" to "ether1"))))))
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        waitUntil(timeoutMillis = 10_000) { tab.menu != null }
        tab.openItem("Addresses", MenuPath.parse("ip/address"), "*1")
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("OK")).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        assertEquals(1, router.watched.count { (_, filter) -> filter == Filter.Equals(".id", "*1") }, router.watched.toString())
    }

    @Test
    fun aWindowOpenedAgainDrawsItsLastRowsWhileTheRouterIsSilent() = runDesktopComposeUiTest(1280, 800) {
        Locale.setDefault(Locale.ENGLISH)
        val router = FakeRouter(mapOf("ip/address" to listOf(Item("*1", mapOf("address" to "192.0.2.1/24", "interface" to "ether1")))))
        var silent = false
        val session = object : DeviceSession by router {
            override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> =
                if (silent) flow { awaitCancellation() } else router.watch(path, filter, properties)
        }
        val storage = MemoryStorage()
        val tab = RouterTab(session, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        waitUntil(timeoutMillis = 10_000) { tab.menu != null }
        tab.open(MenuEntry("Addresses", "ip/address"))
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("192.0.2.1/24")).fetchSemanticsNodes().isNotEmpty() }
        silent = true
        runOnIdle { tab.workspace.close(tab.workspace.windows.last()) }
        waitForIdle()
        tab.open(MenuEntry("Addresses", "ip/address"))
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("192.0.2.1/24")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasText("Loading…")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun aTableShowsAtOnceAndAFormWaitsForItsValuesAMomentAtMost() = runDesktopComposeUiTest(1280, 800) {
        Locale.setDefault(Locale.ENGLISH)
        val dns = MenuSchema(MenuPath.parse("ip/dns"), NodeKind.Settings, emptyList(), listOf("print", "set"), listOf(Argument("servers", ValueType.Text())))
        val router = FakeRouter(
            mapOf(
                "ip/address" to listOf(Item("*1", mapOf("address" to "192.0.2.1/24", "interface" to "ether1"))),
                "ip/route" to listOf(Item("*2", mapOf("dst-address" to "0.0.0.0/0", "gateway" to "192.0.2.254"))),
                "ip/dns" to listOf(Item("", mapOf("servers" to "192.0.2.53"))),
            ),
            schemas = mapOf("ip/dns" to dns),
        )
        var silent = false
        val session = object : DeviceSession by router {
            override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> =
                if (silent) flow { awaitCancellation() } else router.watch(path, filter, properties)
        }
        val storage = MemoryStorage()
        val tab = RouterTab(session, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        waitUntil(timeoutMillis = 10_000) { tab.menu != null }
        mainClock.autoAdvance = false
        // the rows come on threads of their own while the clock of the windows stands
        fun after(millis: Long) = repeat((millis / 20).toInt()) {
            mainClock.advanceTimeBy(20)
            Thread.sleep(20)
        }
        fun opened(title: String, path: String): WindowState {
            runOnIdle { tab.open(MenuEntry(title, path)) }
            return tab.workspace.windows.last()
        }
        val addresses = opened("Addresses", "ip/address")
        after(100)
        assertTrue(addresses.shown, "the window of addresses waited")
        silent = true
        val routes = opened("Routes", "ip/route")
        after(100)
        assertTrue(routes.shown, "a table waited for rows the router does not send")
        val settings = opened("DNS", "ip/dns")
        after(100)
        assertFalse(settings.shown, "the form of DNS showed before its values")
        after(100)
        assertTrue(settings.shown, "the form of DNS did not show after a while")
    }

    @Test
    fun theWindowsOfTheMenuAreAskedRightAfterTheLoginOnceForAVersion() = runDesktopComposeUiTest(1280, 800) {
        Locale.setDefault(Locale.ENGLISH)
        val router = FakeRouter(mapOf("interface" to interfaces))
        val asked = mutableListOf<String>()
        val session = object : DeviceSession by router {
            override val warmable = true

            override fun nativeStands(path: MenuPath) = false

            override suspend fun outline(path: MenuPath): MenuSchema = when (path.toString()) {
                "" -> MenuSchema(path, NodeKind.Directory, listOf("interface", "ip"), emptyList(), emptyList())
                "ip" -> MenuSchema(path, NodeKind.Directory, listOf("address"), emptyList(), emptyList())
                else -> router.describe(path)
            }

            override suspend fun describe(path: MenuPath): MenuSchema = router.describe(path).also { asked += path.toString() }
        }
        val storage = MemoryStorage()
        var tab by mutableStateOf(RouterTab(session, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage)))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        waitUntil(timeoutMillis = 10_000) { runBlocking { storage.read("warmed-7.26_x86_64_routeros.txt") } != null }
        assertTrue("interface" in asked && "ip/address" in asked, asked.toString())
        assertEquals(asked.size, asked.toSet().size, "a window was asked twice")
        asked.clear()
        tab = RouterTab(session, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        waitUntil(timeoutMillis = 10_000) { tab.menu != null && tab.stage == null }
        assertTrue(asked.isEmpty(), "a version warmed before was asked again: $asked")
    }

    @Test
    fun theWarmingRestsFourTimesAsLongAsEachSchemaTook() = runDesktopComposeUiTest(1280, 800) {
        Locale.setDefault(Locale.ENGLISH)
        val router = FakeRouter(mapOf("interface" to interfaces))
        val asked = mutableListOf<Long>()
        val session = object : DeviceSession by router {
            override val warmable = true

            override fun nativeStands(path: MenuPath) = false

            override suspend fun outline(path: MenuPath): MenuSchema = when (path.toString()) {
                "" -> MenuSchema(path, NodeKind.Directory, listOf("interface", "ip"), emptyList(), emptyList())
                "ip" -> MenuSchema(path, NodeKind.Directory, listOf("address"), emptyList(), emptyList())
                else -> router.describe(path)
            }

            // each schema keeps the router busy for 100 ms
            override suspend fun describe(path: MenuPath): MenuSchema {
                asked += mainClock.currentTime
                Thread.sleep(100)
                return router.describe(path)
            }
        }
        val storage = MemoryStorage()
        val tab = RouterTab(session, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        waitUntil(timeoutMillis = 10_000) { runBlocking { storage.read("warmed-7.26_x86_64_routeros.txt") } != null }
        assertTrue(asked.size >= 2, asked.toString())
        assertTrue(asked.zipWithNext().all { (before, next) -> next - before >= 400 }, "the warming did not rest between the schemas: $asked")
    }

    @Test
    fun theMenuCountsTheSectionsItChecksUnderItself() = runDesktopComposeUiTest(1280, 800) {
        Locale.setDefault(Locale.ENGLISH)
        val router = FakeRouter(mapOf("interface" to interfaces))
        val gate = CompletableDeferred<Unit>()
        val session = object : DeviceSession by router {
            override suspend fun outline(path: MenuPath): MenuSchema {
                if (path.toString() == "ip") gate.await()
                return when (path.toString()) {
                    "" -> MenuSchema(path, NodeKind.Directory, listOf("interface", "ip"), emptyList(), emptyList())
                    "ip" -> MenuSchema(path, NodeKind.Directory, listOf("address"), emptyList(), emptyList())
                    else -> router.describe(path)
                }
            }
        }
        val storage = MemoryStorage()
        val tab = RouterTab(session, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        waitUntil(timeoutMillis = 10_000) { (tab.stage as? Stage.Checking)?.let { it.done == it.total - 1 } == true }
        assertTrue(onAllNodes(hasText("Menu sections", substring = true)).fetchSemanticsNodes().isNotEmpty())
        gate.complete(Unit)
        waitUntil(timeoutMillis = 10_000) { tab.menu != null && tab.stage == null }
    }
}
