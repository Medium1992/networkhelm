package com.vasmarfas.networkhelm.miknative

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.transport.ByteStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

private const val PACKET_PAYLOAD = 1450

// the router end of a stream as MAC-Telnet packets: an ack for a start, an ack with the count of bytes taken for data
private class MacBridge(
    private val stream: ByteStream,
    private val scope: CoroutineScope,
    private var dropData: Int = 0,
    private val startAckDelayMillis: Long = 0,
) : MacTelnetTransport {
    private val routerMac = MacAddress.parse("66:77:88:99:aa:bb")
    private val clientMac = MacAddress.parse("00:11:22:33:44:55")
    private val loopback = "127.0.0.1"
    private var deliver: ((ByteArray, String, Int) -> Unit)? = null
    private var key = 0
    private var taken = 0L
    private var sent = 0L
    val seen = CopyOnWriteArrayList<ByteArray>()
    var loseNextAck = false

    init {
        scope.launch {
            val buffer = ByteArray(4096)
            while (true) {
                val count = stream.read(buffer, 0, buffer.size)
                if (count < 0) break
                for (start in 0 until count step PACKET_PAYLOAD) {
                    val chunk = buffer.copyOfRange(start, minOf(start + PACKET_PAYLOAD, count))
                    reply(MacTelnetPacketType.DATA, sent, chunk)
                    sent += chunk.size
                }
            }
            reply(MacTelnetPacketType.END, sent)
        }
    }

    override fun onMessage(handler: (bytes: ByteArray, source: String, port: Int) -> Unit) {
        deliver = handler
    }

    override fun send(bytes: ByteArray, destination: String, port: Int) {
        seen += bytes
        val header = decodeHeader(bytes, fromServer = false)
        key = header.sessionKey
        when (header.type) {
            MacTelnetPacketType.SESSION_START -> scope.launch {
                delay(startAckDelayMillis)
                reply(MacTelnetPacketType.ACK, 0)
            }
            MacTelnetPacketType.DATA -> {
                if (header.counter == taken) {
                    if (dropData > 0) {
                        dropData--
                        return
                    }
                    val payload = bytes.copyOfRange(MAC_TELNET_HEADER_LEN, bytes.size)
                    taken += payload.size
                    scope.launch { stream.write(payload) }
                }
                if (loseNextAck) loseNextAck = false else reply(MacTelnetPacketType.ACK, taken)
            }
            MacTelnetPacketType.END -> stream.close()
        }
    }

    override fun close() {}

    fun reply(type: Int, counter: Long, payload: ByteArray = ByteArray(0)) {
        val header = encodeHeader(type, routerMac, clientMac, key, counter, fromServer = true, clientType = MAC_NATIVE_CLIENT_TYPE)
        deliver?.invoke(header + payload, loopback, MAC_TELNET_PORT)
    }

    fun dataSizes() = seen.filter { it[1].toInt() and 0xFF == MacTelnetPacketType.DATA }.map { it.size - MAC_TELNET_HEADER_LEN }
}

class MacNativeSessionTest {
    private val routerMac = MacAddress.parse("66:77:88:99:aa:bb")
    private val clientMac = MacAddress.parse("00:11:22:33:44:55")
    private val loopback = "127.0.0.1"

    private fun CoroutineScope.open(bridge: MacBridge): MacTelnetSession {
        val session = MacTelnetSession(bridge, clientMac, routerMac, "admin", "secret", native = true, destinationAddress = loopback, scope = this)
        bridge.onMessage { bytes, _, _ -> session.handlePacket(bytes) }
        session.start()
        return session
    }

