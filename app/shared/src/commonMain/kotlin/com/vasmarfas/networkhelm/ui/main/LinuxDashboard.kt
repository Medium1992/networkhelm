package com.vasmarfas.networkhelm.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Activity
import com.composables.icons.lucide.Cable
import com.composables.icons.lucide.Cpu
import com.composables.icons.lucide.HardDrive
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Network
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.ScrollText
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.packs.MenuEntry
import com.vasmarfas.networkhelm.session.rows
import com.vasmarfas.networkhelm.ui.chart.Chart
import com.vasmarfas.networkhelm.ui.chart.Ring
import com.vasmarfas.networkhelm.ui.chart.Series
import com.vasmarfas.networkhelm.ui.chart.bits
import com.vasmarfas.networkhelm.ui.chart.byteSize
import com.vasmarfas.networkhelm.ui.kit.IconButton
import com.vasmarfas.networkhelm.ui.kit.ScrollArea
import com.vasmarfas.networkhelm.ui.kit.Selectable
import com.vasmarfas.networkhelm.ui.kit.TabStrip
import com.vasmarfas.networkhelm.ui.kit.ToolbarButton
import com.vasmarfas.networkhelm.ui.kit.hand
import com.vasmarfas.networkhelm.ui.theme.Palette
import com.vasmarfas.networkhelm.ui.theme.Theme
import com.vasmarfas.networkhelm.ui.theme.evangelionActive
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.dashboard_download
import networkhelm.app.shared.generated.resources.dashboard_upload
import networkhelm.app.shared.generated.resources.host2_alerts
import networkhelm.app.shared.generated.resources.host2_free
import networkhelm.app.shared.generated.resources.host2_interfaces
import networkhelm.app.shared.generated.resources.host2_missing
import networkhelm.app.shared.generated.resources.host2_overview
import networkhelm.app.shared.generated.resources.host2_ports
import networkhelm.app.shared.generated.resources.host2_processes
import networkhelm.app.shared.generated.resources.host2_raw
import networkhelm.app.shared.generated.resources.host2_services_unknown
import networkhelm.app.shared.generated.resources.host2_traffic
import networkhelm.app.shared.generated.resources.host_architecture
import networkhelm.app.shared.generated.resources.host_by_cpu
import networkhelm.app.shared.generated.resources.host_by_memory
import networkhelm.app.shared.generated.resources.host_cores
import networkhelm.app.shared.generated.resources.host_cpu
import networkhelm.app.shared.generated.resources.host_disks
import networkhelm.app.shared.generated.resources.host_dns
import networkhelm.app.shared.generated.resources.host_failed
import networkhelm.app.shared.generated.resources.host_firewall
import networkhelm.app.shared.generated.resources.host_firewall_off
import networkhelm.app.shared.generated.resources.host_gateway
import networkhelm.app.shared.generated.resources.host_kernel
import networkhelm.app.shared.generated.resources.host_listening
import networkhelm.app.shared.generated.resources.host_load
import networkhelm.app.shared.generated.resources.host_memory
import networkhelm.app.shared.generated.resources.host_network
import networkhelm.app.shared.generated.resources.host_no_failed
import networkhelm.app.shared.generated.resources.host_nobody
import networkhelm.app.shared.generated.resources.host_os
import networkhelm.app.shared.generated.resources.host_processes
import networkhelm.app.shared.generated.resources.host_processor
import networkhelm.app.shared.generated.resources.host_reboot
import networkhelm.app.shared.generated.resources.host_running
import networkhelm.app.shared.generated.resources.host_services
import networkhelm.app.shared.generated.resources.host_swap
import networkhelm.app.shared.generated.resources.host_system
import networkhelm.app.shared.generated.resources.host_temperatures
import networkhelm.app.shared.generated.resources.host_time
import networkhelm.app.shared.generated.resources.host_uptime
import networkhelm.app.shared.generated.resources.host_users
import networkhelm.app.shared.generated.resources.host_virtualization
import networkhelm.app.shared.generated.resources.list_read_failed
import networkhelm.app.shared.generated.resources.table_update
import networkhelm.app.shared.generated.resources.window_loading
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

private val HOST_STATUS = MenuPath.parse("status")
private val HOST_INTERFACES = MenuPath.parse("interface")
private const val HOST_SAMPLES = 120

private data class HostRead(val state: Item? = null, val error: String? = null)

