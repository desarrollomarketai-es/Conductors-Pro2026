package com.example

import com.example.data.model.DailyShiftSummary
import com.example.data.model.DriverConfig
import com.example.data.model.TripRecord
import com.example.domain.FinancialGoalManager
import org.junit.Assert.assertEquals
import org.junit.Test

class FinancialGoalManagerNetTest {
    @Test
    fun dailyGoalProgressUsesShiftNetNotGross() {
        val now = System.currentTimeMillis()
        val progress = FinancialGoalManager.calculateProgress(
            config = DriverConfig(dailyIncomeGoal = 100_000.0),
            dailyShifts = listOf(
                DailyShiftSummary(
                    dateEpochMillis = now,
                    totalEarnings = 100_000.0,
                    fuelExpense = 20_000.0,
                    totalTrips = 5
                )
            ),
            trips = emptyList()
        )
        assertEquals(80_000.0, progress.currentEarnings, 0.0)
    }

    @Test
    fun detailedTripsUseCollectedFareLessAllRecordedCosts() {
        val now = System.currentTimeMillis()
        val progress = FinancialGoalManager.calculateProgress(
            config = DriverConfig(dailyIncomeGoal = 100_000.0),
            dailyShifts = listOf(
                DailyShiftSummary(dateEpochMillis = now, totalEarnings = 100_000.0, fuelExpense = 10_000.0, totalTrips = 1)
            ),
            trips = listOf(
                TripRecord(
                    id = 1,
                    timestamp = now,
                    state = "FINALIZADO",
                    grossFare = 100_000.0,
                    actualCollectedFare = 100_000.0,
                    totalCost = 40_000.0,
                    netProfit = 60_000.0
                )
            )
        )
        assertEquals(60_000.0, progress.currentEarnings, 0.0)
    }
    @Test
    fun detailedTripNetAlsoIncludesShiftBonuses() {
        val now = System.currentTimeMillis()
        val progress = FinancialGoalManager.calculateProgress(
            config = DriverConfig(dailyIncomeGoal = 100_000.0),
            dailyShifts = listOf(
                DailyShiftSummary(dateEpochMillis = now, totalEarnings = 100_000.0, bonusEarnings = 5_000.0, fuelExpense = 10_000.0, totalTrips = 1)
            ),
            trips = listOf(
                TripRecord(
                    id = 2,
                    timestamp = now,
                    state = "FINALIZADO",
                    actualCollectedFare = 100_000.0,
                    totalCost = 40_000.0,
                    netProfit = 60_000.0
                )
            )
        )
        assertEquals(65_000.0, progress.currentEarnings, 0.0)
    }

}
