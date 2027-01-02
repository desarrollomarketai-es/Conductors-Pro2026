package com.example.data.repository

import androidx.room.withTransaction
import com.example.data.local.AppDatabase
import com.example.data.model.ProcessedOfferEntity
import com.example.data.model.TripIncident
import com.example.data.model.TripRecord
import com.example.data.model.TripRoutePoint
import com.example.data.model.TripStateEvent
import com.example.data.model.WorkSession
import com.example.domain.BackupProcessedOffer
import com.example.domain.BackupRoutePoint
import com.example.domain.BackupTripIncident
import com.example.domain.BackupTripStateEvent
import com.example.domain.BackupWorkSession
import com.example.domain.geo.GeoProjection
import com.example.hub.engine.TripLifecycle
import com.example.hub.engine.TripStateManager
import com.example.hub.model.OfferState
import java.util.Locale
import kotlinx.coroutines.flow.Flow

/**
 * Única puerta de entrada para escrituras de viajes.
 *
 * Reglas de integridad:
 * - `grossFare` conserva siempre el importe bruto ofrecido/detectado.
 * - `actualCollectedFare` se registra aparte; `fareDifference` solo se calcula
 *   cuando el cobro real fue confirmado (no se asume 0).
 * - Los viajes manuales se marcan `isManual = true` y no se descartan.
 * - No hay escrituras de viajes fuera de este repositorio.
 * - Las operaciones que tocan más de una fila usan transacción Room.
 */
/** Evita reemplazar/borrar el historial mientras haya viajes que el conductor aún no terminó. */
class ActiveTripsRestoreBlockedException(activeCount: Int) :
    IllegalStateException("No se puede reemplazar el historial: hay $activeCount viaje(s) activo(s). Finalizalos o elegí conservar los viajes actuales.")

class TripRepository(private val db: AppDatabase) {

    private val dao = db.tripDao()
    private val processedOfferDao = db.processedOfferDao()
    private val eventDao = db.tripStateEventDao()
    private val routePointDao = db.tripRoutePointDao()
    private val workSessionDao = db.workSessionDao()
    private val incidentDao = db.tripIncidentDao()

    private val ADVANCED_STATES = setOf("ACTIVO", "EN_CURSO", "FINALIZADO", "ACTIVA", "ACEPTADA", "ASIGNADA", "EN_VIAJE", "FINALIZADA")
    private val ADVANCED_TRIP_STATES = setOf("EN_CURSO", "FINALIZADO", "EN_VIAJE", "FINALIZADA")

    suspend fun getAllTripsList(): List<TripRecord> = dao.getAllTripsList()

    suspend fun getLatestTrip(): TripRecord? = dao.getLatestTrip()

    suspend fun getLatestTripForPlatform(platform: String): TripRecord? =
        dao.getLatestTripForPlatform(platform)

    suspend fun getTripsPage(limit: Int, offset: Int): List<TripRecord> =
        dao.getTripsPage(limit, offset)

    /**
     * Guarda una oferta detectada automáticamente (historial de ofertas).
     *
     * Idempotencia: si la oferta trae `offerId` y ya existe un registro con ese ID,
     * se actualiza la misma fila en lugar de crear un duplicado. Si no trae ID real,
     * se inserta una fila nueva (no se descarta una oferta legítima).
     */
    suspend fun saveDetectedOffer(trip: TripRecord): Long = db.withTransaction {
        val existing = trip.offerId
            .takeIf { it.isNotBlank() }
            ?.let { dao.getTripByOfferId(it) }
        val normalized = TripIntegrity.detectedOffer(
            trip = trip,
            existing = existing,
            now = System.currentTimeMillis()
        )
        val insertedId = dao.insertTrip(normalized)
        registerProcessedOffer(normalized, insertedId)
        if (existing == null) {
            eventDao.insert(
                TripLifecycle.event(
                    tripId = insertedId,
                    fromState = "",
                    toState = normalized.state,
                    now = System.currentTimeMillis(),
                    source = TripLifecycle.SOURCE_DETECCION,
                    actor = TripLifecycle.ACTOR_SYSTEM,
                    isManual = false,
                    note = "Oferta detectada"
                )
            )
        }
        insertedId
    }

    /**
     * Guarda un viaje cargado manualmente. Siempre queda marcado como manual.
     * Solo FINALIZADO cuenta como realizado.
     */
    suspend fun saveManualTrip(trip: TripRecord): Long = db.withTransaction {
        val canonicalState = OfferState.normalize(trip.state, OfferState.FINALIZADO).name
        val withState = trip.copy(state = canonicalState)
        val now = System.currentTimeMillis()
        val base = TripIntegrity.manualTrip(withState, now)

        // Posible duplicado con una detección automática del mismo hecho: no se
        // fusiona ni se borra nada, solo se vincula y queda para revisión.
        val windowStart = base.timestamp - 60 * 60 * 1000L
        val possibleMatch = dao.getTripsSinceList(windowStart, 120).firstOrNull { candidate ->
            TripIntegrity.isPossibleManualDuplicate(base, candidate)
        }
        val normalized = if (possibleMatch != null) {
            base.copy(
                matchedTripId = possibleMatch.id,
                needsReview = true,
                observations = listOf(
                    base.observations.ifBlank { "" },
                    "Posible duplicado del registro automático #${possibleMatch.id}"
                ).filter { it.isNotBlank() }.joinToString(" · ")
            )
        } else {
            base
        }

        val id = dao.insertTrip(normalized)
        eventDao.insert(
            TripLifecycle.event(
                tripId = id,
                fromState = "",
                toState = normalized.state,
                now = now,
                source = TripLifecycle.SOURCE_CENTRO,
                actor = TripLifecycle.ACTOR_DRIVER,
                isManual = true,
                note = if (possibleMatch != null) {
                    "Carga manual · posible duplicado de #${possibleMatch.id}"
                } else {
                    normalized.manualSource.ifBlank { "Carga manual" }
                }
            )
        )
        id
    }

