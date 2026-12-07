package com.vasmarfas.networkhelm

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.transport.MemoryTrustStore
import kotlinx.coroutines.test.TestScope
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class ApartTabsTest {

    private fun SkikoComposeUiTest.picture(name: String) {
        val directory = File("build/screenshots").also { it.mkdirs() }
        ImageIO.write(captureToImage().toAwtImage(), "png", File(directory, "$name.png"))
    }

    private fun SkikoComposeUiTest.present(text: String) = onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun aTabSentByItsMenuOrDraggedOffTheStripGetsAWindowOfItsOwnAndComesBackByItsMenu() = runDesktopComposeUiTest(900, 300) {
        Locale.setDefault(Locale.ENGLISH)
        val shell = Shell(Services(MemoryStorage(), MemoryTrustStore(), neighbors = null), TestScope(), canDetach = true)
        shell.add(FakeRouter(id = "rd-test-first"), "192.0.2.1")
        shell.add(FakeRouter(id = "rd-test-second"), "192.0.2.2")
        val (first, second) = shell.routers.toList()
        setContent {
            ShellTheme(shell) {
                Column {
                    TitleBarContent(shell, Modifier.height(40.dp), Modifier, shell::separate)
                    for (tab in shell.apart) ApartTitleBarContent(shell, tab, Modifier.height(40.dp), Modifier) { shell.rejoin(tab) }
                }
            }
        }
        onNodeWithText(first.title).performMouseInput { rightClick() }
        waitUntil(timeoutMillis = 5_000) { present("Open in a separate window") }
        picture("tab-menu")
        onNodeWithText("Open in a separate window").performClick()
        waitUntil(timeoutMillis = 5_000) { shell.apart.toList() == listOf(first) }
        assertEquals(listOf(second), shell.routers.toList())

        onNodeWithText(second.title).performMouseInput {
            press()
            moveBy(Offset(0f, 200f))
            release()
        }
        waitUntil(timeoutMillis = 5_000) { shell.apart.toList() == listOf(first, second) }
        assertEquals(emptyList(), shell.routers.toList())

        onNodeWithText(first.title).performMouseInput { rightClick() }
        waitUntil(timeoutMillis = 5_000) { present("Return to the main window") }
        onNodeWithText("Return to the main window").performClick()
        waitUntil(timeoutMillis = 5_000) { shell.routers.toList() == listOf(first) }
        assertEquals(listOf(second), shell.apart.toList())
    }
}
