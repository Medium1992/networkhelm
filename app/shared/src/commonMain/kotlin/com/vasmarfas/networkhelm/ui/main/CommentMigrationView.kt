package com.vasmarfas.networkhelm.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.journal.EditKind
import com.vasmarfas.networkhelm.journal.EditRecord
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.routeros.CommentVerificationFailed
import com.vasmarfas.networkhelm.routeros.RouterComments
import com.vasmarfas.networkhelm.routeros.api.ApiEncoding
import com.vasmarfas.networkhelm.ui.kit.Button
import com.vasmarfas.networkhelm.ui.kit.Checkbox
import com.vasmarfas.networkhelm.ui.kit.Select
import com.vasmarfas.networkhelm.ui.kit.TextField
import com.vasmarfas.networkhelm.ui.theme.Theme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.command_stop
import networkhelm.app.shared.generated.resources.list_cancel
import networkhelm.app.shared.generated.resources.list_find
import networkhelm.app.shared.generated.resources.migration_all
import networkhelm.app.shared.generated.resources.migration_arabic
import networkhelm.app.shared.generated.resources.migration_backupnote
import networkhelm.app.shared.generated.resources.migration_backups
import networkhelm.app.shared.generated.resources.migration_baltic
import networkhelm.app.shared.generated.resources.migration_big5
import networkhelm.app.shared.generated.resources.migration_central
import networkhelm.app.shared.generated.resources.migration_choose
import networkhelm.app.shared.generated.resources.migration_clear
import networkhelm.app.shared.generated.resources.migration_confirm
import networkhelm.app.shared.generated.resources.migration_count
import networkhelm.app.shared.generated.resources.migration_cyr
import networkhelm.app.shared.generated.resources.migration_done
import networkhelm.app.shared.generated.resources.migration_empty
import networkhelm.app.shared.generated.resources.migration_failed
import networkhelm.app.shared.generated.resources.migration_failed_check
import networkhelm.app.shared.generated.resources.migration_failed_save
import networkhelm.app.shared.generated.resources.migration_gbk
import networkhelm.app.shared.generated.resources.migration_greek
import networkhelm.app.shared.generated.resources.migration_hebrew
import networkhelm.app.shared.generated.resources.migration_hint
import networkhelm.app.shared.generated.resources.migration_invalid
import networkhelm.app.shared.generated.resources.migration_issues
import networkhelm.app.shared.generated.resources.migration_japan
import networkhelm.app.shared.generated.resources.migration_korean
import networkhelm.app.shared.generated.resources.migration_none
import networkhelm.app.shared.generated.resources.migration_preview
import networkhelm.app.shared.generated.resources.migration_readonly
import networkhelm.app.shared.generated.resources.migration_restore
import networkhelm.app.shared.generated.resources.migration_scan
import networkhelm.app.shared.generated.resources.migration_select
import networkhelm.app.shared.generated.resources.migration_start
import networkhelm.app.shared.generated.resources.migration_turkish
import networkhelm.app.shared.generated.resources.migration_undo
import networkhelm.app.shared.generated.resources.migration_unsupported
import networkhelm.app.shared.generated.resources.migration_vietnamese
import networkhelm.app.shared.generated.resources.migration_west
import networkhelm.app.shared.generated.resources.migration_write
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock

@Composable
private fun pageName(page: Int): String {
    val label = when (page) {
        0 -> return stringResource(Res.string.migration_choose)
        1250 -> Res.string.migration_central
        1251 -> Res.string.migration_cyr
        1252 -> Res.string.migration_west
        1253 -> Res.string.migration_greek
        1254 -> Res.string.migration_turkish
        1255 -> Res.string.migration_hebrew
        1256 -> Res.string.migration_arabic
        1257 -> Res.string.migration_baltic
        1258 -> Res.string.migration_vietnamese
        932 -> Res.string.migration_japan
        936 -> Res.string.migration_gbk
        949 -> Res.string.migration_korean
        950 -> Res.string.migration_big5
        else -> return "Windows-$page"
    }
    return "CP$page  ${stringResource(label)}"
}

