package com.vasmarfas.networkhelm.openwrt

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OpenWrtFactsTest {

    @Test
    fun aRestrictedLoginCanReadTheBoardWithoutFilesOrPackages() = runTest {
        var boardAccess = true
        var fileStatus = UbusStatus.PERMISSION_DENIED
        val ubus = object : Ubus {
            override suspend fun call(obj: String, method: String, args: JsonObject): JsonObject {
                if (obj == "system" && method == "board" && boardAccess) return JsonObject(mapOf("hostname" to JsonPrimitive("router")))
                throw UbusException(if (obj == "file") fileStatus else UbusStatus.PERMISSION_DENIED)
            }

            override suspend fun objects() = setOf("file", "session", "system", "rpc-sys", "luci")

            override fun listen(vararg events: String): Flow<JsonObject> = emptyFlow()

            override fun subscribe(obj: String): Flow<JsonObject> = emptyFlow()
        }
        val facts = readFacts(ubus, null)
        assertEquals("router", facts.device.identity)
        assertTrue(facts.boardJson.isEmpty() && facts.packages.isEmpty() && facts.apps.isEmpty() && facts.features.isEmpty())
        assertFalse(facts.writable)
        boardAccess = false
        assertEquals(UbusStatus.PERMISSION_DENIED, assertFailsWith<UbusException> { readFacts(ubus, null) }.status)
        boardAccess = true
        fileStatus = UbusStatus.TIMEOUT
        assertEquals(UbusStatus.TIMEOUT, assertFailsWith<UbusException> { readFacts(ubus, null) }.status)
    }

    @Test
    fun aRouterWithoutLuciHasNoMenusAndIsStillRead() = runTest {
        val ubus = object : Ubus {
            override suspend fun call(obj: String, method: String, args: JsonObject): JsonObject = when ("$obj $method") {
                "file read", "file list" -> throw UbusException(UbusStatus.NOT_FOUND)
                "session access" -> JsonObject(mapOf("access" to JsonPrimitive(true)))
                else -> JsonObject(mapOf("hostname" to JsonPrimitive("rd-test")))
            }

            override suspend fun objects() = setOf("file", "session", "system")

            override fun listen(vararg events: String): Flow<JsonObject> = emptyFlow()

            override fun subscribe(obj: String): Flow<JsonObject> = emptyFlow()
        }
        val facts = readFacts(ubus, null)
        assertEquals(emptySet<String>(), facts.apps)
        assertEquals("rd-test", facts.device.identity)
        assertTrue(facts.writable)
    }
}
