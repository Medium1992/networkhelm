package com.vasmarfas.networkhelm.session

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.DeviceInfo
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.ssh.ExecResult
import com.vasmarfas.networkhelm.ssh.SftpClient
import com.vasmarfas.networkhelm.ssh.ShellChannel
import com.vasmarfas.networkhelm.ssh.SshSession
import com.vasmarfas.networkhelm.transport.ByteStream
import kotlinx.coroutines.test.runTest
import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LinuxGuardShellTest {

    private val sh = if (System.getProperty("os.name").startsWith("Windows")) File(System.getenv("ProgramFiles"), "Git/bin/sh.exe").path else "sh"

    // the copies of the guard stand in a directory of the test, and the minute it waits lasts a tenth of a second
    private inner class Host(private val wait: String) : SshSession {
        val directory: File = Files.createTempDirectory("linux-guard-").toFile()
        val conf = File(directory, "wg0.conf")

        init {
            assumeTrue("sh or nohup is unavailable", runCatching { ProcessBuilder(sh, "-c", "PATH=/usr/bin:/bin; command -v nohup mktemp >/dev/null").start().waitFor() == 0 }.getOrDefault(false))
            conf.writeText(OLD)
        }

        fun kept() = directory.listFiles().orEmpty().filter { it.name.startsWith("networkhelm-") }

        fun script(name: String, text: String) = File(directory, name).run {
            writeText("#!/bin/sh\n$text\n")
            setExecutable(true)
        }

        // until the guard has put the file back and thrown its copy away
        fun awaitGuard() {
            val end = System.nanoTime() + 10_000_000_000
            while (kept().isNotEmpty()) {
                check(System.nanoTime() < end) { "the guard did not put the file back in 10 s" }
                Thread.sleep(20)
            }
        }

        override suspend fun exec(command: String): ExecResult {
            if (command == "id -u") return ExecResult("0\n", "", 0)
            val local = command.replace("/tmp/networkhelm-", "./networkhelm-").replace("/etc/", "etc/").replace("sleep 60", "sleep $wait")
            val process = ProcessBuilder(sh, "-c", "PATH=.:/usr/bin:/bin; $local").directory(directory).start()
            process.outputStream.close()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            return ExecResult(output.replace("./networkhelm-", "/tmp/networkhelm-"), process.errorStream.bufferedReader().use { it.readText() }, process.waitFor())
        }

        override suspend fun process(command: String): ByteStream = error("no process")
        override suspend fun shell(term: String, columns: Int, rows: Int): ShellChannel = error("no shell")
        override suspend fun sftp(): SftpClient = error("no SFTP")
        override suspend fun forward(host: String, port: Int): ByteStream = error("no forwarding")
        override fun close() = Unit
    }

    // as the backup of a WireGuard interface: a file there was no copy of is taken for one the change made
    private val backup = LinuxGuard.Backup("vpn", "if [ -e wg0.conf ]; then cp -p wg0.conf \"\$B/0\"; fi", "if [ -e \"\$1/0\" ]; then cp -p \"\$1/0\" wg0.conf; else rm -f wg0.conf; fi")

    private fun guard(host: Host, login: (suspend () -> Unit)? = null) = LinuxGuard(host, Root(host, null), login)

    // the host lets a new login in before the first change and none after it
    private fun refused(host: Host): SshHostSession {
        var logins = 0
        return SshHostSession(host, DeviceInfo(Platform.Ssh, "rd-test", "Linux 6.8.4", "x86_64", "", emptySet(), setOf("read", "write")), linux = true) { if (++logins > 1) error("refused") }
    }

    @Test
    fun aChangeThatFailsAfterTheGuardPutTheFileBackLeavesTheFile() = runTest {
        val host = Host("0.1")
        val failed = assertFailsWith<IllegalStateException> {
            guard(host).guarded(backup) {
                host.conf.writeText(NEW)
                host.awaitGuard()
                error("the name of the server is not known")
            }
        }
        assertEquals("the name of the server is not known", failed.message)
        assertEquals(OLD, host.conf.readText())
    }

    @Test
    fun aChangeTheGuardTookBackIsNotToldToBeDone() = runTest {
        val host = Host("0.1")
        assertFailsWith<DeviceException> {
            guard(host).guarded(backup) {
                host.conf.writeText(NEW)
                host.awaitGuard()
            }
        }
        assertEquals(OLD, host.conf.readText())
    }

    @Test
    fun aChangeInTimeStaysAndTheCopyGoes() = runTest {
        val host = Host("30")
        guard(host).guarded(backup) { host.conf.writeText(NEW) }
        assertEquals(NEW, host.conf.readText())
        assertTrue(host.kept().isEmpty(), "${host.kept()}")
    }

    @Test
    fun aRefusedLoginBringsTheFileBackAtOnce() = runTest {
        val host = Host("30")
        var logins = 0
        assertFailsWith<DeviceException> { guard(host) { if (++logins > 1) error("refused") }.guarded(backup) { host.conf.writeText(NEW) } }
        assertEquals(OLD, host.conf.readText())
        assertTrue(host.kept().isEmpty(), "${host.kept()}")
    }

    @Test
    fun aCopyThatWasNotTakenStopsTheChange() = runTest {
        val host = Host("30")
        assertFailsWith<DeviceException> { guard(host).guarded(LinuxGuard.Backup("vpn", "cp -p missing.conf \"\$B/0\"", "true")) { host.conf.delete() } }
        assertTrue(host.conf.exists())
        assertFalse(host.kept().isNotEmpty(), "${host.kept()}")
    }

    // iptables-save names only the tables in use, and iptables-restore leaves the others as they are
    @Test
    fun aRuleInATableTheHostDidNotHaveYetGoesAsWell() = runTest {
        val host = Host("30")
        val rules = "*filter\n:INPUT ACCEPT [0:0]\nCOMMIT\n"
        for ((name, script) in listOf("iptables-save" to "cat rules", "iptables-restore" to "cat > restored", "iptables" to "true")) host.script(name, script)
        File(host.directory, "rules").writeText(rules)
        assertFailsWith<DeviceException> { refused(host).add(MenuPath.parse("firewall/iptables"), mapOf("table" to "mangle", "chain" to "PREROUTING", "rule" to "-p tcp --dport 22 -j DROP")) }
        assertEquals("$rules*mangle\nCOMMIT\n", File(host.directory, "restored").readText())
    }

    // ufw that is on stays as it runs after enable, and its default policies have a file of their own
    @Test
    fun ufwGoesBackWithItsPoliciesAndReadsBothAgain() = runTest {
        for ((enabled, command) in listOf("yes" to "reload", "no" to "disable")) {
            val host = Host("30").apply { script("ufw", "echo \"$*\" >> calls") }
            val files = mapOf("etc/ufw/ufw.conf" to "ENABLED=$enabled\n", "etc/ufw/user.rules" to "22\n", "etc/default/ufw" to "DEFAULT_INPUT_POLICY=\"ACCEPT\"\n")
            for ((name, text) in files) File(host.directory, name).run { parentFile.mkdirs(); writeText(text) }
            assertFailsWith<IllegalStateException> {
                guard(host).guarded(UFW_BACKUP) {
                    host.exec("echo 80 > /etc/ufw/user.rules; echo 'DEFAULT_INPUT_POLICY=\"DROP\"' > /etc/default/ufw")
                    throw IllegalStateException("ufw failed")
                }
            }
            assertEquals(files, files.keys.associateWith { File(host.directory, it).readText() })
            assertEquals(command, File(host.directory, "calls").readText().trim())
        }
    }

    private companion object {
        const val OLD = "[Interface]\nListenPort = 51820\n"
        const val NEW = "[Interface]\nListenPort = 51821\n"
    }
}
