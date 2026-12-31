package com.example.hub.data

import android.content.Context
import com.example.data.local.AppDatabase
import com.example.data.model.TripRecord
import com.example.data.model.SourceSignalEntity
import com.example.data.repository.TripRepository
import com.example.data.repository.TripTransitionResult
import com.example.hub.engine.TripLifecycle
import com.example.hub.model.CaptureMethod
import com.example.hub.model.HubOffer
import com.example.hub.model.HubPlatform
import com.example.hub.model.HubTrip
import com.example.hub.model.OfferState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * Puente único hacia Room (AppDatabase) a través de [TripRepository].
 * Room es la única fuente de verdad: sin colas paralelas, sin doble cálculo de
 * rentabilidad y sin repositorios divergentes.
 */
class HubDatabase private constructor(context: Context) {
    private val appDb = AppDatabase.getDatabase(context.applicationContext)
    val roomRepository: TripRepository = TripRepository.getInstance(appDb)

    fun observeAllTrips(): Flow<List<TripRecord>> = appDb.tripDao().getAllTrips()

    suspend fun getAllTripsSnapshot(): List<TripRecord> = roomRepository.getAllTripsList()

    /** Persistencia independiente de la vida de la tarjeta HUB. */
    suspend fun persistSourceSignal(
        platform: HubPlatform,
        sourceSignalId: String,
        offerId: String,
        observedAt: Long
    ) {
        require(sourceSignalId.isNotBlank())
        appDb.sourceSignalDao().upsertActive(
            SourceSignalEntity(
                platform = platform.name,
                sourceSignalId = sourceSignalId,
                offerId = offerId,
                active = true,
                updatedAt = observedAt
            )
        )
    }

    suspend fun getActiveSourceSignals(): List<SourceSignalEntity> =
        appDb.sourceSignalDao().getActiveSignals()

    suspend fun releaseSourceSignal(
        platform: HubPlatform,
        sourceSignalId: String,
        observedAt: Long
    ): Boolean = appDb.sourceSignalDao().markInactive(
        platform = platform.name,
        sourceSignalId = sourceSignalId,
        observedAt = observedAt
    ) > 0


    /**
     * Persiste la oferta detectada y devuelve la fila real (con su `id`).
     * Aceptar, iniciar, rechazar, expirar o finalizar actualizan esta misma fila.
     */
    suspend fun persistDetectedOffer(
        offer: HubOffer,
        calculated: TripRecord? = null,
        stateSource: String = TripLifecycle.SOURCE_DETECCION
    ): TripRecord? {
        val dist = calculated?.distanceKm ?: offer.distanceKm ?: 0.0
        val mins = calculated?.durationMinutes ?: offer.durationMinutes ?: 0.0
        val record = TripRecord(
            timestamp = offer.detectedAt,
            platform = offer.platform.displayName,
            grossFare = offer.grossFare,
            distanceKm = dist,
            durationMinutes = mins,
            dynamicBonus = calculated?.dynamicBonus ?: offer.dynamicBonus,
            origin = calculated?.origin?.takeIf { it.isNotBlank() } ?: offer.origin ?: "No detectado",
            destination = calculated?.destination?.takeIf { it.isNotBlank() } ?: offer.destination ?: "No detectado",
            fuelCost = calculated?.fuelCost ?: 0.0,
            maintenanceCost = calculated?.maintenanceCost ?: 0.0,
            platformCommission = calculated?.platformCommission ?: 0.0,
            taxCost = calculated?.taxCost ?: 0.0,
            totalCost = calculated?.totalCost ?: 0.0,
            netProfit = calculated?.netProfit ?: offer.grossFare,
            profitPerHour = calculated?.profitPerHour
                ?: if (mins > 0.0) (offer.grossFare / mins) * 60.0 else 0.0,
            profitPerKm = calculated?.profitPerKm
                ?: if (dist > 0.0) offer.grossFare / dist else 0.0,
            profitMarginPercent = calculated?.profitMarginPercent ?: 0.0,
            decision = calculated?.decision ?: "PROFITABLE",
            wasAccepted = false,
            rawTextSnippet = calculated?.rawTextSnippet?.ifBlank { offer.rawText } ?: offer.rawText,
            isUnsafeZone = calculated?.isUnsafeZone ?: false,
            unsafeZoneName = calculated?.unsafeZoneName ?: "",
            passengerRating = calculated?.passengerRating ?: (offer.passengerRating ?: 0.0),
            passengerTrips = calculated?.passengerTrips ?: (offer.passengerTrips ?: -1),
            passengerVerified = calculated?.passengerVerified ?: offer.passengerVerified,
            passengerFilterAlert = calculated?.passengerFilterAlert ?: "",
            isWayHome = calculated?.isWayHome ?: false,
            stopsCount = calculated?.stopsCount ?: offer.stopsCount,
            pickupDistKm = calculated?.pickupDistKm ?: offer.pickupDistKm,
            pickupMins = calculated?.pickupMins ?: offer.pickupMins,
            tripDistKm = calculated?.tripDistKm ?: offer.tripDistKm,
            tripMins = calculated?.tripMins ?: offer.tripMins,
            driverLat = calculated?.driverLat ?: 0.0,
            driverLng = calculated?.driverLng ?: 0.0,
            offerId = offer.id,
            hubOfferId = offer.id,
            offerState = offer.state.name,
            captureMethod = offer.captureMethod.name,
            state = offer.state.name,
            stateSource = stateSource,
            stateUpdatedAt = offer.detectedAt
        )
        return try {
            val id = roomRepository.saveDetectedOffer(record)
            record.copy(id = id)
        } catch (_: Exception) {
            null
        }
    }

