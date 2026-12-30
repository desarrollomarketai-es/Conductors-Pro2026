package com.example.hub

import com.example.hub.detector.hubPlatformForPackage
import com.example.hub.engine.OfferDeduplicator
import com.example.hub.model.CaptureMethod
import com.example.hub.model.HubOffer
import com.example.hub.model.HubPlatform
import com.example.hub.model.OfferState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Las ofertas rechazadas o expiradas conservan su firma tras reinicios y no
 * vuelven a mostrarse por el mero paso del tiempo.
 */
class OfferDeduplicatorSeedTest {

    private val t0 = 1_000_000L

    private fun offer(
        id: String,
        state: OfferState,
        detectedAt: Long = t0
    ): HubOffer = HubOffer(
        id = id,
        platform = HubPlatform.UBER,
        grossFare = 4_500.0,
        distanceKm = 3.0,
        durationMinutes = 9.0,
        origin = "Palermo",
        destination = "Retiro",
        detectedAt = detectedAt,
        captureMethod = CaptureMethod.ACCESSIBILITY,
        state = state
    )

    @Test
    fun `sembrar una oferta rechazada evita que reaparezca`() {
        val rejected = offer("rejected-1", OfferState.RECHAZADA)
        val deduplicator = OfferDeduplicator(rejectionWindowMs = 60_000L)

        deduplicator.seed(listOf(rejected), now = t0 + 10_000L)

        assertTrue(deduplicator.isDuplicateOffer(offer("rejected-2", OfferState.DETECTADA), now = t0 + 11_000L))
    }

    @Test
    fun `un rechazo no deja de bloquear la oferta por el paso del tiempo`() {
        val rejected = offer("rejected-1", OfferState.RECHAZADA)
        val deduplicator = OfferDeduplicator(rejectionWindowMs = 60_000L)

        deduplicator.seed(listOf(rejected), now = t0 + 10_000L)

        assertTrue(
            deduplicator.isDuplicateOffer(
                offer("rejected-2", OfferState.DETECTADA),
                now = t0 + 86_400_000L
            )
        )
    }

    @Test
    fun `indriver se clasifica como InDrive y no como DiDi`() {
        assertEquals(HubPlatform.INDRIVE, hubPlatformForPackage("sinet.startup.indriver"))
        assertEquals(HubPlatform.DIDI, hubPlatformForPackage("com.didiglobal.driver"))
        assertEquals(HubPlatform.INDRIVE, HubPlatform.fromString("InDrive"))
    }
}
