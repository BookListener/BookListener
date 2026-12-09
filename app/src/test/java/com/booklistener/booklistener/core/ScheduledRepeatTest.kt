package com.booklistener.core

import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.2.32 重复日期：位掩码、"仅一次"、下一次触发按星期跳过。 */
class ScheduledRepeatTest {

    private fun cal(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        Calendar.getInstance().apply {
            set(year, month - 1, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    @Test
    fun bitMapping_mondayIsBit0() {
        assertEquals(1, ScheduledRepeat.bit(1))
        assertEquals(64, ScheduledRepeat.bit(7))
        assertEquals(ScheduledRepeat.ALL_DAYS, (1..7).sumOf { ScheduledRepeat.bit(it) })
        assertEquals(listOf(1, 3, 5), ScheduledRepeat.isoDays(ScheduledRepeat.bit(1) or ScheduledRepeat.bit(3) or ScheduledRepeat.bit(5)))
    }

    @Test
    fun once_isZeroAndIgnoresWeekday() {
        assertTrue(ScheduledRepeat.isOnce(0))
        assertFalse(ScheduledRepeat.isOnce(ScheduledRepeat.ALL_DAYS))
        assertTrue(ScheduledRepeat.matches(0, 3))
        assertTrue(ScheduledRepeat.matches(ScheduledRepeat.ALL_DAYS, 3))
        assertFalse(ScheduledRepeat.matches(ScheduledRepeat.bit(1), 3))
    }

    @Test
    fun nextTrigger_dailyIsTomorrowWhenTodayPassed() {
        // 2026-12-07 是周一，08:00 已过 → 次日 08:00
        val now = cal(2026, 12, 7, 10, 0)
        val next = ScheduledPlaybackTime.nextTriggerAt(now, 8, 0, ScheduledRepeat.ALL_DAYS)
        assertEquals(cal(2026, 12, 8, 8, 0), next)
    }

    @Test
    fun nextTrigger_weeklySkipsNonMatchingDays() {
        val now = cal(2026, 12, 7, 10, 0) // 周一
        val wednesdayOnly = ScheduledRepeat.bit(3)
        val next = ScheduledPlaybackTime.nextTriggerAt(now, 8, 0, wednesdayOnly)
        assertEquals(cal(2026, 12, 9, 8, 0), next)
    }

    @Test
    fun nextTrigger_sameDayStillAhead() {
        val now = cal(2026, 12, 9, 7, 0) // 周三 07:00
        val next = ScheduledPlaybackTime.nextTriggerAt(now, 8, 0, ScheduledRepeat.bit(3))
        assertEquals(cal(2026, 12, 9, 8, 0), next)
    }

    @Test
    fun nextTrigger_onceTakesNearestOccurrence() {
        val now = cal(2026, 12, 7, 10, 0)
        val next = ScheduledPlaybackTime.nextTriggerAt(now, 8, 0, 0)
        assertEquals(cal(2026, 12, 8, 8, 0), next)
    }
}
