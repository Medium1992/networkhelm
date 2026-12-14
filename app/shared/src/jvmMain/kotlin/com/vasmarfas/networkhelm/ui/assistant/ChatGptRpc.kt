package com.vasmarfas.networkhelm.ui.assistant

import com.vasmarfas.networkhelm.appVersion
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.File

private val noEntries = JsonArray(emptyList())
private val textItems = setOf("userMessage", "agentMessage", "reasoning", "contextCompaction")

private fun JsonObject.identifier(key: String) = text(key)?.takeIf { it.isNotBlank() } ?: throw ChatGptException(ChatGptStatus.Failed)

internal class ChatGptRpc(private val write: (JsonObject) -> Unit, private val read: suspend () -> JsonObject) {
    private var id = 0
    private val pending = ArrayDeque<JsonObject>()

    private fun send(method: String, params: JsonObject? = null) {
        write(buildJsonObject {
            put("method", method)
            if (method != "initialized") put("id", ++id)
            if (params != null) put("params", params)
        })
    }

    private suspend fun receive(): JsonObject {
        val frame = read()
        onlyIf("method" !in frame || "id" !in frame)
        if (frame.text("method") in setOf("item/started", "item/completed")) {
            onlyIf(frame.part("params").part("item").text("type") in textItems)
        }
        return frame
    }

    private suspend fun call(method: String, params: JsonObject? = null): JsonObject {
        send(method, params)
        while (true) {
            val reply = receive()
            if ("id" in reply) {
                if (reply.text("id") != id.toString() || "error" in reply) throw ChatGptException(ChatGptStatus.Failed)
                return reply.part("result")
            }
            if (reply.text("method") in setOf("account/login/completed", "turn/completed", "item/completed")) pending.addLast(reply)
        }
    }

    private suspend fun next() = pending.removeFirstOrNull() ?: receive()

    suspend fun initialize(home: File, work: File) {
        val init = call("initialize", buildJsonObject {
            putJsonObject("clientInfo") {
                put("name", "networkhelm")
                put("title", "NetworkHelm")
                put("version", appVersion)
            }
            putJsonObject("capabilities") { put("experimentalApi", true) }
        })
        onlyIf(File(init.identifier("codexHome")).canonicalFile == home)
        send("initialized")
        val config = call("config/read", buildJsonObject {
            put("includeLayers", true)
            put("cwd", work.path)
        })
        checkChatGptConfig(config, call("configRequirements/read"))
    }

    suspend fun status(): ChatGptStatus {
        val account = call("account/read", buildJsonObject { put("refreshToken", false) })["account"]
        if (account == JsonNull) return ChatGptStatus.SignedOut
        onlyIf((account as? JsonObject)?.text("type") == "chatgpt")
        return ChatGptStatus.SignedIn
    }

    suspend fun login(onUrl: suspend (String) -> Unit): ChatGptStatus {
        if (status() == ChatGptStatus.SignedIn) return ChatGptStatus.SignedIn
        val start = call("account/login/start", buildJsonObject { put("type", "chatgpt") })
        onlyIf(start.text("type") == "chatgpt")
        val login = start.identifier("loginId")
        var done = false
        try {
            val url = start.identifier("authUrl")
            checkChatGptLoginUrl(url)
            onUrl(url)
            while (true) {
                val event = next()
                if (event.text("method") != "account/login/completed") continue
                val result = event.part("params")
                if (result.text("loginId") != login) continue
                done = true
                return if (result.flag("success") == true) status() else ChatGptStatus.Failed
            }
        } finally {
            if (!done) send("account/login/cancel", buildJsonObject { put("loginId", login) })
        }
    }

    suspend fun logout(): ChatGptStatus {
        if (status() == ChatGptStatus.SignedOut) return ChatGptStatus.SignedOut
        call("account/logout")
        return status()
    }

