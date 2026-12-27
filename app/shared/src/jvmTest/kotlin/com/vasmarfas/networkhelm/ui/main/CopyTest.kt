package com.vasmarfas.networkhelm.ui.main

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.center
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.FakeClipboard
import com.vasmarfas.networkhelm.FakeRouter
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.journal.EditKind
import com.vasmarfas.networkhelm.keenetic.keeneticCommand
import com.vasmarfas.networkhelm.model.Argument
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.opnsense.opnsenseCurl
import com.vasmarfas.networkhelm.packs.MenuEntry
import com.vasmarfas.networkhelm.packs.PackAction
import com.vasmarfas.networkhelm.packs.PackLink
import com.vasmarfas.networkhelm.packs.PackPath
import com.vasmarfas.networkhelm.packs.bundledPacks
import com.vasmarfas.networkhelm.pfsense.pfsenseCurl
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.session.QUERY_END
import com.vasmarfas.networkhelm.session.QUERY_PASS
import com.vasmarfas.networkhelm.ui.kit.Copier
import com.vasmarfas.networkhelm.ui.kit.HintHost
import com.vasmarfas.networkhelm.ui.kit.LocalCompact
import com.vasmarfas.networkhelm.ui.kit.TextMenus
import com.vasmarfas.networkhelm.ui.kit.copyClipboard
import com.vasmarfas.networkhelm.ui.kit.readText
import com.vasmarfas.networkhelm.ui.kit.rememberCopier
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class CopyTest {

    private val path = MenuPath.parse("ip/firewall/filter")

    private val rules = listOf(
        Item("*1", mapOf("chain" to "forward", "action" to "accept", "protocol" to "tcp", "dst-port" to "443", "comment" to "web")),
        Item("*2", mapOf("chain" to "input", "action" to "drop", "disabled" to "true")),
        Item("*3", mapOf("chain" to "forward", "action" to "reject", "invalid" to "true", "dynamic" to "true")),
    )

    private val schema = MenuSchema(
        path, NodeKind.List, emptyList(), listOf("add", "print", "remove", "set"),
        listOf(
            Argument("chain", ValueType.Text()), Argument("action", ValueType.Enumeration()), Argument("protocol", ValueType.Text()),
            Argument("dst-port", ValueType.PortList), Argument("comment", ValueType.Text()), Argument("disabled", ValueType.YesNo),
        ),
    )

    private fun SkikoComposeUiTest.picture(name: String) {
        val directory = File("build/screenshots").also { it.mkdirs() }
        ImageIO.write(captureToImage().toAwtImage(), "png", File(directory, "$name.png"))
    }

    private fun SkikoComposeUiTest.field(name: String) = onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("field-$name")))

    private fun SkikoComposeUiTest.rulesToCopy(clip: FakeClipboard): FakeRouter {
        Locale.setDefault(Locale.ENGLISH)
        val router = FakeRouter(mapOf(path.toString() to rules), schemas = mapOf(path.toString() to schema))
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { CompositionLocalProvider(LocalClipboard provides clip) { NetworkHelmTheme(dark = true) { HintHost { MainScreen(tab, onDisconnect = {}) } } } }
        tab.open(MenuEntry("Firewall", path.toString()))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("drop")).fetchSemanticsNodes().isNotEmpty() }
        return router
    }

    private fun SkikoComposeUiTest.copiedBy(clip: FakeClipboard, item: String, over: String = "accept"): String {
        clip.entry = null
        onNodeWithText(over).performMouseInput { rightClick() }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText(item)).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText(item).performClick()
        waitUntil(timeoutMillis = 5_000) { clip.entry != null }
        return runBlocking { clip.readText() }.orEmpty()
    }

    private fun cell(text: String, title: String, separator: Char = '\t') = text.lines().let { it[1].split(separator)[it[0].split(separator).indexOf(title)] }

    private val titles = listOf("Action", "Chain", "Protocol", "Dst. Port")

    private fun SkikoComposeUiTest.ipScan(clip: FakeClipboard, compact: Boolean = false) {
        Locale.setDefault(Locale.ENGLISH)
        val pack = bundledPacks().getValue("tools-ip-scan.json")
        val path = MenuPath.parse("tool/ip-scan")
        val schema = MenuSchema(path, NodeKind.Command, emptyList(), emptyList(), listOf(Argument("interface", ValueType.Text())))
        val tab = WindowTab("IP Scan", path, pack.paths.getValue("tool/ip-scan"), form = pack.forms.getValue("tool"))
        tab.samples = listOf(
            Item("", mapOf("address" to "192.0.2.20", "mac-address" to "02:00:00:00:00:20", "time" to "3", ".section" to "99")),
            Item("", mapOf("address" to "192.0.2.10", "mac-address" to "02:00:00:00:00:10", "time" to "5")),
        )
        val router = FakeRouter()
        setContent {
            NetworkHelmTheme {
                CompositionLocalProvider(LocalClipboard provides clip, LocalCompact provides compact) { CommandView(router, tab, schema) }
            }
        }
    }

    @Test
    fun ipScanCopiesTheCellOrTheVisibleColumnsOfThePointedRow() = runDesktopComposeUiTest(1100, 700) {
        val clip = FakeClipboard()
        ipScan(clip)
        val mac = "02:00:00:00:00:10"
        assertEquals(mac, copiedBy(clip, "Copy cell", mac))
        val text = copiedBy(clip, "Copy", "192.0.2.20")
        assertEquals(2, text.lines().size)
        assertEquals("192.0.2.20", cell(text, "Address"))
        assertEquals(6, text.lines().first().split('\t').size)
        assertEquals("192.0.2.10", cell(copiedBy(clip, "Copy as CSV", mac), "Address", ','))
        val json = copiedBy(clip, "Copy as JSON", "192.0.2.20")
        assertTrue("192.0.2.20" in json && ".section" !in json && "192.0.2.10" !in json, json)
    }

    @Test
    fun ipScanCopiesTheSameAddressAfterTheOldestResultFallsOff() = runDesktopComposeUiTest(1100, 700) {
        Locale.setDefault(Locale.ENGLISH)
        val clip = FakeClipboard()
        val next = CompletableDeferred<Unit>()
        val empty = CompletableDeferred<Unit>()
        val router = object : DeviceSession by FakeRouter() {
            override fun run(path: MenuPath, command: String, arguments: Map<String, String>) = flow {
                repeat(1000) { emit(Item("", mapOf("address" to "192.0.${it / 256}.${it % 256}"))) }
                next.await()
                emit(Item("", mapOf("address" to "192.0.3.232")))
                empty.await()
                emit(Item(QUERY_END, mapOf(QUERY_PASS to "1")))
            }
        }
        val pack = bundledPacks().getValue("tools-ip-scan.json")
        val path = MenuPath.parse("tool/ip-scan")
        val schema = MenuSchema(path, NodeKind.Command, emptyList(), emptyList(), listOf(Argument("interface", ValueType.Text())))
        val tab = WindowTab("IP Scan", path, pack.paths.getValue("tool/ip-scan"), form = pack.forms.getValue("tool"), start = true)
        setContent { NetworkHelmTheme { CompositionLocalProvider(LocalClipboard provides clip) { CommandView(router, tab, schema) } } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("192.0.3.230")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("192.0.3.230").performClick()
        next.complete(Unit)
        waitForIdle()
        onNodeWithTag("table").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.C) } }
        waitUntil(timeoutMillis = 5_000) { clip.entry != null }
        assertEquals("192.0.3.230", cell(runBlocking { clip.readText() }.orEmpty(), "Address"))
        empty.complete(Unit)
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("0 items")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("command-count").assertTextEquals("0 items")
    }

    @Test
    fun ipScanCopiesAllRowsInDisplayOrderEvenWithoutIds() = runDesktopComposeUiTest(1100, 700) {
        val clip = FakeClipboard()
        ipScan(clip)
        onNodeWithText("Address").performClick()
        waitUntil(timeoutMillis = 5_000) {
            onNodeWithText("192.0.2.10").fetchSemanticsNode().boundsInRoot.top < onNodeWithText("192.0.2.20").fetchSemanticsNode().boundsInRoot.top
        }
        onNodeWithText("192.0.2.10").performClick()
        onNodeWithTag("table").performKeyInput {
            withKeyDown(Key.CtrlLeft) {
                pressKey(Key.A)
                pressKey(Key.C)
            }
        }
        waitUntil(timeoutMillis = 5_000) { clip.entry != null }
        val text = runBlocking { clip.readText() }.orEmpty()
        assertEquals(listOf("Address", "192.0.2.10", "192.0.2.20"), text.lines().map { it.substringBefore('\t') })
    }

    @Test
    fun holdingAnIpScanRowOnThePhoneOffersCopy() = runDesktopComposeUiTest(390, 750) {
        val clip = FakeClipboard()
        ipScan(clip, compact = true)
        onNodeWithText("192.0.2.10").performTouchInput { down(center) }
        mainClock.advanceTimeBy(700)
        onNodeWithText("Copy").assertIsDisplayed()
        onNodeWithText("192.0.2.10").performTouchInput { up() }
        onNodeWithText("Copy").performClick()
        waitUntil(timeoutMillis = 5_000) { clip.entry != null }
        assertEquals("192.0.2.10", cell(runBlocking { clip.readText() }.orEmpty(), "Address"))

        clip.entry = null
        onNodeWithText("192.0.2.20").performTouchInput { click() }
        onNodeWithText("192.0.2.20").performTouchInput { down(center) }
        mainClock.advanceTimeBy(700)
        onNodeWithText("192.0.2.20").performTouchInput { up() }
        onNodeWithText("Copy").performClick()
        waitUntil(timeoutMillis = 5_000) { clip.entry != null }
        val text = runBlocking { clip.readText() }.orEmpty()
        assertEquals(listOf("Address", "192.0.2.20", "192.0.2.10"), text.lines().map { it.substringBefore('\t') })
    }

    @Test
    fun theMenuOfARowCopiesItInEveryForm() = runDesktopComposeUiTest(1100, 700) {
        val clip = FakeClipboard()
        rulesToCopy(clip)
        onNodeWithText("drop").performMouseInput { rightClick() }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Copy as command")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(listOf("Copy as script", "Copy as text", "Copy cell", "Copy as CSV", "Copy as JSON", "Ctrl+Shift+C").all { onAllNodes(hasText(it)).fetchSemanticsNodes().isNotEmpty() })
        picture("copy-row-menu")
        onNodeWithText("Copy as command").performClick()
        waitUntil(timeoutMillis = 5_000) { clip.entry != null }
        assertEquals("/ip firewall filter add chain=input action=drop disabled=yes", runBlocking { clip.readText() })

        assertEquals("/ip firewall filter add chain=forward protocol=tcp dst-port=443 comment=web", copiedBy(clip, "Copy as command"))
        assertEquals("/ip firewall filter\nadd chain=forward protocol=tcp dst-port=443 comment=web", copiedBy(clip, "Copy as script"))
        val text = copiedBy(clip, "Copy as text")
        assertEquals(2, text.lines().size)
        assertEquals(listOf("accept", "forward", "tcp", "443"), titles.map { cell(text, it) })
        assertEquals("tcp", copiedBy(clip, "Copy cell", over = "tcp"))
        val csv = copiedBy(clip, "Copy as CSV")
        assertEquals(listOf("accept", "forward", "tcp", "443"), titles.map { cell(csv, it, ',') })
        val json = copiedBy(clip, "Copy as JSON")
        assertTrue("\"protocol\": \"tcp\"" in json && "\"chain\": \"forward\"" in json, json)
    }

    @Test
    fun theKeysCopyCommandsAndText() = runDesktopComposeUiTest(1100, 700) {
        val clip = FakeClipboard()
        rulesToCopy(clip)
        onNodeWithText("accept").performClick()
        onNodeWithTag("table").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.C) } }
        waitUntil(timeoutMillis = 5_000) { clip.entry != null }
        assertEquals("/ip firewall filter add chain=forward protocol=tcp dst-port=443 comment=web", runBlocking { clip.readText() })

        clip.entry = null
        onNodeWithTag("table").performKeyInput { withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.C) } } }
        waitUntil(timeoutMillis = 5_000) { clip.entry != null }
        assertEquals(listOf("accept", "forward", "tcp", "443"), titles.map { cell(runBlocking { clip.readText() }.orEmpty(), it) })
    }

    @Test
    fun aRowTheRouterMadeItselfGoesAsTextOnly() = runDesktopComposeUiTest(1100, 700) {
        val clip = FakeClipboard()
        rulesToCopy(clip)
        onNodeWithText("reject").performMouseInput { rightClick() }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Copy")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasText("Copy as command")).fetchSemanticsNodes().isEmpty(), "a dynamic rule cannot be added")
        onNodeWithText("Copy").performClick()
        waitUntil(timeoutMillis = 5_000) { clip.entry != null }
        assertEquals(listOf("reject", "forward", "", ""), titles.map { cell(runBlocking { clip.readText() }.orEmpty(), it) })
    }

    @Test
    fun aReadOnlyUserCanCopyTheCommandAndOpenALinkButCannotDuplicateOrResetTheRule() = runDesktopComposeUiTest(1200, 800) {
        Locale.setDefault(Locale.ENGLISH)
        val clip = FakeClipboard()
        val router = FakeRouter(mapOf(path.toString() to rules), policies = setOf("read", "test"))
        val shown = PackPath(
            actions = listOf(PackAction("Reset Counters", "reset-counters", selection = true)),
            links = listOf(PackLink("Connections", "ip/firewall/connection")),
        )
        val counted = MenuSchema(path, NodeKind.List, emptyList(), schema.commands + "reset-counters", schema.arguments)
        val spec = ItemSpec("Rule", path, rules.first().id, shown, null, emptyMap())
        var opened = ""
        setContent {
            CompositionLocalProvider(LocalClipboard provides clip) {
                NetworkHelmTheme { HintHost { ItemForm(router, spec, {}, {}, { error("duplicate") }, { opened = it.title }, described = counted) } }
            }
        }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Copy command")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Copy").assertDoesNotExist()
        onNodeWithText("Remove").assertDoesNotExist()
        onNodeWithTag("action-reset-counters").assertDoesNotExist()
        onNodeWithText("Connections").performClick()
        assertEquals("Connections", opened)
        onNodeWithText("Copy command").performClick()
        waitUntil(timeoutMillis = 5_000) { clip.entry != null }
        assertEquals("/ip firewall filter add chain=forward action=accept protocol=tcp dst-port=443 comment=web", runBlocking { clip.readText() })
        assertTrue(router.ran.isEmpty())
    }

    @Test
    fun anActionChecksItsOwnPolicyEvenWhenTheUserCanWrite() = runDesktopComposeUiTest(1200, 800) {
        Locale.setDefault(Locale.ENGLISH)
        val router = FakeRouter(mapOf(path.toString() to rules), policies = setOf("read", "write", "sniff"))
        val shown = PackPath(actions = listOf(
            PackAction("Start Sniffer", "start", path = "tool/sniffer"),
            PackAction("Reset Counters", "reset-counters", selection = true),
        ))
        val counted = MenuSchema(path, NodeKind.List, emptyList(), schema.commands + "reset-counters", schema.arguments)
        val spec = ItemSpec("Rule", path, rules.last().id, shown, null, emptyMap())
        setContent { NetworkHelmTheme { ItemForm(router, spec, {}, {}, {}, {}, described = counted) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("action-reset-counters")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("action-start").assertDoesNotExist()
        onNodeWithTag("action-reset-counters").performClick()
        waitUntil(timeoutMillis = 5_000) { router.ran.isNotEmpty() }
        assertEquals("ip/firewall/filter/reset-counters" to mapOf("numbers" to rules.last().id), router.ran.single())
    }

    @Test
    fun theDialogOfAnElementCopiesItsCommandAndTheOnePending() = runDesktopComposeUiTest(1200, 800) {
        val clip = FakeClipboard()
        rulesToCopy(clip)
        onNodeWithText("accept").performMouseInput { doubleClick() }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Copy command")).fetchSemanticsNodes().isNotEmpty() }
        picture("copy-dialog")
        onNodeWithText("Copy command").performClick()
        waitUntil(timeoutMillis = 5_000) { clip.entry != null }
        assertEquals("/ip firewall filter add chain=forward protocol=tcp dst-port=443 comment=web", runBlocking { clip.readText() })

        clip.entry = null
        field("comment").performTextReplacement("web 2")
        onNodeWithText("Command").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("/ip firewall filter set *1", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        picture("copy-dialog-command")
        onAllNodes(hasText("Copy")).onLast().performClick()
        waitUntil(timeoutMillis = 5_000) { clip.entry != null }
        assertEquals("/ip firewall filter set *1 comment=\"web 2\"", runBlocking { clip.readText() })
    }

    @Test
    fun aValueOfAReadOnlyFieldHasACopyButtonUnderThePointer() = runDesktopComposeUiTest(1200, 800) {
        val clip = FakeClipboard()
        rulesToCopy(clip)
        onNodeWithText("reject").performMouseInput { doubleClick() }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("forward")).fetchSemanticsNodes().size > 2 }
        assertTrue(onAllNodes(hasContentDescription("Copy value"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        onAllNodes(hasText("forward")).onLast().performMouseInput { moveTo(center) }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasContentDescription("Copy value"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        picture("copy-value")
        onNodeWithContentDescription("Copy value", useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { clip.entry != null }
        assertEquals("forward", runBlocking { clip.readText() })
    }

    @Test
    fun textOfAWindowIsSelectedAndCopiedWithTheKeys() = runDesktopComposeUiTest(500, 200) {
        val clip = FakeClipboard()
        setContent {
            CompositionLocalProvider(LocalClipboard provides clip) {
                NetworkHelmTheme(dark = true) { HintHost { Text("no such item *7f", Modifier.padding(20.dp).testTag("said")) } }
            }
        }
        onNodeWithTag("said").performMouseInput {
            moveTo(Offset(1f, height / 2f))
            press()
            moveTo(Offset(width - 1f, height / 2f))
            release()
        }
        val copyKey = if ("mac" in System.getProperty("os.name").lowercase()) Key.MetaLeft else Key.CtrlLeft
        onNodeWithTag("said").performKeyInput { withKeyDown(copyKey) { pressKey(Key.C) } }
        waitUntil(timeoutMillis = 5_000) { clip.entry != null }
        assertEquals("no such item *7f", runBlocking { clip.readText() })
    }

    @Test
    fun theMenuOfSelectedTextCopiesIt() = runDesktopComposeUiTest(500, 200) {
        val clip = FakeClipboard()
        setContent {
            CompositionLocalProvider(LocalClipboard provides clip) {
                NetworkHelmTheme(dark = true) {
                    TextMenus(dark = true) {
                        HintHost { Text("no such item xyz", Modifier.padding(20.dp).testTag("said")) }
                    }
                }
            }
        }
        val copy = hasText("Copy") or hasText("Копировать")
        onNodeWithTag("said").performMouseInput { doubleClick(Offset(width - 4f, height / 2f)) }
        onNodeWithTag("said").performMouseInput { rightClick(Offset(width - 4f, height / 2f)) }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(copy).fetchSemanticsNodes().isNotEmpty() }
        onNode(copy).performMouseInput { moveTo(center) }
        picture("copy-text-menu")
        onNode(copy).performClick()
        waitUntil(timeoutMillis = 5_000) { clip.entry != null }
        assertEquals("xyz", runBlocking { clip.readText() })
    }

    @Test
    fun aRightClickInNestedSelectionOpensNoGreyMenu() = runDesktopComposeUiTest(500, 200) {
        setContent {
            NetworkHelmTheme(dark = true) {
                TextMenus(dark = true) {
                    HintHost { SelectionContainer { Text("no such item xyz", Modifier.padding(20.dp).testTag("said")) } }
                }
            }
        }
        val copy = hasText("Copy") or hasText("Копировать")
        onNodeWithTag("said").performMouseInput { doubleClick(Offset(width - 4f, height / 2f)) }
        onNodeWithTag("said").performMouseInput { rightClick(Offset(width - 4f, height / 2f)) }
        waitForIdle()
        assertTrue(onAllNodes(copy).fetchSemanticsNodes().isEmpty(), "the outer selection, which holds nothing, offered a grey Copy")
        onNodeWithTag("said").assertExists()
    }

    @Test
    fun theNoticeOfACopyShowsAndGoes() = runDesktopComposeUiTest(500, 200) {
        Locale.setDefault(Locale.ENGLISH)
        val clip = FakeClipboard()
        var copier: Copier? = null
        setContent {
            CompositionLocalProvider(LocalClipboard provides clip) {
                NetworkHelmTheme(dark = true) {
                    HintHost {
                        copier = rememberCopier()
                        Text("rows", Modifier.padding(20.dp))
                    }
                }
            }
        }
        mainClock.autoAdvance = false
        checkNotNull(copier).copy("text", 3)
        waitUntil(timeoutMillis = 5_000) {
            mainClock.advanceTimeByFrame()
            onAllNodes(hasTestTag("copy-notice")).fetchSemanticsNodes().isNotEmpty()
        }
        onNodeWithTag("copy-notice").assertTextEquals("Copied 3 rows")
        picture("copy-notice")
        assertNotNull(clip.entry)
        mainClock.advanceTimeBy(2_500)
        onNodeWithTag("copy-notice").assertDoesNotExist()
    }

    @Test
    fun textFieldsKeepTheClipboardOfThePlatform() = runDesktopComposeUiTest(500, 200) {
        val clip = FakeClipboard()
        var fields: Clipboard? = null
        var copies: Clipboard? = null
        setContent {
            CompositionLocalProvider(LocalClipboard provides clip) {
                NetworkHelmTheme(dark = true) {
                    HintHost {
                        fields = LocalClipboard.current
                        copies = copyClipboard()
                    }
                }
            }
        }
        waitForIdle()
        assertSame(clip, fields)
        assertNotSame(clip, copies)
    }

    private fun checkPlatformCopy(
        platform: Platform,
        pathText: String,
        row: Item,
        arguments: List<Argument>,
        cellText: String,
        expectedPrefix: String?,
        hostCommands: (MenuPath, EditKind, List<String>, Map<String, String?>) -> String? = { _, _, _, _ -> null },
    ) = runDesktopComposeUiTest(1100, 700) {
        Locale.setDefault(Locale.ENGLISH)
        val menuPath = MenuPath.parse(pathText)
        val menuSchema = MenuSchema(menuPath, NodeKind.List, emptyList(), listOf("add", "print", "remove", "set"), arguments)
        val clip = FakeClipboard()
        val router = FakeRouter(mapOf(pathText to listOf(row)), schemas = mapOf(pathText to menuSchema), platform = platform, hostCommands = hostCommands)
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { CompositionLocalProvider(LocalClipboard provides clip) { NetworkHelmTheme(dark = true) { HintHost { MainScreen(tab, onDisconnect = {}) } } } }
        tab.open(MenuEntry("Test", pathText))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText(cellText)).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText(cellText).performMouseInput { rightClick() }
        if (expectedPrefix != null) {
            waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Copy as command")).fetchSemanticsNodes().isNotEmpty() }
            assertTrue(onAllNodes(hasText("Copy as script")).fetchSemanticsNodes().isNotEmpty(), "$platform must offer Copy as script")
            onNodeWithText("Copy as command").performClick()
            waitUntil(timeoutMillis = 5_000) { clip.entry != null }
            val text = runBlocking { clip.readText() }.orEmpty()
            assertTrue(text.startsWith(expectedPrefix), "$platform copied: $text")
            assertTrue(!text.startsWith("/"), "$platform emitted RouterOS syntax: $text")
            val script = copiedBy(clip, "Copy as script", over = cellText)
            assertTrue(text in script && !script.startsWith("/"), "$platform copied the script: $script")
        } else {
            waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Copy")).fetchSemanticsNodes().isNotEmpty() }
            assertTrue(onAllNodes(hasText("Copy as command")).fetchSemanticsNodes().isEmpty(), "$platform without apply command must hide Copy as command")
            assertTrue(onAllNodes(hasText("Copy as script")).fetchSemanticsNodes().isEmpty(), "$platform without apply command must hide Copy as script")
            onNodeWithText("Copy").performClick()
            waitUntil(timeoutMillis = 5_000) { clip.entry != null }
            val text = runBlocking { clip.readText() }.orEmpty()
            assertTrue(!text.startsWith("/"), "$platform Copy emitted RouterOS syntax: $text")
        }
        onNodeWithText(cellText).performMouseInput { doubleClick() }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Cancel") or hasText("Close")).fetchSemanticsNodes().isNotEmpty() }
        if (expectedPrefix != null) {
            assertTrue(onAllNodes(hasText("Copy command")).fetchSemanticsNodes().isNotEmpty(), "$platform dialog should show Copy command")
        } else {
            assertTrue(onAllNodes(hasText("Copy command")).fetchSemanticsNodes().isEmpty(), "$platform dialog must hide Copy command")
        }
    }

    @Test
    fun everyNonRouterOsPlatformCopiesOnlyItsOwnCommandOrHidesTheMenuItem() {
        val nameArg = listOf(Argument("name", ValueType.Text()))
        val pacman: (MenuPath, EditKind, List<String>, Map<String, String?>) -> String? = { p, kind, _, values ->
            if (p.toString() == "system/package" && kind == EditKind.Add) values["name"]?.let { "pacman --noconfirm -S '$it'" } else null
        }
        checkPlatformCopy(Platform.Ssh, "system/package", Item("wireguard-tools", mapOf("name" to "wireguard-tools")), nameArg, "wireguard-tools", "pacman --noconfirm -S 'wireguard-tools'", pacman)
        checkPlatformCopy(Platform.Ssh, "container", Item("web", mapOf("name" to "web")), nameArg, "web", null)
        checkPlatformCopy(Platform.OpenWrt, "firewall/rule", Item("cfg0a", mapOf("name" to "Allow-SSH")), nameArg, "Allow-SSH", "uci add firewall rule")
        checkPlatformCopy(Platform.OpenWrt, "status/lease", Item("l1", mapOf("name" to "host1")), nameArg, "host1", null)
        checkPlatformCopy(
            Platform.Vyos, "nat/source/rule", Item("100", mapOf(".name" to "100", "description" to "wan")),
            listOf(Argument(".name", ValueType.Text()), Argument("description", ValueType.Text())), "wan", "set nat source rule 100",
        )
        val address = "https://192.0.2.1"
        val opnsense: (MenuPath, EditKind, List<String>, Map<String, String?>) -> String? = { p, kind, ids, values -> opnsenseCurl(address, p, kind, ids, values) }
        checkPlatformCopy(
            Platform.Opnsense, "firewall/alias", Item("u1", mapOf("name" to "lan_hosts", "type" to "host")),
            listOf(Argument("name", ValueType.Text()), Argument("type", ValueType.Text())), "lan_hosts", "curl -sS -u \"\$OPNSENSE_KEY:\$OPNSENSE_SECRET\" ", opnsense,
        )
        checkPlatformCopy(Platform.Opnsense, "interfaces/overview", Item("i1", mapOf("device" to "wan0")), listOf(Argument("device", ValueType.Text())), "wan0", null, opnsense)
        val pfsense: (MenuPath, EditKind, List<String>, Map<String, String?>) -> String? = { p, kind, ids, values -> pfsenseCurl(address, p, kind, ids, values) }
        checkPlatformCopy(
            Platform.Pfsense, "firewall/alias", Item("1", mapOf("name" to "lan_hosts", "type" to "host")),
            listOf(Argument("name", ValueType.Text()), Argument("type", ValueType.Text())), "lan_hosts", "curl -sS -X POST -H \"X-API-Key: \$PFSENSE_API_KEY\" ", pfsense,
        )
        checkPlatformCopy(Platform.Pfsense, "interfaces/overview", Item("i1", mapOf("name" to "wan0")), nameArg, "wan0", null, pfsense)
        val rci: (MenuPath, EditKind, List<String>, Map<String, String?>) -> String? = { p, _, _, values ->
            if (p.toString() == "ip/route") keeneticCommand(address, listOf(JsonObject(mapOf("ip" to JsonObject(mapOf("route" to JsonObject(values.mapValues { JsonPrimitive(it.value) })))))), null) else null
        }
        checkPlatformCopy(
            Platform.Keenetic, "ip/route", Item("r1", mapOf("network" to "192.0.2.0", "comment" to "lab")),
            listOf(Argument("network", ValueType.Text()), Argument("comment", ValueType.Text())), "192.0.2.0", "curl -sS -H \"X-Ndma-Tkn: \$KEENETIC_TOKEN\" ", rci,
        )
        checkPlatformCopy(Platform.Keenetic, "user", Item("rd_test", mapOf("name" to "rd_test")), nameArg, "rd_test", null, rci)
        checkPlatformCopy(Platform.Snmp, "ip/address", Item("1", mapOf("address" to "192.0.2.1/24")), listOf(Argument("address", ValueType.Text())), "192.0.2.1/24", null)
        checkPlatformCopy(
            Platform.Upnp, "ip/firewall/nat", Item("1", mapOf("chain" to "dstnat", "action" to "dst-nat", "dst-port" to "8080")),
            listOf(Argument("chain", ValueType.Text()), Argument("action", ValueType.Text()), Argument("dst-port", ValueType.Text())), "8080", null,
        )
    }
}
