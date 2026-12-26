package com.example.domain.geo

import com.example.data.model.TripRecord
import com.example.data.model.TripRoutePoint
import com.example.domain.analytics.MapAdvancedFilter
import com.example.domain.analytics.PlatformGroup
import com.example.domain.analytics.TripFilter
import com.example.domain.analytics.filterTrips

/**
 * Tipo de marcador en el mapa.
 * Diferencia explícitamente coordenadas de origen/destino, puntos GPS reales y
 * fijaciones puntuales capturadas al detectar la oferta.
 */
enum class MapMarkerType {
    DRIVER_CURRENT,
    TRIP_ORIGIN,
    TRIP_DESTINATION,
    TRIP_ROUTE_START,
    TRIP_ROUTE_END,
    TRIP_DETECTION_FIX
}

/**
 * Origen de la coordenada mostrada en un marcador del mapa.
 */
enum class GeoDataSource(val shortLabel: String) {
    /** Coordenadas guardadas en el viaje (carga manual con ubicación explícita). */
    ORIGIN_DEST_SAVED("Coord. guardada"),
    /** Dirección resuelta por Geocoder (no es un recorrido GPS). */
    GEOCODED("Dir. geocodificada"),
    /** Punto obtenido del GPS/proveedor de ubicación durante el viaje. */
    REAL_GPS_ROUTE("GPS real"),
    /** Ubicación puntual del conductor al detectar la oferta (sin recorrido). */
    DETECTION_FIX("Detección (sin ruta)")
}

/**
 * Clasificación honesta del respaldo geográfico disponible para un viaje.
 */
enum class TripGeoStatus {
    /** 2 o más puntos GPS válidos en `trip_route_points` (permite trazar polilínea real). */
    GPS_ROUTE,
    /** Exactamente 1 punto GPS válido en `trip_route_points` (sin polilínea). */
    GPS_SINGLE_POINT,
    /** Coordenadas de origen/destino guardadas o geocodificadas, sin puntos GPS de recorrido. */
    ORIGIN_DEST_COORDS,
    /** Solo posición puntual del conductor al detectar la oferta. */
    DETECTION_FIX_ONLY,
    /** Sin ninguna coordenada válida registrada. */
    NONE
}

data class TripGeoSummary(
    val status: TripGeoStatus,
    val routePointCount: Int,
    val hasOriginDest: Boolean,
    val hasDetectionFix: Boolean,
    val isManualCoords: Boolean,
    val badgeLabel: String,
    val detailLabel: String
)

data class MapCoverageSummary(
    val totalFiltered: Int,
    val withGpsRoute: Int,
    val withSingleGpsPoint: Int,
    val withOriginDestCoords: Int,
    val withDetectionFixOnly: Int,
    val withoutGeo: Int,
    val pendingGeocode: Int
) {
    val totalMapped: Int
        get() = withGpsRoute + withSingleGpsPoint + withOriginDestCoords + withDetectionFixOnly
}

data class MapFilterResult(
    val trips: List<TripRecord>,
    val activeRoutePoints: List<TripRoutePoint>,
    val historicalRoutePoints: List<TripRoutePoint>
)

/**
 * Marcador geográfico listo para ser representado en el mapa.
 */
data class SmartMapMarker(
    val id: String,
    val tripId: Long,
    val lat: Double,
    val lng: Double,
    val title: String,
    val snippet: String,
    val type: MapMarkerType,
    val platform: String,
    val platformGroup: PlatformGroup,
    val colorHex: Int,
    val source: GeoDataSource = GeoDataSource.ORIGIN_DEST_SAVED
)

/**
 * Estilo visual del mapa inteligente.
 */
enum class MapThemeStyle(val displayName: String) {
    DARK_MODE("Nocturno / Oscuro"),
    STREET_STANDARD("Calles / Estándar")
}

