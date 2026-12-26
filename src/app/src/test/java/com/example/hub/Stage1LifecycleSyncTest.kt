package com.example.hub

import com.example.data.model.DriverConfig
import com.example.data.model.TripRecord
import com.example.data.repository.TripIntegrity
import com.example.domain.analytics.countsAsCompletedTrip
import com.example.hub.engine.TripLifecycle
import com.example.hub.engine.TripStateManager
import com.example.hub.model.OfferState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pruebas de Etapa 1:
 * - Reconciliación de banderas Multi-App / HUB con Room al finalizar, cancelar o marcar NO ASIGNADO.
 * - Transiciones operativas del Mini-HUB (confirmar asignación, NO ASIGNADO, corrección de estado, múltiples activos).
 * - Detección y resolución de posibles duplicados manuales vs automáticos.
 */
class Stage1LifecycleSyncTest {

    private fun trip(
        id: Long,
        platform: String = "Uber",
        state: String = "ACEPTADA",
        grossFare: Double = 4500.0,
        timestamp: Long = 1_000_000L,
        stateUpdatedAt: Long = timestamp,
        isManual: Boolean = false
    ) = TripRecord(
        id = id,
        timestamp = timestamp,
        platform = platform,
        grossFare = grossFare,
        distanceKm = 5.0,
        durationMinutes = 14.0,
        offerId = if (isManual) "" else "offer-$id",
        hubOfferId = if (isManual) "" else "offer-$id",
        offerState = state,
        state = state,
        wasAccepted = TripLifecycle.countsAsAccepted(state),
        isManual = isManual,
        stateUpdatedAt = stateUpdatedAt
    )

    @Test
    fun reconcileClearsMultiAppIndicatorsWhenNoActiveTripRemains() {
        val staleConfig = DriverConfig(
            isTripInProgress = true,
            activeTripPlatform = "Uber",
            activeTripFare = 4500.0,
            activeTripStartTime = 1_000_000L,
            activeTripDestination = "Palermo"
        )

        val reconciled = TripLifecycle.reconcileMultiAppConfig(staleConfig, activeTrip = null)

        assertFalse(reconciled.isTripInProgress)
        assertEquals("", reconciled.activeTripPlatform)
        assertEquals(0.0, reconciled.activeTripFare, 0.0)
        assertEquals(0L, reconciled.activeTripStartTime)
        assertEquals("", reconciled.activeTripDestination)
    }

    @Test
    fun reconcileKeepsRemainingActiveTripMetadataWhenAnotherTripFinishes() {
        val config = DriverConfig(
            isTripInProgress = true,
            activeTripPlatform = "Uber",
            activeTripFare = 3000.0,
            activeTripStartTime = 1_000L,
            activeTripDestination = "Centro"
        )
        val remaining = trip(
            id = 20L,
            platform = "DiDi",
            state = "EN_VIAJE",
            grossFare = 6200.0,
            timestamp = 2_000L
        ).copy(destination = "Belgrano")

        val reconciled = TripLifecycle.reconcileMultiAppConfig(config, activeTrip = remaining)

        assertTrue(reconciled.isTripInProgress)
        assertEquals("DiDi", reconciled.activeTripPlatform)
        assertEquals(6200.0, reconciled.activeTripFare, 0.0)
        assertEquals(1_000L, reconciled.activeTripStartTime)
        assertEquals("Belgrano", reconciled.activeTripDestination)
    }

    @Test
    fun reconcileDoesNotForceBlockWhenMultiAppModeWasOff() {
        val config = DriverConfig(isTripInProgress = false)
        val active = trip(id = 30L, state = "ACEPTADA")

        val reconciled = TripLifecycle.reconcileMultiAppConfig(config, activeTrip = active)

        assertFalse(reconciled.isTripInProgress)
        assertEquals(config, reconciled)
    }

    @Test
    fun multipleActiveTripsLeaveOnlyRemainingWhenOneMovesToNotAssignedOrCancelled() {
        val uber = trip(id = 1L, platform = "Uber", state = "ACEPTADA", stateUpdatedAt = 5_000L)
        val didi = trip(id = 2L, platform = "DiDi", state = "EN_VIAJE", stateUpdatedAt = 4_000L)

        val initialActive = TripLifecycle.activeTrips(listOf(uber, didi))
        assertEquals(listOf(2L, 1L), initialActive.map { it.id })

        val uberNotAssigned = TripLifecycle.apply(uber, OfferState.NO_ASIGNADA, now = 6_000L)
        val afterNotAssigned = TripLifecycle.activeTrips(listOf(uberNotAssigned, didi))
        assertEquals(listOf(2L), afterNotAssigned.map { it.id })
        assertEquals("NO_ASIGNADA", uberNotAssigned.state)
        assertTrue(uberNotAssigned.wasAccepted)
        assertFalse(TripLifecycle.countsAsCompleted(uberNotAssigned.state))

        val didiCancelled = TripLifecycle.apply(didi, OfferState.CANCELADA, now = 7_000L)
        assertTrue(TripLifecycle.activeTrips(listOf(uberNotAssigned, didiCancelled)).isEmpty())
    }

