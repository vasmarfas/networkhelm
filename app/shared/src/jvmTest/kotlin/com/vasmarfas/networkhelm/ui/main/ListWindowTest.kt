package com.vasmarfas.networkhelm.ui.main

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.text.TextLayoutResult
import com.vasmarfas.networkhelm.FakeClipboard
import com.vasmarfas.networkhelm.FakeRouter
import com.vasmarfas.networkhelm.app.HiddenValue
import com.vasmarfas.networkhelm.app.LocalSettings
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.app.Settings
import com.vasmarfas.networkhelm.journal.EditKind
import com.vasmarfas.networkhelm.journal.EditRecord
import com.vasmarfas.networkhelm.model.ABOUT
import com.vasmarfas.networkhelm.model.Argument
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Filter
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.LINK_LOST
import com.vasmarfas.networkhelm.model.LinkState
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.packs.MenuEntry
import com.vasmarfas.networkhelm.packs.Pack
import com.vasmarfas.networkhelm.packs.PackAction
import com.vasmarfas.networkhelm.packs.PackFill
import com.vasmarfas.networkhelm.packs.PackLink
import com.vasmarfas.networkhelm.packs.PackNative
import com.vasmarfas.networkhelm.packs.PackOpen
import com.vasmarfas.networkhelm.packs.PackPath
import com.vasmarfas.networkhelm.packs.bundledPacks
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.session.TextStore
import com.vasmarfas.networkhelm.ui.kit.HintHost
import com.vasmarfas.networkhelm.ui.kit.LocalCompact
import com.vasmarfas.networkhelm.ui.kit.readText
import com.vasmarfas.networkhelm.ui.kit.writeText
import com.vasmarfas.networkhelm.ui.table.CommentMode
import com.vasmarfas.networkhelm.ui.table.FilterBar
import com.vasmarfas.networkhelm.ui.table.FilterField
import com.vasmarfas.networkhelm.ui.table.FilterLine
import com.vasmarfas.networkhelm.ui.table.RowTone
import com.vasmarfas.networkhelm.ui.table.TableLayout
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import com.vasmarfas.networkhelm.ui.theme.Evangelion
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

@OptIn(ExperimentalTestApi::class)
class ListWindowTest {

    private val rules = listOf(
        Item("*1", mapOf("chain" to "forward", "action" to "accept", "protocol" to "tcp", "dst-port" to "443", "comment" to "web")),
        Item("*2", mapOf("chain" to "input", "action" to "drop", "disabled" to "true")),
        Item("*3", mapOf("chain" to "forward", "action" to "reject", "invalid" to "true", "dynamic" to "true")),
    )

    private fun SkikoComposeUiTest.picture(name: String) {
        val directory = File("build/screenshots").also { it.mkdirs() }
        ImageIO.write(captureToImage().toAwtImage(), "png", File(directory, "$name.png"))
    }

    private fun SkikoComposeUiTest.top(text: String) = onNodeWithText(text).fetchSemanticsNode().positionInRoot.y

    private fun SkikoComposeUiTest.drawn(tag: String): String {
        val layouts = mutableListOf<TextLayoutResult>()
        val _ = onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
        return layouts.firstOrNull()?.layoutInput?.text?.text.orEmpty()
    }

    @Test
    fun aPhoneOpensRepullForTheSelectedContainerFromTheListAndItsForm() = runDesktopComposeUiTest(390, 800) {
        Locale.setDefault(Locale.ENGLISH)
        val path = MenuPath.parse("container")
        val row = Item("*9", mapOf("name" to "test-web"))
        val schema = MenuSchema(path, NodeKind.List, emptyList(), listOf("print", "set", "stop"), listOf(Argument("name", ValueType.Text())))
        val router = FakeRouter(mapOf("container" to listOf(row)), schemas = mapOf("container" to schema))
        val pack = PackPath(
            columns = listOf("name"),
            actions = listOf(PackAction("Stop", "stop", selection = true)),
            menu = listOf(PackLink("Repull", "native/146/q4", fill = listOf(PackFill("id", ".id")))),
        )
        val spec = WindowSpec("Container", listOf(WindowTab("Container", path, pack)), 0)
        val tables = TableLayouts(MemoryStorage())
        val item = ItemSpec("Container", path, row.id, pack, null, emptyMap(), listed = row.values)
        var form by mutableStateOf(false)
        val opened = mutableListOf<MenuEntry>()
        setContent {
            NetworkHelmTheme {
                CompositionLocalProvider(LocalCompact provides true) {
                    if (form) ItemForm(router, item, {}, {}, {}, { opened += it }, described = schema)
                    else PathWindow(router, spec, tables, { _, _, _, _, _, _, _ -> }, { opened += it }) {}
                }
            }
        }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("test-web", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("row-actions").assertDoesNotExist()
        onNodeWithTag("select-rows").performClick()
        onNodeWithText("test-web", substring = true).performTouchInput { click() }
        onNodeWithTag("row-actions").assertExists()
        onNodeWithTag("select-rows").performClick()
        onNodeWithTag("row-actions").assertDoesNotExist()
        onNodeWithTag("select-rows").performClick()
        onNodeWithText("test-web", substring = true).performTouchInput { click() }
        assertTrue(opened.isEmpty())
        repeat(2) { index ->
            waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("row-actions")).fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("row-actions").performClick()
            onNodeWithText("Stop").assertExists()
            onNodeWithText("Repull").performClick()
            waitUntil(timeoutMillis = 5_000) { opened.size == index + 1 }
            assertEquals("native/146/q4", opened.last().path)
            assertEquals(mapOf("id" to row.id), opened.last().fill)
            assertEquals(mapOf(row.id to "test-web"), opened.last().targetNames)
            assertEquals(false, opened.last().start)
            form = true
            waitForIdle()
        }
    }

