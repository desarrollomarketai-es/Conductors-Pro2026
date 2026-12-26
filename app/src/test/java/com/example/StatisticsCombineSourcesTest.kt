package com.example

import com.example.data.model.DailyShiftSummary
import com.example.data.model.TripRecord
import com.example.ui.screens.combineSources
import com.example.domain.analytics.countsAsCompletedTrip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/**
 * Reglas de unión cierre diario ↔ viajes del HUB.
 *
 * El cierre real manda para ese día (no se duplican los viajes ya incluidos).
 * Un gasto rápido no puede descartar los viajes anteriores del mismo día.
 */
class StatisticsCombineSourcesTest {

    private val dayStart: Long = Calendar.getInstance().apply {
        set(Calendar.YEAR, 2026)
        set(Calendar.MONTH, Calendar.JANUARY)
        set(Calendar.DAY_OF_MONTH, 15)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private val midday = dayStart + 12 * 60 * 60 * 1000L

    private fun completedTrip(fare: Double): TripRecord = TripRecord(
        timestamp = midday,
        platform = "Uber",
        grossFare = fare,
        state = "FINALIZADA"
    )

    @Test
    fun `un cierre real del dia manda y no se suman otra vez los viajes del HUB`() {
        val shift = DailyShiftSummary(
            dateEpochMillis = dayStart,
            totalEarnings = 5_000.0,
            totalTrips = 3,
            fuelExpense = 500.0
        )

        val totals = combineSources(listOf(shift), listOf(completedTrip(2_000.0)))

        assertEquals(5_000.0, totals.totalEarnings, 0.0)
        assertEquals(3, totals.totalTrips)
        assertEquals(500.0, totals.totalFuel, 0.0)
        assertEquals(4_500.0, totals.netProfit, 0.0)
    }

    @Test
    fun `un gasto rapido sin ingresos suma el gasto y conserva los viajes del dia`() {
        val quickExpense = DailyShiftSummary(
            dateEpochMillis = dayStart,
            fuelExpense = 500.0
        )

        val totals = combineSources(listOf(quickExpense), listOf(completedTrip(2_000.0)))

        assertEquals(2_000.0, totals.totalEarnings, 0.0)
        assertEquals(1, totals.totalTrips)
        assertEquals(500.0, totals.totalFuel, 0.0)
        assertEquals(1_500.0, totals.netProfit, 0.0)
    }

    @Test
    fun `un dia sin cierre usa solo los viajes del HUB`() {
        val totals = combineSources(emptyList(), listOf(completedTrip(2_000.0)))

        assertEquals(2_000.0, totals.totalEarnings, 0.0)
        assertEquals(1, totals.totalTrips)
        assertEquals(0.0, totals.totalFuel, 0.0)
    }

    @Test
    fun `un manual vinculado sin confirmar no cuenta como realizado`() {
        val duplicate = TripRecord(
            state = "FINALIZADA",
            isManual = true,
            needsReview = true,
            matchedTripId = 7L,
            manualMatchConfirmed = false
        )

        assertFalse(duplicate.countsAsCompletedTrip())
    }

    @Test
    fun `un manual confirmado o un viaje automatico si cuenta`() {
        val confirmed = TripRecord(
            state = "FINALIZADA",
            isManual = true,
            needsReview = true,
            matchedTripId = 7L,
            manualMatchConfirmed = true
        )
        val automatic = TripRecord(state = "FINALIZADA")

        assertTrue(confirmed.countsAsCompletedTrip())
        assertTrue(automatic.countsAsCompletedTrip())
    }
}
