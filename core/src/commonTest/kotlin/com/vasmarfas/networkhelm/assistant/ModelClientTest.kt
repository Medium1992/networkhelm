package com.vasmarfas.networkhelm.assistant

import com.vasmarfas.networkhelm.sync.limits
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

class ModelClientTest {
    private val history = listOf(
        ModelMessage(ModelRole.User, "one"),
        ModelMessage(ModelRole.Assistant, "two"),
        ModelMessage(ModelRole.User, "three")
    )
    private val openAi = ModelSettings(ModelProvider.OpenAi)
    private val local = ModelSettings(ModelProvider.Compatible)
    private val chat = """{"choices":[{"message":{"content":"yes","reasoning_content":"skip"},"finish_reason":"stop"}]}"""

    private suspend fun ask(
        settings: ModelSettings,
        key: String = "fixture",
        messages: List<ModelMessage> = history,
        onDelta: ((String) -> Unit)? = null,
        handler: MockRequestHandler
    ): String {
        val client = ModelClient { HttpClient(MockEngine(handler)) { limits() } }
        return try {
            client.chat(settings, key, "rules", messages, onDelta)
        } finally {
            client.close()
        }
    }

    @Test
    fun catalogsStayOnTheSelectedEndpoint() = runTest {
        val requests = mutableListOf<String>()
        val client = ModelClient {
            HttpClient(MockEngine { request ->
                val url = request.url.toString()
                requests.add(url)
                assertEquals("GET", request.method.value)
                assertFalse("test-key" in url)
                when (url) {
                    "https://api.openai.com/v1/models" -> {
                        assertEquals("Bearer test-key", request.headers["Authorization"])
                        respond("""{"data":[{"id":"a"},{"id":"a"},{"id":"b"},{"id":"space here"},{"id":null},{"id":1}]}""")
                    }
                    "https://generativelanguage.googleapis.com/v1beta/models?pageSize=1000" -> {
                        assertEquals("test-key", request.headers["x-goog-api-key"])
                        respond("""{"models":[{"name":"models/g","supportedGenerationMethods":["generateContent"]},{"name":"models/e","supportedGenerationMethods":["embedContent"]}]}""")
                    }
                    "http://127.0.0.1:8080/v1/models" -> {
                        assertNull(request.headers["Authorization"])
                        respond("""{"data":[{"id":"qwen-27b","meta":null}]}""")
                    }
                    "http://127.0.0.1:11434/api/tags" -> {
                        assertNull(request.headers["Authorization"])
                        respond("""{"models":[{"name":"one:latest"},{"model":"two:3b"}]}""")
                    }
                    "https://api.anthropic.com/v1/models?limit=1000" -> {
                        assertEquals("test-key", request.headers["x-api-key"])
                        respond("""{"data":[{"id":"haiku"}]}""")
                    }
                    "https://proxy.example.org/api/v1/models" -> respond("", HttpStatusCode.Found, headersOf("Location", "https://elsewhere.example.org/models"))
                    else -> fail("Unexpected request")
                }
            }) { limits() }
        }
        try {
            assertEquals(listOf("a", "b"), client.models(openAi, "test-key"))
            assertEquals(listOf("g"), client.models(ModelSettings(ModelProvider.Gemini), "test-key"))
            assertEquals(listOf("one:latest", "two:3b"), client.models(ModelSettings(ModelProvider.Ollama), ""))
            assertEquals(listOf("qwen-27b"), client.models(ModelSettings(ModelProvider.LlamaCpp), ""))
            assertEquals(listOf("haiku"), client.models(ModelSettings(ModelProvider.Anthropic), "test-key"))
            val redirected = local.copy(endpoint = "https://proxy.example.org/api/v1/chat/completions")
            assertEquals(302, assertFailsWith<ModelException> { client.models(redirected, "test-key") }.status)
            assertFailsWith<ModelException> { client.models(openAi.copy(endpoint = redirected.endpoint), "test-key") }
            assertFailsWith<ModelException> { client.models(local.copy(endpoint = "https://proxy.example.org/other"), "") }
            assertEquals(6, requests.size)
        } finally {
            client.close()
        }
    }

