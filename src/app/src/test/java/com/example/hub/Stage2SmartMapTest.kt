package com.example.hub

import com.example.data.model.TripRecord
import com.example.data.model.TripRoutePoint
import com.example.domain.analytics.PlatformGroup
import com.example.domain.geo.GeoProjection
import com.example.domain.geo.MapMarkerType
import com.example.domain.geo.MapThemeStyle
import com.example.domain.geo.SmartMapStyleProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pruebas unitarias para la ETAPA 2:
 * - Extracción precisa de marcadores de mapa sin inventar coordenadas.
 * - Asociación de colores de plataforma (Uber, DiDi, Cabify, InDrive).
 * - Generación de estilos desacoplados (Carto Dark Matter y OpenStreetMap).
 * - Validación rigurosa de coordenadas geográficas.
 */
class Stage2SmartMapTest {

    private fun sampleTrip(
        id: Long,
        platform: String = "Uber",
        originLat: Double = -34.6037,
        originLng: Double = -58.3816,
        destLat: Double = -34.5800,
        destLng: Double = -58.4200,
        origin: String = "Obelisco, CABA",
        destination: String = "Palermo Soho, CABA"
    ) = TripRecord(
        id = id,
        timestamp = 1_700_000_000_000L,
        platform = platform,
        grossFare = 5200.0,
        distanceKm = 6.4,
        durationMinutes = 18.0,
        origin = origin,
        destination = destination,
        originLat = originLat,
        originLng = originLng,
        destinationLat = destLat,
        destinationLng = destLng,
        state = "FINALIZADA",
        wasAccepted = true
    )

    @Test
    fun extractMarkers_extractsValidOriginAndDestination() {
        val trip = sampleTrip(id = 101L, platform = "Uber")
        val markers = SmartMapStyleProvider.extractMarkers(listOf(trip))

        assertEquals(2, markers.size)

        val originMarker = markers.firstOrNull { it.type == MapMarkerType.TRIP_ORIGIN }
        assertNotNull(originMarker)
        assertEquals(101L, originMarker!!.tripId)
        assertEquals(-34.6037, originMarker.lat, 0.0001)
        assertEquals(-58.3816, originMarker.lng, 0.0001)
        assertEquals("Uber · Origen", originMarker.title)
        assertEquals(PlatformGroup.UBER, originMarker.platformGroup)

        val destMarker = markers.firstOrNull { it.type == MapMarkerType.TRIP_DESTINATION }
        assertNotNull(destMarker)
        assertEquals(101L, destMarker!!.tripId)
        assertEquals(-34.5800, destMarker.lat, 0.0001)
        assertEquals(-58.4200, destMarker.lng, 0.0001)
        assertEquals("Uber · Destino", destMarker.title)
    }

    @Test
    fun extractMarkers_ignoresDefaultZeroCoordinates_ensuringNoInventedPositions() {
        // Viaje sin coordenadas reales (campos en 0.0 por defecto de Room)
        val tripWithoutGeo = sampleTrip(
            id = 102L,
            platform = "DiDi",
            originLat = 0.0,
            originLng = 0.0,
            destLat = 0.0,
            destLng = 0.0
        )

        val markers = SmartMapStyleProvider.extractMarkers(listOf(tripWithoutGeo))
        assertTrue("No debe generar marcadores con coordenadas (0,0)", markers.isEmpty())
    }

    @Test
    fun extractMarkers_assignsDistinctPlatformColors() {
        val uberColor = SmartMapStyleProvider.colorForPlatform("Uber")
        val didiColor = SmartMapStyleProvider.colorForPlatform("DiDi")
        val cabifyColor = SmartMapStyleProvider.colorForPlatform("Cabify")
        val indriveColor = SmartMapStyleProvider.colorForPlatform("InDrive")

        // Asegurar que cada plataforma tiene un color único no nulo
        assertTrue(uberColor != 0)
        assertTrue(didiColor != 0)
        assertTrue(cabifyColor != 0)
        assertTrue(indriveColor != 0)

        // Todos deben ser diferentes entre sí
        val colors = setOf(uberColor, didiColor, cabifyColor, indriveColor)
        assertEquals(4, colors.size)
    }

