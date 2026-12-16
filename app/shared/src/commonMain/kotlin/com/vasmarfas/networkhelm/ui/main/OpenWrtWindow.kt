package com.vasmarfas.networkhelm.ui.main

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.openwrt.OpenWrtPanel
import com.vasmarfas.networkhelm.ssh.Forwarding
import com.vasmarfas.networkhelm.transport.listenTcp
import com.vasmarfas.networkhelm.transport.tcpListening
import com.vasmarfas.networkhelm.ui.kit.IconButton
import com.vasmarfas.networkhelm.ui.kit.LocalCompact
import com.vasmarfas.networkhelm.ui.kit.ToolbarButton
import com.vasmarfas.networkhelm.ui.theme.Theme
import com.vasmarfas.networkhelm.ui.workspace.ResizeGrip
import com.vasmarfas.networkhelm.ui.workspace.WindowState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.openwrt_service_auto
import networkhelm.app.shared.generated.resources.openwrt_service_manual
import networkhelm.app.shared.generated.resources.openwrt_service_running
import networkhelm.app.shared.generated.resources.openwrt_service_stopped
import networkhelm.app.shared.generated.resources.openwrt_web_address
import networkhelm.app.shared.generated.resources.openwrt_web_background
import networkhelm.app.shared.generated.resources.openwrt_web_blocked
import networkhelm.app.shared.generated.resources.openwrt_web_browser
import networkhelm.app.shared.generated.resources.openwrt_web_direct
import networkhelm.app.shared.generated.resources.openwrt_web_external_error
import networkhelm.app.shared.generated.resources.openwrt_web_failed
import networkhelm.app.shared.generated.resources.openwrt_web_home
import networkhelm.app.shared.generated.resources.openwrt_web_login
import networkhelm.app.shared.generated.resources.openwrt_web_only
import networkhelm.app.shared.generated.resources.openwrt_web_reload
import networkhelm.app.shared.generated.resources.openwrt_web_risk
import networkhelm.app.shared.generated.resources.openwrt_web_tunnel
import networkhelm.app.shared.generated.resources.openwrt_web_unavailable
import networkhelm.app.shared.generated.resources.openwrt_web_untrusted
import networkhelm.app.shared.generated.resources.openwrt_web_verify
import networkhelm.app.shared.generated.resources.window_loading

internal enum class LuciFailure { Blocked, Unavailable, Failed }

@Composable
internal expect fun LuciWeb(url: String, allowUntrusted: Boolean, modifier: Modifier, onFailure: (LuciFailure) -> Unit)

internal val LocalWebShown = compositionLocalOf { false }

