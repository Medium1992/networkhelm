package com.vasmarfas.networkhelm.ui.assistant

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.vasmarfas.networkhelm.Shell
import com.vasmarfas.networkhelm.app.MODEL_PROFILES
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.assistant.ModelProvider
import com.vasmarfas.networkhelm.assistant.ModelSettings
import com.vasmarfas.networkhelm.transport.MemoryTrustStore
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModelSelectionTest {
    private val services = Services(MemoryStorage(), MemoryTrustStore(), neighbors = null)
    private val models = listOf(PlanModel("gpt-5.4-mini", "Mini"), PlanModel("gpt-5.4", "Full"))
    private val profile = Profile("one", "Test", ModelSettings(ModelProvider.OpenAi), "fixture", models = models)

    @Test
    fun migrationKeepsTheOriginalPromptAndSettingsOutsideTheConnection() = runTest {
        val old = """{"entries":[{"id":"p","name":"One","settings":{"provider":"Ollama","model":"test:7b","temperature":0.2},"key":"","instructions":"Reply briefly","stream":false}],"selected":"p"}"""
        services.secrets.put(MODEL_PROFILES, old)
        val store = ProfileStore(services)
        val profiles = store.load()
        assertEquals(listOf("test:7b"), profiles.entries.single().models.map { it.slug })
        store.save(profiles)
        val account = Json.parseToJsonElement(requireNotNull(services.secrets.get(MODEL_PROFILES))).jsonObject.getValue("entries").jsonArray.single().jsonObject
        assertTrue("endpoint" in account && "models" in account)
        assertFalse("settings" in account || "instructions" in account || "model" in account)
        val restored = ModelSelection().resolve(store.load().entries.single())
        assertEquals("test:7b", restored.settings.model)
        assertEquals(0.2, restored.settings.temperature)
        assertEquals("Reply briefly", restored.instructions)
        assertFalse(restored.stream)
    }

    @Test
    fun switchingModelBetweenTurnsKeepsContextAndCredentials() = runTest {
        val sent = mutableListOf<Profile>()
        val inputs = mutableListOf<List<String>>()
        val assistant = Assistant(Shell(services, this)) { entry, _, messages, _ ->
            sent.add(entry)
            inputs.add(messages.map { it.text })
            "answer"
        }
        assistant.load()
        assistant.update(Profiles().save(profile))
        val before = services.secrets.get(MODEL_PROFILES)
        assistant.send("first")
        delay(1)
        assistant.models.choose(profile, "gpt-5.4")
        assistant.models.effort(profile, "high")
        assistant.send("second")
        delay(1)
        assertEquals(listOf("gpt-5.4-mini", "gpt-5.4"), sent.map { it.settings.model })
        assertEquals(listOf(null, "high"), sent.map { it.settings.reasoning })
        assertEquals(listOf("first", "answer", "second"), inputs.last())
        assertEquals(before, services.secrets.get(MODEL_PROFILES))
        assertEquals(listOf("fixture", "fixture"), sent.map { it.key })
    }

    @Test
    @OptIn(ExperimentalTestApi::class)
    fun chatOptionsFitTheSidePanel() = runDesktopComposeUiTest(360, 640) {
        val assistant = Shell(services, TestScope()).assistant
        runBlocking {
            assistant.load()
            assistant.update(Profiles().save(profile))
        }
        setContent { NetworkHelmTheme { Column { ModelPicker(assistant) } } }
        onNodeWithTag("assistant-chat-model").performClick()
        onNodeWithText("Full").performClick()
        onNodeWithTag("assistant-effort").performClick()
        onNodeWithText("high").performClick()
        onNodeWithTag("assistant-generation").performClick()
        onNodeWithTag("assistant-instructions").performScrollTo().performTextReplacement("Compact")
        onNodeWithTag("assistant-generation-save").performScrollTo().performClick()
        waitForIdle()
        val active = assistant.models.resolve(profile)
        assertEquals("gpt-5.4", active.settings.model)
        assertEquals("high", active.settings.reasoning)
        assertEquals("Compact", active.instructions)
    }

    @Test
    fun settingsAreScopedToOneAccountAndEffortToOneModel() {
        val picks = ModelSelection()
        val other = Profile("two", "Other", profile.settings, "another", models = models)
        picks.choose(profile, "gpt-5.4")
        picks.effort(profile, "medium")
        picks.configure(profile, Generation("Style", maxTokens = 700))
        assertEquals("medium", picks.resolve(profile).settings.reasoning)
        assertEquals(700, picks.resolve(profile).settings.maxTokens)
        picks.choose(profile, "gpt-5.4-mini")
        assertNull(picks.resolve(profile).settings.reasoning)
        assertNull(picks.resolve(other).settings.maxTokens)
        assertEquals("", picks.resolve(other).instructions)
        picks.choose(profile, "gpt-5.4")
        picks.choose(profile, "unknown")
        assertEquals("medium", picks.resolve(profile).settings.reasoning)
        picks.clear()
        assertEquals("gpt-5.4-mini", picks.resolve(profile).settings.model)
        assertNull(picks.resolve(profile).settings.reasoning)
    }
}
