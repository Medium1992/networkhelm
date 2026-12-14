package com.vasmarfas.networkhelm.ui.assistant

import com.vasmarfas.networkhelm.journal.identityFields
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.model.lacks
import com.vasmarfas.networkhelm.nettools.Ipv4
import com.vasmarfas.networkhelm.nettools.Subnets
import com.vasmarfas.networkhelm.nettools.linkBudget
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.session.watchSettings
import com.vasmarfas.networkhelm.ui.fleet.LinkState
import com.vasmarfas.networkhelm.ui.fleet.PendingEdit
import com.vasmarfas.networkhelm.ui.fleet.canEdit
import com.vasmarfas.networkhelm.ui.fleet.interfacePath
import com.vasmarfas.networkhelm.ui.fleet.linkState
import com.vasmarfas.networkhelm.ui.fleet.nativeOpenWrt
import com.vasmarfas.networkhelm.ui.fleet.portErrors
import com.vasmarfas.networkhelm.ui.fleet.permits
import com.vasmarfas.networkhelm.ui.fleet.resourcePath
import com.vasmarfas.networkhelm.ui.main.RouterTab
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put

internal enum class Permission { Advisor, Read, Diagnostics, Confirm, Auto }

@Serializable
internal data class Change(val path: String, val field: String, val value: String, val port: String? = null, val device: String? = null) {
    fun allowed(): Boolean = when (path) {
        "system/identity" -> port == null && field == "name" && value.matches(Regex("[a-zA-Z0-9][a-zA-Z0-9._-]{0,62}"))
        "ip/dns" -> port == null && field == "cache-size" && value.toIntOrNull()?.let { it in 512..65536 } == true
        "interface" -> port != null && when (field) {
            "mtu" -> value.toIntOrNull()?.let { it in 1280..9000 } == true
            "comment" -> value.length in 1..96 && value.all { it.isLetterOrDigit() || it in " ._-:/" }
            else -> false
        }
        else -> false
    }
}

@Serializable
internal data class Query(
    val name: String,
    val input: String = "",
    val mtu: Int = 1500,
    val overhead: Int = 0,
    val ipv6: Boolean = false,
    val offset: Int = 0,
    val filter: String = "",
    val device: String? = null,
)

@Serializable
internal data class Reply(
    val answer: String = "",
    val vote: String? = null,
    val change: Change? = null,
    val tool: Query? = null,
)

internal fun parseReply(text: String): Reply {
    val body = text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
    if (!body.startsWith("{")) return Reply(text)
    return try {
        val reply = Json.decodeFromString<Reply>(body)
        if (reply.tool != null && reply.change != null || reply.change != null && reply.answer.isBlank()) Reply(text) else reply
    } catch (e: IllegalArgumentException) {
        Reply(text)
    }
}

internal fun consensus(replies: List<Reply>): Change? {
    val first = replies.firstOrNull()?.change ?: return null
    if (replies.size !in listOf(1, 3) || replies.any { it.change != first || it.vote != "yes" }) return null
    return first.takeIf { it.allowed() }
}

private val resourceFields = setOf(
    "cpu-load", "cpu-count", "free-memory", "total-memory", "free-hdd-space", "total-hdd-space", "uptime", "load-average",
    "memory-usage", "disk_usage", "cpu_count", "cpu_load_avg", "load",
)
private val rosCounters = listOf(
    "rx-byte", "tx-byte", "rx-packet", "tx-packet", "rx-drop", "tx-drop", "rx-error", "tx-error", "tx-queue-drop",
)
private val rates = setOf("rx-bits-per-second", "tx-bits-per-second", "rx-packets-per-second", "tx-packets-per-second")
private val rosInterfaceFields = listOf("name", "default-name", "mac-address", "type", "mtu", "actual-mtu", "l2mtu", "running", "disabled", "link-downs") + rosCounters
private val portIdentity = identityFields + setOf("l3-device", "device", "hwif", "type")
private val portLabels = setOf("name", "default-name", "type", "interface", "l3-device", "device", "hwif", "proto")
private val version = Regex("[0-9]+(?:[.][0-9]+){1,3}(?:(?:rc|beta)[0-9]+)?(?: [(](?:stable|long-term|testing|development)[)])?")
private val portFields = setOf(
    "running", "disabled", "mtu", "actual-mtu", "l2mtu", "link-downs", "rx-bytes", "tx-bytes", "inbytes", "outbytes",
    "rxbytes", "txbytes", "rxspeed", "txspeed", "rx-dropped", "tx-dropped", "inpkts", "outpkts",
) + rosCounters + portErrors + rates
private val metric = Regex("(?:true|false|[0-9][0-9.:%wdhmsu ,+/-]{0,52})")

