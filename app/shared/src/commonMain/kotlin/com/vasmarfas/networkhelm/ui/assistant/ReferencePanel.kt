package com.vasmarfas.networkhelm.ui.assistant

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.packs.bundledPacks
import com.vasmarfas.networkhelm.packs.packName
import com.vasmarfas.networkhelm.ui.files.LocalFileExchange
import com.vasmarfas.networkhelm.ui.fleet.HintLine
import com.vasmarfas.networkhelm.ui.fleet.Panel
import com.vasmarfas.networkhelm.ui.kit.Button
import com.vasmarfas.networkhelm.ui.kit.Labeled
import com.vasmarfas.networkhelm.ui.kit.TextField
import com.vasmarfas.networkhelm.ui.kit.Toggle
import com.vasmarfas.networkhelm.ui.theme.Theme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.assistant_endpoint
import networkhelm.app.shared.generated.resources.assistant_manual
import networkhelm.app.shared.generated.resources.assistant_manual_bad
import networkhelm.app.shared.generated.resources.assistant_manual_hint
import networkhelm.app.shared.generated.resources.assistant_manual_remove
import networkhelm.app.shared.generated.resources.assistant_mcp
import networkhelm.app.shared.generated.resources.assistant_mcp_bad
import networkhelm.app.shared.generated.resources.assistant_mcp_hint
import networkhelm.app.shared.generated.resources.assistant_mcp_unavailable
import networkhelm.app.shared.generated.resources.assistant_reference
import networkhelm.app.shared.generated.resources.assistant_reference_hint

private const val MAX_DOCUMENT = 2 * 1024 * 1024
private val separators = Regex("[^a-zа-яё0-9]+")
private val ignore = setOf("the", "and", "for", "how", "why", "как", "или", "что", "для", "почему", "при", "мне")

internal fun words(question: String) = question.lowercase().split(separators).asSequence()
    .filter { it.length in 3..64 && it !in ignore }.distinct().take(24).toList()

internal class Manual(val name: String, bytes: ByteArray) {
    private val chunks: List<String>

    init {
        require(bytes.size in 1..MAX_DOCUMENT && name.substringAfterLast('.').lowercase() in setOf("md", "txt"))
        val text = bytes.decodeToString(throwOnInvalidSequence = true).trim()
        require(text.isNotEmpty() && '\u0000' !in text)
        chunks = text.chunked(1400)
    }

    fun excerpt(question: String): String {
        if (chunks.size <= 3) return chunks.joinToString("")
        val terms = words(question)
        val ranked = chunks.indices.map { index ->
            val part = chunks[index].lowercase()
            index to terms.count { it in part }
        }.filter { it.second > 0 }.sortedByDescending { it.second }.take(3)
        return ranked.sortedBy { it.first }.joinToString("\n") { (index, _) -> "[${index + 1}] " + chunks[index] }
    }
}

internal fun assistantReference(platform: Platform?, manual: Manual?, question: String, pages: String? = null) = buildString {
    if (platform != null) {
        if (pages != null) appendLine(pages)
        else for (page in referencePages(platform, question)) appendLine("Offline link: ${page.url}")
        val terms = words(question)
        if (terms.isNotEmpty()) {
            val matches = bundledPacks().values.asSequence().filter { it.platform == platform.packName }
                .flatMap { it.paths.entries }.distinctBy { it.key }
                .map { entry -> entry to terms.count { it in entry.key.lowercase() } }
                .filter { it.second > 0 }.sortedByDescending { it.second }.take(5)
            for ((entry, _) in matches) {
                appendLine("NetworkHelm form: ${entry.key} ${entry.value.columns.take(16).joinToString(", ")}")
            }
        }
    }
    if (manual != null) {
        val excerpt = manual.excerpt(question)
        if (excerpt.isNotBlank()) appendLine("Local reference:\n$excerpt")
    }
}

@Composable
internal fun ReferencePanel(a: Assistant, enabled: Boolean) {
    val files = LocalFileExchange.current
    val scope = rememberCoroutineScope()
    var reading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    Panel {
        if (a.target != null) Toggle(a.references, stringResource(Res.string.assistant_reference),
            stringResource(Res.string.assistant_reference_hint), "assistant-reference", enabled) { on ->
            a.rememberOptions { it.copy(assistantDocs = on) }
        }
        val docs = a.documentation
        if (a.references && a.target?.session?.device?.platform?.let(::supportsMcp) == true) {
            Toggle(docs.mcp, stringResource(Res.string.assistant_mcp), stringResource(Res.string.assistant_mcp_hint),
                "assistant-mcp", enabled) { on ->
                docs.mcp = on
                a.rememberOptions { it.copy(assistantMcp = on) }
            }
            if (docs.mcp) {
                Labeled(stringResource(Res.string.assistant_endpoint)) {
                    TextField(docs.endpoint, Modifier.fillMaxWidth().testTag("assistant-mcp-url"), enabled = enabled, mono = true)
                }
                if (!validMcpUrl(docs.endpoint.text.toString().trim())) {
                    Text(stringResource(Res.string.assistant_mcp_bad), color = Theme.palette.danger)
                } else if (docs.unavailable) {
                    Text(stringResource(Res.string.assistant_mcp_unavailable), color = Theme.palette.danger)
                }
            }
        }
        val manual = a.manual
        if (manual != null) Text(manual.name, style = Theme.type.strong)
        HintLine(stringResource(Res.string.assistant_manual_hint))
        if (failed) Text(stringResource(Res.string.assistant_manual_bad), color = Theme.palette.danger)
        Button(stringResource(if (manual == null) Res.string.assistant_manual else Res.string.assistant_manual_remove), {
            failed = false
            if (manual != null) a.manual = null
            else scope.launch {
                reading = true
                try {
                    val picked = files.pick()
                    if (picked.isEmpty()) return@launch
                    val file = picked.single()
                    require((file.size ?: 0) <= MAX_DOCUMENT)
                    val bytes = file.read()
                    a.manual = withContext(Dispatchers.Default) { Manual(file.name, bytes) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failed = true
                } finally {
                    reading = false
                }
            }
        }, Modifier.fillMaxWidth().testTag("assistant-manual"), enabled = enabled && !reading)
    }
}
