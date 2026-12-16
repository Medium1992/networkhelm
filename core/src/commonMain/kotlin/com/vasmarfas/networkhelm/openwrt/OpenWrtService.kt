package com.vasmarfas.networkhelm.openwrt

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Item
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

internal suspend fun serviceData(ubus: Ubus, service: String, values: Map<String, String> = emptyMap()): JsonObject {
    val args = JsonObject(values.mapValues { JsonPrimitive(it.value) })
    val result = if (ubus is SshUbus) {
        val response = ubus.sh("printf '%s' ${quote(args.toString())} | sh -c ${quote(openWrtServiceReader)} networkhelm call ${quote(service)}")
        if (response.exitStatus != 0 || response.output.isBlank()) throw UbusException(UbusStatus.NO_DATA)
        Json.parseToJsonElement(response.output).jsonObject
    } else ubus.call("networkhelm", service, args)
    if ("unavailable" in result) throw DeviceException(ErrorCategory.Unsupported, service)
    return result
}

private val localProxies = setOf("Direct", "Reject", "RejectDrop", "Pass", "PassRule", "Compatible")

internal fun mihomoServers(data: JsonObject): List<Item> {
    val proxies = data["proxies"] as? JsonArray ?: throw UbusException(UbusStatus.NO_DATA)
    val providers = data["providers"] as? JsonArray
    return buildList {
        for (entry in proxies + providers.orEmpty()) {
            val fields = entry as? JsonArray ?: continue
            fun field(index: Int) = (fields.getOrNull(index) as? JsonPrimitive)?.contentOrNull
            val name = field(0) ?: continue
            val type = field(1) ?: continue
            val provider = field(2).orEmpty()
            val count = field(7)?.toIntOrNull() ?: 0
            val group = count > 0 || field(6) != null
            if (!group && type in localProxies) continue
            val values = buildMap {
                put("kind", if (group) "group" else "server")
                put("name", name)
                put("type", type)
                if (provider.isNotBlank()) put("provider", provider)
                field(3)?.let { put("alive", it) }
                field(4)?.takeIf { it != "0" }?.let { put("delay", it) }
                field(5)?.let { put("udp", it) }
                field(6)?.let { put("selected", it) }
                if (group) put("count", count.toString())
                if (providers == null) put("partial", "true")
            }
            add(Item("$provider/$name", values))
        }
    }
}

internal suspend fun changeMagi(ubus: Ubus, action: String, values: Map<String, String>) {
    if (action !in setOf("create", "edit", "delete")) throw DeviceException(ErrorCategory.Unsupported, action)
    val result = serviceData(ubus, "magitrickle_edit", values + ("action" to action))
    if (result["saved"] !is JsonPrimitive) {
        val error = (result["error"] as? JsonPrimitive)?.contentOrNull ?: "save"
        throw DeviceException(ErrorCategory.General, "MagiTrickle: $error")
    }
}

internal fun magiRules(data: JsonObject, writable: Boolean = false): List<Item> {
    val rows = data["rows"] as? JsonArray
    if (rows != null) {
        fun JsonArray.field(index: Int) = (getOrNull(index) as? JsonPrimitive)?.contentOrNull.orEmpty()
        val revision = (data["revision"] as? JsonPrimitive)?.contentOrNull
        return buildList {
            if (writable && !revision.isNullOrEmpty()) add(Item("revision", mapOf("revision" to revision)))
            for (row in rows) {
                val group = row as? JsonArray ?: throw UbusException(UbusStatus.NO_DATA)
                val rules = group.getOrNull(4) as? JsonArray ?: throw UbusException(UbusStatus.NO_DATA)
                val fields = mapOf(
                    "group-id" to group.field(0), "group" to group.field(1),
                    "interface" to group.field(2), "group-enabled" to group.field(3),
                )
                add(Item(group.field(0), fields + ("count" to rules.size.toString())))
                for (entry in rules) {
                    val rule = entry as? JsonArray ?: throw UbusException(UbusStatus.NO_DATA)
                    add(Item(rule.field(0), fields + mapOf(
                        "type" to rule.field(1), "rule" to rule.field(2),
                        "name" to rule.field(3), "enabled" to rule.field(4),
                    )))
                }
            }
        }
    }
    val yaml = (data["groups"] as? JsonPrimitive)?.contentOrNull
    if (yaml == null || !yaml.startsWith("groups:")) throw UbusException(UbusStatus.NO_DATA)
    val result = mutableListOf<Item>()
    var group = mutableMapOf<String, String>()
    var rule = mutableMapOf<String, String>()
    var inRules = false
    var depth = -1
    fun finish() {
        val value = rule["rule"] ?: return
        val values = buildMap {
            put("rule", value)
            rule["type"]?.let { put("type", it) }
            rule["name"]?.let { put("name", it) }
            rule["enable"]?.let { put("enabled", it) }
            group["interface"]?.let { put("interface", it) }
            group["name"]?.let { put("group", it) }
            group["enable"]?.let { put("group-enabled", it) }
        }
        result += Item(rule["id"] ?: value, values)
    }
    for (line in yaml.lineSequence().drop(1)) {
        val text = line.trimStart()
        if (text.startsWith("- ")) {
            finish()
            rule = mutableMapOf()
            val indent = line.length - text.length
            if (depth < 0) depth = indent
            if (indent == depth) {
                group = mutableMapOf()
                inRules = false
            }
        }
        val key = text.removePrefix("- ").substringBefore(':')
        if (key == "rules") {
            inRules = true
            continue
        }
        val raw = text.substringAfter(':', "").trim()
        val value = when {
            raw.startsWith("'") -> raw.removeSurrounding("'").replace("''", "'")
            raw.startsWith('"') -> try {
                (Json.parseToJsonElement(raw) as? JsonPrimitive)?.contentOrNull ?: raw
            } catch (e: IllegalArgumentException) {
                raw
            }
            else -> raw
        }
        if (inRules) rule[key] = value else group[key] = value
    }
    finish()
    return result
}
