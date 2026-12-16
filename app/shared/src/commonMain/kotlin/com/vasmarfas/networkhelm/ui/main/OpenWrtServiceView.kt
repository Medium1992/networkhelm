package com.vasmarfas.networkhelm.ui.main

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.ui.kit.Checkbox
import com.vasmarfas.networkhelm.ui.kit.IconButton
import com.vasmarfas.networkhelm.ui.kit.LocalCompact
import com.vasmarfas.networkhelm.ui.kit.Select
import com.vasmarfas.networkhelm.ui.kit.TextField
import com.vasmarfas.networkhelm.ui.kit.ToolbarButton
import com.vasmarfas.networkhelm.ui.table.DataTable
import com.vasmarfas.networkhelm.ui.table.TableColumn
import com.vasmarfas.networkhelm.ui.theme.Theme
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.connect_save
import networkhelm.app.shared.generated.resources.connect_tree_edit
import networkhelm.app.shared.generated.resources.list_cancel
import networkhelm.app.shared.generated.resources.list_find
import networkhelm.app.shared.generated.resources.list_new
import networkhelm.app.shared.generated.resources.list_remove
import networkhelm.app.shared.generated.resources.neighbor_interface
import networkhelm.app.shared.generated.resources.neighbors_refresh
import networkhelm.app.shared.generated.resources.openwrt_magi_apply
import networkhelm.app.shared.generated.resources.openwrt_magi_conflict
import networkhelm.app.shared.generated.resources.openwrt_magi_empty
import networkhelm.app.shared.generated.resources.openwrt_magi_failed
import networkhelm.app.shared.generated.resources.openwrt_magi_full
import networkhelm.app.shared.generated.resources.openwrt_magi_invalid
import networkhelm.app.shared.generated.resources.openwrt_magi_readonly
import networkhelm.app.shared.generated.resources.openwrt_service_alive
import networkhelm.app.shared.generated.resources.openwrt_service_count
import networkhelm.app.shared.generated.resources.openwrt_service_delay
import networkhelm.app.shared.generated.resources.openwrt_service_domains
import networkhelm.app.shared.generated.resources.openwrt_service_empty
import networkhelm.app.shared.generated.resources.openwrt_service_error
import networkhelm.app.shared.generated.resources.openwrt_service_group
import networkhelm.app.shared.generated.resources.openwrt_service_group_on
import networkhelm.app.shared.generated.resources.openwrt_service_groups
import networkhelm.app.shared.generated.resources.openwrt_service_log
import networkhelm.app.shared.generated.resources.openwrt_service_message
import networkhelm.app.shared.generated.resources.openwrt_service_on
import networkhelm.app.shared.generated.resources.openwrt_service_partial
import networkhelm.app.shared.generated.resources.openwrt_service_processes
import networkhelm.app.shared.generated.resources.openwrt_service_provider
import networkhelm.app.shared.generated.resources.openwrt_service_providers
import networkhelm.app.shared.generated.resources.openwrt_service_rule
import networkhelm.app.shared.generated.resources.openwrt_service_selected
import networkhelm.app.shared.generated.resources.openwrt_service_servers
import networkhelm.app.shared.generated.resources.openwrt_service_settings
import networkhelm.app.shared.generated.resources.openwrt_service_time
import networkhelm.app.shared.generated.resources.openwrt_service_type
import networkhelm.app.shared.generated.resources.snippets_name
import networkhelm.app.shared.generated.resources.tools_n2_no
import networkhelm.app.shared.generated.resources.tools_n2_yes
import networkhelm.app.shared.generated.resources.window_loading

internal enum class ServiceList(val label: StringResource) {
    Servers(Res.string.openwrt_service_servers),
    Providers(Res.string.openwrt_service_providers),
    Domains(Res.string.openwrt_service_domains),
    Groups(Res.string.openwrt_service_groups),
    Settings(Res.string.openwrt_service_settings),
    Processes(Res.string.openwrt_service_processes),
    Log(Res.string.openwrt_service_log),
}

internal fun serviceLists(service: String) = when (service) {
    "mihomo" -> listOf(ServiceList.Servers, ServiceList.Groups, ServiceList.Providers, ServiceList.Settings, ServiceList.Log)
    "magitrickle" -> listOf(ServiceList.Domains, ServiceList.Groups, ServiceList.Settings, ServiceList.Log)
    else -> listOf(ServiceList.Settings, ServiceList.Processes, ServiceList.Log)
}

