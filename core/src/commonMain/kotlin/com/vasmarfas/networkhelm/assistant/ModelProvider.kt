package com.vasmarfas.networkhelm.assistant

import com.vasmarfas.networkhelm.nettools.Ipv4
import com.vasmarfas.networkhelm.nettools.Ipv6Address
import kotlinx.serialization.Serializable

@Serializable
enum class ModelProvider(val defaultModel: String, val defaultEndpoint: String) {
    OpenAi("gpt-5.4-mini", "https://api.openai.com/v1/responses"),
    OpenAiChat("gpt-5.4-mini", "https://api.openai.com/v1/chat/completions"),
    Anthropic("claude-haiku-4-5", "https://api.anthropic.com/v1/messages"),
    Gemini("gemini-3.5-flash-lite", "https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent"),
    Ollama("gemma4", "http://127.0.0.1:11434/api/chat"),
    LlamaCpp("local-model", "http://127.0.0.1:8080/v1/chat/completions"),
    LmStudio("local-model", "http://127.0.0.1:1234/v1/chat/completions"),
    Vllm("local-model", "http://127.0.0.1:8000/v1/chat/completions"),
    DeepSeek("deepseek-flash", "https://api.deepseek.com/chat/completions"),
    OpenRouter("openai/gpt-5.4-mini", "https://openrouter.ai/api/v1/chat/completions"),
    Compatible("local-model", "http://127.0.0.1:1234/v1/chat/completions"),
    AzureOpenAi("", "");

    val localChat get() = this == LlamaCpp || this == LmStudio || this == Vllm

    internal fun acceptsModel(name: String): Boolean {
        if (name.length !in 1..256) return false
        if (localChat) return name == name.trim() && name.none { it == ',' || it.isISOControl() || it.isWhitespace() && it != ' ' }
        return name.all { it in '!'..'~' } && (this != Gemini || geminiModel.matches(name))
    }
}

@Serializable
enum class ModelRole { User, Assistant }

@Serializable
data class ModelMessage(val role: ModelRole, val text: String) {
    override fun toString() = "ModelMessage($role)"
}

enum class ModelError { Endpoint, Key, Parameters, RequestTooLarge, ResponseTooLarge, Network, Http, Empty, InvalidResponse, PlanLimit, PlanUnavailable }

class ModelException(val error: ModelError, val status: Int? = null) : Exception(error.name)

private val endpointPattern = Regex("""(https?)://([A-Za-z0-9.-]+|\[[0-9a-fA-F:]+\])(?::([0-9]{1,5}))?(/[A-Za-z0-9._~/:+{}-]+)""")
private val hostLabel = Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")
private val geminiModel = Regex("[a-zA-Z0-9][a-zA-Z0-9._-]*")

