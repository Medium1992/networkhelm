package com.vasmarfas.networkhelm.openwrt

import com.vasmarfas.networkhelm.model.Argument
import com.vasmarfas.networkhelm.model.ValueType

internal val optionalUbus = setOf(UbusStatus.NOT_FOUND, UbusStatus.METHOD_NOT_FOUND, UbusStatus.NOT_SUPPORTED, UbusStatus.PERMISSION_DENIED)

private val fields = mapOf(
    "dhcp/host" to "name mac ip dns leasetime duid hostid tag",
    "dhcp/domain" to "name ip",
    "dhcp/dhcp" to "interface ignore start limit leasetime dynamicdhcp force dhcpv4 dhcpv6 ra ndp dhcp_option",
    "dhcp/dnsmasq" to "domain local server domainneeded boguspriv rebind_protection localservice cachesize port",
    "firewall/defaults" to "input output forward synflood_protect drop_invalid",
    "firewall/zone" to "name network input output forward masq mtu_fix",
    "firewall/forwarding" to "src dest enabled",
    "firewall/rule" to "name enabled family proto src src_ip src_port dest dest_ip dest_port target log",
    "firewall/redirect" to "name enabled family proto src src_ip src_dport dest dest_ip dest_port target reflection",
    "firewall/nat" to "name enabled family proto src src_ip src_port dest_ip dest_port target snat_ip snat_port",
    "firewall/ipset" to "name enabled family match entry",
    "network/interface" to "proto device auto disabled ipaddr netmask gateway dns ip6addr ip6gw ip6assign mtu metric",
    "network/device" to "name type ports mtu macaddr",
    "network/bridge-vlan" to "device vlan ports local",
    "network/route" to "interface target gateway metric table disabled",
    "network/route6" to "interface target gateway metric table disabled",
    "wireless/wifi-iface" to "device mode ssid network encryption key hidden isolate disabled",
    "dropbear/dropbear" to "enable Interface Port PasswordAuth RootPasswordAuth RootLogin",
    "system/system" to "hostname timezone zonename log_size log_ip log_port",
    "system/timeserver" to "enabled enable_server server",
    "pbr/policy" to "name enabled interface src_addr src_port dest_addr dest_port proto",
    "pbr/dns_policy" to "name enabled src_addr dest_dns",
    "pbr/include" to "path enabled",
    "travelmate/uplink" to "enabled device ssid bssid",
    "ubootenv/ubootenv" to "dev offset envsize secsize numsec",
    "ubihealthd/ubi-device" to "device enable",
    "snmpd/com2sec" to "secname source community",
).mapValues { it.value.split(' ') }

internal fun basicFields(config: String, type: String) = fields["$config/$type"].orEmpty()

private val optionLabels = mapOf(
    "proto" to "Protocol", "ipaddr" to "IPv4 address", "ip6addr" to "IPv6 address", "ip6gw" to "IPv6 gateway",
    "ip6prefix" to "IPv6 prefix", "macaddr" to "MAC address", "mac" to "MAC address", "ip" to "IP address",
    "leasetime" to "Lease time", "ssid" to "SSID", "bssid" to "BSSID", "mtu" to "MTU", "dns" to "DNS",
    "src" to "Source zone", "dest" to "Destination zone", "src_ip" to "Source IP", "dest_ip" to "Destination IP",
    "src_dport" to "External port", "src_port" to "Source port", "dest_port" to "Destination port",
    "masq" to "Masquerading", "conffile" to "Configuration file", "envsize" to "Environment size",
    "secsize" to "Sector size", "numsec" to "Sector count", "txpower" to "Transmit power", "htmode" to "Channel width",
    "dynamicdhcp" to "Dynamic DHCP", "dhcp_option" to "DHCP options", "dhcpv4" to "DHCPv4", "dhcpv6" to "DHCPv6",
    "duid" to "DUID", "hostid" to "Host ID", "ndp" to "NDP", "ra" to "Router advertisements", "ra_flags" to "RA flags",
    "defaultroute" to "Default route", "peerdns" to "Use peer DNS", "ip4table" to "IPv4 routing table", "ip6table" to "IPv6 routing table",
    "ip6assign" to "IPv6 assignment length", "ip6hint" to "IPv6 assignment hint", "ip6class" to "IPv6 prefix class",
    "cachesize" to "Cache size", "leasefile" to "Lease file", "dhcpleasemax" to "Maximum leases", "logdhcp" to "Log DHCP",
    "logqueries" to "Log DNS queries", "domainneeded" to "Require domain", "boguspriv" to "Filter private reverse lookups",
    "src_addr" to "Source address", "dest_addr" to "Destination address", "src_mac" to "Source MAC address",
    "snat_ip" to "Rewrite IP", "snat_port" to "Rewrite port", "mtu_fix" to "MSS clamping", "macfilter" to "MAC filter",
)

