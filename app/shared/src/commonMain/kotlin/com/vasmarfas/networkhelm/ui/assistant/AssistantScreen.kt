package com.vasmarfas.networkhelm.ui.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowUp
import com.composables.icons.lucide.History
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquare
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Square
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.UnstyledButton
import com.composeunstyled.UnstyledIcon
import com.vasmarfas.networkhelm.PlacementButton
import com.vasmarfas.networkhelm.Shell
import com.vasmarfas.networkhelm.ui.fleet.Actions
import com.vasmarfas.networkhelm.ui.fleet.HintLine
import com.vasmarfas.networkhelm.ui.fleet.Panel
import com.vasmarfas.networkhelm.ui.fleet.Result
import com.vasmarfas.networkhelm.ui.fleet.Status
import com.vasmarfas.networkhelm.ui.kit.Button
import com.vasmarfas.networkhelm.ui.kit.Hint
import com.vasmarfas.networkhelm.ui.kit.IconButton
import com.vasmarfas.networkhelm.ui.kit.LocalTouchScreen
import com.vasmarfas.networkhelm.ui.kit.Select
import com.vasmarfas.networkhelm.ui.kit.TextField
import com.vasmarfas.networkhelm.ui.kit.Toggle
import com.vasmarfas.networkhelm.ui.kit.hand
import com.vasmarfas.networkhelm.ui.kit.rememberCopier
import com.vasmarfas.networkhelm.ui.kit.touchTarget
import com.vasmarfas.networkhelm.ui.theme.Theme
import com.vasmarfas.networkhelm.ui.theme.evangelionActive
import com.vasmarfas.networkhelm.ui.theme.on
import kotlinx.coroutines.launch
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.assistant_access
import networkhelm.app.shared.generated.resources.assistant_diagnostics
import networkhelm.app.shared.generated.resources.assistant_diagnostics_hint
import networkhelm.app.shared.generated.resources.assistant_extended
import networkhelm.app.shared.generated.resources.assistant_extended_hint
import networkhelm.app.shared.generated.resources.assistant_history
import networkhelm.app.shared.generated.resources.assistant_history_private
import networkhelm.app.shared.generated.resources.assistant_history_private_hint
import networkhelm.app.shared.generated.resources.assistant_account_failed
import networkhelm.app.shared.generated.resources.assistant_add
import networkhelm.app.shared.generated.resources.assistant_advisor
import networkhelm.app.shared.generated.resources.assistant_apply
import networkhelm.app.shared.generated.resources.assistant_auto
import networkhelm.app.shared.generated.resources.assistant_auto_hint
import networkhelm.app.shared.generated.resources.assistant_begin
import networkhelm.app.shared.generated.resources.assistant_chat
import networkhelm.app.shared.generated.resources.assistant_chatgpt
import networkhelm.app.shared.generated.resources.assistant_codex
import networkhelm.app.shared.generated.resources.assistant_clear
import networkhelm.app.shared.generated.resources.assistant_confirm
import networkhelm.app.shared.generated.resources.assistant_confirm_hint
import networkhelm.app.shared.generated.resources.assistant_edit
import networkhelm.app.shared.generated.resources.assistant_enable_auto
import networkhelm.app.shared.generated.resources.assistant_send_hint
import networkhelm.app.shared.generated.resources.assistant_invalid
import networkhelm.app.shared.generated.resources.assistant_magi
import networkhelm.app.shared.generated.resources.assistant_network
import networkhelm.app.shared.generated.resources.assistant_no_answer
import networkhelm.app.shared.generated.resources.assistant_no_target
import networkhelm.app.shared.generated.resources.assistant_options
import networkhelm.app.shared.generated.resources.assistant_permissions
import networkhelm.app.shared.generated.resources.assistant_placeholder
import networkhelm.app.shared.generated.resources.assistant_private
import networkhelm.app.shared.generated.resources.assistant_profiles
import networkhelm.app.shared.generated.resources.assistant_read
import networkhelm.app.shared.generated.resources.assistant_read_hint
import networkhelm.app.shared.generated.resources.assistant_plan_limit
import networkhelm.app.shared.generated.resources.assistant_plan_unavailable
import networkhelm.app.shared.generated.resources.assistant_refused
import networkhelm.app.shared.generated.resources.assistant_reference
import networkhelm.app.shared.generated.resources.assistant_reload
import networkhelm.app.shared.generated.resources.assistant_send
import networkhelm.app.shared.generated.resources.assistant_sharing
import networkhelm.app.shared.generated.resources.assistant_solo
import networkhelm.app.shared.generated.resources.assistant_storage
import networkhelm.app.shared.generated.resources.assistant_three
import networkhelm.app.shared.generated.resources.assistant_timeout
import networkhelm.app.shared.generated.resources.assistant_sent
import networkhelm.app.shared.generated.resources.assistant_roles
import networkhelm.app.shared.generated.resources.assistant_run_probe
import networkhelm.app.shared.generated.resources.assistant_snapshot
import networkhelm.app.shared.generated.resources.assistant_tabs
import networkhelm.app.shared.generated.resources.assistant_tabs_hint
import networkhelm.app.shared.generated.resources.assistant_title
import networkhelm.app.shared.generated.resources.assistant_tools_active
import networkhelm.app.shared.generated.resources.assistant_windows
import networkhelm.app.shared.generated.resources.assistant_windows_hint
import networkhelm.app.shared.generated.resources.list_open
import networkhelm.app.shared.generated.resources.assistant_too_long
import networkhelm.app.shared.generated.resources.assistant_verify
import networkhelm.app.shared.generated.resources.assistant_votes
import networkhelm.app.shared.generated.resources.assistant_welcome
import networkhelm.app.shared.generated.resources.assistant_you
import networkhelm.app.shared.generated.resources.fleet_cancel
import networkhelm.app.shared.generated.resources.fleet_changed
import networkhelm.app.shared.generated.resources.fleet_close
import networkhelm.app.shared.generated.resources.fleet_newer
import networkhelm.app.shared.generated.resources.fleet_older
import networkhelm.app.shared.generated.resources.fleet_reading
import networkhelm.app.shared.generated.resources.fleet_stop
import networkhelm.app.shared.generated.resources.output_copy
import org.jetbrains.compose.resources.stringResource