@Composable
internal fun OpenWrtWindow(tab: RouterTab, window: WindowState, content: @Composable () -> Unit) {
    val id = window.id
    if (!tab.isOpenWrt) {
        content()
        return
    }
    val path = tab.panelPath(id)
    val own = tab.panelWindows[id]
    if (own == null && path == null) {
        content()
        return
    }
    val pages = tab.panels
    val page = own ?: path?.let { pages?.pageFor(it) }
    val config = path?.substringBefore('/')
    val host = tab.panelHost
    val luci = pages?.url(host, page?.path.orEmpty(), config)
    val extra = page?.let { pages?.serviceUrl(host, it.path) }
    val service = page?.path?.takeIf { it.startsWith("admin/services/") && id !in tab.items }
        ?.substringAfter("admin/services/")?.substringBefore('/')
    val lists = remember(service, own, tab.menu) {
        val offered = service?.let(::serviceLists).orEmpty()
        if (extra != null && own != null && tab.panelEntries(own).isEmpty()) offered - ServiceList.Settings else offered
    }
    var list by remember(lists) { mutableStateOf(lists.firstOrNull() ?: ServiceList.Settings) }
    val details = service != null && list != ServiceList.Settings
    val web = tab.webShown[id] == true
    val active = window == tab.workspace.active && !window.minimized
    var standalone by remember(extra) { mutableStateOf(false) }
    val url = if (web && standalone) extra else luci
    val ssh = tab.panelSession.ssh?.takeIf { tcpListening && it.canForward && pages?.port == null }
    var tunnel by remember(ssh, host) { mutableStateOf(ssh != null) }
    var allowUntrusted by remember(url) { mutableStateOf(false) }
    val browser = LocalUriHandler.current
    var reload by remember(url) { mutableIntStateOf(0) }
    var failure by remember(url, reload, web, tunnel, allowUntrusted) { mutableStateOf<LuciFailure?>(null) }
    var externalFailed by remember(url, web) { mutableStateOf(false) }
    fun external(address: String) {
        externalFailed = try {
            browser.openUri(address)
            false
        } catch (e: IllegalArgumentException) {
            true
        } catch (e: IllegalStateException) {
            true
        }
    }
    val palette = Theme.palette
    val open = stringResource(Res.string.openwrt_web_browser)
    Column(Modifier.fillMaxSize()) {
        if (pages != null) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ToolbarButton("NH", null, { tab.webShown.remove(id) }, Modifier.testTag("panel-nh"), active = !web)
                ToolbarButton("Web", null, { tab.webShown[id] = true }, Modifier.testTag("panel-web"), active = web)
                val title = page?.title ?: "LuCI"
                Text(if (web) "$title ($host)" else title, Modifier.weight(1f), color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (web) IconButton(Lucide.RefreshCw, stringResource(Res.string.openwrt_web_reload), { reload++ })
                if (url != null) IconButton(Lucide.ExternalLink, open, { external(url) }, Modifier.testTag("panel-browser"))
            }
            if (externalFailed) Text(stringResource(Res.string.openwrt_web_external_error), Modifier.padding(6.dp), color = palette.muted)
            if (web && (extra != null || ssh != null || allowUntrusted)) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (extra != null) {
                        val name = if (page.path.endsWith("/mihomo")) "MetaCubeXD" else page.title
                        ToolbarButton("LuCI", null, { standalone = false }, active = !standalone)
                        ToolbarButton(name, null, { standalone = true }, Modifier.testTag("panel-service"), active = standalone)
                    }
                    if (ssh != null) {
                        ToolbarButton(stringResource(Res.string.openwrt_web_tunnel), null, { tunnel = true }, active = tunnel)
                        ToolbarButton(stringResource(Res.string.openwrt_web_direct), null, { tunnel = false }, active = !tunnel)
                    }
                }
            }
            if (web && allowUntrusted && !tunnel) {
                ToolbarButton(stringResource(Res.string.openwrt_web_verify), null, { allowUntrusted = false }, Modifier.padding(horizontal = 6.dp).testTag("panel-verify"))
            }
            if (!web && service != null) {
                ServiceTabs(lists, list) { list = it }
                if (active) ServiceState(tab, service)
            }
        }
        if (web || details) LaunchedEffect(window) { window.shown = true }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (own == null) {
                CompositionLocalProvider(LocalWebShown provides (web || details)) {
                    Box(Modifier.fillMaxSize().layout { measurable, constraints ->
                        val child = measurable.measure(constraints)
                        layout(child.width, child.height) { if (!web && !details) child.place(0, 0) }
                    }) { content() }
                }
            } else if (!web && !details) {
                PanelSummary(tab, own)
            }
            if (!web && details) OpenWrtServiceView(tab, service, list, active)
            if (web) {
                val visible = active || !window.minimized && !window.maximized && tab.workspace.windows
                    .dropWhile { it != window }.drop(1).none { other ->
                        !other.minimized && (other.maximized ||
                            other.position.x < window.position.x + window.size.width && other.position.x + other.size.width > window.position.x &&
                            other.position.y < window.position.y + window.size.height && other.position.y + other.size.height > window.position.y)
                    }
                val reason = when {
                    url == null -> Res.string.openwrt_web_address
                    !visible -> Res.string.openwrt_web_background
                    failure == LuciFailure.Blocked -> Res.string.openwrt_web_blocked
                    failure == LuciFailure.Unavailable -> Res.string.openwrt_web_unavailable
                    failure == LuciFailure.Failed -> Res.string.openwrt_web_failed
                    else -> null
                }
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (page == null) Text(stringResource(Res.string.openwrt_web_home), Modifier.padding(horizontal = 8.dp), color = palette.muted)
                    if (visible && !standalone) Text(stringResource(Res.string.openwrt_web_login), Modifier.padding(horizontal = 8.dp), color = palette.muted)
                    if (reason != null) {
                        Column(Modifier.verticalScroll(rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(reason), color = palette.muted)
                            if (url != null && visible) {
                                Text(url, color = palette.muted)
                                if (failure == LuciFailure.Failed && !tunnel && !allowUntrusted && url.startsWith("https://")) {
                                    Text(stringResource(Res.string.openwrt_web_risk), color = palette.text)
                                    ToolbarButton(stringResource(Res.string.openwrt_web_untrusted), null, { allowUntrusted = true }, Modifier.testTag("panel-trust"))
                                }
                                ToolbarButton(open, Lucide.ExternalLink, { external(url) })
                            }
                        }
                    } else if (url != null) {
                        key(url, reload, tunnel, allowUntrusted) {
                            var target by remember { mutableStateOf(url.takeUnless { tunnel }) }
                            if (tunnel && ssh != null) LaunchedEffect(ssh) {
                                try {
                                    val remote = if (standalone) host else "127.0.0.1"
                                    val port = if (standalone) url.substringAfter("://").substringBefore('/').substringAfterLast(':').toInt() else 80
                                    val forward = Forwarding(ssh, listenTcp("127.0.0.1", 0), remote, port)
                                    try {
                                        launch { forward.serve() }
                                        target = "http://127.0.0.1:${forward.localPort}/" + url.substringAfter("://").substringAfter('/')
                                        awaitCancellation()
                                    } finally {
                                        forward.close()
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    failure = LuciFailure.Failed
                                }
                            }
                            val address = target
                            if (address != null) {
                                val grip = if (window.maximized || LocalCompact.current) 0.dp else ResizeGrip
                                val frame = Modifier.weight(1f).fillMaxWidth().padding(start = grip, end = grip, bottom = grip)
                                LuciWeb(address, allowUntrusted && !tunnel, frame) { failure = it }
                            } else Text(stringResource(Res.string.window_loading), Modifier.padding(8.dp), color = palette.muted)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ServiceState(tab: RouterTab, service: String) {
    var row by remember(service) { mutableStateOf<Item?>(null) }
    LaunchedEffect(service) {
        row = try {
            tab.panelSession.get(MenuPath.parse("status/services"), service)
        } catch (e: DeviceException) {
            null
        }
    }
    fun flag(key: String) = when (row?.get(key)) {
        in ValueType.Flag.on -> true
        "0", "no", "false", "off", "disabled" -> false
        else -> null
    }
    val info = listOfNotNull(
        flag("running")?.let { stringResource(if (it) Res.string.openwrt_service_running else Res.string.openwrt_service_stopped) },
        flag("enabled")?.let { stringResource(if (it) Res.string.openwrt_service_auto else Res.string.openwrt_service_manual) },
    )
    if (info.isNotEmpty()) Text(info.joinToString(" / "), Modifier.padding(6.dp, 3.dp), color = Theme.palette.muted)
}

@Composable
private fun PanelSummary(tab: RouterTab, panel: OpenWrtPanel) {
    val entries = remember(tab.menu, panel) { tab.panelEntries(panel) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(panel.title, color = Theme.palette.text)
        if (entries.isEmpty()) Text(stringResource(Res.string.openwrt_web_only), color = Theme.palette.muted)
        entries.forEach { entry -> ToolbarButton(entry.title, null, { tab.open(entry) }) }
    }
}
