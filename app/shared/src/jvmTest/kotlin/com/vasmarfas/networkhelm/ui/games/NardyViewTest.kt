package com.vasmarfas.networkhelm.ui.games

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.vasmarfas.networkhelm.App
import com.vasmarfas.networkhelm.FakeRouter
import com.vasmarfas.networkhelm.Shell
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.packs.bundledPacks
import com.vasmarfas.networkhelm.transport.MemoryTrustStore
import com.vasmarfas.networkhelm.ui.about.AboutDialog
import com.vasmarfas.networkhelm.ui.main.MainScreen
import com.vasmarfas.networkhelm.ui.main.RouterTab
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import kotlinx.coroutines.test.TestScope
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

@OptIn(ExperimentalTestApi::class)
class NardyViewTest {

    private fun SkikoComposeUiTest.picture(name: String) {
        val directory = File("build/screenshots").also { it.mkdirs() }
        ImageIO.write(captureToImage().toAwtImage(), "png", File(directory, "$name.png"))
    }

    private fun SkikoComposeUiTest.press(point: Int) {
        onNodeWithTag("nardy-board").performTouchInput { click(BoardShape(Size(width.toFloat(), height.toFloat())).checker(point, 0, 1)) }
    }

    private fun directory(path: String, vararg children: String) = path to MenuSchema(MenuPath.parse(path), NodeKind.Directory, children.toList(), emptyList(), emptyList())

    @Test
    fun theWordsOfTheGameInTheSearchOpenItsWindow() = runDesktopComposeUiTest(1100, 700) {
        Locale.setDefault(Locale.ENGLISH)
        val router = FakeRouter(schemas = mapOf(directory("ip", "firewall"), directory("ip/firewall", "filter")))
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        waitUntil(timeoutMillis = 5_000) { tab.menu?.isNotEmpty() == true }
        onNodeWithTag("menu-search").performTextInput("нарды")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Long Nardy")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("menu-search").performKeyInput { pressKey(Key.Enter) }
        waitUntil(timeoutMillis = 5_000) { tab.nardyWindow != null }
        assertEquals("Long Nardy", tab.workspace.windows.single().title)
        onNodeWithTag("nardy-two").assertExists()
        onNodeWithTag("menu-search").performTextReplacement("Backgammon")
        onNodeWithTag("menu-search").performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals(1, tab.workspace.windows.size)
    }

    @Test
    fun aDoubleClickOnTheIconOfTheAboutDialogOpensTheGameWithoutARouter() = runDesktopComposeUiTest(1000, 800) {
        Locale.setDefault(Locale.ENGLISH)
        val shell = Shell(Services(MemoryStorage(), MemoryTrustStore(), neighbors = null), TestScope())
        setContent { App(shell) }
        shell.about = true
        onNodeWithTag("about-icon").performMouseInput { doubleClick() }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("nardy-dialog")).fetchSemanticsNodes().isNotEmpty() }
        assertFalse(shell.about)
        onNodeWithTag("nardy-two").performClick()
        onNodeWithTag("nardy-roll").performClick()
        onNodeWithTag("nardy-close").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("nardy-dialog")).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun aLongPressOnTheIconStartsTheGameToo() = runDesktopComposeUiTest(900, 700) {
        var started = 0
        setContent { NetworkHelmTheme { AboutDialog(onNardy = { started++ }) {} } }
        onNodeWithTag("about-icon").performTouchInput { longClick() }
        waitForIdle()
        assertEquals(1, started)
    }

    @Test
    fun twoPlayersMoveByPressesOnTheBoardAndTakeAMoveBack() = runDesktopComposeUiTest(900, 640) {
        Locale.setDefault(Locale.ENGLISH)
        val game = NardyGame(Random(5))
        setContent { NetworkHelmTheme(dark = true) { NardyView(game) } }
        onNodeWithTag("nardy-two").performClick()
        onNodeWithTag("nardy-roll").performClick()
        val side = game.position.turn
        press(side.point(0))
        assertEquals(0, game.chosen)
        val target = game.targets.first()
        press(target)
        assertEquals(CHECKERS - 1, game.position.of(side)[0])
        assertEquals(target, game.landed)
        press(target)
        picture("nardy-dark")
        onNodeWithTag("nardy-undo").performClick()
        assertEquals(CHECKERS, game.position.of(side)[0])
        assertNull(game.landed)
    }

    @Test
    fun aPressOnThePointOfBothDiceMovesThereAndTheTurnPassesByItself() = runDesktopComposeUiTest(900, 640) {
        Locale.setDefault(Locale.ENGLISH)
        val game = NardyGame(Random(5))
        setContent { NetworkHelmTheme(dark = true) { NardyView(game) } }
        onNodeWithTag("nardy-two").performClick()
        do {
            game.begin(NardyMode.Two)
            game.roll()
        } while (game.position.dice.size != 2)
        val side = game.position.turn
        val sum = game.position.dice.sum()
        onNodeWithTag("nardy-finish").performClick()
        assertFalse(game.finishes)
        press(side.point(0))
        assertEquals(side.point(sum), game.targets.last())
        press(side.point(sum))
        assertEquals(1, game.position.of(side)[sum])
        assertEquals(side.point(sum), game.landed)
        onNodeWithTag("nardy-undo").performClick()
        assertEquals(CHECKERS, game.position.of(side)[0])
        press(side.point(0))
        press(side.point(sum))
        onNodeWithText("No moves left, press Done").assertExists()
        onNodeWithTag("nardy-finish").performClick()
        waitUntil(timeoutMillis = 10_000) { game.position.turn == side.other }
    }

    @Test
    fun theComputerPlaysBlackWithPausesAndGivesTheMoveBack() = runDesktopComposeUiTest(900, 640) {
        Locale.setDefault(Locale.ENGLISH)
        val game = NardyGame(Random(11))
        setContent { NetworkHelmTheme(dark = false) { NardyView(game) } }
        onNodeWithTag("nardy-computer").performClick()
        if (game.position.turn == Side.White) {
            onNodeWithTag("nardy-roll").performClick()
            while (game.position.moves.isNotEmpty()) game.play(game.position.moves.first())
            onNodeWithTag("nardy-done").performClick()
        }
        waitUntil(timeoutMillis = 30_000) { game.position.turn == Side.White && game.position.black[0] < CHECKERS }
        onNodeWithText("Your move, you play white").assertExists()
        picture("nardy-light")
    }
}
