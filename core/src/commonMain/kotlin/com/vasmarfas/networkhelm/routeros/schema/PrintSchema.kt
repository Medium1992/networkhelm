package com.vasmarfas.networkhelm.routeros.schema

import com.vasmarfas.networkhelm.model.Argument
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.routeros.api.ApiTrapException
import com.vasmarfas.networkhelm.routeros.api.RouterOsLink
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

val earlyTables: Set<String> = setOf(
    "interface", "interface/bridge", "interface/bridge/host", "interface/bridge/port", "interface/vlan",
    "interface/ethernet", "interface/wifi/registration-table", "interface/wireless/registration-table",
    "ip/address", "ip/arp", "ip/route", "ip/dhcp-server/lease", "ip/dns/static", "ip/dns/cache",
    "ip/neighbor", "ip/service", "ipv6/address", "ipv6/neighbor", "ipv6/route", "system/package",
) + listOf("ip", "ipv6").flatMap { family ->
    listOf("filter", "nat", "raw", "mangle", "address-list", "connection").map { "$family/firewall/$it" }
}

class PrintSchema(private val link: RouterOsLink) {
    private val known = mutableMapOf<MenuPath, MenuSchema>()
    private val counted = mutableMapOf<MenuPath, Pair<MenuSchema, Int?>>()
    private val lock = Mutex()

    internal suspend fun observe(path: MenuPath, rows: List<Map<String, String>>) = lock.withLock {
        if (path.toString() in earlyTables && known[path]?.arguments.isNullOrEmpty()) {
            known[path] = table(path, arguments(rows))
        }
    }

    private fun table(path: MenuPath, fields: List<Argument>): MenuSchema {
        val switches = if (fields.any { it.name == "disabled" }) listOf("enable", "disable") else emptyList()
        return MenuSchema(path, NodeKind.List, emptyList(), listOf("print", "add", "set", "remove") + switches, fields)
    }

    suspend fun describe(path: MenuPath): MenuSchema {
        lock.withLock { known[path] }?.let { return it }
        val (outline, count) = count(path)
        val schema = when (outline.kind) {
            NodeKind.Settings -> MenuSchema(path, NodeKind.Settings, emptyList(), outline.commands, arguments(print(path)))
            NodeKind.List -> {
                val rows = if (count != null && count <= MAX_ROWS) print(path) else emptyList()
                table(path, arguments(rows))
            }
            else -> outline
        }
        lock.withLock { known[path] = schema }
        return schema
    }

    suspend fun outline(path: MenuPath): MenuSchema = lock.withLock { known[path] } ?: count(path).first

    suspend fun forget() = lock.withLock {
        known.clear()
        counted.clear()
    }

    private suspend fun count(path: MenuPath): Pair<MenuSchema, Int?> {
        lock.withLock { counted[path] }?.let { return it }
        val result = probe(path)
        lock.withLock { counted[path] = result }
        return result
    }

    private suspend fun probe(path: MenuPath): Pair<MenuSchema, Int?> {
        if (path == MenuPath.Root) throw unlisted(path)
        val name = path.toString()
        if (name == "ping" || name == "tool/ping") {
            val arguments = buildList {
                add(Argument("address", ValueType.Text()))
                if (name == "tool/ping") add(Argument("vrf", ValueType.Text()))
                add(Argument("interface", ValueType.Text()))
                add(Argument("arp-ping", ValueType.YesNo))
                add(Argument("count", ValueType.Integer(min = 1)))
                add(Argument("interval", ValueType.Time))
                add(Argument("src-address", ValueType.Text()))
                for (field in listOf("size", "ttl", "dscp")) add(Argument(field, ValueType.Integer()))
                if (name == "ping") add(Argument("routing-table", ValueType.Text()))
                add(Argument("do-not-fragment", ValueType.Switch))
            }
            return MenuSchema(path, NodeKind.Command, emptyList(), emptyList(), arguments, lacks = setOf("nd-ping")) to null
        }
        val count = try {
            link.call(listOf(path.apiCommand("print"), "=count-only=")).done["ret"]?.toIntOrNull()
        } catch (e: ApiTrapException) {
            val message = e.message.orEmpty()
            return when {
                message == "unknown parameter" -> MenuSchema(path, NodeKind.Settings, emptyList(), listOf("print", "set"), emptyList()) to null
                message == "no such command" -> MenuSchema(path, NodeKind.Command, emptyList(), emptyList(), emptyList()) to null
                message.endsWith("(print)") -> throw unlisted(path)
                message.startsWith("no such command") -> throw DeviceException(ErrorCategory.MissingItem, message, e)
                else -> throw e
            }
        }
        return table(path, emptyList()) to count
    }

    private suspend fun print(path: MenuPath) = link.call(listOf(path.apiCommand("print"))).rows

    private fun arguments(rows: List<Map<String, String>>): List<Argument> {
        val flags = linkedMapOf<String, Boolean>()
        for (row in rows) for ((name, value) in row) {
            if (name != ".id" && flags[name] != false) flags[name] = value == "true" || value == "false"
        }
        return flags.map { (name, flag) -> Argument(name, if (flag) ValueType.YesNo else ValueType.Text()) }
    }

    private fun unlisted(path: MenuPath) = DeviceException(ErrorCategory.Unsupported, "the router does not say what $path holds")

    private companion object {
        const val MAX_ROWS = 500
    }
}
