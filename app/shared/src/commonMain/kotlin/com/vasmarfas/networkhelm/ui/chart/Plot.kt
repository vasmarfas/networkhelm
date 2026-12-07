package com.vasmarfas.networkhelm.ui.chart

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.vasmarfas.networkhelm.ui.theme.Palette
import kotlinx.datetime.TimeZone
import kotlinx.datetime.offsetAt
import kotlinx.datetime.toLocalDateTime
import kotlin.math.ceil
import kotlin.time.Instant

// where the plot of a chart stood at its last drawing, for the pointer to find the time under it
internal class PlotLayout {
    var left = 0f
    var right = 1f
    var start = 0L
    var end = 1L

    fun timeAt(x: Float): Long = start + ((x - left) / (right - left)).coerceIn(0f, 1f).let { (it * (end - start)).toLong() }

    val millisPerPixel: Double get() = (end - start) / (right - left).toDouble()
}

private class Scale(val low: Double, val high: Double)

private const val LEVELS = 4

private val TIME_STEPS = listOf(1L, 2, 5, 10, 15, 30, 60, 120, 300, 600, 900, 1800, 3600, 7200, 10800, 21600, 43200, 86400).map { it * 1000 }

private fun scaleOf(lines: List<ChartLine>, frame: Frame, unit: String): Scale {
    var low = 0.0
    var high = 0.0
    for (line in lines) {
        val data = line.samples.data
        val values = line.values(data)
        for (index in (data.from(frame.start) - 1).coerceAtLeast(0) until data.from(frame.end + 1)) {
            val value = values[index]
            if (value < low) low = value
            if (value > high) high = value
        }
    }
    return Scale(if (low < 0) -niceTop(-low, unit) else 0.0, if (high > 0) niceTop(high, unit) else if (low < 0) 0.0 else 1.0)
}

private fun clockText(time: Long, zone: TimeZone, seconds: Boolean): String {
    val local = Instant.fromEpochMilliseconds(time).toLocalDateTime(zone)
    return listOfNotNull(local.hour, local.minute, local.second.takeIf { seconds }).joinToString(":") { it.toString().padStart(2, '0') }
}

// the plot of the lines of one chart over the time of the frame: a scale for each unit, the first two written on the left and on the right
internal fun DrawScope.plot(lines: List<ChartLine>, frame: Frame, area: Rect, measurer: TextMeasurer, style: TextStyle, palette: Palette, zone: TimeZone, layout: PlotLayout? = null) {
    val units = lines.map { it.unit }.distinct()
    val scales = units.associateWith { unit -> scaleOf(lines.filter { it.unit == unit }, frame, unit) }
    fun labels(unit: String?): List<TextLayoutResult> {
        val scale = scales[unit ?: return emptyList()] ?: return emptyList()
        return (0..LEVELS).map { level -> measurer.measure(shown(scale.low + (scale.high - scale.low) * level / LEVELS, unit), style) }
    }
    val leftLabels = labels(units.getOrNull(0))
    val rightLabels = labels(units.getOrNull(1))
    val gap = 6.dp.toPx()
    val left = area.left + (leftLabels.maxOfOrNull { it.size.width }?.let { it + gap } ?: 0f)
    val right = area.right - (rightLabels.maxOfOrNull { it.size.width }?.let { it + gap } ?: 0f)
    val clock = measurer.measure("00:00:00", style)
    val top = area.top + clock.size.height / 2f
    val bottom = area.bottom - clock.size.height - 4.dp.toPx()
    if (right - left < 10 || bottom - top < 10) return
    val span = (frame.end - frame.start).coerceAtLeast(1)
    fun xOf(time: Long) = left + (right - left) * ((time - frame.start).toFloat() / span)
    fun yOf(scale: Scale, value: Double) = (bottom - (bottom - top) * ((value - scale.low) / (scale.high - scale.low))).toFloat()
    for (level in 0..LEVELS) {
        val y = bottom - (bottom - top) * level / LEVELS
        drawLine(palette.line, Offset(left, y), Offset(right, y))
        leftLabels.getOrNull(level)?.let { drawText(it, topLeft = Offset(left - gap / 2 - it.size.width, y - it.size.height / 2f)) }
        rightLabels.getOrNull(level)?.let { drawText(it, topLeft = Offset(right + gap / 2, y - it.size.height / 2f)) }
    }
    val wanted = span * clock.size.width * 1.6 / (right - left)
    val step = TIME_STEPS.firstOrNull { it >= wanted } ?: TIME_STEPS.last()
    val offset = zone.offsetAt(Instant.fromEpochMilliseconds(frame.start)).totalSeconds * 1000L
    var tick = ceil((frame.start + offset).toDouble() / step).toLong() * step - offset
    while (tick <= frame.end) {
        val x = xOf(tick)
        drawLine(palette.line.copy(alpha = 0.5f), Offset(x, top), Offset(x, bottom))
        val text = measurer.measure(clockText(tick, zone, step < 60_000), style)
        drawText(text, topLeft = Offset((x - text.size.width / 2f).coerceIn(left, maxOf(left, right - text.size.width)), bottom + 2.dp.toPx()))
        tick += step
    }
    for (mark in frame.marks) {
        if (mark.time !in frame.start..frame.end) continue
        val x = xOf(mark.time)
        drawLine(palette.warning, Offset(x, top), Offset(x, bottom), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())))
        val text = measurer.measure(mark.text, style.copy(color = palette.warning))
        drawText(text, topLeft = Offset((x + 3.dp.toPx()).coerceAtMost(maxOf(left, right - text.size.width)), top))
    }
    val apart = frame.period * 3
    clipRect(left, top - 3.dp.toPx(), right, bottom + 3.dp.toPx()) {
        for (line in lines) {
            val scale = scales.getValue(line.unit)
            val data = line.samples.data
            val values = line.values(data)
            val path = Path()
            var open = false
            var last = 0L
            var column = 0
            var low = 0f
            var high = 0f
            var newest: Offset? = null
            // within one column of pixels only a new lowest or highest value draws on, so hours of seconds cost as much as the width
            for (index in (data.from(frame.start) - 1).coerceAtLeast(0) until data.from(frame.end + 1)) {
                val value = values[index]
                val time = data.times[index]
                if (value.isNaN() || time - last > apart) open = false
                if (value.isNaN()) continue
                val x = xOf(time)
                val y = yOf(scale, value)
                when {
                    !open -> path.moveTo(x, y).also { column = x.toInt(); low = y; high = y }
                    x.toInt() != column -> path.lineTo(x, y).also { column = x.toInt(); low = y; high = y }
                    y < low -> path.lineTo(x, y).also { low = y }
                    y > high -> path.lineTo(x, y).also { high = y }
                }
                open = true
                last = time
                newest = Offset(x, y)
            }
            drawPath(path, line.color, style = Stroke(1.5.dp.toPx()))
            newest?.let { drawCircle(line.color, 2.dp.toPx(), it) }
        }
    }
    frame.cursor?.takeIf { it in frame.start..frame.end }?.let { time ->
        val x = xOf(time)
        drawLine(palette.muted, Offset(x, top), Offset(x, bottom))
        for (line in lines) line.at(time, frame.period)?.let { drawCircle(line.color, 3.dp.toPx(), Offset(x, yOf(scales.getValue(line.unit), it))) }
    }
    layout?.let {
        it.left = left
        it.right = right
        it.start = frame.start
        it.end = frame.end
    }
}