    /**
     * Transición centralizada del ciclo de vida.
     *
     * Es la única forma de cambiar `state` desde la UI: valida la transición,
     * actualiza la misma fila, sincroniza `processed_offers` y agrega un evento
     * de historial. No inserta viajes nuevos.
     */
    suspend fun transitionTrip(
        tripId: Long,
        toState: String,
        source: String = TripLifecycle.SOURCE_CENTRO,
        actor: String = TripLifecycle.ACTOR_DRIVER,
        isManual: Boolean = true,
        note: String = "",
        collectedFare: Double? = null,
        allowCorrection: Boolean = false,
        distanceKm: Double? = null,
        durationMinutes: Double? = null,
        observations: String? = null
    ): Result<TripTransitionResult> = db.withTransaction {
        val row = dao.getTripById(tripId)
            ?: return@withTransaction Result.failure(IllegalArgumentException("Viaje no encontrado"))
        val from = TripStateManager.fromString(row.state, OfferState.DETECTADA)
        val to = OfferState.normalizeOrNull(toState)
            ?: return@withTransaction Result.failure(IllegalArgumentException("Estado inválido: $toState"))

        if (!allowCorrection && !TripStateManager.canTransition(from, to)) {
            return@withTransaction Result.failure(
                IllegalStateException("Transición no permitida: ${from.name} → ${to.name}")
            )
        }

        val now = System.currentTimeMillis()
        val resolvedSource = if (allowCorrection && (source.isBlank() || source == TripLifecycle.SOURCE_CENTRO)) {
            TripLifecycle.SOURCE_CORRECCION
        } else {
            source
        }
        val transitioned = TripLifecycle.apply(
            trip = row,
            toState = to,
            now = now,
            source = resolvedSource,
            actor = actor,
            isManual = isManual,
            note = note,
            collectedFare = collectedFare
        )
        // Datos opcionales de finalización completa: solo se reemplazan si el
        // conductor los aportó; nunca se inventan ni se pisan con vacíos.
        val updated = transitioned.copy(
            distanceKm = distanceKm ?: transitioned.distanceKm,
            durationMinutes = durationMinutes ?: transitioned.durationMinutes,
            observations = observations?.takeIf { it.isNotBlank() } ?: transitioned.observations
        )
        val id = dao.insertTrip(updated)
        val event = TripLifecycle.event(
            tripId = id,
            fromState = from.name,
            toState = to.name,
            now = now,
            source = resolvedSource,
            actor = actor,
            isManual = isManual,
            note = note
        )
        eventDao.insert(event)
        updateProcessedOfferState(updated, updated.hubOfferId.ifBlank { updated.offerId }, to.name, now)

        Result.success(
            TripTransitionResult(
                trip = updated.copy(id = id),
                event = event,
                corrected = allowCorrection
            )
        )
    }

    /**
     * Cierra un viaje únicamente cuando existe evidencia de que está EN_CURSO.
     * Una asignación ACTIVO puede estar aceptada y esperando (viaje encadenado):
     * jamás debe finalizarse por una señal genérica de fin de pantalla/app.
     * Si se especifica `platform`, restringe los candidatos a esa plataforma.
     */
    suspend fun finalizeLatestActiveTrip(
        actualCollectedFare: Double? = null,
        note: String = "Finalización detectada fuera del centro de gestión",
        platform: String? = null
    ): Result<TripTransitionResult>? {
        val normalizedPlatform = platform?.trim()?.takeIf { it.isNotBlank() }
        val orderedActive = TripLifecycle.activeTrips(dao.getActiveTripRows())
        val candidates = if (normalizedPlatform != null) {
            orderedActive.filter { it.platform.equals(normalizedPlatform, ignoreCase = true) }
        } else {
            orderedActive
        }
        val inProgressCandidates = candidates.filter {
            OfferState.normalize(it.state, OfferState.ACTIVO) == OfferState.EN_CURSO
        }
        // No fallback a ACTIVO: puede ser el siguiente viaje encadenado en espera.
        val row = inProgressCandidates.singleOrNull() ?: return null
        val confirmedFare = actualCollectedFare?.takeIf {
            it.isFinite() && it >= 0.0
        } ?: return null

        return transitionTrip(
            tripId = row.id,
            toState = OfferState.FINALIZADO.name,
            source = TripLifecycle.SOURCE_DETECCION,
            actor = TripLifecycle.ACTOR_SYSTEM,
            isManual = false,
            note = note,
            collectedFare = confirmedFare,
            allowCorrection = false
        )
    }

    /** Confirma el importe cobrado sin cambiar el estado del viaje. */
    suspend fun confirmCollectedFare(
        tripId: Long,
        actualCollectedFare: Double
    ): Result<TripTransitionResult> = db.withTransaction {
        val row = dao.getTripById(tripId)
            ?: return@withTransaction Result.failure(IllegalArgumentException("Viaje no encontrado"))
        val now = System.currentTimeMillis()
        val updated = TripLifecycle.applyCollectedFare(row, actualCollectedFare, now)
        val id = dao.insertTrip(updated)
        val event = TripLifecycle.event(
            tripId = id,
            fromState = row.state,
            toState = updated.state,
            now = now,
            source = TripLifecycle.SOURCE_COBRO,
            actor = TripLifecycle.ACTOR_DRIVER,
            isManual = true,
            note = "Cobro confirmado: $actualCollectedFare"
        )
        eventDao.insert(event)
        Result.success(TripTransitionResult(updated.copy(id = id), event, corrected = false))
    }

    /** Confirma cuánto acreditó la plataforma por una promoción/descuento. */
    suspend fun confirmPlatformCompensation(
        tripId: Long,
        amountReceived: Double,
        confirmedNotPaid: Boolean = false
    ): Result<TripRecord> = db.withTransaction {
        if (!amountReceived.isFinite() || amountReceived < 0.0) {
            return@withTransaction Result.failure(IllegalArgumentException("Importe acreditado inválido"))
        }
        val row = dao.getTripById(tripId)
            ?: return@withTransaction Result.failure(IllegalArgumentException("Viaje no encontrado"))
        val expected = (row.grossFare - (row.actualCollectedFare ?: row.grossFare)).coerceAtLeast(0.0)
        if (expected <= 0.0 || amountReceived > expected) {
            return@withTransaction Result.failure(IllegalArgumentException("El importe supera la compensación esperada"))
        }
        val now = System.currentTimeMillis()
        val updated = TripLifecycle.applyPlatformCompensation(
            row, amountReceived, now, confirmedNotPaid
        )
        dao.insertTrip(updated)
        eventDao.insert(
            TripLifecycle.event(
                tripId = row.id,
                fromState = row.state,
                toState = row.state,
                now = now,
                source = TripLifecycle.SOURCE_COBRO,
                actor = TripLifecycle.ACTOR_DRIVER,
                isManual = true,
                note = "Compensación de plataforma registrada: $amountReceived / $expected"
            )
        )
        Result.success(updated)
    }

    fun stateEvents(tripId: Long) = eventDao.getForTrip(tripId)

    suspend fun stateEventsList(tripId: Long): List<TripStateEvent> = eventDao.getForTripList(tripId)

    suspend fun allStateEventsList(): List<TripStateEvent> = eventDao.getAllList()

