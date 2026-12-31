package io.github.p2kkx.sleepsilencer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimerStateTest {
    private fun loweredAt(t: TimerState, seconds: Iterable<Long>): List<Long> {
        var s = t
        return seconds.filter { now ->
            s = s.copy(elapsed = now)
            s.due.also { if (it) s = s.lowered() }
        }
    }

    @Test fun lowersAtStartThenEveryIntervalUpToTheEnd() {
        assertEquals(listOf(600L, 900L, 1200L), loweredAt(TimerState(total = 1200, interval = 300, nextAt = 600), 1L..1200L))
    }

    @Test fun lateWakeUpLowersOnceAndKeepsTheSchedule() {
        val late = TimerState(total = 7200, interval = 300, nextAt = 600).copy(elapsed = 1600)
        assertTrue(late.due)
        val next = late.lowered()
        assertFalse(next.due)
        assertEquals(1800, next.nextAt)
        assertEquals(200, next.untilNext)
    }

    @Test fun remainingNeverGetsNegative() {
        val t = TimerState(total = 60, interval = 60, nextAt = 60).copy(elapsed = 75)
        assertEquals(0, t.remaining)
        assertTrue(t.finished)
    }
}