    @Test
    fun reasoningUsesEachProvidersFormatAndDefaultSendsNothing() {
        fun body(settings: ModelSettings) = Json.parseToJsonElement(settings.request("rules", history, false).decodeToString()).jsonObject
        val default = body(openAi)
        assertFalse("reasoning" in default)
        assertFalse("reasoning_effort" in default)
        val request = body(openAi.copy(reasoning = "high", temperature = 0.3, topP = 0.7))
        assertEquals("high", request.getValue("reasoning").jsonObject.getValue("effort").jsonPrimitive.content)
        assertFalse("temperature" in request || "top_p" in request)
        val chat = body(ModelSettings(ModelProvider.OpenAiChat, reasoning = "none", temperature = 0.3))
        assertEquals("none", chat.getValue("reasoning_effort").jsonPrimitive.content)
        assertEquals("0.3", chat.getValue("temperature").jsonPrimitive.content)
        val gemini = body(ModelSettings(ModelProvider.Gemini, reasoning = "minimal"))
        val config = gemini.getValue("generationConfig").jsonObject.getValue("thinkingConfig").jsonObject
        assertEquals("MINIMAL", config.getValue("thinkingLevel").jsonPrimitive.content)
        val anthropic = body(ModelSettings(ModelProvider.Anthropic, "claude-sonnet-4-6", reasoning = "max"))
        assertEquals("adaptive", anthropic.getValue("thinking").jsonObject.getValue("type").jsonPrimitive.content)
        assertEquals("max", anthropic.getValue("output_config").jsonObject.getValue("effort").jsonPrimitive.content)
        val deepSeek = body(ModelSettings(ModelProvider.DeepSeek, reasoning = "none"))
        assertEquals("disabled", deepSeek.getValue("thinking").jsonObject.getValue("type").jsonPrimitive.content)
        assertFalse("reasoning_effort" in deepSeek)
        assertEquals("false", body(ModelSettings(ModelProvider.Ollama, reasoning = "off")).getValue("think").toString())
        assertEquals("medium", body(ModelSettings(ModelProvider.Ollama, "gpt-oss", reasoning = "medium")).getValue("think").jsonPrimitive.content)
        assertFailsWith<ModelException> { openAi.copy(reasoning = "invalid").validate("key") }
        assertFailsWith<ModelException> { ModelSettings(ModelProvider.Anthropic, reasoning = "high").validate("key") }
    }

    @Test
    fun validatesBeforeARequestAndKeepsKeysOutOfUrls() {
        for (endpoint in listOf(
            "https://user:pass@example.org/v1", "https://user@example.org/v1", "https://%61.example.org/v1",
            "https://example.org/v1?key=value", "https://example.org/v1#key", "https://example.org/v1\n",
            "https://example.org:65536/v1", "https://example.org/a/../b", "file:///tmp/chat",
            "http://127.0.0.1.evil.example/v1", "http://localhost.example/v1", "http://127.0.0.01/v1",
            "http://127.0.0.1@outside.example/v1", "http://10.0.0.2/v1", "http://[fd00::1]/v1"
        )) {
            val failure = assertFailsWith<ModelException>(endpoint) { local.copy(endpoint = endpoint).validate("fixture") }
            assertEquals(ModelError.Endpoint, failure.error)
        }
        for (host in listOf("localhost", "127.0.0.2", "[::1]")) {
            local.copy(endpoint = "http://$host:8080/v1").validate("fixture")
        }
        for (host in listOf("10.0.0.2", "172.16.0.1", "192.168.9.4", "[fd00::1]")) {
            local.copy(endpoint = "http://$host:8080/v1").validate("")
        }
        assertFailsWith<ModelException> { openAi.copy(endpoint = "https://api.openai.com.example/v1/responses").validate("fixture") }
        assertFailsWith<ModelException> { ModelSettings(ModelProvider.Gemini, "../other").validate("fixture") }
        assertFailsWith<ModelException> { openAi.validate("") }
        assertFailsWith<ModelException> { local.validate("bad\r\nheader") }
        assertFailsWith<ModelException> { local.copy(model = "").validate("") }
        assertFailsWith<ModelException> { local.copy(maxTokens = 0).validate("") }
        assertFailsWith<ModelException> { local.copy(temperature = Double.NaN).validate("") }
        assertFailsWith<ModelException> { local.copy(topP = 1.01).validate("") }
        assertFailsWith<ModelException> { ModelSettings(ModelProvider.Anthropic, temperature = 0.3, topP = 0.7).validate("fixture") }
    }

