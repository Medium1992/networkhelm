package com.vasmarfas.networkhelm.ui.fleet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowDown
import com.composables.icons.lucide.ArrowUp
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.Shell
import com.vasmarfas.networkhelm.app.DeviceKind
import com.vasmarfas.networkhelm.app.SavedRouter
import com.vasmarfas.networkhelm.app.folderOf
import com.vasmarfas.networkhelm.ui.connect.kindLabel
import com.vasmarfas.networkhelm.ui.kit.Button
import com.vasmarfas.networkhelm.ui.kit.Checkbox
import com.vasmarfas.networkhelm.ui.kit.IconButton
import com.vasmarfas.networkhelm.ui.kit.Select
import com.vasmarfas.networkhelm.ui.kit.TextField
import com.vasmarfas.networkhelm.ui.kit.rememberCopier
import com.vasmarfas.networkhelm.ui.main.ActionsMenu
import com.vasmarfas.networkhelm.ui.theme.Theme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.fleet_add_watch
import networkhelm.app.shared.generated.resources.fleet_any_platform
import networkhelm.app.shared.generated.resources.fleet_auto_columns
import networkhelm.app.shared.generated.resources.fleet_background_info
import networkhelm.app.shared.generated.resources.fleet_backup
import networkhelm.app.shared.generated.resources.fleet_by_issues
import networkhelm.app.shared.generated.resources.fleet_by_name
import networkhelm.app.shared.generated.resources.fleet_cancel
import networkhelm.app.shared.generated.resources.fleet_check_count
import networkhelm.app.shared.generated.resources.fleet_columns
import networkhelm.app.shared.generated.resources.fleet_configure
import networkhelm.app.shared.generated.resources.fleet_cpu
import networkhelm.app.shared.generated.resources.fleet_delete
import networkhelm.app.shared.generated.resources.fleet_devices
import networkhelm.app.shared.generated.resources.fleet_disk
import networkhelm.app.shared.generated.resources.fleet_down
import networkhelm.app.shared.generated.resources.fleet_duration
import networkhelm.app.shared.generated.resources.fleet_empty_book
import networkhelm.app.shared.generated.resources.fleet_enter
import networkhelm.app.shared.generated.resources.fleet_filter_group
import networkhelm.app.shared.generated.resources.fleet_health
import networkhelm.app.shared.generated.resources.fleet_healthy
import networkhelm.app.shared.generated.resources.fleet_included
import networkhelm.app.shared.generated.resources.fleet_interfaces
import networkhelm.app.shared.generated.resources.fleet_layout_info
import networkhelm.app.shared.generated.resources.fleet_memory
import networkhelm.app.shared.generated.resources.fleet_modules
import networkhelm.app.shared.generated.resources.fleet_move
import networkhelm.app.shared.generated.resources.fleet_move_error
import networkhelm.app.shared.generated.resources.fleet_move_hint
import networkhelm.app.shared.generated.resources.fleet_new_panel
import networkhelm.app.shared.generated.resources.fleet_no_group
import networkhelm.app.shared.generated.resources.fleet_nothing
import networkhelm.app.shared.generated.resources.fleet_overview
import networkhelm.app.shared.generated.resources.fleet_panel_name
import networkhelm.app.shared.generated.resources.fleet_period
import networkhelm.app.shared.generated.resources.fleet_polling
import networkhelm.app.shared.generated.resources.fleet_remove_panel
import networkhelm.app.shared.generated.resources.fleet_remove_watch
import networkhelm.app.shared.generated.resources.fleet_report
import networkhelm.app.shared.generated.resources.fleet_reset_filters
import networkhelm.app.shared.generated.resources.fleet_save
import networkhelm.app.shared.generated.resources.fleet_save_note
import networkhelm.app.shared.generated.resources.fleet_saved
import networkhelm.app.shared.generated.resources.fleet_saved_info
import networkhelm.app.shared.generated.resources.fleet_scan
import networkhelm.app.shared.generated.resources.fleet_scope_all
import networkhelm.app.shared.generated.resources.fleet_search_hint
import networkhelm.app.shared.generated.resources.fleet_status
import networkhelm.app.shared.generated.resources.fleet_unchecked
import networkhelm.app.shared.generated.resources.fleet_unique_name
import networkhelm.app.shared.generated.resources.fleet_up
import networkhelm.app.shared.generated.resources.fleet_update
import networkhelm.app.shared.generated.resources.fleet_watch_all
import networkhelm.app.shared.generated.resources.fleet_versions
import networkhelm.app.shared.generated.resources.fleet_watch_count
import networkhelm.app.shared.generated.resources.fleet_watch_options
import networkhelm.app.shared.generated.resources.fleet_watch_options_info
import networkhelm.app.shared.generated.resources.fleet_watch_rule
import networkhelm.app.shared.generated.resources.main_more
import org.jetbrains.compose.resources.stringResource

