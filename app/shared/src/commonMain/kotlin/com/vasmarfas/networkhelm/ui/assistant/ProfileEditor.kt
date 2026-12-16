package com.vasmarfas.networkhelm.ui.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.assistant.ModelClient
import com.vasmarfas.networkhelm.assistant.ModelError
import com.vasmarfas.networkhelm.assistant.ModelException
import com.vasmarfas.networkhelm.assistant.ModelProvider
import com.vasmarfas.networkhelm.assistant.ModelSettings
import com.vasmarfas.networkhelm.ui.fleet.HintLine
import com.vasmarfas.networkhelm.ui.fleet.Panel
import com.vasmarfas.networkhelm.ui.kit.Button
import com.vasmarfas.networkhelm.ui.kit.Labeled
import com.vasmarfas.networkhelm.ui.kit.SecretField
import com.vasmarfas.networkhelm.ui.kit.Select
import com.vasmarfas.networkhelm.ui.kit.TextField
import com.vasmarfas.networkhelm.ui.theme.Theme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.assistant_account_failed
import networkhelm.app.shared.generated.resources.assistant_account_hint
import networkhelm.app.shared.generated.resources.assistant_add
import networkhelm.app.shared.generated.resources.assistant_api_models_failed
import networkhelm.app.shared.generated.resources.assistant_azure
import networkhelm.app.shared.generated.resources.assistant_bad_key
import networkhelm.app.shared.generated.resources.assistant_bad_url
import networkhelm.app.shared.generated.resources.assistant_catalog
import networkhelm.app.shared.generated.resources.assistant_catalog_hint
import networkhelm.app.shared.generated.resources.assistant_chatgpt
import networkhelm.app.shared.generated.resources.assistant_cli
import networkhelm.app.shared.generated.resources.assistant_codex
import networkhelm.app.shared.generated.resources.assistant_compatible
import networkhelm.app.shared.generated.resources.assistant_completions
import networkhelm.app.shared.generated.resources.assistant_default
import networkhelm.app.shared.generated.resources.assistant_delete_ask
import networkhelm.app.shared.generated.resources.assistant_delete_cli
import networkhelm.app.shared.generated.resources.assistant_delete_profile
import networkhelm.app.shared.generated.resources.assistant_desktop
import networkhelm.app.shared.generated.resources.assistant_edit
import networkhelm.app.shared.generated.resources.assistant_endpoint
import networkhelm.app.shared.generated.resources.assistant_ephemeral
import networkhelm.app.shared.generated.resources.assistant_invalid
import networkhelm.app.shared.generated.resources.assistant_key
import networkhelm.app.shared.generated.resources.assistant_key_hint
import networkhelm.app.shared.generated.resources.assistant_llama
import networkhelm.app.shared.generated.resources.assistant_llama_hint
import networkhelm.app.shared.generated.resources.assistant_lm_studio
import networkhelm.app.shared.generated.resources.assistant_lm_studio_hint
import networkhelm.app.shared.generated.resources.assistant_login
import networkhelm.app.shared.generated.resources.assistant_logout
import networkhelm.app.shared.generated.resources.assistant_models
import networkhelm.app.shared.generated.resources.assistant_models_failed
import networkhelm.app.shared.generated.resources.assistant_name
import networkhelm.app.shared.generated.resources.assistant_plan_back
import networkhelm.app.shared.generated.resources.assistant_plan_hint
import networkhelm.app.shared.generated.resources.assistant_plan_missing
import networkhelm.app.shared.generated.resources.assistant_plan_revoke
import networkhelm.app.shared.generated.resources.assistant_replace
import networkhelm.app.shared.generated.resources.assistant_responses
import networkhelm.app.shared.generated.resources.assistant_signed
import networkhelm.app.shared.generated.resources.assistant_signed_out
import networkhelm.app.shared.generated.resources.assistant_unsafe
import networkhelm.app.shared.generated.resources.assistant_vllm
import networkhelm.app.shared.generated.resources.assistant_vllm_hint
import networkhelm.app.shared.generated.resources.fleet_cancel
import networkhelm.app.shared.generated.resources.fleet_delete
import networkhelm.app.shared.generated.resources.fleet_reading
import networkhelm.app.shared.generated.resources.fleet_save
import org.jetbrains.compose.resources.stringResource

internal data class Method(val provider: ModelProvider?, val cli: Boolean = false)

