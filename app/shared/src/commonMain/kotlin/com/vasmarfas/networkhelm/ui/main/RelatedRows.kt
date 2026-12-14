package com.vasmarfas.networkhelm.ui.main

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.app.isMacAddress
import com.vasmarfas.networkhelm.app.parseAddress
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Filter
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.nettools.Ipv4
import com.vasmarfas.networkhelm.nettools.Ipv6Address
import com.vasmarfas.networkhelm.nettools.MacAddress
import com.vasmarfas.networkhelm.packs.MenuEntry
import com.vasmarfas.networkhelm.routeros.RouterOsVersion
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.ui.kit.Button
import com.vasmarfas.networkhelm.ui.kit.hand
import com.vasmarfas.networkhelm.ui.theme.Theme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.list_read_failed
import networkhelm.app.shared.generated.resources.table_cached
import networkhelm.app.shared.generated.resources.table_expired
import networkhelm.app.shared.generated.resources.table_live_rows
import networkhelm.app.shared.generated.resources.table_loading
import networkhelm.app.shared.generated.resources.table_missing
import networkhelm.app.shared.generated.resources.table_no_access
import networkhelm.app.shared.generated.resources.table_no_matches
import networkhelm.app.shared.generated.resources.table_previous
import networkhelm.app.shared.generated.resources.table_select_client
import networkhelm.app.shared.generated.resources.table_update

internal class Lookup(
    val path: String,
    val title: String,
    val where: Map<String, String>,
    val fields: List<String>,
)

internal class Match(val arguments: Map<String, String>, val values: Map<String, String>) {
    val text: String get() = values.entries.joinToString("   ") { "${it.key}=${it.value}" }

    fun entry(lookup: Lookup, recall: Recall?, separate: Boolean): MenuEntry {
        val native = recall?.sources?.get(lookup.path)
        val fields = if (native != null && lookup.path == "ip/arp") {
            arguments.mapKeys { if (it.key == "address") "ip-address" else it.key }
        } else arguments
        return MenuEntry(lookup.title, native ?: lookup.path, arguments = fields, window = if (separate) FILTERED_ROWS else null)
    }
}

internal class Matches(val rows: List<Match> = emptyList(), val age: Long? = null, val error: StringResource? = null)

internal fun relatedPath(path: String): String {
    if (!path.startsWith("native/")) return path
    val tab = path.substringAfter("native/").substringAfter('/').substringAfter('/')
    return when (tab) {
        "arp/arp-list" -> "ip/arp"
        "dhcp-server/leases" -> "ip/dhcp-server/lease"
        "dhcp-server/dhcp" -> "ip/dhcp-server"
        "bridge/hosts" -> "interface/bridge/host"
        "bridge/ports" -> "interface/bridge/port"
        "bridge/bridge" -> "interface/bridge"
        "wifi/registration", "wifi/registration-table" -> "interface/wifi/registration-table"
        "wifiwave2/registration", "wifiwave2/registration-table" -> "interface/wifiwave2/registration-table"
        "wireless/registration", "wireless/registration-table" -> "interface/wireless/registration-table"
        "capsman/registration", "capsman/registration-table" -> "caps-man/registration-table"
        "firewall/address-lists" -> if (path.startsWith("native/20/48/")) "ipv6/firewall/address-list" else "ip/firewall/address-list"
        "neighbors/neighbor-list" -> "ipv6/neighbor"
        "neighbors/neighbors" -> "ip/neighbor"
        "hotspot/active" -> "ip/hotspot/active"
        "hotspot/hosts" -> "ip/hotspot/host"
        "hotspot/ip-bindings" -> "ip/hotspot/ip-binding"
        "wifi/wifi" -> "interface/wifi"
        "wireless/wireless" -> "interface/wireless"
        "interfaces/interface" -> "interface"
        "interfaces/eoip-tunnel" -> "interface/eoip"
        else -> if (tab.startsWith("interfaces/") && tab != "interfaces/interface-list") "interface/" + tab.substringAfter('/') else path
    }
}