    @Test
    fun nativeProvidersHaveTheirOwnSystemMessageAuthAndTextParts() = runTest {
        val responses = ask(openAi.copy(maxTokens = 512)) { request ->
            assertEquals("Bearer fixture", request.headers["Authorization"])
            assertEquals(openAi.endpoint, request.url.toString())
            val data = Json.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject
            assertEquals("rules", data["instructions"]?.jsonPrimitive?.content)
            assertEquals(3, data["input"]?.jsonArray?.size)
            assertEquals("512", data["max_output_tokens"].toString())
            assertEquals("false", data["store"].toString())
            assertNull(data["temperature"])
            respond("""{"status":"completed","output":[{"type":"reasoning"},{"type":"message","content":[{"type":"output_text","text":"ok"}]}]}""")
        }
        assertEquals("ok", responses)
        val anthropic = ask(ModelSettings(ModelProvider.Anthropic)) { request ->
            assertEquals("fixture", request.headers["x-api-key"])
            assertEquals("2023-06-01", request.headers["anthropic-version"])
            assertNull(request.headers["Authorization"])
            val data = Json.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject
            assertEquals("rules", data["system"]?.jsonPrimitive?.content)
            assertEquals(3, data["messages"]?.jsonArray?.size)
            assertEquals("4096", data["max_tokens"].toString())
            respond("""{"content":[{"type":"thinking","text":"skip"},{"type":"text","text":"ok"}],"stop_reason":"end_turn"}""")
        }
        assertEquals("ok", anthropic)
        val gemini = ask(ModelSettings(ModelProvider.Gemini, "model-a", topP = 0.7)) { request ->
            assertEquals("fixture", request.headers["x-goog-api-key"])
            assertEquals("https://generativelanguage.googleapis.com/v1beta/models/model-a:generateContent", request.url.toString())
            val data = Json.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject
            assertTrue("rules" in data["systemInstruction"].toString())
            assertEquals("model", data.getValue("contents").jsonArray[1].jsonObject["role"]?.jsonPrimitive?.content)
            assertEquals("0.7", data.getValue("generationConfig").jsonObject["topP"].toString())
            respond("""{"candidates":[{"content":{"parts":[{"thought":true,"text":"skip"},{"text":"ok"}]},"finishReason":"STOP"}]}""")
        }
        assertEquals("ok", gemini)
        val ollama = ask(ModelSettings(ModelProvider.Ollama, maxTokens = 42), "") { request ->
            assertNull(request.headers["Authorization"])
            val data = Json.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject
            assertEquals("42", data.getValue("options").jsonObject["num_predict"].toString())
            assertEquals("false", data["stream"].toString())
            respond("""{"message":{"content":"ok"},"done":true}""")
        }
        assertEquals("ok", ollama)
    }

    @Test
    fun llamaServerTakesThinkingFromTheChatTemplate() = runTest {
        for (effort in listOf(null, "off", "on")) {
            val settings = ModelSettings(ModelProvider.LlamaCpp, "qwen-27b", reasoning = effort)
            val reply = ask(settings, "") { request ->
                assertEquals("http://127.0.0.1:8080/v1/chat/completions", request.url.toString())
                assertNull(request.headers["Authorization"])
                val data = Json.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject
                assertEquals("qwen-27b", data.getValue("model").jsonPrimitive.content)
                val enabled = data["chat_template_kwargs"]?.jsonObject?.get("enable_thinking")
                assertEquals(effort?.let { (it == "on").toString() }, enabled?.toString())
                respond(chat)
            }
            assertEquals("yes", reply)
        }
    }

