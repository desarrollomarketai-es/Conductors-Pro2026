package com.example.hub

import com.example.data.model.TripRecord
import com.example.data.repository.TripIntegrity
import com.example.hub.engine.TripLifecycle
import com.example.hub.engine.TripStateManager
import com.example.hub.model.OfferState
import com.example.domain.analytics.sumConfirmedCollectedFares
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Reglas del ciclo de vida posterior a la migración 13→14:
 * aceptar no es asignar, asignar no es finalizar y solo FINALIZADA cuenta como
 * realizado. Todo es JVM puro: no toca Room.
 */
class TripLifecycleRulesTest {

    private fun offered(state: String = "MOSTRADA") = TripRecord(
        id = 7L,
        timestamp = 1_000_000L,
        platform = "Uber",
        grossFare = 5000.0,
        distanceKm = 6.0,
        durationMinutes = 18.0,
        offerId = "offer-7",
        hubOfferId = "offer-7",
        offerState = state,
        state = state
    )

    @Test
    fun acceptingKeepsOfferedFareAndDoesNotFinalize() {
        val accepted = TripLifecycle.apply(
            trip = offered(),
            toState = OfferState.ACTIVO,
            now = 2_000_000L
        )

        assertEquals("ACTIVO", accepted.state)
        assertTrue(accepted.wasAccepted)
        assertEquals(5000.0, accepted.grossFare, 0.0)
        assertNull(accepted.actualCollectedFare)
        assertEquals(0L, accepted.finalizedAt)
        assertFalse(TripLifecycle.countsAsCompleted(accepted.state))
        assertTrue(TripLifecycle.countsAsAccepted(accepted.state))
    }

    @Test
    fun startingThenFinalizingSetsMilestonesAndKeepsGrossFare() {
        val accepted = TripLifecycle.apply(offered(), OfferState.ACTIVO, now = 2_000L)
        assertEquals(2_000L, accepted.assignedAt)
        val inProgress = TripLifecycle.apply(accepted, OfferState.EN_CURSO, now = 3_000L)
        assertEquals(2_000L, inProgress.assignedAt)
        assertEquals(0L, inProgress.finalizedAt)

        val finished = TripLifecycle.apply(
            trip = inProgress,
            toState = OfferState.FINALIZADO,
            now = 4_000L,
            collectedFare = 5200.0
        )

        assertEquals("FINALIZADO", finished.state)
        assertEquals(4_000L, finished.finalizedAt)
        assertEquals(5000.0, finished.grossFare, 0.0)
        assertEquals(5200.0, finished.actualCollectedFare!!, 0.0)
        assertEquals(200.0, finished.fareDifference!!, 0.0)
        assertTrue(TripLifecycle.countsAsCompleted(finished.state))
    }

    @Test
    fun notAssignedDoesNotCountAsCompleted() {
        val accepted = TripLifecycle.apply(offered(), OfferState.ACTIVO, now = 2_000L)
        val notAssigned = TripLifecycle.apply(accepted, OfferState.NO_ASIGNADA, now = 3_000L)

        assertEquals("NO_ASIGNADA", notAssigned.state)
        assertEquals(3_000L, notAssigned.notAssignedAt)
        assertFalse(TripLifecycle.countsAsCompleted(notAssigned.state))
    }

    @Test
    fun stateManagerRejectsIncompleteTransitionsAndAllowsCorrection() {
        assertFalse(TripStateManager.canTransition(OfferState.DETECTADA, OfferState.FINALIZADO))
        assertTrue(TripStateManager.canTransition(OfferState.ACTIVO, OfferState.EN_CURSO))
        assertTrue(TripStateManager.canTransition(OfferState.EN_CURSO, OfferState.FINALIZADO))
        assertEquals(
            OfferState.NO_ASIGNADA,
            TripStateManager.correct(OfferState.FINALIZADO, OfferState.NO_ASIGNADA)
        )
    }

    @Test
    fun manualTripRespectsChosenStateAndDoesNotAssumeFinalized() {
        val manual = TripIntegrity.manualTrip(
            offered(state = "ACEPTADA").copy(isManual = true, actualCollectedFare = null),
            now = 5_000L
        )

        assertEquals("ACTIVO", manual.state)
        assertFalse(manual.needsReview)
        assertEquals(0L, manual.finalizedAt)
        assertEquals(5_000.0, manual.actualCollectedFare!!, 0.0)
    }

    @Test
    fun legacyAcceptWritesStateInsteadOfFinalizing() {
        val accepted = TripIntegrity.accepted(offered(), now = 6_000L)
        assertEquals("ACTIVO", accepted.state)
        assertEquals("ACTIVO", accepted.offerState)
        assertEquals(5000.0, accepted.grossFare, 0.0)
        assertFalse(TripLifecycle.countsAsCompleted(accepted.state))
    }

    // ---------------------------------------------------------------------
    // Mini HUB: el viaje activo no se pierde aunque lleguen muchas ofertas.
    // ---------------------------------------------------------------------

    private fun offer(id: Long, timestamp: Long, state: String = "MOSTRADA") = TripRecord(
        id = id,
        timestamp = timestamp,
        platform = "Uber",
        grossFare = 3000.0,
        distanceKm = 4.0,
        durationMinutes = 12.0,
        offerId = "offer-$id",
        hubOfferId = "offer-$id",
        offerState = state,
        state = state,
        stateUpdatedAt = timestamp
    )

