package com.vasmarfas.networkhelm.assistant

import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

private const val MAX_REQUEST = 2 * 1024 * 1024

internal fun ModelSettings.target(stream: Boolean): String {
    if (provider != ModelProvider.Gemini) return requestEndpoint
    val path = endpoint.replace("{model}", model)
    return if (stream) path.removeSuffix(":generateContent") + ":streamGenerateContent?alt=sse" else path
}

internal fun HttpRequestBuilder.authorize(provider: ModelProvider, key: String) {
    when (provider) {
        ModelProvider.Anthropic -> {
            header("x-api-key", key)
            header("anthropic-version", "2023-06-01")
        }
        ModelProvider.Gemini -> header("x-goog-api-key", key)
        ModelProvider.AzureOpenAi -> header("api-key", key)
        else -> if (key.isNotEmpty()) header("Authorization", "Bearer $key")
    }
}

internal fun ModelSettings.request(system: String, messages: List<ModelMessage>, stream: Boolean): ByteArray {
    if (messages.lastOrNull()?.role != ModelRole.User || messages.any { it.text.isBlank() }) {
        throw ModelException(ModelError.Parameters)
    }
    if (system.length + messages.sumOf { it.text.length.toLong() } > MAX_REQUEST) {
        throw ModelException(ModelError.RequestTooLarge)
    }
    val body = buildJsonObject {
        if (provider == ModelProvider.Gemini) {
            if (system.isNotBlank()) putJsonObject("systemInstruction") { parts(system) }
            putJsonArray("contents") {
                for (message in messages) addJsonObject {
                    put("role", if (message.role == ModelRole.Assistant) "model" else "user")
                    parts(message.text)
                }
            }
            putJsonObject("generationConfig") {
                reasoning?.let { putJsonObject("thinkingConfig") { put("thinkingLevel", it.uppercase()) } }
                maxTokens?.let { put("maxOutputTokens", it) }
                temperature?.let { put("temperature", it) }
                topP?.let { put("topP", it) }
            }
            return@buildJsonObject
        }

        put("model", model)
        put("stream", stream)
        val responses = provider == ModelProvider.OpenAi
        val anthropic = provider == ModelProvider.Anthropic
        reasoning?.let { effort ->
            when (provider) {
                ModelProvider.OpenAi, ModelProvider.OpenRouter -> putJsonObject("reasoning") { put("effort", effort) }
                ModelProvider.Anthropic -> {
                    if (!model.startsWith("claude-opus-4-5")) putJsonObject("thinking") { put("type", "adaptive") }
                    putJsonObject("output_config") { put("effort", effort) }
                }
                ModelProvider.DeepSeek -> {
                    putJsonObject("thinking") { put("type", if (effort == "none") "disabled" else "enabled") }
                    if (effort != "none") put("reasoning_effort", effort)
                }
                ModelProvider.LlamaCpp, ModelProvider.LmStudio, ModelProvider.Vllm -> when (effort) {
                    "on", "off" -> putJsonObject("chat_template_kwargs") { put("enable_thinking", effort == "on") }
                    else -> put("reasoning_effort", effort)
                }
                ModelProvider.Ollama -> when (effort) {
                    "on", "off" -> put("think", effort == "on")
                    else -> put("think", effort)
                }
                ModelProvider.OpenAiChat, ModelProvider.AzureOpenAi, ModelProvider.Compatible -> put("reasoning_effort", effort)
                ModelProvider.Gemini -> error("Gemini uses generationConfig")
            }
        }
        if (responses || provider == ModelProvider.OpenAiChat) put("store", false)
        if ((responses || anthropic) && system.isNotBlank()) put(if (responses) "instructions" else "system", system)
        putJsonArray(if (responses) "input" else "messages") {
            if (!responses && !anthropic && system.isNotBlank()) addJsonObject {
                put("role", "system")
                put("content", system)
            }
            for (message in messages) addJsonObject {
                put("role", if (message.role == ModelRole.Assistant) "assistant" else "user")
                put("content", message.text)
            }
        }
        if (provider == ModelProvider.Ollama) {
            putJsonObject("options") {
                maxTokens?.let { put("num_predict", it) }
                temperature?.let { put("temperature", it) }
                topP?.let { put("top_p", it) }
            }
        } else {
            when (provider) {
                ModelProvider.Anthropic -> put("max_tokens", maxTokens ?: 4096)
                ModelProvider.OpenAi -> maxTokens?.let { put("max_output_tokens", it) }
                ModelProvider.OpenAiChat, ModelProvider.AzureOpenAi -> maxTokens?.let { put("max_completion_tokens", it) }
                else -> maxTokens?.let { put("max_tokens", it) }
            }
            if (reasoning == null || reasoning == "none" || provider == ModelProvider.Compatible || provider == ModelProvider.OpenRouter || provider.localChat) {
                temperature?.let { put("temperature", it) }
                topP?.let { put("top_p", it) }
            }
        }
    }.toString().encodeToByteArray()
    if (body.size > MAX_REQUEST) throw ModelException(ModelError.RequestTooLarge)
    return body
}

private fun JsonObjectBuilder.parts(text: String) {
    putJsonArray("parts") { addJsonObject { put("text", text) } }
}

