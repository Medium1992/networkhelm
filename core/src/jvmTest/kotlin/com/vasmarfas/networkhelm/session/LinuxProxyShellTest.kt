package com.vasmarfas.networkhelm.session

import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

// the lines the windows of proxies run on the host, run by a real sh
class LinuxProxyShellTest {

    private val sh = if (System.getProperty("os.name").startsWith("Windows")) File(System.getenv("ProgramFiles"), "Git/bin/sh.exe").path else "sh"

    private fun output(command: String, input: String = ""): String {
        assumeTrue("sh or sed is unavailable", runCatching { ProcessBuilder(sh, "-c", "PATH=/usr/bin:/bin; command -v sed >/dev/null").start().waitFor() == 0 }.getOrDefault(false))
        val process = ProcessBuilder(sh, "-c", "PATH=/usr/bin:/bin; $command").redirectErrorStream(true).start()
        process.outputStream.use { it.write(input.encodeToByteArray()) }
        return process.inputStream.bufferedReader().use { it.readText() }.trimEnd().also { process.waitFor() }
    }

    @Test
    fun aPasswordWithAQuoteOrABackslashIsMaskedWhole() {
        val config = """{ "password": "rd\"te\\st\\", "users": [ { "uuid": "", "password": "\"" }, { "id": "a", "name": "b\"c" } ] }"""
        val masked = """{ "password": "(hidden)", "users": [ { "uuid": "(hidden)", "password": "(hidden)" }, { "id": "(hidden)", "name": "b\"c" } ] }"""
        assertEquals(listOf(masked, masked, masked), listOf(output(JSON_MASK, config), output(PROXY_MASK, config), proxyHidden(config)))
    }
}