    suspend fun allProcessedOffersList(): List<ProcessedOfferEntity> = processedOfferDao.getAllList()

    /**
     * Confirma que un viaje manual con `matchedTripId` es un viaje distinto del
     * automático y limpia la revisión pendiente conservando la trazabilidad.
     */
    suspend fun confirmManualTripDistinct(tripId: Long): Result<TripRecord> = db.withTransaction {
        val row = dao.getTripById(tripId)
            ?: return@withTransaction Result.failure(IllegalArgumentException("Viaje no encontrado"))
        val now = System.currentTimeMillis()
        val updated = TripIntegrity.confirmDistinctManualTrip(row, now)
        val id = dao.insertTrip(updated)
        eventDao.insert(
            TripLifecycle.event(
                tripId = id,
                fromState = row.state,
                toState = updated.state,
                now = now,
                source = TripLifecycle.SOURCE_CENTRO,
                actor = TripLifecycle.ACTOR_DRIVER,
                isManual = true,
                note = "Confirmado como viaje distinto del registro automático #${row.matchedTripId}"
            )
        )
        Result.success(updated.copy(id = id))
    }

    /**
     * Descarta un registro manual duplicado conservando intacto el viaje
     * detectado automáticamente y dejando constancia en el historial de eventos
     * del viaje automático conservado.
     */
    suspend fun discardManualDuplicate(manualTripId: Long): Result<Long> = db.withTransaction {
        val manualRow = dao.getTripById(manualTripId)
            ?: return@withTransaction Result.failure(IllegalArgumentException("Viaje no encontrado"))
        if (!manualRow.isManual) {
            return@withTransaction Result.failure(IllegalStateException("Solo se pueden descartar registros manuales duplicados"))
        }
        val now = System.currentTimeMillis()
        val autoRow = manualRow.matchedTripId
            .takeIf { it > 0L }
            ?.let { dao.getTripById(it) }

        if (autoRow != null) {
            eventDao.insert(
                TripLifecycle.event(
                    tripId = autoRow.id,
                    fromState = autoRow.state,
                    toState = autoRow.state,
                    now = now,
                    source = TripLifecycle.SOURCE_CENTRO,
                    actor = TripLifecycle.ACTOR_DRIVER,
                    isManual = true,
                    note = "Duplicado manual #${manualRow.id} descartado; se conserva este viaje automático"
                )
            )
        }

        dao.deleteTrip(manualRow)
        eventDao.deleteForTrip(manualRow.id)
        routePointDao.deleteForTrip(manualRow.id)
        processedOfferDao.deleteForTrips(listOf(manualRow.id))
        incidentDao.clearTripReference(manualRow.id)

        Result.success(autoRow?.id ?: 0L)
    }

    /**
     * Marca como aceptado un viaje existente (misma fila, sin duplicar).
     *
     * Resolución de identidad, en este orden:
     * 1. `id` local real (fila ya detectada).
     * 2. `hubOfferId`.
     * 3. `offerId`.
     *
     * Si el llamador no tiene el id (por ejemplo, un `TripRecord` reconstruido),
     * se reutiliza la fila que ya existe en vez de insertar una segunda.
     */
    suspend fun markAccepted(
        trip: TripRecord,
        source: String = TripLifecycle.SOURCE_CENTRO,
        actor: String = TripLifecycle.ACTOR_DRIVER,
        isManual: Boolean = true,
        note: String = "Aceptación confirmada"
    ): Long = db.withTransaction {
        markAcceptedInternal(
            trip = trip,
            source = source,
            actor = actor,
            isManual = isManual,
            note = note
        )
    }

    /**
     * Marca como aceptada (`ACTIVO`) una oferta previamente detectada identificada
     * por `offerId`/`hubOfferId`, sin duplicar fila y registrando procedencia exacta.
     */
    suspend fun markOfferAcceptedById(
        offerId: String,
        source: String = TripLifecycle.SOURCE_HUD,
        actor: String = TripLifecycle.ACTOR_DRIVER,
        isManual: Boolean = true,
        note: String = "Aceptación confirmada"
    ): Boolean = db.withTransaction {
        val row = findOfferRow(offerId) ?: return@withTransaction false
        markAcceptedInternal(
            trip = row,
            source = source,
            actor = actor,
            isManual = isManual,
            note = note
        ) > 0L
    }

    private suspend fun markAcceptedInternal(
        trip: TripRecord,
        source: String,
        actor: String,
        isManual: Boolean,
        note: String
    ): Long {
        val now = System.currentTimeMillis()
        val existing = resolveExistingTrip(trip)
        val base = if (existing != null) {
            val existingOfferCanon = OfferState.normalizeOrNull(existing.offerState)?.name
            val existingStateCanon = OfferState.normalizeOrNull(existing.state)?.name
            trip.copy(
                id = existing.id,
                offerId = trip.offerId.ifBlank { existing.offerId },
                hubOfferId = trip.hubOfferId.ifBlank { existing.hubOfferId },
                // No degradar un viaje que ya avanzó a EN_CURSO/FINALIZADO.
                offerState = if (existing.offerState.uppercase(Locale.ROOT) in ADVANCED_STATES) {
                    existingOfferCanon ?: existing.offerState
                } else {
                    trip.offerState
                },
                state = if (existing.state.uppercase(Locale.ROOT) in ADVANCED_TRIP_STATES) {
                    existingStateCanon ?: existing.state
                } else {
                    trip.state
                },
                needsReview = existing.needsReview && !isManual
            )
        } else {
            trip
        }
        val normalized = TripIntegrity.accepted(base, now, source = source)
        val id = dao.insertTrip(normalized)

        val prevStateCanon = existing?.state?.let { OfferState.normalizeOrNull(it)?.name ?: it }
        val sameStateAlreadyRecorded = existing != null &&
            prevStateCanon == normalized.state &&
            existing.stateSource == source
        if (!sameStateAlreadyRecorded) {
            eventDao.insert(
                TripLifecycle.event(
                    tripId = id,
                    fromState = existing?.state ?: "",
                    toState = normalized.state,
                    now = now,
                    source = source,
                    actor = actor,
                    isManual = isManual,
                    note = note
                )
            )
        }

        val targetOfferState = normalized.offerState.ifBlank { OfferState.ACTIVO.name }
        updateProcessedOfferState(
            row = normalized,
            offerRef = normalized.hubOfferId.ifBlank { normalized.offerId },
            state = targetOfferState,
            acceptedAt = now
        )
        return id
    }

