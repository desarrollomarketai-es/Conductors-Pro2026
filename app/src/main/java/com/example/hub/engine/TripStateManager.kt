package com.example.hub.engine

import com.example.hub.model.OfferState

/**
 * Máquina de estados unificada del viaje (Etapa 1).
 *
 * Regla de negocio central: aceptar/en curso no es finalizar.
 * Solo [OfferState.FINALIZADO] cuenta como viaje realizado.
 * Mantiene diferenciados los resultados [OfferState.RECHAZADA],
 * [OfferState.EXPIRADA], [OfferState.CANCELADA] y [OfferState.NO_ASIGNADA].
 */
object TripStateManager {
    private val allowedTransitions: Map<OfferState, Set<OfferState>> = mapOf(
        OfferState.DETECTADA to setOf(
            OfferState.ACTIVO,
            OfferState.EN_CURSO,
            OfferState.RECHAZADA,
            OfferState.EXPIRADA,
            OfferState.CANCELADA,
            OfferState.NO_ASIGNADA
        ),
        OfferState.ACTIVO to setOf(
            OfferState.EN_CURSO,
            OfferState.FINALIZADO,
            OfferState.NO_ASIGNADA,
            OfferState.CANCELADA,
            OfferState.EXPIRADA
        ),
        OfferState.EN_CURSO to setOf(
            OfferState.FINALIZADO,
            OfferState.CANCELADA,
            OfferState.NO_ASIGNADA
        ),
        OfferState.RECHAZADA to emptySet(),
        OfferState.EXPIRADA to emptySet(),
        OfferState.NO_ASIGNADA to emptySet(),
        OfferState.CANCELADA to emptySet(),
        OfferState.FINALIZADO to emptySet()
    )

    fun canTransition(from: OfferState, to: OfferState): Boolean {
        if (from == to) return true
        return allowedTransitions[from]?.contains(to) == true
    }

    fun transition(from: OfferState, to: OfferState): OfferState {
        return if (canTransition(from, to)) to else from
    }

    /**
     * Corrección explícita. Permite volver de un estado terminal (por ejemplo,
     * un viaje marcado NO_ASIGNADA que en realidad sí se asignó) siempre que el
     * llamador registre el cambio en `trip_state_events`.
     */
    fun correct(from: OfferState, to: OfferState): OfferState = to

    /** Estados que cuentan como aceptados por el conductor. */
    fun countsAsAccepted(state: OfferState): Boolean = state.countsAsAccepted()

    /** Solo un viaje finalizado cuenta como realizado. */
    fun countsAsCompleted(state: OfferState): Boolean = state == OfferState.FINALIZADO

    fun fromString(raw: String, fallback: OfferState = OfferState.DETECTADA): OfferState =
        OfferState.normalize(raw, fallback)
}