    @Test
    fun localServersAcceptBaseUrlsAndServeTheSelectedModel() = runTest {
        for ((provider, port) in listOf(ModelProvider.LlamaCpp to 8080, ModelProvider.LmStudio to 1234, ModelProvider.Vllm to 8000)) {
            val base = "http://127.0.0.1:$port"
            val url = "$base/v1/chat/completions"
            assertEquals(url, provider.defaultEndpoint)
            val client = ModelClient {
                HttpClient(MockEngine { request ->
                    assertEquals("$base/v1/models", request.url.toString())
                    assertEquals("Bearer local-key", request.headers["Authorization"])
                    respond("""{"data":[{"id":"Qwen 27B.gguf"},{"id":"Qwen 27B.gguf"},{"id":"bad\nid"},{"id":"bad,id"},{"id":"other"}]}""")
                }) { limits() }
            }
            try {
                for (address in listOf(base, "$base/", "$base/v1/", url)) {
                    val settings = ModelSettings(provider, endpoint = address)
                    assertEquals(listOf("Qwen 27B.gguf", "other"), client.models(settings, "local-key"))
                    val result = ask(settings.copy(model = "Qwen 27B.gguf", maxTokens = 1024), "") { request ->
                        assertEquals(url, request.url.toString())
                        assertNull(request.headers["Authorization"])
                        val body = Json.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject
                        assertEquals("Qwen 27B.gguf", body.getValue("model").jsonPrimitive.content)
                        assertEquals("1024", body.getValue("max_tokens").toString())
                        assertFalse("chat_template_kwargs" in body || "reasoning_effort" in body)
                        respond(chat)
                    }
                    assertEquals("yes", result)
                }
            } finally {
                client.close()
            }
        }
    }

    @Test
    fun localStreamsSkipReasoningAndUsageAndRequireCompletion() = runTest {
        for (provider in listOf(ModelProvider.LmStudio, ModelProvider.Vllm, ModelProvider.LlamaCpp)) {
            val settings = ModelSettings(provider, "openai/gpt-oss-20b", "https://local.example.org/proxy/v1", reasoning = "medium")
            val chunks = listOf(
                """{"choices":[{"delta":{"reasoning":"private","reasoning_content":"private"}}]}""",
                """{"choices":[{"delta":{"content":"ok"}}]}""",
                """{"choices":[{"delta":{},"finish_reason":"stop"}]}""",
                """{"choices":[],"usage":{"total_tokens":12}}""",
                "[DONE]"
            )
            val parts = mutableListOf<String>()
            val result = ask(settings, onDelta = { parts += it }) { request ->
                assertEquals("https://local.example.org/proxy/v1/chat/completions", request.url.toString())
                val body = Json.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject
                assertEquals("medium", body.getValue("reasoning_effort").jsonPrimitive.content)
                assertEquals("true", body.getValue("stream").toString())
                respond(chunks.joinToString("\n\n") { "data: $it" })
            }
            assertEquals("ok", result)
            assertEquals(listOf("ok"), parts)
            assertFailsWith<ModelException> {
                ask(settings, onDelta = {}) { respond("data: ${chunks[1]}\n\n") }
            }
            val lan = settings.copy(endpoint = "http://192.168.10.2:8000")
            lan.validate("")
            assertEquals(ModelError.Endpoint, assertFailsWith<ModelException> { lan.validate("key") }.error)
            for (endpoint in listOf("http://router.example.org", "http://127.0.0.1:0", "https://host/../v1", "http://localhost@evil.example")) {
                assertFailsWith<ModelException> { settings.copy(endpoint = endpoint).validate("") }
            }
        }
    }

    @Test
    fun compatibleServicesUseTheRightTokenLimitAndDeployment() = runTest {
        val azure = ModelSettings(ModelProvider.AzureOpenAi, "deployed", "https://test.openai.azure.com/openai/v1/chat/completions")
        for (provider in listOf(ModelProvider.OpenAiChat, ModelProvider.Compatible, ModelProvider.DeepSeek, ModelProvider.OpenRouter, ModelProvider.AzureOpenAi)) {
            val settings = if (provider == ModelProvider.AzureOpenAi) azure else ModelSettings(provider)
            val reply = ask(settings.copy(maxTokens = 512, temperature = 0.3)) { request ->
                assertEquals(settings.endpoint, request.url.toString())
                if (provider == ModelProvider.AzureOpenAi) {
                    assertEquals("fixture", request.headers["api-key"])
                    assertNull(request.headers["Authorization"])
                } else assertEquals("Bearer fixture", request.headers["Authorization"])
                val data = Json.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject
                val field = if (provider == ModelProvider.OpenAiChat || provider == ModelProvider.AzureOpenAi) "max_completion_tokens" else "max_tokens"
                assertEquals("512", data[field].toString())
                assertEquals("0.3", data["temperature"].toString())
                assertEquals(settings.model, data["model"]?.jsonPrimitive?.content)
                assertEquals(listOf("system", "user", "assistant", "user"), data.getValue("messages").jsonArray.map {
                    it.jsonObject.getValue("role").jsonPrimitive.content
                })
                respond(chat)
            }
            assertEquals("yes", reply)
        }
    }

