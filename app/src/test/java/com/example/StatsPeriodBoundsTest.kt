package com.example

import com.example.domain.analytics.StatsPeriod
import com.example.domain.analytics.statsPeriodBounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class StatsPeriodBoundsTest {

    private fun startOfToday(): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    @Test
    fun yesterdayRangeEndsAtStartOfToday() {
        val range = statsPeriodBounds(StatsPeriod.YESTERDAY, null, null)
        val startOfToday = startOfToday()

        assertEquals(startOfToday, range.last + 1)
        assertEquals(86_400_000L, range.last - range.first + 1)
    }

    @Test
    fun todayRangeStartsAtMidnightAndIsOpenEnded() {
        val range = statsPeriodBounds(StatsPeriod.TODAY, null, null)

        assertEquals(startOfToday(), range.first)
        assertEquals(Long.MAX_VALUE, range.last)
    }

    @Test
    fun weekRangeStartsOnMondayAtMidnight() {
        val range = statsPeriodBounds(StatsPeriod.WEEK, null, null)
        val start = Calendar.getInstance().apply {
            timeInMillis = range.first
        }

        assertEquals(Calendar.MONDAY, start.get(Calendar.DAY_OF_WEEK))
        assertEquals(0, start.get(Calendar.HOUR_OF_DAY))
        assertEquals(Long.MAX_VALUE, range.last)
    }

    @Test
    fun monthRangeStartsOnFirstDayAtMidnight() {
        val range = statsPeriodBounds(StatsPeriod.MONTH, null, null)
        val start = Calendar.getInstance().apply {
            timeInMillis = range.first
        }

        assertEquals(1, start.get(Calendar.DAY_OF_MONTH))
        assertEquals(0, start.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun previousWeekEndsExactlyBeforeCurrentWeekStarts() {
        val currentWeek = statsPeriodBounds(StatsPeriod.WEEK, null, null)
        val previousWeek = statsPeriodBounds(StatsPeriod.PREVIOUS_WEEK, null, null)

        assertEquals(currentWeek.first, previousWeek.last + 1)
        assertEquals(7L * 86_400_000L, previousWeek.last - previousWeek.first + 1)
    }

    @Test
    fun allTimeCoversEverything() {
        val range = statsPeriodBounds(StatsPeriod.ALL_TIME, null, null)
        assertEquals(0L, range.first)
        assertEquals(Long.MAX_VALUE, range.last)
    }

    @Test
    fun customRangeIncludesWholeEndDay() {
        val start = 1_000_000L
        val end = 2_000_000L
        val range = statsPeriodBounds(StatsPeriod.CUSTOM, start, end)
        assertEquals(start, range.first)
        assertEquals(end + 86_400_000L, range.last + 1)
    }

    @Test
    fun customRangeWithoutDatesIsEmpty() {
        val range = statsPeriodBounds(StatsPeriod.CUSTOM, null, null)
        assertTrue(range.isEmpty())
    }

    @Test
    fun customRangeWithEndBeforeStartIsEmpty() {
        val range = statsPeriodBounds(StatsPeriod.CUSTOM, 5_000_000L, 1_000_000L)
        assertTrue(range.isEmpty())
    }

    @Test
    fun strategyAndLiveOcrAreEmpty() {
        assertTrue(statsPeriodBounds(StatsPeriod.STRATEGY, null, null).isEmpty())
        assertTrue(statsPeriodBounds(StatsPeriod.LIVE_OCR, null, null).isEmpty())
    }
}
