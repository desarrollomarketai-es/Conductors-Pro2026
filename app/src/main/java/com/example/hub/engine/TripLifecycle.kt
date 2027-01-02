package com.example.hub.engine

import com.example.data.model.TripRecord
import com.example.data.model.TripStateEvent
import com.example.hub.model.OfferState

/**
 * Reglas puras del ciclo de vida de un viaje.
 *
 * No tocan Android ni Room: reciben la fila y devuelven la fila actualizada.
 * El repositorio es quien persiste la fila y agrega el evento.
 *
 * Garantías:
 * - `grossFare` nunca se modifica.
 * - `actualCollectedFare` y `fareDifference` solo cambian si el conductor
 *   confirma un cobro; no se asume 0.
 * - cada hito tiene su propia fecha (`assignedAt`, `finalizedAt`, etc.).
 * - `wasAccepted` se mantiene sincronizado por compatibilidad con la UI y las
 *   estadísticas antiguas.
 */
object TripLifecycle {

    const val SOURCE_CENTRO = "CENTRO"
    const val SOURCE_HUD = "HUD"
    const val SOURCE_DETECCION = "DETECCION"
    const val SOURCE_UBER_NATIVE = "UBER_NATIVO"
    const val SOURCE_DIDI_NATIVE = "DIDI_NATIVO"
    const val SOURCE_CABIFY_NATIVE = "CABIFY_NATIVO"
    const val SOURCE_INDRIVE_NATIVE = "INDRIVE_NATIVO"
    const val SOURCE_MIGRACION = "MIGRACION"
    const val SOURCE_CORRECCION = "CORRECCION"
    const val SOURCE_COBRO = "COBRO"

    const val ACTOR_DRIVER = "DRIVER"
    const val ACTOR_SYSTEM = "SYSTEM"

    fun nativeSourceFor(platform: String): String = when {
        platform.contains("uber", ignoreCase = true) -> SOURCE_UBER_NATIVE
        platform.contains("didi", ignoreCase = true) ||
            platform.contains("taxis99", ignoreCase = true) -> SOURCE_DIDI_NATIVE
        platform.contains("cabify", ignoreCase = true) -> SOURCE_CABIFY_NATIVE
        platform.contains("indrive", ignoreCase = true) -> SOURCE_INDRIVE_NATIVE
        else -> SOURCE_DETECCION
    }

    /** Estados canónicos y heredados que representan un viaje en operación. */
    val ACTIVE_STATES = setOf("ACTIVO", "EN_CURSO", "ACTIVA", "ACEPTADA", "ASIGNADA", "EN_VIAJE")

    fun normalizeState(raw: String, fallback: OfferState = OfferState.DETECTADA): OfferState =
        OfferState.normalize(raw, fallback)

    fun isActive(state: String): Boolean =
        OfferState.normalizeOrNull(state)?.isActive() == true

    /**
     * Viajes activos: prioriza viajes en curso (EN_CURSO) y ordena los viajes
     * asignados/pendientes (ACTIVO) en estricta cola FIFO por assignedAt ascendente,
     * usando id ascendente como desempate determinista.
     */
    fun activeTrips(trips: List<TripRecord>): List<TripRecord> {
        val activeRows = trips.filter { isActive(it.state) }
        val inProgress = activeRows
            .filter { OfferState.normalize(it.state, OfferState.ACTIVO) == OfferState.EN_CURSO }
            .sortedWith(
                compareBy<TripRecord> { it.stateUpdatedAt.takeIf { t -> t > 0L } ?: it.assignedAt.takeIf { t -> t > 0L } ?: it.timestamp }
                    .thenBy { it.id }
            )
        val pendingFifo = activeRows
            .filter { OfferState.normalize(it.state, OfferState.ACTIVO) == OfferState.ACTIVO }
            .sortedWith(
                compareBy<TripRecord> { it.assignedAt.takeIf { t -> t > 0L } ?: it.timestamp }
                    .thenBy { it.id }
            )
        return inProgress + pendingFifo
    }

    /** El viaje activo que debe mostrar el Mini HUB. */
    fun selectActiveTrip(trips: List<TripRecord>): TripRecord? = activeTrips(trips).firstOrNull()

    /**
     * Resuelve el único viaje realmente en curso de una plataforma.
     * Las asignaciones ACTIVO encadenadas se excluyen deliberadamente: no son
     * candidatas para interpretar una pantalla de finalización del viaje actual.
     * Si hay más de un EN_CURSO, la señal es ambigua y no debe cerrar ninguno.
     */
    fun singleInProgressTripForPlatform(
        trips: List<TripRecord>,
        platform: String
    ): TripRecord? {
        val candidates = trips.filter {
            it.platform.equals(platform, ignoreCase = true) &&
                normalizeState(it.state, OfferState.ACTIVO) == OfferState.EN_CURSO
        }
        return candidates.singleOrNull()
    }

    /** Estados que cuentan como aceptados por el conductor. */
    fun countsAsAccepted(state: String): Boolean =
        OfferState.normalizeOrNull(state)?.countsAsAccepted() == true