    @Test
    fun aPlanStreamCanFailAfterTheFirstText() = runTest {
        val token = "a".repeat(4097)
        val failures = mapOf(
            "subscription_sharing_usage_limit_exceeded" to ModelError.PlanLimit,
            "subscription_sharing_usage_unavailable" to ModelError.PlanUnavailable,
        )
        for ((code, error) in failures) {
            val parts = mutableListOf<String>()
            val failed = assertFailsWith<ModelException> {
                ask(openAi, token, onDelta = { parts += it }) { request ->
                    assertEquals("Bearer $token", request.headers["Authorization"])
                    val body = Json.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject
                    assertEquals("false", body["store"].toString())
                    assertEquals("true", body["stream"].toString())
                    val delta = """{"type":"response.output_text.delta","delta":"start"}"""
                    val end = """{"type":"response.failed","response":{"status":"failed","error":{"code":"$code"}}}"""
                    respond("data: $delta\n\ndata: $end\n\n")
                }
            }
            assertEquals(error, failed.error)
        }
        assertFailsWith<ModelException> { openAi.validate("a".repeat(16_385)) }
    }

    @Test
    fun readsSseAndNdjsonAndDoesNotRepeatTheCompletedResponse() = runTest {
        val fixtures = mapOf(
            ModelProvider.OpenAi to listOf(
                """{"type":"response.output_text.delta","delta":"a"}""",
                """{"type":"response.output_text.delta","delta":"b"}""",
                """{"type":"response.completed","response":{"status":"completed","output":[{"type":"message","content":[{"type":"output_text","text":"ab"}]}]}}"""
            ),
            ModelProvider.Anthropic to listOf(
                """{"type":"content_block_delta","delta":{"type":"thinking_delta","thinking":"skip"}}""",
                """{"type":"content_block_delta","delta":{"type":"text_delta","text":"a"}}""",
                """{"type":"content_block_delta","delta":{"type":"text_delta","text":"b"}}""",
                """{"type":"message_stop"}"""
            ),
            ModelProvider.Gemini to listOf(
                """{"candidates":[{"content":{"parts":[{"text":"a"}]}}]}""",
                """{"candidates":[{"content":{"parts":[{"text":"b"}]},"finishReason":"STOP"}]}"""
            ),
            ModelProvider.Ollama to listOf(
                """{"message":{"content":"a"},"done":false}""",
                """{"message":{"content":"b"},"done":true}"""
            ),
            ModelProvider.Compatible to listOf(
                """{"choices":[{"delta":{"content":"a"}}]}""",
                """{"choices":[{"delta":{"content":"b"}}]}""",
                "[DONE]"
            )
        )
        for ((provider, chunks) in fixtures) {
            val parts = mutableListOf<String>()
            val answer = ask(ModelSettings(provider), onDelta = { parts += it }) { request ->
                if (provider == ModelProvider.Gemini) assertTrue(request.url.toString().endsWith(":streamGenerateContent?alt=sse"))
                if (provider == ModelProvider.Ollama) respond(chunks.joinToString("\n"))
                else respond(chunks.joinToString("\r\n\r\n") { ": comment\r\nevent: update\r\ndata: $it" })
            }
            assertEquals(listOf("a", "b"), parts)
            assertEquals("ab", answer)
        }
    }

    @Test
    fun keepsUtf8AcrossReadBoundariesAndAcceptsJsonFallback() = runTest {
        val prefix = """data: {"choices":[{"delta":{"content":""" + '"'
        val part = "a".repeat(8191 - prefix.length) + "Я"
        val body = prefix + part + "\"}}]}\n\ndata: [DONE]\n\n"
        assertEquals(part, ask(local, onDelta = {}) { respond(body) })
        val parts = mutableListOf<String>()
        val answer = ask(local, onDelta = { parts += it }) { respond(chat, headers = headersOf("Content-Type", "application/json")) }
        assertEquals("yes", answer)
        assertEquals(listOf("yes"), parts)
    }

