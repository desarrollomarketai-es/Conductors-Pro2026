package com.example.hub

import com.example.data.model.TripRecord
import com.example.domain.analytics.StatsEngine
import com.example.hub.detector.AgentObservation
import com.example.hub.engine.OfferDeduplicator
import com.example.hub.engine.TripLifecycle
import com.example.hub.model.AssignmentPhase
import com.example.hub.model.CaptureMethod
import com.example.hub.model.HubOffer
import com.example.hub.model.HubPlatform
import com.example.hub.model.OfferState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecoveryContractAndStatsTest {

    @Test
    fun externalOfferIdPreventsCrossCollisionAndBlocksRepeatsWithoutAddresses() {
        val dedup = OfferDeduplicator(rejectionWindowMs = 60_000L)
        val t0 = 1_000_000L

        val first = HubOffer(
            id = "o1",
            platform = HubPlatform.UBER,
            grossFare = 5000.0,
            distanceKm = 4.0,
            durationMinutes = 12.0,
            origin = "Palermo",
            destination = "Retiro",
            externalOfferId = "ext-A",
            detectedAt = t0,
            captureMethod = CaptureMethod.ACCESSIBILITY
        )
        val distinctSameRoute = first.copy(id = "o2", externalOfferId = "ext-B")
        val sameExtNoAddress = first.copy(id = "o3", origin = "", destination = "", grossFare = 5100.0)

        assertFalse(dedup.isDuplicateOffer(first, t0))
        assertTrue("La misma plataforma, tarifa y ruta se deduplican aunque cambie externalOfferId", dedup.isDuplicateOffer(distinctSameRoute, t0 + 10L))
        assertFalse("Un ID externo repetido no reemplaza la identidad canónica cuando faltan direcciones y cambia la tarifa", dedup.isDuplicateOffer(sameExtNoAddress, t0 + 20L))

        // Rechazo usa stateUpdatedAt al sembrar tras reinicio
        val rejected = first.copy(state = OfferState.RECHAZADA, detectedAt = t0 - 120_000L, stateUpdatedAt = t0)
        dedup.clear()
        dedup.seed(listOf(rejected), now = t0 + 30_000L)
        assertTrue("Rechazo reciente según stateUpdatedAt debe sobrevivir al reinicio", dedup.isDuplicateOffer(first.copy(id = "o4"), now = t0 + 31_000L))
    }

    @Test
    fun assignmentPhaseSeparatesHubAcceptPendingNativeAssignAndInProgress() {
        val acceptedInHub = TripRecord(id = 1L, state = OfferState.ACTIVO.name, stateSource = TripLifecycle.SOURCE_HUD)
        val pendingAssign = TripRecord(id = 2L, state = OfferState.ACTIVO.name, stateSource = TripLifecycle.SOURCE_HUD, needsReview = true)
        val nativeAssigned = TripRecord(id = 3L, state = OfferState.ACTIVO.name, stateSource = TripLifecycle.SOURCE_UBER_NATIVE)
        val inProgress = TripRecord(id = 4L, state = OfferState.EN_CURSO.name, stateSource = TripLifecycle.SOURCE_UBER_NATIVE)

        assertEquals(AssignmentPhase.ACCEPTED_IN_HUB, TripLifecycle.resolveAssignmentPhase(acceptedInHub))
        assertFalse(TripLifecycle.isExternallyAssigned(acceptedInHub))

        assertEquals(AssignmentPhase.PENDING_EXTERNAL_ASSIGNMENT, TripLifecycle.resolveAssignmentPhase(pendingAssign))
        assertFalse(TripLifecycle.isExternallyAssigned(pendingAssign))

        assertEquals(AssignmentPhase.EXTERNALLY_ASSIGNED, TripLifecycle.resolveAssignmentPhase(nativeAssigned))
        assertTrue(TripLifecycle.isExternallyAssigned(nativeAssigned))

        assertEquals(AssignmentPhase.IN_PROGRESS, TripLifecycle.resolveAssignmentPhase(inProgress))
        assertTrue(TripLifecycle.isExternallyAssigned(inProgress))
    }

    @Test
    fun statsEngineDeduplicatesChainedRecordsAndSeparatesExpensesAndNetProfit() {
        val base = StatsEngine.startOfDay(System.currentTimeMillis()) + 60_000L
        val uberDone = TripRecord(
            id = 10L,
            timestamp = base,
            platform = "Uber",
            state = OfferState.FINALIZADO.name,
            grossFare = 5000.0,
            actualCollectedFare = 5200.0,
            totalCost = 1200.0,
            distanceKm = 8.0,
            durationMinutes = 20.0
        )
        val didiNotAssigned = TripRecord(
            id = 11L,
            timestamp = base + 1_000L,
            platform = "DiDi",
            state = OfferState.NO_ASIGNADA.name,
            grossFare = 6500.0,
            totalCost = 900.0
        )
        val cabifyExpired = TripRecord(
            id = 12L,
            timestamp = base + 2_000L,
            platform = "Cabify",
            state = OfferState.EXPIRADA.name,
            grossFare = 4000.0
        )

        val summary = StatsEngine.compute(listOf(uberDone, uberDone, didiNotAssigned, cabifyExpired))
        assertEquals(3, summary.offers)
        assertEquals(1, summary.completed)
        assertEquals(1, summary.notAssigned)
        assertEquals(1, summary.expired)
        assertEquals(5200.0, summary.earnings.confirmed, 0.001)
        assertEquals(1200.0, summary.expenses, 0.001)
        assertEquals(4000.0, summary.netProfit, 0.001)
        assertEquals(1, summary.days.size)
        assertEquals(4000.0, summary.days.first().netProfit, 0.001)
        assertEquals(1, summary.days.first().notAssigned)
    }

    @Test
    fun extensiblePlatformsAreExplicitlyMarkedNonOperational() {
        assertTrue(HubPlatform.UBER.isOperational)
        assertTrue(HubPlatform.DIDI.isOperational)
        assertTrue(HubPlatform.CABIFY.isOperational)
        assertFalse(HubPlatform.INDRIVE.isOperational)
        assertFalse(HubPlatform.AREMO.isOperational)
        assertFalse(HubPlatform.BOLT.isOperational)
        assertEquals(HubPlatform.AREMO, HubPlatform.fromString("aRemo"))
        assertEquals(HubPlatform.BOLT, HubPlatform.fromString("Bolt Driver"))
    }

    @Test
    fun completeAgentObservationContractConstructsAllEvents() {
        val events: List<AgentObservation> = listOf(
            AgentObservation.OfferObserved(HubPlatform.UBER, grossFare = 1000.0, distanceKm = 2.0, durationMinutes = 5.0, origin = "A", destination = "B", captureMethod = CaptureMethod.ACCESSIBILITY),
            AgentObservation.OfferUpdated(HubPlatform.DIDI, grossFare = 1500.0, externalOfferId = "d-1"),
            AgentObservation.OfferExpired(HubPlatform.CABIFY, offerRef = "c-1"),
            AgentObservation.AcceptanceRequested(HubPlatform.UBER, offerRef = "u-1"),
            AgentObservation.AcceptanceConfirmed(HubPlatform.UBER, evidence = "click"),
            AgentObservation.OfferClosed(HubPlatform.DIDI, reason = "dismissed"),
            AgentObservation.TripAssigned(HubPlatform.CABIFY, offerRef = "c-2", evidence = "native"),
            AgentObservation.TripStarted(HubPlatform.UBER, signalUptimeMs = 1000L, evidence = "nav"),
            AgentObservation.TripCompletionObserved(HubPlatform.DIDI, evidence = "done"),
            AgentObservation.CaptureUnavailable(HubPlatform.CABIFY, captureMethod = CaptureMethod.OCR, reason = "permission_denied"),
            AgentObservation.AgentError(HubPlatform.UBER, code = "E_PARSE", message = "unexpected")
        )
        assertEquals(11, events.size)

        val identifiedAcceptance = AgentObservation.AcceptanceConfirmed(
            platform = HubPlatform.UBER,
            evidence = "click:accept",
            offerRef = "uber-offer-42"
        )
        assertEquals("uber-offer-42", identifiedAcceptance.offerRef)

        val identifiedCompletion = AgentObservation.TripCompletionObserved(
            platform = HubPlatform.DIDI,
            evidence = "screen:trip completed",
            offerRef = "didi-offer-17",
            tripId = 917L
        )
        assertEquals("didi-offer-17", identifiedCompletion.offerRef)
        assertEquals(917L, identifiedCompletion.tripId)
    }
}
