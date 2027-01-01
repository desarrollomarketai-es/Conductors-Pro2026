package com.example

import com.example.data.model.TripRecord
import com.example.data.repository.TripIntegrity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripIntegrityTest {

    @Test
    fun `detected offer conserva el importe bruto y no se vuelve manual`() {
        val offer = TripRecord(
            id = 0,
            platform = "Uber",
            grossFare = 5_000.0,
            actualCollectedFare = 4_500.0,
            fareDifference = -500.0
        )

        val stored = TripIntegrity.detectedOffer(offer, existing = null, now = 100L)

        assertEquals(5_000.0, stored.grossFare, 0.0)
        assertFalse(stored.isManual)
        assertEquals("DETECTADA", stored.offerState)
        assertEquals(100L, stored.updatedAt)
        // El bruto no se reemplaza por el cobrado.
        assertEquals(5_000.0, stored.grossFare, 0.0)
    }

    @Test
    fun `detected offer reutiliza la fila existente para no duplicar`() {
        val offer = TripRecord(platform = "DiDi", grossFare = 1_000.0)
        val storedOffer = TripRecord(id = 42L, platform = "DiDi", grossFare = 1_000.0)

        val stored = TripIntegrity.detectedOffer(offer, existing = storedOffer, now = 1L)

        assertEquals(42L, stored.id)
    }

    @Test
    fun `redetectar una oferta aceptada no borra el viaje ni el cobro`() {
        val accepted = TripRecord(
            id = 42L,
            platform = "DiDi",
            grossFare = 1_000.0,
            timestamp = 10L,
            wasAccepted = true,
            acceptedFare = 1_000.0,
            actualCollectedFare = 1_100.0,
            fareDifference = 100.0,
            offerState = "FINALIZADA"
        )
        val redetected = TripRecord(
            platform = "DiDi",
            grossFare = 1_000.0,
            timestamp = 999L,
            wasAccepted = false
        )

        val stored = TripIntegrity.detectedOffer(redetected, existing = accepted, now = 2L)

        assertEquals(42L, stored.id)
        assertTrue(stored.wasAccepted)
        assertEquals(1_000.0, stored.acceptedFare, 0.0)
        assertEquals(1_100.0, stored.actualCollectedFare!!, 0.0)
        assertEquals(100.0, stored.fareDifference!!, 0.0)
        assertEquals(10L, stored.timestamp)
        assertEquals("FINALIZADA", stored.offerState)
    }

    @Test
    fun `viaje manual queda aceptado manual y conserva el bruto`() {
        val manual = TripRecord(platform = "Cabify", grossFare = 2_000.0)

        val stored = TripIntegrity.manualTrip(manual, now = 200L)

        assertTrue(stored.wasAccepted)
        assertTrue(stored.isManual)
        assertEquals("MANUAL", stored.manualSource)
        assertEquals(2_000.0, stored.grossFare, 0.0)
        assertEquals(2_000.0, stored.acceptedFare, 0.0)
        // El formulario pide la tarifa cobrada: queda registrada aparte, sin tocar el bruto.
        assertEquals(2_000.0, stored.actualCollectedFare!!, 0.0)
        assertEquals(0.0, stored.fareDifference!!, 0.0)
        assertEquals("FINALIZADO", stored.offerState)
    }

    @Test
    fun `aceptar no confirma el cobro ni inventa fareDifference`() {
        val offer = TripRecord(platform = "Uber", grossFare = 3_000.0)

        val accepted = TripIntegrity.accepted(offer, now = 300L)

        assertTrue(accepted.wasAccepted)
        assertEquals(3_000.0, accepted.acceptedFare, 0.0)
        assertNull(accepted.actualCollectedFare)
        assertNull(accepted.fareDifference)
    }

    @Test
    fun `desmarcar aceptado conserva el importe aceptado`() {
        val accepted = TripRecord(
            platform = "Uber",
            grossFare = 3_000.0,
            wasAccepted = true,
            acceptedFare = 3_000.0,
            offerState = "ACEPTADA"
        )

        val reverted = TripIntegrity.setAccepted(accepted, wasAccepted = false, now = 400L)

        assertFalse(reverted.wasAccepted)
        assertEquals(3_000.0, reverted.acceptedFare, 0.0)
        assertEquals("DETECTADA", reverted.offerState)
        assertNull(reverted.actualCollectedFare)
    }

    @Test
    fun `solo el cobro confirmado calcula fareDifference`() {
        val accepted = TripRecord(
            platform = "Uber",
            grossFare = 3_000.0,
            wasAccepted = true,
            acceptedFare = 3_000.0
        )

        val confirmed = TripIntegrity.collectedFare(accepted, 3_500.0, now = 500L)

        assertEquals(3_000.0, confirmed.grossFare, 0.0)
        assertEquals(3_500.0, confirmed.actualCollectedFare!!, 0.0)
        assertEquals(500.0, confirmed.fareDifference!!, 0.0)
    }

    @Test
    fun `espejo del HUB reutiliza la fila y guarda su identidad`() {
        val trip = TripRecord(platform = "DiDi", grossFare = 1_200.0, hubOfferId = "hub-1")

        val mirrored = TripIntegrity.mirrored(
            trip = trip,
            hubTripId = "hub-1",
            existingId = 7L,
            now = 600L
        )

        assertEquals(7L, mirrored.id)
        assertEquals("hub-1", mirrored.hubOfferId)
        assertEquals(600L, mirrored.syncedAt)
    }

    @Test
    fun `huella normaliza mayusculas y espacios pero distingue destinos`() {
        val a = TripRecord(
            platform = "  UBER ",
            grossFare = 1500.0,
            origin = "Av.  Corrientes",
            destination = "Palermo"
        )
        val b = a.copy(platform = "uber", origin = "av. corrientes")
        val c = a.copy(destination = "Recoleta")

        assertEquals(TripIntegrity.fingerprintOf(a), TripIntegrity.fingerprintOf(b))
        assertTrue(TripIntegrity.fingerprintOf(a) != TripIntegrity.fingerprintOf(c))
        assertTrue(TripIntegrity.fingerprintOf(a).startsWith("uber|1500.00|"))
    }

    @Test
    fun `las tres plataformas base conservan su nombre`() {
        listOf("Uber", "DiDi", "Cabify").forEach { platform ->
            val trip = TripRecord(platform = platform, grossFare = 100.0)
            assertEquals(platform, TripIntegrity.manualTrip(trip, now = 1L).platform)
        }
    }

    @Test
    fun `aceptar y avanzar actualizan stateUpdatedAt para ordenar el Mini HUB`() {
        val offer = TripRecord(
            platform = "Uber",
            grossFare = 1_000.0,
            state = "DETECTADA",
            stateUpdatedAt = 10L
        )
        val accepted = TripIntegrity.accepted(offer, now = 200L)
        assertEquals(200L, accepted.stateUpdatedAt)

        val inProgress = TripIntegrity.inProgress(accepted, now = 300L)
        assertEquals(300L, inProgress.stateUpdatedAt)

        val rejectedOffer = TripRecord(
            platform = "DiDi",
            grossFare = 500.0,
            state = "DETECTADA",
            offerState = "DETECTADA"
        )
        val notAssigned = TripIntegrity.rejected(rejectedOffer, now = 400L)
        assertEquals(400L, notAssigned.stateUpdatedAt)
        assertEquals("NO_ASIGNADA", notAssigned.state)
        assertEquals("NO_ASIGNADA", notAssigned.offerState)
        assertEquals(400L, notAssigned.notAssignedAt)

        assertEquals(
            500L,
            TripIntegrity.setAccepted(rejectedOffer, wasAccepted = false, now = 500L).stateUpdatedAt
        )
    }
}
