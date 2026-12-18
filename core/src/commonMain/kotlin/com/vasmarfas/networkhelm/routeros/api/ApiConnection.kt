package com.vasmarfas.networkhelm.routeros.api

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.transport.ByteStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.concurrent.Volatile
import kotlin.coroutines.ContinuationInterceptor

private const val FIRST_ROWS = 32
private const val PAGE_ROWS = 128

class ApiTrapException(val category: Int?, message: String) : Exception(message)

open class ApiConnectionClosedException(message: String, cause: Throwable? = null) : Exception(message, cause)

class ApiResult(val rows: List<Map<String, String>>, val done: Map<String, String>)

class ApiConnection(
    private val stream: ByteStream,
    private val encoding: ApiEncoding,
    scope: CoroutineScope,
) : RouterOsLink {
    private val writeLock = Mutex()
    private val stateLock = Mutex()
    private val pending = HashMap<String, Channel<ApiReply>>()
    private val rawComments = mutableSetOf<String>()
    private var nextTag = 0L
    private var closedBy: Throwable? = null
    private val closed = CompletableDeferred<ApiConnectionClosedException>()

    @Volatile
    internal var heard = 0L
        private set

    private val reader = scope.launch { readLoop() }

    private val dispatcher = scope.coroutineContext[ContinuationInterceptor] ?: Dispatchers.Default

    override fun command(words: List<String>, sent: CompletableDeferred<Unit>?): Flow<ApiReply> =
        exchange(words, sent).filter { it.type == "!re" }

    override suspend fun call(words: List<String>) = read(words, null)

    override suspend fun table(words: List<String>, progress: TableProgress) = read(words, progress).rows

    private suspend fun read(words: List<String>, progress: TableProgress?): ApiResult {
        val rows = ArrayList<Map<String, String>>()
        var done = emptyMap<String, String>()
        var sent = 0
        exchange(words).collect { reply ->
            if (reply.type == "!done") {
                done = reply.attributes
                return@collect
            }
            rows.add(reply.attributes)
            if (progress != null && (rows.size == FIRST_ROWS || rows.size - sent == PAGE_ROWS)) {
                if (sent == 0) progress(0, 0, emptyList())
                progress(rows.size, 0, rows.subList(sent, rows.size).toList())
                sent = rows.size
            }
        }
        return ApiResult(rows, done)
    }

    suspend fun login(user: String, password: String) {
        val challenge = call("/login", "=name=$user", "=password=$password").done["ret"] ?: return
        // RouterOS before 6.43 ignores the password and answers with a challenge for an MD5 response
        val secret = challenge.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val digest = md5(byteArrayOf(0) + encoding.encode(password) + secret)
        call("/login", "=name=$user", "=response=00" + digest.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') })
    }

    suspend fun awaitClosed(): ApiConnectionClosedException = closed.await()

    fun close(reason: ApiConnectionClosedException = ApiConnectionClosedException("closed by the client")) {
        closed.complete(reason)
        stream.close()
        reader.cancel()
    }

    internal suspend fun comments(words: List<String>, value: ByteArray? = null): List<Map<String, String>> {
        val rows = mutableListOf<Map<String, String>>()
        exchange(words, comments = true, value = value).collect { if (it.type == "!re") rows += it.attributes }
        return rows
    }

    // locks are taken on the connection's dispatcher: a Mutex waiter on a busy UI thread would stall the reader
    private fun exchange(words: List<String>, sent: CompletableDeferred<Unit>? = null, comments: Boolean = false, value: ByteArray? = null): Flow<ApiReply> = flow {
        val replies = Channel<ApiReply>(Channel.UNLIMITED)
        val tag = stateLock.withLock {
            closedBy?.let { throw ApiConnectionClosedException("connection closed", it) }
            (nextTag++).toString().also {
                pending[it] = replies
                if (comments) rawComments += it
            }
        }
        var finished = false
        try {
            send(words + ".tag=$tag", value)
            sent?.complete(Unit)
            for (reply in replies) {
                when (reply.type) {
                    "!re" -> emit(reply)
                    "!done" -> {
                        finished = true
                        emit(reply)
                        return@flow
                    }
                    "!trap" -> {
                        finished = true
                        throw ApiTrapException(reply.attributes["category"]?.toIntOrNull(), reply.attributes["message"].orEmpty())
                    }
                    "!fatal" -> {
                        finished = true
                        throw ApiConnectionClosedException(reply.attributes["message"].orEmpty())
                    }
                }
            }
            throw ApiConnectionClosedException("connection closed")
        } finally {
            withContext(NonCancellable) {
                val open = stateLock.withLock {
                    pending.remove(tag)
                    rawComments.remove(tag)
                    closedBy == null
                }
                if (!finished && open) { val _ = runCatching { send(listOf("/cancel", "=tag=$tag")) } }
            }
        }
    }.flowOn(dispatcher)

    private suspend fun send(words: List<String>, value: ByteArray? = null) {
        val bytes = try {
            val encoded = words.map(encoding::encode)
            encodeSentence(if (value == null) encoded else encoded + ("=comment=".encodeToByteArray() + value))
        } catch (e: IllegalArgumentException) {
            throw DeviceException(ErrorCategory.ArgumentValue, e.message.orEmpty(), e)
        }
        writeLock.withLock {
            try {
                stream.write(bytes)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw ApiConnectionClosedException("connection closed", e)
            }
        }
    }

    private suspend fun readLoop() {
        val sentences = SentenceReader(stream::read)
        val names = HashMap<String, String>()
        var cause: Throwable? = null
        try {
            while (true) {
                val words = sentences.next() ?: break
                val reply = parseReply(words.map(encoding::decode), names)
                heard++
                var raw = false
                val target = reply.tag?.let { tag -> stateLock.withLock {
                    raw = tag in rawComments
                    pending[tag]
                } }
                if (target != null) {
                    val field = if (raw) words.firstOrNull { it.size >= 9 && it.decodeToString(0, 9) == "=comment=" } else null
                    target.trySend(if (field == null) reply else reply.copy(attributes = reply.attributes + ("comment" to field.toHexString(9))))
                } else if (reply.type == "!fatal") {
                    cause = ApiConnectionClosedException(reply.attributes["message"].orEmpty())
                    break
                }
            }
        } catch (e: CancellationException) {
            cause = e
            throw e
        } catch (e: Exception) {
            cause = e
        } finally {
            withContext(NonCancellable) {
                stateLock.withLock {
                    val reason = ApiConnectionClosedException("connection closed", cause)
                    closedBy = reason
                    closed.complete(reason)
                    pending.values.forEach { it.close(reason) }
                    pending.clear()
                }
            }
            stream.close()
        }
    }
}
