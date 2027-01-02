package com.example.hub

import com.example.data.model.TripRecord
import com.example.data.repository.TripIntegrity
import com.example.hub.detector.OfferPresenceObservation
import com.example.hub.detector.OfferRejectionDetector
import com.example.hub.detector.RejectionClick
import com.example.hub.detector.RejectionDecision
import com.example.hub.engine.OfferDeduplicator
import com.example.hub.engine.TripStateManager
import com.example.hub.model.CaptureMethod
import com.example.hub.model.HubOffer
import com.example.hub.model.HubPlatform
import com.example.hub.model.OfferState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pruebas JVM del detector común de rechazo X.
 *
 * No dependen de Android: reproducen clics, presencia de pantalla y estados de
 * viaje con tiempos deterministas. La persistencia real se cubre en
 * `TripRejectionPersistenceTest` (instrumentada) y en las pruebas de Etapa 1.
 */
class OfferRejectionDetectorTest {

    private val t0 = 1_000_000L

    private fun uberOffer(id: String = "uber-1"): HubOffer = HubOffer(
        id = id,
        platform = HubPlatform.UBER,
        grossFare = 4500.0,
        distanceKm = 4.5,
        durationMinutes = 12.0,
        origin = "Palermo",
        destination = "Retiro",
        detectedAt = t0,
        captureMethod = CaptureMethod.ACCESSIBILITY,
        state = OfferState.DETECTADA
    )

    private fun assertRejected(
        decision: RejectionDecision,
        platform: HubPlatform,
        offerRef: String?
    ) {
        val rejected = decision as? RejectionDecision.Rejected
        assertNotNull("Se esperaba un rechazo, llegó: $decision", rejected)
        assertEquals(platform, rejected!!.platform)
        assertEquals(offerRef, rejected.offerRef)
    }

    private fun assertIgnored(decision: RejectionDecision) {
        assertTrue("Se esperaba ignorar, llegó: $decision", decision is RejectionDecision.Ignored)
    }

    @Test
    fun activeRefForPlatformNeverFallsBackToAnotherPlatform() {
        val detector = OfferRejectionDetector()
        detector.onOfferShown(HubPlatform.DIDI, "didi-visible", t0)
        assertEquals(null, detector.activeRef(HubPlatform.UBER))
        assertEquals("didi-visible", detector.activeRef(HubPlatform.DIDI))
    }

    @Test
    fun testUberRejectsOnExplicitXClick() {
        val detector = OfferRejectionDetector()
        detector.onOfferShown(HubPlatform.UBER, "uber-1", t0)

        val decision = detector.onRejectionClick(
            RejectionClick(
                packageName = "com.ubercab.driver",
                contentDescription = "Cerrar"
            ),
            now = t0 + 500
        )

        assertRejected(decision, HubPlatform.UBER, "uber-1")
    }

    @Test
    fun testDidiRejectsByTextAndResourceId() {
        val detector = OfferRejectionDetector()

        detector.onOfferShown(HubPlatform.DIDI, "didi-1", t0)
        val byText = detector.onRejectionClick(
            RejectionClick(packageName = "com.didiglobal.driver", text = "Rechazar"),
            now = t0 + 100
        )
        assertRejected(byText, HubPlatform.DIDI, "didi-1")

        detector.onOfferShown(HubPlatform.DIDI, "didi-2", t0 + 200)
        val byResource = detector.onRejectionClick(
            RejectionClick(
                packageName = "com.taxis99.driver",
                viewIdResourceName = "com.taxis99.driver:id/btn_reject"
            ),
            now = t0 + 300
        )
        assertRejected(byResource, HubPlatform.DIDI, "didi-2")
    }

    @Test
    fun testCabifyRejectsByCloseButtonResourceId() {
        val detector = OfferRejectionDetector()
        detector.onOfferShown(HubPlatform.CABIFY, "cabify-1", t0)

        val decision = detector.onRejectionClick(
            RejectionClick(
                packageName = "com.cabify.driver",
                viewIdResourceName = "com.cabify.driver:id/close_button"
            ),
            now = t0 + 100
        )

        assertRejected(decision, HubPlatform.CABIFY, "cabify-1")
    }