internal val interfacePaths = setOf(
    "interface", "interface/ethernet", "interface/vlan", "interface/bridge", "interface/bonding",
    "interface/wifi", "interface/wifiwave2", "interface/wireless", "interface/wireguard", "interface/vrrp", "interface/eoip",
    "interface/vxlan", "interface/veth", "interface/macsec", "interface/macvlan", "interface/lte",
    "interface/gre", "interface/ipip", "interface/gre-tunnel", "interface/ip-tunnel",
)

internal fun interfaceLookups(name: String): List<Lookup> {
    val where = mapOf("interface" to name)
    return listOf(
        Lookup("interface/bridge/port", "Bridge Ports", where, listOf("interface", "bridge", "pvid", "disabled")),
        Lookup("interface/vlan", "VLAN", where, listOf("interface", "name", "vlan-id", "disabled")),
        Lookup("interface/list/member", "Interface Lists", where, listOf("interface", "list", "dynamic")),
        Lookup("ip/address", "IP Addresses", where, listOf("interface", "address", "network", "disabled")),
        Lookup("ip/dhcp-server", "DHCP Server", where, listOf("interface", "name", "address-pool", "disabled")),
        Lookup("ip/dhcp-client", "DHCP Client", where, listOf("interface", "address", "status", "disabled")),
    )
}

private val deviceMacFields = listOf("active-mac-address", "mac-address", "client-mac-address", "mac", "mac_address", "hw_address", "link-layer-address")
private val deviceIpFields = listOf("active-address", "address", "ip-address", "ip", "ip_address", "ipv6-address", "address6", "dhcpv4-ip")

private val compactMac = Regex("[0-9a-fA-F]{12}|[0-9a-fA-F]{4}(\\.[0-9a-fA-F]{4}){2}")

private fun normalizedMac(value: String?): String? {
    val raw = value?.trim() ?: return null
    if (!isMacAddress(raw) && !compactMac.matches(raw)) return null
    val hex = MacAddress.normalize(raw) ?: return null
    if (hex == "000000000000" || hex == "FFFFFFFFFFFF") return null
    return MacAddress.colon(hex)
}

internal fun clientMac(values: Map<String, String>): String? = deviceMacFields.firstNotNullOfOrNull { normalizedMac(values[it]) }

private fun clientIp(value: String?, scope: String? = null): String? {
    val text = value?.trim() ?: return null
    val endpoint = parseAddress(text.substringBefore('/')) ?: return null
    if (endpoint.port != null && '/' in text) return null
    val host = endpoint.host
    if (':' in host) {
        if ('/' in text && text.substringAfter('/') != "128") return null
        val literal = host.substringBefore('%')
        if (literal.any { it != ':' && it != '.' && it.digitToIntOrNull(16) == null }) return null
        if ('.' in literal.substringBeforeLast(':')) return null
        val ip = Ipv6Address.parse(literal) ?: return null
        if (ip.groups.all { it == 0 } || ip.groups[0] >= 0xff00) return null
        if ((0..4).all { ip.groups[it] == 0 } && ip.groups[5] == 0xffff) {
            return clientIp(Ipv4.format((ip.groups[6].toLong() shl 16) or ip.groups[7].toLong()))
        }
        val linkLocal = ip.groups[0] in 0xfe80..0xfebf
        val zone = if ('%' in host) host.substringAfter('%') else scope?.takeIf { linkLocal && it.isNotBlank() }
        if (zone == null) return ip.compressed()
        if (!linkLocal || zone.isBlank() || zone.any { it in "%:[]/" }) return null
        return "${ip.compressed()}%$zone"
    }
    if ('/' in text && text.substringAfter('/') != "32") return null
    return Ipv4.parse(host)?.takeIf { it != 0L && it < 0xe0000000L }?.let(Ipv4::format)
}

