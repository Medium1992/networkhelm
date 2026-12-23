package com.vasmarfas.networkhelm.ui.main

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.demo.demoHosts
import com.vasmarfas.networkhelm.demo.demoRouter
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.packs.MenuEntry
import com.vasmarfas.networkhelm.packs.bundledPacks
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

// the tracked connections of the demo host; pictures of the windows go to build/screenshots, to look at
@OptIn(ExperimentalTestApi::class)
class LinuxFirewallWindowsTest {

    private fun SkikoComposeUiTest.picture(name: String) {
        val directory = File("build/screenshots").also { it.mkdirs() }
        ImageIO.write(captureToImage().toAwtImage(), "png", File(directory, "$name.png"))
    }

    private fun SkikoComposeUiTest.shown(text: String) =
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    private fun SkikoComposeUiTest.typed(field: String) = onAllNodes(hasAnyAncestor(hasTestTag("field-$field")) and SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText))
        .fetchSemanticsNodes().map { it.config.getOrNull(SemanticsProperties.EditableText)?.text }

    private fun SkikoComposeUiTest.connections() {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val tab = RouterTab(assertNotNull(demoRouter(demoHosts.getValue(Platform.Ssh))), "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("Firewall", "firewall"))
        shown("Connections")
        onAllNodesWithText("Connections").onLast().performClick()
        shown("sshd (4402)")
    }

    @Test
    fun theConnectionsAreFilteredByTheirDirection() = runDesktopComposeUiTest(1600, 800) {
        connections()
        picture("linux-connections")
        onNodeWithTag("quick").performClick()
        onAllNodesWithText("out").onLast().performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("sshd (4402)")).fetchSemanticsNodes().isEmpty() }
        onNodeWithText("rsync (20117)").assertExists()
        assertEquals(2, onAllNodesWithText("tailscaled (1102)").fetchSemanticsNodes().size)
        picture("linux-connections-out")
    }

    @Test
    fun aConnectionFillsARuleOfUfw() = runDesktopComposeUiTest(1600, 800) {
        connections()
        onNodeWithText("198.51.100.77").performMouseInput { rightClick() }
        shown("New UFW Rule")
        picture("linux-connection-menu")
        onNodeWithText("New UFW Rule").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("field-to-port")).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        picture("linux-connection-rule")
        assertEquals(listOf<String?>("443"), typed("to-port"))
        assertEquals(listOf<String?>("198.51.100.77"), typed("from"))
        onNode(hasText("tcp") and hasAnyAncestor(hasTestTag("field-protocol"))).assertExists()
    }

    @Test
    fun theFormOfAConnectionAndTheSettingsOfTheKernel() = runDesktopComposeUiTest(1600, 1000) {
        connections()
        onNodeWithText("10.8.0.2").performMouseInput { doubleClick() }
        shown("Connection <10.8.0.2->192.168.10.5>")
        waitForIdle()
        picture("linux-connection")
        // in the table and in the form
        assertEquals(2, onAllNodesWithText("0x10").fetchSemanticsNodes().size)
        onNodeWithText("Statistics").performClick()
        waitForIdle()
        picture("linux-connection-statistics")
        onAllNodesWithText("Tracking").onLast().performClick()
        shown("Hash Buckets")
        waitForIdle()
        picture("linux-tracking")
        assertEquals(listOf<String?>("262144"), typed("max-entries"))
    }
}
