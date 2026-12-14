package com.vasmarfas.networkhelm.nettools

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlanningTest {
    private fun ranges(text: String) = Subnets.items(text).map { assertNotNull(Ipv4.parseRange(it)) }

    @Test
    fun duplicateAndNestedEntriesCountOnceAndAdjacentHalvesMerge() {
        val result = compareNetworks(ranges("10.0.0.0/25,10.0.0.128/25,10.0.0.2"), ranges("10.0.0.64/26,10.0.0.64/26,10.0.1.1"))
        assertEquals(listOf("10.0.0.0/26", "10.0.0.128/25"), result.left.map { it.cidr })
        assertEquals("10.0.0.64/26", result.both.single().cidr)
        assertEquals("10.0.1.1/32", result.right.single().cidr)
    }

    @Test
    fun eitherEndOfTheWholeAddressSpaceCanBeExcluded() {
        val result = compareNetworks(ranges("0.0.0.0/0"), ranges("0.0.0.0,255.255.255.255"))
        assertEquals(4294967294L, result.left.sumOf { it.totalAddresses })
        assertEquals(2, result.both.size)
        assertTrue(result.right.isEmpty())
        assertEquals("0.0.0.0/0", compareNetworks(emptyList(), ranges("0.0.0.0/1,128.0.0.0/1")).right.single().cidr)
    }

    @Test
    fun theReceiveWindowCanLimitThePayloadRateOfAFullSizeStream() {
        val link = assertNotNull(linkBudget(false, 1500, 0, 100.0, 40.0, 64))
        assertEquals(1460, link.mss)
        assertEquals(1472, link.udp)
        assertEquals(486667L, link.inFlight)
        assertEquals(13.1072, link.limitMbps, 0.00001)
        val tunnel = assertNotNull(linkBudget(true, 1500, 80, 100.0, 10.0, 1024))
        assertEquals(1420, tunnel.mtu)
        assertEquals(1360, tunnel.mss)
        assertEquals(1372, tunnel.udp)
        assertEquals(tunnel.payloadMbps, tunnel.limitMbps)
        assertNull(linkBudget(true, 1300, 21, 100.0, 40.0, 64))
        assertNull(linkBudget(false, 1500, -1, 100.0, 40.0, 64))
        assertNull(linkBudget(false, 1500, 0, Double.NaN, 0.0, 64))
    }
}
