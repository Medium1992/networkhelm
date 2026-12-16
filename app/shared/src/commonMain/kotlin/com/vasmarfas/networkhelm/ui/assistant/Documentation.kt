package com.vasmarfas.networkhelm.ui.assistant

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.vasmarfas.networkhelm.assistant.ReferenceClient
import com.vasmarfas.networkhelm.assistant.ReferenceReply
import com.vasmarfas.networkhelm.model.Platform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.TimeSource

internal typealias ReferenceRequest = suspend (String, String?, String?, String?) -> ReferenceReply

private val main = Regex("""<main\b[^>]*>""", RegexOption.IGNORE_CASE)
private val sections = Regex("""</?(?:p|tr|li|div|br|h[1-6])\b[^>]*>""", RegexOption.IGNORE_CASE)
private val tags = Regex("<[^>]+>")
private val spaces = Regex("[ \\t]+")
private val hidden = Regex("""<(script|style|nav|aside)\b[^>]*>[\s\S]*?</\1>""", RegexOption.IGNORE_CASE)
private val manualEntry = Regex("""^- \[(.+?)\]\(https://manual\.mikrotik\.com/docs/([a-zA-Z0-9_-]+(?:/[a-zA-Z0-9_-]+)*)\.md\)""")

private fun manualMatches(index: String, question: String): List<ReferencePage> {
    val terms = words(question)
    if (terms.isEmpty()) return emptyList()
    return index.lineSequence().mapNotNull { line ->
        val (title, path) = manualEntry.find(line)?.destructured ?: return@mapNotNull null
        val keys = words("$title $path")
        val hits = terms.count { it in keys }
        if (hits == 0) return@mapNotNull null
        val titleWords = words(title)
        val score = hits * 10 + terms.count { it in titleWords }
        ReferencePage(title, "https://manual.mikrotik.com/docs/$path/") to score
    }.sortedByDescending { it.second }.distinctBy { it.first.url }.take(2).map { it.first }.toList()
}

private fun pageText(body: String): String {
    val raw = body.trim()
    if (!raw.startsWith('<')) return raw
    require("Making sure you" !in raw && "Just a moment..." !in raw)
    val content = main.find(raw)?.let { raw.substring(it.range.last + 1) } ?: raw
    val part = content.substringAfter("<article>").substringBefore("</article>").substringAfter("<h1>")
        .substringBefore("<footer").substringBefore("</main>")
    return part.replace(hidden, " ").replace(sections, "\n").replace(tags, " ")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
        .replace("&nbsp;", " ").replace("&amp;", "&").replace(spaces, " ")
        .lineSequence().map { it.trim() }.filter(String::isNotEmpty).joinToString("\n")
}

private fun passage(text: String, question: String): String {
    if (text.length <= 2400) return text
    val terms = words(question)
    val blocks = text.chunked(800)
    val best = blocks.indices.drop(1).sortedByDescending { index ->
        val fragment = blocks[index].lowercase()
        terms.count { it in fragment }
    }.take(2)
    return (listOf(0) + best).sorted().joinToString("\n[...]\n") { blocks[it] }
}

private class CachedPage(val text: String) {
    val at = TimeSource.Monotonic.markNow()
}

internal class Documentation(private val online: Boolean = true, private val request: ReferenceRequest? = null) {
    var mcp by mutableStateOf(false)
    val endpoint = TextFieldState("https://mcp.context7.com/mcp")
    var unavailable by mutableStateOf(false)
        private set
    private val cache = mutableMapOf<String, CachedPage>()
    private val lock = Mutex()

    fun topics(platform: Platform) = referencePages(platform).map { it.topic }

    suspend fun read(platform: Platform?, manual: Manual?, question: String): String {
        if (!online || platform == null && manual == null) return assistantReference(platform, manual, question)
        return withContext(Dispatchers.Default) {
            val pages = platform?.let {
                val chosen = referencePages(it, question)
                val search = it == Platform.RouterOs && chosen.none { page -> page.score(words(question)) > 0 }
                fetch(it, chosen, question, false, search)
            }
            assistantReference(platform, manual, question, pages)
        }
    }