private fun Order.title() = when (this) {
    Order.Name -> Res.string.fleet_by_name
    Order.Issues -> Res.string.fleet_by_issues
    Order.Cpu -> Res.string.fleet_cpu
    Order.Memory -> Res.string.fleet_memory
    Order.Disk -> Res.string.fleet_disk
    Order.Slow -> Res.string.fleet_duration
}

internal fun Condition.title() = when (this) {
    Condition.All -> Res.string.fleet_saved
    Condition.Responding -> Res.string.fleet_healthy
    Condition.Attention -> Res.string.fleet_health
    Condition.Unchecked -> Res.string.fleet_unchecked
    Condition.Watching -> Res.string.fleet_polling
}

internal fun Widget.title() = when (this) {
    Widget.Status -> Res.string.fleet_status
    Widget.Problems -> Res.string.fleet_health
    Widget.Cpu -> Res.string.fleet_cpu
    Widget.Memory -> Res.string.fleet_memory
    Widget.Disk -> Res.string.fleet_disk
    Widget.Time -> Res.string.fleet_duration
    Widget.Versions -> Res.string.fleet_versions
    Widget.Interfaces -> Res.string.fleet_interfaces
}

@Composable
internal fun ManagedDevices(shell: Shell, book: List<SavedRouter>, compact: Boolean, readFailed: Boolean) {
    val f = shell.fleet
    val profiles = f.profiles
    val layouts = f.layouts
    val board = layouts.current
    val dashboard = f.page == FleetPage.Dashboard
    var editing by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    if (book.isEmpty()) {
        Panel {
            Text(stringResource(Res.string.fleet_empty_book), style = Theme.type.strong)
            Button(stringResource(Res.string.fleet_devices), { f.page = FleetPage.Devices })
        }
        return
    }
    if (editing) {
        LayoutEditor(f, book, adding) { editing = false }
        return
    }
    val scope = profiles.scoped(book, board)
    val rows = profiles.ordered(scope, board.order)
    val targets = profiles.targets(rows)
    val enabled = targets.isNotEmpty() && !f.running && !readFailed
    val groups = remember(book) { listOf(null) + folders(book) }
    val copier = rememberCopier()
    var copies by remember { mutableStateOf<List<SavedRouter>?>(null) }
    var moving by remember { mutableStateOf<Set<SavedRouter>?>(null) }
    val queue = copies
    if (queue != null) {
        Panel(Modifier.verticalScroll(rememberScrollState())) {
            Text(stringResource(Res.string.fleet_included, queue.size), style = Theme.type.strong)
            HintLine(stringResource(Res.string.fleet_save_note))
            Actions {
                Button(stringResource(Res.string.fleet_save), {
                    copies = null
                    profiles.run(queue, ProfileTask.Backup)
                    f.page = FleetPage.Saved
                }, Modifier.testTag("fleet-background-save"), primary = true, enabled = !readFailed && !f.running && book.containsAll(queue))
                Button(stringResource(Res.string.fleet_cancel), { copies = null })
            }
            for (router in queue) HintLine(router.label + "   " + router.address)
        }
        return
    }
    val move = moving
    if (move != null) {
        MoveProfiles(shell, move) { moving = null }
        return
    }
    if (profiles.watchOnly) Actions {
        HintLine(stringResource(Res.string.fleet_watch_all))
        Button(stringResource(Res.string.fleet_reset_filters), {
            profiles.query.clearText()
            profiles.condition = Condition.All
            profiles.watchOnly = false
        }, Modifier.testTag("fleet-watch-reset"))
    } else Actions {
        Select(layouts.index, layouts.items.indices.toList(), { index ->
            layouts.items[index].name.ifBlank { stringResource(Res.string.fleet_overview) }
        }, { index ->
            layouts.select(index)
            profiles.condition = Condition.All
            profiles.query.clearText()
        }, Modifier.width(if (compact) 128.dp else 178.dp).testTag("fleet-layout"))
        if (dashboard) {
            Button(stringResource(Res.string.fleet_configure), {
                adding = false
                editing = true
            }, Modifier.testTag("fleet-configure"))
            Button(stringResource(Res.string.fleet_new_panel), {
                adding = true
                editing = true
            }, Modifier.testTag("fleet-new-panel"))
        }
        if (!compact) {
            GroupFilter(board.group, groups, Modifier.width(180.dp)) {
                layouts.edit(board.copy(group = it))
                profiles.condition = Condition.All
            }
            PlatformFilter(board.kind, Modifier.width(160.dp)) { layouts.edit(board.copy(kind = it)) }
            TextField(profiles.query, Modifier.width(280.dp).testTag("fleet-profile-filter"), placeholder = stringResource(Res.string.fleet_search_hint))
        }
    }
    if (compact && !profiles.watchOnly) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GroupFilter(board.group, groups, Modifier.weight(1f)) {
                layouts.edit(board.copy(group = it))
                profiles.condition = Condition.All
            }
            PlatformFilter(board.kind, Modifier.weight(1f)) { layouts.edit(board.copy(kind = it)) }
        }
    }
    if (compact || profiles.watchOnly) {
        TextField(profiles.query, Modifier.fillMaxWidth().testTag("fleet-profile-filter"), placeholder = stringResource(Res.string.fleet_search_hint))
    }
    val showOrder = !dashboard || profiles.condition != Condition.All || f.saved.isNotEmpty()
    @Composable
    fun Filters() {
        Select(profiles.condition, Condition.entries, { stringResource(it.title()) }, { profiles.condition = it }, Modifier.width(160.dp).testTag("fleet-condition"))
        if (!profiles.watchOnly) Select(board.order, Order.entries, { stringResource(it.title()) }, { layouts.edit(board.copy(order = it)) }, Modifier.width(178.dp).testTag("fleet-order"))
    }
    val versions = !f.running && book.any { it.protocol.kind == DeviceKind.RouterOs }
    val selected = enabled && f.saved.isNotEmpty()
    val watching = profiles.watching.isNotEmpty()
    val monitoring = watching && targets.isNotEmpty() && profiles.watching.containsAll(targets)
    val watchText = when {
        monitoring -> Res.string.fleet_remove_watch
        watching -> Res.string.fleet_add_watch
        else -> Res.string.fleet_watch_count
    }
    Actions {
        Button(stringResource(Res.string.fleet_check_count, targets.size), {
            profiles.run(targets, ProfileTask.Resources)
        }, Modifier.testTag("fleet-background-check"), primary = true, enabled = enabled)
        Button(stringResource(watchText, targets.size), {
            profiles.changeWatch(targets)
        }, Modifier.testTag("fleet-background-watch"), enabled = enabled)
        val more = mutableListOf<Triple<String, Boolean, () -> Unit>>()
        more.add(Triple(stringResource(Res.string.fleet_interfaces), enabled) {
            profiles.run(targets, ProfileTask.Interfaces)
            f.page = FleetPage.Saved
        })
        more.add(Triple(stringResource(Res.string.fleet_scan), enabled) {
            profiles.run(targets, ProfileTask.Neighbors)
            f.page = FleetPage.Map
        })
        more.add(Triple(stringResource(Res.string.fleet_backup), enabled) { copies = targets })
        more.add(Triple(stringResource(Res.string.fleet_report), targets.isNotEmpty()) { copier.copy(profiles.report(targets), rows = targets.size) })
        if (!dashboard) {
            more.add(Triple(stringResource(Res.string.fleet_move), selected) { moving = targets.toSet() })
            more.add(Triple(stringResource(Res.string.fleet_enter), selected) { f.connect(targets) })
        }
        more.add(Triple(stringResource(Res.string.fleet_update), versions) { shell.versionsShown = true })
        ActionsMenu(stringResource(Res.string.main_more), null, more, { it.second }, { it.first }, Modifier.testTag("fleet-more")) { it.third() }
        if (!compact && showOrder) Filters()
        if (dashboard && f.saved.isEmpty()) HintLine(stringResource(Res.string.fleet_scope_all, targets.size))
    }
    if (dashboard && profiles.condition == Condition.All && f.saved.isEmpty()) {
        HintLine(stringResource(Res.string.fleet_background_info, f.period, "${f.limit}%"))
    } else if (compact) Actions { Filters() }
    if (!dashboard || f.saved.isNotEmpty()) Selection(rows, f.saved, defaultAll = true)
    if (scope.isEmpty() || !dashboard && rows.isEmpty()) {
        HintLine(stringResource(Res.string.fleet_nothing))
        if (!profiles.watchOnly) Button(stringResource(Res.string.fleet_reset_filters), {
            profiles.query.clearText()
            profiles.condition = Condition.All
            layouts.edit(board.copy(group = null, kind = null))
        })
        return
    }
    if (dashboard) FleetDashboard(shell, scope, rows, compact)
    else {
        if (!compact) HintLine(stringResource(Res.string.fleet_saved_info))
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            items(rows.size) { i -> ProfileRow(shell, rows[i], i, compact) }
        }
    }
}