@Composable
internal fun ServiceTabs(lists: List<ServiceList>, current: ServiceList, select: (ServiceList) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(6.dp, 3.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (list in lists) {
            ToolbarButton(stringResource(list.label), null, { select(list) }, Modifier.testTag("service-${list.name}"), active = current == list)
        }
    }
}

internal fun serviceRows(service: String, list: ServiceList, data: List<Item>): List<Item> = when {
    list == ServiceList.Processes -> data.mapNotNull { item ->
        val executable = item["command"]?.trim()?.substringBefore(' ')?.substringAfterLast('/')?.trim('[', ']') ?: return@mapNotNull null
        if (executable == service || executable.startsWith("$service-")) {
            Item(item.id, item.values - "command" + ("name" to executable))
        } else null
    }
    list == ServiceList.Log -> data.asReversed().filter { it["message"]?.contains(service, ignoreCase = true) == true }
    list == ServiceList.Servers -> data.filter { it["kind"] == "server" }
    list == ServiceList.Domains -> data.filter { it["rule"] != null }
    list == ServiceList.Providers -> data.filter { it["kind"] == "server" && !it["provider"].isNullOrBlank() }
        .groupBy { it["provider"].orEmpty() }.map { (provider, servers) ->
            Item(provider, mapOf(
                "provider" to provider, "count" to servers.size.toString(),
                "alive" to servers.count { it["alive"] == "true" }.toString(),
            ))
        }
    service == "mihomo" -> data.filter { it["kind"] == "group" }
    data.any { it["group-id"] != null || it["revision"] != null } -> data.filter { it["count"] != null }
    else -> data.groupBy { it["group"] to it["interface"] }.values.map { rules ->
        val item = rules.first()
        Item(item.id, item.values.filterKeys { it in setOf("group", "interface", "group-enabled") } + ("count" to rules.size.toString()))
    }
}

@Composable
internal fun OpenWrtServiceView(tab: RouterTab, service: String, list: ServiceList, active: Boolean) {
    val path = when (list) {
        ServiceList.Log -> "status/log"
        ServiceList.Processes -> "status/processes"
        else -> "status/$service"
    }
    var reload by remember { mutableIntStateOf(0) }
    var data by remember(path) { mutableStateOf<List<Item>?>(null) }
    var failure by remember(path) { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    LaunchedEffect(tab, path, active, reload) {
        if (!active) return@LaunchedEffect
        failure = null
        loading = true
        try {
            data = tab.panelSession.watch(MenuPath.parse(path)).filterIsInstance<ListEvent.Snapshot>().first().items
        } catch (e: DeviceException) {
            failure = e.message.orEmpty()
        } finally {
            loading = false
        }
    }
    val palette = Theme.palette
    val query = remember(service, list) { TextFieldState() }
    val text = query.text.toString().trim()
    val rows = remember(data, service, list) { serviceRows(service, list, data.orEmpty()) }
    val magi = service == "magitrickle" && (list == ServiceList.Domains || list == ServiceList.Groups)
    val revision = data?.firstOrNull()?.get("revision")?.takeIf { magi && !loading && failure == null }
    val groups = remember(data, magi) { if (magi) serviceRows(service, ServiceList.Groups, data.orEmpty()) else emptyList() }
    var selected by remember(service, list) { mutableStateOf<String?>(null) }
    var editor by remember(service, list) { mutableStateOf<MagiEdit?>(null) }
    editor?.let { edit ->
        MagiEditor(tab, edit, list == ServiceList.Groups) { changed ->
            editor = null
            selected = null
            if (changed) reload++
        }
        return
    }
    val filtered = remember(rows, text) {
        if (text.isEmpty()) rows else rows.filter { item -> item.values.values.any { it.contains(text, ignoreCase = true) } }
    }
    val chosen = selected?.let { id -> filtered.firstOrNull { it.id == id } }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (revision != null) {
            val canAdd = list == ServiceList.Groups || groups.isNotEmpty()
            val nonempty = list == ServiceList.Groups && chosen != null && chosen["count"] != "0"
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ToolbarButton(stringResource(Res.string.list_new), null, { editor = MagiEdit(revision, null, groups, false) }, Modifier.testTag("magi-create"), enabled = canAdd)
                ToolbarButton(stringResource(Res.string.connect_tree_edit), null, { editor = MagiEdit(revision, chosen, groups, false) }, enabled = chosen != null)
                ToolbarButton(stringResource(Res.string.list_remove), null, { editor = MagiEdit(revision, chosen, groups, true) }, enabled = chosen != null && !nonempty)
            }
            if (!canAdd || nonempty) Text(stringResource(if (nonempty) Res.string.openwrt_magi_full else Res.string.openwrt_magi_empty), Modifier.padding(horizontal = 6.dp), color = palette.muted)
        } else if (magi && data != null && !loading && failure == null) {
            Text(stringResource(Res.string.openwrt_magi_readonly), Modifier.padding(horizontal = 6.dp), color = palette.muted)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextField(query, Modifier.weight(1f).testTag("service-find"), placeholder = stringResource(Res.string.list_find))
            Text(if (loading) stringResource(Res.string.window_loading) else "${filtered.size} / ${rows.size}", color = palette.muted)
            IconButton(Lucide.RefreshCw, stringResource(Res.string.neighbors_refresh), { reload++ })
        }
        if (failure != null) {
            if (path == "status/$service") Text(stringResource(Res.string.openwrt_service_error), Modifier.padding(horizontal = 6.dp), color = palette.muted)
            Text(deviceMessage(failure.orEmpty()), Modifier.padding(horizontal = 6.dp), color = palette.muted)
        } else if (data?.firstOrNull()?.get("partial") == "true") {
            Text(stringResource(Res.string.openwrt_service_partial), Modifier.padding(horizontal = 6.dp), color = palette.muted)
        }
        if (data != null) key(service, list) {
            DataTable(
                rows = filtered,
                columns = serviceColumns(service, list),
                key = { it.id },
                onSelection = { selected = it.singleOrNull() },
                onOpen = { if (revision != null) editor = MagiEdit(revision, it, groups, false) },
                modifier = Modifier.weight(1f).fillMaxWidth(),
                detail = LocalCompact.current,
                highlight = text,
                empty = stringResource(Res.string.openwrt_service_empty),
            )
        }
    }
}

