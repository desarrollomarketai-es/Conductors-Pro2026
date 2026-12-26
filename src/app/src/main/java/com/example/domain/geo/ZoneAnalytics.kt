package com.example.domain.geo

import com.example.data.model.TripRecord
import com.example.data.model.TripRoutePoint
import com.example.domain.analytics.countsAsCompletedTrip
import java.util.Locale
import kotlin.math.round

data class HeatmapPoint(
    val lat: Double,
    val lng: Double,
    val weight: Double
)

data class ZoneStat(
    val clusterKey: String,
    val label: String,
    val centerLat: Double,
    val centerLng: Double,
    val totalOffers: Int,
    val completedTrips: Int,
    val totalRealizedRevenue: Double,
    val totalKm: Double,
    val avgFare: Double,
    val revenuePerKm: Double,
    val activityWeight: Double
)

data class ZoneAnalysisResult(
    val topProfitableZones: List<ZoneStat>,
    val mostActiveZones: List<ZoneStat>,
    val heatmapPoints: List<HeatmapPoint>,
    val mappedTripsCount: Int
)

/**
 * Analiza zonas reales de demanda y rentabilidad a partir de coordenadas válidas
 * persistidas en viajes o puntos GPS de ruta. Nunca inventa coordenadas ni nombres.
 */
object ZoneAnalytics {

    private val PLACEHOLDER_LABELS = setOf(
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

    fun analyze(
        trips: List<TripRecord>,
        routePointsByTripId: Map<Long, List<TripRoutePoint>> = emptyMap(),
        maxZones: Int = 6
    ): ZoneAnalysisResult {
        if (trips.isEmpty()) {
            return ZoneAnalysisResult(emptyList(), emptyList(), emptyList(), 0)
        }

        val heatmapPoints = mutableListOf<HeatmapPoint>()
        val buckets = LinkedHashMap<String, MutableZoneAccumulator>()
        var mappedTripsCount = 0

        for (trip in trips) {
            val routePoints = routePointsByTripId[trip.id].orEmpty()
                .filter { GeoProjection.isValidCoordinate(it.lat, it.lng) }

            val anchorCoord = when {
                GeoProjection.isValidCoordinate(trip.originLat, trip.originLng) ->
                    trip.originLat to trip.originLng
                GeoProjection.isValidCoordinate(trip.destinationLat, trip.destinationLng) ->
                    trip.destinationLat to trip.destinationLng
                GeoProjection.isValidCoordinate(trip.driverLat, trip.driverLng) ->
                    trip.driverLat to trip.driverLng
                routePoints.isNotEmpty() ->
                    routePoints.first().lat to routePoints.first().lng
                else -> null
            } ?: continue

            mappedTripsCount++
            val isCompleted = trip.countsAsCompletedTrip()
            val realizedRevenue = if (isCompleted) {
                (trip.actualCollectedFare ?: trip.grossFare).coerceAtLeast(0.0)
            } else {
                0.0
            }

            // Punto para mapa de calor: prioriza origen/destino/ruta reales
            val weight = if (isCompleted) 1.0 else 0.45
            heatmapPoints.add(HeatmapPoint(anchorCoord.first, anchorCoord.second, weight))
            if (GeoProjection.isValidCoordinate(trip.destinationLat, trip.destinationLng)) {
                heatmapPoints.add(HeatmapPoint(trip.destinationLat, trip.destinationLng, weight * 0.7))
            }

            // Celda geográfica ~1.1 km (0.01 grados)
            val latBucket = round(anchorCoord.first * 100.0) / 100.0
            val lngBucket = round(anchorCoord.second * 100.0) / 100.0
            val key = String.format(Locale.US, "%.2f,%.2f", latBucket, lngBucket)

            val acc = buckets.getOrPut(key) { MutableZoneAccumulator(key) }
            acc.latSum += anchorCoord.first
            acc.lngSum += anchorCoord.second
            acc.coordSamples += 1
            acc.totalOffers += 1
            acc.activityWeight += weight
            if (isCompleted) {
                acc.completedTrips += 1
                acc.totalRevenue += realizedRevenue
                acc.totalKm += trip.distanceKm.coerceAtLeast(0.0)
            }

            cleanLabel(trip.origin)?.let { label ->
                acc.labelCounts[label] = (acc.labelCounts[label] ?: 0) + 1
            } ?: cleanLabel(trip.destination)?.let { label ->
                acc.labelCounts[label] = (acc.labelCounts[label] ?: 0) + 1
            }
        }

        val allZones = buckets.values.map { acc ->
            val centerLat = acc.latSum / acc.coordSamples
            val centerLng = acc.lngSum / acc.coordSamples
            val bestLabel = acc.labelCounts.entries
                .maxByOrNull { it.value }
                ?.key
                ?: String.format(Locale.US, "Zona %.3f, %.3f", centerLat, centerLng)
            val avgFare = if (acc.completedTrips > 0) acc.totalRevenue / acc.completedTrips else 0.0
            val revPerKm = if (acc.totalKm > 0.0) acc.totalRevenue / acc.totalKm else 0.0

            ZoneStat(
                clusterKey = acc.key,
                label = bestLabel,
                centerLat = centerLat,
                centerLng = centerLng,
                totalOffers = acc.totalOffers,
                completedTrips = acc.completedTrips,
                totalRealizedRevenue = acc.totalRevenue,
                totalKm = acc.totalKm,
                avgFare = avgFare,
                revenuePerKm = revPerKm,
                activityWeight = acc.activityWeight
            )
        }

        val topProfitable = allZones
            .filter { it.completedTrips > 0 && it.totalRealizedRevenue > 0.0 }
            .sortedWith(
                compareByDescending<ZoneStat> { it.totalRealizedRevenue }
                    .thenByDescending { it.revenuePerKm }
                    .thenByDescending { it.completedTrips }
            )
            .take(maxZones)

        val mostActive = allZones
            .sortedWith(
                compareByDescending<ZoneStat> { it.totalOffers }
                    .thenByDescending { it.completedTrips }
            )
            .take(maxZones)

        return ZoneAnalysisResult(
            topProfitableZones = topProfitable,
            mostActiveZones = mostActive,
            heatmapPoints = heatmapPoints,
            mappedTripsCount = mappedTripsCount
        )
    }

    private fun cleanLabel(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.length < 4) return null
        if (trimmed.lowercase(Locale.ROOT) in PLACEHOLDER_LABELS) return null
        // Reducir a barrio/calle principal si viene con varias partes
        val parts = trimmed.split(",").map { it.trim() }.filter { it.isNotBlank() }
        return when {
            parts.size >= 2 -> "${parts[0]}, ${parts[1]}"
            else -> trimmed
        }.take(42)
    }

    private class MutableZoneAccumulator(val key: String) {
        var latSum: Double = 0.0
        var lngSum: Double = 0.0
        var coordSamples: Int = 0
        var totalOffers: Int = 0
        var completedTrips: Int = 0
        var totalRevenue: Double = 0.0
        var totalKm: Double = 0.0
        var activityWeight: Double = 0.0
        val labelCounts = LinkedHashMap<String, Int>()
    }
}
