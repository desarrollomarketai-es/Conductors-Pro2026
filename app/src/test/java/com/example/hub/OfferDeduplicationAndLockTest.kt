package com.example.hub

import com.example.hub.engine.OfferDeduplicator
import com.example.hub.model.CaptureMethod
import com.example.hub.model.HubOffer
import com.example.hub.model.HubPlatform
import com.example.hub.model.OfferState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfferDeduplicationAndLockTest {

    private val t0 = 2_000_000L

    private fun offer(
        id: String,
        platform: HubPlatform = HubPlatform.UBER,
        fare: Double = 4500.0,
        origin: String? = "Av. Corrientes 1234",
        dest: String? = "Palermo",
        detectedAt: Long = t0
    ) = HubOffer(
        id = id,
        platform = platform,
        grossFare = fare,
        distanceKm = 4.2,
        durationMinutes = 12.0,
        origin = origin,
        destination = dest,
        detectedAt = detectedAt,
        captureMethod = CaptureMethod.ACCESSIBILITY,
        state = OfferState.DETECTADA
    )

    @Test
    fun `scenarios A to K rigorous test suite`() {
        val dedup = OfferDeduplicator()

        val baseOffer = offer(
            id = "id-base",
            platform = HubPlatform.UBER,
            fare = 5000.0,
            origin = "Av. Corrientes 1234",
            dest = "Obelisco"
        )

        // First detection
        assertFalse(dedup.isDuplicateOffer(baseOffer, now = t0))

        // A. Same platform, same origin, same destination, same fare -> DUPLICATE
        val scenarioA = offer(
            id = "id-a",
            platform = HubPlatform.UBER,
            fare = 5000.0,
            origin = "Av. Corrientes 1234",
            dest = "Obelisco",
            detectedAt = t0 + 10L // millisecond difference
        )
        assertTrue("A: Same platform, origin, dest, fare must be duplicate", dedup.isDuplicateOffer(scenarioA, now = t0 + 10L))

        // B. Same route and platform, different fare (higher fare like $6000) -> NEW OFFER
        val scenarioB = offer(
            id = "id-b",
            platform = HubPlatform.UBER,
            fare = 6000.0,
            origin = "Av. Corrientes 1234",
            dest = "Obelisco"
        )
        assertFalse("B: Higher fare must be new offer", dedup.isDuplicateOffer(scenarioB, now = t0 + 20L))

        // C. Same origin and fare, different destination -> NEW OFFER
        val scenarioC = offer(
            id = "id-c",
            platform = HubPlatform.UBER,
            fare = 5000.0,
            origin = "Av. Corrientes 1234",
            dest = "Puerto Madero"
        )
        assertFalse("C: Different destination must be new offer", dedup.isDuplicateOffer(scenarioC, now = t0 + 30L))

        // D. Same destination and fare, different origin -> NEW OFFER
        val scenarioD = offer(
            id = "id-d",
            platform = HubPlatform.UBER,
            fare = 5000.0,
            origin = "Av. Santa Fe 3900",
            dest = "Obelisco"
        )
        assertFalse("D: Different origin must be new offer", dedup.isDuplicateOffer(scenarioD, now = t0 + 40L))

        // E. Same route and fare, different platforms (DiDi vs Uber) -> INDEPENDENT OFFERS
        val scenarioE = offer(
            id = "id-e",
            platform = HubPlatform.DIDI,
            fare = 5000.0,
            origin = "Av. Corrientes 1234",
            dest = "Obelisco"
        )
        assertFalse("E: Different platform must be independent offer", dedup.isDuplicateOffer(scenarioE, now = t0 + 50L))

        // F. Same offer received by Accessibility, OCR and Notifications -> SINGLE RECORD
        val ocrVariant = HubOffer(
            id = "id-ocr",
            platform = HubPlatform.UBER,
            grossFare = 5000.0,
            distanceKm = 4.2,
            durationMinutes = 12.0,
            origin = "Av Corrientes 1234", // minor OCR format difference (no dot)
            destination = "Obelisco",
            detectedAt = t0 + 60L,
            captureMethod = CaptureMethod.OCR,
            state = OfferState.DETECTADA
        )
        assertTrue("F: Same offer via OCR variant must be recognized as duplicate", dedup.isDuplicateOffer(ocrVariant, now = t0 + 60L))

        // G. Successive fare increases ($5000 -> $6000 -> $7000) -> all arrive at HUB
        val fareInc1 = offer(id = "id-inc-1", platform = HubPlatform.CABIFY, fare = 5000.0, origin = "Cabildo 2000", dest = "Belgrano")
        val fareInc2 = offer(id = "id-inc-2", platform = HubPlatform.CABIFY, fare = 6000.0, origin = "Cabildo 2000", dest = "Belgrano")
        val fareInc3 = offer(id = "id-inc-3", platform = HubPlatform.CABIFY, fare = 7000.0, origin = "Cabildo 2000", dest = "Belgrano")
        assertFalse(dedup.isDuplicateOffer(fareInc1, now = t0 + 70L))
        assertFalse("G1: Fare 6000 must be new", dedup.isDuplicateOffer(fareInc2, now = t0 + 80L))
        assertFalse("G2: Fare 7000 must be new", dedup.isDuplicateOffer(fareInc3, now = t0 + 90L))

        // H. Millisecond differences -> not discarded by time
        val fastNew = offer(id = "id-fast", platform = HubPlatform.UBER, fare = 5500.0, origin = "Rivadavia 100", dest = "Plaza de Mayo")
        assertFalse("H: Fast new offer must not be blocked by time window", dedup.isDuplicateOffer(fastNew, now = t0 + 95L))

        // I. Incomplete or unidentifiable addresses -> NOT a duplicate
        val incomplete1 = offer(id = "id-inc-addr-1", platform = HubPlatform.UBER, fare = 5000.0, origin = "", dest = "Obelisco")
        val incomplete2 = offer(id = "id-inc-addr-2", platform = HubPlatform.UBER, fare = 5000.0, origin = "Av. Corrientes 1234", dest = "No detectado")
        assertFalse("I1: Empty origin must not be discarded", dedup.isDuplicateOffer(incomplete1, now = t0 + 100L))
        assertFalse("I2: Unidentifiable destination must not be discarded", dedup.isDuplicateOffer(incomplete2, now = t0 + 105L))

        // J. Nearby but different addresses -> NOT a duplicate
        val nearby1 = offer(id = "id-near-1", platform = HubPlatform.UBER, fare = 4500.0, origin = "Av. Santa Fe 1500", dest = "Palermo")
        val nearby2 = offer(id = "id-near-2", platform = HubPlatform.UBER, fare = 4500.0, origin = "Av. Santa Fe 3900", dest = "Palermo")
        assertFalse(dedup.isDuplicateOffer(nearby1, now = t0 + 110L))
        assertFalse("J: Nearby different street number must be new offer", dedup.isDuplicateOffer(nearby2, now = t0 + 115L))

        // K. Fares differing by a single cent ($5000.00 vs $5001.00) -> NEW OFFER
        val centDiff = offer(id = "id-cent", platform = HubPlatform.UBER, fare = 5001.0, origin = "Av. Corrientes 1234", dest = "Obelisco")
        assertFalse("K: Fare difference of 1 cent must be new offer", dedup.isDuplicateOffer(centDiff, now = t0 + 120L))
    }

    @Test
    fun `exact monetary comparison with integer cents`() {
        val dedup = OfferDeduplicator()

        // 1. Mismo importe expresado con representaciones decimales equivalentes
        val baseOffer = offer(id = "m1", fare = 5000.0, origin = "Callao 500", dest = "Recoleta")
        val equivOffer = offer(id = "m2", fare = 5000.000000001, origin = "Callao 500", dest = "Recoleta")
        assertFalse("Primera detección debe ser nueva", dedup.isDuplicateOffer(baseOffer))
        assertTrue("Representación decimal equivalente debe ser duplicada", dedup.isDuplicateOffer(equivOffer))

        // 2. Diferencia de exactamente un centavo ($5000.00 vs $5000.01)
        val oneCentDiff = offer(id = "m3", fare = 5000.01, origin = "Callao 500", dest = "Recoleta")
        assertFalse("Diferencia de 1 centavo debe ser oferta nueva", dedup.isDuplicateOffer(oneCentDiff))

        // 3. Incrementos sucesivos de tarifa
        val step1 = offer(id = "s1", fare = 5000.00, origin = "Pueyrredón 1000", dest = "Once")
        val step2 = offer(id = "s2", fare = 5500.50, origin = "Pueyrredón 1000", dest = "Once")
        val step3 = offer(id = "s3", fare = 6000.00, origin = "Pueyrredón 1000", dest = "Once")
        assertFalse("Paso 1 es nueva", dedup.isDuplicateOffer(step1))
        assertFalse("Paso 2 con incremento debe llegar al HUB", dedup.isDuplicateOffer(step2))
        assertFalse("Paso 3 con incremento debe llegar al HUB", dedup.isDuplicateOffer(step3))

        // 4. Valores monetarios con decimales (ej. 4523.50 vs 4523.50 -> duplicado; vs 4523.51 -> nueva)
        val decimalBase = offer(id = "d1", fare = 4523.50, origin = "Libertador 2000", dest = "Núñez")
        val decimalDup = offer(id = "d2", fare = 4523.50, origin = "Libertador 2000", dest = "Núñez")
        val decimalNew = offer(id = "d3", fare = 4523.51, origin = "Libertador 2000", dest = "Núñez")
        assertFalse(dedup.isDuplicateOffer(decimalBase))
        assertTrue("Mismo importe decimal 4523.50 es duplicado", dedup.isDuplicateOffer(decimalDup))
        assertFalse("Importe decimal 4523.51 es oferta nueva", dedup.isDuplicateOffer(decimalNew))
    }

    @Test
    fun `retention beyond 500 items protects against duplicates after 600 distinct offers`() {
        val dedup = OfferDeduplicator(maxSignatures = 10_000)

        // Oferta original registrada al inicio
        val originalOffer = offer(
            id = "orig-1",
            platform = HubPlatform.UBER,
            fare = 7500.25,
            origin = "Av. Belgrano 1000",
            dest = "Constitución"
        )
        assertFalse("Detección inicial de la oferta original", dedup.isDuplicateOffer(originalOffer))

        // Ingresan 600 ofertas distintas intermedias
        for (i in 1..600) {
            val intermediate = offer(
                id = "interm-$i",
                platform = if (i % 2 == 0) HubPlatform.DIDI else HubPlatform.UBER,
                fare = 3000.0 + i,
                origin = "Calle Intermedia $i",
                dest = "Destino Intermedio $i"
            )
            assertFalse(dedup.isDuplicateOffer(intermediate))
        }

        // Vuelve a recibirse la oferta original exactamente igual después de 600 ofertas intermedias
        val reenteredOriginal = offer(
            id = "orig-reenter",
            platform = HubPlatform.UBER,
            fare = 7500.25,
            origin = "Av. Belgrano 1000",
            dest = "Constitución"
        )
        assertTrue(
            "La deduplicación debe seguir protegiendo contra la repetición de la oferta original aunque hayan ingresado más de 500 ofertas diferentes",
            dedup.isDuplicateOffer(reenteredOriginal)
        )

        // Una oferta genuinamente nueva debe ser aceptada normalmente
        val genuinelyNew = offer(
            id = "new-final",
            platform = HubPlatform.UBER,
            fare = 7500.25,
            origin = "Av. Belgrano 1000",
            dest = "Retiro" // destino diferente
        )
        assertFalse("Oferta legítima nueva debe ser aceptada", dedup.isDuplicateOffer(genuinelyNew))
    }

    @Test
    fun `signature takes precedence over external offer identifiers`() {
        val dedup = OfferDeduplicator()
        val first = offer(
            id = "capture-1",
            fare = 8123.45,
            origin = "Av. Rivadavia 100",
            dest = "Caballito"
        ).copy(externalOfferId = "provider-id-1")

        assertFalse(dedup.isDuplicateOffer(first, now = t0))
        val sameOfferDifferentExternalId = first.copy(
            id = "capture-2",
            externalOfferId = "provider-id-2"
        )
        assertTrue(
            "La misma firma debe ser duplicada aunque cambie el ID externo",
            dedup.isDuplicateOffer(sameOfferDifferentExternalId, now = t0 + 86_400_000L)
        )
    }

    @Test
    fun `changed fare with same external identifier is a new offer`() {
        val dedup = OfferDeduplicator()
        val first = offer(
            id = "capture-a",
            fare = 9000.00,
            origin = "Av. Santa Fe 1000",
            dest = "Retiro"
        ).copy(externalOfferId = "stable-provider-id")

        assertFalse(dedup.isDuplicateOffer(first, now = t0))
        val fareChanged = first.copy(
            id = "capture-b",
            grossFare = 9500.00
        )
        assertFalse(
            "Un cambio de importe debe cambiar la identidad canónica aunque el ID externo sea igual",
            dedup.areEquivalentOffers(first, fareChanged)
        )
        assertFalse(
            "Un cambio de importe debe generar una oferta nueva aunque el ID externo sea igual",
            dedup.isDuplicateOffer(fareChanged, now = t0 + 1_000L)
        )

        val routeChanged = first.copy(
            id = "capture-c",
            destination = "Palermo"
        )
        assertFalse(
            "Un cambio de ruta debe cambiar la identidad aunque el ID externo sea igual",
            dedup.areEquivalentOffers(first, routeChanged)
        )
    }

    @Test
    fun `rejected offer signature remains suppressed without time window`() {
        val dedup = OfferDeduplicator()
        val rejected = offer(
            id = "rejected-1",
            fare = 7100.00,
            origin = "Av. Córdoba 500",
            dest = "Microcentro"
        )
        assertFalse(dedup.isDuplicateOffer(rejected, now = t0))
        dedup.markRejected(rejected, now = t0)

        val repeated = rejected.copy(id = "repeated-after-day")
        assertTrue(
            "Una oferta rechazada idéntica no debe reaparecer por transcurrir tiempo",
            dedup.isDuplicateOffer(repeated, now = t0 + 86_400_000L)
        )
    }

}
