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
        assertEquals("A2345xy", screen.selection(11, 0))
    }

    @Test
    fun copyAndPasteKeepACommandOnOneLineAcrossReads() {
        val display = TerminalScreen(8, 3, 10)
        display.write("echo 123")
        display.write("4567")
        assertEquals("echo 1234567", display.paste(display.selection(0, 11)))
    }

    @Test
    fun spacesAcrossAWrapAndExplicitNewlinesStayDistinct() {
        screen.write("hello world!\r\nnext")
        assertEquals("hello world!\nnext", screen.selection(17, 0))
        assertEquals("o wor", screen.selection(4, 8))
    }

    @Test
    fun historyRemembersWhetherALineWrapped() {
        screen.write("0123456789\r\nabc\r\ndef")
        screen.scroll(1)
        assertEquals("0123456789\nabc", screen.selection(0, 17))
        screen.resize(10, 3)
        screen.scroll(-1)
        assertEquals("0123456789\nabc\ndef", screen.selection(0, 29))
    }

    @Test
    fun erasedLinesLoseTheirWrap() {
        screen.write("1234567\u001b[2J\u001b[HA\u001b[2;1HB")
        assertEquals("A\nB", screen.selection(0, 11))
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
        assertEquals("three", screen.selection(0, 7))
        assertEquals(1, screen.column)
        screen.resize(7, 4)
        assertEquals("one\ntwo\nthree", screen.selection(0, 20))
        assertEquals(2, screen.row)
        assertEquals(5, screen.column)
        screen.write("!")
        assertEquals("three!", screen.selection(14, 20))
    }

    @Test
    fun resizingAtTheMarginKeepsTheNextWriteAfterTheText() {
        screen.write("abcdef")
        screen.resize(3, 3)
        screen.write("g")
        screen.resize(9, 3)
        screen.write("h")
        assertEquals("abcdefgh", screen.selection(0, 8))
    }

    @Test
    fun wideCharactersAndStylesSurviveReflowWithoutPadding() {
        screen.write("abcde\u001b[1m界x")
        assertEquals("abcde界x", screen.selection(0, 11))
        screen.resize(4, 3)
        assertEquals("abcde界x", screen.selection(0, 7))
        screen.resize(9, 3)
        assertEquals("界", screen[5, 0].text)
        assertTrue(screen[5, 0].style.bold)
        assertEquals(8, screen.column)
    }

    @Test
    fun alternateScreenRetainsCoordinatesAndTheSavedShellCursor() {
        screen.write("shell\u001b[?1049habcdef\u001b[2;1Hnext")
        screen.resize(4, 3)
        assertEquals("abcd\nnext", screen.selection(0, 7))
        screen.resize(8, 3)
        assertEquals("abcdef\nnext", screen.selection(0, 15))
        screen.write("\u001b[?1049l!")
        assertEquals("shell!", screen.selection(0, 7))
    }

    @Test
    fun resizingWithTheCursorAtHomeRetainsTheEndOfTheCommand() {
        val display = TerminalScreen(8, 2, 20)
        display.write("abcdefg\r")
        display.resize(3, 2)
        display.resize(2, 2)
        display.resize(8, 2)
        assertEquals("abcdefg", display.selection(0, 7))
        assertEquals(0, display.column)
    }

    @Test
    fun aShellPromptAtTheNewRightEdgeStillWrapsAfterLeavingMc() {
        screen.write("abcd\u001b[?1049h")
        screen.resize(4, 3)
        screen.write("\u001b[?1049l!")
        assertEquals("abcd!", screen.selection(0, 4))
    }

    @Test
    fun overwritingTheGapBeforeAWideCharacterExtendsTheWrappedLine() {
        val display = TerminalScreen(4, 3, 10)
        display.write("abc界\u001b[1;4HX")
        assertEquals("abcX", display.selection(0, 3))
        display.resize(6, 3)
        assertEquals("abcX界", display.selection(0, 5))
    }

    @Test
    fun longOutputCanBeRewrappedRepeatedly() {
        val display = TerminalScreen(40, 4, 100)
        val command = "echo " + "abc def ".repeat(9) + "xyz"
        display.write(command)
        for (width in listOf(10, 5, 3, 1, 7, 20, 40)) display.resize(width, 4)
        display.write("!")
        assertEquals(command + "!", display.selection(0, 119))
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