    @Test
    fun styleProvider_providesValidMapLibreStyleUrl() {
        val darkUrl = SmartMapStyleProvider.getStyleUrl(MapThemeStyle.DARK_MODE)
        val streetUrl = SmartMapStyleProvider.getStyleUrl(MapThemeStyle.STREET_STANDARD)

        // Validar que los estilos utilizan OpenFreeMap (sin requerir API key)
        assertTrue(darkUrl.contains("openfreemap.org/styles/dark"))
        assertTrue(streetUrl.contains("openfreemap.org/styles/positron"))
    }

    @Test
    fun geoProjection_isValidCoordinate_strictValidation() {
        // Buenos Aires
        assertTrue(GeoProjection.isValidCoordinate(-34.6037, -58.3816))
        // Madrid
        assertTrue(GeoProjection.isValidCoordinate(40.4168, -3.7038))
        // Ciudad de México
        assertTrue(GeoProjection.isValidCoordinate(19.4326, -99.1332))

        // Inválidas
        assertFalse("Coordenada cero (0,0) debe ser inválida", GeoProjection.isValidCoordinate(0.0, 0.0))
        assertFalse("Latitud fuera de rango", GeoProjection.isValidCoordinate(95.0, -58.0))
        assertFalse("Longitud fuera de rango", GeoProjection.isValidCoordinate(-34.0, 190.0))
    }

    @Test
    fun platformGroup_classification() {
        assertEquals(PlatformGroup.UBER, PlatformGroup.from("Uber"))
        assertEquals(PlatformGroup.UBER, PlatformGroup.from("uber"))
        assertEquals(PlatformGroup.DIDI, PlatformGroup.from("DiDi"))
        assertEquals(PlatformGroup.DIDI, PlatformGroup.from("DIDI"))
        assertEquals(PlatformGroup.CABIFY, PlatformGroup.from("Cabify"))
        assertEquals(PlatformGroup.INDRIVE, PlatformGroup.from("indrive"))
        assertEquals(PlatformGroup.OTHER, PlatformGroup.from("Particular"))
    }
    @Test
    fun gpsPolylineSegments_breakAcrossLongSignalLoss_withoutBridgingTheGap() {
        val tripId = 77L
        val points = listOf(
            TripRoutePoint(id = 1L, tripId = tripId, lat = -34.60, lng = -58.40, recordedAt = 1_000L),
            TripRoutePoint(id = 2L, tripId = tripId, lat = -34.601, lng = -58.401, recordedAt = 6_000L),
            // Simula pérdida de señal de varios minutos.
            TripRoutePoint(id = 3L, tripId = tripId, lat = -34.62, lng = -58.42, recordedAt = 300_000L),
            TripRoutePoint(id = 4L, tripId = tripId, lat = -34.621, lng = -58.421, recordedAt = 305_000L)
        )

        val segments = SmartMapStyleProvider.extractRealGpsPolylineSegments(points)
        assertEquals(2, segments[tripId]?.size)
        assertEquals(listOf(1L, 2L), segments[tripId]?.get(0)?.map { it.id })
        assertEquals(listOf(3L, 4L), segments[tripId]?.get(1)?.map { it.id })
    }

    @Test
    fun gpsPolylineSegments_keepNormalUpdatesConnected_andIgnoreSinglePointFragments() {
        val tripId = 78L
        val points = listOf(
            TripRoutePoint(id = 1L, tripId = tripId, lat = -34.60, lng = -58.40, recordedAt = 1_000L),
            TripRoutePoint(id = 2L, tripId = tripId, lat = -34.601, lng = -58.401, recordedAt = 6_000L),
            TripRoutePoint(id = 3L, tripId = tripId, lat = -34.62, lng = -58.42, recordedAt = 300_000L)
        )

        val segments = SmartMapStyleProvider.extractRealGpsPolylineSegments(points)
        assertEquals(1, segments[tripId]?.size)
        assertEquals(listOf(1L, 2L), segments[tripId]?.get(0)?.map { it.id })
    }

}
