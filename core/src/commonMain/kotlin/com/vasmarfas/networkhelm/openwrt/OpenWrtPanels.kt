package com.vasmarfas.networkhelm.openwrt

import com.vasmarfas.networkhelm.nettools.Ipv6Address
import kotlinx.serialization.Serializable

@Serializable
class OpenWrtPanel(val title: String, val path: String, val configs: List<String> = emptyList(), val anchors: Boolean = false)

@Serializable
class OpenWrtPanels(val encrypted: Boolean, val port: Int?, val pages: List<OpenWrtPanel>) {
    fun url(host: String, page: String, config: String? = null): String? {
        val address = when {
            ':' in host -> if (Ipv6Address.parse(host) != null) "[$host]" else return null
            host.isBlank() || host.any { !it.isLetterOrDigit() && it !in ".-_" } -> return null
            else -> host
        }
        val panel = pages.firstOrNull { it.path == page }
        if (page.isNotEmpty() && (!isLuciPage(page) || panel == null)) return null
        if (port != null && port !in 1..65535) return null
        val scheme = if (encrypted) "https" else "http"
        val suffix = port?.takeUnless { it == (if (encrypted) 443 else 80) }?.let { ":$it" }.orEmpty()
        val anchor = if (panel?.anchors == true && config != null && config in panel.configs && segment.matches(config)) "#$config" else ""
        return "$scheme://$address$suffix/cgi-bin/luci/$page$anchor"
    }

    fun serviceUrl(host: String, page: String): String? {
        val authority = url(host, page)?.substringAfter("://")?.substringBefore('/') ?: return null
        val address = if (authority.startsWith('[')) authority.substringBefore(']') + "]" else authority.substringBefore(':')
        return when (page) {
            "admin/services/mihomo" -> "http://$address:9090/ui/#/overview"
            "admin/services/magitrickle" -> "http://$address:8080/"
            else -> null
        }
    }

    fun pageFor(path: String): OpenWrtPanel? {
        val section = path.substringBefore('/')
        val direct = when {
            path == "status/mihomo" || path == "status/magitrickle" -> "services/${path.substringAfter('/')}"
            path in setOf("network/route", "network/route6", "network/rule", "network/rule6", "ip/route", "ipv6/route") -> "network/routes"
            path.startsWith("interface/wifi") || section == "wireless" -> "network/wireless"
            path == "firewall/redirect" || path == "ip/firewall/nat" -> "network/firewall/forwards"
            path == "firewall/rule" || path.startsWith("ip/firewall/") -> "network/firewall/rules"
            path == "firewall/nat" -> "network/firewall/snats"
            path == "firewall/ipset" -> "network/firewall/ipsets"
            section == "firewall" -> "network/firewall"
            path == "dhcp/dnsmasq" || path.startsWith("ip/dns") -> "network/dns"
            section == "dhcp" || path.startsWith("ip/dhcp") || path.startsWith("ipv6/dhcp") || path.startsWith("ipv6/nd") -> "network/dhcp"
            path in setOf("status/neighbors", "status/neighbors6", "status/addresses", "status/routes6", "ip/arp") -> "status/routes"
            path == "status/wireless-clients" -> "network/wireless"
            path == "status/dhcp-leases" -> "network/dhcp"
            path == "status/kernel-log" -> "status/logs/dmesg"
            path == "status/ssh-keys" -> "system/admin/sshkeys"
            path == "status/connections" -> "status/realtime/connections"
            path in setOf("status/interfaces", "status/devices", "status/prefixes") -> "network/network"
            path == "status/upnp" || section == "upnpd" -> "services/upnp"
            path == "status/firewall" && pages.none { it.path == "admin/status/nftables" } -> "status/iptables"
            section in setOf("network", "interface") || path == "ip/address" || path == "ipv6/address" -> "network/network"
            section == "attendedsysupgrade" -> "system/attendedsysupgrade/configuration"
            section == "dropbear" -> "system/admin/dropbear"
            section == "uhttpd" -> "system/admin/uhttpd"
            section == "user" -> "system/admin"
            path == "system/led" -> "system/leds"
            path == "system/reboot" -> "system/reboot"
            path == "system/package" -> "system/package-manager"
            path == "log" -> "status/logs"
            path == "system/scheduler" -> "system/crontab"
            path == "system/resource" -> "status/overview"
            section == "system" && path !in luciPages.values -> "system/system"
            path == "travelmate/uplink" -> "services/travelmate/stations"
            section == "ttyd" -> "services/ttyd/config"
            path == "terminal" -> "services/ttyd/ttyd"
            path in setOf("tool/ping", "tool/traceroute", "tool/nslookup", "ping") -> "network/diagnostics"
            section == "queue" -> "network/sqm"
            else -> null
        }
        if (direct != null) {
            pages.firstOrNull { it.path == "admin/$direct" }?.let { return it }
            if (direct == "status/routes") pages.firstOrNull { it.path == "admin/status/routesj" }?.let { return it }
            if (direct == "network/dns") pages.firstOrNull { it.path == "admin/network/dhcp" }?.let { return it }
            if (direct.count { it == '/' } > 1) pages.firstOrNull { it.path == "admin/${direct.substringBeforeLast('/')}" }?.let { return it }
        }
        return pages.firstOrNull { luciPages[it.path] == path }
            ?: pages.firstOrNull { it.path == "admin/services/$section" }
            ?: pages.firstOrNull { section in it.configs }
    }
}

