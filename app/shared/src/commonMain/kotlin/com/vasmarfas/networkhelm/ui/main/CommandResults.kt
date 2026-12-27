package com.vasmarfas.networkhelm.ui.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.ui.kit.rememberCopier
import com.vasmarfas.networkhelm.ui.table.DataTable
import com.vasmarfas.networkhelm.ui.table.RowTone
import com.vasmarfas.networkhelm.ui.table.TableColumn
import com.vasmarfas.networkhelm.ui.table.TableState
import com.vasmarfas.networkhelm.ui.table.rowsAsCsv
import com.vasmarfas.networkhelm.ui.table.rowsAsJson
import com.vasmarfas.networkhelm.ui.table.rowsAsTabs
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.copy_cell
import networkhelm.app.shared.generated.resources.copy_csv
import networkhelm.app.shared.generated.resources.copy_json
import networkhelm.app.shared.generated.resources.list_copy

@Composable
internal fun CommandResults(
    state: TableState<Int>,
    rows: List<Item>,
    firstIndex: Int,
    columns: List<TableColumn<IndexedValue<Item>>>,
    modifier: Modifier,
    tone: (IndexedValue<Item>) -> RowTone = { RowTone.Normal },
) {
    val copier = rememberCopier()
    var cell by remember(state) { mutableStateOf<String?>(null) }
    // a log drops the oldest entries as it fills up. The rows still on screen keep their keys
    val indexed = remember(rows, firstIndex) { rows.mapIndexed { index, item -> IndexedValue(firstIndex + index, item) } }
    fun selected() = state.displayed.mapNotNull { if (it in state.selected) indexed.getOrNull(it - firstIndex) else null }

    DataTable(
        rows = indexed,
        columns = columns,
        key = { it.index },
        state = state,
        tone = tone,
        follow = true,
        modifier = modifier,
        onKey = keys@{ event ->
            val ctrl = event.isCtrlPressed && !event.isAltPressed || event.isMetaPressed
            if (!ctrl || event.key != Key.C || state.selected.isEmpty()) return@keys false
            val selection = selected()
            if (selection.isEmpty()) return@keys false
            copier.copy(rowsAsTabs(columns, selection), selection.size)
            true
        },
        onCell = { index, key ->
            val column = columns.firstOrNull { it.key == key }
            cell = if (column == null) null else indexed.getOrNull(index - firstIndex)?.let { column.shown(column.value(it)) }
        },
        menu = { close ->
            val selection = remember { selected() }
            fun copy(text: String, count: Int) {
                close()
                copier.copy(text, count)
            }
            MenuLine(stringResource(Res.string.list_copy), "Ctrl+C") { copy(rowsAsTabs(columns, selection), selection.size) }
            val content = cell
            if (!content.isNullOrEmpty()) MenuLine(stringResource(Res.string.copy_cell), "") { copy(content, 0) }
            MenuLine(stringResource(Res.string.copy_csv), "") { copy(rowsAsCsv(columns, selection), selection.size) }
            MenuLine(stringResource(Res.string.copy_json), "") { copy(rowsAsJson(columns, selection), selection.size) }
        },
    )
}
