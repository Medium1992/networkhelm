package com.vasmarfas.networkhelm.ui.tools

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.nettools.Ipv4
import com.vasmarfas.networkhelm.nettools.Subnets
import com.vasmarfas.networkhelm.nettools.Transfer
import com.vasmarfas.networkhelm.nettools.compareNetworks
import com.vasmarfas.networkhelm.nettools.linkBudget
import com.vasmarfas.networkhelm.ui.kit.Button
import com.vasmarfas.networkhelm.ui.kit.Labeled
import com.vasmarfas.networkhelm.ui.kit.Segments
import com.vasmarfas.networkhelm.ui.kit.TextField
import com.vasmarfas.networkhelm.ui.kit.rememberCopier
import com.vasmarfas.networkhelm.ui.main.Meter
import com.vasmarfas.networkhelm.ui.theme.Theme
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.output_copy
import networkhelm.app.shared.generated.resources.tools_b_not_a_network
import networkhelm.app.shared.generated.resources.tools_detail
import networkhelm.app.shared.generated.resources.tools_limit
import networkhelm.app.shared.generated.resources.tools_link_cap
import networkhelm.app.shared.generated.resources.tools_link_error
import networkhelm.app.shared.generated.resources.tools_link_extra
import networkhelm.app.shared.generated.resources.tools_link_hint
import networkhelm.app.shared.generated.resources.tools_link_need
import networkhelm.app.shared.generated.resources.tools_link_result
import networkhelm.app.shared.generated.resources.tools_link_rtt
import networkhelm.app.shared.generated.resources.tools_link_speed
import networkhelm.app.shared.generated.resources.tools_link_udp
import networkhelm.app.shared.generated.resources.tools_link_window
import networkhelm.app.shared.generated.resources.tools_n2_mbit
import networkhelm.app.shared.generated.resources.tools_only
import networkhelm.app.shared.generated.resources.tools_overlap
import networkhelm.app.shared.generated.resources.tools_preview_rows
import networkhelm.app.shared.generated.resources.tools_sets
import networkhelm.app.shared.generated.resources.tools_total
import networkhelm.app.shared.generated.resources.tools_visual

@Composable
internal fun ResultView(text: String, overview: @Composable () -> Unit) {
    var details by remember { mutableStateOf(false) }
    val copier = rememberCopier()
    Segments(details, listOf(false, true), { stringResource(if (it) Res.string.tools_detail else Res.string.tools_visual) }, { details = it }, Modifier.testTag("plan-mode"))
    if (text.isNotEmpty()) {
        Button(stringResource(Res.string.output_copy), { copier.copy(text) }, Modifier.testTag("plan-copy"))
        if (details) {
            val rows = remember(text) { text.lines() }
            Text(rows.take(128).joinToString("\n"), Modifier.testTag("plan-text"), style = Theme.type.mono)
            if (rows.size > 128) Text(stringResource(Res.string.tools_preview_rows, 128, rows.size), style = Theme.type.small)
        } else overview()
    }
}

@Composable
private fun networks(label: String, example: String): List<Pair<Long, Long>>? {
    val state = remember { TextFieldState(example) }
    val text = state.text.toString()
    val entries = remember(text) { Subnets.items(text).take(1025).map { it to Ipv4.parseRange(it) } }
    val invalid = entries.firstOrNull { it.second == null }?.first
    NetworkList(state, label, entries.size > 1024 || invalid != null, "coverage-$label")
    when {
        entries.size > 1024 -> Problem(stringResource(Res.string.tools_limit))
        invalid != null -> Problem(stringResource(Res.string.tools_b_not_a_network, invalid.take(64)))
        else -> return remember(entries) { entries.mapNotNull { it.second } }
    }
    return null
}