@Serializable
data class ModelSettings(
    val provider: ModelProvider,
    val model: String = provider.defaultModel,
    val endpoint: String = provider.defaultEndpoint,
    val maxTokens: Int? = null,
    val temperature: Double? = null,
    val topP: Double? = null,
    val reasoning: String? = null,
) {
    val requestEndpoint: String
        get() {
            if (!provider.localChat) return endpoint
            val base = endpoint.trimEnd('/')
            return when {
                '/' !in base.substringAfter("://") -> "$base/v1/chat/completions"
                base.endsWith("/v1") -> "$base/chat/completions"
                else -> base
            }
        }

    val efforts: List<String>
        get() {
            val standard = listOf("low", "medium", "high")
            return when (provider) {
                ModelProvider.OpenAi, ModelProvider.OpenAiChat -> when {
                    model.startsWith("gpt-6.3") -> standard + listOf("xhigh", "max")
                    model.startsWith("gpt-6") || model.startsWith("gpt-5.3-codex") -> standard + "xhigh"
                    model.startsWith("gpt-5-pro") -> listOf("high")
                    model.startsWith("gpt-5.") && "-pro" in model -> listOf("medium", "high", "xhigh")
                    model.startsWith("gpt-5.1") -> listOf("none") + standard
                    model.startsWith("gpt-5.") -> listOf("none") + standard + "xhigh"
                    model.startsWith("gpt-5-codex") || model.startsWith("o") -> standard
                    model.startsWith("gpt-5") -> listOf("minimal") + standard
                    else -> emptyList()
                }
                ModelProvider.AzureOpenAi, ModelProvider.Compatible, ModelProvider.OpenRouter -> listOf("none", "minimal") + standard + "xhigh"
                ModelProvider.Anthropic -> when {
                    model.startsWith("claude-opus-4-6") || model.startsWith("claude-sonnet-4-6") -> standard + "max"
                    model.startsWith("claude-opus-4-5") -> standard
                    model.startsWith("claude-opus-4-7") || model.startsWith("claude-opus-4-8") ||
                        model.startsWith("claude-") && "-5" in model && "-4-" !in model -> standard + listOf("xhigh", "max")
                    else -> emptyList()
                }
                ModelProvider.Gemini -> when {
                    model.startsWith("gemini-3-pro") -> listOf("low", "high")
                    model.startsWith("gemini-3") && "flash" in model && !model.startsWith("gemini-3.7") && !model.startsWith("gemini-3.8") ->
                        listOf("minimal") + standard
                    model.startsWith("gemini-3") -> standard
                    else -> emptyList()
                }
                ModelProvider.Ollama -> if (model.startsWith("gpt-oss")) standard else listOf("off", "on")
                ModelProvider.LlamaCpp, ModelProvider.LmStudio, ModelProvider.Vllm -> when {
                    model.contains("gpt-oss", ignoreCase = true) -> standard
                    provider == ModelProvider.LmStudio -> emptyList()
                    else -> listOf("off", "on")
                }
                ModelProvider.DeepSeek -> listOf("none", "low", "high", "max")
            }
        }

    fun validateModel() {
        if (!provider.acceptsModel(model) || reasoning != null && reasoning !in efforts) throw ModelException(ModelError.Parameters)
    }

    fun validate(key: String) {
        validateModel()
        if (maxTokens != null && maxTokens <= 0 ||
            temperature != null && temperature !in 0.0..2.0 ||
            topP != null && topP !in 0.0..1.0 ||
            provider == ModelProvider.Anthropic && temperature != null && (temperature > 1 || topP != null)
        ) throw ModelException(ModelError.Parameters)

        val custom = provider == ModelProvider.Compatible || provider == ModelProvider.Ollama || provider.localChat
        val keyLimit = if (provider == ModelProvider.OpenAi) 16_384 else 4096
        if (!custom && key.isEmpty() || key.length > keyLimit || key.any { it !in '!'..'~' }) throw ModelException(ModelError.Key)
        if (endpoint.length > 2048) throw ModelException(ModelError.Endpoint)
        val url = requestEndpoint
        if (url.length > 2048) throw ModelException(ModelError.Endpoint)
        val match = endpointPattern.matchEntire(url) ?: throw ModelException(ModelError.Endpoint)
        val (scheme, address, port, path) = match.destructured
        val host = address.lowercase()
        val ip = Ipv4.parse(host)
        val v6 = if (host.startsWith("[")) Ipv6Address.parse(host.drop(1).dropLast(1)) else null
        if (port.isNotEmpty() && port.toInt() !in 1..65535 || host.length > 253 ||
            v6 == null && host.split('.').any { !hostLabel.matches(it) } ||
            host.all { it.isDigit() || it == '.' } && (ip == null || Ipv4.format(ip) != host) ||
            path.split('/').any { it == "." || it == ".." } ||
            provider != ModelProvider.Gemini && ('{' in path || '}' in path)
        ) throw ModelException(ModelError.Endpoint)

        val valid = when {
            custom && scheme == "https" -> true
            custom -> {
                val loopback = host == "localhost" || host.startsWith("127.") && ip != null || v6?.compressed() == "::1"
                val local = ip != null && (ip shr 24 == 10L || ip shr 20 == 0xAC1L || ip shr 16 == 0xC0A8L) ||
                    v6 != null && v6.groups[0] in 0xfc00..0xfdff
                loopback || local && key.isEmpty()
            }
            scheme != "https" || port.isNotEmpty() && port != "443" -> false
            provider == ModelProvider.AzureOpenAi -> {
                val domain = host.substringAfter('.')
                (domain == "openai.azure.com" || domain == "services.ai.azure.com") && path == "/openai/v1/chat/completions"
            }
            else -> "https://$host$path" == provider.defaultEndpoint
        }
        if (!valid) throw ModelException(ModelError.Endpoint)
    }

    override fun toString() = "ModelSettings($provider)"
}

