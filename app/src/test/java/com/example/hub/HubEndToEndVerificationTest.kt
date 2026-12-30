package com.example.hub

import com.example.hub.detector.AgentObservation
import com.example.hub.detector.CabifyAgent
import com.example.hub.detector.CaptureDispatcher
import com.example.hub.detector.DiDiAgent
import com.example.hub.detector.UberAgent
import com.example.hub.engine.OfferDeduplicator
import com.example.hub.engine.OfferValidator
import com.example.hub.engine.TripStateManager
import com.example.data.model.TripRecord
import com.example.domain.analytics.StatsEngine
import com.example.hub.model.CaptureMethod
import com.example.hub.model.DetectorEvent
import com.example.hub.model.HubOffer
import com.example.hub.model.HubPlatform
import com.example.hub.model.OfferState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HubEndToEndVerificationTest {

    @Test
    fun testEachAgentDetectsOnlyItsOwnPlatform() {
        val didi = DiDiAgent()
        val uber = UberAgent()
        val cabify = CabifyAgent()

        val didiText = "DiDi Express\n$ 3.800\n4 min (1.2 km)\n10 min (4.0 km)\nAceptar"
        val uberText = "UberX\n$ 4.500\n5 min (1.5 km)\n12 min (4.5 km)\nToca para aceptar"
        val cabifyText = "Cabify Plus\n$ 5.200\n8 min · 3.4 km\nAceptar"

        val didiObs = didi.observeText(didiText, "com.didiglobal.driver", CaptureMethod.ACCESSIBILITY)
        assertTrue(didiObs is AgentObservation.OfferObserved)
        assertEquals(HubPlatform.DIDI, (didiObs as AgentObservation.OfferObserved).platform)
        assertNull(uber.observeText(didiText, "com.didiglobal.driver", CaptureMethod.ACCESSIBILITY))

        val uberObs = uber.observeText(uberText, "com.ubercab.driver", CaptureMethod.ACCESSIBILITY)
        assertTrue(uberObs is AgentObservation.OfferObserved)
        assertEquals(HubPlatform.UBER, (uberObs as AgentObservation.OfferObserved).platform)
        assertNull(cabify.observeText(uberText, "com.ubercab.driver", CaptureMethod.ACCESSIBILITY))

        val cabifyObs = cabify.observeText(cabifyText, "com.cabify.driver", CaptureMethod.OCR)
        assertTrue(cabifyObs is AgentObservation.OfferObserved)
        assertEquals(HubPlatform.CABIFY, (cabifyObs as AgentObservation.OfferObserved).platform)
        assertNull(didi.observeText(cabifyText, "com.cabify.driver", CaptureMethod.OCR))
    }

    @Test
    fun acceptanceClickCarriesTheVisibleOfferIdentity() {
        val observation = CaptureDispatcher.detectAcceptanceClick(
            sourcePackage = "com.ubercab.driver",
            clickedText = "Aceptar",
            clickedDescription = "",
            offerRef = "uber-offer-visible-17"
        )
        assertNotNull(observation)
        assertEquals(HubPlatform.UBER, observation?.platform)
        assertEquals("uber-offer-visible-17", observation?.offerRef)
    }

    @Test
    fun testCaptureDispatcherRoutesAndDeduplicatesAcrossSources() {
        val uberText = "UberX\n$ 4.500\n5 min (1.5 km)\n12 min (4.5 km)\nPalermo\nRetiro\nToca para aceptar"
        val obsA11y = CaptureDispatcher.dispatch(uberText, "com.ubercab.driver", CaptureMethod.ACCESSIBILITY)
            as? AgentObservation.OfferObserved
        val obsOcr = CaptureDispatcher.dispatch(uberText, "com.ubercab.driver", CaptureMethod.OCR)
            as? AgentObservation.OfferObserved

        assertNotNull(obsA11y)
        assertNotNull(obsOcr)

        val offer1 = OfferValidator.validate(
            DetectorEvent.OfferDetected(
                platform = obsA11y!!.platform,
                rawText = "",
                sourcePackage = "com.ubercab.driver",
                captureMethod = obsA11y.captureMethod,
                grossFare = obsA11y.grossFare,
                distanceKm = obsA11y.distanceKm,
                durationMinutes = obsA11y.durationMinutes,
                origin = obsA11y.origin,
                destination = obsA11y.destination
            )
        )!!
        val offer2 = OfferValidator.validate(
            DetectorEvent.OfferDetected(
                platform = obsOcr!!.platform,
                rawText = "",
                sourcePackage = "com.ubercab.driver",
                captureMethod = obsOcr.captureMethod,
                grossFare = obsOcr.grossFare,
                distanceKm = obsOcr.distanceKm,
                durationMinutes = obsOcr.durationMinutes,
                origin = obsOcr.origin,
                destination = obsOcr.destination
            )
        )!!

        val dedup = OfferDeduplicator()
        val now = System.currentTimeMillis()
        assertFalse(dedup.isDuplicateOffer(offer1, now))
        // Misma oferta llegada por OCR segundos después -> bloqueada como duplicado
        assertTrue(dedup.isDuplicateOffer(offer2, now + 500L))
    }

    @Test
    fun testStateTransitionsAndRejectionRules() {
        assertEquals(OfferState.ACTIVO, TripStateManager.transition(OfferState.DETECTADA, OfferState.ACTIVO))
        assertEquals(OfferState.EN_CURSO, TripStateManager.transition(OfferState.ACTIVO, OfferState.EN_CURSO))
        assertEquals(OfferState.FINALIZADO, TripStateManager.transition(OfferState.EN_CURSO, OfferState.FINALIZADO))
        // Un callback tardío de rechazo nunca debe degradar una oferta ya aceptada.
        assertEquals(OfferState.ACTIVO, TripStateManager.transition(OfferState.ACTIVO, OfferState.RECHAZADA))
        // Una oferta rechazada o finalizada no puede volver a aceptarse ni pasar a EN_CURSO
        assertEquals(OfferState.RECHAZADA, TripStateManager.transition(OfferState.RECHAZADA, OfferState.ACTIVO))
        assertEquals(OfferState.FINALIZADO, TripStateManager.transition(OfferState.FINALIZADO, OfferState.EN_CURSO))
    }

    @Test
    fun hubAcceptedDetectedOfferStillCountsInOfferStatistics() {
        val acceptedFromHub = TripRecord(
            platform = "Uber",
            grossFare = 4500.0,
            offerId = "uber-offer-17",
            hubOfferId = "uber-offer-17",
            state = OfferState.ACTIVO.name,
            offerState = OfferState.ACTIVO.name,
            wasAccepted = true,
            isManual = true
        )

        val stats = StatsEngine.compute(listOf(acceptedFromHub))

        assertEquals(1, stats.offers)
        assertEquals(1, stats.accepted)
        assertEquals(1, stats.assignedPending)
        assertEquals(4500.0, stats.earnings.estimatedPending, 0.01)
    }

    @Test
    fun testIncompleteAndInvalidObservationsAreHandledSafely() {
        val invalidFare = DetectorEvent.OfferDetected(
            platform = HubPlatform.UBER,
            rawText = "",
            sourcePackage = "com.ubercab.driver",
            captureMethod = CaptureMethod.ACCESSIBILITY,
            grossFare = -100.0,
            distanceKm = 3.0,
            durationMinutes = 10.0,
            origin = "Palermo",
            destination = "Retiro"
        )
        assertNull(OfferValidator.validate(invalidFare))

        val partialValid = invalidFare.copy(grossFare = 3900.0, distanceKm = null, destination = "  ")
        val validated = OfferValidator.validate(partialValid)
        assertNotNull(validated)
        assertEquals(3900.0, validated!!.grossFare, 0.01)
        assertNull(validated.distanceKm)
        assertNull(validated.destination)
    }

    @Test
    fun testSimultaneousPlatformOffersDoNotDropDifferentPlatforms() {
        val didiText = "DiDi Express\n$ 3.800\n4 min (1.2 km)\n10 min (4.0 km)\nAceptar"
        val uberText = "UberX\n$ 4.500\n5 min (1.5 km)\n12 min (4.5 km)\nToca para aceptar"
        val cabifyText = "Cabify Plus\n$ 5.200\n8 min · 3.4 km\nAceptar"

        val obs1 = CaptureDispatcher.dispatch(didiText, "com.didiglobal.driver", CaptureMethod.ACCESSIBILITY)
        val obs2 = CaptureDispatcher.dispatch(uberText, "com.ubercab.driver", CaptureMethod.ACCESSIBILITY)
        val obs3 = CaptureDispatcher.dispatch(cabifyText, "com.cabify.driver", CaptureMethod.OCR)

        assertTrue(obs1 is AgentObservation.OfferObserved && obs1.platform == HubPlatform.DIDI)
        assertTrue(obs2 is AgentObservation.OfferObserved && obs2.platform == HubPlatform.UBER)
        assertTrue(obs3 is AgentObservation.OfferObserved && obs3.platform == HubPlatform.CABIFY)
    }
}