@Composable
private fun GroupFilter(group: String?, choices: List<String?>, modifier: Modifier, change: (String?) -> Unit) {
    Select(group, choices, {
        when (it) {
            null -> stringResource(Res.string.fleet_filter_group)
            "" -> stringResource(Res.string.fleet_no_group)
            else -> it
        }
    }, change, modifier.testTag("fleet-group"))
}

@Composable
private fun PlatformFilter(kind: DeviceKind?, modifier: Modifier, change: (DeviceKind?) -> Unit) {
    Select(kind, listOf(null) + DeviceKind.entries, {
        if (it == null) stringResource(Res.string.fleet_any_platform) else kindLabel(it)
    }, change, modifier.testTag("fleet-kind"))
}

@Composable
private fun MoveProfiles(shell: Shell, move: Set<SavedRouter>, done: () -> Unit) {
    val f = shell.fleet
    val scope = rememberCoroutineScope()
    var failure by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val destination = remember { TextFieldState() }
    Panel {
        HintLine(move.joinToString(limit = 6, truncated = "...") { it.address })
        TextField(destination, Modifier.fillMaxWidth().testTag("fleet-destination"), placeholder = stringResource(Res.string.fleet_move_hint))
        if (failure) Text(stringResource(Res.string.fleet_move_error), color = Theme.palette.danger)
        Actions {
            Button(stringResource(Res.string.fleet_save), {
                val path = folderOf(destination.text.toString())
                busy = true
                scope.launch {
                    try {
                        shell.saved.regroup(move, path)
                        f.saved.removeAll(move)
                        f.saved.addAll(move.map { it.copy(group = path) })
                        if (!f.profiles.watchOnly) f.layouts.edit(f.layouts.current.copy(group = path))
                        f.profiles.condition = Condition.All
                        done()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failure = true
                    } finally {
                        busy = false
                    }
                }
            }, Modifier.testTag("fleet-move-save"), primary = true, enabled = !busy)
            Button(stringResource(Res.string.fleet_cancel), done, enabled = !busy)
        }
    }
}

