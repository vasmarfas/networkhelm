package com.vasmarfas.networkhelm.ui.main

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.vasmarfas.networkhelm.App
import com.vasmarfas.networkhelm.FakeRouter
import com.vasmarfas.networkhelm.Shell
import com.vasmarfas.networkhelm.app.BackgroundTabs
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.packs.MenuEntry
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.transport.MemoryTrustStore
import kotlinx.coroutines.runBlocking
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class KeptTabsTest {

    // a router that counts the schemas asked of its interfaces
    private class Counted(private val router: FakeRouter) : DeviceSession by router {
        val described = AtomicInteger()

        override suspend fun describe(path: MenuPath): MenuSchema = router.describe(path).also { if (path.toString() == "interface") described.incrementAndGet() }
    }

    // the schemas the interfaces of the first router took over their window, a visit to the tab of a second router and the return
    private fun SkikoComposeUiTest.visit(mode: BackgroundTabs): Int {
        Locale.setDefault(Locale.ENGLISH)
        val first = Counted(FakeRouter(mapOf("interface" to listOf(Item("*1", mapOf("name" to "ether1", "type" to "ether", "running" to "true"))))))
        lateinit var shell: Shell
        setContent {
            val scope = rememberCoroutineScope()
            shell = remember { Shell(Services(MemoryStorage(), MemoryTrustStore(), neighbors = null), scope) }
            App(shell)
        }
        runOnIdle { runBlocking { shell.settings.change { it.copy(backgroundTabs = mode) } } }
        runOnIdle { shell.add(first, "192.0.2.1") }
        waitUntil(timeoutMillis = 5_000) { shell.routers.single().menu != null }
        runOnIdle { shell.routers.single().open(MenuEntry("Interfaces", "interface")) }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("ether1")).fetchSemanticsNodes().isNotEmpty() }
        runOnIdle { shell.add(FakeRouter(id = "rd-test-other"), "192.0.2.2") }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("ether1")).fetchSemanticsNodes().isEmpty() }
        runOnIdle { shell.selected = 0 }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("ether1")).fetchSemanticsNodes().isNotEmpty() }
        return first.described.get()
    }

    @Test
    fun aTabKeptInTheBackgroundShowsItsWindowsAgainWithoutAskingTheRouter() = runDesktopComposeUiTest(1280, 800) {
        assertEquals(1, visit(BackgroundTabs.Keep))
    }

    @Test
    fun aDroppedTabAsksForItsWindowsAgainOnReturn() = runDesktopComposeUiTest(1280, 800) {
        assertEquals(2, visit(BackgroundTabs.Unload))
    }
}
