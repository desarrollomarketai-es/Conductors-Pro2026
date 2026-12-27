package com.example.hub.engine

import com.example.hub.data.HubDatabase
import com.example.hub.data.HubTripRepository
import com.example.hub.data.toHubTrip
import com.example.hub.model.CaptureMethod
import com.example.hub.model.HubOffer
import com.example.hub.model.HubPlatform
import com.example.hub.model.HubTrip
import com.example.hub.model.OfferState

class TripManager(
    private val tripRepository: HubTripRepository,
    private val deduplicator: OfferDeduplicator,
    private val db: HubDatabase
) {
    fun hasActiveTrip(): Boolean = tripRepository.activeTrips.value.isNotEmpty()

    fun activeTrips(): List<HubTrip> = tripRepository.activeTrips.value

    fun buildAcceptedTrip(
        offer: HubOffer,
        initialState: OfferState = OfferState.ACTIVO
    ): HubTrip {
        val now = System.currentTimeMillis()
        return HubTrip(
            offerId = offer.id,
            platform = offer.platform,
            offeredGrossFare = offer.grossFare,
            acceptedGrossFare = offer.grossFare,
            acceptedAt = now,
            startedAt = now,
            distanceKm = offer.distanceKm,
            durationMinutes = offer.durationMinutes,
            origin = offer.origin,
            destination = offer.destination,
            state = initialState,
            captureMethod = offer.captureMethod,
            isManual = false,
            pickupDistKm = offer.pickupDistKm,
            pickupMins = offer.pickupMins,
            tripDistKm = offer.tripDistKm,
            tripMins = offer.tripMins
        )
    }

    suspend fun finishActiveTrip(
        platform: HubPlatform? = null,
        actualCollectedFare: Double? = null,
        note: String = "Finalización desde HUB"
    ): HubTrip? {
        val activeRows = db.getActiveTripRows().filter { row ->
            platform == null || HubPlatform.fromString(row.platform) == platform
        }
        // El botón FINALIZAR del mini-HUB solo puede cerrar un viaje iniciado.
        // Un ACTIVO puede ser el siguiente viaje encadenado que está esperando.
        val inProgressRows = activeRows.filter {
            OfferState.normalize(it.state, OfferState.ACTIVO) == OfferState.EN_CURSO
        }
        val target = inProgressRows.singleOrNull() ?: return null
        val collected = actualCollectedFare?.takeIf {
            it.isFinite() && it >= target.grossFare
        } ?: return null
        val result = db.transitionTrip(
            tripId = target.id,
            toState = OfferState.FINALIZADO,
            source = TripLifecycle.SOURCE_HUD,
            actor = TripLifecycle.ACTOR_DRIVER,
            isManual = true,
            note = note,
            collectedFare = collected,
            allowCorrection = false
        )
        if (result.isFailure) return null
        val finished = result.getOrNull()?.trip?.toHubTrip()
        if (finished != null) {
            com.example.hub.detector.CaptureDispatcher.recordTripFinished(
                finished.platform,
                System.currentTimeMillis()
            )
        }
        tripRepository.restoreFromDatabase()
        return finished
    }

    suspend fun registerManualTrip(
        platform: HubPlatform,
        grossFare: Double,
        distanceKm: Double?,
        durationMinutes: Double?,
        origin: String?,
        destination: String?
    ): Result<HubTrip> {
        if (grossFare <= 0.0) {
            return Result.failure(IllegalArgumentException("El importe bruto debe ser mayor a 0"))
        }
        val now = System.currentTimeMillis()
        val existing = tripRepository.getAllTrips()
        if (deduplicator.isDuplicateTrip(platform, grossFare, origin, destination, now, existing)) {
            return Result.failure(IllegalStateException("Ya existe un viaje equivalente registrado"))
        }
        val manualTrip = HubTrip(
            offerId = null,
            platform = platform,
            offeredGrossFare = grossFare,
            acceptedGrossFare = grossFare,
            actualCollectedFare = grossFare,
            fareDifference = 0.0,
            acceptedAt = now,
            startedAt = now,
            finishedAt = now,
            distanceKm = distanceKm,
            durationMinutes = durationMinutes,
            origin = origin?.trim()?.takeIf { it.isNotBlank() },
            destination = destination?.trim()?.takeIf { it.isNotBlank() },
            state = OfferState.FINALIZADO,
            captureMethod = CaptureMethod.MANUAL,
            isManual = true
        )
        tripRepository.registerManualTrip(manualTrip)
        return Result.success(manualTrip)
    }
}
