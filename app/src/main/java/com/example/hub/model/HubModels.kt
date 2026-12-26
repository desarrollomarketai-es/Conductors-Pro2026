package com.example.hub.model

import java.util.Locale
import java.util.UUID

enum class HubPlatform(val displayName: String, val isOperational: Boolean = true) {
    UBER("Uber", isOperational = true),
    DIDI("DiDi", isOperational = true),
    CABIFY("Cabify", isOperational = true),
    INDRIVE("InDrive", isOperational = false),
    AREMO("aRemo", isOperational = false),
    BOLT("Bolt", isOperational = false);

    companion object {
        fun fromString(value: String): HubPlatform? = when {
            value.contains("uber", ignoreCase = true) -> UBER
            value.contains("didi", ignoreCase = true) || value.contains("taxis99", ignoreCase = true) -> DIDI
            value.contains("cabify", ignoreCase = true) -> CABIFY
            value.contains("indrive", ignoreCase = true) || value.contains("indriver", ignoreCase = true) -> INDRIVE
            value.contains("aremo", ignoreCase = true) -> AREMO
            value.contains("bolt", ignoreCase = true) || value.contains("mtakso", ignoreCase = true) -> BOLT
            else -> null
        }
    }
}

/**
 * Distinción semántica sin alterar los 8 estados canónicos de [OfferState] en Room v18.
 * Separa aceptación en HUB, espera de asignación, asignación externa confirmada y viaje en curso.
 */
enum class AssignmentPhase {
    DETECTED,
    ACCEPTED_IN_HUB,
    PENDING_EXTERNAL_ASSIGNMENT,
    EXTERNALLY_ASSIGNED,
    IN_PROGRESS,
    COMPLETED,
    REJECTED,
    EXPIRED,
    CANCELLED,
    NOT_ASSIGNED
}

/**
 * Ciclo de vida unificado de ofertas y viajes (Etapa 1):
 * - DETECTADA: oferta detectada/mostrada (o pendiente de confirmación manual).
 * - RECHAZADA: oferta rechazada explícitamente con X o desde la app.
 * - EXPIRADA: oferta vencida / desaparecida / no tomada sin rechazo explícito.
 * - ACTIVO: viaje aceptado o asignado en operación.
 * - EN_CURSO: viaje iniciado con pasajero a bordo / trayecto en marcha.
 * - FINALIZADO: único estado que cuenta como viaje realizado e ingreso contabilizado.
 * - CANCELADA: cancelado después de aceptar.
 * - NO_ASIGNADA: la plataforma no asignó o reasignó el viaje tras aceptar.
 */
enum class OfferState {
    DETECTADA,
    RECHAZADA,
    EXPIRADA,
    ACTIVO,
    EN_CURSO,
    FINALIZADO,
    CANCELADA,
    NO_ASIGNADA;

    fun isActive(): Boolean = this == ACTIVO || this == EN_CURSO

    fun countsAsAccepted(): Boolean = this == ACTIVO || this == EN_CURSO || this == FINALIZADO

    fun isCompleted(): Boolean = this == FINALIZADO

    fun isTerminal(): Boolean =
        this == RECHAZADA ||
            this == EXPIRADA ||
            this == FINALIZADO ||
            this == CANCELADA ||
            this == NO_ASIGNADA

    companion object {
        fun normalizeOrNull(raw: String): OfferState? = when (raw.trim().uppercase(Locale.ROOT)) {
            "DETECTADA", "MOSTRADA", "PENDIENTE_CONFIRMACION" -> DETECTADA
            "RECHAZADA" -> RECHAZADA
            "EXPIRADA", "NO_TOMADA", "DESAPARECIDA", "PERDIDA" -> EXPIRADA
            "ACTIVO", "ACTIVA", "ACEPTADA", "ACEPTADO", "ASIGNADA", "ASIGNADO" -> ACTIVO
            "EN_CURSO", "EN_VIAJE" -> EN_CURSO
            "FINALIZADO", "FINALIZADA" -> FINALIZADO
            "CANCELADA", "CANCELADO" -> CANCELADA
            "NO_ASIGNADA", "NO_ASIGNADO", "NO ASIGNADO", "NO ASIGNADA" -> NO_ASIGNADA
            else -> null
        }

        fun normalize(raw: String, fallback: OfferState = DETECTADA): OfferState =
            normalizeOrNull(raw) ?: fallback
    }
}

