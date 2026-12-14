package com.vasmarfas.networkhelm.journal

import com.vasmarfas.networkhelm.keenetic.keeneticCall
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.model.sensitive
import com.vasmarfas.networkhelm.openwrt.uciCli
import com.vasmarfas.networkhelm.opnsense.opnsenseCall
import com.vasmarfas.networkhelm.pfsense.pfsenseCall
import com.vasmarfas.networkhelm.routeros.cli
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.vyos.vyosCli
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlin.time.Clock
import kotlin.time.Instant

enum class EditKind { Add, Set, Remove, Move }

val identityFields = setOf("name", "default-name", "mac-address", "address", "interface", "network", "chain", "dst-address", "ssid")

// secrets are not masked here: the journal is local and the UI hides them, by their names and by secret, the fields the form of the
// path holds secrets by their type
data class EditRecord(
    val time: Instant,
    val router: String,
    val path: MenuPath,
    val kind: EditKind,
    val ids: List<String>,
    val before: Map<String, String>,
    val after: Map<String, String?>,
    val moveBefore: String? = null,
    val secret: Set<String> = emptySet(),
    val identity: Map<String, String> = emptyMap(),
)

fun command(platform: Platform, path: MenuPath, kind: EditKind, ids: List<String>, values: Map<String, String?>, moveBefore: String? = null): String = when (platform) {
    Platform.OpenWrt -> uciCli(path, kind, ids, values, moveBefore)
    Platform.Opnsense -> opnsenseCall(path, kind, ids, values, moveBefore)
    Platform.Pfsense -> pfsenseCall(path, kind, ids, values)
    Platform.Vyos -> vyosCli(path, kind, ids, values)
    Platform.Keenetic -> keeneticCall(path, kind, ids, values, moveBefore)
    Platform.RouterOs, Platform.Ssh, Platform.Snmp, Platform.SwOs, Platform.Upnp -> cli(path, kind, ids, values, moveBefore)
}

fun applyCommand(
    platform: Platform,
    path: MenuPath,
    kind: EditKind,
    ids: List<String>,
    values: Map<String, String?>,
    moveBefore: String? = null,
    hostCommand: (MenuPath, EditKind, List<String>, Map<String, String?>) -> String? = { _, _, _, _ -> null },
): String? {
    hostCommand(path, kind, ids, values)?.let { return it.ifBlank { null } }
    return when (platform) {
        Platform.RouterOs -> cli(path, kind, ids, values, moveBefore)
        Platform.OpenWrt -> uciCli(path, kind, ids, values, moveBefore)
        Platform.Vyos -> vyosCli(path, kind, ids, values)
        // the API of these is reached at the address of the router, which only the session knows
        Platform.Opnsense, Platform.Pfsense, Platform.Keenetic, Platform.Ssh, Platform.Snmp, Platform.SwOs, Platform.Upnp -> null
    }?.takeIf { it.isNotBlank() && !it.startsWith("# ") }
}

fun EditRecord.command(platform: Platform) = command(platform, path, kind, ids, after, moveBefore)

class EditJournal {
    private val entries = MutableStateFlow<List<EditRecord>>(emptyList())
    val records: StateFlow<List<EditRecord>> = entries

    fun append(record: EditRecord) = entries.update { it + record }
}

class JournalingSession(
    private val delegate: DeviceSession,
    private val journal: EditJournal,
    private val router: String,
    private val clock: Clock = Clock.System,
) : DeviceSession by delegate {
    // the fields of each path that hold secrets by their type, as the schema a form was drawn from gave them
    private val secrets = MutableStateFlow<Map<MenuPath, Set<String>>>(emptyMap())

    override suspend fun describe(path: MenuPath): MenuSchema = delegate.describe(path).also { schema ->
        val names = schema.arguments.filter { it.sensitive() }.map { it.name }.toSet()
        if (names.isNotEmpty()) secrets.update { it + (path to names) }
    }

    override suspend fun add(path: MenuPath, values: Map<String, String>): String {
        val id = delegate.add(path, values)
        journal.append(EditRecord(clock.now(), router, path, EditKind.Add, listOf(id), emptyMap(), values, secret = secrets.value[path].orEmpty()))
        return id
    }

    override suspend fun set(path: MenuPath, id: String?, changes: Map<String, String?>) {
        val row = delegate.get(path, id, if (id == null) changes.keys.toList() else null)?.values.orEmpty()
        write(path, id, changes, row)
    }

    suspend fun setChecked(path: MenuPath, id: String?, changes: Map<String, String>, accept: (Item) -> Boolean): Boolean {
        val item = delegate.get(path, id) ?: return false
        if (!accept(item)) return false
        write(path, id, changes, item.values)
        return true
    }

    private suspend fun write(path: MenuPath, id: String?, changes: Map<String, String?>, row: Map<String, String>) {
        val old = row.filterKeys { it in changes }
        val secret = secrets.value[path].orEmpty()
        val identity = if (id == null) emptyMap() else row.filter { (name, value) ->
            name in identityFields && name !in changes && name !in secret && value.isNotBlank()
        }
        delegate.set(path, id, changes)
        journal.append(EditRecord(clock.now(), router, path, EditKind.Set, listOfNotNull(id), old, changes, secret = secret, identity = identity))
    }

    override suspend fun remove(path: MenuPath, ids: List<String>) {
        val old = ids.singleOrNull()?.let { delegate.get(path, it)?.values }.orEmpty()
        delegate.remove(path, ids)
        journal.append(EditRecord(clock.now(), router, path, EditKind.Remove, ids, old, emptyMap()))
    }

    override suspend fun move(path: MenuPath, ids: List<String>, before: String?) {
        delegate.move(path, ids, before)
        journal.append(EditRecord(clock.now(), router, path, EditKind.Move, ids, emptyMap(), emptyMap(), before))
    }
}