    /** Solo FINALIZADO (o legacy FINALIZADA) cuenta como viaje realizado. */
    fun countsAsCompleted(state: String): Boolean =
        OfferState.normalizeOrNull(state) == OfferState.FINALIZADO

    /**
     * Distingue semánticamente el ciclo real del viaje sobre los 8 estados de Room v18:
     * aceptación en HUB != pendiente de asignación != asignación externa confirmada != en curso.
     */
    fun resolveAssignmentPhase(trip: TripRecord): com.example.hub.model.AssignmentPhase {
        val canonical = OfferState.normalize(trip.state, OfferState.DETECTADA)
        val sourceUpper = trip.stateSource.trim().uppercase()
        val isNativeSource = sourceUpper in setOf(
            SOURCE_UBER_NATIVE,
            SOURCE_DIDI_NATIVE,
            SOURCE_CABIFY_NATIVE,
            SOURCE_INDRIVE_NATIVE
        )
        return when (canonical) {
            OfferState.DETECTADA -> com.example.hub.model.AssignmentPhase.DETECTED
            OfferState.ACTIVO -> when {
                isNativeSource -> com.example.hub.model.AssignmentPhase.EXTERNALLY_ASSIGNED
                trip.needsReview -> com.example.hub.model.AssignmentPhase.PENDING_EXTERNAL_ASSIGNMENT
                sourceUpper == SOURCE_HUD || sourceUpper == SOURCE_CENTRO ->
                    com.example.hub.model.AssignmentPhase.ACCEPTED_IN_HUB
                else -> com.example.hub.model.AssignmentPhase.PENDING_EXTERNAL_ASSIGNMENT
            }
            OfferState.EN_CURSO -> com.example.hub.model.AssignmentPhase.IN_PROGRESS
            OfferState.FINALIZADO -> com.example.hub.model.AssignmentPhase.COMPLETED
            OfferState.RECHAZADA -> com.example.hub.model.AssignmentPhase.REJECTED
            OfferState.EXPIRADA -> com.example.hub.model.AssignmentPhase.EXPIRED
            OfferState.CANCELADA -> com.example.hub.model.AssignmentPhase.CANCELLED
            OfferState.NO_ASIGNADA -> com.example.hub.model.AssignmentPhase.NOT_ASSIGNED
        }
    }

    fun isExternallyAssigned(trip: TripRecord): Boolean {
        val phase = resolveAssignmentPhase(trip)
        return phase == com.example.hub.model.AssignmentPhase.EXTERNALLY_ASSIGNED ||
            phase == com.example.hub.model.AssignmentPhase.IN_PROGRESS ||
            phase == com.example.hub.model.AssignmentPhase.COMPLETED
    }

    /**
     * Un registro manual marcado como posible duplicado de una detección
     * automática sigue pendiente de decisión hasta que el conductor confirme o descarte.
     */
    fun isUnresolvedManualDuplicate(trip: TripRecord): Boolean =
        trip.isManual && trip.needsReview && trip.matchedTripId > 0L && !trip.manualMatchConfirmed

    /**
     * Reconcilia las banderas multi-app de [DriverConfig] con la verdad real de Room:
     * - Si no queda ningún viaje activo en Room, limpia siempre `isTripInProgress`
     *   y los metadatos activos para no bloquear nuevas ofertas.
     * - Si el modo viaje activo estaba encendido y aún queda otro viaje activo,
     *   actualiza plataforma/tarifa/destino al viaje activo restante.
     * - Si el modo viaje activo estaba apagado, nunca lo enciende por sorpresa.
     */
    fun reconcileMultiAppConfig(
        config: com.example.data.model.DriverConfig,
        activeTrip: TripRecord?
    ): com.example.data.model.DriverConfig {
        if (activeTrip == null) {
            val hasStaleIndicators = config.isTripInProgress ||
                config.activeTripPlatform.isNotBlank() ||
                config.activeTripFare != 0.0 ||
                config.activeTripStartTime != 0L ||
                config.activeTripDestination.isNotBlank()
            return if (hasStaleIndicators) {
                config.copy(
                    isTripInProgress = false,
                    activeTripPlatform = "",
                    activeTripFare = 0.0,
                    activeTripStartTime = 0L,
                    activeTripDestination = ""
                )
            } else {
                config
            }
        }
        if (!config.isTripInProgress) return config
        return config.copy(
            isTripInProgress = true,
            activeTripPlatform = activeTrip.platform,
            activeTripFare = activeTrip.grossFare,
            activeTripStartTime = if (config.activeTripStartTime > 0L) {
                config.activeTripStartTime
            } else {
                activeTrip.stateUpdatedAt.takeIf { it > 0L } ?: activeTrip.timestamp
            },
            activeTripDestination = activeTrip.destination
        )
    }

