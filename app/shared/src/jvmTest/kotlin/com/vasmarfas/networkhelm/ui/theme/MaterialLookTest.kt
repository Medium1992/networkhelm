package com.vasmarfas.networkhelm.ui.theme

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.vasmarfas.networkhelm.App
import com.vasmarfas.networkhelm.FakeRouter
import com.vasmarfas.networkhelm.Shell
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.transport.MemoryTrustStore
import com.vasmarfas.networkhelm.ui.kit.LiveSwitch
import com.vasmarfas.networkhelm.ui.kit.TabStrip
import com.vasmarfas.networkhelm.ui.kit.Toggle
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class MaterialLookTest {

    private fun SkikoComposeUiTest.picture(name: String) {
        val directory = File("build/screenshots").also { it.mkdirs() }
        ImageIO.write(captureToImage().toAwtImage(), "png", File(directory, "$name.png"))
    }

    @Test
    fun allPresetColoursMatchTheTonalScheme() {
        for ((accent, _) in AccentPresets) for (dark in listOf(false, true)) {
            assertEquals(tonalPalette(accent, dark), materialPalette(accent, dark))
        }
    }

    @Test
    fun onlyTheMaterialThemeTurnsTheMaterialDrawingOn() = runDesktopComposeUiTest(200, 100) {
        val seen = mutableMapOf<String, Boolean>()
        setContent {
            for (theme in BundledThemes) NetworkHelmTheme(theme, dark = false) { seen[theme.name] = Theme.material }
        }
        waitForIdle()
        assertEquals(mapOf("Modern" to false, "Legacy" to false, "Material" to true, "Evangelion" to false), seen)
    }

    @Test
    fun theEvangelionLookFollowsTheThemeSettingAndNotItsColoursOrName() = runDesktopComposeUiTest(200, 100) {
        val themes = listOf(Evangelion, Evangelion.copy(name = "Mine", dark = Modern.dark), Modern.copy(name = Evangelion.name), Modern.copy(dark = Evangelion.dark))
        val seen = arrayOfNulls<Boolean>(themes.size)
        setContent {
            for ((index, theme) in themes.withIndex()) NetworkHelmTheme(theme, dark = true) { seen[index] = evangelionActive() }
        }
        waitForIdle()
        assertEquals(listOf(true, true, false, false), seen.toList())
    }

    @Test
    fun evaShowsLiveAndPauseWithoutMovingTheSettingsSwitch() = runDesktopComposeUiTest(460, 162) {
        val live = mutableStateOf(true)
        setContent {
            NetworkHelmTheme(Evangelion, dark = true) {
                Column {
                    Toggle(live.value, "Monitor", "Traffic history", "monitor") { live.value = it }
                    LiveSwitch(live.value, Modifier.testTag("live")) { live.value = it }
                }
            }
        }
        val place = onNodeWithTag("monitor").fetchSemanticsNode().boundsInRoot
        assertTrue(place.left > onNodeWithText("Monitor").fetchSemanticsNode().boundsInRoot.right)
        val switch = onNodeWithTag("live")
        switch.assertIsOn()
        picture("eva-live")
        switch.performClick().assertIsOff()
        onNodeWithTag("monitor").assertIsOff()
        assertEquals(place, onNodeWithTag("monitor").fetchSemanticsNode().boundsInRoot)
        picture("eva-paused")
    }

    @Test
    fun evaSwitchKeepsItsValueWhenTheTabAndPaletteChange() = runDesktopComposeUiTest(460, 180) {
        val tab = mutableStateOf(0)
        val traffic = mutableStateOf(false)
        setContent {
            NetworkHelmTheme(Evangelion, dark = tab.value == 1) {
                Column {
                    TabStrip(listOf("Light", "Dark"), tab.value, { tab.value = it })
                    Toggle(traffic.value, "Traffic", null, "traffic") { traffic.value = it }
                    Toggle(true, "Monitor", null, "monitor", enabled = false) { error("Disabled") }
                }
            }
        }
        val signal = onNodeWithTag("traffic")
        assertEquals(Role.Switch, signal.fetchSemanticsNode().config[SemanticsProperties.Role])
        signal.assertIsOff().performClick()
        signal.assertIsOn()
        onNodeWithText("Dark").performClick()
        waitForIdle()
        assertEquals(1, tab.value)
        onNodeWithTag("monitor").assertIsOn().assertIsNotEnabled()
        signal.assertIsOn().performClick()
        signal.assertIsOff()
    }

    private fun SkikoComposeUiTest.shellIn(theme: ThemeFile, dark: Boolean, shots: String) {
        Locale.setDefault(Locale.ENGLISH)
        fun directory(path: String, vararg children: String) = path to MenuSchema(MenuPath.parse(path), NodeKind.Directory, children.toList(), emptyList(), emptyList())
        val addresses = listOf(Item("*1", mapOf("address" to "192.0.2.1/24", "network" to "192.0.2.0", "interface" to "ether1")))
        val router = FakeRouter(mapOf("ip/address" to addresses), schemas = mapOf(directory("", "interface", "ip"), directory("ip", "address", "arp")))
        val shell = Shell(Services(MemoryStorage(), MemoryTrustStore(), neighbors = null), TestScope())
        runBlocking { shell.settings.change { it.copy(theme = theme.name, dark = dark) } }
        shell.add(router, "192.0.2.1")
        setContent { App(shell) }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("IP")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("IP").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Addresses")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Addresses").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("192.0.2.1/24", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        picture("$shots-list")
        shell.routers.first().openItem("Address", MenuPath.parse("ip/address"), "*1")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("OK")).fetchSemanticsNodes().isNotEmpty() }
        picture("$shots-dialog")
        onNodeWithText("IP").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("ARP")).fetchSemanticsNodes().isNotEmpty() }
        picture("$shots-main")
    }

    @Test
    fun theShellWearsTheLightLookOfMaterial() = runDesktopComposeUiTest(1100, 700) { shellIn(Material, false, "material") }

    @Test
    fun theShellWearsTheDarkLookOfMaterial() = runDesktopComposeUiTest(1100, 700) { shellIn(Material, true, "material-dark") }

    @Test
    fun theShellWearsTheLightLookOfEvangelion() = runDesktopComposeUiTest(1100, 700) { shellIn(Evangelion, false, "evangelion") }

    @Test
    fun theShellWearsTheDarkLookOfEvangelion() = runDesktopComposeUiTest(1100, 700) { shellIn(Evangelion, true, "evangelion-dark") }
}