/**
 * Proveedor de estilos, extracción de marcadores, polilíneas GPS reales y filtrado
 * coherente para MapLibre.
 *
 * Reglas de integridad:
 * - Nunca inventa coordenadas ni completa (0,0).
 * - Nunca traza líneas rectas entre origen y destino como si fueran rutas GPS.
 * - Las polilíneas solo se construyen con >= 2 puntos válidos de `trip_route_points`
 *   del mismo viaje ordenados por `recordedAt`.
 */
object SmartMapStyleProvider {

    const val DARK_STYLE_URL = "https://tiles.openfreemap.org/styles/dark"
    const val STREET_STYLE_URL = "https://tiles.openfreemap.org/styles/positron"

    val STREET_RASTER_JSON: String = """
        {
          "version": 8,
          "name": "Conductores Pro OSM Raster",
          "sources": {
            "osm-tiles": {
              "type": "raster",
              "tiles": [
                "https://tile.openstreetmap.org/{z}/{x}/{y}.png"
              ],
              "tileSize": 256,
              "attribution": "© OpenStreetMap contributors"
            }
          },
          "layers": [
            {
              "id": "osm-raster-layer",
              "type": "raster",
              "source": "osm-tiles",
              "minzoom": 0,
              "maxzoom": 19
            }
          ]
        }
    """.trimIndent()

    fun getStyleUrl(style: MapThemeStyle): String = when (style) {
        MapThemeStyle.DARK_MODE -> DARK_STYLE_URL
        MapThemeStyle.STREET_STANDARD -> STREET_STYLE_URL
    }

    fun colorForPlatform(platform: String): Int {
        val group = PlatformGroup.from(platform)
        return when (group) {
            PlatformGroup.UBER -> 0xFF38BDF8.toInt() // Cyan brillante
            PlatformGroup.DIDI -> 0xFFEA580C.toInt() // Naranja DiDi
            PlatformGroup.CABIFY -> 0xFF9333EA.toInt() // Púrpura Cabify
            PlatformGroup.INDRIVE -> 0xFF00C853.toInt() // Verde InDrive
            PlatformGroup.OTHER -> 0xFFF59E0B.toInt() // Ámbar
        }
    }

    /**
     * Determina de forma honesta qué datos geográficos respaldan a un viaje.
     * Sin modificar el esquema Room v18:
     * - Un viaje manual con `routeRecorded == true` y coordenadas de origen/destino
     *   se considera de coordenadas guardadas manualmente.
     * - Un viaje automático con `originLat/Lng` o `destinationLat/Lng` proviene de
     *   geocodificación de direcciones (no de GPS continuo).
     */
    fun describeTripGeo(
        trip: TripRecord,
        routePoints: List<TripRoutePoint> = emptyList()
    ): TripGeoSummary {
        val validPoints = routePoints.count { GeoProjection.isValidCoordinate(it.lat, it.lng) }
        val hasOrigin = GeoProjection.isValidCoordinate(trip.originLat, trip.originLng)
        val hasDest = GeoProjection.isValidCoordinate(trip.destinationLat, trip.destinationLng)
        val hasOriginDest = hasOrigin || hasDest
        val hasDetectionFix = GeoProjection.isValidCoordinate(trip.driverLat, trip.driverLng)
        val isManualCoords = trip.isManual && hasOriginDest && validPoints == 0

        val status = when {
            validPoints >= 2 -> TripGeoStatus.GPS_ROUTE
            validPoints == 1 -> TripGeoStatus.GPS_SINGLE_POINT
            hasOriginDest -> TripGeoStatus.ORIGIN_DEST_COORDS
            hasDetectionFix -> TripGeoStatus.DETECTION_FIX_ONLY
            else -> TripGeoStatus.NONE
        }

        val badgeLabel = when (status) {
            TripGeoStatus.GPS_ROUTE -> "GPS ${validPoints}p"
            TripGeoStatus.GPS_SINGLE_POINT -> "GPS 1p"
            TripGeoStatus.ORIGIN_DEST_COORDS -> if (isManualCoords) "COORD" else "GEO DIR"
            TripGeoStatus.DETECTION_FIX_ONLY -> "DETEC."
            TripGeoStatus.NONE -> ""
        }

        val detailLabel = when (status) {
            TripGeoStatus.GPS_ROUTE -> "Recorrido GPS real ($validPoints puntos)"
            TripGeoStatus.GPS_SINGLE_POINT -> "1 punto GPS real (sin recorrido suficiente)"
            TripGeoStatus.ORIGIN_DEST_COORDS -> if (isManualCoords) {
                "Coordenadas manuales guardadas (sin ruta GPS)"
            } else {
                "Dirección geocodificada (sin ruta GPS)"
            }
            TripGeoStatus.DETECTION_FIX_ONLY -> "Ubicación puntual al detectar la oferta (sin ruta GPS)"
            TripGeoStatus.NONE -> "Sin coordenadas ni recorrido GPS"
        }

        return TripGeoSummary(
            status = status,
            routePointCount = validPoints,
            hasOriginDest = hasOriginDest,
            hasDetectionFix = hasDetectionFix,
            isManualCoords = isManualCoords,
            badgeLabel = badgeLabel,
            detailLabel = detailLabel
        )
    }

