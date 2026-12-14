package com.vasmarfas.networkhelm.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.dp

internal val EvaButton = RectangleShape
internal val EvaPanel = CutCornerShape(topEnd = 10.dp, bottomStart = 10.dp)
internal val EvaEase = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)

internal fun Modifier.evaPanel(palette: Palette, tone: Color = palette.accent, hazard: Boolean = false): Modifier =
    clip(EvaPanel).background(palette.surface).border(1.5.dp, tone, EvaPanel).drawBehind {
        val px = 1.dp.toPx()
        val span = minOf(size.width / 4, 56 * px)
        if (hazard) {
            val height = minOf(6 * px, size.height / 4)
            drawRect(tone, size = Size(size.width, height))
            var x = 0f
            while (x < size.width) {
                drawLine(palette.surface, Offset(x, height), Offset(x + height, 0f), 4 * px)
                x += 12 * px
            }
        } else {
            drawRect(tone, size = Size(span, 3 * px))
        }
        drawRect(tone, Offset(size.width - span, size.height - 3 * px), Size(span, 3 * px))
    }

val EvangelionPalette = Palette(
    workspace = Color(0xFFF1E9DD),
    surface = Color(0xFFFFFDF5),
    raised = Color(0xFFF7EEDF),
    line = Color(0xFF986644),
    text = Color(0xFF221916),
    muted = Color(0xFF564032),
    faint = Color(0xFF685443),
    accent = Color(0xFF913700),
    onAccent = Color(0xFFFFFDF5),
    selection = Color(0xFFFFDFB1),
    badge = Color(0xFFF2DFCA),
    danger = Color(0xFF9D1525),
    success = Color(0xFF005A3F),
    warning = Color(0xFF734B00),
    title = Color(0xFF883300),
    grid = Color(0xFFDCCDBC),
    frame = Color(0xFF965126),
    inverse = Color(0xFF2B1911),
    onInverse = Color(0xFFFFF1D8),
    series = listOf(0xFF913700, 0xFF005A3F, 0xFF004E8E, 0xFF9D1525, 0xFF594490, 0xFF005C65, 0xFF834369, 0xFF734B00).map { Color(it) },
    selectionEdge = Color(0xFF913700),
)

val EvangelionDarkPalette = Palette(
    workspace = Color(0xFF0A0708),
    surface = Color(0xFF100D0E),
    raised = Color(0xFF1D1514),
    line = Color(0xFFB97C44),
    text = Color(0xFFFFF1DE),
    muted = Color(0xFFE7C6A7),
    faint = Color(0xFFCAA889),
    accent = Color(0xFFFF9C37),
    onAccent = Color(0xFF160C06),
    selection = Color(0xFF391E0C),
    badge = Color(0xFF2D1D15),
    danger = Color(0xFFFF7E6E),
    success = Color(0xFF64EFA9),
    warning = Color(0xFFFFDB65),
    title = Color(0xFFF9912C),
    grid = Color(0xFF442B20),
    frame = Color(0xFFD57931),
    inverse = Color(0xFFFFE0AD),
    onInverse = Color(0xFF251305),
    series = listOf(0xFFFF9C37, 0xFF64EFA9, 0xFF6EBBFF, 0xFFFF7E6E, 0xFFC3A1FF, 0xFF4CE3DF, 0xFFFF96C8, 0xFFFFDB65).map { Color(it) },
    selectionEdge = Color(0xFFFF9C37),
)

val Evangelion = ThemeFile(
    "Evangelion", EvangelionPalette, EvangelionDarkPalette,
    metrics = Metrics(control = 28.dp, title = 30.dp, radius = 0.dp),
    evangelion = true,
)
