package com.vasmarfas.networkhelm.demo

import com.vasmarfas.networkhelm.model.Capabilities
import com.vasmarfas.networkhelm.model.DeviceInfo
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.model.SafeModeKind

internal fun swOsDemo() = demoSession(
    DeviceInfo(Platform.SwOs, "demo-switch", "", "", "CSS106", emptySet(), setOf("read"), id = "DEMO-SWOS"),
    Capabilities(subscriptions = false, streamingCommands = true, cancel = false, safeMode = SafeModeKind.None,
        terminal = false, files = false, export = false, encrypted = false, menuContents = false),
) {
    settings("system/resource", "name=demo-switch", "description=CSS106", "location=Lab", "uptime=3d4h15m", writable = false)
    list("interface", writable = false, live = { row, tick -> interfaceCounters(row, row["name"] == "ether1", tick) }) {
        for (port in 1..6) {
            val name = if (port == 6) "sfp1" else "ether$port"
            val up = port in 1..3
            row("name=$name", "type=ether", "mac-address=00:00:5E:00:53:0$port", "mtu=1500", "disabled=false", "running=$up",
                "status=${if (up) "up" else "down"}", "speed=${if (up) "1Gbps" else ""}",
                "rx-byte=${if (up) 3091256 * port else 0}", "tx-byte=${if (up) 1401235 * port else 0}", "tx-error=0", "rx-error=0")
        }
    }
    list("interface/bridge/host", writable = false) {
        row("mac-address=00:00:5E:00:53:20", "on-interface=ether2", "bridge-port=2", "status=learned")
        row("mac-address=00:00:5E:00:53:30", "on-interface=ether3", "bridge-port=3", "status=learned")
    }
    trafficMonitor()
}