    @Test
    fun theLoginAndRequestsRideOnMacPackets() = runBlocking {
        val (end, server) = pipe()
        val router = FakeRouter(this, server, "admin", "secret") { message ->
            if (message.number(M2Key.Command) == 7L) reply(message, 5 to M2Value.Text("CHR"))
        }
        val bridge = MacBridge(end, this)
        val connection = connectMacNative(routerMac, "admin", "secret", this, clientMac, bridge, loopback, timeoutMillis = 5_000L)
        try {
            assertEquals("CHR", connection.newSource().request(listOf(13, 4), M2Value.U8(7)).text(5))
            val start = bridge.seen.first()
            assertEquals(MacTelnetPacketType.SESSION_START, start[1].toInt() and 0xFF)
            assertEquals(MAC_TELNET_HEADER_LEN, start.size)
            assertContentEquals(MAC_NATIVE_CLIENT_TYPE, start.copyOfRange(16, 18))
        } finally {
            connection.close()
            router.close()
        }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun aReplyCanFinishTheReadWhileItsAckIsStillMissing() = runTest {
        val (end, server) = pipe()
        val router = FakeRouter(this, server, "admin", "secret") { reply(it, 5 to M2Value.Text("CHR")) }
        val bridge = MacBridge(end, this)
        val connection = connectMacNative(routerMac, "admin", "secret", this, clientMac, bridge, loopback)
        val source = connection.newSource()
        try {
            bridge.loseNextAck = true
            val before = bridge.dataSizes().size
            val sent = currentTime
            repeat(2) { assertEquals("CHR", source.request(listOf(13, 4), M2Value.U8(7)).text(5)) }
            assertEquals(sent, currentTime)
            advanceTimeBy(200)
            assertEquals(before + 2, bridge.dataSizes().size)
        } finally {
            source.close()
            connection.close()
            router.close()
        }
    }

    @Test
    fun aWrongPasswordIsRefusedAsOverTcp() = runBlocking {
        val (end, server) = pipe()
        FakeRouter(this, server, "admin", "secret") {}
        val bridge = MacBridge(end, this)
        val error = assertFailsWith<DeviceException> {
            connectMacNative(routerMac, "admin", "guess", this, clientMac, bridge, loopback, timeoutMillis = 5_000L)
        }
        assertEquals(ErrorCategory.PermissionDenied, error.category)
    }

    @Test
    fun largeWritesGoInPacketsOfAtMost1450Bytes() = runBlocking {
        val (end, server) = pipe()
        val bridge = MacBridge(end, this)
        val session = open(bridge)
        try {
            val data = ByteArray(4000) { it.toByte() }
            session.write(data)
            val received = ByteArray(data.size)
            var count = 0
            while (count < data.size) count += withTimeout(2_000) { server.read(received, count, data.size - count) }
            assertContentEquals(data, received)
            assertEquals(listOf(1450, 1450, 1100), bridge.dataSizes())
        } finally {
            session.close()
            server.close()
        }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun theWindowAdvancesOnlyAtAnAcknowledgedPacketBoundary() = runTest {
        val (end, server) = pipe()
        val bridge = MacBridge(end, this, dropData = 100)
        val session = open(bridge)
        try {
            session.readyDeferred.await()
            val write = async { session.write(ByteArray(17 * PACKET_PAYLOAD)) }
            runCurrent()
            assertEquals(16, bridge.dataSizes().size)
            bridge.reply(MacTelnetPacketType.ACK, 5L * PACKET_PAYLOAD - 1)
            runCurrent()
            assertEquals(16, bridge.dataSizes().size)
            bridge.reply(MacTelnetPacketType.ACK, 5L * PACKET_PAYLOAD)
            runCurrent()
            assertEquals(17, bridge.dataSizes().size)
            bridge.reply(MacTelnetPacketType.ACK, 3L * PACKET_PAYLOAD)
            bridge.reply(MacTelnetPacketType.ACK, 16L * PACKET_PAYLOAD)
            runCurrent()
            assertFalse(write.isCompleted)
            bridge.reply(MacTelnetPacketType.ACK, 17L * PACKET_PAYLOAD)
            write.await()
            assertEquals(0L, currentTime)
        } finally {
            session.close()
            server.close()
        }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun aLostPacketRepeatsOnlyTheUnconfirmedTailOfTheWindow() = runTest {
        val (end, server) = pipe()
        val bridge = MacBridge(end, this, dropData = 1)
        val session = open(bridge)
        try {
            session.readyDeferred.await()
            val write = async { session.write(ByteArray(3 * PACKET_PAYLOAD + 7)) }
            runCurrent()
            bridge.reply(MacTelnetPacketType.ACK, 2900)
            advanceTimeBy(100)
            assertEquals(4, bridge.dataSizes().size)
            runCurrent()
            assertEquals(listOf(1450, 1450, 1450, 7, 1450, 7), bridge.dataSizes())
            bridge.reply(MacTelnetPacketType.ACK, 4357)
            write.await()
        } finally {
            session.close()
            server.close()
        }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun nativeWritesTimeOutTogetherWhenNoPacketIsAcknowledged() = runTest {
        val (end, server) = pipe()
        val bridge = MacBridge(end, this, dropData = 100)
        val session = open(bridge)
        try {
            session.readyDeferred.await()
            val first = checkNotNull(session.enqueueNative(byteArrayOf(1)))
            val second = checkNotNull(session.enqueueNative(byteArrayOf(2)))
            advanceTimeBy(3100)
            assertFalse(first.isCompleted)
            assertEquals(62, bridge.dataSizes().size)
            runCurrent()
            assertEquals(ErrorCategory.ConnectionLost, assertFailsWith<DeviceException> { first.await() }.category)
            assertEquals(ErrorCategory.ConnectionLost, assertFailsWith<DeviceException> { second.await() }.category)
        } finally {
            session.close()
            server.close()
        }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun cancellingHalfOfANativeFrameClosesTheStream() = runTest {
        val (end, server) = pipe()
        val bridge = MacBridge(end, this, dropData = 100)
        val session = open(bridge)
        try {
            session.readyDeferred.await()
            val write = async { session.write(ByteArray(17 * PACKET_PAYLOAD)) }
            runCurrent()
            write.cancelAndJoin()
            assertEquals(16, bridge.dataSizes().size)
            assertFailsWith<DeviceException> { session.write(byteArrayOf(1)) }
        } finally {
            session.close()
            server.close()
        }
    }

    @Test
    fun closingTheStreamReleasesEveryWriterInTheWindow() = runTest {
        val (end, server) = pipe()
        val bridge = MacBridge(end, this, dropData = 1)
        val session = open(bridge)
        try {
            session.readyDeferred.await()
            val first = checkNotNull(session.enqueueNative(byteArrayOf(1)))
            val next = checkNotNull(session.enqueueNative(byteArrayOf(2)))
            assertEquals(listOf(1, 1), bridge.dataSizes())
            session.close()
            assertFailsWith<DeviceException> { first.await() }
            assertFailsWith<DeviceException> { next.await() }
        } finally {
            session.close()
            server.close()
        }
    }

    @Test
    fun dataFromTheRouterReadsAsOneStream() = runBlocking {
        val (end, server) = pipe()
        val bridge = MacBridge(end, this)
        val session = open(bridge)
        try {
            val data = ByteArray(3000) { (it * 7).toByte() }
            server.write(data)
            val received = ByteArray(data.size)
            var count = 0
            while (count < data.size) count += withTimeout(2_000) { session.read(received, count, data.size - count) }
            assertContentEquals(data, received)
        } finally {
            session.close()
            server.close()
        }
    }

    @Test
    fun aReadTakesQueuedPacketsUpToItsLimitAndNeverWaitsForAnotherOne() = runTest {
        val (end, server) = pipe()
        val bridge = MacBridge(end, this)
        val session = open(bridge)
        try {
            session.readyDeferred.await()
            val data = ByteArray(9)
            assertEquals(0, session.read(data, 0, 0))
            bridge.reply(MacTelnetPacketType.DATA, 0, "abc".encodeToByteArray())
            bridge.reply(MacTelnetPacketType.DATA, 3, "def".encodeToByteArray())
            assertEquals(4, session.read(data, 1, 4))
            assertEquals(2, session.read(data, 5, 4))
            assertEquals("abcdef", data.decodeToString(1, 7))
            assertEquals(0, data[7].toInt())
        } finally {
            session.close()
            server.close()
        }
    }

    @Test
    fun aGapHoldsLaterBytesUntilOneAckCanCoverThemAll() = runTest {
        val (end, server) = pipe()
        val bridge = MacBridge(end, this)
        val session = open(bridge)
        try {
            session.readyDeferred.await()
            fun packet(at: Long, text: String) {
                val header = encodeHeader(MacTelnetPacketType.DATA, routerMac, clientMac, session.sessionKey, at, fromServer = true, clientType = MAC_NATIVE_CLIENT_TYPE)
                session.handlePacket(header + text.encodeToByteArray())
            }
            packet(4, "ef")
            packet(4, "ef")
            packet(2, "cd")
            assertEquals(0L, decodeHeader(bridge.seen.last(), fromServer = false).counter)
            packet(0, "ab")
            assertEquals(6L, decodeHeader(bridge.seen.last(), fromServer = false).counter)
            packet(2, "cd")
            packet(6, "g")
            val data = ByteArray(7)
            var read = 0
            withTimeout(1_000) {
                while (read < data.size) read += session.read(data, read, data.size - read)
            }
            assertEquals("abcdefg", data.decodeToString())
        } finally {
            session.close()
            server.close()
        }
    }

    @Test
    fun aLostPacketIsSentAgain() = runBlocking {
        val (end, server) = pipe()
        val bridge = MacBridge(end, this, dropData = 1)
        val session = open(bridge)
        try {
            val data = "frame".encodeToByteArray()
            withTimeout(2_000) { session.write(data) }
            val received = ByteArray(data.size)
            withTimeout(2_000) { server.read(received, 0, received.size) }
            assertContentEquals(data, received)
            assertEquals(listOf(data.size, data.size), bridge.dataSizes())
        } finally {
            session.close()
            server.close()
        }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun aLostPacketAfterLoginUsesItsOwnTimerAndSurvivesACancelledWait() = runTest {
        val (end, server) = pipe()
        val bridge = MacBridge(end, this, dropData = 1, startAckDelayMillis = 100)
        val session = open(bridge)
        try {
            session.readyDeferred.await()
            val sent = currentTime
            val first = async { session.write(byteArrayOf(1)) }
            runCurrent()
            first.cancelAndJoin()
            val second = async { session.write(byteArrayOf(2, 3)) }
            runCurrent()
            assertEquals(listOf(1), bridge.dataSizes())
            second.await()
            assertEquals(100L, currentTime - sent)
            assertEquals(listOf(1, 1, 2), bridge.dataSizes())
        } finally {
            session.close()
            server.close()
        }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun anAckBeyondTheBytesSentCannotCompleteAWrite() = runTest {
        val (end, server) = pipe()
        val bridge = MacBridge(end, this, dropData = 1)
        val session = open(bridge)
        try {
            session.readyDeferred.await()
            val write = async { session.write(byteArrayOf(7)) }
            runCurrent()
            session.handlePacket(encodeHeader(MacTelnetPacketType.ACK, routerMac, clientMac, session.sessionKey, 2, fromServer = true, clientType = MAC_NATIVE_CLIENT_TYPE))
            runCurrent()
            assertFalse(write.isCompleted)
            write.await()
            assertEquals(listOf(1, 1), bridge.dataSizes())
        } finally {
            session.close()
            server.close()
        }
    }

    @Test
    fun aStartThatIsAnsweredSlowlyIsNotRepeated() = runBlocking {
        val (end, server) = pipe()
        val bridge = MacBridge(end, this, startAckDelayMillis = 100)
        val session = open(bridge)
        try {
            withTimeout(2_000) { session.readyDeferred.await() }
            assertEquals(1, bridge.seen.count { it[1].toInt() and 0xFF == MacTelnetPacketType.SESSION_START })
        } finally {
            session.close()
            server.close()
        }
    }

    @Test
    fun aRouterThatDoesNotAnswerTheStartFails() = runBlocking {
        val silent = object : MacTelnetTransport {
            override fun send(bytes: ByteArray, destination: String, port: Int) {}
            override fun onMessage(handler: (bytes: ByteArray, source: String, port: Int) -> Unit) {}
            override fun close() {}
        }
        val error = assertFailsWith<DeviceException> {
            connectMacNative(routerMac, "admin", "secret", this, clientMac, silent, loopback, timeoutMillis = 50)
        }
        assertEquals(ErrorCategory.ConnectionLost, error.category)
    }
}