    suspend fun saveManualTrip(trip: HubTrip): Long {
        val gross = trip.actualCollectedFare ?: trip.acceptedGrossFare
        val mins = trip.durationMinutes ?: 0.0
        val dist = trip.distanceKm ?: 0.0
        val record = TripRecord(
            timestamp = trip.finishedAt ?: trip.acceptedAt,
            platform = trip.platform.displayName,
            grossFare = trip.offeredGrossFare,
            distanceKm = dist,
            durationMinutes = mins,
            netProfit = gross,
            profitPerHour = if (mins > 0.0) (gross / mins) * 60.0 else 0.0,
            profitPerKm = if (dist > 0.0) gross / dist else 0.0,
            origin = trip.origin ?: "No detectado",
            destination = trip.destination ?: "No detectado",
            pickupDistKm = trip.pickupDistKm,
            pickupMins = trip.pickupMins,
            tripDistKm = trip.tripDistKm,
            tripMins = trip.tripMins,
            wasAccepted = true,
            offerId = "",
            hubOfferId = "",
            offerState = OfferState.FINALIZADO.name,
            captureMethod = CaptureMethod.MANUAL.name,
            acceptedFare = trip.acceptedGrossFare,
            actualCollectedFare = trip.actualCollectedFare,
            fareDifference = trip.fareDifference,
            isManual = true,
            state = OfferState.FINALIZADO.name,
            stateSource = TripLifecycle.SOURCE_CENTRO,
            stateUpdatedAt = System.currentTimeMillis(),
            finalizedAt = trip.finishedAt ?: System.currentTimeMillis(),
            assignedAt = trip.acceptedAt
        )
        return roomRepository.saveManualTrip(record)
    }

    suspend fun markOfferAccepted(
        offerId: String,
        source: String = TripLifecycle.SOURCE_HUD,
        actor: String = TripLifecycle.ACTOR_DRIVER,
        isManual: Boolean = true,
        note: String = "Aceptación confirmada"
    ): Boolean = roomRepository.markOfferAcceptedById(
        offerId = offerId,
        source = source,
        actor = actor,
        isManual = isManual,
        note = note
    )

    suspend fun markOfferAcceptedByRecord(
        trip: TripRecord,
        source: String = TripLifecycle.SOURCE_HUD,
        actor: String = TripLifecycle.ACTOR_DRIVER,
        isManual: Boolean = true,
        note: String = "Aceptación confirmada"
    ): Long = roomRepository.markAccepted(
        trip = trip,
        source = source,
        actor = actor,
        isManual = isManual,
        note = note
    )

    suspend fun markOfferInProgress(offerId: String): Boolean =
        roomRepository.markOfferInProgress(offerId)

    suspend fun markOfferStartedByIdOrRow(offerId: String, tripId: Long = 0L): Boolean =
        roomRepository.markOfferStartedByIdOrRow(offerId, tripId)

