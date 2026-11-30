package com.vasmarfas.networkhelm.ui.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.vasmarfas.networkhelm.App
import com.vasmarfas.networkhelm.FakeRouter
import com.vasmarfas.networkhelm.Shell
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.model.Argument
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.nettools.MacRegistry
import com.vasmarfas.networkhelm.nettools.WellKnownPorts
import com.vasmarfas.networkhelm.nettools.parseRegdb
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.transport.MemoryTrustStore
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ToolsDialogTest {

    private fun ComposeUiTest.showPane(pane: @Composable () -> Unit) = setContent {
        NetworkHelmTheme {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) { pane() }
        }
    }

    private fun ComposeUiTest.shown(text: String) = onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    private fun ComposeUiTest.shown(tag: String, text: String) = onAllNodes(hasTestTag(tag) and hasText(text)).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun aBrowserListsEveryToolAndMarksThoseOfTheApp() {
        assertEquals(NetTool.entries, listed(null, null, tcp = false))
        val ofTheApp = listOf(NetTool.Ping, NetTool.Traceroute, NetTool.Ports, NetTool.LanScan, NetTool.Dns, NetTool.Whois, NetTool.IpInfo, NetTool.Speed, NetTool.Wake)
        assertEquals(ofTheApp, NetTool.entries.filterNot { runs(it, null, null, tcp = false) })
        assertTrue(NetTool.Traceroute !in listed(null, null, tcp = true))
        assertTrue(NetTool.Ports in listed(null, null, tcp = true))
    }

    @Test
    fun theConnectScreenOpensTheToolsAndTheCalculatorAnswersAsTheNetworkIsTyped() = runDesktopComposeUiTest(1000, 800) {
        Locale.setDefault(Locale.ENGLISH)
        val shell = Shell(Services(MemoryStorage(), MemoryTrustStore(), neighbors = null), TestScope())
        setContent { App(shell) }
        onNodeWithTag("tools").performClick()
        waitUntil(timeoutMillis = 5_000) { shell.toolsShown }
        onNodeWithTag("tool-Subnet").performClick()
        onNodeWithTag("subnet-input").performTextClearance()
        onNodeWithTag("subnet-input").performTextInput("10.1.2.3/20")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("10.1.0.0/20")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("255.255.240.0").assertExists()
        onNodeWithText("10.1.15.255").assertExists()
        onNodeWithText("4096").assertExists()
        onNodeWithTag("tools-close").performClick()
        waitUntil(timeoutMillis = 5_000) { !shell.toolsShown }
    }

    @Test
    fun theMacLookupNamesTheVendorFromTheRegistryItIsGiven() = runDesktopComposeUiTest(1000, 800) {
        Locale.setDefault(Locale.ENGLISH)
        val registry = MacRegistry.parse("#2026-09-25\n4C5E0C\tRouterboard.com\tLV\n")
        setContent { NetworkHelmTheme { ToolsDialog(vendors = { registry }) {} } }
        onNodeWithTag("tool-Mac").performClick()
        onNodeWithTag("mac-input").performTextInput("4c:5e:0c:11:22:33")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Routerboard.com")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("LV").assertExists()
        onNodeWithText("MA-L 4C:5E:0C:00:00:00 – 4C:5E:0C:FF:FF:FF").assertExists()
        onNodeWithText("IEEE registry of 2026-09-25").assertExists()
        onNodeWithTag("mac-input").performTextClearance()
        onNodeWithTag("mac-input").performTextInput("02:00:00:00:00:01")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("none: the address is random or locally administered")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun theCalculatorTakesARangeAndGivesItsBlocksAndTheNetworkAroundIt() = runDesktopComposeUiTest(1000, 800) {
        Locale.setDefault(Locale.ENGLISH)
        showPane { SubnetPane() }
        onNodeWithTag("subnet-input").performTextClearance()
        onNodeWithTag("subnet-input").performTextInput("192.168.1.10-192.168.5.110")
        waitUntil(timeoutMillis = 5_000) { shown("192.168.0.0/21") }
        onNodeWithText("192.168.1.10").assertExists()
        onNodeWithText("192.168.5.110").assertExists()
        onNodeWithText("1125").assertExists()
        onNodeWithText("255.255.248.0").assertExists()
        onNodeWithText("192.168.7.255").assertExists()
        onNode(hasTestTag("subnet-blocks") and hasText("192.168.2.0/23", substring = true)).assertExists()
        onNode(hasTestTag("subnet-blocks") and hasText("192.168.5.110/32", substring = true)).assertExists()
        onNodeWithTag("subnet-input").performTextClearance()
        onNodeWithTag("subnet-input").performTextInput("192.168.1.10-100")
        waitUntil(timeoutMillis = 5_000) { shown("192.168.1.100") }
        onNodeWithText("91").assertExists()
        onNodeWithText("192.168.1.0/25").assertExists()
        onNodeWithText("192.168.1.127").assertExists()
        onNodeWithTag("subnet-input").performTextClearance()
        onNodeWithTag("subnet-input").performTextInput("192.168.1.10-5")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("subnet-blocks")).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun theSplitterCutsANetworkByCountAndByPrefix() = runDesktopComposeUiTest(1000, 800) {
        Locale.setDefault(Locale.ENGLISH)
        showPane { SplitPane() }
        waitUntil(timeoutMillis = 5_000) { shown("192.168.0.64/26") }
        onNodeWithText("192.168.0.192/26").assertExists()
        onNodeWithText("4 × /26, hosts in each: 62").assertExists()
        onNodeWithTag("split-number").performTextClearance()
        onNodeWithTag("split-number").performTextInput("5")
        waitUntil(timeoutMillis = 5_000) { shown("192.168.0.224/27") }
        onNodeWithText("8 × /27, hosts in each: 30").assertExists()
        onNodeWithTag("split-number").performTextClearance()
        onNodeWithTag("split-number").performTextInput("300")
        waitUntil(timeoutMillis = 5_000) { shown("The network has fewer addresses than parts.") }
        onNodeWithText("By prefix").performClick()
        onNodeWithTag("split-number").performTextClearance()
        onNodeWithTag("split-number").performTextInput("25")
        waitUntil(timeoutMillis = 5_000) { shown("192.168.0.128/25") }
        onNodeWithText("2 × /25, hosts in each: 126").assertExists()
        onNodeWithTag("split-number").performTextClearance()
        onNodeWithTag("split-number").performTextInput("23")
        waitUntil(timeoutMillis = 5_000) { shown("The prefix must be from 24 to 32.") }
    }

    @Test
    fun theSplitterAllocatesBlocksByHostsAndTakesARangeForTheNetwork() = runDesktopComposeUiTest(1000, 800) {
        Locale.setDefault(Locale.ENGLISH)
        showPane { SplitPane() }
        onNodeWithText("VLSM").performClick()
        waitUntil(timeoutMillis = 5_000) { shown("192.168.0.224/30") }
        onNodeWithText("192.168.0.0/25").assertExists()
        onNodeWithText("192.168.0.128/26").assertExists()
        onNodeWithText("192.168.0.192/27").assertExists()
        onNodeWithText("228 / 256").assertExists()
        onNodeWithTag("split-network").performTextClearance()
        onNodeWithTag("split-network").performTextInput("10.0.0.10-10.0.0.127")
        waitUntil(timeoutMillis = 5_000) { shown("The network is too small for these hosts.") }
        onNodeWithTag("split-hosts").performTextClearance()
        onNodeWithTag("split-hosts").performTextInput("50")
        waitUntil(timeoutMillis = 5_000) { shown("10.0.0.64/26") }
        onNodeWithText("64 / 118").assertExists()
    }

    @Test
    fun theSplitterSummarisesAListAndNamesTheEntryItCannotRead() = runDesktopComposeUiTest(1000, 800) {
        Locale.setDefault(Locale.ENGLISH)
        showPane { SplitPane() }
        onNodeWithText("Summarize").performClick()
        waitUntil(timeoutMillis = 5_000) { shown("10.0.0.0/22") }
        onNodeWithText("Entries: 3, blocks: 1").assertExists()
        onNodeWithTag("split-list").performTextClearance()
        onNodeWithTag("split-list").performTextInput("10.0.0.0/24, 10.0.1.5-10.0.1.255, nonsense")
        waitUntil(timeoutMillis = 5_000) { shown("nonsense is not a network or a range.") }
        onNodeWithTag("split-list").performTextClearance()
        onNodeWithTag("split-list").performTextInput("10.0.0.0/24, 10.0.1.5-10.0.1.255")
        waitUntil(timeoutMillis = 5_000) { shown("Entries: 2, blocks: 8") }
        onNodeWithText("10.0.0.0/24").assertExists()
        onNodeWithText("10.0.1.5/32").assertExists()
    }

    @Test
    fun thePortReferenceFindsAPortByServiceAndByWordsOfItsDescription() = runDesktopComposeUiTest(1000, 800) {
        Locale.setDefault(Locale.ENGLISH)
        showPane { PortsReferencePane() }
        onNodeWithTag("ports-ref-filter").performTextInput("winbox")
        waitUntil(timeoutMillis = 5_000) { shown("8291") }
        onNodeWithText("MikroTik management").assertExists()
        assertTrue(onAllNodes(hasText("ssh")).fetchSemanticsNodes().isEmpty())
        onNodeWithTag("ports-ref-filter").performTextClearance()
        onNodeWithTag("ports-ref-filter").performTextInput("mail transfer")
        waitUntil(timeoutMillis = 5_000) { shown("Mail transfer between servers") }
        onNodeWithText("smtp").assertExists()
        onNodeWithTag("ports-ref-filter").performTextClearance()
        onNodeWithTag("ports-ref-filter").performTextInput("zzzz")
        waitUntil(timeoutMillis = 5_000) { shown("Nothing found") }
    }

    @Test
    fun theWifiTableGivesTheChannelsOfABandWithTheirFrequenciesAndBlocks() = runDesktopComposeUiTest(1000, 800) {
        Locale.setDefault(Locale.ENGLISH)
        showPane { WifiChannelsPane() }
        waitUntil(timeoutMillis = 5_000) { shown("2437") }
        // without the chart the table has the room for the whole band
        onNodeWithTag("wifi-chart-on").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("wifi-chart")).fetchSemanticsNodes().isEmpty() }
        onNodeWithText("2-6 (4), 6-10 (8)").assertExists()
        assertEquals(3, onAllNodes(hasText("1, 6 and 11 do not overlap")).fetchSemanticsNodes().size)
        onNodeWithText("5 GHz").performClick()
        waitUntil(timeoutMillis = 5_000) { shown("5180") }
        assertTrue(shown("36-48 (42)"))
        assertTrue(shown("36-64 (50)"))
        assertTrue(shown("DFS: radar check before use"))
    }

    @Test
    fun aChannelChosenShowsTheRangeItsWidthTakesAndTheChannelsItRunsInto() = runDesktopComposeUiTest(1000, 900) {
        Locale.setDefault(Locale.ENGLISH)
        showPane { WifiChannelsPane() }
        waitUntil(timeoutMillis = 5_000) { shown("2437") }
        onNodeWithTag("wifi-chart").assertExists()
        assertTrue(shown("wifi-taken", "Click a channel on the chart or in the table to see what it runs into."))
        onNodeWithText("2437").performClick()
        waitUntil(timeoutMillis = 5_000) { shown("wifi-taken", "Channel 6, 20 MHz: 2427-2447 MHz, runs into channels 3-9") }
        onNodeWithText("40").performClick()
        waitUntil(timeoutMillis = 5_000) { shown("wifi-taken", "Channel 6, 40 MHz: 2427-2467 MHz, runs into channels 3-13") }
        onNodeWithText("below, eC").performClick()
        waitUntil(timeoutMillis = 5_000) { shown("wifi-taken", "Channel 6, 40 MHz: 2407-2447 MHz, runs into channels 1-9") }
        // a tap at the left end of the chart chooses channel 1, which has nothing below it
        onNodeWithTag("wifi-chart").performTouchInput { click(Offset(32.dp.toPx() + 2f, height / 2f)) }
        waitUntil(timeoutMillis = 5_000) { shown("wifi-taken", "Channel 1 does not fit 40 MHz here") }
        onNodeWithText("5 GHz").performClick()
        onNodeWithText("160").performClick()
        onNodeWithText("5260").performClick()
        waitUntil(timeoutMillis = 5_000) { shown("wifi-taken", "Channel 52, 160 MHz: 5170-5330 MHz, runs into channels 36-64") }
    }

    @Test
    fun theRulesOfACountryAndTheCountriesThatAllowAChannelComeFromWirelessRegdb() = runDesktopComposeUiTest(1000, 900) {
        Locale.setDefault(Locale.ENGLISH)
        val text = listOf(
            "country 00:", "\t(2402 - 2472 @ 40), (20)",
            "country DE: DFS-ETSI", "\t(2400 - 2483.5 @ 40), (100 mW)", "\t(5250 - 5350 @ 80), (100 mW), NO-OUTDOOR, DFS, AUTO-BW",
            "country US: DFS-FCC", "\t(2400 - 2472 @ 40), (30)",
        ).joinToString("\n")
        val regdb = Regdb(parseRegdb(text), mapOf("DE" to listOf("Germany", "Германия"), "US" to listOf("United States", "Соединенные Штаты")))
        showPane { WifiCountriesPane(regdb = { regdb }) }
        waitUntil(timeoutMillis = 5_000) { shown("United States (US)") }
        assertTrue(shown("2400-2472"))
        assertTrue(shown("1-11"))
        assertTrue(shown("30 (1000)"))
        onNodeWithTag("reg-country").performClick()
        onNodeWithText("Germany (DE)").performClick()
        waitUntil(timeoutMillis = 5_000) { shown("5250-5350") }
        assertTrue(shown("DFS, indoor only"))
        onNodeWithText("Where allowed").performClick()
        onNodeWithTag("reg-channel").performClick()
        onNodeWithText("13 (2472)").performClick()
        waitUntil(timeoutMillis = 5_000) { shown("Germany") }
        assertTrue(onAllNodes(hasText("United States")).fetchSemanticsNodes().isEmpty(), "the United States stop at 2472")
        assertTrue(onAllNodes(hasText("World, no country set")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun aRouterWithTheWirelessPackageTellsItsOwnRulesCountryByCountry() = runDesktopComposeUiTest(1000, 900) {
        Locale.setDefault(Locale.ENGLISH)
        val ranges = mapOf(
            "russia" to "2402-2482/b,g,gn20,gn40(20dBm),5170-5250/a,an20,an40,ac20,ac40,ac80(20dBm)/passive,indoor",
            "united states" to "2402-2472/b,g,gn20,gn40(30dBm)",
        )
        val fake = FakeRouter(output = mapOf("interface/wireless/info/country-list" to listOf(Item("", mapOf("countries" to "russia,united states")))), packages = setOf("routeros", "wireless"))
        val router = object : DeviceSession by fake {
            override fun run(path: MenuPath, command: String, arguments: Map<String, String>): Flow<Item> =
                if (command == "country-info") flowOf(Item("", mapOf("ranges" to ranges.getValue(arguments.getValue("country"))))) else fake.run(path, command, arguments)
        }
        showPane { WifiCountriesPane(router, regdb = { Regdb(emptyList(), emptyMap()) }) }
        onNodeWithTag("reg-source").performClick()
        onNodeWithText("rd-test: wireless package of RouterOS").performClick()
        // the country of the language of the app comes first
        waitUntil(timeoutMillis = 5_000) { shown("2402-2472") }
        onNodeWithTag("reg-country").performClick()
        onNodeWithText("russia").performClick()
        waitUntil(timeoutMillis = 5_000) { shown("2402-2482") }
        assertTrue(shown("indoor only, no network of its own (NO-IR)"))
        onNodeWithText("Where allowed").performClick()
        onNodeWithText("Start").performClick()
        waitUntil(timeoutMillis = 5_000) { shown("reg-read", "Read 2 of 2 countries") }
        assertTrue(shown("united states"))
        onNodeWithTag("reg-channel").performClick()
        onNodeWithText("13 (2472)").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("united states")).fetchSemanticsNodes().isEmpty() }
        assertTrue(shown("russia"))
    }

    @Test
    fun aRouterOfTheWifiPackageTellsItsRulesByRegInfoOfItsRadio() = runDesktopComposeUiTest(1000, 900) {
        Locale.setDefault(Locale.ENGLISH)
        val configuration = MenuPath.parse("interface/wifi/configuration")
        val fake = FakeRouter(
            mapOf("interface/wifi/radio" to listOf(Item("*7", mapOf("interface" to "wifi1", "hw-caps" to "sniffer", "bands" to "5ghz-ac")))),
            schemas = mapOf(
                configuration.toString() to MenuSchema(configuration, NodeKind.List, emptyList(), listOf("add", "set"), listOf(Argument("country", ValueType.Enumeration(), choices = listOf("Latvia", "Superchannel")))),
            ),
            packages = setOf("routeros", "wifi-qcom-ac"),
        )
        val asked = mutableListOf<Map<String, String>>()
        val router = object : DeviceSession by fake {
            override fun run(path: MenuPath, command: String, arguments: Map<String, String>): Flow<Item> {
                if (command != "reg-info") return fake.run(path, command, arguments)
                asked += arguments
                val ranges = if (arguments["country"] == "Latvia") "2402-2482/20dBm/40MHz,5490-5730/30dBm/160MHz/dfs" else "2402-2482/30dBm/40MHz"
                return flowOf(Item("", mapOf("ranges" to ranges)))
            }
        }
        showPane { WifiCountriesPane(router, regdb = { Regdb(emptyList(), emptyMap()) }) }
        onNodeWithTag("reg-source").performClick()
        onNodeWithText("rd-test: wifi package of RouterOS").performClick()
        waitUntil(timeoutMillis = 5_000) { shown("5490-5730") }
        assertTrue(shown("30 (1000)"))
        assertEquals(mapOf("number" to "*7", "country" to "Latvia"), asked.first())
    }

    @Test
    fun aRouterOfTheWifiPackageWithoutARadioSaysSo() = runDesktopComposeUiTest(1000, 900) {
        Locale.setDefault(Locale.ENGLISH)
        val router = FakeRouter(packages = setOf("routeros", "wifi-qcom"))
        showPane { WifiCountriesPane(router, regdb = { Regdb(emptyList(), emptyMap()) }) }
        onNodeWithTag("reg-source").performClick()
        onNodeWithText("rd-test: wifi package of RouterOS").performClick()
        waitUntil(timeoutMillis = 15_000) { shown("The router has no radio of the wifi package to ask: reg-info takes a radio.") }
    }

    @Test
    fun theBundledRegdbHasTheCountriesAndTheirNames() {
        val regdb = runBlocking { bundledRegdb() }
        assertTrue(regdb.domains.size > 150)
        assertTrue(regdb.domains.single { it.code == "RU" }.rules.isNotEmpty())
        assertEquals(listOf("Russia", "Россия"), regdb.names["RU"])
        assertTrue(regdb.domains.all { it.code == "00" || it.code in regdb.names }, "every country has its name")
    }

    @Test
    fun theHexPaneWritesAnAddressForAnOptionAndReadsTheOptionBack() = runDesktopComposeUiTest(1000, 800) {
        Locale.setDefault(Locale.ENGLISH)
        showPane { HexPane() }
        waitUntil(timeoutMillis = 5_000) { shown("0x0A6700FA") }
        onNodeWithTag("hex-code").performTextInput("1")
        waitUntil(timeoutMillis = 5_000) { shown("0x01040A6700FA") }
        onNodeWithText("With sub-option 1").assertExists()
        onNodeWithTag("hex-input").performTextClearance()
        onNodeWithTag("hex-input").performTextInput("0x01040A6700FA")
        waitUntil(timeoutMillis = 5_000) { shown("1: 10.103.0.250") }
        assertTrue(onAllNodes(hasText("IP addresses")).fetchSemanticsNodes().isEmpty())
        onNodeWithTag("hex-input").performTextClearance()
        onNodeWithTag("hex-input").performTextInput("0A6700FA 0A000001")
        waitUntil(timeoutMillis = 5_000) { shown("10.103.0.250, 10.0.0.1") }
    }

    @Test
    fun everyPortOfTheReferenceHasItsDescription() {
        assertEquals(WellKnownPorts.all.map { it.port }, PortDescriptions.keys.toList())
    }

    @Test
    fun theTransferPaneGivesTheThirdOfSizeSpeedAndTime() = runDesktopComposeUiTest(1000, 800) {
        Locale.setDefault(Locale.ENGLISH)
        showPane { TransferPane() }
        waitUntil(timeoutMillis = 5_000) { shown("transfer-time-result", "1 min 20 s") }
        onNodeWithText("13 min 20 s").assertExists()
        onNodeWithText("8 s").assertExists()
        onNodeWithTag("transfer-speed").performTextClearance()
        onNodeWithTag("transfer-speed").performTextInput("1000")
        waitUntil(timeoutMillis = 5_000) { shown("transfer-time-result", "8 s") }
        onNode(hasText("Speed") and hasClickAction()).performClick()
        waitUntil(timeoutMillis = 5_000) { shown("transfer-speed-result", "100") }
        onNode(hasText("Size") and hasClickAction()).performClick()
        waitUntil(timeoutMillis = 5_000) { shown("transfer-size-result", "10") }
        onNodeWithTag("transfer-overhead").performTextClearance()
        onNodeWithTag("transfer-overhead").performTextInput("20")
        waitUntil(timeoutMillis = 5_000) { shown("transfer-size-result", "8") }
    }
}
