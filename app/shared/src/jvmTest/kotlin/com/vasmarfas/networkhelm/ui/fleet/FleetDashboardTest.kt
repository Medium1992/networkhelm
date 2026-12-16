package com.vasmarfas.networkhelm.ui.fleet

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.vasmarfas.networkhelm.FakeRouter
import com.vasmarfas.networkhelm.Shell
import com.vasmarfas.networkhelm.app.Access
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.app.SavedRouter
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.app.passwordKey
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.transport.MemoryTrustStore
import com.vasmarfas.networkhelm.ui.theme.Evangelion
import com.vasmarfas.networkhelm.ui.theme.Modern
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant

@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class FleetDashboardTest {
    private val saved = listOf(
        SavedRouter("192.0.2.1", "reader", Access.Tcp8291, "Office", "Gateway"),
        SavedRouter("192.0.2.2", "reader", Access.Ssh, "Office/Servers", "Storage"),
        SavedRouter("192.0.2.3", "reader", Access.OpenWrtUbusSsl, "Office/WiFi", "Access point"),
        SavedRouter("192.0.2.4", "reader", Access.ApiSsl, "Lab", "Switch"),
        SavedRouter("192.0.2.5", "reader", Access.KeeneticSsl, "Lab", "Backup link"),
        SavedRouter("192.0.2.6", "reader", Access.ApiSsl, "Lab", "Edge"),
    )
    private val at = Instant.parse("2026-12-13T10:00:00Z")

    private fun SkikoComposeUiTest.picture(name: String) {
        waitForIdle()
        val dir = File("build/screenshots").also { it.mkdirs() }
        ImageIO.write(captureToImage().toAwtImage(), "png", File(dir, "fleet-$name.png"))
    }

    private fun SkikoComposeUiTest.display(label: String, eva: Boolean) {
        val scope = TestScope()
        val services = Services(MemoryStorage(), MemoryTrustStore(), null) { _, _, _ -> error("No sign-in expected") }
        val shell = Shell(services, scope)
        runBlocking { for (router in saved) shell.saved.save(router) }
        val fleet = shell.fleet
        val versions = listOf("7.20", "6.14", "24.10", "7.20", "4.3", "7.19")
        for ((i, router) in saved.dropLast(1).withIndex()) {
            val history = (0..23).map { tick ->
                val load = (tick * (i + 2) + 35) % 89
                val item = Item("", mapOf(
                    "cpu-load" to load.toString(), "total-memory" to "100", "free-memory" to (if (i == 1) "8" else (75 - i * 7).toString()),
                    "uptime" to "7d 12:48:29", "total-hdd-space" to "100", "free-hdd-space" to "73",
                ))
                Reading(item, 12L + load + 15L * i, at)
            }
            val missing = i == 4
            val sample = DeviceSample(history.last(), missing, history)
            fleet.profiles.health[router] = ProfileHealth(if (missing) Result.Timeout else Result.Ready, at, sample, router.label, "", versions[i])
        }
        setContent { NetworkHelmTheme(if (eva) Evangelion else Modern, dark = true) { FleetScreen(shell) } }
        picture("dashboard-$label")
        onNodeWithTag("fleet-sections").performClick()
        picture("sections-$label")
        onNodeWithTag("fleet-section-Dashboard").performScrollTo().performClick()
        onNodeWithTag("fleet-count-Attention").performScrollTo().performClick()
        picture("alerts-$label")
        assertEquals(Condition.Attention, fleet.profiles.condition)
        assertEquals(FleetPage.Saved, fleet.page)
        onNodeWithTag("fleet-profile-pick-0").performScrollTo().performClick()
        waitForIdle()
        assertEquals(1, fleet.saved.size)
        picture("selected-$label")
        onNodeWithTag("fleet-mode").performClick()
        picture("details-$label")
        assertTrue(shell.routers.isEmpty() && shell.apart.isEmpty())
    }

    @Test
    fun secondReadingKeepsTheMeterHeight() = runDesktopComposeUiTest(1200, 850) {
        val services = Services(MemoryStorage(), MemoryTrustStore(), null) { _, _, _ -> error("No sign-in expected") }
        val shell = Shell(services, TestScope())
        val router = saved.first()
        runBlocking { shell.saved.save(router) }
        val first = Reading(Item("", mapOf("cpu-load" to "30")), 12L, at)
        val second = Reading(Item("", mapOf("cpu-load" to "80")), 15L, at)
        val health = shell.fleet.profiles.health
        health[router] = ProfileHealth(Result.Ready, at, DeviceSample(first, history = listOf(first)), router.label, "", "7.20")
        setContent { NetworkHelmTheme(Modern, dark = true) { FleetScreen(shell) } }
        fun height() = onNodeWithTag("fleet-card-Cpu").fetchSemanticsNode().boundsInRoot.height
        val initial = height()
        runOnIdle { health[router] = health.getValue(router).copy(sample = DeviceSample(second, history = listOf(first, second))) }
        waitForIdle()
        assertEquals(initial, height())
        picture("second-reading")
    }

    @Test
    fun dashboardAndAlerts() = runDesktopComposeUiTest(1440, 960) {
        val locale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ru"))
            display("desktop", false)
        } finally {
            Locale.setDefault(locale)
        }
    }

    @Test
    fun evaDashboardAndAlerts() = runDesktopComposeUiTest(1440, 960) { display("eva", true) }

    @Test
    fun compactDashboardAndAlerts() = runDesktopComposeUiTest(390, 844) { display("compact", false) }

    @Test
    fun hiddenChecksDoNotExpandToEveryProfileAfterOpeningACounter() = runDesktopComposeUiTest(1200, 850) {
        val shell = Shell(Services(MemoryStorage(), MemoryTrustStore(), null), TestScope())
        runBlocking { for (router in saved) shell.saved.save(router) }
        val f = shell.fleet
        f.saved.add(saved.first())
        f.profiles.health[saved.last()] = ProfileHealth(Result.Timeout, at, DeviceSample(), "", "", "")
        setContent { NetworkHelmTheme(Modern, dark = false) { FleetScreen(shell) } }
        onNodeWithTag("fleet-count-Attention").performScrollTo().performClick()
        onNodeWithTag("fleet-filtered").assertExists()
        onNodeWithTag("fleet-background-check").assertIsNotEnabled()
        onNodeWithTag("fleet-background-watch").assertIsNotEnabled()
        onNodeWithTag("fleet-Map").performScrollTo().performClick()
        onNodeWithTag("fleet-read-saved-map").assertIsNotEnabled()
        onNodeWithTag("fleet-Saved").performScrollTo().performClick()
        onNodeWithTag("fleet-select").performClick()
        onNodeWithTag("fleet-background-check").assertIsEnabled()
        onNodeWithTag("fleet-Map").performScrollTo().performClick()
        onNodeWithTag("fleet-read-saved-map").performClick()
        runOnIdle {
            assertEquals(setOf(saved.last()), f.profiles.mapResults.keys.toSet())
            assertEquals(setOf(saved.first(), saved.last()), f.saved.toSet())
        }
    }

    @Test
    fun eventsShowMonitoredDevicesAcrossGroupsWithoutEditingTheDashboard() = runDesktopComposeUiTest(1200, 850) {
        val scope = TestScope()
        val services = Services(MemoryStorage(), MemoryTrustStore(), null)
        val shell = Shell(services, scope)
        runBlocking { for (router in saved) shell.saved.save(router) }
        val f = shell.fleet
        val panel = FleetLayout(group = "Lab", kind = Access.ApiSsl.kind)
        runBlocking { f.layouts.load() }
        f.layouts.edit(panel)
        f.profiles.watching.addAll(listOf(saved.first(), saved[4]))
        setContent { NetworkHelmTheme(Modern, dark = false) { FleetScreen(shell) } }
        onNodeWithTag("fleet-profile-filter").performTextInput("Edge")
        onNodeWithTag("fleet-Events").performScrollTo().performClick()
        onNodeWithTag("fleet-watch-list").performScrollTo().performClick()
        onNodeWithTag("fleet-profile-1").assertExists()
        runOnIdle {
            assertEquals(f.profiles.watching.toList(), f.profiles.scoped(saved, f.layouts.current))
            assertEquals(panel, f.layouts.current)
        }
        onNodeWithTag("fleet-watch-reset").performClick()
        runOnIdle {
            assertEquals(listOf(saved[3], saved.last()), f.profiles.scoped(saved, f.layouts.current))
            scope.testScheduler.advanceUntilIdle()
        }
        val stored = FleetLayouts(services.storage, scope)
        runBlocking { stored.load() }
        assertEquals(panel, stored.current)
    }

    @Test
    fun aLocalDashboardCanCheckProfilesAndSaveAViewWithoutOpeningATab() = runDesktopComposeUiTest(1200, 850) {
        val scope = TestScope()
        var calls = 0
        val services = Services(MemoryStorage(), MemoryTrustStore(), null) { _, _, _ ->
            calls++
            FakeRouter(rows = mapOf("system/resource" to listOf(Item("", mapOf("cpu-load" to "22")))))
        }
        val shell = Shell(services, scope)
        val rows = saved.filter { it.protocol == Access.ApiSsl }
        runBlocking {
            for (router in rows) {
                shell.saved.save(router)
                services.secrets.put(passwordKey(router.address, router.user), "fixture")
            }
        }
        setContent { NetworkHelmTheme(Modern, dark = false) { FleetScreen(shell) } }
        picture("dashboard-empty")
        assertEquals(0, calls)
        onNodeWithTag("fleet-background-check").performClick()
        runOnIdle { scope.testScheduler.advanceUntilIdle() }
        waitForIdle()
        assertEquals(2, calls)
        assertTrue(shell.routers.isEmpty())
        assertEquals(2, shell.fleet.profiles.health.size)
        onNodeWithTag("fleet-new-panel").performScrollTo().performClick()
        onNodeWithTag("fleet-panel-name").performTextInput("Lab")
        onNodeWithTag("fleet-widget-Interfaces").performScrollTo().performClick()
        picture("layout-editor")
        onNodeWithTag("fleet-panel-save").performScrollTo().performClick()
        runOnIdle { scope.testScheduler.advanceUntilIdle() }
        val layout = shell.fleet.layouts.current
        assertEquals("Lab", layout.name)
        assertTrue(Widget.Interfaces in layout.widgets)
        assertEquals(2, calls)
        val other = FleetLayouts(services.storage, scope)
        runBlocking { other.load() }
        assertEquals(layout, other.current)
    }
}
