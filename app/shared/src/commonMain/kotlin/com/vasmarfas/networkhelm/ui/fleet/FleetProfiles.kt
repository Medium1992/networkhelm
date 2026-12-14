package com.vasmarfas.networkhelm.ui.fleet

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.vasmarfas.networkhelm.Shell
import com.vasmarfas.networkhelm.app.DeviceKind
import com.vasmarfas.networkhelm.app.SavedRouter
import com.vasmarfas.networkhelm.demo.demoRouter
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.openwrt.RouterOsLayer
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.session.watchSettings
import com.vasmarfas.networkhelm.ui.connect.ConnectState
import com.vasmarfas.networkhelm.ui.connect.Problem
import com.vasmarfas.networkhelm.ui.connect.TrustQuestions
import com.vasmarfas.networkhelm.ui.connect.unattendedRoute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.time.TimeSource

internal enum class ProfileTask { Resources, Interfaces, Neighbors, Backup }
internal enum class Condition { All, Responding, Attention, Unchecked, Watching }

internal val DeviceSession.nativeOpenWrt get() = device.platform == Platform.OpenWrt && this !is RouterOsLayer

internal val DeviceSession.resourcePath: MenuPath
    get() = MenuPath.parse(if (nativeOpenWrt) "status/resource" else "system/resource")

internal val DeviceSession.interfacePath: MenuPath
    get() = MenuPath.parse(when {
        nativeOpenWrt || device.platform == Platform.Vyos -> "status/interfaces"
        device.platform == Platform.Pfsense || device.platform == Platform.Opnsense -> "interfaces/overview"
        else -> "interface"
    })

internal enum class LinkState { Up, Down, Disabled }

internal fun Item.linkState(): LinkState? {
    val status = (this["running"] ?: this["up"] ?: this["status"] ?: this["state"])?.lowercase()
    return when {
        this["disabled"] in ValueType.Flag.on || status == "disabled" -> LinkState.Disabled
        status in ValueType.Flag.on || status == "up" || status == "running" -> LinkState.Up
        status == "false" || status == "down" || status == "no" || status == "0" || status == "off" || status == "no carrier" -> LinkState.Down
        else -> when (this["s-l"]?.lowercase()) {
            "u/u" -> LinkState.Up
            "u/d", "d/d", "d/u" -> LinkState.Down
            "a/d", "a/u" -> LinkState.Disabled
            else -> null
        }
    }
}

internal data class Links(val total: Int, val up: Int, val disabled: Int, val down: List<String>, val errors: List<String>, val at: Instant = Clock.System.now()) {
    val unknown get() = total - up - disabled - down.size
}

internal val portErrors = setOf("rx-error", "tx-error", "rx-errors", "tx-errors", "inerrs", "outerrs")

internal fun linksOf(rows: List<Item>): Links {
    var up = 0
    var disabled = 0
    val down = mutableListOf<String>()
    val errors = mutableListOf<String>()
    for (row in rows) {
        val label = row["name"] ?: row["interface"] ?: row["device"] ?: row.id
        when (row.linkState()) {
            LinkState.Disabled -> disabled++
            LinkState.Up -> up++
            LinkState.Down -> down.add(label)
            null -> Unit
        }
        if (portErrors.any { (row[it]?.toLongOrNull() ?: 0L) > 0 }) errors.add(label)
    }
    return Links(rows.size, up, disabled, down, errors)
}

internal data class ProfileHealth(
    val status: Result,
    val at: Instant,
    val sample: DeviceSample,
    val identity: String,
    val board: String,
    val version: String,
) {
    fun attention(limit: Int) = status != Result.Ready || sample.alarms(limit).isNotEmpty()
}

internal val SavedRouter.label get() = comment.ifBlank { address }
internal val SavedRouter.displayUser get() = if (protocol.kind == DeviceKind.Opnsense) "" else user

private data class Reply(
    val result: Result,
    val reading: Reading? = null,
    val identity: String = "",
    val version: String = "",
    val board: String = "",
    val links: Links? = null,
    val neighbors: List<Peer>? = null,
)