@Composable
private fun Failure.title() = stringResource(when (this) {
    Failure.Storage -> Res.string.assistant_storage
    Failure.Invalid -> Res.string.assistant_invalid
    Failure.Network -> Res.string.assistant_network
    Failure.Timeout -> Res.string.assistant_timeout
    Failure.Refused -> Res.string.assistant_refused
    Failure.PlanLimit -> Res.string.assistant_plan_limit
    Failure.PlanUnavailable -> Res.string.assistant_plan_unavailable
    Failure.Access -> Res.string.assistant_access
    Failure.Empty -> Res.string.assistant_no_answer
    Failure.Unavailable -> Res.string.assistant_account_failed
    Failure.Stopped -> Res.string.fleet_cancel
    Failure.Changed -> Res.string.fleet_changed
})

@Composable
private fun Permission.title() = stringResource(when (this) {
    Permission.Advisor -> Res.string.assistant_advisor
    Permission.Read -> Res.string.assistant_read
    Permission.Diagnostics -> Res.string.assistant_diagnostics
    Permission.Confirm -> Res.string.assistant_confirm
    Permission.Auto -> Res.string.assistant_auto
})

@Composable
internal fun AssistantScreen(shell: Shell, floating: Boolean? = null) {
    val assistant = shell.assistant
    val draft = assistant.draft
    val screen = rememberCoroutineScope()
    val p = Theme.palette
    val eva = evangelionActive()
    var editor by assistant::editor
    var options by assistant::options
    var past by assistant::past
    LaunchedEffect(assistant) {
        assistant.load()
        if (assistant.loaded && assistant.profiles.entries.isEmpty()) editor = ""
    }
    LaunchedEffect(eva) {
        if (!eva && assistant.council) assistant.reset()
    }
    val shownEditor = editor
    BoxWithConstraints(Modifier.fillMaxSize().onPreviewKeyEvent {
        if (it.type == KeyEventType.KeyDown && it.key == Key.Escape) {
            assistant.back()
            true
        } else false
    }.background(p.workspace).testTag("assistant").padding(10.dp)) {
        val narrow = maxWidth < 760.dp || maxHeight < 420.dp
        LaunchedEffect(narrow) { if (!narrow) options = false }
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(when {
                    past -> Res.string.assistant_history
                    assistant.council -> Res.string.assistant_magi
                    floating == true && shownEditor != null -> Res.string.assistant_profiles
                    floating == true -> Res.string.assistant_chat
                    else -> Res.string.assistant_title
                }),
                    Modifier.weight(1f), style = Theme.type.strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (shownEditor == null && assistant.loaded) {
                    if (past) {
                        IconButton(Lucide.MessageSquare, stringResource(Res.string.assistant_chat), { past = false }, Modifier.testTag("assistant-return"))
                    } else if (narrow) {
                        IconButton(if (options) Lucide.MessageSquare else Lucide.SlidersHorizontal,
                            stringResource(if (options) Res.string.assistant_chat else Res.string.assistant_options),
                            { options = !options }, Modifier.testTag("assistant-options"))
                    }
                    if (!past) IconButton(Lucide.History, stringResource(Res.string.assistant_history), {
                        past = true
                        options = false
                    }, Modifier.testTag("assistant-history"), enabled = !assistant.busy && assistant.pending == null)
                    if (!options) IconButton(Lucide.Plus, stringResource(Res.string.assistant_clear), {
                        past = false
                        assistant.reset()
                    }, Modifier.testTag("assistant-new"), enabled = !assistant.busy)
                }
                if (floating != null) PlacementButton(shell, floating)
                if (floating != true) IconButton(Lucide.X, stringResource(Res.string.fleet_close), assistant::close, Modifier.testTag("assistant-close"))
            }
            assistant.issue?.let { problem ->
                Text(problem.title(), color = p.danger)
                if (problem == Failure.Storage) Button(stringResource(Res.string.assistant_reload), {
                    screen.launch {
                        assistant.reset()
                        assistant.load()
                        editor = null
                    }
                })
            }
            when {
                !assistant.loaded -> if (assistant.issue == null) HintLine(stringResource(Res.string.fleet_reading))
                past -> Box(Modifier.weight(1f).fillMaxWidth()) { HistoryPanel(assistant) { past = false } }
                shownEditor != null -> key(shownEditor) {
                    ProfileEditor(assistant, assistant.profiles.find(shownEditor), { editor = it }) {
                        editor = null
                        options = false
                    }
                }
                else -> Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (!narrow || options || assistant.current == null) {
                        Configuration(assistant, eva, if (narrow) Modifier.fillMaxWidth() else Modifier.width(304.dp)) {
                            editor = it
                        }
                    }
                    if ((!narrow || !options) && assistant.current != null) {
                        Chat(assistant, draft, Modifier.weight(1f), narrow)
                    }
                }
            }
        }
    }
}

