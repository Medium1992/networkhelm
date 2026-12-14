package com.vasmarfas.networkhelm.routeros

import com.vasmarfas.networkhelm.journal.EditKind
import com.vasmarfas.networkhelm.journal.EditRecord
import com.vasmarfas.networkhelm.model.MenuPath

fun EditRecord.toCli(): String = cli(path, kind, ids, after, moveBefore)

fun cli(path: MenuPath, kind: EditKind, ids: List<String>, values: Map<String, String?>, moveBefore: String? = null): String {
    val menu = path.cli
    val target = ids.joinToString(",").let { if (it.isEmpty()) "" else " $it" }
    return when (kind) {
        EditKind.Add -> "$menu add" + arguments(values)
        EditKind.Set -> buildList {
            val (written, cleared) = path.setFields(values)
            if (written.isNotEmpty()) add("$menu set$target" + arguments(written, clear = true))
            cleared.forEach { add("$menu unset$target value-name=$it") }
        }.joinToString("\n")
        EditKind.Remove -> "$menu remove$target"
        EditKind.Move -> "$menu move$target" + (moveBefore?.let { " destination=$it" } ?: "")
    }
}

private val FIREWALL_RULES = setOf("filter", "mangle", "nat", "raw")
private val INTERFACE_MATCHERS = setOf("in-interface", "out-interface", "in-interface-list", "out-interface-list")

internal fun MenuPath.setFields(values: Map<String, String?>): Pair<Map<String, String?>, List<String>> {
    val firewall = segments.size == 3 && (segments[0] == "ip" || segments[0] == "ipv6") &&
        segments[1] == "firewall" && segments[2] in FIREWALL_RULES
    val written = linkedMapOf<String, String?>()
    val cleared = mutableListOf<String>()
    for ((name, value) in values) {
        when {
            firewall && name in INTERFACE_MATCHERS && value.isNullOrEmpty() -> written[name] = null
            value == null -> cleared.add(name)
            else -> written[name] = value
        }
    }
    return written to cleared
}

private fun arguments(values: Map<String, String?>, clear: Boolean = false) = values.entries.joinToString("") { (name, value) ->
    if (clear && value == null) " !$name" else " $name=${cliValue(value.orEmpty())}"
}

fun cliValue(value: String): String {
    if (value.isNotEmpty() && value.all { it.isLetterOrDigit() || it in PLAIN }) return value
    return buildString(value.length + 2) {
        append('"')
        for (c in value) {
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '$' -> append("\\$")
                '?' -> append("\\?")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(c)
            }
        }
        append('"')
    }
}

private const val PLAIN = "._-:/,+*@!%"
