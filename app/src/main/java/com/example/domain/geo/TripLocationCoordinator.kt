package com.example.domain.geo

import com.example.data.model.TripRecord
import com.example.data.model.TripRoutePoint
import com.example.data.repository.TripRepository
import com.example.hub.engine.TripLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Estado observable del servicio de grabación GPS de viajes (Etapa B).
 */
enum class TripLocationStatus(val label: String) {
    STOPPED("Apagada"),
    WAITING_TRIP("Esperando viaje activo"),
    RECORDING("Grabando"),
    PAUSED("En pausa"),
    PERMISSION_MISSING("Sin permiso GPS"),
    START_BLOCKED("Bloqueada por Android"),
    NO_PROVIDER("GPS del teléfono desactivado")
}

data class TripLocationSnapshot(
    val status: TripLocationStatus = TripLocationStatus.STOPPED,
    val activeTripId: Long = 0L,
    val activePlatform: String = "",
    val activeTripRouteLabel: String = "",
    val recordedPointsForTrip: Int = 0,
    val lastAccuracyMeters: Float = 0f,
    val lastPointAt: Long = 0L,
    val message: String? = null
)

/**
 * Estado global de solo lectura del servicio GPS, consumible por Mapa, Ajustes y tests.
 */
object TripLocationTrackingState {
    private val _state = MutableStateFlow(TripLocationSnapshot())
    val state: StateFlow<TripLocationSnapshot> = _state.asStateFlow()

    fun update(snapshot: TripLocationSnapshot) {
        _state.value = snapshot
    }

    fun reset(status: TripLocationStatus = TripLocationStatus.STOPPED, message: String? = null) {
        _state.value = TripLocationSnapshot(status = status, message = message)
    }
}

/**
 * Decisión pura que devuelve [TripLocationCoordinator.evaluate] al cambiar
 * viajes activos, consentimiento, pausa o permisos.
 */
enum class CoordinatorAction {
    START_RECORDING,
    PAUSE_KEEP_NOTIFICATION,
    NO_PROVIDER_KEEP_NOTIFICATION,
    WAIT_FOR_TRIP_START_KEEP_NOTIFICATION,
    AMBIGUOUS_ACTIVE_TRIPS_KEEP_NOTIFICATION,
    STOP_SERVICE
}

data class CoordinatorDecision(
    val action: CoordinatorAction,
    val activeTrip: TripRecord? = null,
    val previousTripIdToFinalize: Long = 0L,
    val status: TripLocationStatus = TripLocationStatus.STOPPED,
    val message: String? = null
)

/**
 * Coordinador puro y testeable para la grabación GPS por viaje.
 *
 * Garantías:
 * - Solo graba si `consentEnabled == true`, `hasPermission == true`, `!paused` y hay viaje activo.
 * - Asocia cada punto únicamente al `tripId` en estado EN_CURSO.
 * - Los viajes ACTIVO aceptados/encadenados esperan sin grabar hasta que la app
 *   externa confirme pasivamente el inicio real del viaje.
 * - Valida coordenadas reales (rechaza (0,0), NaN, Infinity, fuera de rango y precisión > 250 m).
 * - Evita mezclar recorridos al cambiar de viaje activo (Uber → DiDi / encadenados).
 * - Conserva todos los puntos previos en `trip_route_points`.
 * - Completa origen y destino únicamente con puntos GPS reales cuando las coords están vacías.
 */