@Composable
private fun Configuration(a: Assistant, eva: Boolean, modifier: Modifier, edit: (String) -> Unit) {
    val profiles = a.profiles
    val current = a.current
    val scope = rememberCoroutineScope()
    var arm by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val enabled = !saving && !a.busy && a.pending == null
    fun select(next: Profiles, council: Boolean = false) {
        if (!enabled) return
        arm = false
        saving = true
        scope.launch {
            try {
                if (a.update(next) && council) a.reset(magi = true)
            } finally {
                saving = false
            }
        }
    }
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Panel {
            Text(stringResource(Res.string.assistant_profiles), style = Theme.type.strong)
            if (current != null) {
                Select(current, profiles.entries, { it.name }, {
                    if (it !== current) select(profiles.copy(selected = it.id))
                }, Modifier.fillMaxWidth().testTag("assistant-choose"))
                val method = when {
                    current.direct -> stringResource(Res.string.assistant_chatgpt)
                    current.subscription -> stringResource(Res.string.assistant_codex)
                    else -> current.settings.provider.label()
                }
                HintLine(listOf(method, a.models.resolve(current).settings.model).filter { it.isNotBlank() }.joinToString(" / "))
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(stringResource(Res.string.assistant_add), { edit("") }, Modifier.testTag("assistant-add"), enabled = enabled, primary = current == null)
                if (current != null) Button(stringResource(Res.string.assistant_edit), { edit(current.id) }, enabled = enabled)
            }
        }
        if (eva) Panel {
            Button(stringResource(if (a.council) Res.string.assistant_solo else Res.string.assistant_magi), {
                a.reset(magi = !a.council)
                arm = false
            }, Modifier.testTag("assistant-council"), enabled = enabled && profiles.magi.size == 3, primary = a.council)
            HintLine(stringResource(if (a.council) Res.string.assistant_votes else Res.string.assistant_three))
            if (a.council) HintLine(stringResource(Res.string.assistant_roles))
            if (a.council) for ((index, id) in profiles.magi.withIndex()) {
                val entry = profiles.find(id) ?: continue
                Text(seatName(index), style = Theme.type.mono)
                Select(entry, profiles.entries, { it.name }, {
                    val seats = profiles.magi.toMutableList()
                    val other = seats.indexOf(it.id)
                    if (other >= 0) seats[other] = id
                    seats[index] = it.id
                    select(profiles.copy(magi = seats), council = true)
                }, Modifier.fillMaxWidth())
            }
        }
        if (current == null) return@Column
        Panel {
            Text(stringResource(Res.string.assistant_permissions), style = Theme.type.strong)
            Select(a.permission, Permission.entries, { it.title() }, {
                if (enabled && it != a.permission) {
                    a.configure(if (it == Permission.Auto) Permission.Confirm else it)
                    arm = it == Permission.Auto
                }
            }, Modifier.fillMaxWidth().testTag("assistant-permission"))
            if (a.permission != Permission.Advisor) {
                Text(a.target?.title ?: stringResource(Res.string.assistant_no_target), style = Theme.type.strong)
                Toggle(a.allTabs, stringResource(Res.string.assistant_tabs), stringResource(Res.string.assistant_tabs_hint),
                    "assistant-tabs", enabled) {
                    arm = false
                    a.configure(if (a.permission == Permission.Auto) Permission.Confirm else a.permission, it)
                }
                Toggle(a.showWindows, stringResource(Res.string.assistant_windows), stringResource(Res.string.assistant_windows_hint),
                    "assistant-windows", enabled) { on -> a.rememberOptions { it.copy(assistantTools = on) } }
            }
            HintLine(stringResource(when (a.permission) {
                Permission.Advisor -> Res.string.assistant_private
                Permission.Read -> Res.string.assistant_read_hint
                Permission.Diagnostics -> Res.string.assistant_diagnostics_hint
                Permission.Confirm -> Res.string.assistant_confirm_hint
                Permission.Auto -> Res.string.assistant_auto_hint
            }))
            if (a.permission != Permission.Advisor && a.permission != Permission.Read) {
                Toggle(a.extended, stringResource(Res.string.assistant_extended), stringResource(Res.string.assistant_extended_hint),
                    "assistant-extended", enabled && a.target != null) { on -> a.rememberOptions { it.copy(assistantConfig = on) } }
            }
            if (arm) {
                Text(stringResource(Res.string.assistant_auto_hint), color = Theme.palette.danger)
                Button(stringResource(Res.string.assistant_enable_auto), {
                    a.configure(Permission.Auto)
                    arm = false
                }, Modifier.testTag("assistant-arm"), enabled = enabled && a.target != null, danger = true)
                Button(stringResource(Res.string.fleet_cancel), { arm = false })
            }
        }
        ReferencePanel(a, enabled)
        Toggle(a.temporary, stringResource(Res.string.assistant_history_private), stringResource(Res.string.assistant_history_private_hint),
            "assistant-temporary", enabled && a.history.isEmpty()) { a.temporary = it }
        HintLine(stringResource(Res.string.assistant_sharing))
    }
}

