package com.vasmarfas.networkhelm.transport

import com.vasmarfas.networkhelm.opnsense.HttpsOpnsense
import com.vasmarfas.networkhelm.pfsense.HttpsPfsense
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class FirewallLoginTest {
    private val response = "HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\n{}"

    @Test
    fun opnsenseUsesTheKeyAndSecretAsABasicPair() = runTest {
        val stream = CannedStream(response)
        HttpsOpnsense("192.0.2.1", "key", "secret") { stream }.call("GET", "core/firmware/status", null)
        val headers = assertNotNull(readRequest(stream.written.toString().encodeToByteArray())).headers
        assertEquals("Basic a2V5OnNlY3JldA==", headers["Authorization"])
        assertNull(headers["X-API-Key"])
    }

    @Test
    fun pfsenseSendsOnlyTheSelectedCredentials() = runTest {
        for (user in listOf("", "local")) {
            val stream = CannedStream(response)
            HttpsPfsense("192.0.2.1", user, "secret") { stream }.call("GET", "system/version", emptyMap(), null)
            val headers = assertNotNull(readRequest(stream.written.toString().encodeToByteArray())).headers
            assertEquals(if (user.isEmpty()) "secret" else null, headers["X-API-Key"])
            assertEquals(if (user.isEmpty()) null else "Basic bG9jYWw6c2VjcmV0", headers["Authorization"])
        }
    }
}
