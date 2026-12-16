package com.vasmarfas.networkhelm.ui.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.vasmarfas.networkhelm.FakeRouter
import com.vasmarfas.networkhelm.Shown
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.openwrt.OpenWrtPanel
import com.vasmarfas.networkhelm.openwrt.OpenWrtPanels
import com.vasmarfas.networkhelm.packs.Menu
import com.vasmarfas.networkhelm.packs.MenuEntry
import com.vasmarfas.networkhelm.packs.bundledPacks
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.ui.kit.ToolbarButton
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import kotlinx.coroutines.runBlocking
import java.awt.Rectangle
import java.awt.image.BufferedImage
import javax.swing.JInternalFrame
import javax.swing.JPanel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class OpenWrtWindowTest {
    private val page = OpenWrtPanel("Interfaces", "admin/network/network")
    private val entry = MenuEntry("Interfaces", "network/interface")

    private fun router(): RouterTab {
        val session = object : DeviceSession by FakeRouter(platform = Platform.OpenWrt) {
            override suspend fun openWrtPanels() = OpenWrtPanels(true, 8443, listOf(page))
        }
        val storage = MemoryStorage()
        val tab = RouterTab(session, "[2001:db8::1]:22", emptyList(), storage, TableLayouts(storage))
        runBlocking { tab.loadMenu(Menu(platform = "openwrt", items = listOf(entry))) }
        return tab
    }

    @Test
    fun menuExposesInstalledServicesOnceAndKeepsOtherEntries() {
        val other = MenuEntry("Travelmate", "travelmate")
        val menu = listOf(MenuEntry("Services", items = listOf(other)), MenuEntry("Magitrickle", "magitrickle"))
        val items = withServicePages(menu, listOf("admin/services/magitrickle", "admin/services/mihomo"))
        assertEquals(listOf("Travelmate", "MagiTrickle", "Mihomo"), items.single().items.map { it.title })
        assertEquals("admin/services/mihomo", items.single().items.last().page)
        assertEquals(menu, withServicePages(menu, emptyList()))
    }

    @Test
    fun emptyGroupsAndRevisionsStayOutOfDomainRows() {
        val rows = listOf(
            Item("revision", mapOf("revision" to "v1")),
            Item("a", mapOf("group-id" to "a", "count" to "0")),
            Item("b", mapOf("group-id" to "b", "count" to "1")),
            Item("r", mapOf("group-id" to "b", "rule" to "host.test")),
        )
        assertEquals(listOf("a", "b"), serviceRows("magitrickle", ServiceList.Groups, rows).map { it.id })
        assertEquals("r", serviceRows("magitrickle", ServiceList.Domains, rows).single().id)
    }

    @Test
    fun serverPageOpensInNhAndSeparatesGroups() {
        val service = OpenWrtPanel("Mihomo", "admin/services/mihomo")
        val device = object : DeviceSession by FakeRouter(platform = Platform.OpenWrt) {
            override suspend fun openWrtPanels() = OpenWrtPanels(true, null, listOf(service))
        }
        val storage = MemoryStorage()
        val tab = RouterTab(device, "router.lan", emptyList(), storage, TableLayouts(storage))
        runBlocking { tab.loadMenu(Menu(platform = "openwrt", items = listOf(entry))) }
        tab.open(MenuEntry(service.title, page = service.path))
        assertEquals(false, tab.webShown[tab.workspace.windows.single().id])
        val rows = listOf(Item("a", mapOf("kind" to "group")), Item("b", mapOf("kind" to "server")))
        assertEquals("b", serviceRows("mihomo", serviceLists("mihomo").first(), rows).single().id)
        assertEquals("a", serviceRows("mihomo", ServiceList.Groups, rows).single().id)
    }

    @Test
    fun processRowsNeverIncludeArgumentsOrUnrelatedNames() {
        val sample = listOf(Item("2", mapOf("command" to "/usr/sbin/ttyd -p 1234")), Item("3", mapOf("command" to "grep ttyd")))
        val row = serviceRows("ttyd", ServiceList.Processes, sample).single()
        assertEquals(mapOf("name" to "ttyd"), row.values)
    }

    @Test
    fun menuAndSwitchUseTheSameWindowAndClosingDropsTheWebMode() {
        val tab = router()
        tab.open(entry)
        val window = tab.workspace.windows.single()
        assertTrue(tab.webShown.isEmpty())
        tab.open(MenuEntry(page.title, page = page.path))
        assertEquals(window, tab.workspace.windows.single())
        assertEquals(true, tab.webShown[window.id])
        tab.workspace.close(window)
        assertTrue(tab.webShown.isEmpty())
        tab.open(entry)
        assertTrue(tab.webShown.isEmpty())
        tab.open(MenuEntry("Unsafe", page = "admin/uci/apply"))
        assertEquals(1, tab.workspace.windows.size)
    }

    @Test
    fun aPanelCanOpenASecondaryTab() {
        val router = FakeRouter(platform = Platform.OpenWrt)
        val session = object : DeviceSession by router {
            override val capabilities = router.capabilities.copy(menuContents = false)
            override suspend fun openWrtPanels() = OpenWrtPanels(true, null, listOf(
                OpenWrtPanel("DNS", "admin/network/dns"),
                OpenWrtPanel("DHCP", "admin/network/dhcp"),
            ))
        }
        val storage = MemoryStorage()
        val tab = RouterTab(session, "router.lan", bundledPacks().values, storage, TableLayouts(storage))
        val dns = MenuEntry("DHCP and DNS", "dhcp/dnsmasq")
        runBlocking { tab.loadMenu(Menu(platform = "openwrt", items = listOf(dns))) }
        assertTrue(tab.menu.orEmpty().any { it.path == dns.path })
        tab.open(dns)
        val window = tab.workspace.windows.single()
        tab.open(MenuEntry("DHCP", page = "admin/network/dhcp"))
        assertEquals(window, tab.workspace.windows.single())
        assertEquals("dhcp/dhcp", tab.panelPath(window.id))
        assertEquals(true, tab.webShown[window.id])
    }

    @Test
    fun webFrameFollowsTheWindowAndHidesOnTheConnectionTab() = runDesktopComposeUiTest(780, 500) {
        val graphics = BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB).createGraphics()
        val config = graphics.deviceConfiguration
        graphics.dispose()
        val host = JInternalFrame()
        host.contentPane = object : JPanel() {
            override fun getGraphicsConfiguration() = config
        }
        val panel = JPanel()
        var left by mutableIntStateOf(130)
        var selected by mutableStateOf(true)
        var web by mutableStateOf(true)
        setContent {
            Box(Modifier.fillMaxSize()) {
                Shown(selected) {
                    if (web) LuciFrame(host, panel, Modifier.offset(left.dp, 80.dp).size(400.dp, 280.dp).padding(5.dp))
                }
            }
        }
        runOnIdle {
            assertSame(host.layeredPane, panel.parent)
            assertEquals(Rectangle(135, 85, 390, 270), panel.bounds)
            selected = false
        }
        runOnIdle {
            assertFalse(panel.isVisible)
            left = 40
            selected = true
        }
        runOnIdle {
            assertTrue(panel.isVisible)
            assertEquals(Rectangle(45, 85, 390, 270), panel.bounds)
            left = 500
        }
        runOnIdle {
            assertEquals(Rectangle(505, 85, 275, 270), panel.bounds)
            web = false
        }
        runOnIdle { assertNull(panel.parent) }
    }

    @Test
    fun aDraftSurvivesWebAndLinksUseTheUbusPort() = runDesktopComposeUiTest(780, 500) {
        val tab = router()
        tab.open(entry)
        val window = tab.workspace.windows.single()
        val opened = mutableListOf<String>()
        val browser = object : UriHandler {
            override fun openUri(uri: String) {
                opened += uri
            }
        }
        setContent {
            CompositionLocalProvider(LocalUriHandler provides browser) {
                NetworkHelmTheme(dark = true) {
                    OpenWrtWindow(tab, window) {
                        var changes by remember { mutableIntStateOf(0) }
                        ToolbarButton("Edit $changes", null, { changes++ }, Modifier.testTag("draft"))
                    }
                }
            }
        }
        onNodeWithTag("draft").performClick()
        onNodeWithTag("panel-web").performClick()
        onNodeWithTag("panel-browser").performClick()
        assertEquals(listOf("https://[2001:db8::1]:8443/cgi-bin/luci/admin/network/network"), opened)
        onNodeWithTag("panel-nh").performClick()
        onNodeWithText("Edit 1").assertExists()
    }
}