private fun Problem?.status(): Result = when (this) {
    is Problem.Timeout -> Result.Timeout
    is Problem.Refused, is Problem.UnknownHost, is Problem.Unreachable, is Problem.NoSnmp, is Problem.NoUpnp -> Result.Disconnected
    is Problem.Unsupported, Problem.MacTelnetUnsupported, Problem.Tcp8291Unsupported, Problem.NoRest -> Result.Unsupported
    is Problem.Other -> Result.Failed
    else -> Result.Manual
}

internal class FleetProfiles(private val shell: Shell, private val fleet: Fleet) {
    val watching = mutableStateListOf<SavedRouter>()
    val suspended = mutableStateListOf<SavedRouter>()
    val polling = mutableStateMapOf<SavedRouter, Job>()
    val health = mutableStateMapOf<SavedRouter, ProfileHealth>()
    val links = mutableStateMapOf<SavedRouter, Links>()
    val peers = mutableStateMapOf<SavedRouter, List<Peer>>()
    val mapResults = mutableStateMapOf<SavedRouter, Result>()
    val marks = mutableStateMapOf<SavedRouter, Result>()
    var task by mutableStateOf(ProfileTask.Resources)
        private set
    var condition by mutableStateOf(Condition.All)
    var watchOnly by mutableStateOf(false)
    val query = TextFieldState()
    var mapSaved by mutableStateOf(false)
    val alerts get() = watching.count { health[it]?.attention(fleet.limit) == true } + suspended.size
    private var poll: Job? = null
    private val locks = mutableMapOf<SavedRouter, Mutex>()

    fun reconcile(book: List<SavedRouter>) {
        val kept = book.toSet()
        fleet.saved.retainAll(kept)
        fleet.savedResults.keys.retainAll(kept)
        fleet.problems.keys.retainAll(kept)
        watching.retainAll(kept)
        suspended.retainAll(kept)
        if (watching.isEmpty()) poll?.cancel()
        health.keys.retainAll(kept)
        links.keys.retainAll(kept)
        peers.keys.retainAll(kept)
        mapResults.keys.retainAll(kept)
        marks.keys.retainAll(kept)
        locks.keys.retainAll(kept)
    }

    fun scoped(book: List<SavedRouter>, board: FleetLayout): List<SavedRouter> {
        val text = query.text.toString().trim()
        val monitored = if (watchOnly) watching.toSet() else null
        return book.filter { router ->
            val included = monitored?.contains(router) ?: board.includes(router)
            if (!included) return@filter false
            val status = health[router]
            text.isEmpty() || listOfNotNull(
                router.address, router.comment, router.displayUser, router.group, router.protocol.kind.name,
                router.protocol.name, status?.identity, status?.version, status?.board,
            ).any { it.contains(text, ignoreCase = true) }
        }
    }

    fun targets(rows: List<SavedRouter>): List<SavedRouter> {
        if (fleet.saved.isEmpty()) return rows
        val selected = fleet.saved.toSet()
        return rows.filter { it in selected }
    }

    fun ordered(scope: List<SavedRouter>, order: Order): List<SavedRouter> {
        val rows = scope.filter {
            val item = health[it]
            when (condition) {
                Condition.All -> true
                Condition.Responding -> item?.attention(fleet.limit) == false
                Condition.Attention -> item?.attention(fleet.limit) == true
                Condition.Unchecked -> item == null
                Condition.Watching -> it in watching
            }
        }
        val byName = compareBy<SavedRouter>({ it.label.lowercase() }, { it.address }, { it.displayUser })
        if (order == Order.Name) return rows.sortedWith(byName)
        return rows.sortedWith(compareByDescending<SavedRouter> { key ->
            val item = health[key]
            val read = item?.sample?.reading
            when (order) {
                Order.Issues -> if (item?.attention(fleet.limit) == true) 1.0 else 0.0
                Order.Cpu -> read?.cpu
                Order.Memory -> read?.memory
                Order.Disk -> read?.disk
                Order.Slow -> read?.elapsed?.toDouble()
                Order.Name -> null
            }
        }.then(byName))
    }

