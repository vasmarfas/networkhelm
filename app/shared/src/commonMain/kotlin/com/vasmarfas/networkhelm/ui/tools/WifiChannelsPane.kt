package com.vasmarfas.networkhelm.ui.tools

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.nettools.WifiBand
import com.vasmarfas.networkhelm.nettools.WifiChannel
import com.vasmarfas.networkhelm.nettools.WifiChannels
import com.vasmarfas.networkhelm.nettools.WifiNote
import com.vasmarfas.networkhelm.nettools.runsOf
import com.vasmarfas.networkhelm.ui.kit.Checkbox
import com.vasmarfas.networkhelm.ui.kit.Labeled
import com.vasmarfas.networkhelm.ui.kit.LocalCompact
import com.vasmarfas.networkhelm.ui.kit.Segments
import com.vasmarfas.networkhelm.ui.table.DataTable
import com.vasmarfas.networkhelm.ui.table.TableColumn
import com.vasmarfas.networkhelm.ui.theme.Theme
import kotlin.math.abs
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.reg_width
import networkhelm.app.shared.generated.resources.wifi_band
import networkhelm.app.shared.generated.resources.wifi_band_2
import networkhelm.app.shared.generated.resources.wifi_band_5
import networkhelm.app.shared.generated.resources.wifi_band_6
import networkhelm.app.shared.generated.resources.wifi_channel
import networkhelm.app.shared.generated.resources.wifi_chart
import networkhelm.app.shared.generated.resources.wifi_click
import networkhelm.app.shared.generated.resources.wifi_half
import networkhelm.app.shared.generated.resources.wifi_half_above
import networkhelm.app.shared.generated.resources.wifi_half_below
import networkhelm.app.shared.generated.resources.wifi_legend_apart
import networkhelm.app.shared.generated.resources.wifi_legend_dfs
import networkhelm.app.shared.generated.resources.wifi_legend_psc
import networkhelm.app.shared.generated.resources.wifi_legend_taken
import networkhelm.app.shared.generated.resources.wifi_legend_touched
import networkhelm.app.shared.generated.resources.wifi_mhz
import networkhelm.app.shared.generated.resources.wifi_misfit
import networkhelm.app.shared.generated.resources.wifi_note
import networkhelm.app.shared.generated.resources.wifi_note_apart
import networkhelm.app.shared.generated.resources.wifi_note_dfs
import networkhelm.app.shared.generated.resources.wifi_note_japan
import networkhelm.app.shared.generated.resources.wifi_note_preferred
import networkhelm.app.shared.generated.resources.wifi_note_weather
import networkhelm.app.shared.generated.resources.wifi_range
import networkhelm.app.shared.generated.resources.wifi_taken
import networkhelm.app.shared.generated.resources.wifi_width

internal val WifiBandNames = mapOf(WifiBand.Ghz2 to Res.string.wifi_band_2, WifiBand.Ghz5 to Res.string.wifi_band_5, WifiBand.Ghz6 to Res.string.wifi_band_6)

internal val WifiNoteNames: Map<WifiNote, StringResource> = mapOf(
    WifiNote.Dfs to Res.string.wifi_note_dfs,
    WifiNote.Weather to Res.string.wifi_note_weather,
    WifiNote.Apart to Res.string.wifi_note_apart,
    WifiNote.Japan to Res.string.wifi_note_japan,
    WifiNote.Preferred to Res.string.wifi_note_preferred,
)

// the channels of a wider one with its centre, as 36-48 (42): the centre is what a scan and the radio of Linux tell
internal fun spanOf(channels: List<WifiChannel>) = "${channels.first().number}-${channels.last().number} (${(channels.first().number + channels.last().number) / 2})"

private fun widthsOf(band: WifiBand) = if (band == WifiBand.Ghz2) listOf(20, 40) else listOf(20, 40, 80, 160)