@Composable
internal fun LinuxDashboardView(tab: RouterTab) {
    val palette = Theme.palette
    val session = tab.session
    var attempt by remember(session) { mutableIntStateOf(0) }
    var raw by remember(tab) { mutableStateOf(false) }
    val status by remember(session, attempt) {
        session.watch(HOST_STATUS).rows().drop(1)
            .map { rows -> rows.firstOrNull()?.let { HostRead(it) } ?: HostRead(error = getString(Res.string.list_read_failed)) }
            .catch { emit(HostRead(error = (it as? DeviceException)?.message ?: getString(Res.string.list_read_failed))) }
    }.collectAsStateWithLifecycle(HostRead())
    val state = status.state
    val cpu = remember(session) { Series("CPU", Palette::accent, Ring(HOST_SAMPLES)) }
    LaunchedEffect(state) { state?.get("cpu-load")?.toDoubleOrNull()?.let(cpu.ring::add) }
    val downloadName = stringResource(Res.string.dashboard_download)
    val uploadName = stringResource(Res.string.dashboard_upload)
    val way = state?.get("gateway-interface")?.ifEmpty { null }
    val receiving = remember(session, way, downloadName) { Series(downloadName, Palette::accent, Ring(HOST_SAMPLES)) }
    val sending = remember(session, way, uploadName) { Series(uploadName, Palette::success, Ring(HOST_SAMPLES)) }
    var trafficError by remember(receiving, sending, attempt) { mutableStateOf<String?>(null) }
    LaunchedEffect(receiving, sending, attempt, raw) {
        if (way == null || raw) return@LaunchedEffect
        trafficError = null
        session.run(HOST_INTERFACES, "monitor-traffic", mapOf("interface" to way)).catch {
            trafficError = (it as? DeviceException)?.message ?: getString(Res.string.host2_traffic)
        }.collect { rates ->
            rates["rx-bits-per-second"]?.toDoubleOrNull()?.let(receiving.ring::add)
            rates["tx-bits-per-second"]?.toDoubleOrNull()?.let(sending.ring::add)
        }
    }
    Column(Modifier.fillMaxSize().background(palette.surface).testTag("linux-dashboard")) {
        Row(Modifier.fillMaxWidth().background(palette.raised), verticalAlignment = Alignment.CenterVertically) {
            TabStrip(
                listOf(stringResource(Res.string.host2_overview), stringResource(Res.string.host2_raw)),
                if (raw) 1 else 0, { raw = it == 1 }, Modifier.weight(1f),
            )
            IconButton(Lucide.RefreshCw, stringResource(Res.string.table_update), { attempt++ }, Modifier.testTag("linux-refresh"))
        }
        val error = status.error
        when {
            error != null -> Text(deviceMessage(error), Modifier.padding(14.dp).testTag("linux-error"), color = palette.danger)
            state == null -> Text(stringResource(Res.string.window_loading), Modifier.padding(14.dp), color = palette.muted, style = Theme.type.small)
            raw -> {
                val fields = remember(state) { state.values.entries.toList() }
                LazyColumn(Modifier.fillMaxSize().testTag("linux-fields"), contentPadding = PaddingValues(12.dp)) {
                    items(fields, key = { it.key }) { (name, value) ->
                        Selectable {
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(name, Modifier.weight(0.42f), style = Theme.type.mono, color = palette.muted)
                                Text(value, Modifier.weight(0.58f), style = Theme.type.mono)
                            }
                        }
                    }
                }
            }
            else -> ScrollArea(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                HostLinks(tab, state)
                Panels(
                    {
                        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            Section(stringResource(Res.string.host_system)) { HostSystem(state, cpu) }
                            Section(stringResource(Res.string.host_network), alert = trafficError != null && !state["gateway-interface"].isNullOrEmpty()) {
                                HostNetwork(state, receiving, sending, trafficError)
                            }
                            Section(stringResource(Res.string.host_disks)) { HostDisks(tab, state) }
                        }
                    },
                    {
                        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            Section(stringResource(Res.string.host_services), alert = !state["failed"].isNullOrEmpty()) { HostServices(tab, state) }
                            Section(stringResource(Res.string.host_processes)) { HostProcesses(tab, state) }
                            Section(stringResource(Res.string.host_users)) {
                                val users = state["users"]
                                val display = when {
                                    users == null -> stringResource(Res.string.host2_missing)
                                    users.isEmpty() -> stringResource(Res.string.host_nobody)
                                    else -> users
                                }
                                Text(display, style = Theme.type.small)
                            }
                            val temperatures = state.groupedBy("temperature.")
                            if (temperatures.isNotEmpty()) Section(stringResource(Res.string.host_temperatures)) {
                                Facts({ it }, *temperatures.values.map { it["zone"].orEmpty() to it["celsius"]?.let { degrees -> "$degrees °C" } }.toTypedArray())
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun HostLinks(tab: RouterTab, state: Item) {
    fun List<MenuEntry>.has(path: String): Boolean = any { it.path == path || it.items.has(path) }
    val services = stringResource(Res.string.host_services)
    val ports = stringResource(Res.string.host2_ports)
    val storage = stringResource(Res.string.host_disks)
    val interfaces = stringResource(Res.string.host2_interfaces)
    val processes = stringResource(Res.string.host2_processes)
    val errors = stringResource(Res.string.host2_alerts)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(state["hostname"]?.ifBlank { null } ?: tab.address, style = Theme.type.section)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (state["failed"] != null || tab.menu?.has("system/service") == true) {
                ToolbarButton(services, Lucide.Activity, { tab.open(MenuEntry(services, "system/service")) })
            }
            ToolbarButton(errors, Lucide.ScrollText, { tab.open(MenuEntry(errors, "log/errors")) }, Modifier.testTag("linux-errors"))
            ToolbarButton(processes, Lucide.Cpu, { tab.open(MenuEntry(processes, "system/process")) })
            ToolbarButton(storage, Lucide.HardDrive, { tab.open(MenuEntry(storage, "system/storage")) })
            ToolbarButton(interfaces, Lucide.Network, { tab.open(MenuEntry(interfaces, "interface")) })
            if (state["listening"] != null || tab.menu?.has("ip/socket/listen") == true) {
                ToolbarButton(ports, Lucide.Cable, { tab.open(MenuEntry(ports, "ip/socket/listen")) })
            }
        }
    }
}

// the fields disk.<n>.<field> of the status as a map of n to its fields, in their order
private fun Item.groupedBy(prefix: String): Map<String, Map<String, String>> =
    values.filterKeys { it.startsWith(prefix) }.entries
        .groupBy({ it.key.removePrefix(prefix).substringBeforeLast('.') }, { it.key.substringAfterLast('.') to it.value })
        .mapValues { it.value.toMap() }

private fun fraction(used: Double?, total: Double?): Float? = if (used != null && total != null && total > 0) (used / total).toFloat() else null

@Composable
private fun HostSystem(state: Item, cpu: Series) {
    val total = state["total-memory"]?.toDoubleOrNull()
    val used = total?.let { all -> state["free-memory"]?.toDoubleOrNull()?.let { all - it } }
    val swap = state["total-swap"]?.toDoubleOrNull()?.takeIf { it > 0 }
    val swapped = swap?.let { all -> state["free-swap"]?.toDoubleOrNull()?.let { all - it } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Chart(listOf(cpu), Modifier.fillMaxWidth().height(90.dp).testTag("linux-dashboard-cpu"),
            ceiling = if (evangelionActive()) 100.0 else null, format = { "${it.toInt()} %" })
        Load(stringResource(Res.string.host_cpu), state["cpu-load"]?.toFloatOrNull()?.div(100f), state["cpu-load"]?.let { "$it %" })
        Load(stringResource(Res.string.host_memory), fraction(used, total), if (used != null) "${byteSize(used)} / ${byteSize(total)}" else null)
        if (swap != null) Load(stringResource(Res.string.host_swap), fraction(swapped, swap), swapped?.let { "${byteSize(it)} / ${byteSize(swap)}" })
        Facts(
            { it },
            stringResource(Res.string.host_load) to state["load"],
            stringResource(Res.string.host_os) to state["version"],
            stringResource(Res.string.host_kernel) to state["kernel"],
            stringResource(Res.string.host_architecture) to state["architecture-name"],
            stringResource(Res.string.host_virtualization) to state["virtualization"],
            stringResource(Res.string.host_processor) to (state["cpu-model"]?.ifEmpty { null }?.let { model -> state["board-name"]?.ifEmpty { null }?.let { "$model ($it)" } ?: model } ?: state["board-name"]),
            stringResource(Res.string.host_cores) to state["cpu-count"],
            stringResource(Res.string.host_uptime) to state["uptime"],
            stringResource(Res.string.host_time) to state["time"],
        )
    }
}

@Composable
private fun HostNetwork(state: Item, receiving: Series, sending: Series, trafficError: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!state["gateway-interface"].isNullOrEmpty()) {
            Text(state["gateway-interface"].orEmpty(), style = Theme.type.strong)
            if (trafficError != null) {
                Text(deviceMessage(trafficError), color = Theme.palette.danger, style = Theme.type.small)
            } else {
                Chart(listOf(receiving, sending), Modifier.fillMaxWidth().height(100.dp).testTag("linux-dashboard-rates"), format = ::bits)
                Rates(receiving)
                Rates(sending)
            }
        }
        Facts(
            { it },
            *state.groupedBy("net.").map { (name, fields) -> name to fields["addresses"] }.toTypedArray(),
            stringResource(Res.string.host_gateway) to state["gateway"],
            stringResource(Res.string.host_dns) to state["dns-servers"],
        )
    }
}

@Composable
private fun HostDisks(tab: RouterTab, state: Item) {
    val palette = Theme.palette
    val storage = stringResource(Res.string.host_disks)
    val disks = state.groupedBy("disk.").values
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (disks.isEmpty()) Text(stringResource(Res.string.host2_missing), style = Theme.type.small, color = palette.muted)
        for (disk in disks) {
            val mount = disk["mount"].orEmpty()
            val size = disk["size"]?.toDoubleOrNull()
            val used = disk["used"]?.toDoubleOrNull()
            val free = disk["free"]?.toDoubleOrNull()
            val percent = disk["use"]?.toIntOrNull()
            val fraction = percent?.div(100f) ?: fraction(used, size)
            val color = when {
                fraction == null -> palette.muted
                fraction >= 0.95f -> palette.danger
                fraction >= 0.9f -> palette.warning
                else -> palette.accent
            }
            Column(Modifier.fillMaxWidth().hand().clickable {
                tab.open(MenuEntry(storage, "system/storage", arguments = mapOf("mount-point" to mount), window = FILTERED_ROWS))
            }.testTag("linux-mount-$mount"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(mount, Modifier.weight(1f), color = color, style = Theme.type.strong)
                    if (percent != null) Text("$percent %", color = color, style = Theme.type.mono)
                }
                if (fraction != null) Meter(fraction, Modifier.fillMaxWidth(), color)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (used != null && size != null) Text("${byteSize(used)} / ${byteSize(size)}", style = Theme.type.mono)
                    if (free != null) Text(stringResource(Res.string.host2_free, byteSize(free)), style = Theme.type.small, color = palette.muted)
                    Text(listOfNotNull(disk["type"], disk["device"]).joinToString(" ").trim(), style = Theme.type.small, color = palette.muted)
                }
            }
        }
    }
}

