package com.vasmarfas.networkhelm.ui.fleet

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.Shell
import com.vasmarfas.networkhelm.app.SavedRouter
import com.vasmarfas.networkhelm.ui.chart.sampleMark
import com.vasmarfas.networkhelm.ui.chart.telemetryGrid
import com.vasmarfas.networkhelm.ui.kit.Button
import com.vasmarfas.networkhelm.ui.kit.TextField
import com.vasmarfas.networkhelm.ui.main.RouterTab
import com.vasmarfas.networkhelm.ui.main.clientEntry
import com.vasmarfas.networkhelm.ui.theme.Theme
import com.vasmarfas.networkhelm.ui.theme.evaPanel
import com.vasmarfas.networkhelm.ui.theme.evangelionActive
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.fleet_access_paused
import networkhelm.app.shared.generated.resources.fleet_acknowledge
import networkhelm.app.shared.generated.resources.fleet_choose
import networkhelm.app.shared.generated.resources.fleet_cpu
import networkhelm.app.shared.generated.resources.fleet_devices
import networkhelm.app.shared.generated.resources.fleet_find_neighbor
import networkhelm.app.shared.generated.resources.fleet_map_cap
import networkhelm.app.shared.generated.resources.fleet_map_info
import networkhelm.app.shared.generated.resources.fleet_monitor
import networkhelm.app.shared.generated.resources.fleet_ms
import networkhelm.app.shared.generated.resources.fleet_no_peers
import networkhelm.app.shared.generated.resources.fleet_pause
import networkhelm.app.shared.generated.resources.fleet_period
import networkhelm.app.shared.generated.resources.fleet_port_hint
import networkhelm.app.shared.generated.resources.fleet_quiet
import networkhelm.app.shared.generated.resources.fleet_saved
import networkhelm.app.shared.generated.resources.fleet_saved_map
import networkhelm.app.shared.generated.resources.fleet_scan
import networkhelm.app.shared.generated.resources.fleet_scope_none
import networkhelm.app.shared.generated.resources.fleet_show
import networkhelm.app.shared.generated.resources.fleet_watch_info
import networkhelm.app.shared.generated.resources.fleet_watch_list
import networkhelm.app.shared.generated.resources.fleet_watch_rule
import networkhelm.app.shared.generated.resources.fleet_watch_saved
import networkhelm.app.shared.generated.resources.table_client
import org.jetbrains.compose.resources.stringResource

private class MapSource(
    val title: String,
    val values: List<Peer>,
    val result: Result?,
    val tab: RouterTab? = null,
    val router: SavedRouter? = null,
) {
    fun show(shell: Shell) {
        if (tab != null) shell.showDevice(tab)
        if (router != null) {
            shell.fleetShown = false
            shell.pick(router, connect = false)
        }
    }
}

