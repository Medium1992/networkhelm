package com.vasmarfas.networkhelm.ui.main

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.vasmarfas.networkhelm.FakeRouter
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Filter
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.packs.MenuEntry
import com.vasmarfas.networkhelm.packs.bundledPacks
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class LinuxDashboardTest {
    @Test
    fun aServiceAndProcessOpenTheirOwnFilteredWindows() = runDesktopComposeUiTest(980, 740) {
        Locale.setDefault(Locale.ENGLISH)
        val state = Item("", mapOf(
            "hostname" to "test-host", "version" to "Linux", "cpu-load" to "32", "cpu-count" to "4", "load" to "1.1 0.9 0.8",
            "total-memory" to "4194304000", "free-memory" to "1048576000", "failed" to "test-service", "running-services" to "32",
            "users" to "test", "listening" to "18", "net.eth0.addresses" to "192.0.2.1/24", "gateway" to "192.0.2.254",
            "top-cpu.0.name" to "worker", "top-cpu.0.pid" to "123", "top-cpu.0.user" to "test", "top-cpu.0.cpu" to "21.3", "top-cpu.0.memory" to "104857600",
            "disk.0.mount" to "/srv", "disk.0.device" to "/dev/sda1", "disk.0.size" to "1000000000", "disk.0.used" to "950000000", "disk.0.free" to "40000000", "disk.0.use" to "96",
        ))
        val storage = MemoryStorage()
        val session = FakeRouter(mapOf("status" to listOf(state)), platform = Platform.Ssh)
        val tab = RouterTab(session, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme { LinuxDashboardView(tab) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("linux-service-test-service")).fetchSemanticsNodes().isNotEmpty() }
        val directory = File("build/screenshots").also { it.mkdirs() }
        ImageIO.write(captureToImage().toAwtImage(), "png", File(directory, "linux-dashboard.png"))
        tab.open(MenuEntry("Services", "system/service"))
        val source = tab.workspace.windows.last()
        onNodeWithTag("linux-service-test-service").performClick()
        assertTrue(source in tab.workspace.windows)
        assertEquals(mapOf("name" to "test-service"), tab.specs.getValue(tab.workspace.windows.last().id).tabs.first().prefill)
        onNodeWithTag("linux-top-cpu.123").performClick()
        assertEquals(mapOf("pid" to "123"), tab.specs.getValue(tab.workspace.windows.last().id).tabs.first().prefill)
        onNodeWithText("All fields").performClick()
        onNodeWithTag("linux-fields").assertExists()
        onNodeWithText("cpu-load").assertExists()
        assertTrue(session.changed.isEmpty())
    }

    @Test
    fun failedReadCanBeRetriedWithoutClosingTheWindow() = runDesktopComposeUiTest(920, 660) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val router = FakeRouter(platform = Platform.Ssh)
        val session = object : DeviceSession by router {
            var reads = 0

            override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> = flow {
                if (++reads == 1) throw DeviceException(ErrorCategory.Api, "Incomplete Linux resource data")
                emit(ListEvent.Snapshot(listOf(Item("", mapOf("hostname" to "test-host")))))
            }
        }
        val tab = RouterTab(session, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme { LinuxDashboardView(tab) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("linux-error")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("linux-refresh").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("linux-dashboard-cpu")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Failed services could not be checked").assertExists()
        assertEquals(2, session.reads)
    }
}