    suspend fun markOfferRejected(offerId: String): Boolean =
        roomRepository.markOfferRejected(offerId)

    suspend fun markOfferRejected(offerId: String, tripId: Long): Boolean =
        roomRepository.markOfferRejectedByIdOrRow(offerId, tripId)

    suspend fun markOfferExpired(offerId: String, tripId: Long): Boolean =
        roomRepository.markOfferExpiredByIdOrRow(offerId, tripId)

    suspend fun transitionTrip(
        tripId: Long,
        toState: OfferState,
        source: String = TripLifecycle.SOURCE_HUD,
        actor: String = TripLifecycle.ACTOR_DRIVER,
        isManual: Boolean = true,
        note: String = "",
        collectedFare: Double? = null,
        allowCorrection: Boolean = false
    ): Result<TripTransitionResult> = roomRepository.transitionTrip(
        tripId = tripId,
        toState = toState.name,
        source = source,
        actor = actor,
        isManual = isManual,
        note = note,
        collectedFare = collectedFare,
        allowCorrection = allowCorrection
    )

    suspend fun finalizeLatestActiveTrip(
        platform: HubPlatform? = null,
        actualCollectedFare: Double? = null,
        note: String = "Finalización detectada fuera del centro de gestión"
    ): Result<TripTransitionResult>? = roomRepository.finalizeLatestActiveTrip(
        actualCollectedFare = actualCollectedFare,
        note = note,
        platform = platform?.displayName
    )

    suspend fun getActiveTripRow(): TripRecord? = roomRepository.getActiveTripRow()

    suspend fun getLatestActiveTripRow(): TripRecord? = roomRepository.getLatestActiveTripRow()

    suspend fun getActiveTripRows(): List<TripRecord> = roomRepository.getActiveTripRows()

    suspend fun getCompletedTripRows(limit: Int): List<TripRecord> =
        roomRepository.getCompletedTripRows(limit)

    /** Ofertas recientes para sembrar la deduplicación tras reiniciar el proceso. */
    suspend fun getRecentOfferSeeds(since: Long, limit: Int = 200): List<HubOffer> =
        roomRepository.getRecentTrips(since, limit).mapNotNull { it.toHubOffer() }

    companion object {
        @Volatile
        private var INSTANCE: HubDatabase? = null

        fun getInstance(context: Context): HubDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: HubDatabase(context).also { INSTANCE = it }
            }
    }
}

class OfferRepository {
    private val _offers = MutableStateFlow<List<HubOffer>>(emptyList())
    val offers: StateFlow<List<HubOffer>> = _offers.asStateFlow()

    @Synchronized
    fun addOffer(offer: HubOffer) {
        val updated = (listOf(offer) + _offers.value.filterNot { it.id == offer.id }).take(200)
        _offers.value = updated
    }

    @Synchronized
    fun updateOfferState(offerId: String, newState: OfferState) {
        _offers.value = _offers.value.map {
            if (it.id == offerId) it.copy(state = newState) else it
        }
    }

    @Synchronized
    fun clear() {
        _offers.value = emptyList()
    }

    fun getAll(): List<HubOffer> = _offers.value
}

/**
 * Vista reactiva de viajes proyectada directamente desde Room.
 * Soporta múltiples viajes activos simultáneos sin estado maestro paralelo.
 */
class HubTripRepository(private val db: HubDatabase) {
    private val _activeTrips = MutableStateFlow<List<HubTrip>>(emptyList())
    val activeTrips: StateFlow<List<HubTrip>> = _activeTrips.asStateFlow()

    private val _activeTrip = MutableStateFlow<HubTrip?>(null)
    val activeTrip: StateFlow<HubTrip?> = _activeTrip.asStateFlow()

    private val _completedTrips = MutableStateFlow<List<HubTrip>>(emptyList())
    val completedTrips: StateFlow<List<HubTrip>> = _completedTrips.asStateFlow()

    @Synchronized
    fun applyDatabaseSnapshot(records: List<TripRecord>) {
        val activeRows = TripLifecycle.activeTrips(records)
        val mappedActive = activeRows.mapNotNull { it.toHubTrip() }
        val mappedCompleted = records
            .filter {
                OfferState.normalize(it.state, OfferState.DETECTADA) == OfferState.FINALIZADO &&
                    (it.hubOfferId.isNotBlank() || it.offerId.isNotBlank() || it.isManual)
            }
            .take(500)
            .mapNotNull { it.toHubTrip() }
        _activeTrips.value = mappedActive
        _activeTrip.value = mappedActive.firstOrNull { it.state == OfferState.EN_CURSO }
            ?: mappedActive.firstOrNull()
        _completedTrips.value = mappedCompleted
    }

