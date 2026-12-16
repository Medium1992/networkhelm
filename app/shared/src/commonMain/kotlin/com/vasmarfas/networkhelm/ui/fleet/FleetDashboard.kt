package com.vasmarfas.networkhelm.ui.fleet

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.Shell
import com.vasmarfas.networkhelm.app.SavedRouter
import com.vasmarfas.networkhelm.ui.connect.kindLabel
import com.vasmarfas.networkhelm.ui.connect.problemText
import com.vasmarfas.networkhelm.ui.kit.Button
import com.vasmarfas.networkhelm.ui.kit.Checkbox
import com.vasmarfas.networkhelm.ui.kit.hand
import com.vasmarfas.networkhelm.ui.main.Meter
import com.vasmarfas.networkhelm.ui.theme.Theme
import com.vasmarfas.networkhelm.ui.theme.evaPanel
import com.vasmarfas.networkhelm.ui.theme.evangelionActive
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.fleet_ports_info
import networkhelm.app.shared.generated.resources.fleet_cpu
import networkhelm.app.shared.generated.resources.fleet_disk
import networkhelm.app.shared.generated.resources.fleet_inventory
import networkhelm.app.shared.generated.resources.fleet_last
import networkhelm.app.shared.generated.resources.fleet_latest
import networkhelm.app.shared.generated.resources.fleet_links
import networkhelm.app.shared.generated.resources.fleet_links_down
import networkhelm.app.shared.generated.resources.fleet_links_errors
import networkhelm.app.shared.generated.resources.fleet_memory
import networkhelm.app.shared.generated.resources.fleet_more_issues
import networkhelm.app.shared.generated.resources.fleet_ms
import networkhelm.app.shared.generated.resources.fleet_no_metric
import networkhelm.app.shared.generated.resources.fleet_normal
import networkhelm.app.shared.generated.resources.fleet_polling
import networkhelm.app.shared.generated.resources.fleet_port_up
import networkhelm.app.shared.generated.resources.fleet_saved
import networkhelm.app.shared.generated.resources.fleet_show
import networkhelm.app.shared.generated.resources.fleet_start_info
import networkhelm.app.shared.generated.resources.fleet_start_title
import networkhelm.app.shared.generated.resources.fleet_uptime
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun FleetDashboard(shell: Shell, scope: List<SavedRouter>, rows: List<SavedRouter>, compact: Boolean) {
    val f = shell.fleet
    val profiles = f.profiles
    val board = f.layouts.current
    val samples = profiles.health
    val data = scope.mapNotNull { samples[it] }
    val attention = data.count { it.attention(f.limit) }
    val latest = data.maxOfOrNull { it.at }
    val widgets = board.widgets.filter {
        when (it) {
            Widget.Status -> false
            Widget.Interfaces -> true
            else -> latest != null
        }
    }
    fun show(filter: Condition) {
        profiles.condition = filter
        f.page = FleetPage.Saved
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val max = (maxWidth / 296.dp).toInt().coerceIn(1, 4)
        val lines = ((widgets.size + max - 1) / max).coerceAtLeast(1)
        val fit = ((widgets.size + lines - 1) / lines).coerceAtLeast(1)
        val columns = board.columns.takeIf { it > 0 }?.coerceAtMost(max) ?: fit
        LazyColumn(Modifier.fillMaxSize().testTag("fleet-board"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (Widget.Status in board.widgets) item {
                val counts = listOf(
                    Condition.All to scope.size,
                    Condition.Responding to data.size - attention,
                    Condition.Attention to attention,
                    Condition.Unchecked to scope.size - data.size,
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (line in counts.chunked(if (compact) 2 else 4)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for ((condition, n) in line) {
                                val p = Theme.palette
                                val tone = when {
                                    n == 0 -> p.muted
                                    condition == Condition.Attention -> p.danger
                                    condition == Condition.Responding -> p.success
                                    else -> p.accent
                                }
                                val frame = if (evangelionActive()) Modifier.evaPanel(p, tone)
                                    else Modifier.background(p.surface, RoundedCornerShape(Theme.metrics.radius))
                                Row(
                                    Modifier.weight(1f).then(frame).clickable { show(condition) }.hand()
                                        .testTag("fleet-count-" + condition.name).padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(n.toString(), style = Theme.type.strong.copy(fontSize = Theme.type.strong.fontSize * 1.4f,
                                        lineHeight = Theme.type.strong.lineHeight * 1.4f), color = tone)
                                    Text(stringResource(condition.title()), style = Theme.type.small, color = p.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
            if (latest == null) item {
                Panel {
                    Text(stringResource(Res.string.fleet_start_title), style = Theme.type.strong)
                    HintLine(stringResource(Res.string.fleet_start_info))
                    if (!profiles.watchOnly) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        for ((kind, count) in scope.groupingBy { it.protocol.kind }.eachCount()) {
                            Button(kindLabel(kind) + "   " + count, {
                                f.layouts.edit(board.copy(kind = kind))
                                show(Condition.All)
                            })
                        }
                    }
                }
            }
            if (!f.detailed) for (line in widgets.chunked(columns)) item {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (widget in line) {
                        DashboardWidget(shell, widget, scope, Modifier.weight(1f).fillMaxHeight())
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(Res.string.fleet_inventory, rows.size), style = Theme.type.strong)
                        if (latest != null) HintLine(stringResource(Res.string.fleet_latest, timeOf(latest)))
                    }
                    Button(stringResource(Res.string.fleet_saved), { f.page = FleetPage.Saved }, Modifier.testTag("fleet-all-profiles"))
                }
            }
            items(rows.size) { i -> ProfileRow(shell, rows[i], i, compact) }
        }
    }
}

@Composable
private fun DashboardWidget(shell: Shell, widget: Widget, scope: List<SavedRouter>, modifier: Modifier) {
    val f = shell.fleet
    val profiles = f.profiles
    val p = Theme.palette
    val eva = evangelionActive()
    val samples = profiles.health
    val values = scope.mapNotNull { router -> samples[router]?.takeIf { it.status == Result.Ready }?.let { router to it } }
    Panel(modifier.testTag("fleet-card-" + widget.name)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(4.dp).height(14.dp).background(p.accent))
            Text(stringResource(widget.title()), style = if (eva) Theme.type.section else Theme.type.strong)
        }
        when (widget) {
            Widget.Problems -> {
                val issues = scope.filter { samples[it]?.attention(f.limit) == true }
                if (issues.isEmpty()) HintLine(stringResource(Res.string.fleet_normal))
                for (router in issues.take(4)) {
                    val status = samples[router] ?: continue
                    val reason = if (status.status != Result.Ready) status.status.label() else status.sample.alarms(f.limit).firstOrNull()?.label()
                    if (reason != null) MetricLine(router.label, stringResource(reason), p.danger) { shell.profile(router) }
                }
                if (issues.size > 4) HintLine(stringResource(Res.string.fleet_more_issues, issues.size - 4))
            }
            Widget.Versions -> {
                val versions = values.groupingBy { (router, item) -> router.protocol.kind to item.version }
                    .eachCount().entries.sortedByDescending { it.value }
                if (versions.isEmpty()) HintLine(stringResource(Res.string.fleet_no_metric))
                for ((version, n) in versions.take(4)) {
                    MetricLine(kindLabel(version.first) + " " + version.second, n.toString(), p.accent)
                    Meter(n.toFloat() / values.size, Modifier.fillMaxWidth().height(if (eva) 13.dp else 3.dp))
                }
            }
            Widget.Interfaces -> {
                val ports = scope.mapNotNull { router -> profiles.links[router]?.let { router to it } }
                    .sortedByDescending { it.second.errors.size + it.second.down.size }
                if (ports.isEmpty()) HintLine(stringResource(Res.string.fleet_ports_info))
                for ((router, sample) in ports.take(4)) {
                    MetricLine(router.label, stringResource(Res.string.fleet_port_up, sample.up, sample.total),
                        if (sample.errors.isNotEmpty()) p.warning else p.accent) { shell.profile(router) }
                }
            }
            Widget.Cpu, Widget.Memory, Widget.Disk, Widget.Time -> {
                val top = values.mapNotNull { (router, item) ->
                    item.sample.reading?.metric(widget)?.let { router to it }
                }.sortedByDescending { it.second }
                if (top.isEmpty()) HintLine(stringResource(Res.string.fleet_no_metric))
                for ((router, number) in top.take(4)) {
                    val time = widget == Widget.Time
                    val label = if (time) stringResource(Res.string.fleet_ms, number.toLong()) else number.toInt().toString() + "%"
                    val color = if (!time && number >= f.limit) p.danger else p.accent
                    val history = samples[router]?.sample?.history.orEmpty().mapNotNull { it.metric(widget) }
                    val peak = if (time) top.first().second.coerceAtLeast(1.0) else 100.0
                    MetricLine(router.label, label, color, history, if (time) null else f.limit) { shell.profile(router) }
                    Meter((number / peak).toFloat(), Modifier.fillMaxWidth().height(if (eva) 13.dp else 3.dp), color)
                }
            }
            Widget.Status -> Unit
        }
    }
}

private fun Reading.metric(widget: Widget): Double? = when (widget) {
    Widget.Cpu -> cpu
    Widget.Memory -> memory
    Widget.Disk -> disk
    Widget.Time -> elapsed.toDouble()
    else -> null
}

private fun Shell.profile(router: SavedRouter) {
    fleetShown = false
    pick(router, connect = false)
}

@Composable
private fun MetricLine(
    title: String,
    value: String,
    color: Color,
    history: List<Double> = emptyList(),
    limit: Int? = null,
    open: (() -> Unit)? = null,
) {
    val action = if (open != null) Modifier.clickable(onClick = open).hand() else Modifier
    Row(Modifier.fillMaxWidth().then(action), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, Modifier.weight(1f), style = Theme.type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (history.isNotEmpty()) {
            val palette = Theme.palette
            val peak = if (limit == null) history.max().coerceAtLeast(1.0) else 100.0
            Canvas(Modifier.width(48.dp).height(12.dp)) {
                if (history.size < 2) return@Canvas
                val step = size.width / history.lastIndex
                val stroke = 1.dp.toPx()
                fun point(i: Int) = Offset(step * i, stroke / 2 + (size.height - stroke) * (1f - (history[i] / peak).toFloat().coerceIn(0f, 1f)))
                for (i in 1..history.lastIndex) {
                    val tone = if (limit != null && history[i] >= limit) palette.danger else palette.accent
                    drawLine(tone, point(i - 1), point(i), stroke)
                }
            }
        }
        Text(value, Modifier.widthIn(max = 160.dp), style = Theme.type.small, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun ProfileRow(shell: Shell, router: SavedRouter, index: Int, compact: Boolean) {
    val f = shell.fleet
    val profiles = f.profiles
    val p = Theme.palette
    val status = profiles.health[router]
    val sample = status?.sample
    val read = sample?.reading
    val ports = profiles.links[router]
    val marked = profiles.marks[router]
    val monitor = router in profiles.watching
    val chosen = router in f.saved
    val current = status?.status == Result.Ready
    val alarm = status?.attention(f.limit) == true
    val checking = router in profiles.polling || marked == Result.Waiting || marked == Result.Reading
    val tone = when {
        checking -> p.accent
        alarm -> p.danger
        current -> p.success
        else -> p.faint
    }
    fun toggle(on: Boolean) {
        if (on) f.saved.add(router) else f.saved.remove(router)
    }
    Panel(Modifier.testTag("fleet-profile-$index"), alert = alarm) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Checkbox(chosen, ::toggle, Modifier.testTag("fleet-profile-pick-$index"))
            Box(Modifier.width(4.dp).height(25.dp).background(tone))
            Column(Modifier.weight(1f).clickable { toggle(!chosen) }.hand()) {
                Text(router.label, style = Theme.type.strong, color = if (chosen) p.accent else p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val version = status?.version.orEmpty()
                val meta = listOf(router.address.takeIf { router.comment.isNotBlank() }.orEmpty(), kindLabel(router.protocol.kind), version, router.group)
                Text(meta.filter { it.isNotBlank() }.joinToString("   "), style = Theme.type.small, color = p.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (!compact && !f.detailed && current && read != null) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Usage(read, f.limit)
                }
            }
            if (!compact && current && read != null) {
                Text(stringResource(Res.string.fleet_ms, read.elapsed), color = p.muted, style = Theme.type.mono)
            }
            Button(stringResource(Res.string.fleet_show), { shell.profile(router) })
        }
        if (checking) Status(if (router in profiles.polling) Result.Reading else marked)
        else if (marked != null && (profiles.task != ProfileTask.Resources || marked == Result.Stopped)) Status(marked)
        if (!checking && status != null && !current) {
            Status(status.status)
            if (read != null) HintLine(stringResource(Res.string.fleet_last))
        }
        if (current && sample != null) {
            for (reason in sample.alarms(f.limit)) Text(stringResource(reason.label()), style = Theme.type.small, color = p.danger)
        }
        if (read != null) {
            if (f.detailed) {
                Text(read.details(), style = Theme.type.mono)
            } else if (compact || !current) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { Usage(read, f.limit) }
            }
            val details = listOfNotNull(
                stringResource(Res.string.fleet_polling).takeIf { monitor }, timeOf(read.at),
                if (compact || !current) stringResource(Res.string.fleet_ms, read.elapsed) else null,
                read.values["uptime"]?.let { stringResource(Res.string.fleet_uptime) + " " + it },
                status.board.takeIf { it.isNotEmpty() && f.showBoard },
                status.identity.takeIf { it != router.label && it.isNotEmpty() },
            )
            HintLine(details.joinToString("   "))
        } else if (monitor || status != null) {
            HintLine(listOfNotNull(stringResource(Res.string.fleet_polling).takeIf { monitor }, status?.at?.let(::timeOf)).joinToString("   "))
        }
        if (ports != null) {
            Text(stringResource(Res.string.fleet_links, ports.up, ports.down.size, ports.disabled, ports.unknown), style = Theme.type.small)
            if (ports.down.isNotEmpty()) HintLine(stringResource(Res.string.fleet_links_down, ports.down.joinToString(limit = 12, truncated = "...")))
            if (ports.errors.isNotEmpty()) Text(stringResource(Res.string.fleet_links_errors, ports.errors.joinToString(limit = 12, truncated = "...")), color = p.warning)
            HintLine(timeOf(ports.at))
        }
        if (f.detailed) Text(listOf(router.displayUser, router.protocol.name, router.via).filter { it.isNotBlank() }.joinToString("   "), style = Theme.type.mono)
        val problem = f.problems[router]
        if (problem != null) Text(problemText(problem), color = p.danger) else Status(f.savedResults[router])
    }
}

@Composable
private fun RowScope.Usage(read: Reading, limit: Int) {
    LoadBar(stringResource(Res.string.fleet_cpu), read.cpu, limit, Modifier.weight(1f))
    LoadBar(stringResource(Res.string.fleet_memory), read.memory, limit, Modifier.weight(1f))
    if (read.disk != null) LoadBar(stringResource(Res.string.fleet_disk), read.disk, limit, Modifier.weight(1f))
}
