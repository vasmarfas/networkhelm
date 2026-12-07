package com.vasmarfas.networkhelm.ui.chart

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.demo.demoHosts
import com.vasmarfas.networkhelm.demo.demoRouter
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.packs.bundledPacks
import com.vasmarfas.networkhelm.ui.files.FileExchange
import com.vasmarfas.networkhelm.ui.files.LocalFile
import com.vasmarfas.networkhelm.ui.files.LocalFileExchange
import com.vasmarfas.networkhelm.ui.kit.LocalTouchScreen
import com.vasmarfas.networkhelm.ui.main.MainScreen
import com.vasmarfas.networkhelm.ui.main.RouterTab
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
class ChartPanelTest {

    private fun SkikoComposeUiTest.picture(name: String) {
        val directory = File("build/screenshots").also { it.mkdirs() }
        ImageIO.write(captureToImage().toAwtImage(), "png", File(directory, "$name.png"))
    }

    private fun ChartLine.known() = values(samples.data).take(samples.data.size).count { !it.isNaN() }

    @Test
    fun aPanelOfTheDemoRouterFollowsLiveValuesExportsThemAndOpensAgainFromATemplate() = runDesktopComposeUiTest(1200, 800) {
        Locale.setDefault(Locale.ENGLISH)
        val demo = assertNotNull(demoRouter(demoHosts.getValue(Platform.RouterOs)))
        val storage = MemoryStorage()
        val tab = RouterTab(demo, "demo-ros", bundledPacks().values, storage, TableLayouts(storage))
        val saved = HashMap<String, ByteArray>()
        val exchange = object : FileExchange {
            override suspend fun pick() = emptyList<LocalFile>()

            override suspend fun save(name: String, bytes: ByteArray): Boolean {
                saved[name] = bytes
                return true
            }
        }
        val charts = tab.charts
        val panel = charts.openPanel(
            "Charts",
            listOf(
                charts.lines(listOf(Probe("system/resource", "cpu-load", "CPU Load", id = "", unit = PERCENT))),
                charts.lines(listOf(Probe("system/resource", "free-memory", "Free Memory", id = "", unit = BYTES))),
                charts.lines(listOf(Probe("interface", "tx-byte", "Tx Byte", key = "name", name = "ether1", unit = BYTES), Probe("interface", "rx-byte", "Rx Byte", key = "name", name = "ether1", unit = BYTES))),
                charts.lines(listOf(Probe("interface", "rx-bits-per-second", "Rx", name = "ether1", monitor = "interface/monitor-traffic", argument = "interface", unit = BITS))),
            ),
        )
        setContent { CompositionLocalProvider(LocalFileExchange provides exchange) { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } } }
        waitUntil(timeoutMillis = 20_000) { panel.lines.all { it.known() >= 3 } }
        assertTrue(panel.lines.none { it.probe.unresolved || it.missing || it.problem != null })
        val sent = panel.lines.first { it.probe.property == "tx-byte" }
        assertTrue(sent.values(sent.samples.data).take(sent.samples.data.size).any { it > 0 })
        assertEquals(4, onAllNodes(hasTestTag("chart-card")).fetchSemanticsNodes().size)
        assertEquals(5, onAllNodes(hasTestTag("chart-line")).fetchSemanticsNodes().size)
        picture("chart-panel")

        onNodeWithTag("chart-export").performClick()
        onNodeWithText("Picture (PNG)").performClick()
        waitUntil(timeoutMillis = 5_000) { "Charts.png" in saved }
        assertEquals(listOf(0x89, 0x50, 0x4E, 0x47), saved.getValue("Charts.png").take(4).map { it.toInt() and 0xFF })
        onNodeWithTag("chart-export").performClick()
        onNodeWithText("Table (CSV)").performClick()
        waitUntil(timeoutMillis = 5_000) { "Charts.csv" in saved }
        val table = saved.getValue("Charts.csv").decodeToString().lines()
        assertEquals("time,CPU Load (%),Free Memory (B),ether1 Tx Byte (B/s),ether1 Rx Byte (B/s),ether1 Rx (bps)", table.first())
        assertTrue(table.size > 4)

        onNodeWithTag("chart-templates").performClick()
        onNodeWithText("Save as template").performClick()
        onNodeWithTag("chart-template-name").assertExists()
        onNodeWithText("Save as template").performClick()
        waitUntil(timeoutMillis = 5_000) { charts.templates.isNotEmpty() }
        onNodeWithTag("charts").performClick()
        onNodeWithTag("chart-template").performClick()
        val copy = charts.panels.values.single { it !== panel }
        waitUntil(timeoutMillis = 20_000) { copy.lines.size == 5 && copy.lines.all { it.known() >= 1 } }
        assertEquals(panel.lines.map { it.probe }, copy.lines.map { it.probe })
        assertEquals(4, copy.charts.size)
        charts.closeAll()
    }

    @Test
    fun aNumberOfAFormOpensAPanelWithItsLines() = runDesktopComposeUiTest(1200, 800) {
        Locale.setDefault(Locale.ENGLISH)
        val demo = assertNotNull(demoRouter(demoHosts.getValue(Platform.RouterOs)))
        val storage = MemoryStorage()
        val tab = RouterTab(demo, "demo-ros", bundledPacks().values, storage, TableLayouts(storage))
        tab.openItem("Interface <ether1>", MenuPath.parse("interface"), "*1", "ether1")
        setContent { CompositionLocalProvider(LocalTouchScreen provides true) { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("chart-button")).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasTestTag("chart-button")).onFirst().performClick()
        onNodeWithTag("chart-open").performClick()
        val lines = tab.charts.panels.values.single().lines
        assertTrue(lines.isNotEmpty())
        waitUntil(timeoutMillis = 10_000) { lines.all { it.known() >= 2 } }
        picture("chart-from-form")
        tab.charts.closeAll()
    }
}
