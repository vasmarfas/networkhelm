package com.vasmarfas.networkhelm.ui.main

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.vasmarfas.networkhelm.FakeRouter
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.model.Argument
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.packs.bundledPacks
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class ChannelPickerTest {

    private val path = MenuPath.parse("interface/wireless")

    private val schema = MenuSchema(
        path, NodeKind.List, emptyList(), listOf("add", "print", "remove", "set"),
        listOf(
            Argument("name", ValueType.Text()),
            Argument("band", ValueType.Enumeration(closed = true), choices = listOf("2ghz-b/g/n", "5ghz-a/n/ac")),
            Argument("channel-width", ValueType.Enumeration(closed = true), choices = listOf("20mhz", "20/40mhz-Ce", "20/40mhz-eC")),
            Argument("frequency", ValueType.Integer(0, 4294967295, scaled = true), choices = listOf("auto")),
        ),
    )

    private val router = FakeRouter(
        mapOf(path.toString() to listOf(Item("*5", mapOf("name" to "wlan1", "band" to "2ghz-b/g/n", "channel-width" to "20/40mhz-Ce", "frequency" to "auto")))),
        schemas = mapOf(path.toString() to schema),
        output = mapOf("interface/wireless/info/allowed-channels" to listOf(Item("", mapOf("channels" to (1..7).joinToString(",") { "${2407 + 5 * it}/20-Ce/gn" })))),
    )

    // as the 951Ui without a country: 1 to 11 at 20 MHz, and with the second half above only 1 to 7
    private val session = object : DeviceSession by router {
        override fun run(path: MenuPath, command: String, arguments: Map<String, String>): Flow<Item> =
            if (arguments["channel-width"] == "20mhz") flowOf(Item("", mapOf("channels" to (1..11).joinToString(",") { "${2407 + 5 * it}/20/gn" }))) else router.run(path, command, arguments)
    }

    // a channel of CAPsMAN v1 as its window comes over 8291 from the descriptions of the router
    private val capsPath = MenuPath.parse("native/88/157")

    private val caps = FakeRouter(
        mapOf(capsPath.toString() to listOf(Item("*2", mapOf("name" to "channel-6", "frequency" to "2437", "band" to "2ghz-onlyn", "control-channel-width" to "20MHz", "extension-channel" to "disabled")))),
        schemas = mapOf(
            capsPath.toString() to MenuSchema(
                capsPath, NodeKind.List, emptyList(), listOf("add", "print", "remove", "set"),
                listOf(
                    Argument("name", ValueType.Text()),
                    Argument("frequency", ValueType.Text()),
                    Argument("secondary-frequency", ValueType.Text()),
                    Argument("control-channel-width", ValueType.Enumeration(closed = true), choices = listOf("5MHz", "10MHz", "20MHz", "40MHz turbo")),
                    Argument("band", ValueType.Enumeration(closed = true), choices = listOf("2ghz-onlyn", "5ghz-onlyn")),
                    Argument("extension-channel", ValueType.Enumeration(closed = true), choices = listOf("disabled", "Ce", "eC", "XX")),
                ),
            ),
        ),
    )

    // a channel of wifi takes a list of frequencies
    private val wifiPath = MenuPath.parse("interface/wifi/channel")

    private val wifi = FakeRouter(
        mapOf(wifiPath.toString() to listOf(Item("*1", mapOf("name" to "ch1", "band" to "2ghz-ax", "width" to "20mhz", "frequency" to "2412,2437")))),
        schemas = mapOf(
            wifiPath.toString() to MenuSchema(
                wifiPath, NodeKind.List, emptyList(), listOf("add", "print", "remove", "set"),
                listOf(
                    Argument("name", ValueType.Text()),
                    Argument("band", ValueType.Enumeration(closed = true), choices = listOf("2ghz-ax", "5ghz-ax")),
                    Argument("width", ValueType.Enumeration(closed = true), choices = listOf("20mhz", "20/40mhz")),
                    Argument("frequency", ValueType.Many(ValueType.Text())),
                ),
            ),
        ),
    )

    private fun SkikoComposeUiTest.shown(text: String) = onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    private fun SkikoComposeUiTest.typed(text: String) =
        onAllNodes(hasSetTextAction() and hasAnyAncestor(hasTestTag("field-frequency")) and hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun aChannelPickedForAListOfFrequenciesGoesIntoTheList() = runDesktopComposeUiTest(1200, 900) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val tab = RouterTab(wifi, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.openItem("Channel", wifiPath, "*1")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("channels-frequency")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("channels-frequency").performClick()
        waitUntil(timeoutMillis = 5_000) { shown("2462 (channel 11)") }
        onNodeWithText("2462 (channel 11)").performClick()
        waitUntil(timeoutMillis = 5_000) { typed("2462") }
        assertEquals(true, typed("2412") && typed("2437"), "the frequencies before stay")
    }

    @Test
    fun aChannelAlreadyInTheListLeavesIt() {
        assertEquals("2412,2437,2462", toggled("2412,2437", "2462", ","))
        assertEquals("2412, 2462", toggled("2412, 2437, 2462", "2437", ", "))
        assertEquals("2412", toggled("", "2412", ","))
    }

    @Test
    fun theChannelsOfTheBandAndWidthOfTheFormAreOfferedAsTheRouterAllowsThem() = runDesktopComposeUiTest(1200, 900) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val tab = RouterTab(session, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.openItem("WiFi Interface", path, "*5")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("channels-frequency")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("channels-frequency").performClick()
        waitUntil(timeoutMillis = 5_000) { shown("2412 (channel 1)") }
        // the second half of 20/40mhz-Ce lies above the control channel
        assertEquals(true, shown("2402-2442, 1, 6 and 11 do not overlap"))
        waitUntil(timeoutMillis = 5_000) { shown("not allowed by the router") }
        assertEquals(mapOf("interface" to "wlan1", "band" to "2ghz-b/g/n", "channel-width" to "20/40mhz-Ce"), router.ran.last { it.first == "interface/wireless/info/allowed-channels" }.second)
        assertEquals(true, shown("2422-2462"))
        // above 11 there is no room, below it 7 and 11 are allowed at 20 MHz
        waitUntil(timeoutMillis = 5_000) { shown("the width does not fit, not allowed by the router, fits with 20/40mhz-eC, 1, 6 and 11 do not overlap") }
        assertEquals(true, shown("2437-2477, not allowed by the router, fits with 20/40mhz-eC"))
        // 8 to 11 fit with the second half below, 12 to 14 do not: each of them is not allowed at 20 MHz
        assertEquals(4, onAllNodes(hasText("fits with 20/40mhz-eC", substring = true)).fetchSemanticsNodes().size)
        onNodeWithText("2417 (channel 2)").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasSetTextAction() and hasAnyAncestor(hasTestTag("field-frequency")) and hasText("2417")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun aChannelOfCapsmanFromTheDescriptionsOfTheRouterHasThePickerByItsFields() = runDesktopComposeUiTest(1200, 900) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val tab = RouterTab(caps, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.openItem("Channel", capsPath, "*2")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("channels-frequency")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(true, onAllNodes(hasTestTag("channels-secondary-frequency")).fetchSemanticsNodes().isEmpty())
        onNodeWithTag("channels-frequency").performClick()
        waitUntil(timeoutMillis = 5_000) { shown("2462 (channel 11)") }
        assertEquals(true, shown("2452-2472, 1, 6 and 11 do not overlap"), "20 MHz with the extension channel disabled")
        assertEquals(true, onAllNodes(hasText("auto")).fetchSemanticsNodes().isEmpty(), "no auto: an empty frequency of CAPsMAN is its own choice")
        assertEquals(true, caps.ran.none { it.first.endsWith("allowed-channels") }, "CAPsMAN has no radio to ask")
        onNodeWithText("2462 (channel 11)").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasSetTextAction() and hasAnyAncestor(hasTestTag("field-frequency")) and hasText("2462")).fetchSemanticsNodes().isNotEmpty() }
    }
}