@Composable
internal fun NetworkMap(shell: Shell, tabs: List<RouterTab>, compact: Boolean) {
    val f = shell.fleet
    val p = Theme.palette
    val eva = evangelionActive()
    val filter = remember { TextFieldState() }
    val text = filter.text.toString().trim()
    val client = stringResource(Res.string.table_client)
    val profiles = f.profiles
    val book by shell.saved.routers.collectAsState()
    val fromBook = book.isNotEmpty() && (profiles.mapSaved || f.active().isEmpty())
    val board = f.layouts.current
    val candidates = profiles.ordered(profiles.scoped(book, board), board.order)
    val targets = profiles.targets(candidates)
    val shown = if (fromBook) {
        targets.filter { it in profiles.mapResults }.map { router ->
            MapSource(router.label, profiles.peers[router].orEmpty(), profiles.mapResults[router], router = router)
        }
    } else {
        tabs.map { tab ->
            MapSource(tab.title, f.peers[tab].orEmpty(), f.mapResults[tab], tab = tab)
        }
    }
    Actions {
        if (book.isNotEmpty() && f.active().isNotEmpty()) {
            Button(stringResource(Res.string.fleet_saved), { profiles.mapSaved = true }, primary = fromBook)
            Button(stringResource(Res.string.fleet_devices), { profiles.mapSaved = false }, primary = !fromBook)
        }
        if (fromBook) {
            Button(stringResource(Res.string.fleet_scan) + " (" + targets.size + ")", {
                profiles.run(targets, ProfileTask.Neighbors)
            }, Modifier.testTag("fleet-read-saved-map"), enabled = targets.isNotEmpty() && !f.running && shell.saved.failure == null, primary = true)
            Button(stringResource(Res.string.fleet_choose), { f.page = FleetPage.Saved })
        } else {
            Button(stringResource(Res.string.fleet_scan), { f.map(tabs) }, Modifier.testTag("fleet-read-map"), enabled = tabs.isNotEmpty() && !f.running, primary = true)
            Button(stringResource(Res.string.fleet_devices), { f.page = FleetPage.Devices })
        }
    }
    if (!fromBook) Selected(tabs)
    else if (targets.isEmpty() && f.saved.isNotEmpty()) HintLine(stringResource(Res.string.fleet_scope_none))
    else if (targets.isNotEmpty()) HintLine(targets.joinToString(limit = 6, truncated = "...") { it.label })
    TextField(filter, Modifier.fillMaxWidth().testTag("fleet-map-filter"), placeholder = stringResource(Res.string.fleet_find_neighbor))
    HintLine(stringResource(Res.string.fleet_map_info))
    if (shown.none { it.values.isNotEmpty() || it.result != null }) HintLine(stringResource(if (fromBook) Res.string.fleet_saved_map else Res.string.fleet_no_peers))
    val rows = shown.associateWith { tab ->
        val list = tab.values
        remember(list, text) {
            val matches = if (text.isEmpty()) list else list.filter { peer ->
                text.isBlank() || peer.device.contains(text, true) || peer.address.contains(text, true) ||
                    peer.mac.contains(text, true) || peer.port.contains(text, true)
            }
            matches.sortedWith(compareBy({ it.port }, { it.device }, { it.address })).let {
                it to it.groupingBy { peer -> peer.port }.eachCount()
            }
        }
    }
    var focus by remember(text, f.detailed) { mutableStateOf<Pair<Any, String>?>(null) }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        for ((tab, data) in rows) {
            val (list, ports) = data
            val source = tab.tab ?: requireNotNull(tab.router)
            val selected = focus?.takeIf { it.first == source }?.second
            val filtered = if (selected == null || selected !in ports) list else list.filter { it.port == selected }
            item {
                val frame = if (eva) Modifier.evaPanel(p) else Modifier.background(p.raised)
                Row(Modifier.fillMaxWidth().then(frame).padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(tab.title, style = if (eva) Theme.type.section else Theme.type.strong)
                        if (tab.result != Result.Ready) Status(tab.result)
                        if (tab.router != null && tab.values.size == 1000) HintLine(stringResource(Res.string.fleet_map_cap))
                    }
                    Text(list.size.toString(), color = p.accent, style = Theme.type.strong)
                    Button(stringResource(Res.string.fleet_show), { tab.show(shell) })
                }
            }
            if (!f.detailed && ports.isNotEmpty()) item {
                PortMap(ports, selected) { focus = if (selected == it) null else source to it }
            }
            items(filtered.size) { i ->
                val row = filtered[i]
                val entry = clientEntry(client, row.item.values)
                val details = listOf(row.address, row.mac).filter { it.isNotBlank() }.joinToString("   ")
                Row(Modifier.fillMaxWidth().background(p.surface).clickable {
                    tab.show(shell)
                    val live = tab.tab ?: return@clickable
                    if (entry != null) live.open(entry) else live.openItem(live.placeOf(row.source).last(), row.source, row.item.id)
                }.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!f.detailed) {
                        Row(Modifier.width(if (compact) 72.dp else 150.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (eva) Box(Modifier.size(7.dp).background(p.accent))
                            else Box(Modifier.size(7.dp).background(p.accent, CircleShape))
                            Box(Modifier.width(10.dp).height(1.dp).background(p.line))
                            Text(row.port, Modifier.weight(1f), color = p.muted, style = Theme.type.small, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.width(8.dp))
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        val label = row.device.ifBlank { row.address.ifBlank { row.mac } }
                        Text(label, style = Theme.type.strong, color = p.accent)
                        if (f.detailed) Text(listOf(row.source.cli, row.port, details).joinToString("  "), style = Theme.type.mono)
                        else if (details != label) HintLine(details)
                    }
                    if (!compact && !f.detailed) HintLine(row.source.toString())
                }
            }
        }
    }
}

@Composable
private fun PortMap(ports: Map<String, Int>, selected: String?, select: (String) -> Unit) {
    val p = Theme.palette
    val eva = evangelionActive()
    val portWidth = 128.dp
    Column(Modifier.fillMaxWidth().background(p.surface).padding(horizontal = 10.dp, vertical = 6.dp)) {
        HintLine(stringResource(Res.string.fleet_port_hint))
        val links = remember(ports) { ports.toList() }
        LazyRow {
            items(links.size) { i ->
                val (name, count) = links[i]
                Column(Modifier.width(portWidth)) {
                    Canvas(Modifier.fillMaxWidth().height(28.dp)) {
                        val x = size.width / 2f
                        val y = size.height / 2f
                        val stroke = 2.dp.toPx()
                        val left = if (i == 0) x else 0f
                        val right = if (i == links.lastIndex) x else size.width
                        val trunk = if (eva) p.line else p.accent
                        val branch = if (eva && selected != null && name != selected) p.line else p.accent
                        if (eva) {
                            drawLine(trunk, Offset(left, y - stroke), Offset(right, y - stroke), stroke / 2)
                            drawLine(trunk, Offset(left, y + stroke), Offset(right, y + stroke), stroke / 2)
                        } else drawLine(trunk, Offset(left, y), Offset(right, y), stroke)
                        drawLine(branch, Offset(x, if (i == 0) 0f else y), Offset(x, size.height), stroke)
                        sampleMark(branch, Offset(x, y), 3.dp.toPx(), eva)
                    }
                    Button(name.ifEmpty { "?" } + " ($count)", { select(name) }, Modifier.fillMaxWidth().padding(horizontal = 3.dp).testTag("fleet-port-$name"), primary = name == selected)
                }
            }
        }
    }
}

