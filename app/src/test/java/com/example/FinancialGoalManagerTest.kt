package com.example

import com.example.data.model.DailyShiftSummary
import com.example.data.model.DriverConfig
import com.example.data.model.TripRecord
import com.example.domain.FinancialGoalManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class FinancialGoalManagerTest {

    @Test
    fun testDailyGoalProgressCalculation() {
        val config = DriverConfig(
            financialGoalEnabled = true,
            goalPeriod = "DAILY",
            dailyIncomeGoal = 50000.0,
            weeklyIncomeGoal = 300000.0
        )

        val todayMillis = System.currentTimeMillis()
        val shifts = listOf(
            DailyShiftSummary(
                id = 1,
                dateEpochMillis = todayMillis,
                dateFormatted = "05/09/2026",
                totalEarnings = 35000.0,
                totalKm = 120.0,
                deadKm = 20.0,
                totalTrips = 7
            )
        )

        val progress = FinancialGoalManager.calculateProgress(
            config = config,
            dailyShifts = shifts,
            trips = emptyList()
        )

        assertEquals("DAILY", progress.period)
        assertEquals(50000.0, progress.targetAmount, 0.01)
        assertEquals(35000.0, progress.currentEarnings, 0.01)
        assertEquals(15000.0, progress.remainingAmount, 0.01)
        assertEquals(70.0, progress.progressPercent, 0.01)
        assertEquals(0.70f, progress.progressFraction, 0.01f)
        assertFalse(progress.isCompleted)
        assertEquals(7, progress.tripsCount)
        assertEquals(5000.0, progress.averagePerTrip, 0.01)
        assertEquals(3, progress.estimatedTripsRemaining) // 15000 / 5000 = 3 trips remaining
    }

    @Test
    fun testGoalCompletedAndSurplus() {
        val config = DriverConfig(
            financialGoalEnabled = true,
            goalPeriod = "DAILY",
            dailyIncomeGoal = 40000.0
        )

        val todayMillis = System.currentTimeMillis()
        val shifts = listOf(
            DailyShiftSummary(
                id = 1,
                dateEpochMillis = todayMillis,
                dateFormatted = "05/09/2026",
                totalEarnings = 46000.0,
                totalTrips = 10
            )
        )

        val progress = FinancialGoalManager.calculateProgress(
            config = config,
            dailyShifts = shifts,
            trips = emptyList()
        )

        assertTrue(progress.isCompleted)
        assertEquals(0.0, progress.remainingAmount, 0.01)
        assertEquals(6000.0, progress.surplusAmount, 0.01)
        assertEquals(115.0, progress.progressPercent, 0.01)
        assertEquals(1.0f, progress.progressFraction, 0.01f)
        assertEquals(0, progress.estimatedTripsRemaining)
    }

    @Test
    fun testWeeklyGoalProgress() {
        val config = DriverConfig(
            financialGoalEnabled = true,
            goalPeriod = "WEEKLY",
            dailyIncomeGoal = 40000.0,
            weeklyIncomeGoal = 250000.0
        )

        val cal = Calendar.getInstance().apply {
            firstDayOfWeek = Calendar.MONDAY
            set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
            set(Calendar.HOUR_OF_DAY, 10)
        }

        val shifts = listOf(
            DailyShiftSummary(
                id = 1,
                dateEpochMillis = cal.timeInMillis,
                dateFormatted = "Lunes",
                totalEarnings = 50000.0,
                totalTrips = 10
            ),
            DailyShiftSummary(
                id = 2,
                dateEpochMillis = cal.timeInMillis + (24 * 3600 * 1000),
                dateFormatted = "Martes",
                totalEarnings = 60000.0,
                totalTrips = 12
            )
        )

        val progress = FinancialGoalManager.calculateProgress(
            config = config,
            dailyShifts = shifts,
            trips = emptyList(),
            overridePeriod = "WEEKLY"
        )

        assertEquals("WEEKLY", progress.period)
        assertEquals(250000.0, progress.targetAmount, 0.01)
        assertEquals(110000.0, progress.currentEarnings, 0.01)
        assertEquals(140000.0, progress.remainingAmount, 0.01)
        assertEquals(44.0, progress.progressPercent, 0.01)
        assertFalse(progress.isCompleted)
    }

    @Test
    fun testUnfinalizedTripsExcludedAndTripsGoalCalculated() {
        val now = System.currentTimeMillis()
        val config = DriverConfig(
            financialGoalEnabled = true,
            goalPeriod = "DAILY",
            dailyIncomeGoal = 30000.0,
            dailyTripsGoal = 4
        )

        val trips = listOf(
            TripRecord(
                id = 1,
                platform = "UBER",
                grossFare = 8000.0,
                actualCollectedFare = 9500.0,
                state = "FINALIZADA",
                wasAccepted = true,
                timestamp = now - 60_000L
            ),
            TripRecord(
                id = 2,
                platform = "DIDI",
                grossFare = 7000.0,
                netProfit = 7000.0,
                state = "FINALIZADA",
                wasAccepted = true,
                timestamp = now - 30_000L
            ),
            // Aceptado / En viaje / Rechazada: NO deben contar
            TripRecord(
                id = 3,
                platform = "UBER",
                grossFare = 25000.0,
                state = "ACEPTADA",
                wasAccepted = true,
                timestamp = now - 20_000L
            ),
            TripRecord(
                id = 4,
                platform = "CABIFY",
                grossFare = 12000.0,
                state = "EN_VIAJE",
                wasAccepted = true,
                timestamp = now - 10_000L
            ),
            TripRecord(
                id = 5,
                platform = "DIDI",
                grossFare = 9000.0,
                state = "RECHAZADA",
                wasAccepted = false,
                timestamp = now - 5_000L
            )
        )

        val progress = FinancialGoalManager.calculateProgress(
            config = config,
            dailyShifts = emptyList(),
            trips = trips
        )

        assertEquals(16500.0, progress.currentEarnings, 0.01)
        assertEquals(2, progress.tripsCount)
        assertEquals(4, progress.targetTrips)
        assertEquals(2, progress.tripsRemaining)
        assertEquals(50.0, progress.tripsProgressPercent, 0.01)
        assertFalse(progress.isTripsCompleted)
        assertFalse(progress.isCompleted)
    }
}
