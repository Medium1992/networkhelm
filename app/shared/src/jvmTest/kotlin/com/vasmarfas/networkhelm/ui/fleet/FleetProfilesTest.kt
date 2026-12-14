package com.vasmarfas.networkhelm.ui.fleet

import com.vasmarfas.networkhelm.FakeRouter
import com.vasmarfas.networkhelm.Shell
import com.vasmarfas.networkhelm.app.Access
import com.vasmarfas.networkhelm.app.DeviceKind
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.app.SavedRouter
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.app.passwordKey
import com.vasmarfas.networkhelm.app.sshKeyKey
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Filter
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.openwrt.RouterOsLayer
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.transport.MemoryTrustStore
import com.vasmarfas.networkhelm.transport.TrustKind
import com.vasmarfas.networkhelm.ui.connect.unattendedRoute
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock

class FleetProfilesTest {
    private val router = SavedRouter("192.0.2.1", "reader", group = "lab/east", comment = "Lab")
    private val reading = Item("", mapOf("cpu-load" to "54%", "total-memory" to "100", "free-memory" to "31",
        "total-hdd-space" to "400", "free-hdd-space" to "28", "uptime" to "3d"))
    private val api = FakeRouter(rows = mapOf("system/resource" to listOf(reading)))

    private suspend fun Shell.keep(profile: SavedRouter) {
        saved.save(profile)
        services.secrets.put(passwordKey(profile.address, profile.user), "fixture")
    }

    @Test
    fun profilesStayIdleUntilRequestedAndOpenAtMostFourSessionsWithoutTabs() = runTest {
        var opened = 0
        var live = 0
        var peak = 0
        val services = Services(MemoryStorage(), MemoryTrustStore(), null) { login, _, _ ->
            assertEquals("fixture", login.password)
            opened++
            live++
            peak = maxOf(peak, live)
            delay(10)
            object : DeviceSession by api {
                override fun close() { live-- }
            }
        }
        val shell = Shell(services, this)
        val rows = (1..11).map { router.copy(address = "192.0.2.$it") }
        for (profile in rows) shell.keep(profile)
        val profiles = shell.fleet.profiles
        shell.fleet.layouts.load()
        delay(1)
        assertEquals(0, opened)
        profiles.run(rows + router, ProfileTask.Resources)
        delay(100)
        assertEquals(4, peak)
        assertEquals(0, live)
        assertEquals(11, opened)
        assertEquals(11, profiles.health.size)
        val state = profiles.health.getValue(router)
        assertEquals(Result.Ready, state.status)
        assertEquals(69.0, state.sample.reading?.memory)
        assertEquals(setOf(Alarm.Disk), state.sample.alarms(90))
        assertTrue(shell.routers.isEmpty() && shell.apart.isEmpty())
        assertFalse(shell.fleet.running)
        assertTrue(api.ran.isEmpty() && api.changed.isEmpty())
    }

    @Test
    fun profilesWithoutCredentialsOrWithUnknownTrustWaitForAnInteractiveLogin() = runTest {
        var calls = 0
        val store = MemoryTrustStore()
        val services = Services(MemoryStorage(), store, null) { login, trust, _ ->
            calls++
            if (!trust.confirm(login.host, login.port, TrustKind.Tls, "fixture", null)) {
                throw DeviceException(ErrorCategory.PermissionDenied, "declined")
            }
            api
        }
        val shell = Shell(services, this)
        shell.keep(router)
        shell.saved.save(router.copy(address = "192.0.2.2"))
        val profiles = shell.fleet.profiles
        profiles.monitor(shell.saved.routers.value)
        delay(90_000)
        assertEquals(1, calls)
        assertNull(store.get(router.address, 8729, TrustKind.Tls))
        assertNull(shell.questions.question)
        assertTrue(profiles.watching.isEmpty())
        assertTrue(profiles.polling.isEmpty())
        assertEquals(listOf(Result.Manual, Result.Manual), profiles.health.values.map { it.status })
        assertTrue(shell.routers.isEmpty())
    }

