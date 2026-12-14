package com.vasmarfas.networkhelm.ui.chart

import androidx.compose.ui.geometry.CornerRadius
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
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
    private var period = 0L
    private var traces = emptyList<Trace>()

    // a cursor move changes neither the visible samples nor their paths
    fun prepare(lines: List<ChartLine>, frame: Frame): List<Trace> {
        if (start != frame.start || end != frame.end || period != frame.period || traces.size != lines.size ||
            lines.indices.any { !traces[it].matches(lines[it]) }
        ) {
            start = frame.start
            end = frame.end
            period = frame.period
            traces = lines.map { Trace(it, frame) }
        }
        return traces
    }

    fun timeAt(x: Float): Long = start + ((x - left) / (right - left)).coerceIn(0f, 1f).let { (it * (end - start)).toLong() }

    val millisPerPixel: Double get() = (end - start) / (right - left).toDouble()
}

internal data class Scale(val low: Double, val high: Double)

internal class Trace(line: ChartLine, private val frame: Frame) {
    private val data = line.samples.data
    private val values = line.values(data)
    private val stepped = line.stepped
    private val dots = line.dots
    private val first = data.from(frame.start).let { if (it > 0 && frame.start - data.times[it - 1] <= frame.period * 3) it - 1 else it }
    private val end = data.from(frame.end + 1)
    val unit = line.unit
    val limit = line.limit
    val path = Path()
    val points = ArrayList<Offset>()
    var low = minOf(0.0, limit ?: 0.0)
        private set
    var high = maxOf(0.0, limit ?: 0.0)
        private set
    private var bounds: Rect? = null
    private var scale: Scale? = null
    private var spacing = 0f

    init {
        for (index in first until end) {
            val value = values[index]
            if (!value.isFinite()) continue
            if (value < low) low = value
            if (value > high) high = value
        }
    }

    fun matches(line: ChartLine) = data === line.samples.data && values === line.values(data) && unit == line.unit &&
        limit == line.limit && stepped == line.stepped && dots == line.dots

    fun place(area: Rect, range: Scale, distance: Float) {
        if (bounds == area && scale == range && spacing == distance) return
        bounds = area
        scale = range
        spacing = distance
        path.reset()
        points.clear()
        val span = (frame.end - frame.start).coerceAtLeast(1)
        val mark = dots && (end - first) * distance <= area.width
        var open = false
        var last = 0L
        var from = Offset.Zero
        var previous = Offset.Zero
        var lowPoint = Offset.Zero
        var highPoint = Offset.Zero
        fun append(point: Offset) {
            if (point != from) path.lineTo(point.x, point.y)
        }
        // keep both extrema and the last sample even on a monotone run of thousands of samples per pixel
        fun finishColumn() {
            if (from == previous && lowPoint == from && highPoint == from) return
            if (lowPoint.x <= highPoint.x) {
                append(lowPoint)
                append(highPoint)
            } else {
                append(highPoint)
                append(lowPoint)
            }
            if (previous != lowPoint && previous != highPoint) append(previous)
        }
        for (index in first until end) {
            val value = values[index]
            val time = data.times[index]
            if (open && (!value.isFinite() || time - last > frame.period * 3)) {
                finishColumn()
                if (!mark) points.add(previous)
                open = false
            }
            if (!value.isFinite()) continue
            val x = area.left + area.width * ((time - frame.start).toFloat() / span)
            val y = (area.bottom - area.height * ((value - range.low) / (range.high - range.low))).toFloat()
            val point = Offset(x, y)
            if (!open || x.toInt() != from.x.toInt()) {
                if (open) {
                    finishColumn()
                    if (stepped) path.lineTo(x, previous.y)
                    path.lineTo(x, y)
                } else path.moveTo(x, y)
                open = true
                from = point
                lowPoint = point
                highPoint = point
            } else {
                if (y < lowPoint.y) lowPoint = point
                if (y > highPoint.y) highPoint = point
            }
            if (mark) points.add(point)
            previous = point
            last = time
        }
        if (open) {
            finishColumn()
            if (!mark) points.add(previous)
        }
    }
}

