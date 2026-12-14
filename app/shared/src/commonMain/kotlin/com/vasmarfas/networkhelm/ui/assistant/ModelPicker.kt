package com.vasmarfas.networkhelm.ui.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.SlidersHorizontal
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.assistant.ModelException
import com.vasmarfas.networkhelm.ui.fleet.HintLine
import com.vasmarfas.networkhelm.ui.fleet.Option
import com.vasmarfas.networkhelm.ui.kit.Button
import com.vasmarfas.networkhelm.ui.kit.IconButton
import com.vasmarfas.networkhelm.ui.kit.Labeled
import com.vasmarfas.networkhelm.ui.kit.Select
import com.vasmarfas.networkhelm.ui.kit.TextField
import com.vasmarfas.networkhelm.ui.theme.Theme
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.assistant_apply_settings
import networkhelm.app.shared.generated.resources.assistant_bad_options
import networkhelm.app.shared.generated.resources.assistant_default
import networkhelm.app.shared.generated.resources.assistant_defaults
import networkhelm.app.shared.generated.resources.assistant_effort
import networkhelm.app.shared.generated.resources.assistant_effort_auto
import networkhelm.app.shared.generated.resources.assistant_effort_hint
import networkhelm.app.shared.generated.resources.assistant_effort_off
import networkhelm.app.shared.generated.resources.assistant_effort_on
import networkhelm.app.shared.generated.resources.assistant_generation
import networkhelm.app.shared.generated.resources.assistant_generation_hint
import networkhelm.app.shared.generated.resources.assistant_instructions
import networkhelm.app.shared.generated.resources.assistant_model
import networkhelm.app.shared.generated.resources.assistant_stream
import networkhelm.app.shared.generated.resources.assistant_temp
import networkhelm.app.shared.generated.resources.assistant_tokens
import networkhelm.app.shared.generated.resources.assistant_top_p
import networkhelm.app.shared.generated.resources.fleet_cancel
import org.jetbrains.compose.resources.stringResource

private val knownEfforts = setOf("none", "minimal", "low", "medium", "high", "xhigh", "max")

private fun Profile.efforts(): List<String> {
    val catalog = models.find { it.slug == settings.model }?.efforts
    return catalog?.filter { it in knownEfforts }?.distinct() ?: settings.efforts
}

internal class ModelSelection {
    private val choices = mutableStateMapOf<String, String>()
    private val efforts = mutableStateMapOf<Pair<String, String>, String>()
    private val options = mutableStateMapOf<String, Generation>()

    fun clear() {
        choices.clear()
        efforts.clear()
        options.clear()
    }

    fun choose(profile: Profile, slug: String) {
        if (profile.models.any { it.slug == slug }) choices[profile.id] = slug
    }

    fun effort(profile: Profile, reasoning: String?) {
        val active = resolve(profile)
        val key = profile.id to active.settings.model
        if (reasoning == null) efforts.remove(key)
        else if (reasoning in active.efforts()) efforts[key] = reasoning
    }

    fun configure(profile: Profile, generation: Generation) {
        require(generation.instructions.length <= 4096)
        if (!profile.subscription) {
            profile.settings.copy(maxTokens = generation.maxTokens, temperature = generation.temperature, topP = generation.topP).validate(profile.key)
        }
        options[profile.id] = generation
    }

    fun resolve(profile: Profile): Profile {
        val id = profile.id
        val model = profile.models.find { it.slug == choices[id] } ?: profile.models.firstOrNull()
        val slug = model?.slug.orEmpty()
        val options = options[id] ?: profile.generation()
        val settings = profile.settings.copy(
            model = slug, reasoning = efforts[id to slug], maxTokens = options.maxTokens,
            temperature = options.temperature, topP = options.topP,
        )
        return Profile(id, profile.name, settings, profile.key, options.instructions, profile.subscription, options.stream, profile.direct, profile.models)
    }
}