@Composable
private fun Chat(a: Assistant, draft: TextFieldState, modifier: Modifier, narrow: Boolean) {
    val p = Theme.palette
    val list = rememberLazyListState()
    val latest = a.history.lastOrNull()
    val recipients = a.participants.map { it.name }
    val ready = a.ready && draft.text.isNotBlank() && draft.text.length <= 12000
    fun send() {
        if (ready) {
            a.send(draft.text.toString())
            draft.setTextAndPlaceCursorAtEnd("")
        }
    }
    LaunchedEffect(latest, a.busy) {
        if (latest != null && a.history.isNotEmpty()) list.scrollToItem(a.history.lastIndex)
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ModelPicker(a)
        Text(listOfNotNull(recipients.joinToString(", "), a.permission.title(), if (a.allTabs) stringResource(Res.string.assistant_tabs) else null, a.target?.title).joinToString(" / "),
            style = Theme.type.small, color = if (a.permission == Permission.Auto) p.danger else p.accent, maxLines = 2, overflow = TextOverflow.Ellipsis)
        LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("assistant-log"), state = list, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (a.history.isEmpty()) item {
                if (a.council) MagiBoard(recipients, emptyList())
                Panel {
                    Text(stringResource(Res.string.assistant_welcome), style = Theme.type.strong)
                    HintLine(stringResource(Res.string.assistant_begin))
                    HintLine(stringResource(Res.string.assistant_sharing))
                }
            }
            items(a.history.size) { index ->
                val turn = a.history[index]
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Panel {
                        Text(stringResource(Res.string.assistant_you), color = p.accent, style = Theme.type.strong)
                        Text(turn.question)
                    }
                    if (a.council) MagiBoard(turn.replies.map { it.name }, turn.replies)
                    for ((seat, reply) in turn.replies.withIndex()) Message(a, reply, seat.takeIf { a.council }, turn === latest)
                    if (turn.result != null) Panel {
                        turn.edit?.let { edit ->
                            Text(listOfNotNull(edit.tab.title, edit.path.cli, edit.id).joinToString("  "), style = Theme.type.strong)
                            for ((name, value) in edit.changes) {
                                Text(name, style = Theme.type.mono)
                                Text(stringResource(Res.string.fleet_older) + "   " + edit.expected.getValue(name), color = p.muted)
                                Text(stringResource(Res.string.fleet_newer) + "   " + value)
                            }
                        }
                        if (turn === a.pending) {
                            Actions {
                                Button(stringResource(Res.string.assistant_apply), a::confirm, Modifier.testTag("assistant-apply"), enabled = !a.busy, primary = true)
                                Button(stringResource(Res.string.fleet_cancel), { turn.result = Result.Stopped }, enabled = !a.busy)
                            }
                        } else Status(turn.result)
                        if (turn.result == Result.Unverified) HintLine(stringResource(Res.string.assistant_verify))
                    }
                }
            }
        }
        if (narrow && a.permission == Permission.Auto) HintLine(stringResource(Res.string.assistant_auto_hint))
        if (draft.text.length > 12000) Text(stringResource(Res.string.assistant_too_long), color = p.danger)
        val busy = a.busy
        val touch = touchTarget
        val mobile = LocalTouchScreen.current
        val allow = busy || ready
        val label = stringResource(if (busy) Res.string.fleet_stop else Res.string.assistant_send)
        val shortcut = stringResource(Res.string.assistant_send_hint)
        val color = when {
            busy -> p.danger
            ready -> p.accent
            else -> p.raised
        }
        TextField(draft, Modifier.fillMaxWidth().heightIn(max = 132.dp).testTag("assistant-input").onPreviewKeyEvent {
            if (it.type != KeyEventType.KeyDown || it.key != Key.Enter && it.key != Key.NumPadEnter ||
                it.isShiftPressed || mobile && !it.isCtrlPressed) false
            else {
                if (draft.composition == null) send()
                draft.composition == null
            }
        }, placeholder = stringResource(Res.string.assistant_placeholder), wrap = true) {
            Hint(if (busy || mobile) label else "$label ($shortcut)") {
                val shape = if (evangelionActive()) RoundedCornerShape(0.dp) else CircleShape
                UnstyledButton(
                    onClick = { if (busy) a.stop() else send() },
                    enabled = allow,
                    modifier = Modifier.testTag(if (busy) "assistant-stop" else "assistant-send")
                        .size(touch ?: 32.dp).clip(shape).background(color).hand(allow),
                ) {
                    UnstyledIcon(if (busy) Lucide.Square else Lucide.ArrowUp, label, Modifier.size(19.dp),
                        tint = if (allow) p.on(color) else p.faint)
                }
            }
        }
    }
}

