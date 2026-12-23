package com.vasmarfas.networkhelm.session

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

// the lines the windows of proxies run on the host, run by a real sh in a directory of the test
class LinuxProxyShellTest {

    private val sh = if (System.getProperty("os.name").startsWith("Windows")) File(System.getenv("ProgramFiles"), "Git/bin/sh.exe").path else "sh"
    private val directory = Files.createTempDirectory("linux-proxy-").toFile()

    private fun output(command: String, input: String = ""): String {
        assumeTrue("sh or sed is unavailable", runCatching { ProcessBuilder(sh, "-c", "PATH=/usr/bin:/bin; command -v sed >/dev/null").start().waitFor() == 0 }.getOrDefault(false))
        val process = ProcessBuilder(sh, "-c", "PATH=\"\$PWD:/usr/bin:/bin\"; $command").directory(directory).redirectErrorStream(true).start()
        process.outputStream.use { it.write(input.encodeToByteArray()) }
        return process.inputStream.bufferedReader().use { it.readText() }.trimEnd().also { process.waitFor() }
    }

    private fun program(name: String, text: String) = File(directory, name).run {
        writeText("#!/bin/sh\n$text\n")
        setExecutable(true)
    }

    @Test
    fun aPasswordWithAQuoteOrABackslashIsMaskedWhole() {
        val config = """{ "password": "rd\"te\\st\\", "users": [ { "uuid": "", "password": "\"" }, { "id": "a", "name": "b\"c" } ] }"""
        val masked = """{ "password": "(hidden)", "users": [ { "uuid": "(hidden)", "password": "(hidden)" }, { "id": "(hidden)", "name": "b\"c" } ] }"""
        assertEquals(listOf(masked, masked, masked), listOf(output(JSON_MASK, config), output(PROXY_MASK, config), proxyHidden(config)))
    }

    // Xray opens the log files of the config it checks, and makes those there are none of
    @Test
    fun theCheckOfXrayLeavesNoLogFileOfItsOwn() {
        program("xray", ": >> old.log; : >> new.log; echo Configuration OK.")
        File(directory, "old.log").writeText("kept\n")
        val check = checkLine(JSON_KINDS.first { !it.sing }, "config.json", """{ "log": { "access": "new.log", "error": "old.log" } }""")
        assertEquals("Configuration OK.", output(check))
        assertEquals(listOf("old.log", "xray"), directory.list().orEmpty().sorted())
        assertEquals("kept\n", File(directory, "old.log").readText())
    }

    // a certificate may be named from the directory the service runs in, which only the packages of sing-box make
    @Test
    fun theCheckOfSingBoxRunsWhereItsServiceDoes() {
        program("sing-box", "ls")
        val check = checkLine(JSON_KINDS.first { it.sing }, "config.json").replace("/var/lib/sing-box", "home")
        assertEquals("sing-box", output(check))
        File(directory, "home").mkdirs()
        File(directory, "home/cert.pem").writeText("")
        assertEquals("cert.pem", output(check))
    }
}
