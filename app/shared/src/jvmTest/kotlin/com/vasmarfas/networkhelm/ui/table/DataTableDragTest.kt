package com.vasmarfas.networkhelm.ui.table

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.vasmarfas.networkhelm.ui.theme.DarkPalette
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class DataTableDragTest {

    @Test
    fun aPressUnderTheDragSourceStillSelectsTheRow() = runDesktopComposeUiTest(600, 400) {
        val state = TableState<String>()
        setContent {
            NetworkHelmTheme {
                DataTable(listOf("backup.rsc", "notes.txt"), listOf(TableColumn<String>("name", "Name", 200.dp) { it }), key = { it }, state = state, dragOut = { null })
            }
        }
        onNodeWithText("notes.txt").performMouseInput {
            moveTo(center)
            press()
            moveBy(Offset(0f, 80f))
            release()
        }
        waitForIdle()
        assertEquals(setOf("notes.txt"), state.selected)
    }

    @Test
    fun aColumnWidensByTheWholeDrag() = runDesktopComposeUiTest(600, 400) {
        val state = TableState<String>()
        setContent {
            NetworkHelmTheme {
                DataTable(listOf("backup.rsc"), listOf(TableColumn<String>("name", "Name", 200.dp) { it }, TableColumn<String>("size", "Size", 80.dp) { "" }), key = { it }, state = state)
            }
        }
        onNodeWithTag("resize-name").performMouseInput {
            moveTo(center)
            press()
            repeat(3) {
                moveBy(Offset(20f, 0f))
                advanceEventTime(16)
            }
            release()
        }
        waitForIdle()
        assertEquals(260.dp, state.widths["name"])
    }

    @Test
    fun theInsertionMarkFollowsTheDrawnHeadersAndOnlyReleaseMovesTheColumn() = runDesktopComposeUiTest(640, 300) {
        val state = TableState<String>()
        val original = listOf(
            TableColumn<String>("a", "First", 160.dp) { it },
            TableColumn<String>("b", "Second", 60.dp) { "" },
            TableColumn<String>("c", "Third", 120.dp) { "" },
            TableColumn<String>("d", "Last", 80.dp) { "" },
        )
        var columns by mutableStateOf(original)
        setContent {
            NetworkHelmTheme(dark = true) {
                DataTable(
                    listOf("row"), columns, key = { it }, state = state, numbers = { "1" },
                    onMoveColumn = { key, at ->
                        val source = columns.single { it.key == key }
                        columns = (columns - source).toMutableList().apply { add(at, source) }
                    },
                )
            }
        }
        val table = onNodeWithTag("table")
        fun marked(x: Int): Boolean {
            waitForIdle()
            return captureToImage().toPixelMap()[x, 10] == DarkPalette.accent
        }
        table.performMouseInput {
            moveTo(Offset(120f, 10f))
            press()
            moveBy(Offset(55f, 0f))
        }
        assertTrue(marked(260))
        table.performMouseInput { moveBy(Offset(190f, 0f)) }
        assertTrue(marked(380))
        assertFalse(marked(260))
        table.performMouseInput { moveBy(Offset(120f, 0f)) }
        assertTrue(marked(612))
        assertEquals(original, columns)
        table.performMouseInput { release() }
        assertFalse(marked(612))
        assertEquals(listOf("b", "c", "d", "a"), columns.map { it.key })
        table.performMouseInput {
            moveTo(Offset(420f, 10f))
            press()
            moveBy(Offset(-275f, 0f))
        }
        assertTrue(marked(40))
        table.performMouseInput { release() }
        assertFalse(marked(40))
        assertEquals(original, columns)
        assertTrue(state.sort.isEmpty())
        assertTrue(state.widths.isEmpty())
    }

    @Test
    fun droppingFarBelowTheHeaderClearsTheMarkAndCancelsTheMove() = runDesktopComposeUiTest(600, 300) {
        val state = TableState<String>()
        val columns = listOf(TableColumn<String>("a", "First", 200.dp) { it }, TableColumn<String>("b", "Last", 120.dp) { "" })
        setContent {
            NetworkHelmTheme(dark = true) {
                DataTable(listOf("row"), columns, key = { it }, state = state, onMoveColumn = { _, _ -> error("cancelled") })
            }
        }
        val table = onNodeWithTag("table")
        table.performMouseInput {
            moveTo(Offset(100f, 10f))
            press()
            moveBy(Offset(240f, 18f))
        }
        waitForIdle()
        assertEquals(DarkPalette.accent, captureToImage().toPixelMap()[572, 10])
        table.performMouseInput { moveBy(Offset(0f, 130f)) }
        waitForIdle()
        assertFalse(captureToImage().toPixelMap()[572, 10] == DarkPalette.accent)
        table.performMouseInput { release() }
        waitForIdle()
        assertTrue(state.sort.isEmpty())
        assertTrue(state.widths.isEmpty())
    }

    @Test
    fun aColumnWithoutAWidthFitsItsLongestValue() = runDesktopComposeUiTest(800, 300) {
        val long = "fe80::5054:ff:fe12:3456/64"
        setContent {
            NetworkHelmTheme {
                DataTable(listOf("::1/128", long), listOf(TableColumn<String>("address", "Address", null) { it }), key = { it })
            }
        }
        waitForIdle()
        val layouts = mutableListOf<TextLayoutResult>()
        val _ = onNodeWithText(long).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        assertFalse(layouts.single().hasVisualOverflow)
    }

    @Test
    fun aColumnHasRoomForTheWidestValueItIsToGet() = runDesktopComposeUiTest(800, 300) {
        var rate by mutableStateOf("")
        setContent {
            NetworkHelmTheme {
                DataTable(listOf("ether1"), listOf(TableColumn<String>("tx", "Tx", null, { rate }, widest = "99.9 Mbps") { it }), key = { it })
            }
        }
        waitForIdle()
        rate = "99.9 Mbps"
        waitForIdle()
        val layouts = mutableListOf<TextLayoutResult>()
        val _ = onNodeWithText("99.9 Mbps").fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        assertFalse(layouts.single().hasVisualOverflow)
    }

    @Test
    fun aRowHeldAtTheEdgeScrollsTheList() = runDesktopComposeUiTest(600, 300) {
        val rows = (0 until 60).map { "rd-test-%02d".format(it) }
        var moved: Pair<List<String>, String?>? = null
        setContent {
            NetworkHelmTheme {
                DataTable(rows, listOf(TableColumn<String>("name", "Name", 200.dp) { it }), key = { it }, onMove = { ids, before -> moved = ids to before })
            }
        }
        onNodeWithText("rd-test-00").performMouseInput {
            moveTo(center)
            press()
        }
        onNodeWithTag("table").performMouseInput { moveTo(Offset(centerX, bottom - 2f)) }
        waitForIdle()
        onNodeWithText("rd-test-59").assertExists()
        onNodeWithTag("table").performMouseInput { release() }
        waitForIdle()
        assertEquals(listOf("rd-test-00") to null, moved)
    }
}