private class Placed(val text: TextLayoutResult, val color: Color, val at: Offset)

// a picture of charts for a file: each with its title, its plot and its legend, on the colors of the theme
internal fun picture(panel: ChartPanel, boxes: List<ChartBox>, width: Int, density: Density, measurer: TextMeasurer, title: TextStyle, small: TextStyle, palette: Palette, zone: TimeZone): ImageBitmap {
    val frame = panel.frame()
    val unit = density.density
    val pad = 12 * unit
    val plotHeight = 260 * unit
    // the legend of a chart flows over lines as wide as the picture
    val legends = boxes.map { box ->
        var x = pad
        var y = 0f
        box.lines.map { line ->
            val value = line.at(frame.cursor ?: frame.end, frame.period)?.let { shown(it, line.unit) } ?: ""
            val text = measurer.measure(listOf(panel.titleOf(line), value).filter { it.isNotEmpty() }.joinToString(": "), small)
            val wide = 14 * unit + text.size.width
            if (x + wide > width - pad && x > pad) {
                x = pad
                y += text.size.height + 4 * unit
            }
            Placed(text, line.color, Offset(x, y)).also { x += wide + 16 * unit }
        }
    }
    val titles = boxes.map { measurer.measure(it.title, title) }
    val heights = boxes.indices.map { index -> titles[index].size.height + 6 * unit + plotHeight + 6 * unit + (legends[index].maxOfOrNull { it.at.y + it.text.size.height } ?: 0f) + pad }
    val height = (pad + heights.sum()).toInt().coerceAtLeast(1)
    val bitmap = ImageBitmap(width, height)
    CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(bitmap), Size(width.toFloat(), height.toFloat())) {
        drawRect(palette.surface)
        var y = pad
        for ((index, box) in boxes.withIndex()) {
            drawText(titles[index], topLeft = Offset(pad, y))
            y += titles[index].size.height + 6 * unit
            plot(box.lines.toList(), frame, Rect(pad, y, width - pad, y + plotHeight), measurer, small, palette, zone)
            y += plotHeight + 6 * unit
            for (placed in legends[index]) {
                val middle = y + placed.at.y + placed.text.size.height / 2f
                drawRect(placed.color, Offset(placed.at.x, middle - 4 * unit), Size(8 * unit, 8 * unit))
                drawText(placed.text, topLeft = Offset(placed.at.x + 14 * unit, y + placed.at.y))
            }
            y = pad + heights.take(index + 1).sum()
        }
    }
    return bitmap
}

internal expect fun pngOf(picture: ImageBitmap): ByteArray?