    suspend fun models(): List<PlanModel> {
        if (status() != ChatGptStatus.SignedIn) throw ChatGptException(ChatGptStatus.SignedOut)
        val entries = mutableListOf<PlanModel>()
        val cursors = mutableSetOf<String>()
        var cursor: String? = null
        do {
            val page = call("model/list", buildJsonObject {
                put("limit", 100)
                put("includeHidden", false)
                cursor?.let { put("cursor", it) }
            })
            for (row in page["data"] as? JsonArray ?: throw ChatGptException(ChatGptStatus.Failed)) {
                val item = row as? JsonObject ?: continue
                if (item.flag("hidden") == true) continue
                val model = item.text("model") ?: item.identifier("id")
                val efforts = (item["supportedReasoningEfforts"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.text("reasoningEffort") }
                entries.add(PlanModel(model, item.text("displayName") ?: model, efforts))
            }
            cursor = page.text("nextCursor")
        } while (cursor != null && cursors.size < 8 && cursors.add(cursor))
        return entries.distinctBy { it.slug }
    }

    suspend fun ask(work: File, prompt: String, model: String?, reasoning: String? = null): String {
        if (status() != ChatGptStatus.SignedIn) throw ChatGptException(ChatGptStatus.SignedOut)
        val requested = model?.trim()?.takeIf { it.isNotEmpty() }
        val started = call("thread/start", buildJsonObject {
            put("ephemeral", true)
            put("modelProvider", "openai")
            if (requested != null) put("model", requested)
            put("allowProviderModelFallback", false)
            put("cwd", work.path)
            put("approvalPolicy", "never")
            put("permissions", "networkhelm")
            put("runtimeWorkspaceRoots", noEntries)
            put("environments", noEntries)
            put("dynamicTools", noEntries)
            put("selectedCapabilityRoots", noEntries)
            put("baseInstructions", "Reply using only the text provided. Do not use tools or ask for access to other resources.")
        })
        val thread = started.part("thread")
        val threadId = thread.identifier("id")
        onlyIf(thread.flag("ephemeral") == true && thread["path"] == JsonNull && thread["environments"] == noEntries)
        onlyIf(started["instructionSources"] == noEntries && started.text("approvalPolicy") == "never")
        onlyIf(started.part("activePermissionProfile").text("id") == "networkhelm")
        val sandbox = started.part("sandbox")
        onlyIf(sandbox.text("type") == "readOnly" && sandbox.flag("networkAccess") == false)
        onlyIf(started.text("modelProvider") == "openai" && thread.text("modelProvider") == "openai")
        onlyIf(requested == null || started.text("model") == requested)
        val mcp = call("mcpServerStatus/list", buildJsonObject { put("threadId", threadId) })
        onlyIf(mcp["data"] == noEntries && mcp["nextCursor"] == JsonNull)
        val turn = call("turn/start", buildJsonObject {
            put("threadId", threadId)
            if (reasoning != null) put("effort", reasoning)
            put("environments", noEntries)
            putJsonArray("input") {
                add(buildJsonObject {
                    put("type", "text")
                    put("text", prompt)
                    put("text_elements", noEntries)
                })
            }
        }).part("turn").identifier("id")
        var answer: String? = null
        var done = false
        try {
            while (true) {
                val event = next()
                val params = event["params"] as? JsonObject ?: continue
                if (params.text("threadId") != threadId) continue
                when (event.text("method")) {
                    "item/completed" -> if (params.text("turnId") == turn) {
                        val item = params.part("item")
                        if (item.text("type") == "agentMessage" && item.text("phase") in setOf(null, "final_answer")) answer = item.text("text")
                    }
                    "turn/completed" -> {
                        val result = params.part("turn")
                        if (result.text("id") != turn) continue
                        done = true
                        if (result.text("status") != "completed") throw ChatGptException(ChatGptStatus.Failed)
                        return answer?.takeIf { it.isNotBlank() } ?: throw ChatGptException(ChatGptStatus.Failed)
                    }
                }
            }
        } finally {
            if (!done) send("turn/interrupt", buildJsonObject {
                put("threadId", threadId)
                put("turnId", turn)
            })
        }
    }
}
