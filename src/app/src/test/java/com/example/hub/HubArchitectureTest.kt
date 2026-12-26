package com.example.hub

import com.example.hub.detector.AgentObservation
import com.example.hub.detector.CabifyAgent
import com.example.hub.detector.CaptureDispatcher
import com.example.hub.detector.DiDiAgent
import com.example.hub.detector.UberAgent
import com.example.hub.engine.OfferDeduplicator
import com.example.hub.engine.OfferValidator
import com.example.hub.engine.TripStateManager
import com.example.hub.model.CaptureMethod
import com.example.hub.model.DetectorEvent
import com.example.hub.model.HubOffer
import com.example.hub.model.HubPlatform
import com.example.hub.model.HubTrip
import com.example.hub.model.OfferState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HubArchitectureTest {

    @Test
    fun testUberDiDiCabifyAgentsAndDispatcher() {
        val uber = UberAgent()
        val didi = DiDiAgent()
        val cabify = CabifyAgent()

        assertTrue(uber.matchesPackage("com.ubercab.driver"))
        assertTrue(didi.matchesPackage("com.didiglobal.driver"))
        assertTrue(cabify.matchesPackage("com.cabify.driver"))
        assertTrue(CaptureDispatcher.isSupportedDriverPackage("com.ubercab.driver"))
        assertTrue(CaptureDispatcher.isSupportedDriverPackage("com.didiglobal.driver"))
        assertTrue(CaptureDispatcher.isSupportedDriverPackage("com.cabify.driver"))

        val uberObs = CaptureDispatcher.dispatch(
            "UberX\n$ 4.500\n5 min (1.5 km)\n12 min (4.5 km)\nToca para aceptar",
            "com.ubercab.driver",
            CaptureMethod.ACCESSIBILITY
        ) as? AgentObservation.OfferObserved
        assertNotNull(uberObs)
        assertEquals(HubPlatform.UBER, uberObs!!.platform)
        assertEquals(4500.0, uberObs.grossFare, 0.01)

        val cabifyObs = CaptureDispatcher.dispatch(
            "Cabify Plus\n$ 5.200\n8 min · 3.4 km\nAceptar",
            "com.cabify.driver",
            CaptureMethod.OCR
        ) as? AgentObservation.OfferObserved
        assertNotNull(cabifyObs)
        assertEquals(HubPlatform.CABIFY, cabifyObs!!.platform)
        assertEquals(5200.0, cabifyObs.grossFare, 0.01)
    }

    @Test
    fun testOfferValidatorRejectsInvalidGrossFareAndPreservesUnknowns() {
        val invalid = DetectorEvent.OfferDetected(
            platform = HubPlatform.DIDI,
            rawText = "",
            sourcePackage = "com.didiglobal.driver",
            captureMethod = CaptureMethod.ACCESSIBILITY,
            grossFare = 0.0,
            distanceKm = null,
            durationMinutes = null,
            origin = null,
            destination = null
        )
        assertNull(OfferValidator.validate(invalid))

        val validWithUnknowns = invalid.copy(grossFare = 3200.0, origin = "Palermo")
        val validated = OfferValidator.validate(validWithUnknowns)
        assertNotNull(validated)
        assertEquals(3200.0, validated!!.grossFare, 0.01)
        assertEquals("Palermo", validated.origin)
        assertNull(validated.destination)
        assertNull(validated.distanceKm)
    }

    @Test
    fun testOfferAndTripDeduplicator() {
        val dedup = OfferDeduplicator()
        val now = System.currentTimeMillis()
        val offer1 = HubOffer(
            platform = HubPlatform.UBER,
            grossFare = 3500.0,
            distanceKm = 4.0,
            durationMinutes = 12.0,
            origin = "Av. Corrientes 1200",
            destination = "Palermo",
            detectedAt = now,
            captureMethod = CaptureMethod.ACCESSIBILITY
        )
        assertFalse(dedup.isDuplicateOffer(offer1, now))
        // Misma oferta exacta -> duplicada
        assertTrue(dedup.isDuplicateOffer(offer1.copy(id = "other"), now + 1000))
        // Misma ruta pero distinto precio (UberX -> Priority) -> NO duplicada
        assertFalse(dedup.isDuplicateOffer(offer1.copy(id = "prio", grossFare = 4200.0), now + 2000))

        val existingTrip = HubTrip(
            offerId = offer1.id,
            platform = HubPlatform.UBER,
            offeredGrossFare = 3500.0,
            acceptedGrossFare = 3500.0,
            acceptedAt = now,
            distanceKm = 4.0,
            durationMinutes = 12.0,
            origin = "Av. Corrientes 1200",
            destination = "Palermo",
            captureMethod = CaptureMethod.MANUAL,
            isManual = true
        )
        assertTrue(
            dedup.isDuplicateTrip(
                HubPlatform.UBER,
                3500.0,
                "Av. Corrientes 1200",
                "Palermo",
                now + 5000,
                listOf(existingTrip)
            )
        )
    }

    @Test
    fun testTripStateMachineTransitions() {
        assertTrue(TripStateManager.canTransition(OfferState.DETECTADA, OfferState.ACTIVO))
        assertTrue(TripStateManager.canTransition(OfferState.ACTIVO, OfferState.EN_CURSO))
        assertTrue(TripStateManager.canTransition(OfferState.EN_CURSO, OfferState.FINALIZADO))
        assertFalse(TripStateManager.canTransition(OfferState.FINALIZADO, OfferState.EN_CURSO))
        assertFalse(TripStateManager.canTransition(OfferState.RECHAZADA, OfferState.ACTIVO))
    }
}
