package com.vasmarfas.networkhelm.ui.terminal

import com.vasmarfas.networkhelm.app.Snippet
import com.vasmarfas.networkhelm.ssh.ShellChannel
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

class SnippetPartsTest {

    @Test
    fun theSequencesBecomeTheirKeysAndAPauseCutsTheText() {
        assertEquals(listOf("start shell user root\r", "\npasswd_temp\r"), snippetParts("start shell user root\\r\\p\\npasswd_temp\\r"))
        assertEquals(listOf("/interface print\r/ip route print\r"), snippetParts("/interface print\n/ip route print\r\n"))
        assertEquals(listOf("a\tb\u001bc\bd\\e"), snippetParts("a\\tb\\ec\\bd\\\\e"))
        assertEquals(listOf("a", "", "b"), snippetParts("a\\p\\pb"))
        // an escaped backslash before p is no pause, and an unknown letter or a backslash at the end stays as typed
        assertEquals(listOf("\\p \\x \\"), snippetParts("\\\\p \\x \\"))
    }

    @Test
    fun aPauseWaitsASecondAndNothingIsTypedDuringIt() = runTest {
        val start = testScheduler.timeSource.markNow()
        val written = mutableListOf<Pair<Duration, String>>()
        val channel = object : ShellChannel {
            override suspend fun read(buffer: ByteArray, offset: Int, length: Int) = -1
            override suspend fun write(bytes: ByteArray) {
                written += start.elapsedNow() to bytes.decodeToString()
            }
            override fun resize(columns: Int, rows: Int) = Unit
            override fun close() = Unit
        }
        typeSnippet(channel, "start shell user root\\r\\p\\npasswd_temp\\r\\p\\p", keys = true)
        assertEquals(listOf(Duration.ZERO to "start shell user root\r", 1.seconds to "\npasswd_temp\r"), written)
        assertEquals(3.seconds, start.elapsedNow())
        // without keys the text goes as it is, a line break as Enter: the script of a snippet of 1.4 keeps its \r\n
        written.clear()
        typeSnippet(channel, ":log info \"a\\r\\n\"\n/system backup save", keys = false)
        assertEquals(listOf(3.seconds to ":log info \"a\\r\\n\"\r/system backup save"), written)
    }

    @Test
    fun theTreeListsTheFoldersOfALevelByNameBeforeItsSnippetsAndAFilterOpensWhatItFinds() {
        val snippets = listOf(
            Snippet("Routes", "/ip route print"),
            Snippet("Login", "start shell user root\\r", "AAA/cao"),
            Snippet("Save", "save\\r", "AAA"),
            Snippet("Version", "display version\\r", "Huawei"),
        )
        fun shown(open: Set<String>, filter: String = "") = snippetRows(snippets, open, filter).map { "  ".repeat(it.depth) + (it.snippet?.title ?: "${it.folder}/") }
        assertEquals(listOf("AAA/", "Huawei/", "Routes"), shown(emptySet()))
        assertEquals(listOf("AAA/", "  AAA/cao/", "    Login", "  Save", "Huawei/", "Routes"), shown(setOf("AAA", "AAA/cao")))
        assertEquals(listOf("AAA/", "  AAA/cao/", "    Login"), shown(emptySet(), "ROOT"))
        assertEquals(setOf("AAA", "AAA/cao", "Huawei"), folderPaths(snippets.map { it.folder }))
    }
}
