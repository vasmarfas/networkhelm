package com.vasmarfas.networkhelm.ui.terminal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TerminalScreenTest {
    private val screen = TerminalScreen(6, 3, 2)

    @Test
    fun sequencesSplitAcrossReadsKeepTheRendition() {
        screen.write("\u001b[1;91;4")
        screen.write("4mA\u001b[38;5;202;48;5;238mB\u001b[38;2;1;2;3;48:2::240:241:242mC\u001b[0mD")
        assertEquals(Rendition(0xff0000, 0x0000ee, bold = true), screen[0, 0].style)
        assertEquals(Rendition(0xff5f00, 0x444444, bold = true), screen[1, 0].style)
        assertEquals(Rendition(0x010203, 0xf0f1f2, bold = true), screen[2, 0].style)
        assertEquals(Rendition(), screen[3, 0].style)
    }

    @Test
    fun cursorPositionIsOneBasedOnTheWire() {
        val replies = mutableListOf<String>()
        val display = TerminalScreen(10, 3, 0) { replies.add(it) }
        display.write("\u001b[2;6H\u001b7\u001b[1A\u001b[4D*\u001b8\u001b[6n\u001b[?25l")
        assertEquals("*", display[1, 0].text)
        assertEquals(listOf("\u001b[2;6R"), replies)
        assertFalse(display.cursorVisible)
        display.write("\u001b[?25h")
        assertTrue(display.cursorVisible)
    }

    @Test
    fun erasingAndInsertingCharactersChangesOnlyTheCurrentLine() {
        screen.write("abcdef\r\nkeep\u001b[1;2H\u001b[2P\u001b[@X\u001b[K")
        assertEquals("aX\nkeep", screen.selection(0, 11))
        screen.write("\u001b[2J")
        assertEquals("", screen.selection(6, 11))
    }

    @Test
    fun wrapWaitsForAnotherPrintableCharacter() {
        screen.write("123456\rA")
        assertEquals("A23456", screen.selection(0, 5))
        screen.write("\u001b[6Gxy")
        assertEquals("A2345x\ny", screen.selection(11, 0))
    }

    @Test
    fun historyIsBoundedAndTheAlternateScreenLeavesItAlone() {
        screen.write("0\r\n1\r\n2\r\n3\r\n4\r\n5")
        screen.scroll(100)
        assertEquals("1\n2\n3", screen.selection(0, 17))
        screen.write("\u001b[?1049hA\r\nB\r\nC\r\nD")
        assertEquals("B\nC\nD", screen.selection(0, 17))
        screen.write("\u001b[?1049l!")
        assertEquals("3\n4\n5!", screen.selection(0, 17))
        screen.scroll(2)
        assertEquals("1", screen[0, 0].text)
        screen.limit = 1
        assertEquals("2", screen[0, 0].text)
    }

    @Test
    fun resizingRetainsTheCursorLineAndRestoresHistoryOnGrowth() {
        screen.write("one\r\ntwo\r\nthree")
        screen.resize(4, 2)
        assertEquals("two\nthre", screen.selection(0, 7))
        assertEquals(3, screen.column)
        screen.resize(7, 4)
        assertEquals("one\ntwo\nthre", screen.selection(0, 20))
        assertEquals(2, screen.row)
    }

    @Test
    fun scrollingWithinMarginsLeavesTheHeaderOutOfHistory() {
        screen.write("head\r\na\r\nb\u001b[2;3r\u001b[3;1H\nc")
        screen.scroll(1)
        assertEquals("head\nb\nc", screen.selection(0, 17))
    }

    @Test
    fun hostControlStringsStayOffTheScreen() {
        screen.write("A\u001b]52;c;ignored\u001b")
        screen.write("\\B\u001bPignored\u001b\\C\u001b[" + "0".repeat(512) + "mD")
        assertEquals("ABCD", screen.selection(0, 5))
    }

    @Test
    fun boxDrawingAndWideCharactersRespectCellBoundaries() {
        screen.write("\u001b(0lqk\u001b(B\r\n界x")
        assertEquals("\u250c\u2500\u2510\n界x", screen.selection(0, 11))
        assertEquals(3, screen.column)
    }

    @Test
    fun pasteCannotCloseTheBracketEarly() {
        screen.write("\u001b[?2004h")
        assertEquals("\u001b[200~a\r[201~b\u001b[201~", screen.paste("a\r\n\u001b[201~b"))
        screen.write("\u001b[?2004l")
        assertEquals("a\rb", screen.paste("a\nb"))
    }
}
