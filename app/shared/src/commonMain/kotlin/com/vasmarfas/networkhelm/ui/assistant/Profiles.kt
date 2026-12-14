package com.vasmarfas.networkhelm.ui.assistant

import com.vasmarfas.networkhelm.app.LockingStorage
import com.vasmarfas.networkhelm.app.MODEL_PROFILES
import com.vasmarfas.networkhelm.app.MemorySecrets
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.app.viaGateway
import com.vasmarfas.networkhelm.assistant.ModelProvider
import com.vasmarfas.networkhelm.assistant.ModelSettings
import com.vasmarfas.networkhelm.sync.recordId
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlin.random.Random
import kotlin.time.Clock

@Serializable
internal class Profile(
    val id: String,
    val name: String,
    val settings: ModelSettings,
    val key: String,
    val instructions: String = "",
    val subscription: Boolean = false,
    val stream: Boolean = true,
    val direct: Boolean = false,
    val models: List<PlanModel> = if (settings.model.isBlank()) emptyList() else listOf(PlanModel(settings.model, settings.model)),
)

internal fun profileId() = recordId(Clock.System.now().toString(), Random.nextLong().toString())

@Serializable
internal data class Profiles(
    val entries: List<Profile> = emptyList(),
    val selected: String? = null,
    val magi: List<String> = emptyList(),
    val authGeneration: String = "",
    val authRevisions: Map<String, String> = emptyMap(),
) {
    fun find(id: String?) = entries.firstOrNull { it.id == id }

    fun renewAuth(id: String) = copy(authRevisions = authRevisions + (id to profileId()))

    fun save(profile: Profile): Profiles {
        require(profile.name.isNotBlank() && entries.none { it.id != profile.id && it.name.equals(profile.name, true) })
        require(profile.name.length <= 64 && profile.instructions.length <= 4096 && profile.key.length <= 4096)
        require(profile.models.size <= 2048 && profile.models.distinctBy { it.slug }.size == profile.models.size)
        if (!profile.subscription) profile.settings.validate(profile.key)
        for (model in profile.models) {
            if (profile.subscription) require(model.slug.length in 1..128 && model.slug.all { it.isLetterOrDigit() || it in ".-_" })
            else profile.settings.copy(model = model.slug).validateModel()
        }
        val next = if (find(profile.id) == null) entries + profile else entries.map { if (it.id == profile.id) profile else it }
        return copy(entries = next, selected = profile.id, magi = (magi + next.map { it.id }).distinct().take(3))
    }

    fun remove(id: String): Profiles {
        val next = entries.filterNot { it.id == id }
        return copy(entries = next, selected = selected?.takeUnless { it == id } ?: next.firstOrNull()?.id,
            magi = (magi.filterNot { it == id } + next.map { it.id }).distinct().take(3), authRevisions = authRevisions - id)
    }
}

@Serializable
private class Connection(
    val id: String,
    val name: String,
    val provider: ModelProvider,
    val endpoint: String,
    val key: String,
    val subscription: Boolean,
    val direct: Boolean,
    val models: List<PlanModel>,
)

@Serializable
internal class Generation(
    val instructions: String = "",
    val stream: Boolean = true,
    val maxTokens: Int? = null,
    val temperature: Double? = null,
    val topP: Double? = null,
)

internal fun Profile.generation() = Generation(instructions, stream, settings.maxTokens, settings.temperature, settings.topP)

@Serializable
private class Connections(
    val entries: List<Connection>,
    val defaults: Map<String, Generation>,
    val selected: String?,
    val magi: List<String>,
    val authGeneration: String = "",
    val authRevisions: Map<String, String> = emptyMap(),
)

private val profileLock = Mutex()

internal class ProfileStore(private val services: Services) {
    val ephemeral = services.viaGateway
    private val secrets = if (ephemeral) MemorySecrets() else services.secrets
    private val format = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private var revision: String? = null

    private fun read(text: String): Profiles {
        val data = format.parseToJsonElement(text).jsonObject
        if ("defaults" !in data) return format.decodeFromJsonElement<Profiles>(data)
        val file = format.decodeFromJsonElement<Connections>(data)
        val entries = file.entries.map { account ->
            val options = file.defaults[account.id] ?: Generation()
            val settings = ModelSettings(
                account.provider, account.models.firstOrNull()?.slug.orEmpty(), account.endpoint,
                options.maxTokens, options.temperature, options.topP,
            )
            Profile(account.id, account.name, settings, account.key, options.instructions, account.subscription, options.stream, account.direct, account.models)
        }
        return Profiles(entries, file.selected, file.magi, file.authGeneration, file.authRevisions)
    }

    suspend fun current() = profileLock.withLock { secrets.get(MODEL_PROFILES) == revision }

    suspend fun load(): Profiles = profileLock.withLock {
        val text = secrets.get(MODEL_PROFILES)
        val profiles = text?.let(::read) ?: Profiles()
        revision = text
        profiles
    }

    suspend fun <T> whileCurrent(action: suspend () -> T): T = profileLock.withLock {
        val storage = services.storage
        val run: suspend () -> T = {
            check(secrets.get(MODEL_PROFILES) == revision)
            action()
        }
        if (storage is LockingStorage) storage.exclusive(MODEL_PROFILES, run) else run()
    }

    suspend fun save(profiles: Profiles, plan: ChatPlan? = null) = whileCurrent {
        val accounts = profiles.entries.map {
            Connection(it.id, it.name, it.settings.provider, it.settings.endpoint, it.key, it.subscription, it.direct, it.models)
        }
        val defaults = profiles.entries.filter {
            it.instructions.isNotEmpty() || !it.stream || it.settings.maxTokens != null || it.settings.temperature != null || it.settings.topP != null
        }.associate { it.id to it.generation() }
        val text = format.encodeToString(Connections(accounts, defaults, profiles.selected, profiles.magi, profiles.authGeneration, profiles.authRevisions))
        if (plan != null) {
            val previous = revision?.let(::read)
            for (p in previous?.entries.orEmpty()) {
                if (p.direct && profiles.find(p.id) == null) plan.forget(p.id)
            }
        }
        if (profiles.entries.isEmpty()) secrets.delete(MODEL_PROFILES) else secrets.put(MODEL_PROFILES, text)
        revision = text.takeIf { profiles.entries.isNotEmpty() }
    }
}