@Composable
internal fun WifiChannelsPane() {
    var band by remember { mutableStateOf(WifiBand.Ghz2) }
    var width by remember(band) { mutableStateOf(20) }
    var below by remember(band) { mutableStateOf(false) }
    var chart by remember { mutableStateOf(true) }
    var chosen by remember(band) { mutableStateOf<Int?>(null) }
    val notes = WifiNoteNames.mapValues { stringResource(it.value) }
    val channels = WifiChannels.of(band)
    val channel = channels.firstOrNull { it.number == chosen }
    // 2.4 GHz has no fixed blocks: a channel bonds with the one four above or four below it
    val taken = channel?.let { if (band == WifiBand.Ghz2 && width == 40) WifiChannels.bonded(it, 40, if (below) 1 else 0) else WifiChannels.block(it, width) }
    val touched = taken?.let { WifiChannels.touched(band, it.first().low, it.last().high) }.orEmpty()

    Labeled(stringResource(Res.string.wifi_band)) {
        Segments(band, WifiBand.entries, { stringResource(WifiBandNames.getValue(it)) }, { band = it }, Modifier.testTag("wifi-band"))
    }
    Labeled(stringResource(Res.string.reg_width)) {
        Segments(width, widthsOf(band), { it.toString() }, { width = it }, Modifier.testTag("wifi-width"))
    }
    if (band == WifiBand.Ghz2 && width == 40) {
        Labeled(stringResource(Res.string.wifi_half)) {
            Segments(below, listOf(false, true), { stringResource(if (it) Res.string.wifi_half_below else Res.string.wifi_half_above) }, { below = it }, Modifier.testTag("wifi-half"))
        }
    }
    Labeled("") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Checkbox(chart, { chart = it }, Modifier.testTag("wifi-chart-on"))
            Text(stringResource(Res.string.wifi_chart))
        }
    }
    if (chart) {
        ChannelChart(band, taken, touched.map { it.number }.toSet(), { chosen = it.number }, Modifier.fillMaxWidth().height(if (band == WifiBand.Ghz2) 150.dp else 196.dp).testTag("wifi-chart"))
        Legend(band)
    }
    Text(
        when {
            channel == null -> stringResource(Res.string.wifi_click)
            taken == null -> stringResource(Res.string.wifi_misfit, channel.number, width)
            else -> stringResource(Res.string.wifi_taken, channel.number, width, "${taken.first().low}-${taken.last().high}", runsOf(touched))
        },
        Modifier.testTag("wifi-taken"),
        color = if (channel != null && taken == null) Theme.palette.danger else Theme.palette.muted,
        style = Theme.type.small,
    )
    fun bondsOf(channel: WifiChannel, width: Int) = if (channel.band == WifiBand.Ghz2) {
        (width / 20 - 1 downTo 0).mapNotNull { control -> WifiChannels.bonded(channel, width, control)?.let(::spanOf) }.joinToString(", ")
    } else {
        WifiChannels.block(channel, width)?.let(::spanOf).orEmpty()
    }
    DataTable(
        rows = channels,
        columns = listOf(
            TableColumn<WifiChannel>("channel", stringResource(Res.string.wifi_channel), 70.dp) { it.number.toString() },
            TableColumn("mhz", stringResource(Res.string.wifi_mhz), 64.dp) { it.mhz.toString() },
            TableColumn("range", stringResource(Res.string.wifi_range), 96.dp) { "${it.low}-${it.high}" },
        ) + widthsOf(band).drop(1).map { bonded ->
            TableColumn<WifiChannel>("w$bonded", stringResource(Res.string.wifi_width, bonded), if (band == WifiBand.Ghz2) 140.dp else 100.dp) { bondsOf(it, bonded) }
        } + TableColumn("note", stringResource(Res.string.wifi_note), 300.dp) { channel -> WifiChannels.notes(channel).joinToString(", ") { notes.getValue(it) } },
        key = { "${it.band}-${it.number}" },
        onSelection = { keys -> keys.singleOrNull()?.substringAfterLast('-')?.toIntOrNull()?.let { chosen = it } },
        detail = LocalCompact.current,
        modifier = Modifier.fillMaxWidth().height(TableHeight + if (chart) 0.dp else 200.dp).testTag("wifi-table"),
    )
}

