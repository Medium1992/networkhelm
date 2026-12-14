package com.vasmarfas.networkhelm.ui.assistant

import com.vasmarfas.networkhelm.app.isMacAddress
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.Filter
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.nettools.Ipv4
import com.vasmarfas.networkhelm.nettools.Ipv6Address
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.ui.fleet.nativeOpenWrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put

private val addresses = setOf(
    "address", "network", "gateway", "dst-address", "src-address", "src_ip", "dest_ip", "to-addresses",
    "to", "from", "destination", "source", "mask", "netmask", "ipaddr", "ipv4", "ipv6", "ipv6-address", "pref-src",
    "reply-src-address", "reply-dst-address", "active-address", "address-pool", "forward-to", "available-from", "local-address", "remote-address",
    "servers", "dynamic-servers", "name-server", "listen-address", "allow-from", "primary-dns", "secondary-dns", "dns-server", "ntp-server",
)
private val flags = setOf(
    "active", "disabled", "enabled", "invalid", "dynamic", "passthrough", "log", "use-peer-dns", "add-default-route",
    "allow-remote-requests", "verify-doh-cert", "vlan-filtering", "ingress-filtering", "fasttrack", "hw", "v6", "fib", "static",
    "seen-reply", "assured", "confirmed", "srcnat", "dstnat", "hw-offload", "match-subdomain", "complete", "dhcp", "running", "blackhole",
)
private val numbers = setOf(
    "mtu", "actual-mtu", "l2mtu", "vlan-id", "vlan-ids", "pvid", "distance", "metric", "scope", "target-scope",
    "src-port", "dst-port", "port", "to-ports", "to-port", "from-port", "src_port", "dest_port", "new-mss",
    "bytes", "packets", "cache-size", "cache-used", "max-udp-packet-size", "max-concurrent-queries", "max-concurrent-tcp-sessions",
    "subnet", "nftables-rules", "iptables-rules", "ip6tables-rules", "number", "total-entries", "max-entries",
    "orig-packets", "repl-packets", "orig-bytes", "repl-bytes", "orig-fasttrack-packets", "repl-fasttrack-packets",
    "orig-fasttrack-bytes", "repl-fasttrack-bytes", "reply-src-port", "reply-dst-port", "priority", "dropped", "queued-packets",
    "queued-bytes", "packet-rate", "max-limit", "limit-at", "tx-queue-drop", "rx-fcs-error", "rx-overflow", "tx-underrun",
)
private val vocabulary = setOf(
    "true", "false", "yes", "no", "on", "off", "main", "default", "bound", "waiting", "searching", "stopped",
    "accept", "reject", "drop", "return", "jump", "log", "passthrough", "fasttrack-connection", "notrack", "invalid",
    "src-nat", "dst-nat", "netmap", "redirect", "masquerade", "same", "tarpit", "add-src-to-address-list", "add-dst-to-address-list",
    "mark-connection", "mark-packet", "mark-routing", "route", "change-mss", "clamp-to-pmtu", "change-ttl", "change-dscp",
    "input", "forward", "output", "prerouting", "postrouting", "srcnat", "dstnat", "local", "pass", "allow", "deny", "block",
    "established", "related", "new", "untracked", "ping", "arp", "none", "in", "out", "static", "dhcp", "connected",
    "unicast", "blackhole", "prohibit", "unreachable", "lookup", "lookup-only-in-table", "ra", "boot", "bgp", "ospf", "rip",
    "tcp", "udp", "tcp/udp", "icmp", "icmpv6", "ipv6-icmp", "gre", "ipsec-esp", "ipsec-ah", "any", "inet", "inet6", "inet46",
    "ipv4", "ipv6", "syn", "ack", "fin", "rst", "urg", "psh", "all", "both", "up", "down", "disabled", "running", "active",
    "ufw", "firewalld", "nftables", "iptables", "ether", "ethernet", "bridge", "vlan", "wireguard", "pppoe-out", "wlan", "wifi", "loopback",
    "a", "aaaa", "cname", "fwd", "mx", "ns", "srv", "txt", "nxdomain", "reachable", "stale", "incomplete", "failed", "permanent", "probe",
    "syn-sent", "syn-received", "fin-wait", "time-wait", "close-wait", "last-ack", "close", "ipsec", "resolve", "dynamic",
)
private val categories = setOf(
    "type", "protocol", "ipprotocol", "proto", "direction", "action", "chain", "target", "family", "status",
    "connection-state", "connection-nat-state", "ipsec-policy", "tcp-flags", "tcp-state", "check-gateway", "manager", "ufw", "firewalld",
)
private val references = setOf(
    "interface", "in-interface", "out-interface", "actual-interface", "bridge", "device", "gateway", "immediate-gw", "vrf",
    "in-interface-list", "out-interface-list", "list", "src-address-list", "dst-address-list", "address-list",
    "connection-mark", "new-connection-mark", "packet-mark", "new-packet-mark", "routing-table", "table", "routing-mark", "new-routing-mark",
    "chain", "jump-target", "server", "parent", "default-name", "l3-device", "master-interface",
)
private val members = setOf("tagged", "untagged", "current-tagged", "current-untagged", "include", "exclude", "packet-marks", "interfaces")
private val durations = setOf("timeout", "ttl", "expires-after", "lease-time", "expires-in", "query-server-timeout", "query-total-timeout", "cache-max-ttl")
private val duration = Regex("[0-9][0-9.wdhms:]{0,40}")
private val rate = Regex("[0-9]+(?:[.][0-9]+)?[kKMGT]?bps")
private val dnsName = Regex("[a-zA-Z0-9_-]+(?:[.][a-zA-Z0-9_-]+)*[.]?")
private val ruleCounters = listOf("bytes", "packets")
private val firewallTables = setOf("filter", "nat", "mangle", "raw")
private val integers = Regex("[0-9][0-9,-]*")
private val capacity = Regex("[0-9]+(?:[.][0-9]+)?[KMGT]?i?B")
private val ip = Regex("[0-9A-Fa-f:.]+(/[0-9]{1,3})?")