    /**
     * Calcula el resumen de cobertura geográfica de los viajes filtrados.
     */
    fun summarizeCoverage(
        filteredTrips: List<TripRecord>,
        routePointsByTripId: Map<Long, List<TripRoutePoint>>
    ): MapCoverageSummary {
        var withGpsRoute = 0
        var withSingleGps = 0
        var withOriginDest = 0
        var withDetectionFix = 0
        var withoutGeo = 0
        var pendingGeocode = 0

        for (trip in filteredTrips) {
            val summary = describeTripGeo(trip, routePointsByTripId[trip.id].orEmpty())
            when (summary.status) {
                TripGeoStatus.GPS_ROUTE -> withGpsRoute++
                TripGeoStatus.GPS_SINGLE_POINT -> withSingleGps++
                TripGeoStatus.ORIGIN_DEST_COORDS -> withOriginDest++
                TripGeoStatus.DETECTION_FIX_ONLY -> withDetectionFix++
                TripGeoStatus.NONE -> withoutGeo++
            }
            if (TripGeocodingManager.needsGeocoding(trip)) {
                pendingGeocode++
            }
        }

        return MapCoverageSummary(
            totalFiltered = filteredTrips.size,
            withGpsRoute = withGpsRoute,
            withSingleGpsPoint = withSingleGps,
            withOriginDestCoords = withOriginDest,
            withDetectionFixOnly = withDetectionFix,
            withoutGeo = withoutGeo,
            pendingGeocode = pendingGeocode
        )
    }

    /**
     * Filtra de manera coherente viajes, puntos activos y recorridos históricos.
     * Garantiza que `historicalRoutePoints` solo incluya puntos pertenecientes a
     * viajes que pasaron el filtro actual (sin mezclar plataformas ni períodos).
     */
    fun filterTripsAndRoutes(
        allTrips: List<TripRecord>,
        allRoutePoints: List<TripRoutePoint>,
        activeTripIds: Set<Long>,
        tripFilter: TripFilter,
        advancedFilter: MapAdvancedFilter = MapAdvancedFilter()
    ): MapFilterResult {
        val filteredTrips = filterTrips(allTrips, tripFilter)
            .filter { advancedFilter.matches(it) }
        val allowedTripIds = filteredTrips.mapTo(HashSet()) { it.id }

        val activePoints = allRoutePoints.filter {
            it.tripId in activeTripIds && it.tripId in allowedTripIds &&
                GeoProjection.isValidCoordinate(it.lat, it.lng)
        }
        val historicalPoints = allRoutePoints.filter {
            it.tripId !in activeTripIds && it.tripId in allowedTripIds &&
                GeoProjection.isValidCoordinate(it.lat, it.lng)
        }

        return MapFilterResult(
            trips = filteredTrips,
            activeRoutePoints = activePoints,
            historicalRoutePoints = historicalPoints
        )
    }