class TripLocationCoordinator(
    private val repository: TripRepository
) {
    private val mutex = Mutex()

    @Volatile
    var currentTripId: Long = 0L
        private set

    @Volatile
    var recordedPointsForCurrentTrip: Int = 0
        private set

    private var routeMarkedForTripId: Long = 0L
    private var originFilledForTripId: Long = 0L
    private var lastSavedLat: Double = Double.NaN
    private var lastSavedLng: Double = Double.NaN
    private var lastSavedAt: Long = -1L
    private var lastAccuracyMeters: Float = 0f

    suspend fun evaluate(
        allTrips: List<TripRecord>,
        consentEnabled: Boolean,
        paused: Boolean,
        hasPermission: Boolean,
        hasProvider: Boolean = true
    ): CoordinatorDecision = mutex.withLock {
        // ACTIVO significa aceptado/asignado pero todavía no iniciado. Grabar
        // durante esa espera contaminaría el recorrido con kilómetros previos.
        // La transición a EN_CURSO llega por detección pasiva de navegación.
        val orderedActiveTrips = TripLifecycle.activeTrips(allTrips)
        val inProgressTrips = orderedActiveTrips.filter {
            TripLifecycle.normalizeState(it.state, com.example.hub.model.OfferState.ACTIVO) ==
                com.example.hub.model.OfferState.EN_CURSO
        }
        // El grabador GPS mantiene una sola ruta a la vez. Si Room informa más
        // de un EN_CURSO, no elegir el primero por orden: conservar el viaje que
        // ya estaba siendo grabado si coincide; de lo contrario, esperar sin
        // cerrar ni reasignar ninguna ruta.
        val activeTrip = when {
            inProgressTrips.size == 1 -> inProgressTrips.single()
            inProgressTrips.size > 1 -> inProgressTrips.singleOrNull { it.id == currentTripId }
            else -> null
        }
        val acceptedWaitingTrip = orderedActiveTrips.firstOrNull {
            TripLifecycle.normalizeState(it.state, com.example.hub.model.OfferState.ACTIVO) ==
                com.example.hub.model.OfferState.ACTIVO
        }
        val prevTripId = currentTripId

        if (!consentEnabled) {
            if (prevTripId > 0L) {
                finalizeMissingCoordsLocked(prevTripId)
                clearCurrentTripLocked()
            }
            return@withLock CoordinatorDecision(
                action = CoordinatorAction.STOP_SERVICE,
                previousTripIdToFinalize = prevTripId,
                status = TripLocationStatus.STOPPED
            )
        }

        if (!hasPermission) {
            if (prevTripId > 0L) {
                finalizeMissingCoordsLocked(prevTripId)
                clearCurrentTripLocked()
            }
            return@withLock CoordinatorDecision(
                action = CoordinatorAction.STOP_SERVICE,
                previousTripIdToFinalize = prevTripId,
                status = TripLocationStatus.PERMISSION_MISSING,
                message = "Falta permiso de ubicación para grabar el recorrido."
            )
        }

        if (inProgressTrips.size > 1 && activeTrip == null) {
            return@withLock CoordinatorDecision(
                action = CoordinatorAction.AMBIGUOUS_ACTIVE_TRIPS_KEEP_NOTIFICATION,
                status = TripLocationStatus.WAITING_TRIP,
                message = "Hay más de un viaje marcado EN_CURSO. Se pausa la asignación GPS para evitar mezclar recorridos."
            )
        }

        if (activeTrip == null) {
            if (prevTripId > 0L) {
                finalizeMissingCoordsLocked(prevTripId)
                clearCurrentTripLocked()
            }
            return@withLock CoordinatorDecision(
                action = if (acceptedWaitingTrip != null) {
                    CoordinatorAction.WAIT_FOR_TRIP_START_KEEP_NOTIFICATION
                } else {
                    CoordinatorAction.STOP_SERVICE
                },
                previousTripIdToFinalize = prevTripId,
                status = TripLocationStatus.WAITING_TRIP,
                message = if (acceptedWaitingTrip != null) {
                    "Viaje aceptado. Esperando que la app confirme el inicio para grabar GPS."
                } else null
            )
        }

        // Cambio de viaje activo: cerrar relleno GPS del anterior antes de cambiar de ID.
        var finalizedPrev = 0L
        if (prevTripId > 0L && prevTripId != activeTrip.id) {
            finalizeMissingCoordsLocked(prevTripId)
            finalizedPrev = prevTripId
            clearCurrentTripLocked()
        }

        if (currentTripId != activeTrip.id) {
            currentTripId = activeTrip.id
            recordedPointsForCurrentTrip = runCatching {
                repository.countRoutePointsForTrip(activeTrip.id)
            }.getOrDefault(0)
            // Al reiniciar el proceso o reanudar el servicio, recuperar el último
            // punto evita duplicar exactamente la última ubicación persistida.
            val lastPersistedPoint = runCatching {
                repository.latestRoutePointForTrip(activeTrip.id)
            }.getOrNull()
            routeMarkedForTripId = 0L
            originFilledForTripId = 0L
            lastSavedLat = lastPersistedPoint?.lat ?: Double.NaN
            lastSavedLng = lastPersistedPoint?.lng ?: Double.NaN
            lastSavedAt = lastPersistedPoint?.recordedAt ?: -1L
            lastAccuracyMeters = lastPersistedPoint?.accuracyMeters?.toFloat() ?: 0f
        }

        return@withLock when {
            paused -> CoordinatorDecision(
                action = CoordinatorAction.PAUSE_KEEP_NOTIFICATION,
                activeTrip = activeTrip,
                previousTripIdToFinalize = finalizedPrev,
                status = TripLocationStatus.PAUSED
            )
            !hasProvider -> CoordinatorDecision(
                action = CoordinatorAction.NO_PROVIDER_KEEP_NOTIFICATION,
                activeTrip = activeTrip,
                previousTripIdToFinalize = finalizedPrev,
                status = TripLocationStatus.NO_PROVIDER,
                message = "Activá la ubicación del teléfono para grabar el recorrido GPS."
            )
            else -> CoordinatorDecision(
                action = CoordinatorAction.START_RECORDING,
                activeTrip = activeTrip,
                previousTripIdToFinalize = finalizedPrev,
                status = TripLocationStatus.RECORDING
            )
        }
    }

    /**
     * Valida y persiste un punto GPS real en `trip_route_points` asociado al `expectedTripId`.
     * Devuelve `true` si el punto fue guardado, `false` si se descartó por validación,
     * duplicado, pausa, falta de consentimiento o cambio de viaje activo.
     */
    suspend fun recordFix(
        expectedTripId: Long,
        lat: Double,
        lng: Double,
        accuracyMeters: Float,
        recordedAt: Long,
        consentEnabled: Boolean,
        paused: Boolean,
        provider: String = "gps",
        nowMillis: Long = recordedAt
    ): Boolean = mutex.withLock {
        if (!consentEnabled || paused) return@withLock false
        if (expectedTripId <= 0L || expectedTripId != currentTripId) return@withLock false
        if (!validateFix(lat, lng, accuracyMeters, recordedAt, nowMillis = nowMillis)) return@withLock false
        // Los callbacks de GPS/Red pueden llegar retrasados o fuera de orden.
        // No insertar una lectura anterior al último punto persistido: alteraría
        // la secuencia temporal y podría dibujar un retroceso falso en el mapa.
        if (recordedAt <= lastSavedAt) return@withLock false
        if (lat == lastSavedLat && lng == lastSavedLng && recordedAt == lastSavedAt) {
            return@withLock false
        }

        val normalizedSource = if (provider.contains("network", ignoreCase = true)) {
            SOURCE_NETWORK
        } else {
            SOURCE_GPS
        }

        val persisted = repository.saveRoutePointIfTripInProgress(
            TripRoutePoint(
                tripId = expectedTripId,
                lat = lat,
                lng = lng,
                recordedAt = recordedAt,
                accuracyMeters = if (accuracyMeters.isFinite() && accuracyMeters >= 0f) accuracyMeters.toDouble() else 0.0,
                source = normalizedSource
            )
        )
        if (!persisted) return@withLock false

        lastSavedLat = lat
        lastSavedLng = lng
        lastSavedAt = recordedAt
        lastAccuracyMeters = accuracyMeters
        recordedPointsForCurrentTrip += 1

        if (routeMarkedForTripId != expectedTripId) {
            repository.markRouteRecorded(expectedTripId)
            routeMarkedForTripId = expectedTripId
        }

        if (originFilledForTripId != expectedTripId) {
            repository.fillMissingCoordinatesFromRoutePoints(
                tripId = expectedTripId,
                includeDestination = false
            )
            originFilledForTripId = expectedTripId
        }

        true
    }

    suspend fun finalizeCurrentTripMissingCoords() = mutex.withLock {
        if (currentTripId > 0L) {
            finalizeMissingCoordsLocked(currentTripId)
        }
    }

    fun snapshotFor(
        activeTrip: TripRecord?,
        status: TripLocationStatus,
        message: String? = null
    ): TripLocationSnapshot = TripLocationSnapshot(
        status = status,
        activeTripId = activeTrip?.id ?: 0L,
        activePlatform = activeTrip?.platform.orEmpty(),
        activeTripRouteLabel = buildRouteLabel(activeTrip),
        recordedPointsForTrip = if (activeTrip != null && activeTrip.id == currentTripId) {
            recordedPointsForCurrentTrip
        } else {
            0
        },
        lastAccuracyMeters = lastAccuracyMeters,
        lastPointAt = lastSavedAt.coerceAtLeast(0L),
        message = message
    )

    private suspend fun finalizeMissingCoordsLocked(tripId: Long) {
        if (tripId <= 0L) return
        runCatching {
            repository.fillMissingCoordinatesFromRoutePoints(
                tripId = tripId,
                includeDestination = true
            )
        }
    }

    private fun clearCurrentTripLocked() {
        currentTripId = 0L
        recordedPointsForCurrentTrip = 0
        routeMarkedForTripId = 0L
        originFilledForTripId = 0L
        lastSavedLat = Double.NaN
        lastSavedLng = Double.NaN
        lastSavedAt = -1L
        lastAccuracyMeters = 0f
    }

    companion object {
        const val SOURCE_GPS = "GPS"
        const val SOURCE_NETWORK = "NETWORK"
        const val MAX_ACCEPTABLE_ACCURACY_METERS = 250f
        const val MAX_FIX_AGE_MS = 120_000L
        const val MAX_FUTURE_FIX_SKEW_MS = 30_000L

        fun validateFix(
            lat: Double,
            lng: Double,
            accuracyMeters: Float,
            recordedAt: Long,
            maxAccuracyMeters: Float = MAX_ACCEPTABLE_ACCURACY_METERS,
            nowMillis: Long? = null
        ): Boolean {
            if (!lat.isFinite() || !lng.isFinite()) return false
            if (!GeoProjection.isValidCoordinate(lat, lng)) return false
            if (recordedAt <= 0L) return false
            // LocationManager puede entregar una última ubicación almacenada antes
            // de iniciar el viaje. Nunca debe convertirse en el primer punto de ruta.
            if (nowMillis != null) {
                if (recordedAt < nowMillis - MAX_FIX_AGE_MS) return false
                if (recordedAt > nowMillis + MAX_FUTURE_FIX_SKEW_MS) return false
            }
            if (!accuracyMeters.isFinite() || accuracyMeters < 0f) return false
            // 0f se permite cuando el proveedor no informa precisión (ej. proveedores simulados).
            if (accuracyMeters > 0f && accuracyMeters > maxAccuracyMeters) return false
            return true
        }

        fun buildRouteLabel(trip: TripRecord?): String {
            if (trip == null) return ""
            val parts = listOf(trip.origin, trip.destination)
                .map { it.trim() }
                .filter { it.isNotBlank() && !it.equals("No detectado", ignoreCase = true) }
            return if (parts.isNotEmpty()) {
                parts.joinToString(" → ")
            } else {
                "Viaje #${trip.id}"
            }
        }
    }
}