internal fun deviceLabel(text: String): Boolean =
    text.length in 1..128 && text.isNotBlank() && "://" !in text && text.all { it.isLetterOrDigit() || it in " ._-:/+@%()<>#" }

private fun endpoint(text: String): Boolean {
    val host = text.substringBeforeLast(':', "").removeSurrounding("[", "]")
    val port = text.substringAfterLast(':').toIntOrNull() ?: return false
    return port in 0..65535 && (Ipv4.parse(host) != null || Ipv6Address.parse(host) != null)
}

private fun network(text: String): Boolean {
    if (!ip.matches(text)) return false
    val host = text.substringBefore('/')
    val prefix = if ('/' in text) text.substringAfter('/').toIntOrNull() ?: return false else 0
    return if (':' in host) prefix <= 128 && Ipv6Address.parse(host) != null else prefix <= 32 && Ipv4.parse(host) != null
}

private fun DeviceSession.sections() = when (device.platform) {
    Platform.RouterOs -> listOf(
        "ip/address", "ip/route", "ip/dns", "ip/firewall/filter", "ip/firewall/nat", "ip/firewall/mangle",
        "ip/firewall/raw", "routing/rule", "ip/dhcp-client", "ipv6/address", "ipv6/route", "ipv6/firewall/filter",
        "interface/list/member", "interface/vlan", "interface/bridge/port", "interface/bridge/vlan",
        "ip/dhcp-server/network", "ipv6/firewall/mangle", "ipv6/firewall/raw", "ip/firewall/connection/tracking",
    )
    Platform.OpenWrt -> if (nativeOpenWrt) {
        listOf("status/addresses", "status/routes", "status/routes6", "firewall/rule", "firewall/nat", "network/route", "network/route6")
    } else listOf("ip/address", "ip/route", "ip/dns", "ip/firewall/filter", "ip/firewall/nat")
    Platform.Ssh -> listOf("ip/address", "ip/route", "ipv6/address", "ipv6/route", "firewall", "firewall/ufw")
    Platform.Keenetic -> listOf("ip/route", "show/ip/name-server")
    Platform.Vyos -> listOf("status/routes", "service/dns/forwarding")
    Platform.Pfsense -> listOf("interfaces/overview", "routing/route", "firewall/rule")
    Platform.Opnsense -> listOf("interfaces/overview", "routes/routes", "firewall/filter")
    Platform.Snmp, Platform.Upnp -> emptyList()
    Platform.SwOs -> listOf("interface/bridge/host")
}

