package com.vasmarfas.networkhelm.ui.assistant

import com.vasmarfas.networkhelm.app.LockingStorage
import com.vasmarfas.networkhelm.app.PLAN_SECRETS
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.app.viaGateway
import com.vasmarfas.networkhelm.assistant.ModelClient
import com.vasmarfas.networkhelm.assistant.ModelError
import com.vasmarfas.networkhelm.assistant.ModelException
import com.vasmarfas.networkhelm.assistant.ModelMessage
import com.vasmarfas.networkhelm.assistant.ModelProvider
import com.vasmarfas.networkhelm.assistant.ModelSettings
import com.vasmarfas.networkhelm.sync.recordId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.util.UUID
import javax.net.ssl.HttpsURLConnection

internal actual fun chatPlan(services: Services): ChatPlan? = if (services.viaGateway) null else LocalChatPlan(services)

private const val TOKEN = "$OPENAI_ISSUER/api/accounts/oauth/token"
private const val REVOKE = "$OPENAI_ISSUER/api/accounts/oauth/revoke"
private const val JWKS = "$OPENAI_ISSUER/.well-known/jwks.json"
private val sessions = Mutex()

@Serializable
private class Registration(
    val client: String,
    val subject: String,
    val label: String,
    val access: String = "",
    val refresh: String = "",
    val identity: String = "",
    val scope: String = "",
    val expires: Long = 0,
) {
    val allowed get() = "chatgpt.tokens.use.direct" in scope.split(' ')
    fun account() = if (access.isEmpty()) null else PlanAccount(label, allowed)
}

private class InvalidGrant : Exception()

internal suspend fun planResponse(status: Int, refresh: Boolean, body: InputStream?): JsonObject {
    val bytes = ByteArrayOutputStream()
    body.use { input ->
        if (input == null || status != 200 && !(refresh && status == 400)) throw ModelException(ModelError.Http, status)
        val buffer = ByteArray(8192)
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = input.read(buffer)
            if (count < 0) break
            require(bytes.size() + count <= 2 * 1024 * 1024)
            bytes.write(buffer, 0, count)
        }
    }
    val reply = try {
        Json.parseToJsonElement(bytes.toByteArray().decodeToString()).jsonObject
    } catch (e: IllegalArgumentException) {
        if (status != 200) throw ModelException(ModelError.Http, status)
        throw ModelException(ModelError.InvalidResponse)
    }
    if (status == 200) return reply
    if (reply["error"] == JsonPrimitive("invalid_grant")) throw InvalidGrant()
    throw ModelException(ModelError.Http, status)
}

private suspend fun request(url: String, data: Map<String, String>, bearer: String): JsonObject = withContext(Dispatchers.IO) {
    val http = URI(url).toURL().openConnection() as HttpsURLConnection
    try {
        http.instanceFollowRedirects = false
        http.useCaches = false
        http.connectTimeout = 12_000
        http.readTimeout = 20_000
        http.setRequestProperty("Accept", "application/json")
        if (bearer.isNotEmpty()) http.setRequestProperty("Authorization", "Bearer $bearer")
        if (data.isNotEmpty()) {
            http.requestMethod = "POST"
            http.doOutput = true
            http.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            val body = data.form().toByteArray()
            http.setFixedLengthStreamingMode(body.size)
            http.outputStream.use { it.write(body) }
        }
        val status = http.responseCode
        if (status == 200 && url == REVOKE) {
            if (http.inputStream.use { it.read() } != -1) throw ModelException(ModelError.InvalidResponse)
            return@withContext JsonObject(emptyMap())
        }
        val refresh = url == TOKEN && data["grant_type"] == "refresh_token"
        planResponse(status, refresh, if (status == 200) http.inputStream else http.errorStream)
    } catch (e: IOException) {
        throw ModelException(ModelError.Network)
    } finally {
        http.disconnect()
    }
}

