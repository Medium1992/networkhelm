package com.vasmarfas.networkhelm

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.vasmarfas.networkhelm.app.Launch
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.demo.demoHosts
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.transport.MemoryTrustStore
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class StartGuideTest {
    private val storage = MemoryStorage()
    private val services = Services(storage, MemoryTrustStore(), null) { _, _, _ -> error("Unexpected connection") }

    @Test
    fun openingAnAddressSkipsTheTourEvenWhenSettingsLoadLater() = runTest {
        val shell = Shell(services, this)
        shell.open(Launch(address = "192.0.2.1"))
        shell.loadSettings()
        assertFalse(shell.guideShown)
    }

    @Test
    fun existingSettingsWithoutRecordsCountAsAnUpgrade() = runTest {
        storage.write("settings.json", "{}")
        val shell = Shell(services, this)
        shell.loadSettings()
        assertFalse(shell.guideShown)
    }

    @Test
    fun skipAndReplayFromAbout() = runDesktopComposeUiTest(1140, 780) {
        val shell = Shell(services, TestScope())
        setContent { App(shell) }
        onNodeWithTag("guide-skip").performClick()
        onNodeWithTag("guide").assertDoesNotExist()
        onNodeWithTag("about").performClick()
        onNodeWithTag("about-guide").performScrollTo().performClick()
        onNodeWithTag("guide-0").assertExists()
        onRoot().performKeyInput { pressKey(Key.Escape) }
        onNodeWithTag("guide").assertDoesNotExist()
        val second = Shell(services, TestScope())
        runBlocking { second.loadSettings() }
        assertFalse(second.guideShown)
    }

    @Test
    fun replayFromSettingsClosesSettingsAndStartsAtTheFirstStep() = runDesktopComposeUiTest(1140, 780) {
        val shell = Shell(services, TestScope())
        setContent { App(shell) }
        onNodeWithTag("guide-next").performClick()
        onNodeWithTag("guide-skip").performClick()
        onNodeWithTag("settings").performClick()
        onNodeWithTag("settings-guide").performClick()
        onNodeWithTag("settings-cross").assertDoesNotExist()
        onNodeWithTag("guide-0").assertExists()
        onNodeWithTag("guide-skip").performClick()
        val second = Shell(services, TestScope())
        runBlocking { second.loadSettings() }
        assertFalse(second.guideShown)
    }

    @Test
    fun demoStartsWithoutSignInOrSavingAnything() = runDesktopComposeUiTest(320, 480) {
        val shell = Shell(services, TestScope())
        setContent { App(shell) }
        onNodeWithTag("guide-demo").performScrollTo().performClick()
        waitForIdle()
        assertEquals(demoHosts.getValue(Platform.RouterOs), shell.routers.single().address)
        assertTrue(shell.saved.routers.value.isEmpty())
        assertFalse(shell.guideShown)
    }

    private fun SkikoComposeUiTest.walk(size: String) {
        val shell = Shell(services, TestScope())
        val locale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ru"))
            setContent { App(shell) }
            val dir = File("build/screenshots").also { it.mkdirs() }
            for (step in 0..3) {
                onNodeWithTag("guide-$step").assertExists()
                waitForIdle()
                ImageIO.write(captureToImage().toAwtImage(), "png", File(dir, "guide-$size-$step.png"))
                if (step > 0) {
                    if (step == 1) runOnIdle { shell.back() } else onNodeWithTag("guide-back").performClick()
                    onNodeWithTag("guide-${step - 1}").assertExists()
                    onNodeWithTag("guide-next").performClick()
                }
                onNodeWithTag("guide-next").performClick()
            }
            onNodeWithTag("guide").assertDoesNotExist()
            assertFalse(shell.canGoBack)
            val second = Shell(services, TestScope())
            runBlocking { second.loadSettings() }
            assertFalse(second.guideShown)
        } finally {
            Locale.setDefault(locale)
        }
    }

    @Test
    fun desktop() = runDesktopComposeUiTest(1200, 800) { walk("desktop") }

    @Test
    fun phone() = runDesktopComposeUiTest(360, 640) { walk("phone") }
}