    /**
     * Extrae únicamente polilíneas GPS reales: exige >= 2 puntos válidos del mismo
     * `tripId`, ordenados cronológicamente por `recordedAt`. Nunca crea segmentos
     * entre `originLat/Lng` y `destinationLat/Lng`.
     */
    fun extractRealGpsPolylines(
        routePoints: List<TripRoutePoint>
    ): Map<Long, List<TripRoutePoint>> {
        if (routePoints.isEmpty()) return emptyMap()
        return routePoints
            .asSequence()
            .filter { it.tripId > 0L && GeoProjection.isValidCoordinate(it.lat, it.lng) }
            .groupBy { it.tripId }
            .mapValues { (_, pts) -> pts.sortedWith(compareBy<TripRoutePoint> { it.recordedAt }.thenBy { it.id }) }
            .filterValues { it.size >= 2 }
    }

    /**
     * Divide una ruta real en tramos cuando hubo una interrupción larga de GPS.
     * No dibuja una línea recta atravesando una zona donde no hubo lecturas.
     * Cada tramo necesita al menos dos puntos; los puntos aislados siguen
     * disponibles como marcadores de inicio/fin y en el detalle del viaje.
     */
    fun extractRealGpsPolylineSegments(
        routePoints: List<TripRoutePoint>,
        maxGapMillis: Long = MAX_CONTIGUOUS_GPS_GAP_MS
    ): Map<Long, List<List<TripRoutePoint>>> {
        if (routePoints.isEmpty()) return emptyMap()
        require(maxGapMillis > 0L) { "maxGapMillis debe ser mayor que cero" }
        val result = linkedMapOf<Long, List<List<TripRoutePoint>>>()
        routePoints.asSequence()
            .filter { it.tripId > 0L && it.recordedAt > 0L && GeoProjection.isValidCoordinate(it.lat, it.lng) }
            .groupBy { it.tripId }
            .forEach { (tripId, rawPoints) ->
                val ordered = rawPoints.sortedWith(compareBy<TripRoutePoint> { it.recordedAt }.thenBy { it.id })
                val segments = mutableListOf<List<TripRoutePoint>>()
                var current = mutableListOf<TripRoutePoint>()
                ordered.forEach { point ->
                    val previous = current.lastOrNull()
                    if (previous != null && point.recordedAt - previous.recordedAt > maxGapMillis) {
                        if (current.size >= 2) segments += current.toList()
                        current = mutableListOf()
                    }
                    current += point
                }
                if (current.size >= 2) segments += current.toList()
                if (segments.isNotEmpty()) result[tripId] = segments
            }
        return result
    }

    const val MAX_CONTIGUOUS_GPS_GAP_MS = 120_000L