internal fun clientAddress(values: Map<String, String>): String? = deviceIpFields.firstNotNullOfOrNull {
    clientIp(values[it], values["interface"] ?: values["intf_description"])
}

internal fun clientHost(values: Map<String, String>) = listOf("active-host-name", "host-name", "hostname", "identity")
    .firstNotNullOfOrNull { values[it]?.takeIf(String::isNotBlank) }

internal fun clientComment(values: Map<String, String>) = listOf("comment", "description", "descr")
    .firstNotNullOfOrNull { values[it]?.takeIf(String::isNotBlank) }

internal fun clientEntry(title: String, values: Map<String, String>): MenuEntry? {
    val mac = clientMac(values)
    val ip = clientAddress(values)
    if (mac == null && ip == null) return null
    val arguments = buildMap {
        if (mac != null) put("mac-address", mac)
        if (ip != null) put("address", ip)
        clientHost(values)?.let { put("host-name", it) }
        clientComment(values)?.let { put("comment", it) }
    }
    return MenuEntry(title, window = CLIENT_WINDOW, arguments = arguments)
}

private val addresses = setOf(
    "ip/arp", "ip/dhcp-server/lease", "ip/neighbor", "ip/firewall/address-list", "ip/hotspot/active",
    "ip/hotspot/host", "ip/hotspot/ip-binding", "ipv6/neighbor", "ipv6/firewall/address-list", "ip/dns/static",
    "ip/kid-control/device", "status/neighbors", "status/neighbors6", "status/dhcp-leases", "status/arp",
    "dhcp/host", "show/ip/arp", "show/ip/dhcp/bindings", "ip/dhcp/host", "clients", "traffic",
    "diagnostics/arp", "diagnostics/ndp", "kea/reservation",
)

internal fun clientEntries(title: String, path: String, values: Map<String, String>): List<MenuEntry> {
    val keys = if (path == "ip/socket") listOf("remote-address") else listOf("src-address", "dst-address")
    val ends = keys.mapNotNull { clientIp(values[it]) }.distinct()
    if (ends.isNotEmpty()) return ends.map { ip ->
        MenuEntry("$title ($ip)", window = CLIENT_WINDOW, arguments = mapOf("address" to ip))
    }
    if (path in interfacePaths || path == "interface/virtual" || path == "interfaces/overview" || path == "network/device") return emptyList()
    val address = path in addresses || path.endsWith("/cmr-devices/devices")
    if (!address && deviceMacFields.none { it in values }) return emptyList()
    val entry = clientEntry(title, values) ?: return emptyList()
    if (!address && "mac-address" !in entry.arguments) return emptyList()
    return listOf(entry)
}