private class MagiEdit(val revision: String, val item: Item?, val groups: List<Item>, val remove: Boolean)

@Composable
private fun MagiEditor(tab: RouterTab, edit: MagiEdit, isGroup: Boolean, close: (Boolean) -> Unit) {
    val row = edit.item
    val name = remember { TextFieldState(row?.get(if (isGroup) "group" else "name").orEmpty()) }
    val field = remember { TextFieldState(row?.get(if (isGroup) "interface" else "rule").orEmpty()) }
    var group by remember { mutableStateOf(edit.groups.firstOrNull { it.id == row?.get("group-id") } ?: edit.groups.firstOrNull()) }
    var type by remember { mutableStateOf(row?.get("type") ?: "domain") }
    var enabled by remember { mutableStateOf(row?.get(if (isGroup) "group-enabled" else "enabled") != "false") }
    var saving by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    val palette = Theme.palette
    val scope = rememberCoroutineScope()
    val action = when {
        edit.remove -> "delete"
        row == null -> "create"
        else -> "edit"
    }
    val types = listOf("domain", "wildcard", "namespace", "subnet", "regex")
    val valid = edit.remove || field.text.isNotBlank() && if (isGroup) name.text.isNotBlank() else group != null && type in types
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (edit.remove) {
            Text(listOfNotNull(row?.get("group"), row?.get("rule")).joinToString(" / "), color = palette.text)
        } else {
            if (!isGroup) {
                Text(stringResource(Res.string.openwrt_service_group), color = palette.muted)
                group?.let { current ->
                    Select(current, edit.groups, { "${it["group"]} (${it["interface"]})" }, { group = it }, Modifier.fillMaxWidth())
                }
                Text(stringResource(Res.string.openwrt_service_type), color = palette.muted)
                Select(type, types, { it }, { type = it }, Modifier.fillMaxWidth())
            }
            Text(stringResource(if (isGroup) Res.string.neighbor_interface else Res.string.openwrt_service_rule), color = palette.muted)
            TextField(field, Modifier.fillMaxWidth().testTag("magi-field"), enabled = !saving)
            Text(stringResource(Res.string.snippets_name), color = palette.muted)
            TextField(name, Modifier.fillMaxWidth().testTag("magi-name"), enabled = !saving)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Checkbox(enabled, { enabled = it }, enabled = !saving)
                Text(stringResource(Res.string.openwrt_service_on), color = palette.text)
            }
        }
        Text(stringResource(Res.string.openwrt_magi_apply), color = palette.muted)
        failure?.let { message ->
            val reason = when (message) {
                "MagiTrickle: conflict" -> Res.string.openwrt_magi_conflict
                "MagiTrickle: not-empty" -> Res.string.openwrt_magi_full
                "MagiTrickle: invalid" -> Res.string.openwrt_magi_invalid
                else -> Res.string.openwrt_magi_failed
            }
            Text(stringResource(reason), color = palette.text)
            if (!message.startsWith("MagiTrickle: ")) Text(deviceMessage(message), color = palette.muted)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ToolbarButton(stringResource(if (edit.remove) Res.string.list_remove else Res.string.connect_save), null, {
                val args = buildMap {
                    put("revision", edit.revision)
                    put("kind", if (isGroup) "group" else "rule")
                    row?.let { put("id", it.id) }
                    if (!edit.remove) {
                        put("name", name.text.toString())
                        put("enabled", enabled.toString())
                        if (isGroup) put("interface", field.text.toString().trim()) else {
                            put("type", type)
                            put("rule", field.text.toString())
                            put("group", group?.id.orEmpty())
                        }
                    }
                }
                saving = true
                failure = null
                scope.launch {
                    try {
                        tab.panelSession.run(MenuPath.parse("status/magitrickle"), action, args).collect()
                        close(true)
                    } catch (e: DeviceException) {
                        failure = e.message.orEmpty()
                    } finally {
                        saving = false
                    }
                }
            }, Modifier.testTag("magi-save"), enabled = valid && !saving)
            ToolbarButton(stringResource(Res.string.list_cancel), null, { close(failure != null) }, enabled = !saving)
        }
    }
}