enum class CaptureMethod {
    ACCESSIBILITY,
    NOTIFICATION,
    OCR,
    MANUAL
}

data class HubOffer(
    val id: String = UUID.randomUUID().toString(),
    val platform: HubPlatform,
    val grossFare: Double,
    val distanceKm: Double?,
    val durationMinutes: Double?,
    val origin: String?,
    val destination: String?,
    val detectedAt: Long = System.currentTimeMillis(),
    val externalOfferId: String? = null,
    val captureMethod: CaptureMethod,
    val state: OfferState = OfferState.DETECTADA,
    val extraInfo: Map<String, String> = emptyMap(),
    val dynamicBonus: Double = 0.0,
    val passengerRating: Double? = null,
    val passengerTrips: Int? = null,
    val passengerVerified: Boolean = false,
    val stopsCount: Int = 0,
    val pickupDistKm: Double = 0.0,
    val pickupMins: Double = 0.0,
    val tripDistKm: Double = 0.0,
    val tripMins: Double = 0.0,
    val rawText: String = "",
    val stateUpdatedAt: Long = detectedAt
)

data class HubTrip(
    val id: String = UUID.randomUUID().toString(),
    val offerId: String?,
    val platform: HubPlatform,
    val offeredGrossFare: Double,
    val acceptedGrossFare: Double,
    val actualCollectedFare: Double? = null,
    val fareDifference: Double? = null,
    val acceptedAt: Long = System.currentTimeMillis(),
    val startedAt: Long? = null,
    val finishedAt: Long? = null,
    val distanceKm: Double?,
    val durationMinutes: Double?,
    val origin: String?,
    val destination: String?,
    val state: OfferState = OfferState.ACTIVO,
    val captureMethod: CaptureMethod,
    val isManual: Boolean = false,
    val extraInfo: Map<String, String> = emptyMap(),
    val pickupDistKm: Double = 0.0,
    val pickupMins: Double = 0.0,
    val tripDistKm: Double = 0.0,
    val tripMins: Double = 0.0
)

data class HubBonus(
    val id: String = UUID.randomUUID().toString(),
    val platform: HubPlatform,
    val title: String,
    val targetTrips: Int,
    val completedTrips: Int = 0,
    val maxTripMinutes: Int = 15,
    val rewardAmount: Double = 0.0,
    val isActive: Boolean = true
)

sealed class DetectorEvent {
    data class OfferDetected(
        val platform: HubPlatform,
        val rawText: String,
        val sourcePackage: String,
        val captureMethod: CaptureMethod,
        val grossFare: Double,
        val distanceKm: Double?,
        val durationMinutes: Double?,
        val origin: String?,
        val destination: String?,
        val externalOfferId: String? = null,
        val dynamicBonus: Double = 0.0,
        val passengerRating: Double? = null,
        val passengerTrips: Int? = null,
        val passengerVerified: Boolean = false,
        val stopsCount: Int = 0,
        val pickupDistKm: Double = 0.0,
        val pickupMins: Double = 0.0,
        val tripDistKm: Double = 0.0,
        val tripMins: Double = 0.0
    ) : DetectorEvent()

    data class OfferAccepted(val platform: HubPlatform) : DetectorEvent()
    data class OfferRejected(val platform: HubPlatform) : DetectorEvent()
    data class TripCompleted(val platform: HubPlatform) : DetectorEvent()
}
