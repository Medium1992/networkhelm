package com.vasmarfas.networkhelm.ui.assistant

import com.vasmarfas.networkhelm.app.Services

internal actual fun chatPlan(services: Services): ChatPlan? = null

internal actual val supportsCodex = false

internal actual suspend fun chatGptStatus(profileId: String?) = ChatGptStatus.Unsupported
internal actual suspend fun chatGptLogin(profileId: String, onUrl: (String) -> Unit) = ChatGptStatus.Unsupported
internal actual suspend fun chatGptLogout(profileId: String) = ChatGptStatus.Unsupported
internal actual suspend fun chatGptModels(profileId: String): List<PlanModel> = throw ChatGptException(ChatGptStatus.Unsupported)
internal actual suspend fun chatGptAsk(profileId: String, prompt: String, model: String?, reasoning: String?): String = throw ChatGptException(ChatGptStatus.Unsupported)
