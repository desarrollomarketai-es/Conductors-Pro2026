package com.example.domain.geo

import com.example.data.model.TripRecord
import com.example.data.repository.TripRepository
import com.example.domain.CountryCatalog
import java.util.Locale

data class GeocodeBatchResult(
    val attempted: Int,
    val resolved: Int,
    val skippedNoAddress: Int
)

/**
 * Geocodifica direcciones reales detectadas (origen / destino) para viajes que aún
 * no tienen coordenadas guardadas. Nunca inventa ubicaciones sobre textos genéricos.
 */
object TripGeocodingManager {

    private val PLACEHOLDER_TEXTS = setOf(
        "origen según app",
        "origen segun app",
        "destino según app",
        "destino segun app",
        "no detectado",
        "ubicación actual",
        "ubicacion actual",
        "desconocido",
        "—",
        "-"
    )

    fun isGeocodableAddress(raw: String): Boolean {
        val cleaned = raw.trim()
        if (cleaned.length < 5) return false
        val lower = cleaned.lowercase(Locale.ROOT)
        if (lower in PLACEHOLDER_TEXTS) return false
        return cleaned.any { it.isLetter() }
    }

    fun needsGeocoding(trip: TripRecord): Boolean {
        val missingOrigin = !GeoProjection.isValidCoordinate(trip.originLat, trip.originLng) &&
            isGeocodableAddress(trip.origin)
        val missingDest = !GeoProjection.isValidCoordinate(trip.destinationLat, trip.destinationLng) &&
            isGeocodableAddress(trip.destination)
        return missingOrigin || missingDest
    }

    suspend fun geocodePendingTrips(
        trips: List<TripRecord>,
        countryCode: String,
        geocoder: GeocodingService,
        repository: TripRepository,
        maxBatch: Int = 20
    ): GeocodeBatchResult {
        val countryName = CountryCatalog.getCountryByCode(countryCode).name
        val candidates = trips.filter { needsGeocoding(it) }
        val skippedNoAddress = trips.count { trip ->
            val missingGeo = !GeoProjection.isValidCoordinate(trip.originLat, trip.originLng) &&
                !GeoProjection.isValidCoordinate(trip.destinationLat, trip.destinationLng)
            missingGeo && !needsGeocoding(trip)
        }

        var attempted = 0
        var resolved = 0
        val cache = HashMap<String, GeoPoint?>()

        for (trip in candidates.take(maxBatch)) {
            var newOrigLat: Double? = null
            var newOrigLng: Double? = null
            var newDestLat: Double? = null
            var newDestLng: Double? = null

            if (!GeoProjection.isValidCoordinate(trip.originLat, trip.originLng) &&
                isGeocodableAddress(trip.origin)
            ) {
                attempted++
                val query = buildQuery(trip.origin, countryName)
                val point = if (cache.containsKey(query)) cache[query] else geocoder.geocode(query).also {
                    cache[query] = it
                }
                if (point != null && GeoProjection.isValidCoordinate(point.lat, point.lng)) {
                    newOrigLat = point.lat
                    newOrigLng = point.lng
                }
            }

            if (!GeoProjection.isValidCoordinate(trip.destinationLat, trip.destinationLng) &&
                isGeocodableAddress(trip.destination)
            ) {
                attempted++
                val query = buildQuery(trip.destination, countryName)
                val point = if (cache.containsKey(query)) cache[query] else geocoder.geocode(query).also {
                    cache[query] = it
                }
                if (point != null && GeoProjection.isValidCoordinate(point.lat, point.lng)) {
                    newDestLat = point.lat
                    newDestLng = point.lng
                }
            }

            if (newOrigLat != null || newDestLat != null) {
                val updated = repository.updateTripCoordinates(
                    tripId = trip.id,
                    originLat = newOrigLat,
                    originLng = newOrigLng,
                    destinationLat = newDestLat,
                    destinationLng = newDestLng
                )
                if (updated) resolved++
            }
        }

        return GeocodeBatchResult(
            attempted = attempted,
            resolved = resolved,
            skippedNoAddress = skippedNoAddress
        )
    }

    internal fun buildQuery(address: String, countryName: String): String {
        val trimmed = address.trim()
        return if (countryName.isNotBlank() && !trimmed.contains(countryName, ignoreCase = true)) {
            "$trimmed, $countryName"
        } else {
            trimmed
        }
    }
}
