package com.vasmarfas.networkhelm.demo

import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.ssh.ShellChannel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first

private val columns = mapOf(
    "interface" to "name type mtu mac-address running",
    "ip/address" to "address network interface",
    "ip/route" to "dst-address gateway routing-table distance",
    "ip/arp" to "address mac-address interface",
    "ip/dhcp-server/lease" to "address mac-address host-name status",
    "ip/firewall/filter" to "chain action protocol dst-port",
    "ip/firewall/nat" to "chain action out-interface",
    "ip/firewall/connection" to "protocol src-address dst-address tcp-state",
    "ip/dns/static" to "name type address",
    "system/identity" to "name",
    "system/package" to "name version disabled",
    "system/resource" to "uptime version cpu-load free-memory total-memory board-name",
).mapValues { it.value.split(' ') }

private val separators = Regex("[ /]+")
private val controls = Regex("[\\x00-\\x1f\\x7f-\\x9f]")

internal class DemoConsole(private val session: DemoSession) : ShellChannel {
    private val prompt = "[demo@${session.device.identity}] > "
    private val output = Channel<ByteArray>(Channel.BUFFERED)
    private var chunk = "RouterOS ${session.device.version}  DEMO (read-only)\r\n/interface print    /ip address print    ?\r\n$prompt".encodeToByteArray()
    private var start = 0
    private val line = StringBuilder()
    private val history = mutableListOf<String>()
    private var back = 0
    private var escape = 0
    private var lastReturn = false

    override suspend fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (start == chunk.size) {
            chunk = output.receiveCatching().getOrNull() ?: return -1
            start = 0
        }
        val count = minOf(length, chunk.size - start)
        chunk.copyInto(buffer, offset, start, start + count)
        start += count
        return count
    }

    override suspend fun write(bytes: ByteArray) {
        val echo = StringBuilder()
        for (byte in bytes) {
            val key = byte.toInt().toChar()
            when {
                key == '\u001b' -> escape = 1
                escape == 1 && (key == '[' || key == 'O') -> escape = 2
                escape == 2 && key in '0'..'9' -> continue
                escape != 0 -> {
                    if (escape == 2 && key in "AB") {
                        back = (back + if (key == 'A') 1 else -1).coerceIn(0, history.size)
                        line.clear().append(history.getOrNull(history.size - back).orEmpty())
                        echo.append("\r$prompt$line\u001b[K")
                    }
                    escape = 0
                }
                key == '\n' && lastReturn -> Unit
                key == '\t' -> {
                    val prefix = line.toString().trimStart('/').replace(' ', '/')
                    val matches = columns.keys.map { "$it/print" }.filter { it.startsWith(prefix) }
                    if (matches.isNotEmpty()) {
                        line.clear().append('/').append(matches.first().commonPrefixWith(matches.last()).replace('/', ' '))
                        echo.append("\r$prompt$line\u001b[K")
                    }
                }
                key == '\r' || key == '\n' || key == '\u0003' -> {
                    echo.append("\r\n")
                    val command = line.toString().trim()
                    if (key != '\u0003' && command.isNotEmpty()) {
                        if (history.lastOrNull() != command) history += command
                        if (history.size > 50) history.removeAt(0)
                        echo.append(answer(command))
                    }
                    back = 0
                    line.clear()
                    echo.append(prompt)
                }
                key == '\b' || key == '\u007f' -> if (line.isNotEmpty()) {
                    line.deleteAt(line.lastIndex)
                    echo.append("\b \b")
                }
                key in ' '..'~' && line.length < 256 -> {
                    line.append(key)
                    echo.append(key)
                }
            }
            lastReturn = key == '\r'
            if (echo.length >= 4096) {
                output.send(echo.toString().encodeToByteArray())
                echo.clear()
            }
        }
        if (echo.isNotEmpty()) output.send(echo.toString().encodeToByteArray())
    }

    private suspend fun answer(command: String): String {
        if (command == "?" || command == "help") return columns.keys.joinToString("\r\n", postfix = "\r\n") { "/$it print" }
        val words = command.trimStart('/').lowercase().split(separators)
        val count = words.last() == "count-only"
        val parts = if (count) words.dropLast(1) else words
        val path = parts.dropLast(1).joinToString("/")
        val fields = columns[path]?.takeIf { parts.lastOrNull() == "print" } ?: return "DEMO: print only. Type ? for commands.\r\n"
        val rows = (session.watch(MenuPath.parse(path)).first() as ListEvent.Snapshot).items
        if (count) return rows.size.toString() + "\r\n"
        return buildString {
            for ((index, row) in rows.withIndex()) {
                append(index)
                for (field in fields) {
                    val value = row[field]?.takeIf { it.isNotEmpty() } ?: continue
                    append(" $field=").append(value.take(256).replace(controls, " "))
                }
                append("\r\n")
            }
        }
    }

    override fun resize(columns: Int, rows: Int) {}

    override fun close() {
        output.close()
    }
}
