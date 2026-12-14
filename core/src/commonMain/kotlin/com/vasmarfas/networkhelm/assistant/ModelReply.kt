package com.vasmarfas.networkhelm.assistant

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

internal class ModelReply(private val provider: ModelProvider, private val stream: Boolean) {
    private var complete = false
    private var hasText = false

    fun parse(data: String): String {
        if (stream && data == "[DONE]") {
            if (provider != ModelProvider.OpenAi && provider != ModelProvider.Anthropic &&
                provider != ModelProvider.Gemini && provider != ModelProvider.Ollama
            ) complete = true
            return ""
        }
        val root = try {
            Json.parseToJsonElement(data) as? JsonObject ?: invalid()
        } catch (_: IllegalArgumentException) {
            invalid()
        }
        if (provider == ModelProvider.OpenAi) {
            val error = root.obj("response")?.obj("error") ?: root.obj("error")
            when (error?.text("code") ?: root.text("code")) {
                "subscription_sharing_usage_limit_exceeded" -> throw ModelException(ModelError.PlanLimit)
                "subscription_sharing_usage_unavailable" -> throw ModelException(ModelError.PlanUnavailable)
            }
        }
        if (root["error"]?.let { it != JsonNull } == true || root.text("type") == "error") invalid()
        val part = when (provider) {
            ModelProvider.OpenAi -> responses(root)
            ModelProvider.Anthropic -> anthropic(root)
            ModelProvider.Gemini -> gemini(root)
            ModelProvider.Ollama -> {
                if (root.text("done_reason")?.let { it != "stop" } == true) invalid()
                if ((root["done"] as? JsonPrimitive)?.booleanOrNull == true) complete = true
                root.obj("message")?.text("content") ?: invalid()
            }
            else -> chatCompletion(root)
        }
        if (part.isNotBlank()) hasText = true
        return part
    }

    fun finish() {
        if (!complete) invalid()
        if (!hasText) throw ModelException(ModelError.Empty)
    }

    private fun responses(root: JsonObject): String {
        val response = if (stream) {
            when (root.text("type")) {
                "response.failed", "response.incomplete", "response.refusal.delta" -> invalid()
                "response.output_text.delta" -> return root.text("delta") ?: invalid()
                "response.completed" -> root.obj("response")
                else -> return ""
            }
        } else root
        if (response?.text("status")?.let { it != "completed" } == true) invalid()
        complete = true
        if (stream && hasText) return ""
        val output = response?.array("output") ?: invalid()
        return buildString {
            for (item in output) {
                val message = item as? JsonObject ?: invalid()
                if (message.text("type") == "message") append(message.parts("content", "output_text"))
            }
        }
    }

    private fun anthropic(root: JsonObject): String {
        val delta = root.obj("delta")
        when (if (stream) delta?.text("stop_reason") else root.text("stop_reason")) {
            null, "end_turn", "stop_sequence" -> Unit
            else -> invalid()
        }
        if (!stream) {
            complete = true
            return root.parts("content", "text")
        }
        when (root.text("type")) {
            "content_block_start" -> {
                val block = root.obj("content_block")
                if (block?.text("type") == "text") return block.text("text").orEmpty()
            }
            "content_block_delta" -> if (delta?.text("type") == "text_delta") return delta.text("text") ?: invalid()
            "message_stop" -> complete = true
        }
        return ""
    }

    private fun gemini(root: JsonObject): String {
        val candidate = root.array("candidates")?.firstOrNull() as? JsonObject
        if (candidate == null && stream && "usageMetadata" in root) return ""
        if (candidate == null) invalid()
        when (candidate.text("finishReason")) {
            null -> complete = !stream
            "STOP" -> complete = true
            else -> invalid()
        }
        return candidate.obj("content")?.parts("parts", null).orEmpty()
    }

    private fun chatCompletion(root: JsonObject): String {
        val choices = root.array("choices") ?: invalid()
        if (stream && choices.isEmpty()) return ""
        val first = choices.firstOrNull() as? JsonObject ?: invalid()
        if ("error" in first && first["error"] != JsonNull) invalid()
        when (first.text("finish_reason")) {
            null -> if (!stream) complete = true
            "stop" -> complete = true
            else -> invalid()
        }
        val item = first.obj(if (stream) "delta" else "message")
        if (item == null && !complete) invalid()
        return item?.text("content").orEmpty()
    }
}

private fun JsonObject.obj(name: String) = this[name] as? JsonObject
private fun JsonObject.array(name: String) = this[name] as? JsonArray
private fun JsonObject.text(name: String) = (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.parts(name: String, type: String?) = buildString {
    for (item in array(name) ?: invalid()) {
        val part = item as? JsonObject ?: invalid()
        if (type != null && part.text("type") != type) continue
        if ((part["thought"] as? JsonPrimitive)?.booleanOrNull == true) continue
        part.text("text")?.let { append(it) }
    }
}

private fun invalid(): Nothing = throw ModelException(ModelError.InvalidResponse)

