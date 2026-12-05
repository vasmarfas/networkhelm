package com.vasmarfas.networkhelm.ui.main

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.vasmarfas.networkhelm.FakeRouter
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.demo.demoHosts
import com.vasmarfas.networkhelm.demo.demoRouter
import com.vasmarfas.networkhelm.model.Argument
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.packs.MenuEntry
import com.vasmarfas.networkhelm.packs.Pack
import com.vasmarfas.networkhelm.packs.PackForm
import com.vasmarfas.networkhelm.packs.PackFormTab
import com.vasmarfas.networkhelm.packs.PackNative
import com.vasmarfas.networkhelm.packs.PackPath
import com.vasmarfas.networkhelm.packs.PackTab
import com.vasmarfas.networkhelm.packs.PackWindow
import com.vasmarfas.networkhelm.packs.bundledPacks
import com.vasmarfas.networkhelm.qr.QrCode
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class NativeFormTest {
    private val path = "native/120/6"

    private val names = listOf("mode", "port", "mac-address", "ip-address", "netmask")

    private val schema = MenuSchema(MenuPath.parse(path), NodeKind.Settings, emptyList(), emptyList(), names.map { Argument(it, ValueType.Text(), readOnly = true) })

    private val pack = Pack(
        menu = listOf("Quick Set"),
        window = PackWindow("Quick Set", listOf(PackTab("Quick Set", path))),
        paths = mapOf(
            path to PackPath(
                readonly = names,
                form = path,
                labels = mapOf("mac-address" to "MAC Address", "ip-address" to "IP Address"),
                native = PackNative(listOf(120, 6), emptyList(), single = true),
            ),
        ),
        forms = mapOf(path to PackForm(tabs = listOf(PackFormTab("Ethernet", names)))),
        prio = 10,
    )

    private fun SkikoComposeUiTest.picture(name: String) {
        val directory = File("build/screenshots").also { it.mkdirs() }
        ImageIO.write(captureToImage().toAwtImage(), "png", File(directory, "$name.png"))
    }

    @Test
    fun aWindowOfOneRecordOfTheObjectModelIsAFormOfLabelsAndValues() = runDesktopComposeUiTest(1100, 700) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val record = Item("0", mapOf("mode" to "router", "port" to "ether1", "mac-address" to "02:5A:3C:91:0F:E7", "ip-address" to "192.0.2.1", "netmask" to "255.255.255.0 (/24)"))
        val router = FakeRouter(rows = mapOf(path to listOf(record)), schemas = mapOf(path to schema), made = listOf(pack))
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Quick Set")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Quick Set").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("MAC Address")).fetchSemanticsNodes().isNotEmpty() }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("02:5A:3C:91:0F:E7")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Close").assertExists()
        picture("native-form")
    }

    @Test
    fun asciiQrRendersAsImageByValueShapeAndMultilineConfigDoesNotWrap() = runDesktopComposeUiTest(1100, 720) {
        Locale.setDefault(Locale.ENGLISH)
        val config = "[Interface]\nPrivateKey = AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=\nAddress = 10.66.66.2/32\n\n[Peer]\nPublicKey = BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=\nAllowedIPs = 0.0.0.0/0, ::/0\nEndpoint = 203.0.113.50:13231"
        val asciiQr = QrCode.encode(config).toAscii()
        val peerPath = "native/20/110"
        val peerSchema = MenuSchema(
            MenuPath.parse(peerPath),
            NodeKind.List,
            emptyList(),
            listOf("set"),
            listOf(
                Argument("name", ValueType.Text()),
                Argument("client-mtu", ValueType.Integer(), optional = true),
                Argument("client-config", ValueType.Text(), readOnly = true),
                Argument("custom-matrix", ValueType.Text(), readOnly = true),
            ),
        )
        val peerPack = Pack(
            menu = listOf("WireGuard"),
            window = PackWindow("WireGuard", listOf(PackTab("Peers", peerPath))),
            paths = mapOf(
                peerPath to PackPath(
                    columns = listOf("name"),
                    readonly = listOf("client-config", "custom-matrix"),
                    form = peerPath,
                    labels = mapOf("client-mtu" to "Client MTU", "client-config" to "Client Config", "custom-matrix" to "Client QR"),
                    native = PackNative(listOf(20, 110), emptyList(), edit = true),
                ),
            ),
            forms = mapOf(peerPath to PackForm("Peer <{name}>", listOf(PackFormTab("General", listOf("name", "client-mtu", "client-config", "custom-matrix"))))),
        )
        val row = Item("*1", mapOf("name" to "phone-anna", "client-config" to config, "custom-matrix" to asciiQr))
        val router = FakeRouter(rows = mapOf(peerPath to listOf(row)), schemas = mapOf(peerPath to peerSchema), made = listOf(peerPack))
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        tab.openItem("Peers", MenuPath.parse(peerPath), "*1", null, emptyMap(), emptyList(), row.values)
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Client Config")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("qr-custom-matrix").assertExists()
        assertEquals(0, onAllNodes(hasText("#######", substring = true)).fetchSemanticsNodes().size)
        onNodeWithTag("set-client-mtu").assertExists()
        val configBox = onNodeWithTag("multiline-client-config").assertExists()
        val bounds = configBox.fetchSemanticsNode().boundsInRoot
        assertTrue(bounds.height < 220f, "expected unwrapped 8-line config height, got ${bounds.height}")
        picture("wireguard-peer-qr")
    }

    @Test
    fun theDemoWireGuardPeerShowsQrImageAndConfig() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val demo = assertNotNull(demoRouter(demoHosts.getValue(Platform.RouterOs)))
        val storage = MemoryStorage()
        val tab = RouterTab(demo, "demo-ros", bundledPacks().values, storage, TableLayouts(storage))
        tab.openItem("Peers", MenuPath.parse("interface/wireguard/peers"), "*1")
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Client Config")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("qr-client-qr").performScrollTo().assertExists()
        onNodeWithTag("multiline-client-config").assertExists()
        assertEquals(0, onAllNodes(hasText("#######", substring = true)).fetchSemanticsNodes().size)
    }

    @Test
    fun theCloudWindowShowsBackToHomeLinksUnderConfigurationAndOpensThem() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val demo = assertNotNull(demoRouter(demoHosts.getValue(Platform.RouterOs)))
        val storage = MemoryStorage()
        val tab = RouterTab(demo, "demo-ros", bundledPacks().values, storage, TableLayouts(storage))
        tab.open(MenuEntry("Cloud", "ip/cloud"))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Back To Home Users")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Configuration").assertExists()
        onNodeWithTag("link-Back To Home Users").assertExists()
        onNodeWithTag("link-Back To Home Files").assertExists()
        onNodeWithText("BTH VPN WireGuard").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("qr-vpn-wireguard-client-config-qrcode")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("multiline-vpn-wireguard-client-config").assertExists()
        onNodeWithTag("link-Back To Home Users").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("192.168.216.2/32")).fetchSemanticsNodes().isNotEmpty() }
        tab.open(MenuEntry("Cloud", "ip/cloud"))
        waitForIdle()
        onNodeWithTag("link-Back To Home Files").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("pub/manual.pdf")).fetchSemanticsNodes().isNotEmpty() }
    }
}
