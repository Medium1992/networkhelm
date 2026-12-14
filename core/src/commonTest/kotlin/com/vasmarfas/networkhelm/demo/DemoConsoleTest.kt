package com.vasmarfas.networkhelm.demo

import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.ssh.ShellChannel
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DemoConsoleTest {
    private suspend fun ShellChannel.reply(line: String = ""): String {
        if (line.isNotEmpty()) write(line.encodeToByteArray())
        val buffer = ByteArray(17)
        val result = StringBuilder()
        while (!result.endsWith("[demo@demo-hap] > ")) {
            val n = read(buffer, 1, 16)
            check(n > 0)
            result.append(buffer.decodeToString(1, n + 1))
        }
        return result.toString()
    }

    @Test
    fun demoPrintReadsTheSameRowsAsTheWindow() = runTest {
        val device = assertNotNull(demoRouter("routeros.demo"))
        assertNull(device.ssh)
        assertNull(demoRouter("linux.demo")?.terminalSession)
        val shell = assertNotNull(device.terminalSession).shell("xterm", 80, 24)
        assertTrue("read-only" in shell.reply())
        val commands = shell.reply("?\r").lines().filter { it.startsWith("/") }
        assertTrue("/interface print" in commands)
        for (command in commands) assertFalse("DEMO:" in shell.reply("$command\r"), command)
        assertTrue("192.168.88.1/24" in shell.reply("/ip address print\r\n"))
        val path = MenuPath.parse("ip/address")
        val count = device.count(path)
        device.add(path, mapOf("address" to "192.0.2.9/24", "interface" to "bridge\u001b[0m"))
        val next = shell.reply("\u001b[A\r")
        assertTrue("192.0.2.9/24" in next)
        assertFalse("\u001b[0m" in next)
        assertTrue("\r\n${count + 1}\r\n" in shell.reply("/ip/address/print count-only\r"))
        shell.close()
        assertEquals(-1, shell.read(ByteArray(1), 0, 1))
    }

    @Test
    fun eachWindowHasItsOwnInputAndOnlyAcceptsPrint() = runTest {
        val device = assertNotNull(demoRouter("routeros.demo"))
        val console = assertNotNull(device.terminalSession)
        val one = console.shell("xterm", 80, 24)
        val two = console.shell("xterm", 80, 24)
        one.reply()
        two.reply()
        one.write("/system id".encodeToByteArray())
        assertTrue("DEMO:" in two.reply("/system identity set name=changed\r"))
        assertTrue("name=demo-hap" in one.reply("\t\r"))
        assertTrue("DEMO:" in two.reply("/ip address print; /system reboot\r"))
        assertTrue("192.168.88.1" in two.reply("/ip address printz\b\r"))
        assertFalse("address=" in two.reply("/ip address print\u0003"))
        one.close()
        two.close()
    }
}
