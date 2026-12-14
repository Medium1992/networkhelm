package com.vasmarfas.networkhelm.ui.assistant

import com.vasmarfas.networkhelm.FakeRouter
import com.vasmarfas.networkhelm.Shell
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.demo.demoRouter
import com.vasmarfas.networkhelm.model.Argument
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Filter
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.transport.MemoryTrustStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DiagnosticsTest {
    private fun CoroutineScope.tab(device: DeviceSession) = Shell(Services(MemoryStorage(), MemoryTrustStore(), null), this).run {
        add(device, "test")
        routers.single()
    }

    @Test
    fun probesAcceptOneExplicitAddressOrDomain() {
        assertEquals("192.0.2.1", diagnosticTarget("ping 192.0.2.1?"))
        assertEquals("2001:db8::1", diagnosticTarget("traceroute [2001:db8::1]"))
        assertEquals("edge-2.example.org", diagnosticTarget("Пингани EDGE-2.Example.org."))
        assertEquals("xn--e1afmkfd.xn--p1ai", diagnosticTarget("трассировка пример.рф"))
        for (text in listOf(
            "ping", "0.0.0.0", "127.0.0.1", "224.1.1.1", "255.255.255.255", "192.0.2.255", "192.0.2.0001",
            "192.0.2.1/24", "192.0.2.1-192.0.2.2", "192.0.2.1 and 192.0.2.2", "192.0.2.1;echo", "ff02::1", "::",
            "::ffff:224.1.1.1", "192.0.2.1.example.org", "https://192.0.2.1/",
            "example.org:8080", "a.example.org b.example.org", "192.0.2.1,example.org", "example.org;whoami", "example..org",
            "a@b.example", "-c.example", "a-.example", "*.example", "host", "a.123", "a_b.example", "a".repeat(64) + ".example",
        )) assertNull(diagnosticTarget(text), text)
    }

    @Test
    fun automaticChecksNeedAnExplicitRequest() {
        assertEquals("ping", requestedProbe("А пропинговать сможешь с моего роутера?"))
        assertEquals("ping", requestedProbe("пингани example.org"))
        assertEquals("traceroute", requestedProbe("теперь сделай трассировку до 192.0.2.2"))
        assertEquals("traceroute", requestedProbe("Please run traceroute to example.org"))
        for (text in listOf(
            "не пингуй example.org", "почему ping не работает", "как сделать трассировку", "ping timeout example.org",
            "explain traceroute 192.0.2.1", "don't ping example.org", "stop ping", "ping and traceroute",
        )) assertNull(requestedProbe(text), text)
        val previous = "example.org"
        assertEquals(previous, diagnosticTarget("и пингуй по домену", previous))
        assertEquals("other.example", diagnosticTarget("ping other.example", previous))
        for (text in listOf("ping 0.0.0.0", "ping test", "ping -n", "ping a.b b.a", "ping *", "а что с портом?", "перестань пинговать")) {
            assertNull(diagnosticTarget(text, previous), text)
        }
    }

    @Test
    fun hostnameChecksUseTheDeviceAndNeverRunForAnotherTargetOrWithoutTestPolicy() = runTest {
        val host = "edge.example.org"
        val device = FakeRouter(output = mapOf("tool/ping" to listOf(Item("", mapOf("host" to "192.0.2.1", "time" to "1ms")))))
        val tools = AssistantTools(Permission.Diagnostics, tab(device), "пингани его", extended = true, previousTarget = host)
        assertEquals(host, tools.probeTarget)
        assertFailsWith<IllegalArgumentException> { tools.query(Query("ping", "edge2.example.org")) }
        assertFailsWith<IllegalArgumentException> { tools.query(Query("ping", "$host;print")) }
        val data = tools.query(Query("ping", host))
        assertTrue("192.0.2.1" in data && host in data)
        assertEquals(data, tools.query(Query("ping", host.uppercase())))
        tools.query(Query("traceroute", host))
        assertEquals(listOf(host, host), device.ran.map { it.second["address"] })
        val denied = FakeRouter(policies = setOf("read"))
        val limited = AssistantTools(Permission.Diagnostics, tab(denied), host)
        assertTrue("unavailable" in limited.query(Query("ping", host)))
        assertTrue(denied.ran.isEmpty())
    }

    @Test
    fun readsCannotStartProbesAndDiagnosticsCannotWrite() = runTest {
        val device = FakeRouter()
        val tab = tab(device)
        val address = "192.0.2.1"
        for (permission in listOf(Permission.Advisor, Permission.Read)) {
            val tools = AssistantTools(permission, tab, address, extended = true)
            assertFailsWith<IllegalArgumentException> { tools.query(Query("ping", address)) }
            assertFailsWith<IllegalArgumentException> { tools.query(Query("config", "ip/address")) }
        }
        val tools = AssistantTools(Permission.Diagnostics, tab, address)
        assertFailsWith<IllegalArgumentException> { tools.query(Query("ping", "192.0.2.2")) }
        assertFailsWith<IllegalArgumentException> { tools.query(Query("traceroute", "192.0.2.1;echo")) }
        assertFailsWith<IllegalArgumentException> { tools.query(Query("config", "ip/route")) }
        assertFailsWith<IllegalArgumentException> { tools.plan(Change("system/identity", "name", "replacement")) }
        assertTrue(device.ran.isEmpty())
        assertTrue(device.changed.isEmpty())
    }

    @Test
    fun activeTestsAreBoundedAndCachedAndHideHopAddressesByDefault() = runTest {
        val address = "192.0.2.1"
        val rows = List(25) { Item("", mapOf("hop" to "${it + 1}", "address" to "192.0.2.20", "status" to "private", "time" to "24ms")) }
        val device = FakeRouter(output = mapOf("tool/ping" to rows, "tool/traceroute" to rows), endless = true)
        val tools = AssistantTools(Permission.Diagnostics, tab(device), "ping $address")
        for ((name, count) in listOf("ping" to 3, "traceroute" to 12)) {
            val query = Query(name, address)
            val reply = tools.query(query)
            assertEquals(count, Json.parseToJsonElement(reply).jsonObject.getValue("rows").jsonArray.size)
            assertTrue("24ms" in reply)
            assertFalse("192.0.2.20" in reply || "private" in reply)
            assertEquals(reply, tools.query(query))
        }
        assertEquals(listOf(
            "tool/ping" to mapOf("address" to address, "count" to "3"),
            "tool/traceroute" to mapOf("address" to address, "count" to "1", "max-hops" to "12"),
        ), device.ran)
    }

    @Test
    fun refusesBroadcastOnAnAttachedSmallSubnet() = runTest {
        val device = FakeRouter(mapOf("ip/address" to listOf(Item("", mapOf("address" to "192.0.2.1/28")))))
        val address = "192.0.2.15"
        val tools = AssistantTools(Permission.Diagnostics, tab(device), "ping $address")
        assertTrue("unavailable" in tools.query(Query("ping", address)))
        assertTrue(device.ran.isEmpty())
    }

    @Test
    fun explicitCounterReadAndRatesIncludePortNameButOmitSecrets() = runTest {
        val device = FakeRouter(
            rows = mapOf(
                "interface" to listOf(Item("*1", mapOf("mtu" to "1500", "running" to "true", "name" to "uplink", "comment" to "secret"))),
                "system/resource" to listOf(Item("", mapOf("cpu-load" to "12", "serial-number" to "secret"))),
            ),
            output = mapOf("interface/monitor-traffic" to listOf(Item("", mapOf("name" to "uplink", "rx-bits-per-second" to "32000")))),
        )
        device.counted.emit(mapOf("*1" to mapOf("rx-error" to "3", "tx-byte" to "13075", "comment" to "secret")))
        val tools = AssistantTools(Permission.Read, tab(device))
        val data = requireNotNull(tools.context())
        val port = Json.parseToJsonElement(data).jsonObject.getValue("ports").jsonObject.getValue("p1").jsonObject
        for ((name, value) in mapOf("mtu" to "1500", "rx-error" to "3", "tx-byte" to "13075", "rx-bits-per-second" to "32000")) {
            assertEquals("\"$value\"", port.getValue(name).toString())
        }
        assertEquals("\"uplink\"", port.getValue("name").toString())
        assertFalse("secret" in data || "config" in data)
        assertTrue("rx-error" in device.polled.single().second)
    }

    @Test
    fun settingsHaveAnAllowlistAndAPageCursor() = runTest {
        val device = FakeRouter(mapOf(
            "ip/dns" to listOf(Item("", mapOf("servers" to "192.0.2.1", "use-doh-server" to "https://secret/", "password" to "secret"))),
            "ip/firewall/filter" to List(80) { Item("$it", mapOf(
                "action" to "accept", "chain" to "forward", "src-address" to "192.0.2.$it", "comment" to "secret",
                "log-prefix" to "secret", "dst-address" to "secret", "port" to "secret", "script" to "secret", "key" to "secret",
            )) },
        ))
        val tools = AssistantTools(Permission.Diagnostics, tab(device), extended = true)
        val overview = requireNotNull(tools.context())
        assertTrue("192.0.2.1" in overview)
        assertFalse("secret" in overview)
        val first = tools.query(Query("config", "ip/firewall/filter"))
        val page = Json.parseToJsonElement(first).jsonObject
        assertEquals("80", page.getValue("total").toString())
        val next = page.getValue("next").toString().toInt()
        assertTrue(next in 1..24)
        assertEquals(next, page.getValue("rows").jsonArray.size)
        val more = tools.query(Query("config", "ip/firewall/filter", offset = next))
        assertTrue("192.0.2.$next" in more)
        assertFalse("secret" in first + more)
        assertFailsWith<IllegalArgumentException> { tools.query(Query("config", "system/script")) }
        assertFailsWith<IllegalArgumentException> { tools.query(Query("config", "ip/route", offset = -1)) }
    }

    @Test
    fun consoleReadsFreshRatesAndCountersWithoutReassigningPorts() = runTest {
        val base = FakeRouter(output = mapOf("interface/monitor-traffic" to listOf(
            Item("", mapOf("name" to "wan", "rx-bits-per-second" to "900")),
        )))
        val wan = Item("*1", mapOf("name" to "wan", "mtu" to "1500", "rx-byte" to "100"))
        val lan = Item("*2", mapOf("name" to "lan", "rx-byte" to "200"))
        var rows = listOf(wan, lan)
        val device = object : DeviceSession by base {
            override val capabilities = base.capabilities.copy(streamingCommands = false)
            override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?) = flowOf(ListEvent.Snapshot(rows))
            override suspend fun describe(path: MenuPath) =
                MenuSchema(path, NodeKind.List, emptyList(), listOf("set"), listOf(Argument("mtu", ValueType.Integer())))

            override suspend fun get(path: MenuPath, id: String?, properties: List<String>?) = rows.singleOrNull { it.id == id }
        }
        val tools = AssistantTools(Permission.Confirm, tab(device))
        val change = Change("interface", "mtu", "1400", "p1")
        val first = Json.parseToJsonElement(tools.query(Query("ports"))).jsonObject
        assertTrue("900" in first.getValue("p1").toString())
        rows = listOf(lan, wan.copy(values = wan.values + ("rx-byte" to "150")))
        val next = Json.parseToJsonElement(tools.query(Query("ports"))).jsonObject
        assertEquals("\"150\"", next.getValue("p1").jsonObject.getValue("rx-byte").toString())
        assertEquals("\"200\"", next.getValue("p2").jsonObject.getValue("rx-byte").toString())
        assertEquals("*1", tools.plan(change).id)
        rows = listOf(wan.copy(values = wan.values + ("name" to "replacement")), lan)
        assertFailsWith<IllegalArgumentException> { tools.plan(change) }
        val last = Json.parseToJsonElement(tools.query(Query("ports"))).jsonObject
        assertEquals(setOf("p2"), last.keys)
        rows = listOf(wan, lan)
        assertFailsWith<IllegalArgumentException> { tools.plan(change) }
        assertTrue(base.polled.isEmpty())
        assertTrue(base.changed.isEmpty())
    }

    @Test
    fun chatKeysSurviveReorderingButAreNotReusedForNewInterfaces() = runTest {
        val bindings = PortBindings()
        var rows = List(36) {
            Item("*$it", mapOf("name" to "veth-$it", "type" to "veth", "mac-address" to "00:00:5E:00:53:20", "comment" to "hidden"))
        }
        val device = object : DeviceSession by FakeRouter() {
            override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?) = flowOf(ListEvent.Snapshot(rows))
        }
        val tab = tab(device)
        val first = AssistantTools(Permission.Read, tab, bindings = bindings)
        val sample = first.query(Query("ports", "p23"))
        val port = Json.parseToJsonElement(sample).jsonObject.getValue("p23").jsonObject
        assertEquals("\"veth-22\"", port.getValue("name").toString())
        assertEquals("\"veth\"", port.getValue("type").toString())
        assertFalse("hidden" in sample || "00:00" in sample)
        rows = rows.reversed()
        val next = AssistantTools(Permission.Read, tab, bindings = bindings)
        assertEquals(sample, next.query(Query("ports", "veth-22")))
        assertEquals(sample, next.query(Query("ports", "p23")))
        rows = rows.map { if (it.id == "*22") Item("*22", mapOf("name" to "other")) else it }
        val replaced = AssistantTools(Permission.Read, tab, bindings = bindings)
        assertEquals("{}", replaced.query(Query("ports", "p23")))
        assertTrue("p37" in replaced.query(Query("ports", "other")))
    }

    @Test
    fun optionalTablesFilterOnlyDisclosedFieldsAndMergeCountersById() = runTest {
        val device = FakeRouter(mapOf(
            "ip/firewall/mangle" to listOf(
                Item("*1", mapOf("chain" to "forward", "comment" to "team")),
                Item("*2", mapOf("chain" to "team", "in-interface" to "ether1", "out-interface-list" to "!WAN", "new-routing-mark" to "isp-2")),
            ),
            "ip/dns/cache" to listOf(
                Item("1", mapOf("name" to "edge.example", "type" to "A", "data" to "192.0.2.1", "ttl" to "1m")),
                Item("2", mapOf("name" to "other.example", "type" to "TXT", "data" to "hidden")),
            ),
            "ip/firewall/connection" to listOf(
                Item("1", mapOf("dst-address" to "192.0.2.1:443", "tcp-state" to "established", "orig-bytes" to "482")),
            ),
        ))
        device.counted.emit(mapOf("*1" to mapOf("bytes" to "5678"), "*2" to mapOf("packets" to "1234", "password" to "hidden")))
        val tools = AssistantTools(Permission.Diagnostics, tab(device), extended = true)
        val filtered = tools.query(Query("config", "ip/firewall/mangle", filter = "TEAM"))
        assertEquals(1, Json.parseToJsonElement(filtered).jsonObject.getValue("rows").jsonArray.size)
        for (value in listOf("team", "ether1", "!WAN", "isp-2", "1234")) assertTrue(value in filtered, value)
        assertFalse("hidden" in filtered || "5678" in filtered)
        assertEquals("ip/firewall/mangle", device.polled.single().first)
        val dns = tools.query(Query("config", "ip/dns/cache"))
        assertTrue("edge.example" in dns && "192.0.2.1" in dns && "hidden" !in dns)
        val connections = tools.query(Query("config", "ip/firewall/connection", filter = "192.0.2.1"))
        assertTrue("192.0.2.1:443" in connections && "482" in connections)
        assertEquals("""{"ip/dns/cache":2}""", tools.query(Query("counts", "ip/dns/cache")))
        assertFailsWith<IllegalArgumentException> { tools.query(Query("counts", "system/script")) }
        assertFailsWith<IllegalArgumentException> { tools.query(Query("config", "ip/dns/cache", filter = "x".repeat(129))) }
        assertFailsWith<IllegalArgumentException> { tools.query(Query("config", "ip/dns/cache", offset = 4096)) }
    }

    @Test
    fun largeTablesShowTheSearchBoundaryAndOnlyFetchRequestedPrefixes() = runTest {
        val device = FakeRouter(mapOf(
            "ip/route" to List(4096) { Item("$it", mapOf("dst-address" to "192.0.2.0/24")) } + listOf(
                Item("a", mapOf("dst-address" to "0.0.0.0/0", "gateway" to "wg-uplink")),
                Item("b", mapOf("dst-address" to "198.51.100.0/24", "gateway" to "192.0.2.1%ether1", "routing-table" to "isp-2")),
            ),
            "ip/dns/static" to List(4097) { Item("$it", mapOf("name" to "host$it.example", "type" to "A")) },
        ))
        val data = DeviceContext(device)
        val preview = data.page("ip/route", 0, preview = true).toString()
        assertTrue("defaultRoutesOnly" in preview && "wg-uplink" in preview && "isp-2" !in preview)
        val specific = data.page("ip/route", 0, filter = "198.51.100.0/24").toString()
        assertTrue("defaultRoutesOnly" !in specific && "192.0.2.1%ether1" in specific && "isp-2" in specific)
        val limited = data.page("ip/dns/static", 0, filter = "host4096.example").jsonObject
        assertEquals("true", limited.getValue("truncated").toString())
        assertEquals("4096", limited.getValue("searched").toString())
        assertTrue(limited.getValue("rows").jsonArray.isEmpty())
        assertFalse("total" in limited)
    }

    @Test
    fun openWrtMatchesLogicalPortsToTheirDevices() = runTest {
        val device = FakeRouter(
            mapOf(
                "status/interfaces" to listOf(Item("lan", mapOf("name" to "lan", "l3-device" to "br-lan"))),
                "status/devices" to listOf(Item("br-lan", mapOf("name" to "br-lan", "rx-byte" to "123", "mtu" to "1400"))),
            ),
            output = mapOf("tool/traffic" to listOf(Item("", mapOf("name" to "br-lan", "rx-bits-per-second" to "987")))),
            platform = Platform.OpenWrt,
        )
        val reply = AssistantTools(Permission.Read, tab(device)).query(Query("ports"))
        assertTrue("123" in reply && "1400" in reply && "987" in reply)
        assertTrue("br-lan" in reply)
    }

    @Test
    fun routerOsSectionsShareTheDeadlineAndKeepRealNames() = runTest {
        var active = 0
        var peak = 0
        val device = object : DeviceSession by FakeRouter() {
            override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?) = flow {
                active++
                peak = maxOf(peak, active)
                try {
                    delay(600)
                    emit(ListEvent.Snapshot(listOf(Item("1", mapOf("src-address-list" to "team")))))
                } finally {
                    active--
                }
            }
        }
        val data = DeviceContext(device).summary {}
        assertEquals(4, peak)
        assertEquals(0, active)
        assertEquals(20, data.size)
        assertTrue(data.values.all { "team" in it.toString() })
        assertFalse("hosts1" in data.toString())
    }

    @Test
    fun unknownProgressTotalUsesOneMoreRowToFindTheNextPage() = runTest {
        val rows = List(25) { Item("$it", mapOf("action" to "drop")) }
        val device = object : DeviceSession by FakeRouter() {
            override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?) = flow {
                emit(ListEvent.Progress(6, 0, rows.take(6)))
                emit(ListEvent.Progress(25, 0, rows.drop(6)))
                emit(ListEvent.Snapshot(rows))
            }
        }
        val data = DeviceContext(device)
        val section = "ip/firewall/filter"
        val first = data.page(section, 0, preview = true).jsonObject
        assertEquals("6", first.getValue("next").toString())
        assertFalse("total" in first)
        val middle = data.page(section, 0).jsonObject
        assertEquals("24", middle.getValue("next").toString())
        val last = data.page(section, 24).jsonObject
        assertEquals("25", last.getValue("total").toString())
        assertEquals(1, last.getValue("rows").jsonArray.size)
        assertFalse("next" in last)
    }

    @Test
    fun aSlowOrUnavailableSourceDoesNotDiscardOtherReadings() = runTest {
        val device = object : DeviceSession by FakeRouter() {
            override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> = when (path.toString()) {
                "system/resource" -> flow { withTimeout(50) { delay(1000) } }
                "ip/dns" -> flowOf(ListEvent.Snapshot(listOf(Item("", mapOf("servers" to "192.0.2.1")))))
                else -> throw DeviceException(ErrorCategory.PermissionDenied, "sensitive")
            }
        }
        val tools = AssistantTools(Permission.Diagnostics, tab(device), extended = true)
        val data = requireNotNull(tools.context())
        assertEquals("null", tools.query(Query("resources")))
        assertEquals("null", tools.query(Query("ports")))
        assertFailsWith<IllegalArgumentException> { tools.query(Query("ports", offset = 512)) }
        assertEquals(JsonNull, Json.parseToJsonElement(data).jsonObject.getValue("resources"))
        assertTrue("192.0.2.1" in data)
        assertFalse("sensitive" in data)
    }

    @Test
    fun contextDoesNotHideCancellationOrAChangedSession() = runTest {
        val device = object : DeviceSession by FakeRouter() {
            override var writeContext = CoroutineName("before")
            override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> = flow {
                throw CancellationException("stopped")
            }
        }
        val tab = tab(device)
        assertNull(AssistantTools(Permission.Advisor, tab).context())
        val tools = AssistantTools(Permission.Read, tab)
        assertFailsWith<CancellationException> { tools.context() }
        assertFailsWith<CancellationException> { tools.query(Query("resources")) }
        assertFailsWith<CancellationException> { tools.query(Query("ports")) }
        device.writeContext = CoroutineName("after")
        assertFailsWith<IllegalStateException> { tools.context() }
        assertFailsWith<IllegalStateException> { tools.query(Query("ports")) }
    }

    @Test
    fun demoUsesTheSameToolsWithoutARealRouter() = runTest {
        for (host in listOf("routeros.demo", "openwrt.demo")) {
            val tools = AssistantTools(Permission.Diagnostics, tab(requireNotNull(demoRouter(host))), "ping 192.0.2.1", extended = true)
            val data = requireNotNull(tools.context())
            assertTrue("ports" in data && "0.0.0.0/0" in data, host)
            assertTrue("packet-loss" in tools.query(Query("ping", "192.0.2.1")), host)
            assertTrue("hop" in tools.query(Query("traceroute", "192.0.2.1")), host)
        }
    }
}
