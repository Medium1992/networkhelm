package com.vasmarfas.networkhelm.ui.assistant

import com.vasmarfas.networkhelm.assistant.ModelException
import com.vasmarfas.networkhelm.assistant.ModelProvider
import com.vasmarfas.networkhelm.assistant.ModelSettings
import com.vasmarfas.networkhelm.model.Platform
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

private const val PROTOCOL = "2025-11-25"
private val libraries = mapOf(
    Platform.RouterOs to "/llmstxt/manual_mikrotik_llms_txt",
    Platform.OpenWrt to "/websites/openwrt",
    Platform.Ssh to "/websites/kernel_doc_html",
    Platform.Opnsense to "/opnsense/docs",
    Platform.Pfsense to "/websites/netgate_pfsense_en",
    Platform.Vyos to "/vyos/vyos-documentation",
)

internal fun supportsMcp(platform: Platform) = platform in libraries

internal fun validMcpUrl(url: String): Boolean = try {
    ModelSettings(ModelProvider.Compatible, endpoint = url).validate("")
    true
} catch (_: ModelException) {
    false
}

private fun rpcResult(body: String, id: Int): JsonObject {
    val messages = if (body.trimStart().startsWith('{')) sequenceOf(body) else {
        body.replace("\r\n", "\n").splitToSequence("\n\n").map { event ->
            event.lineSequence().filter { it.startsWith("data:") }.joinToString("\n") { it.drop(5).trimStart() }
        }.filter(String::isNotBlank)
    }
    for (message in messages) {
        val root = Json.parseToJsonElement(message) as? JsonObject ?: continue
        if (root["id"] != JsonPrimitive(id)) continue
        require(root["jsonrpc"] == JsonPrimitive("2.0") && "error" !in root)
        return requireNotNull(root["result"] as? JsonObject)
    }
    error("Missing MCP response")
}

internal suspend fun mcpReference(url: String, platform: Platform, page: ReferencePage, request: ReferenceRequest): String {
    require(validMcpUrl(url))
    val library = requireNotNull(libraries[platform])
    var session: String? = null
    var protocol: String? = null
    suspend fun rpc(id: Int?, method: String, params: JsonObject? = null): JsonObject {
        val body = buildJsonObject {
            put("jsonrpc", "2.0")
            if (id != null) put("id", id)
            put("method", method)
            if (params != null) put("params", params)
        }
        val reply = request(url, body.toString(), protocol, session)
        if (method == "initialize") {
            session = reply.session?.also { token -> require(token.length in 1..512 && token.all { it in '!'..'~' }) }
        }
        return if (id == null) JsonObject(emptyMap()) else rpcResult(reply.text, id)
    }
    val init = rpc(1, "initialize", buildJsonObject {
        put("protocolVersion", PROTOCOL)
        putJsonObject("capabilities") {}
        putJsonObject("clientInfo") {
            put("name", "NetworkHelm")
            put("version", "2")
        }
    })
    protocol = (init["protocolVersion"] as? JsonPrimitive)?.content
    require(protocol in listOf(PROTOCOL, "2025-06-18", "2025-03-26"))
    rpc(null, "notifications/initialized")
    val tools = rpc(2, "tools/list")["tools"] as? JsonArray
    val names = tools.orEmpty().mapNotNull { ((it as? JsonObject)?.get("name") as? JsonPrimitive)?.content }
    val rosetta = platform == Platform.RouterOs && "routeros_search" in names
    require(rosetta || "query-docs" in names)
    val tool = if (rosetta) "routeros_search" else "query-docs"
    val result = rpc(3, "tools/call", buildJsonObject {
        put("name", tool)
        putJsonObject("arguments") {
            put("query", page.topic.replace('-', ' '))
            if (rosetta) put("limit", 3) else put("libraryId", library)
        }
    })
    require(result["isError"] != JsonPrimitive(true))
    val blocks = result["content"] as? JsonArray
    val text = blocks.orEmpty().mapNotNull {
        val block = it as? JsonObject ?: return@mapNotNull null
        if (block["type"] == JsonPrimitive("text")) (block["text"] as? JsonPrimitive)?.content else null
    }.joinToString("\n").trim()
    require(text.isNotEmpty())
    return "MCP $tool (${page.topic})\n" + text.take(2200)
}