internal fun clientLookups(row: Item, platform: Platform = Platform.RouterOs, version: String = ""): List<Lookup> {
    val mac = clientMac(row.values)
    val ip = clientAddress(row.values)
    if (mac == null && ip == null) return emptyList()
    val v6 = ip?.contains(':') == true
    return buildList {
        fun source(path: String, title: String, fields: String, hardware: String = "mac-address", address: String = "address") {
            val names = fields.split(' ') + listOf("comment", "description", "descr")
            val where = when {
                mac != null && hardware in names -> hardware to mac
                ip != null && address in names -> address to ip
                else -> return
            }
            val terms = buildMap {
                put(where.first, where.second)
                if ("active-${where.first}" in names) put("active-${where.first}", where.second)
            }
            add(Lookup(path, title, terms, names))
        }
        when (platform) {
            Platform.RouterOs -> {
                if (!v6 || mac != null) {
                    source("ip/dhcp-server/lease", "DHCP Leases", "host-name active-host-name active-address address active-mac-address mac-address active-server server status last-seen")
                    source("ip/arp", "ARP", "address mac-address interface vrf status")
                }
                if (v6 || mac != null) source("ipv6/neighbor", "IPv6 Neighbors", "address mac-address interface bridge-port vrf status host-name")
                source("interface/bridge/host", "Bridge Hosts", "mac-address bridge vid on-interface age")
                source("ip/neighbor", "Neighbors", "mac-address address identity interface platform board version")
                if (!v6 || mac != null) {
                    source("ip/hotspot/host", "Hotspot Hosts", "mac-address address to-address server uptime")
                    source("ip/hotspot/active", "Hotspot Active", "mac-address address server uptime")
                    source("ip/hotspot/ip-binding", "Hotspot IP Bindings", "mac-address address to-address server type")
                }
                source("ip/kid-control/device", "Kid Control", "mac-address name user")
                val radio = "mac-address interface ssid signal signal-strength rx-signal tx-signal signal-to-noise " +
                    "tx-rate rx-rate tx-ccq rx-ccq band channel frequency channel-width auth-type vlan-id uptime last-activity " +
                    "signal-per-link tx-rate-per-link rx-rate-per-link mld-interfaces"
                val wifi = RouterOsVersion.parse(version)?.let { it.major == 7 && it.minor < 13 } == true
                val menu = if (wifi) "wifiwave2" else "wifi"
                val label = if (wifi) "WiFi Wave2" else "WiFi"
                source("interface/$menu/registration-table", label, radio)
                source("interface/wireless/registration-table", "Wireless", radio)
                source("caps-man/registration-table", "CAPsMAN", radio)
                val rules = "mac-address interface action disabled"
                source("interface/$menu/access-list", "$label Access List", rules)
                source("interface/wireless/access-list", "Wireless Access List", rules)
                source("caps-man/access-list", "CAPsMAN Access List", rules)
            }
            Platform.OpenWrt -> {
                if (!v6 || mac != null) {
                    source("status/dhcp-leases", "DHCP Leases", "address mac-address host-name expires")
                    source("status/neighbors", "ARP", "address mac-address interface flags")
                }
                if (v6 || mac != null) source("status/neighbors6", "IPv6 Neighbors", "address mac-address interface status")
                source("status/wireless-clients", "Wi-Fi", "interface mac-address ssid frequency channel signal connected-time rx-bytes tx-bytes rx-rate tx-rate")
            }
            Platform.Keenetic -> {
                source("clients", "Clients", "name ip mac segment connection online uptime access", "mac", "ip")
                source("show/ip/dhcp/bindings", "DHCP Leases", "ip mac hostname name expires", "mac", "ip")
                source("show/ip/arp", "ARP", "ip mac interface", "mac", "ip")
            }
            Platform.SwOs -> source("interface/bridge/host", "Hosts", "mac-address on-interface bridge-port status")
            Platform.Ssh, Platform.Snmp -> {
                if (!v6 || mac != null) source("ip/arp", "ARP", "address mac-address interface status")
                if (v6 || mac != null) source("ipv6/neighbor", "IPv6 Neighbors", "address mac-address interface status")
            }
            Platform.Opnsense -> {
                if (!v6 || mac != null) {
                    source("diagnostics/arp", "ARP", "ip mac intf_description hostname manufacturer expires", "mac", "ip")
                    source("kea/reservation", "Kea", "ip_address hw_address hostname subnet", "hw_address", "ip_address")
                }
                if (v6 || mac != null) source("diagnostics/ndp", "NDP", "ip mac intf_description manufacturer", "mac", "ip")
            }
            Platform.Pfsense -> source("diagnostics/arp", "ARP", "ip_address mac_address interface hostname expires type", "mac_address", "ip_address")
            Platform.Vyos -> {
                source("status/dhcp-leases", "DHCP Leases", "ip mac hostname state pool end", "mac", "ip")
                source("status/arp", "ARP", "address link-layer-address interface state", "link-layer-address")
            }
            Platform.Upnp -> source("ip/dhcp-server/lease", "DHCP Leases", "address mac-address host-name interface source expires-after active")
        }
    }
}

