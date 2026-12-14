package com.vasmarfas.networkhelm.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Funnel
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Minus
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.RefreshCw
import com.vasmarfas.networkhelm.ui.theme.Legacy
import com.vasmarfas.networkhelm.ui.theme.Modern
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import com.vasmarfas.networkhelm.ui.theme.Theme
import com.vasmarfas.networkhelm.ui.theme.contrast
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ControlRolesTest {
    @Test
    fun tabsHaveAnAccentCapAndCommandsHaveClosedEdges() = runDesktopComposeUiTest(580, 436) {
        val looks = listOf(Modern to false, Modern to true, Legacy to false, Legacy to true)
        var selected by mutableIntStateOf(0)
        val tabs = listOf("Interfaces", "Ethernet", "VLAN", "Bridge", "Bonding")
        setContent {
            Column(Modifier.fillMaxSize()) {
                for ((index, look) in looks.withIndex()) {
                    NetworkHelmTheme(look.first, dark = look.second) {
                        val palette = Theme.palette
                        Column(Modifier.weight(1f).fillMaxWidth().background(palette.raised).padding(horizontal = 8.dp, vertical = 4.dp)) {
                            TabStrip(tabs, selected, { selected = it }, Modifier.fillMaxWidth().testTag("tabs-$index"), under = palette.surface)
                            Row(
                                Modifier.fillMaxWidth().background(palette.surface).padding(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                ToolbarButton("Add", Lucide.Plus, {}, Modifier.testTag("add-$index"))
                                ToolbarButton("Remove", Lucide.Minus, {}, enabled = false)
                                ToolbarButton("Refresh", Lucide.RefreshCw, {})
                                IconButton(Lucide.Funnel, "Filter", {}, active = true)
                            }
                            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End)) {
                                Button("OK", {}, primary = true)
                                Button("Cancel", {})
                                Button("Apply", {}, enabled = false)
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()
        val image = captureToImage().toAwtImage()
        val directory = File("build/screenshots").also { it.mkdirs() }
        ImageIO.write(image, "png", File(directory, "controls-modern-classic.png"))
        for ((index, look) in looks.withIndex()) {
            val (theme, dark) = look
            val palette = theme.palette(dark)
            val strip = onNodeWithTag("tabs-$index").fetchSemanticsNode().boundsInRoot
            val button = onNodeWithTag("add-$index").fetchSemanticsNode().boundsInRoot
            assertEquals(theme.metrics.toolbar.value, strip.height)
            val x = strip.left.toInt() + 16
            assertTrue((0..6).any { image.getRGB(x, strip.top.toInt() + it) == palette.accent.toArgb() })
            val edge = if (theme.classic) palette.line else palette.faint
            val middle = button.center.x.toInt()
            assertTrue((0..2).any { image.getRGB(middle, button.top.toInt() + it) == edge.toArgb() })
            assertTrue((1..3).any { image.getRGB(middle, button.bottom.toInt() - it) == edge.toArgb() })
            val ground = if (theme.classic) palette.raised else palette.selection
            val text = tabTextColor(palette, true, theme.classic, false, !theme.classic, false, ground)
            assertTrue(contrast(text, ground) >= 4.5f)
        }
        onAllNodesWithText("Ethernet")[0].performClick()
        for (index in looks.indices) onAllNodesWithText("Ethernet")[index].assertIsSelected()
    }
}
