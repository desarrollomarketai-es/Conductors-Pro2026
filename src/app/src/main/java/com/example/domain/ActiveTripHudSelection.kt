package com.example.domain

import com.example.data.model.TripRecord
import com.example.hub.engine.TripLifecycle
import com.example.hub.model.OfferState

/** Selecciona el viaje que debe conservar el mini-HUB tras aceptar una nueva asignación. */
internal object ActiveTripHudSelection {
    fun resolve(activeTrips: List<TripRecord>, newlyAccepted: TripRecord?): TripRecord? {
        val inProgress = activeTrips.filter {
            TripLifecycle.normalizeState(it.state, OfferState.ACTIVO) == OfferState.EN_CURSO
        }
        return when {
            inProgress.size == 1 -> inProgress.single()
            inProgress.isNotEmpty() -> null // Ambiguo: no sustituir un viaje en curso.
            else -> newlyAccepted?.takeIf { accepted -> activeTrips.any { it.id == accepted.id } }
                ?: activeTrips.singleOrNull()
        }
    }
}
