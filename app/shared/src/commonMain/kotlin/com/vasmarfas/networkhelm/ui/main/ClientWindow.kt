package com.vasmarfas.networkhelm.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.composables.icons.lucide.Cable
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Monitor
import com.composables.icons.lucide.Network
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Server
import com.composables.icons.lucide.Wifi
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.LinkState
import com.vasmarfas.networkhelm.ui.chart.bits
import com.vasmarfas.networkhelm.ui.kit.IconButton
import com.vasmarfas.networkhelm.ui.kit.TabStrip
import com.vasmarfas.networkhelm.ui.kit.ToolbarButton
import com.vasmarfas.networkhelm.ui.kit.hand
import com.vasmarfas.networkhelm.ui.kit.rememberCopier
import com.vasmarfas.networkhelm.ui.theme.Theme
import com.vasmarfas.networkhelm.ui.theme.evaPanel
import com.vasmarfas.networkhelm.ui.theme.evangelionActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.client2_addresses
import networkhelm.app.shared.generated.resources.client2_bridge
import networkhelm.app.shared.generated.resources.client2_channel
import networkhelm.app.shared.generated.resources.client2_details
import networkhelm.app.shared.generated.resources.client2_dhcp
import networkhelm.app.shared.generated.resources.client2_multiple
import networkhelm.app.shared.generated.resources.client2_overview
import networkhelm.app.shared.generated.resources.client2_radio_mode
import networkhelm.app.shared.generated.resources.client2_signal
import networkhelm.app.shared.generated.resources.client2_uptime
import networkhelm.app.shared.generated.resources.client2_wireless
import networkhelm.app.shared.generated.resources.copy_value
import networkhelm.app.shared.generated.resources.link_lost
import networkhelm.app.shared.generated.resources.table_cached
import networkhelm.app.shared.generated.resources.table_client
import networkhelm.app.shared.generated.resources.table_loading
import networkhelm.app.shared.generated.resources.table_missing
import networkhelm.app.shared.generated.resources.table_no_matches
import networkhelm.app.shared.generated.resources.table_previous
import networkhelm.app.shared.generated.resources.table_update
import org.jetbrains.compose.resources.stringResource

internal const val CLIENT_WINDOW = "client-details"

internal class ClientSpec(val target: Map<String, String>) {
    val key = target["mac-address"] ?: target.getValue("address")
    var details by mutableStateOf(false)
}