internal class DeviceContext(private val session: DeviceSession) {
    private val sections = session.sections()
    val paths = if (session.device.platform == Platform.RouterOs) sections + listOf(
        "ip/dns/static", "ip/dns/cache", "routing/table", "ip/firewall/address-list", "ip/firewall/connection",
        "ip/arp", "ip/dhcp-server", "ip/dhcp-server/lease", "ip/service", "ip/vrf", "interface/list", "interface/bridge",
        "interface/ethernet", "interface/bonding", "ipv6/firewall/address-list", "ipv6/firewall/nat", "ipv6/neighbor",
        "ipv6/dhcp-client", "queue/simple", "queue/tree",
    ) else sections
    private val lock = Mutex()

    private fun value(section: String, row: Item, field: String, raw: String): String? {
        if (raw.isBlank() || raw.length > 180) return null
        val negation = if (raw.startsWith('!')) "!" else ""
        val text = raw.removePrefix("!")
        val clean = when {
            field == "enabled" && text == "auto" -> text
            section == "interface/bridge/host" && field == "mac-address" && isMacAddress(text) -> text
            section == "interface/bridge/host" && field == "bridge-port" && integers.matches(text) -> text
            section == "interface/bridge/host" && field == "on-interface" -> text.takeIf(::deviceLabel)
            section == "interface/bridge/host" && field == "status" && text in setOf("learned", "self", "management", "invalid", "other") -> text
            field in flags -> text.takeIf { it in setOf("true", "false", "yes", "no", "0", "1") }
            field in numbers && integers.matches(text) -> text
            (field == "cache-size" || field == "cache-used") && capacity.matches(text) -> text
            field in addresses && text.split(',').all { network(it.trim()) } -> text
            section == "ip/firewall/connection" && field in addresses && endpoint(text) -> text
            section.endsWith("/address-list") && field == "address" && dnsName.matches(text) -> text
            section.startsWith("ip/dns/") && field in setOf("name", "cname") && dnsName.matches(text) -> text
            section == "ip/dns/cache" && field == "data" -> when (row["type"]?.uppercase()) {
                "A", "AAAA" -> text.takeIf(::network)
                "CNAME" -> text.takeIf(dnsName::matches)
                else -> null
            }
            field in references || field == "name" && !section.startsWith("ip/dns/") -> text.takeIf(::deviceLabel)
            field in members && text.split(',').all(::deviceLabel) -> text
            field in durations && duration.matches(text) -> text
            (field == "orig-rate" || field == "repl-rate") && rate.matches(text) -> text
            field == "use-doh-server" -> "configured"
            field == "new-mss" && text == "clamp-to-pmtu" -> text
            field in categories && text.lowercase().split(',').all { it.removePrefix("!") in vocabulary } -> text
            else -> null
        }
        return clean?.let { negation + it }
    }

