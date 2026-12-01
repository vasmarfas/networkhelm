package com.vasmarfas.networkhelm.ui.terminal

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.app.AppSettings
import com.vasmarfas.networkhelm.app.LocalAppSettings
import com.vasmarfas.networkhelm.app.LocalSettings
import com.vasmarfas.networkhelm.app.LocalSnippets
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.app.Snippet
import com.vasmarfas.networkhelm.app.Snippets
import com.vasmarfas.networkhelm.ssh.ExecResult
import com.vasmarfas.networkhelm.ssh.SftpClient
import com.vasmarfas.networkhelm.ssh.ShellChannel
import com.vasmarfas.networkhelm.ssh.SshSession
import com.vasmarfas.networkhelm.transport.ByteStream
import com.vasmarfas.networkhelm.ui.kit.LocalCompact
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class SnippetsTest {

    // screen: what the host writes first, then it writes nothing more
    private class Console(private val screen: String = "") : ShellChannel {
        val written = mutableListOf<String>()

        @Volatile
        var shown = screen.isEmpty()

        override suspend fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (shown) awaitCancellation()
            val bytes = screen.encodeToByteArray()
            bytes.copyInto(buffer, offset)
            shown = true
            return bytes.size
        }
        override suspend fun write(bytes: ByteArray) {
            written += bytes.decodeToString()
        }
        override fun resize(columns: Int, rows: Int) = Unit
        override fun close() = Unit
    }

    private class Ssh(private val console: Console) : SshSession {
        override suspend fun exec(command: String): ExecResult = error("no exec")
        override suspend fun process(command: String): ByteStream = error("no process")
        override suspend fun shell(term: String, columns: Int, rows: Int): ShellChannel = console
        override suspend fun sftp(): SftpClient = error("no sftp")
        override suspend fun forward(host: String, port: Int): ByteStream = error("no forward")
        override fun close() = Unit
    }

    private fun SkikoComposeUiTest.picture(name: String) {
        val directory = File("build/screenshots").also { it.mkdirs() }
        ImageIO.write(captureToImage().toAwtImage(), "png", File(directory, "$name.png"))
    }

    private fun SkikoComposeUiTest.showTerminal(
        console: Console,
        compact: Boolean = false,
        snippets: Snippets = Snippets(MemoryStorage()),
        settings: AppSettings = AppSettings(MemoryStorage()),
        terminal: @Composable (ShellChannel, Modifier) -> Unit = { _, modifier -> Text("console", modifier.testTag("console")) },
    ) {
        setContent {
            NetworkHelmTheme(dark = true) {
                CompositionLocalProvider(LocalSnippets provides snippets, LocalCompact provides compact, LocalSettings provides settings.current, LocalAppSettings provides settings) {
                    TerminalView(Ssh(console), remember { Consoles() }, 1L, terminal = terminal)
                }
            }
        }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("snippets")).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun SkikoComposeUiTest.x(tag: String) = onNodeWithTag(tag).fetchSemanticsNode().positionInRoot.x

    @Test
    fun theEditorKeepsWhatAnotherCopyOfTheAppAddedAndRemovedMeanwhile() = runBlocking {
        val storage = MemoryStorage()
        val mine = Snippets(storage)
        val other = Snippets(storage)
        mine.save(emptyList(), listOf(Snippet("a", "1"), Snippet("b", "2")))
        other.load()
        val opened = mine.all.value
        other.save(other.all.value, listOf(Snippet("a", "1"), Snippet("c", "3")))
        mine.save(opened, listOf(Snippet("a", "1 changed"), Snippet("b", "2"), Snippet("d", "4")))
        assertEquals(listOf(Snippet("a", "1 changed"), Snippet("d", "4"), Snippet("c", "3")), mine.all.value)
    }

    @Test
    fun aSnippetIsTypedIntoTheConsoleAndTheEditorKeepsThem() = runDesktopComposeUiTest(1000, 700) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val snippets = Snippets(storage)
        runBlocking { snippets.save(emptyList(), listOf(Snippet("Interfaces", "/interface print\n"))) }
        val console = Console()
        setContent {
            NetworkHelmTheme(dark = true) {
                CompositionLocalProvider(LocalSnippets provides snippets) {
                    TerminalView(Ssh(console), remember { Consoles() }, 1L) { _, modifier -> Text("console", modifier) }
                }
            }
        }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("snippets")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("snippets").performClick()
        onNodeWithText("Interfaces").performClick()
        waitUntil(timeoutMillis = 5_000) { console.written.isNotEmpty() }
        assertEquals(listOf("/interface print\r"), console.written)

        onNodeWithTag("snippets").performClick()
        onNodeWithText("Edit snippets", substring = true).performClick()
        onNodeWithTag("snippet-add").performClick()
        onNodeWithTag("snippet-name").performTextInput("Routes")
        onNodeWithTag("snippet-text").performTextInput("/ip route print")
        picture("snippets")
        onNodeWithTag("snippet-editor-ok").performClick()
        onNodeWithTag("library-snippet-Routes").assertExists()
        onNodeWithTag("snippet-library-ok").performClick()
        waitUntil(timeoutMillis = 5_000) { snippets.all.value.size == 2 }
        assertEquals(Snippet("Routes", "/ip route print", keys = true), snippets.all.value[1])
        assertTrue("Routes" in runBlocking { storage.read(Snippets.FILE) }.orEmpty())
    }

    @Test
    fun theKeysBarOfAPhoneTypesTabEscapeArrowsAndInterruptIntoTheConsole() = runDesktopComposeUiTest(400, 700) {
        Locale.setDefault(Locale.ENGLISH)
        val console = Console()
        showTerminal(console, compact = true)
        picture("terminal-keys")
        val keys = listOf(
            Triple("key-tab", "Tab, complete the command", "\t"),
            Triple("key-esc", "Escape", "\u001b"),
            Triple("key-up", "Arrow up", "\u001b[A"),
            Triple("key-down", "Arrow down", "\u001b[B"),
            Triple("key-left", "Arrow left", "\u001b[D"),
            Triple("key-right", "Arrow right", "\u001b[C"),
            Triple("key-ctrl-c", "Ctrl+C, break the running command", "\u0003"),
        )
        for ((tag, description, _) in keys) onNodeWithTag(tag).assert(hasContentDescription(description))
        for ((tag, _, _) in keys) onNodeWithTag(tag).performClick()
        waitUntil(timeoutMillis = 5_000) { console.written.size == keys.size }
        assertEquals(keys.map { it.third }, console.written)
    }

    @Test
    fun theArrowsOfTheKeysBarFollowTheCursorKeysTheProgramSet() = runDesktopComposeUiTest(400, 700) {
        Locale.setDefault(Locale.ENGLISH)
        // the modes mc 4.8.29 sets as it starts: the mouse, the alternate screen, the cursor keys, and ESC > of the keypad after them
        val console = Console("\u001b[?1049h\u001b[?1049l\u001b[?1002h\u001b[?1006h\u001b[?2004h\u001b[?1049h\u001b[?1h\u001b=\u001b[?1h\u001b=\u001b>\u001b>\u001b>\u001b>")
        showTerminal(console, compact = true) { shell, modifier ->
            LaunchedEffect(shell) {
                val buffer = ByteArray(256)
                while (true) {
                    if (shell.read(buffer, 0, buffer.size) < 0) break
                }
            }
            Text("console", modifier)
        }
        waitUntil(timeoutMillis = 5_000) { console.shown }
        for (tag in listOf("key-up", "key-down", "key-left", "key-right")) onNodeWithTag(tag).performClick()
        waitUntil(timeoutMillis = 5_000) { console.written.size == 4 }
        assertEquals(listOf("\u001bOA", "\u001bOB", "\u001bOD", "\u001bOC"), console.written)
    }

    @Test
    fun aWideWindowHasNoKeysBar() = runDesktopComposeUiTest(1000, 700) {
        Locale.setDefault(Locale.ENGLISH)
        showTerminal(Console(), compact = false)
        assertTrue(onAllNodes(hasTestTag("key-tab")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun thePanelShowsTheFoldersAndTypesASnippetWithItsSequencesOnADoubleClickOrEnter() = runDesktopComposeUiTest(1000, 700) {
        Locale.setDefault(Locale.ENGLISH)
        val snippets = Snippets(MemoryStorage())
        val settings = AppSettings(MemoryStorage())
        runBlocking {
            snippets.save(emptyList(), listOf(Snippet("Login", "start shell\\r\\tx\\e", "AAA/cao", keys = true), Snippet("Routes", "/ip route print\n"), Snippet("Script", ":put \"a\\tb\"")))
            settings.arrange { it.copy(snippetPanel = true) }
        }
        val console = Console()
        showTerminal(console, snippets = snippets, settings = settings)
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("snippets-tree")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasTestTag("panel-snippet-Login")).fetchSemanticsNodes().isEmpty(), "a folder starts closed")
        onNodeWithTag("panel-folder-AAA").performClick()
        onNodeWithTag("panel-folder-AAA/cao").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("panel-snippet-Login")).fetchSemanticsNodes().isNotEmpty() }
        picture("snippet-panel")

        onNodeWithTag("panel-snippet-Login").performMouseInput { doubleClick() }
        waitUntil(timeoutMillis = 5_000) { console.written.isNotEmpty() }
        assertEquals(listOf("start shell\r\tx\u001b"), console.written)

        onNodeWithTag("panel-snippet-Routes").performClick()
        onNodeWithTag("snippets-tree").performKeyInput { pressKey(Key.Enter) }
        waitUntil(timeoutMillis = 5_000) { console.written.size == 2 }
        assertEquals("/ip route print\r", console.written[1])

        // a snippet without Keys, as one of an older version, types its backslashes as text
        onNodeWithTag("panel-snippet-Script").performMouseInput { doubleClick() }
        waitUntil(timeoutMillis = 5_000) { console.written.size == 3 }
        assertEquals(":put \"a\\tb\"", console.written[2])

        // the menu of the bar lists the folders as the panel does, each under the one it lies in, and the snippets indented under them
        onNodeWithTag("snippets").performClick()
        val folder = onNode(hasText("cao") and !hasAnyAncestor(hasTestTag("snippets-tree")), useUnmergedTree = true).fetchSemanticsNode().positionInRoot
        val parent = onNode(hasText("AAA") and !hasAnyAncestor(hasTestTag("snippets-tree")), useUnmergedTree = true).fetchSemanticsNode().positionInRoot
        val login = onNode(hasText("Login") and !hasAnyAncestor(hasTestTag("snippets-tree")), useUnmergedTree = true).fetchSemanticsNode().positionInRoot
        assertTrue(parent.y < folder.y && folder.y < login.y && parent.x < folder.x && folder.x < login.x, "AAA $parent, cao $folder, Login $login")
    }

    @Test
    fun theButtonShowsThePanelItsMenuMovesItToTheLeftAndTheSettingsKeepTheSideAndTheWidth() = runDesktopComposeUiTest(1000, 700) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val settings = AppSettings(storage)
        showTerminal(Console(), settings = settings)
        assertTrue(onAllNodes(hasTestTag("snippets-tree")).fetchSemanticsNodes().isEmpty())
        onNodeWithTag("snippets-panel").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("snippets-tree")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(x("snippets-tree") > x("console"), "the panel stands on the right at first")

        onNodeWithTag("snippets-panel-menu").performClick()
        onNodeWithText("Move the panel to the left").performClick()
        waitUntil(timeoutMillis = 5_000) { settings.current.snippetPanelLeft }
        waitForIdle()
        assertTrue(x("snippets-tree") < x("console"))

        onNodeWithTag("snippets-edge").performMouseInput {
            moveTo(center)
            press()
            repeat(10) { moveBy(Offset(10f, 0f)) }
            release()
        }
        waitUntil(timeoutMillis = 5_000) { (settings.current.snippetPanelWidth ?: 0f) > PANEL_WIDTH.value }
        val kept = AppSettings(storage).also { runBlocking { it.load() } }.current
        assertTrue(kept.snippetPanel)
        assertTrue(kept.snippetPanelLeft)
        assertEquals(settings.current.snippetPanelWidth, kept.snippetPanelWidth)
    }

    @Test
    fun theLibraryPutsSnippetsIntoFoldersMakesAFolderAndRenamesOneWithTheFoldersInIt() = runDesktopComposeUiTest(1000, 800) {
        Locale.setDefault(Locale.ENGLISH)
        val snippets = Snippets(MemoryStorage())
        runBlocking {
            snippets.save(emptyList(), listOf(Snippet("Login", "start shell\\r", "AAA/cao"), Snippet("Save", "save\\r", "AAA"), Snippet("Routes", "/ip route print")))
        }
        showTerminal(Console(), snippets = snippets)
        onNodeWithTag("snippets").performClick()
        onNodeWithText("Edit snippets", substring = true).performClick()
        onNodeWithTag("library-snippet-Routes").performClick()
        onNodeWithTag("snippet-open").performClick()
        onNodeWithTag("snippet-folder").performTextInput(" Huawei / core/")
        onNodeWithTag("snippet-editor-ok").performClick()

        onNodeWithTag("snippet-new-folder").performClick()
        onNodeWithTag("snippet-folder-path").performTextInput("Juniper")
        onNodeWithTag("snippet-folder-path").performKeyInput { pressKey(Key.Enter) }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("library-folder-Juniper").fetchSemanticsNodes().isNotEmpty() }
        // a new snippet goes into the chosen folder, the new one
        onNodeWithTag("snippet-add").performClick()
        onNodeWithTag("snippet-name").performTextInput("Version")
        onNodeWithTag("snippet-text").performTextInput("show version")
        onNodeWithTag("snippet-editor-ok").performClick()

        onNodeWithTag("library-folder-AAA").performClick()
        onNodeWithTag("snippet-rename-folder").performClick()
        onNodeWithTag("snippet-folder-path").performTextReplacement("Cisco")
        onNodeWithTag("snippet-folder-path").performKeyInput { pressKey(Key.Enter) }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("snippet-folder-path")).fetchSemanticsNodes().isEmpty() }
        picture("snippet-library")
        onNodeWithTag("snippet-library-ok").performClick()
        waitUntil(timeoutMillis = 5_000) { snippets.all.value.size == 4 }
        assertEquals(
            listOf(
                Snippet("Login", "start shell\\r", "Cisco/cao"),
                Snippet("Save", "save\\r", "Cisco"),
                Snippet("Routes", "/ip route print", "Huawei/core"),
                Snippet("Version", "show version", "Juniper", keys = true),
            ),
            snippets.all.value,
            "a new snippet types its sequences as keys, the ones before keep their text",
        )
    }

    @Test
    fun theLibraryMovesASnippetDraggedOntoAFolderAndTheArrowsMoveItAmongItsNeighbours() = runDesktopComposeUiTest(1000, 800) {
        Locale.setDefault(Locale.ENGLISH)
        val snippets = Snippets(MemoryStorage())
        runBlocking { snippets.save(emptyList(), listOf(Snippet("Save", "save", "AAA"), Snippet("Routes", "/ip route print"), Snippet("Version", "show version"))) }
        showTerminal(Console(), snippets = snippets)
        onNodeWithTag("snippets").performClick()
        onNodeWithText("Edit snippets", substring = true).performClick()
        val tree = onNodeWithTag("library-tree").fetchSemanticsNode().boundsInRoot
        val routes = onNodeWithTag("library-snippet-Routes").fetchSemanticsNode().boundsInRoot.center - tree.topLeft
        val folder = onNodeWithTag("library-folder-AAA").fetchSemanticsNode().boundsInRoot.center - tree.topLeft
        onNodeWithTag("library-tree").performMouseInput {
            moveTo(routes)
            press()
            moveTo(routes.copy(y = routes.y - 12f))
            moveTo(folder)
            release()
        }
        waitForIdle()
        onNodeWithTag("library-snippet-Routes").performClick()
        onNodeWithTag("snippet-up").performClick()
        onNodeWithTag("snippet-library-ok").performClick()
        waitUntil(timeoutMillis = 5_000) { snippets.all.value.first().name == "Routes" }
        assertEquals(listOf(Snippet("Routes", "/ip route print", "AAA"), Snippet("Version", "show version"), Snippet("Save", "save", "AAA")), snippets.all.value)
    }

    @Test
    fun aSnippetStartedFromThePanelWaitsForThePromptOfRouterOsAndIsTypedOnce() = runDesktopComposeUiTest(1000, 700) {
        Locale.setDefault(Locale.ENGLISH)
        val console = Console("MikroTik RouterOS 7.25\r\n\r\n[admin@MikroTik] > ")
        var typed = 0
        setContent {
            NetworkHelmTheme(dark = true) {
                CompositionLocalProvider(LocalSnippets provides Snippets(MemoryStorage())) {
                    TerminalView(Ssh(console), remember { Consoles() }, 1L, atPrompt = true, snippet = Snippet("Routes", "/ip route print\\r", keys = true), onSnippet = { typed++ }) { channel, modifier ->
                        LaunchedEffect(channel) {
                            val buffer = ByteArray(256)
                            while (channel.read(buffer, 0, buffer.size) > 0) continue
                        }
                        Text("console", modifier)
                    }
                }
            }
        }
        waitUntil(timeoutMillis = 5_000) { console.written.isNotEmpty() }
        waitForIdle()
        assertEquals(listOf("/ip route print\r"), console.written)
        assertEquals(1, typed)
    }

    @Test
    fun aSnippetForAConsoleOfRouterOsWaitsWhileThePromptHasNotCome() = runDesktopComposeUiTest(1000, 700) {
        Locale.setDefault(Locale.ENGLISH)
        val console = Console("MikroTik RouterOS 7.25\r\n")
        setContent {
            NetworkHelmTheme(dark = true) {
                CompositionLocalProvider(LocalSnippets provides Snippets(MemoryStorage())) {
                    TerminalView(Ssh(console), remember { Consoles() }, 1L, atPrompt = true, snippet = Snippet("Routes", "/ip route print\\r", keys = true)) { channel, modifier ->
                        LaunchedEffect(channel) {
                            val buffer = ByteArray(256)
                            while (channel.read(buffer, 0, buffer.size) > 0) continue
                        }
                        Text("console", modifier)
                    }
                }
            }
        }
        waitUntil(timeoutMillis = 5_000) { console.shown }
        mainClock.advanceTimeBy(2_000)
        waitForIdle()
        assertTrue(console.written.isEmpty(), "the console of RouterOS drops what comes before its prompt")
    }
}