private const val LEVELS = 4

private val TIME_STEPS = listOf(1L, 2, 5, 10, 15, 30, 60, 120, 300, 600, 900, 1800, 3600, 7200, 10800, 21600, 43200, 86400).map { it * 1000 }

private fun scaleOf(traces: List<Trace>, unit: String): Scale {
    val low = traces.minOf { it.low }
    val high = traces.maxOf { it.high }
    return Scale(if (low < 0) -niceTop(-low, unit) else 0.0, if (high > 0) niceTop(high, unit) else if (low < 0) 0.0 else 1.0)
}

private fun clockText(time: Long, zone: TimeZone, seconds: Boolean): String {
    val local = Instant.fromEpochMilliseconds(time).toLocalDateTime(zone)
    return listOfNotNull(local.hour, local.minute, local.second.takeIf { seconds }).joinToString(":") { it.toString().padStart(2, '0') }
}

// the plot of the lines of one chart over the time of the frame: a scale for each unit, the first two written on the left and on the right
internal fun DrawScope.plot(lines: List<ChartLine>, frame: Frame, area: Rect, measurer: TextMeasurer, style: TextStyle, palette: Palette, zone: TimeZone, eva: Boolean, layout: PlotLayout? = null) {
    val traces = (layout ?: PlotLayout()).prepare(lines, frame)
    val units = traces.map { it.unit }.distinct()
    val scales = units.associateWith { unit -> scaleOf(traces.filter { it.unit == unit }, unit) }
    val clock = measurer.measure("00:00:00", style)
    val top = area.top + clock.size.height / 2f
    val bottom = area.bottom - clock.size.height - 4.dp.toPx()
    val levels = if (eva) {
        val room = rulerLevels(bottom - top, clock.size.height, 10)
        when (room) {
            10 -> 10
            in 8..9 -> 8
            in 5..7 -> 5
            else -> room
        }
    } else LEVELS
    fun labels(unit: String?): List<TextLayoutResult> {
        val scale = scales[unit ?: return emptyList()] ?: return emptyList()
        return (0..levels).map { level ->
            val value = scale.low + (scale.high - scale.low) * level / levels
            val sign = if (eva && (scale.low < 0 || unit.isEmpty()) && value >= 0) "+" else ""
            measurer.measure(sign + shown(value, unit), style)
        }
    }
    val leftLabels = labels(units.getOrNull(0))
    val rightLabels = labels(units.getOrNull(1))
    val gap = if (eva) 12.dp.toPx() else 6.dp.toPx()
    val left = area.left + (leftLabels.maxOfOrNull { it.size.width }?.let { it + gap } ?: 0f)
    val right = area.right - (rightLabels.maxOfOrNull { it.size.width }?.let { it + gap } ?: 0f)
    if (right - left < 10 || bottom - top < 10) return
    val span = (frame.end - frame.start).coerceAtLeast(1)
    fun xOf(time: Long) = left + (right - left) * ((time - frame.start).toFloat() / span)
    fun yOf(scale: Scale, value: Double) = (bottom - (bottom - top) * ((value - scale.low) / (scale.high - scale.low))).toFloat()
    val bounds = Rect(left, top, right, bottom)
    if (eva) telemetryGrid(palette, bounds, levels)
    for (level in 0..levels) {
        val y = bottom - (bottom - top) * level / levels
        if (!eva) drawLine(palette.chartGrid, Offset(left, y), Offset(right, y))
        leftLabels.getOrNull(level)?.let { drawText(it, topLeft = Offset(left - gap / 2 - it.size.width, y - it.size.height / 2f)) }
        rightLabels.getOrNull(level)?.let { drawText(it, topLeft = Offset(right + gap / 2, y - it.size.height / 2f)) }
    }
    val wanted = span * clock.size.width * 1.6 / (right - left)
    val step = TIME_STEPS.firstOrNull { it >= wanted } ?: ceil(wanted / TIME_STEPS.last()).toLong() * TIME_STEPS.last()
    val offset = zone.offsetAt(Instant.fromEpochMilliseconds(frame.start)).totalSeconds * 1000L
    var tick = ceil((frame.start + offset).toDouble() / step).toLong() * step - offset
    var after = left
    while (tick <= frame.end) {
        val x = xOf(tick)
        if (eva) drawLine(palette.accent, Offset(x, bottom - 4.dp.toPx()), Offset(x, bottom), 1.dp.toPx())
        else drawLine(palette.chartGrid.copy(alpha = 0.5f), Offset(x, top), Offset(x, bottom))
        val label = if (step < 86_400_000L) clockText(tick, zone, step < 60_000) else Instant.fromEpochMilliseconds(tick).toLocalDateTime(zone).date.toString()
        val text = measurer.measure(label, style)
        val at = (x - text.size.width / 2f).coerceIn(left, maxOf(left, right - text.size.width))
        if (at >= after && at + text.size.width <= right) {
            drawText(text, topLeft = Offset(at, bottom + 2.dp.toPx()))
            after = at + text.size.width + gap
        }
        tick += step
    }
    for (mark in frame.marks) {
        if (mark.time !in frame.start..frame.end) continue
        val x = xOf(mark.time)
        drawLine(palette.warning, Offset(x, top), Offset(x, bottom), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())))
        val text = measurer.measure(mark.text, style.copy(color = palette.warning), overflow = TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = bounds.width.toInt()))
        drawText(text, topLeft = Offset((x + 3.dp.toPx()).coerceAtMost(maxOf(left, right - text.size.width)), top))
    }
    clipRect(left, top - 3.dp.toPx(), right, bottom + 3.dp.toPx()) {
        for ((index, trace) in traces.withIndex()) {
            val scale = scales.getValue(trace.unit)
            trace.limit?.let {
                val y = yOf(scale, it)
                drawLine(palette.danger, Offset(left, y), Offset(right, y), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())))
            }
            trace.place(bounds, scale, 8.dp.toPx())
            val color = palette.lineColor(lines[index].colorIndex)
            if (eva) litTrace(trace.path, color) else drawPath(trace.path, color, style = Stroke(1.5.dp.toPx()))
            for (point in trace.points) sampleMark(color, point, 2.5.dp.toPx(), eva)
        }
    }
    frame.cursor?.takeIf { it in frame.start..frame.end }?.let { time ->
        val x = xOf(time)
        drawLine(if (eva) palette.accent else palette.muted, Offset(x, top), Offset(x, bottom), 1.dp.toPx())
        for (line in lines) line.at(time, frame.period)?.let { sampleMark(palette.lineColor(line.colorIndex), Offset(x, yOf(scales.getValue(line.unit), it)), 3.dp.toPx(), eva) }
        if (eva) readout(x, bounds, lines, time, frame.period, zone, measurer, style, palette)
    }
    layout?.let {
        it.left = left
        it.right = right
    }
}

