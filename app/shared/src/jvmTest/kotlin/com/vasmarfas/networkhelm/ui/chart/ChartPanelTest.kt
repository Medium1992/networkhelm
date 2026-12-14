package com.vasmarfas.networkhelm.ui.chart

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.demo.demoHosts
import com.vasmarfas.networkhelm.demo.demoRouter
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.packs.bundledPacks
import com.vasmarfas.networkhelm.ui.files.FileExchange
import com.vasmarfas.networkhelm.ui.files.LocalFile
import com.vasmarfas.networkhelm.ui.files.LocalFileExchange
import com.vasmarfas.networkhelm.ui.kit.LocalCompact
import com.vasmarfas.networkhelm.ui.kit.LocalTouchScreen
import com.vasmarfas.networkhelm.ui.main.MainScreen
import com.vasmarfas.networkhelm.ui.main.RouterTab
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import com.vasmarfas.networkhelm.ui.theme.Evangelion
import com.vasmarfas.networkhelm.ui.theme.EvangelionPalette
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.chart_png
import networkhelm.app.shared.generated.resources.form_apply
import networkhelm.app.shared.generated.resources.list_paused
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalTestApi::class)
class ChartPanelTest {

    private fun SkikoComposeUiTest.picture(name: String) {
        val directory = File("build/screenshots").also { it.mkdirs() }
        ImageIO.write(captureToImage().toAwtImage(), "png", File(directory, "$name.png"))
    }

    private fun ChartLine.known() = values(samples.data).take(samples.data.size).count { !it.isNaN() }

    @Test
    fun aPanelOfTheDemoRouterFollowsLiveValuesExportsThemAndOpensAgainFromATemplate() = runDesktopComposeUiTest(1200, 800) {
        Locale.setDefault(Locale.ENGLISH)
        val demo = assertNotNull(demoRouter(demoHosts.getValue(Platform.RouterOs)))
        val storage = MemoryStorage()
        val tab = RouterTab(demo, "demo-ros", bundledPacks().values, storage, TableLayouts(storage))
        val saved = HashMap<String, ByteArray>()
        val exchange = object : FileExchange {
            override suspend fun pick() = emptyList<LocalFile>()

            override suspend fun save(name: String, bytes: ByteArray): Boolean {
                saved[name] = bytes
                return true
            }
        }
        val charts = tab.charts
        val panel = charts.openPanel(
            "Charts",
            listOf(
                charts.lines(listOf(Probe("system/resource", "cpu-load", "CPU Load", id = "", unit = PERCENT))),
                charts.lines(listOf(Probe("system/resource", "free-memory", "Free Memory", id = "", unit = BYTES))),
                charts.lines(listOf(Probe("interface", "tx-byte", "Tx Byte", key = "name", name = "ether1", unit = BYTES), Probe("interface", "rx-byte", "Rx Byte", key = "name", name = "ether1", unit = BYTES))),
                charts.lines(listOf(Probe("interface", "rx-bits-per-second", "Rx", name = "ether1", monitor = "interface/monitor-traffic", argument = "interface", unit = BITS))),
            ),
        )
        setContent { CompositionLocalProvider(LocalFileExchange provides exchange) { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } } }
        waitUntil(timeoutMillis = 20_000) { panel.lines.all { it.known() >= 3 } }
        assertTrue(panel.lines.none { it.probe.unresolved || it.missing || it.problem != null })
        val sent = panel.lines.first { it.probe.property == "tx-byte" }
        assertTrue(sent.values(sent.samples.data).take(sent.samples.data.size).any { it > 0 })
        assertEquals(4, onAllNodes(hasTestTag("chart-card")).fetchSemanticsNodes().size)
        assertEquals(5, onAllNodes(hasTestTag("chart-line")).fetchSemanticsNodes().size)
        picture("chart-panel")

        onNodeWithTag("chart-export").performClick()
        onNodeWithText("Picture (PNG)").performClick()
        waitUntil(timeoutMillis = 5_000) { "Charts.png" in saved }
        assertEquals(listOf(0x89, 0x50, 0x4E, 0x47), saved.getValue("Charts.png").take(4).map { it.toInt() and 0xFF })
        onNodeWithTag("chart-export").performClick()
        onNodeWithText("Table (CSV)").performClick()
        waitUntil(timeoutMillis = 5_000) { "Charts.csv" in saved }
        val table = saved.getValue("Charts.csv").decodeToString().lines()
        assertEquals("time,CPU Load (%),Free Memory (B),ether1 Tx Byte (B/s),ether1 Rx Byte (B/s),ether1 Rx (bps)", table.first())
        assertTrue(table.size > 4)

