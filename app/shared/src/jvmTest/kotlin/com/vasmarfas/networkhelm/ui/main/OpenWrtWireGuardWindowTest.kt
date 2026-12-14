package com.vasmarfas.networkhelm.ui.main

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.openwrt.OpenWrtFacts
import com.vasmarfas.networkhelm.openwrt.OpenWrtSession
import com.vasmarfas.networkhelm.openwrt.RpcdUci
import com.vasmarfas.networkhelm.openwrt.Ubus
import com.vasmarfas.networkhelm.openwrt.UbusException
import com.vasmarfas.networkhelm.openwrt.UbusStatus
import com.vasmarfas.networkhelm.packs.bundledPacks
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class OpenWrtWireGuardWindowTest {

    private class FakeOpenWrt : Ubus {
        private var next = 2
        val sections = linkedMapOf<String, MutableMap<String, JsonElement>>(
            "vpn18" to linkedMapOf(
                ".anonymous" to JsonPrimitive(false),
                ".type" to JsonPrimitive("interface"),
                ".name" to JsonPrimitive("vpn18"),
                "proto" to JsonPrimitive("wireguard"),
                "listen_port" to JsonPrimitive("51820"),
            ),
            "cfg01" to linkedMapOf(
                ".anonymous" to JsonPrimitive(true),
                ".type" to JsonPrimitive("wireguard_vpn18"),
                ".name" to JsonPrimitive("cfg01"),
                "description" to JsonPrimitive("phone"),
                "public_key" to JsonPrimitive("phonekey"),
                "allowed_ips" to JsonArray(listOf(JsonPrimitive("0.0.0.0/0"))),
                "disabled" to JsonPrimitive("0"),
            ),
        )

        override suspend fun call(obj: String, method: String, args: JsonObject): JsonObject = when ("$obj $method") {
            "uci get" -> {
                if (args["config"]?.jsonPrimitive?.content != "network") throw UbusException(UbusStatus.NOT_FOUND)
                JsonObject(mapOf("values" to JsonObject(sections.mapValues { JsonObject(it.value) })))
            }
            "uci add" -> {
                val id = "cfg0${next++}"
                val entry = linkedMapOf<String, JsonElement>(
                    ".anonymous" to JsonPrimitive(true),
                    ".type" to args.getValue("type"),
                    ".name" to JsonPrimitive(id),
                )
                args["values"]?.jsonObject?.forEach { (k, v) -> entry[k] = v }
                sections[id] = entry
                JsonObject(mapOf("section" to JsonPrimitive(id)))
            }
            "uci set" -> {
                val id = args.getValue("section").jsonPrimitive.content
                args["values"]?.jsonObject?.forEach { (k, v) -> sections[id]?.set(k, v) }
                JsonObject(emptyMap())
            }
            "uci delete" -> {
                val id = args.getValue("section").jsonPrimitive.content
                val options = args["options"]?.jsonArray
                if (options == null) {
                    val _ = sections.remove(id)
                } else {
                    options.forEach { sections[id]?.remove(it.jsonPrimitive.content) }
                }
                JsonObject(emptyMap())
            }
            "luci.wireguard getWgInstances" -> Json.parseToJsonElement(
                """{"vpn18":{"name":"vpn18","public_key":"own","peers":[{"name":"phone","public_key":"phonekey","endpoint":"198.51.100.10:51820","allowed_ips":["0.0.0.0/0"],"latest_handshake":"1792675200","transfer_rx":"112826777","transfer_tx":"122683392"}]}}""",
            ).jsonObject
            "luci getUnixtime" -> Json.parseToJsonElement("""{"result":1792675260}""").jsonObject
            "system info" -> Json.parseToJsonElement("""{"localtime":1792675260}""").jsonObject
            else -> JsonObject(emptyMap())
        }

        override suspend fun objects() = setOf("uci", "luci", "luci.wireguard")
        override fun listen(vararg events: String): Flow<JsonObject> = emptyFlow()
        override fun subscribe(obj: String): Flow<JsonObject> = emptyFlow()
    }

    @Test
    fun wireguardPeersCanBeDisabledAndAddedInOpenWrtView() = runDesktopComposeUiTest(1280, 800) {
        Locale.setDefault(Locale.ENGLISH)
        val ubus = FakeOpenWrt()
        val empty = JsonObject(emptyMap())
        val session = OpenWrtSession(
            ubus, RpcdUci(ubus),
            OpenWrtFacts(empty, empty, empty, setOf("uci", "luci", "luci.wireguard"), emptySet(), emptySet(), true),
            null, encrypted = true,
        )
        val storage = MemoryStorage()
        val tab = RouterTab(session, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("WireGuard")).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText("WireGuard")).onFirst().performClick()

        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("107.6 MiB")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("phone").assertExists()
        onNodeWithText("0.0.0.0/0").assertExists()
        onNodeWithText("117.0 MiB").assertExists()
        for (button in listOf("New", "Enable", "Disable", "Remove")) onAllNodes(hasText(button)).onFirst().assertExists()

        onNodeWithText("phone").performClick()
        waitForIdle()
        onNodeWithText("Disable").performClick()
        waitUntil(timeoutMillis = 5_000) { ubus.sections["cfg01"]?.get("disabled")?.jsonPrimitive?.content == "1" }

        onNodeWithText("New").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Public Key")).fetchSemanticsNodes().isNotEmpty() }
        onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("field-description"))).performTextInput("tablet")
        onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("field-public_key"))).performTextInput("tabletkey")
        onNodeWithText("OK").performClick()
        waitUntil(timeoutMillis = 5_000) { ubus.sections.containsKey("cfg02") }
        assertEquals("wireguard_vpn18", ubus.sections["cfg02"]?.get(".type")?.jsonPrimitive?.content)
        assertEquals("tabletkey", ubus.sections["cfg02"]?.get("public_key")?.jsonPrimitive?.content)
        assertTrue(ubus.sections["cfg02"]?.get("interface") == null)
    }

    @Test
    fun savedPeersTabReopensInTheCurrentWindow() = runDesktopComposeUiTest(1280, 800) {
        Locale.setDefault(Locale.ENGLISH)
        val ubus = FakeOpenWrt()
        val empty = JsonObject(emptyMap())
        val session = OpenWrtSession(
            ubus, RpcdUci(ubus),
            OpenWrtFacts(empty, empty, empty, setOf("uci", "luci", "luci.wireguard"), emptySet(), emptySet(), true),
            null, encrypted = true,
        )
        val storage = MemoryStorage()
        val saved = SavedWindow("WireGuard", listOf(SavedTab("WireGuard", "network/interface"), SavedTab("Peers", "status/wireguard")), 1, 40f, 40f, 920f, 500f)
        runBlocking { storage.write("workspace-192.0.2.1.json", Json.encodeToString(ListSerializer(SavedWindow.serializer()), listOf(saved))) }
        val tab = RouterTab(session, "192.0.2.1", bundledPacks().values, storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("107.6 MiB")).fetchSemanticsNodes().isNotEmpty() }
        runOnIdle {
            val spec = tab.specs.values.single()
            assertEquals("network/wireguard_*", spec.tabs[spec.selected].path.toString())
            tab.open(requireNotNull(tab.menu).first { it.title == "WireGuard" })
            assertEquals(1, tab.specs.size)
        }
    }
}
