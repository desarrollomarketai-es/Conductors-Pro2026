package com.example.hub.engine

import com.example.hub.model.DetectorEvent
import com.example.hub.model.HubOffer
import com.example.hub.model.OfferState

object OfferValidator {
    fun validate(event: DetectorEvent.OfferDetected): HubOffer? {
        if (event.grossFare <= 0.0 || event.grossFare.isNaN() || event.grossFare.isInfinite()) {
            return null
        }
        val cleanOrigin = event.origin?.trim()?.takeIf { it.isNotBlank() }
        val cleanDest = event.destination?.trim()?.takeIf { it.isNotBlank() }
        val cleanDist = event.distanceKm?.takeIf { it > 0.0 && !it.isNaN() }
        val cleanMins = event.durationMinutes?.takeIf { it > 0.0 && !it.isNaN() }

        return HubOffer(
            platform = event.platform,
            grossFare = event.grossFare,
            distanceKm = cleanDist,
            durationMinutes = cleanMins,
            origin = cleanOrigin,
            destination = cleanDest,
            externalOfferId = event.externalOfferId,
            captureMethod = event.captureMethod,
            state = OfferState.DETECTADA,
            dynamicBonus = event.dynamicBonus.takeIf { it > 0.0 && !it.isNaN() } ?: 0.0,
            passengerRating = event.passengerRating?.takeIf { it > 0.0 && !it.isNaN() },
            passengerTrips = event.passengerTrips?.takeIf { it >= 0 },
            passengerVerified = event.passengerVerified,
            stopsCount = event.stopsCount.coerceAtLeast(0),
            pickupDistKm = event.pickupDistKm.takeIf { it > 0.0 && !it.isNaN() } ?: 0.0,
            pickupMins = event.pickupMins.takeIf { it > 0.0 && !it.isNaN() } ?: 0.0,
            tripDistKm = event.tripDistKm.takeIf { it > 0.0 && !it.isNaN() } ?: 0.0,
            tripMins = event.tripMins.takeIf { it > 0.0 && !it.isNaN() } ?: 0.0,
            rawText = event.rawText
        )
    }
}
