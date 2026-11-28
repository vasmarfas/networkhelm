package com.vasmarfas.networkhelm.ui.workspace

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.vasmarfas.networkhelm.FakeClipboard
import com.vasmarfas.networkhelm.ui.kit.HintHost
import com.vasmarfas.networkhelm.ui.kit.Selectable
import com.vasmarfas.networkhelm.ui.kit.readText
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class WorkspaceCopyTest {

    private val message = "HOME assigned 192.168.22.139 for 2C:07:3C:00:90:52"

    // the screen, its window and the details of a line of the log each make text selectable; the drag starts off the edge the window resizes by
    @Test
    fun textSelectedInAWindowIsCopiedWithTheKeys() = runDesktopComposeUiTest(900, 600) {
        val state = WorkspaceState()
        state.open("Entry", DpOffset.Zero, DpSize(600.dp, 200.dp))
        val clipboard = FakeClipboard()
        setContent {
            CompositionLocalProvider(LocalClipboard provides clipboard) {
                NetworkHelmTheme { HintHost { Workspace(state, Modifier.testTag("workspace")) { Selectable { BasicText(message, Modifier.padding(start = 40.dp).testTag("message")) } } } }
            }
        }
        onNodeWithTag("message").performMouseInput {
            moveTo(Offset(1f, centerY))
            press()
            moveTo(Offset(width - 1f, centerY))
            release()
        }
        waitForIdle()
        onNodeWithTag("message").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.C) } }
        waitForIdle()
        assertEquals(message, runBlocking { clipboard.readText() })
    }
}
