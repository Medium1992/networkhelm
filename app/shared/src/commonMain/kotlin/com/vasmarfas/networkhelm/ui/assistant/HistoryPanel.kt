package com.vasmarfas.networkhelm.ui.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.ui.fleet.Actions
import com.vasmarfas.networkhelm.ui.fleet.HintLine
import com.vasmarfas.networkhelm.ui.fleet.Panel
import com.vasmarfas.networkhelm.ui.fleet.timeOf
import com.vasmarfas.networkhelm.ui.kit.Button
import com.vasmarfas.networkhelm.ui.kit.TextField
import com.vasmarfas.networkhelm.ui.theme.Theme
import com.vasmarfas.networkhelm.ui.theme.evangelionActive
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.assistant_history_advisor
import networkhelm.app.shared.generated.resources.assistant_history_delete
import networkhelm.app.shared.generated.resources.assistant_history_empty
import networkhelm.app.shared.generated.resources.assistant_history_failed
import networkhelm.app.shared.generated.resources.assistant_history_filter
import networkhelm.app.shared.generated.resources.assistant_history_local
import networkhelm.app.shared.generated.resources.assistant_history_memory
import networkhelm.app.shared.generated.resources.assistant_history_missing
import networkhelm.app.shared.generated.resources.assistant_history_none
import networkhelm.app.shared.generated.resources.assistant_history_other
import networkhelm.app.shared.generated.resources.assistant_history_preview
import networkhelm.app.shared.generated.resources.assistant_history_resume
import networkhelm.app.shared.generated.resources.assistant_history_short
import networkhelm.app.shared.generated.resources.assistant_you
import networkhelm.app.shared.generated.resources.fleet_cancel
import networkhelm.app.shared.generated.resources.fleet_delete
import networkhelm.app.shared.generated.resources.main_back
import kotlin.time.Instant

@Composable
internal fun HistoryPanel(a: Assistant, onClose: () -> Unit) {
    val chats = a.chats
    val p = Theme.palette
    val search = remember { TextFieldState() }
    var selected by remember { mutableStateOf<SavedChat?>(null) }
    var deleting by remember { mutableStateOf<SavedChat?>(null) }
    val open = selected
    val enabled = !a.busy && a.pending == null
    Column(Modifier.fillMaxSize().testTag("assistant-history-panel"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (chats.failed) Text(stringResource(Res.string.assistant_history_failed), color = p.warning)
        if (open != null) {
            Button(stringResource(Res.string.main_back), { selected = null }, Modifier.testTag("history-back"))
            val eva = evangelionActive()
            val available = open.available(a.profiles, eva)
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    HintLine(stringResource(if (available) Res.string.assistant_history_advisor else Res.string.assistant_history_other))
                    if (open.short) HintLine(stringResource(Res.string.assistant_history_short))
                }
                items(open.turns) { turn ->
                    Panel {
                        Text(stringResource(Res.string.assistant_you), style = Theme.type.strong, color = p.accent)
                        SelectionContainer { Text(turn.question) }
                        for (answer in turn.answers) {
                            Text(answer.name, style = Theme.type.strong, color = p.accent)
                            if (answer.text.isBlank()) HintLine(stringResource(Res.string.assistant_history_missing))
                            else SelectionContainer { Text(answer.text) }
                        }
                    }
                }
            }
            if (available) Button(stringResource(Res.string.assistant_history_resume), {
                if (chats.resume(a, open, eva)) onClose()
            }, Modifier.fillMaxWidth().testTag("history-resume"), enabled = enabled, primary = true)
        } else {
            val query = search.text.toString().trim()
            val rows = remember(chats.entries, query) { chats.entries.filter { it.matches(query) } }
            TextField(search, Modifier.fillMaxWidth().testTag("history-search"), placeholder = stringResource(Res.string.assistant_history_filter))
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!chats.failed) item {
                    HintLine(stringResource(if (chats.ephemeral) Res.string.assistant_history_memory else Res.string.assistant_history_local))
                }
                if (rows.isEmpty()) item {
                    HintLine(stringResource(if (query.isBlank()) Res.string.assistant_history_empty else Res.string.assistant_history_none))
                }
                items(rows, key = { it.binding.id }) { chat ->
                    Panel {
                        Text(chat.turns.first().question, style = Theme.type.strong, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        HintLine(timeOf(Instant.fromEpochMilliseconds(chat.time)))
                        HintLine(chat.turns.last().answers.joinToString(", ") { it.name })
                        if (deleting == chat) {
                            Text(stringResource(Res.string.assistant_history_delete), color = p.danger)
                            Actions {
                                Button(stringResource(Res.string.fleet_delete), {
                                    chats.remove(a, chat)
                                    deleting = null
                                }, Modifier.testTag("history-confirm"), enabled = enabled, danger = true)
                                Button(stringResource(Res.string.fleet_cancel), { deleting = null })
                            }
                        } else Actions {
                            Button(stringResource(Res.string.assistant_history_preview), {
                                selected = chat
                                deleting = null
                            }, Modifier.testTag("history-view-" + chat.binding.id))
                            Button(stringResource(Res.string.fleet_delete), {
                                deleting = chat
                            }, Modifier.testTag("history-delete-" + chat.binding.id), enabled = enabled)
                        }
                    }
                }
            }
        }
    }
}
