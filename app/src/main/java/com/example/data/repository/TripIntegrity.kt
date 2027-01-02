package com.example.data.repository

import com.example.data.model.TripRecord
import com.example.hub.engine.TripLifecycle
import com.example.hub.model.OfferState
import java.util.Locale

/**
 * Reglas puras de integridad de viajes, separadas de Room para poder probarlas
 * en JVM. No acceden a la base de datos ni deciden duplicados de negocio.
 */
internal object TripIntegrity {

    /**
     * Normaliza una oferta recién detectada.
     *
     * Si la oferta ya existía y el conductor la había aceptado, **no se degrada**:
     * se conservan `wasAccepted`, `acceptedFare`, el cobro confirmado, la diferencia
     * y el timestamp original. Volver a detectar la misma oferta no debe borrar el
     * trabajo del conductor ni duplicar el viaje.
     */
    fun detectedOffer(trip: TripRecord, existing: TripRecord?, now: Long): TripRecord {
        val alreadyAccepted = existing?.wasAccepted == true
        val existingCanonical = existing?.state?.let { OfferState.normalizeOrNull(it) }
        val preserveExisting = existing != null && (
            alreadyAccepted ||
                existingCanonical?.countsAsAccepted() == true ||
                existingCanonical?.isTerminal() == true
            )
        val resolvedState = if (preserveExisting) {
            existingCanonical?.name ?: existing.state
        } else {
            OfferState.DETECTADA.name
        }
        val resolvedOfferState = if (preserveExisting) {
            existing.offerState.takeIf { it.isNotBlank() } ?: resolvedState
        } else {
            OfferState.DETECTADA.name
        }
        return trip.copy(
            id = existing?.id ?: trip.id,
            // El bruto ofrecido nunca se reemplaza por el cobrado.
            grossFare = trip.grossFare,
            timestamp = existing?.timestamp ?: trip.timestamp,
            isManual = false,
            captureMethod = trip.captureMethod.ifBlank { "AUTO" },
            wasAccepted = if (preserveExisting) existing.wasAccepted else trip.wasAccepted,
            acceptedFare = if (preserveExisting) existing!!.acceptedFare else trip.acceptedFare,
            actualCollectedFare = existing?.actualCollectedFare ?: trip.actualCollectedFare,
            fareDifference = existing?.fareDifference ?: trip.fareDifference,
            hubOfferId = existing?.hubOfferId?.takeIf { it.isNotBlank() } ?: trip.hubOfferId,
            offerState = resolvedOfferState,
            // Re-detectar la misma oferta no debe degradar un viaje ya aceptado/en curso/finalizado,
            // ni un valor por defecto del constructor ("FINALIZADO") debe marcar una oferta nueva como realizada.
            state = resolvedState,
            stateSource = if (preserveExisting) existing.stateSource.ifBlank { trip.stateSource } else trip.stateSource,
            assignedAt = if (preserveExisting) existing.assignedAt else trip.assignedAt,
            finalizedAt = if (preserveExisting) existing.finalizedAt else trip.finalizedAt,
            notAssignedAt = if (preserveExisting) existing.notAssignedAt else trip.notAssignedAt,
            cancelledAt = if (preserveExisting) existing.cancelledAt else trip.cancelledAt,
            stateUpdatedAt = if (preserveExisting) existing.stateUpdatedAt else trip.stateUpdatedAt,
            updatedAt = now
        )
    }

