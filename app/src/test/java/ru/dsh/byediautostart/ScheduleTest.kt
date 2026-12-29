package ru.dsh.byediautostart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleTest {
    private val workdayEvening = ScheduleRule("1", 0b0011111, 8 * 60, 18 * 60, "work")
    private val overnight = ScheduleRule("2", 0b0000001, 22 * 60, 2 * 60, "night")

    @Test
    fun `будний интервал попадает в правило`() {
        // Понедельник = 1, минуты с начала суток.
        assertTrue(ScheduleManager.isActive(workdayEvening, 1, 8 * 60))
        assertTrue(ScheduleManager.isActive(workdayEvening, 5, 17 * 60 + 59))
        assertFalse(ScheduleManager.isActive(workdayEvening, 5, 18 * 60))
        assertFalse(ScheduleManager.isActive(workdayEvening, 6, 12 * 60))
    }

    @Test
    fun `ночной интервал переходит через полночь`() {
        assertTrue(ScheduleManager.isActive(overnight, 1, 23 * 60))
        assertTrue(ScheduleManager.isActive(overnight, 2, 60))
        assertFalse(ScheduleManager.isActive(overnight, 1, 60))
        assertFalse(ScheduleManager.isActive(overnight, 2, 3 * 60))
    }

    @Test
    fun `первое подходящее правило имеет приоритет`() {
        val rules = listOf(workdayEvening, overnight)
        assertTrue(ScheduleManager.matchingProfile(rules, 1, 9 * 60) == "work")
        assertTrue(ScheduleManager.matchingProfile(rules, 1, 23 * 60) == "night")
    }

    private fun time(day: Int, hour: Int, minute: Int = 0) = java.util.Calendar.getInstance().apply {
        clear()
        set(2026, java.util.Calendar.JUNE, day, hour, minute) // 1 июня 2026 — понедельник
    }.timeInMillis

    @Test
    fun `конец ночного правила не теряется после полуночи`() {
        assertEquals(time(2, 2), ScheduleManager.nextBoundary(listOf(overnight), time(2, 0, 30)))
        assertEquals(time(8, 22), ScheduleManager.nextBoundary(listOf(overnight), time(2, 3)))
    }

    @Test
    fun `правило на весь день начинается и кончается в полночь`() {
        val allDay = listOf(ScheduleRule("d", 0b0000010, 8 * 60, 8 * 60, "day"))
        assertEquals(time(2, 0), ScheduleManager.nextBoundary(allDay, time(1, 12)))
        assertEquals(time(3, 0), ScheduleManager.nextBoundary(allDay, time(2, 12)))
    }

    @Test
    fun `следующая граница расписания находится в будущем`() {
        val rules = listOf(ScheduleRule("x", 0x7f, 8 * 60, 18 * 60, "main"))
        val now = System.currentTimeMillis()
        val next = ScheduleManager.nextBoundary(rules, now)
        assertTrue(next != null)
        assertTrue(next!! > now)
        assertTrue(next <= now + 25 * 60 * 60 * 1000L)
    }

    @Test
    fun `черновик правила восстанавливается без потерь`() {
        val drafts = listOf(workdayEvening, overnight, ScheduleRule("3", 0, 0, 0, "имя|с чертой"))
        drafts.forEach { assertEquals(it, ScheduleRule.fromDraft(it.toDraft())) }
    }

    @Test
    fun `испорченный черновик не открывает окно`() {
        listOf("", "1|2|3", "x|480|1080|id|work").forEach { assertEquals(null, ScheduleRule.fromDraft(it)) }
    }

    @Test
    fun `ручной выбор действует до следующего переключения`() {
        val rules = listOf(ScheduleRule("w", 0x7f, 8 * 60, 18 * 60, "work"))
        val until = ScheduleManager.nextBoundary(rules, time(1, 9))!!
        assertEquals(time(1, 18), until)
        assertTrue(ScheduleManager.holdsManual(until, rules, time(1, 17, 59)))
        assertFalse(ScheduleManager.holdsManual(until, rules, time(1, 18)))
        assertFalse(ScheduleManager.holdsManual(until, rules, time(1, 7))) // часы перевели назад
        assertFalse(ScheduleManager.holdsManual(0L, rules, time(1, 9)))
        assertFalse(ScheduleManager.holdsManual(until, emptyList(), time(1, 9)))
    }
}