    /**
     * Actualiza la decisión de aceptación sobre un registro existente.
     * No crea un viaje nuevo cuando ya hay id.
     */
    suspend fun setAccepted(trip: TripRecord, wasAccepted: Boolean): Long = db.withTransaction {
        val updated = TripIntegrity.setAccepted(trip, wasAccepted, System.currentTimeMillis())
        val id = dao.insertTrip(updated)
        eventDao.insert(
            TripLifecycle.event(
                tripId = id,
                fromState = trip.state,
                toState = updated.state,
                now = System.currentTimeMillis(),
                source = TripLifecycle.SOURCE_CENTRO,
                actor = TripLifecycle.ACTOR_DRIVER,
                isManual = true,
                note = if (wasAccepted) "Aceptación confirmada" else "Aceptación desmarcada"
            )
        )
        id
    }

    /**
     * Confirma el importe realmente cobrado. No modifica `grossFare`.
     * `fareDifference` se calcula solo cuando hay cobro confirmado.
     */
    suspend fun confirmCollectedFare(trip: TripRecord, actualCollectedFare: Double): Long =
        db.withTransaction {
            val updated = TripIntegrity.collectedFare(
                trip = trip,
                actualCollectedFare = actualCollectedFare,
                now = System.currentTimeMillis()
            )
            dao.insertTrip(updated)
        }

    /**
     * Guarda el espejo de un viaje cerrado por el HUB.
     *
     * Idempotencia: `hubOfferId` identifica el evento del HUB; si se reintenta el
     * espejo, se actualiza la misma fila en lugar de duplicar el viaje.
     */
    suspend fun saveMirroredTrip(hubTripId: String, trip: TripRecord): Long = db.withTransaction {
        val now = System.currentTimeMillis()
        val existing = hubTripId.takeIf { it.isNotBlank() }?.let {
            dao.getTripByHubOfferId(it) ?: dao.getTripByOfferId(it)
        }
        val normalized = TripIntegrity.mirrored(
            trip = trip,
            hubTripId = hubTripId,
            existingId = existing?.id ?: 0L,
            now = now
        )
        val id = dao.insertTrip(normalized)

        // Solo se registra evento si el estado realmente cambió: evita duplicados
        // por guardados repetidos del HUD (idempotencia del historial).
        if (existing == null || !existing.state.equals(normalized.state, ignoreCase = true)) {
            eventDao.insert(
                TripLifecycle.event(
                    tripId = id,
                    fromState = existing?.state ?: "",
                    toState = normalized.state,
                    now = now,
                    source = TripLifecycle.SOURCE_HUD,
                    actor = TripLifecycle.ACTOR_DRIVER,
                    isManual = normalized.isManual,
                    note = "Sincronización HUD → base de datos"
                )
            )
        }

        if (hubTripId.isNotBlank()) {
            processedOfferDao.updateStateByOfferId(
                offerId = hubTripId,
                state = normalized.offerState.ifBlank { OfferState.FINALIZADO.name },
                acceptedAt = now
            )
        }
        id
    }

    /** Fila activa persistida, para reconstruir el HUB después de reiniciar el proceso. */
    suspend fun getActiveTripRow(): TripRecord? = dao.getActiveTripRow()

    /**
     * Viaje activo más reciente en cualquiera de los tres estados (ACEPTADA,
     * ASIGNADA o EN_VIAJE). Se usa para restaurar el motor y para saber si el
     * flag multi-app todavía tiene sustento real en la base.
     */
    suspend fun getLatestActiveTripRow(): TripRecord? = dao.getLatestActiveTripRow()

    /** Todos los viajes activos actuales (soporte multi-viaje simultáneo). */
    suspend fun getActiveTripRows(): List<TripRecord> = dao.getActiveTripRows()

    /** Historial persistido del HUB, para reconstruir `completedTrips` al arrancar. */
    suspend fun getCompletedTripRows(limit: Int = 500): List<TripRecord> =
        dao.getCompletedTripRows(limit)

    /** Ofertas/viajes recientes, usados para sembrar la deduplicación tras un reinicio. */
    suspend fun getRecentTrips(since: Long, limit: Int = 200): List<TripRecord> =
        dao.getTripsSinceList(since, limit)

    suspend fun getTripByOfferId(offerId: String): TripRecord? =
        dao.getTripByOfferId(offerId)

    /**
     * Pasa a `EN_CURSO` la fila detectada de una oferta aceptada.
     * Permite convivir múltiples viajes activos simultáneos de distintas plataformas.
     */
    suspend fun markOfferInProgress(offerId: String): Boolean =
        markOfferStartedByIdOrRow(offerId = offerId, tripId = 0L)

    suspend fun markOfferStartedByIdOrRow(offerId: String, tripId: Long = 0L): Boolean = db.withTransaction {
        val row = (offerId.takeIf { it.isNotBlank() }?.let { findOfferRow(it) })
            ?: (tripId.takeIf { it > 0L }?.let { dao.getTripById(it) })
            ?: return@withTransaction false

        val now = System.currentTimeMillis()
        val updated = TripIntegrity.inProgress(row, now)
        if (updated === row) return@withTransaction false
        dao.insertTrip(updated)
        eventDao.insert(
            TripLifecycle.event(
                tripId = row.id,
                fromState = row.state,
                toState = updated.state,
                now = now,
                source = TripLifecycle.SOURCE_HUD,
                actor = TripLifecycle.ACTOR_DRIVER,
                isManual = true,
                note = "Viaje iniciado desde el HUD"
            )
        )
        val resolvedRef = offerId.ifBlank { row.hubOfferId.ifBlank { row.offerId } }
        updateProcessedOfferState(row, resolvedRef, OfferState.EN_CURSO.name, now)
        true
    }

    /**
     * Compatibilidad del callback de rechazo: el resultado de negocio único
     * es NO_ASIGNADO. No inserta filas ni degrada un viaje ya aceptado.
     */
    suspend fun markOfferRejected(offerId: String): Boolean =
        markOfferRejectedByIdOrRow(offerId = offerId, tripId = 0L)

    suspend fun markOfferRejectedByIdOrRow(offerId: String, tripId: Long = 0L): Boolean = db.withTransaction {
        val row = (offerId.takeIf { it.isNotBlank() }?.let { findOfferRow(it) })
            ?: (tripId.takeIf { it > 0L }?.let { dao.getTripById(it) })
            ?: return@withTransaction false
        val canonical = OfferState.normalizeOrNull(row.state)
        // Una oferta aceptada nunca puede convertirse en NO_ASIGNADA por una X tardía.
        if (row.wasAccepted || canonical?.countsAsAccepted() == true) return@withTransaction false

        val now = System.currentTimeMillis()
        val updated = TripIntegrity.rejected(row, now)
        dao.insertTrip(updated)
        eventDao.insert(
            TripLifecycle.event(
                tripId = row.id,
                fromState = row.state,
                toState = updated.state,
                now = now,
                source = TripLifecycle.SOURCE_HUD,
                actor = TripLifecycle.ACTOR_DRIVER,
                isManual = true,
                note = "Oferta no asignada (rechazada/cerrada por el conductor)"
            )
        )
        updateProcessedOfferState(row, offerId, OfferState.NO_ASIGNADA.name, null)
        true
    }

