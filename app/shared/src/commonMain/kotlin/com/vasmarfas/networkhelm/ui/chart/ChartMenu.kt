package com.vasmarfas.networkhelm.ui.chart

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChartLine
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.UnstyledDropdownMenu
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.packs.PackMonitor
import com.vasmarfas.networkhelm.packs.PackPath
import com.vasmarfas.networkhelm.ui.kit.DropdownItem
import com.vasmarfas.networkhelm.ui.kit.IconButton
import com.vasmarfas.networkhelm.ui.kit.MenuPanel
import com.vasmarfas.networkhelm.ui.kit.MenuSeparator
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.chart_add_to
import networkhelm.app.shared.generated.resources.chart_add_to_chart
import networkhelm.app.shared.generated.resources.chart_open

val LocalCharts = staticCompositionLocalOf<ChartWindows?> { null }

// the lines of a menu that put values on a chart: a window of their own, a new chart of an open panel or one of its charts
@Composable
internal fun ChartLines(probes: List<Probe>, close: () -> Unit, separated: Boolean = false) {
    val charts = LocalCharts.current ?: return
    if (probes.isEmpty()) return
    fun pick(action: () -> Unit) {
        close()
        action()
    }
    if (separated) MenuSeparator()
    val title = probes.map { it.label }.distinct().singleOrNull() ?: probes.map { it.title }.distinct().joinToString(", ")
    DropdownItem({ pick { charts.openPanel(title, listOf(charts.lines(probes))) } }, Modifier.testTag("chart-open")) { Text(stringResource(Res.string.chart_open)) }
    for (panel in openPanels.toList()) {
        val named = if (panel.owner === charts) panel.title else "${panel.title} (${panel.owner.router})"
        DropdownItem({ pick { panel.add(charts.lines(probes)) } }) { Text(stringResource(Res.string.chart_add_to, named)) }
        for (box in panel.charts.toList()) {
            DropdownItem({ pick { panel.add(charts.lines(probes), box) } }) { Text(stringResource(Res.string.chart_add_to_chart, box.title), Modifier.padding(start = 16.dp)) }
        }
    }
}

// the button beside a value of a form. With a mouse it shows while the pointer is over the value and while its menu is open
@Composable
internal fun ChartButton(probes: List<Probe>, shown: Boolean) {
    if (LocalCharts.current == null) return
    var open by remember { mutableStateOf(false) }
    val visible = shown || open
    UnstyledDropdownMenu(
        expanded = open,
        onExpandedChange = { open = it },
        panel = { MenuPanel { ChartLines(probes, { open = false }) } },
        anchor = { IconButton(Lucide.ChartLine, stringResource(Res.string.chart_open), { open = true }, Modifier.alpha(if (visible) 1f else 0f).testTag("chart-button"), enabled = visible) },
    )
}

// a value of a form as a line of a chart, of the record the form shows or of the monitor of its tab, or null for what is no number
internal fun formProbe(
    path: String,
    property: String,
    title: String,
    value: String?,
    id: String?,
    name: String?,
    pack: PackPath?,
    monitor: PackMonitor? = null,
    half: Int? = null,
    bits: Boolean = false,
): Probe? {
    val part = (if (half == null) value else value?.split('/', ',')?.getOrNull(half)) ?: return null
    val unit = unitOf(property, part, pack) ?: return null
    if (monitor != null) {
        val row = name ?: id
        if (monitor.argument != null && row == null) return null
        return Probe(path, property, title, name = row.takeIf { monitor.argument != null }, half = half, monitor = monitor.command, argument = monitor.argument, unit = unit)
    }
    return Probe(path, property, title, id = id ?: return null, key = "name".takeIf { name != null }, name = name, half = half, unit = unit, bits = bits)
}

// a column of the chosen rows of a table as lines of a chart: a value of the row, of the monitor of the table, or of the menu the table joins by name
internal fun tableProbes(
    path: MenuPath,
    pack: PackPath?,
    chosen: List<Item>,
    column: String,
    title: String,
    rows: List<Item>,
    live: Map<String, Map<String, String>>,
    monitored: Map<String, Map<String, String>>,
): List<Probe> {
    val pair = pack?.pairs?.entries?.firstOrNull { column in it.value }
    val property = pair?.key ?: column
    val half = pair?.value?.indexOf(column)
    val own = rows.associateBy { it.id }
    val monitor = pack?.monitor
    val join = pack?.join
    return chosen.mapNotNull { row ->
        val unit = unitOf(property, row[column] ?: return@mapNotNull null, pack) ?: return@mapNotNull null
        val name = row["name"]
        when {
            monitor != null && name != null && monitored[name]?.containsKey(property) == true ->
                Probe(path.toString(), property, title, name = name, half = half, monitor = monitor.command, argument = monitor.argument, unit = unit)
            own[row.id]?.values?.containsKey(property) == true || live[row.id]?.containsKey(property) == true ->
                Probe(path.toString(), property, title, id = row.id, key = "name".takeIf { name != null }, name = name, half = half, unit = unit)
            join != null && name != null -> Probe(join, property, title, key = "name", name = name, half = half, unit = unit)
            else -> null
        }
    }
}
