package com.example.domain.analytics

import com.example.data.model.TripRecord
import java.util.Locale

/** Grupo de plataforma normalizado para filtros y estadísticas. */
enum class PlatformGroup(val label: String) {
    UBER("UBER"),
    DIDI("DIDI"),
    CABIFY("CABIFY"),
    INDRIVE("INDRIVE"),
    OTHER("OTROS");

    companion object {
        /**
         * Normaliza el texto libre que guardan OCR, accesibilidad y el alta
         * manual. `aRemo` es la marca anterior de InDrive y se agrupa con ella.
         */
        fun from(raw: String): PlatformGroup = when (raw.trim().uppercase(Locale.ROOT)) {
            "UBER" -> UBER
            "DIDI" -> DIDI
            "CABIFY" -> CABIFY
            "INDRIVE", "AREMO" -> INDRIVE
            else -> OTHER
        }
    }
}

/** Procedencia del registro: manual o capturado por el escáner/HUB. */
enum class TripSourceFilter {
    ALL,
    MANUAL,
    SCANNER
}

/**
 * Filtro compartido por Viajes, Estadísticas y Mapa.
 *
 * Es puro: no conoce Android ni Room. Las pantallas lo construyen y el motor
 * de estadísticas lo aplica con las mismas reglas.
 */
data class TripFilter(
    val period: StatsPeriod = StatsPeriod.ALL_TIME,
    val customStart: Long? = null,
    val customEnd: Long? = null,
    val platforms: Set<PlatformGroup> = emptySet(),
    val states: Set<String> = emptySet(),
    val source: TripSourceFilter = TripSourceFilter.ALL,
    val search: String = ""
) {
    val dateRange: LongRange
        get() = statsPeriodBounds(period, customStart, customEnd)

    fun matches(trip: TripRecord): Boolean {
        if (trip.timestamp !in dateRange) return false
        if (platforms.isNotEmpty() && PlatformGroup.from(trip.platform) !in platforms) return false
        if (states.isNotEmpty()) {
            val tripState = com.example.hub.model.OfferState.normalizeOrNull(trip.state)?.name
                ?: trip.state.uppercase(Locale.ROOT)
            val matchesState = states.any { filterState ->
                val normalizedFilter = com.example.hub.model.OfferState.normalizeOrNull(filterState)?.name
                    ?: filterState.uppercase(Locale.ROOT)
                normalizedFilter == tripState
            }
            if (!matchesState) return false
        }
        when (source) {
            TripSourceFilter.ALL -> Unit
            TripSourceFilter.MANUAL -> if (!trip.isManual) return false
            TripSourceFilter.SCANNER -> if (trip.isManual) return false
        }
        if (search.isNotBlank()) {
            val haystack = sequenceOf(
                trip.platform,
                trip.origin,
                trip.destination,
                trip.observations,
                trip.state,
                trip.manualSource
            )
            if (haystack.none { it.contains(search, ignoreCase = true) }) return false
        }
        return true
    }
}

/** Aplica [filter] y devuelve los viajes ordenados del más reciente al más viejo. */
fun filterTrips(trips: List<TripRecord>, filter: TripFilter): List<TripRecord> =
    trips.asSequence()
        .filter(filter::matches)
        .sortedByDescending { it.timestamp }
        .toList()

/**
 * Un viaje cuenta como realizado solo si está FINALIZADO (o legacy FINALIZADA)
 * y no es un registro manual vinculado a una detección automática sin confirmar.
 */
fun TripRecord.countsAsCompletedTrip(): Boolean =
    com.example.hub.model.OfferState.normalizeOrNull(state) == com.example.hub.model.OfferState.FINALIZADO &&
        !(isManual && needsReview && matchedTripId > 0L && !manualMatchConfirmed)

enum class TimeSlotFilter(val label: String, val hours: IntRange) {
    ALL("Todo el día", 0..23),
    EARLY_AM("Madrugada (00-06)", 0..5),
    MORNING("Mañana (06-12)", 6..11),
    AFTERNOON("Tarde (12-18)", 12..17),
    NIGHT("Noche (18-24)", 18..23)
}

/**
 * Filtro adicional del Mapa Inteligente por día de la semana (Calendar.MONDAY..SUNDAY)
 * y franja horaria. Si [daysOfWeek] está vacío, incluye todos los días.
 */
data class MapAdvancedFilter(
    val daysOfWeek: Set<Int> = emptySet(),
    val hourSlot: TimeSlotFilter = TimeSlotFilter.ALL
) {
    fun matches(trip: TripRecord): Boolean {
        if (daysOfWeek.isEmpty() && hourSlot == TimeSlotFilter.ALL) return true
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = trip.timestamp }
        if (daysOfWeek.isNotEmpty() && cal.get(java.util.Calendar.DAY_OF_WEEK) !in daysOfWeek) {
            return false
        }
        if (hourSlot != TimeSlotFilter.ALL && cal.get(java.util.Calendar.HOUR_OF_DAY) !in hourSlot.hours) {
            return false
        }
        return true
    }
}

