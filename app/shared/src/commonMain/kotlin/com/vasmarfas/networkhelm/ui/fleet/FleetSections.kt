package com.vasmarfas.networkhelm.ui.fleet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Activity
import com.composables.icons.lucide.Bookmark
import com.composables.icons.lucide.Files
import com.composables.icons.lucide.Gauge
import com.composables.icons.lucide.History
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Monitor
import com.composables.icons.lucide.Network
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.vasmarfas.networkhelm.ui.kit.IconButton
import com.vasmarfas.networkhelm.ui.kit.ScrollArea
import com.vasmarfas.networkhelm.ui.kit.dialogPanel
import com.vasmarfas.networkhelm.ui.kit.hand
import com.vasmarfas.networkhelm.ui.kit.scrim
import com.vasmarfas.networkhelm.ui.theme.Theme
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.fleet_close
import networkhelm.app.shared.generated.resources.fleet_guide_copies
import networkhelm.app.shared.generated.resources.fleet_guide_dashboard
import networkhelm.app.shared.generated.resources.fleet_guide_devices
import networkhelm.app.shared.generated.resources.fleet_guide_events
import networkhelm.app.shared.generated.resources.fleet_guide_history
import networkhelm.app.shared.generated.resources.fleet_guide_map
import networkhelm.app.shared.generated.resources.fleet_guide_saved
import networkhelm.app.shared.generated.resources.fleet_workspace

@Composable
internal fun FleetSections(fleet: Fleet) {
    val p = Theme.palette
    val close = { fleet.sectionsShown = false }
    Box(Modifier.fillMaxSize().scrim(p.workspace.copy(alpha = 0.72f), close), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 570.dp).fillMaxWidth().padding(12.dp).dialogPanel(12.dp).testTag("fleet-navigation"),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.fleet_workspace), Modifier.weight(1f), style = Theme.type.section)
                IconButton(Lucide.X, stringResource(Res.string.fleet_close), close, Modifier.testTag("fleet-sections-close"))
            }
            ScrollArea(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (page in FleetPage.entries) {
                    val (icon, description) = when (page) {
                        FleetPage.Dashboard -> Lucide.Gauge to Res.string.fleet_guide_dashboard
                        FleetPage.Saved -> Lucide.Bookmark to Res.string.fleet_guide_saved
                        FleetPage.Devices -> Lucide.Monitor to Res.string.fleet_guide_devices
                        FleetPage.Map -> Lucide.Network to Res.string.fleet_guide_map
                        FleetPage.Events -> Lucide.Activity to Res.string.fleet_guide_events
                        FleetPage.History -> Lucide.History to Res.string.fleet_guide_history
                        FleetPage.Copies -> Lucide.Files to Res.string.fleet_guide_copies
                    }
                    val current = page == fleet.page
                    Row(
                        Modifier.fillMaxWidth().background(if (current) p.selection else p.raised, RoundedCornerShape(Theme.metrics.radius))
                            .semantics { selected = current }.clickable(role = Role.Button) {
                                fleet.opened = true
                                fleet.page = page
                                close()
                            }.hand().testTag("fleet-section-" + page.name).padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        UnstyledIcon(icon, null, Modifier.size(20.dp), tint = if (current) p.text else p.accent)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(stringResource(page.title()), style = Theme.type.strong)
                            Text(stringResource(description), color = if (current) p.text else p.muted, style = Theme.type.small)
                        }
                    }
                }
            }
        }
    }
}