    fun report(targets: List<SavedRouter>): String = buildString {
        appendLine("device\taddress\tgroup\tprotocol\tversion\tstatus\tchecked\tms\tcpu_pct\tram_pct\tdisk_pct\tuptime\tlinks_up\tlinks_down")
        for (router in targets) {
            val status = health[router]
            val item = status?.takeIf { it.status == Result.Ready }?.sample?.reading
            val ports = links[router]
            val values = listOf(router.label, router.address, router.group, router.protocol.name, status?.version, status?.status,
                status?.at, item?.elapsed, item?.cpu?.toInt(), item?.memory?.toInt(), item?.disk?.toInt(), item?.values?.get("uptime"), ports?.up, ports?.down?.size)
            appendLine(values.joinToString("\t") {
                val value = it?.toString().orEmpty().replace('\t', ' ').replace('\r', ' ').replace('\n', ' ')
                if (value.trimStart().firstOrNull() in listOf('=', '+', '-', '@')) "'$value" else value
            })
        }
    }

    fun run(targets: List<SavedRouter>, action: ProfileTask) {
        if (fleet.running || targets.isEmpty()) return
        task = action
        if (action == ProfileTask.Neighbors) {
            peers.clear()
            mapSaved = true
        }
        if (action == ProfileTask.Interfaces) for (target in targets) links.remove(target)
        val replies = mutableMapOf<SavedRouter, Reply>()
        val book = shell.saved.routers.value
        val results = if (action == ProfileTask.Neighbors) mapResults else marks
        if (action == ProfileTask.Neighbors) marks.clear()
        fleet.batch(targets, results, { router, result -> publish(router, action, result, replies.remove(router)) }) { router ->
            val reply = read(router, action, book)
            replies[router] = reply
            reply.result
        }
    }

    fun pause() {
        poll?.cancel()
        poll = null
        polling.clear()
        watching.clear()
        suspended.clear()
    }

    fun changeWatch(targets: List<SavedRouter>) {
        if (targets.isEmpty()) return
        val group = targets.toSet()
        val next = if (watching.containsAll(group)) watching.filterNot { it in group } else watching.toList() + targets
        val held = suspended.filterNot { it in group }
        monitor(next)
        suspended.addAll(held)
    }

    fun monitor(targets: List<SavedRouter>) {
        pause()
        val book = shell.saved.routers.value
        val known = book.toSet()
        watching.addAll(targets.distinct().filter { it in known })
        if (watching.isEmpty()) return
        poll = shell.scope.launch {
            while (isActive && watching.isNotEmpty()) {
                if (!fleet.running) fleet.parallel(watching.toList()) { router ->
                    if (router !in watching || fleet.running) return@parallel
                    val owner = requireNotNull(currentCoroutineContext()[Job])
                    polling[router] = owner
                    try {
                        var reply: Reply? = null
                        val result = fleet.attempt {
                            read(router, ProfileTask.Resources, book).also { reply = it }.result
                        }
                        currentCoroutineContext().ensureActive()
                        if (polling[router] === owner && router in watching) {
                            publish(router, ProfileTask.Resources, result, reply)
                            if (result != Result.Ready && result != Result.Timeout && result != Result.Disconnected) {
                                watching.remove(router)
                                if (result != Result.Missing) {
                                    suspended.add(router)
                                    fleet.event(router.label, Alarm.Access)
                                }
                            }
                        }
                    } finally {
                        if (polling[router] === owner) polling.remove(router)
                    }
                }
                if (watching.isNotEmpty()) delay(fleet.period * 1000L)
            }
        }
    }