        sent.stepped = true
        sent.dots = true
        sent.limit = 2000.0
        onNodeWithTag("chart-templates").performClick()
        onNodeWithText("Save as template").performClick()
        onNodeWithTag("chart-template-name").assertExists()
        onNodeWithText("Save as template").performClick()
        waitUntil(timeoutMillis = 5_000) { charts.templates.isNotEmpty() }
        onNodeWithTag("charts").performClick()
        onNodeWithTag("chart-template").performClick()
        val copy = charts.panels.values.single { it !== panel }
        waitUntil(timeoutMillis = 20_000) { copy.lines.size == 5 && copy.lines.all { it.known() >= 1 } }
        assertEquals(panel.lines.map { it.probe }, copy.lines.map { it.probe })
        assertEquals(4, copy.charts.size)
        val pair = copy.charts.single { it.lines.size == 2 }
        val first = pair.lines.first()
        assertTrue(first.stepped && first.dots)
        assertEquals(2000.0, first.limit)
        first.rate = !first.rate
        assertNull(first.limit)
        val other = copy.charts.first()
        copy.move(first, pair, other)
        copy.move(first, other, pair)
        assertEquals(setOf(0, 1), pair.lines.map { it.colorIndex }.toSet())
        charts.closeAll()
    }

    @Test
    fun evaPictureUsesTheActivePaletteAndKeepsTheTimeGrid() = runDesktopComposeUiTest(1200, 600) {
        val demo = assertNotNull(demoRouter(demoHosts.getValue(Platform.RouterOs)))
        val storage = MemoryStorage()
        val charts = RouterTab(demo, "demo-ros", bundledPacks().values, storage, TableLayouts(storage)).charts
        val lines = charts.lines(listOf(Probe("system/resource", "cpu-load", "CPU", id = "", unit = PERCENT)))
        val panel = charts.openPanel("CPU", listOf(lines))
        val end = panel.clock
        panel.paused = end
        repeat(60) { index ->
            val stamp = end - (60 - index) * 1000L
            val load = 15.0 + index * 7 % 13 + if (index in 20..32) 48.0 else 0.0
            lines.single().samples.add(stamp, load, stamp)
        }
        var saved: ByteArray? = null
        var export = ""
        val exchange = object : FileExchange {
            override suspend fun pick() = emptyList<LocalFile>()

            override suspend fun save(name: String, bytes: ByteArray): Boolean {
                saved = bytes
                return true
            }
        }
        try {
            setContent {
                CompositionLocalProvider(LocalFileExchange provides exchange) {
                    NetworkHelmTheme(Evangelion, dark = false) {
                        export = stringResource(Res.string.chart_png)
                        ChartPanelView(charts, panel)
                    }
                }
            }
            waitForIdle()
            onNodeWithTag("chart-plot").assertExists()
            picture("chart-eva")
            onNodeWithTag("chart-export").performClick()
            onNodeWithText(export).performClick()
            waitUntil(timeoutMillis = 5_000) { saved != null }
            val image = ImageIO.read(assertNotNull(saved).inputStream())
            ImageIO.write(image, "png", File("build/screenshots/chart-eva-export.png"))
            val palette = EvangelionPalette
            assertEquals(palette.surface.toArgb(), image.getRGB(0, 0))
            assertTrue((0 until image.height).any { image.getRGB(1, it) == palette.accent.toArgb() })
            assertTrue((0 until image.width).count { image.getRGB(it, image.height / 3) == palette.workspace.toArgb() } > image.width / 2)
        } finally {
            charts.closeAll()
        }
    }

    @Test
    fun evaMonitorShowsTheLimitAndKeepsTheTraceWhenTheCursorMoves() = runDesktopComposeUiTest(900, 520) {
        val demo = assertNotNull(demoRouter(demoHosts.getValue(Platform.RouterOs)))
        val storage = MemoryStorage()
        val charts = RouterTab(demo, "demo-ros", bundledPacks().values, storage, TableLayouts(storage)).charts
        val lines = charts.lines(listOf(Probe("system/resource", "cpu-load", "CPU", id = "", unit = PERCENT)))
        val panel = charts.openPanel("CPU", listOf(lines))
        val end = panel.clock
        panel.paused = end
        val line = lines.single()
        for (index in 0..30) {
            val stamp = end - (30 - index) * 2000L
            line.samples.add(stamp, 16.0 + index * 3 % 16 + if (index in 9..16 || index > 26) 60 else 0, stamp)
        }
        var apply = ""
        var paused = ""
        try {
            setContent {
                NetworkHelmTheme(Evangelion, dark = true) {
                    apply = stringResource(Res.string.form_apply)
                    paused = stringResource(Res.string.list_paused).uppercase()
                    ChartPanelView(charts, panel)
                }
            }
            onNodeWithTag("chart-line").performMouseInput { click() }
            onNodeWithTag("chart-steps").performClick()
            onNodeWithTag("chart-line").performMouseInput { click() }
            onNodeWithTag("chart-dots").performClick()
            onNodeWithTag("chart-line").performMouseInput { click() }
            onNodeWithTag("chart-limit").performClick()
            onNodeWithTag("chart-limit-text").performTextReplacement("55,5 %")
            onNodeWithText(apply).performClick()
            waitForIdle()
            assertTrue(line.stepped && line.dots)
            assertEquals(55.5, line.limit)
            onNodeWithTag("chart-status").assertExists()
            val layout = PlotLayout()
            val frame = panel.frame()
            val first = layout.prepare(lines, frame)
            assertSame(first, layout.prepare(lines, Frame(frame.start, frame.end, frame.period, end - 40_000L, frame.marks)))
            onNodeWithTag("chart-plot").performMouseInput { moveTo(center) }
            waitForIdle()
            val high = assertNotNull(line.at(assertNotNull(panel.cursor), panel.period))
            assertTrue(high > 55.5)
            onNodeWithTag("chart-status").assertTextContains(shown(high, line.unit), substring = true)
            picture("chart-eva-monitor")
            onNodeWithTag("chart-plot").performMouseInput { moveTo(Offset(centerX * 1.4f, centerY)) }
            waitForIdle()
            assertTrue(assertNotNull(line.at(assertNotNull(panel.cursor), panel.period)) < 55.5)
            onNodeWithTag("chart-status").assertTextEquals(paused)
            picture("chart-eva-cursor")
            line.limit = 95.0
            assertEquals(95.0, layout.prepare(lines, panel.frame()).single().high)
        } finally {
            charts.closeAll()
        }
    }

    @Test
    fun chartLimitsUseTheUnitOfTheLine() {
        assertEquals(4_000_000.0, chartLimit("4 Mbps", BITS))
        assertEquals(1536.0, chartLimit("1,5 KiB", BYTES))
        assertEquals(500.0, chartLimit("0.5s", MILLIS))
        assertEquals(-12.5, chartLimit("-12,5", "C"))
        assertNull(chartLimit("1 GiB", BITS))
        assertNull(chartLimit("NaN", ""))
        assertNull(chartLimit("Infinity", ""))
    }

    @Test
    fun backFromAChartReturnsToTheTrafficTabOnAPhone() = runDesktopComposeUiTest(400, 800) {
        Locale.setDefault(Locale.ENGLISH)
        val demo = assertNotNull(demoRouter(demoHosts.getValue(Platform.RouterOs)))
        val storage = MemoryStorage()
        val tab = RouterTab(demo, "demo-ros", bundledPacks().values, storage, TableLayouts(storage))
        tab.openItem("Interface", MenuPath.parse("interface/ethernet"), "*1", "ether1")
        setContent {
            NetworkHelmTheme(dark = true) {
                CompositionLocalProvider(LocalCompact provides true, LocalTouchScreen provides true) { MainScreen(tab, onDisconnect = {}) }
            }
        }
        try {
            waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Traffic")).fetchSemanticsNodes().isNotEmpty() }
            onAllNodes(hasText("Traffic")).onLast().performScrollTo().performClick()
            picture("chart-traffic-phone")
            waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Tx/Rx")).fetchSemanticsNodes().isNotEmpty() }
            onAllNodes(hasTestTag("chart-button")).onFirst().performClick()
            onNodeWithTag("chart-open").performClick()
            waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("chart-plot")).fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("back").performClick()
            picture("chart-traffic-back")
            waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Tx/Rx")).fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("chart-plot").assertDoesNotExist()
        } finally {
            tab.charts.closeAll()
        }
    }

    @Test
    fun aNumberOfAFormOpensAPanelWithItsLines() = runDesktopComposeUiTest(1200, 800) {
        Locale.setDefault(Locale.ENGLISH)
        val demo = assertNotNull(demoRouter(demoHosts.getValue(Platform.RouterOs)))
        val storage = MemoryStorage()
        val tab = RouterTab(demo, "demo-ros", bundledPacks().values, storage, TableLayouts(storage))
        tab.openItem("Interface <ether1>", MenuPath.parse("interface"), "*1", "ether1")
        setContent { CompositionLocalProvider(LocalTouchScreen provides true) { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("chart-button")).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasTestTag("chart-button")).onFirst().performClick()
        onNodeWithTag("chart-open").performClick()
        val lines = tab.charts.panels.values.single().lines
        assertTrue(lines.isNotEmpty())
        waitUntil(timeoutMillis = 10_000) { lines.all { it.known() >= 2 } }
        picture("chart-from-form")
        tab.charts.closeAll()
    }
}