internal fun serviceConfigs(js: String, configs: Set<String>): List<String> =
    serviceName.findAll(js).map { it.groupValues[1] }.filter { it in configs }.distinct().toList()

private val serviceName = Regex("""(?m)^\s*['"]?([a-zA-Z0-9_-]+)['"]?\s*:\s*\[""")

internal fun allowedLuciNodes(nodes: List<LuciNode>, allowed: (LuciNode) -> Boolean): List<LuciNode> {
    val denied = nodes.filterNot(allowed).mapTo(mutableSetOf()) { it.path }
    return nodes.filter { node -> node.path !in denied && denied.none { node.path.startsWith("$it/") } }
}

internal fun isLuciPage(path: String): Boolean =
    path.startsWith("admin/") && path.split('/').all { segment.matches(it) } &&
        excluded.none { path == it || path.startsWith("$it/") }

internal fun panelNodes(nodes: List<LuciNode>): List<LuciNode> =
    nodes.filter { node ->
        isLuciPage(node.path) && !node.title.isNullOrBlank() && node.path.count { it == '/' } >= 2 &&
            node.action in pageActions
    }.distinctBy { it.path }.sortedWith(luciOrder)

internal fun standardPanels(groups: Set<String>, configs: Set<String>): List<OpenWrtPanel> = buildList {
    fun page(right: String, title: String, path: String, config: String? = null) {
        if ("luci-$right" in groups && (config == null || config in configs)) {
            add(OpenWrtPanel(title, "admin/$path", listOfNotNull(config)))
        }
    }
    page("mod-status-index", "Overview", "status/overview")
    page("mod-status-logs", "System Log", "status/logs")
    page("mod-status-processes", "Processes", "status/processes")
    page("mod-status-realtime", "Realtime Graphs", "status/realtime")
    page("mod-status-realtime", "Connections", "status/realtime/connections")
    page("mod-status-firewall", "Firewall", "status/nftables")
    page("mod-status-logs", "Kernel Log", "status/logs/dmesg")
    page("mod-status-routes-json", "Routes", "status/routesj")
    page("mod-network-config", "Interfaces", "network/network", "network")
    page("mod-network-config", "Routing", "network/routes", "network")
    page("mod-network-config", "Wireless", "network/wireless", "wireless")
    page("mod-network-dhcp", "DHCP", "network/dhcp", "dhcp")
    page("mod-network-dns", "DNS", "network/dns", "dhcp")
    page("mod-network-diagnostics", "Diagnostics", "network/diagnostics")
    page("mod-system-config", "System", "system/system", "system")
    page("mod-system-init", "Startup", "system/startup")
    page("mod-system-flash", "Backup / Flash Firmware", "system/flash")
    page("mod-system-reboot", "Reboot", "system/reboot")
    page("mod-system-cron", "Scheduled Tasks", "system/crontab")
    page("mod-system-ssh", "SSH", "system/admin/dropbear", "dropbear")
    page("mod-system-uhttpd", "HTTP", "system/admin/uhttpd", "uhttpd")
    page("app-package-manager", "Software", "system/package-manager")
    page("app-firewall", "Firewall", "network/firewall", "firewall")
    page("app-firewall", "Traffic Rules", "network/firewall/rules", "firewall")
    page("app-firewall", "Port Forwards", "network/firewall/forwards", "firewall")
    page("app-firewall", "NAT Rules", "network/firewall/snats", "firewall")
    page("app-firewall", "IP Sets", "network/firewall/ipsets", "firewall")
    page("app-pbr", "Policy Routing", "services/pbr", "pbr")
    page("app-travelmate", "Travelmate", "services/travelmate", "travelmate")
    page("app-ttyd", "Terminal", "services/ttyd", "ttyd")
    page("app-mihomo", "Mihomo", "services/mihomo")
    if ("magitrickle" in configs && ("luci-app-magitrickle" in groups || "*" in groups)) {
        add(OpenWrtPanel("MagiTrickle", "admin/services/magitrickle", listOf("magitrickle")))
    }
}

private val segment = Regex("[a-zA-Z0-9_][a-zA-Z0-9_.-]*")
private val pageActions = setOf("view", "firstchild", "alias", "template", "cbi", "form", "arcombine")
private val excluded = setOf("admin/uci", "admin/logout", "admin/menu")
