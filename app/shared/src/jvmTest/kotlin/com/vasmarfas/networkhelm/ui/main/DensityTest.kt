package com.vasmarfas.networkhelm.ui.main

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.vasmarfas.networkhelm.App
import com.vasmarfas.networkhelm.Shell
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.demo.demoHosts
import com.vasmarfas.networkhelm.demo.demoRouter
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.packs.MenuEntry
import com.vasmarfas.networkhelm.transport.MemoryTrustStore
import com.vasmarfas.networkhelm.ui.kit.LocalTouchScreen
import com.vasmarfas.networkhelm.ui.kit.UiDensity
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class DensityTest {

    private val names = hasAnyAncestor(hasTestTag("table")) and hasText("Name ", substring = true)

    // the first labels of the form of an interface, in their order
    private val labels = listOf("Enabled", "Comment", "Name", "Default Name", "Type", "MTU", "Actual MTU", "L2 MTU")

    private fun SkikoComposeUiTest.picture(name: String) {
        val directory = File("build/screenshots").also { it.mkdirs() }
        ImageIO.write(captureToImage().toAwtImage(), "png", File(directory, "$name.png"))
    }

    // nothing of the node is cut off by the edge of the screen or of a list
    private fun SemanticsNode.whole() = size.height > 0 && boundsInRoot.height >= size.height - 0.5f

    private fun SkikoComposeUiTest.dp(px: Float) = px / density.density

    private fun SkikoComposeUiTest.dense(shell: Shell, density: UiDensity?) {
        runOnIdle { runBlocking { shell.settings.change { it.copy(density = density) } } }
        waitForIdle()
    }

    // what the screen holds in the normal density, as a phone had it before, and in the automatic one, which a phone takes as compact
    private fun <T> SkikoComposeUiTest.both(shell: Shell, name: String, measure: () -> T): Pair<T, T> {
        dense(shell, UiDensity.Normal)
        val normal = measure()
        picture("density-normal-$name")
        dense(shell, null)
        val compact = measure()
        picture("density-compact-$name")
        return normal to compact
    }

    // the rows of the table its height holds, at the step between the names of the rows read
    private fun SkikoComposeUiTest.rowsHeld(): Float {
        val tops = onAllNodes(names).fetchSemanticsNodes().map { it.positionInRoot.y }.sorted()
        val step = (tops.last() - tops.first()) / (tops.size - 1)
        return onNodeWithTag("table").fetchSemanticsNode().boundsInRoot.height / step
    }

    // the fields shown whole: the label of each on the screen and the label of the next one under it at least begun
    private fun SkikoComposeUiTest.fieldsShown(): Int {
        val shown = labels.map { onNode(hasText(it)).fetchSemanticsNode() }.takeWhile { it.boundsInRoot.height > 0 }
        return shown.zipWithNext().count { (label, _) -> label.whole() }
    }

    // the app with the demo RouterOS in its tab
    private fun SkikoComposeUiTest.demo(touch: Boolean): Shell {
        Locale.setDefault(Locale.ENGLISH)
        lateinit var shell: Shell
        setContent {
            val scope = rememberCoroutineScope()
            shell = remember { Shell(Services(MemoryStorage(), MemoryTrustStore(), neighbors = null), scope) }
            CompositionLocalProvider(LocalTouchScreen provides touch) { App(shell) }
        }
        runOnIdle { shell.add(assertNotNull(demoRouter(demoHosts.getValue(Platform.RouterOs))), "routeros.demo") }
        waitUntil(timeoutMillis = 10_000) { shell.routers.single().menu != null }
        return shell
    }

    private fun entries(tab: RouterTab): SemanticsMatcher {
        val titles = assertNotNull(tab.menu).map { it.title }
        return hasClickAction() and SemanticsMatcher("an entry of the menu") { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text in titles } }
    }

    @Test
    fun aPhoneTakesTheCompactDensityAndShowsMoreOfTheMenuTheTableAndTheForm() = runDesktopComposeUiTest(360, 780) {
        val shell = demo(touch = true)
        val tab = shell.routers.single()
        val entries = entries(tab)
        val menu = both(shell, "menu") { onAllNodes(entries).fetchSemanticsNodes().count { it.whole() } }
        val entryHeight = dp(onAllNodes(entries).fetchSemanticsNodes().first().size.height.toFloat())

        tab.open(MenuEntry("Interfaces", "interface"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(names).fetchSemanticsNodes().size > 1 }
        val rows = both(shell, "interfaces") { onAllNodes(names).fetchSemanticsNodes().count { it.whole() } to rowsHeld() }
        // a row shows its first two lines, and the whole of it once selected
        val rest = hasAnyAncestor(hasTestTag("table")) and hasText("FP Tx ", substring = true)
        assertTrue(onAllNodes(rest).fetchSemanticsNodes().none { it.layoutInfo.isPlaced })
        onNode(hasText("Name ether2")).performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(rest).fetchSemanticsNodes().any { it.layoutInfo.isPlaced } }
        picture("density-compact-interfaces-selected")

        tab.openItem("Interface", MenuPath.parse("interface"), "*1")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Default Name")).fetchSemanticsNodes().isNotEmpty() }
        val form = both(shell, "form") { fieldsShown() }
        val editor = dp(onAllNodes(hasSetTextAction()).fetchSemanticsNodes().first().size.height.toFloat())
        val back = dp(onNodeWithTag("back").fetchSemanticsNode().size.height.toFloat())

        println("density of a phone 360x780 dp, normal then compact: menu $menu, interfaces named and held $rows, form fields $form; compact menu entry $entryHeight dp, editor $editor dp, back $back dp")
        assertTrue(menu.second > menu.first, "menu entries $menu")
        assertTrue(rows.second.first > rows.first.first && rows.second.second > rows.first.second * 1.5f, "rows $rows")
        assertTrue(form.second > form.first, "fields $form")
        assertTrue(entryHeight >= 40f && editor >= 40f && back >= 40f, "what a finger presses stays 40 dp: $entryHeight, $editor, $back")
    }

    @Test
    fun aWindowUnderAMouseKeepsTheRowsOfTheThemeUntilTheSettingsPickADensity() = runDesktopComposeUiTest(1280, 800) {
        val shell = demo(touch = false)
        val entries = entries(shell.routers.single())
        fun entry() = dp(onAllNodes(entries).fetchSemanticsNodes().first().size.height.toFloat())
        fun field() = dp(onAllNodes(hasSetTextAction()).fetchSemanticsNodes().first().size.height.toFloat())
        assertEquals(26f to 26f, entry() to field())
        dense(shell, UiDensity.Compact)
        assertEquals(22f to 22f, entry() to field())
        dense(shell, UiDensity.Spacious)
        assertEquals(30f to 30f, entry() to field())
    }
}