    suspend fun markOfferExpiredByIdOrRow(offerId: String, tripId: Long = 0L): Boolean = db.withTransaction {
        val row = (offerId.takeIf { it.isNotBlank() }?.let { findOfferRow(it) })
            ?: (tripId.takeIf { it > 0L }?.let { dao.getTripById(it) })
            ?: return@withTransaction false
        val canonical = OfferState.normalizeOrNull(row.state)
        if (row.wasAccepted || canonical != OfferState.DETECTADA) return@withTransaction false

        val now = System.currentTimeMillis()
        val updated = TripLifecycle.apply(
            trip = row,
            toState = OfferState.NO_ASIGNADA,
            now = now,
            source = TripLifecycle.SOURCE_HUD,
            actor = TripLifecycle.ACTOR_SYSTEM,
            isManual = false,
            note = "Oferta no asignada: venció el tiempo del HUB sin aceptación"
        )
        dao.insertTrip(updated)
        eventDao.insert(
            TripLifecycle.event(
                tripId = row.id,
                fromState = row.state,
                toState = updated.state,
                now = now,
                source = TripLifecycle.SOURCE_HUD,
                actor = TripLifecycle.ACTOR_SYSTEM,
                isManual = false,
                note = "Oferta no asignada por vencimiento sin aceptación"
            )
        )
        updateProcessedOfferState(row, offerId, OfferState.NO_ASIGNADA.name, null)
        true
    }

    private suspend fun resolveExistingTrip(trip: TripRecord): TripRecord? {
        if (trip.id > 0L) {
            dao.getTripById(trip.id)?.let { return it }
        }
        trip.hubOfferId.takeIf { it.isNotBlank() }
            ?.let { dao.getTripByHubOfferId(it) }
            ?.let { return it }
        trip.offerId.takeIf { it.isNotBlank() }
            ?.let { dao.getTripByOfferId(it) }
            ?.let { return it }
        return null
    }

    private suspend fun findOfferRow(offerId: String): TripRecord? =
        dao.getTripByOfferId(offerId) ?: dao.getTripByHubOfferId(offerId)

    /**
     * Mantiene `processed_offers` alineada con la fila de `trips`, incluida la
     * referencia original de la oferta aunque el llamador use `hubOfferId`.
     */
    private suspend fun updateProcessedOfferState(
        row: TripRecord,
        offerRef: String,
        state: String,
        acceptedAt: Long?
    ) {
        val refs = setOf(offerRef, row.offerId, row.hubOfferId)
            .filter { it.isNotBlank() }
        for (ref in refs) {
            processedOfferDao.updateStateByOfferId(ref, state, acceptedAt)
        }
    }

    suspend fun deleteTrip(trip: TripRecord) = db.withTransaction {
        // Borrar la fila principal también debe limpiar toda su trazabilidad
        // dependiente; de lo contrario processed_offers puede seguir bloqueando
        // la redetección de una oferta que el conductor eliminó manualmente.
        dao.deleteTrip(trip)
        eventDao.deleteForTrip(trip.id)
        routePointDao.deleteForTrip(trip.id)
        processedOfferDao.deleteForTrips(listOf(trip.id))
        incidentDao.clearTripReference(trip.id)
    }

    suspend fun clearAllTrips() = db.withTransaction {
        dao.clearAllTrips()
        processedOfferDao.clearAll()
        eventDao.clearAll()
        routePointDao.clearAll()
        // Las sesiones de escaneo no pertenecen al historial de viajes.
    }

    /**
     * Limpia solo el historial generado por lectores/HUB. Conserva los viajes
     * manuales y cualquier viaje todavía activo para no perder el mini-HUB.
     */
    suspend fun clearScannedHistory(): Int = db.withTransaction {
        val ids = dao.getScannedHistoryTripIds()
        if (ids.isEmpty()) return@withTransaction 0
        eventDao.deleteForTrips(ids)
        routePointDao.deleteForTrips(ids)
        ids.forEach { incidentDao.clearTripReference(it) }
        processedOfferDao.deleteForTrips(ids)
        dao.deleteTripsByIds(ids)
    }

    suspend fun deleteTripsOlderThan(cutoffEpoch: Long): Int = db.withTransaction {
        // Se recogen los IDs antes del DELETE para limpiar eventos y puntos GPS
        // de exactamente las mismas filas (la retención nunca toca activos).
        val idsToDelete = dao.getTripIdsOlderThan(cutoffEpoch)
        if (idsToDelete.isNotEmpty()) {
            eventDao.deleteForTrips(idsToDelete)
            routePointDao.deleteForTrips(idsToDelete)
            // Los reclamos/incidentes sobreviven al viaje, pero quedan
            // desvinculados; nunca deben conservar un tripId huérfano.
            idsToDelete.forEach { incidentDao.clearTripReference(it) }
        }
        val deleted = dao.deleteTripsOlderThan(cutoffEpoch)
        processedOfferDao.deleteOlderThan(cutoffEpoch)
        // Las sesiones abiertas nunca se tocan; las cerradas siguen la misma
        // retención que el historial para no crecer sin límite.
        workSessionDao.deleteClosedSessionsBefore(cutoffEpoch)
        deleted
    }

    // ---------------------------------------------------------------------
    // Rutas GPS y sesiones de escaneo (DB v16)
    // ---------------------------------------------------------------------

    suspend fun routePointsForTrip(tripId: Long): List<TripRoutePoint> =
        routePointDao.getForTripList(tripId)

    suspend fun latestRoutePointForTrip(tripId: Long): TripRoutePoint? =
        routePointDao.getLatestForTrip(tripId)

    fun routePointsForTripFlow(tripId: Long): Flow<List<TripRoutePoint>> =
        routePointDao.getForTrip(tripId)

    suspend fun routePointsForTrips(tripIds: List<Long>): List<TripRoutePoint> =
        if (tripIds.isEmpty()) emptyList() else routePointDao.getForTrips(tripIds)

