package com.vasmarfas.networkhelm.nettools

import kotlin.math.ceil

class Coverage(val left: List<Ipv4Subnet>, val both: List<Ipv4Subnet>, val right: List<Ipv4Subnet>)

fun compareNetworks(left: List<Pair<Long, Long>>, right: List<Pair<Long, Long>>): Coverage {
    class Edge(val at: Long, val a: Int, val b: Int)
    val edges = buildList {
        for ((first, last) in left) {
            add(Edge(first, 1, 0))
            add(Edge(last + 1, -1, 0))
        }
        for ((first, last) in right) {
            add(Edge(first, 0, 1))
            add(Edge(last + 1, 0, -1))
        }
    }
    val onlyLeft = mutableListOf<Pair<Long, Long>>()
    val onlyRight = mutableListOf<Pair<Long, Long>>()
    val shared = mutableListOf<Pair<Long, Long>>()
    var a = 0
    var b = 0
    var start = 0L
    for (edge in edges.sortedBy { it.at }) {
        if (start < edge.at) {
            when {
                a > 0 && b > 0 -> shared += start to edge.at - 1
                a > 0 -> onlyLeft += start to edge.at - 1
                b > 0 -> onlyRight += start to edge.at - 1
            }
        }
        start = edge.at
        a += edge.a
        b += edge.b
    }
    return Coverage(Subnets.summarize(onlyLeft), Subnets.summarize(shared), Subnets.summarize(onlyRight))
}

class LinkBudget(val mtu: Int, val mss: Int, val udp: Int, val inFlight: Long, val payloadMbps: Double, val limitMbps: Double)

fun linkBudget(ipv6: Boolean, mtu: Int, overhead: Int, mbps: Double, rttMillis: Double, windowKiB: Int): LinkBudget? {
    if (mtu !in 68..65535 || overhead !in 0 until mtu || windowKiB !in 1..1048560) return null
    if (!mbps.isFinite() || !rttMillis.isFinite() || mbps <= 0 || rttMillis <= 0) return null
    val inner = mtu - overhead
    if (inner < (if (ipv6) 1280 else 68)) return null
    val transport = inner - if (ipv6) 40 else 20
    val mss = transport - 20
    val payload = mbps * (mss.toDouble() / mtu)
    val inFlight = ceil(payload * rttMillis * 125)
    if (inFlight < 1 || inFlight >= Long.MAX_VALUE.toDouble()) return null
    val limit = windowKiB * 1024.0 / (rttMillis * 125)
    return LinkBudget(inner, mss, transport - 8, inFlight.toLong(), payload, minOf(payload, limit))
}
