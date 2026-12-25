package com.vasmarfas.networkhelm.ui.connect

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.App
import com.vasmarfas.networkhelm.FakeRouter
import com.vasmarfas.networkhelm.Shell
import com.vasmarfas.networkhelm.app.AppSettings
import com.vasmarfas.networkhelm.app.LocalSettings
import com.vasmarfas.networkhelm.app.MemorySecrets
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.app.SavedOrder
import com.vasmarfas.networkhelm.app.SavedRouter
import com.vasmarfas.networkhelm.app.SavedRouters
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.app.Settings
import com.vasmarfas.networkhelm.app.Snippet
import com.vasmarfas.networkhelm.app.Snippets
import com.vasmarfas.networkhelm.app.passwordKey
import com.vasmarfas.networkhelm.packs.MenuEntry
import com.vasmarfas.networkhelm.routeros.RouterOsLogin
import com.vasmarfas.networkhelm.ssh.ExecResult
import com.vasmarfas.networkhelm.ssh.SftpClient
import com.vasmarfas.networkhelm.ssh.ShellChannel
import com.vasmarfas.networkhelm.ssh.SshSession
import com.vasmarfas.networkhelm.transport.ByteStream
import com.vasmarfas.networkhelm.transport.MemoryTrustStore
import com.vasmarfas.networkhelm.ui.table.CommentMode
import com.vasmarfas.networkhelm.ui.table.TableLayout
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import com.vasmarfas.networkhelm.ui.terminal.LocalTerminal
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import javax.imageio.ImageIO
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

@OptIn(ExperimentalTestApi::class)
class SavedTreeTest {
    private fun saved(storage: MemoryStorage, vararg routers: SavedRouter) = SavedRouters(storage).also { saved -> runBlocking { routers.forEach { saved.save(it) } } }

    private fun services(storage: MemoryStorage, secrets: MemorySecrets = MemorySecrets(), onLogin: (RouterOsLogin) -> Unit = {}) =
        Services(storage, MemoryTrustStore(), null, secrets) { login, _, _ ->
            onLogin(login)
            FakeRouter(id = "rd-test-${login.host}")
        }

    private fun tree(storage: MemoryStorage, vararg expanded: String) = TableLayouts(storage).apply {
        this["connect/saved"] = TableLayout(tree = true)
        this["connect/tree"] = TableLayout(expanded = expanded.toList())
    }

    private val routerRow = SemanticsMatcher("a router of the tree") { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("tree-router-") == true }

    private fun SkikoComposeUiTest.shown(tag: String) = onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    private fun SkikoComposeUiTest.place(tag: String) = onNodeWithTag(tag).fetchSemanticsNode().positionInRoot