    /**
     * Persiste un punto GPS solo si el viaje sigue EN_CURSO en la misma
     * transacción que inserta el punto. Evita callbacks tardíos después del cierre.
     */
    suspend fun saveRoutePointIfTripInProgress(point: TripRoutePoint): Boolean = db.withTransaction {
        if (point.tripId <= 0L) return@withTransaction false
        val trip = dao.getTripById(point.tripId) ?: return@withTransaction false
        if (OfferState.normalizeOrNull(trip.state) != OfferState.EN_CURSO) {
            return@withTransaction false
        }
        routePointDao.insert(point)
        true
    }

    suspend fun saveRoutePoint(point: TripRoutePoint): Long =
        routePointDao.insert(point)

    suspend fun saveRoutePoints(points: List<TripRoutePoint>) {
        if (points.isNotEmpty()) routePointDao.insertAll(points)
    }

    fun allRoutePointsFlow(): Flow<List<TripRoutePoint>> = routePointDao.getAllFlow()

    suspend fun allRoutePoints(): List<TripRoutePoint> = routePointDao.getAllList()

    suspend fun countRoutePointsForTrip(tripId: Long): Int =
        routePointDao.countForTrip(tripId)

    suspend fun markRouteRecorded(tripId: Long) {
        dao.markRouteRecorded(tripId)
    }

    /**
     * Completa únicamente coordenadas faltantes (0.0) a partir de geocodificación real.
     * Nunca sobrescribe coordenadas válidas existentes ni inventa posiciones.
     */
    suspend fun updateTripCoordinates(
        tripId: Long,
        originLat: Double? = null,
        originLng: Double? = null,
        destinationLat: Double? = null,
        destinationLng: Double? = null
    ): Boolean {
        val current = dao.getTripById(tripId) ?: return false
        val newOriginValid = originLat != null && originLng != null && GeoProjection.isValidCoordinate(originLat, originLng)
        val newDestValid = destinationLat != null && destinationLng != null && GeoProjection.isValidCoordinate(destinationLat, destinationLng)

        val finalOriginLat = if (!GeoProjection.isValidCoordinate(current.originLat, current.originLng) && newOriginValid) originLat!! else current.originLat
        val finalOriginLng = if (!GeoProjection.isValidCoordinate(current.originLat, current.originLng) && newOriginValid) originLng!! else current.originLng
        val finalDestLat = if (!GeoProjection.isValidCoordinate(current.destinationLat, current.destinationLng) && newDestValid) destinationLat!! else current.destinationLat
        val finalDestLng = if (!GeoProjection.isValidCoordinate(current.destinationLat, current.destinationLng) && newDestValid) destinationLng!! else current.destinationLng

        if (finalOriginLat == current.originLat && finalOriginLng == current.originLng &&
            finalDestLat == current.destinationLat && finalDestLng == current.destinationLng
        ) {
            return false
        }
        return dao.updateCoordinates(
            id = tripId,
            originLat = finalOriginLat,
            originLng = finalOriginLng,
            destinationLat = finalDestLat,
            destinationLng = finalDestLng,
            updatedAt = System.currentTimeMillis()
        ) > 0
    }

    /**
     * Completa origen y/o destino únicamente con puntos GPS reales guardados en
     * `trip_route_points` cuando las coordenadas del viaje todavía están vacías (0.0).
     * - Si hay >= 1 punto válido y falta origen, completa origen con el primero.
     * - Si hay >= 2 puntos válidos, `includeDestination == true` y falta destino,
     *   completa destino con el último punto real.
     * - Nunca sobrescribe coordenadas válidas existentes ni inventa posiciones.
     */
    suspend fun fillMissingCoordinatesFromRoutePoints(
        tripId: Long,
        includeDestination: Boolean = true
    ): Boolean {
        if (tripId <= 0L) return false
        val validPoints = routePointDao.getForTripList(tripId)
            .filter { GeoProjection.isValidCoordinate(it.lat, it.lng) }
            .sortedWith(compareBy<TripRoutePoint> { it.recordedAt }.thenBy { it.id })
        if (validPoints.isEmpty()) return false

        val first = validPoints.first()
        val last = if (includeDestination && validPoints.size >= 2) validPoints.last() else null
        return updateTripCoordinates(
            tripId = tripId,
            originLat = first.lat,
            originLng = first.lng,
            destinationLat = last?.lat,
            destinationLng = last?.lng
        )
    }

    // ---------------------------------------------------------------------
    // Evidencias e incidentes locales
    // ---------------------------------------------------------------------

    fun allIncidentsFlow(): Flow<List<TripIncident>> = incidentDao.getAllFlow()

    fun incidentsForTripFlow(tripId: Long): Flow<List<TripIncident>> = incidentDao.getForTripFlow(tripId)

    suspend fun allIncidentsList(): List<TripIncident> = incidentDao.getAllList()

    suspend fun saveIncident(incident: TripIncident): Long {
        val now = System.currentTimeMillis()
        val normalized = if (incident.id == 0L) {
            incident.copy(createdAt = now, updatedAt = now)
        } else {
            incident.copy(updatedAt = now)
        }
        return incidentDao.insert(normalized)
    }

    suspend fun updateIncident(incident: TripIncident) {
        incidentDao.update(incident.copy(updatedAt = System.currentTimeMillis()))
    }

    suspend fun deleteIncident(incident: TripIncident) {
        incidentDao.delete(incident)
    }

    suspend fun saveWorkSession(session: WorkSession): Long =
        workSessionDao.insert(session)

    suspend fun updateWorkSession(session: WorkSession) =
        workSessionDao.update(session)

    /** Crea una sesión abierta; devuelve su id. */
    suspend fun openWorkSession(
        platform: String = "",
        source: String = ""
    ): Long = workSessionDao.insert(
        WorkSession(
            startAt = System.currentTimeMillis(),
            endAt = 0L,
            platform = platform,
            source = source,
            autoClosed = false
        )
    )

    suspend fun closeWorkSession(id: Long, autoClosed: Boolean = false) {
        if (id > 0L) {
            workSessionDao.closeSession(id, System.currentTimeMillis(), autoClosed)
        }
    }

    /** Cierra sesiones huérfanas de un cierre abrupto (más de [maxAgeHours] h). */
    suspend fun closeStaleWorkSessions(maxAgeHours: Int = 12): Int {
        val now = System.currentTimeMillis()
        val before = now - maxAgeHours.toLong() * 3_600_000L
        return workSessionDao.closeStaleSessions(before, now)
    }

    suspend fun allWorkSessions(): List<WorkSession> = workSessionDao.getAllList()

    suspend fun openWorkSessions(): List<WorkSession> = workSessionDao.getOpenSessions()

    suspend fun openWorkSession(): WorkSession? = workSessionDao.getOpenSession()

