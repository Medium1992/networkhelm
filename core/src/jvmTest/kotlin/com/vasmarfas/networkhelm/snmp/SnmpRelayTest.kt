package com.vasmarfas.networkhelm.snmp

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.transport.ByteStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SnmpRelayTest {
    @Test
    fun aRefusedProcessClosesWithoutSendingCredentials() = runBlocking {
        var closed = false
        val stream = object : ByteStream {
            override suspend fun read(buffer: ByteArray, offset: Int, length: Int) = -1
            override suspend fun write(bytes: ByteArray) {
                assertEquals("router.example.org", bytes.copyOfRange(2, bytes.size - 2).decodeToString())
            }
            override fun close() { closed = true }
        }
        assertFailsWith<DeviceException> { SnmpRelay.open(stream, "router.example.org", 161) }
        assertTrue(closed)
    }

    @Test
    fun oneSocketCarriesBinaryDatagramsAcrossTimeoutsAndShortReads() = runBlocking {
        val windows = System.getProperty("os.name").startsWith("Windows")
        val python = if (windows) "python" else "python3"
        val script = SnmpRelay.COMMAND.substringAfter("python3 -c '").removeSuffix("'")
        val process = try {
            val code = if (windows) script.replace("\"", "\\\"") else script
            ProcessBuilder(python, "-c", code).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        } catch (e: IOException) {
            assumeTrue(e.message, false)
            return@runBlocking
        }
        val stream = object : ByteStream {
            override suspend fun read(buffer: ByteArray, offset: Int, length: Int) = withContext(Dispatchers.IO) {
                process.inputStream.read(buffer, offset, minOf(length, 13))
            }
            override suspend fun write(bytes: ByteArray) {
                process.outputStream.write(bytes)
                process.outputStream.flush()
            }
            override fun close() = process.outputStream.close()
        }
        try {
            val host = "127.0.0.1"
            DatagramSocket(0, InetAddress.getByName(host)).use { agent ->
                agent.soTimeout = 3000
                val relay = SnmpRelay.open(stream, host, agent.localPort)
                val request = ByteArray(513) { it.toByte() }
                val packet = DatagramPacket(ByteArray(1024), 1024)
                relay.send(request)
                agent.receive(packet)
                assertContentEquals(request, packet.data.copyOf(packet.length))
                val source = packet.socketAddress
                assertNull(relay.receive(25))
                relay.send(request)
                agent.receive(packet)
                assertEquals(source, packet.socketAddress)
                val answer = request.reversedArray()
                agent.send(DatagramPacket(answer, answer.size, source))
                assertContentEquals(answer, relay.receive(1500))
                relay.close()
                assertTrue(process.waitFor(3, TimeUnit.SECONDS))
                assertEquals(0, process.exitValue())
            }
        } finally {
            process.destroy()
        }
    }
}
