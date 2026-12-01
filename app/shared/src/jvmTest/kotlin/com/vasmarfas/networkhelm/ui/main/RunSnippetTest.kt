package com.vasmarfas.networkhelm.ui.main

import com.vasmarfas.networkhelm.FakeRouter
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.app.Snippet
import com.vasmarfas.networkhelm.packs.bundledPacks
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RunSnippetTest {

    @Test
    fun aSnippetRunFromThePanelOpensATerminalThatKeepsItUntilItIsTyped() {
        val storage = MemoryStorage()
        val tab = RouterTab(FakeRouter(), "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        val snippet = Snippet("Routes", "/ip route print\\r", keys = true)
        tab.runSnippet(snippet)
        val window = tab.workspace.windows.single()
        assertEquals("Terminal: Routes", window.title)
        assertTrue(window.id in tab.terminals)
        assertEquals(snippet, tab.terminalSnippets[window.id])
        tab.workspace.close(window)
        assertTrue(tab.terminalSnippets.isEmpty(), "a closed terminal leaves no snippet behind")
    }
}