    suspend fun lookup(platform: Platform, topic: String): String {
        if (platform == Platform.RouterOs && topic.startsWith("search:")) {
            val query = topic.removePrefix("search:").trim()
            require(query.length in 3..160 && words(query).isNotEmpty())
            if (!online) return "Offline link: https://manual.mikrotik.com/llms.txt"
            return withContext(Dispatchers.Default) { fetch(platform, emptyList(), query, true, search = true) }
        }
        val cli = platform == Platform.RouterOs && topic.startsWith("cli:/")
        val page = if (cli) {
            val menu = topic.removePrefix("cli:/")
            require(menu.length in 1..160 && menu.split('/').all { it.matches(Regex("[a-z0-9-]+")) })
            ReferencePage(topic, "https://manual.mikrotik.com/docs/cli-reference/$menu/")
        } else requireNotNull(referencePages(platform).find { it.topic == topic })
        if (!online) return "Offline link: ${page.url}"
        return withContext(Dispatchers.Default) { fetch(platform, listOf(page), topic, true) }
    }

    private suspend fun fetch(platform: Platform, pages: List<ReferencePage>, question: String, fresh: Boolean, search: Boolean = false): String {
        val cli = pages.firstOrNull()?.topic?.startsWith("cli:/") == true
        val url = endpoint.text.toString().trim().takeIf { !cli && pages.isNotEmpty() && mcp && supportsMcp(platform) && validMcpUrl(it) }
        val http = lazy { ReferenceClient() }
        val get: ReferenceRequest = request ?: { address, body, protocol, session ->
            if (body == null) http.value.request(address)
            else {
                val rpc = ReferenceClient()
                try {
                    rpc.request(address, body, protocol, session)
                } finally {
                    rpc.close()
                }
            }
        }
        try {
            var selected = pages
            if (cli || search) {
                val index = "https://manual.mikrotik.com/llms.txt"
                val saved = lock.withLock {
                    cache[index]?.takeIf { it.at.elapsedNow().inWholeSeconds < 600 }
                }
                val catalog = saved?.text ?: attempt(3500) {
                    val entries = get(index, null, null, null).text.lineSequence()
                        .mapNotNull { manualEntry.find(it)?.value }.joinToString("\n")
                    require(entries.isNotEmpty())
                    lock.withLock { cache[index] = CachedPage(entries) }
                    entries
                }
                if (cli) {
                    if (catalog == null) return "CLI index unavailable: $index"
                    if (catalog.lineSequence().none { it.endsWith("](${pages.single().source})") }) return "No such menu in the CLI index: $index"
                } else {
                    if (catalog == null && pages.isEmpty()) return "Manual index unavailable: $index"
                    selected = manualMatches(catalog.orEmpty(), question).ifEmpty { pages }
                    if (selected.isEmpty()) return "No matching page in the manual: $index"
                }
            }
            return coroutineScope {
                val external = url?.let {
                    async { attempt(6500) { mcpReference(it, platform, pages.first(), get) } }
                }
                val results = selected.map { page ->
                    async {
                        val cached = lock.withLock {
                            cache[page.url]?.takeIf { !fresh && it.at.elapsedNow().inWholeSeconds < 600 }
                        }
                        val text = cached?.text ?: attempt(3500) {
                            val loaded = pageText(get(page.source, null, null, null).text)
                            require(loaded.isNotBlank())
                            if (loaded.length <= 256 * 1024) lock.withLock {
                                if (cache.size >= 8) cache.remove(cache.keys.first())
                                cache[page.url] = CachedPage(loaded)
                            }
                            loaded
                        }
                        if (text == null) "Page unavailable, link only: ${page.url}"
                        else "${page.url}\n${passage(text, question)}"
                    }
                }
                val docs = results.map { it.await() }
                val extra = external?.await()
                unavailable = external != null && extra == null
                (docs + listOfNotNull(extra)).joinToString("\n\n")
            }
        } finally {
            if (http.isInitialized()) http.value.close()
        }
    }
}

private suspend fun attempt(timeout: Long, read: suspend () -> String): String? = try {
    withTimeoutOrNull(timeout) { read() }
} catch (_: CancellationException) {
    currentCoroutineContext().ensureActive()
    null
} catch (_: Exception) {
    currentCoroutineContext().ensureActive()
    null
}