    /**
     * Extrae los marcadores válidos de una lista de viajes sin inventar coordenadas,
     * diferenciando origen/destino guardado o geocodificado, inicio/fin GPS real y
     * ubicación puntual al detectar la oferta.
     */
    fun extractMarkers(
        trips: List<TripRecord>,
        routePointsByTripId: Map<Long, List<TripRoutePoint>> = emptyMap(),
        includePartialMarkers: Boolean = false
    ): List<SmartMapMarker> {
        val markers = mutableListOf<SmartMapMarker>()
        trips.forEach { trip ->
            val pGroup = PlatformGroup.from(trip.platform)
            val pColor = colorForPlatform(trip.platform)
            val originDestSource = if (trip.isManual) {
                GeoDataSource.ORIGIN_DEST_SAVED
            } else {
                GeoDataSource.GEOCODED
            }

            val hasOrigin = GeoProjection.isValidCoordinate(trip.originLat, trip.originLng)
            val hasDest = GeoProjection.isValidCoordinate(trip.destinationLat, trip.destinationLng)

            if (hasOrigin) {
                val originLabel = trip.origin.ifBlank { "Origen viaje #${trip.id}" }
                markers.add(
                    SmartMapMarker(
                        id = "orig_${trip.id}",
                        tripId = trip.id,
                        lat = trip.originLat,
                        lng = trip.originLng,
                        title = "${trip.platform} · Origen",
                        snippet = "${originDestSource.shortLabel} · $originLabel",
                        type = MapMarkerType.TRIP_ORIGIN,
                        platform = trip.platform,
                        platformGroup = pGroup,
                        colorHex = pColor,
                        source = originDestSource
                    )
                )
            }

            if (hasDest) {
                val destLabel = trip.destination.ifBlank { "Destino viaje #${trip.id}" }
                markers.add(
                    SmartMapMarker(
                        id = "dest_${trip.id}",
                        tripId = trip.id,
                        lat = trip.destinationLat,
                        lng = trip.destinationLng,
                        title = "${trip.platform} · Destino",
                        snippet = "${originDestSource.shortLabel} · $destLabel",
                        type = MapMarkerType.TRIP_DESTINATION,
                        platform = trip.platform,
                        platformGroup = pGroup,
                        colorHex = 0xFFFFD700.toInt(),
                        source = originDestSource
                    )
                )
            }

            if (!includePartialMarkers) return@forEach

            val validGps = routePointsByTripId[trip.id]
                .orEmpty()
                .filter { GeoProjection.isValidCoordinate(it.lat, it.lng) }
                .sortedWith(compareBy<TripRoutePoint> { it.recordedAt }.thenBy { it.id })

            if (validGps.isNotEmpty() && !hasOrigin) {
                val first = validGps.first()
                markers.add(
                    SmartMapMarker(
                        id = "gps_start_${trip.id}",
                        tripId = trip.id,
                        lat = first.lat,
                        lng = first.lng,
                        title = "${trip.platform} · Inicio GPS real",
                        snippet = if (validGps.size >= 2) {
                            "GPS real · ${validGps.size} puntos registrados"
                        } else {
                            "GPS real · 1 punto único (sin ruta)"
                        },
                        type = MapMarkerType.TRIP_ROUTE_START,
                        platform = trip.platform,
                        platformGroup = pGroup,
                        colorHex = 0xFF00E676.toInt(),
                        source = GeoDataSource.REAL_GPS_ROUTE
                    )
                )
            }

            if (validGps.size >= 2 && !hasDest) {
                val last = validGps.last()
                markers.add(
                    SmartMapMarker(
                        id = "gps_end_${trip.id}",
                        tripId = trip.id,
                        lat = last.lat,
                        lng = last.lng,
                        title = "${trip.platform} · Fin GPS real",
                        snippet = "GPS real · último punto registrado",
                        type = MapMarkerType.TRIP_ROUTE_END,
                        platform = trip.platform,
                        platformGroup = pGroup,
                        colorHex = 0xFF14B8A6.toInt(),
                        source = GeoDataSource.REAL_GPS_ROUTE
                    )
                )
            }

            if (!hasOrigin && !hasDest && validGps.isEmpty() &&
                GeoProjection.isValidCoordinate(trip.driverLat, trip.driverLng)
            ) {
                markers.add(
                    SmartMapMarker(
                        id = "fix_${trip.id}",
                        tripId = trip.id,
                        lat = trip.driverLat,
                        lng = trip.driverLng,
                        title = "${trip.platform} · Detección",
                        snippet = "Ubicación al detectar (sin ruta GPS ni dirección)",
                        type = MapMarkerType.TRIP_DETECTION_FIX,
                        platform = trip.platform,
                        platformGroup = pGroup,
                        colorHex = 0xFFF59E0B.toInt(),
                        source = GeoDataSource.DETECTION_FIX
                    )
                )
            }
        }
        return markers
    }
}