    fun manualTrip(trip: TripRecord, now: Long): TripRecord {
        // El campo del formulario es "Tarifa Cobrada / Bruto": el conductor confirma
        // explícitamente lo que cobró, por eso el cobrado se registra aparte.
        val collected = trip.actualCollectedFare ?: trip.grossFare
        val canonicalState = OfferState.normalize(trip.state, OfferState.FINALIZADO)
        val state = canonicalState.name
        val accepted = canonicalState.countsAsAccepted()
        return trip.copy(
            wasAccepted = accepted,
            isManual = true,
            manualSource = trip.manualSource.ifBlank { "MANUAL" },
            acceptedFare = if (trip.acceptedFare > 0.0) trip.acceptedFare else trip.grossFare,
            actualCollectedFare = collected,
            fareDifference = trip.fareDifference ?: (collected - trip.grossFare),
            offerState = trip.offerState.takeIf { it.isNotBlank() }
                ?.let { OfferState.normalize(it, canonicalState).name } ?: state,
            state = state,
            stateUpdatedAt = if (trip.stateUpdatedAt > 0L) trip.stateUpdatedAt else now,
            stateSource = trip.stateSource.ifBlank { TripLifecycle.SOURCE_CENTRO },
            assignedAt = if (accepted && trip.assignedAt == 0L) now else trip.assignedAt,
            finalizedAt = if (canonicalState == OfferState.FINALIZADO && trip.finalizedAt == 0L) now else trip.finalizedAt,
            updatedAt = now
        )
    }

    fun accepted(
        trip: TripRecord,
        now: Long,
        source: String = trip.stateSource
    ): TripRecord {
        val currentState = OfferState.normalizeOrNull(trip.state)
        val currentOfferState = OfferState.normalizeOrNull(trip.offerState)
        val targetState = when (currentState) {
            OfferState.EN_CURSO,
            OfferState.FINALIZADO,
            OfferState.CANCELADA,
            OfferState.NO_ASIGNADA,
            OfferState.ACTIVO -> currentState.name
            else -> OfferState.ACTIVO.name
        }
        val targetOfferState = when (currentOfferState) {
            OfferState.EN_CURSO,
            OfferState.FINALIZADO,
            OfferState.ACTIVO -> currentOfferState.name
            else -> OfferState.ACTIVO.name
        }
        return trip.copy(
            wasAccepted = true,
            acceptedFare = if (trip.acceptedFare > 0.0) trip.acceptedFare else trip.grossFare,
            offerState = targetOfferState,
            state = targetState,
            assignedAt = if (trip.assignedAt == 0L) now else trip.assignedAt,
            stateSource = source.ifBlank { trip.stateSource },
            stateUpdatedAt = now,
            updatedAt = now
        )
    }

    /**
     * Avance a EN_CURSO. Nunca degrada un viaje ya finalizado: una confirmación
     * de aceptación retrasada no debe resucitar un viaje cerrado.
     */
    fun inProgress(trip: TripRecord, now: Long): TripRecord =
        if (OfferState.normalizeOrNull(trip.state) == OfferState.FINALIZADO) {
            trip
        } else {
            trip.copy(
                wasAccepted = true,
                acceptedFare = if (trip.acceptedFare > 0.0) trip.acceptedFare else trip.grossFare,
                offerState = OfferState.EN_CURSO.name,
                state = OfferState.EN_CURSO.name,
                assignedAt = if (trip.assignedAt == 0L) now else trip.assignedAt,
                stateUpdatedAt = now,
                updatedAt = now
            )
        }

    /** Toda oferta no aceptada termina NO_ASIGNADA, sin tocar el importe bruto. */
    fun rejected(trip: TripRecord, now: Long): TripRecord {
        // Defensa de última línea: una X/callback atrasado nunca degrada una
        // aceptación ya confirmada, incluso si algún llamador omite su guardia.
        if (trip.wasAccepted || OfferState.normalizeOrNull(trip.state)?.countsAsAccepted() == true) {
            return trip
        }
        return trip.copy(
            wasAccepted = false,
            offerState = OfferState.NO_ASIGNADA.name,
            state = OfferState.NO_ASIGNADA.name,
            notAssignedAt = now,
            stateUpdatedAt = now,
            updatedAt = now
        )
    }