    @Test
    fun expiredPasswordClosesTheSessionWithoutRenewingOrReplacingCredentials() = runTest {
        var closed = 0
        var changed = false
        val passwords = mutableListOf<String>()
        val services = Services(MemoryStorage(), MemoryTrustStore(), null) { login, _, _ ->
            passwords.add(login.password)
            object : DeviceSession by api {
                override val passwordExpired = passwords.size == 1
                override suspend fun changePassword(old: String, new: String) { changed = true }
                override fun close() { closed++ }
            }
        }
        val shell = Shell(services, this)
        shell.keep(router)
        val profiles = shell.fleet.profiles
        profiles.monitor(listOf(router))
        delay(65_000)
        assertEquals(Result.Manual, profiles.health[router]?.status)
        assertEquals(listOf(router), profiles.suspended.toList())
        assertEquals(1, closed)
        assertFalse(changed)
        val key = passwordKey(router.address, router.user)
        assertEquals("fixture", services.secrets.get(key))
        services.secrets.put(key, "updated")
        profiles.run(listOf(router), ProfileTask.Resources)
        delay(1)
        assertEquals(listOf("fixture", "updated"), passwords)
        assertEquals(2, closed)
        assertEquals(Result.Ready, profiles.health[router]?.status)
        assertTrue(profiles.suspended.isEmpty())
        assertTrue(profiles.watching.isEmpty())
    }

    @Test
    fun aKeyForAnotherProtocolOrAnUnavailableAgentCannotSubstituteForASavedLogin() = runTest {
        var calls = 0
        val services = Services(MemoryStorage(), MemoryTrustStore(), null, connectLogin = { _, _ ->
            calls++
            FakeRouter(platform = Platform.Ssh)
        }) { _, _, _ ->
            calls++
            api
        }
        val shell = Shell(services, this)
        val agent = router.copy(protocol = Access.Ssh, address = "192.0.2.2", agent = true)
        shell.saved.save(router)
        shell.saved.save(agent)
        services.secrets.put(sshKeyKey(router.address, router.user), "fixture:AQID")
        val profiles = shell.fleet.profiles
        profiles.run(listOf(router, agent), ProfileTask.Resources)
        delay(1)
        assertEquals(0, calls)
        assertEquals(Result.Manual, profiles.marks[router])
        assertEquals(Result.Manual, profiles.marks[agent])
        services.secrets.put(passwordKey(router.address, router.user), "")
        profiles.run(listOf(router), ProfileTask.Resources)
        delay(1)
        assertEquals(1, calls)
        assertEquals(Result.Ready, profiles.marks[router])
    }

    @Test
    fun romonNeedsOneSavedAgentWithItsOwnCredentialAndStopsWhenTheRouteChanges() = runTest {
        var calls = 0
        val services = Services(MemoryStorage(), MemoryTrustStore(), null, connectRomon = { _, _, _, _, _, _, _ ->
            calls++
            api
        })
        val shell = Shell(services, this)
        val target = router.copy(protocol = Access.Tcp8291, romon = true, address = "02:00:00:00:00:01", via = router.address)
        shell.keep(target)
        shell.saved.save(router)
        val profiles = shell.fleet.profiles
        profiles.run(listOf(target), ProfileTask.Resources)
        delay(1)
        assertEquals(Result.Manual, profiles.marks[target])
        assertEquals(0, calls)
        val duplicate = router.copy(user = "two")
        assertNull(target.unattendedRoute(listOf(router, duplicate, target)))
        assertNull(target.unattendedRoute(listOf(router.copy(via = target.address), target)))
        shell.keep(router)
        profiles.monitor(listOf(target))
        delay(1)
        assertEquals(1, calls)
        shell.saved.save(duplicate)
        delay(35_000)
        assertEquals(1, calls)
        assertTrue(profiles.watching.isEmpty())
        assertEquals(Result.Manual, profiles.health[target]?.status)
    }

    @Test
    fun connectingDoesNotBroadenTheNextCheck() = runTest {
        val shell = Shell(Services(MemoryStorage(), MemoryTrustStore(), null) { _, _, _ -> api }, this)
        shell.keep(router)
        shell.keep(router.copy(address = "192.0.2.2"))
        shell.fleet.saved.add(router)
        shell.fleet.connect(listOf(router))
        delay(100)
        assertEquals(1, shell.routers.size)
        assertEquals(listOf(router), shell.fleet.profiles.targets(shell.saved.routers.value))
        shell.disconnect(shell.routers.single())
    }

