package com.vasmarfas.networkhelm.ui.files

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.ui.kit.Select
import com.vasmarfas.networkhelm.ui.theme.Theme
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.file_database_damaged
import networkhelm.app.shared.generated.resources.file_database_empty
import networkhelm.app.shared.generated.resources.file_database_rows
import networkhelm.app.shared.generated.resources.file_database_without_rowid

@Composable
internal fun DatabaseViewer(database: Database, modifier: Modifier = Modifier) {
    val palette = Theme.palette
    val type = Theme.type
    var picked by remember(database) { mutableIntStateOf(0) }
    if (database.tables.isEmpty()) {
        Text(stringResource(Res.string.file_database_empty), modifier.padding(12.dp), color = palette.muted)
        return
    }
    val table = database.tables[picked.coerceIn(database.tables.indices)]
    // a column is as wide as the longest of its first rows, within bounds, so that a long value does not push the rest away
    val widths = remember(table) {
        table.columns.indices.map { at -> ((listOf(table.columns[at]) + table.rows.take(50).map { it.getOrElse(at) { "" } }).maxOf { it.length } * 8 + 16).coerceIn(60, 360).dp }
    }
    Column(modifier.fillMaxSize().background(palette.surface)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(database.kind, color = palette.muted, style = type.small)
            Select(table, database.tables, { "${it.name} (${it.total})" }, { picked = database.tables.indexOf(it) }, Modifier.widthIn(min = 200.dp, max = 420.dp).testTag("db-table"))
            Text(stringResource(Res.string.file_database_rows, table.rows.size, table.total), color = palette.muted, style = type.small)
        }
        when (table.note) {
            DbNote.WithoutRowid -> Text(stringResource(Res.string.file_database_without_rowid), Modifier.padding(horizontal = 8.dp), color = palette.muted, style = type.small)
            DbNote.Damaged -> Text(stringResource(Res.string.file_database_damaged), Modifier.padding(horizontal = 8.dp), color = palette.warning, style = type.small)
            null -> {}
        }
        val scroll = rememberScrollState()
        Column(Modifier.weight(1f).horizontalScroll(scroll)) {
            Row(Modifier.background(palette.raised).padding(horizontal = 8.dp, vertical = 3.dp)) {
                table.columns.forEachIndexed { at, name -> Text(name, Modifier.width(widths[at]), style = type.strong, singleLine = true, overflow = TextOverflow.Ellipsis) }
            }
            LazyColumn(Modifier.testTag("db-rows")) {
                items(table.rows) { row ->
                    Row(Modifier.padding(horizontal = 8.dp, vertical = 2.dp)) {
                        row.forEachIndexed { at, cell ->
                            Text(cell, Modifier.width(widths.getOrElse(at) { 120.dp }), style = type.mono, color = if (cell == "NULL") palette.faint else palette.text, singleLine = true, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}
