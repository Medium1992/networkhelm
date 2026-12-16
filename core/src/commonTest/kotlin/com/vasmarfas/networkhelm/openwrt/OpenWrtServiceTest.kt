package com.vasmarfas.networkhelm.openwrt

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class OpenWrtServiceTest {
    @Test
    fun keepsEmptyGroupsAndOnlyOffersEditingWithWriteAccess() {
        val data = Json.parseToJsonElement("""
            {"revision":"v1","rows":[["a","same","wan",true,[["r","domain","host.test","label",false]]],
            ["b","same","wan",false,[]]]}
        """).jsonObject
        val saved = magiRules(data, writable = true)
        assertEquals("v1", saved.first()["revision"])
        assertEquals(listOf("a", "r", "b"), magiRules(data).map { it.id })
        assertEquals("a", saved[2]["group-id"])
        assertEquals("false", saved[2]["enabled"])
        assertEquals("0", saved.last()["count"])
    }

    @Test
    fun includesSubscriptionsButNotBuiltins() {
        val data = Json.parseToJsonElement("""
            {"proxies":[["DIRECT","Direct"],["pick","Selector",null,true,0,true,"node",2],["local","Socks5"]],
             "providers":[["node","Vless","one",true,23,true],["node","Vless","two",false,0,false]]}
        """).jsonObject
        val rows = mihomoServers(data)
        assertEquals(listOf("pick", "local", "node", "node"), rows.map { it["name"] })
        assertEquals("group", rows.first()["kind"])
        assertEquals("node", rows.first()["selected"])
        assertEquals(4, rows.distinctBy { it.id }.size)
        assertEquals("23", rows[2]["delay"])
        assertNull(rows.last()["delay"])
        assertEquals("false", rows.last()["alive"])
    }

    @Test
    fun domainRulesKeepTheirOwnGroupAndInterface() {
        val yaml = """
            groups:
                - id: 1
                  name: 'Group A'
                  interface: wan
                  enable: false
                  rules:
                    - id: 12
                      type: wildcard
                      rule: '*.example.org'
                      enable: true
                    - id: 13
                      type: regex
                      rule: "a:b"
                - id: 2
                  name: 'B''s'
                  rules:
                    - id: 14
                      type: subnet
                      rule: 192.0.2.0/24
        """.trimIndent()
        val rows = magiRules(JsonObject(mapOf("groups" to JsonPrimitive(yaml))))
        assertEquals(listOf("*.example.org", "a:b", "192.0.2.0/24"), rows.map { it["rule"] })
        assertEquals("wan", rows[1]["interface"])
        assertEquals("true", rows[0]["enabled"])
        assertEquals("false", rows[0]["group-enabled"])
        assertEquals("B's", rows.last()["group"])
        assertNull(rows.last()["interface"])
        assertFailsWith<UbusException> { magiRules(JsonObject(emptyMap())) }
    }
}