@Composable
private fun LayoutEditor(f: Fleet, book: List<SavedRouter>, adding: Boolean, close: () -> Unit) {
    val layouts = f.layouts
    val name = remember { TextFieldState(if (adding) "" else layouts.current.name) }
    var edited by remember {
        val chosen = layouts.current
        mutableStateOf(chosen.copy(widgets = chosen.widgets.sortedBy { it != Widget.Status }))
    }
    var removing by remember { mutableStateOf(false) }
    var period by remember { mutableStateOf(f.period) }
    var limit by remember { mutableStateOf(f.limit) }
    val label = name.text.toString().trim()
    val valid = (!adding || label.isNotEmpty()) && label.length <= 64 &&
        layouts.items.withIndex().none { (i, item) -> (adding || layouts.index != i) && item.name.equals(label, true) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Panel(Modifier.widthIn(max = 760.dp)) {
            Text(stringResource(if (adding) Res.string.fleet_new_panel else Res.string.fleet_configure), style = Theme.type.strong)
            TextField(name, Modifier.fillMaxWidth().testTag("fleet-panel-name"), error = !valid && label.isNotEmpty(), placeholder = stringResource(Res.string.fleet_panel_name))
            if (!valid) HintLine(stringResource(Res.string.fleet_unique_name))
            val groups = remember(book) { listOf(null) + folders(book) }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                GroupFilter(edited.group, groups, Modifier.weight(1f)) { edited = edited.copy(group = it) }
                PlatformFilter(edited.kind, Modifier.weight(1f)) { edited = edited.copy(kind = it) }
            }
            HintLine(stringResource(Res.string.fleet_layout_info))
            Actions {
                Select(edited.columns, (0..4).toList(), {
                    if (it == 0) stringResource(Res.string.fleet_auto_columns) else stringResource(Res.string.fleet_columns, it)
                }, { edited = edited.copy(columns = it) }, Modifier.width(158.dp))
                Select(edited.order, Order.entries, { stringResource(it.title()) }, { edited = edited.copy(order = it) }, Modifier.width(178.dp))
            }
        }
        Panel(Modifier.widthIn(max = 760.dp)) {
            Text(stringResource(Res.string.fleet_modules), style = Theme.type.strong)
            for (widget in edited.widgets + Widget.entries.filterNot { it in edited.widgets }) key(widget) {
                val pos = edited.widgets.indexOf(widget)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Checkbox(pos >= 0, {
                        val widgets = when {
                            !it -> edited.widgets - widget
                            widget == Widget.Status -> listOf(widget) + edited.widgets
                            else -> edited.widgets + widget
                        }
                        edited = edited.copy(widgets = widgets)
                    }, Modifier.testTag("fleet-widget-" + widget.name), enabled = pos < 0 || edited.widgets.size > 1)
                    Text(stringResource(widget.title()), Modifier.weight(1f))
                    if (pos >= 0 && widget != Widget.Status) {
                        fun move(to: Int) {
                            val list = edited.widgets.toMutableList()
                            list.add(to, list.removeAt(pos))
                            edited = edited.copy(widgets = list)
                        }
                        IconButton(Lucide.ArrowUp, stringResource(Res.string.fleet_up), { move(pos - 1) }, Modifier.testTag("fleet-up-" + widget.name), enabled = pos > 0 && edited.widgets[pos - 1] != Widget.Status)
                        IconButton(Lucide.ArrowDown, stringResource(Res.string.fleet_down), { move(pos + 1) }, enabled = pos < edited.widgets.lastIndex)
                    }
                }
            }
        }
        Panel(Modifier.widthIn(max = 760.dp)) {
            Text(stringResource(Res.string.fleet_watch_options), style = Theme.type.strong)
            HintLine(stringResource(Res.string.fleet_watch_options_info))
            Actions {
                Select(period, listOf(15, 30, 60, 120, 300), { stringResource(Res.string.fleet_period, it) }, { period = it }, Modifier.width(158.dp))
                Select(limit, listOf(70, 80, 85, 90, 95, 100), { stringResource(Res.string.fleet_watch_rule, "$it%") }, { limit = it }, Modifier.width(180.dp))
            }
        }
        if (removing) {
            Text(stringResource(Res.string.fleet_remove_panel), color = Theme.palette.danger)
            Actions {
                Button(stringResource(Res.string.fleet_delete), { layouts.remove(); close() }, danger = true)
                Button(stringResource(Res.string.fleet_cancel), { removing = false })
            }
        } else Actions {
            Button(stringResource(Res.string.fleet_save), {
                layouts.edit(edited.copy(name = label), add = adding)
                if (period != f.period || limit != f.limit) f.configure { it.copy(fleetPeriod = period, fleetLimit = limit) }
                f.profiles.condition = Condition.All
                f.profiles.query.clearText()
                close()
            }, Modifier.testTag("fleet-panel-save"), enabled = valid, primary = true)
            Button(stringResource(Res.string.fleet_cancel), close)
            if (!adding && layouts.items.size > 1) Button(stringResource(Res.string.fleet_delete), { removing = true }, danger = true)
        }
    }
}