    @Test
    fun activeTripSurvivesManyNewerOffers() {
        val active = offer(1, 1_000L, "EN_VIAJE")
        val newerOffers = (2L..60L).map { offer(it, 1_000L + it * 10L) }

        val selected = TripLifecycle.selectActiveTrip(listOf(active) + newerOffers)

        assertEquals(1L, selected?.id)
        assertEquals("EN_VIAJE", selected?.state)
        assertEquals(1, TripLifecycle.activeTrips(listOf(active) + newerOffers).size)
    }

    @Test
    fun acceptedTripIsActiveEvenIfItNeverStarted() {
        val accepted = offer(9, 5_000L, "ACEPTADA")
        val newer = (10L..30L).map { offer(it, 6_000L + it) }

        val selected = TripLifecycle.selectActiveTrip(newer + accepted)

        assertEquals(9L, selected?.id)
        assertTrue(TripLifecycle.isActive(accepted.state))
        assertFalse(TripLifecycle.countsAsCompleted(accepted.state))
    }

    @Test
    fun completedOrRejectedTripsAreNotActive() {
        val finished = offer(1, 1_000L, "FINALIZADA")
        val rejected = offer(2, 2_000L, "RECHAZADA")
        val missing = offer(3, 3_000L, "DESAPARECIDA")

        assertNull(TripLifecycle.selectActiveTrip(listOf(finished, rejected, missing)))
        assertTrue(TripLifecycle.activeTrips(listOf(finished, rejected, missing)).isEmpty())
    }

    @Test
    fun mostRecentlyUpdatedActiveTripIsSelected() {
        val older = offer(1, 1_000L, "ACEPTADA").copy(stateUpdatedAt = 1_000L)
        val newer = offer(2, 2_000L, "EN_VIAJE").copy(stateUpdatedAt = 9_000L)

        assertEquals(2L, TripLifecycle.selectActiveTrip(listOf(older, newer))?.id)
    }

    @Test
    fun quickFinishWithoutCollectedFareKeepsItUnknown() {
        val accepted = TripLifecycle.apply(offer(4, 1_000L, "ACEPTADA"), OfferState.ACTIVO, now = 2_000L)
        val finished = TripLifecycle.apply(
            trip = accepted,
            toState = OfferState.FINALIZADO,
            now = 3_000L,
            collectedFare = null,
            note = "Finalizado desde Mini HUB"
        )

        assertEquals("FINALIZADO", finished.state)
        assertTrue(TripLifecycle.countsAsCompleted(finished.state))
        assertNull(finished.actualCollectedFare)
        assertNull(finished.fareDifference)
        assertEquals(3000.0, finished.grossFare, 0.0)
        assertEquals(3_000L, finished.finalizedAt)
    }

    @Test
    fun vehicleCostRevenueCountsOnlyDriverConfirmedCollections() {
        assertEquals(5_200.0, sumConfirmedCollectedFares(listOf(5_200.0, null, -10.0)), 0.0)
        assertEquals(0.0, sumConfirmedCollectedFares(listOf(null, null)), 0.0)
    }

    @Test
    fun discountedPassengerPaymentCreatesExpectedPlatformCompensation() {
        val trip = offered().copy(grossFare = 3000.0)
        val finished = TripLifecycle.applyCollectedFare(trip, 1000.0, now = 8_000L)

        assertEquals(1000.0, finished.actualCollectedFare!!, 0.0)
        assertEquals(-2000.0, finished.fareDifference!!, 0.0)
        assertEquals(0.0, finished.platformCompensationReceived, 0.0)
        assertEquals("PENDING", finished.platformCompensationStatus)
    }

    @Test
    fun higherPassengerPaymentRemainsTipAndDoesNotCreateCompensation() {
        val finished = TripLifecycle.applyCollectedFare(
            offered().copy(grossFare = 3000.0),
            3500.0,
            now = 9_000L
        )

        assertEquals(500.0, finished.fareDifference!!, 0.0)
        assertEquals("NONE", finished.platformCompensationStatus)
        assertEquals(0.0, finished.platformCompensationReceived, 0.0)
    }


    @Test
    fun platformCompensationCanBeRecordedPartiallyOrFully() {
        val trip = TripLifecycle.applyCollectedFare(
            offered().copy(grossFare = 3000.0),
            1000.0,
            now = 10_000L
        )
        val partial = TripLifecycle.applyPlatformCompensation(trip, 1000.0, now = 11_000L)
        assertEquals(1000.0, partial.platformCompensationReceived, 0.0)
        assertEquals("PARTIAL", partial.platformCompensationStatus)

        val paid = TripLifecycle.applyPlatformCompensation(trip, 2000.0, now = 12_000L)
        assertEquals(2000.0, paid.platformCompensationReceived, 0.0)
        assertEquals("PAID", paid.platformCompensationStatus)
    }

    @Test
    fun driverCanConfirmThatExpectedCompensationWasNotPaid() {
        val trip = TripLifecycle.applyCollectedFare(
            offered().copy(grossFare = 3000.0),
            1000.0,
            now = 13_000L
        )
        val reviewed = TripLifecycle.applyPlatformCompensation(
            trip,
            amountReceived = 0.0,
            now = 14_000L,
            confirmedNotPaid = true
        )
        assertEquals(0.0, reviewed.platformCompensationReceived, 0.0)
        assertEquals("NOT_PAID", reviewed.platformCompensationStatus)
    }

}
