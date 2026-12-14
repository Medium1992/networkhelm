package com.vasmarfas.networkhelm.ui.assistant

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.vasmarfas.networkhelm.FakeRouter
import com.vasmarfas.networkhelm.Shell
import com.vasmarfas.networkhelm.app.MemorySecrets
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.app.Secrets
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.assistant.ModelProvider
import com.vasmarfas.networkhelm.assistant.ModelSettings
import com.vasmarfas.networkhelm.transport.MemoryTrustStore
import com.vasmarfas.networkhelm.ui.fleet.Result
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import eu.anifantakis.lib.ksafe.KSafeProtectionInfo
import eu.anifantakis.lib.ksafe.KSafeProtectionLevel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ChatHistoryTest {
    private val profile = Profile("local", "Home", ModelSettings(ModelProvider.Ollama), "private-key")
    private val group = Profiles().save(profile)
    private val vault = object : Secrets by MemorySecrets() {
        override val protection = KSafeProtectionInfo(KSafeProtectionLevel.SANDBOX_PROTECTED, KSafeProtectionLevel.SOFTWARE, "Software", emptyList())
    }
    private val services = Services(MemoryStorage(), MemoryTrustStore(), null, vault)
    private val key = "assistant-history-v1"

    @Test
    fun changingOneSubscriptionKeepsOtherAccountsAndBlocksItsOldChats() = runTest {
        val first = Profile("a", "One", ModelSettings(ModelProvider.OpenAi), "", subscription = true, direct = true)
        val second = Profile("b", "Two", first.settings, "", subscription = true)
        val accounts = Profiles(authGeneration = "previous").save(second).save(first)
        val chats = ChatHistory(services, this)
        val saved = SavedChat(chats.begin(listOf(first), accounts), 0, emptyList())
        val store = ProfileStore(services)
        store.save(accounts.renewAuth(second.id))
        val loaded = store.load()
        assertTrue(saved.available(loaded, false))
        val changed = loaded.renewAuth(first.id)
        store.save(changed)
        assertFalse(saved.available(store.load(), false))
        assertFalse(first.id in changed.remove(first.id).authRevisions)
    }

    @Test
    fun reopeningKeepsOnlyTextWithoutDeviceAccessOrChanges() = runTest {
        val shell = Shell(services, this)
        val a = shell.assistant
        a.load()
        assertTrue(a.update(group))
        shell.add(FakeRouter(), "192.0.2.1")
        a.reset(Permission.Auto, shell.routers.single())
        val response = Response(profile.name).apply {
            tools.add(ToolRead("ports", "private-port-data"))
            reply = Reply("Lower the MTU", "yes", Change("interface", "comment", "private-new-value", "p1"))
            preview = "private-preview"
        }
        val turn = Exchange("Review MTU", listOf(response)).apply { result = Result.Applied }
        a.chats.save(a.chats.begin(a.participants, a.profiles), listOf(turn))
        val data = requireNotNull(vault.get(key))
        assertFalse("private-" in data)
        assertFalse("192.0.2.1" in data)
        assertFalse(profile.settings.endpoint in data)
        val next = Shell(services, this)
        next.add(FakeRouter(), "192.0.2.2")
        val b = next.assistant
        b.load()
        b.reset(Permission.Confirm, next.routers.single())
        val entry = b.chats.entries.single()
        assertTrue(b.chats.resume(b, entry, false))
        assertEquals(Permission.Advisor, b.permission)
        assertNull(b.target)
        assertNull(b.pending)
        val restored = b.history.single()
        assertNull(restored.result)
        assertNull(restored.edit)
        val answer = restored.replies.single()
        assertEquals("Lower the MTU", answer.reply?.answer)
        assertNull(answer.reply?.change)
        assertTrue(answer.tools.isEmpty())
        assertEquals(entry.binding, b.chats.begin(b.participants, b.profiles))
        b.chats.remove(b, entry)
        assertTrue(b.chats.entries.isEmpty())
        assertTrue(b.history.isEmpty())
        assertNull(vault.get(key))
    }

    @Test
    fun newChatsStaySeparateAndCannotBeSentToAnotherProfile() = runTest {
        val a = Assistant(Shell(services, this)) { _, _, messages, _ -> "Answer " + messages.size }
        a.load()
        assertTrue(a.update(group))
        a.send("First")
        delay(1)
        a.reset()
        a.send("Second")
        delay(1)
        val chats = a.chats
        assertEquals(listOf("Second", "First"), chats.entries.map { it.turns.first().question })
        val first = chats.entries.last()
        assertTrue(first.matches("AnSwEr"))
        assertTrue(chats.resume(a, first, false))
        a.send("Continue")
        delay(1)
        assertEquals(2, chats.entries.size)
        val resumed = chats.entries.first()
        assertEquals(listOf("First", "Continue"), resumed.turns.map { it.question })
        assertEquals("Answer 3", resumed.turns.last().answers.single().text)
        val other = Profile("second", "Work", profile.settings, profile.key)
        assertTrue(a.update(group.save(other)))
        assertFalse(chats.resume(a, resumed, false))
        assertFalse(resumed.available(group.save(Profile(profile.id, profile.name, profile.settings, "another-key")), false))
        assertFalse(resumed.available(group.save(Profile(profile.id, profile.name, profile.settings.copy(endpoint = "http://localhost:11000/api/chat"), profile.key)), false))
        assertTrue(resumed.available(group.save(Profile(profile.id, profile.name, profile.settings.copy(model = "other"), profile.key)), false))
        assertTrue(a.history.isEmpty())
    }

    @Test
    fun councilChecksSeatOrderAndPreservesMissingAnswers() = runTest {
        val a = Shell(services, this).assistant
        a.load()
        val council = group.save(Profile("office", "Office", profile.settings, "two")).save(Profile("lab", "Lab", profile.settings, "three"))
        assertTrue(a.update(council))
        a.reset(magi = true)
        val replies = a.participants.mapIndexed { index, p ->
            Response(p.name).apply { if (index != 1) reply = Reply("Reply $index", "yes") }
        }
        a.chats.save(a.chats.begin(a.participants, a.profiles), listOf(Exchange("Vote", replies)))
        val saved = a.chats.entries.single()
        a.reset()
        assertFalse(a.chats.resume(a, saved, false))
        assertFalse(saved.available(council.copy(magi = council.magi.reversed()), true))
        assertTrue(a.chats.resume(a, saved, true))
        assertTrue(a.council)
        assertEquals(listOf("Reply 0", null, "Reply 2"), a.history.single().replies.map { it.reply?.answer })
    }

    @Test
    fun anUnprotectedStoreIsNeverReadOrWritten() = runTest {
        val plain = object : Secrets {
            override suspend fun get(key: String): String? = error("Unexpected read")
            override suspend fun put(key: String, value: String) = error("Unexpected write")
            override suspend fun delete(key: String) = error("Unexpected deletion")
        }
        val chat = ChatHistory(Services(MemoryStorage(), MemoryTrustStore(), null, plain), this)
        chat.load()
        repeat(30) {
            chat.newChat()
            chat.save(chat.begin(group.entries, group), listOf(Exchange("Question $it", listOf(Response("Local")))))
        }
        assertTrue(chat.ephemeral)
        assertFalse(chat.failed)
        assertEquals(24, chat.entries.size)
        assertEquals("Question 29", chat.entries.first().turns.single().question)
    }

    @Test
    fun corruptHistoryCannotBeOverwritten() = runTest {
        vault.put(key, "unreadable")
        val chat = ChatHistory(services, this)
        chat.load()
        chat.save(chat.begin(group.entries, group), listOf(Exchange("Unsaved", listOf(Response("Local")))))
        assertTrue(chat.failed)
        assertEquals("unreadable", vault.get(key))
    }

    @Test
    fun anotherWindowCannotRecreateADeletedConversation() = runTest {
        val first = Shell(services, this).assistant
        first.load()
        assertTrue(first.update(group))
        val id = first.chats.begin(group.entries, group)
        val original = Exchange("Link status", listOf(Response("Local").apply { reply = Reply("Up") }))
        first.chats.save(id, listOf(original))
        val second = Shell(services, this).assistant
        second.load()
        assertTrue(second.chats.resume(second, second.chats.entries.single(), false))
        first.chats.remove(first, first.chats.entries.single())
        second.chats.save(id, listOf(original, Exchange("Check", listOf(Response("Local")))))
        assertTrue(second.chats.failed)
        assertNull(vault.get(key))
    }

    @Test
    fun longAnswersRemainIntactUntilTheHistoryBudgetIsReached() = runTest {
        val chat = ChatHistory(services, this)
        chat.load()
        val id = chat.begin(group.entries, group)
        val answer = "абвг".repeat(12_000)
        val turns = List(5) { Exchange("Question $it", listOf(Response("Local").apply { reply = Reply(answer) })) }
        chat.save(id, turns)
        val entry = chat.entries.single()
        assertTrue(entry.short)
        assertEquals("Question 4", entry.turns.last().question)
        assertEquals(answer, entry.turns.last().answers.single().text)
        assertTrue(requireNotNull(vault.get(key)).encodeToByteArray().size < 256 * 1024)
    }

    @Test
    fun searchPreviewResumeAndDeleteOnPhone() = runDesktopComposeUiTest(360, 640) {
        val a = Shell(services, TestScope()).assistant
        runBlocking {
            a.load()
            assertTrue(a.update(group))
        }
        val history = a.chats
        val chat = history.begin(group.entries, group)
        history.save(chat, listOf(Exchange("Link status", listOf(Response("Home").apply { reply = Reply("MTU 1500") }))))
        a.reset()
        var closed = 0
        setContent { NetworkHelmTheme { HistoryPanel(a) { closed++ } } }
        onNodeWithTag("history-search").performTextReplacement("missing")
        onNodeWithTag("history-view-" + chat.id).assertDoesNotExist()
        onNodeWithTag("history-search").performTextReplacement("mtu")
        waitForIdle()
        val dir = File("build/screenshots").also { it.mkdirs() }
        ImageIO.write(captureToImage().toAwtImage(), "png", File(dir, "assistant-history-phone.png"))
        onNodeWithTag("history-view-" + chat.id).performScrollTo().performClick()
        onNodeWithTag("history-resume").performClick()
        waitForIdle()
        assertEquals(1, closed)
        assertEquals("Link status", a.history.single().question)
        onNodeWithTag("history-back").performClick()
        onNodeWithTag("history-delete-" + chat.id).performScrollTo().performClick()
        onNodeWithTag("history-confirm").performScrollTo().performClick()
        waitForIdle()
        assertTrue(history.entries.isEmpty())
    }
}
