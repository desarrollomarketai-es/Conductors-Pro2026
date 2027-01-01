package com.example.hub.engine

import android.content.Context
import com.example.data.model.TripRecord
import com.example.hub.data.HubDatabase
import com.example.hub.data.HubTripRepository
import com.example.hub.data.OfferRepository
import com.example.hub.data.toHubOffer
import com.example.hub.data.toHubTrip
import com.example.hub.detector.AgentObservation
import com.example.hub.detector.CentralOfferEvaluator
import com.example.hub.detector.CentralOfferObservation
import com.example.hub.detector.CentralOfferDecision
import com.example.hub.detector.OfferPresenceSignature
import com.example.hub.detector.SourceSignalState
import com.example.hub.detector.CaptureDispatcher
import com.example.hub.diagnostics.HubTrace
import com.example.hub.model.CaptureMethod
import com.example.hub.model.DetectorEvent
import com.example.hub.model.HubOffer
import com.example.hub.model.HubPlatform
import com.example.hub.model.HubTrip
import com.example.hub.model.OfferState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Cerebro central del sistema multiagente de Conductores Pro.
 * - Recibe únicamente [AgentObservation] de los agentes especializados.
 * - Room es la única fuente de verdad para viajes activos, en curso y finalizados.
 * - Gestiona una cola concurrente de ofertas pendientes sin sobrescribir ni
 *   interrumpir viajes activos/en curso ni otras ofertas legítimas.
 */
data class HubTripActionResult(val success: Boolean, val partial: Boolean = false)

