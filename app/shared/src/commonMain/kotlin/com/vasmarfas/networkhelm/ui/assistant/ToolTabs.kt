package com.vasmarfas.networkhelm.ui.assistant

import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.packs.MenuEntry
import com.vasmarfas.networkhelm.ui.fleet.interfacePath
import com.vasmarfas.networkhelm.ui.fleet.resourcePath
import com.vasmarfas.networkhelm.ui.main.RouterTab
import com.vasmarfas.networkhelm.ui.main.WindowSpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

internal class ToolTab(val tab: RouterTab) {
    private val session = tab.session
    private val connection = session.writeContext
    val bindings = PortBindings()

    fun current() = tab.session === session && session.writeContext === connection
}

internal class ToolTabs(
    val primary: AssistantTools,
    val devices: Map<String, AssistantTools>,
) {
    fun resolve(id: String?) = if (id == null) primary else requireNotNull(devices[id])

    fun directory() = buildJsonObject {
        for ((id, tools) in devices) {
            val session = requireNotNull(tools.session)
            put(id, buildJsonObject {
                put("current", tools === primary)
                put("name", session.device.identity.take(100))
                put("platform", session.device.platform.name)
                put("offline", session.capabilities.offline)
                put("canProbe", tools.mayProbe && session.canProbe)
                if (tools.configPaths.isNotEmpty()) put("configPaths", Json.encodeToJsonElement(tools.configPaths))
            })
        }
    }.toString()
}

internal class ToolRead(val name: String, val data: String, val tab: RouterTab? = null, val query: Query? = null) {
    private val path = when (query?.name) {
        "ports" -> tab?.session?.interfacePath?.toString()
        "resources" -> tab?.session?.resourcePath?.toString()
        "config", "counts" -> query.input.takeIf { it.isNotBlank() }
        "ping", "traceroute" -> "tool/${query.name}"
        else -> null
    }
    private val probe = query?.name == "ping" || query?.name == "traceroute"
    private val samples = if (probe && data.startsWith("{")) {
        Json.parseToJsonElement(data).jsonObject["rows"]?.let { Json.decodeFromJsonElement<List<Map<String, String>>>(it) }
    } else null
    val canOpen get() = tab != null && path != null && data != "null" && data != "unavailable" && (!probe || !samples.isNullOrEmpty())

    fun open() {
        val router = tab ?: return
        val menu = path ?: return
        if (!canOpen) return
        if (query != null && samples != null) {
            val title = if (query.name == "ping") "Ping" else "Traceroute"
            val label = "$title (${query.input})"
            val previous = router.workspace.windows.firstOrNull { window -> router.specs[window.id]?.let { spec ->
                spec.title == label && spec.tabs.singleOrNull()?.samples != null
            } == true }
            val values = mapOf("address" to query.input, "count" to if (query.name == "ping") "3" else "1")
            val view = router.windowTab(title, menu, prefill = values)
            view.samples = samples.mapIndexed { index, row -> Item(index.toString(), row) }
            val spec = WindowSpec(label, listOf(view), 0)
            if (previous != null) {
                router.specs[previous.id] = spec
                router.workspace.bringToFront(previous)
            } else router.place(spec, DpOffset(48.dp, 40.dp), DpSize(700.dp, 520.dp))
        } else {
            router.open(MenuEntry(menu.substringAfterLast('/').replaceFirstChar { it.uppercase() }, menu))
        }
    }
}