@Composable
internal fun CoveragePane() {
    val palette = Theme.palette
    var selected by remember { mutableStateOf(1) }
    Text(stringResource(Res.string.tools_sets), color = palette.muted, style = Theme.type.small)
    val left = networks("A", "192.168.10.0/24")
    val right = networks("B", "192.168.10.0/26\n192.168.11.0/24")
    if (left == null || right == null) return
    val plan = remember(left, right) { compareNetworks(left, right) }
    val shared = plan.both.sumOf { it.totalAddresses }
    for ((name, outside) in listOf("A" to plan.left, "B" to plan.right)) {
        val total = shared + outside.sumOf { it.totalAddresses }
        Fact("${stringResource(Res.string.tools_overlap)} / $name", "$shared / $total")
        Meter(if (total == 0L) 0f else shared.toFloat() / total, Modifier.fillMaxWidth())
    }
    Segments(selected, listOf(0, 1, 2), {
        if (it == 1) stringResource(Res.string.tools_overlap) else stringResource(Res.string.tools_only, if (it == 0) "A" else "B")
    }, { selected = it }, Modifier.testTag("coverage-part"))
    val blocks = when (selected) {
        0 -> plan.left
        1 -> plan.both
        else -> plan.right
    }
    Text(stringResource(Res.string.tools_total, blocks.sumOf { it.totalAddresses }.toString(), blocks.size.toString()), style = Theme.type.strong)
    ResultView(remember(blocks) { blocks.joinToString("\n") { it.cidr } }) {
        SubnetTable(blocks, "coverage-table", allAddresses = true)
    }
}

@Composable
internal fun BudgetPane() {
    val palette = Theme.palette
    var ipv6 by remember { mutableStateOf(false) }
    Segments(ipv6, listOf(false, true), { if (it) "IPv6" else "IPv4" }, { ipv6 = it }, Modifier.testTag("budget-ip"))
    @Composable
    fun number(label: String, initial: String, tag: String): String {
        val state = remember { TextFieldState(initial) }
        Labeled(label) { TextField(state, Modifier.width(NumberWidth).testTag("budget-$tag"), mono = true) }
        return state.text.toString().trim()
    }
    val mtu = number("MTU", "1500", "mtu").toIntOrNull()
    val extra = number(stringResource(Res.string.tools_link_extra), "0", "extra").toIntOrNull()
    val rate = Transfer.amount(number(stringResource(Res.string.tools_link_speed), "100", "rate"))
    val rtt = Transfer.amount(number(stringResource(Res.string.tools_link_rtt), "40", "rtt"))
    val window = number(stringResource(Res.string.tools_link_window), "64", "window").toIntOrNull()
    Text(stringResource(Res.string.tools_link_hint), style = Theme.type.small, color = palette.muted)
    val value = linkBudget(ipv6, mtu ?: 0, extra ?: -1, rate ?: 0.0, rtt ?: 0.0, window ?: 0)
    if (value == null) {
        Problem(stringResource(Res.string.tools_link_error))
        return
    }
    val speed = Transfer.rounded(value.limitMbps)
    val report = listOf(
        "IP\t${if (ipv6) 6 else 4}", "MTU\t$mtu", "MTU (IP)\t${value.mtu}", "TCP MSS\t${value.mss}", "UDP (B)\t${value.udp}",
        "IP (Mbit/s)\t$rate", "RTT (ms)\t$rtt", "RWND (KiB)\t$window", "BDP (TCP, B)\t${value.inFlight}",
        "TCP (Mbit/s)\t${Transfer.rounded(value.payloadMbps)}", "TCP (RWND, Mbit/s)\t$speed",
    ).joinToString("\n")
    ResultView(report) {
        Fact(stringResource(Res.string.tools_link_result), stringResource(Res.string.tools_n2_mbit, speed))
        Meter((value.limitMbps / value.payloadMbps).toFloat(), Modifier.fillMaxWidth())
        if (value.limitMbps < value.payloadMbps) Text(stringResource(Res.string.tools_link_cap), color = palette.warning)
        Fact(stringResource(Res.string.tools_link_need), value.inFlight.toString())
        Fact("MTU (IP)", value.mtu.toString())
        Fact("TCP MSS", value.mss.toString())
        Fact(stringResource(Res.string.tools_link_udp), value.udp.toString())
    }
}
