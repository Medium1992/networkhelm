package com.vasmarfas.networkhelm.snmp

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.transport.ByteStream
import com.vasmarfas.networkhelm.transport.UdpLink
import com.vasmarfas.networkhelm.transport.closingUnanswered
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

internal class SnmpRelay private constructor(private val stream: ByteStream) : UdpLink {
    private suspend fun read(size: Int): ByteArray {
        val bytes = ByteArray(size)
        var offset = 0
        while (offset < size) {
            val n = stream.read(bytes, offset, size - offset)
            if (n <= 0) throw DeviceException(ErrorCategory.ConnectionLost, "SNMP relay closed")
            offset += n
        }
        return bytes
    }

    override suspend fun send(datagram: ByteArray) {
        require(datagram.size in 1..65535)
        stream.closingUnanswered(10.seconds) { stream.write(word(datagram.size) + datagram) }
    }

    override suspend fun receive(timeoutMillis: Int): ByteArray? {
        val timeout = timeoutMillis.coerceIn(1, 65535)
        return stream.closingUnanswered(timeout.milliseconds + 10.seconds) {
            stream.write(word(0) + word(timeout))
            val header = read(2)
            val size = (header[0].toInt() and 255) * 256 + (header[1].toInt() and 255)
            if (size == 0) null else read(size)
        }
    }

    override fun close() = stream.close()

    companion object {
        private fun word(value: Int) = byteArrayOf((value ushr 8).toByte(), value.toByte())

        suspend fun open(stream: ByteStream, host: String, port: Int): SnmpRelay {
            val relay = SnmpRelay(stream)
            return stream.closingUnanswered(10.seconds) {
                val name = host.encodeToByteArray()
                require(name.size in 1..65535 && port in 1..65535)
                stream.write(word(name.size) + name + word(port))
                if (relay.read(2).decodeToString() != "OK") throw DeviceException(ErrorCategory.Unsupported, "SNMP relay unavailable")
                relay
            }
        }

        // SSH direct-tcpip cannot carry SNMP. One connected UDP socket on the last hop keeps the peer and source port across requests.
        val COMMAND = """
            python3 -c '
            import socket, sys
            src, dst = sys.stdin.buffer, sys.stdout.buffer
            def take(n):
                b = src.read(n)
                if len(b) != n:
                    sys.exit()
                return b
            def word():
                return int.from_bytes(take(2), "big")
            host = take(word()).decode()
            port = word()
            family, kind, proto, _, addr = socket.getaddrinfo(host, port, 0, socket.SOCK_DGRAM)[0]
            with socket.socket(family, kind, proto) as sock:
                sock.connect(addr)
                dst.write(b"OK")
                dst.flush()
                while True:
                    n = word()
                    if n:
                        sock.send(take(n))
                    else:
                        sock.settimeout(word() / 1000)
                        try:
                            reply = sock.recv(65535)
                        except (socket.timeout, ConnectionRefusedError, ConnectionResetError):
                            reply = b""
                        dst.write(len(reply).to_bytes(2, "big") + reply)
                        dst.flush()
            '
        """.trimIndent()
    }
}
