package ru.dsh.byediautostart

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress

class SpeedTest {
    private val query = ByteArray(20) { it.toByte() }
    private val first = InetAddress.getByName("127.0.0.1")
    private val second = InetAddress.getByName("127.0.0.2")

    /** Сервер на [address]: через [delay] мс отвечает каждым из [answers]. */
    private fun server(address: InetAddress, port: Int, delay: Long, vararg answers: ByteArray): DatagramSocket {
        val s = DatagramSocket(InetSocketAddress(address, port))
        Thread {
            try {
                val r = DatagramPacket(ByteArray(512), 512)
                s.receive(r)
                Thread.sleep(delay)
                answers.forEach { s.send(DatagramPacket(it, it.size, r.socketAddress)) }
            } catch (e: Exception) {
                // сокет закрыт
            }
        }.start()
        return s
    }

    private fun answer(mark: Int) = query.copyOf().also { it[19] = mark.toByte() }

    private fun ask(port: Int, next: Long = 300, wait: Long = 1_000) = DatagramSocket().use {
        val from = System.nanoTime()
        DnsAsk.ask(it, listOf(first, second), query, port, next, wait) to (System.nanoTime() - from) / 1_000_000
    }

    @Test fun silentFirstServerDoesNotHoldTheSecond() {
        server(first, 0, 0).use { a ->
            server(second, a.localPort, 0, answer(2)).use {
                val (got, ms) = ask(a.localPort)
                assertArrayEquals(answer(2), got)
                assertTrue("$ms", ms in 250..900)
            }
        }
    }

    @Test fun quickFirstServerAnswersAlone() {
        server(first, 0, 0, answer(1)).use { a ->
            val (got, ms) = ask(a.localPort)
            assertArrayEquals(answer(1), got)
            assertTrue("$ms", ms < 250)
        }
    }

    @Test fun lateFirstAnswerIsStillAccepted() {
        server(first, 0, 500, answer(1)).use { a -> assertArrayEquals(answer(1), ask(a.localPort).first) }
    }

    @Test fun foreignAnswerIsSkipped() {
        val foreign = answer(9).also { it[0] = 77 }
        server(first, 0, 0, foreign, answer(1)).use { a -> assertArrayEquals(answer(1), ask(a.localPort).first) }
    }

    @Test fun allSilent() {
        server(first, 0, 0).use { a -> assertNull(ask(a.localPort, 100, 200).first) }
        DatagramSocket().use { assertNull(DnsAsk.ask(it, emptyList(), query)) }
    }

    @Test fun addressesAreAddedAndForgotten() {
        val day = 24 * 3_600_000L
        val now = 100 * day
        val old = setOf("1.1.1.1", "2.2.2.2|${now - 8 * day}", "3.3.3.3|${now - day}", "5.5.5.5|${now + day}")
        assertEquals(setOf("1.1.1.1", "3.3.3.3", "5.5.5.5"), SavedAddresses.addresses(old, now))
        val merged = SavedAddresses.merge(old, setOf("4.4.4.4"), now)
        assertEquals(setOf("1.1.1.1", "3.3.3.3", "4.4.4.4", "5.5.5.5"), SavedAddresses.addresses(merged, now))
        assertEquals(setOf("1.1.1.1", "4.4.4.4", "5.5.5.5"), SavedAddresses.addresses(merged, now + 6 * day + 1))
    }

    @Test fun newestAddressesWinTheLimit() {
        val old = (1..64).map { "10.0.0.$it|1000" }.toSet()
        val merged = SavedAddresses.addresses(SavedAddresses.merge(old, setOf("4.4.4.4"), 2_000), 2_000)
        assertEquals(64, merged.size)
        assertTrue("4.4.4.4" in merged)
    }

    @Test fun repeatsCountOnce() {
        val r = Repeats(5_000)
        assertTrue(r.isNew("a", 0))
        assertFalse(r.isNew("a", 4_999))
        assertTrue(r.isNew("b", 4_999))
        assertTrue(r.isNew("a", 5_000))
    }

    @Test fun vpnNoteIsRecognized() {
        assertTrue(VkScreen.isVpnNote("Лучше без\u00A0VPN")) // так в самом VK Видео
        assertTrue(VkScreen.isVpnNote("Better without VPN"))
        assertFalse(VkScreen.isVpnNote("Что такое VPN"))
        assertFalse(VkScreen.isVpnNote(null))
    }

    @Test fun onlyAdsAreCounted() {
        assertTrue(AdPackets.isBlocked("dns.google"))
        assertTrue(AdPackets.isDnsBypass("dns.google"))
        assertTrue(AdPackets.isBlocked("ad.mail.ru"))
        assertFalse(AdPackets.isDnsBypass("ad.mail.ru"))
    }
}
