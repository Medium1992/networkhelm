package com.vasmarfas.networkhelm.assistant

import com.vasmarfas.networkhelm.sync.Pinning
import com.vasmarfas.networkhelm.sync.httpClient
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.preparePost
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.utils.io.readAvailable
import io.ktor.utils.io.readBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.io.Buffer
import kotlinx.io.readByteArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.concurrent.Volatile

private const val MAX_REPLY = 8 * 1024 * 1024

class ModelClient internal constructor(factory: () -> HttpClient) {
    constructor() : this({ httpClient(Pinning(null)) })

    private val client = lazy(factory)
    @Volatile
    private var closed = false

    suspend fun models(settings: ModelSettings, key: String): List<String> = withContext(Dispatchers.Default) {
        if (closed) throw ModelException(ModelError.Network)
        settings.validate(key)
        val provider = settings.provider
        val endpoint = settings.endpoint
        val url = when {
            provider == ModelProvider.AzureOpenAi -> throw ModelException(ModelError.Endpoint)
            provider == ModelProvider.Gemini -> endpoint.substringBefore("/{model}") + "?pageSize=1000"
            provider == ModelProvider.Anthropic -> endpoint.removeSuffix("/messages") + "/models?limit=1000"
            provider == ModelProvider.OpenAi -> endpoint.removeSuffix("/responses") + "/models"
            provider == ModelProvider.Ollama && endpoint.endsWith("/api/chat") -> endpoint.removeSuffix("/chat") + "/tags"
            endpoint.endsWith("/chat/completions") -> endpoint.removeSuffix("/chat/completions") + "/models"
            else -> throw ModelException(ModelError.Endpoint)
        }
        try {
            client.value.prepareRequest(url) {
                header("Accept", "application/json")
                authorize(provider, key)
            }.execute { response ->
                if (response.status.value !in 200..299) throw ModelException(ModelError.Http, response.status.value)
                val root = Json.parseToJsonElement(response.jsonBody()) as? JsonObject ?: throw ModelException(ModelError.InvalidResponse)
                val array = if (provider == ModelProvider.Ollama || provider == ModelProvider.Gemini) "models" else "data"
                val rows = root[array] as? JsonArray ?: throw ModelException(ModelError.InvalidResponse)
                rows.mapNotNull { item ->
                    val row = item as? JsonObject ?: return@mapNotNull null
                    val identifier = when (provider) {
                        ModelProvider.Gemini -> {
                            val methods = row["supportedGenerationMethods"] as? JsonArray ?: return@mapNotNull null
                            if (JsonPrimitive("generateContent") !in methods) return@mapNotNull null
                            row["name"]
                        }
                        ModelProvider.Ollama -> row["model"] ?: row["name"]
                        else -> row["id"]
                    }
                    if (identifier !is JsonPrimitive || !identifier.isString) return@mapNotNull null
                    val name = if (provider == ModelProvider.Gemini) identifier.content.removePrefix("models/") else identifier.content
                    name.takeIf { it.length in 1..256 && it.all { c -> c in '!'..'~' && c != ',' } }
                }.distinct().take(2048)
            }
        } catch (_: CancellationException) {
            currentCoroutineContext().ensureActive()
            throw ModelException(ModelError.Network)
        } catch (e: ModelException) {
            throw e
        } catch (_: IllegalArgumentException) {
            throw ModelException(ModelError.InvalidResponse)
        } catch (_: Exception) {
            throw ModelException(ModelError.Network)
        }
    }

