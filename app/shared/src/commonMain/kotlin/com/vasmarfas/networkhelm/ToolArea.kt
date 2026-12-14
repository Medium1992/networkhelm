package com.vasmarfas.networkhelm

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.AppWindow
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquare
import com.composables.icons.lucide.Network
import com.composables.icons.lucide.PanelRight
import com.vasmarfas.networkhelm.ui.assistant.AssistantScreen
import com.vasmarfas.networkhelm.ui.fleet.FleetScreen
import com.vasmarfas.networkhelm.ui.kit.Button
import com.vasmarfas.networkhelm.ui.kit.CompactWidth
import com.vasmarfas.networkhelm.ui.kit.IconButton
import com.vasmarfas.networkhelm.ui.kit.LocalCompact
import com.vasmarfas.networkhelm.ui.main.RouterTab
import com.vasmarfas.networkhelm.ui.theme.Theme
import com.vasmarfas.networkhelm.ui.workspace.InternalWindow
import com.vasmarfas.networkhelm.ui.workspace.WindowState
import com.vasmarfas.networkhelm.ui.workspace.WorkspaceState
import com.vasmarfas.networkhelm.ui.workspace.resizeIcon
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.assistant_title
import networkhelm.app.shared.generated.resources.fleet_workspace
import networkhelm.app.shared.generated.resources.tool_dock
import networkhelm.app.shared.generated.resources.tool_float

internal val LocalToolContent = compositionLocalOf<(@Composable (WindowState) -> Unit)?> { null }
private val LocalCanDock = compositionLocalOf { true }

@Composable
internal fun PlacementButton(shell: Shell, floating: Boolean) {
    val chat = shell.chatInFront
    if (shell.fleetShown && shell.assistantShown) {
        IconButton(
            if (chat) Lucide.Network else Lucide.MessageSquare,
            stringResource(if (chat) Res.string.fleet_workspace else Res.string.assistant_title),
            { if (chat) shell.showFleet(shell.toolHost) else shell.showAssistant(shell.toolHost) },
            Modifier.testTag("tool-switch"),
        )
    }
    if (LocalCanDock.current) IconButton(
        if (floating) Lucide.PanelRight else Lucide.AppWindow,
        stringResource(if (floating) Res.string.tool_dock else Res.string.tool_float),
        {
            shell.scope.launch {
                shell.settings.arrange { if (chat) it.copy(assistantWindow = !floating) else it.copy(fleetWindow = !floating) }
            }
        },
        Modifier.testTag("tool-placement"),
    )
}

@Composable
internal fun ToolArea(shell: Shell, host: RouterTab? = null, content: @Composable ColumnScope.() -> Unit) {
    val chat = shell.chatInFront
    val settings = shell.settings.current
    val visible = shell.toolHost === host && (chat || shell.fleetShown)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val current = (host ?: shell.routers.getOrNull(shell.selected))?.workspace
        val canDock = current == null || maxWidth >= 720.dp
        val floating = !canDock || if (chat) settings.assistantWindow else settings.fleetWindow
        val p = Theme.palette
        val room = DpSize(maxWidth, maxHeight)
        val high = if (maxWidth >= 720.dp) maxWidth - 340.dp else (maxWidth - 16.dp).coerceAtLeast(0.dp)
        val low = minOf(high, 350.dp)
        var dragged by remember(chat, visible, floating) { mutableStateOf<Dp?>(null) }
        val preferred = if (chat) settings.assistantWidth ?: 438f else settings.fleetWidth ?: 620f
        val width = (dragged ?: preferred.dp).coerceIn(low, high)
        val reserve = if (visible && !floating && maxWidth >= 720.dp) width else 0.dp
        val body: @Composable (Boolean) -> Unit = { inWindow ->
            val tag = if (inWindow) Modifier.testTag("tool-window") else Modifier
            BoxWithConstraints(Modifier.fillMaxSize().then(tag).background(Theme.palette.workspace).pointerInput(Unit) { detectTapGestures { } }) {
                CompositionLocalProvider(LocalCompact provides (LocalCompact.current || maxWidth < CompactWidth), LocalCanDock provides canDock) {
                    if (shell.assistantShown) Shown(shell.chatInFront) { AssistantScreen(shell, inWindow) }
                    if (shell.fleetShown) Shown(!shell.chatInFront) { FleetScreen(shell, inWindow) }
                }
            }
        }
        val compact = LocalCompact.current || maxWidth - reserve < CompactWidth
        val workspace = current.takeIf { visible && floating }
        val draw: (@Composable (WindowState) -> Unit)? = if (workspace == null) null else { window ->
            if (workspace.tool === window) body(true)
        }
        CompositionLocalProvider(LocalCompact provides compact, LocalToolContent provides draw) {
            Column(Modifier.fillMaxSize().padding(end = reserve).background(p.workspace), content = content)
        }
        if (visible) key(chat) {
            if (!floating) {
                val shown by rememberUpdatedState(width)
                Row(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(width).testTag("tool-dock")) {
                    Box(Modifier.width(6.dp).fillMaxHeight().background(p.line).pointerHoverIcon(resizeIcon(1, 0))
                        .testTag("tool-edge").pointerInput(low, high) {
                            detectHorizontalDragGestures(onDragEnd = {
                                dragged?.let { kept ->
                                    shell.scope.launch {
                                        shell.settings.arrange { if (chat) it.copy(assistantWidth = kept.value) else it.copy(fleetWidth = kept.value) }
                                    }
                                }
                            }) { change, distance ->
                                change.consume()
                                dragged = ((dragged ?: shown) - distance.toDp()).coerceIn(low, high)
                            }
                        })
                    Box(Modifier.weight(1f)) { body(false) }
                }
            } else {
                val title = stringResource(if (chat) Res.string.assistant_title else Res.string.fleet_workspace)
                val space = workspace ?: remember { WorkspaceState() }
                var measured by remember(space) { mutableStateOf(workspace == null) }
                LaunchedEffect(space) {
                    if (!measured) withFrameNanos { measured = true }
                }
                if (measured) DisposableEffect(space) {
                    val area = space.viewport ?: room
                    val size = DpSize(minOf(if (chat) 660.dp else 1080.dp, area.width * 0.94f), minOf(780.dp, area.height * 0.92f))
                    val left = (area.width - size.width) * if (chat) 0.9f else 0.5f
                    val window = space.openTool(title, DpOffset(left, (area.height - size.height) / 2), size) {
                        if (chat) shell.assistant.close() else shell.fleetShown = false
                    }
                    onDispose { space.detachTool(window) }
                }
                val window = space.tool
                if (window != null) LaunchedEffect(window, title) { window.title = title }
                if (window != null && workspace == null) {
                    LaunchedEffect(room, window.position, window.size, window.maximized) { space.keepInside(room) }
                    Shown(!shell.toolMinimized) {
                        InternalWindow(window, true, room, { 0 to 0 }, {}, { shell.toolMinimized = true }, null, null, {
                            space.close(window)
                        }, null) { body(true) }
                    }
                    if (shell.toolMinimized) {
                        Button(title, { shell.toolMinimized = false }, Modifier.align(Alignment.BottomEnd).padding(6.dp).testTag("tool-restore"))
                    }
                }
            }
        }
    }
}