@Composable
private fun Message(a: Assistant, response: Response, seat: Int?, latest: Boolean) {
    val p = Theme.palette
    val copier = rememberCopier()
    val answer = response.reply
    val failure = response.error
    var inspect by remember(response) { mutableStateOf(false) }
    Panel {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(listOfNotNull(seat?.let { seatName(it) }, response.name).joinToString(" / "), Modifier.weight(1f), style = Theme.type.strong)
            if (answer != null) Button(stringResource(Res.string.output_copy), { copier.copy(answer.answer) })
        }
        if (response.tools.isNotEmpty()) {
            Button(stringResource(Res.string.assistant_sent, response.tools.size), { inspect = !inspect })
            for (read in response.tools) {
                if (!inspect && read.query == null) continue
                val label = when (read.name) {
                    "devices" -> stringResource(Res.string.assistant_tabs)
                    "reference" -> stringResource(Res.string.assistant_reference)
                    "context" -> stringResource(Res.string.assistant_snapshot)
                    else -> read.name
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(label, Modifier.weight(1f), color = p.accent, style = Theme.type.mono)
                    if (read.canOpen && read.tab === a.target) Button(stringResource(Res.string.list_open), { a.open(read) })
                }
                if (inspect) SelectionContainer { Text(read.data, style = Theme.type.mono) }
            }
        }
        response.running?.let { query ->
            HintLine(stringResource(Res.string.assistant_tools_active, listOfNotNull(query.device, query.name, query.input.take(128)).joinToString(" ")))
        }
        if (latest) response.proposal?.let { query ->
            Button(stringResource(Res.string.assistant_run_probe, query.name, query.input), {
                a.send("${query.name} ${query.input}")
            }, enabled = a.ready)
        }
        when {
            failure != null -> Text(listOfNotNull(failure.title(), response.status?.toString()).joinToString(" "), color = p.danger)
            answer != null -> {
                SelectionContainer { Text(answer.answer) }
                answer.change?.let { Text(listOfNotNull(it.path, it.port, it.field, it.value).joinToString("  "), style = Theme.type.mono) }
            }
            else -> HintLine(response.preview.takeIf { it.isNotBlank() && !it.trimStart().startsWith("{") } ?: stringResource(Res.string.fleet_reading))
        }
    }
}
