package com.vasmarfas.networkhelm.ui.table

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Minus
import com.composables.icons.lucide.Plus
import com.vasmarfas.networkhelm.ui.kit.Combo
import com.vasmarfas.networkhelm.ui.kit.IconButton
import com.vasmarfas.networkhelm.ui.kit.Select
import com.vasmarfas.networkhelm.ui.kit.TextField
import com.vasmarfas.networkhelm.ui.theme.Theme
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.filter_add
import networkhelm.app.shared.generated.resources.filter_all
import networkhelm.app.shared.generated.resources.filter_contains
import networkhelm.app.shared.generated.resources.filter_contains_not
import networkhelm.app.shared.generated.resources.filter_in
import networkhelm.app.shared.generated.resources.filter_is
import networkhelm.app.shared.generated.resources.filter_is_not
import networkhelm.app.shared.generated.resources.filter_remove

@Stable
class FilterLine(column: String) {
    var column by mutableStateOf(column)
    var operator by mutableStateOf(FilterOperator.Is)
    val value = TextFieldState()

    fun condition() = Condition(column, operator, value.text.toString().trim())
}

@Composable
internal fun FilterBar(
    lines: SnapshotStateList<FilterLine>,
    columns: List<String>,
    fields: Map<String, FilterField>,
    label: (String) -> String,
    sample: (String) -> String?,
) {
    Column(
        Modifier.fillMaxWidth().background(Theme.palette.raised).padding(horizontal = 4.dp, vertical = 3.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        lines.forEachIndexed { index, line ->
            key(line) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(Modifier.width(294.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Select(line.column, columns, { label(it) }, { column ->
                            if (column != line.column) line.value.setTextAndPlaceCursorAtEnd("")
                            line.column = column
                            if (line.operator !in operatorsFor(sample(column))) line.operator = FilterOperator.Is
                        }, Modifier.weight(170f).testTag("filter-column"))
                        Select(line.operator, operatorsFor(sample(line.column)), { operatorLabel(it) }, { line.operator = it }, Modifier.weight(120f))
                    }
                    Row(Modifier.width(294.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        val modifier = Modifier.weight(1f).testTag("filter-value")
                        val field = fields[line.column]
                        val exact = line.operator == FilterOperator.Is || line.operator == FilterOperator.IsNot
                        if (field == null || field.choices.isEmpty() || !exact) {
                            TextField(line.value, modifier)
                        } else key(line.column) {
                            val value = line.value.text.toString()
                            if (field.fixed) {
                                Select(value.takeIf { it.isNotEmpty() }?.let(field::value).orEmpty(), listOf("") + field.choices, {
                                    if (it.isEmpty()) stringResource(Res.string.filter_all) else field.labels[it] ?: it
                                }, { line.value.setTextAndPlaceCursorAtEnd(it) }, modifier)
                            } else {
                                Combo(value, field.choices, { field.labels[it] ?: it }, { text ->
                                    field.labels.entries.firstOrNull { it.value == text }?.key ?: text
                                }, { line.value.setTextAndPlaceCursorAtEnd(it) }, modifier)
                            }
                        }
                        IconButton(Lucide.Minus, stringResource(Res.string.filter_remove), { lines.remove(line) })
                        IconButton(Lucide.Plus, stringResource(Res.string.filter_add), { lines.add(index + 1, FilterLine(line.column)) }, Modifier.testTag("filter-add"))
                    }
                }
            }
        }
    }
}

@Composable
private fun operatorLabel(operator: FilterOperator) = stringResource(
    when (operator) {
        FilterOperator.Is -> Res.string.filter_is
        FilterOperator.IsNot -> Res.string.filter_is_not
        FilterOperator.Contains -> Res.string.filter_contains
        FilterOperator.ContainsNot -> Res.string.filter_contains_not
        FilterOperator.In -> Res.string.filter_in
    },
)