@Composable
internal fun ModelPicker(assistant: Assistant) {
    val members = assistant.participants
    var seat by remember(members) { mutableStateOf(members.firstOrNull()) }
    val member = seat ?: return
    val models = assistant.models
    val profile = models.resolve(member)
    val choices = profile.models
    val levels = profile.efforts()
    var details by remember(member) { mutableStateOf(false) }
    val label = stringResource(Res.string.assistant_model)
    val reasoning = stringResource(Res.string.assistant_effort)
    if (assistant.council) {
        Select(member, members, { seatName(members.indexOf(it)) + " / " + it.name }, {
            seat = it
        }, Modifier.fillMaxWidth().testTag("assistant-model-seat"))
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (choices.isNotEmpty()) {
            val current = choices.first { it.slug == profile.settings.model }
            Select(current, choices, { it.name }, { models.choose(member, it.slug) },
                Modifier.weight(1f).semantics { contentDescription = label }.testTag("assistant-chat-model"),
                aside = { it.slug.takeUnless { slug -> slug == it.name } })
        } else Text(stringResource(Res.string.assistant_default), Modifier.weight(1f), style = Theme.type.small)
        if (levels.isNotEmpty()) {
            Select(profile.settings.reasoning, listOf<String?>(null) + levels, {
                when (it) {
                    null -> stringResource(Res.string.assistant_effort_auto)
                    "on" -> stringResource(Res.string.assistant_effort_on)
                    "off" -> stringResource(Res.string.assistant_effort_off)
                    else -> it
                }
            }, { models.effort(member, it) }, Modifier.width(110.dp).semantics { contentDescription = reasoning }.testTag("assistant-effort"))
        }
        IconButton(Lucide.SlidersHorizontal, stringResource(Res.string.assistant_generation), {
            details = !details
        }, Modifier.testTag("assistant-generation"), active = details)
    }
    if (details) key(member) {
        GenerationOptions(profile, models) { details = false }
    }
}

@Composable
private fun GenerationOptions(profile: Profile, models: ModelSelection, done: () -> Unit) {
    val settings = profile.settings
    val instructions = remember { TextFieldState(profile.instructions) }
    val limit = remember { TextFieldState(settings.maxTokens?.toString().orEmpty()) }
    val temperature = remember { TextFieldState(settings.temperature?.toString().orEmpty()) }
    val probability = remember { TextFieldState(settings.topP?.toString().orEmpty()) }
    var stream by remember { mutableStateOf(profile.stream) }
    var invalid by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().heightIn(max = 200.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HintLine(stringResource(Res.string.assistant_generation_hint))
        if (profile.efforts().isNotEmpty()) HintLine(stringResource(Res.string.assistant_effort_hint))
        Text(stringResource(Res.string.assistant_instructions), style = Theme.type.strong)
        TextField(instructions, Modifier.fillMaxWidth().heightIn(min = 70.dp, max = 116.dp).testTag("assistant-instructions"), wrap = true)
        if (!profile.subscription) {
            Option(stringResource(Res.string.assistant_stream), stream) { stream = it }
            HintLine(stringResource(Res.string.assistant_defaults))
            for ((title, state) in listOf(Res.string.assistant_tokens to limit, Res.string.assistant_temp to temperature, Res.string.assistant_top_p to probability)) {
                Labeled(stringResource(title)) { TextField(state, Modifier.fillMaxWidth(), mono = true) }
            }
        }
        if (invalid) Text(stringResource(Res.string.assistant_bad_options), color = Theme.palette.danger)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(stringResource(Res.string.assistant_apply_settings), {
                try {
                    models.configure(profile, Generation(
                        instructions.text.toString().trim(), stream,
                        limit.text.toString().trim().takeIf { it.isNotEmpty() }?.toInt(),
                        temperature.text.toString().trim().replace(',', '.').takeIf { it.isNotEmpty() }?.toDouble(),
                        probability.text.toString().trim().replace(',', '.').takeIf { it.isNotEmpty() }?.toDouble(),
                    ))
                    done()
                } catch (_: ModelException) {
                    invalid = true
                } catch (_: IllegalArgumentException) {
                    invalid = true
                }
            }, Modifier.testTag("assistant-generation-save"), primary = true)
            Button(stringResource(Res.string.fleet_cancel), done)
        }
    }
}
