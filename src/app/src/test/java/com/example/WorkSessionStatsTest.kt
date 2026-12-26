package com.example

import com.example.data.model.WorkSession
import com.example.domain.analytics.WorkSessionStats
import org.junit.Assert.assertEquals
import org.junit.Test

class WorkSessionStatsTest {

    private fun session(start: Long, end: Long) = WorkSession(
        id = 1,
        startAt = start,
        endAt = end,
        source = "SCREEN_CAPTURE"
    )

    @Test
    fun closedSessionIsSummedInMinutes() {
        val start = 1_700_000_000_000L
        val stats = WorkSessionStats.summarize(
            sessions = listOf(session(start, start + 30 * 60_000L)),
            periodStart = start,
            periodEnd = start + 86_400_000L,
            now = start + 3_600_000L
        )
        assertEquals(1, stats.sessions)
        assertEquals(30.0, stats.scanningMinutes, 0.001)
        assertEquals(0, stats.openSessions)
    }

    @Test
    fun openSessionCountsUntilNow() {
        val start = 1_700_000_000_000L
        val stats = WorkSessionStats.summarize(
            sessions = listOf(session(start, 0L)),
            periodStart = start,
            periodEnd = Long.MAX_VALUE,
            now = start + 45 * 60_000L
        )
        assertEquals(1, stats.sessions)
        assertEquals(1, stats.openSessions)
        assertEquals(45.0, stats.scanningMinutes, 0.001)
    }

    @Test
    fun sessionIsClippedToPeriod() {
        val dayStart = 1_700_006_400_000L
        val stats = WorkSessionStats.summarize(
            sessions = listOf(session(dayStart - 60 * 60_000L, dayStart + 30 * 60_000L)),
            periodStart = dayStart,
            periodEnd = dayStart + 86_400_000L,
            now = dayStart + 86_400_000L
        )
        assertEquals(1, stats.sessions)
        assertEquals(30.0, stats.scanningMinutes, 0.001)
    }

    @Test
    fun sessionsOutsidePeriodAreIgnored() {
        val dayStart = 1_700_006_400_000L
        val stats = WorkSessionStats.summarize(
            sessions = listOf(
                session(dayStart - 3_600_000L, dayStart - 1_800_000L),
                session(dayStart - 3_600_000L, dayStart + 60_000L)
            ),
            periodStart = dayStart,
            periodEnd = dayStart + 86_400_000L,
            now = dayStart + 86_400_000L
        )
        // Solo la segunda se superpone 1 minuto con el período.
        assertEquals(1, stats.sessions)
        assertEquals(1.0, stats.scanningMinutes, 0.001)
    }

    @Test
    fun restoredZeroDurationSessionIsCountedWithoutMinutes() {
        val start = 1_700_000_000_000L
        val stats = WorkSessionStats.summarize(
            sessions = listOf(session(start, start)),
            periodStart = start - 1_000L,
            periodEnd = start + 86_400_000L,
            now = start + 3_600_000L
        )
        assertEquals(1, stats.sessions)
        assertEquals(0.0, stats.scanningMinutes, 0.0)
        assertEquals(0, stats.openSessions)
    }

    @Test
    fun invalidPeriodReturnsEmpty() {
        val stats = WorkSessionStats.summarize(
            sessions = listOf(session(1_000L, 2_000L)),
            periodStart = 5_000L,
            periodEnd = 1_000L
        )
        assertEquals(0, stats.sessions)
        assertEquals(0.0, stats.scanningMinutes, 0.0)
    }
}