@Composable
internal fun Events(f: Fleet, tabs: List<RouterTab>) {
    val p = Theme.palette
    val eva = evangelionActive()
    val intervals = listOf(15, 30, 60, 120, 300)
    val limits = listOf(70, 80, 85, 90, 95, 100)
    Actions {
        Button(stringResource(if (f.monitoring) Res.string.fleet_pause else Res.string.fleet_monitor), {
            if (f.monitoring) f.pause() else f.monitor(tabs)
        }, enabled = f.monitoring || tabs.isNotEmpty(), primary = !f.monitoring)
        Button(stringResource(Res.string.fleet_period, f.period), {
            f.configure { it.copy(fleetPeriod = intervals[(intervals.indexOf(it.fleetPeriod) + 1) % intervals.size]) }
        })
        Button(stringResource(Res.string.fleet_watch_rule, "${f.limit}%"), {
            f.configure { it.copy(fleetLimit = limits[(limits.indexOf(it.fleetLimit) + 1) % limits.size]) }
        })
    }
    if (f.monitoring || tabs.isNotEmpty()) Selected(if (f.monitoring) f.watching else tabs)
    HintLine(stringResource(Res.string.fleet_watch_info))
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (f.profiles.suspended.isNotEmpty()) item {
            Panel(alert = true) {
                Text(stringResource(Res.string.fleet_access_paused), style = Theme.type.strong)
                for (router in f.profiles.suspended) {
                    Text(router.label + "   " + router.address, style = Theme.type.small)
                    Status(f.profiles.health[router]?.status)
                }
                Button(stringResource(Res.string.fleet_acknowledge), { f.profiles.suspended.clear() })
            }
        }
        if (f.profiles.watching.isNotEmpty()) item {
            Panel {
                Text(stringResource(Res.string.fleet_watch_saved, f.profiles.watching.size), style = Theme.type.strong)
                HintLine(f.profiles.watching.joinToString(limit = 8, truncated = "...") { it.label })
                Button(stringResource(Res.string.fleet_watch_list), {
                    f.profiles.query.clearText()
                    f.profiles.watchOnly = true
                    f.profiles.condition = Condition.All
                    f.page = FleetPage.Saved
                }, Modifier.testTag("fleet-watch-list"))
            }
        }
        for (tab in f.watching) {
            val sample = f.samples[tab] ?: DeviceSample()
            item {
                val alarms = sample.alarms(f.limit)
                Panel(alert = alarms.isNotEmpty()) {
                    Text(tab.title, style = Theme.type.strong)
                    if (f.health[tab] != Result.Ready) Status(f.health[tab])
                    for (alarm in alarms) Text(stringResource(alarm.label()), color = p.danger)
                    if (f.detailed) {
                        for (v in sample.history.takeLast(4).asReversed()) {
                            Text(timeOf(v.at) + "   " + stringResource(Res.string.fleet_ms, v.elapsed) + "   CPU " + (v.cpu?.toInt()?.toString() ?: "?") + "%   RAM " + (v.memory?.toInt()?.toString() ?: "?") + "%", style = Theme.type.mono)
                        }
                    } else if (eva) {
                        val cpu = sample.reading?.cpu?.toInt()?.toString() ?: "?"
                        Text(stringResource(Res.string.fleet_cpu) + "  " + cpu + "%", style = Theme.type.mono)
                        Canvas(Modifier.height(44.dp).fillMaxWidth()) {
                            telemetryGrid(p, Rect(Offset.Zero, size), 2, 8)
                            val step = size.width / 40
                            sample.history.forEachIndexed { index, reading ->
                                val value = reading.cpu ?: return@forEachIndexed
                                val height = size.height * value.toFloat() / 100
                                val tone = if (value >= f.limit) p.danger else p.accent
                                drawRect(tone, Offset(index * step, size.height - height), Size(step * .8f, height))
                            }
                            val limit = size.height * (1 - f.limit / 100f)
                            drawLine(p.warning, Offset(0f, limit), Offset(size.width, limit), 1.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())))
                        }
                    } else {
                        HintLine(stringResource(Res.string.fleet_cpu))
                        Row(Modifier.height(36.dp).fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            for (v in sample.history) {
                                val cpu = v.cpu ?: continue
                                Box(Modifier.weight(1f).fillMaxHeight((cpu.toFloat() / 100).coerceIn(0.03f, 1f)).background(if (cpu >= f.limit) p.danger else p.accent))
                            }
                            if (sample.history.size < 40) Spacer(Modifier.weight((40 - sample.history.size).toFloat()))
                        }
                    }
                }
            }
        }
        if (f.events.isEmpty()) item { HintLine(stringResource(Res.string.fleet_quiet)) }
        items(f.events.size) { i ->
            val event = f.events[i]
            Panel(alert = event.alarm != Alarm.Recovered) {
                Text(event.device, style = Theme.type.strong)
                Text(stringResource(event.alarm.label()), color = if (event.alarm == Alarm.Recovered) p.success else p.danger)
                HintLine(timeOf(event.at))
            }
        }
    }
}
