package com.example.hub

import com.example.data.model.TripRecord
import com.example.domain.analytics.StatsEngine
import com.example.domain.analytics.StatsPeriod
import com.example.domain.analytics.TripFilter
import com.example.domain.analytics.countsAsCompletedTrip
import com.example.domain.analytics.filterTrips
import com.example.hub.engine.TripLifecycle
import com.example.hub.engine.TripStateManager
import com.example.hub.model.OfferState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pruebas de Etapa 2:
 * - Compatibilidad de etiquetas ASIGNADO / NO ASIGNADO sobre estado interno ACTIVO / NO_ASIGNADA.
 * - Flujo directo sin confirmaciones intermedias: DETECTADA -> ACTIVO -> NO_ASIGNADA y FINALIZADO.
 * - Exclusión estricta de NO_ASIGNADA, RECHAZADA, EXPIRADA y CANCELADA en StatsEngine.
 * - Filtrado unificado en TripFilter.
 */
class Stage2HubAndStateFlowTest {

    private fun sampleTrip(
        id: Long,
        platform: String = "Uber",
        state: String = OfferState.DETECTADA.name,
        grossFare: Double = 4_800.0,
        actualCollectedFare: Double? = null,
        timestamp: Long = 1_700_000_000_000L
    ) = TripRecord(
        id = id,
        timestamp = timestamp,
        platform = platform,
        grossFare = grossFare,
        actualCollectedFare = actualCollectedFare,
        distanceKm = 6.5,
        durationMinutes = 15.0,
        offerId = "offer-$id",
        hubOfferId = "offer-$id",
        state = state,
        offerState = state,
        wasAccepted = TripLifecycle.countsAsAccepted(state),
        stateUpdatedAt = timestamp
    )

    @Test
    fun assignedAndNotAssignedLabelsNormalizeCleanlyWithoutMigration() {
        assertEquals(OfferState.ACTIVO, OfferState.normalize("ASIGNADO"))
        assertEquals(OfferState.ACTIVO, OfferState.normalize("ASIGNADA"))
        assertEquals(OfferState.ACTIVO, OfferState.normalize("ACTIVO"))
        assertEquals(OfferState.NO_ASIGNADA, OfferState.normalize("NO ASIGNADO"))
        assertEquals(OfferState.NO_ASIGNADA, OfferState.normalize("NO_ASIGNADO"))
        assertEquals(OfferState.NO_ASIGNADA, OfferState.normalize("NO_ASIGNADA"))

        assertTrue(TripLifecycle.isActive("ASIGNADO"))
        assertTrue(TripLifecycle.isActive("ACTIVO"))
        assertFalse(TripLifecycle.isActive("NO_ASIGNADA"))
    }

    @Test
    fun directAcceptToAssignedAndFallbackToNotAssignedWorksWithoutIntermediateSteps() {
        val detected = sampleTrip(id = 1L, state = OfferState.DETECTADA.name, grossFare = 5_200.0)

        assertTrue(TripStateManager.canTransition(OfferState.DETECTADA, OfferState.ACTIVO))
        val assigned = TripLifecycle.apply(
            trip = detected,
            toState = OfferState.ACTIVO,
            now = 2_000L,
            source = TripLifecycle.SOURCE_HUD
        )
        assertEquals(OfferState.ACTIVO.name, assigned.state)
        assertTrue(assigned.wasAccepted)
        assertTrue(assigned.assignedAt > 0L)
        assertFalse(assigned.countsAsCompletedTrip())

        assertTrue(TripStateManager.canTransition(OfferState.ACTIVO, OfferState.NO_ASIGNADA))
        val notAssigned = TripLifecycle.apply(
            trip = assigned,
            toState = OfferState.NO_ASIGNADA,
            now = 3_000L,
            source = TripLifecycle.SOURCE_HUD
        )
        assertEquals(OfferState.NO_ASIGNADA.name, notAssigned.state)
        assertTrue(notAssigned.wasAccepted) // La aceptación histórica no se borra al fallar la asignación.
        assertEquals(3_000L, notAssigned.notAssignedAt)
        assertFalse(notAssigned.countsAsCompletedTrip())
        assertTrue(OfferState.NO_ASIGNADA.isTerminal())
    }

