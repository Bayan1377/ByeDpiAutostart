package ru.dsh.byediautostart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.dsh.byediautostart.LeaveCheck.Result

class LeaveCheckTest {

    private fun LeaveCheck.untilDecision(): Result {
        repeat(10) { next(targetVisible = false, targetActive = false).let { if (it != Result.WAIT) return it } }
        return Result.WAIT
    }

    @Test
    fun closingAnimationDoesNotCancelLeave() {
        val check = LeaveCheck()
        repeat(3) { assertEquals(Result.WAIT, check.next(targetVisible = true, targetActive = false)) }
        assertEquals(Result.LEFT, check.untilDecision())
    }

    @Test
    fun pipKeepsWaitingAndSlowsDown() {
        val check = LeaveCheck()
        val fast = check.delayMs
        repeat(100) { assertEquals(Result.WAIT, check.next(targetVisible = true, targetActive = false)) }
        assertTrue(check.delayMs > fast)
        assertEquals(Result.LEFT, check.untilDecision())
    }

    @Test
    fun returnToTargetStopsCheck() {
        val check = LeaveCheck()
        check.next(targetVisible = false, targetActive = false)
        repeat(4) { assertEquals(Result.WAIT, check.next(targetVisible = true, targetActive = true)) }
        assertEquals(Result.STAYED, check.next(targetVisible = true, targetActive = true))
    }

    @Test
    fun leavingDuringLaunchIsNotMissed() {
        val check = LeaveCheck()
        repeat(4) { check.next(targetVisible = true, targetActive = true) }
        check.doubt() // нажали «Домой», но активное окно отстаёт
        repeat(3) { assertEquals(Result.WAIT, check.next(targetVisible = true, targetActive = true)) }
        assertEquals(Result.LEFT, check.untilDecision())
    }

    @Test
    fun lateActiveWindowDoesNotCancelLeave() {
        val check = LeaveCheck()
        repeat(2) { assertEquals(Result.WAIT, check.next(targetVisible = true, targetActive = true)) }
        assertEquals(Result.LEFT, check.untilDecision())
    }
}
