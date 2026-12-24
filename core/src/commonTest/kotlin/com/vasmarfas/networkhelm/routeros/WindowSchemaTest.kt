package com.vasmarfas.networkhelm.routeros

import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.packs.MIRROR_TIME
import com.vasmarfas.networkhelm.packs.Pack
import com.vasmarfas.networkhelm.packs.PackNative
import com.vasmarfas.networkhelm.packs.PackNativeField
import com.vasmarfas.networkhelm.packs.PackNativeRef
import com.vasmarfas.networkhelm.packs.PackPath
import com.vasmarfas.networkhelm.packs.PackTab
import com.vasmarfas.networkhelm.packs.PackWindow
import com.vasmarfas.networkhelm.session.NativeObjects
import com.vasmarfas.networkhelm.session.NativeSide
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class WindowSchemaTest {

    private val addresses = MenuPath.parse("ip/address")
    private val interfaces = PackNativeRef(listOf(20, 0), listOf(0x10006))

    private val mirror = PackNative(
        listOf(20, 1),
        listOf(
            PackNativeField("address", 1, "string"),
            PackNativeField("list", 7, "string", offered = true),
            PackNativeField("network", 2, "ipaddr"),
            PackNativeField("link-address", 8, "ip6addr"),
            PackNativeField("interface", 3, "enm", refers = interfaces, negation = 9),
            PackNativeField("disabled", 0xFE000A, "bool"),
            PackNativeField("timeout", 4, MIRROR_TIME),
            PackNativeField("distance", 5, "number"),
            PackNativeField("mode", 6, "enm", names = mapOf(0L to "fast lane", 1L to "slow")),
        ),
        whole = true,
    )

    private class Names : NativeObjects {
        var asked = 0

        override suspend fun read(spec: PackNative, limit: Int?): List<Item> = emptyList()

        override suspend fun names(ref: PackNativeRef): Map<Long, String> {
            asked++
            return mapOf(1L to "vlan10", 2L to "ether1", 3L to "vlan5")
        }

        override fun close() = Unit
    }

    private fun windows(objects: NativeObjects, spec: PackNative) = NativeWindows(NativeSide { objects }, { 8291 }, 1.seconds).apply {
        keep(listOf(Pack(menu = listOf("IP"), window = PackWindow("Addresses", listOf(PackTab("Addresses", addresses.toString()))), paths = mapOf(addresses.toString() to PackPath(mirror = spec)))))
    }

    @Test
    fun theDescriptionOfAMirroredWindowTypesItsPlainFieldsAndNamesItsReferences() = runTest {
        val names = Names()
        val typed = windows(names, mirror).typed(addresses)
        // a list of choices, the words of an enumeration, a number or a time, which the console also takes as auto or none, and an IPv6 address,
        // which may be a prefix there, stay with the console
        assertEquals(setOf("address", "network", "interface", "disabled"), typed.keys)
        assertEquals(ValueType.Text(), typed.getValue("address").type)
        assertEquals(ValueType.Ip4, typed.getValue("network").type)
        assertEquals(ValueType.YesNo, typed.getValue("disabled").type)
        val reference = typed.getValue("interface")
        assertEquals(ValueType.Enumeration(), reference.type)
        assertEquals(listOf("ether1", "vlan5", "vlan10"), reference.choices, "as WinBox lists them")
        assertTrue(reference.negatable)
        assertEquals(1, names.asked)
    }

    @Test
    fun aListOfReferencesOffersTheRowsOfItsTableAndAListOfAddressesIsTyped() = runTest {
        fun list(name: String, element: PackNativeField) = PackNativeField(name, 0x10, "multi", parts = listOf(element), writable = true)
        val interfaceOrNetwork = listOf(PackNativeField("target", 1, "network"), PackNativeField("target", 5, "enm", refers = interfaces))
        val form = PackNative(
            listOf(45, 1),
            listOf(
                list("interfaces", PackNativeField("interfaces", 2, "enm", names = mapOf(0L to "all"), refers = interfaces, negation = 1)),
                list("target", PackNativeField("target", 3, "union", members = interfaceOrNetwork)),
                list("networks", PackNativeField("networks", 4, "addr", refers = interfaces)),
            ),
            single = true,
            edit = true,
        )
        val (several, target, networks) = windows(Names(), mirror).schema(MenuPath.parse("native/45/1"), form, lists = true).arguments
        assertEquals(ValueType.Many(ValueType.Enumeration(closed = true), separator = ", ", negatable = true), several.type)
        assertEquals(listOf("all", "ether1", "vlan5", "vlan10"), several.choices)
        assertEquals(ValueType.Many(ValueType.Enumeration(), separator = ", "), target.type)
        assertEquals(listOf("ether1", "vlan5", "vlan10"), target.choices)
        assertEquals(ValueType.Many(ValueType.Text(), separator = ", "), networks.type)
        assertTrue(networks.choices.isEmpty())
    }

    @Test
    fun theListsOfAPoolOfALogRuleAndOfADayTakeALineForEachValue() = runTest {
        fun field(name: String, kind: String, refers: PackNativeRef? = null) = PackNativeField(name, 0x10, kind, refers = refers, writable = true)
        val form = PackNative(
            listOf(84, 2),
            listOf(
                field("addresses", "multinetwork"), field("topics", "multitristatearray", interfaces), field("mon", "multiintervalrange"), field("valid-servers", "multimacaddr"),
                field("as", "as"), field("cak", "raw"), field("note", "multilinestring"),
            ),
            single = true,
            edit = true,
        )
        val arguments = windows(Names(), mirror).schema(MenuPath.parse("native/84/2"), form, lists = true).arguments
        val types = listOf(
            ValueType.Many(ValueType.Ip4Range), ValueType.Many(ValueType.Enumeration(), negatable = true), ValueType.Many(ValueType.Text(), separator = ", "), ValueType.Many(ValueType.Mac),
            ValueType.Integer(), ValueType.Hex, ValueType.Text(),
        )
        assertEquals(types, arguments.map { it.type })
        assertEquals(listOf("ether1", "vlan5", "vlan10"), arguments[1].choices)
        assertTrue(arguments.none { it.readOnly })
    }

    @Test
    fun aMirrorThatLacksFieldsOfTheFormTypesNothing() = runTest {
        assertTrue(windows(Names(), mirror.copy(partial = true)).typed(addresses).isEmpty())
        assertTrue(windows(Names(), mirror).typed(MenuPath.parse("ip/route")).isEmpty())
    }
}