@Composable
internal fun ClientWindow(tab: RouterTab, client: ClientSpec) {
    val session = tab.session
    val read = remember(session, client) {
        RelatedRead(clientLookups(Item("", client.target), session.device.platform, session.device.version))
    }
    val linked = remember(session) { session.link }.collectAsState(LinkState.Up).value == LinkState.Up
    var refresh by remember { mutableIntStateOf(0) }
    val onScreen = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.STARTED)
    LaunchedEffect(read, refresh, linked, onScreen) {
        if (!linked || !onScreen) return@LaunchedEffect
        read.load(session, tab.recall, cached = false, discover = "mac-address" !in client.target)
        while (true) {
            val active = read.lookups.filter { it.path.endsWith("/registration-table") && !read.results[it.path]?.rows.isNullOrEmpty() }
            if (active.isEmpty()) break
            delay(5000)
            for (lookup in active) {
                val reply = withContext(Dispatchers.Default) { lookup.read(session, null, null) }
                val previous = read.results[lookup.path]?.rows.orEmpty()
                read.results[lookup.path] = if (reply.error == null) reply else Matches(previous, error = reply.error)
            }
        }
    }
    val palette = Theme.palette
    val type = Theme.type
    val eva = evangelionActive()
    val copier = rememberCopier()
    val matches = read.lookups.flatMap { read.results[it.path]?.rows.orEmpty() }
    val title = if (read.multiple) null else matches.firstNotNullOfOrNull { row ->
        clientHost(row.values) ?: row.values["name"]
    } ?: client.target["host-name"]
    val note = client.target["comment"]?.takeUnless { text -> read.multiple || matches.any { clientComment(it.values) == text } }
    val mac = client.target["mac-address"] ?: matches.mapNotNull { clientMac(it.values) }.distinct().singleOrNull()
    val addresses = matches.mapNotNull { clientAddress(it.values) }.distinct().ifEmpty { listOfNotNull(client.target["address"]) }
    val identifiers = listOfNotNull(mac) + addresses.take(2)
    BoxWithConstraints(Modifier.fillMaxSize().background(palette.surface).testTag("client-window")) {
        val narrow = maxWidth < 460.dp
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().background(palette.raised), verticalAlignment = Alignment.CenterVertically) {
                TabStrip(
                    listOf(stringResource(Res.string.client2_overview), stringResource(Res.string.client2_details)),
                    if (client.details) 1 else 0,
                    { client.details = it == 1 },
                    Modifier.weight(1f),
                )
                ToolbarButton(stringResource(Res.string.table_update), Lucide.RefreshCw, { refresh++ }, Modifier.testTag("update-related"),
                    enabled = linked && !read.loading, iconOnly = narrow)
            }
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp).testTag("related-rows"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val icon = if (eva) Modifier.evaPanel(palette) else Modifier.background(palette.selection, RoundedCornerShape(10.dp))
                        Box(Modifier.size(42.dp).then(icon), contentAlignment = Alignment.Center) {
                            UnstyledIcon(Lucide.Monitor, null, Modifier.size(24.dp), tint = palette.accent)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(title ?: stringResource(Res.string.table_client), style = type.section)
                            if (note != null) Text(note, style = type.body, color = palette.accent)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                for (address in identifiers) Text(address, style = type.mono)
                            }
                        }
                        IconButton(Lucide.Copy, stringResource(Res.string.copy_value), {
                            val notes = if (read.multiple) emptyList() else matches.mapNotNull { clientComment(it.values) }
                            copier.copy((listOfNotNull(title, note, mac) + addresses + notes).distinct().joinToString("\n"))
                        }, Modifier.testTag("copy-client"))
                    }
                    if (read.multiple) Text(stringResource(Res.string.client2_multiple), color = palette.warning)
                    if (!linked) Text(stringResource(Res.string.link_lost), style = type.small, color = palette.warning)
                    if (read.loading && linked) Text(stringResource(Res.string.table_loading), style = type.small, color = palette.muted)
                }
                for (lookup in read.lookups) {
                    val result = read.results[lookup.path] ?: continue
                    if (result.rows.isEmpty() && !client.details) continue
                    item {
                        val waiting = read.pending[lookup.path] == true
                        val status = when {
                            waiting -> stringResource(Res.string.table_loading)
                            result.error != null -> stringResource(result.error)
                            result.age != null -> stringResource(Res.string.table_cached, result.age / 1000)
                            result.rows.isEmpty() -> stringResource(Res.string.table_no_matches)
                            else -> ""
                        }
                        FlowRow(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(lookup.title, style = if (eva) type.section.copy(color = palette.accent) else type.strong)
                            if (status.isNotEmpty()) Text(status, style = type.small, color = if (result.error == null) palette.muted else palette.warning)
                        }
                        if (result.error != null && result.rows.isNotEmpty()) {
                            Text(stringResource(Res.string.table_previous), style = type.small, color = palette.warning)
                        }
                    }
                    items(result.rows) { row ->
                        val shape = RoundedCornerShape(6.dp)
                        val frame = if (eva) Modifier.evaPanel(palette, if (result.error != null) palette.warning else palette.line)
                            else Modifier.background(palette.raised, shape).border(1.dp, palette.line, shape)
                        Row(
                            Modifier.fillMaxWidth().then(frame)
                                .clickable { tab.open(row.entry(lookup, tab.recall, separate = true)) }.hand()
                                .padding(10.dp).testTag("related-${lookup.path}"),
                            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (client.details) {
                                Text(row.text, Modifier.weight(1f), style = type.mono)
                            } else {
                                ClientSummary(lookup, row.values, read.multiple, Modifier.weight(1f))
                            }
                            UnstyledIcon(Lucide.ChevronRight, null, Modifier.size(16.dp), tint = palette.accent)
                        }
                    }
                }
                if (!client.details && !read.loading) {
                    if (matches.isEmpty() && read.results.values.any { it.error == null }) {
                        item { Text(stringResource(Res.string.table_no_matches), color = palette.muted) }
                    }
                    for (lookup in read.lookups) {
                        val result = read.results[lookup.path] ?: continue
                        val error = result.error ?: continue
                        if (error == Res.string.table_missing) continue
                        if (result.rows.isEmpty()) item {
                            Text("${lookup.title}  ${stringResource(error)}", style = type.small, color = palette.warning)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ClientSummary(lookup: Lookup, values: Map<String, String>, multiple: Boolean, modifier: Modifier) {
    val palette = Theme.palette
    val type = Theme.type
    val radio = "signal" in lookup.fields
    val bridge = "on-interface" in lookup.fields
    val lease = "dhcp" in lookup.path || lookup.path == "kea/reservation"
    val icon = when {
        radio -> Lucide.Wifi
        bridge -> Lucide.Cable
        lease -> Lucide.Server
        else -> Lucide.Network
    }
    val port = values["on-interface"] ?: values["interface"] ?: values["intf_description"] ?: values["connection"]
    val ip = clientAddress(values)
    val host = clientHost(values) ?: values["name"]
    val server = values["active-server"] ?: values["server"] ?: values["pool"]
    val primary = when {
        radio -> values["ssid"] ?: port ?: stringResource(Res.string.client2_wireless)
        bridge -> port ?: values["bridge-port"] ?: values["bridge"] ?: stringResource(Res.string.client2_bridge)
        lease -> ip ?: host ?: stringResource(Res.string.client2_dhcp)
        else -> ip ?: host ?: port ?: stringResource(Res.string.client2_addresses)
    }
    UnstyledIcon(icon, null, Modifier.size(19.dp), tint = palette.accent)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(primary, style = type.strong)
        clientComment(values)?.takeIf { it != primary }?.let { Text(it, style = type.body, color = palette.accent) }
        val info = listOfNotNull(
            if (multiple) clientMac(values) else null, host, port, values["bridge"], (values["vid"] ?: values["vlan-id"])?.let { "VLAN $it" },
            values["vrf"]?.let { "VRF $it" }, values["segment"], server?.let { "DHCP $it" }, values["manufacturer"],
            values["status"] ?: values["state"], values["band"], values["auth-type"], values["action"],
        ).distinct() - primary
        if (info.isNotEmpty()) Text(info.joinToString("   "), style = type.body, color = palette.muted)
        val signal = values["signal"] ?: values["signal-strength"] ?: values["rx-signal"]
        val uptime = values["uptime"] ?: values["connected-time"]
        if (radio || uptime != null) {
            val reading = if (evangelionActive()) type.mono.copy(color = palette.accent) else type.small
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val channel = values["channel"]
                val frequency = values["frequency"] ?: channel?.substringBefore('/')?.takeIf { (it.toIntOrNull() ?: 0) >= 1000 }
                if (frequency != null) Text(withUnit(frequency, "MHz"), style = reading)
                val detail = channel?.let { if (frequency == it.substringBefore('/')) it.substringAfter('/', "") else it }
                if (!detail.isNullOrBlank()) {
                    val label = if (detail == channel) Res.string.client2_channel else Res.string.client2_radio_mode
                    Text(stringResource(label, detail), style = reading)
                }
                values["channel-width"]?.let { Text(withUnit(it, "MHz"), style = reading) }
                if (signal != null) {
                    Text(stringResource(Res.string.client2_signal, withUnit(signal, "dBm")), style = reading)
                }
                values["tx-signal"]?.let { Text("TX " + withUnit(it, "dBm"), style = reading) }
                values["signal-to-noise"]?.let { Text("SNR " + withUnit(it, "dB"), style = reading) }
                for (direction in listOf("tx", "rx")) {
                    values["$direction-rate"]?.let {
                        val rate = it.toLongOrNull()?.let { speed -> bits(speed.toDouble()) } ?: it
                        Text("${direction.uppercase()} $rate", style = reading)
                    }
                    values["$direction-ccq"]?.let { Text("${direction.uppercase()} CCQ " + withUnit(it, "%"), style = reading) }
                }
                if (uptime != null) Text(stringResource(Res.string.client2_uptime, uptime), style = reading)
            }
        }
    }
}

private fun withUnit(value: String, unit: String) = if (value.toDoubleOrNull() == null) value else "$value $unit"
