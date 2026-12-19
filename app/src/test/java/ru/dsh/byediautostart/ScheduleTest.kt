package ru.dsh.byediautostart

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

    @Test
    fun `следующая граница расписания находится в будущем`() {
        val rules = listOf(ScheduleRule("x", 0x7f, 8 * 60, 18 * 60, "main"))
        val now = System.currentTimeMillis()
        val next = ScheduleManager.nextBoundary(rules, now)
        assertTrue(next != null)
        assertTrue(next!! > now)
        assertTrue(next <= now + 25 * 60 * 60 * 1000L)
    }
}