internal fun Argument.grouped(config: String, type: String): Argument {
    val group = when ("$config/$type") {
        "network/interface" -> when {
            name in listOf("proto", "device", "auto", "disabled", "username", "password", "private_key") -> "General"
            name.startsWith("ip6") || name.startsWith("ipv6") || name.startsWith("dhcpv6") -> "IPv6"
            name in listOf("ipaddr", "netmask", "gateway", "broadcast", "pointopoint") -> "IPv4"
            name in listOf("dns", "dns_search", "peerdns", "dns_metric", "metric", "defaultroute", "ip4table") -> "DNS / Routing"
            else -> "Advanced"
        }
        "network/device" -> if (name in basicFields(config, type)) "General" else "Advanced"
        "dhcp/dhcp" -> when (name) {
            "interface", "ignore", "start", "limit", "leasetime", "force", "dynamicdhcp", "dhcpv4" -> "General"
            "dhcpv6", "ra", "ndp", "ra_flags", "ra_management", "master", "dns" -> "IPv6"
            else -> "Advanced"
        }
        "dhcp/dnsmasq" -> when (name) {
            "domain", "local", "server", "domainneeded", "boguspriv", "rebind_protection", "localservice", "cachesize", "port" -> "DNS"
            "authoritative", "leasefile", "readethers", "dhcpleasemax", "dhcpscript", "logdhcp" -> "DHCP"
            else -> "Advanced"
        }
        "wireless/wifi-iface" -> when (name) {
            "mode", "device", "network", "ssid", "bssid", "disabled", "hidden" -> "General"
            "key", "encryption", "isolate", "ieee80211w", "wps_pushbutton", "macfilter", "maclist" -> "Security"
            else -> "Advanced"
        }
        "firewall/rule", "firewall/redirect", "firewall/nat", "pbr/policy" -> when {
            name in basicFields(config, type) && name !in listOf("log", "reflection") -> "General"
            name in listOf("start_time", "stop_time", "start_date", "stop_date", "weekdays", "monthdays", "utc_time") -> "Time"
            else -> "Advanced"
        }
        else -> null
    }
    return copy(tab = group, label = label ?: optionLabels[name])
}

internal fun fieldSource(config: String, type: String, name: String): String? = when {
    config == "firewall" && name in listOf("src", "dest") -> "CBI.ZoneSelect"
    name == "network" && config in listOf("firewall", "wireless") -> "CBI.NetworkSelect"
    name == "interface" && config in listOf("network", "dhcp", "pbr", "ttyd") -> "CBI.NetworkSelect"
    name == "Interface" && config == "dropbear" -> "CBI.NetworkSelect"
    config == "network" && (name == "device" || name == "ports" && type == "device") -> "CBI.DeviceSelect"
    else -> null
}

private val flags = setOf(
    "hidden", "isolate", "ignore", "force", "auto", "dynamicdhcp", "masq", "mtu_fix", "reflection",
    "synflood_protect", "drop_invalid", "localservice", "domainneeded", "boguspriv", "rebind_protection",
    "authoritative", "expandhosts", "readethers", "noresolv", "enable_server", "redirect_https", "no_dirlists",
    "advanced_mode", "auto_search", "login_check_for_upgrades", "upgrade_packages",
)
private val sensitive = setOf("password", "passwd", "secret", "private_key", "preshared_key", "community", "auth_pass", "priv_pass", "token")
private val policies = listOf("ACCEPT", "REJECT", "DROP")

internal fun Argument.protectedField(config: String): Argument {
    val lower = name.lowercase()
    if (lower !in sensitive && !lower.endsWith("_password") && !lower.endsWith("_secret") &&
        !(config == "wireless" && lower in listOf("key", "key1", "key2", "key3", "key4"))) return this
    return copy(type = ValueType.Secret, choices = emptyList(), labels = emptyMap(), default = null, placeholder = null)
}

internal fun basicArgument(config: String, type: String, name: String, sections: List<UciSection>, datatype: String?): Argument {
    val values = sections.mapNotNull { it.options[name] }
    val typed = datatype?.let { uciArgument(name, it) }
    val many = sections.any { name in it.lists } || values.isEmpty() && when (config) {
        "dhcp" -> name in listOf("server", "dhcp_option")
        "network" -> name in listOf("ports", "dns")
        "system" -> name == "server"
        "firewall" -> name in listOf("network", "entry", "match")
        else -> false
    }
    val choices = when {
        config == "firewall" && name in listOf("input", "output", "forward") -> policies
        config == "firewall" && name == "family" -> listOf("any", "ipv4", "ipv6")
        config == "firewall" && name == "proto" -> listOf("tcp", "udp", "icmp", "icmpv6", "all")
        config == "firewall" && name == "target" -> when (type) {
            "redirect" -> listOf("DNAT", "SNAT")
            "nat" -> listOf("SNAT", "MASQUERADE", "ACCEPT")
            else -> policies + listOf("NOTRACK", "MARK", "DSCP")
        }
        config == "dhcp" && name in listOf("dhcpv6", "ra", "ndp") -> listOf("disabled", "server", "relay", "hybrid").filterNot { name == "ndp" && it == "server" }
        config == "wireless" && name == "mode" -> listOf("ap", "sta", "mesh", "adhoc", "monitor")
        config == "network" && name == "type" -> listOf("bridge", "8021q", "8021ad", "macvlan", "veth")
        else -> emptyList()
    }
    val argument = when {
        typed?.type is ValueType.Many -> typed
        many -> Argument(name, ValueType.Many(typed?.type ?: ValueType.Text(), LIST))
        config == "dropbear" && name in listOf("PasswordAuth", "RootPasswordAuth", "RootLogin") &&
            values.all { it == "on" || it == "off" } -> Argument(name, ValueType.Flag, listOf("on", "off"))
        typed != null && typed.type !is ValueType.Text -> typed
        (name in flags || config == "dhcp" && type == "host" && name == "dns") &&
            values.all { it == "0" || it == "1" } && (values.isNotEmpty() || name in basicFields(config, type)) -> Argument(name, ValueType.Flag)
        else -> uciSwitch(name, values) ?: typed ?: Argument(name, ValueType.Text())
    }
    return if (choices.isEmpty() || argument.choices.isNotEmpty()) argument else argument.copy(choices = choices)
}