internal class ProfileDraft(existing: Profile?) {
    val id = existing?.id ?: profileId()
    val start = existing?.settings ?: ModelSettings(ModelProvider.OpenAi)
    val name = TextFieldState(existing?.name.orEmpty())
    val endpoint = TextFieldState(start.endpoint)
    val model = TextFieldState(existing?.models?.joinToString(", ") { it.slug } ?: start.model)
    var method by mutableStateOf(if (existing?.subscription == true) Method(null, !existing.direct) else Method(start.provider))
    var catalog by mutableStateOf(existing?.models.orEmpty())
    var replace by mutableStateOf(false)
    private var keyFor: Pair<ModelProvider?, String>? = null
    private var key = TextFieldState()

    fun token(provider: ModelProvider?, address: String): TextFieldState {
        val target = provider to address
        if (keyFor != target) {
            keyFor = target
            key = TextFieldState()
        }
        return key
    }
}

@Composable
internal fun ProfileEditor(assistant: Assistant, existing: Profile?, saved: (String) -> Unit, done: () -> Unit) {
    val scope = rememberCoroutineScope()
    val draft = remember(existing) { assistant.profileDraft ?: ProfileDraft(existing).also { assistant.profileDraft = it } }
    val id = draft.id
    val start = draft.start
    val name = draft.name
    val plan = assistant.plan
    val methods = remember(plan) {
        buildList {
            if (plan != null) add(Method(null))
            addAll(ModelProvider.entries.map { Method(it) })
            if (supportsCodex) add(Method(null, cli = true))
        }
    }
    var method by draft::method
    val provider = method.provider
    val direct = provider == null && !method.cli
    val endpoint = draft.endpoint
    val model = draft.model
    val address = endpoint.text.toString().trim()
    val token = draft.token(provider, address)
    val uri = LocalUriHandler.current
    var error by remember { mutableStateOf<ModelError?>(null) }
    var remove by remember { mutableStateOf(false) }
    var replace by draft::replace
    var working by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<ChatGptStatus?>(null) }
    var auth by remember { mutableStateOf<Job?>(null) }
    var account by remember { mutableStateOf<PlanAccount?>(null) }
    var catalog by draft::catalog
    var catalogFailed by remember(provider, address) { mutableStateOf(false) }
    var revoked by remember { mutableStateOf(true) }
    val back = stringResource(Res.string.assistant_plan_back)
    val oldKey = !replace && existing != null && !existing.subscription && provider == start.provider && address == start.endpoint
    val hasKey = oldKey && existing.key.isNotEmpty()
    val subscription = provider == null
    val busy = working || auth != null
    suspend fun refreshStatus(): ChatGptStatus = try {
        when {
            !direct -> chatGptStatus(existing?.id)
            plan == null -> ChatGptStatus.Unsupported
            else -> {
                account = existing?.let { plan.account(it.id) }
                if (account == null) ChatGptStatus.SignedOut else ChatGptStatus.SignedIn
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        account = null
        ChatGptStatus.Failed
    }
    LaunchedEffect(method) {
        if (subscription) status = refreshStatus()
    }
    suspend fun refreshCatalog() {
        error = null
        val entries = try {
            when {
                method.cli -> chatGptModels(id)
                provider == null -> requireNotNull(plan).models(id)
                else -> {
                    val key = if (hasKey) existing.key else token.text.toString().trim()
                    val client = ModelClient()
                    try {
                        val ids = withTimeoutOrNull(25_000) {
                            client.models(ModelSettings(provider, endpoint = address), key)
                        }.orEmpty()
                        val current = model.text.toString().substringBefore(',').substringBefore('\n').trim()
                        ids.sortedBy { it != current }.map { PlanModel(it, it) }
                    } finally {
                        client.close()
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ChatGptException) {
            if (e.status == ChatGptStatus.SignedOut) status = refreshStatus()
            emptyList()
        } catch (e: ModelException) {
            if (e.error == ModelError.Key || e.error == ModelError.Endpoint) error = e.error
            emptyList()
        } catch (e: Exception) {
            emptyList()
        }
        catalogFailed = entries.isEmpty()
        if (entries.isNotEmpty()) {
            catalog = entries.distinctBy { it.slug }
            model.setTextAndPlaceCursorAtEnd(catalog.joinToString(", ") { it.slug })
        }
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(if (existing == null) Res.string.assistant_add else Res.string.assistant_edit), style = Theme.type.strong)
        Panel {
            Labeled(stringResource(Res.string.assistant_name)) {
                TextField(name, Modifier.fillMaxWidth().testTag("assistant-name"), enabled = !busy)
            }
            if (existing == null) {
                Select(method, methods, { if (it.cli) stringResource(Res.string.assistant_codex) else it.provider.label() }, {
                    if (it != method && !busy) {
                        method = it
                        error = null
                        endpoint.setTextAndPlaceCursorAtEnd(it.provider?.defaultEndpoint.orEmpty())
                        model.setTextAndPlaceCursorAtEnd(it.provider?.defaultModel.orEmpty())
                        catalog = emptyList()
                        catalogFailed = false
                        status = null
                    }
                }, Modifier.fillMaxWidth().testTag("assistant-provider"))
            } else Text(if (method.cli) stringResource(Res.string.assistant_codex) else provider.label(), style = Theme.type.strong)
            if (!direct) {
                Labeled(stringResource(Res.string.assistant_catalog)) {
                    TextField(model, Modifier.fillMaxWidth().heightIn(max = 112.dp).testTag("assistant-model"), enabled = !busy, mono = true,
                        placeholder = if (subscription) stringResource(Res.string.assistant_default) else null, wrap = true)
                }
                val hint = when (provider) {
                    ModelProvider.LlamaCpp -> Res.string.assistant_llama_hint
                    ModelProvider.LmStudio -> Res.string.assistant_lm_studio_hint
                    ModelProvider.Vllm -> Res.string.assistant_vllm_hint
                    else -> Res.string.assistant_catalog_hint
                }
                HintLine(stringResource(hint))
            }
            if (!subscription) {
                Labeled(stringResource(Res.string.assistant_endpoint)) {
                    TextField(endpoint, Modifier.fillMaxWidth().testTag("assistant-endpoint"), enabled = !busy, mono = true)
                }
                Labeled(stringResource(Res.string.assistant_key)) {
                    if (hasKey) Button(stringResource(Res.string.assistant_replace), { replace = true }, enabled = !busy)
                    else SecretField(token, Modifier.fillMaxWidth().testTag("assistant-key"), enabled = !busy)
                }
                HintLine(stringResource(if (assistant.store.ephemeral) Res.string.assistant_ephemeral else Res.string.assistant_key_hint))
            } else {
                HintLine(stringResource(if (direct) Res.string.assistant_plan_hint else Res.string.assistant_account_hint))
                account?.let {
                    Text(it.label, style = Theme.type.strong)
                    if (!it.allowed) HintLine(stringResource(Res.string.assistant_plan_missing))
                }
                if (!revoked) HintLine(stringResource(Res.string.assistant_plan_revoke))
                Text(stringResource(when (status) {
                    ChatGptStatus.SignedIn -> Res.string.assistant_signed
                    ChatGptStatus.SignedOut -> Res.string.assistant_signed_out
                    ChatGptStatus.MissingCli -> Res.string.assistant_cli
                    ChatGptStatus.Unsupported -> Res.string.assistant_desktop
                    ChatGptStatus.Unsafe -> Res.string.assistant_unsafe
                    ChatGptStatus.Failed -> Res.string.assistant_account_failed
                    null -> Res.string.fleet_reading
                }), style = Theme.type.small)
                if (existing != null) {
                    if (status != null && status != ChatGptStatus.Unsupported && status != ChatGptStatus.MissingCli) {
                        val signedIn = status == ChatGptStatus.SignedIn
                        if (auth != null) {
                            if (signedIn) HintLine(stringResource(Res.string.fleet_reading))
                            else Button(stringResource(Res.string.fleet_cancel), { auth?.cancel() })
                        } else Button(stringResource(if (signedIn) Res.string.assistant_logout else Res.string.assistant_login), {
                            auth = scope.launch(start = CoroutineStart.LAZY) {
                                try {
                                    if (!assistant.update(assistant.profiles.renewAuth(id))) return@launch
                                    if (direct && plan != null) {
                                        if (signedIn) {
                                            revoked = plan.logout(id)
                                            account = null
                                            status = ChatGptStatus.SignedOut
                                        } else {
                                            account = plan.login(id, back) { url -> uri.openUri(url) }
                                            status = ChatGptStatus.SignedIn
                                            revoked = true
                                        }
                                    } else {
                                        status = if (signedIn) chatGptLogout(id) else chatGptLogin(id) { url -> uri.openUri(url) }
                                    }
                                    if (direct) {
                                        catalog = emptyList()
                                        model.setTextAndPlaceCursorAtEnd("")
                                        catalogFailed = false
                                    }
                                    if (status == ChatGptStatus.SignedIn && (method.cli || account?.allowed == true)) refreshCatalog()
                                    if (catalog != existing.models) {
                                        val updated = Profile(
                                            id, existing.name, existing.settings.copy(model = catalog.firstOrNull()?.slug.orEmpty()),
                                            existing.key, existing.instructions, true, existing.stream, direct, catalog,
                                        )
                                        assistant.update(assistant.profiles.save(updated))
                                    }
                                } catch (e: TimeoutCancellationException) {
                                    status = ChatGptStatus.Failed
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    status = ChatGptStatus.Failed
                                } finally {
                                    auth = null
                                }
                            }
                            auth?.start()
                        }, Modifier.testTag("assistant-auth"), enabled = !busy)
                    }
                }
            }
            if (provider != null && provider != ModelProvider.AzureOpenAi ||
                status == ChatGptStatus.SignedIn && (method.cli || account?.allowed == true)
            ) {
                if (direct && catalog.isNotEmpty()) {
                    Text(stringResource(Res.string.assistant_catalog), style = Theme.type.strong)
                    HintLine(catalog.joinToString(", ") { it.name })
                }
                if (catalogFailed && error == null) HintLine(stringResource(if (subscription) Res.string.assistant_models_failed else Res.string.assistant_api_models_failed))
                Button(stringResource(if (working) Res.string.fleet_reading else Res.string.assistant_models), {
                    working = true
                    scope.launch {
                        try {
                            refreshCatalog()
                        } finally {
                            working = false
                        }
                    }
                }, Modifier.testTag("assistant-load-models"), enabled = !busy)
            }
        }
        val issue = error
        if (issue != null) Text(stringResource(when (issue) {
            ModelError.Key -> Res.string.assistant_bad_key
            ModelError.Endpoint -> Res.string.assistant_bad_url
            else -> Res.string.assistant_invalid
        }), color = Theme.palette.danger)
        if (remove) HintLine(stringResource(when {
            method.cli && status == ChatGptStatus.MissingCli -> Res.string.assistant_delete_cli
            subscription -> Res.string.assistant_delete_profile
            else -> Res.string.assistant_delete_ask
        }))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!remove) Button(stringResource(Res.string.fleet_save), {
                working = true
                scope.launch {
                    try {
                        val key = if (hasKey) existing.key else token.text.toString().trim()
                        val known = catalog.associateBy { it.slug }
                        val models = if (direct) catalog else model.text.toString().split(',', '\n')
                            .map { it.trim() }.filter { it.isNotEmpty() }.distinct().map { slug ->
                                known[slug] ?: PlanModel(slug, slug)
                            }
                        if (!subscription) require(models.isNotEmpty())
                        val settings = start.copy(
                            provider = provider ?: ModelProvider.OpenAi, model = models.firstOrNull()?.slug.orEmpty(), endpoint = address,
                        )
                        val profile = Profile(
                            id, name.text.toString().trim(), settings, key, existing?.instructions.orEmpty(),
                            subscription, existing?.stream ?: true, direct, models,
                        )
                        if (assistant.update(assistant.profiles.save(profile))) {
                            if (subscription && existing == null) saved(id) else done()
                        }
                    } catch (e: ModelException) {
                        error = e.error
                    } catch (e: IllegalArgumentException) {
                        error = ModelError.Parameters
                    } finally {
                        working = false
                    }
                }
            }, Modifier.testTag("assistant-save"), enabled = !busy && (!subscription || existing != null || status == ChatGptStatus.SignedOut), primary = true)
            Button(stringResource(Res.string.fleet_cancel), { if (remove) remove = false else done() }, enabled = !busy)
            if (existing != null) Button(stringResource(Res.string.fleet_delete), {
                if (!remove) remove = true
                else {
                    working = true
                    scope.launch {
                        try {
                            if (assistant.update(assistant.profiles.remove(id))) done()
                        } finally {
                            working = false
                        }
                    }
                }
            }, enabled = !busy && (!subscription || status == ChatGptStatus.SignedOut || method.cli && status == ChatGptStatus.MissingCli), danger = remove)
        }
    }
}

@Composable
internal fun ModelProvider?.label(): String = when (this) {
    ModelProvider.OpenAi -> stringResource(Res.string.assistant_responses)
    ModelProvider.OpenAiChat -> stringResource(Res.string.assistant_completions)
    ModelProvider.AzureOpenAi -> stringResource(Res.string.assistant_azure)
    ModelProvider.Compatible -> stringResource(Res.string.assistant_compatible)
    ModelProvider.LlamaCpp -> stringResource(Res.string.assistant_llama)
    ModelProvider.LmStudio -> stringResource(Res.string.assistant_lm_studio)
    ModelProvider.Vllm -> stringResource(Res.string.assistant_vllm)
    null -> stringResource(Res.string.assistant_chatgpt)
    else -> name
}