internal suspend fun Lookup.read(session: DeviceSession, cached: List<Item>?, age: Long?): Matches {
    val rows = cached ?: try {
        withTimeoutOrNull(8_000) {
            // other platforms filter locally, where MAC separators and IPv6 spellings can differ
            val filter = if (session.device.platform == Platform.RouterOs) {
                val terms = where.map { (key, value) -> Filter.Equals(key, if (key in deviceIpFields) value.substringBefore('%') else value) }
                terms.singleOrNull() ?: Filter.Or(terms)
            } else null
            val columns = fields.takeUnless { path == "interface/bridge/host" }
            val reply = session.watch(MenuPath.parse(path), filter, columns).firstOrNull { it is ListEvent.Snapshot }
            (reply as? ListEvent.Snapshot)?.items
        } ?: return Matches(error = Res.string.table_expired)
    } catch (e: DeviceException) {
        return Matches(error = when (e.category) {
            ErrorCategory.PermissionDenied -> Res.string.table_no_access
            ErrorCategory.MissingItem, ErrorCategory.Unsupported -> Res.string.table_missing
            else -> Res.string.list_read_failed
        })
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        return Matches(error = Res.string.list_read_failed)
    }
    val matches = rows.mapNotNull { item ->
        fun field(key: String) = when (key) {
            "address" -> item[key] ?: item["ip-address"]
            "host-name" -> item[key]?.takeIf(String::isNotBlank) ?: item["active-host-name"]
            else -> item[key]
        }
        val scope = if ("interface" in item.values) "interface" else "intf_description"
        val found = where.entries.firstOrNull { (key, value) ->
            val actual = field(key) ?: return@firstOrNull false
            when {
                key in deviceMacFields -> {
                    if (key == "mac-address" && normalizedMac(item["active-mac-address"])?.let { it != value } == true) return@firstOrNull false
                    actual.equals(value, ignoreCase = true) || (actual.length != 17 || actual[2] != ':') && normalizedMac(actual) == value
                }
                key in deviceIpFields -> {
                    if (key == "address" && clientIp(item["active-address"])?.let { it != value } == true) return@firstOrNull false
                    if (actual == value) return@firstOrNull true
                    val host = clientIp(actual, item[scope])
                    host == value || '%' !in value && host?.substringBefore('%') == value
                }
                else -> actual == value
            }
        } ?: return@mapNotNull null
        val values = buildMap {
            for (key in fields) field(key)?.takeIf { it.isNotBlank() }?.let { put(key, it) }
        }
        val arguments = buildMap {
            val actual = field(found.key).orEmpty()
            put(found.key, actual)
            if (found.key in deviceIpFields && '%' in found.value && '%' !in actual) item[scope]?.let { put(scope, it) }
        }
        Match(arguments, values)
    }
    if (cached != null || !path.endsWith("/registration-table") || matches.isEmpty()) return Matches(matches, age)
    val channels = mutableMapOf<String, String?>()
    return Matches(matches.map { row ->
        val port = row.values["interface"] ?: return@map row
        if ("channel" in row.values || "frequency" in row.values) return@map row
        if (port !in channels) channels[port] = currentChannel(session, path.substringBeforeLast('/'), port)
        val channel = channels[port] ?: return@map row
        Match(row.arguments, row.values + ("channel" to channel))
    }, age)
}

private suspend fun currentChannel(session: DeviceSession, menu: String, port: String): String? = try {
    withTimeoutOrNull(2500) {
        if (menu == "caps-man") {
            val columns = listOf("name", "current-channel")
            val events = session.watch(MenuPath.parse("caps-man/interface"), Filter.Equals("name", port), columns)
            val snapshot = events.firstOrNull { it is ListEvent.Snapshot } as? ListEvent.Snapshot
            snapshot?.items?.firstOrNull { it["name"] == port }?.get("current-channel")
        } else {
            session.run(MenuPath.parse(menu), "monitor", mapOf("numbers" to port, "once" to ""))
                .firstOrNull { !it["channel"].isNullOrBlank() }?.get("channel")
        }
    }?.takeIf(String::isNotBlank)
} catch (e: DeviceException) {
    null
}

