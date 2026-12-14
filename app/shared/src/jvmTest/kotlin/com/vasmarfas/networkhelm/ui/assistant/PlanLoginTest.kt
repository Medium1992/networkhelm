package com.vasmarfas.networkhelm.ui.assistant

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.net.URLDecoder
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val CALLBACK = "http://127.0.0.1:12345/auth/callback"
private val encoded = Base64.getUrlEncoder().withoutPadding()

internal object TestIdentity {
    private val rsa = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val jwk = rsa.public as RSAPublicKey
    val keys = buildJsonObject {
        putJsonArray("keys") {
            add(buildJsonObject {
                put("kid", "fixture")
                put("use", "sig")
                put("kty", "RSA")
                put("alg", "RS256")
                val modulus = jwk.modulus.toByteArray()
                put("n", encoded.encodeToString(modulus.copyOfRange(1, modulus.size)))
                put("e", encoded.encodeToString(jwk.publicExponent.toByteArray()))
            })
        }
    }

    fun token(badSignature: Boolean = false, change: JsonObjectBuilder.() -> Unit = {}): String {
        val header = """{"alg":"RS256","kid":"fixture"}"""
        val claims = buildJsonObject {
            put("iss", OPENAI_ISSUER)
            put("aud", "test-client")
            put("sub", "first")
            put("email", "first@example.org")
            put("exp", 5000)
            put("nonce", "test-nonce")
            change()
        }
        val data = listOf(header, claims.toString()).joinToString(".") { encoded.encodeToString(it.encodeToByteArray()) }
        val signature = Signature.getInstance("SHA256withRSA")
        signature.initSign(rsa.private)
        signature.update(data.encodeToByteArray())
        val bytes = signature.sign()
        if (badSignature) bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        return "$data.${encoded.encodeToString(bytes)}"
    }
}

private fun parameters(address: String) = URI(address).rawQuery.split('&').associate {
    it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8")
}

internal suspend fun <T> browserCallback(
    start: suspend ((String) -> Unit) -> T,
    browser: suspend (Map<String, String>, URI) -> Unit,
): T = withTimeout(12_000) {
    val opened = CompletableDeferred<String>()
    val result = async { start { opened.complete(it) } }
    val query = parameters(opened.await())
    val redirect = URI(query.getValue("redirect_uri"))
    assertEquals("http", redirect.scheme)
    assertEquals("127.0.0.1", redirect.host)
    assertEquals(PLAN_CALLBACK, redirect.path)
    assertTrue(redirect.port > 0)
    withContext(Dispatchers.IO) { browser(query, redirect) }
    result.await()
}

internal fun callback(redirect: URI, query: String, host: String = redirect.rawAuthority, method: String = "GET"): String =
    Socket().use { socket ->
        socket.connect(InetSocketAddress("127.0.0.1", redirect.port), 2000)
        socket.soTimeout = 3000
        socket.getOutputStream().write("$method $PLAN_CALLBACK?$query HTTP/1.1\r\nHost: $host\r\n\r\n".encodeToByteArray())
        socket.getInputStream().bufferedReader().readText()
    }

class PlanLoginTest {
    @Test
    fun eachLoginHasItsOwnStateNonceAndVerifier() {
        val codes = mutableSetOf<String>()
        repeat(2) {
            val login = PlanLogin("test-host", "")
            val address = login.address(CALLBACK)
            val fields = parameters(address)
            assertEquals("$OPENAI_ISSUER/api/accounts/authorize", address.substringBefore('?'))
            assertEquals("dynamic_agent_client", fields["client_id"])
            assertEquals("test-host", fields["ext_agent_host_id"])
            assertEquals(CALLBACK, fields["redirect_uri"])
            assertEquals(PLAN_RESOURCE, fields["resource"])
            assertEquals(login.nonce, fields["nonce"])
            assertEquals("S256", fields["code_challenge_method"])
            val state = fields.getValue("state")
            val request = "$PLAN_CALLBACK?state=$state&client_id=test-client&code=sample%2B1"
            val grant = assertNotNull(login.exchange(CALLBACK, request))
            val verifier = grant.getValue("code_verifier")
            val hash = MessageDigest.getInstance("SHA-256").digest(verifier.encodeToByteArray())
            assertEquals(encoded.encodeToString(hash), fields["code_challenge"])
            assertFalse("code_verifier" in fields)
            assertEquals("sample+1", grant["code"])
            assertEquals("test-client", grant["client_id"])
            assertEquals("authorization_code", grant["grant_type"])
            assertEquals(CALLBACK, grant["redirect_uri"])
            for (value in listOf(state, login.nonce, verifier)) {
                assertTrue(value.matches(Regex("[a-zA-Z0-9_-]{43}")) && codes.add(value))
            }
        }
    }

