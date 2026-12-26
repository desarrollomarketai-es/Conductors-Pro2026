package com.example.hub

import com.example.data.model.DailyShiftSummary
import com.example.data.model.TripRecord
import com.example.domain.analytics.countsAsCompletedTrip
import com.example.hub.engine.TripLifecycle
import com.example.ui.screens.combineSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pruebas unitarias para la ETAPA 3 (Estadísticas, Cierres de Jornada y Rentabilidad):
 * - Verificación rigurosa de que solo los viajes finalizados (FINALIZADA / countsAsCompletedTrip)
 *   cuentan como realizados e ingresos efectivamente cobrados.
 * - Comprobación de que viajes aceptados, iniciados, rechazados o cancelados NUNCA suman
 *   como ingresos realizados.
 * - Validación de la combinación de fuentes sin doble conteo entre cierres diarios y viajes del HUB.
 * - Cálculo correcto de la rentabilidad neta (ingresos - combustible/gastos).
 */
class Stage3StatisticsAndShiftTest {

    private fun testTrip(
        id: Long,
        platform: String = "Uber",
        state: String = "FINALIZADA",
        grossFare: Double = 5000.0,
        actualCollected: Double? = 5000.0,
        timestamp: Long = 1_700_000_000_000L,
        distanceKm: Double = 8.0
    ) = TripRecord(
        id = id,
        timestamp = timestamp,
        platform = platform,
        grossFare = grossFare,
        actualCollectedFare = actualCollected,
        distanceKm = distanceKm,
        durationMinutes = 15.0,
        state = state,
        wasAccepted = TripLifecycle.countsAsAccepted(state)
    )

    @Test
    fun onlyCompletedTripsCountAsRealizedEarnings() {
        val completedTrip = testTrip(1L, state = "FINALIZADA", grossFare = 6000.0, actualCollected = 5800.0)
        val acceptedTrip = testTrip(2L, state = "ACEPTADA", grossFare = 4000.0, actualCollected = null)
        val startedTrip = testTrip(3L, state = "EN_VIAJE", grossFare = 4500.0, actualCollected = null)
        val cancelledTrip = testTrip(4L, state = "CANCELADA", grossFare = 3000.0, actualCollected = null)
        val rejectedTrip = testTrip(5L, state = "RECHAZADA", grossFare = 3500.0, actualCollected = null)

        val trips = listOf(completedTrip, acceptedTrip, startedTrip, cancelledTrip, rejectedTrip)

        // Solo el viaje finalizado debe cumplir countsAsCompletedTrip
        assertTrue(completedTrip.countsAsCompletedTrip())
        assertFalse(acceptedTrip.countsAsCompletedTrip())
        assertFalse(startedTrip.countsAsCompletedTrip())
        assertFalse(cancelledTrip.countsAsCompletedTrip())
        assertFalse(rejectedTrip.countsAsCompletedTrip())

        val completedOnly = trips.filter { it.countsAsCompletedTrip() }
        assertEquals(1, completedOnly.size)
        assertEquals(6000.0, completedOnly.first().grossFare, 0.01)
    }

    @Test
    fun combineSources_avoidsDoubleCountingBetweenShiftsAndHub() {
        val epochDay = 1_700_000_000_000L

        // Cierre diario cargado para ese día
        val shift = DailyShiftSummary(
            id = 1L,
            dateEpochMillis = epochDay,
            dateFormatted = "14/12/2026",
            totalEarnings = 15000.0,
            totalKm = 30.0,
            fuelExpense = 2000.0,
            totalTrips = 5,
            uberEarnings = 15000.0,
            uberKm = 30.0,
            uberTrips = 5
        )

        // Viaje finalizado en el HUB el mismo día
        val hubTrip = testTrip(10L, platform = "Uber", state = "FINALIZADA", grossFare = 3000.0, actualCollected = 3000.0, timestamp = epochDay, distanceKm = 5.0)

        val combined = combineSources(listOf(shift), listOf(hubTrip))

        // Como el día tiene cierre cargado, manda el cierre y los viajes del HUB de ese día no se suman de nuevo
        assertEquals(15000.0, combined.totalEarnings, 0.01)
        assertEquals(5, combined.totalTrips)
        assertEquals(30.0, combined.totalKm, 0.01)
    }

    @Test
    fun netProfitCalculation_subtractsFuelAndExpensesCorrectly() {
        val shift = DailyShiftSummary(
            id = 2L,
            dateEpochMillis = 1_700_000_000_000L,
            dateFormatted = "14/12/2026",
            totalEarnings = 20000.0,
            fuelExpense = 3500.0,
            bonusEarnings = 1000.0,
            totalTrips = 8,
            totalKm = 50.0
        )

        val totals = combineSources(listOf(shift), emptyList())

        // Net profit = (totalEarnings + bonus) - fuelExpense = (20000 + 1000) - 3500 = 17500
        assertEquals(20000.0, totals.totalEarnings, 0.01)
        assertEquals(3500.0, totals.totalFuel, 0.01)
        assertEquals(1000.0, totals.totalBonus, 0.01)
        assertEquals(17500.0, totals.netProfit, 0.01)
    }
}