internal fun metrics(row: Item, fields: Set<String>) = row.values.filter { (name, value) -> name in fields && metric.matches(value) }

internal class PortBindings {
    private val lock = Mutex()
    private var last = 0
    private var keys = emptyMap<Item, String>()

    suspend fun bind(rows: List<Item>): Map<String, Item> = lock.withLock {
        val ports = linkedMapOf<String, Item>()
        val next = mutableMapOf<Item, String>()
        val names = rows.take(512).flatMap { row -> portLabels.mapNotNull { row[it] } }.toSet()
        for (row in rows.take(512)) {
            val identity = row.copy(values = row.values.filterKeys { it in portIdentity })
            var key = keys[identity] ?: "p${++last}"
            while (key in names) key = "p${++last}"
            next[identity] = key
            ports[key] = row
        }
        keys = next
        ports
    }
}

internal class AssistantTools(
    val permission: Permission,
    val tab: RouterTab?,
    question: String = "",
    extended: Boolean = false,
    previousTarget: String? = null,
    private val bindings: PortBindings = PortBindings(),
) {
    val session = tab?.session
    private val connection = session?.writeContext
    private val diagnostics = permission in setOf(Permission.Diagnostics, Permission.Confirm, Permission.Auto)
    val mayProbe = diagnostics && !blockedProbe.containsMatchIn(question)
    val probeTarget = if (mayProbe) diagnosticTarget(question, previousTarget) else null
    private val config = if (extended && diagnostics && session != null) DeviceContext(session) else null
    val configPaths get() = config?.paths.orEmpty()
    private val lock = Mutex()
    private val probes = mutableMapOf<String, String>()
    private var ports = emptyMap<String, Item>()
    private val retired = mutableSetOf<String>()

    private fun current(): DeviceSession {
        val device = requireNotNull(session)
        check(tab?.session === device && device.writeContext === connection)
        return device
    }

    private suspend fun <T> read(timeout: Long, block: suspend (DeviceSession) -> T): T? {
        val device = current()
        val value = try {
            withTimeoutOrNull(timeout) { block(device) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        current()
        return value
    }

    private suspend fun resources(device: DeviceSession): Map<String, String>? =
        device.watchSettings(device.resourcePath).firstOrNull()?.let { metrics(it, resourceFields) }

    private suspend fun readPorts(device: DeviceSession, offset: Int, input: String = ""): Map<String, Map<String, String>> {
        val ros = device.device.platform == Platform.RouterOs
        val openWrt = device.nativeOpenWrt
        val properties = when {
            !ros -> null
            permission == Permission.Confirm || permission == Permission.Auto -> rosInterfaceFields + "comment"
            else -> rosInterfaceFields
        }
        val rows = device.watch(device.interfacePath, properties = properties).filterIsInstance<ListEvent.Snapshot>().first().items
        current()
        if (ports.isEmpty()) ports = bindings.bind(rows)
        val byId = rows.groupBy { it.id }
        val selected = when {
            input.isEmpty() -> ports.entries.drop(offset).take(32)
            input in ports -> ports.entries.filter { it.key == input }
            else -> ports.entries.filter { (_, row) -> portLabels.any { it != "type" && it != "proto" && row[it] == input } }.take(32)
        }
        val page = selected.mapNotNull { (key, original) ->
            if (key in retired) return@mapNotNull null
            val now = byId[original.id]?.singleOrNull { row -> portIdentity.all { row[it] == original[it] } }
            if (now == null) retired.add(key)
            now?.let { key to it }
        }.toMap()
        if (page.isEmpty()) return emptyMap()
        val nameKey = if (openWrt) "l3-device" else "name"
        val names = page.values.mapNotNull { row ->
            row[nameKey]?.takeIf { name ->
                name.length in 1..64 && name != "all" && name.all { ch -> ch.isLetterOrDigit() || ch in " ._-:/" }
            }
        }.distinct()
        val traffic = mutableMapOf<String, Map<String, String>>()
        val live = coroutineScope {
            val counters = async {
                when {
                    ros && device.capabilities.streamingCommands -> read(1600) { it.counters(it.interfacePath, rosCounters).firstOrNull() }
                    openWrt -> read(1600) {
                        val fields = setOf("mtu", "rx-byte", "tx-byte")
                        it.watch(MenuPath.parse("status/devices")).filterIsInstance<ListEvent.Snapshot>().first().items
                            .associate { row -> (row["name"] ?: row.id) to metrics(row, fields) }
                    }
                    else -> null
                }
            }
            if ((ros || device.device.platform == Platform.OpenWrt) && names.isNotEmpty() && !device.capabilities.offline) read(1800) {
                val path = if (openWrt) MenuPath.parse("tool") else it.interfacePath
                val command = if (openWrt) "traffic" else "monitor-traffic"
                it.run(path, command, mapOf("interface" to names.joinToString(","))).take(names.size).collect { sample ->
                    val name = sample["name"] ?: return@collect
                    if (name in names) traffic[name] = metrics(sample, rates)
                }
            }
            counters.await()
        }
        return page.mapValues { (_, row) ->
            val name = row[nameKey]
            val counters = if (openWrt) name?.let { live?.get(it) }.orEmpty() else live?.get(row.id).orEmpty().filterKeys { it in rosCounters }
            val speed = name?.let { traffic[it] }.orEmpty()
            val labels = row.values.filter { (field, value) -> field in portLabels && deviceLabel(value) }
            val values = labels + metrics(row.copy(values = row.values + counters), portFields) + speed
            when (row.linkState()) {
                LinkState.Up -> values + ("running" to "true")
                LinkState.Down -> values + ("running" to "false")
                LinkState.Disabled -> values + ("disabled" to "true")
                null -> values
            }
        }
    }

    suspend fun context(): String? {
        if (permission == Permission.Advisor || session == null) return null
        return coroutineScope {
            val system = async { read(3000, ::resources) }
            val links = async { read(6000) { readPorts(it, 0) } }
            val resources = system.await()
            val portsRead = links.await()
            val sections = config?.summary { current() }
            current()
            buildJsonObject {
                put("platform", session.device.platform.name)
                session.device.version.takeIf { it.length <= 48 && version.matches(it) }?.let { put("version", it) }
                put("offline", session.capabilities.offline)
                put("access", permission.name)
                put("canProbe", mayProbe && session.canProbe)
                if (mayProbe && session.canProbe) put("probeTarget", probeTarget)
                if (permission == Permission.Confirm || permission == Permission.Auto) {
                    put("canWrite", connection != null && tab?.writer != null && session.device.canWrite && !session.capabilities.offline)
                }
                put("resources", Json.encodeToJsonElement(resources))
                put("ports", Json.encodeToJsonElement(portsRead))
                if (ports.size > 32) put("nextPortOffset", 32)
                if (config != null && sections != null) {
                    put("configPaths", Json.encodeToJsonElement(config.paths))
                    put("config", sections)
                }
            }.toString()
        }
    }

    suspend fun query(query: Query): String = withTimeout(12_000) {
        require(permission != Permission.Advisor)
        when (query.name) {
            "subnet" -> {
                require(query.input.length <= 48)
                val network = requireNotNull(Subnets.network(query.input))
                "${network.cidr} hosts=${network.usableHosts} first=${Ipv4.format(network.firstHost)} last=${Ipv4.format(network.lastHost)}"
            }
            "mss" -> {
                val result = requireNotNull(linkBudget(query.ipv6, query.mtu, query.overhead, 100.0, 10.0, 64))
                "mtu=${result.mtu} mss=${result.mss} udp=${result.udp}"
            }
            else -> {
                val device = current()
                when (query.name) {
                    "resources" -> Json.encodeToString(read(3000, ::resources))
                    "ports" -> {
                        require(query.offset in 0 until 512 && query.input.length <= 128)
                        Json.encodeToString(read(6000) { lock.withLock { readPorts(current(), query.offset, query.input) } })
                    }
                    "config" -> requireNotNull(config).page(query.input, query.offset, filter = query.filter).toString()
                    "ping", "traceroute" -> lock.withLock {
                        require(diagnostics && probeTarget != null && query.input.equals(probeTarget, ignoreCase = true))
                        probes.getOrPut(query.name) { current().probe(query.copy(input = probeTarget), config != null) { current() } }
                    }
                    "counts" -> {
                        val platform = device.device.platform
                        val paths = when {
                            query.input.isNotEmpty() -> {
                                require(query.input in requireNotNull(config).paths)
                                listOf(query.input)
                            }
                            device.nativeOpenWrt -> listOf("status/addresses", "status/neighbors", "status/routes")
                            platform == Platform.Vyos -> listOf("status/arp", "status/routes")
                            platform == Platform.Pfsense -> listOf("diagnostics/arp", "routing/route")
                            platform == Platform.Opnsense -> listOf("diagnostics/arp", "routes/routes")
                            else -> listOf("ip/address", "ip/arp", "ip/route")
                        }
                        val menus = paths.map { MenuPath.parse(it) }
                        val counts = (if (query.input.isEmpty()) listOf(device.interfacePath) + menus else menus).associate { menu ->
                            menu.toString() to read(2200) { if (it.has(menu)) it.count(menu) else null }
                        }
                        Json.encodeToString(counts)
                    }
                    else -> throw IllegalArgumentException("unknown tool")
                }.also { current() }
            }
        }
    }

    suspend fun plan(change: Change): PendingEdit = withTimeout(12_000) {
        require(permission == Permission.Confirm || permission == Permission.Auto)
        require(change.allowed())
        val router = requireNotNull(tab)
        val device = requireNotNull(session)
        val path = MenuPath.parse(change.path)
        val captured = requireNotNull(connection)
        require(router.session === device && device.writeContext === captured && device.supportsWritePlan(path))
        require(router.writer != null && device.device.canWrite && !device.capabilities.offline && device.device.lacks(path).isEmpty())
        val original = change.port?.let {
            require(path == device.interfacePath && it !in retired)
            requireNotNull(ports[it])
        }
        val id = original?.let { it.id.also { value -> require(value.isNotBlank()) } }
        val values = mapOf(change.field to change.value)
        val schema = device.describe(path)
        require(schema.kind == (if (original == null) NodeKind.Settings else NodeKind.List) && schema.permits(values))
        val row = requireNotNull(device.get(path, id))
        if (original != null) {
            require(row[change.field] == original[change.field])
            val identity = original.values.filterKeys { it in identityFields }
            require(id == row.id && identity.isNotEmpty() && identity.all { (key, value) -> row[key] == value })
        }
        require(row["dynamic"] != "true" && row[change.field] != null && row[change.field] != change.value)
        require(router.canEdit(schema, path, id, row.values, values))
        require(router.session === device && device.writeContext === captured)
        val expected = row.values.filterKeys { it == change.field || id != null && it in identityFields }
        PendingEdit(router, device, path, id, expected, values, captured)
    }
}
