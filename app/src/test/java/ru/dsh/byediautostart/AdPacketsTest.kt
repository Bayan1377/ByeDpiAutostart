package ru.dsh.byediautostart

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdPacketsTest {

    @Test
    fun blocksAdsButNotVideo() {
        assertTrue(AdPackets.isBlocked("ad.mail.ru"))
        assertTrue(AdPackets.isBlocked("r.mradx.net"))
        assertTrue(AdPackets.isBlocked("common.dot.dns.yandex.net"))
        assertFalse(AdPackets.isBlocked("mail.ru"))
        assertFalse(AdPackets.isBlocked("notmradx.net"))
        assertFalse(AdPackets.isBlocked("sun9-61.userapi.com"))
        assertFalse(AdPackets.isBlocked("api.vkvideo.ru"))
    }

    @Test
    fun readsNameAndAnswersMissing() {
        val q = query("Ad", "mail", "ru")
        assertEquals("ad.mail.ru", AdPackets.name(q))
        val r = AdPackets.missing(q)
        assertEquals(q[0], r[0])
        assertEquals(3, r[3].toInt() and 15) // NXDOMAIN
        assertArrayEquals(q.copyOfRange(12, q.size), r.copyOfRange(12, r.size))
    }

    @Test
    fun brokenQueryIsIgnored() {
        assertNull(AdPackets.name(query("ad", "mail", "ru").copyOf(18)))
        assertNull(AdPackets.name(ByteArray(12)))
    }

    @Test
    fun dnsReplyGoesBack() {
        val dns = query("vk", "com")
        val p = packet(17, 8 + dns.size)
        p[23] = 53
        dns.copyInto(p, 28)
        assertArrayEquals(dns, AdPackets.dnsQuery(p))
        val r = AdPackets.udpReply(p, dns)
        assertArrayEquals(p.copyOfRange(12, 16), r.copyOfRange(16, 20))
        assertEquals(53, r[21].toInt())
        assertEquals(0, AdPackets.checksum(r, 0, 20, 0))
    }

    @Test
    fun connectionIsRefused() {
        val p = packet(6, 20)
        p[27] = 9 // номер последовательности
        p[32] = 0x50
        p[33] = 2 // SYN
        val r = AdPackets.refuse(p)!!
        assertEquals(10, r[31].toInt()) // подтверждаем SYN
        assertEquals(0x14, r[33].toInt()) // RST + ACK
        assertEquals(0, AdPackets.checksum(r, 0, 20, 0))
        assertEquals(0, AdPackets.checksum(r, 12, 40, 6 + 20))
        p[33] = 4
        assertNull(AdPackets.refuse(p))
    }

    private fun packet(protocol: Int, payload: Int) = ByteArray(20 + payload).also {
        it[0] = 0x45
        it[3] = it.size.toByte()
        it[9] = protocol.toByte()
        byteArrayOf(10, 111, 0, 1, 10, 111, 0, 2).copyInto(it, 12)
    }

    private fun query(vararg labels: String): ByteArray {
        val head = ByteArray(12).also { it[0] = 7; it[5] = 1 }
        return labels.fold(head) { a, l -> a + l.length.toByte() + l.toByteArray() } + byteArrayOf(0, 0, 1, 0, 1)
    }
}