    @Test
    fun directAssignedToFinalizedRecordsRealizedEarnings() {
        val assigned = sampleTrip(id = 2L, state = OfferState.ACTIVO.name, grossFare = 6_100.0)

        assertTrue(TripStateManager.canTransition(OfferState.ACTIVO, OfferState.FINALIZADO))
        val finalized = TripLifecycle.apply(
            trip = assigned,
            toState = OfferState.FINALIZADO,
            now = 4_000L,
            source = TripLifecycle.SOURCE_HUD,
            collectedFare = 6_100.0
        )

        assertEquals(OfferState.FINALIZADO.name, finalized.state)
        assertEquals(6_100.0, finalized.actualCollectedFare ?: 0.0, 0.01)
        assertTrue(finalized.countsAsCompletedTrip())
    }

    @Test
    fun statsEngineExcludesNotAssignedRejectedExpiredCancelledAndAssignedFromCompletedAndRealized() {
        val now = System.currentTimeMillis()
        val trips = listOf(
            sampleTrip(1L, "Uber", OfferState.FINALIZADO.name, 7_000.0, actualCollectedFare = 7_200.0, timestamp = now),
            sampleTrip(2L, "Uber", OfferState.NO_ASIGNADA.name, 9_000.0, actualCollectedFare = null, timestamp = now),
            sampleTrip(3L, "DiDi", OfferState.RECHAZADA.name, 8_000.0, actualCollectedFare = null, timestamp = now),
            sampleTrip(4L, "Cabify", OfferState.EXPIRADA.name, 6_500.0, actualCollectedFare = null, timestamp = now),
            sampleTrip(5L, "Uber", OfferState.CANCELADA.name, 5_500.0, actualCollectedFare = null, timestamp = now),
            sampleTrip(6L, "DiDi", OfferState.ACTIVO.name, 4_500.0, actualCollectedFare = null, timestamp = now)
        )

        val summary = StatsEngine.compute(trips, TripFilter(period = StatsPeriod.ALL_TIME))

        assertEquals(6, summary.offers)
        assertEquals(1, summary.completed)
        assertEquals(0, summary.rejected)
        assertEquals(4, summary.lost) // Las ofertas no asignadas y canceladas no generan ingresos.
        assertEquals(7_200.0, summary.earnings.confirmed, 0.01)
        assertEquals(7_200.0, summary.earnings.realized, 0.01)
        assertEquals(4_500.0, summary.earnings.estimatedPending, 0.01)
    }

    @Test
    fun tripFilterMatchesAssignedAndNotAssignedAliases() {
        val now = System.currentTimeMillis()
        val active = sampleTrip(10L, "Cabify", OfferState.ACTIVO.name, timestamp = now)
        val notAssigned = sampleTrip(11L, "Uber", OfferState.NO_ASIGNADA.name, timestamp = now)
        val rejected = sampleTrip(12L, "DiDi", OfferState.RECHAZADA.name, timestamp = now)

        val assignedFiltered = filterTrips(
            listOf(active, notAssigned, rejected),
            TripFilter(period = StatsPeriod.ALL_TIME, states = setOf("ASIGNADO"))
        )
        assertEquals(listOf(10L), assignedFiltered.map { it.id })

        val notAssignedFiltered = filterTrips(
            listOf(active, notAssigned, rejected),
            TripFilter(period = StatsPeriod.ALL_TIME, states = setOf("NO_ASIGNADO"))
        )
        assertEquals(listOf(11L, 12L), notAssignedFiltered.map { it.id })
    }
}
