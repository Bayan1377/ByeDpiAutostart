package ru.dsh.byediautostart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VpnJournalTest {
    @Test
    fun `обрыв и новое подключение не дают второго «включён»`() {
        val journal = VpnJournal<String>()
        assertEquals(VpnJournal.Started(false, null), journal.started("INCY", "tg"))
        assertNull(journal.started("INCY", "tg"))
        assertTrue(journal.isOpen)
        journal.close()
        assertFalse(journal.isOpen)
        assertEquals(VpnJournal.Started(false, null), journal.started("INCY", "tg"))
    }

    @Test
    fun `другой VPN закрывает запись прежнего`() {
        val journal = VpnJournal<String>()
        journal.started("INCY", "tg")
        assertEquals(VpnJournal.Started(true, "tg"), journal.started("ByeByeDPI", "yt"))
        assertNull(journal.started("ByeByeDPI", "yt"))
    }

    @Test
    fun `переключатель не нажимается второй раз, пока VPN гаснет`() {
        val press = StopPress()
        assertTrue(press.allow(1_000L))
        assertFalse(press.allow(4_000L))
        assertTrue(press.allow(1_000L + StopPress.HOLD_MS))
        press.reset()
        assertTrue(press.allow(1_001L + StopPress.HOLD_MS))
    }
}
