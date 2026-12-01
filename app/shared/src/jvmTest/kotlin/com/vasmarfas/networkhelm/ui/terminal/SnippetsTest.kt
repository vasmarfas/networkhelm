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
        onNodeWithText("Edit snippets…").performClick()
        onNodeWithTag("snippet-add").performClick()
        onAllNodesWithTag("snippet-name")[1].performTextInput("Routes")
        onAllNodesWithTag("snippet-text")[1].performTextInput("/ip route print")
        picture("snippets")
        onNodeWithText("OK").performClick()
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

        // the menu of the bar lists the snippets under the path of their folder, which the panel shows as cao
        onNodeWithTag("snippets").performClick()
        onNodeWithText("AAA/cao").assertExists()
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
    fun theEditorPutsSnippetsIntoFoldersMakesAFolderAndRenamesOneWithTheFoldersInIt() = runDesktopComposeUiTest(1000, 800) {
        Locale.setDefault(Locale.ENGLISH)
        val snippets = Snippets(MemoryStorage())
        runBlocking {
            snippets.save(emptyList(), listOf(Snippet("Login", "start shell\\r", "AAA/cao"), Snippet("Save", "save\\r", "AAA"), Snippet("Routes", "/ip route print")))
        }
        showTerminal(Console(), snippets = snippets)
        onNodeWithTag("snippets").performClick()
        onNodeWithText("Edit snippets", substring = true).performClick()
        onAllNodesWithTag("snippet-folder")[2].performTextInput(" Huawei / core/")

        onNodeWithTag("snippet-new-folder").performClick()
        onNodeWithTag("snippet-folder-path").performTextInput("Juniper")
        onNodeWithTag("snippet-folder-path").performKeyInput { pressKey(Key.Enter) }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("snippet-name").fetchSemanticsNodes().size == 4 }
        onAllNodesWithTag("snippet-name")[3].performTextInput("Version")
        onAllNodesWithTag("snippet-text")[3].performTextInput("show version")

        onNodeWithTag("snippet-rename-folder").performClick()
        onNode(hasText("AAA") and !hasSetTextAction()).performClick()
        onNodeWithTag("snippet-folder-path").performTextReplacement("Cisco")
        onNodeWithTag("snippet-folder-path").performKeyInput { pressKey(Key.Enter) }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("snippet-folder-path")).fetchSemanticsNodes().isEmpty() }
        picture("snippet-editor")
        onNodeWithText("OK").performClick()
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
}
