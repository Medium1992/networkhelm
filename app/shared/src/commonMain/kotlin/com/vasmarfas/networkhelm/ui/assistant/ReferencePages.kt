package com.vasmarfas.networkhelm.ui.assistant

import com.vasmarfas.networkhelm.model.Platform

private const val ROS = "https://manual.mikrotik.com/docs/"
private const val DIAG = "diagnostics-monitoring-and-troubleshooting"
private const val FIREWALL = "firewall-and-quality-of-service"
private const val ROUTING = "user-guides/routing-and-networking-protocols"
private const val VPN = "virtual-private-networks"
private const val OPN = "https://docs.opnsense.org/manual/"
private const val PF = "https://docs.netgate.com/pfsense/en/latest/"
private const val VYOS = "https://docs.vyos.io/en/rolling/"

internal class ReferencePage(val topic: String, val url: String, synonyms: String = "") {
    val source = if (url.startsWith(ROS)) url.dropLast(1) + ".md" else url
    private val keywords = (topic + " " + synonyms).split(' ').filter(String::isNotEmpty)

    fun score(terms: List<String>) = terms.count { term ->
        keywords.any { it == term || it.length >= 3 && it.first() in 'а'..'я' && term.startsWith(it) }
    }
}

private fun ros(topic: String, path: String, synonyms: String = "") = ReferencePage(topic, ROS + path + "/", synonyms)

private val pages = mapOf(
    Platform.RouterOs to listOf(
        ros("packet-flow", "$FIREWALL/packet-flow-in-routeros", "packet flow internet connectivity traffic трафик интернет связност пакет"),
        ros("ping", "$DIAG/ping", "icmp latency пинг пропинг задержк потер"),
        ros("traceroute", "$DIAG/traceroute", "trace трасс"),
        ros("dns", "network-management/dns", "doh resolver cache днс резол домен кэш кеш"),
        ros("interfaces", "$DIAG/interface-stats-and-monitor-traffic", "interface port stats drops drop errors mtu интерфейс порт счетчик счётчик ошибк сброс"),
        ros("ethernet", "wired-connections/ethernet", "link sfp линк кабел"),
        ros("arp", "cli-reference/ip/arp"),
        ros("dhcp", "network-management/dhcp/server", "lease leases арен"),
        ros("dhcp-client", "network-management/dhcp/client", "dhcp client клиент"),
        ros("ipv6", "getting-started/networking-fundamentals/ipv6-addresses"),
        ros("routing", "$ROUTING/routing-decision", "route routes gateway маршрут шлюз"),
        ros("policy-routing", "$ROUTING/policy-routing", "policy routing table mark таблиц метк"),
        ros("vrf", "$ROUTING/vrf"),
        ros("bgp", "$ROUTING/unicast/bgp/peering-sessions"),
        ros("ospf", "$ROUTING/unicast/ospf"),
        ros("firewall", "$FIREWALL/firewall/filter", "filter rules forward input output фильтр правил фаервол файрвол"),
        ros("nat", "$FIREWALL/firewall/nat", "srcnat dstnat masquerade проброс маскарад"),
        ros("mangle", "$FIREWALL/firewall/mangle", "mark мангл маркиров"),
        ros("connections", "$FIREWALL/connection-tracking", "fasttrack connection conntrack tracking соединен"),
        ros("queues", "$FIREWALL/queues", "queue qos shaping скорость очеред шейп"),
        ros("bridge", "bridging-and-switching", "switch stp rstp бридж мост"),
        ros("vlan", "bridging-and-switching/vlan", "tagged untagged vlanid pvid влан"),
        ros("wifi", "wireless/wifi", "wireless wlan ssid вайф вай-фай"),
        ros("capsman", "wireless/wifi/capsman", "caps cap"),
        ros("lte", "mobile-networking/lte-5g", "модем"),
        ros("wireguard", "$VPN/wireguard", "peer handshake"),
        ros("ipsec", "$VPN/ipsec", "ikev2 esp"),
        ros("openvpn", "$VPN/openvpn", "ovpn"),
        ros("l2tp", "$VPN/l2tp"),
        ros("pppoe", "$VPN/pppoe"),
        ros("containers", "containers", "container docker контейнер"),
        ros("resources", "$DIAG/resource", "resource cpu ram memory uptime нагруз загруз памят процессор"),
        ros("logs", "$DIAG/log", "log logging журнал лог"),
        ros("netwatch", "$DIAG/netwatch"),
        ros("snmp", "$DIAG/snmp"),
        ros("upgrade", "getting-started/installation-and-upgrade/upgrade", "update обнов"),
        ros("routerboard", "getting-started/installation-and-upgrade/routerboot", "routerboot firmware прошив"),
        ros("backup", "getting-started/configuration-management/backup", "резерв бэкап"),
        ros("scripting", "developer-guides/scripting", "script скрипт"),
        ros("winbox", "management-tools/winbox", "винбокс"),
        ros("cmr", "management-tools/cmr"),
    ),
    Platform.OpenWrt to listOf(
        ReferencePage("network", "https://raw.githubusercontent.com/openwrt/netifd/master/DESIGN", "netifd interface"),
        ReferencePage("ubus", "https://openwrt.org/docs/techref/ubus", "rpcd"),
        ReferencePage("dns", "https://openwrt.org/docs/guide-user/base-system/dhcp", "dnsmasq dhcp"),
    ),
    Platform.Ssh to listOf(
        ReferencePage("interfaces", "https://docs.kernel.org/networking/statistics.html", "stats link интерфейс"),
        ReferencePage("sysctl", "https://docs.kernel.org/networking/ip-sysctl.html", "tcp udp forwarding ipv4 ipv6"),
    ),
    Platform.Opnsense to listOf(
        ReferencePage("gateways", OPN + "gateways.html", "gateway шлюз"),
        ReferencePage("firewall", OPN + "firewall.html", "nat rules правил"),
        ReferencePage("dns", OPN + "unbound.html", "unbound домен"),
    ),
    Platform.Pfsense to listOf(
        ReferencePage("connectivity", PF + "troubleshooting/connectivity.html", "ping internet"),
        ReferencePage("dns", PF + "services/dns/index.html", "unbound домен"),
    ),
    Platform.Vyos to listOf(
        ReferencePage("connectivity", VYOS + "troubleshooting/connectivity.html", "ping traceroute"),
        ReferencePage("ethernet", VYOS + "configuration/interfaces/ethernet.html", "interface интерфейс"),
    ),
    Platform.Keenetic to listOf(ReferencePage("diagnostics", "https://support.keenetic.com/hero/kn-1011/en/23130-diagnostics.html")),
    Platform.Snmp to listOf(ReferencePage("snmp", "https://www.rfc-editor.org/rfc/rfc3411.txt")),
    Platform.SwOs to listOf(ReferencePage("swos", "https://help.mikrotik.com/docs/spaces/SWOS/overview")),
    Platform.Upnp to listOf(ReferencePage("upnp", "https://openconnectivity.org/developer/specifications/upnp-resources/upnp/")),
)

internal fun referencePages(platform: Platform, question: String? = null): List<ReferencePage> {
    val available = pages.getValue(platform)
    if (question == null) return available
    val terms = words(question)
    return available.map { it to it.score(terms) }.filter { it.second > 0 }.sortedByDescending { it.second }
        .take(2).map { it.first }.ifEmpty { listOf(available.first()) }
}