    @Test
    fun refusesTruncatedResponsesErrorsAndRedirectsWithoutEchoingTheRequest() = runTest {
        var requests = 0
        val redirect = assertFailsWith<ModelException> {
            ask(openAi) {
                requests++
                respond("fixture", HttpStatusCode.TemporaryRedirect, headersOf("Location", "https://example.org/other"))
            }
        }
        assertEquals(1, requests)
        assertEquals(307, redirect.status)
        assertEquals(ModelError.Http, redirect.error)
        assertFalse("fixture" in redirect.toString())
        val network = assertFailsWith<ModelException> { ask(local) { error("fixture") } }
        assertEquals(ModelError.Network, network.error)
        assertNull(network.cause)
        assertFalse("fixture" in network.toString())
        val broken = listOf(
            "not JSON fixture",
            """{"status":"incomplete","output":[]}""",
            """{"error":{"message":"fixture"}}"""
        )
        for (text in broken) {
            val error = assertFailsWith<ModelException> { ask(openAi) { respond(text) } }
            assertEquals(ModelError.InvalidResponse, error.error)
            assertNull(error.cause)
            assertFalse("fixture" in error.toString())
        }
        val truncated = assertFailsWith<ModelException> {
            ask(local, onDelta = {}) { respond("""data: {"choices":[{"delta":{"content":"part"}}]}""") }
        }
        assertEquals(ModelError.InvalidResponse, truncated.error)
        val length = assertFailsWith<ModelException> { ask(local) { respond(chat.replace("stop", "length")) } }
        assertEquals(ModelError.InvalidResponse, length.error)
        val empty = assertFailsWith<ModelException> { ask(local) { respond(chat.replace("yes", "")) } }
        assertEquals(ModelError.Empty, empty.error)
    }

    @Test
    fun limitsBytesAndStopsInvalidRequestsBeforeOpeningTheConnection() = runTest {
        val message = ModelMessage(ModelRole.User, "Я".repeat(1024 * 1024))
        val large = assertFailsWith<ModelException> { ask(local, messages = listOf(message)) { error("request sent") } }
        assertEquals(ModelError.RequestTooLarge, large.error)
        val invalid = assertFailsWith<ModelException> { ask(local, messages = history.dropLast(1)) { error("request sent") } }
        assertEquals(ModelError.Parameters, invalid.error)
        val bigger = assertFailsWith<ModelException> { ask(local) { respond(chat, headers = headersOf("Content-Length", "8388609")) } }
        assertEquals(ModelError.ResponseTooLarge, bigger.error)
        val stream = assertFailsWith<ModelException> {
            ask(local, onDelta = {}) { respond("x".repeat(8 * 1024 * 1024 + 1)) }
        }
        assertEquals(ModelError.ResponseTooLarge, stream.error)
    }

    @Test
    fun closingBeforeFirstUseDoesNotCreateATransport() = runTest {
        val client = ModelClient { fail("unexpected initialization") }
        client.close()
        val closed = assertFailsWith<ModelException> { client.chat(local, "", "", history) }
        assertEquals(ModelError.Network, closed.error)
    }

    @Test
    fun partialToolInstructionsDoNotSurviveAProviderError() = runTest {
        val failures = mapOf(
            ModelProvider.OpenAi to """{"type":"response.incomplete"}""",
            ModelProvider.Anthropic to """{"type":"message_delta","delta":{"stop_reason":"max_tokens"}}""",
            ModelProvider.Gemini to """{"candidates":[{"finishReason":"MAX_TOKENS"}]}""",
            ModelProvider.Ollama to """{"message":{"content":"partial"},"done_reason":"length","done":true}""",
            ModelProvider.DeepSeek to """{"choices":[{"finish_reason":"length","delta":{"content":"partial"}}]}"""
        )
        for ((provider, line) in failures) {
            val failure = assertFailsWith<ModelException> {
                ask(ModelSettings(provider), onDelta = {}) {
                    respond(if (provider == ModelProvider.Ollama) line else "data: $line\n\n")
                }
            }
            assertEquals(ModelError.InvalidResponse, failure.error)
        }
    }

    @Test
    fun cancellationReachesTheTransport() = runTest {
        val started = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        val call = async {
            ask(local) {
                started.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    stopped.complete(Unit)
                }
            }
        }
        started.await()
        call.cancel()
        assertFailsWith<CancellationException> { call.await() }
        stopped.await()
    }
}

