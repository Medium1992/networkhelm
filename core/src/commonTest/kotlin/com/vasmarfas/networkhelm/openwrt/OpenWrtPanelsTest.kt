package com.vasmarfas.networkhelm.openwrt

import com.vasmarfas.networkhelm.model.ValueType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OpenWrtPanelsTest {
    private val service = OpenWrtPanel("Services", "admin/status/custom-services", listOf("openssl", "snmpd"), anchors = true)
    private val pages = listOf(
        service, OpenWrtPanel("Wi-Fi", "admin/network/wireless"), OpenWrtPanel("DNS", "admin/network/dns"),
        OpenWrtPanel("DHCP", "admin/network/dhcp"), OpenWrtPanel("Routes", "admin/status/routesj"),
        OpenWrtPanel("Mihomo", "admin/services/mihomo"), OpenWrtPanel("Rules", "admin/network/firewall/rules"),
    )

    @Test
    fun linksStayOnTheSelectedRouter() {
        val panels = OpenWrtPanels(true, 8443, pages)
        assertEquals("https://[2001:db8::1]:8443/cgi-bin/luci/admin/status/custom-services#snmpd", panels.url("2001:db8::1", service.path, "snmpd"))
        assertEquals("http://[2001:db8::1]:9090/ui/#/overview", panels.serviceUrl("2001:db8::1", "admin/services/mihomo"))
        assertEquals("http://r.lan/cgi-bin/luci/", OpenWrtPanels(false, 80, pages).url("r.lan", ""))
        assertEquals("https://r.lan/cgi-bin/luci/admin/network/dhcp", OpenWrtPanels(true, null, pages).url("r.lan", "admin/network/dhcp"))
        listOf("r@other", "host/other", "bad?token", "fe80::a/../../", "router:123").forEach { assertNull(panels.url(it, service.path)) }
        listOf("admin/logout", "admin/uci/apply", "admin/../cgi", "admin/status/a?b", "admin/other").forEach { assertNull(panels.url("r.lan", it)) }
        assertNull(panels.serviceUrl("r.lan", "admin/services/magitrickle"))
    }

    @Test
    fun mappingFollowsInstalledPagesAndTheCurrentTab() {
        val panels = OpenWrtPanels(true, null, pages)
        assertEquals("admin/network/dns", panels.pageFor("dhcp/dnsmasq")?.path)
        assertEquals("admin/network/dhcp", panels.pageFor("dhcp/host")?.path)
        assertEquals("admin/network/wireless", panels.pageFor("interface/wifi")?.path)
        assertEquals("admin/network/firewall/rules", panels.pageFor("ip/firewall/filter")?.path)
        assertEquals("admin/status/routesj", panels.pageFor("status/neighbors")?.path)
        assertEquals(service, panels.pageFor("openssl/provider"))
        assertNull(panels.pageFor("network/interface"))
        assertEquals(listOf("openssl", "snmpd"), serviceConfigs("  openssl: [ 'TLS' ],\n'snmpd': [ 'SNMP' ],\nunknown: [ 'X' ]", service.configs.toSet()))
    }

    @Test
    fun adminRootDoesNotHideItsPagesAndDeniedAncestorsDo() {
        val menu = menuNodes("luci-base", """{
            "admin": {"title":"Admin","action":{"type":"firstchild"}},
            "admin/services": {"depends":{"acl":["service"]}},
            "admin/services/test": {"title":"Test","action":{"type":"view","path":"test"}},
            "admin/network/dhcp": {"title":"DHCP","action":{"type":"view","path":"dhcp"}},
            "admin/system/action": {"title":"Action","action":{"type":"call"}},
            "admin/uci/apply": {"title":"Apply","action":{"type":"view"}},
            "admin/status/../unsafe": {"title":"Unsafe","action":{"type":"view"}}
        }""")
        assertEquals(setOf("DHCP", "Test"), panelNodes(menu).map { it.title }.toSet())
        assertEquals(listOf("DHCP"), panelNodes(allowedLuciNodes(menu) { it.acl.isEmpty() }).map { it.title })
    }

    @Test
    fun missingMenuFilesOnlyOfferKnownGroupsWithInstalledConfigs() {
        val groups = setOf("luci-mod-network-config", "luci-app-ttyd")
        val pages = standardPanels(groups, setOf("network", "firewall"))
        assertEquals(listOf("admin/network/network", "admin/network/routes"), pages.map { it.path })
        assertTrue(standardPanels(emptySet(), setOf("network")).isEmpty())
    }

    @Test
    fun emptySectionsHaveFieldsAndUnknownOptionsKeepTheirShape() {
        assertTrue("mac" in basicFields("dhcp", "host"))
        assertTrue("dest_port" in basicFields("firewall", "redirect"))
        val row = UciSection("lan", "interface", false, mapOf("auto" to "custom"), mapOf("custom" to listOf("a")))
        assertTrue(basicArgument("network", "interface", "auto", listOf(row), null).type is ValueType.Text)
        assertTrue(basicArgument("network", "interface", "custom", listOf(row), "string").type is ValueType.Many)
        assertEquals(ValueType.Secret, basicArgument("wireless", "wifi-iface", "key", emptyList(), "string").protectedField("wireless").type)
        assertEquals(ValueType.Secret, basicArgument("snmpd", "com2sec", "community", emptyList(), null).protectedField("snmpd").type)
    }
}
