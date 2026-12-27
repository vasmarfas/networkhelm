package com.vasmarfas.networkhelm.ui.table

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class DataTableOrderTest {

    private val columns = listOf(TableColumn<Int>("name", "Name", 200.dp) { "row $it" })

    // the rows in view from the top down, without those a lazy list keeps beside it
    private fun ComposeUiTest.inView() = onAllNodes(hasText("row ", substring = true)).fetchSemanticsNodes().filter { it.boundsInRoot.height > 0f }
        .sortedBy { it.boundsInRoot.top }.map { it.config[SemanticsProperties.Text].single().text.removePrefix("row ").toInt() }

    @Test
    fun aTableAtItsTopShowsTheNewFirstRowsAfterASort() {
        for (count in listOf(20, 120, 400)) {
            runDesktopComposeUiTest(360, 240) {
                val state = TableState<Int>()
                setContent { NetworkHelmTheme { DataTable((1..count).toList(), columns, key = { it }, modifier = Modifier.fillMaxSize(), state = state) } }
                onNodeWithText("Name").performClick()
                waitForIdle()
                assertEquals(listOf(1, 2, 3), inView().take(3), "$count rows")
                onNodeWithText("Name ▲").performClick()
                waitUntil(timeoutMillis = 5_000) { state.displayed.first() == count }
                waitForIdle()
                assertEquals(listOf(count, count - 1, count - 2), inView().take(3), "$count rows")
            }
        }
    }

    @Test
    fun aRowThatComesFirstIsSeenAtTheTopAndMovesNothingInAScrolledTable() = runDesktopComposeUiTest(360, 240) {
        var rows by mutableStateOf((10..70).toList())
        setContent { NetworkHelmTheme { DataTable(rows, columns, key = { it }, modifier = Modifier.fillMaxSize()) } }
        rows = listOf(9) + rows
        waitForIdle()
        assertEquals(listOf(9, 10, 11), inView().take(3))

        onNodeWithTag("table").performMouseInput {
            moveTo(center)
            scroll(5f)
        }
        waitForIdle()
        val before = inView()
        assertTrue(before.first() > 10, "the table is scrolled: $before")
        rows = listOf(8) + rows
        waitForIdle()
        assertEquals(before, inView())
    }

    @Test
    fun theFirstCategoryOpensInView() = runDesktopComposeUiTest(360, 240) {
        var folded by mutableStateOf(setOf("near"))
        setContent {
            NetworkHelmTheme {
                DataTable(
                    (1..60).toList(), columns, key = { it }, modifier = Modifier.fillMaxSize(),
                    category = { if (it <= 30) "near" else "remote" }, folded = folded, onFold = { folded = if (it in folded) folded - it else folded + it },
                )
            }
        }
        waitUntil(timeoutMillis = 5_000) { inView().firstOrNull() == 31 }
        onNodeWithText("near", substring = true).performClick()
        waitUntil(timeoutMillis = 5_000) { folded.isEmpty() }
        waitForIdle()
        assertEquals(listOf(1, 2, 3), inView().take(3))
    }
}