    suspend fun restoreFromDatabase() {
        val all = db.getAllTripsSnapshot()
        applyDatabaseSnapshot(all)
    }

    suspend fun registerManualTrip(trip: HubTrip): Long {
        val id = db.saveManualTrip(trip)
        restoreFromDatabase()
        return id
    }

    @Synchronized
    fun resetInMemory() {
        _activeTrips.value = emptyList()
        _activeTrip.value = null
        _completedTrips.value = emptyList()
    }

    fun getAllTrips(): List<HubTrip> =
        _activeTrips.value + _completedTrips.value
}

fun TripRecord.toHubTrip(): HubTrip? {
    val hubPlatform = HubPlatform.fromString(platform) ?: return null
    val lifecycle = parseOfferState(state, parseOfferState(offerState, OfferState.FINALIZADO))
    val ref = hubOfferId.ifBlank { offerId }.ifBlank { "trip-$id" }
    return HubTrip(
        id = ref,
        offerId = hubOfferId.ifBlank { offerId }.takeIf { it.isNotBlank() },
        platform = hubPlatform,
        offeredGrossFare = grossFare,
        acceptedGrossFare = acceptedFare.takeIf { it > 0.0 } ?: grossFare,
        actualCollectedFare = actualCollectedFare,
        fareDifference = fareDifference,
        acceptedAt = timestamp,
        startedAt = assignedAt.takeIf { it > 0L } ?: timestamp,
        finishedAt = if (lifecycle == OfferState.FINALIZADO) {
            finalizedAt.takeIf { it > 0L } ?: timestamp
        } else null,
        distanceKm = distanceKm.takeIf { it > 0.0 },
        durationMinutes = durationMinutes.takeIf { it > 0.0 },
        origin = origin.takeIf { it.isNotBlank() },
        destination = destination.takeIf { it.isNotBlank() },
        state = lifecycle,
        captureMethod = parseCaptureMethod(captureMethod, isManual),
        isManual = isManual,
        pickupDistKm = pickupDistKm,
        pickupMins = pickupMins,
        tripDistKm = tripDistKm,
        tripMins = tripMins
    )
}

fun TripRecord.toHubOffer(): HubOffer? {
    val hubPlatform = HubPlatform.fromString(platform) ?: return null
    return HubOffer(
        id = hubOfferId.ifBlank { offerId }.ifBlank { "trip-$id" },
        platform = hubPlatform,
        grossFare = grossFare,
        distanceKm = distanceKm.takeIf { it > 0.0 },
        durationMinutes = durationMinutes.takeIf { it > 0.0 },
        origin = origin.takeIf { it.isNotBlank() },
        destination = destination.takeIf { it.isNotBlank() },
        detectedAt = timestamp,
        captureMethod = parseCaptureMethod(captureMethod, isManual),
        state = parseOfferState(offerState, parseOfferState(state, OfferState.DETECTADA)),
        dynamicBonus = dynamicBonus,
        passengerRating = passengerRating.takeIf { it > 0.0 },
        passengerTrips = passengerTrips.takeIf { it >= 0 },
        passengerVerified = passengerVerified,
        stopsCount = stopsCount,
        pickupDistKm = pickupDistKm,
        pickupMins = pickupMins,
        tripDistKm = tripDistKm,
        tripMins = tripMins,
        rawText = rawTextSnippet,
        stateUpdatedAt = stateUpdatedAt.takeIf { it > 0L } ?: timestamp
    )
}

private fun parseOfferState(raw: String, fallback: OfferState): OfferState =
    OfferState.normalize(raw, fallback)

private fun parseCaptureMethod(raw: String, isManual: Boolean): CaptureMethod =
    runCatching { CaptureMethod.valueOf(raw.trim().uppercase(Locale.ROOT)) }.getOrNull()
        ?: if (isManual) CaptureMethod.MANUAL else CaptureMethod.ACCESSIBILITY