@Composable
private fun HostServices(tab: RouterTab, state: Item) {
    val palette = Theme.palette
    val services = stringResource(Res.string.host_services)
    val failed = state["failed"]
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (state["reboot-required"] == "true") Text(stringResource(Res.string.host_reboot), color = palette.warning, style = Theme.type.small)
        when {
            failed == null -> Text(stringResource(Res.string.host2_services_unknown), color = palette.muted, style = Theme.type.small)
            failed.isEmpty() -> Text(stringResource(Res.string.host_no_failed), color = palette.success, style = Theme.type.small)
            else -> {
                Text(stringResource(Res.string.host_failed), color = palette.danger, style = Theme.type.small)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (name in failed.split(", ")) {
                        Text(name, Modifier.hand().clickable {
                            tab.open(MenuEntry(services, "system/service", arguments = mapOf("name" to name), window = FILTERED_ROWS))
                        }.padding(vertical = 4.dp).testTag("linux-service-$name"), color = palette.accent, style = Theme.type.strong)
                    }
                }
            }
        }
        Facts(
            { it },
            stringResource(Res.string.host_running) to state["running-services"],
            stringResource(Res.string.host_listening) to (state["listening"] ?: stringResource(Res.string.host2_missing)),
            stringResource(Res.string.host_firewall) to when (val firewall = state["firewall"]) {
                null -> stringResource(Res.string.host2_missing)
                "" -> stringResource(Res.string.host_firewall_off)
                else -> firewall
            },
        )
    }
}