    @Test
    fun testSameOfferIsRejectedOnceAndStaysSuppressed() {
        val detector = OfferRejectionDetector()
        val deduplicator = OfferDeduplicator()
        val offer = uberOffer()

        detector.onOfferShown(HubPlatform.UBER, offer.id, t0)
        val first = detector.onRejectionClick(
            RejectionClick(packageName = "com.ubercab.driver", text = "x"),
            now = t0 + 100
        )
        assertRejected(first, HubPlatform.UBER, offer.id)

        // Segundo clic del mismo evento: no se vuelve a rechazar.
        val second = detector.onRejectionClick(
            RejectionClick(packageName = "com.ubercab.driver", text = "x"),
            now = t0 + 200
        )
        assertIgnored(second)

        // La oferta rechazada no debe reaparecer como nueva.
        deduplicator.markRejected(offer, t0 + 100)
        assertTrue(deduplicator.isDuplicateOffer(offer.copy(id = "reintento"), t0 + 200))
        assertFalse(deduplicator.isDuplicateOffer(offer.copy(grossFare = 4_900.0), t0 + 200))
        // La identidad de la oferta rechazada permanece bloqueada sin ventana temporal.
        assertTrue(deduplicator.isDuplicateOffer(offer.copy(id = "otra-vez"), t0 + 100 + 61_000))
    }

    @Test
    fun testNonRejectionClickDoesNotConsumeTheOffer() {
        val detector = OfferRejectionDetector()
        detector.onOfferShown(HubPlatform.UBER, "uber-1", t0)

        // Un toque normal (aceptar, menú, navegación) no es una X.
        assertEquals(
            RejectionDecision.None,
            detector.onRejectionClick(
                RejectionClick(packageName = "com.ubercab.driver", text = "Aceptar"),
                now = t0 + 100
            )
        )

        // La oferta sigue activa y una X real después sí se registra.
        assertRejected(
            detector.onRejectionClick(
                RejectionClick(packageName = "com.ubercab.driver", text = "x"),
                now = t0 + 200
            ),
            HubPlatform.UBER,
            "uber-1"
        )
    }

    @Test
    fun testStaleRejectionClickWithoutOfferIsIgnoredButOtherClicksAreNone() {
        val detector = OfferRejectionDetector()

        // Clic que no es X y sin oferta: no debe cerrar nada.
        assertEquals(
            RejectionDecision.None,
            detector.onRejectionClick(
                RejectionClick(packageName = "com.ubercab.driver", text = "Aceptar"),
                now = t0
            )
        )

        // X real con HUD obsoleto: se informa como ignorado, nunca como rechazo
        // de un viaje (no existe oferta activa que actualizar).
        val stale = detector.onRejectionClick(
            RejectionClick(packageName = "com.ubercab.driver", contentDescription = "Cerrar"),
            now = t0 + 100
        )
        assertIgnored(stale)
        assertEquals("sin oferta activa", (stale as RejectionDecision.Ignored).reason)
    }

    @Test
    fun testClickFromAnotherPlatformDoesNotRejectActiveOffer() {
        val detector = OfferRejectionDetector()
        detector.onOfferShown(HubPlatform.DIDI, "didi-1", t0)

        val decision = detector.onRejectionClick(
            RejectionClick(packageName = "com.ubercab.driver", text = "x"),
            now = t0 + 100
        )

        assertIgnored(decision)
        // La oferta de DiDi sigue activa y puede rechazarse con su propia X.
        assertRejected(
            detector.onRejectionClick(
                RejectionClick(packageName = "com.didiglobal.driver", text = "Rechazar"),
                now = t0 + 200
            ),
            HubPlatform.DIDI,
            "didi-1"
        )
    }

    @Test
    fun testTemporaryDisappearanceIsNotRejection() {
        val detector = OfferRejectionDetector(
            absenceConfirmationMs = 1_200L,
            minAbsenceObservations = 2
        )
        detector.onOfferShown(HubPlatform.UBER, "uber-1", t0)

        assertIgnored(
            detector.onPresence(OfferPresenceObservation(HubPlatform.UBER, true, t0 + 500))
        )
        // Hueco visual breve y reaparición: nunca es rechazo.
        assertIgnored(
            detector.onPresence(OfferPresenceObservation(HubPlatform.UBER, false, t0 + 1_000))
        )
        assertIgnored(
            detector.onPresence(OfferPresenceObservation(HubPlatform.UBER, true, t0 + 1_400))
        )
        assertIgnored(
            detector.onPresence(OfferPresenceObservation(HubPlatform.UBER, false, t0 + 1_800))
        )
        assertIgnored(
            detector.onPresence(OfferPresenceObservation(HubPlatform.UBER, true, t0 + 2_000))
        )
    }