private class Placed(val text: TextLayoutResult, val color: Color, val at: Offset)

private fun DrawScope.readout(x: Float, area: Rect, lines: List<ChartLine>, time: Long, period: Long, zone: TimeZone, measurer: TextMeasurer, style: TextStyle, palette: Palette) {
    val pad = 8.dp.toPx()
    val clock = measurer.measure(clockText(time, zone, true), style)
    val row = clock.size.height + 2.dp.toPx()
    val room = (area.width - 4 * pad).toInt()
    if (room < clock.size.width || area.height < 2 * row + 2 * pad) return
    val rows = ((area.height - 2 * pad) / row).toInt() - 1
    val entries = lines.take(rows).map { line ->
        val value = line.at(time, period)
        val text = value?.let { shown(it, line.unit) } ?: "\u2014"
        val tone = if (value != null && line.limit?.let { value > it } == true) palette.danger else palette.text
        val available = (room - measurer.measure(text, style).size.width - pad).toInt()
        val label = if (available < pad) "" else {
            val title = line.probe.label
            val trimmed = measurer.measure(title, style, maxLines = 1, constraints = Constraints(maxWidth = available))
            if (trimmed.didOverflowWidth) "" else "$title "
        }
        val result = measurer.measure(label + text, style.copy(color = tone), overflow = TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = room))
        result to palette.lineColor(line.colorIndex)
    }
    val width = maxOf(clock.size.width + 2 * pad, (entries.maxOfOrNull { it.first.size.width } ?: 0) + 4 * pad)
    val height = (entries.size + 1) * row + 2 * pad
    val left = (if (x + pad + width <= area.right) x + pad else x - width - pad).coerceAtLeast(area.left)
    val at = Offset(left, area.top)
    drawRect(palette.workspace.copy(alpha = 0.95f), at, Size(width, height))
    drawRect(palette.line, at, Size(width, height), style = Stroke(1.dp.toPx()))
    drawText(clock, topLeft = Offset(left + pad, area.top + pad))
    for ((index, entry) in entries.withIndex()) {
        val top = area.top + pad + (index + 1) * row
        drawRect(entry.second, Offset(left + pad, top + (row - pad) / 2), Size(pad, pad))
        drawText(entry.first, topLeft = Offset(left + 3 * pad, top))
    }
}