@Composable
private fun serviceColumns(service: String, list: ServiceList): List<TableColumn<Item>> {
    val yes = stringResource(Res.string.tools_n2_yes)
    val no = stringResource(Res.string.tools_n2_no)
    val titles = mapOf(
        "name" to Res.string.snippets_name, "type" to Res.string.openwrt_service_type,
        "group" to Res.string.openwrt_service_group, "count" to Res.string.openwrt_service_count,
        "interface" to Res.string.neighbor_interface, "rule" to Res.string.openwrt_service_rule,
        "group-enabled" to Res.string.openwrt_service_group_on, "enabled" to Res.string.openwrt_service_on,
        "alive" to Res.string.openwrt_service_alive, "delay" to Res.string.openwrt_service_delay,
        "provider" to Res.string.openwrt_service_provider, "selected" to Res.string.openwrt_service_selected,
        "time" to Res.string.openwrt_service_time, "message" to Res.string.openwrt_service_message,
    )
    val fields = when {
        list == ServiceList.Processes -> listOf("name", "pid", "cpu", "memory", "vsz", "stat")
        list == ServiceList.Log -> listOf("time", "message")
        list == ServiceList.Servers -> listOf("name", "delay", "alive", "type", "provider", "udp")
        list == ServiceList.Providers -> listOf("provider", "count", "alive")
        list == ServiceList.Domains -> listOf("rule", "group", "interface", "type", "enabled", "group-enabled", "name")
        service == "mihomo" -> listOf("name", "selected", "type", "count", "alive", "delay")
        else -> listOf("group", "interface", "count", "group-enabled")
    }
    return fields.map { field ->
        val title = titles[field]?.let { stringResource(it) } ?: when (field) {
            "cpu" -> "CPU, %"
            "memory" -> "RAM, %"
            else -> field.uppercase()
        }
        val width = when (field) {
            "message" -> 580
            "name", "rule", "selected" -> 260
            "group", "provider", "time" -> 175
            else -> 116
        }
        val flag = field in setOf("enabled", "group-enabled", "alive", "udp")
        TableColumn(field, title, width.dp) { row ->
            val value = row[field].orEmpty()
            if (flag) when (value) {
                "true" -> yes
                "false" -> no
                else -> value
            } else value
        }
    }
}
