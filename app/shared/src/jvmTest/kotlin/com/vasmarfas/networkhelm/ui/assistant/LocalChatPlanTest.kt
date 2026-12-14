package com.vasmarfas.networkhelm.ui.assistant

import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.app.PLAN_SECRETS
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.assistant.ModelError
import com.vasmarfas.networkhelm.assistant.ModelException
import com.vasmarfas.networkhelm.assistant.ModelProvider
import com.vasmarfas.networkhelm.assistant.ModelSettings
import com.vasmarfas.networkhelm.sync.recordId
import com.vasmarfas.networkhelm.transport.MemoryTrustStore
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.security.MessageDigest
import java.util.Base64
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LocalChatPlanTest {
    private val services = Services(MemoryStorage(), MemoryTrustStore(), neighbors = null)
    private var now = 1000L
    private var subject = "first"
    private var scope = "openid chatgpt.tokens.use.direct"
    private var offline = true
    private var renewedScope: String? = null
    private var renewedSubject: String? = null
    private var refreshFailure: Pair<Int, String>? = null
    private var refreshRequests = 0
    private var revokeStatus: Int? = null
    private var signedIn = 0
    private var refreshed = 0
    private var revoked = 0
    private var requested = 0
    private var loginParams = emptyMap<String, String>()
    private val plan = LocalChatPlan(services, ::send) { now }

    @BeforeTest
    fun createProfiles() = runBlocking {
        val entries = listOf("one", "two").map {
            Profile(it, it, ModelSettings(ModelProvider.OpenAi, ""), "", subscription = true, direct = true)
        }
        ProfileStore(services).save(Profiles(entries, "one"))
    }

    @Test
    fun removingTheProfileWhileTheBrowserIsOpenStopsTheExchange() = runBlocking {
        assertFailsWith<IllegalStateException> {
            browserCallback({ plan.login("one", "ok", it) }) { fields, redirect ->
                val other = ProfileStore(services)
                other.save(other.load().remove("one"), plan)
                val response = callback(redirect, "state=${fields.getValue("state")}&code=local-code&client_id=test-client")
                assertTrue(response.startsWith("HTTP/1.1 200"))
            }
        }
        assertNull(plan.account("one"))
        assertEquals(0, signedIn)
    }

    private suspend fun send(url: String, data: Map<String, String>, bearer: String): JsonObject {
        if (url != "$PLAN_RESOURCE/models") assertTrue(bearer.isEmpty())
        return when (url) {
            "$OPENAI_ISSUER/api/accounts/oauth/token" -> {
                assertEquals("test-client", data["client_id"])
                assertEquals(PLAN_RESOURCE, data["resource"])
                if (data["grant_type"] == "refresh_token") {
                    refreshRequests++
                    refreshFailure?.let { (status, body) -> return planResponse(status, true, body.byteInputStream()) }
                }
                buildJsonObject {
                    put("token_type", "Bearer")
                    put("expires_in", 600)
                    when (data["grant_type"]) {
                        "authorization_code" -> {
                            signedIn++
                            assertEquals("local-code", data["code"])
                            assertEquals(loginParams["redirect_uri"], data["redirect_uri"])
                            val digest = MessageDigest.getInstance("SHA-256").digest(data.getValue("code_verifier").encodeToByteArray())
                            assertEquals(loginParams["code_challenge"], Base64.getUrlEncoder().withoutPadding().encodeToString(digest))
                            put("access_token", "test-access")
                            if (offline) put("refresh_token", "test-refresh")
                            put("scope", scope)
                            put("id_token", TestIdentity.token {
                                put("nonce", loginParams.getValue("nonce"))
                                put("sub", subject)
                                put("email", "$subject@example.org")
                            })
                        }
                        "refresh_token" -> {
                            assertEquals(if (refreshed == 0) "test-refresh" else "new-refresh", data["refresh_token"])
                            refreshed++
                            put("access_token", "renewed-$refreshed")
                            if (refreshed == 1) put("refresh_token", "new-refresh")
                            renewedScope?.let { put("scope", it) }
                            renewedSubject?.let { value -> put("id_token", TestIdentity.token { put("sub", value) }) }
                        }
                        else -> error("unexpected grant")
                    }
                }
            }
            "$OPENAI_ISSUER/.well-known/jwks.json" -> {
                assertTrue(data.isEmpty())
                TestIdentity.keys
            }
            "$OPENAI_ISSUER/api/accounts/oauth/revoke" -> {
                revoked++
                assertEquals("test-client", data["client_id"])
                assertEquals("refresh_token", data["token_type_hint"])
                assertEquals(if (refreshed == 0) "test-refresh" else "new-refresh", data["token"])
                revokeStatus?.let { throw ModelException(ModelError.Http, it) }
                JsonObject(emptyMap())
            }
            "$PLAN_RESOURCE/models" -> {
                requested++
                assertTrue(data.isEmpty())
                assertEquals(if (refreshed == 0) "test-access" else "renewed-$refreshed", bearer)
                Json.parseToJsonElement("""{"models":[
                    {"slug":"hidden","visibility":"hide"},
                    {"slug":"","visibility":"list"},
                    {"slug":"first","visibility":"list","display_name":"Visible"},
                    {"slug":"second","visibility":"list"}
                ]}""").jsonObject
            }
            else -> error("unexpected address")
        }
    }

    private suspend fun login(id: String = "one") = browserCallback({ plan.login(id, "ok", it) }) { fields, redirect ->
        loginParams = fields
        val response = callback(redirect, "state=${fields.getValue("state")}&code=local-code&client_id=test-client")
        assertTrue(response.startsWith("HTTP/1.1 200"))
    }

    private suspend fun registration(id: String = "one") = services.secrets.get(PLAN_SECRETS + recordId("registration", id))

    @Test
    fun accountsAreIndependentAndOnlyVisibleModelsAreOffered() = runBlocking {
        assertNull(plan.account("one"))
        val first = login()
        assertEquals(PlanAccount("first@example.org", true), first)
        assertEquals(listOf(PlanModel("first", "Visible"), PlanModel("second", "second")), plan.models("one"))
        subject = "second"
        assertEquals(PlanAccount("second@example.org", true), login("two"))
        assertEquals(first, plan.account("one"))
        assertEquals(2, signedIn)
        assertEquals(0, refreshed)
        assertFailsWith<IllegalStateException> { plan.forget("one") }
        assertTrue(plan.logout("one"))
        assertNull(plan.account("one"))
        assertEquals("second@example.org", plan.account("two")?.label)
    }

    @Test
    fun renewsNearExpiryAndKeepsRotatedRefreshWhenOmitted() = runBlocking {
        login()
        now += 539
        plan.models("one")
        assertEquals(0, refreshed)
        now += 1
        plan.models("one")
        assertEquals(1, refreshed)
        now += 600
        plan.models("one")
        assertEquals(2, refreshed)
        assertEquals(3, requested)
        assertEquals(PlanAccount("first@example.org", true), plan.account("one"))
        assertTrue(plan.logout("one"))
        assertEquals(1, revoked)
    }

    @Test
    fun invalidGrantClearsOnlyTheExpiredProfileAndKeepsItsAccountBinding() = runBlocking {
        login()
        now += 600
        subject = "second"
        val other = login("two")
        val saved = registration("two")
        refreshFailure = 400 to """{"error":"invalid_grant"}"""
        repeat(2) {
            assertEquals(ChatGptStatus.SignedOut, assertFailsWith<ChatGptException> { plan.models("one") }.status)
        }
        assertEquals(1, refreshRequests)
        assertNull(plan.account("one"))
        val remaining = Json.parseToJsonElement(assertNotNull(registration())).jsonObject
        assertEquals("test-client", remaining.claim("client"))
        assertEquals("first", remaining.claim("subject"))
        assertTrue(listOf("access", "refresh", "identity", "scope").all { remaining.claim(it).isEmpty() })
        assertEquals(saved, registration("two"))
        assertEquals(other, plan.account("two"))
        plan.models("two")
        assertFailsWith<IllegalArgumentException> { login() }
        assertNull(plan.account("one"))
    }

    @Test
    fun otherRefreshFailuresKeepCredentialsForRetry() = runBlocking {
        val account = login()
        val saved = registration()
        now += 600
        val failures = listOf(
            500 to """{"error":"invalid_grant"}""",
            400 to """{"error":"invalid_scope"}""",
            400 to "invalid_grant",
        )
        for (failure in failures) {
            refreshFailure = failure
            assertEquals(failure.first, assertFailsWith<ModelException> { plan.models("one") }.status)
            assertEquals(saved, registration())
            assertEquals(account, plan.account("one"))
        }
        refreshFailure = null
        plan.models("one")
        assertEquals(1, refreshed)
        assertEquals(1, requested)
    }

    @Test
    fun invalidGrantOutsideRefreshIsAnHttpError() = runBlocking {
        val body = """{"error":"invalid_grant"}""".byteInputStream()
        val error = assertFailsWith<ModelException> { planResponse(400, false, body) }
        assertEquals(ModelError.Http, error.error)
        assertEquals(400, error.status)
    }

    @Test
    fun withoutRefreshTheGrantWorksUntilItsActualExpiry() = runBlocking {
        offline = false
        val account = login()
        now += 599
        assertEquals(account, plan.account("one"))
        assertFailsWith<IllegalStateException> { plan.forget("one") }
        plan.models("one")
        now++
        assertNull(plan.account("one"))
        assertEquals(ChatGptStatus.SignedOut, assertFailsWith<ChatGptException> { plan.models("one") }.status)
        assertEquals(1, requested)
        assertEquals(0, refreshed)
        plan.forget("one")
        assertNull(registration())
    }

    @Test
    fun declinedLoginLeavesNoCredentialsAndDoesNotRedeemTheCode() = runBlocking {
        assertFailsWith<IllegalArgumentException> {
            browserCallback({ plan.login("one", "ok", it) }) { fields, redirect ->
                callback(redirect, "state=${fields.getValue("state")}&error=access_denied&code=local-code")
            }
        }
        assertEquals(0, signedIn)
        assertNull(plan.account("one"))
        assertNull(registration())
    }

    @Test
    fun rejectsMissingPermissionAndDoesNotUseAnOldGrantAfterScopeChanges() = runBlocking {
        scope = "openid chatgpt.tokens.use.direct.extra"
        assertFalse(login().allowed)
        assertEquals(ChatGptStatus.SignedOut, assertFailsWith<ChatGptException> { plan.models("one") }.status)
        scope = "openid chatgpt.tokens.use.direct"
        assertTrue(login().allowed)
        assertEquals("test-client", loginParams["client_id"])
        renewedScope = "openid"
        now += 600
        assertEquals(ChatGptStatus.SignedOut, assertFailsWith<ChatGptException> { plan.models("one") }.status)
        assertFalse(assertNotNull(plan.account("one")).allowed)
        assertEquals(1, refreshed)
        assertEquals(0, requested)
    }

    @Test
    fun refreshAndLoginCannotReplaceTheAccount() = runBlocking {
        val original = login()
        renewedSubject = "different"
        now += 600
        assertFailsWith<IllegalArgumentException> { plan.models("one") }
        assertEquals(0, requested)
        assertEquals(original, plan.account("one"))
        subject = "different"
        assertFailsWith<IllegalArgumentException> { login() }
        assertEquals(original, plan.account("one"))
    }

    @Test
    fun logoutWithoutARefreshTokenCannotConfirmRevocationOfALiveGrant() = runBlocking {
        offline = false
        login()
        assertFalse(plan.logout("one"))
        assertEquals(0, revoked)
        assertNull(plan.account("one"))
        assertTrue(plan.logout("one"))
        assertFailsWith<ChatGptException> { plan.models("one") }
        assertEquals(0, requested)
    }

    @Test
    fun logoutClearsCredentialsEvenIfRevocationFails() = runBlocking {
        login()
        revokeStatus = 403
        assertFalse(plan.logout("one"))
        assertEquals(1, revoked)
        assertNull(plan.account("one"))
        val remaining = Json.parseToJsonElement(assertNotNull(registration())).jsonObject
        assertEquals("test-client", remaining.claim("client"))
        assertTrue(listOf("access", "refresh", "identity", "scope").all { remaining.claim(it).isEmpty() })
        assertFailsWith<ChatGptException> { plan.models("one") }
        assertEquals(0, requested)
        assertTrue(plan.logout("one"))
        assertEquals(1, revoked)
        plan.forget("one")
        assertNull(registration())
    }
}