internal class LocalChatPlan(
    private val services: Services,
    private val send: suspend (String, Map<String, String>, String) -> JsonObject = ::request,
    private val now: () -> Long = { System.currentTimeMillis() / 1000 },
) : ChatPlan {
    private val secrets = services.secrets
    private fun key(id: String) = PLAN_SECRETS + recordId("registration", id)

    private suspend fun <T> locked(action: suspend () -> T): T = sessions.withLock {
        val storage = services.storage
        if (storage is LockingStorage) storage.exclusive("assistant-accounts", action) else action()
    }

    private suspend fun read(id: String) = secrets.get(key(id))?.let { Json.decodeFromString<Registration>(it) }

    override suspend fun account(id: String) = locked {
        read(id)?.takeIf { it.expires > now() || it.refresh.isNotEmpty() }?.account()
    }

    override suspend fun login(id: String, message: String, open: (String) -> Unit): PlanAccount {
        val profiles = ProfileStore(services)
        check(profiles.load().find(id)?.direct == true)
        val (host, saved) = locked {
            val name = PLAN_SECRETS + "host"
            val host = secrets.get(name) ?: ("urn:uuid:" + UUID.randomUUID()).also { secrets.put(name, it) }
            host to secrets.get(key(id))
        }
        val previous = saved?.let { Json.decodeFromString<Registration>(it) }
        val attempt = PlanLogin(host, previous?.client.orEmpty())
        val fields = attempt.receive(message, open)
        return profiles.whileCurrent {
            locked {
                check(saved == secrets.get(key(id)))
                val grant = redeem(fields, previous, attempt.nonce)
                secrets.put(key(id), Json.encodeToString(grant))
                requireNotNull(grant.account())
            }
        }
    }

    private suspend fun redeem(fields: Map<String, String>, old: Registration?, nonce: String?): Registration {
        val client = fields.getValue("client_id")
        val response = send(TOKEN, fields, "")
        val access = response.claim("access_token")
        require(access.isNotBlank() && response.claim("token_type").equals("Bearer", true))
        val ttl = response.getValue("expires_in").jsonPrimitive.content.toLong()
        require(ttl in 1..31536000)
        val token = response.claim("id_token")
        val claims = if (nonce != null || token.isNotEmpty()) {
            validateIdentity(token, send(JWKS, emptyMap(), ""), client, nonce, now())
        } else null
        val subject = claims?.claim("sub") ?: requireNotNull(old).subject
        require(old == null || old.subject == subject && old.client == client)
        val label = claims?.claim("email").orEmpty().ifBlank { old?.label ?: client.takeLast(8) }
        val scope = if ("scope" in response || nonce != null) response.claim("scope") else old?.scope.orEmpty()
        val refresh = response.claim("refresh_token").ifBlank { if (nonce == null) old?.refresh.orEmpty() else "" }
        return Registration(client, subject, label, access, refresh, token.ifBlank { old?.identity.orEmpty() }, scope, now() + ttl)
    }

    private suspend fun access(id: String): String = locked {
        val old = read(id)
        if (old == null || old.access.isEmpty() || !old.allowed) throw ChatGptException(ChatGptStatus.SignedOut)
        if (old.expires > now() + 60 || old.refresh.isEmpty() && old.expires > now()) return@locked old.access
        if (old.refresh.isEmpty()) throw ChatGptException(ChatGptStatus.SignedOut)
        val fields = mapOf(
            "grant_type" to "refresh_token", "client_id" to old.client,
            "refresh_token" to old.refresh, "resource" to PLAN_RESOURCE,
        )
        withContext(NonCancellable) {
            val grant = try {
                redeem(fields, old, null)
            } catch (e: InvalidGrant) {
                clearTokens(id, old)
                throw ChatGptException(ChatGptStatus.SignedOut)
            }
            secrets.put(key(id), Json.encodeToString(grant))
            if (!grant.allowed) throw ChatGptException(ChatGptStatus.SignedOut)
            grant.access
        }
    }

    private suspend fun clearTokens(id: String, old: Registration) {
        secrets.put(key(id), Json.encodeToString(Registration(old.client, old.subject, old.label)))
    }

    override suspend fun logout(id: String): Boolean = locked {
        val old = read(id) ?: return@locked true
        var revoked = old.refresh.isEmpty() && (old.access.isEmpty() || old.expires <= now())
        try {
            if (old.refresh.isNotEmpty()) {
                val fields = mapOf("token" to old.refresh, "token_type_hint" to "refresh_token", "client_id" to old.client)
                for (attempt in 0..1) {
                    try {
                        revoked = send(REVOKE, fields, "").isEmpty()
                        break
                    } catch (e: ModelException) {
                        if (attempt == 1 || e.status?.let { it < 500 } == true) break
                        delay(750)
                    }
                }
            }
        } finally {
            withContext(NonCancellable) {
                clearTokens(id, old)
            }
        }
        revoked
    }

    override suspend fun forget(id: String) {
        locked {
            val stored = read(id)
            check(stored == null || stored.refresh.isEmpty() && (stored.access.isEmpty() || stored.expires <= now()))
            secrets.delete(key(id))
        }
    }

    override suspend fun models(id: String): List<PlanModel> {
        val response = send("$PLAN_RESOURCE/models", emptyMap(), access(id))
        return response.getValue("models").jsonArray.mapNotNull {
            val model = it.jsonObject
            val slug = model.claim("slug")
            if (model.claim("visibility") == "list" && slug.isNotBlank()) PlanModel(slug, model.claim("display_name").ifBlank { slug })
            else null
        }
    }

    override suspend fun ask(profile: Profile, system: String, messages: List<ModelMessage>, receive: (String) -> Unit): String {
        val slug = profile.settings.model.ifBlank {
            models(profile.id).firstOrNull()?.slug ?: throw ChatGptException(ChatGptStatus.Failed)
        }
        val settings = ModelSettings(ModelProvider.OpenAi, slug, reasoning = profile.settings.reasoning)
        val token = access(profile.id)
        currentCoroutineContext().ensureActive()
        val client = ModelClient()
        return try {
            client.chat(settings, token, system, messages, receive)
        } finally {
            client.close()
        }
    }
}