    @Test
    fun testUberSustainedAbsenceConfirmsRejection() {
        val detector = OfferRejectionDetector(
            absenceConfirmationMs = 1_200L,
            minAbsenceObservations = 2
        )
        detector.onOfferShown(HubPlatform.UBER, "uber-1", t0)

        assertIgnored(
            detector.onPresence(OfferPresenceObservation(HubPlatform.UBER, false, t0 + 1_000))
        )
        val confirmed = detector.onPresence(
            OfferPresenceObservation(HubPlatform.UBER, false, t0 + 2_500)
        )

        assertRejected(confirmed, HubPlatform.UBER, "uber-1")
    }

    @Test
    fun testDidiAbsenceIsNotTreatedAsRejection() {
        val detector = OfferRejectionDetector(
            absenceConfirmationMs = 1_200L,
            minAbsenceObservations = 2
        )
        detector.onOfferShown(HubPlatform.DIDI, "didi-1", t0)

        assertIgnored(
            detector.onPresence(OfferPresenceObservation(HubPlatform.DIDI, false, t0 + 1_000))
        )
        // DiDi conserva su adaptador basado en clic explícito.
        assertIgnored(
            detector.onPresence(OfferPresenceObservation(HubPlatform.DIDI, false, t0 + 3_000))
        )
    }

    @Test
    fun testAcceptedOrFinishedTripIsNeverRejectedByLateEvent() {
        val detector = OfferRejectionDetector()

        detector.onOfferShown(HubPlatform.UBER, "uber-1", t0)
        detector.onAccepted(HubPlatform.UBER, t0 + 100)
        assertIgnored(
            detector.onRejectionClick(
                RejectionClick(packageName = "com.ubercab.driver", text = "x"),
                fallbackOfferRef = "uber-1",
                now = t0 + 200
            )
        )
        assertIgnored(
            detector.onPresence(OfferPresenceObservation(HubPlatform.UBER, false, t0 + 3_000))
        )

        detector.onOfferShown(HubPlatform.CABIFY, "cabify-1", t0 + 4_000)
        detector.onFinished(HubPlatform.CABIFY, t0 + 4_100)
        assertIgnored(
            detector.onRejectionClick(
                RejectionClick(packageName = "com.cabify.driver", text = "Rechazar"),
                fallbackOfferRef = "cabify-1",
                now = t0 + 4_200
            )
        )

        // El ciclo de estados del HUB tampoco permite volver a RECHAZADA.
        assertNotEquals(
            OfferState.RECHAZADA,
            TripStateManager.transition(OfferState.EN_CURSO, OfferState.RECHAZADA)
        )
        assertNotEquals(
            OfferState.RECHAZADA,
            TripStateManager.transition(OfferState.FINALIZADO, OfferState.RECHAZADA)
        )
    }

    @Test
    fun acceptingOlderOfferDoesNotClearNewerVisibleOfferOnSamePlatform() {
        val detector = OfferRejectionDetector()
        detector.onOfferShown(HubPlatform.UBER, "uber-newer", t0)

        // Callback tardío de aceptación de la oferta anterior.
        detector.onAccepted(HubPlatform.UBER, t0 + 100, offerRef = "uber-older")

        assertEquals("uber-newer", detector.activeRef(HubPlatform.UBER))
        assertRejected(
            detector.onRejectionClick(
                RejectionClick(packageName = "com.ubercab.driver", text = "x"),
                now = t0 + 200
            ),
            HubPlatform.UBER,
            "uber-newer"
        )
    }

    @Test
    fun testRejectionUpdatesExistingRowAndKeepsOfferReference() {
        val stored = TripRecord(
            id = 42L,
            timestamp = t0,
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

        val rejected = TripIntegrity.rejected(stored, t0 + 100)

        // Misma fila: el id no cambia y no se genera un viaje nuevo.
        assertEquals(42L, rejected.id)
        assertEquals("offer-1", rejected.offerId)
        assertEquals("offer-1", rejected.hubOfferId)
        assertEquals("NO_ASIGNADA", rejected.offerState)
        assertEquals("NO_ASIGNADA", rejected.state)
        assertFalse(rejected.wasAccepted)
        // El bruto ofrecido se conserva; es la clave de la fila en processed_offers.
        assertEquals(4500.0, rejected.grossFare, 0.0)
        assertEquals(TripIntegrity.fingerprintOf(stored), TripIntegrity.fingerprintOf(rejected))

        // El detector entrega exactamente la referencia de la fila existente.
        val detector = OfferRejectionDetector()
        detector.onOfferShown(HubPlatform.UBER, stored.offerId, t0)
        val decision = detector.onRejectionClick(
            RejectionClick(packageName = "com.ubercab.driver", contentDescription = "Close"),
            now = t0 + 200
        )
        assertRejected(decision, HubPlatform.UBER, stored.offerId)
    }
}
