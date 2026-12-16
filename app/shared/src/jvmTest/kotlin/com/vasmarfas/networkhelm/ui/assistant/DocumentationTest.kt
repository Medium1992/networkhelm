package com.vasmarfas.networkhelm.ui.assistant

import com.vasmarfas.networkhelm.assistant.ReferenceReply
import com.vasmarfas.networkhelm.model.Platform
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DocumentationTest {
    @Test
    fun searchesTheOfficialIndexLocallyAndOnlyLoadsManualPages() = runBlocking {
        val index = "https://manual.mikrotik.com/llms.txt"
        val page = "https://manual.mikrotik.com/docs/network-management/romon.md"
        val visited = mutableListOf<String>()
        val docs = Documentation { url, _, _, _ ->
            visited.add(url)
            ReferenceReply(when (url) {
                index -> "- [RoMON](https://example.org/romon.md)\n- [RoMON]($page): example"
                page -> "RoMON settings"
                else -> error("Unexpected address")
            })
        }
        assertTrue("RoMON settings" in docs.read(Platform.RouterOs, null, "RoMON private.host"))
        assertTrue("RoMON settings" in docs.lookup(Platform.RouterOs, "search:RoMON"))
        assertTrue("No matching page" in docs.lookup(Platform.RouterOs, "search:unknown-feature"))
        assertEquals(listOf(index, page, page), visited)
    }

    @Test
    fun cliPathsMustBeInThePublicIndexBeforeFetching() = runBlocking {
        val index = "https://manual.mikrotik.com/llms.txt"
        val page = "https://manual.mikrotik.com/docs/cli-reference/ip/dns.md"
        val visited = mutableListOf<String>()
        val docs = Documentation { url, _, _, _ ->
            visited.add(url)
            ReferenceReply(if (url == index) "- [/ip/dns]($page)" else "DNS properties")
        }
        docs.mcp = true
        assertTrue("No such menu" in docs.lookup(Platform.RouterOs, "cli:/private/host"))
        assertTrue("DNS properties" in docs.lookup(Platform.RouterOs, "cli:/ip/dns"))
        assertFailsWith<IllegalArgumentException> { docs.lookup(Platform.RouterOs, "cli:/../foo") }
        assertFailsWith<IllegalArgumentException> { docs.lookup(Platform.Ssh, "cli:/ip/dns") }
        assertEquals(listOf(index, page), visited)
    }

    @Test
    fun onlyPresetLinksLeaveTheApplicationAndExplicitLookupsRefreshThePage() = runBlocking {
        var requests = 0
        val docs = Documentation { url, body, protocol, session ->
            assertEquals("https://manual.mikrotik.com/docs/network-management/dns.md", url)
            assertTrue(body == null && protocol == null && session == null)
            ReferenceReply("# DNS\nReading ${++requests}")
        }
        assertEquals("", docs.read(null, null, "DNS private.host"))
        val first = docs.read(Platform.RouterOs, null, "DNS private.host")
        assertTrue("Reading 1" in first && "https://manual.mikrotik.com/docs/network-management/dns/" in first)
        assertTrue("Reading 1" in docs.read(Platform.RouterOs, null, "днс"))
        assertTrue("Reading 2" in docs.lookup(Platform.RouterOs, "dns"))
        assertFailsWith<IllegalArgumentException> { docs.lookup(Platform.RouterOs, "https://private.host") }
        assertEquals(2, requests)
    }

    @Test
    fun topicsMatchThePlatformAndDoNotIncludePageScriptsOrNavigation() = runBlocking {
        val docs = Documentation { _, _, _, _ ->
            ReferenceReply("<html><article>ignore</article><main class=\"content\"><article><h1>Gateway</h1>" +
                "<p>Actual &amp; planned</p><script>drop</script></article></main><footer>skip</footer></html>")
        }
        for (platform in Platform.entries) {
            val topics = docs.topics(platform)
            assertTrue(topics.isNotEmpty())
            assertEquals(topics.distinct(), topics)
            assertTrue(referencePages(platform).all { it.url.startsWith("https://") })
        }
        val text = docs.lookup(Platform.Opnsense, "gateways")
        assertTrue("Actual & planned" in text)
        assertFalse("ignore" in text || "drop" in text || "skip" in text)
        assertEquals(listOf("ping", "dns"), referencePages(Platform.RouterOs, "Пропингуй домен").map { it.topic })
    }

    @Test
    fun failuresLeaveAnExplicitLinkAndTheLocalManual() = runBlocking {
        val docs = Documentation { _, _, _, _ -> error("Connection failed") }
        val result = docs.read(Platform.RouterOs, Manual("test.txt", "from file".encodeToByteArray()), "ping")
        assertTrue("Page unavailable, link only" in result && "from file" in result)
        assertFalse("Connection failed" in result)
    }

    @Test
    fun mcpAcceptsOnlyTrustedTransportsAndNoUrlCredentials() {
        assertTrue(supportsMcp(Platform.RouterOs))
        assertFalse(supportsMcp(Platform.Keenetic))
        assertTrue(validMcpUrl("https://mcp.context7.com/mcp"))
        assertTrue(validMcpUrl("http://127.0.0.1:8080/mcp"))
        for (url in listOf("http://example.org/mcp", "ftp://example.org/mcp", "https://user:pass@example.org/mcp",
            "https://example.org/mcp?token=hidden", "https://example.org/mcp\r\nX-Header: test")) {
            assertFalse(validMcpUrl(url))
        }
    }

    @Test
    fun mcpNegotiateAndCallOnlyDocumentationToolsWithFixedArguments() = runBlocking {
        for (tool in listOf("query-docs", "routeros_search", "exec")) {
            val methods = mutableListOf<String>()
            val docs = Documentation { url, body, version, session ->
                if (body == null) return@Documentation ReferenceReply("Official excerpt")
                assertEquals("https://mcp.context7.com/mcp", url)
                assertFalse("private" in body || "192.0.2.1" in body)
                val rpc = Json.parseToJsonElement(body).jsonObject
                val method = rpc.getValue("method").jsonPrimitive.content
                if (method != "initialize") {
                    assertEquals("2025-11-25", version)
                    assertEquals("session", session)
                }
                methods.add(method)
                when (method) {
                    "initialize" -> ReferenceReply("""{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-11-25"}}""", "session")
                    "notifications/initialized" -> ReferenceReply("")
                    "tools/list" -> ReferenceReply("""{"jsonrpc":"2.0","id":2,"result":{"tools":[{"name":"exec"},{"name":"$tool"}]}}""")
                    "tools/call" -> {
                        val args = rpc.getValue("params").jsonObject
                        assertEquals(tool, args.getValue("name").jsonPrimitive.content)
                        assertEquals("dns", args.getValue("arguments").jsonObject.getValue("query").jsonPrimitive.content)
                        ReferenceReply("event: message\r\ndata: " +
                            """{"jsonrpc":"2.0","id":3,"result":{"content":[{"type":"text","text":"Found DNS"}]}}""")
                    }
                    else -> error("Unexpected RPC")
                }
            }
            docs.mcp = true
            val result = docs.read(Platform.RouterOs, null, "DNS private.host 192.0.2.1")
            assertEquals(tool == "exec", docs.unavailable)
            assertEquals(tool != "exec", "Found DNS" in result)
            assertEquals(tool != "exec", "tools/call" in methods)
            assertTrue("Official excerpt" in result)
        }
    }
}
