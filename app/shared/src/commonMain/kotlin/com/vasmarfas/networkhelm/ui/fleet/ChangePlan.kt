package com.vasmarfas.networkhelm.ui.fleet

import com.vasmarfas.networkhelm.journal.EditKind
import com.vasmarfas.networkhelm.journal.EditRecord
import com.vasmarfas.networkhelm.journal.identityFields
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.model.lacks
import com.vasmarfas.networkhelm.model.sensitive
import com.vasmarfas.networkhelm.packs.hides
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.ui.form.misfits
import com.vasmarfas.networkhelm.ui.main.RouterTab
import com.vasmarfas.networkhelm.ui.main.matchesRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

internal data class PendingEdit(
    val tab: RouterTab,
    val session: DeviceSession,
    val path: MenuPath,
    val id: String?,
    val expected: Map<String, String>,
    val changes: Map<String, String>,
    val connection: CoroutineContext,
)

internal fun EditRecord.reversible(): Boolean =
    kind == EditKind.Set && ids.size <= 1 && after.isNotEmpty() &&
        after.all { (key, value) -> key in before && value != null && key !in secret && !sensitive(key) }

internal fun MenuSchema.permits(values: Map<String, String>): Boolean =
    "set" in commands && values.isNotEmpty() && values.all { (name, value) ->
        val field = argument(name) ?: return@all false
        !field.readOnly && !field.fixed && !field.sensitive() && !field.misfits(value) &&
            (field.choices.isEmpty() || field.editable || value in field.choices)
    }

internal fun RouterTab.canEdit(schema: MenuSchema, path: MenuPath, id: String?, row: Map<String, String>, changes: Map<String, String>): Boolean {
    val form = windowTab("", path.toString()).form
    fun value(name: String) = changes[name] ?: row[name] ?: schema.argument(name)?.default
    val gates = form?.gates { schema.argument(it) != null || it in changes || it in row }.orEmpty()
    return changes.keys.all { name ->
        val argument = schema.argument(name) ?: return@all false
        !gates.hides(name, ::value) && argument.depends.matchesRow(id, ::value) && form?.editWhen?.get(name).orEmpty().matchesRow(id, ::value)
    }
}

internal suspend fun Fleet.prepare(tab: RouterTab, record: EditRecord, undo: Boolean): Result {
    if (tab in unverified) return Result.Unverified
    val session = tab.session
    if (!session.supportsWritePlan(record.path)) return Result.Unsupported
    val connection = session.writeContext ?: return Result.Disconnected
    val path = record.path
    val id = record.ids.singleOrNull()
    if (tab.writer == null || !record.reversible() || !session.device.canWrite || session.capabilities.offline ||
        session.device.lacks(path).isNotEmpty() || !undo && id != null) return Result.Unsupported
    val schema = session.describe(path)
    if (schema.kind != (if (id == null) NodeKind.Settings else NodeKind.List)) return Result.Unsupported
    val values = if (undo) record.before.filterKeys { it in record.after } else record.after.mapValues { it.value.orEmpty() }
    if (!schema.permits(values)) return Result.Unsupported
    val row = session.get(path, id) ?: return Result.Missing
    if (row["dynamic"] == "true" || id != null && row.id != id) return Result.Changed
    if (!row.values.keys.containsAll(values.keys)) return Result.Unsupported
    if (undo && record.after.any { (key, value) -> row[key] != value }) return Result.Changed
    val changes = values.filter { (key, value) -> row[key] != value }
    if (changes.isEmpty()) return Result.Same
    if (!tab.canEdit(schema, path, id, row.values, changes)) return Result.Unsupported
    val expected = row.values.filterKeys { it in changes || id != null && it in identityFields }
    if (id != null && record.identity.isEmpty()) return Result.Unsupported
    if (record.identity.any { (name, value) -> row[name] != value }) return Result.Changed
    if (tab !in active() || tab.session !== session) return Result.Missing
    if (session.writeContext !== connection) return Result.Changed
    edits.add(PendingEdit(tab, session, path, id, expected, changes, connection))
    return Result.Ready
}

internal suspend fun Fleet.recheck(edit: PendingEdit): Result {
    val tab = edit.tab
    val session = tab.session
    if (unverified[tab] !== edit || edit.session !== session) return Result.Missing
    val connection = session.writeContext ?: return Result.Disconnected
    val row = session.get(edit.path, edit.id) ?: return Result.Missing
    if (session !== tab.session || session.writeContext !== connection || unverified[tab] !== edit ||
        edit.id != null && row.id != edit.id || !row.values.keys.containsAll(edit.expected.keys)) return Result.Changed
    val matches = connection === edit.connection && edit.expected.all { (key, value) -> row[key] == (edit.changes[key] ?: value) }
    unverified.remove(tab)
    return if (matches) Result.Same else Result.Changed
}

internal suspend fun Fleet.applyChecked(edit: PendingEdit): Result {
    val tab = edit.tab
    if (tab in unverified) return Result.Unverified
    if (!edit.session.supportsWritePlan(edit.path)) return Result.Unsupported
    val result = edit.write {
        unverified[tab] = edit
        results[tab] = Result.Unverified
    }
    if (result == Result.Applied) {
        unverified.remove(tab)
        results[tab] = result
    }
    return result
}

private suspend fun PendingEdit.write(onWrite: () -> Unit): Result = withContext(connection) {
    if (session !== tab.session || session.writeContext !== connection || !session.device.canWrite || session.device.lacks(path).isNotEmpty()) return@withContext Result.Changed
    val writer = tab.writer ?: return@withContext Result.Changed
    val schema = session.describe(path)
    if (!schema.permits(changes) || schema.kind != (if (id == null) NodeKind.Settings else NodeKind.List)) return@withContext Result.Unsupported
    val context = currentCoroutineContext()
    var started = false
    try {
        val written = writer.setChecked(path, id, changes) { row ->
            context.ensureActive()
            if (session !== tab.session || session.writeContext !== connection || row["dynamic"] == "true" || id != null && row.id != id ||
                expected.any { (key, value) -> row[key] != value } || !tab.canEdit(schema, path, id, row.values, changes)) return@setChecked false
            started = true
            onWrite()
            true
        }
        if (!written) return@withContext Result.Changed
        val actual = session.get(path, id) ?: return@withContext Result.Unverified
        if (session !== tab.session || session.writeContext !== connection || id != null && actual.id != id) return@withContext Result.Unverified
        if (expected.all { (key, value) -> actual[key] == (changes[key] ?: value) }) Result.Applied else Result.Unverified
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        if (started) Result.Unverified else Result.Failed
    }
}
