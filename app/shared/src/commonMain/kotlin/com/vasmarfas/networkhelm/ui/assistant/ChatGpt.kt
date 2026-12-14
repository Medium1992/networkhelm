package com.vasmarfas.networkhelm.ui.assistant

import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.assistant.ModelMessage
import kotlinx.serialization.Serializable

@Serializable
internal data class PlanModel(val slug: String, val name: String, val efforts: List<String>? = null)
internal data class PlanAccount(val label: String, val allowed: Boolean)

internal interface ChatPlan {
    suspend fun account(id: String): PlanAccount?
    suspend fun login(id: String, message: String, open: (String) -> Unit): PlanAccount
    suspend fun logout(id: String): Boolean
    suspend fun forget(id: String)
    suspend fun models(id: String): List<PlanModel>
    suspend fun ask(profile: Profile, system: String, messages: List<ModelMessage>, receive: (String) -> Unit): String
}

internal expect fun chatPlan(services: Services): ChatPlan?

internal enum class ChatGptStatus { Unsupported, MissingCli, SignedOut, SignedIn, Unsafe, Failed }

internal class ChatGptException(val status: ChatGptStatus) : Exception()

internal expect val supportsCodex: Boolean
internal expect suspend fun chatGptStatus(profileId: String?): ChatGptStatus
internal expect suspend fun chatGptLogin(profileId: String, onUrl: (String) -> Unit): ChatGptStatus
internal expect suspend fun chatGptLogout(profileId: String): ChatGptStatus
internal expect suspend fun chatGptModels(profileId: String): List<PlanModel>
internal expect suspend fun chatGptAsk(profileId: String, prompt: String, model: String? = null, reasoning: String? = null): String
