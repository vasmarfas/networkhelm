package com.vasmarfas.networkhelm.ui.main

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.dp
import com.vasmarfas.networkhelm.FakeRouter
import com.vasmarfas.networkhelm.app.MemoryStorage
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
import com.vasmarfas.networkhelm.packs.PackForm
import com.vasmarfas.networkhelm.packs.PackFormTab
import com.vasmarfas.networkhelm.packs.bundledPacks
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import com.vasmarfas.networkhelm.ui.theme.Legacy
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ItemDialogTest {

    private val path = MenuPath.parse("ip/firewall/filter")

    private val schema = MenuSchema(
        path, NodeKind.List, emptyList(), listOf("add", "move", "print", "remove", "reset-counters", "set", "unset"),
        listOf(
            Argument("chain", ValueType.Text(), choices = listOf("forward", "input", "output")),
            Argument("action", ValueType.Enumeration(), choices = listOf("accept", "drop", "reject")),
            Argument("src-address", ValueType.Ip4Range, negatable = true, optional = true),
            Argument("dst-address", ValueType.Ip4Range, negatable = true, optional = true),
            Argument("protocol", ValueType.Enumeration(), choices = listOf("tcp", "udp"), negatable = true, optional = true),
            Argument("dst-port", ValueType.PortList, negatable = true, optional = true),
            Argument("connection-state", ValueType.Enumeration(multiple = true), listOf("invalid", "established", "related", "new"), negatable = true, optional = true),
            Argument("comment", ValueType.Text()),
            Argument("disabled", ValueType.YesNo),
        ),
    )

    private val rule = Item(
        "*1",
        mapOf(
            "chain" to "forward", "action" to "accept", "src-address" to "!192.0.2.0/24", "protocol" to "tcp", "dst-port" to "8080",
            "connection-state" to "established,related", "disabled" to "true", "comment" to "web", "bytes" to "0",
        ),
    )

    private fun SkikoComposeUiTest.picture(name: String) {
        val directory = File("build/screenshots").also { it.mkdirs() }
        ImageIO.write(captureToImage().toAwtImage(), "png", File(directory, "$name.png"))
    }

    private fun SkikoComposeUiTest.field(name: String) = onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("field-$name")))

    private val vlan = MenuPath.parse("interface/vlan")
    private val vlanSchema = MenuSchema(
        vlan, NodeKind.List, emptyList(), listOf("add", "print", "set"), listOf(Argument("name", ValueType.Text())),
    )
    private val vlanForm = PackForm(tabs = listOf(PackFormTab("General", listOf("name"))))

    @Test
    fun anInterfaceOpenedByNameCannotBeAddedWhileLoadingOrAfterItDisappears() = runDesktopComposeUiTest(900, 600) {
        Locale.setDefault(Locale.ENGLISH)
        val router = FakeRouter()
        val answer = CompletableDeferred<Unit>()
        val slow = object : DeviceSession by router {
            override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> = flow {
                answer.await()
                emit(ListEvent.Snapshot(emptyList()))
            }
        }
        val spec = ItemSpec("VLAN", vlan, null, null, vlanForm, emptyMap(), name = "office")
        setContent { NetworkHelmTheme { ItemForm(slow, spec, {}, {}, {}, {}, described = vlanSchema) } }
        waitForIdle()
        onNodeWithTag("note").assertExists()
        onNodeWithText("OK").assertDoesNotExist()
        answer.complete(Unit)
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("problem")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("the element is gone").assertExists()
        onNodeWithTag("field-name").assertDoesNotExist()
        onNodeWithText("OK").assertDoesNotExist()
        assertTrue(router.added.isEmpty())
    }

    @Test
    fun okKeepsEditsMadeDuringSetAndUsesTheIdFoundByName() = editWhileSaving(creating = false)

    @Test
    fun okKeepsEditsMadeDuringAddAndAddsOnlyOnce() = editWhileSaving(creating = true)

    private fun editWhileSaving(creating: Boolean) = runDesktopComposeUiTest(900, 600) {
        Locale.setDefault(Locale.ENGLISH)
        val row = Item("*99", mapOf("name" to if (creating) "first" else "office"))
        val router = FakeRouter(mapOf(vlan.toString() to listOf(Item("*4", mapOf("name" to "lab")), row)))
        val answer = CompletableDeferred<Unit>()
        val slow = object : DeviceSession by router {
            override suspend fun add(path: MenuPath, values: Map<String, String>): String {
                val id = router.add(path, values)
                answer.await()
                return id
            }

            override suspend fun set(path: MenuPath, id: String?, changes: Map<String, String?>) {
                router.set(path, id, changes)
                answer.await()
            }
        }
        val spec = ItemSpec("VLAN", vlan, null, null, vlanForm, emptyMap(), name = if (creating) null else "office")
        var closed = false
        setContent { NetworkHelmTheme { ItemForm(slow, spec, {}, { closed = true }, {}, {}, described = vlanSchema) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("field-name")).fetchSemanticsNodes().isNotEmpty() }
        field("name").performTextReplacement("first")
        onNodeWithText("OK").performClick()
        waitUntil(timeoutMillis = 5_000) { router.added.isNotEmpty() || router.changed.isNotEmpty() }
        field("name").performTextReplacement("second")
        waitForIdle()
        answer.complete(Unit)
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Apply") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(!closed)
        onNodeWithText("OK").performClick()
        waitUntil(timeoutMillis = 5_000) { closed }
        assertEquals(if (creating) listOf(mapOf("name" to "first")) else emptyList(), router.added.toList())
        assertEquals(if (creating) listOf("second") else listOf("first", "second"), router.changed.map { it.second["name"] })
        assertTrue(router.changed.all { it.first == row.id })
    }

    @Test
    fun aNewRowTellsRouterOsWhetherItIsOnAsTheFormShowsIt() {
        val switched = MenuSchema(vlan, NodeKind.List, emptyList(), vlanSchema.commands, vlanSchema.arguments + Argument("disabled", ValueType.YesNo))
        for ((platform, off, expected) in listOf(
            Triple(Platform.RouterOs, false, mapOf("name" to "office", "disabled" to "no")),
            Triple(Platform.RouterOs, true, mapOf("name" to "office", "disabled" to "yes")),
            Triple(Platform.OpenWrt, false, mapOf("name" to "office")),
        )) runDesktopComposeUiTest(900, 600) {
            Locale.setDefault(Locale.ENGLISH)
            val router = FakeRouter(platform = platform)
            setContent { NetworkHelmTheme { ItemForm(router, ItemSpec("VLAN", vlan, null, null, vlanForm, emptyMap()), {}, {}, {}, {}, described = switched) } }
            waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("field-name")).fetchSemanticsNodes().isNotEmpty() }
            field("name").performTextInput("office")
            if (off) onNode(isToggleable()).performClick()
            onNodeWithText("OK").performClick()
            waitUntil(timeoutMillis = 5_000) { router.added.isNotEmpty() }
            assertEquals(expected, router.added.single())
        }
    }

    private fun SkikoComposeUiTest.firewall(router: DeviceSession): RouterTab {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Firewall", path.toString()))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("accept")).fetchSemanticsNodes().isNotEmpty() }
        return tab
    }

    @Test
    fun hiddenJumpTargetStaysInTheDraftUntilJumpIsSelectedAgain() = runDesktopComposeUiTest(1100, 720) {
        Locale.setDefault(Locale.ENGLISH)
        val fields = listOf("chain", "action", "jump-target").map { Argument(it, ValueType.Text()) }
        val schema = MenuSchema(path, NodeKind.List, emptyList(), listOf("add", "set"), fields)
        val saved = mapOf("chain" to "input", "action" to "passthrough")
        val router = FakeRouter(mapOf(path.toString() to listOf(Item("*99", saved))), schemas = mapOf(path.toString() to schema))
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage)).windowTab("", path.toString())
        val spec = ItemSpec("Rule", path, null, tab.shown, tab.form, tab.labels)
        setContent { NetworkHelmTheme { ItemForm(router, spec, {}, {}, {}, {}, described = schema) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Action")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Action").performClick()
        val edits = checkNotNull(spec.edits)
        runOnIdle {
            edits.edit("chain", "input")
            edits.edit("action", "jump")
        }
        onNodeWithTag("field-jump-target").assertExists()
        runOnIdle {
            edits.edit("jump-target", "lab")
            edits.edit("action", "passthrough")
        }
        onNodeWithTag("field-jump-target").assertDoesNotExist()
        onNodeWithText("Apply").performClick()
        waitUntil(timeoutMillis = 5_000) { router.added.isNotEmpty() }
        assertEquals(saved, router.added.single())
        onNodeWithTag("form-review").assertDoesNotExist()
        runOnIdle { edits.edit("action", "jump") }
        onNodeWithText("lab").assertExists()
        onNodeWithText("Apply").performClick()
        waitUntil(timeoutMillis = 5_000) { router.changed.isNotEmpty() }
        assertEquals(mapOf("action" to "jump", "jump-target" to "lab"), router.changed.single().second)
    }

    @Test
    fun aRuleOpensWithWhatTheListReadBeforeTheRouterAnswersItsWindow() = runDesktopComposeUiTest(1200, 800) {
        val router = FakeRouter(mapOf(path.toString() to listOf(rule)), schemas = mapOf(path.toString() to schema))
        val silent = object : DeviceSession by router {
            override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> =
                if (filter == null) router.watch(path, null, properties) else flow { awaitCancellation() }
        }
        firewall(silent)
        onNodeWithText("accept").performMouseInput { doubleClick() }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Firewall Rule <!192.0.2.0/24->8080>")).fetchSemanticsNodes().isNotEmpty() }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("8080") and hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun aSwitchIsOnWhileTheRowHasItAndGoesOffWithUnset() = runDesktopComposeUiTest(1200, 800) {
        val tables = MenuPath.parse("routing/table")
        val schema = MenuSchema(
            tables, NodeKind.List, emptyList(), listOf("add", "print", "remove", "set", "unset"),
            listOf(Argument("name", ValueType.Text()), Argument("fib", ValueType.Switch, optional = true)),
        )
        // the API prints fib of a table empty, and leaves it out where it is off
        val rows = listOf(Item("*400", mapOf("name" to "office", "fib" to "")), Item("*401", mapOf("name" to "lab")))
        val router = FakeRouter(mapOf(tables.toString() to rows), schemas = mapOf(tables.toString() to schema))
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Tables", tables.toString()))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("yes")).fetchSemanticsNodes().size == 1 }
        val fib = isToggleable() and hasAnyAncestor(hasTestTag("field-fib"))
        for ((name, on) in listOf("office" to true, "lab" to false)) {
            waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText(name)).fetchSemanticsNodes().isNotEmpty() }
            onNodeWithText(name).performMouseInput { doubleClick() }
            waitUntil(timeoutMillis = 5_000) { onAllNodes(fib).fetchSemanticsNodes().isNotEmpty() }
            if (on) onNode(fib).assertIsOn() else onNode(fib).assertIsOff()
            onNode(fib).performClick()
            onNodeWithText("OK").performClick()
            waitUntil(timeoutMillis = 5_000) { onAllNodes(fib).fetchSemanticsNodes().isEmpty() }
        }
        assertEquals(listOf("*400" to mapOf("fib" to null), "*401" to mapOf("fib" to "yes")), router.changed.map { it.first to it.second })
    }

    @Test
    fun onlyTheTouchedFieldsOfARuleGoToTheRouter() = runDesktopComposeUiTest(1200, 800) {
        val router = FakeRouter(mapOf(path.toString() to listOf(rule)), schemas = mapOf(path.toString() to schema))
        firewall(router)
        onNodeWithText("accept").performMouseInput { doubleClick() }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Firewall Rule <!192.0.2.0/24->8080>")).fetchSemanticsNodes().isNotEmpty() }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("DISABLED")).fetchSemanticsNodes().isNotEmpty() }
        picture("dialog-rule")

        onNodeWithTag("unset-src-address").performClick()
        onNodeWithTag("set-dst-address").performClick()
        field("dst-address").performTextInput("10.0.0.0/8")
        field("dst-port").performTextReplacement("8080,8443")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Firewall Rule <->10.0.0.0/8:8080,8443>")).fetchSemanticsNodes().isNotEmpty() }
        picture("dialog-edited")
        onNodeWithText("Command").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("/ip firewall filter unset *1 value-name=src-address", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, onAllNodes(hasText("/ip firewall filter set *1 ", substring = true) and hasText("dst-address=10.0.0.0/8", substring = true)).fetchSemanticsNodes().size)
        picture("dialog-command")
        onAllNodes(hasText("Cancel")).onLast().performClick()
        onNodeWithText("OK").performClick()
        waitUntil(timeoutMillis = 5_000) { router.changed.isNotEmpty() }
        assertEquals(listOf("*1" to mapOf("src-address" to null, "dst-address" to "10.0.0.0/8", "dst-port" to "8080,8443")), router.changed.map { it.first to it.second })
    }

    @Test
    fun aLineStandsOnlyBetweenGroupsThatShow() = runDesktopComposeUiTest(1200, 800) {
        val router = FakeRouter(mapOf(path.toString() to listOf(rule)), schemas = mapOf(path.toString() to schema))
        firewall(router)
        onNodeWithText("accept").performMouseInput { doubleClick() }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Firewall Rule <!192.0.2.0/24->8080>")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(3, onAllNodes(hasTestTag("group-line")).fetchSemanticsNodes().size)
        picture("dialog-lines")
    }

    @Test
    fun aRuleWithoutActionShowsTheActionTheRouterTakes() = runDesktopComposeUiTest(1200, 800) {
        val bare = Item("*2", mapOf("chain" to "forward", "protocol" to "tcp", "dst-port" to "65003"))
        val router = FakeRouter(mapOf(path.toString() to listOf(bare)), schemas = mapOf(path.toString() to schema))
        firewall(router)
        onNodeWithText("65003").performMouseInput { doubleClick() }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Firewall Rule <->65003>")).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText("Action")).onLast().performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("accept")).fetchSemanticsNodes().size == 2 }
        picture("dialog-default-action")
        onNodeWithText("OK").performClick()
        waitForIdle()
        assertTrue(router.changed.isEmpty())
    }

    @Test
    fun aClassicSwitchHasItsNameBesideTheBox() = runDesktopComposeUiTest(1200, 800) {
        val logged = MenuSchema(path, NodeKind.List, emptyList(), schema.commands, schema.arguments + Argument("log", ValueType.YesNo))
        val router = FakeRouter(mapOf(path.toString() to listOf(rule)), schemas = mapOf(path.toString() to logged))
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(Legacy, dark = false) { MainScreen(tab, onDisconnect = {}) } }
        tab.openItem("Firewall", path, "*1")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Action")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Action").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Log")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasText("Log:")).fetchSemanticsNodes().isEmpty())
        onNodeWithText("disabled").fetchSemanticsNode()
        picture("dialog-classic-switch")
        onNodeWithText("Log").performClick()
        onNodeWithText("OK").performClick()
        waitUntil(timeoutMillis = 5_000) { router.changed.isNotEmpty() }
        assertEquals(mapOf("log" to "true"), router.changed.single().second)
    }

    @Test
    fun aClassicListHasTheToolbarOfWinBox3() = runDesktopComposeUiTest(1200, 800) {
        val counted = MenuSchema(path, NodeKind.List, emptyList(), schema.commands + "reset-counters-all", schema.arguments)
        val router = FakeRouter(mapOf(path.toString() to listOf(rule)), schemas = mapOf(path.toString() to counted))
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(Legacy, dark = false) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Firewall", path.toString()))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText(";;; web")).fetchSemanticsNodes().isNotEmpty() }
        fun left(node: SemanticsNodeInteraction) = node.fetchSemanticsNode().boundsInRoot.left
        assertTrue(left(onNodeWithContentDescription("Remove")) < left(onNodeWithContentDescription("Enable")))
        assertTrue(left(onNodeWithTag("filter")) < left(onNodeWithText("Reset Counters")))
        assertTrue(left(onNodeWithTag("find")) < left(onNodeWithTag("quick")))
        onNodeWithText("Reset All Counters").fetchSemanticsNode()
        picture("legacy-firewall")
    }

    @Test
    fun aClassicListHasAButtonForEachWindowItOpens() = runDesktopComposeUiTest(1200, 800) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val tab = RouterTab(FakeRouter(), "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(Legacy, dark = false) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("DHCP Server", "ip/dhcp-server"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("DHCP Setup")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("DHCP Config").fetchSemanticsNode()
        assertTrue(onAllNodes(hasText("Configuration")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun aPasswordGoesOutTypedTwiceTheSame() = runDesktopComposeUiTest(1200, 800) {
        val users = MenuPath.parse("user")
        val arguments = listOf(
            Argument("name", ValueType.Text()), Argument("group", ValueType.Text()), Argument("password", ValueType.Secret),
            Argument("comment", ValueType.Text()), Argument("disabled", ValueType.YesNo),
        )
        val router = FakeRouter(mapOf(users.toString() to emptyList()), schemas = mapOf(users.toString() to MenuSchema(users, NodeKind.List, emptyList(), listOf("add", "print", "remove", "set"), arguments)))
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.openItem("Users", users, null)
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("field-password")).fetchSemanticsNodes().isNotEmpty() }
        field("name").performTextInput("rd-test")
        onNodeWithTag("field-password").performTextInput("first")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("confirm-password")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("OK").assertIsNotEnabled()
        onNodeWithTag("confirm-password").performTextInput("firts")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Does not match")).fetchSemanticsNodes().isNotEmpty() }
        picture("dialog-confirm")
        onNodeWithTag("confirm-password").performTextReplacement("first")
        onNodeWithText("OK").performClick()
        waitUntil(timeoutMillis = 5_000) { router.added.isNotEmpty() }
        assertEquals("first", router.added.single()["password"])
    }

    @Test
    fun aRuleOfNatIsCalledSo() = runDesktopComposeUiTest(1200, 800) {
        val nat = MenuPath.parse("ip/firewall/nat")
        val router = FakeRouter(mapOf(nat.toString() to listOf(rule)), schemas = mapOf(nat.toString() to MenuSchema(nat, NodeKind.List, emptyList(), schema.commands, schema.arguments)))
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.openItem("NAT", nat, "*1")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("NAT Rule <!192.0.2.0/24->8080>")).fetchSemanticsNodes().isNotEmpty() }
        tab.openItem("NAT", nat, null)
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("New NAT Rule")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun aPortWaitsForAProtocolWithPorts() = runDesktopComposeUiTest(1200, 800) {
        val router = FakeRouter(mapOf(path.toString() to listOf(rule)), schemas = mapOf(path.toString() to schema))
        firewall(router)
        val waits = "Only with Protocol: tcp, udp, udp-lite, dccp, sctp"
        onNodeWithText("accept").performClick()
        onNodeWithTag("table").performKeyInput { pressKey(Key.Insert) }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("New Firewall Rule")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("set-dst-port").assertIsNotEnabled()
        onNodeWithContentDescription(waits).assertExists()
        onNode(hasClickAction() and hasAnyAncestor(hasTestTag("field-protocol"))).performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("udp")).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText("udp")).onLast().performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("field-dst-port")).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText("Cancel")).onLast().performClick()

        onNodeWithText("accept").performMouseInput { doubleClick() }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Firewall Rule <!192.0.2.0/24->8080>")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasText(waits)).fetchSemanticsNodes().isEmpty(), "tcp has ports")
        onNodeWithTag("unset-protocol").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText(waits)).fetchSemanticsNodes().isNotEmpty() }
        picture("dialog-port-waits")
    }

    @Test
    fun newRulesCopiesAndCommentsGoOutAsTheUserGaveThem() = runDesktopComposeUiTest(1200, 800) {
        val router = FakeRouter(mapOf(path.toString() to listOf(rule)), schemas = mapOf(path.toString() to schema))
        firewall(router)

        onNodeWithText("accept").performClick()
        onNodeWithTag("table").performKeyInput { pressKey(Key.Insert) }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("New Firewall Rule")).fetchSemanticsNodes().isNotEmpty() }
        field("chain").performTextInput("input")
        picture("dialog-new")
        onNodeWithText("OK").performClick()
        waitUntil(timeoutMillis = 5_000) { router.added.isNotEmpty() }
        assertEquals(mapOf("chain" to "input", "disabled" to "no"), router.added.single())

        onNodeWithText("accept").performMouseInput { doubleClick() }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Copy")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Copy").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("New Firewall Rule")).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText("OK")).onLast().performClick()
        waitUntil(timeoutMillis = 5_000) { router.added.size == 2 }
        assertEquals(rule.values - "bytes", router.added[1], "a copy carries every property the rule has, but not its counters")
        onNodeWithText("Cancel").performClick()

        mainClock.advanceTimeBy(500)
        onNodeWithText("accept").performClick()
        onNodeWithTag("table").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.M) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("comment")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("comment").performTextReplacement("web server")
        onNodeWithText("OK").performClick()
        waitUntil(timeoutMillis = 5_000) { router.changed.isNotEmpty() }
        assertEquals(listOf("*1" to mapOf<String, String?>("comment" to "web server")), router.changed.toList())
    }

    @Test
    fun theDialogTakesTheHeightOfItsTab() = runDesktopComposeUiTest(1200, 800) {
        val router = FakeRouter(mapOf(path.toString() to listOf(rule)), schemas = mapOf(path.toString() to schema))
        val tab = firewall(router)
        onNodeWithText("accept").performMouseInput { doubleClick() }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Firewall Rule <!192.0.2.0/24->8080>")).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        val dialog = tab.workspace.windows.last()
        val general = dialog.size.height
        onNodeWithText("Statistics").performClick()
        waitForIdle()
        assertTrue(dialog.size.height < general, "${dialog.size.height} after $general")
        onNodeWithText("General").performClick()
        waitForIdle()
        assertEquals(general, dialog.size.height)

        dialog.resize(0, 1, 0.dp, 40.dp)
        onNodeWithText("Statistics").performClick()
        waitForIdle()
        assertEquals(general + 40.dp, dialog.size.height)
    }

    @Test
    fun aDialogThatLostTheLinkCountsAgainWhenTheLinkIsBack() = runDesktopComposeUiTest(1200, 800) {
        Locale.setDefault(Locale.ENGLISH)
        val router = FakeRouter(mapOf(path.toString() to listOf(rule)), schemas = mapOf(path.toString() to schema))
        var asked = 0
        val dropping = object : DeviceSession by router {
            override fun counters(path: MenuPath, properties: List<String>, filter: Filter?): Flow<Map<String, Map<String, String>>> =
                if (asked++ == 0) flow { throw DeviceException(ErrorCategory.ConnectionLost, LINK_LOST) } else router.counters(path, properties, filter)
        }
        val storage = MemoryStorage()
        val tab = RouterTab(dropping, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.openItem("Firewall", path, "*1")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("problem")).fetchSemanticsNodes().isNotEmpty() }
        router.link.value = LinkState.Reconnecting
        waitForIdle()
        router.link.value = LinkState.Up
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("problem")).fetchSemanticsNodes().isEmpty() }
        waitForIdle()
        router.counted.tryEmit(mapOf("*1" to mapOf("bytes" to "1536000", "packets" to "790")))
        onNodeWithText("Statistics").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("790")).fetchSemanticsNodes().isNotEmpty() }
    }
}
