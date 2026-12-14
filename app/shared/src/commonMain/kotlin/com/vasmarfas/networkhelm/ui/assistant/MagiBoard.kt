package com.vasmarfas.networkhelm.ui.assistant

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.ui.theme.Theme
import com.vasmarfas.networkhelm.ui.theme.evaPanel
import com.vasmarfas.networkhelm.ui.theme.on
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.assistant_abstain
import networkhelm.app.shared.generated.resources.assistant_balthasar
import networkhelm.app.shared.generated.resources.assistant_casper
import networkhelm.app.shared.generated.resources.assistant_failed_vote
import networkhelm.app.shared.generated.resources.assistant_melchior
import networkhelm.app.shared.generated.resources.assistant_no
import networkhelm.app.shared.generated.resources.assistant_verdict
import networkhelm.app.shared.generated.resources.assistant_wait
import networkhelm.app.shared.generated.resources.assistant_yes
import org.jetbrains.compose.resources.stringResource

internal enum class Decision { Waiting, Failed, Yes, No, Abstain }

internal fun Response.decision() = when {
    error != null -> Decision.Failed
    reply == null -> Decision.Waiting
    reply?.vote == "yes" -> Decision.Yes
    reply?.vote == "no" -> Decision.No
    else -> Decision.Abstain
}

internal fun verdict(votes: List<Decision>): Decision = when {
    votes.size != 3 || Decision.Waiting in votes -> Decision.Waiting
    votes.count { it == Decision.Yes } >= 2 -> Decision.Yes
    votes.count { it == Decision.No } >= 2 -> Decision.No
    Decision.Failed in votes -> Decision.Failed
    else -> Decision.Abstain
}

@Composable
internal fun seatName(seat: Int) = stringResource(when (seat) {
    0 -> Res.string.assistant_melchior
    1 -> Res.string.assistant_balthasar
    else -> Res.string.assistant_casper
})

@Composable
internal fun Decision.title() = stringResource(when (this) {
    Decision.Waiting -> Res.string.assistant_wait
    Decision.Failed -> Res.string.assistant_failed_vote
    Decision.Yes -> Res.string.assistant_yes
    Decision.No -> Res.string.assistant_no
    Decision.Abstain -> Res.string.assistant_abstain
})

@Composable
private fun Decision.tint() = when (this) {
    Decision.Yes -> Theme.palette.success
    Decision.No -> Theme.palette.danger
    Decision.Failed -> Theme.palette.warning
    Decision.Waiting -> Theme.palette.accent
    Decision.Abstain -> Theme.palette.muted
}

@Composable
internal fun MagiBoard(names: List<String>, answers: List<Response>) {
    val p = Theme.palette
    val votes = List(3) { answers.getOrNull(it)?.decision() ?: Decision.Waiting }
    val decision = verdict(votes)
    val color = decision.tint()
    val tones = listOf(votes[0].tint(), votes[1].tint(), votes[2].tint())
    @Composable
    fun node(i: Int, modifier: Modifier) {
        val tone = tones[i]
        Column(
            modifier.heightIn(min = 72.dp).evaPanel(p, tone, hazard = votes[i] == Decision.Failed)
                .semantics(mergeDescendants = true) {}.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(seatName(i), style = Theme.type.mono, color = tone, textAlign = TextAlign.Center)
            Text(names.getOrNull(i).orEmpty(), style = Theme.type.small, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(votes[i].title(), style = Theme.type.strong, color = tone, textAlign = TextAlign.Center)
        }
    }
    val filled = decision == Decision.Yes || decision == Decision.No
    val verdict = stringResource(Res.string.assistant_verdict, decision.title())
    BoxWithConstraints(Modifier.fillMaxWidth().background(p.workspace).testTag("assistant-magi")) {
        val narrow = maxWidth < 320.dp * LocalDensity.current.fontScale
        Canvas(Modifier.matchParentSize()) {
            val width = 1.dp.toPx()
            val mid = size.height / 2
            val cx = size.width / 2
            for (i in -1..1) {
                val shift = i * width * 4
                drawLine(tones[1], Offset(cx + shift, 0f), Offset(cx + shift, if (narrow) size.height else mid), width)
                if (narrow) continue
                val y = mid + shift
                val left = size.width * .25f - shift
                val right = size.width - left
                drawLine(tones[0], Offset(left, y), Offset(cx, y), width)
                drawLine(tones[2], Offset(cx, y), Offset(right, y), width)
                drawLine(tones[0], Offset(left, y), Offset(left, size.height), width)
                drawLine(tones[2], Offset(right, y), Offset(right, size.height), width)
            }
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if (narrow) 8.dp else 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            if (narrow) {
                for (i in 0..2) node(i, Modifier.fillMaxWidth())
            } else node(1, Modifier.fillMaxWidth(.56f))
            Text(verdict, Modifier.background(if (filled) color else p.workspace).border(1.dp, color)
                .semantics { liveRegion = LiveRegionMode.Polite }.padding(horizontal = 10.dp, vertical = 4.dp),
                color = if (filled) p.on(color) else color, style = Theme.type.section, textAlign = TextAlign.Center)
            if (!narrow) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                node(0, Modifier.weight(1f))
                node(2, Modifier.weight(1f))
            }
        }
    }
}