    private fun SkikoComposeUiTest.marked(address: String) = onAllNodes(hasTestTag("tree-opened") and hasAnyAncestor(hasTestTag("tree-router-$address"))).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun theGroupsAreFoldersInFoldersThatCountTheirRoutersAndTheViewIsKept() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = saved(
            storage,
            SavedRouter("192.0.2.61", "rd-test", group = "Moscow/Center/Office 3"),
            SavedRouter("192.0.2.62", "rd-test", group = "Moscow/Center"),
            SavedRouter("192.0.2.63", "rd-test", group = "Moscow / North /"),
            SavedRouter("192.0.2.64", "rd-test", group = "office"),
            SavedRouter("192.0.2.65", "rd-test"),
        )
        val tables = TableLayouts(storage)
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services(storage), saved, rememberCoroutineScope(), tables) { _, _, _ -> } } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("192.0.2.65")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("saved-tree").performClick()
        waitUntil(timeoutMillis = 5_000) { shown("tree-folder-Moscow") }
        assertEquals(true, tables["connect/saved"]?.tree, "the view stays with the layout of the table")
        assertFalse(shown("saved-groups"), "the groups of the table are the folders of the tree")

        // an old group without a slash is a folder at the top, a router without a group comes after the folders
        val tops = listOf("tree-folder-Moscow", "tree-folder-office", "tree-router-192.0.2.65").map { place(it).y }
        assertEquals(tops.sorted(), tops)
        assertTrue(onAllNodes(hasText("3") and hasAnyAncestor(hasTestTag("tree-folder-Moscow"))).fetchSemanticsNodes().isNotEmpty(), "Moscow holds three routers")
        assertFalse(shown("tree-folder-Moscow/Center"))

        onNodeWithTag("tree-folder-Moscow").performClick()
        waitUntil(timeoutMillis = 5_000) { shown("tree-folder-Moscow/Center") }
        assertTrue(shown("tree-folder-Moscow/North"), "the names of a path are trimmed and its empty folders left out")
        assertTrue(place("tree-folder-Moscow/Center").x > place("tree-folder-Moscow").x)
        onNodeWithTag("tree-folder-Moscow/Center").performClick()
        waitUntil(timeoutMillis = 5_000) { shown("tree-router-192.0.2.62") }
        assertTrue(shown("tree-folder-Moscow/Center/Office 3"))
        assertFalse(shown("tree-router-192.0.2.61"))
        assertTrue(place("tree-router-192.0.2.62").y > place("tree-folder-Moscow/Center/Office 3").y, "the folders of a folder come before its routers")
        assertEquals(listOf("Moscow", "Moscow/Center"), tables["connect/tree"]?.expanded)

        onNodeWithTag("tree-folder-Moscow").performClick()
        waitUntil(timeoutMillis = 5_000) { !shown("tree-folder-Moscow/Center") }
    }

    @Test
    fun theFilterLooksAtTheAddressUserCommentAndGroupAndOpensTheFoldersOfWhatItFinds() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = saved(
            storage,
            SavedRouter("192.0.2.71", "rd-test", group = "Moscow/Center/Office 3", comment = "core switch"),
            SavedRouter("192.0.2.72", "rd-test", group = "Moscow/Center", comment = "printer"),
            SavedRouter("192.0.2.73", "rd-test-viewer", group = "Kazan"),
            SavedRouter("192.0.2.74", "rd-test", group = "Kazan/Warehouse"),
        )
        val tables = tree(storage)
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services(storage), saved, rememberCoroutineScope(), tables) { _, _, _ -> } } }
        waitUntil(timeoutMillis = 5_000) { shown("tree-folder-Moscow") }
        assertFalse(shown("tree-router-192.0.2.71"))

        onNodeWithTag("tree-filter").performTextInput("CORE")
        waitUntil(timeoutMillis = 5_000) { shown("tree-router-192.0.2.71") }
        assertTrue(shown("tree-folder-Moscow/Center/Office 3"))
        assertFalse(shown("tree-router-192.0.2.72"))
        assertFalse(shown("tree-folder-Kazan"))
        assertTrue(onAllNodes(hasText("1") and hasAnyAncestor(hasTestTag("tree-folder-Moscow"))).fetchSemanticsNodes().isNotEmpty(), "a folder counts what the filter found in it")

        onNodeWithTag("tree-filter").performTextClearance()
        onNodeWithTag("tree-filter").performTextInput("viewer")
        waitUntil(timeoutMillis = 5_000) { shown("tree-router-192.0.2.73") }
        assertFalse(shown("tree-router-192.0.2.74"))
        assertFalse(shown("tree-folder-Moscow"))

        onNodeWithTag("tree-filter").performTextClearance()
        onNodeWithTag("tree-filter").performTextInput("warehouse")
        waitUntil(timeoutMillis = 5_000) { shown("tree-router-192.0.2.74") }
        assertFalse(shown("tree-router-192.0.2.73"))

        onNodeWithTag("tree-filter").performTextInput("-nothing")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Nothing matches the filter")).fetchSemanticsNodes().isNotEmpty() }

        // without the filter the folders are as they were before it
        onNodeWithTag("tree-filter").performTextClearance()
        waitUntil(timeoutMillis = 5_000) { shown("tree-folder-Moscow") && !shown("tree-router-192.0.2.74") }
        assertFalse(shown("tree-folder-Moscow/Center"))
        assertEquals(emptyList<String>(), tables["connect/tree"]?.expanded)
    }

    @Test
    fun aDoubleClickOnARouterOfTheTreeConnectsWithItsStoredPassword() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val secrets = MemorySecrets()
        val saved = saved(storage, SavedRouter("192.0.2.81", "rd-test", group = "Lab"))
        runBlocking { secrets.put(passwordKey("192.0.2.81", "rd-test"), "rd-test-stored") }
        var login: RouterOsLogin? = null
        var reached: String? = null
        val tables = tree(storage, "Lab")
        setContent {
            NetworkHelmTheme(dark = true) { ConnectScreen(services(storage, secrets) { login = it }, saved, rememberCoroutineScope(), tables) { _, address, _ -> reached = address } }
        }
        waitUntil(timeoutMillis = 5_000) { shown("tree-router-192.0.2.81") }
        onNodeWithTag("tree-router-192.0.2.81").performMouseInput { doubleClick() }
        waitUntil(timeoutMillis = 5_000) { reached != null }
        assertEquals("192.0.2.81", reached)
        assertEquals("rd-test-stored", login?.password)
    }

    @Test
    fun aRenamedFolderTakesItsRoutersAndTheFoldersUnderIt() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = saved(
            storage,
            SavedRouter("192.0.2.91", "rd-test", group = "Moscow/Center"),
            SavedRouter("192.0.2.92", "rd-test", group = "Moscow/Center/Office 3"),
            SavedRouter("192.0.2.93", "rd-test", group = "Moscow/Centerline"),
            SavedRouter("192.0.2.94", "rd-test", group = "Kazan"),
        )
        val tables = tree(storage, "Moscow", "Moscow/Center")
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services(storage), saved, rememberCoroutineScope(), tables) { _, _, _ -> } } }
        waitUntil(timeoutMillis = 5_000) { shown("tree-folder-Moscow/Center") }
        onNodeWithTag("tree-folder-Moscow/Center").performMouseInput { rightClick() }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Rename")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Rename").performClick()
        waitUntil(timeoutMillis = 5_000) { shown("tree-rename") }
        onNodeWithTag("tree-rename").performTextClearance()
        onNodeWithTag("tree-rename").performTextInput("Moscow / Central")
        onNodeWithTag("tree-rename-apply").performClick()
        waitUntil(timeoutMillis = 5_000) { saved.routers.value.any { it.group == "Moscow/Central" } }
        assertEquals(
            mapOf("192.0.2.91" to "Moscow/Central", "192.0.2.92" to "Moscow/Central/Office 3", "192.0.2.93" to "Moscow/Centerline", "192.0.2.94" to "Kazan"),
            saved.routers.value.associate { it.address to it.group },
        )
        // the folder opened before stays open under its new name
        waitUntil(timeoutMillis = 5_000) { shown("tree-router-192.0.2.91") }
        assertTrue(shown("tree-folder-Moscow/Central/Office 3"))
        assertFalse(shown("tree-folder-Moscow/Center"))
    }

    @Test
    fun aRouterDraggedWithTheMouseOntoAFolderMovesIntoIt() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = saved(
            storage,
            SavedRouter("192.0.2.121", "rd-test", group = "Lab"),
            SavedRouter("192.0.2.123", "rd-test", group = "Lab"),
            SavedRouter("192.0.2.124", "rd-test", group = "Lab"),
            SavedRouter("192.0.2.122", "rd-test", group = "Office/Floor 2"),
        )
        val tables = tree(storage, "Lab")
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services(storage), saved, rememberCoroutineScope(), tables) { _, _, _ -> } } }
        waitUntil(timeoutMillis = 5_000) { shown("tree-router-192.0.2.121") && shown("tree-folder-Office") }
        val step = (place("tree-folder-Office").y - place("tree-router-192.0.2.121").y) / 2
        onNodeWithTag("tree-router-192.0.2.121").performMouseInput {
            moveTo(center)
            press()
            moveBy(Offset(0f, step))
            moveBy(Offset(0f, step))
            release()
        }
        waitUntil(timeoutMillis = 5_000) { saved.routers.value.first { it.address == "192.0.2.121" }.group == "Office" }
        assertEquals("Office/Floor 2", saved.routers.value.first { it.address == "192.0.2.122" }.group)
    }

    @Test
    fun aThousandRoutersFilterLetterByLetterAndTheListComposesOnlyTheRowsInView() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val routers = List(1000) { SavedRouter("10.${it / 250}.${it % 250 / 10}.${it % 10 + 1}", "rd-test", group = "City ${it / 100}/District ${it / 10 % 10}", comment = "rd-test-$it") }
        runBlocking { storage.write(SavedRouters.FILE, Json.encodeToString(ListSerializer(SavedRouter.serializer()), routers)) }
        val saved = SavedRouters(storage).also { runBlocking { it.load() } }
        val tables = tree(storage)
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services(storage), saved, rememberCoroutineScope(), tables) { _, _, _ -> } } }
        waitUntil(timeoutMillis = 5_000) { shown("tree-folder-City 9") }
        assertTrue(onAllNodes(hasText("100") and hasAnyAncestor(hasTestTag("tree-folder-City 0"))).fetchSemanticsNodes().isNotEmpty())

        val wanted = routers[777]
        val started = TimeSource.Monotonic.markNow()
        for (letter in "rd-test-777") {
            onNodeWithTag("tree-filter").performTextInput(letter.toString())
            waitForIdle()
        }
        waitUntil(timeoutMillis = 5_000) { shown("tree-router-${wanted.address}") }
        val took = started.elapsedNow()
        assertEquals(1, onAllNodes(routerRow).fetchSemanticsNodes().size)
        assertTrue(shown("tree-folder-City 7/District 7"))
        assertTrue(took < 10.seconds, "eleven letters of the filter took $took")

        // every router matches: every folder opens, and of the 1110 rows only those in view are composed
        onNodeWithTag("tree-filter").performTextClearance()
        onNodeWithTag("tree-filter").performTextInput("rd-test")
        waitUntil(timeoutMillis = 5_000) { shown("tree-router-10.0.0.1") }
        val composed = onAllNodes(routerRow).fetchSemanticsNodes().size
        assertTrue(composed < 100, "router rows composed: $composed")
    }

    @Test
    fun aRouterOpenedFromThePanelOfATabConnectsInANewTabAndTheOpenOnesAreMarked() = runDesktopComposeUiTest(1400, 800) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val secrets = MemorySecrets()
        saved(storage, SavedRouter("192.0.2.101", "rd-test", group = "Moscow/Center"), SavedRouter("192.0.2.102", "rd-test", group = "Moscow"))
        runBlocking {
            secrets.put(passwordKey("192.0.2.101", "rd-test"), "rd-test-stored")
            // the connection screen the router goes through checks no ports of the test network
            AppSettings(storage).change { it.copy(probe = false) }
        }
        var login: RouterOsLogin? = null
        val services = services(storage, secrets) { login = it }
        lateinit var shell: Shell
        setContent {
            val scope = rememberCoroutineScope()
            shell = remember { Shell(services, scope) }
            App(shell)
        }
        runOnIdle { shell.add(FakeRouter(), "192.0.2.102") }
        waitUntil(timeoutMillis = 5_000) { shown("connections-panel") && shown("tree-folder-Moscow") }
        onNodeWithTag("tree-folder-Moscow").performClick()
        waitUntil(timeoutMillis = 5_000) { shown("tree-router-192.0.2.102") }
        assertTrue(marked("192.0.2.102"), "the router of the tab carries the mark")
        onNodeWithTag("tree-folder-Moscow/Center").performClick()
        waitUntil(timeoutMillis = 5_000) { shown("tree-router-192.0.2.101") }
        assertFalse(marked("192.0.2.101"))

        onNodeWithTag("tree-router-192.0.2.101").performMouseInput { doubleClick() }
        waitUntil(timeoutMillis = 5_000) { shell.routers.size == 2 }
        assertEquals("192.0.2.101", shell.routers.last().address)
        assertEquals(1, shell.selected)
        assertEquals("rd-test-stored", login?.password)
        waitUntil(timeoutMillis = 5_000) { shown("tree-router-192.0.2.101") && marked("192.0.2.101") }

        // the button of the toolbar hides the panel, and the settings keep it hidden
        onNodeWithTag("connections").performClick()
        waitUntil(timeoutMillis = 5_000) { !shown("connections-panel") }
        assertEquals(false, shell.settings.current.connectionPanel)
    }

    @Test
    fun theMenuAndSavedRoutersCollapseIndependently() = runDesktopComposeUiTest(1400, 800) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        saved(storage, SavedRouter("192.0.2.111", "rd-test", group = "Lab"))
        lateinit var shell: Shell
        setContent {
            val scope = rememberCoroutineScope()
            shell = remember { Shell(services(storage), scope) }
            App(shell)
        }
        runOnIdle { shell.add(FakeRouter(), "192.0.2.111") }
        waitUntil(timeoutMillis = 5_000) { shown("tree-folder-Lab") && shown("menu-collapse") }
        fun width(tag: String) = onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.width
        val panel = width("connections-panel")
        val menu = width("left-menu")
        onNodeWithTag("tree-folder-Lab").performClick()
        onNodeWithTag("connections-collapse").performClick()
        waitUntil(timeoutMillis = 5_000) { shown("connections-hosts") }
        assertTrue(width("connections-panel") < panel)
        assertEquals(menu, width("left-menu"))
        assertFalse(shown("connections-edge"))
        onNodeWithTag("menu-collapse").performClick()
        waitUntil(timeoutMillis = 5_000) { shown("menu-find") }
        assertTrue(width("left-menu") < menu)
        fun center(tag: String) = onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.center.x
        assertEquals(center("left-menu"), center("menu-find"), 1f)
        assertEquals(center("left-menu"), center("menu-expand"), 1f)
        val tab = shell.routers.single()
        waitUntil(timeoutMillis = 5_000) { tab.menu != null && tab.stage == null }
        runOnIdle {
            tab.menu = listOf(
                MenuEntry("Interfaces", "interface"),
                MenuEntry("IP", items = listOf(MenuEntry("Addresses", "ip/address"))),
            )
        }
        onNodeWithTag("menu-icon-IP").performClick()
        onNodeWithText("Addresses").assertExists()
        val directory = File("build/screenshots").also { it.mkdirs() }
        ImageIO.write(captureToImage().toAwtImage(), "png", File(directory, "collapsed-panels.png"))
        onNodeWithText("Addresses").performClick()
        waitUntil(timeoutMillis = 5_000) { tab.workspace.windows.isNotEmpty() }
        onNodeWithTag("connections-hosts").performClick()
        waitUntil(timeoutMillis = 5_000) { shown("tree-router-192.0.2.111") }
        assertEquals(panel, width("connections-panel"))
        assertTrue(shell.settings.current.menuCollapsed)
        onNodeWithTag("connections-collapse").performClick()
        waitUntil(timeoutMillis = 5_000) { shown("connections-snippets") }
        onNodeWithTag("connections-snippets").performClick()
        waitUntil(timeoutMillis = 5_000) { shown("snippets-everywhere") }
        onNodeWithTag("menu-find").performClick()
        waitUntil(timeoutMillis = 5_000) { shown("menu-search") }
        assertEquals(menu, width("left-menu"))
        assertFalse(shell.settings.current.connectionPanelCollapsed)
    }

    @Test
    fun onAPhoneThePanelIsHiddenAndSlidesOverTheWindow() = runDesktopComposeUiTest(400, 800) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        saved(storage, SavedRouter("192.0.2.111", "rd-test", group = "Lab"))
        lateinit var shell: Shell
        setContent {
            val scope = rememberCoroutineScope()
            shell = remember { Shell(services(storage), scope) }
            App(shell)
        }
        runOnIdle { shell.add(FakeRouter(), "192.0.2.112") }
        waitUntil(timeoutMillis = 5_000) { shown("more") && shell.saved.routers.value.isNotEmpty() }
        assertFalse(shown("connections-panel"))
        assertFalse(shown("connections"), "the bar of a phone keeps its room for the buttons it had")
        onNodeWithTag("more").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Connections")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Connections").performClick()
        waitUntil(timeoutMillis = 5_000) { shown("tree-folder-Lab") }
        assertTrue(onNodeWithTag("connections-panel").fetchSemanticsNode().boundsInRoot.width < 400f)

        // Back of the phone closes the panel before the windows under it
        assertTrue(shell.canGoBack)
        runOnIdle { shell.back() }
        waitUntil(timeoutMillis = 5_000) { !shown("connections-panel") }
    }

    @Test
    fun aLongAddressGivesWayToTheSortFieldInANarrowTree() = runDesktopComposeUiTest(460, 480) {
        val storage = MemoryStorage()
        val host = "distribution-switch-1234567890.example.org:8335"
        val saved = saved(storage, SavedRouter(host, "operator", comment = "AB-Office-17"))
        var order by mutableStateOf(SavedOrder.Comment)
        setContent {
            NetworkHelmTheme(dark = true) {
                val scope = rememberCoroutineScope()
                val state = remember { ConnectState(services(storage), saved, scope, TrustQuestions()) }
                CompositionLocalProvider(LocalSettings provides Settings(comments = CommentMode.InColumn, savedOrder = order)) {
                    SavedTree(saved, remember { tree(storage) }, state, {}, {}, Modifier.width(224.dp), opened = { true })
                }
            }
        }
        fun bounds(label: String) = onNode(hasText(label) and hasAnyAncestor(hasTestTag("tree-router-$host"))).fetchSemanticsNode().boundsInRoot
        waitUntil(timeoutMillis = 5_000) { shown("tree-opened") }
        assertTrue(bounds("AB-Office-17").width > 60f)
        assertTrue(bounds("AB-Office-17").right < bounds(host).left)
        assertTrue(bounds(host).right <= place("tree-opened").x)
        order = SavedOrder.User
        waitForIdle()
        assertTrue(bounds("operator").right < bounds(host).left)
        order = SavedOrder.Address
        waitForIdle()
        assertTrue(bounds(host).width > 100f)
        assertTrue(bounds(host).right <= place("tree-opened").x)
    }

    @Test
    fun theTreeStaysAtItsTopWhenTheOrderOfTheRoutersChanges() = runDesktopComposeUiTest(460, 320) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = saved(storage, *Array(40) { SavedRouter("192.0.2.${it + 1}", "rd-test", comment = "site %02d".format(40 - it)) })
        var order by mutableStateOf(SavedOrder.Address)
        setContent {
            NetworkHelmTheme(dark = true) {
                val scope = rememberCoroutineScope()
                val state = remember { ConnectState(services(storage), saved, scope, TrustQuestions()) }
                CompositionLocalProvider(LocalSettings provides Settings(savedOrder = order)) { SavedTree(saved, remember { tree(storage) }, state, {}, {}) }
            }
        }
        waitUntil(timeoutMillis = 5_000) { shown("tree-router-192.0.2.1") }
        order = SavedOrder.Comment
        waitForIdle()
        onNodeWithTag("tree-router-192.0.2.40").assertIsDisplayed()
    }

    @Test
    fun theCommentOfARouterStandsAsTheSettingOfTablesPutsIt() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = saved(storage, SavedRouter("192.0.2.71", "rd-test", comment = "core switch"))
        var mode by mutableStateOf(CommentMode.Above)
        var order by mutableStateOf(SavedOrder.Address)
        setContent {
            NetworkHelmTheme(dark = true) {
                CompositionLocalProvider(LocalSettings provides Settings(comments = mode, savedOrder = order)) {
                    ConnectScreen(services(storage), saved, rememberCoroutineScope(), tree(storage)) { _, _, _ -> }
                }
            }
        }
        waitUntil(timeoutMillis = 5_000) { shown("tree-router-192.0.2.71") }
        assertTrue(place("tree-comment").y < place("tree-router-192.0.2.71").y, "the comment stands above the router")
        mode = CommentMode.InColumn
        waitForIdle()
        assertFalse(shown("tree-comment"))
        assertTrue(onAllNodes(hasText("core switch") and hasAnyAncestor(hasTestTag("tree-router-192.0.2.71"))).fetchSemanticsNodes().isNotEmpty(), "the comment stands beside the router")
        fun left(label: String) = onNode(hasText(label) and hasAnyAncestor(hasTestTag("tree-router-192.0.2.71"))).fetchSemanticsNode().boundsInRoot.left
        assertTrue(left("192.0.2.71") < left("core switch"))
        order = SavedOrder.Comment
        waitForIdle()
        assertTrue(left("core switch") < left("192.0.2.71"))
        mode = CommentMode.Hidden
        waitForIdle()
        assertTrue(onAllNodes(hasText("core switch")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun theRoutersOfAFolderGoByTheAddressTheCommentOrTheUserAndThoseWithoutItComeLast() {
        val routers = listOf(
            SavedRouter("192.0.2.10", "zed", comment = "beta"),
            SavedRouter("192.0.2.9", "alpha"),
            SavedRouter("192.0.2.2", "mid", comment = "alpha"),
            SavedRouter("192.0.2.5", "", comment = "   "),
            SavedRouter("192.0.2.1", "mid", group = "Lab", comment = "gamma"),
        )
        fun order(by: SavedOrder) = SavedFolders(routers, by) { it.address }.rows(setOf("Lab"), "").mapNotNull { it.router?.address }
        assertEquals(listOf("192.0.2.1", "192.0.2.2", "192.0.2.5", "192.0.2.9", "192.0.2.10"), order(SavedOrder.Address))
        assertEquals(listOf("192.0.2.1", "192.0.2.2", "192.0.2.10", "192.0.2.5", "192.0.2.9"), order(SavedOrder.Comment))
        assertEquals(listOf("192.0.2.1", "192.0.2.9", "192.0.2.2", "192.0.2.10", "192.0.2.5"), order(SavedOrder.User))
    }

    @Test
    fun theOrderChosenInThePanelIsKeptInTheSettings() = runDesktopComposeUiTest(1400, 800) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        saved(
            storage,
            SavedRouter("192.0.2.121", "rd-test", comment = "zeta"),
            SavedRouter("192.0.2.122", "rd-test"),
            SavedRouter("192.0.2.123", "rd-test", comment = "alpha"),
        )
        lateinit var shell: Shell
        setContent {
            val scope = rememberCoroutineScope()
            shell = remember { Shell(services(storage), scope) }
            App(shell)
        }
        runOnIdle { shell.add(FakeRouter(), "192.0.2.122") }
        waitUntil(timeoutMillis = 5_000) { shown("connections-panel") && shown("tree-router-192.0.2.123") }
        assertTrue(onNodeWithTag("tree-filter").fetchSemanticsNode().size.width > 50, "the filter keeps room beside the order selector")
        val byAddress = listOf("192.0.2.121", "192.0.2.122", "192.0.2.123").map { place("tree-router-$it").y }
        assertEquals(byAddress.sorted(), byAddress)

        onNodeWithTag("tree-order").performClick()
        val choices = onAllNodes(hasText("Comment"))
        choices[choices.fetchSemanticsNodes().lastIndex].performClick()
        waitUntil(timeoutMillis = 5_000) { shell.settings.current.savedOrder == SavedOrder.Comment }
        val byComment = listOf("192.0.2.123", "192.0.2.121", "192.0.2.122").map { place("tree-router-$it").y }
        assertEquals(byComment.sorted(), byComment)
        assertEquals(SavedOrder.Comment, runBlocking { AppSettings(storage).also { it.load() }.current.savedOrder })
    }

    // the console of a router that shows its prompt at once and keeps what is typed into it
    private class PromptConsole : ShellChannel {
        val written = CopyOnWriteArrayList<String>()

        @Volatile
        private var shown = false

        override suspend fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (shown) awaitCancellation()
            shown = true
            val bytes = "[admin@MikroTik] > ".encodeToByteArray()
            bytes.copyInto(buffer, offset)
            return bytes.size
        }
        override suspend fun write(bytes: ByteArray) {
            written += bytes.decodeToString()
        }
        override fun resize(columns: Int, rows: Int) = Unit
        override fun close() = Unit
    }

    private class PromptSsh(private val console: PromptConsole) : SshSession {
        override suspend fun exec(command: String): ExecResult = error("no exec")
        override suspend fun process(command: String): ByteStream = error("no process")
        override suspend fun shell(term: String, columns: Int, rows: Int): ShellChannel = console
        override suspend fun sftp(): SftpClient = error("no sftp")
        override suspend fun forward(host: String, port: Int): ByteStream = error("no forward")
        override fun close() = Unit
    }

    @Test
    fun aSnippetOfThePanelRunsInANewTerminalOfTheTabOrGoesIntoEveryOpenOne() = runDesktopComposeUiTest(1400, 800) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        saved(storage, SavedRouter("192.0.2.121", "rd-test", group = "Lab"))
        runBlocking { Snippets(storage).save(emptyList(), listOf(Snippet("Routes", "/ip route print\\r", keys = true))) }
        val console = PromptConsole()
        lateinit var shell: Shell
        setContent {
            val scope = rememberCoroutineScope()
            shell = remember { Shell(services(storage), scope) }
            val reading: @Composable (ShellChannel, Modifier) -> Unit = { channel, modifier ->
                LaunchedEffect(channel) {
                    val buffer = ByteArray(256)
                    while (channel.read(buffer, 0, buffer.size) > 0) continue
                }
                Text("console", modifier)
            }
            CompositionLocalProvider(LocalTerminal provides reading) { App(shell) }
        }
        runOnIdle { shell.add(FakeRouter(ssh = PromptSsh(console)), "192.0.2.121") }
        waitUntil(timeoutMillis = 5_000) { shown("connections-panel") }
        onNode(hasText("Snippets") and hasAnyAncestor(hasTestTag("connections-tabs"))).performClick()
        waitUntil(timeoutMillis = 5_000) { shown("panel-snippet-Routes") }
        onNodeWithTag("panel-snippet-Routes").performMouseInput { doubleClick() }
        waitUntil(timeoutMillis = 5_000) { console.written.isNotEmpty() }
        assertEquals("Terminal: Routes", shell.routers.single().workspace.windows.single().title)
        assertEquals(listOf("/ip route print\r"), console.written.toList())

        onNodeWithTag("snippets-everywhere").performClick()
        onNodeWithTag("panel-snippet-Routes").performMouseInput { doubleClick() }
        waitUntil(timeoutMillis = 5_000) { console.written.size == 2 }
        assertEquals(1, shell.routers.single().workspace.windows.size, "every open terminal takes it, no new one opens")
    }
}
