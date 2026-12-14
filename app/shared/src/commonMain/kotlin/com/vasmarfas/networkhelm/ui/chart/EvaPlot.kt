package com.vasmarfas.networkhelm.ui.chart

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.vasmarfas.networkhelm.ui.theme.Palette

internal fun rulerLevels(height: Float, lineHeight: Int, wanted: Int): Int =
    (height / (lineHeight + 3)).toInt().coerceIn(1, wanted)

internal fun DrawScope.telemetryGrid(palette: Palette, area: Rect, levels: Int, divisions: Int = 8) {
    if (area.isEmpty) return
    val unit = 1.dp.toPx()
    val amber = palette.accent
    val mint = palette.success
    val bars = if (area.width < 120 * unit) 2 else divisions / 2
    val step = area.height / levels
    val radius = minOf(3 * unit, step / 5, area.width / bars / 10)
    drawRect(palette.workspace, area.topLeft, area.size)
    val start = area.left + minOf(6 * unit, area.width / 16)
    val width = area.right - start
    val beams = Path()
    for (column in 0..bars) {
        val x = start + width * column / bars
        beams.moveTo(x, area.top)
        beams.lineTo(x, area.bottom)
    }
    drawPath(beams, mint.copy(alpha = 0.13f), style = Stroke(5 * unit))
    drawPath(beams, mint.copy(alpha = 0.78f), style = Stroke(1.3f * unit))
    val crosses = Path()
    for (column in 0 until bars * 2) {
        val x = start + width * (column + 0.5f) / (bars * 2)
        for (row in 0..levels) {
            val y = area.top + row * step
            crosses.moveTo(x - radius, y)
            crosses.lineTo(x + radius, y)
            crosses.moveTo(x, y - radius)
            crosses.lineTo(x, y + radius)
        }
    }
    drawPath(crosses, mint.copy(alpha = 0.87f), style = Stroke(unit))
    val ruler = Path().apply {
        moveTo(area.left, area.top)
        lineTo(area.left, area.bottom)
        lineTo(area.right, area.bottom)
    }
    drawPath(ruler, amber.copy(alpha = 0.16f), style = Stroke(7 * unit))
    drawPath(ruler, amber, style = Stroke(1.8f * unit))
    val subdivisions = if (step >= 20 * unit) 5 else 2
    for (index in 0..levels * subdivisions) {
        val y = area.top + index * step / subdivisions
        val tick = if (index % subdivisions == 0) 5 * unit else 2 * unit
        val end = if (area.left >= tick) area.left - tick else area.left + tick
        drawLine(amber, Offset(area.left, y), Offset(end, y), unit)
    }
}

internal fun DrawScope.litTrace(path: Path, color: Color) {
    drawPath(path, color.copy(alpha = 0.06f), style = Stroke(9.dp.toPx(), join = StrokeJoin.Round))
    drawPath(path, color.copy(alpha = 0.16f), style = Stroke(5.dp.toPx(), join = StrokeJoin.Round))
    drawPath(path, color, style = Stroke(1.8.dp.toPx(), join = StrokeJoin.Round))
}
