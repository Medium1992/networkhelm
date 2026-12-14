package com.vasmarfas.networkhelm.ui.about

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Cable
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Monitor
import com.composables.icons.lucide.Network
import com.composables.icons.lucide.Save
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.Wrench
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.vasmarfas.networkhelm.Shell
import com.vasmarfas.networkhelm.demo.demoHosts
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.ui.kit.Button
import com.vasmarfas.networkhelm.ui.kit.ScrollArea
import com.vasmarfas.networkhelm.ui.kit.dialogPanel
import com.vasmarfas.networkhelm.ui.kit.scrim
import com.vasmarfas.networkhelm.ui.theme.Theme
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.connect
import networkhelm.app.shared.generated.resources.connect_save
import networkhelm.app.shared.generated.resources.fleet_title
import networkhelm.app.shared.generated.resources.guide_address
import networkhelm.app.shared.generated.resources.guide_connect
import networkhelm.app.shared.generated.resources.guide_demo
import networkhelm.app.shared.generated.resources.guide_devices
import networkhelm.app.shared.generated.resources.guide_find
import networkhelm.app.shared.generated.resources.guide_finish
import networkhelm.app.shared.generated.resources.guide_fleet
import networkhelm.app.shared.generated.resources.guide_help
import networkhelm.app.shared.generated.resources.guide_local
import networkhelm.app.shared.generated.resources.guide_next
import networkhelm.app.shared.generated.resources.guide_replay
import networkhelm.app.shared.generated.resources.guide_save
import networkhelm.app.shared.generated.resources.guide_search
import networkhelm.app.shared.generated.resources.guide_settings
import networkhelm.app.shared.generated.resources.guide_skip
import networkhelm.app.shared.generated.resources.guide_step
import networkhelm.app.shared.generated.resources.guide_tools
import networkhelm.app.shared.generated.resources.guide_try
import networkhelm.app.shared.generated.resources.main_about
import networkhelm.app.shared.generated.resources.main_back
import networkhelm.app.shared.generated.resources.main_search
import networkhelm.app.shared.generated.resources.settings_title
import networkhelm.app.shared.generated.resources.tools_title

private val titles = listOf(Res.string.guide_connect, Res.string.guide_find, Res.string.guide_fleet, Res.string.guide_help)

@Composable
internal fun StartGuide(shell: Shell, step: Int) {
    val p = Theme.palette
    val close = { shell.guideStep = null }
    val last = step == titles.lastIndex
    Box(Modifier.fillMaxSize().scrim(p.workspace.copy(alpha = 0.72f), close), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 508.dp).fillMaxWidth().padding(12.dp).dialogPanel(16.dp).testTag("guide"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("NetworkHelm", Modifier.weight(1f), style = Theme.type.strong)
                Text(stringResource(Res.string.guide_step, step + 1, titles.size), style = Theme.type.small, color = p.muted)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                repeat(titles.size) {
                    Box(Modifier.weight(1f).height(3.dp).background(if (it <= step) p.accent else p.line))
                }
            }
            key(step) {
                ScrollArea(Modifier.weight(1f, fill = false).testTag("guide-$step"), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(stringResource(titles[step]), style = Theme.type.strong.copy(fontSize = Theme.type.body.fontSize * 1.28f))
                    when (step) {
                        0 -> {
                            Hint(Lucide.Cable, Res.string.connect, Res.string.guide_address)
                            Hint(Lucide.Monitor, Res.string.guide_try, Res.string.guide_local)
                        }
                        1 -> {
                            Hint(Lucide.Search, Res.string.main_search, Res.string.guide_search)
                            Hint(Lucide.Wrench, Res.string.tools_title, Res.string.guide_tools)
                        }
                        2 -> {
                            Hint(Lucide.Save, Res.string.connect_save, Res.string.guide_save)
                            Hint(Lucide.Network, Res.string.fleet_title, Res.string.guide_devices)
                        }
                        3 -> {
                            Hint(Lucide.Settings, Res.string.settings_title, Res.string.guide_settings)
                            Hint(Lucide.Info, Res.string.main_about, Res.string.guide_replay)
                        }
                    }
                    if (step == 0 || last) {
                        Button(stringResource(Res.string.guide_demo), {
                            shell.openDemo(demoHosts.getValue(Platform.RouterOs))
                        }, Modifier.fillMaxWidth().testTag("guide-demo"))
                    }
                }
            }
            FlowRow(
                Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                if (!last) Button(stringResource(Res.string.guide_skip), close, Modifier.testTag("guide-skip"))
                if (step > 0) Button(stringResource(Res.string.main_back), { shell.guideStep = step - 1 }, Modifier.testTag("guide-back"))
                Button(stringResource(if (last) Res.string.guide_finish else Res.string.guide_next), {
                    shell.guideStep = if (last) null else step + 1
                }, Modifier.testTag("guide-next"), primary = true)
            }
        }
    }
}

@Composable
private fun Hint(icon: ImageVector, label: StringResource, body: StringResource) {
    val p = Theme.palette
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(36.dp).background(p.raised, RoundedCornerShape(Theme.metrics.radius)), contentAlignment = Alignment.Center) {
            UnstyledIcon(icon, null, Modifier.size(20.dp), tint = p.accent)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(label), style = Theme.type.strong)
            Text(stringResource(body))
        }
    }
}