// the channels as humps over the frequencies, the one chosen with its width filled, those it runs into tinted; under the axis
// of 5 and 6 GHz the fixed blocks of 40, 80 and 160 MHz
@Composable
private fun ChannelChart(band: WifiBand, taken: List<WifiChannel>?, touched: Set<Int>, onPick: (WifiChannel) -> Unit, modifier: Modifier) {
    val palette = Theme.palette
    val measurer = rememberTextMeasurer()
    val small = Theme.type.small
    val channels = WifiChannels.of(band)
    val from = channels.minOf { it.low } - 5.0
    val to = channels.maxOf { it.high } + 5.0
    val labelled = if (band == WifiBand.Ghz6) channels.filter { WifiNote.Preferred in WifiChannels.notes(it) } else channels
    val rows = if (band == WifiBand.Ghz2) emptyList() else listOf(40, 80, 160)
    val chosen = taken?.map { it.number }?.toSet().orEmpty()
    Canvas(
        modifier.pointerInput(band) {
            detectTapGestures { tap ->
                val margin = 32.dp.toPx()
                val mhz = from + (tap.x - margin) / (size.width - margin - 8.dp.toPx()) * (to - from)
                channels.minByOrNull { abs(it.mhz - mhz) }?.let(onPick)
            }
        },
    ) {
        val left = 32.dp.toPx()
        val right = size.width - 8.dp.toPx()
        fun x(mhz: Double) = left + ((mhz - from) / (to - from) * (right - left)).toFloat()
        val rowHeight = 14.dp.toPx()
        val blocks = rows.size * rowHeight
        val labels = 18.dp.toPx()
        val base = size.height - blocks - labels
        val top = 6.dp.toPx()
        if (band == WifiBand.Ghz5) {
            drawRect(palette.warning.copy(alpha = 0.07f), Offset(x(5250.0), top), Size(x(5730.0) - x(5250.0), base - top))
        }
        drawLine(palette.line, Offset(left, base), Offset(right, base))
        fun hump(low: Int, high: Int): Path {
            val start = x(low.toDouble())
            val end = x(high.toDouble())
            val shoulder = minOf((end - start) * 0.15f, 12.dp.toPx())
            return Path().apply {
                moveTo(start, base)
                cubicTo(start + shoulder, top, end - shoulder, top, end, base)
            }
        }
        for (channel in channels) {
            val hump = hump(channel.low, channel.high)
            val notes = WifiChannels.notes(channel)
            val edge = when {
                channel.number in chosen -> palette.accent
                channel.number in touched -> palette.danger
                WifiNote.Apart in notes || WifiNote.Preferred in notes -> palette.success
                WifiNote.Dfs in notes || WifiNote.Weather in notes -> palette.warning
                else -> palette.muted
            }
            val fill = when {
                channel.number in chosen -> 0.1f
                channel.number in touched -> 0.16f
                else -> 0.05f
            }
            drawPath(hump, edge.copy(alpha = fill))
            drawPath(hump, edge, style = Stroke(1.dp.toPx()))
        }
        // the chosen width is one channel over its whole range, as the radio sends it
        if (taken != null) {
            val wide = hump(taken.first().low, taken.last().high)
            drawPath(wide, palette.accent.copy(alpha = 0.3f))
            drawPath(wide, palette.accent, style = Stroke(2.dp.toPx()))
        }
        for (channel in labelled) {
            val text = measurer.measure(channel.number.toString(), small.copy(color = if (channel.number in chosen) palette.accent else palette.muted))
            drawText(text, topLeft = Offset(x(channel.mhz.toDouble()) - text.size.width / 2f, base + 2.dp.toPx()))
        }
        rows.forEachIndexed { row, width ->
            val y = base + labels + row * rowHeight
            val name = measurer.measure(width.toString(), small.copy(color = palette.faint))
            drawText(name, topLeft = Offset(left - name.size.width - 6.dp.toPx(), y + (rowHeight - name.size.height) / 2))
            val seen = HashSet<Int>()
            for (channel in channels) {
                val block = WifiChannels.block(channel, width) ?: continue
                if (!seen.add(block.first().number)) continue
                val held = block.map { it.number }.toSet() == chosen
                drawRoundRect(
                    if (held) palette.accent else palette.line,
                    Offset(x(block.first().low.toDouble()) + 1.dp.toPx(), y + 2.dp.toPx()),
                    Size(x(block.last().high.toDouble()) - x(block.first().low.toDouble()) - 2.dp.toPx(), rowHeight - 4.dp.toPx()),
                    CornerRadius(3.dp.toPx()),
                )
            }
        }
    }
}

@Composable
private fun Legend(band: WifiBand) {
    val palette = Theme.palette
    val marks = listOfNotNull(
        (palette.success to Res.string.wifi_legend_apart).takeIf { band == WifiBand.Ghz2 },
        (palette.success to Res.string.wifi_legend_psc).takeIf { band == WifiBand.Ghz6 },
        (palette.warning to Res.string.wifi_legend_dfs).takeIf { band == WifiBand.Ghz5 },
        palette.accent to Res.string.wifi_legend_taken,
        palette.danger to Res.string.wifi_legend_touched,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        for ((color, name) in marks) Mark(color, stringResource(name))
    }
}

@Composable
private fun Mark(color: Color, name: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(10.dp).background(color, RoundedCornerShape(3.dp)))
        Text(name, color = Theme.palette.muted, style = Theme.type.small)
    }
}
