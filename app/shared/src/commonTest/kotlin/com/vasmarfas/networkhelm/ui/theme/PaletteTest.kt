package com.vasmarfas.networkhelm.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.vasmarfas.networkhelm.ui.chart.Ring
import com.vasmarfas.networkhelm.ui.chart.Series
import com.vasmarfas.networkhelm.ui.chart.chartGrid
import com.vasmarfas.networkhelm.ui.chart.lineColor
import com.vasmarfas.networkhelm.ui.kit.tabTextColor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PaletteTest {

    private val looks = mapOf(
        "Modern light" to LightPalette, "Modern dark" to DarkPalette, "Legacy light" to LegacyPalette, "Legacy dark" to LegacyDarkPalette,
        "Material light" to MaterialPalette, "Material dark" to MaterialDarkPalette,
        "Evangelion light" to EvangelionPalette, "Evangelion dark" to EvangelionDarkPalette,
    )

    @Test
    fun plainTextReadsOnEveryGroundOfEveryLook() {
        val low = looks.flatMap { (name, p) ->
            listOf(p.surface, p.raised, p.selection, p.badge, p.panel).flatMap { ground -> listOf(p.text, p.muted).map { Triple(name, it, ground) } }
        }.filter { (_, fore, back) -> contrast(fore, back) < 4.5f }
        assertTrue(low.isEmpty(), "too little contrast: ${low.map { (name, fore, back) -> "$name ${fore.hex()} on ${back.hex()}" }}")
    }

    @Test
    fun theColoursOfStatesReadOnFieldsFacesAndBadges() {
        val low = looks.flatMap { (name, p) ->
            listOf(p.surface, p.raised, p.badge).flatMap { ground -> listOf(p.accent, p.danger, p.success, p.warning).map { Triple(name, it, ground) } }
        }.filter { (_, fore, back) -> contrast(fore, back) < 4.5f }
        assertTrue(low.isEmpty(), "too little contrast: ${low.map { (name, fore, back) -> "$name ${fore.hex()} on ${back.hex()}" }}")
    }

    @Test
    fun whatIsWrittenOnAFilledShapeReadsInEveryLook() {
        for ((name, p) in looks) for (fill in listOf(p.accent, p.danger, p.success, p.warning)) {
            assertTrue(contrast(p.on(fill), fill) >= 4.5f, "$name ${p.on(fill).hex()} on ${fill.hex()}")
        }
    }

    @Test
    fun theTitleOfAWindowReadsInEveryLook() {
        for ((name, p) in looks) {
            val title = p.title ?: p.accent
            val text = if (p == MaterialPalette || p == MaterialDarkPalette) p.text else p.onAccent
            assertTrue(contrast(text, title) >= 4.5f, "$name ${text.hex()} on ${title.hex()}")
        }
    }

    @Test
    fun aThemeOfItsOwnKeepsItsColourOnAFillThatReads() {
        assertEquals(LightPalette.onAccent, LightPalette.on(LightPalette.accent))
        assertEquals(Color.Black, DarkPalette.copy(accent = Color(0xFFFFD54F)).on(Color(0xFFFFD54F)))
        assertEquals(Color.White, DarkPalette.copy(onAccent = Color.Black).on(Color(0xFF1B3A56)))
    }

    @Test
    fun evangelionKeepsFadedRowsAlertsAndChartsReadableInBothLooks() {
        readable(Evangelion, EvangelionPalette, EvangelionDarkPalette)
        for (p in listOf(EvangelionPalette, EvangelionDarkPalette)) {
            for (background in listOf(p.surface, p.raised, p.selection, p.badge, p.workspace)) {
                assertTrue(contrast(p.line, background) >= 3f)
                assertTrue(contrast(assertNotNull(p.frame), background) >= 3f)
                val pressed = p.accent.copy(alpha = 0.12f).compositeOver(background)
                for (foreground in listOf(p.faint, p.accent, p.danger, p.warning, p.success)) {
                    assertTrue(contrast(foreground, pressed) >= 4.5f, "${foreground.hex()} on ${pressed.hex()}")
                }
            }
            assertEquals(p.accent, p.lineColor(0))
            assertEquals(p.success, p.lineColor(1))
            assertEquals(p.danger, p.lineColor(3))
        }
    }

    private fun readable(theme: ThemeFile, light: Palette, night: Palette) {
        val rx = Series("Rx", Palette::accent, Ring(60))
        rx.ring.add(12.0)
        for (dark in listOf(false, true)) {
            val p = theme.palette(theme.isDark(null, system = dark))
            assertEquals(if (dark) night else light, p)
            assertEquals(p.accent, rx.color(p))
            assertEquals(12.0, rx.ring.last())
            val texts = listOf(p.text, p.muted, p.faint, p.accent, p.danger, p.success, p.warning)
            for (background in listOf(p.surface, p.raised, p.selection, p.badge, p.panel, p.workspace)) {
                for (foreground in texts) {
                    assertTrue(contrast(foreground, background) >= 4.5f, "${foreground.hex()} on ${background.hex()}")
                }
                assertTrue(contrast(p.text, background) >= 7f)
                assertTrue(contrast(assertNotNull(p.selectionEdge), background) >= 3f)
            }
            val colors = (0..7).map { p.lineColor(it) }
            assertEquals(8, colors.distinct().size)
            assertEquals(colors.first(), p.lineColor(8))
            for (color in colors + listOf(p.accent, p.danger, p.warning, p.success)) {
                for (background in listOf(p.surface, p.raised, p.chartGrid)) {
                    assertTrue(contrast(color, background) >= 3f, "${color.hex()} on ${background.hex()}")
                }
            }
            assertTrue(contrast(p.line, p.surface) >= 3f)
            assertTrue(contrast(p.line, p.raised) >= 3f)
            assertTrue(contrast(p.onSnack, p.snack) >= 4.5f)
        }
    }

    @Test
    fun theDarkLookOfLegacyKeepsItsTextAndItsColoursReadable() {
        val p = LegacyDarkPalette
        val minimums = mapOf(
            "text on fields" to Triple(p.text, p.surface, 7f),
            "text on faces" to Triple(p.text, p.raised, 7f),
            "text on the chosen" to Triple(p.text, p.selection, 4.5f),
            "muted on faces" to Triple(p.muted, p.raised, 4.5f),
            "muted on fields" to Triple(p.muted, p.surface, 4.5f),
            "faint on fields" to Triple(p.faint, p.surface, 4.5f),
            "faint on faces" to Triple(p.faint, p.raised, 3.5f),
            "links on faces" to Triple(p.accent, p.raised, 4.5f),
            "links on fields" to Triple(p.accent, p.surface, 4.5f),
            "errors on fields" to Triple(p.danger, p.surface, 4.5f),
            "errors on faces" to Triple(p.danger, p.raised, 4f),
            "success on fields" to Triple(p.success, p.surface, 4.5f),
            "warnings on fields" to Triple(p.warning, p.surface, 4.5f),
            "the active title" to Triple(p.onAccent, p.title ?: p.accent, 4.5f),
            "the inactive title" to Triple(p.onAccent, p.inactiveTitle ?: p.raised, 4.5f),
            "the band of the menu" to Triple(p.onAccent, p.band ?: p.accent, 4.5f),
            "the frame of a window on the workspace" to Triple(p.frame ?: p.line, p.workspace, 4.5f),
            "the edge of a control on its face" to Triple(p.line, p.raised, 2.5f),
        )
        val low = minimums.filter { (_, pair) -> contrast(pair.first, pair.second) < pair.third }.keys
        assertTrue(low.isEmpty(), "too little contrast: $low")
    }

    @Test
    fun theLitEdgeIsLighterThanTheFaceAndTheShadedOneDarkerInBothLooksOfLegacy() {
        for (p in listOf(LegacyPalette, LegacyDarkPalette)) {
            assertTrue(p.lit.luminance() > p.raised.luminance())
            assertTrue(p.shaded.luminance() < p.raised.luminance())
        }
    }

    @Test
    fun aThemeThatDoesNotFollowTheSystemIsLightUntilTheSettingsAskForDark() {
        assertFalse(Legacy.isDark(null, system = true))
        assertTrue(Legacy.isDark(true, system = false))
        assertFalse(Legacy.isDark(false, system = true))
        assertTrue(Modern.isDark(null, system = true))
        assertFalse(Modern.isDark(null, system = false))
        assertFalse(Modern.isDark(false, system = true))
        assertEquals(LegacyPalette, Legacy.palette(false))
        assertEquals(LegacyDarkPalette, Legacy.palette(true))
    }

    @Test
    fun theTextOfTabsInTheTitleReadsInEveryLook() {
        for (theme in BundledThemes) for (dark in listOf(false, true)) {
            val palette = theme.palette(dark)
            val label = "${theme.name} dark=$dark"
            val barActive = tabTextColor(palette, active = true, classic = theme.classic, material = theme.material, boxed = false, inTitle = false, background = palette.raised)
            val barInactiveGround = if (theme.classic) palette.tab ?: palette.raised else palette.raised
            val barInactive = tabTextColor(palette, active = false, classic = theme.classic, material = theme.material, boxed = false, inTitle = false, background = barInactiveGround)
            assertTrue(contrast(barActive, palette.raised) >= 4.5f, "$label bar active ${barActive.hex()} on ${palette.raised.hex()}")
            assertTrue(contrast(barInactive, barInactiveGround) >= 4.5f, "$label bar inactive ${barInactive.hex()} on ${barInactiveGround.hex()}")
            if (!theme.classic) {
                val windowActive = tabTextColor(palette, active = true, classic = false, material = theme.material, boxed = true, inTitle = true, background = palette.raised)
                val windowInactive = tabTextColor(palette, active = false, classic = false, material = theme.material, boxed = true, inTitle = true, background = palette.surface)
                assertEquals(palette.text, windowActive, "$label window active")
                assertEquals(palette.muted, windowInactive, "$label window inactive")
                assertTrue(contrast(windowActive, palette.raised) >= 4.5f, "$label window active")
                assertTrue(contrast(windowInactive, palette.surface) >= 4.5f, "$label window inactive")
            }
        }
        val darkAccent = MaterialDarkPalette.copy(accent = Color(0xFF1A1E24))
        val fallback = tabTextColor(darkAccent, active = true, classic = false, material = true, boxed = false, inTitle = false, background = darkAccent.raised)
        assertEquals(darkAccent.text, fallback)
        assertTrue(contrast(fallback, darkAccent.raised) >= 4.5f)
    }
}