    @Test
    fun confirmAssignmentAndStateCorrectionFollowLifecycleRules() {
        val accepted = trip(id = 5L, state = "ACEPTADA", timestamp = 1_000L)
        assertTrue(TripStateManager.canTransition(OfferState.ACTIVO, OfferState.EN_CURSO))
        assertTrue(TripStateManager.canTransition(OfferState.ACTIVO, OfferState.NO_ASIGNADA))
        assertTrue(TripStateManager.canTransition(OfferState.EN_CURSO, OfferState.NO_ASIGNADA))

        val assigned = TripLifecycle.apply(accepted, OfferState.ACTIVO, now = 2_000L)
        assertEquals("ACTIVO", assigned.state)
        assertEquals(2_000L, assigned.assignedAt)
        assertEquals(0L, assigned.finalizedAt)
        assertFalse(TripLifecycle.countsAsCompleted(assigned.state))

        // Corrección explícita desde Mini HUB: EN_CURSO -> ACTIVO
        val started = TripLifecycle.apply(assigned, OfferState.EN_CURSO, now = 3_000L)
        val correctedState = TripStateManager.correct(OfferState.EN_CURSO, OfferState.ACTIVO)
        val corrected = TripLifecycle.apply(
            started,
            correctedState,
            now = 4_000L,
            source = TripLifecycle.SOURCE_CORRECCION
        )
        assertEquals("ACTIVO", corrected.state)
        assertTrue(TripLifecycle.isActive(corrected.state))
    }

    @Test
    fun detectsPossibleManualDuplicateAndExcludesFromStatsUntilConfirmedDistinct() {
        val autoDetected = trip(
            id = 100L,
            platform = "Uber",
            state = "FINALIZADA",
            grossFare = 5_000.0,
            timestamp = 10_000_000L,
            isManual = false
        )
        val manualNear = trip(
            id = 101L,
            platform = "uber",
            state = "FINALIZADA",
            grossFare = 5_200.0,
            timestamp = 10_000_000L + 10 * 60_000L,
            isManual = true
        ).copy(
            matchedTripId = autoDetected.id,
            needsReview = true,
            manualMatchConfirmed = false,
            actualCollectedFare = 5_200.0
        )

        assertTrue(TripIntegrity.isPossibleManualDuplicate(manualNear, autoDetected))
        assertTrue(TripLifecycle.isUnresolvedManualDuplicate(manualNear))
        // Mientras no se resuelva, no se suma en estadísticas confirmadas.
        assertFalse(manualNear.countsAsCompletedTrip())

        val confirmedDistinct = TripIntegrity.confirmDistinctManualTrip(manualNear, now = 11_000_000L)
        assertFalse(TripLifecycle.isUnresolvedManualDuplicate(confirmedDistinct))
        assertTrue(confirmedDistinct.manualMatchConfirmed)
        assertFalse(confirmedDistinct.needsReview)
        assertEquals(autoDetected.id, confirmedDistinct.matchedTripId)
        assertTrue(confirmedDistinct.countsAsCompletedTrip())
    }

    @Test
    fun ignoresManualDuplicateCandidatesOutsideTimePlatformOrFareWindow() {
        val manual = trip(
            id = 200L,
            platform = "InDrive",
            state = "FINALIZADA",
            grossFare = 4_000.0,
            timestamp = 10_000_000L,
            isManual = true
        )
        val sameGroupAlias = trip(
            id = 201L,
            platform = "aRemo",
            state = "ACEPTADA",
            grossFare = 4_200.0,
            timestamp = 10_000_000L + 15 * 60_000L,
            isManual = false
        )
        val anotherManual = sameGroupAlias.copy(id = 202L, isManual = true)
        val differentPlatform = sameGroupAlias.copy(id = 203L, platform = "DiDi")
        val tooOld = sameGroupAlias.copy(id = 204L, timestamp = 10_000_000L - 65 * 60_000L)
        val fareMismatch = sameGroupAlias.copy(id = 205L, grossFare = 6_000.0)

        assertTrue(TripIntegrity.isPossibleManualDuplicate(manual, sameGroupAlias))
        assertFalse(TripIntegrity.isPossibleManualDuplicate(manual, anotherManual))
        assertFalse(TripIntegrity.isPossibleManualDuplicate(manual, differentPlatform))
        assertFalse(TripIntegrity.isPossibleManualDuplicate(manual, tooOld))
        assertFalse(TripIntegrity.isPossibleManualDuplicate(manual, fareMismatch))
    }
}