    private suspend fun rows(section: String, offset: Int, preview: Boolean, search: String): JsonObject {
        val limit = minOf(if (preview) 6 else 24, 4096 - offset)
        val path = MenuPath.parse(section)
        val ros = session.device.platform == Platform.RouterOs
        val route = ros && (section == "ip/route" || section == "ipv6/route")
        val count = if (route) try {
            session.count(path)
        } catch (e: DeviceException) {
            null
        } else null
        val prefix = search.takeIf { route && '/' in it && network(it) }
        val filter = if (route && (prefix != null || count == null || count > 4096)) {
            Filter.Equals("dst-address", prefix ?: if (section == "ip/route") "0.0.0.0/0" else "::/0")
        } else null
        val searching = search.isNotEmpty() && prefix == null
        val partial = mutableListOf<Item>()
        val event = session.watch(path, filter).first {
            when (it) {
                is ListEvent.Progress -> {
                    val needed = if (searching) 4097 else offset + limit + if (it.total > 0) 0 else 1
                    partial.addAll(it.added.take((needed - partial.size).coerceAtLeast(0)))
                    partial.size >= needed
                }
                is ListEvent.Snapshot -> true
                else -> false
            }
        }
        val source = (event as? ListEvent.Snapshot)?.items ?: partial
        val size = if (event is ListEvent.Progress) event.total.takeIf { it > 0 } else source.size
        val truncated = (size ?: source.size) > 4096
        val items = if (searching) source.take(4096).filterIndexed { index, row ->
            if (index % 128 == 0) yield()
            row.values.any { (field, raw) ->
                raw.contains(search, ignoreCase = true) && value(section, row, field, raw)?.contains(search, ignoreCase = true) == true
            }
        } else source
        val total = if (searching) items.size.takeUnless { truncated } else size
        val slice = items.subList(offset.coerceAtMost(items.size), minOf(items.size, offset + limit))
        val stats = !preview && ros && session.capabilities.streamingCommands && section.contains("/firewall/") &&
            section.substringAfterLast('/') in firewallTables && slice.isNotEmpty()
        val counters = if (stats) try {
            withTimeoutOrNull(1400L) {
                session.counters(path, ruleCounters, Filter.Or(slice.map { Filter.Equals(".id", it.id) })).firstOrNull()
            }
        } catch (e: DeviceException) {
            null
        } else null
        val page = mutableListOf<JsonElement>()
        var left = if (preview) 1050 else 5600
        for (row in slice) {
            val data = buildMap {
                for ((field, raw) in row.values) value(section, row, field, raw)?.let { put(field, it) }
                for ((field, raw) in counters?.get(row.id).orEmpty()) {
                    if (field in ruleCounters && integers.matches(raw) && raw.length <= 32) put(field, raw)
                }
            }
            val item = Json.encodeToJsonElement(data)
            left -= item.toString().length
            if (left < 0 && page.isNotEmpty()) break
            page.add(item)
        }
        return buildJsonObject {
            if (filter != null) {
                if (prefix == null) put("defaultRoutesOnly", true) else put("destination", prefix)
                count?.let { put("allRoutes", it) }
            }
            if (searching) put("searched", minOf(source.size, 4096))
            if (truncated) put("truncated", true)
            if (stats) put("liveCounters", !counters.isNullOrEmpty())
            if (total != null) put("total", total)
            put("offset", offset)
            put("rows", JsonArray(page))
            val next = offset + page.size
            if (next < (total ?: items.size) && next < 4096 && next > offset) put("next", next)
        }
    }

    suspend fun page(section: String, offset: Int, preview: Boolean = false, filter: String = ""): JsonElement {
        require(section in paths && offset in 0 until 4096 && filter.length <= 128)
        return try {
            withTimeoutOrNull(if (preview) 1500L else 5000L) {
                rows(section, offset, preview, filter.trim())
            } ?: JsonPrimitive("timeout")
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            JsonPrimitive("timeout")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            JsonNull
        }
    }

    suspend fun summary(check: () -> Unit): JsonObject {
        val data = mutableMapOf<String, JsonElement>()
        val slots = Semaphore(if (session.device.platform == Platform.RouterOs) 4 else 1)
        withTimeoutOrNull(5500L) {
            for (section in sections) launch {
                slots.withPermit {
                    check()
                    val result = page(section, 0, preview = true)
                    lock.withLock { data[section] = result }
                }
            }
        }
        return JsonObject(sections.associateWith { data[it] ?: JsonNull })
    }
}
