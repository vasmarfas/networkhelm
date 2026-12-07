package com.vasmarfas.networkhelm.ui.main

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.vasmarfas.networkhelm.FakeRouter
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.model.Argument
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.packs.MenuEntry
import com.vasmarfas.networkhelm.packs.bundledPacks
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class WindowCopyTest {

    private fun SkikoComposeUiTest.picture(name: String) {
        val directory = File("build/screenshots").also { it.mkdirs() }
        ImageIO.write(captureToImage().toAwtImage(), "png", File(directory, "$name.png"))
    }

    private fun SkikoComposeUiTest.count(matcher: SemanticsMatcher) = onAllNodes(matcher).fetchSemanticsNodes().size

    @Test
    fun aSecondPingHasAnAddressAndARunOfItsOwn() = runDesktopComposeUiTest(1100, 700) {
        Locale.setDefault(Locale.ENGLISH)
        val ping = MenuPath.parse("tool/ping")
        val schema = MenuSchema(ping, NodeKind.Command, emptyList(), emptyList(), listOf(Argument("address", ValueType.Ip4), Argument("size", ValueType.Integer(28, 65535))))
        val router = FakeRouter(schemas = mapOf(ping.toString() to schema), endless = true)
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Ping", ping.toString()))
        val address = hasSetTextAction() and hasAnyAncestor(hasTestTag("field-address"))
        waitUntil(timeoutMillis = 5_000) { count(hasText("Start")) == 1 }
        onNode(address).performTextInput("192.0.2.10")
        onNodeWithText("Start").performClick()
        waitUntil(timeoutMillis = 5_000) { router.ran.size == 1 }

        onNodeWithContentDescription("One more such window, with fields and a run of its own").performClick()
        waitUntil(timeoutMillis = 5_000) { count(address) == 2 }
        assertEquals(listOf("Ping", "Ping"), tab.workspace.windows.map { it.title })
        assertEquals(1, count(address and hasText("192.0.2.10")), "the copy starts with a field of its own")
        onAllNodes(address).onLast().performTextInput("198.51.100.7")
        onAllNodesWithText("Start").onLast().performClick()
        waitUntil(timeoutMillis = 5_000) { router.ran.size == 2 }
        assertEquals(listOf("192.0.2.10", "198.51.100.7"), router.ran.map { it.second["address"] })
        waitForIdle()
        picture("window-copy")
    }

    @Test
    fun theCopiesOfAWindowComeBackEachAfterAReconnect() = runDesktopComposeUiTest(1100, 700) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val packs = bundledPacks().values
        val tables = TableLayouts(storage)
        val first = RouterTab(FakeRouter(), "192.0.2.1", packs, storage, tables)
        var shown by mutableStateOf(first)
        setContent { NetworkHelmTheme { MainScreen(shown, onDisconnect = {}) } }
        waitForIdle()
        first.open(MenuEntry("Addresses", "ip/address"))
        first.copy(first.workspace.windows.single())
        val layout = ListSerializer(SavedWindow.serializer())
        waitUntil(timeoutMillis = 5_000) { runBlocking { storage.read("workspace-rd-test-id.json") }?.let { Json.decodeFromString(layout, it).size } == 2 }

        val second = RouterTab(FakeRouter(), "192.0.2.1", packs, storage, tables)
        shown = second
        waitUntil(timeoutMillis = 5_000) { second.workspace.windows.size == 2 }
        waitForIdle()
        assertEquals(listOf("Addresses", "Addresses"), second.workspace.windows.map { it.title })
        assertEquals(first.workspace.windows.map { it.position }, second.workspace.windows.map { it.position })
    }
}
