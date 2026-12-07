package com.netrovert.pocket

import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress
import java.net.UnknownHostException

class PocketDnsTest {
    private val ip = InetAddress.getByAddress(byteArrayOf(96, 30, 198.toByte(), 115))
    private fun addr(vararg b: Int) = InetAddress.getByAddress(b.map { it.toByte() }.toByteArray())
    private fun dns(system: (String) -> List<InetAddress>, timeout: Long = 2000) = PocketDns(mapOf("pocket.example" to listOf(ip)), system, timeout)

    @Test fun staleNxdomain_usesFixedAddress() { assertEquals(listOf(ip), dns({ throw UnknownHostException("nx") }).lookup("pocket.example")) }
    @Test fun filteredAnswers_areDropped() {
        for (bad in listOf(addr(0, 0, 0, 0), addr(127, 0, 0, 1), addr(192, 168, 1, 5), addr(10, 0, 0, 2), addr(169, 254, 1, 1)))
            assertEquals("bad=$bad", listOf(ip), dns({ listOf(bad) }).lookup("pocket.example"))
    }
    @Test fun goodAnswerFirst_fixedAddressKeptAsLastResort() {
        val good = addr(203, 0, 113, 9); assertEquals(listOf(good, ip), dns({ listOf(good) }).lookup("pocket.example"))
    }
    @Test fun sameAddressIsNotDuplicated() { assertEquals(listOf(ip), dns({ listOf(addr(96, 30, 198, 115)) }).lookup("pocket.example")) }
    @Test fun slowResolver_doesNotBlock() {
        val t = System.currentTimeMillis(); val r = dns({ Thread.sleep(8000); listOf(addr(203, 0, 113, 9)) }, 300).lookup("pocket.example")
        assertEquals(listOf(ip), r); assertTrue("took ${System.currentTimeMillis() - t} ms", System.currentTimeMillis() - t < 2000)
    }
    @Test fun pinFirst_skipsTheResolverEntirely() { val d = dns({ fail("resolver must not be asked") ; emptyList() }); d.pinFirst("pocket.example"); assertEquals(listOf(ip), d.lookup("pocket.example")) }
    @Test fun otherHostnames_stillUseSystemDns_andKeepTheirErrors() {
        val d = dns({ throw UnknownHostException("nope") }); try { d.lookup("other.example"); fail() } catch (e: UnknownHostException) {}
    }
    @Test fun fixedAddress_isTheServer() { val p = PocketDns.default(); assertEquals("96.30.198.115", p.lookup("pocket.netroverthq.com").last().hostAddress) }
}