    @Test
    fun vlansFollowTheirParentInTheInterfacesList() = runDesktopComposeUiTest(1200, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val path = MenuPath.parse("interface")
        val rows = listOf(
            Item("*1", mapOf("type" to "ether", "name" to "ether1")),
            Item("*2", mapOf("type" to "ether", "name" to "ether2")),
            Item("*3", mapOf("type" to "vlan", "name" to "vlan20", ABOUT to "vlan parent is a slave")),
        )
        val vlan = Item("*9", mapOf("name" to "vlan20", "interface" to "ether1"))
        val router = FakeRouter(mapOf("interface" to rows, "interface/vlan" to listOf(vlan)))
        val pack = PackPath(columns = listOf("name"), open = PackOpen("type", mapOf("vlan" to "interface/vlan")))
        val spec = WindowSpec("Interfaces", listOf(WindowTab("Interface", path, pack)), 0)
        val tables = TableLayouts(MemoryStorage())
        setContent { NetworkHelmTheme { PathWindow(router, spec, tables, { _, _, _, _, _, _, _ -> }, {}) {} } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("vlan20")).fetchSemanticsNodes().isNotEmpty() && top("vlan20") < top("ether2") }
        assertTrue(top("ether1") < top("vlan parent is a slave") && top("vlan parent is a slave") < top("vlan20"))
        fun left(text: String) = onNodeWithText(text).fetchSemanticsNode().positionInRoot.x
        assertTrue(left("ether1") < left("vlan20"))
        onNodeWithTag("find").performTextInput("lan20")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("ether1")).fetchSemanticsNodes().isEmpty() }
        onNodeWithText("vlan20").assertExists()
    }

    @Test
    fun onlyTheConfirmedTunnelIsRemovedUsingItsOwnMenuAndId() = runDesktopComposeUiTest(1200, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val path = MenuPath.parse("interface")
        val ether = Item("*1", mapOf("name" to "ether1", "type" to "ether"))
        val ipip = Item("*2", mapOf("name" to "ipip-chr", "type" to "ipip-tunnel"))
        val schema = MenuSchema(path, NodeKind.List, emptyList(), listOf("print", "set"), emptyList())
        val base = FakeRouter(
            mapOf("interface" to listOf(ether, ipip), "interface/ipip" to listOf(ipip.copy(id = "*C"))),
            schemas = mapOf("interface" to schema),
        )
        val removed = mutableListOf<Pair<String, List<String>>>()
        val router = object : DeviceSession by base {
            override suspend fun get(path: MenuPath, id: String?, properties: List<String>?) =
                ipip.takeIf { path.toString() == "interface" && it.id == id }

            override suspend fun remove(path: MenuPath, ids: List<String>) {
                removed += path.toString() to ids
            }
        }
        val pack = PackPath(columns = listOf("name"), open = bundledPacks().getValue("interfaces.json").paths.getValue("interface").open)
        val spec = WindowSpec("Interfaces", listOf(WindowTab("Interface", path, pack)), 0)
        val tables = TableLayouts(MemoryStorage())
        setContent { NetworkHelmTheme { PathWindow(router, spec, tables, { _, _, _, _, _, _, _ -> }, {}) {} } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Remove")).fetchSemanticsNodes().isNotEmpty() && onAllNodes(hasText("ether1")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("ether1").performClick()
        onNodeWithText("Remove").assertIsNotEnabled()
        onNodeWithText("ipip-chr").performClick()
        onNodeWithText("Remove").assertIsEnabled().performClick()
        onNodeWithText("Remove 1 item?").assertExists()
        assertTrue(removed.isEmpty())
        onNode(hasText("Remove") and hasAnyAncestor(hasTestTag("confirm"))).performClick()
        waitUntil(timeoutMillis = 5_000) { removed.isNotEmpty() }
        assertEquals(listOf("interface/ipip" to listOf("*C")), removed)
    }

    @Test
    fun interfaceRemovalRejectsDynamicDefaultsAndMenusWithoutRemove() {
        val open = PackOpen("type", mapOf("vlan" to "interface/vlan"))
        val commands = mapOf("interface/vlan" to listOf("add", "remove"))
        val vlan = Item("*2", mapOf("type" to "vlan", "name" to "vlan30"))
        assertNull(interfaceRemoval(vlan, open, mapOf("interface/vlan" to listOf("add"))))
        for (flag in listOf("dynamic", "default")) {
            assertNull(interfaceRemoval(vlan.copy(values = vlan.values + (flag to "true")), open, commands))
        }
    }

    @Test
    fun interfaceRemovalRefusesANameReusedBeforeConfirmation() = runBlocking {
        val path = MenuPath.parse("interface/vlan")
        val vlan = Item("*2", mapOf("type" to "vlan", "name" to "vlan30"))
        val router = FakeRouter(mapOf("interface/vlan" to listOf(vlan)))
        val target = InterfaceRemoval("*1", "vlan30", "vlan", path)
        assertFailsWith<DeviceException> { router.removeInterface(target) }
        assertTrue(router.removed.isEmpty())
    }

    @Test
    fun interfaceRemovalChecksTheOriginalIdAfterLookingUpTheTunnel() = runBlocking {
        val path = MenuPath.parse("interface/vlan")
        val vlan = Item("*1", mapOf("type" to "vlan", "name" to "vlan30"))
        var replaced = false
        val base = FakeRouter()
        val router = object : DeviceSession by base {
            override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> = flow {
                replaced = true
                emit(ListEvent.Snapshot(listOf(vlan.copy(id = "*C"))))
            }

            override suspend fun get(path: MenuPath, id: String?, properties: List<String>?) = vlan.takeUnless { replaced }
        }
        val target = InterfaceRemoval("*1", "vlan30", "vlan", path)
        assertFailsWith<DeviceException> { router.removeInterface(target) }
        assertTrue(base.removed.isEmpty())
    }

    @Test
    fun anInterfaceWithoutANameKeepsItsOwnPathAndId() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val path = MenuPath.parse("interface")
        val item = Item("*9", mapOf("type" to "vlan", "mtu" to "1497"))
        val router = FakeRouter(mapOf("interface" to listOf(item)))
        val pack = PackPath(columns = listOf("mtu"), open = PackOpen("type", mapOf("vlan" to "interface/vlan")))
        val spec = WindowSpec("Interfaces", listOf(WindowTab("Interface", path, pack)), 0)
        val tables = TableLayouts(MemoryStorage())
        var target: Pair<MenuPath, String?>? = null
        setContent {
            NetworkHelmTheme {
                PathWindow(router, spec, tables, { _, menu, id, _, _, _, _ -> target = menu to id }, {}) {}
            }
        }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("1497")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("1497").performMouseInput { doubleClick() }
        waitUntil(timeoutMillis = 5_000) { target != null }
        assertEquals(path to "*9", target)
    }

    @Test
    fun wideNativeWindowKeepsActionsBesideTheTable() = runDesktopComposeUiTest(1150, 500) {
        Locale.setDefault(Locale.ENGLISH)
        val path = MenuPath.parse("native/20/1/firewall/filter")
        val schema = MenuSchema(path, NodeKind.List, emptyList(), listOf("print", "reset-counters", "reset-all"), emptyList())
        val router = FakeRouter(mapOf(path.toString() to rules), schemas = mapOf(path.toString() to schema))
        val pack = PackPath(
            columns = listOf("action", "chain", "protocol", "dst-port"),
            native = PackNative(listOf(20, 1), emptyList()),
            actions = listOf(PackAction("Reset Counters", "reset-counters", selection = true), PackAction("Reset All Counters", "reset-all")),
        )
        val spec = WindowSpec("Firewall", listOf(WindowTab("Filter Rules", path, pack)), 0)
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        var native by mutableStateOf(true)
        setContent {
            CompositionLocalProvider(LocalSettings provides Settings(winBoxMode = native)) {
                NetworkHelmTheme(dark = true) { PathWindow(router, spec, tab.tables, tab::openItem, tab::open) {} }
            }
        }
        waitUntil(timeoutMillis = 5000) { onAllNodes(hasText("accept")).fetchSemanticsNodes().isNotEmpty() }
        val side = onNodeWithTag("table-actions").fetchSemanticsNode().boundsInRoot
        assertTrue(side.left >= onNodeWithTag("table").fetchSemanticsNode().boundsInRoot.right)
        onNodeWithText("Reset All Counters").assertIsEnabled()
        onNodeWithText("Reset Counters").assertIsNotEnabled()
        picture("native-firewall")
        onNodeWithText("accept").performClick()
        onNodeWithText("Reset Counters").assertIsEnabled()
        native = false
        onNodeWithTag("table-actions").assertDoesNotExist()
        assertTrue(router.ran.isEmpty())
    }

    @Test
    fun containerStartsWithNameAndUsesTheCurrentColumnOrder() = runDesktopComposeUiTest(1980, 360) {
        Locale.setDefault(Locale.ENGLISH)
        val router = FakeRouter(mapOf("container" to listOf(
            Item("*1", mapOf("name" to "zulu", "auto-restart-interval" to "5s", "cpu-usage" to "10")),
            Item("*2", mapOf("name" to "alpha", "devices" to "usb", "cpu-usage" to "0")),
        )))
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        tab.open(MenuEntry("Container", "container"))
        val spec = tab.specs.values.single()
        setContent { NetworkHelmTheme(Evangelion, dark = true) { PathWindow(router, spec, tab.tables, tab::openItem, tab::open) {} } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("alpha")).fetchSemanticsNodes().isNotEmpty() }
        picture("container-eva")
        val columns = listOf(
            "Name \u25b2", "Root Dir", "Interface", "Mounts", "Mountlists", "Envlists", "Devices", "Tag", "Env Current",
            "CPU Usage (%)", "Memory Current", "Swap Current", "App Size", "Data Size",
        )
        val positions = columns.map { onNode(hasText(it) and hasAnyAncestor(hasTestTag("table"))).fetchSemanticsNode().positionInRoot.x }
        assertTrue(positions.zipWithNext().all { (left, right) -> left < right })
        assertTrue(top("alpha") < top("zulu"))
    }

    @Test
    fun rulesAppearBeforeTheFormIsReadyAndStayOnTheSameWatch() = runDesktopComposeUiTest(1000, 620) {
        checkEarlyRules("7.26")
    }

    @Test
    fun routerOs6ShowsRulesBeforeDescribingTheirFields() = runDesktopComposeUiTest(1000, 620) {
        checkEarlyRules("6.49.23")
    }

    private fun SkikoComposeUiTest.checkEarlyRules(version: String) {
        Locale.setDefault(Locale.ENGLISH)
        val router = FakeRouter(mapOf("ip/firewall/filter" to rules), version = version)
        val form = CompletableDeferred<Unit>()
        val remaining = CompletableDeferred<Unit>()
        val describing = CompletableDeferred<Unit>()
        var watches = 0
        val session = object : DeviceSession by router {
            override val capabilities = router.capabilities.copy(menuContents = !version.startsWith("6."))
            override fun nativeStands(path: MenuPath) = false
            override suspend fun describe(path: MenuPath): MenuSchema {
                describing.complete(Unit)
                form.await()
                return router.describe(path)
            }
            override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> = flow {
                watches++
                emit(ListEvent.Progress(1, rules.size, rules.take(1)))
                remaining.await()
                emit(ListEvent.Snapshot(rules))
                awaitCancellation()
            }
        }
        val storage = MemoryStorage()
        val tab = RouterTab(session, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        tab.open(MenuEntry("Firewall", "ip/firewall/filter"))
        val spec = tab.specs.values.single()
        setContent { NetworkHelmTheme { PathWindow(session, spec, tab.tables, tab::openItem, tab::open) {} } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("accept")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(!describing.isCompleted)
        remaining.complete(Unit)
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("drop")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasText("New")).fetchSemanticsNodes().isEmpty())
        form.complete(Unit)
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("New")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, watches)
    }

    @Test
    fun nativeRowsArriveWhileTheOutlineIsBeingBuilt() = runDesktopComposeUiTest(1000, 620) {
        val path = MenuPath.parse("native/20/35/firewall/address-lists")
        val pack = PackPath(columns = listOf("action"), native = PackNative(listOf(20, 35), emptyList()))
        val spec = WindowSpec("Firewall", listOf(WindowTab("Address Lists", path, pack)), 0)
        val router = FakeRouter(mapOf(path.toString() to rules))
        val outline = CompletableDeferred<Unit>()
        val received = CompletableDeferred<Unit>()
        var watches = 0
        val session = object : DeviceSession by router {
            override fun nativeStands(path: MenuPath) = true
            override suspend fun outline(path: MenuPath): MenuSchema {
                outline.await()
                return MenuSchema(path, NodeKind.List, emptyList(), listOf("print"), listOf(Argument("action", ValueType.Text())))
            }
            override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> = flow {
                watches++
                emit(ListEvent.Snapshot(rules))
                received.complete(Unit)
                awaitCancellation()
            }
        }
        val storage = MemoryStorage()
        val tab = RouterTab(session, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme { PathWindow(session, spec, tab.tables, tab::openItem, tab::open) {} } }
        waitUntil(timeoutMillis = 5_000) { received.isCompleted }
        outline.complete(Unit)
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("drop")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, watches)
    }

    @Test
    fun nativeReadStartsOnOpenAndIsClaimedOnce() = runDesktopComposeUiTest(1000, 620) {
        val path = MenuPath.parse("native/20/35/firewall/address-lists")
        val pack = PackPath(columns = listOf("action"), native = PackNative(listOf(20, 35), emptyList()))
        val tab = WindowTab("Address Lists", path, pack)
        var spec by mutableStateOf(WindowSpec("Firewall", listOf(tab), 0))
        val received = CompletableDeferred<Unit>()
        val remaining = CompletableDeferred<Unit>()
        var watches = 0
        val session = object : DeviceSession by FakeRouter() {
            override fun nativeStands(path: MenuPath) = true
            override suspend fun outline(path: MenuPath) =
                MenuSchema(path, NodeKind.List, emptyList(), listOf("print"), listOf(Argument("action", ValueType.Text())))
            override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> = flow {
                watches++
                emit(ListEvent.Progress(1, rules.size, rules.take(1)))
                received.complete(Unit)
                remaining.await()
                emit(ListEvent.Snapshot(rules))
                awaitCancellation()
            }
        }
        val scope = CoroutineScope(Dispatchers.Default)
        try {
            spec.prepare(session, scope)
            runBlocking { withTimeout(2000) { received.await() } }
            val storage = MemoryStorage()
            val router = RouterTab(session, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
            setContent { NetworkHelmTheme { PathWindow(session, spec, router.tables, router::openItem, router::open) {} } }
            waitUntil(timeoutMillis = 5000) { onAllNodes(hasText("accept")).fetchSemanticsNodes().isNotEmpty() }
            assertNull(spec.takeRead(session, tab))
            spec = WindowSpec("Firewall", listOf(WindowTab("Address Lists", path, pack.copy())), 0)
            waitForIdle()
            remaining.complete(Unit)
            waitUntil(timeoutMillis = 5000) { onAllNodes(hasText("drop")).fetchSemanticsNodes().isNotEmpty() }
            assertEquals(1, watches)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun anEarlyErrorReachesTheTable() = runBlocking {
        val path = MenuPath.parse("native/20/35/firewall/address-lists")
        val shown = PackPath(native = PackNative(listOf(20, 35), emptyList()))
        val tab = WindowTab("Address Lists", path, shown)
        val spec = WindowSpec("Firewall", listOf(tab), 0)
        val session = object : DeviceSession by FakeRouter() {
            override fun nativeStands(path: MenuPath) = true
            override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> = flow {
                throw DeviceException(ErrorCategory.PermissionDenied, "denied")
            }
        }
        spec.prepare(session, this)
        val read = requireNotNull(spec.takeRead(session, tab))
        try {
            val failure = assertFailsWith<DeviceException> { withTimeout(2000) { read.rows.first() } }
            assertEquals(ErrorCategory.PermissionDenied, failure.category)
        } finally {
            read.cancel()
        }
    }

    @Test
    fun changingTabCancelsUnclaimedReadAndSkipsFilteredList() = runBlocking {
        val path = MenuPath.parse("native/20/35/firewall/address-lists")
        val pack = PackPath(native = PackNative(listOf(20, 35), emptyList()))
        val first = WindowTab("All", path, pack)
        val second = WindowTab("Filtered", path, pack.copy(where = mapOf("action" to listOf("drop"))))
        val spec = WindowSpec("Firewall", listOf(first, second), 0)
        val started = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        val session = object : DeviceSession by FakeRouter() {
            override fun nativeStands(path: MenuPath) = true
            override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> = flow {
                started.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    stopped.complete(Unit)
                }
            }
        }
        spec.prepare(session, this)
        withTimeout(2000) { started.await() }
        spec.select(1, session, this)
        withTimeout(2000) { stopped.await() }
        assertNull(spec.takeRead(session, first))
        assertNull(spec.takeRead(session, second))
    }

    @Test
    fun recalledTablesHaveASharedRowLimit() {
        val recall = Recall()
        val page = List(RECALLED_ROWS) { rules.first() }
        repeat(10) { recall.keep("window-$it", page) }
        recall.keep("window-0", page)
        recall.keep("window-10", page)
        assertNull(recall.previous("window-1"))
        assertNull(recall.age("window-1"))
        assertEquals(page, recall.previous("window-0"))
        assertEquals(page, recall.previous("window-10"))
    }

    @Test
    fun onlyTheLastLargeTableCanBeRecalledForTenSeconds() {
        val time = TestTimeSource()
        val recall = Recall(time)
        val many = List(RECALLED_ROWS + 1) { rules.first() }
        recall.keep("connections", many)
        recall.keep("small", rules)
        assertEquals(many, recall.previous("connections"))
        recall.keep("addresses", many)
        assertNull(recall.previous("connections"))
        time += 10.seconds
        assertNull(recall.previous("addresses"))
        assertEquals(rules, recall.previous("small"))
        recall.keep("addresses", many)
        recall.keep("addresses", List(50_000) { rules.first() })
        assertNull(recall.previous("addresses"))
        recall.keep("addresses", many)
        recall.clear()
        assertNull(recall.previous("addresses"))
    }

    @Test
    fun recalledRowsDoNotStartCountersUntilTheRouterConfirmsThem() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val router = FakeRouter(mapOf("ip/firewall/filter" to rules))
        val reply = CompletableDeferred<Unit>()
        val session = object : DeviceSession by router {
            override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> = flow {
                reply.await()
                emit(ListEvent.Snapshot(rules))
                awaitCancellation()
            }
        }
        val storage = MemoryStorage()
        val tab = RouterTab(session, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        tab.open(MenuEntry("Firewall", "ip/firewall/filter"))
        val spec = tab.specs.values.single()
        val selected = spec.tabs[spec.selected]
        val recall = requireNotNull(selected.recall)
        recall.rows["${selected.path}|null"] = rules
        recall.schemas[selected.path] = runBlocking { router.describe(selected.path) }
        setContent { NetworkHelmTheme { PathWindow(session, spec, tab.tables, tab::openItem, tab::open) {} } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("drop")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(router.polled.isEmpty())
        onNodeWithText("${rules.size} (cached)").assertExists()
        assertTrue(onAllNodes(hasText("New")).fetchSemanticsNodes().isEmpty())
        reply.complete(Unit)
        waitUntil(timeoutMillis = 5_000) { router.polled.isNotEmpty() }
        assertEquals(1, router.polled.size)
        onNodeWithText("${rules.size} items").assertExists()
        onNodeWithText("New").assertExists()
    }

    @Test
    fun aListStillLoadingIsNotEmpty() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val router = FakeRouter(mapOf("ip/firewall/filter" to rules))
        val waiting = object : DeviceSession by router {
            override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> = flow { awaitCancellation() }
        }
        val storage = MemoryStorage()
        val tab = RouterTab(waiting, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Firewall", "ip/firewall/filter"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("New")).fetchSemanticsNodes().isNotEmpty() }
        picture("list-loading")
        assertTrue(onAllNodes(hasText("Loading…")).fetchSemanticsNodes().isNotEmpty())
        assertTrue(onAllNodes(hasText("0 items")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun aPageShowsButOnlyTheFinishedListCanBeEditedAndRecalled() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val router = FakeRouter(mapOf("ip/firewall/filter" to rules))
        val finish = CompletableDeferred<Unit>()
        val session = object : DeviceSession by router {
            override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> = flow {
                emit(ListEvent.Progress(1, 3, rules.take(1)))
                finish.await()
                emit(ListEvent.Snapshot(rules))
                awaitCancellation()
            }
        }
        val storage = MemoryStorage()
        val tab = RouterTab(session, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        tab.open(MenuEntry("Firewall", "ip/firewall/filter"))
        val spec = tab.specs.values.single()
        val recall = requireNotNull(spec.tabs[spec.selected].recall)
        setContent { NetworkHelmTheme { PathWindow(session, spec, tab.tables, tab::openItem, tab::open) {} } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("accept")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(recall.rows.isEmpty())
        assertTrue(onAllNodes(hasText("New")).fetchSemanticsNodes().isEmpty())
        onNodeWithText("Live").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Paused")).fetchSemanticsNodes().isNotEmpty() }
        finish.complete(Unit)
        waitUntil(timeoutMillis = 5_000) { recall.rows.isNotEmpty() }
        assertTrue(onAllNodes(hasText("New")).fetchSemanticsNodes().isEmpty())
        assertTrue(onAllNodes(hasText("drop")).fetchSemanticsNodes().isEmpty())
        assertTrue(onAllNodes(hasText("Loading\u2026 1 of 3")).fetchSemanticsNodes().isNotEmpty())
        onNodeWithText("Paused").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("New")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasText("drop")).fetchSemanticsNodes().isNotEmpty())
        assertEquals(rules, recall.rows.values.single())
    }

    @Test
    fun aBigTableCountsItsRowsWhileTheyCome() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val router = FakeRouter(mapOf("ip/firewall/filter" to rules))
        val finish = CompletableDeferred<Unit>()
        val portions = object : DeviceSession by router {
            override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> = flow {
                emit(ListEvent.Progress(2_000, 35_000))
                finish.await()
                emit(ListEvent.Snapshot(rules))
                awaitCancellation()
            }
        }
        val storage = MemoryStorage()
        val tab = RouterTab(portions, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Firewall", "ip/firewall/filter"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Loading… 2000 of 35000")).fetchSemanticsNodes().isNotEmpty() }
        finish.complete(Unit)
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("${rules.size} items")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasText("Loading…", substring = true)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun aListThatLostTheLinkOffersToAskAgainAndAsksByItselfWhenTheLinkIsBack() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val router = FakeRouter(mapOf("ip/firewall/filter" to rules))
        var broken = true
        val failing = object : DeviceSession by router {
            override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> = flow {
                emit(ListEvent.Snapshot(rules))
                if (broken) throw DeviceException(ErrorCategory.ConnectionLost, LINK_LOST)
                awaitCancellation()
            }
        }
        val storage = MemoryStorage()
        val tab = RouterTab(failing, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Firewall", "ip/firewall/filter"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("retry")).fetchSemanticsNodes().isNotEmpty() }
        broken = false
        router.link.value = LinkState.Reconnecting
        waitForIdle()
        router.link.value = LinkState.Up
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("retry")).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun aListThatFailedToLoadSaysSoAndIsAskedAgain() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val router = FakeRouter(mapOf("ip/firewall/filter" to rules))
        var broken = true
        val failing = object : DeviceSession by router {
            override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> = flow {
                if (broken) throw DeviceException(ErrorCategory.Api, "the console fell over")
                emit(ListEvent.Snapshot(rules))
                awaitCancellation()
            }
        }
        val storage = MemoryStorage()
        val tab = RouterTab(failing, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Firewall", "ip/firewall/filter"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("the console fell over")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasText("Not loaded")).fetchSemanticsNodes().isNotEmpty())
        assertTrue(onAllNodes(hasText("Loading…")).fetchSemanticsNodes().isEmpty())
        broken = false
        onNodeWithTag("retry").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("drop")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasText("the console fell over")).fetchSemanticsNodes().isEmpty())
        assertTrue(onAllNodes(hasTestTag("retry")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun aListWhoseReadBrokeOffAfterItsRowsCameKeepsThemAndIsAskedAgain() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val router = FakeRouter(mapOf("ip/firewall/filter" to rules))
        var broken = true
        val falls = CompletableDeferred<Unit>()
        val retry = CompletableDeferred<Unit>()
        val failing = object : DeviceSession by router {
            override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> = flow {
                if (!broken) retry.await()
                emit(ListEvent.Snapshot(rules))
                if (broken) {
                    falls.await()
                    throw DeviceException(ErrorCategory.Api, "the read fell over")
                }
                awaitCancellation()
            }
        }
        val storage = MemoryStorage()
        val tab = RouterTab(failing, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Firewall", "ip/firewall/filter"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("drop")).fetchSemanticsNodes().isNotEmpty() }
        falls.complete(Unit)
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("the read fell over")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasText("drop")).fetchSemanticsNodes().isNotEmpty(), "the rows read before stay")
        onNodeWithText("${rules.size} (cached)").assertExists()
        broken = false
        onNodeWithTag("retry").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("the read fell over")).fetchSemanticsNodes().isEmpty() }
        onNodeWithText("${rules.size} (cached)").assertExists()
        onNodeWithText("New").assertDoesNotExist()
        retry.complete(Unit)
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("${rules.size} items")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasTestTag("retry")).fetchSemanticsNodes().isEmpty())
        assertTrue(onAllNodes(hasText("drop")).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun theSizesOfDisksStandInTheirUnits() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val disk = MenuPath.parse("disk")
        val schema = MenuSchema(
            disk, NodeKind.List, emptyList(), listOf("print"),
            listOf(Argument("slot", ValueType.Text(), readOnly = true), Argument("size", ValueType.Text(), readOnly = true), Argument("free", ValueType.Text(), readOnly = true)),
        )
        val router = FakeRouter(mapOf("disk" to listOf(Item("*1", mapOf("slot" to "usb1", "size" to "31914983424", "free" to "28521267200")))), schemas = mapOf("disk" to schema))
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Disks", "disk"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("29.7 GiB")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasText("26.6 GiB")).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun aSectionOfUciWithANameOfItsOwnIsTitledSection() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val leds = MenuPath.parse("system/led")
        val schema = MenuSchema(leds, NodeKind.List, emptyList(), listOf("print"), listOf(Argument(".name", ValueType.Text(), readOnly = true), Argument("name", ValueType.Text())))
        val router = FakeRouter(mapOf("system/led" to listOf(Item("led_wan", mapOf(".name" to "led_wan", "name" to "WAN")))), schemas = mapOf("system/led" to schema), platform = Platform.OpenWrt)
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("LEDs", "system/led"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("led_wan")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasText("Section")).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun aListTheRouterGaveEmptySaysSo() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val tab = RouterTab(FakeRouter(mapOf("ip/firewall/filter" to emptyList())), "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Firewall", "ip/firewall/filter"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("No entries")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun aNarrowWindowKeepsItsSearchAndGivesTheButtonsOnlyTheirIcons() = runDesktopComposeUiTest(900, 560) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val tab = RouterTab(FakeRouter(mapOf("ip/firewall/filter" to rules)), "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Firewall", "ip/firewall/filter"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("drop")).fetchSemanticsNodes().isNotEmpty() }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Enable")).fetchSemanticsNodes().isEmpty() }
        assertTrue(onAllNodes(hasContentDescription("Enable")).fetchSemanticsNodes().isNotEmpty(), "the button stays as its icon")
        val search = onNodeWithTag("find").fetchSemanticsNode().boundsInRoot.width
        assertTrue(search >= 150f, "the search is $search wide")
    }

    @Test
    fun aListWhoseReadBrokeOffIsAskedAgainOnceAChangeGetsThrough() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val router = FakeRouter(mapOf("ip/firewall/filter" to rules))
        var broken = true
        var watches = 0
        val falls = CompletableDeferred<Unit>()
        val failing = object : DeviceSession by router {
            override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> = flow {
                watches++
                emit(ListEvent.Snapshot(rules))
                if (broken) {
                    falls.await()
                    throw DeviceException(ErrorCategory.Api, "the read fell over")
                }
                awaitCancellation()
            }
        }
        val storage = MemoryStorage()
        val tab = RouterTab(failing, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Firewall", "ip/firewall/filter"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("drop")).fetchSemanticsNodes().isNotEmpty() }
        falls.complete(Unit)
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("the read fell over")).fetchSemanticsNodes().isNotEmpty() }
        broken = false
        val before = watches
        onNodeWithText("drop").performClick()
        onNodeWithTag("table").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.E) } }
        waitUntil(timeoutMillis = 5_000) { router.changed.isNotEmpty() }
        waitUntil(timeoutMillis = 5_000) { watches > before }
        assertTrue(onAllNodes(hasText("the read fell over")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun aReadOnlyUserGetsNoButtonsForChangesAndAClosedMenuSaysWhy() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val router = FakeRouter(mapOf("ip/firewall/filter" to rules), policies = setOf("read", "test"), deviceMode = mapOf("traffic-gen" to "false"))
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Firewall", "ip/firewall/filter"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("drop")).fetchSemanticsNodes().isNotEmpty() }
        for (button in listOf("New", "Enable", "Disable", "Remove", "Comment")) {
            assertTrue(onAllNodes(hasText(button)).fetchSemanticsNodes().isEmpty(), "no $button")
        }
        assertTrue(onAllNodes(hasTestTag("safe-mode")).fetchSemanticsNodes().isEmpty() && onAllNodes(hasTestTag("undo")).fetchSemanticsNodes().isEmpty())
        onNodeWithText("accept").performMouseInput { doubleClick() }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Close")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasText("OK")).fetchSemanticsNodes().isEmpty(), "the rule is only shown")

        tab.open(MenuEntry("Traffic Generator", "tool/traffic-generator"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("device-mode: traffic-gen=false", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        picture("list-read-only")
    }

    @Test
    fun whatTheGroupLacksIsMarkedInTheMenuAndNotOffered() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val ping = MenuSchema(MenuPath.parse("tool/ping"), NodeKind.Command, emptyList(), emptyList(), listOf(Argument("address", ValueType.Text())))
        val tools = MenuSchema(MenuPath.parse("tool"), NodeKind.Directory, listOf("ping", "torch"), emptyList(), emptyList())
        val users = listOf(Item("*1", mapOf("name" to "rd-test-admin", "group" to "full")))
        val router = FakeRouter(mapOf("user" to users), schemas = mapOf("tool" to tools, "tool/ping" to ping), policies = setOf("read", "write", "sniff"))
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        waitUntil(timeoutMillis = 5_000) { tab.menu?.isNotEmpty() == true }
        onNodeWithTag("menu-search").performTextInput("torch")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasContentDescription("The user group lacks test")).fetchSemanticsNodes().isNotEmpty() }
        picture("menu-locked")

        tab.open(MenuEntry("Ping", "tool/ping"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("lacks the policies test", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasText("Start")).fetchSemanticsNodes().isEmpty(), "ping is not offered")

        tab.open(MenuEntry("Users", "user"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("rd-test-admin")).fetchSemanticsNodes().isNotEmpty() }
        for (button in listOf("New", "Remove")) assertTrue(onAllNodes(hasText(button)).fetchSemanticsNodes().isEmpty(), "no $button")
    }

    @Test
    fun aColumnTheReleaseLacksGoesAndAnOldNameStandsForTheNew() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val services = MenuPath.parse("ip/service")
        val arguments = listOf(Argument("port", ValueType.Integer()), Argument("address", ValueType.Text()))
        val schema = MenuSchema(services, NodeKind.List, emptyList(), listOf("print", "set"), arguments, lacks = setOf("available-from", "vrf", "max-sessions"))
        val rows = listOf(Item("*1", mapOf("name" to "api", "port" to "8728", "address" to "192.0.2.0/24")))
        val router = FakeRouter(mapOf(services.toString() to rows), schemas = mapOf(services.toString() to schema))
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Services", services.toString()))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("192.0.2.0/24")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasText("Available From")).fetchSemanticsNodes().isNotEmpty())
        assertTrue(onAllNodes(hasText("VRF")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun aColumnTheMonitorFillsInStaysThoughTheListLacksIt() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val interfaces = MenuPath.parse("interface")
        val lacks = setOf("tx-bits-per-second", "rx-bits-per-second")
        val schema = MenuSchema(interfaces, NodeKind.List, emptyList(), listOf("print", "set"), listOf(Argument("name", ValueType.Text())), lacks = lacks)
        val rows = listOf(Item("*1", mapOf("name" to "ether1", "type" to "ether")))
        val router = FakeRouter(mapOf(interfaces.toString() to rows), schemas = mapOf(interfaces.toString() to schema))
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Interfaces", interfaces.toString()))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("ether1")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasText("Tx")).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun aRuleTableSortsSearchesAndRemovesWithConfirmation() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val router = FakeRouter(mapOf("ip/firewall/filter" to rules))
        val storage = MemoryStorage()
        val tables = TableLayouts(storage)
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, tables)
        setContent {
            LaunchedEffect(Unit) { tables.keep() }
            NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) }
        }
        tab.open(MenuEntry("Firewall", "ip/firewall/filter"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("drop")).fetchSemanticsNodes().isNotEmpty() }
        picture("list-rules")

        assertTrue(top("input") < top("reject"), "the router order first")
        onNodeWithText("Chain").performClick()
        waitUntil(timeoutMillis = 5_000) { top("reject") < top("input") }
        assertEquals(listOf("chain"), tables["ip/firewall/filter"]?.sort?.map { it.column })
        waitUntil(timeoutMillis = 5_000) { runBlocking { storage.read("tables.json") }?.contains("\"chain\"") == true }
        val again = TableLayouts(storage)
        runBlocking { withTimeoutOrNull(300) { again.keep() } }
        assertEquals(listOf("chain"), again["ip/firewall/filter"]?.sort?.map { it.column })

        onNodeWithTag("find").performTextInput("web")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("1 of 3 items")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("accept").performClick()
        onNodeWithTag("table").performKeyInput { pressKey(Key.Delete) }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Remove 1 item?")).fetchSemanticsNodes().isNotEmpty() }
        picture("list-remove")
        onNode(hasText("Remove") and hasAnyAncestor(hasTestTag("confirm"))).performClick()
        waitUntil(timeoutMillis = 5_000) { router.removed.isNotEmpty() }
        assertEquals(listOf(listOf("*1")), router.removed)
    }

    @Test
    fun tableTimesShowCountsWithoutValues() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val router = FakeRouter(mapOf("ip/firewall/filter" to rules))
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Firewall", "ip/firewall/filter"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("reject")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("table-tools").performClick()
        onNodeWithText("Load times").performClick()
        val report = onNodeWithTag("load-times").fetchSemanticsNode().config[SemanticsProperties.Text].single().text
        assertTrue("Rows  3" in report && "Full response" in report)
        assertTrue("192.0.2.1" !in report && "forward" !in report && "reject" !in report)
        onNodeWithTag("close-tool").performClick()
        onNodeWithTag("tool-panel").assertDoesNotExist()
    }

    @Test
    fun namedViewRestoresTheSearchAndSurvivesReopening() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val router = FakeRouter(mapOf("ip/firewall/filter" to rules))
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Firewall", "ip/firewall/filter"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("reject")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("find").performTextInput("forward")
        onNodeWithTag("table-tools").performClick()
        onNodeWithText("Saved views").performClick()
        onNodeWithTag("view-name").performTextInput("WAN")
        onNodeWithTag("save-view").performClick()
        onNodeWithTag("close-tool").performClick()
        onNodeWithTag("find").performTextReplacement("")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("drop")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("table-tools").performClick()
        onNodeWithText("Saved views").performClick()
        onNodeWithTag("apply-view-WAN").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("2 of 3 items")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("drop").assertDoesNotExist()
        runBlocking { withTimeoutOrNull(900) { tab.tables.keep() } }
        val again = TableLayouts(storage)
        runBlocking { withTimeoutOrNull(300) { again.keep() } }
        assertEquals("forward", again["views:ip/firewall/filter"]?.views?.get("WAN")?.query)
    }

    @Test
    fun aFrozenTableSurvivesClosingItsPanel() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val router = FakeRouter(mapOf("ip/firewall/filter" to rules))
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Firewall", "ip/firewall/filter"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("reject")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("table-tools").performClick()
        onNodeWithText("Table changes").performClick()
        onNodeWithTag("pin-compare").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Frozen rows 3")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("close-tool").performClick()
        onNodeWithTag("table-tools").performClick()
        onNodeWithText("Table changes").performClick()
        onNodeWithTag("pin-compare").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Added 0, removed 0, changed 0")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun clientDetailsOpenTheSourceWithItsFilter() = runDesktopComposeUiTest(1100, 700) {
        Locale.setDefault(Locale.ENGLISH)
        val mac = "01:02:03:04:05:06"
        val client = Item("*1", mapOf("address" to "192.0.2.5", "mac-address" to mac, "interface" to "ether5"))
        val lease = Item("*2", mapOf("address" to "192.0.2.5", "mac-address" to mac, "host-name" to "workstation"))
        val device = FakeRouter(mapOf("ip/arp" to listOf(client), "ip/dhcp-server/lease" to listOf(lease)))
        val router = object : DeviceSession by device {
            private var requests = 0
            override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> {
                if (path.toString() == "ip/dhcp-server/lease" && ++requests == 2) {
                    return flow { throw DeviceException(ErrorCategory.PermissionDenied, "denied") }
                }
                return device.watch(path, filter, properties)
            }
        }
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("ARP", "ip/arp"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("192.0.2.5")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("192.0.2.5").performClick()
        onNodeWithTag("table-tools").performClick()
        onNodeWithText("Client details").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("workstation")).fetchSemanticsNodes().isNotEmpty() }
        waitUntil(timeoutMillis = 5_000) { !onNodeWithTag("update-related").fetchSemanticsNode().config.contains(SemanticsProperties.Disabled) }
        assertEquals(2, tab.workspace.windows.size)
        assertEquals(1, tab.clients.size)
        onNodeWithText("host-name=workstation", substring = true).assertDoesNotExist()
        picture("client-overview")
        onNodeWithText("Fields").performClick()
        onNodeWithText("host-name=workstation", substring = true).assertExists()
        onNodeWithTag("update-related").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Showing the previous result")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("host-name=workstation", substring = true).assertExists()
        onNodeWithTag("related-ip/dhcp-server/lease").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("filter-value")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(mac, onNodeWithTag("filter-value").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        assertEquals(3, tab.workspace.windows.size)
        assertEquals(1, tab.clients.size)
    }

    @Test
    fun aWifiRowOpensTheSameWindowAsItsDhcpLease() = runDesktopComposeUiTest(1150, 720) {
        Locale.setDefault(Locale.ENGLISH)
        val mac = "02:22:33:44:55:66"
        val wireless = "interface/wifi/registration-table"
        val lease = "ip/dhcp-server/lease"
        val registration = Item("*1", mapOf("mac-address" to mac, "interface" to "wifi2", "ssid" to "Test AP", "signal" to "-49",
            "tx-rate" to "864.7Mbps", "rx-rate" to "720Mbps", "channel" to "5180/ax/Ceee"))
        val device = Item("*2", mapOf("mac-address" to mac, "address" to "192.0.2.6", "host-name" to "mobile-test", "comment" to "Office phone"))
        val storage = MemoryStorage()
        val session = FakeRouter(mapOf(wireless to listOf(registration), lease to listOf(device)))
        val tab = RouterTab(session, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("WiFi", wireless))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText(mac)).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText(mac).performClick()
        onNodeWithTag("open-client").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("mobile-test")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Signal -49 dBm").assertExists()
        onNodeWithText("5180 MHz").assertExists()
        onNodeWithText("TX 864.7Mbps").assertExists()
        onNodeWithText("RX 720Mbps").assertExists()
        onNodeWithText("Office phone").assertExists()
        picture("client-wifi")
        val card = tab.workspace.windows.last()
        tab.openItem("DHCP Leases", MenuPath.parse(lease), device.id, listed = device.values)
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("open-client")).fetchSemanticsNodes().size == 2 }
        onAllNodes(hasTestTag("open-client")).onLast().performClick()
        waitUntil(timeoutMillis = 5_000) { tab.workspace.windows.last() === card }
        assertEquals(1, tab.clients.size)
        tab.workspace.close(card)
        assertTrue(tab.clients.isEmpty())
        assertEquals(1, tab.items.size)
        assertTrue(session.changed.isEmpty())
    }

    @Test
    fun aNarrowClientCardShowsThePortAndVlan() = runDesktopComposeUiTest(390, 844) {
        Locale.setDefault(Locale.ENGLISH)
        val host = Item("*2", mapOf("mac-address" to "02:22:33:44:55:66", "on-interface" to "ether9", "bridge" to "lan", "vid" to "100"))
        val storage = MemoryStorage()
        val session = FakeRouter(mapOf("interface/bridge/host" to listOf(host)))
        val tab = RouterTab(session, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme { CompositionLocalProvider(LocalCompact provides true) { MainScreen(tab, onDisconnect = {}) } } }
        tab.open(clientEntries("Client details", "interface/bridge/host", host.values).single())
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("ether9")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("VLAN 100", substring = true).assertExists()
        picture("client-narrow")
        onNodeWithText("Fields").performClick()
        onNodeWithTag("related-rows").performScrollToNode(hasTestTag("related-interface/bridge/host"))
        onNodeWithText("on-interface=ether9", substring = true).assertExists()
    }

    @Test
    fun checkingInterfaceUsageDoesNotRemoveAnything() = runDesktopComposeUiTest(1150, 720) {
        Locale.setDefault(Locale.ENGLISH)
        val port = Item("*1", mapOf("name" to "guest-vlan", "vlan-id" to "5", "interface" to "ether1"))
        val address = Item("*2", mapOf("interface" to "guest-vlan", "address" to "192.0.2.1/24"))
        val router = FakeRouter(mapOf("interface/vlan" to listOf(port), "ip/address" to listOf(address)))
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("VLAN", "interface/vlan"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("guest-vlan")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("guest-vlan").performClick()
        onNodeWithTag("table").performKeyInput { pressKey(Key.Delete) }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("usage-before-remove")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("usage-before-remove").performClick()
        waitUntil(timeoutMillis = 5_000) { !onNodeWithTag("update-related").fetchSemanticsNode().config.contains(SemanticsProperties.Disabled) }
        onNodeWithTag("related-rows").performScrollToNode(hasTestTag("related-ip/address"))
        onNodeWithText("address=192.0.2.1/24", substring = true).assertExists()
        onNodeWithTag("close-tool").performClick()
        onNodeWithTag("confirm").assertDoesNotExist()
        assertTrue(router.removed.isEmpty())
    }

    @Test
    fun findNextFollowsTheSortedTable() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val router = FakeRouter(mapOf("ip/firewall/filter" to rules))
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Firewall", "ip/firewall/filter"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("reject")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Action").performClick()
        onNodeWithText("Action", substring = true).performClick()
        waitUntil(timeoutMillis = 5_000) { top("reject") < top("accept") }
        onNodeWithTag("find").performTextInput("forward")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("2 of 3 items")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("find-next").performClick()
        onNodeWithContentDescription("Remove").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Remove 1 item?")).fetchSemanticsNodes().isNotEmpty() }
        onNode(hasText("Remove") and hasAnyAncestor(hasTestTag("confirm"))).performClick()
        waitUntil(timeoutMillis = 5_000) { router.removed.isNotEmpty() }
        assertEquals(listOf(listOf("*3")), router.removed)
    }

    // the rows of the fake stay, as those of a host that gives the number of a removed row to the next
    @Test
    fun aRemovedRowLeavesTheSelection() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val router = FakeRouter(mapOf("ip/firewall/filter" to rules))
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { CompositionLocalProvider(LocalSettings provides Settings(confirmRemoval = false)) { NetworkHelmTheme { MainScreen(tab, onDisconnect = {}) } } }
        tab.open(MenuEntry("Firewall", "ip/firewall/filter"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("reject")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("reject").performClick()
        onNodeWithText("Remove").performClick()
        waitUntil(timeoutMillis = 5_000) { router.removed.isNotEmpty() }
        waitForIdle()
        onNodeWithText("Remove").assertIsNotEnabled()
        onNodeWithTag("table").performKeyInput { pressKey(Key.Delete) }
        waitForIdle()
        assertEquals(1, router.removed.size)
    }

    @Test
    fun aDefaultEntryOfTheRouterStays() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val profiles = listOf(
            Item("*0", mapOf("name" to "rd-test-default", "default" to "true")),
            Item("*1", mapOf("name" to "rd-test-profile", "default" to "false")),
        )
        val router = FakeRouter(mapOf("ppp/profile" to profiles))
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { CompositionLocalProvider(LocalSettings provides Settings(confirmRemoval = false)) { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } } }
        tab.open(MenuEntry("Profiles", "ppp/profile"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("rd-test-profile")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("rd-test-default").performClick()
        onNodeWithText("Remove").assertIsNotEnabled()
        onNodeWithTag("table").performKeyInput { pressKey(Key.Delete) }
        onNodeWithText("rd-test-default").performMouseInput { doubleClick() }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Copy")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, onAllNodes(hasText("Remove")).fetchSemanticsNodes().size, "the dialog of the default has no Remove")
        onNodeWithText("Cancel").performClick()
        onNodeWithText("rd-test-profile").performClick()
        onNodeWithTag("table").performKeyInput { pressKey(Key.Delete) }
        waitUntil(timeoutMillis = 5_000) { router.removed.isNotEmpty() }
        assertEquals(listOf(listOf("*1")), router.removed)
    }

    @Test
    fun theSettingsOfTablesAndRemovalAreFollowed() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val router = FakeRouter(mapOf("ip/firewall/filter" to rules))
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        val settings = Settings(confirmRemoval = false, columnLines = true, resourceBar = false)
        setContent { CompositionLocalProvider(LocalSettings provides settings) { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } } }
        tab.open(MenuEntry("Firewall", "ip/firewall/filter"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("accept")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasText("x86_64 / CHR", substring = true)).fetchSemanticsNodes().isEmpty(), "the resource bar is off")
        picture("list-separators")
        onNodeWithText("accept").performClick()
        onNodeWithTag("table").performKeyInput { pressKey(Key.Delete) }
        waitUntil(timeoutMillis = 5_000) { router.removed.isNotEmpty() }
        assertEquals(listOf(listOf("*1")), router.removed)
        assertTrue(onAllNodes(hasText("Remove 1 item?")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun rulesKeepTheirNumbersWhenFiltered() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val tab = RouterTab(FakeRouter(mapOf("ip/firewall/filter" to rules)), "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Firewall", "ip/firewall/filter"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("3 items")).fetchSemanticsNodes().isNotEmpty() }
        fun numbers() = onAllNodes(hasTestTag("number")).fetchSemanticsNodes().map { it.config[SemanticsProperties.Text].joinToString() }
        assertEquals(listOf("0", "1", "2"), numbers())
        onNodeWithTag("quick").performClick()
        onAllNodes(hasText("forward")).onLast().performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("2 of 3 items")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(listOf("0", "2"), numbers())
    }

    @Test
    fun aNarrowFilterKeepsItsValueAndBothButtonsOnTheSecondLine() = runDesktopComposeUiTest(320, 320) {
        val lines = mutableStateListOf(FilterLine("dynamic"))
        setContent {
            NetworkHelmTheme(dark = true) {
                FilterBar(lines, listOf("dynamic"), mapOf("dynamic" to FilterField(null, flag = true)), { it }, { null })
            }
        }
        val field = onNodeWithTag("filter-column").fetchSemanticsNode().boundsInRoot
        val value = onNodeWithTag("filter-value").fetchSemanticsNode().boundsInRoot
        val add = onNodeWithTag("filter-add").fetchSemanticsNode().boundsInRoot
        assertTrue(value.top >= field.bottom && value.width >= 160f, "$field, $value")
        assertTrue(add.right <= 320f && add.width >= 20f && add.left >= value.right, "$value, $add")
        onNodeWithTag("filter-add").performClick()
        assertEquals(2, lines.size)
    }

    @Test
    fun leaseFlagsCanBePickedEvenWhenTheFirstRowHasNoFlag() = runDesktopComposeUiTest(1100, 700) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val path = "ip/dhcp-server/lease"
        val rows = listOf(
            Item("*1", mapOf("address" to "192.0.2.1")),
            Item("*2", mapOf("address" to "192.0.2.2", "dynamic" to "true")),
            Item("*3", mapOf("address" to "192.0.2.3", "dynamic" to "false")),
        )
        val tab = RouterTab(FakeRouter(mapOf(path to rows)), "192.0.2.10", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Leases", path))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("3 items")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("filter").performClick()
        onNodeWithTag("filter-column").performClick()
        onAllNodes(hasText("Dynamic")).onLast().performClick()
        onNodeWithTag("filter-value").performClick()
        onAllNodes(hasText("yes")).onLast().performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("1 of 3 items")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("filter-value").performClick()
        onAllNodes(hasText("no")).onLast().performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("2 of 3 items")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun anOpenTableRereadsItsRowsBeforeTheMenuFinishes() = runDesktopComposeUiTest(1100, 700) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val path = "ip/address"
        val rows = mutableMapOf(path to listOf(Item("*1", mapOf("address" to "192.0.2.1/24"))))
        val router = FakeRouter(rows)
        val reading = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val session = object : DeviceSession by router {
            override suspend fun packs(store: TextStore?): List<Pack> {
                reading.complete(Unit)
                finish.await()
                return emptyList()
            }

            override suspend fun forgetStructure() {
                rows[path] = rows.getValue(path) + Item("*2", mapOf("address" to "192.0.2.2/24", "interface" to "wg-az"))
            }
        }
        val tab = RouterTab(session, "192.0.2.10", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Addresses", path))
        waitUntil(timeoutMillis = 5_000) { reading.isCompleted && onAllNodes(hasText("192.0.2.1/24")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("reload-structure").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("192.0.2.2/24")).fetchSemanticsNodes().isNotEmpty() }
        finish.complete(Unit)
    }

    @Test
    fun theQuickFilterAndFilterLinesNarrowTheRows() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val tab = RouterTab(FakeRouter(mapOf("ip/firewall/filter" to rules)), "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Firewall", "ip/firewall/filter"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("3 items")).fetchSemanticsNodes().isNotEmpty() }

        onNodeWithTag("quick").performClick()
        onAllNodes(hasText("forward")).onLast().performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("2 of 3 items")).fetchSemanticsNodes().isNotEmpty() }

        onNodeWithTag("filter").performClick()
        onNodeWithTag("filter-column").performClick()
        onAllNodes(hasText("Protocol")).onLast().performClick()
        onNodeWithTag("filter-value").performTextInput("tcp")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("1 of 3 items")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("find").performTextInput("cc")
        waitForIdle()
        picture("list-filtered")

        onNodeWithTag("filter").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("1 of 3 items")).fetchSemanticsNodes().isNotEmpty() && onAllNodes(hasTestTag("filter-value")).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun rowsAndColumnsMoveByDraggingAndTheViewModesStay() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val router = FakeRouter(mapOf("ip/firewall/filter" to rules))
        val storage = MemoryStorage()
        val tables = TableLayouts(storage)
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, tables)
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Firewall", "ip/firewall/filter"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("drop")).fetchSemanticsNodes().isNotEmpty() }

        onNodeWithText("drop").performMouseInput {
            moveTo(center)
            press()
            repeat(5) { moveBy(Offset(0f, -12f)) }
            release()
        }
        waitUntil(timeoutMillis = 5_000) { router.moved.isNotEmpty() }
        assertEquals<Pair<List<String>, String?>>(listOf("*2") to "*1", router.moved.single(), "the dragged rule goes before the first one")

        onNodeWithText("Chain").performMouseInput {
            moveTo(center)
            press()
            repeat(5) { moveBy(Offset(-25f, 0f)) }
            release()
        }
        waitUntil(timeoutMillis = 5_000) { tables["ip/firewall/filter"]?.columns?.take(2) == listOf("chain", "action") }
        assertTrue(tables["ip/firewall/filter"]?.sort.isNullOrEmpty(), "dragging a header does not sort by it")

        onNodeWithTag("categories").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("input")).fetchSemanticsNodes().size == 2 && top("reject") < top("drop") }
        picture("list-categories")

        onNodeWithTag("detail").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Dst. Port 443")).fetchSemanticsNodes().isNotEmpty() }
        picture("list-detail")
        waitUntil(timeoutMillis = 5_000) { tables["ip/firewall/filter"]?.let { it.detail && it.categories } == true }
    }

    @Test
    fun theColumnsMenuMovesAShownColumnRightAndLeft() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val tables = TableLayouts(storage)
        val tab = RouterTab(FakeRouter(mapOf("ip/firewall/filter" to rules)), "192.0.2.1", bundledPacks().values, storage, tables)
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Firewall", "ip/firewall/filter"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("drop")).fetchSemanticsNodes().isNotEmpty() }
        fun arrow(tag: String) {
            // the button stays in the corner of the header however wide the columns are
            if (onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isEmpty()) onNodeWithTag("columns").performClick()
            waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag(tag).performClick()
        }

        arrow("right-action")
        waitUntil(timeoutMillis = 5_000) { tables["ip/firewall/filter"]?.columns?.take(2) == listOf("chain", "action") }
        assertTrue(tables["ip/firewall/filter"]?.sort.isNullOrEmpty(), "an arrow does not sort by the column")
        arrow("left-action")
        waitUntil(timeoutMillis = 5_000) { tables["ip/firewall/filter"]?.columns?.take(2) == listOf("action", "chain") }
    }

    @Test
    fun columnsChosenOnceGoBackToThoseOfTheWindowFromTheColumnsMenu() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val tables = TableLayouts(storage)
        tables["ip/firewall/filter"] = TableLayout(columns = listOf("chain", "protocol"))
        val tab = RouterTab(FakeRouter(mapOf("ip/firewall/filter" to rules)), "192.0.2.1", bundledPacks().values, storage, tables)
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Firewall", "ip/firewall/filter"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("forward")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasText("Action")).fetchSemanticsNodes().isEmpty(), "the chosen columns stand alone")
        onNodeWithTag("columns").performClick()
        onNodeWithTag("columns-default").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Action")).fetchSemanticsNodes().isNotEmpty() }
        waitUntil(timeoutMillis = 5_000) { tables["ip/firewall/filter"]?.columns.isNullOrEmpty() }
        onNodeWithTag("columns").performClick()
        assertTrue(onAllNodes(hasTestTag("columns-default")).fetchSemanticsNodes().isEmpty(), "nothing to reset once the columns are the window's")
    }

    @Test
    fun commentsStandAboveTheRowsInAColumnOrAway() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val path = MenuPath.parse("ip/firewall/filter")
        val schema = MenuSchema(path, NodeKind.List, emptyList(), listOf("add", "print", "remove", "set"), listOf(Argument("comment", ValueType.Text()), Argument("disabled", ValueType.YesNo)))
        val storage = MemoryStorage()
        val tables = TableLayouts(storage)
        val tab = RouterTab(FakeRouter(mapOf(path.toString() to rules), schemas = mapOf(path.toString() to schema)), "192.0.2.1", bundledPacks().values, storage, tables)
        setContent {
            LaunchedEffect(Unit) { tables.keep() }
            NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) }
        }
        tab.open(MenuEntry("Firewall", path.toString()))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("drop")).fetchSemanticsNodes().isNotEmpty() }
        val column = hasText("Comment") and hasAnyAncestor(hasTestTag("table"))
        fun choose(mode: String) {
            onNodeWithTag("comments").performClick()
            waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText(mode)).fetchSemanticsNodes().isNotEmpty() }
            onNodeWithText(mode).performClick()
        }

        assertTrue(top("web") < top("accept"), "a line above its row")
        assertTrue(onAllNodes(column).fetchSemanticsNodes().isEmpty())
        choose("In a column")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(column).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(top("accept"), top("web"), "a cell of its row")
        choose("Hidden")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("web")).fetchSemanticsNodes().isEmpty() }
        assertTrue(onAllNodes(column).fetchSemanticsNodes().isEmpty())
        onNodeWithTag("find").performTextInput("web")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("1 of 3 items")).fetchSemanticsNodes().isNotEmpty() }

        waitUntil(timeoutMillis = 5_000) { runBlocking { storage.read("tables.json") }?.contains("Hidden") == true }
        val again = TableLayouts(storage)
        runBlocking { withTimeoutOrNull(300) { again.keep() } }
        assertEquals(CommentMode.Hidden, again[path.toString()]?.comments)
    }

    @Test
    fun whatTheRouterTellsOfARowStandsAboveItInRedAndIsNoColumn() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val path = MenuPath.parse("interface/wireless")
        val schema = MenuSchema(path, NodeKind.List, emptyList(), listOf("print", "set"), listOf(Argument("name", ValueType.Text()), Argument("comment", ValueType.Text())))
        val rows = listOf(
            Item("*1", mapOf("name" to "wlan1", "type" to "wlan", ABOUT to "managed by CAPsMAN,channel: 2462/20/gn(17dBm), SSID: service")),
            Item("*2", mapOf("name" to "wlan2", "type" to "wlan")),
        )
        val storage = MemoryStorage()
        val tab = RouterTab(FakeRouter(mapOf(path.toString() to rows), schemas = mapOf(path.toString() to schema)), "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Wireless", path.toString()))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("wlan2")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("row-notice").assertTextEquals("managed by CAPsMAN, channel: 2462/20/gn(17dBm), SSID: service")
        assertTrue(top("managed by CAPsMAN, channel: 2462/20/gn(17dBm), SSID: service") < top("wlan1"), "a line above its row")
        assertTrue(onAllNodes(hasText("About") and hasAnyAncestor(hasTestTag("table"))).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun aTableShowsCommentsAsTheSettingsSayUntilItGetsAModeOfItsOwn() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val path = MenuPath.parse("ip/firewall/filter")
        val schema = MenuSchema(path, NodeKind.List, emptyList(), listOf("add", "print", "remove", "set"), listOf(Argument("comment", ValueType.Text()), Argument("disabled", ValueType.YesNo)))
        val storage = MemoryStorage()
        val tables = TableLayouts(storage)
        val tab = RouterTab(FakeRouter(mapOf(path.toString() to rules), schemas = mapOf(path.toString() to schema)), "192.0.2.1", bundledPacks().values, storage, tables)
        var settings by mutableStateOf(Settings(comments = CommentMode.InColumn))
        setContent { CompositionLocalProvider(LocalSettings provides settings) { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } } }
        tab.open(MenuEntry("Firewall", path.toString()))
        val column = hasText("Comment") and hasAnyAncestor(hasTestTag("table"))
        fun choose(mode: String) {
            onNodeWithTag("comments").performClick()
            waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText(mode)).fetchSemanticsNodes().isNotEmpty() }
            onNodeWithText(mode).performClick()
        }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(column).fetchSemanticsNodes().isNotEmpty() }
        settings = Settings(comments = CommentMode.Hidden)
        waitUntil(timeoutMillis = 5_000) { onAllNodes(column).fetchSemanticsNodes().isEmpty() && onAllNodes(hasText("web")).fetchSemanticsNodes().isEmpty() }
        onNodeWithContentDescription("Comments").assertExists()

        choose("In a column")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(column).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithContentDescription("Comments: this table has a mode of its own").assertExists()
        settings = Settings(comments = CommentMode.Above)
        waitForIdle()
        assertTrue(onAllNodes(column).fetchSemanticsNodes().isNotEmpty(), "the mode of the table stands")
        assertEquals(CommentMode.InColumn, tables[path.toString()]?.comments)

        choose("Above rows")
        waitUntil(timeoutMillis = 5_000) { tables[path.toString()]?.comments == CommentMode.Above }
        settings = Settings(comments = CommentMode.Hidden)
        waitForIdle()
        assertTrue(onAllNodes(hasText("web")).fetchSemanticsNodes().isNotEmpty(), "a mode of its own that the settings had stands too")

        choose("As in the settings (Hidden)")
        waitUntil(timeoutMillis = 5_000) { tables[path.toString()]?.comments == null }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("web")).fetchSemanticsNodes().isEmpty() }
        onNodeWithContentDescription("Comments").assertExists()
    }

    @Test
    fun aChangeOfTheSettingsTakesAnOpenTableWithAModeOfItsOwnBackToThem() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val path = MenuPath.parse("ip/firewall/filter")
        val schema = MenuSchema(path, NodeKind.List, emptyList(), listOf("add", "print", "remove", "set"), listOf(Argument("comment", ValueType.Text()), Argument("disabled", ValueType.YesNo)))
        val storage = MemoryStorage()
        val tables = TableLayouts(storage)
        val tab = RouterTab(FakeRouter(mapOf(path.toString() to rules), schemas = mapOf(path.toString() to schema)), "192.0.2.1", bundledPacks().values, storage, tables)
        var settings by mutableStateOf(Settings(comments = CommentMode.Above))
        setContent { CompositionLocalProvider(LocalSettings provides settings) { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } } }
        tab.open(MenuEntry("Firewall", path.toString()))
        val column = hasText("Comment") and hasAnyAncestor(hasTestTag("table"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("web")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("comments").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Hidden")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Hidden").performClick()
        waitUntil(timeoutMillis = 5_000) { tables[path.toString()]?.comments == CommentMode.Hidden && onAllNodes(hasText("web")).fetchSemanticsNodes().isEmpty() }

        // what the settings dialog does with a new mode
        settings = Settings(comments = CommentMode.InColumn)
        tables.followComments()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(column).fetchSemanticsNodes().isNotEmpty() }
        assertNull(tables[path.toString()]?.comments)
        onNodeWithContentDescription("Comments").assertExists()
    }

    @Test
    fun aDisabledRowFadesThoughTheRouterCallsItInvalidToo() {
        val switch = Argument("disabled", ValueType.YesNo)
        assertEquals(RowTone.Faded, tone(Item("*1", mapOf("disabled" to "true", "invalid" to "true")), switch))
        assertEquals(RowTone.Normal, tone(Item("*2", mapOf("disabled" to "false", "invalid" to "true")), switch))
    }

    @Test
    fun countersComeLiveAndALostLinkIsShown() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val router = FakeRouter(mapOf("ip/firewall/filter" to rules))
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Firewall", "ip/firewall/filter"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("drop")).fetchSemanticsNodes().isNotEmpty() }

        assertEquals(listOf(Triple("ip/firewall/filter", listOf("bytes", "packets"), null)), router.polled.toList())
        tab.openItem("Filter Rules", MenuPath.parse("ip/firewall/filter"), "*1")
        waitUntil(timeoutMillis = 5_000) { router.polled.size == 2 }
        assertEquals(Triple("ip/firewall/filter", listOf("bytes", "packets"), Filter.Equals(".id", "*1")), router.polled.last())
        tab.workspace.close(tab.workspace.windows.last())
        assertTrue(tab.items.isEmpty(), "the dialog closed leaves nothing behind")

        router.counted.tryEmit(mapOf("*1" to mapOf("bytes" to "123456", "packets" to "789")))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("120.6 KiB")).fetchSemanticsNodes().isNotEmpty() }
        router.counted.tryEmit(mapOf("*1" to mapOf("bytes" to "1536000", "packets" to "790")))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("1500.0 KiB")).fetchSemanticsNodes().isNotEmpty() }

        onNodeWithText("Live").performClick()
        router.counted.tryEmit(mapOf("*1" to mapOf("bytes" to "1600000", "packets" to "791")))
        Thread.sleep(300)
        waitForIdle()
        assertTrue(onAllNodes(hasText("791")).fetchSemanticsNodes().isEmpty(), "held while paused")
        picture("list-paused")
        onNodeWithText("Paused").performClick()
        router.counted.tryEmit(mapOf("*1" to mapOf("bytes" to "1700000", "packets" to "792")))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("792")).fetchSemanticsNodes().isNotEmpty() }

        val polled = router.polled.size
        val before = top("792")
        router.link.value = LinkState.Reconnecting
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("The connection is lost, reconnecting…")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(before, top("792"), "the windows stay where they were")
        assertTrue(onNodeWithTag("link-strip").fetchSemanticsNode().positionInRoot.y > before, "the strip stands below the windows")
        picture("list-link-lost")
        router.link.value = LinkState.Up
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("The connection is lost, reconnecting…")).fetchSemanticsNodes().isEmpty() }
        waitUntil(timeoutMillis = 5_000) { router.polled.size > polled }
    }

    @Test
    fun listsWhereNothingMovesAreNotPrintedAgain() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val arp = listOf(Item("*1", mapOf("address" to "192.0.2.7", "mac-address" to "02:00:00:00:00:07", "interface" to "ether1", "status" to "reachable")))
        val log = listOf(Item("*2", mapOf("time" to "10:00:00", "topics" to "system,info", "message" to "link up")))
        val router = FakeRouter(mapOf("ip/arp" to arp, "log" to log))
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("ARP", "ip/arp"))
        tab.open(MenuEntry("Log", "log"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("192.0.2.7")).fetchSemanticsNodes().isNotEmpty() && onAllNodes(hasText("link up")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(emptyList(), router.polled.toList())
    }

    @Test
    fun actionsOfThePackRunOnTheSelectedRows() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val path = MenuPath.parse("ip/firewall/filter")
        val schema = MenuSchema(path, NodeKind.List, emptyList(), listOf("print", "remove", "reset-counters", "reset-counters-all", "set"), emptyList())
        val router = FakeRouter(mapOf(path.toString() to rules), schemas = mapOf(path.toString() to schema))
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Firewall", path.toString()))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("drop")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("accept").performClick()
        onNodeWithText("Actions").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Reset Counters")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Reset Counters").performClick()
        waitUntil(timeoutMillis = 5_000) { router.ran.isNotEmpty() }
        assertEquals(listOf("ip/firewall/filter/reset-counters" to mapOf("numbers" to "*1")), router.ran.toList())
    }

    private fun SkikoComposeUiTest.rulesToCopy(clip: FakeClipboard): FakeRouter {
        Locale.setDefault(Locale.ENGLISH)
        val path = MenuPath.parse("ip/firewall/filter")
        val arguments = listOf(
            Argument("chain", ValueType.Text()), Argument("action", ValueType.Enumeration()), Argument("protocol", ValueType.Text()),
            Argument("dst-port", ValueType.PortList), Argument("comment", ValueType.Text()), Argument("disabled", ValueType.YesNo),
        )
        val schema = MenuSchema(path, NodeKind.List, emptyList(), listOf("add", "print", "remove", "set"), arguments)
        val router = FakeRouter(mapOf(path.toString() to rules), schemas = mapOf(path.toString() to schema))
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { CompositionLocalProvider(LocalClipboard provides clip) { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } } }
        tab.open(MenuEntry("Firewall", path.toString()))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("drop")).fetchSemanticsNodes().isNotEmpty() }
        return router
    }

    @Test
    fun aCopiedRowPastesAsANewOne() = runDesktopComposeUiTest(1100, 700) {
        val clip = FakeClipboard()
        val router = rulesToCopy(clip)
        onNodeWithText("accept").performClick()
        onNodeWithTag("table").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.C) } }
        waitUntil(timeoutMillis = 5_000) { clip.entry != null }
        assertEquals("/ip firewall filter add chain=forward protocol=tcp dst-port=443 comment=web", runBlocking { clip.readText() })

        onNodeWithTag("table").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.V) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Add 1 item from the clipboard?")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Paste").performClick()
        waitUntil(timeoutMillis = 5_000) { router.added.isNotEmpty() }
        assertEquals(mapOf("chain" to "forward", "protocol" to "tcp", "dst-port" to "443", "comment" to "web"), router.added.single())
    }

    @Test
    fun shiftInsertPastesIntoTheFocusedFieldOrTable() = runDesktopComposeUiTest(1100, 700) {
        val clip = FakeClipboard()
        val router = rulesToCopy(clip)
        runBlocking { clip.writeText("web") }
        onNodeWithTag("find").performClick()
        onNodeWithTag("find").performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.Insert) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("1 of 3 items")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("confirm").assertDoesNotExist()
        onNodeWithText("accept").performClick()
        runBlocking { clip.writeText("/ip firewall filter add chain=input action=drop") }
        onNodeWithTag("table").performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.Insert) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Add 1 item from the clipboard?")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(router.added.isEmpty())
        onNodeWithText("Paste").performClick()
        waitUntil(timeoutMillis = 5_000) { router.added.isNotEmpty() }
        assertEquals(mapOf("chain" to "input", "action" to "drop"), router.added.single())
    }

    @Test
    fun aRowHasAMenuOfWhatTheKeysDo() = runDesktopComposeUiTest(1100, 700) {
        val clip = FakeClipboard()
        rulesToCopy(clip)
        onNodeWithText("drop").performMouseInput { rightClick() }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Ctrl+C")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(listOf("Enter", "Ctrl+V / Shift+Ins", "Ctrl+E", "Ctrl+M", "Del").all { onAllNodes(hasText(it)).fetchSemanticsNodes().isNotEmpty() })
        assertTrue(onAllNodes(hasText("Ctrl+Shift+E")).fetchSemanticsNodes().isEmpty(), "the rule is off already")
        picture("list-row-menu")
        onNodeWithText("Copy as command").performClick()
        waitUntil(timeoutMillis = 5_000) { clip.entry != null }
        assertEquals("/ip firewall filter add chain=input action=drop disabled=yes", runBlocking { clip.readText() })
        assertTrue(onAllNodes(hasText("Ctrl+C")).fetchSemanticsNodes().isEmpty(), "the menu closes")
    }

    @Test
    fun theClientConfigOfAPeerShowsWithItsKeyHidden() = runDesktopComposeUiTest(1000, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val path = MenuPath.parse("interface/wireguard/peers")
        val schema = MenuSchema(path, NodeKind.List, emptyList(), listOf("add", "print", "remove", "set", "show-client-config"), emptyList())
        val peers = listOf(Item("*1", mapOf("name" to "rd-test-peer", "interface" to "wg1")))
        val conf = "[Interface]\nPrivateKey = client-private\nAddress = 192.0.2.2/32\n\n[Peer]\nPublicKey = router-public\nEndpoint = 192.0.2.1:51820"
        val clients = mapOf("$path/show-client-config" to listOf(Item("", mapOf("conf" to "\n$conf\n"))))
        val router = FakeRouter(mapOf(path.toString() to peers), schemas = mapOf(path.toString() to schema), output = clients)
        val clip = FakeClipboard()
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { CompositionLocalProvider(LocalClipboard provides clip) { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } } }
        tab.open(MenuEntry("Peers", path.toString()))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("rd-test-peer")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("rd-test-peer").performClick()
        onNodeWithText("Client Config").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("output")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(listOf("$path/show-client-config" to mapOf("number" to "*1")), router.ran.toList())
        assertTrue(onAllNodes(hasText("PrivateKey = $HiddenValue", substring = true)).fetchSemanticsNodes().isNotEmpty())
        assertTrue(onAllNodes(hasText("PublicKey = router-public", substring = true)).fetchSemanticsNodes().isNotEmpty())
        picture("output-hidden")
        onNodeWithContentDescription("Show the value").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("PrivateKey = client-private", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        picture("output-shown")
        onNodeWithText("Copy").performClick()
        waitUntil(timeoutMillis = 5_000) { clip.entry != null }
        assertEquals(conf, runBlocking { clip.readText() })
        onNodeWithText("Close").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("output")).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun aClipboardHeldByAnotherProgramLeavesTheOutputStandingAndSaysSo() = runDesktopComposeUiTest(1000, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val held = object : Clipboard {
            override suspend fun getClipEntry(): ClipEntry? = null
            override suspend fun setClipEntry(clipEntry: ClipEntry?) {
                throw IllegalStateException("cannot open system clipboard")
            }
        }
        val path = MenuPath.parse("interface/wireguard/peers")
        val schema = MenuSchema(path, NodeKind.List, emptyList(), listOf("add", "print", "remove", "set", "show-client-config"), emptyList())
        val peers = listOf(Item("*1", mapOf("name" to "rd-test-peer", "interface" to "wg1")))
        val clients = mapOf("$path/show-client-config" to listOf(Item("", mapOf("conf" to "[Interface]\nAddress = 192.0.2.2/32"))))
        val router = FakeRouter(mapOf(path.toString() to peers), schemas = mapOf(path.toString() to schema), output = clients)
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { CompositionLocalProvider(LocalClipboard provides held) { NetworkHelmTheme(dark = true) { HintHost { MainScreen(tab, onDisconnect = {}) } } } }
        tab.open(MenuEntry("Peers", path.toString()))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("rd-test-peer")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("rd-test-peer").performClick()
        onNodeWithText("Client Config").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("output")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Copy").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("copy-notice")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("copy-notice").assertTextEquals("The clipboard could not be written.")
        onNodeWithTag("output").assertExists()
    }

    @Test
    fun aLoneActionIsAButtonOfItsOwn() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val path = MenuPath.parse("ip/hotspot/user")
        val schema = MenuSchema(path, NodeKind.List, emptyList(), listOf("print", "remove", "reset-counters", "set"), emptyList())
        val users = listOf(Item("*1", mapOf("name" to "rd-test", "server" to "all")), Item("*2", mapOf("name" to "rd-test-2", "server" to "all")))
        val router = FakeRouter(mapOf(path.toString() to users), schemas = mapOf(path.toString() to schema))
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Users", path.toString()))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("rd-test-2")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasText("Actions")).fetchSemanticsNodes().isEmpty(), "no list behind a button for one command")
        onNodeWithText("Reset Counters").assertIsNotEnabled()
        onNodeWithText("rd-test-2").performClick()
        onNodeWithText("Reset Counters").performClick()
        waitUntil(timeoutMillis = 5_000) { router.ran.isNotEmpty() }
        assertEquals(listOf("ip/hotspot/user/reset-counters" to mapOf("numbers" to "*2")), router.ran.toList())
    }

    @Test
    fun theMenuOfARowHasTheCommandsOfThePath() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val path = MenuPath.parse("ip/hotspot/user")
        val schema = MenuSchema(path, NodeKind.List, emptyList(), listOf("print", "remove", "reset-counters", "set"), emptyList())
        val users = listOf(Item("*1", mapOf("name" to "rd-test", "server" to "all")), Item("*2", mapOf("name" to "rd-test-2", "server" to "all")))
        val router = FakeRouter(mapOf(path.toString() to users), schemas = mapOf(path.toString() to schema))
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Users", path.toString()))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("rd-test-2")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("rd-test-2").performMouseInput { rightClick() }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Reset Counters")).fetchSemanticsNodes().size == 2 }
        onAllNodes(hasText("Reset Counters")).onLast().performClick()
        waitUntil(timeoutMillis = 5_000) { router.ran.isNotEmpty() }
        assertEquals(listOf("ip/hotspot/user/reset-counters" to mapOf("numbers" to "*2")), router.ran.toList())
    }

    @Test
    fun passwordsStandAsDotsUntilTheyAreAskedFor() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val path = MenuPath.parse("ppp/secret")
        val schema = MenuSchema(path, NodeKind.List, emptyList(), listOf("add", "print", "remove", "set"), listOf(Argument("name", ValueType.Text()), Argument("password", ValueType.Text())))
        val secrets = listOf(Item("*1", mapOf("name" to "rd-test", "password" to "rd-test-word")))
        val storage = MemoryStorage()
        val layouts = TableLayouts(storage)
        layouts[path.toString()] = TableLayout(columns = listOf("name", "password"))
        val tab = RouterTab(FakeRouter(mapOf(path.toString() to secrets), schemas = mapOf(path.toString() to schema)), "192.0.2.1", bundledPacks().values, storage, layouts)
        var settings by mutableStateOf(Settings())
        setContent { CompositionLocalProvider(LocalSettings provides settings) { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } } }
        tab.open(MenuEntry("PPP", path.toString()))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("rd-test")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("detail").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Password $HiddenValue")).fetchSemanticsNodes().isNotEmpty() }

        onNodeWithTag("find").performTextInput("word")
        onNodeWithText("Name rd-test").assertDoesNotExist()
        onNodeWithTag("find").performTextReplacement("")

        onNodeWithText("Name rd-test").performMouseInput { doubleClick() }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("field-password")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("field-password").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
        assertTrue("rd-test-word" !in drawn("field-password"), "hidden in the dialog")
        picture("dialog-hidden-password")
        onNodeWithContentDescription("Show the value").performClick()
        waitUntil(timeoutMillis = 5_000) { drawn("field-password") == "rd-test-word" }
        assertTrue(onAllNodes(hasContentDescription("Hide the value")).fetchSemanticsNodes().isNotEmpty())

        tab.journal.append(EditRecord(Clock.System.now(), "192.0.2.1", path, EditKind.Set, listOf("*1"), mapOf("password" to "rd-test-word"), mapOf("password" to "rd-test-new")))
        tab.openJournal("Journal")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("/ppp secret set *1 password=\"$HiddenValue\"")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasText("rd-test-new", substring = true)).fetchSemanticsNodes().isEmpty(), "hidden in the journal")
        picture("list-hidden-passwords")

        settings = Settings(hidePasswords = false)
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Password rd-test-word")).fetchSemanticsNodes().isNotEmpty() }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("/ppp secret set *1 password=rd-test-new")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password)).fetchSemanticsNodes().isEmpty(), "an ordinary line in the dialog")
    }

    @Test
    fun theFlagsOfAListWithoutAPackTakeNoColumns() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val path = MenuPath.parse("ip/vrf")
        val router = FakeRouter(mapOf(path.toString() to listOf(Item("*0", mapOf("dynamic" to "true", "invalid" to "false", "name" to "main", "interfaces" to "all")))))
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("VRF", path.toString()))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("main")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasText("Interfaces")).fetchSemanticsNodes().isNotEmpty())
        assertTrue(onAllNodes(hasText("Dynamic")).fetchSemanticsNodes().isEmpty())
        assertTrue(onAllNodes(hasText("Invalid")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun servicesComeSortedByName() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val path = MenuPath.parse("ip/service")
        val router = FakeRouter(mapOf(path.toString() to listOf(Item("*1", mapOf("name" to "www", "port" to "80")), Item("*2", mapOf("name" to "ftp", "port" to "21")))))
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Services", path.toString()))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("www")).fetchSemanticsNodes().isNotEmpty() && onAllNodes(hasText("ftp")).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        assertTrue(onNodeWithText("ftp").fetchSemanticsNode().boundsInRoot.top < onNodeWithText("www").fetchSemanticsNode().boundsInRoot.top)
    }

    @Test
    fun resolveMoveMapsFilteredGroupedAndDynamicDropsToRealRowTargets() {
        val mixed = listOf(
            Item("*0", mapOf("chain" to "forward", "dynamic" to "true")),
            Item("*1", mapOf("chain" to "srcnat", "comment" to "s1")),
            Item("*2", mapOf("chain" to "dstnat", "comment" to "d1")),
            Item("*3", mapOf("chain" to "srcnat", "comment" to "s2")),
            Item("*4", mapOf("chain" to "dstnat", "comment" to "d2")),
            Item("*5", mapOf("chain" to "srcnat", "comment" to "s3")),
        )
        assertEquals(listOf("*4") to "*1", resolveMove(mixed, mixed, listOf("*4"), "*0"))
        assertNull(resolveMove(mixed, mixed, listOf("*1"), "*0"))
        assertNull(resolveMove(mixed, mixed, listOf("*0"), "*1"))

        val dstnat = mixed.filter { it["chain"] == "dstnat" }
        assertEquals(listOf("*4") to "*2", resolveMove(mixed, dstnat, listOf("*4"), "*2"))
        assertEquals(listOf("*2") to "*5", resolveMove(mixed, dstnat, listOf("*2"), null))

        assertEquals(listOf("*4") to "*2", resolveMove(mixed, mixed, listOf("*4"), "*2", grouping = "chain"))
        assertEquals(listOf("*2") to "*5", resolveMove(mixed, mixed, listOf("*2"), "*0", grouping = "chain"))
        assertEquals(listOf("*3") to "*1", resolveMove(mixed, mixed, listOf("*3"), "*2", grouping = "chain"))
        assertEquals(listOf("*1") to null, resolveMove(mixed, mixed, listOf("*1"), null, grouping = "chain"))
        assertNull(resolveMove(mixed, mixed, listOf("*1", "*2"), "*3", grouping = "chain"))
    }

    @Test
    fun firewallRulesMoveByDraggingInEveryTabEvenFilteredGroupedOrSorted() =runDesktopComposeUiTest(1100, 700) {
        Locale.setDefault(Locale.ENGLISH)
        val filterRows = listOf(
            Item("*0", mapOf("chain" to "forward", "action" to "passthrough", "comment" to "fasttrack-dummy", "dynamic" to "true")),
            Item("*1", mapOf("chain" to "input", "action" to "accept", "comment" to "f-one")),
            Item("*2", mapOf("chain" to "forward", "action" to "drop", "comment" to "f-two")),
        )
        val natRows = listOf(
            Item("*10", mapOf("chain" to "srcnat", "action" to "masquerade", "comment" to "nat-src-1")),
            Item("*11", mapOf("chain" to "dstnat", "action" to "dst-nat", "comment" to "nat-dst-1")),
            Item("*12", mapOf("chain" to "srcnat", "action" to "src-nat", "comment" to "nat-src-2")),
            Item("*13", mapOf("chain" to "dstnat", "action" to "dst-nat", "comment" to "nat-dst-2")),
        )
        val mangleRows = listOf(
            Item("*20", mapOf("chain" to "prerouting", "action" to "mark-connection", "comment" to "m-one")),
            Item("*21", mapOf("chain" to "postrouting", "action" to "mark-packet", "comment" to "m-two")),
        )
        val rawRows = listOf(
            Item("*30", mapOf("chain" to "prerouting", "action" to "notrack", "comment" to "r-one")),
            Item("*31", mapOf("chain" to "output", "action" to "drop", "comment" to "r-two")),
        )
        val router = FakeRouter(
            mapOf(
                "ip/firewall/filter" to filterRows,
                "ip/firewall/nat" to natRows,
                "ip/firewall/mangle" to mangleRows,
                "ip/firewall/raw" to rawRows,
            ),
        )
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Firewall", "ip/firewall/filter"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("f-two")).fetchSemanticsNodes().isNotEmpty() }

        fun dragAbove(fromText: String, targetText: String) {
            val from = onNodeWithText(fromText).fetchSemanticsNode().boundsInRoot.center
            val target = onNodeWithText(targetText).fetchSemanticsNode().boundsInRoot
            val dest = Offset(target.center.x, target.top + 2f)
            onNodeWithTag("table").performMouseInput {
                val root = onNodeWithTag("table").fetchSemanticsNode().positionInRoot
                moveTo(from - root)
                press()
                moveTo((from + dest) / 2f - root)
                moveTo(dest - root)
                release()
            }
        }

        dragAbove("f-two", "fasttrack-dummy")
        waitUntil(timeoutMillis = 5_000) { router.moved.size == 1 }
        assertEquals(listOf("*2") to "*1", router.moved.last())

        onNodeWithText("NAT").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("nat-dst-2")).fetchSemanticsNodes().isNotEmpty() }
        dragAbove("nat-dst-2", "nat-src-1")
        waitUntil(timeoutMillis = 5_000) { router.moved.size == 2 }
        assertEquals(listOf("*13") to "*10", router.moved.last())

        onNodeWithTag("quick").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("dstnat")).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText("dstnat")).onLast().performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("nat-src-1")).fetchSemanticsNodes().isEmpty() }
        dragAbove("nat-dst-2", "nat-dst-1")
        waitUntil(timeoutMillis = 5_000) { router.moved.size == 3 }
        assertEquals(listOf("*13") to "*11", router.moved.last())

        onNodeWithTag("quick").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("all")).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText("all")).onLast().performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("nat-src-1")).fetchSemanticsNodes().isNotEmpty() }

        onNodeWithTag("categories").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("nat-dst-1")).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        dragAbove("nat-src-2", "nat-src-1")
        waitUntil(timeoutMillis = 5_000) { router.moved.size == 4 }
        assertEquals(listOf("*12") to "*10", router.moved.last())

        onNodeWithText("Mangle").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("m-two")).fetchSemanticsNodes().isNotEmpty() }
        dragAbove("m-two", "m-one")
        waitUntil(timeoutMillis = 5_000) { router.moved.size == 5 }
        assertEquals(listOf("*21") to "*20", router.moved.last())

        onNodeWithText("Raw").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("r-two")).fetchSemanticsNodes().isNotEmpty() }
        dragAbove("r-two", "r-one")
        waitUntil(timeoutMillis = 5_000) { router.moved.size == 6 }
        assertEquals(listOf("*31") to "*30", router.moved.last())

        // the router holds r-one before r-two: dropped there in the sorted table, it moves nowhere, and the table shows the order of the router
        onNodeWithText("Chain").performClick()
        waitUntil(timeoutMillis = 5_000) { top("r-two") < top("r-one") }
        dragAbove("r-one", "r-two")
        waitUntil(timeoutMillis = 5_000) { top("r-one") < top("r-two") }
        assertEquals(6, router.moved.size)

        onNodeWithText("Chain").performClick()
        onNodeWithText("Chain ▲").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Chain ▼")).fetchSemanticsNodes().isNotEmpty() }
        dragAbove("r-two", "r-one")
        waitUntil(timeoutMillis = 5_000) { router.moved.size == 7 }
        assertEquals(listOf("*31") to "*30", router.moved.last())
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Chain ▼")).fetchSemanticsNodes().isEmpty() }
    }
}
