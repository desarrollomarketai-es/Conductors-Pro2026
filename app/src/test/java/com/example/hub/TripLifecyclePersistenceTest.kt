package com.example.hub

import com.example.data.model.TripRecord
import com.example.data.repository.TripIntegrity
import com.example.hub.engine.OfferDeduplicator
import com.example.hub.model.CaptureMethod
import com.example.hub.model.HubOffer
import com.example.hub.model.HubPlatform
import com.example.hub.model.OfferState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pruebas JVM de las reglas de identidad del ciclo de vida de un viaje.
 * No acceden a Room: validan que detectar, aceptar, rechazar y finalizar
 * reutilicen el mismo `id` y conserven el bruto ofrecido.
 */
class TripLifecyclePersistenceTest {

    private fun detected(id: Long = 0L): TripRecord = TripRecord(
        id = id,
        timestamp = 1_000_000L,
        platform = "Uber",
        grossFare = 4500.0,
        distanceKm = 4.5,
        durationMinutes = 12.0,
        origin = "Palermo",
        destination = "Retiro",
        wasAccepted = false,
        offerId = "offer-1",
        hubOfferId = "offer-1",
        offerState = "MOSTRADA",
        captureMethod = "ACCESSIBILITY",
        state = "MOSTRADA"
    )

    @Test
    fun testDetectAcceptFinishKeepOneRecordIdentity() {
        val now = 1_000_000L

        // Simula la inserción de la oferta detectada: id real = 42.
        val stored = TripIntegrity.detectedOffer(detected(), null, now).copy(id = 42L)

        // El mismo texto de pantalla llega otra vez: no debe crear otra fila.
        val reDetected = TripIntegrity.detectedOffer(detected(), stored, now + 500)
        assertEquals(42L, reDetected.id)

        val accepted = TripIntegrity.accepted(reDetected, now + 1_000)
        assertEquals(42L, accepted.id)
        assertTrue(accepted.wasAccepted)
        assertEquals("ACTIVO", accepted.offerState)
        assertEquals(4500.0, accepted.grossFare, 0.0)

        val finished = TripIntegrity.mirrored(
            trip = accepted.copy(
                actualCollectedFare = 5000.0,
                fareDifference = 500.0,
                state = "FINALIZADA",
                offerState = "FINALIZADA"
            ),
            hubTripId = "offer-1",
            existingId = accepted.id,
            now = now + 2_000
        )
        assertEquals(42L, finished.id)
        assertEquals("offer-1", finished.hubOfferId)
        // El bruto ofrecido nunca se reemplaza por el importe cobrado.
        assertEquals(4500.0, finished.grossFare, 0.0)
        assertEquals(5000.0, finished.actualCollectedFare!!, 0.0)
        assertEquals(500.0, finished.fareDifference!!, 0.0)
    }

    @Test
    fun testRedetectionDoesNotDegradeAnActiveTrip() {
        val active = detected(id = 7L).copy(
            wasAccepted = true,
            acceptedFare = 4500.0,
            offerState = "EN_VIAJE",
            state = "EN_VIAJE"
        )

        val again = TripIntegrity.detectedOffer(detected(), active, 1_000_500L)

        assertEquals(7L, again.id)
        assertTrue(again.wasAccepted)
        assertEquals("EN_VIAJE", again.offerState)
        assertEquals("EN_CURSO", again.state)
        assertEquals(4500.0, again.grossFare, 0.0)
    }

    @Test
    fun testRejectUpdatesTheSameRecordWithoutTouchingGrossFare() {
        val stored = detected(id = 9L)

        val rejected = TripIntegrity.rejected(stored, 1_001_000L)

        assertEquals(9L, rejected.id)
        assertEquals("NO_ASIGNADA", rejected.offerState)
        assertEquals("NO_ASIGNADA", rejected.state)
        assertFalse(rejected.wasAccepted)
        assertEquals(4500.0, rejected.grossFare, 0.0)
    }

    @Test
    fun testDelayedAcceptanceDoesNotResurrectAFinishedTrip() {
        val finished = detected(id = 11L).copy(
            wasAccepted = true,
            acceptedFare = 4500.0,
            actualCollectedFare = 5000.0,
            fareDifference = 500.0,
            offerState = "FINALIZADA",
            state = "FINALIZADA"
        )

        val after = TripIntegrity.inProgress(finished, 1_002_000L)

        // La fila finalizada no se degrada ni se duplica (misma instancia = sin cambio).
        assertTrue(after === finished)
        assertEquals("FINALIZADA", after.state)
        assertEquals(5000.0, after.actualCollectedFare!!, 0.0)
    }

    @Test
    fun lateDuplicateWindowRejectionCannotDowngradeAcceptedOffer() {
        val detected = detected(id = 42L)
        val accepted = TripIntegrity.accepted(detected, 1_001_000L)
        val afterLateReject = TripIntegrity.rejected(accepted, 1_002_000L)

        assertEquals(42L, afterLateReject.id)
        assertTrue(afterLateReject.wasAccepted)
        assertEquals("ACTIVO", afterLateReject.state)
        assertEquals("ACTIVO", afterLateReject.offerState)
        assertEquals(accepted.acceptedFare, afterLateReject.acceptedFare, 0.0)
    }

    @Test
    fun testRestartSeedBlocksTheOfferAlreadyPersisted() {
        val now = System.currentTimeMillis()
        val persisted = HubOffer(
            id = "offer-1",
            platform = HubPlatform.UBER,
            grossFare = 4500.0,
            distanceKm = 4.5,
            durationMinutes = 12.0,
            origin = "Palermo",
            destination = "Retiro",
            detectedAt = now,
            captureMethod = CaptureMethod.ACCESSIBILITY,
            state = OfferState.DETECTADA
        )

        val dedup = OfferDeduplicator()
        dedup.seed(listOf(persisted), now)

        assertTrue(dedup.isDuplicateOffer(persisted.copy(), now + 1_000))
        assertFalse(dedup.isDuplicateOffer(persisted.copy(grossFare = 5_000.0), now + 1_000))
    }
    @Test
    fun acceptedHistorySurvivesCancellationAndNotAssignedTransitions() {
        val accepted = TripIntegrity.accepted(detected(), 1_001_000L)
        val cancelled = com.example.hub.engine.TripLifecycle.apply(
            accepted, OfferState.CANCELADA, now = 1_002_000L
        )
        val notAssigned = com.example.hub.engine.TripLifecycle.apply(
            accepted, OfferState.NO_ASIGNADA, now = 1_003_000L
        )

        assertTrue(cancelled.wasAccepted)
        assertTrue(notAssigned.wasAccepted)
        assertEquals(accepted.grossFare, cancelled.acceptedFare, 0.0)
        assertEquals(accepted.grossFare, notAssigned.acceptedFare, 0.0)
    }

}
