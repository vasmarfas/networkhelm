package com.vasmarfas.networkhelm.ui.main

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.vasmarfas.networkhelm.FakeRouter
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.packs.MenuEntry
import com.vasmarfas.networkhelm.packs.bundledPacks
import com.vasmarfas.networkhelm.ui.kit.Fold
import com.vasmarfas.networkhelm.ui.kit.LocalCompact
import com.vasmarfas.networkhelm.ui.kit.LocalFold
import com.vasmarfas.networkhelm.ui.kit.LocalTouchScreen
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import com.vasmarfas.networkhelm.ui.theme.TouchMetrics
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class FoldTest {
    private val address = "192.0.2.1/24"

    private fun tab(): RouterTab {
        val storage = MemoryStorage()
        val rows = listOf(Item("*1", mapOf("address" to address, "network" to "192.0.2.0", "interface" to "ether1")))
        return RouterTab(FakeRouter(rows = mapOf("ip/address" to rows)), "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
    }

    private fun SkikoComposeUiTest.picture(name: String) {
        val directory = File("build/screenshots").also { it.mkdirs() }
        ImageIO.write(captureToImage().toAwtImage(), "png", File(directory, "$name.png"))
    }

    private fun SkikoComposeUiTest.openAddresses(tab: RouterTab): Rect {
        waitUntil(timeoutMillis = 10_000) { tab.menu != null }
        tab.open(MenuEntry("Addresses", "ip/address"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText(address, substring = true)).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        return onAllNodes(hasText(address, substring = true)).fetchSemanticsNodes().first().boundsInRoot
    }

    @Test
    fun uprightAsABookTheMenuReachesTheFoldAndTheWindowsStandBeyondIt() = runDesktopComposeUiTest(1000, 700) {
        Locale.setDefault(Locale.ENGLISH)
        val tab = tab()
        val fold = Fold(Rect(500f, 0f, 520f, 700f), vertical = true, halfOpened = true)
        setContent { NetworkHelmTheme { CompositionLocalProvider(LocalFold provides fold) { MainScreen(tab, onDisconnect = {}) } } }
        val cell = openAddresses(tab)
        picture("fold-book")
        assertEquals(500f, onNodeWithTag("left-menu").fetchSemanticsNode().boundsInRoot.right, 0.5f)
        assertTrue(cell.left >= 520f, "the window stands beyond the fold: $cell")
    }

    @Test
    fun aFoldTooNearTheEdgeLeavesTheMenuAsItIs() = runDesktopComposeUiTest(1000, 700) {
        Locale.setDefault(Locale.ENGLISH)
        val tab = tab()
        val fold = Fold(Rect(120f, 0f, 120f, 700f), vertical = true, halfOpened = true)
        setContent { NetworkHelmTheme { CompositionLocalProvider(LocalFold provides fold) { MainScreen(tab, onDisconnect = {}) } } }
        openAddresses(tab)
        assertEquals(200f, onNodeWithTag("left-menu").fetchSemanticsNode().boundsInRoot.width, 0.5f)
    }

    @Test
    fun onATableTheWindowsStandAboveTheFoldAndTheBarsAndTheMenuBelowIt() = runDesktopComposeUiTest(1000, 800) {
        Locale.setDefault(Locale.ENGLISH)
        val tab = tab()
        val fold = Fold(Rect(0f, 400f, 1000f, 400f), vertical = false, halfOpened = true)
        setContent { NetworkHelmTheme { CompositionLocalProvider(LocalFold provides fold) { MainScreen(tab, onDisconnect = {}) } } }
        val cell = openAddresses(tab)
        picture("fold-tabletop")
        onNodeWithTag("tabletop").assertExists()
        assertTrue(cell.bottom <= 400f, "the window stands above the fold: $cell")
        val disconnect = onNodeWithTag("disconnect").fetchSemanticsNode().boundsInRoot
        assertTrue(disconnect.top >= 400f, "the bar lies below the fold: $disconnect")
    }

    @Test
    fun aFlatFoldLeavesTheLayoutWhole() = runDesktopComposeUiTest(1000, 800) {
        Locale.setDefault(Locale.ENGLISH)
        val tab = tab()
        val fold = Fold(Rect(0f, 400f, 1000f, 400f), vertical = false, halfOpened = false)
        setContent { NetworkHelmTheme { CompositionLocalProvider(LocalFold provides fold) { MainScreen(tab, onDisconnect = {}) } } }
        openAddresses(tab)
        onNodeWithTag("tabletop").assertDoesNotExist()
        assertTrue(onNodeWithTag("disconnect").fetchSemanticsNode().boundsInRoot.bottom < 100f)
    }

    @Test
    fun aPhoneHalfOpenOnATableShowsTheWindowAboveTheFoldAndItsTitleWithTheMenuBelow() = runDesktopComposeUiTest(412, 900) {
        Locale.setDefault(Locale.ENGLISH)
        val tab = tab()
        val fold = Fold(Rect(0f, 450f, 412f, 450f), vertical = false, halfOpened = true)
        setContent {
            NetworkHelmTheme {
                CompositionLocalProvider(LocalCompact provides true, LocalTouchScreen provides true, LocalFold provides fold) { TouchMetrics(48.dp) { MainScreen(tab, onDisconnect = {}) } }
            }
        }
        val cell = openAddresses(tab)
        assertTrue(cell.bottom <= 450f, "the window stands above the fold: $cell")
        picture("fold-phone-tabletop")
        val back = onNodeWithTag("back").fetchSemanticsNode().boundsInRoot
        assertTrue(back.top >= 450f && back.height >= 48f, "the title of the window lies below the fold, under the hand: $back")
    }

    @Test
    fun aTouchScreenGivesAFingerItsTargetsInTheWideLayoutToo() = runDesktopComposeUiTest(1000, 700) {
        Locale.setDefault(Locale.ENGLISH)
        val tab = tab()
        setContent { NetworkHelmTheme { CompositionLocalProvider(LocalTouchScreen provides true) { TouchMetrics(48.dp) { MainScreen(tab, onDisconnect = {}) } } } }
        openAddresses(tab)
        picture("touch-wide")
        val disconnect = onNodeWithTag("disconnect").fetchSemanticsNode().boundsInRoot
        assertTrue(disconnect.height >= 48f && disconnect.width >= 48f, "a button of the bar takes a finger: $disconnect")
        val find = onNodeWithTag("find").fetchSemanticsNode().boundsInRoot
        assertTrue(find.height >= 48f, "a field takes a finger: $find")
    }

    @Test
    fun whatAWindowHoldsStaysWhenTheLayoutTurnsFromWideToPhoneAndBack() = runDesktopComposeUiTest(1000, 700) {
        Locale.setDefault(Locale.ENGLISH)
        val tab = tab()
        var compact by mutableStateOf(false)
        setContent { NetworkHelmTheme { CompositionLocalProvider(LocalCompact provides compact) { MainScreen(tab, onDisconnect = {}) } } }
        openAddresses(tab)
        onNodeWithTag("find").performTextInput("192.0")
        compact = true
        waitForIdle()
        onNodeWithTag("back").assertExists()
        onNodeWithTag("find").assert(hasText("192.0"))
        compact = false
        waitForIdle()
        onNodeWithTag("find").assert(hasText("192.0"))
    }
}