    @Test
    fun aChangedProfileCannotCreateATabFromTheOldLogin() = runTest {
        var closed = false
        val services = Services(MemoryStorage(), MemoryTrustStore(), null) { _, _, _ ->
            delay(10)
            object : DeviceSession by api {
                override fun close() { closed = true }
            }
        }
        val shell = Shell(services, this)
        shell.keep(router)
        shell.fleet.connect(listOf(router))
        delay(1)
        shell.saved.save(router.copy(protocol = Access.RestSsl))
        delay(20)
        assertTrue(closed)
        assertTrue(shell.routers.isEmpty())
        assertFalse(shell.fleet.running)
    }

    @Test
    fun cancellingAndRestartingAReadIgnoresTheCancelledGeneration() = runTest {
        var calls = 0
        var closed = 0
        val services = Services(MemoryStorage(), MemoryTrustStore(), null) { _, _, _ ->
            val slow = ++calls == 1
            object : DeviceSession by api {
                override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?) = flow<ListEvent> {
                    if (slow) delay(1_000)
                    emit(ListEvent.Snapshot(listOf(reading)))
                }
                override fun close() { closed++ }
            }
        }
        val shell = Shell(services, this)
        shell.keep(router)
        val profiles = shell.fleet.profiles
        profiles.monitor(listOf(router))
        delay(1)
        profiles.pause()
        profiles.monitor(listOf(router))
        delay(2_000)
        profiles.pause()
        assertEquals(2, calls)
        assertEquals(2, closed)
        assertEquals(1, profiles.health[router]?.sample?.history?.size)
    }

    @Test
    fun stoppingReplacingOrTimingOutAProfileClosesItsSessionAndRejectsLateReplies() = runTest {
        var closed = 0
        val services = Services(MemoryStorage(), MemoryTrustStore(), null) { _, _, _ ->
            object : DeviceSession by api {
                override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?) = flow<ListEvent> {
                    delay(40_000)
                    emit(ListEvent.Snapshot(listOf(reading)))
                }

                override fun close() { closed++ }
            }
        }
        val shell = Shell(services, this)
        shell.keep(router)
        val profiles = shell.fleet.profiles
        profiles.monitor(listOf(router))
        delay(1)
        profiles.pause()
        delay(1)
        assertEquals(1, closed)
        assertTrue(profiles.health.isEmpty())
        profiles.run(listOf(router), ProfileTask.Resources)
        delay(1)
        shell.fleet.stop()
        delay(1)
        assertEquals(Result.Stopped, profiles.marks[router])
        assertEquals(2, closed)
        profiles.run(listOf(router), ProfileTask.Resources)
        delay(1)
        shell.saved.save(router.copy(protocol = Access.RestSsl))
        delay(1)
        assertEquals(3, closed)
        assertTrue(profiles.health.isEmpty())
        assertTrue(profiles.marks.isEmpty())
        shell.keep(router)
        profiles.run(listOf(router), ProfileTask.Resources)
        delay(25_001)
        assertEquals(4, closed)
        assertEquals(Result.Timeout, profiles.health[router]?.status)
        assertEquals(Alarm.Offline, shell.fleet.events.single().alarm)
        assertFalse(shell.fleet.running)
    }

    @Test
    fun repeatedChecksCloseBetweenRoundsRecordTransitionsOnceAndKeepATrimmedHistory() = runTest {
        var opened = 0
        var closed = 0
        val services = Services(MemoryStorage(), MemoryTrustStore(), null) { _, _, _ ->
            val item = if (++opened <= 2) reading else Item("", mapOf("cpu-load" to "18"))
            object : DeviceSession by FakeRouter(rows = mapOf("system/resource" to listOf(item))) {
                override fun close() { closed++ }
            }
        }
        val shell = Shell(services, this)
        shell.keep(router)
        val fleet = shell.fleet
        fleet.profiles.monitor(listOf(router))
        delay(1)
        assertEquals(1, shell.fleetAlerts)
        assertEquals(opened, closed)
        delay(42 * fleet.period * 1000L)
        fleet.profiles.pause()
        assertEquals(43, opened)
        assertEquals(opened, closed)
        assertEquals(40, fleet.profiles.health[router]?.sample?.history?.size)
        assertEquals(listOf(Alarm.Recovered, Alarm.Disk), fleet.events.map { it.alarm })
        assertEquals(0, shell.fleetAlerts)
        delay(60_000)
        assertEquals(43, opened)
    }

    @Test
    fun addingAndRemovingGroupsDoesNotIncludeProfilesSavedLater() = runTest {
        val shell = Shell(Services(MemoryStorage(), MemoryTrustStore(), null) { _, _, _ -> api }, this)
        val second = router.copy(address = "192.0.2.2")
        val later = router.copy(address = "192.0.2.3")
        shell.keep(router)
        shell.keep(second)
        val profiles = shell.fleet.profiles
        profiles.changeWatch(listOf(router))
        delay(1)
        profiles.changeWatch(listOf(second))
        delay(1)
        assertEquals(setOf(router, second), profiles.watching.toSet())
        profiles.changeWatch(listOf(router))
        shell.keep(later)
        delay(31_000)
        assertEquals(listOf(second), profiles.watching.toList())
        assertFalse(later in profiles.health)
        shell.fleet.stopAll()
        assertTrue(profiles.watching.isEmpty())
    }

    @Test
    fun savedSessionsSupportOtherPlatformsNeighborsDiagnosticsAndExplicitCopies() = runBlocking {
        val port = Item("ether1", mapOf("name" to "ether1", "running" to "false", "rx-error" to "10"))
        val neighbor = Item("1", mapOf("mac-address" to "02:00:00:00:00:01", "ip" to "192.0.2.3"))
        val open = FakeRouter(platform = Platform.OpenWrt, rows = mapOf("status/resource" to listOf(reading),
            "status/interfaces" to listOf(port), "status/neighbors" to listOf(neighbor)))
        val export = "/system identity\nset name=lab\n"
        val services = Services(MemoryStorage(), MemoryTrustStore(), null, connectOpenWrt = { _, _ -> open }) { _, _, _ ->
            object : DeviceSession by api {
                override suspend fun export(path: MenuPath) = export
            }
        }
        val shell = Shell(services, this)
        val ap = router.copy(address = "192.0.2.3", protocol = Access.OpenWrtUbusSsl)
        shell.keep(router)
        shell.keep(ap)
        val profiles = shell.fleet.profiles
        for (task in listOf(ProfileTask.Resources, ProfileTask.Interfaces, ProfileTask.Neighbors)) {
            profiles.run(listOf(ap), task)
            withTimeout(5_000) { while (shell.fleet.running) delay(5) }
        }
        assertEquals(Result.Ready, profiles.health[ap]?.status)
        assertEquals(listOf("ether1"), profiles.links[ap]?.down)
        assertEquals(listOf("ether1"), profiles.links[ap]?.errors)
        assertEquals("192.0.2.3", profiles.peers[ap]?.single()?.address)
        assertTrue(shell.fleet.copies.entries.isEmpty())
        profiles.run(listOf(router), ProfileTask.Backup)
        withTimeout(5_000) { while (shell.fleet.running) delay(5) }
        assertEquals(Result.Saved, profiles.marks[router])
        assertEquals(export, shell.fleet.copies.read(shell.fleet.copies.entries.single()))
        assertTrue(shell.routers.isEmpty())
    }

    @Test
    fun profileDetailsHideTheOpnsenseKey() {
        assertEquals("", router.copy(protocol = Access.Opnsense, user = "test-key").displayUser)
        assertEquals("reader", router.copy(protocol = Access.Pfsense).displayUser)
    }

    @Test
    fun pfsenseReportsUsageAsPercentagesAndErrorsByDirection() {
        val item = Item("", mapOf("cpu-load" to "8", "memory-usage" to "91%", "disk_usage" to "62.5", "serial" to "private"))
        val sample = Reading(item, 5, Clock.System.now())
        assertEquals(91.0, sample.memory)
        assertEquals(62.5, sample.disk)
        assertEquals(setOf(Alarm.Memory), DeviceSample(sample).alarms(90))
        assertEquals("cpu-load=8   memory-usage=91%   disk_usage=62.5", sample.details())
        val invalid = Reading(Item("", mapOf("memory-usage" to "-1", "disk_usage" to "101")), 5, sample.at)
        assertNull(invalid.memory)
        assertNull(invalid.disk)
        val rows = listOf(
            Item("0", mapOf("name" to "lan", "inerrs" to "1", "outerrs" to "0")),
            Item("1", mapOf("name" to "wan", "inerrs" to "0", "outerrs" to "3")),
            Item("2", mapOf("name" to "dmz", "inerrs" to "0", "outerrs" to "0")),
        )
        assertEquals(listOf("lan", "wan"), linksOf(rows).errors)
    }

    @Test
    fun openWrtCompatibilityViewUsesItsOwnMenus() {
        val device = FakeRouter(platform = Platform.OpenWrt)
        val layer = RouterOsLayer(device)
        assertEquals("status/interfaces", device.interfacePath.toString())
        assertEquals("status/resource", device.resourcePath.toString())
        assertEquals("interface", layer.interfacePath.toString())
        assertEquals("system/resource", layer.resourcePath.toString())
    }

    @Test
    fun aSavedHostOutsideTheStandalonePageUsesTheConfiguredConnection() = runTest {
        var opened = 0
        val services = Services(MemoryStorage(), MemoryTrustStore(), null) { _, _, _ ->
            opened++
            api
        }
        val shell = Shell(services, this)
        val profile = router.copy(address = "routeros.demo")
        shell.keep(profile)
        val profiles = shell.fleet.profiles
        profiles.run(listOf(profile), ProfileTask.Resources)
        withTimeout(5_000) { while (shell.fleet.running) delay(5) }
        assertEquals(1, opened)
        assertEquals(Result.Ready, profiles.health.getValue(profile).status)
        assertTrue(shell.routers.isEmpty())
    }

    @Test
    fun openWrtDemoReadsLogicalInterfacesWithoutOpeningATab() = runTest {
        val shell = Shell(Services(MemoryStorage(), MemoryTrustStore(), null, standalone = true), this)
        val ap = router.copy(address = "openwrt.demo", protocol = Access.OpenWrtUbusSsl)
        shell.keep(ap)
        val profiles = shell.fleet.profiles
        profiles.run(listOf(ap), ProfileTask.Interfaces)
        withTimeout(5_000) { while (shell.fleet.running) delay(5) }
        val links = profiles.links.getValue(ap)
        assertEquals(5, links.total)
        assertEquals(5, links.up)
        assertTrue(shell.routers.isEmpty())
    }

    @Test
    fun layoutStoresOnlyPresentationAndScopeIncludingSubgroups() = runTest {
        val store = MemoryStorage()
        val first = FleetLayouts(store, this)
        first.load()
        val panel = FleetLayout("Lab", "lab", DeviceKind.RouterOs, listOf(Widget.Disk, Widget.Status), Order.Disk, 2)
        first.edit(panel, add = true)
        delay(1)
        val restored = FleetLayouts(store, this)
        restored.load()
        assertEquals(panel, restored.current)
        assertTrue(panel.includes(router))
        assertFalse(panel.includes(router.copy(group = "laboratory")))
        assertFalse(panel.includes(router.copy(protocol = Access.Ssh)))
        assertTrue(panel.copy(group = "").includes(router.copy(group = "")))
        assertFalse(panel.copy(group = "").includes(router))
        assertEquals(listOf("lab", "lab/east"), folders(listOf(router)))
        val text = store.read("fleet-layouts-v1.json").orEmpty()
        assertFalse(text.contains(router.address) || text.contains(router.user) || text.contains("watching"))
        restored.remove()
        delay(1)
        val last = FleetLayouts(store, this)
        last.load()
        assertEquals(FleetLayout(), last.current)
        store.write("fleet-layouts-v1.json", "{")
        val bad = FleetLayouts(store, this)
        bad.load()
        bad.edit(panel)
        delay(1)
        assertTrue(bad.failure)
        assertEquals("{", store.read("fleet-layouts-v1.json"))
    }

    @Test
    fun reportsKeepCredentialsAndStaleNumbersOutAndEscapeSpreadsheetCells() = runTest {
        val shell = Shell(Services(MemoryStorage(), MemoryTrustStore(), null), this)
        val profiles = shell.fleet.profiles
        val item = router.copy(comment = "=2+2\tline\n2")
        profiles.health[item] = ProfileHealth(Result.Timeout, Clock.System.now(),
            DeviceSample(Reading(reading, 42, Clock.System.now()), failed = true), "lab", "board", "7")
        val report = profiles.report(listOf(item))
        assertEquals(2, report.trimEnd().lines().size)
        assertTrue(report.lines()[1].startsWith("'=2+2 line 2\t"))
        assertFalse(report.contains(item.user) || report.contains("54%") || report.contains("3d"))
    }
}
