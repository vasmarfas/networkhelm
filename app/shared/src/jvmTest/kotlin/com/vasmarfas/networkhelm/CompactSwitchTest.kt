package com.vasmarfas.networkhelm

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.layout
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Constraints
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.demo.demoHosts
import com.vasmarfas.networkhelm.demo.demoRouter
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.transport.MemoryTrustStore
import kotlinx.coroutines.test.TestScope
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull

@OptIn(ExperimentalTestApi::class)
class CompactSwitchTest {

    private fun SkikoComposeUiTest.present(text: String) = onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    // the app gets the width only in the measure, as a window whose frame is dragged, and the mouse moves over it after each change
    private fun SkikoComposeUiTest.demoWindow(): (Int) -> Unit {
        Locale.setDefault(Locale.ENGLISH)
        val shell = Shell(Services(MemoryStorage(), MemoryTrustStore(), neighbors = null), TestScope())
        shell.add(assertNotNull(demoRouter(demoHosts.getValue(Platform.RouterOs))), "demo-ros")
        var width by mutableIntStateOf(1400)
        setContent {
            Box(Modifier.layout { measurable, constraints ->
                val placeable = measurable.measure(Constraints.fixed(width, constraints.maxHeight))
                layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(0, 0) }
            }) { App(shell) }
        }
        return { next ->
            width = next
            waitForIdle()
            onRoot().performMouseInput {
                moveTo(Offset(200f, 300f))
                moveTo(Offset(350f, 100f))
            }
            waitForIdle()
        }
    }

    @Test
    fun aMenuOpenInAWideWindowClosesWhenTheWindowNarrowsToAPhoneAndWidensAgain() = runDesktopComposeUiTest(1400, 800) {
        val resize = demoWindow()
        onAllNodes(hasText("IP"))[0].performClick()
        waitUntil(timeoutMillis = 5_000) { present("Kid Control") }
        resize(420)
        assertFalse(present("Kid Control"))
        resize(1400)
        assertFalse(present("Kid Control"))
    }

    @Test
    fun aGroupOpenInTheMenuOfAPhoneDoesNotComeBackAsAnOpenMenuInAWideWindow() = runDesktopComposeUiTest(1400, 800) {
        val resize = demoWindow()
        resize(420)
        onAllNodes(hasText("IP"))[0].performClick()
        waitUntil(timeoutMillis = 5_000) { present("Kid Control") }
        resize(1400)
        assertFalse(present("Kid Control"))
        resize(420)
        resize(1400)
    }
}