    /**
     * Fase de base de datos de una restauración E1.6.
     *
     * - `trips == null` significa "conservar el historial actual".
     * - `trips == emptyList()` significa "borrar el historial actual".
     * - Una lista con viajes significa "reemplazar el historial actual".
     *
     * Turnos y mantenimiento siempre se reemplazan por los del backup. Todo se
     * aplica en una única transacción: si algo falla, Room hace rollback y la
     * base queda exactamente como estaba.
     */
    suspend fun restoreBackupData(
        trips: List<TripRecord>?,
        shifts: List<com.example.data.model.DailyShiftSummary>,
        maintenance: List<com.example.data.model.MaintenanceLog>,
        routePoints: List<BackupRoutePoint> = emptyList(),
        workSessions: List<BackupWorkSession> = emptyList(),
        stateEvents: List<BackupTripStateEvent> = emptyList(),
        processedOffers: List<BackupProcessedOffer> = emptyList(),
        tripIncidents: List<BackupTripIncident> = emptyList(),
        restoreStateEvents: Boolean = false,
        restoreProcessedOffers: Boolean = false,
        restoreIncidents: Boolean = false
    ): BackupRestoreCounts = db.withTransaction {
        // Un reemplazo/borrado del historial nunca puede eliminar un viaje aceptado
        // o en curso. La comprobación ocurre antes de tocar turnos, mantenimiento,
        // sesiones o cualquier tabla; KEEP (trips == null) sigue permitido.
        if (trips != null) {
            val activeCount = dao.getActiveTripRows().size
            if (activeCount > 0) throw ActiveTripsRestoreBlockedException(activeCount)
        }

        val maintenanceDao = db.maintenanceDao()
        val shiftDao = db.dailyShiftDao()

        val initialTrips = dao.countAllTrips()
        val initialRoutePoints = routePointDao.countAll()
        val initialStateEvents = eventDao.countAll()
        val initialProcessedOffers = processedOfferDao.countAll()
        val initialIncidents = incidentDao.countAll()

        maintenanceDao.clearAllLogs()
        if (maintenance.isNotEmpty()) {
            maintenanceDao.insertLogs(maintenance.map { it.copy(id = 0) })
        }

        shiftDao.clearAllDailyShifts()
        if (shifts.isNotEmpty()) {
            shiftDao.insertDailyShifts(shifts.map { it.copy(id = 0) })
        }

        // Las sesiones de escaneo son independientes del historial de viajes:
        // igual que los turnos, se reemplazan por las del backup.
        workSessionDao.clearAll()
        if (workSessions.isNotEmpty()) {
            workSessionDao.insertAll(
                workSessions.map {
                    com.example.domain.analytics.SessionRestore.toWorkSession(it)
                }
            )
        }

        val expectedTrips: Int
        val expectedRoutePoints: Int
        val expectedStateEvents: Int
        val expectedProcessedOffers: Int
        val expectedIncidents: Int

        if (trips != null) {
            // Reemplazo completo: las filas nuevas reciben ids nuevos y puntos GPS,
            // eventos de estado, ofertas procesadas e incidentes se remapean por índice.
            routePointDao.clearAll()
            eventDao.clearAll()
            dao.clearAllTrips()
            processedOfferDao.clearAll()

            val insertedIds = if (trips.isEmpty()) {
                emptyList()
            } else {
                // Sin ids locales y sin texto crudo de captura.
                dao.insertTripsReturningIds(
                    trips.map { it.copy(id = 0, rawTextSnippet = "") }
                )
            }
            expectedTrips = trips.size
            val idByTripIndex = insertedIds.withIndex().associate { it.index to it.value }

            val mappedPoints = if (trips.isEmpty()) {
                emptyList()
            } else {
                routePoints.map { point ->
                    val newTripId = idByTripIndex[point.tripIndex]
                        ?: error("Referencia de viaje inválida en punto de ruta: ${point.tripIndex}")
                    TripRoutePoint(
                        tripId = newTripId,
                        lat = point.lat,
                        lng = point.lng,
                        recordedAt = point.recordedAt,
                        accuracyMeters = point.accuracyMeters,
                        source = point.source
                    )
                }
            }
            if (mappedPoints.isNotEmpty()) {
                routePointDao.insertAll(mappedPoints)
            }
            expectedRoutePoints = mappedPoints.size

            val mappedEvents = if (restoreStateEvents && trips.isNotEmpty()) {
                stateEvents.map { ev ->
                    val newTripId = idByTripIndex[ev.tripIndex]
                        ?: error("Referencia de viaje inválida en evento de estado: ${ev.tripIndex}")
                    TripStateEvent(
                        id = 0L,
                        tripId = newTripId,
                        fromState = ev.fromState,
                        toState = ev.toState,
                        changedAt = ev.changedAt,
                        source = ev.source,
                        actor = ev.actor,
                        isManual = ev.isManual,
                        note = ev.note
                    )
                }
            } else {
                emptyList()
            }
            if (mappedEvents.isNotEmpty()) {
                eventDao.insertAll(mappedEvents)
            }
            expectedStateEvents = mappedEvents.size

            val mappedOffers = if (restoreProcessedOffers && trips.isNotEmpty()) {
                processedOffers.map { offer ->
                    val newTripId = if (offer.tripIndex != null) {
                        idByTripIndex[offer.tripIndex]
                            ?: error("Referencia de viaje inválida en oferta procesada: ${offer.tripIndex}")
                    } else {
                        null
                    }
                    ProcessedOfferEntity(
                        id = 0L,
                        offerId = offer.offerId?.trim()?.takeIf { it.isNotEmpty() },
                        platform = offer.platform,
                        fingerprint = offer.fingerprint,
                        detectedAt = offer.detectedAt,
                        acceptedAt = offer.acceptedAt,
                        tripId = newTripId,
                        state = offer.state
                    )
                }
            } else {
                emptyList()
            }
            if (mappedOffers.isNotEmpty()) {
                processedOfferDao.insertAll(mappedOffers)
            }
            expectedProcessedOffers = mappedOffers.size

            if (restoreIncidents && trips.isNotEmpty()) {
                incidentDao.clearAll()
                val mappedIncidents = tripIncidents.map { inc ->
                    val newTripId = if (inc.tripIndex != null) {
                        idByTripIndex[inc.tripIndex]
                            ?: error("Referencia de viaje inválida en incidente: ${inc.tripIndex}")
                    } else {
                        0L
                    }
                    TripIncident(
                        id = 0L,
                        tripId = newTripId,
                        platform = inc.platform,
                        category = inc.category,
                        title = inc.title,
                        description = inc.description,
                        photoPathsRaw = inc.photoPathsRaw,
                        status = inc.status,
                        createdAt = inc.createdAt,
                        updatedAt = inc.updatedAt,
                        exportedAt = inc.exportedAt
                    )
                }
                if (mappedIncidents.isNotEmpty()) {
                    incidentDao.insertAll(mappedIncidents)
                }
                expectedIncidents = mappedIncidents.size
            } else {
                // Copia anterior sin sección de incidentes o borrado de viajes sin historial en copia:
                // no se borran incidentes irrecuperables, pero se desvinculan para evitar falsos enlaces por ID.
                incidentDao.clearLinkedTripReferences()
                val existingAfterUnlink = incidentDao.getAllList()
                check(existingAfterUnlink.size == initialIncidents) {
                    "Restauración inconsistente: desvinculación de incidentes"
                }
                var extraGeneralCount = 0
                if (restoreIncidents) {
                    val existingKeys = existingAfterUnlink.mapTo(mutableSetOf()) { incidentNaturalKey(it) }
                    val generalIncidents = tripIncidents
                        .filter { it.tripIndex == null }
                        .map { inc ->
                            TripIncident(
                                id = 0L,
                                tripId = 0L,
                                platform = inc.platform,
                                category = inc.category,
                                title = inc.title,
                                description = inc.description,
                                photoPathsRaw = inc.photoPathsRaw,
                                status = inc.status,
                                createdAt = inc.createdAt,
                                updatedAt = inc.updatedAt,
                                exportedAt = inc.exportedAt
                            )
                        }
                        .filter { existingKeys.add(incidentNaturalKey(it)) }
                    if (generalIncidents.isNotEmpty()) {
                        incidentDao.insertAll(generalIncidents)
                    }
                    extraGeneralCount = generalIncidents.size
                }
                expectedIncidents = initialIncidents + extraGeneralCount
            }
        } else {
            // Se conserva el historial actual: viajes, rutas, eventos, ofertas e incidentes
            // existentes permanecen intactos; solo se agregan incidentes generales nuevos.
            expectedTrips = initialTrips
            expectedRoutePoints = initialRoutePoints
            expectedStateEvents = initialStateEvents
            expectedProcessedOffers = initialProcessedOffers

            val existingIncidents = incidentDao.getAllList()
            check(existingIncidents.size == initialIncidents) {
                "Restauración inconsistente: incidentes existentes"
            }
            var extraGeneralCount = 0
            if (restoreIncidents) {
                val existingKeys = existingIncidents.mapTo(mutableSetOf()) { incidentNaturalKey(it) }
                val generalIncidents = tripIncidents
                    .filter { it.tripIndex == null }
                    .map { inc ->
                        TripIncident(
                            id = 0L,
                            tripId = 0L,
                            platform = inc.platform,
                            category = inc.category,
                            title = inc.title,
                            description = inc.description,
                            photoPathsRaw = inc.photoPathsRaw,
                            status = inc.status,
                            createdAt = inc.createdAt,
                            updatedAt = inc.updatedAt,
                            exportedAt = inc.exportedAt
                        )
                    }
                    .filter { existingKeys.add(incidentNaturalKey(it)) }
                if (generalIncidents.isNotEmpty()) {
                    incidentDao.insertAll(generalIncidents)
                }
                extraGeneralCount = generalIncidents.size
            }
            expectedIncidents = initialIncidents + extraGeneralCount
        }

        val finalTrips = dao.countAllTrips()
        val finalShifts = shiftDao.countAll()
        val finalMaintenance = maintenanceDao.countAll()
        val finalRoutePoints = routePointDao.countAll()
        val finalWorkSessions = workSessionDao.countAll()
        val finalStateEvents = eventDao.countAll()
        val finalProcessedOffers = processedOfferDao.countAll()
        val finalIncidents = incidentDao.countAll()

        check(finalTrips == expectedTrips) { "Restauración inconsistente: viajes" }
        check(finalShifts == shifts.size) { "Restauración inconsistente: turnos" }
        check(finalMaintenance == maintenance.size) { "Restauración inconsistente: mantenimiento" }
        check(finalRoutePoints == expectedRoutePoints) {
            "Restauración inconsistente: puntos de ruta"
        }
        check(finalWorkSessions == workSessions.size) {
            "Restauración inconsistente: sesiones"
        }
        check(finalStateEvents == expectedStateEvents) {
            "Restauración inconsistente: historial de estados"
        }
        check(finalProcessedOffers == expectedProcessedOffers) {
            "Restauración inconsistente: ofertas procesadas"
        }
        check(finalIncidents == expectedIncidents) {
            "Restauración inconsistente: incidentes"
        }

        BackupRestoreCounts(
            trips = finalTrips,
            shifts = finalShifts,
            maintenance = finalMaintenance,
            routePoints = finalRoutePoints,
            workSessions = finalWorkSessions,
            stateEvents = finalStateEvents,
            processedOffers = finalProcessedOffers,
            incidents = finalIncidents
        )
    }

