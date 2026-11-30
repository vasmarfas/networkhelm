package com.vasmarfas.networkhelm.ui.kit

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import kotlin.test.Test
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class TextMenusTest {

    private val copy = hasText("Copy").or(hasText("Копировать"))

    @Test
    fun copyComesOnlyWithSomethingSelected() = runDesktopComposeUiTest(400, 200) {
        setContent {
            NetworkHelmTheme { TextMenus(dark = false) { HintHost { Box(Modifier.fillMaxSize().padding(40.dp)) { Text("rd-text") } } } }
        }
        onNodeWithText("rd-text").performMouseInput { rightClick(center) }
        waitForIdle()
        assertTrue(onAllNodes(copy).fetchSemanticsNodes().isEmpty(), "a menu with a grey Copy opened")
        onNodeWithText("rd-text").performMouseInput { doubleClick(center) }
        onNodeWithText("rd-text").performMouseInput { rightClick(center) }
        waitForIdle()
        assertTrue(onAllNodes(copy).fetchSemanticsNodes().isNotEmpty(), "the selected text has no Copy")
        onNode(copy).performMouseInput { moveTo(center) }
        waitForIdle()
        onNodeWithText("rd-text").assertExists()
    }
}
