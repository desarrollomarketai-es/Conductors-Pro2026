package com.example

import com.example.data.model.DriverConfig
import com.example.data.model.DailyShiftSummary
import com.example.data.model.TripRecord
import com.example.domain.PacingStatus
import com.example.domain.StrategyEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StrategyEngineGrossNetSeparationTest {
    @Test
    fun dailyPlanUsesNetGoalAndPlannedHoursNotGrossOfferThreshold() {
        val config = DriverConfig(
            dailyIncomeGoal = 100_000.0,
            plannedDailyHours = 5,
            targetHourlyRate = 90_000.0
        )
        val blueprint = StrategyEngine.calculateDailyBlueprint(config, emptyList(), emptyList())

        assertEquals(5.0, blueprint.estimatedActiveHoursNeeded, 0.0)
        assertEquals(20_000.0, blueprint.targetHourlyRate, 0.0)
    }

    @Test
    fun alternateOfferEvaluatorUsesGrossFareInsteadOfNetProfit() {
        val config = DriverConfig(targetHourlyRate = 20_000.0)
        val offer = TripRecord(
            platform = "Uber",
            grossFare = 12_000.0,
            durationMinutes = 30.0,
            profitPerHour = 100.0,
            netProfit = 50.0
        )

        val result = StrategyEngine.evaluateOfferAgainstGoal(offer, config)
        assertEquals(PacingStatus.AHEAD_OF_SCHEDULE, result.status)
        assertTrue(result.badgeText.contains("24"))
    }
    @Test
    fun dailyPlanUsesShiftNetInsteadOfGrossShiftEarningsWhenTripDetailsAreAbsent() {
        val now = System.currentTimeMillis()
        val config = DriverConfig(dailyIncomeGoal = 100_000.0, plannedDailyHours = 5)
        val shift = DailyShiftSummary(
            dateEpochMillis = now,
            totalEarnings = 100_000.0,
            fuelExpense = 20_000.0,
            hoursWorked = 4.0,
            totalTrips = 6
        )

        val blueprint = StrategyEngine.calculateDailyBlueprint(config, emptyList(), listOf(shift))
        assertEquals(80_000.0, blueprint.earnedToday, 0.0)
        assertEquals(20_000.0, blueprint.currentPacePerHour, 0.0)
    }

}
