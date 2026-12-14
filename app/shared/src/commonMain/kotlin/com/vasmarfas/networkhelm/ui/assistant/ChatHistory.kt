package com.vasmarfas.networkhelm.ui.assistant

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.vasmarfas.networkhelm.app.LockingStorage
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.app.viaGateway
import com.vasmarfas.networkhelm.sync.recordId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.Clock

private const val HISTORY = "assistant-history-v1"
private const val CHAT_BYTES = 256 * 1024
private const val HISTORY_BYTES = 1024 * 1024
private val historyLock = Mutex()

@Serializable
internal data class SavedAnswer(val name: String, val text: String, val vote: String? = null) {
    override fun toString() = "SavedAnswer"
}

@Serializable
internal data class SavedExchange(val question: String, val answers: List<SavedAnswer>) {
    override fun toString() = "SavedExchange(${answers.size})"
}

@Serializable
internal data class ChatBinding(val id: String, val recipients: List<String>)

@Serializable
internal data class SavedChat(
    val binding: ChatBinding,
    val time: Long,
    val turns: List<SavedExchange>,
    val short: Boolean = false,
) {
    val magi get() = binding.recipients.size == 3

    fun matches(query: String) = query.isEmpty() || turns.any { turn ->
        turn.question.contains(query, true) || turn.answers.any { it.text.contains(query, true) || it.name.contains(query, true) }
    }

    fun available(profiles: Profiles, eva: Boolean): Boolean {
        if (magi && !eva) return false
        val group = if (magi) profiles.magi.mapNotNull { profiles.find(it) } else listOfNotNull(profiles.find(profiles.selected))
        return group.isNotEmpty() && recipients(group, profiles) == binding.recipients
    }
}

private fun recipients(group: List<Profile>, profiles: Profiles) = group.map {
    recordId(it.id, it.settings.provider.name, it.settings.endpoint, it.key, it.subscription.toString(), it.direct.toString(),
        if (it.subscription || it.direct) profiles.authRevisions[it.id] ?: profiles.authGeneration else "")
}

private fun updated(chats: List<SavedChat>, id: String, chat: SavedChat?): List<SavedChat> {
    val others = chats.filterNot { it.binding.id == id }
    if (chat == null) return others
    var bytes = 2
    return (listOf(chat) + others).take(24).takeWhile {
        bytes += Json.encodeToString(it).encodeToByteArray().size + 1
        bytes <= HISTORY_BYTES
    }
}

internal class ChatHistory(private val services: Services, private val scope: CoroutineScope) {
    var entries by mutableStateOf(emptyList<SavedChat>())
        private set
    var ephemeral by mutableStateOf(true)
        private set
    var failed by mutableStateOf(false)
        private set
    private var loaded = false
    private var selected by mutableStateOf<ChatBinding?>(null)
    val current get() = selected?.id

    private suspend fun read() = services.secrets.get(HISTORY)?.let { Json.decodeFromString<List<SavedChat>>(it) }.orEmpty()

    suspend fun load() = historyLock.withLock {
        if (loaded) return@withLock
        try {
            if (!services.viaGateway && services.secrets.protection?.isEncryptionOperational == true) {
                val records = read()
                require(records.all { chat ->
                    chat.turns.isNotEmpty() && chat.binding.recipients.size in listOf(1, 3) &&
                        chat.turns.all { it.answers.size == chat.binding.recipients.size }
                })
                entries = records
                ephemeral = false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = true
        }
        loaded = true
    }

    fun newChat() {
        selected = null
    }

    fun begin(group: List<Profile>, profiles: Profiles): ChatBinding {
        val owners = recipients(group, profiles)
        val chat = selected?.takeIf { it.recipients == owners } ?: ChatBinding(profileId(), owners)
        selected = chat
        return chat
    }

    fun save(chat: ChatBinding, history: List<Exchange>) {
        if (chat != selected || history.isEmpty()) return
        val turns = mutableListOf<SavedExchange>()
        val previous = entries.firstOrNull { it.binding == chat }
        var short = previous != null && (previous.short || previous.turns.first().question != history.first().question)
        var bytes = 0
        for (turn in history.asReversed().take(24)) {
            val answers = turn.replies.map { response ->
                val vote = response.reply?.vote?.takeIf { it == "yes" || it == "no" || it == "abstain" }
                SavedAnswer(response.name.take(256), response.reply?.answer.orEmpty(), vote)
            }
            val saved = SavedExchange(turn.question.take(12000), answers)
            bytes += Json.encodeToString(saved).encodeToByteArray().size
            if (bytes > CHAT_BYTES) {
                if (turns.isEmpty()) turns.add(saved.copy(answers = answers.map { it.copy(text = it.text.take(8192)) }))
                short = true
                break
            }
            turns.add(saved)
        }
        change(chat.id, SavedChat(chat, Clock.System.now().toEpochMilliseconds(), turns.reversed(), short || turns.size < history.size))
    }

    fun resume(a: Assistant, chat: SavedChat, eva: Boolean): Boolean {
        if (a.busy || a.pending != null || chat !in entries || !chat.available(a.profiles, eva)) return false
        a.reset(Permission.Advisor, magi = chat.magi)
        a.temporary = false
        selected = chat.binding
        for (turn in chat.turns) {
            val replies = turn.answers.map { answer ->
                Response(answer.name).apply {
                    if (answer.text.isBlank()) error = Failure.Empty else reply = Reply(answer.text, answer.vote)
                }
            }
            a.history.add(Exchange(turn.question, replies))
        }
        return true
    }

    fun remove(a: Assistant, chat: SavedChat) {
        if (a.busy || a.pending != null || chat !in entries) return
        if (current == chat.binding.id) a.reset()
        change(chat.binding.id, null)
    }

    private fun change(id: String, chat: SavedChat?) {
        val previous = entries.firstOrNull { it.binding.id == id }
        entries = updated(entries, id, chat)
        if (ephemeral) return
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            historyLock.withLock {
                try {
                    val edit: suspend () -> Unit = {
                        check(services.secrets.protection?.isEncryptionOperational == true)
                        val records = read()
                        check(records.firstOrNull { it.binding.id == id } == previous)
                        val next = updated(records, id, chat)
                        if (next.isEmpty()) services.secrets.delete(HISTORY)
                        else services.secrets.put(HISTORY, Json.encodeToString(next))
                    }
                    val storage = services.storage
                    if (storage is LockingStorage) storage.exclusive(HISTORY, edit) else edit()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failed = true
                }
            }
        }
    }
}
