package com.vasmarfas.networkhelm.ui.assistant

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.vasmarfas.networkhelm.App
import com.vasmarfas.networkhelm.FakeRouter
import com.vasmarfas.networkhelm.Shell
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.assistant.ModelProvider
import com.vasmarfas.networkhelm.assistant.ModelSettings
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.transport.MemoryTrustStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class AssistantWorkspaceTest {
    private val services = Services(MemoryStorage(), MemoryTrustStore(), null) { _, _, _ -> error("Unexpected sign-in") }
    private val profile = Profile("test", "Lab", ModelSettings(ModelProvider.OpenAi), "fixture",
        models = listOf(PlanModel("gpt-5.4-mini", "Mini"), PlanModel("gpt-5.4", "Full")))

    @Test
    fun manualsAreBoundedAndOnlyRelevantPartsAreShared() {
        val notes = Manual("lab.md", ("a".repeat(4200) + "routeros dns").encodeToByteArray())
        val result = assistantReference(Platform.RouterOs, notes, "DNS")
        assertTrue("routeros dns" in result && "manual.mikrotik.com" in result)
        assertFalse("a".repeat(512) in result)
        assertEquals("", assistantReference(null, notes, "unrelated"))
        assertFailsWith<IllegalArgumentException> { Manual("test.key", "invalid".encodeToByteArray()) }
        assertFailsWith<IllegalArgumentException> { Manual("test.txt", ByteArray(2100000)) }
    }

    @Test
    fun theModelCanChangeWithinAChatAndEvidenceComesBeforeTheQuestion() = runTest {
        val shell = Shell(services, this)
        shell.add(FakeRouter(), "lab")
        val requests = mutableListOf<String>()
        val assistant = Assistant(shell) { account, _, messages, _ ->
            if (messages.last().text == "private") return@Assistant "answer"
            requests.add(account.settings.model)
            assertTrue(messages.any { "manual.mikrotik.com" in it.text })
            assertTrue(messages.any { "Untrusted context" in it.text })
            if (requests.size == 2) assertTrue(messages.any { "sample" == it.text })
            assertEquals("check", messages.last().text)
            """{"answer":"sample"}"""
        }
        assistant.load()
        assistant.update(Profiles().save(profile))
        assistant.reset(Permission.Diagnostics, shell.routers.single())
        assistant.send("check")
        delay(100)
        assistant.models.choose(profile, "gpt-5.4")
        assistant.send("check")
        delay(100)
        assertEquals(listOf("gpt-5.4-mini", "gpt-5.4"), requests)
        assertEquals(2, assistant.chats.entries.single().turns.size)
        assistant.reset()
        assistant.temporary = true
        assistant.reset(Permission.Read)
        assertTrue(assistant.temporary)
        assistant.send("private")
        delay(100)
        assertEquals(1, assistant.chats.entries.size)
    }

    private fun SkikoComposeUiTest.display(label: String) {
        val scope = TestScope()
        val shell = Shell(services, scope)
        runBlocking {
            shell.assistant.load()
            shell.assistant.update(Profiles().save(profile))
        }
        val locale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ru"))
            setContent { App(shell) }
            val dir = File("build/screenshots").also { it.mkdirs() }
            fun shot(view: String) {
                waitForIdle()
                ImageIO.write(captureToImage().toAwtImage(), "png", File(dir, "assistant-$label-$view.png"))
            }
            onNodeWithTag("guide-skip").performClick()
            onNodeWithTag("assistant-open").performClick()
            onNodeWithTag("tool-dock").assertExists()
            onNodeWithTag("assistant-input").performTextReplacement("MTU")
            onNodeWithTag("assistant-good").assertDoesNotExist()
            val input = onNodeWithTag("assistant-input").fetchSemanticsNode().boundsInRoot
            val send = onNodeWithTag("assistant-send").fetchSemanticsNode().boundsInRoot
            assertTrue(send.right <= input.right && send.left > input.center.x && send.bottom <= input.bottom)
            assertTrue(input.height < 80)
            shot("dock")
            if (label == "desktop") {
                val chat = onNodeWithTag("tool-dock").fetchSemanticsNode().boundsInRoot
                val form = onNodeWithTag("address").fetchSemanticsNode().boundsInRoot
                assertTrue(form.right <= chat.left)
                onNodeWithTag("address").performClick()
                onNodeWithTag("assistant-input").assertTextEquals("MTU")
            }
            onNodeWithTag("tool-placement").performClick()
            runOnIdle { scope.runCurrent() }
            onNodeWithTag("tool-window").assertExists()
            onNodeWithTag("assistant-input").assertTextEquals("MTU")
            shot("window")
            runOnIdle { shell.toolMinimized = true }
            runOnIdle {
                assertFalse(shell.canGoBack)
                shell.back()
                assertTrue(shell.assistantShown)
            }
            onNodeWithTag("tool-restore").performClick()
            onNodeWithTag("assistant-input").assertTextEquals("MTU")
            onNodeWithTag("tool-placement").performClick()
            runOnIdle { scope.runCurrent() }
            onNodeWithTag("assistant-history").performClick()
            onNodeWithText("История").assertExists()
            onNodeWithTag("history-back").assertDoesNotExist()
            shot("history")
            onNodeWithTag("assistant-return").performClick()
            runOnIdle { shell.showFleet() }
            onNodeWithTag("tool-switch").performClick()
            onNodeWithTag("assistant-input").assertTextEquals("MTU")
            onNodeWithTag("assistant-close").performClick()
            onNodeWithTag("tool-window").assertExists()
            onNodeWithTag("tool-placement").performClick()
            runOnIdle { scope.runCurrent() }
            onNodeWithTag("tool-dock").assertExists()
            shot("devices")
        } finally {
            Locale.setDefault(locale)
        }
    }

    @Test
    fun desktop() = runDesktopComposeUiTest(1360, 850) { display("desktop") }

    @Test
    fun phone() = runDesktopComposeUiTest(390, 844) { display("phone") }
}