    suspend fun chat(
        settings: ModelSettings,
        key: String,
        system: String,
        messages: List<ModelMessage>,
        onDelta: ((String) -> Unit)? = null
    ): String {
        if (closed) throw ModelException(ModelError.Network)
        if (messages.size > 4096) throw ModelException(ModelError.RequestTooLarge)
        val history = messages.toList()
        val stream = onDelta != null
        val result = if (stream) StringBuilder() else null
        var text = ""
        channelFlow<String> {
            settings.validate(key)
            val body = settings.request(system, history, stream)
            currentCoroutineContext().ensureActive()
            try {
                val http = client.value
                if (closed) {
                    http.close()
                    throw ModelException(ModelError.Network)
                }
                http.preparePost(settings.target(stream)) {
                    contentType(ContentType.Application.Json)
                    header("Accept", when {
                        !stream -> "application/json"
                        settings.provider == ModelProvider.Ollama -> "application/x-ndjson, application/json"
                        else -> "text/event-stream, application/json"
                    })
                    authorize(settings.provider, key)
                    setBody(body)
                }.execute { response ->
                    if (response.status.value !in 200..299) throw ModelException(ModelError.Http, response.status.value)
                    response.readReply(settings.provider, stream) { send(it) }
                }
            } catch (_: CancellationException) {
                currentCoroutineContext().ensureActive()
                throw ModelException(ModelError.Network)
            } catch (e: ModelException) {
                throw e
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                throw ModelException(ModelError.Network)
            }
        }.flowOn(Dispatchers.Default).collect { part ->
            if (result == null) text = part else result.append(part)
            onDelta?.invoke(part)
        }
        return result?.toString() ?: text
    }

    fun close() {
        closed = true
        if (client.isInitialized()) client.value.close()
    }
}

private suspend fun HttpResponse.jsonBody(): String {
    if ((headers["Content-Length"]?.toLongOrNull() ?: 0) > MAX_REPLY) throw ModelException(ModelError.ResponseTooLarge)
    val channel = bodyAsChannel()
    val bytes = channel.readBuffer(MAX_REPLY.toLong() + 1).readByteArray()
    if (channel.closedCause != null) throw ModelException(ModelError.Network)
    if (bytes.size > MAX_REPLY) throw ModelException(ModelError.ResponseTooLarge)
    if (bytes.isEmpty()) throw ModelException(ModelError.Empty)
    return bytes.utf8()
}

private suspend fun HttpResponse.readReply(provider: ModelProvider, stream: Boolean, emit: suspend (String) -> Unit) {
    val streaming = stream && !headers["Content-Type"].orEmpty().startsWith("application/json", ignoreCase = true)
    val reply = ModelReply(provider, streaming)
    if (!streaming) {
        val text = reply.parse(jsonBody())
        reply.finish()
        emit(text)
        return
    }

    if ((headers["Content-Length"]?.toLongOrNull() ?: 0) > MAX_REPLY) throw ModelException(ModelError.ResponseTooLarge)
    val channel = bodyAsChannel()
    val data = StringBuilder()
    suspend fun line(value: String) {
        val event = when {
            provider == ModelProvider.Ollama -> value
            value.startsWith("data:") -> {
                if (data.isNotEmpty()) data.append('\n')
                data.append(value.removePrefix("data:").removePrefix(" "))
                return
            }
            value.isEmpty() && data.isNotEmpty() -> data.toString().also { data.clear() }
            else -> return
        }
        if (event.isBlank()) return
        val part = reply.parse(event)
        if (part.isNotEmpty()) emit(part)
    }

    val block = ByteArray(8192)
    val pending = Buffer()
    var total = 0
    while (true) {
        currentCoroutineContext().ensureActive()
        val size = channel.readAvailable(block)
        if (size == -1) break
        total += size
        if (total > MAX_REPLY) throw ModelException(ModelError.ResponseTooLarge)
        var start = 0
        for (i in 0 until size) {
            if (block[i] != 10.toByte()) continue
            pending.write(block, start, i)
            line(pending.readByteArray().utf8().removeSuffix("\r"))
            start = i + 1
        }
        if (start < size) pending.write(block, start, size)
    }
    if (channel.closedCause != null) throw ModelException(ModelError.Network)
    if (pending.size > 0) line(pending.readByteArray().utf8().removeSuffix("\r"))
    line("")
    reply.finish()
}

private fun ByteArray.utf8(): String = try {
    decodeToString(throwOnInvalidSequence = true)
} catch (_: CharacterCodingException) {
    throw ModelException(ModelError.InvalidResponse)
}