    private fun publish(router: SavedRouter, action: ProfileTask, result: Result, reply: Reply?) {
        if (result == Result.Missing || router !in shell.saved.routers.value) {
            if (action == ProfileTask.Neighbors) mapResults.remove(router) else marks.remove(router)
            return
        }
        if (result == Result.Ready) {
            reply?.links?.let { links[router] = it }
            reply?.neighbors?.let { peers[router] = it }
        }
        if (action != ProfileTask.Resources) return
        if (result == Result.Ready) suspended.remove(router)
        val previous = health[router]
        val last = previous?.sample ?: DeviceSample()
        val sample = when (result) {
            Result.Ready, Result.Disconnected, Result.Timeout -> fleet.record(router.label, last, reply?.reading)
            else -> last
        }
        health[router] = ProfileHealth(
            result, Clock.System.now(), sample,
            reply?.identity?.ifBlank { null } ?: previous?.identity.orEmpty(),
            reply?.board?.ifBlank { null } ?: previous?.board.orEmpty(),
            reply?.version?.ifBlank { null } ?: previous?.version.orEmpty(),
        )
    }

    private suspend fun read(router: SavedRouter, action: ProfileTask, book: List<SavedRouter>): Reply = supervisorScope {
        if (router !in shell.saved.routers.value || shell.saved.failure != null) return@supervisorScope Reply(Result.Missing)
        val route = router.unattendedRoute(book) ?: return@supervisorScope Reply(Result.Manual)
        val lock = locks.getOrPut(router) { Mutex() }
        val request = async {
            lock.withLock {
                if (router.unattendedRoute(shell.saved.routers.value) != route) Reply(Result.Manual)
                else session(router, action)
            }
        }
        val changed = launch {
            shell.saved.routers.first { router.unattendedRoute(it) != route }
            request.cancel()
        }
        try {
            request.await()
        } catch (e: CancellationException) {
            currentCoroutineContext().ensureActive()
            Reply(if (router in shell.saved.routers.value) Result.Manual else Result.Missing)
        } finally {
            changed.cancel()
        }
    }

    private suspend fun session(router: SavedRouter, action: ProfileTask): Reply = coroutineScope {
        if (router !in shell.saved.routers.value) return@coroutineScope Reply(Result.Missing)
        val start = TimeSource.Monotonic.markNow()
        var opened = if (shell.services.standalone) demoRouter(router.address) else null
        try {
            if (opened == null) {
                val form = ConnectState(shell.services, shell.saved, this, TrustQuestions(), unattended = true)
                form.connectSaved(router) { session, _, _ -> opened = session }
                if (opened == null) return@coroutineScope Reply(form.problem.status())
            }
            val session = requireNotNull(opened)
            val device = session.device
            if (DeviceKind.of(device.platform) != router.protocol.kind || session.capabilities.offline) return@coroutineScope Reply(Result.Unsupported)
            currentCoroutineContext().ensureActive()
            if (router !in shell.saved.routers.value) return@coroutineScope Reply(Result.Missing)
            when (action) {
                ProfileTask.Resources -> {
                    val item = session.watchSettings(session.resourcePath).firstOrNull() ?: return@coroutineScope Reply(Result.Unsupported)
                    val reading = Reading(item, start.elapsedNow().inWholeMilliseconds, Clock.System.now())
                    Reply(Result.Ready, reading, device.identity, device.version.ifBlank { item["version"].orEmpty() }, device.board)
                }
                ProfileTask.Interfaces -> {
                    val rows = session.watch(session.interfacePath).filterIsInstance<ListEvent.Snapshot>().firstOrNull()?.items
                        ?: return@coroutineScope Reply(Result.Unsupported)
                    Reply(Result.Ready, links = linksOf(rows))
                }
                ProfileTask.Neighbors -> {
                    val rows = session.neighbors(limit = 1000) ?: return@coroutineScope Reply(Result.Unsupported)
                    Reply(Result.Ready, neighbors = rows)
                }
                ProfileTask.Backup -> Reply(fleet.copies.save(router.address, session) { router in shell.saved.routers.value })
            }
        } finally {
            currentCoroutineContext().cancelChildren()
            opened?.close()
        }
    }
}