class HubEngine private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val db = HubDatabase.getInstance(appContext)

    private val currentOfferTtlMs = 120_000L
    val offerRepository = OfferRepository()
    val tripRepository = HubTripRepository(db)
    val deduplicator = OfferDeduplicator(
        rejectionWindowMs = 15 * 60_000L,
        maxSignatures = 10_000
    )
    val tripManager = TripManager(tripRepository, deduplicator, db)

    /**
     * Autoridad única de admisión. No usa tarifa/ruta como identidad de instancia:
     * exige identidad estructural de la señal fuente y snapshots auditados.
     */
    private val centralOfferEvaluator = CentralOfferEvaluator(requiredAbsentSnapshots = 2)

    private val _pendingOffers = MutableStateFlow<List<HubOffer>>(emptyList())
    val pendingOffers: StateFlow<List<HubOffer>> = _pendingOffers.asStateFlow()

    private val _pendingOfferRecords = MutableStateFlow<List<TripRecord>>(emptyList())
    val pendingOfferRecords: StateFlow<List<TripRecord>> = _pendingOfferRecords.asStateFlow()

    private val _activeTripRecords = MutableStateFlow<List<TripRecord>>(emptyList())
    val activeTripRecords: StateFlow<List<TripRecord>> = _activeTripRecords.asStateFlow()

    private val _currentOffer = MutableStateFlow<HubOffer?>(null)
    val currentOffer: StateFlow<HubOffer?> = _currentOffer.asStateFlow()

    val activeTrips: StateFlow<List<HubTrip>> = tripRepository.activeTrips
    val activeTrip: StateFlow<HubTrip?> = tripRepository.activeTrip
    val offersHistory: StateFlow<List<HubOffer>> = offerRepository.offers
    val completedTrips: StateFlow<List<HubTrip>> = tripRepository.completedTrips

    private val pendingLock = Any()
    /** Vincula cada tarjeta admitida con su identidad estructural en la app fuente. */
    private val sourceSignalByOfferId = java.util.concurrent.ConcurrentHashMap<String, String>()
    /** Closes the startup-restore race: primary presence gates OCR immediately. */
    private val pendingAccessibilitySignals = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    /** Evita aceptar dos veces la misma oferta mientras Room confirma la transacción. */
    private val acceptingOfferIds = mutableSetOf<String>()
    private val rejectingOfferIds = mutableSetOf<String>()
    private val dbWriteMutex = Mutex()
    private val startupRestoreComplete = CompletableDeferred<Unit>()

    init {
        scope.launch {
            try {
                restorePendingOffersFromRoom()
            } catch (error: Exception) {
                HubTrace.mark(
                    "HUB_PENDING_RESTORE_ERROR",
                    null,
                    "error" to (error.message ?: error.javaClass.simpleName)
                )
            } finally {
                startupRestoreComplete.complete(Unit)
            }
        }
        scope.launch {
            try {
                db.observeAllTrips().collect { allRows ->
                    _activeTripRecords.value = TripLifecycle.activeTrips(allRows)
                    tripRepository.applyDatabaseSnapshot(allRows)
                    reconcilePendingOffersWithRoom(allRows)
                }
            } catch (_: Exception) {}
        }
    }

    fun processObservation(obs: AgentObservation): HubOffer? {
        // No procesar clics, cierres ni nuevas lecturas hasta terminar la
        // reconciliación inicial con Room; evita carreras contra la cola restaurada.
        if (!startupRestoreComplete.isCompleted) {
            scope.launch {
                startupRestoreComplete.await()
                processObservation(obs)
            }
            HubTrace.mark("HUB_OBSERVATION_QUEUED_FOR_RESTORE", null, "type" to obs::class.simpleName)
            return null
        }
        return when (obs) {
            is AgentObservation.OfferObserved -> handleOfferObserved(obs)
            is AgentObservation.SourcePresenceObserved -> {
                observeSourcePresence(obs)
                null
            }
            is AgentObservation.OfferUpdated -> handleOfferUpdated(obs)
            is AgentObservation.OfferExpired -> {
                val targetId = resolvePendingOfferRef(obs.platform, obs.offerRef, "EXPIRE")
                if (targetId != null) {
                    val existing = synchronized(pendingLock) {
                        _pendingOfferRecords.value.firstOrNull {
                            it.hubOfferId == targetId || it.offerId == targetId
                        }
                    } ?: TripRecord(
                        platform = obs.platform.displayName,
                        hubOfferId = targetId,
                        offerId = targetId
                    )
                    expireOfferFromHub(existing)
                }
                null
            }
            is AgentObservation.AcceptanceRequested -> {
                // Nunca resolver una aceptación sin referencia contra currentOffer global:
                // la plataforma debe coincidir y, si falta ID, debe existir una única pendiente.
                acceptPendingOfferForPlatform(
                    platform = obs.platform,
                    offerRef = obs.offerRef,
                    source = obs.source,
                    actor = TripLifecycle.ACTOR_DRIVER,
                    isManual = true,
                    note = "Aceptación solicitada en HUB (${obs.platform.displayName})"
                )
                null
            }
            is AgentObservation.AcceptanceConfirmed -> {
                acceptPendingOfferForPlatform(
                    platform = obs.platform,
                    offerRef = obs.offerRef,
                    source = TripLifecycle.nativeSourceFor(obs.platform.name),
                    actor = TripLifecycle.ACTOR_SYSTEM,
                    isManual = false,
                    note = obs.evidence
                )
                null
            }
            is AgentObservation.TripAssigned -> {
                handleTripAssigned(obs)
                null
            }
            is AgentObservation.TripStarted -> {
                scope.launch {
                    markFirstAssignedTripInProgress(
                        platform = obs.platform,
                        evidence = obs.evidence.ifBlank { "TripStarted (${obs.platform.displayName})" },
                        signalTimestamp = obs.timestamp,
                        signalUptimeMs = obs.signalUptimeMs,
                        offerRef = obs.offerRef,
                        tripId = obs.tripId
                    )
                }
                null
            }
            is AgentObservation.OfferClosed -> {
                val targetId = resolvePendingOfferRef(obs.platform, obs.offerRef, "CLOSE")
                if (targetId != null) {
                    rejectOffer(targetId)
                }
                null
            }
            is AgentObservation.TripCompletionObserved -> {
                finishTripFromObservation(obs)
                null
            }
            is AgentObservation.CaptureUnavailable -> {
                HubTrace.mark(
                    "AGENT_CAPTURE_UNAVAILABLE",
                    null,
                    "platform" to obs.platform.name,
                    "method" to obs.captureMethod.name,
                    "reason" to obs.reason
                )
                null
            }
            is AgentObservation.AgentError -> {
                HubTrace.mark(
                    "AGENT_ERROR",
                    obs.offerRef,
                    "platform" to obs.platform.name,
                    "code" to obs.code,
                    "message" to obs.message
                )
                null
            }
        }
    }

    fun hasActiveAccessibilityOffer(platform: HubPlatform): Boolean =
        centralOfferEvaluator.hasActiveAccessibilitySignal(platform) ||
            pendingAccessibilitySignals.any { it.startsWith("${platform.name}|") }

    suspend fun activeSourceSignalIds(): Map<HubPlatform, List<String>> {
        startupRestoreComplete.await()
        return CaptureDispatcher.SUPPORTED_PLATFORMS.associateWith { platform ->
            centralOfferEvaluator.activeSignals(platform).map { it.sourceSignalId }
        }.filterValues { it.isNotEmpty() }
    }

    @Synchronized
    fun observeSourcePresence(obs: AgentObservation.SourcePresenceObserved): CentralOfferDecision {
        val pendingKey = "${obs.platform.name}|${obs.sourceSignalId}"
        val primaryVisible = obs.captureMethod == CaptureMethod.ACCESSIBILITY &&
            obs.state == SourceSignalState.VISIBLE && obs.treeComplete
        if (primaryVisible) pendingAccessibilitySignals.add(pendingKey)
        if (!startupRestoreComplete.isCompleted) {
            scope.launch {
                startupRestoreComplete.await()
                observeSourcePresence(obs)
                pendingAccessibilitySignals.remove(pendingKey)
            }
            return CentralOfferDecision.IGNORE_UNKNOWN
        }
        val durableSignalId = centralOfferEvaluator.canonicalSignalId(obs.platform, obs.sourceSignalId)
        val decision = centralOfferEvaluator.evaluate(
            CentralOfferObservation(
                platform = obs.platform,
                sourceSignalId = obs.sourceSignalId,
                signature = obs.signature,
                state = obs.state,
                snapshotId = obs.snapshotId,
                treeComplete = obs.treeComplete,
                captureMethod = obs.captureMethod,
                offerAdmitted = false
            )
        )
        HubTrace.mark(
            "CENTRAL_SOURCE_PRESENCE",
            obs.sourceSignalId,
            "platform" to obs.platform.name,
            "state" to obs.state.name,
            "decision" to decision.name,
            "snapshot" to obs.snapshotId,
            "treeComplete" to obs.treeComplete
        )
        if (primaryVisible || (
                obs.captureMethod == CaptureMethod.ACCESSIBILITY &&
                    obs.state == SourceSignalState.ABSENT &&
                    decision == CentralOfferDecision.RELEASED_AFTER_CONFIRMED_ABSENCE
            )
        ) {
            pendingAccessibilitySignals.remove(pendingKey)
        }
        if (decision == CentralOfferDecision.RELEASED_AFTER_CONFIRMED_ABSENCE) {
            // La liberación durable es condicional por timestamp: una nueva
            // admisión posterior no puede ser desactivada por esta escritura tardía.
            scope.launch {
                runCatching {
                    dbWriteMutex.withLock {
                        db.releaseSourceSignal(obs.platform, durableSignalId, obs.timestamp)
                    }
                }.onFailure { error ->
                    HubTrace.mark(
                        "SOURCE_SIGNAL_RELEASE_PERSIST_ERROR",
                        obs.sourceSignalId,
                        "error" to (error.message ?: error.javaClass.simpleName)
                    )
                }
            }
        }
        return decision
    }

    private fun handleOfferUpdated(obs: AgentObservation.OfferUpdated): HubOffer? {
        if (obs.platform !in CaptureDispatcher.SUPPORTED_PLATFORMS) return null
        if (obs.grossFare <= 0.0 || obs.grossFare.isNaN() || obs.grossFare.isInfinite()) return null

        val update = synchronized(pendingLock) {
            val idx = _pendingOffers.value.indexOfFirst { existing ->
                existing.platform == obs.platform && (
                    (!obs.offerRef.isNullOrBlank() && existing.id == obs.offerRef) ||
                        (!obs.externalOfferId.isNullOrBlank() && existing.externalOfferId == obs.externalOfferId)
                    )
            }
            if (idx < 0) return@synchronized null

            val current = _pendingOffers.value[idx]
            val patched = current.copy(
                grossFare = obs.grossFare,
                distanceKm = obs.distanceKm ?: current.distanceKm,
                durationMinutes = obs.durationMinutes ?: current.durationMinutes,
                origin = obs.origin?.takeIf { it.isNotBlank() } ?: current.origin,
                destination = obs.destination?.takeIf { it.isNotBlank() } ?: current.destination,
                rawText = obs.rawText.ifBlank { current.rawText },
                stateUpdatedAt = obs.timestamp
            )
            current to patched
        } ?: return null

        val (current, patched) = update
        val knownSourceSignal = sourceSignalByOfferId[current.id]
        val incomingSourceSignal = obs.sourceSignalId?.trim().orEmpty()
        val sourceInstanceChanged = knownSourceSignal != null &&
            incomingSourceSignal.isNotBlank() &&
            incomingSourceSignal != knownSourceSignal

        if (sourceInstanceChanged) {
            val oldRecord = synchronized(pendingLock) {
                _pendingOfferRecords.value.firstOrNull {
                    it.hubOfferId == current.id || it.offerId == current.id
                }
            } ?: TripRecord(
                timestamp = current.detectedAt,
                platform = current.platform.displayName,
                grossFare = current.grossFare,
                distanceKm = current.distanceKm ?: 0.0,
                durationMinutes = current.durationMinutes ?: 0.0,
                origin = current.origin ?: "No detectado",
                destination = current.destination ?: "No detectado",
                offerId = current.id,
                hubOfferId = current.id,
                offerState = OfferState.DETECTADA.name,
                state = OfferState.DETECTADA.name,
                stateUpdatedAt = current.detectedAt
            )
            expireOfferFromHub(oldRecord)
            return handleOfferObserved(
                AgentObservation.OfferObserved(
                    platform = obs.platform,
                    timestamp = obs.timestamp,
                    grossFare = obs.grossFare,
                    distanceKm = obs.distanceKm ?: current.distanceKm,
                    durationMinutes = obs.durationMinutes ?: current.durationMinutes,
                    origin = obs.origin?.takeIf { it.isNotBlank() } ?: current.origin,
                    destination = obs.destination?.takeIf { it.isNotBlank() } ?: current.destination,
                    captureMethod = obs.captureMethod,
                    externalOfferId = obs.externalOfferId ?: current.externalOfferId,
                    rawText = obs.rawText.ifBlank { current.rawText },
                    sourceSignalId = incomingSourceSignal,
                    sourceSnapshotId = obs.sourceSnapshotId,
                    sourceTreeComplete = obs.sourceTreeComplete
                )
            )
        }
        if (knownSourceSignal == null && incomingSourceSignal.isNotBlank() && obs.sourceTreeComplete) {
            sourceSignalByOfferId[current.id] = incomingSourceSignal
        }

        // Cambios de tarifa/ruta dentro de la misma identidad estructural son
        // actualizaciones de la oferta actual, no una nueva instancia.
        val updatedOffer = patched
        synchronized(pendingLock) {
            val idx = _pendingOffers.value.indexOfFirst { it.id == current.id }
            if (idx >= 0) {
                val list = _pendingOffers.value.toMutableList()
                list[idx] = updatedOffer
                _pendingOffers.value = list
            }
            if (_currentOffer.value?.id == updatedOffer.id) {
                _currentOffer.value = updatedOffer
            }
        }
        offerRepository.addOffer(updatedOffer)
        HubTrace.mark(
            "HUB_OFFER_UPDATED",
            updatedOffer.id,
            "platform" to updatedOffer.platform.name,
            "fare" to updatedOffer.grossFare,
            "external" to (obs.externalOfferId ?: "null")
        )
        return updatedOffer
    }

    private fun handleTripAssigned(obs: AgentObservation.TripAssigned) {
        val targetRef = obs.offerRef?.takeIf { it.isNotBlank() }
        val nativeSource = TripLifecycle.nativeSourceFor(obs.platform.name)
        val note = obs.evidence.ifBlank { "Asignación confirmada externamente (${obs.platform.displayName})" }
        scope.launch {
            dbWriteMutex.withLock {
                try {
                    val targetRow = when {
                        obs.tripId != null && obs.tripId > 0L ->
                            db.getActiveTripRows().firstOrNull {
                                it.id == obs.tripId && HubPlatform.fromString(it.platform) == obs.platform
                            }
                        targetRef != null ->
                            db.getActiveTripRows().firstOrNull {
                                HubPlatform.fromString(it.platform) == obs.platform &&
                                    (it.hubOfferId == targetRef || it.offerId == targetRef)
                            }
                        else ->
                            TripLifecycle.activeTrips(db.getActiveTripRows())
                                .firstOrNull {
                                    HubPlatform.fromString(it.platform) == obs.platform &&
                                        OfferState.normalize(it.state, OfferState.ACTIVO) == OfferState.ACTIVO
                                }
                    } ?: return@withLock
                    db.transitionTrip(
                        tripId = targetRow.id,
                        toState = OfferState.ACTIVO,
                        source = nativeSource,
                        actor = TripLifecycle.ACTOR_SYSTEM,
                        isManual = false,
                        note = note,
                        allowCorrection = true
                    )
                    HubTrace.mark(
                        "HUB_TRIP_ASSIGNED",
                        targetRow.hubOfferId.ifBlank { "row:${targetRow.id}" },
                        "platform" to obs.platform.name,
                        "source" to nativeSource
                    )
                } catch (_: Exception) {}
            }
        }
    }

    /**
     * Puerta de admisión única para todas las fuentes (Accessibility/OCR/agentes).
     * La validación + deduplicación + alta en cola se ejecutan en una sección
     * serializada: dos fuentes simultáneas no pueden admitir la misma oferta.
     * Esta capa persiste y publica pendientes; FloatingHubService es el único
     * consumidor que presenta filas durables en la superficie visual.
     */
    @Synchronized
    private fun handleOfferObserved(obs: AgentObservation.OfferObserved): HubOffer? {
        if (obs.platform !in CaptureDispatcher.SUPPORTED_PLATFORMS) {
            return null
        }
        val event = DetectorEvent.OfferDetected(
            platform = obs.platform,
            rawText = obs.rawText,
            sourcePackage = "",
            captureMethod = obs.captureMethod,
            grossFare = obs.grossFare,
            distanceKm = obs.distanceKm,
            durationMinutes = obs.durationMinutes,
            origin = obs.origin,
            destination = obs.destination,
            externalOfferId = obs.externalOfferId,
            dynamicBonus = obs.dynamicBonus,
            passengerRating = obs.passengerRating,
            passengerTrips = obs.passengerTrips,
            passengerVerified = obs.passengerVerified,
            stopsCount = obs.stopsCount,
            pickupDistKm = obs.pickupDistKm,
            pickupMins = obs.pickupMins,
            tripDistKm = obs.tripDistKm,
            tripMins = obs.tripMins
        )
        val validated = OfferValidator.validate(event) ?: run {
            HubTrace.mark(
                "HUB_VALIDATE_REJECT",
                obs.externalOfferId,
                "platform" to obs.platform.name,
                "fare" to obs.grossFare,
                "dist" to obs.distanceKm,
                "mins" to obs.durationMinutes
            )
            return null
        }
        val sourceSignalId = obs.sourceSignalId?.trim().orEmpty()
        val sourceSnapshotId = obs.sourceSnapshotId?.trim().orEmpty()
        val presenceSignature = OfferPresenceSignature.create(
            platform = obs.platform,
            fare = obs.grossFare,
            origin = obs.origin,
            destination = obs.destination
        )
        val admission = centralOfferEvaluator.evaluate(
            CentralOfferObservation(
                platform = obs.platform,
                sourceSignalId = sourceSignalId,
                signature = presenceSignature,
                state = SourceSignalState.VISIBLE,
                snapshotId = sourceSnapshotId,
                treeComplete = obs.sourceTreeComplete,
                captureMethod = obs.captureMethod
            )
        )
        if (admission != CentralOfferDecision.ADMIT_NEW_INSTANCE) {
            HubTrace.mark(
                "CENTRAL_EVALUATOR_BLOCK",
                sourceSignalId.ifBlank { obs.externalOfferId },
                "platform" to obs.platform.name,
                "decision" to admission.name,
                "snapshot" to sourceSnapshotId.ifBlank { "<missing>" },
                "treeComplete" to obs.sourceTreeComplete,
                "capture" to obs.captureMethod.name
            )
            return null
        }

        // La identidad de instancia ya fue resuelta por CentralOfferEvaluator.
        // No volver a bloquear por firma funcional: una señal idéntica reaparecida
        // tras dos ausencias completas debe poder admitirse como nueva instancia.

        val shownOffer = validated.copy(
            state = TripStateManager.transition(validated.state, OfferState.DETECTADA)
        )
        val provisionalRecord = TripRecord(
            timestamp = shownOffer.detectedAt,
            platform = shownOffer.platform.displayName,
            grossFare = shownOffer.grossFare,
            distanceKm = shownOffer.distanceKm ?: 0.0,
            durationMinutes = shownOffer.durationMinutes ?: 0.0,
            dynamicBonus = shownOffer.dynamicBonus,
            origin = shownOffer.origin ?: "No detectado",
            destination = shownOffer.destination ?: "No detectado",
            netProfit = shownOffer.grossFare,
            decision = "PROFITABLE",
            rawTextSnippet = shownOffer.rawText,
            passengerRating = shownOffer.passengerRating ?: 0.0,
            passengerTrips = shownOffer.passengerTrips ?: -1,
            passengerVerified = shownOffer.passengerVerified,
            stopsCount = shownOffer.stopsCount,
            pickupDistKm = shownOffer.pickupDistKm,
            pickupMins = shownOffer.pickupMins,
            tripDistKm = shownOffer.tripDistKm,
            tripMins = shownOffer.tripMins,
            offerId = shownOffer.id,
            hubOfferId = shownOffer.id,
            offerState = OfferState.DETECTADA.name,
            captureMethod = shownOffer.captureMethod.name,
            state = OfferState.DETECTADA.name,
            stateSource = TripLifecycle.SOURCE_DETECCION,
            stateUpdatedAt = shownOffer.detectedAt
        )

        offerRepository.addOffer(shownOffer)
        sourceSignalByOfferId[shownOffer.id] = sourceSignalId
        enqueuePendingOffer(shownOffer, provisionalRecord)

        HubTrace.mark(
            "HUB_OFFER",
            shownOffer.id,
            "platform" to shownOffer.platform.name,
            "fare" to shownOffer.grossFare,
            "external" to (obs.externalOfferId ?: "null"),
            "method" to shownOffer.captureMethod.name,
            "queueSize" to _pendingOffers.value.size
        )

        scope.launch {
            val sourcePersisted = dbWriteMutex.withLock {
                runCatching {
                    db.persistSourceSignal(
                        shownOffer.platform,
                        sourceSignalId,
                        shownOffer.id,
                        shownOffer.detectedAt
                    )
                }.isSuccess
            }
            if (!sourcePersisted) {
                removePendingOffer(shownOffer.id)
                HubTrace.mark(
                    "HUB_ADMISSION_ABORTED",
                    shownOffer.id,
                    "reason" to "source_signal_persistence_failed"
                )
                return@launch
            }
            val config = com.example.data.local.PreferencesManager.getInstance(appContext).getConfig()
            val realFix = com.example.domain.geo.GeoLocationHelper.getRealDriverLocation(appContext)
            val calculated = com.example.domain.ProfitCalculator.calculate(
                grossFare = shownOffer.grossFare,
                distanceKm = shownOffer.distanceKm ?: 0.0,
                durationMinutes = shownOffer.durationMinutes ?: 0.0,
                dynamicBonus = shownOffer.dynamicBonus,
                config = config,
                platform = shownOffer.platform.displayName,
                origin = shownOffer.origin ?: "",
                destination = shownOffer.destination ?: "",
                stopsCount = shownOffer.stopsCount,
                passengerRating = shownOffer.passengerRating ?: 0.0,
                passengerTrips = shownOffer.passengerTrips ?: -1,
                passengerVerified = shownOffer.passengerVerified,
                uberDistanceMode = config.uberDistanceCalculationMode,
                pickupDistKm = shownOffer.pickupDistKm,
                pickupMins = shownOffer.pickupMins,
                tripDistKm = shownOffer.tripDistKm,
                tripMins = shownOffer.tripMins,
                rawText = shownOffer.rawText
            ).let { calc ->
                if (realFix != null) {
                    calc.copy(driverLat = realFix.lat, driverLng = realFix.lng)
                } else {
                    calc
                }
            }
            val persistStartedAt = System.nanoTime()
            val persisted = dbWriteMutex.withLock {
                try {
                    db.persistDetectedOffer(shownOffer, calculated)
                } catch (_: Exception) {
                    null
                }
            }
            HubTrace.mark(
                "HUB_PERSIST",
                shownOffer.id,
                "rowId" to (persisted?.id ?: "null"),
                "ms" to (System.nanoTime() - persistStartedAt) / 1_000_000L,
                "ok" to (persisted != null)
            )
            if (persisted == null) {
                // Sin identidad fuente durable no existe una admisión válida.
                // Se conserva la señal central activa hasta que el watcher
                // confirme su ausencia; no se abre ninguna superficie HUB.
                removePendingOffer(shownOffer.id)
                HubTrace.mark(
                    "HUB_ADMISSION_ABORTED",
                    shownOffer.id,
                    "reason" to "source_signal_or_offer_persistence_failed"
                )
                return@launch
            }
            try {
                val tripRecord = calculated.copy(
                    id = persisted?.id ?: 0L,
                    offerId = shownOffer.id,
                    hubOfferId = shownOffer.id,
                    offerState = OfferState.DETECTADA.name,
                    captureMethod = shownOffer.captureMethod.name,
                    state = OfferState.DETECTADA.name,
                    stateSource = TripLifecycle.SOURCE_DETECCION,
                    stateUpdatedAt = shownOffer.detectedAt
                )
                updatePendingRecordIfStillQueued(shownOffer.id, tripRecord)
                val formattedGross = com.example.domain.CurrencyFormatter.format(tripRecord.grossFare, config)
                val formattedNet = com.example.domain.CurrencyFormatter.format(tripRecord.netProfit, config)
                com.example.domain.LiveOfferAssistant.recordDiagnostic(
                    com.example.domain.DiagnosticLog(
                        timestamp = shownOffer.detectedAt,
                        sourcePackage = shownOffer.captureMethod.name,
                        summary = "${shownOffer.platform.displayName}: $formattedGross -> Ganancia: $formattedNet (${tripRecord.distanceKm}km / ${tripRecord.durationMinutes.toInt()}min)",
                        isSuccess = true
                    )
                )
                if (isOfferStillPending(shownOffer.id)) {
                    com.example.domain.LiveOfferAssistant.triggerOfferFeedback(appContext, tripRecord, config)
                }
                mainHandler.post {
                    // Ensure the sole presentation owner is observing the durable
                    // pending-offer flow, including when overlay permission was
                    // granted after the app's first launch.
                    com.example.domain.FloatingHubService.ensureStarted(appContext)
                    HubTrace.mark(
                        "HUB_PRESENTATION_READY",
                        shownOffer.id,
                        "rowId" to tripRecord.id,
                        "delayMs" to (System.currentTimeMillis() - shownOffer.detectedAt),
                        "presentationOwner" to "FloatingHubService.pendingOfferRecords"
                    )
                    if (isOfferStillPending(shownOffer.id) && shownOffer.platform == HubPlatform.UBER) {
                        com.example.domain.TripOfferAccessibilityService.instance
                            ?.startUberOfferWatcherIfNeeded(shownOffer.id)
                    }
                }
            } catch (_: Exception) {}
        }
        return shownOffer
    }

    /**
     * Acepta una oferta concreta por ID o fila, sin sobrescribir ni bloquear otros
     * viajes activos en curso en otras plataformas. Pasa directamente a ACTIVO (ASIGNADO).
     */
    fun acceptOffer(
        offerId: String? = null,
        tripRecord: TripRecord? = null,
        source: String = TripLifecycle.SOURCE_HUD,
        actor: String = TripLifecycle.ACTOR_DRIVER,
        isManual: Boolean = true,
        note: String = ""
    ): HubTrip? {
        val targetId = offerId?.takeIf { it.isNotBlank() }
            ?: tripRecord?.let { it.hubOfferId.ifBlank { it.offerId } }?.takeIf { it.isNotBlank() }
            ?: _currentOffer.value?.id

        val offer = synchronized(pendingLock) {
            // Si llega un ID explícito, jamás sustituirlo por la oferta actual:
            // eso podría aceptar accidentalmente otra oferta de la cola.
            val candidate = if (targetId != null) {
                val inMemoryOffer = offerRepository.getAll().firstOrNull { it.id == targetId }
                _pendingOffers.value.firstOrNull { it.id == targetId }
                    ?: inMemoryOffer?.takeIf { it.state == OfferState.DETECTADA }
                    // El TripRecord de una ventana puede estar obsoleto. Solo usarlo
                    // si el repositorio todavía no conoce esa identidad; si ya existe
                    // una decisión terminal (RECHAZADA/EXPIRADA/ACTIVO), nunca permitir
                    // que una ventana vieja la resucite con su copia DETECTADA.
                    ?: if (inMemoryOffer == null) {
                        tripRecord?.takeIf {
                            (it.hubOfferId == targetId || it.offerId == targetId) &&
                                OfferState.normalize(it.state, OfferState.DETECTADA) == OfferState.DETECTADA
                        }?.toHubOffer()
                    } else null
            } else {
                _currentOffer.value ?: tripRecord?.toHubOffer()
            }
            if (candidate == null ||
                OfferState.normalize(candidate.state.name, OfferState.DETECTADA) != OfferState.DETECTADA ||
                candidate.id in acceptingOfferIds ||
                candidate.id in rejectingOfferIds
            ) {
                null
            } else {
                // Aceptación y rechazo compiten por la misma identidad. El primer
                // callback que toma el lock gana; el opuesto tardío no puede revertirlo.
                acceptingOfferIds.add(candidate.id)
                candidate
            }
        } ?: run {
            HubTrace.mark("HUB_ACCEPT", targetId, "result" to "sin_oferta_o_aceptacion_en_curso")
            return null
        }

        val offerAge = System.currentTimeMillis() - offer.detectedAt
        if (offerAge > currentOfferTtlMs && tripRecord == null) {
            synchronized(pendingLock) { acceptingOfferIds.remove(offer.id) }
            removePendingOffer(offer.id)
            HubTrace.mark(
                "HUB_ACCEPT",
                offer.id,
                "result" to "oferta_vencida",
                "ageMs" to offerAge
            )
            return null
        }

        val queuedPosition = synchronized(pendingLock) {
            _pendingOffers.value.indexOfFirst { it.id == offer.id }.takeIf { it >= 0 }
                ?: _pendingOffers.value.size
        }
        val queuedRecord = synchronized(pendingLock) {
            _pendingOfferRecords.value.firstOrNull {
                it.hubOfferId == offer.id || it.offerId == offer.id
            }
        } ?: tripRecord
        val acceptedOffer = offer.copy(
            state = TripStateManager.transition(offer.state, OfferState.ACTIVO)
        )
        offerRepository.updateOfferState(offer.id, acceptedOffer.state)
        removePendingOffer(offer.id)

        val trip = tripManager.buildAcceptedTrip(acceptedOffer, initialState = OfferState.ACTIVO)
        val resolvedNote = note.ifBlank {
            if (isManual) "Aceptada desde Conductores Pro ($source)"
            else "Aceptación detectada en app nativa ($source)"
        }

        scope.launch {
            val ok = dbWriteMutex.withLock {
                try {
                    if (tripRecord != null && tripRecord.id > 0L) {
                        db.markOfferAcceptedByRecord(
                            trip = tripRecord.copy(
                                offerId = offer.id,
                                hubOfferId = offer.id,
                                state = OfferState.ACTIVO.name,
                                offerState = OfferState.ACTIVO.name
                            ),
                            source = source,
                            actor = actor,
                            isManual = isManual,
                            note = resolvedNote
                        ) > 0L
                    } else {
                        val acceptedById = db.markOfferAccepted(
                            offerId = offer.id,
                            source = source,
                            actor = actor,
                            isManual = isManual,
                            note = resolvedNote
                        )
                        if (!acceptedById) {
                            val fallbackRow = db.persistDetectedOffer(acceptedOffer, stateSource = source)
                            if (fallbackRow != null) {
                                db.markOfferAcceptedByRecord(
                                    trip = fallbackRow,
                                    source = source,
                                    actor = actor,
                                    isManual = isManual,
                                    note = resolvedNote
                                ) > 0L
                            } else {
                                false
                            }
                        } else {
                            true
                        }
                    }
                } catch (_: Exception) {
                    false
                }
            }
            if (ok) {
                com.example.domain.TripOfferAccessibilityService.instance
                    ?.onOfferAcceptedFromHub(offer.platform.displayName, offer.id)
                // La oferta sale de la cola únicamente después de confirmar Room.
                removePendingOffer(offer.id)
                val activeRow = runCatching {
                    db.getActiveTripRows().firstOrNull {
                        it.offerId == offer.id || it.hubOfferId == offer.id
                    }
                }.getOrNull()
                if (activeRow != null) {
                    com.example.domain.MultiAppTripManager.onTripAccepted(
                        appContext,
                        activeRow.platform,
                        activeRow
                    )
                    if (activeRow.distanceKm > 0.0) {
                        com.example.domain.FuelReminderHelper.onTripDistanceCompleted(
                            appContext,
                            activeRow.distanceKm
                        )
                    }
                }
            } else {
                // Si falla Room, restaurar la oferta en la cola para que no se pierda.
                val restored = offer.copy(state = OfferState.DETECTADA)
                offerRepository.updateOfferState(offer.id, OfferState.DETECTADA)
                val record = queuedRecord ?: TripRecord(
                    timestamp = offer.detectedAt,
                    platform = offer.platform.displayName,
                    grossFare = offer.grossFare,
                    distanceKm = offer.distanceKm ?: 0.0,
                    durationMinutes = offer.durationMinutes ?: 0.0,
                    origin = offer.origin ?: "No detectado",
                    destination = offer.destination ?: "No detectado",
                    offerId = offer.id,
                    hubOfferId = offer.id,
                    state = OfferState.DETECTADA.name,
                    offerState = OfferState.DETECTADA.name
                )
                restorePendingOfferAtPosition(restored, record, queuedPosition)
            }
            synchronized(pendingLock) { acceptingOfferIds.remove(offer.id) }
            HubTrace.mark(
                "HUB_ACCEPT",
                offer.id,
                "result" to if (ok) "ok" else "persistencia_fallida_reintentable",
                "tripId" to trip.id,
                "source" to source,
                "isManual" to isManual,
                "rowAccepted" to ok
            )
        }
        return trip
    }

    fun acceptCurrentOffer(
        source: String = TripLifecycle.SOURCE_HUD,
        actor: String = TripLifecycle.ACTOR_DRIVER,
        isManual: Boolean = true,
        note: String = ""
    ): HubTrip? = acceptOffer(
        offerId = _currentOffer.value?.id,
        source = source,
        actor = actor,
        isManual = isManual,
        note = note
    )

    fun acceptPendingOfferForPlatform(
        platform: HubPlatform,
        offerRef: String? = null,
        source: String = TripLifecycle.nativeSourceFor(platform.name),
        actor: String = TripLifecycle.ACTOR_SYSTEM,
        isManual: Boolean = false,
        note: String = ""
    ): HubTrip? {
        val candidate = synchronized(pendingLock) {
            if (!offerRef.isNullOrBlank()) {
                _pendingOffers.value.firstOrNull { it.platform == platform && it.id == offerRef }
            } else {
                // Sin identidad externa no elegir arbitrariamente la última: solo es
                // seguro aceptar cuando existe exactamente una oferta pendiente.
                _pendingOffers.value.filter { it.platform == platform }.singleOrNull()
            }
        } ?: run {
            HubTrace.mark(
                "HUB_ACCEPT_AMBIGUOUS",
                offerRef,
                "platform" to platform.name,
                "pendingCount" to synchronized(pendingLock) { _pendingOffers.value.count { it.platform == platform } }
            )
            return null
        }
        return acceptOffer(
            offerId = candidate.id,
            source = source,
            actor = actor,
            isManual = isManual,
            note = note
        )
    }

    fun startTripFromHub(trip: TripRecord) {
        val offerRef = trip.hubOfferId.ifBlank { trip.offerId }
        scope.launch {
            dbWriteMutex.withLock {
                try {
                    db.markOfferStartedByIdOrRow(offerRef, trip.id)
                    HubTrace.mark("HUB_START_TRIP", offerRef.ifBlank { "row:${trip.id}" }, "platform" to trip.platform)
                } catch (_: Exception) {}
            }
        }
    }

    /**
     * Transiciona pasivamente de ACTIVO (ASIGNADO) a EN_CURSO el primer viaje
     * en cola FIFO para la plataforma indicada, siempre que:
     * - No exista ya otro viaje EN_CURSO en esa misma plataforma.
     * - La señal de navegación sea posterior a la última finalización registrada.
     */
    suspend fun markFirstAssignedTripInProgress(
        platform: HubPlatform,
        evidence: String,
        signalTimestamp: Long = System.currentTimeMillis(),
        signalUptimeMs: Long? = null,
        offerRef: String? = null,
        tripId: Long? = null
    ): Boolean {
        if (!com.example.hub.detector.CaptureDispatcher.isSignalSubsequentToFinish(
                platform = platform,
                signalTimestamp = signalTimestamp,
                signalUptimeMs = signalUptimeMs
            )
        ) {
            return false
        }
        return dbWriteMutex.withLock {
            try {
                val orderedActive = TripLifecycle.activeTrips(db.getActiveTripRows())
                    .filter { HubPlatform.fromString(it.platform) == platform }
                val hasEnCurso = orderedActive.any {
                    OfferState.normalize(it.state, OfferState.ACTIVO) == OfferState.EN_CURSO
                }
                if (hasEnCurso) return@withLock false
                val assignedRows = orderedActive.filter {
                    OfferState.normalize(it.state, OfferState.ACTIVO) == OfferState.ACTIVO
                }
                val nextAssigned = when {
                    tripId != null && tripId > 0L -> assignedRows.firstOrNull { it.id == tripId }
                    !offerRef.isNullOrBlank() -> assignedRows.firstOrNull {
                        it.hubOfferId == offerRef || it.offerId == offerRef
                    }
                    else -> assignedRows.firstOrNull() // FIFO explícito cuando la plataforma no aporta ID.
                } ?: return@withLock false
                val offerRef = nextAssigned.hubOfferId.ifBlank { nextAssigned.offerId }
                val started = db.markOfferStartedByIdOrRow(offerRef, nextAssigned.id)
                if (started) {
                    HubTrace.mark(
                        "HUB_PASSIVE_START_ASSIGNED",
                        offerRef.ifBlank { "row:${nextAssigned.id}" },
                        "platform" to platform.name,
                        "tripId" to nextAssigned.id,
                        "evidence" to evidence
                    )
                }
                started
            } catch (_: Exception) {
                false
            }
        }
    }

    suspend fun finalizeTripFromHub(
        trip: TripRecord,
        collectedFare: Double? = null,
        note: String = "Viaje finalizado desde HUB"
    ): HubTripActionResult = dbWriteMutex.withLock {
        var tripFinalized = false
        var fifoPromotionFailed = false
        try {
            val platform = HubPlatform.fromString(trip.platform)
            val activeRows = db.getActiveTripRows()
            val target = if (trip.id > 0L) {
                activeRows.firstOrNull { it.id == trip.id }
            } else {
                platform?.let { requested ->
                    activeRows.filter { HubPlatform.fromString(it.platform) == requested }.singleOrNull()
                }
            }
            if (target == null) {
                HubTrace.mark(
                    "HUB_FINALIZE_FROM_HUD",
                    trip.offerId.ifBlank { "row:${trip.id}" },
                    "result" to "viaje_ya_no_activo_o_no_encontrado"
                )
                return@withLock HubTripActionResult(success = false)
            }
            if (TripLifecycle.normalizeState(target.state) != OfferState.EN_CURSO) {
                HubTrace.mark(
                    "HUB_FINALIZE_FROM_HUD",
                    trip.offerId.ifBlank { "row:${trip.id}" },
                    "result" to "solo_se_puede_finalizar_el_viaje_en_curso",
                    "state" to target.state
                )
                return@withLock HubTripActionResult(success = false)
            }
            val confirmedFare = collectedFare?.takeIf {
                it.isFinite() && it >= target.grossFare
            } ?: run {
                HubTrace.mark(
                    "HUB_FINALIZE_FROM_HUD",
                    trip.offerId.ifBlank { "row:${trip.id}" },
                    "result" to "importe_cobrado_no_confirmado_o_inferior_al_ofrecido"
                )
                return@withLock HubTripActionResult(success = false)
            }

            val result = db.transitionTrip(
                tripId = target.id,
                toState = OfferState.FINALIZADO,
                source = TripLifecycle.SOURCE_HUD,
                actor = TripLifecycle.ACTOR_DRIVER,
                isManual = true,
                note = note,
                collectedFare = confirmedFare,
                allowCorrection = false
            )
            if (result.isFailure) {
                HubTrace.mark(
                    "HUB_FINALIZE_FROM_HUD",
                    trip.offerId.ifBlank { "row:${trip.id}" },
                    "result" to "transicion_rechazada",
                    "error" to (result.exceptionOrNull()?.message ?: "desconocido")
                )
                return@withLock HubTripActionResult(success = false)
            }
            tripFinalized = true

            if (platform != null) {
                CaptureDispatcher.recordTripFinished(platform, System.currentTimeMillis())
            }

            // Promover FIFO solo después de confirmar en Room el cierre del viaje actual.
            val remainingRows = db.getActiveTripRows()
            // Cada plataforma mantiene su propio viaje en curso y su propia cola FIFO.
            // Una carrera activa de DiDi/Cabify no debe bloquear Uber ni viceversa.
            // Si no podemos resolver la plataforma de origen, no promovemos otra plataforma.
            val samePlatformRows = platform?.let { requestedPlatform ->
                remainingRows.filter { HubPlatform.fromString(it.platform) == requestedPlatform }
            }.orEmpty()
            val hasTripInProgress = samePlatformRows.any {
                TripLifecycle.normalizeState(it.state) == OfferState.EN_CURSO
            }
            if (!hasTripInProgress) {
                val nextQueued = TripLifecycle.activeTrips(samePlatformRows).firstOrNull {
                    TripLifecycle.normalizeState(it.state) == OfferState.ACTIVO
                }
                if (nextQueued != null) {
                    val promotion = db.transitionTrip(
                        tripId = nextQueued.id,
                        toState = OfferState.EN_CURSO,
                        source = TripLifecycle.SOURCE_HUD,
                        actor = TripLifecycle.ACTOR_SYSTEM,
                        isManual = false,
                        note = "Promoción FIFO tras confirmar el cobro del viaje #${target.id}",
                        allowCorrection = false
                    )
                    if (promotion.isFailure) {
                        fifoPromotionFailed = true
                        HubTrace.mark(
                            "HUB_FIFO_PROMOTION",
                            nextQueued.offerId.ifBlank { "row:${nextQueued.id}" },
                            "result" to "error",
                            "error" to (promotion.exceptionOrNull()?.message ?: "desconocido")
                        )
                    }
                }
            }
            val remaining = runCatching {
                TripLifecycle.selectActiveTrip(db.getActiveTripRows())
            }.getOrNull()
            com.example.domain.MultiAppTripManager.releaseIndicatorsOnly(appContext, remaining)
            HubTrace.mark(
                "HUB_FINALIZE_FROM_HUD",
                trip.offerId.ifBlank { "row:${trip.id}" },
                "platform" to trip.platform,
                "result" to if (fifoPromotionFailed) "finalizado_fifo_error" else "ok",
                "tripId" to target.id
            )
            HubTripActionResult(success = true, partial = fifoPromotionFailed)
        } catch (error: Exception) {
            HubTrace.mark(
                "HUB_FINALIZE_FROM_HUD",
                trip.offerId.ifBlank { "row:${trip.id}" },
                "result" to "error",
                "message" to (error.message ?: error.javaClass.simpleName)
            )
            HubTripActionResult(success = false, partial = tripFinalized)
        }
    }

    suspend fun notAssignedTripFromHub(
        trip: TripRecord,
        note: String = "No asignado reportado desde HUB"
    ): HubTripActionResult = dbWriteMutex.withLock {
        try {
            if (trip.id <= 0L) return@withLock HubTripActionResult(success = false)
            val transition = db.transitionTrip(
                tripId = trip.id,
                toState = OfferState.NO_ASIGNADA,
                source = TripLifecycle.SOURCE_HUD,
                actor = TripLifecycle.ACTOR_DRIVER,
                isManual = true,
                note = note,
                allowCorrection = true
            )
            if (transition.isFailure) return@withLock HubTripActionResult(success = false)
            val remaining = db.getActiveTripRows().firstOrNull()
            com.example.domain.MultiAppTripManager.releaseIndicatorsOnly(appContext, remaining)
            HubTrace.mark("HUB_NOT_ASSIGNED_FROM_HUD", trip.offerId.ifBlank { "row:${trip.id}" }, "platform" to trip.platform)
            HubTripActionResult(success = true)
        } catch (error: Exception) {
            HubTrace.mark(
                "HUB_NOT_ASSIGNED_FROM_HUD",
                trip.offerId.ifBlank { "row:${trip.id}" },
                "result" to "error",
                "message" to (error.message ?: error.javaClass.simpleName)
            )
            HubTripActionResult(success = false)
        }
    }

    suspend fun cancelTripFromHub(
        trip: TripRecord,
        note: String = "Viaje cancelado desde HUB"
    ): HubTripActionResult = dbWriteMutex.withLock {
        try {
            if (trip.id <= 0L) return@withLock HubTripActionResult(success = false)
            val transition = db.transitionTrip(
                tripId = trip.id,
                toState = OfferState.CANCELADA,
                source = TripLifecycle.SOURCE_HUD,
                actor = TripLifecycle.ACTOR_DRIVER,
                isManual = true,
                note = note,
                allowCorrection = true
            )
            if (transition.isFailure) return@withLock HubTripActionResult(success = false)
            val remaining = db.getActiveTripRows().firstOrNull()
            com.example.domain.MultiAppTripManager.releaseIndicatorsOnly(appContext, remaining)
            HubTrace.mark("HUB_CANCEL_FROM_HUD", trip.offerId.ifBlank { "row:${trip.id}" }, "platform" to trip.platform)
            HubTripActionResult(success = true)
        } catch (error: Exception) {
            HubTrace.mark(
                "HUB_CANCEL_FROM_HUD",
                trip.offerId.ifBlank { "row:${trip.id}" },
                "result" to "error",
                "message" to (error.message ?: error.javaClass.simpleName)
            )
            HubTripActionResult(success = false)
        }
    }

    fun rejectCurrentOffer() {
        rejectOffer(null)
    }

    /**
     * Rechaza la oferta identificada por `offerRef` sin tocar las demás ofertas
     * pendientes de otras plataformas ni el viaje activo.
     */
    fun rejectOffer(offerRef: String?): Boolean {
        val offer = synchronized(pendingLock) {
            val candidate = if (offerRef != null) {
                _pendingOffers.value.firstOrNull { it.id == offerRef }
                    ?: offerRepository.getAll().firstOrNull {
                        it.id == offerRef && it.state == OfferState.DETECTADA
                    }
            } else {
                _currentOffer.value
            }
            if (candidate == null ||
                candidate.id in rejectingOfferIds ||
                candidate.id in acceptingOfferIds ||
                OfferState.normalize(candidate.state.name, OfferState.DETECTADA) != OfferState.DETECTADA
            ) {
                null
            } else {
                rejectingOfferIds.add(candidate.id)
                candidate
            }
        } ?: run {
            HubTrace.mark("HUB_REJECT", offerRef, "result" to "sin_oferta_o_decision_en_curso")
            return false
        }

        val queuedPosition = synchronized(pendingLock) {
            _pendingOffers.value.indexOfFirst { it.id == offer.id }.takeIf { it >= 0 }
                ?: _pendingOffers.value.size
        }
        val queuedRecord = synchronized(pendingLock) {
            _pendingOfferRecords.value.firstOrNull {
                it.hubOfferId == offer.id || it.offerId == offer.id
            }
        }
        removePendingOffer(offer.id)

        scope.launch {
            val ok = dbWriteMutex.withLock {
                try {
                    val marked = db.markOfferRejected(offer.id)
                    if (marked) {
                        true
                    } else {
                        // Puede ocurrir si la detección aún no terminó de persistir.
                        val rejected = offer.copy(
                            state = OfferState.RECHAZADA,
                            stateUpdatedAt = System.currentTimeMillis()
                        )
                        val fallbackRow = db.persistDetectedOffer(
                            offer = rejected,
                            stateSource = TripLifecycle.SOURCE_HUD
                        )
                        fallbackRow != null && db.markOfferRejected(offer.id, fallbackRow.id)
                    }
                } catch (_: Exception) {
                    false
                }
            }
            if (ok) {
                val rejectedOffer = offer.copy(
                    state = TripStateManager.transition(offer.state, OfferState.RECHAZADA),
                    stateUpdatedAt = System.currentTimeMillis()
                )
                deduplicator.markRejected(rejectedOffer)
                offerRepository.updateOfferState(offer.id, rejectedOffer.state)
            } else {
                // La oferta vuelve a la cola si Room no pudo registrar el rechazo.
                val record = queuedRecord ?: TripRecord(
                    timestamp = offer.detectedAt,
                    platform = offer.platform.displayName,
                    grossFare = offer.grossFare,
                    distanceKm = offer.distanceKm ?: 0.0,
                    durationMinutes = offer.durationMinutes ?: 0.0,
                    origin = offer.origin ?: "No detectado",
                    destination = offer.destination ?: "No detectado",
                    offerId = offer.id,
                    hubOfferId = offer.id,
                    state = OfferState.DETECTADA.name,
                    offerState = OfferState.DETECTADA.name
                )
                restorePendingOfferAtPosition(offer.copy(state = OfferState.DETECTADA), record, queuedPosition)
            }
            synchronized(pendingLock) { rejectingOfferIds.remove(offer.id) }
            HubTrace.mark(
                "HUB_REJECT",
                offer.id,
                "result" to if (ok) "ok" else "persistencia_fallida_oferta_conservada",
                "rowRejected" to ok
            )
        }
        return true
    }

    fun rejectOfferFromHub(trip: TripRecord): Boolean {
        // El callback de una ventana puede llegar tarde: nunca debe rechazar una
        // oferta que ya fue aceptada ni mutar el estado en memoria por fuera del
        // camino serializado de rejectOffer().
        val offerRef = trip.hubOfferId.ifBlank { trip.offerId }
            .takeIf { it.isNotBlank() }
            ?: run {
                HubTrace.mark("HUB_REJECT_FROM_HUD", null, "result" to "identidad_vacia")
                return false
            }
        val rejected = rejectOffer(offerRef)
        HubTrace.mark(
            "HUB_REJECT_FROM_HUD",
            offerRef,
            "result" to if (rejected) "delegado_a_rechazo_atomico" else "ignorado_por_estado_o_decision_previa",
            "rowId" to trip.id
        )
        return rejected
    }

    fun expireOfferFromHub(trip: TripRecord) {
        val offerRef = trip.hubOfferId.ifBlank { trip.offerId }
        val targetOffer = resolveOfferForRecord(trip, offerRef)
        deduplicator.markRejected(targetOffer)
        offerRepository.updateOfferState(
            targetOffer.id,
            TripStateManager.transition(targetOffer.state, OfferState.EXPIRADA)
        )
        removeMatchingPendingOffer(targetOffer)
        scope.launch {
            val ok = dbWriteMutex.withLock {
                try {
                    db.markOfferExpired(offerRef, trip.id)
                } catch (_: Exception) {
                    false
                }
            }
            HubTrace.mark("HUB_EXPIRE_FROM_HUD", offerRef.ifBlank { "row:${trip.id}" }, "rowExpired" to ok)
        }
    }

    fun markOfferSuppressedFromUi(
        trip: TripRecord,
        toState: OfferState = OfferState.RECHAZADA
    ) {
        val offerRef = trip.hubOfferId.ifBlank { trip.offerId }
        val targetOffer = resolveOfferForRecord(trip, offerRef)
        deduplicator.markRejected(targetOffer)
        offerRepository.updateOfferState(
            targetOffer.id,
            TripStateManager.transition(targetOffer.state, toState)
        )
        removeMatchingPendingOffer(targetOffer)
    }

    /**
     * Finaliza únicamente el viaje identificado por la observación nativa.
     * Si no llega identidad, exige un único EN_CURSO. Los ACTIVO encadenados
     * nunca se finalizan automáticamente: pueden estar esperando su turno.
     */
    /**
     * La señal nativa de fin no cierra el viaje por sí sola.
     * El conductor confirma el importe cobrado desde HUB 2 antes de
     * registrar FINALIZADO y promover el siguiente viaje de la cola.
     */
    private fun finishTripFromObservation(obs: AgentObservation.TripCompletionObserved) {
        HubTrace.mark(
            "HUB_COMPLETION_OBSERVED_AWAITING_DRIVER_CONFIRMATION",
            obs.offerRef ?: "trip:${obs.tripId ?: 0L}",
            "platform" to obs.platform.name,
            "tripId" to (obs.tripId ?: 0L),
            "evidence" to obs.evidence
        )
    }

    private suspend fun restorePendingOffersFromRoom() {
        val now = System.currentTimeMillis()
        val rows = db.getAllTripsSnapshot()
        val activeSourceSignals = db.getActiveSourceSignals()
        activeSourceSignals.forEach { signal ->
            val platform = HubPlatform.fromString(signal.platform) ?: return@forEach
            val linkedRow = rows.firstOrNull { row ->
                signal.offerId.isNotBlank() &&
                    (row.hubOfferId == signal.offerId || row.offerId == signal.offerId)
            }
            val restoredSignature = linkedRow?.let { row ->
                com.example.hub.detector.OfferPresenceSignature.create(
                    platform = platform,
                    fare = row.grossFare,
                    origin = row.origin,
                    destination = row.destination
                )
            }
            val restoredMethod = linkedRow?.captureMethod
                ?.let { runCatching { CaptureMethod.valueOf(it) }.getOrNull() }
            centralOfferEvaluator.restoreActive(
                platform = platform,
                sourceSignalId = signal.sourceSignalId,
                signature = restoredSignature,
                captureMethod = restoredMethod
            )
            if (signal.offerId.isNotBlank()) {
                sourceSignalByOfferId[signal.offerId] = signal.sourceSignalId
            }
        }
        val recentRows = rows.filter { now - it.timestamp in 0..currentOfferTtlMs }
        // Las pendientes vigentes se restauran en la cola Y se siembran en el
        // deduplicador: así no quedan invisibles y tampoco se duplican al releerlas.
        // Los estados no pendientes conservan la ventana histórica de 24 horas.
        deduplicator.seed(
            rows.asSequence()
                .filter { row ->
                    val state = OfferState.normalize(row.offerState.ifBlank { row.state }, OfferState.DETECTADA)
                    val age = now - row.timestamp
                    // Solo las ofertas pendientes vencen por TTL. Los estados terminales
                    // se conservan como firmas históricas para deduplicar sin ventana temporal.
                    state != OfferState.DETECTADA || age in 0..currentOfferTtlMs
                }
                .mapNotNull { it.toHubOffer() }
                .toList()
        )
        val pendingRows = recentRows
            .filter { OfferState.normalize(it.offerState.ifBlank { it.state }, OfferState.DETECTADA) == OfferState.DETECTADA }
            .sortedBy { it.timestamp }
        synchronized(pendingLock) {
            val restored = pendingRows.mapNotNull { row ->
                val offer = row.toHubOffer() ?: return@mapNotNull null
                if (offer.grossFare <= 0.0 || offer.id.isBlank()) return@mapNotNull null
                val canonicalRecord = if (row.hubOfferId.isBlank() && row.offerId.isBlank()) {
                    row.copy(offerId = offer.id, hubOfferId = offer.id)
                } else {
                    row
                }
                offer to canonicalRecord
            }
            _pendingOffers.value = restored.map { it.first }
            _pendingOfferRecords.value = restored.map { it.second }
            _currentOffer.value = restored.lastOrNull()?.first
        }
        val staleDetectedRows = rows.filter {
            OfferState.normalize(it.offerState.ifBlank { it.state }, OfferState.DETECTADA) == OfferState.DETECTADA &&
                now - it.timestamp > currentOfferTtlMs
        }
        for (row in staleDetectedRows) {
            val ref = row.hubOfferId.ifBlank { row.offerId }
            runCatching {
                dbWriteMutex.withLock { db.markOfferExpired(ref, row.id) }
            }
        }
        HubTrace.mark(
            "HUB_PENDING_RESTORED",
            null,
            "restored" to synchronized(pendingLock) { _pendingOffers.value.size },
            "expired" to staleDetectedRows.size
        )
    }

    fun finishActiveTripForPlatform(
        platform: HubPlatform,
        actualCollectedFare: Double? = null,
        note: String = "Fin de viaje detectado (${platform.displayName})",
        onFinished: ((HubTrip?) -> Unit)? = null
    ) {
        scope.launch {
            val finished = tripManager.finishActiveTrip(
                platform = platform,
                actualCollectedFare = actualCollectedFare,
                note = note
            )
            HubTrace.mark(
                "HUB_FINISH_PLATFORM",
                finished?.offerId,
                "platform" to platform.name,
                "tripId" to (finished?.id ?: "null"),
                "ok" to (finished != null)
            )
            onFinished?.invoke(finished)
        }
    }

    fun finishActiveTrip(actualCollectedFare: Double? = null, onFinished: ((HubTrip?) -> Unit)? = null) {
        scope.launch {
            val activeBefore = activeTrip.value
            val finished = tripManager.finishActiveTrip(
                platform = activeBefore?.platform,
                actualCollectedFare = actualCollectedFare
            )
            HubTrace.mark(
                "HUB_FINISH",
                activeBefore?.offerId,
                "tripId" to (finished?.id ?: "null"),
                "activeBefore" to (activeBefore?.id ?: "null"),
                "fare" to actualCollectedFare,
                "ok" to (finished != null)
            )
            onFinished?.invoke(finished)
        }
    }

    fun registerManualTrip(
        platform: HubPlatform,
        grossFare: Double,
        distanceKm: Double? = null,
        durationMinutes: Double? = null,
        origin: String? = null,
        destination: String? = null,
        onResult: (Result<HubTrip>) -> Unit
    ) {
        scope.launch {
            val res = tripManager.registerManualTrip(
                platform = platform,
                grossFare = grossFare,
                distanceKm = distanceKm,
                durationMinutes = durationMinutes,
                origin = origin,
                destination = destination
            )
            onResult(res)
        }
    }

    fun syncWithDatabase(clearedOfferIds: Set<String> = emptySet()) {
        if (clearedOfferIds.isNotEmpty()) {
            clearedOfferIds.forEach { removePendingOffer(it) }
        }
        scope.launch {
            try {
                tripRepository.restoreFromDatabase()
            } catch (_: Exception) {}
        }
    }

    fun refreshAfterHistoryChange() {
        scope.launch {
            clearPendingOffers()
            deduplicator.clear()
            offerRepository.clear()
            tripRepository.resetInMemory()
            try {
                tripRepository.restoreFromDatabase()
                restorePendingOffersFromRoom()
            } catch (error: Exception) {
                HubTrace.mark(
                    "HUB_HISTORY_REFRESH_RESTORE_ERROR",
                    null,
                    "error" to (error.message ?: error.javaClass.simpleName)
                )
            }
        }
    }

    private fun resolvePendingOfferRef(
        platform: HubPlatform,
        explicitRef: String?,
        operation: String
    ): String? {
        val candidates = synchronized(pendingLock) {
            _pendingOffers.value.filter { it.platform == platform }
        }
        val resolved = if (!explicitRef.isNullOrBlank()) {
            candidates.firstOrNull { it.id == explicitRef }?.id
        } else {
            candidates.singleOrNull()?.id
        }
        if (resolved == null) {
            HubTrace.mark(
                "HUB_PENDING_IDENTITY_UNRESOLVED",
                explicitRef,
                "operation" to operation,
                "platform" to platform.name,
                "pendingCount" to candidates.size
            )
        }
        return resolved
    }

    private fun isOfferStillPending(offerId: String): Boolean = synchronized(pendingLock) {
        _pendingOffers.value.any { it.id == offerId }
    }

    private fun enqueuePendingOffer(offer: HubOffer, record: TripRecord) {
        synchronized(pendingLock) {
            val now = System.currentTimeMillis()
            val cleanedOffers = _pendingOffers.value.filter {
                it.id != offer.id && (now - it.detectedAt) <= currentOfferTtlMs
            } + offer
            val validIds = cleanedOffers.map { it.id }.toSet()
            val cleanedRecords = _pendingOfferRecords.value.filter { rec ->
                val ref = rec.hubOfferId.ifBlank { rec.offerId }
                ref in validIds && ref != offer.id
            } + record

            _pendingOffers.value = cleanedOffers
            _pendingOfferRecords.value = cleanedRecords
            _currentOffer.value = cleanedOffers.lastOrNull()
        }
    }

    /**
     * Restaura una oferta cuya aceptación/rechazo no pudo persistirse en Room
     * en su posición original. Re-enqueue al final rompería el orden FIFO y
     * podría hacer que una oferta posterior se procese antes que la anterior.
     */
    private fun restorePendingOfferAtPosition(
        offer: HubOffer,
        record: TripRecord,
        originalPosition: Int
    ) {
        synchronized(pendingLock) {
            val now = System.currentTimeMillis()
            val offers = _pendingOffers.value
                .filter { it.id != offer.id && (now - it.detectedAt) <= currentOfferTtlMs }
                .toMutableList()
            val insertAt = originalPosition.coerceIn(0, offers.size)
            offers.add(insertAt, offer)
            val validIds = offers.map { it.id }.toSet()
            val records = _pendingOfferRecords.value
                .filter { rec ->
                    val ref = rec.hubOfferId.ifBlank { rec.offerId }
                    ref in validIds && ref != offer.id
                }
                .toMutableList()
            val recordIndex = records.indexOfFirst {
                it.hubOfferId == offer.id || it.offerId == offer.id
            }
            if (recordIndex >= 0) records[recordIndex] = record else records.add(insertAt.coerceAtMost(records.size), record)
            _pendingOffers.value = offers
            _pendingOfferRecords.value = records
            _currentOffer.value = offers.lastOrNull()
        }
    }

    private fun updatePendingRecordIfStillQueued(offerId: String, updated: TripRecord) {
        synchronized(pendingLock) {
            if (_pendingOffers.value.none { it.id == offerId }) return
            val existingIdx = _pendingOfferRecords.value.indexOfFirst {
                it.hubOfferId == offerId || it.offerId == offerId
            }
            if (existingIdx >= 0) {
                val mutable = _pendingOfferRecords.value.toMutableList()
                mutable[existingIdx] = updated
                _pendingOfferRecords.value = mutable
            }
        }
    }

    private fun removePendingOffer(offerId: String) {
        synchronized(pendingLock) {
            val nextOffers = _pendingOffers.value.filterNot { it.id == offerId }
            val nextRecords = _pendingOfferRecords.value.filterNot {
                it.hubOfferId == offerId || it.offerId == offerId
            }
            _pendingOffers.value = nextOffers
            _pendingOfferRecords.value = nextRecords
            _currentOffer.value = nextOffers.lastOrNull()
            sourceSignalByOfferId.remove(offerId)
        }
    }

    private fun removeMatchingPendingOffer(targetOffer: HubOffer) {
        synchronized(pendingLock) {
            val nextOffers = _pendingOffers.value.filterNot {
                it.id == targetOffer.id
            }
            val remainingIds = nextOffers.map { it.id }.toSet()
            val nextRecords = _pendingOfferRecords.value.filter {
                it.hubOfferId in remainingIds || it.offerId in remainingIds
            }
            _pendingOffers.value = nextOffers
            _pendingOfferRecords.value = nextRecords
            _currentOffer.value = nextOffers.lastOrNull()
            sourceSignalByOfferId.remove(targetOffer.id)
        }
    }

    private fun clearPendingOffers() {
        synchronized(pendingLock) {
            _pendingOffers.value = emptyList()
            _pendingOfferRecords.value = emptyList()
            _currentOffer.value = null
            acceptingOfferIds.clear()
            rejectingOfferIds.clear()
            sourceSignalByOfferId.clear()
        }
    }

    private fun reconcilePendingOffersWithRoom(allRows: List<TripRecord>) {
        val terminalOrAcceptedRefs = allRows.mapNotNull { row ->
            val state = OfferState.normalize(row.state, OfferState.DETECTADA)
            if (state != OfferState.DETECTADA) {
                row.hubOfferId.ifBlank { row.offerId }.takeIf { it.isNotBlank() }
            } else {
                null
            }
        }.toSet()
        if (terminalOrAcceptedRefs.isEmpty()) return
        synchronized(pendingLock) {
            val nextOffers = _pendingOffers.value.filterNot { it.id in terminalOrAcceptedRefs }
            if (nextOffers.size != _pendingOffers.value.size) {
                val remainingIds = nextOffers.map { it.id }.toSet()
                _pendingOffers.value = nextOffers
                _pendingOfferRecords.value = _pendingOfferRecords.value.filter {
                    it.hubOfferId in remainingIds || it.offerId in remainingIds
                }
                _currentOffer.value = nextOffers.lastOrNull()
                terminalOrAcceptedRefs.forEach { sourceSignalByOfferId.remove(it) }
            }
        }
    }

    private fun resolveOfferForRecord(
        trip: TripRecord,
        offerRef: String
    ): HubOffer {
        synchronized(pendingLock) {
            if (offerRef.isNotBlank()) {
                _pendingOffers.value.firstOrNull { it.id == offerRef }?.let { return it }
            }
            _currentOffer.value?.takeIf { offerRef.isBlank() || it.id == offerRef }?.let { return it }
        }
        if (offerRef.isNotBlank()) {
            offerRepository.getAll().firstOrNull { it.id == offerRef }?.let { return it }
        }
        val platform = HubPlatform.fromString(trip.platform) ?: HubPlatform.UBER
        return HubOffer(
            id = offerRef.ifBlank { "row-${trip.id}" },
            platform = platform,
            grossFare = trip.grossFare,
            distanceKm = trip.distanceKm.takeIf { it > 0.0 },
            durationMinutes = trip.durationMinutes.takeIf { it > 0.0 },
            origin = trip.origin.takeIf { it.isNotBlank() && !it.equals("No detectado", ignoreCase = true) },
            destination = trip.destination.takeIf { it.isNotBlank() && !it.equals("No detectado", ignoreCase = true) },
            detectedAt = trip.timestamp.takeIf { it > 0L } ?: System.currentTimeMillis(),
            captureMethod = CaptureMethod.ACCESSIBILITY,
            state = OfferState.DETECTADA
        )
    }

    companion object {
        @Volatile
        private var INSTANCE: HubEngine? = null

        fun getInstance(context: Context): HubEngine =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: HubEngine(context).also { INSTANCE = it }
            }
    }
}