    @Test
    fun onlyTheIssuedClientAndUnambiguousCallbackAreAccepted() {
        val login = PlanLogin("test-host", "test-client")
        val params = parameters(login.address(CALLBACK))
        val state = params.getValue("state")
        val path = "$PLAN_CALLBACK?state=$state"
        assertFalse("agent_name_hint" in params)
        assertEquals("test-client", login.exchange(CALLBACK, "$path&code=ok")?.get("client_id"))
        for (invalid in listOf(
            "/other?state=$state&code=ok", "$path&code=ok#fragment", "$path&code=%zz", "$path&code=",
            "$path&code=ok&client_id=other", "$path&code=ok&code=second", "$path&code=ok&%73tate=$state",
            "$PLAN_CALLBACK?state=other&code=ok", "$PLAN_CALLBACK?code=ok",
        )) assertNull(login.exchange(CALLBACK, invalid))
        assertEquals(emptyMap(), login.exchange(CALLBACK, "$path&error=access_denied"))
        val first = PlanLogin("test-host", "")
        val initial = "$PLAN_CALLBACK?state=${parameters(first.address(CALLBACK)).getValue("state")}&code=ok"
        assertNull(first.exchange(CALLBACK, initial))
        assertNull(first.exchange(CALLBACK, "$initial&client_id=dynamic_agent_client"))
    }

    @Test
    fun listenerIgnoresWrongHostStateAndMethod() = runBlocking {
        val login = PlanLogin("test-host", "test-client")
        val grant = browserCallback({ login.receive("received", it) }) { fields, redirect ->
            val query = "state=${fields.getValue("state")}&code=sample"
            Socket().use { socket ->
                socket.connect(InetSocketAddress("127.0.0.1", redirect.port), 2000)
                socket.setSoLinger(true, 0)
                socket.getOutputStream().write("GET ".encodeToByteArray())
            }
            for (bad in listOf(
                callback(redirect, query, "example.org"),
                callback(redirect, query, redirect.rawAuthority + "\r\nHost: example.org"),
                callback(redirect, query, method = "POST"),
                callback(redirect, "state=invalid&code=sample"),
            )) assertTrue(bad.startsWith("HTTP/1.1 400"))
            val response = callback(redirect, query)
            assertTrue(response.startsWith("HTTP/1.1 200") && response.endsWith("received"))
            assertTrue("Cache-Control: no-store" in response)
        }
        assertEquals("sample", grant["code"])
    }

    @Test
    fun checksSignatureIssuerAudienceAndTime() {
        fun verify(token: String) = validateIdentity(token, TestIdentity.keys, "test-client", "test-nonce", 1000)
        assertEquals("first", verify(TestIdentity.token()).claim("sub"))
        for (token in listOf(
            TestIdentity.token(badSignature = true),
            TestIdentity.token { put("iss", "https://example.org") },
            TestIdentity.token { put("aud", "other") },
            TestIdentity.token { put("azp", "other") },
            TestIdentity.token { put("exp", 1000) },
            TestIdentity.token { put("nbf", 1001) },
            TestIdentity.token { put("nonce", "other") },
            TestIdentity.token { put("sub", " ") },
            TestIdentity.token {
                putJsonArray("aud") {
                    add("test-client")
                    add("other")
                }
            },
        )) assertFailsWith<IllegalArgumentException> { verify(token) }
        val several = TestIdentity.token {
            putJsonArray("aud") {
                add("test-client")
                add("other")
            }
            put("azp", "test-client")
        }
        assertEquals("first", verify(several).claim("sub"))
    }
}