internal class RelatedRead(private val initial: List<Lookup>) {
    val results = mutableStateMapOf<String, Matches>()
    val pending = mutableStateMapOf<String, Boolean>()
    var lookups by mutableStateOf(initial)
        private set
    var loading by mutableStateOf(true)
        private set
    var multiple by mutableStateOf(false)
        private set

    suspend fun load(session: DeviceSession, recall: Recall?, cached: Boolean, discover: Boolean = false) {
        loading = true
        multiple = false
        lookups = initial
        suspend fun collect(batch: List<Lookup>) = coroutineScope {
            for (lookup in batch) launch {
                val path = lookup.path
                pending[path] = true
                val key = "${recall?.sources?.get(path) ?: path}|null"
                val rows = if (cached) recall?.previous(key) else null
                val age = if (rows != null) recall?.age(key) else null
                val result = withContext(Dispatchers.Default) { lookup.read(session, rows, age) }
                val previous = results[path]?.rows.orEmpty()
                results[path] = if (result.error != null && previous.isNotEmpty()) Matches(previous, error = result.error) else result
                pending[path] = false
            }
        }
        collect(initial)
        if (discover) {
            val known = initial.map { it.path }
            val devices = known.mapNotNull { results[it] }.filter { it.error == null }
                .flatMap { it.rows }.mapNotNull { clientMac(it.values) }.distinct()
            multiple = devices.size > 1
            val next = devices.singleOrNull()?.let { mac ->
                clientLookups(Item("", mapOf("mac-address" to mac)), session.device.platform, session.device.version).filter { it.path !in known }
            }.orEmpty()
            for (lookup in next) {
                results.remove(lookup.path)
                pending.remove(lookup.path)
            }
            lookups = initial + next
            collect(next)
        }
        loading = false
    }
}

@Composable
internal fun ColumnScope.RelatedRows(
    session: DeviceSession,
    recall: Recall?,
    lookups: List<Lookup>,
    open: (MenuEntry) -> Unit,
) {
    if (lookups.isEmpty()) {
        Text(stringResource(Res.string.table_select_client))
        return
    }
    var refresh by remember { mutableIntStateOf(0) }
    val read = remember(session, lookups) { RelatedRead(lookups) }
    LaunchedEffect(read, refresh) { read.load(session, recall, cached = refresh == 0) }
    Button(stringResource(Res.string.table_update), { refresh++ }, Modifier.testTag("update-related"), enabled = !read.loading)
    LazyColumn(Modifier.weight(1f, fill = false).testTag("related-rows"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (lookup in lookups) {
            val result = read.results[lookup.path]
            item {
                val status = when {
                    result == null || read.pending[lookup.path] == true -> stringResource(Res.string.table_loading)
                    result.error != null -> stringResource(result.error)
                    result.age != null -> stringResource(Res.string.table_cached, result.age / 1000)
                    else -> stringResource(Res.string.table_live_rows)
                }
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(lookup.title, Modifier.weight(1f), style = Theme.type.strong)
                    Text(status, style = Theme.type.small, color = if (result?.error == null) Theme.palette.muted else Theme.palette.warning)
                }
                if (result?.error != null && result.rows.isNotEmpty()) {
                    Text(stringResource(Res.string.table_previous), style = Theme.type.small, color = Theme.palette.warning)
                }
                if (result != null && result.error == null && result.rows.isEmpty()) {
                    Text(stringResource(Res.string.table_no_matches), color = Theme.palette.muted)
                }
            }
            items(result?.rows.orEmpty()) { match ->
                Text(match.text, Modifier.fillMaxWidth().clickable {
                    open(match.entry(lookup, recall, separate = false))
                }.hand().padding(vertical = 5.dp).testTag("related-${lookup.path}"), color = Theme.palette.accent)
            }
        }
    }
}
