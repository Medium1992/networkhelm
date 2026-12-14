package com.vasmarfas.networkhelm.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.appVersion
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.session.TableRows
import com.vasmarfas.networkhelm.session.tableRows
import com.vasmarfas.networkhelm.ui.kit.Button
import com.vasmarfas.networkhelm.ui.kit.dialogPanel
import com.vasmarfas.networkhelm.ui.kit.rememberCopier
import com.vasmarfas.networkhelm.ui.kit.scrim
import com.vasmarfas.networkhelm.ui.theme.Theme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.form_close
import networkhelm.app.shared.generated.resources.list_copy
import networkhelm.app.shared.generated.resources.table_age
import networkhelm.app.shared.generated.resources.table_category_by
import networkhelm.app.shared.generated.resources.table_changes
import networkhelm.app.shared.generated.resources.table_checking
import networkhelm.app.shared.generated.resources.table_descriptions
import networkhelm.app.shared.generated.resources.table_first
import networkhelm.app.shared.generated.resources.table_full
import networkhelm.app.shared.generated.resources.table_incomplete
import networkhelm.app.shared.generated.resources.table_login
import networkhelm.app.shared.generated.resources.table_menu
import networkhelm.app.shared.generated.resources.table_ms
import networkhelm.app.shared.generated.resources.table_pages
import networkhelm.app.shared.generated.resources.table_retries
import networkhelm.app.shared.generated.resources.table_rows
import networkhelm.app.shared.generated.resources.table_timing
import networkhelm.app.shared.generated.resources.table_usage
import networkhelm.app.shared.generated.resources.table_views
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

internal enum class TableTool(val title: StringResource) {
    Timing(Res.string.table_timing),
    Views(Res.string.table_views),
    Categories(Res.string.table_category_by),
    Changes(Res.string.table_changes),
    Usage(Res.string.table_usage),
}

internal data class ReadTimes(val first: Long? = null, val full: Long? = null, val pages: Int = 0, val restarts: Int = 0)

internal class TableStart(val session: DeviceSession, val tab: WindowTab, scope: CoroutineScope) {
    val timer = TableTimer(tab.recall?.age("${tab.path}|null"))
    private val ready = flow { emitAll(session.watch(tab.path)) }
        .onEach(timer::record).tableRows(150.milliseconds)
        .map { Result.success(it) }.catch {
            if (it !is Exception) throw it
            emit(Result.failure(it))
        }.flowOn(Dispatchers.Default).buffer(Channel.CONFLATED).produceIn(scope)
    val outline = scope.async(Dispatchers.Default) {
        try {
            Result.success(session.outline(tab.path))
        } catch (e: DeviceException) {
            Result.failure(e)
        }
    }
    private val expiry = scope.launch {
        delay(3000)
        outline.cancel()
        ready.cancel()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val schema: MenuSchema? get() = if (outline.isCompleted && !outline.isCancelled) outline.getCompleted().getOrNull() else null
    private var first: Result<TableRows>? = null
    val initial get() = first?.getOrNull()
    val rows = ready.consumeAsFlow().onStart {
        expiry.cancel()
        val error = first?.exceptionOrNull()
        first = null
        if (error != null) throw error
    }.map { it.getOrThrow() }
    val waiting get() = expiry.isActive

    fun claim() {
        first = ready.tryReceive().getOrNull()
    }

    fun cancel() {
        expiry.cancel()
        outline.cancel()
        ready.cancel()
    }
}

internal class TableTimer(val age: Long?, private val time: TimeSource = TimeSource.Monotonic) {
    val times = MutableStateFlow(ReadTimes())
    private var start = time.markNow()

    fun record(event: ListEvent) {
        val old = times.value
        when (event) {
            is ListEvent.Progress -> {
                if (event.read == 0) {
                    if (old.pages != 0 || old.full != null) {
                        start = time.markNow()
                        times.value = ReadTimes(restarts = old.restarts + 1)
                    }
                } else if (event.added.isNotEmpty()) {
                    times.value = old.copy(first = old.first ?: start.elapsedNow().inWholeMilliseconds, pages = old.pages + 1)
                }
            }
            is ListEvent.Snapshot -> if (old.full == null) {
                val now = start.elapsedNow().inWholeMilliseconds
                times.value = old.copy(first = old.first ?: now.takeIf { event.items.isNotEmpty() }, full = now)
            }
            else -> Unit
        }
    }
}

@Composable
internal fun ToolPanel(tool: TableTool, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Box(
        Modifier.fillMaxSize().scrim(Theme.palette.workspace.copy(alpha = 0.5f), close).testTag("tool-panel"),
        contentAlignment = Alignment.Center,
    ) {
        Column(Modifier.widthIn(max = 540.dp).dialogPanel(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(tool.title), Modifier.weight(1f), style = Theme.type.strong)
                Button(stringResource(Res.string.form_close), close, Modifier.testTag("close-tool"))
            }
            content()
        }
    }
}

@Composable
internal fun ColumnScope.TimingReport(timer: TableTimer, recall: Recall?, count: Int, refresh: Int, fresh: Boolean) {
    val times by timer.times.collectAsState()
    val lines = mutableListOf("NetworkHelm $appVersion")
    recall?.access?.let { lines += it }
    @Composable
    fun duration(label: StringResource, value: Long?) {
        if (value != null) lines += stringResource(label) + "  " + stringResource(Res.string.table_ms, value)
    }
    duration(Res.string.table_login, recall?.loginMs)
    duration(Res.string.table_menu, recall?.menuMs)
    duration(Res.string.table_descriptions, recall?.descriptionsMs)
    duration(Res.string.table_checking, recall?.checkingMs)
    duration(Res.string.table_age, timer.age)
    duration(Res.string.table_first, times.first)
    duration(Res.string.table_full, times.full)
    lines += stringResource(Res.string.table_pages) + "  " + times.pages
    lines += stringResource(Res.string.table_rows) + "  " + count
    lines += stringResource(Res.string.table_retries) + "  " + (refresh + times.restarts)
    if (!fresh) lines += stringResource(Res.string.table_incomplete)
    val report = lines.joinToString("\n")
    Text(report, Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).testTag("load-times"))
    val copier = rememberCopier()
    Button(stringResource(Res.string.list_copy), { copier.copy(report) })
}
