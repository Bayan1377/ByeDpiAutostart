package ru.dsh.byediautostart

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.dsh.byediautostart.StopGuard.Step

class StopGuardTest {

    @Test
    fun `VPN, поднявшийся после «стоп», гасится`() {
        val g = StopGuard(0, up = false, repeatable = true)
        assertEquals(Step.WAIT, g.next(1_000, false))
        assertEquals(Step.STOP, g.next(3_000, true))
        assertEquals(Step.WAIT, g.next(4_000, true))
        assertEquals(Step.STOP, g.next(5_000, true))
        assertEquals(Step.DONE, g.next(5_500, false))
    }

    @Test
    fun `погасший VPN больше не трогаем`() {
        assertEquals(Step.DONE, StopGuard(0, up = true, repeatable = true).next(500, false))
    }

    @Test
    fun `не поднявшийся VPN ждём не дольше десяти секунд`() {
        val g = StopGuard(0, up = false, repeatable = true)
        assertEquals(Step.WAIT, g.next(9_000, false))
        assertEquals(Step.DONE, g.next(10_000, false))
    }

    @Test
    fun `кнопку Happ Plus второй раз не нажимаем`() {
        val g = StopGuard(0, up = false, repeatable = false)
        assertEquals(Step.STOP, g.next(2_000, true))
        assertEquals(Step.WAIT, g.next(6_000, true))
        assertEquals(Step.DONE, g.next(12_000, true))
    }
}