    fun setAccepted(trip: TripRecord, wasAccepted: Boolean, now: Long): TripRecord {
        val current = OfferState.normalizeOrNull(trip.state)
        val currentOffer = OfferState.normalizeOrNull(trip.offerState)
        return trip.copy(
            wasAccepted = wasAccepted,
            acceptedFare = when {
                !wasAccepted -> trip.acceptedFare
                trip.acceptedFare > 0.0 -> trip.acceptedFare
                else -> trip.grossFare
            },
            offerState = when {
                wasAccepted && currentOffer == null -> OfferState.ACTIVO.name
                !wasAccepted && currentOffer == OfferState.ACTIVO -> OfferState.DETECTADA.name
                else -> currentOffer?.name ?: trip.offerState
            },
            state = when {
                wasAccepted && (current == null || (!current.countsAsAccepted() && current != OfferState.CANCELADA && current != OfferState.NO_ASIGNADA)) ->
                    OfferState.ACTIVO.name
                !wasAccepted && current == OfferState.ACTIVO -> OfferState.DETECTADA.name
                else -> current?.name ?: trip.state
            },
            assignedAt = if (wasAccepted && trip.assignedAt == 0L) now else trip.assignedAt,
            stateUpdatedAt = now,
            updatedAt = now
        )
    }
    /**
     * `fareDifference` solo existe cuando hay un cobro confirmado. Nunca se
     * calcula contra el importe ofrecido ni se asume 0.
     */
    fun collectedFare(trip: TripRecord, actualCollectedFare: Double, now: Long): TripRecord =
        trip.copy(
            actualCollectedFare = actualCollectedFare.coerceAtLeast(0.0),
            fareDifference = actualCollectedFare.coerceAtLeast(0.0) - trip.grossFare,
            platformCompensationReceived = if (actualCollectedFare < trip.grossFare) {
                trip.platformCompensationReceived.coerceAtLeast(0.0)
                    .coerceAtMost(trip.grossFare - actualCollectedFare)
            } else 0.0,
            platformCompensationStatus = when {
                actualCollectedFare >= trip.grossFare -> "NONE"
                trip.platformCompensationReceived >= trip.grossFare - actualCollectedFare -> "PAID"
                trip.platformCompensationReceived > 0.0 -> "PARTIAL"
                else -> "PENDING"
            },
            updatedAt = now
        )

    fun mirrored(
        trip: TripRecord,
        hubTripId: String,
        existingId: Long,
        now: Long
    ): TripRecord =
        trip.copy(
            id = if (existingId > 0) existingId else trip.id,
            hubOfferId = hubTripId,
            updatedAt = now,
            syncedAt = now
        )

    /**
     * Huella normalizada de apoyo. No es una identidad única: dos ofertas
     * distintas pueden compartirla. Se usa junto con una ventana temporal.
     */
    fun fingerprintOf(trip: TripRecord): String {
        fun normalize(value: String): String =
            value.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")

        val fare = String.format(Locale.US, "%.2f", trip.grossFare)
        return listOf(
            normalize(trip.platform),
            fare,
            normalize(trip.origin),
            normalize(trip.destination)
        ).joinToString("|")
    }

    /**
     * Regla pura para detectar si un registro manual puede coincidir con una
     * detección automática del mismo hecho (ventana ±60 min, misma plataforma
     * normalizada y tarifa dentro de ±15 % o $300).
     */
    fun isPossibleManualDuplicate(manual: TripRecord, candidate: TripRecord): Boolean {
        if (candidate.isManual) return false
        val samePlatform = candidate.platform.equals(manual.platform, ignoreCase = true) ||
            com.example.domain.analytics.PlatformGroup.from(candidate.platform) ==
            com.example.domain.analytics.PlatformGroup.from(manual.platform)
        if (!samePlatform) return false
        val fareTol = maxOf(300.0, manual.grossFare * 0.15)
        if (kotlin.math.abs(candidate.grossFare - manual.grossFare) > fareTol) return false
        return kotlin.math.abs(candidate.timestamp - manual.timestamp) <= 60 * 60 * 1000L
    }

    /**
     * Confirma que un viaje manual marcado como posible duplicado es un viaje
     * distinto del registro automático vinculado, habilitándolo para contar si
     * está FINALIZADA sin borrar el vínculo histórico (`matchedTripId`).
     */
    fun confirmDistinctManualTrip(trip: TripRecord, now: Long): TripRecord =
        trip.copy(
            manualMatchConfirmed = true,
            needsReview = false,
            stateSource = com.example.hub.engine.TripLifecycle.SOURCE_CENTRO,
            updatedAt = now
        )
}