    fun apply(
        trip: TripRecord,
        toState: OfferState,
        now: Long = System.currentTimeMillis(),
        source: String = SOURCE_CENTRO,
        actor: String = ACTOR_DRIVER,
        isManual: Boolean = true,
        note: String = "",
        collectedFare: Double? = null
    ): TripRecord {
        // Toda oferta no concretada converge al mismo resultado de negocio.
        // Se conservan RECHAZADA/EXPIRADA únicamente para compatibilidad de lectura.
        val canonicalState = when (toState) {
            OfferState.RECHAZADA, OfferState.EXPIRADA -> OfferState.NO_ASIGNADA
            else -> toState
        }
        val target = canonicalState.name
        // La aceptación es un hecho histórico: una cancelación o un fallo de asignación
        // posterior no debe borrarla. Solo una oferta nunca aceptada permanece false.
        val accepted = trip.wasAccepted || canonicalState.countsAsAccepted()

        val collected = if (canonicalState == OfferState.FINALIZADO && collectedFare != null) {
            collectedFare.coerceAtLeast(0.0)
        } else {
            trip.actualCollectedFare
        }
        val difference = collected?.let { it - trip.grossFare } ?: trip.fareDifference
        val expectedCompensation = difference?.let { (-it).coerceAtLeast(0.0) }
        val receivedCompensation = if (expectedCompensation != null) {
            trip.platformCompensationReceived.coerceAtLeast(0.0).coerceAtMost(expectedCompensation)
        } else trip.platformCompensationReceived
        val compensationStatus = when {
            expectedCompensation == null -> trip.platformCompensationStatus
            expectedCompensation <= 0.0 -> "NONE"
            receivedCompensation >= expectedCompensation -> "PAID"
            receivedCompensation > 0.0 -> "PARTIAL"
            else -> "PENDING"
        }

        return trip.copy(
            // El importe ofrecido es inmutable.
            grossFare = trip.grossFare,
            state = target,
            offerState = target,
            wasAccepted = accepted,
            acceptedFare = if (accepted && trip.acceptedFare <= 0.0) trip.grossFare else trip.acceptedFare,
            actualCollectedFare = collected,
            fareDifference = difference,
            platformCompensationReceived = receivedCompensation,
            platformCompensationStatus = compensationStatus,
            assignedAt = if ((canonicalState == OfferState.ACTIVO || canonicalState == OfferState.EN_CURSO) && trip.assignedAt == 0L) now else trip.assignedAt,
            finalizedAt = if (canonicalState == OfferState.FINALIZADO) now else trip.finalizedAt,
            notAssignedAt = if (canonicalState == OfferState.NO_ASIGNADA) now else trip.notAssignedAt,
            cancelledAt = if (canonicalState == OfferState.CANCELADA) now else trip.cancelledAt,
            stateSource = source,
            stateUpdatedAt = now,
            // Una acción explícita del conductor resuelve la revisión pendiente.
            needsReview = trip.needsReview && !isManual,
            updatedAt = now
        )
    }

    /** Registro de cobro sin cambiar el estado del viaje. */
    fun applyCollectedFare(
        trip: TripRecord,
        actualCollectedFare: Double,
        now: Long = System.currentTimeMillis(),
        source: String = SOURCE_COBRO
    ): TripRecord {
        val collected = actualCollectedFare.coerceAtLeast(0.0)
        val difference = collected - trip.grossFare
        val expectedCompensation = (-difference).coerceAtLeast(0.0)
        val alreadyReceived = trip.platformCompensationReceived.coerceAtLeast(0.0)
            .coerceAtMost(expectedCompensation)
        val status = when {
            expectedCompensation <= 0.0 -> "NONE"
            alreadyReceived >= expectedCompensation -> "PAID"
            alreadyReceived > 0.0 -> "PARTIAL"
            else -> "PENDING"
        }
        return trip.copy(
            actualCollectedFare = collected,
            fareDifference = difference,
            platformCompensationReceived = alreadyReceived,
            platformCompensationStatus = status,
            stateSource = source,
            updatedAt = now
        )
    }

    /** Registra una acreditación total o parcial de la plataforma. */
    fun applyPlatformCompensation(
        trip: TripRecord,
        amountReceived: Double,
        now: Long = System.currentTimeMillis(),
        confirmedNotPaid: Boolean = false
    ): TripRecord {
        val expected = ((trip.grossFare - (trip.actualCollectedFare ?: trip.grossFare)).coerceAtLeast(0.0))
        val received = amountReceived.coerceAtLeast(0.0).coerceAtMost(expected)
        val status = when {
            expected <= 0.0 -> "NONE"
            received >= expected -> "PAID"
            received > 0.0 -> "PARTIAL"
            confirmedNotPaid -> "NOT_PAID"
            else -> "PENDING"
        }
        return trip.copy(
            platformCompensationReceived = received,
            platformCompensationStatus = status,
            stateSource = SOURCE_COBRO,
            updatedAt = now
        )
    }

    fun event(
        tripId: Long,
        fromState: String,
        toState: String,
        now: Long = System.currentTimeMillis(),
        source: String = SOURCE_CENTRO,
        actor: String = ACTOR_DRIVER,
        isManual: Boolean = true,
        note: String = ""
    ): TripStateEvent = TripStateEvent(
        tripId = tripId,
        fromState = fromState,
        toState = toState,
        changedAt = now,
        source = source,
        actor = actor,
        isManual = isManual,
        note = note
    )
}