// a picture of charts for a file: each with its title, its plot and its legend, on the colors of the theme
internal fun picture(panel: ChartPanel, boxes: List<ChartBox>, width: Int, density: Density, measurer: TextMeasurer, title: TextStyle, small: TextStyle, palette: Palette, zone: TimeZone, eva: Boolean = false): ImageBitmap {
    val frame = panel.frame()
    val unit = density.density
    val pad = 12 * unit
    val plotHeight = 260 * unit
    // the legend of a chart flows over lines as wide as the picture
    val legends = boxes.map { box ->
        var x = pad
        var y = 0f
        box.lines.map { line ->
            val sample = line.at(frame.cursor ?: frame.end, frame.period)
            val value = sample?.let { shown(it, line.unit) } ?: ""
            val limit = line.limit
            val over = limit != null && sample != null && sample > limit
            val legend = listOf(panel.titleOf(line), value).filter { it.isNotEmpty() }.joinToString(": ") + (limit?.let { " / " + shown(it, line.unit) } ?: "")
            val text = measurer.measure(legend, if (over) small.copy(color = palette.danger) else small, overflow = TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = (width - 2 * pad - 14 * unit).toInt().coerceAtLeast(1)))
            val wide = 14 * unit + text.size.width
            if (x + wide > width - pad && x > pad) {
                x = pad
                y += text.size.height + 4 * unit
            }
            Placed(text, palette.lineColor(line.colorIndex), Offset(x, y)).also { x += wide + 16 * unit }
        }
    }
    val inset = if (eva) 8 * unit else 0f
    val titles = boxes.map {
        measurer.measure(it.title, title, overflow = TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = (width - 2 * (pad + inset)).toInt().coerceAtLeast(1)))
    }
    val heights = boxes.indices.map { index -> titles[index].size.height + inset + 6 * unit + plotHeight + 6 * unit + (legends[index].maxOfOrNull { it.at.y + it.text.size.height } ?: 0f) + pad }
    val height = (pad + heights.sum()).toInt().coerceAtLeast(1)
    val bitmap = ImageBitmap(width, height)
    CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(bitmap), Size(width.toFloat(), height.toFloat())) {
        drawRect(palette.surface)
        var y = pad
        for ((index, box) in boxes.withIndex()) {
            if (eva) {
                val plate = Size(titles[index].size.width + 2 * inset, titles[index].size.height + inset)
                drawRect(palette.accent, Offset(0f, y), Size(4 * unit, plate.height))
                drawRoundRect(palette.accent.copy(alpha = 0.15f), Offset(pad, y), plate, CornerRadius(6 * unit), style = Stroke(6 * unit))
                drawRoundRect(palette.accent, Offset(pad, y), plate, CornerRadius(6 * unit), style = Stroke(2 * unit))
            }
            drawText(titles[index], topLeft = Offset(pad + inset, y + inset / 2))
            y += titles[index].size.height + inset + 6 * unit
            plot(box.lines.toList(), frame, Rect(pad, y, width - pad, y + plotHeight), measurer, small, palette, zone, eva)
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