    private fun incidentNaturalKey(incident: TripIncident): List<String> = listOf(
        incident.platform,
        incident.category,
        incident.title,
        incident.description,
        incident.createdAt.toString()
    )

    /**
     * Registra la identidad de una oferta procesada. La tabla todavía no se usa
     * para rechazar ofertas; solo deja rastro persistente e idempotente.
     */
    private suspend fun registerProcessedOffer(trip: TripRecord, tripId: Long) {
        val record = ProcessedOfferEntity(
            offerId = trip.offerId.takeIf { it.isNotBlank() },
            platform = trip.platform.trim().lowercase(Locale.ROOT),
            fingerprint = TripIntegrity.fingerprintOf(trip),
            detectedAt = trip.timestamp,
            acceptedAt = if (trip.wasAccepted) System.currentTimeMillis() else null,
            tripId = tripId,
            state = trip.offerState
        )
        processedOfferDao.insert(record)
    }

    companion object {
        /**
         * TripRepository es un adaptador sin estado propio: cada instancia debe
         * quedar ligada exactamente a la AppDatabase recibida. Cachear una única
         * instancia global podía conservar DAOs de una base anterior (especialmente
         * en recreaciones del proceso y pruebas Robolectric), haciendo que las
         * escrituras y los observadores GPS/Room consultaran bases distintas.
         */
        fun getInstance(db: AppDatabase): TripRepository = TripRepository(db)
    }
}

data class BackupRestoreCounts(
    val trips: Int,
    val shifts: Int,
    val maintenance: Int,
    val routePoints: Int = 0,
    val workSessions: Int = 0,
    val stateEvents: Int = 0,
    val processedOffers: Int = 0,
    val incidents: Int = 0
)

data class TripTransitionResult(
    val trip: TripRecord,
    val event: TripStateEvent,
    val corrected: Boolean
)
