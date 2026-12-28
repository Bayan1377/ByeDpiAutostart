package ru.dsh.byediautostart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RebootReminderTest {
    @Test
    fun `чем больше занято, тем раньше следующая проверка`() {
        assertEquals(7, RebootReminder.nextDays(3.0, reached = false))
        assertEquals(5, RebootReminder.nextDays(3.1, reached = false))
        assertEquals(1, RebootReminder.nextDays(6.0, reached = true))
        assertEquals(1, RebootReminder.nextDays(2.0, reached = true)) // память освободилась, но не перезагрузили
    }

    @Test
    fun `занятая подкачка считается из meminfo`() {
        val text = "SwapCached: 5 kB\nSwapTotal:   16777216 kB\nSwapFree:    10485760 kB\n"
        assertEquals(6.0, RebootReminder.parseUsedGb(text)!!, 0.001)
        // 5,96 ГБ показываем как 6,0, значит, и порог 6 ГБ достигнут.
        val almost = 16777216 - (5.96 * 1024 * 1024).toInt()
        assertEquals(6.0, RebootReminder.parseUsedGb("SwapTotal: 16777216 kB\nSwapFree: $almost kB\n")!!, 0.0)
        assertNull(RebootReminder.parseUsedGb("MemTotal: 5 kB\n"))
        assertNull(RebootReminder.parseUsedGb("SwapTotal: 0 kB\nSwapFree: 0 kB\n"))
    }

    @Test
    fun `до порога сообщаем занятое, с порога предлагаем перезагрузить`() {
        assertEquals("Память: занято 4,5 ГБ", RebootReminder.title(4.53, reached = false))
        val calm = RebootReminder.message(4.53, 6, reached = false, next = "5 января")
        assertTrue(calm, calm.contains("не достигнут") && calm.contains("5 января"))
        assertFalse(calm, calm.contains("Перезагрузите"))

        assertEquals("Пора перезагрузить телефон", RebootReminder.title(6.2, reached = true))
        val full = RebootReminder.message(6.2, 6, reached = true, next = "")
        assertTrue(full, full.contains("Занято 6,2 ГБ") && full.contains("Перезагрузите"))
        val after = RebootReminder.message(5.8, 6, reached = true, next = "")
        assertTrue(after, after.contains("уже был достигнут") && after.contains("5,8 ГБ") && after.contains("Перезагрузите"))
    }

    @Test
    fun `строка на главном экране`() {
        assertEquals("Память: занято 3,2 ГБ", RebootReminder.usedTitle(3.2))
        assertEquals("Память: нет данных", RebootReminder.usedTitle(null))
        assertEquals("Порог 6 ГБ · проверка 5\u00A0января", RebootReminder.summary(3.2, 6, reached = false, next = "5 января"))
        assertFalse(RebootReminder.summary(null, 6, reached = false, next = "5 января").contains("проверка"))
        assertTrue(RebootReminder.summary(6.0, 6, reached = false, next = "").contains("пора перезагрузить"))
        assertTrue(RebootReminder.summary(2.0, 6, reached = true, next = "").contains("уже был достигнут · пора перезагрузить"))
        assertTrue(RebootReminder.summary(9.0, 0, reached = false, next = "").contains("выключено"))
    }
}