@Composable
private fun HostProcesses(tab: RouterTab, state: Item) {
    val palette = Theme.palette
    val label = stringResource(Res.string.host2_processes)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state["top-cpu.0.pid"] == null && state["top-memory.0.pid"] == null) {
            Text(stringResource(Res.string.host2_missing), style = Theme.type.small, color = palette.muted)
        }
        for ((title, prefix) in listOf(stringResource(Res.string.host_by_cpu) to "top-cpu.", stringResource(Res.string.host_by_memory) to "top-memory.")) {
            val processes = state.groupedBy(prefix).values
            if (processes.isEmpty()) continue
            Text(title, color = palette.muted, style = Theme.type.small)
            for (process in processes) {
                val pid = process["pid"].orEmpty()
                Row(
                    Modifier.fillMaxWidth().hand().clickable {
                        tab.open(MenuEntry(label, "system/process", arguments = mapOf("pid" to pid), window = FILTERED_ROWS))
                    }.testTag("linux-$prefix$pid"),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(process["name"].orEmpty(), color = palette.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("PID $pid  ${process["user"].orEmpty()}", color = palette.muted, style = Theme.type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text("${process["cpu"].orEmpty()} %", style = Theme.type.mono, maxLines = 1)
                    Text(process["memory"]?.toDoubleOrNull()?.let(::byteSize).orEmpty(), style = Theme.type.mono, maxLines = 1)
                }
            }
        }
    }
}