@Composable
internal fun CommentMigrationView(tab: RouterTab) {
    val palette = Theme.palette
    val router = tab.session.routerComments
    if (router == null) {
        Text(stringResource(Res.string.migration_unsupported), Modifier.padding(12.dp))
        return
    }
    val scope = rememberCoroutineScope()
    val writable = tab.session.device.canWrite
    var pages by remember { mutableStateOf<CodePages?>(null) }
    var section by remember { mutableStateOf("") }
    var page by remember { mutableStateOf(0) }
    var rows by remember { mutableStateOf<List<LegacyComment>?>(null) }
    var errors by remember { mutableStateOf(emptyList<String>()) }
    var showErrors by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var copies by remember { mutableStateOf(emptyList<CommentBackup>()) }
    var restore by remember { mutableStateOf(false) }
    var backup by remember { mutableStateOf<CommentBackup?>(null) }
    var pending by remember { mutableStateOf(emptyList<CommentEdit>()) }
    val selected = remember { mutableStateMapOf<String, CommentEdit>() }
    val overrides = remember { mutableStateMapOf<String, Int>() }
    val search = remember { TextFieldState() }
    var task by remember { mutableStateOf<Job?>(null) }
    var progress by remember { mutableStateOf("") }
    var done by remember { mutableStateOf(0) }
    var skipped by remember { mutableStateOf(0) }
    val busy = task != null
    val locked = busy || pending.isNotEmpty()
    val data = pages
    val copy = backup
    val choices = remember(data) { listOf(0) + data?.pages.orEmpty().sorted() }
    val encoding = tab.login?.encoding ?: ApiEncoding.Utf8

    fun reset() {
        selected.clear()
        overrides.clear()
        failure = null
        errors = emptyList()
        showErrors = false
        done = 0
        skipped = 0
        search.edit { replace(0, length, "") }
    }

    fun start(block: suspend () -> Unit) {
        failure = null
        progress = ""
        task = scope.launch(start = CoroutineStart.LAZY) {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = when (e) {
                    is CommentVerificationFailed -> getString(Res.string.migration_failed_check)
                    is CommentBackupFailed -> getString(Res.string.migration_failed_save)
                    else -> e.message.orEmpty()
                }
            } finally {
                task = null
            }
        }
        task?.start()
    }

    LaunchedEffect(router) {
        try {
            pages = withContext(Dispatchers.Default) { codePages() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = e.message.orEmpty()
        }
    }

    fun scan() {
        reset()
        rows = null
        val paths = if (section.isEmpty()) RouterComments.paths else listOf(section)
        start {
            val result = scanComments(router, paths) { progress = "/$it" }
            rows = result.first
            errors = result.second
        }
    }

    val query = search.text.toString().trim()
    val converted = remember(rows, restore, copy, page, data, overrides.toMap()) {
        if (restore) copy?.edits.orEmpty().map { LegacyComment(it.path, it.id, it.original) to it }
        else rows.orEmpty().map { row ->
            val cp = overrides[row.key] ?: page
            row to data?.decode(row.bytes, cp)?.let { CommentEdit(row.path, row.id, row.hex, cp, it) }
        }
    }
    val visible = remember(converted, query, pending) {
        if (pending.isNotEmpty()) pending.map { LegacyComment(it.path, it.id, it.original) to it }
        else if (query.isBlank()) converted else converted.filter { (row, edit) ->
            row.key.contains(query, true) || row.hex.contains(query, true) || edit?.text?.contains(query, true) == true
        }
    }
    val buttons = Arrangement.spacedBy(6.dp)
    Column(Modifier.fillMaxSize().background(palette.surface).padding(8.dp).testTag("migration"), verticalArrangement = buttons) {
        if (!locked) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), buttons, Alignment.CenterVertically) {
                Button(stringResource(Res.string.migration_preview), {
                    reset()
                    restore = false
                }, primary = !restore, enabled = restore)
                Button(stringResource(Res.string.migration_backups), {
                    reset()
                    restore = true
                    copies = emptyList()
                    backup = null
                    start {
                        copies = tab.migration.backups()
                        backup = copies.firstOrNull()
                    }
                }, primary = restore)
                if (!writable) Text(stringResource(Res.string.migration_readonly), color = palette.muted)
            }
            if (!restore) {
                Row(Modifier.fillMaxWidth(), buttons, Alignment.CenterVertically) {
                    Select(section, listOf("") + RouterComments.paths, { it.ifEmpty { stringResource(Res.string.migration_all) } }, {
                        reset()
                        section = it
                        rows = null
                    }, Modifier.weight(1f).testTag("migration-path"))
                    Button(stringResource(Res.string.migration_scan), ::scan, Modifier.testTag("migration-scan"), enabled = data != null, primary = true)
                }
                Select(page, choices, { pageName(it) }, {
                    selected.clear()
                    overrides.clear()
                    page = it
                }, Modifier.fillMaxWidth().testTag("migration-page"))
            } else if (copy != null) {
                Select(copy, copies, { "${it.time}  (${it.edits.size})" }, {
                    reset()
                    backup = it
                }, Modifier.fillMaxWidth())
            }
            Text(stringResource(if (restore) Res.string.migration_backupnote else Res.string.migration_hint), style = Theme.type.small, color = palette.muted)
            if (converted.isNotEmpty()) {
                TextField(search, Modifier.fillMaxWidth(), placeholder = stringResource(Res.string.list_find))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), buttons, Alignment.CenterVertically) {
                    Text(stringResource(Res.string.migration_count, converted.size, visible.size), style = Theme.type.small)
                    if (writable) {
                        Button(stringResource(Res.string.migration_select), {
                            visible.forEach { (row, edit) -> if (edit != null) selected[row.key] = edit }
                        }, enabled = visible.any { it.second != null })
                        Button(stringResource(Res.string.migration_clear), { selected.clear() }, enabled = selected.isNotEmpty())
                    }
                }
            }
        }
        if (busy) {
            Row(Modifier.fillMaxWidth(), buttons, Alignment.CenterVertically) {
                Text(progress, Modifier.weight(1f))
                Button(stringResource(Res.string.command_stop), { task?.cancel() })
            }
        }
        failure?.let { Text(stringResource(Res.string.migration_failed, it), color = palette.danger) }
        if (done + skipped > 0) Text(stringResource(Res.string.migration_done, done, skipped))
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = buttons) {
            if (errors.isNotEmpty()) {
                item { Button(stringResource(Res.string.migration_issues, errors.size), { showErrors = !showErrors }) }
                if (showErrors) items(errors) { Text(it, color = palette.danger) }
            }
            if (!busy && failure == null && converted.isEmpty() && done + skipped == 0) {
                item {
                    Text(stringResource(when {
                        restore -> Res.string.migration_empty
                        rows == null -> Res.string.migration_start
                        else -> Res.string.migration_none
                    }), color = palette.muted)
                }
            }
            items(visible, key = { it.first.key }) { (row, edit) ->
                val checked = row.key in selected
                Column(Modifier.fillMaxWidth().background(if (checked) palette.selection else palette.raised).padding(6.dp)) {
                    Row(Modifier.fillMaxWidth(), buttons, Alignment.CenterVertically) {
                        if (writable) Checkbox(checked, {
                            if (it && edit != null) selected[row.key] = edit else selected.remove(row.key)
                        }, Modifier.testTag("migration-check-${row.key}"), enabled = !locked && edit != null)
                        Text("/${row.key}", Modifier.weight(1f), style = Theme.type.strong)
                        if (!locked && !restore) Select(overrides[row.key] ?: page, choices, { pageName(it) }, {
                            selected.remove(row.key)
                            overrides[row.key] = it
                        }, Modifier.width(144.dp))
                    }
                    val old = encoding.decode(row.bytes)
                    if (!restore) Text(old, color = palette.muted)
                    if (edit != null) Text(edit.text, style = Theme.type.strong, color = palette.accent)
                    else if ((overrides[row.key] ?: page) != 0) Text(stringResource(Res.string.migration_invalid), color = palette.danger)
                    Text(row.hex, Modifier.horizontalScroll(rememberScrollState()), style = Theme.type.small, color = palette.muted)
                }
            }
        }
        if (pending.isNotEmpty() && data != null) {
            Text(if (restore) stringResource(Res.string.migration_undo, tab.title) else stringResource(Res.string.migration_confirm, pending.size, tab.title))
            Row(Modifier.horizontalScroll(rememberScrollState()), buttons) {
                Button(stringResource(Res.string.list_cancel), { pending = emptyList() })
                Button(stringResource(if (restore) Res.string.migration_restore else Res.string.migration_write, pending.size), {
                    val edits = pending
                    pending = emptyList()
                    done = 0
                    skipped = 0
                    start {
                        tab.migration.apply(router, edits, restore, data) { edit, written ->
                            val key = "${edit.path} ${edit.id}"
                            progress = "${done + skipped + 1} / ${edits.size}   $key"
                            if (written) {
                                done++
                                val legacy = encoding.decode(edit.original.hexToByteArray())
                                tab.journal.append(EditRecord(Clock.System.now(), tab.address, MenuPath.parse(edit.path), EditKind.Set, listOf(edit.id),
                                    mapOf("comment" to if (restore) edit.text else legacy), mapOf("comment" to if (restore) legacy else edit.text)))
                            } else skipped++
                            selected.remove(key)
                        }
                        if (!restore) rows = null
                    }
                }, Modifier.testTag("migration-confirm"), primary = true)
            }
        } else if (writable && !busy && converted.isNotEmpty()) {
            Button(stringResource(if (restore) Res.string.migration_restore else Res.string.migration_write, selected.size), {
                pending = selected.values.toList()
            }, Modifier.fillMaxWidth().testTag("migration-write"), enabled = selected.isNotEmpty(), primary = true)
        }
    }
}
