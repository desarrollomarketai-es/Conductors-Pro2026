package com.example.hub

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.model.TripRecord
import com.example.data.model.TripRoutePoint
import com.example.data.repository.TripRepository
import com.example.domain.analytics.MapAdvancedFilter
import com.example.domain.analytics.PlatformGroup
import com.example.domain.analytics.StatsPeriod
import com.example.domain.analytics.TripFilter
import com.example.domain.geo.GeoDataSource
import com.example.domain.geo.MapMarkerType
import com.example.domain.geo.SmartMapStyleProvider
import com.example.domain.geo.TripGeoStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StageAMapIntegrationTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: TripRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = TripRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun endToEndTripLifecycle_preservesTripIdAndLinksRealGpsRoutePoints() = runBlocking {
        val now = System.currentTimeMillis()
        // 1. DETECCIÓN (sin originLat/Lng ni destinationLat/Lng, solo fix de detección)
        val detectedId = repo.saveDetectedOffer(
            TripRecord(
                timestamp = now - 60_000L,
                platform = "Uber",
                grossFare = 6500.0,
                distanceKm = 4.2,
                durationMinutes = 14.0,
                origin = "Av. Corrientes 1234",
                destination = "Plaza Serrano, Palermo",
                driverLat = -34.6037,
                driverLng = -58.3816,
                offerId = "uber-map-e2e-1",
                hubOfferId = "uber-map-e2e-1",
                state = "DETECTADA",
                offerState = "DETECTADA"
            )
        )
        assertTrue(detectedId > 0L)

        // 2. ACEPTACIÓN / ASIGNACIÓN
        val detectedRow = db.tripDao().getTripById(detectedId)!!
        val acceptedId = repo.markAccepted(detectedRow, source = "HUD", note = "Aceptado en prueba")
        assertEquals("El ID debe conservarse al aceptar", detectedId, acceptedId)

        // 3. EN_CURSO
        val started = repo.markOfferStartedByIdOrRow("uber-map-e2e-1", detectedId)
        assertTrue(started)

        // 4. Puntos GPS reales asociados al mismo tripId (incluyendo uno inválido 0,0 que debe ignorarse)
        repo.saveRoutePoint(TripRoutePoint(tripId = detectedId, lat = -34.6037, lng = -58.3816, recordedAt = now - 40_000L, accuracyMeters = 8.0, source = "GPS"))
        repo.saveRoutePoint(TripRoutePoint(tripId = detectedId, lat = 0.0, lng = 0.0, recordedAt = now - 35_000L, accuracyMeters = 99.0, source = "GPS"))
        repo.saveRoutePoint(TripRoutePoint(tripId = detectedId, lat = -34.5980, lng = -58.4010, recordedAt = now - 30_000L, accuracyMeters = 6.0, source = "GPS"))
        repo.saveRoutePoint(TripRoutePoint(tripId = detectedId, lat = -34.5889, lng = -58.4306, recordedAt = now - 20_000L, accuracyMeters = 7.0, source = "GPS"))
        repo.markRouteRecorded(detectedId)

        // 5. FINALIZADO
        val finalizeRes = repo.finalizeLatestActiveTrip(
            actualCollectedFare = 6800.0,
            platform = "Uber",
            note = "Finalizado en prueba"
        )
        assertNotNull(finalizeRes)
        assertTrue(finalizeRes!!.isSuccess)
        assertEquals("El ID debe conservarse al finalizar", detectedId, finalizeRes.getOrThrow().trip.id)

        // 6. Recuperación desde Room -> Mapa
        val allTrips = repo.getAllTripsList()
        val allPoints = repo.allRoutePointsFlow().first()
        val finalTrip = allTrips.first { it.id == detectedId }
        assertEquals("FINALIZADO", finalTrip.state)
        assertTrue(finalTrip.routeRecorded)

        val pointsForTrip = allPoints.filter { it.tripId == detectedId }
        assertEquals(4, pointsForTrip.size) // 3 válidos + 1 inválido persistido que el mapa filtra

        val byId = mapOf(detectedId to pointsForTrip)
        val summary = SmartMapStyleProvider.describeTripGeo(finalTrip, pointsForTrip)
        assertEquals(TripGeoStatus.GPS_ROUTE, summary.status)
        assertEquals(3, summary.routePointCount)
        assertEquals("GPS 3p", summary.badgeLabel)

        val markers = SmartMapStyleProvider.extractMarkers(
            trips = allTrips,
            routePointsByTripId = byId,
            includePartialMarkers = true
        )
        assertEquals(2, markers.size)
        assertTrue(markers.any { it.type == MapMarkerType.TRIP_ROUTE_START && it.source == GeoDataSource.REAL_GPS_ROUTE })
        assertTrue(markers.any { it.type == MapMarkerType.TRIP_ROUTE_END && it.source == GeoDataSource.REAL_GPS_ROUTE })
        assertFalse(markers.any { it.type == MapMarkerType.TRIP_DETECTION_FIX })

        val polylines = SmartMapStyleProvider.extractRealGpsPolylines(allPoints)
        assertEquals(1, polylines.size)
        assertEquals(3, polylines[detectedId]!!.size)
        assertEquals(-34.6037, polylines[detectedId]!!.first().lat, 0.0001)
        assertEquals(-34.5889, polylines[detectedId]!!.last().lat, 0.0001)
    }

    @Test
    fun geoOriginDifferentiation_neverInventsPolylinesOrCallsGeocodedGps() {
        val noGeoTrip = TripRecord(
            id = 1L, platform = "Uber", origin = "No detectado", destination = "No detectado"
        )
        val fixOnlyTrip = TripRecord(
            id = 2L, platform = "DiDi", driverLat = -34.61, driverLng = -58.39,
            origin = "Av. Rivadavia 5000", destination = "Caballito"
        )
        val singleGpsTrip = TripRecord(
            id = 3L, platform = "Cabify", origin = "Belgrano", destination = "Núñez"
        )
        val geocodedTrip = TripRecord(
            id = 4L, platform = "Uber", isManual = false,
            origin = "Av. Santa Fe 2000", destination = "Obelisco",
            originLat = -34.5950, originLng = -58.3960,
            destinationLat = -34.6037, destinationLng = -58.3816
        )
        val manualTrip = TripRecord(
            id = 5L, platform = "InDrive", isManual = true, routeRecorded = true,
            origin = "Retiro", destination = "San Telmo",
            originLat = -34.5915, originLng = -58.3747,
            destinationLat = -34.6212, destinationLng = -58.3731
        )

        val routePoints = mapOf(
            3L to listOf(
                TripRoutePoint(tripId = 3L, lat = -34.5610, lng = -58.4560, recordedAt = 1000L, source = "GPS")
            )
        )
        val trips = listOf(noGeoTrip, fixOnlyTrip, singleGpsTrip, geocodedTrip, manualTrip)

        // Clasificación honesta
        assertEquals(TripGeoStatus.NONE, SmartMapStyleProvider.describeTripGeo(noGeoTrip).status)
        assertEquals(TripGeoStatus.DETECTION_FIX_ONLY, SmartMapStyleProvider.describeTripGeo(fixOnlyTrip).status)
        assertEquals("DETEC.", SmartMapStyleProvider.describeTripGeo(fixOnlyTrip).badgeLabel)
        assertEquals(TripGeoStatus.GPS_SINGLE_POINT, SmartMapStyleProvider.describeTripGeo(singleGpsTrip, routePoints[3L].orEmpty()).status)
        assertEquals("GPS 1p", SmartMapStyleProvider.describeTripGeo(singleGpsTrip, routePoints[3L].orEmpty()).badgeLabel)
        assertEquals("GEO DIR", SmartMapStyleProvider.describeTripGeo(geocodedTrip).badgeLabel)
        assertEquals("COORD", SmartMapStyleProvider.describeTripGeo(manualTrip).badgeLabel)

        // Marcadores diferenciados
        val markers = SmartMapStyleProvider.extractMarkers(
            trips = trips,
            routePointsByTripId = routePoints,
            includePartialMarkers = true
        )
        assertTrue(markers.none { it.tripId == 1L })
        assertEquals(listOf(MapMarkerType.TRIP_DETECTION_FIX), markers.filter { it.tripId == 2L }.map { it.type })
        assertEquals(GeoDataSource.DETECTION_FIX, markers.first { it.tripId == 2L }.source)
        assertEquals(listOf(MapMarkerType.TRIP_ROUTE_START), markers.filter { it.tripId == 3L }.map { it.type })
        assertTrue(markers.filter { it.tripId == 4L }.all { it.source == GeoDataSource.GEOCODED })
        assertTrue(markers.filter { it.tripId == 5L }.all { it.source == GeoDataSource.ORIGIN_DEST_SAVED })

        // Ninguno de los 5 viajes (incluido geocodificado y GPS de 1 punto) debe producir polilínea
        val polylines = SmartMapStyleProvider.extractRealGpsPolylines(routePoints.values.flatten())
        assertTrue("Nunca debe trazarse línea recta para geocodificados ni rutas de 1 punto", polylines.isEmpty())

        // Resumen de cobertura exacto
        val coverage = SmartMapStyleProvider.summarizeCoverage(trips, routePoints)
        assertEquals(5, coverage.totalFiltered)
        assertEquals(0, coverage.withGpsRoute)
        assertEquals(1, coverage.withSingleGpsPoint)
        assertEquals(2, coverage.withOriginDestCoords)
        assertEquals(1, coverage.withDetectionFixOnly)
        assertEquals(1, coverage.withoutGeo)
        assertEquals(2, coverage.pendingGeocode) // fixOnlyTrip + singleGpsTrip tienen direcciones válidas sin coords
    }

    @Test
    fun filterTripsAndRoutes_isolatesHistoricalRoutesByPlatformAndPeriod() {
        val now = System.currentTimeMillis()
        val dayMs = 86_400_000L

        val uberToday = TripRecord(id = 10L, platform = "Uber", timestamp = now - 3_600_000L, state = "FINALIZADO")
        val didiToday = TripRecord(id = 11L, platform = "DiDi", timestamp = now - 3_600_000L, state = "FINALIZADO")
        val monthStart = java.util.Calendar.getInstance().apply {
            timeInMillis = now
            set(java.util.Calendar.DAY_OF_MONTH, 1)
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        // En el primer día del mes todavía no existe un viaje anterior dentro del mes.
        // En ese borde, ubicarlo justo antes del inicio evita crear una fecha futura.
        val hasEarlierDayThisMonth = now - monthStart >= dayMs
        val uberEarlierThisMonth = TripRecord(
            id = 12L, platform = "Uber",
            timestamp = if (hasEarlierDayThisMonth) monthStart + dayMs else now - 8L * dayMs,
            state = "FINALIZADO"
        )
        val uber60DaysAgo = TripRecord(id = 13L, platform = "Uber", timestamp = now - 60 * dayMs, state = "FINALIZADO")
        val trips = listOf(uberToday, didiToday, uberEarlierThisMonth, uber60DaysAgo)

        val allPoints = listOf(
            TripRoutePoint(tripId = 10L, lat = -34.60, lng = -58.38, recordedAt = 1L),
            TripRoutePoint(tripId = 10L, lat = -34.61, lng = -58.39, recordedAt = 2L),
            TripRoutePoint(tripId = 11L, lat = -34.58, lng = -58.42, recordedAt = 1L),
            TripRoutePoint(tripId = 11L, lat = -34.59, lng = -58.43, recordedAt = 2L),
            TripRoutePoint(tripId = 12L, lat = -34.55, lng = -58.45, recordedAt = 1L),
            TripRoutePoint(tripId = 12L, lat = -34.56, lng = -58.46, recordedAt = 2L),
            TripRoutePoint(tripId = 13L, lat = -34.62, lng = -58.37, recordedAt = 1L),
            TripRoutePoint(tripId = 13L, lat = -34.63, lng = -58.38, recordedAt = 2L)
        )

        // Filtro: solo UBER en WEEK (no debe colarse DiDi #11 ni Uber antiguos #12/#13)
        val uberWeek = SmartMapStyleProvider.filterTripsAndRoutes(
            allTrips = trips,
            allRoutePoints = allPoints,
            activeTripIds = emptySet(),
            tripFilter = TripFilter(period = StatsPeriod.WEEK, platforms = setOf(PlatformGroup.UBER)),
            advancedFilter = MapAdvancedFilter()
        )
        val expectedUberWeekIds = setOf(10L) + if (
            hasEarlierDayThisMonth && monthStart + dayMs >= now - 7L * dayMs
        ) setOf(12L) else emptySet()
        assertEquals(expectedUberWeekIds, uberWeek.trips.map { it.id }.toSet())
        assertEquals(expectedUberWeekIds, uberWeek.historicalRoutePoints.map { it.tripId }.toSet())

        // Filtro: MONTH incluye viajes del mes calendario actual y excluye 60 días
        val monthAll = SmartMapStyleProvider.filterTripsAndRoutes(
            allTrips = trips,
            allRoutePoints = allPoints,
            activeTripIds = setOf(10L),
            tripFilter = TripFilter(period = StatsPeriod.MONTH)
        )
        val expectedMonthTripIds = if (hasEarlierDayThisMonth) setOf(10L, 11L, 12L) else setOf(10L, 11L)
        val expectedMonthHistoricalRouteIds = if (hasEarlierDayThisMonth) setOf(11L, 12L) else setOf(11L)
        assertEquals(expectedMonthTripIds, monthAll.trips.map { it.id }.toSet())
        assertEquals(setOf(10L), monthAll.activeRoutePoints.map { it.tripId }.toSet())
        assertEquals(expectedMonthHistoricalRouteIds, monthAll.historicalRoutePoints.map { it.tripId }.toSet())

        // Filtro: ALL_TIME incluye los 4 viajes
        val allTime = SmartMapStyleProvider.filterTripsAndRoutes(
            allTrips = trips,
            allRoutePoints = allPoints,
            activeTripIds = emptySet(),
            tripFilter = TripFilter(period = StatsPeriod.ALL_TIME)
        )
        assertEquals(4, allTime.trips.size)
        assertEquals(setOf(10L, 11L, 12L, 13L), allTime.historicalRoutePoints.map { it.tripId }.toSet())
    }
    @Test
    fun filterTripsAndRoutes_keepsEveryActiveTripRouteInActiveLayer() {
        val now = System.currentTimeMillis()
        val inProgress = TripRecord(
            id = 31L, platform = "Uber", timestamp = now - 20_000L,
            state = "EN_CURSO", assignedAt = now - 19_000L
        )
        val chained = TripRecord(
            id = 32L, platform = "DiDi", timestamp = now - 10_000L,
            state = "ACTIVO", assignedAt = now - 9_000L
        )
        val historical = TripRecord(
            id = 33L, platform = "Cabify", timestamp = now - 5_000L,
            state = "FINALIZADO"
        )
        val points = listOf(
            TripRoutePoint(tripId = 31L, lat = -34.60, lng = -58.38, recordedAt = 1L),
            TripRoutePoint(tripId = 31L, lat = -34.61, lng = -58.39, recordedAt = 2L),
            TripRoutePoint(tripId = 32L, lat = -34.62, lng = -58.40, recordedAt = 3L),
            TripRoutePoint(tripId = 32L, lat = -34.63, lng = -58.41, recordedAt = 4L),
            TripRoutePoint(tripId = 33L, lat = -34.64, lng = -58.42, recordedAt = 5L),
            TripRoutePoint(tripId = 33L, lat = -34.65, lng = -58.43, recordedAt = 6L)
        )

        val activeIds = com.example.hub.engine.TripLifecycle.activeTrips(
            listOf(inProgress, chained, historical)
        ).map { it.id }.toSet()
        val result = SmartMapStyleProvider.filterTripsAndRoutes(
            allTrips = listOf(inProgress, chained, historical),
            allRoutePoints = points,
            activeTripIds = activeIds,
            tripFilter = TripFilter(period = StatsPeriod.ALL_TIME)
        )

        assertEquals(setOf(31L, 32L), result.activeRoutePoints.map { it.tripId }.toSet())
        assertEquals(setOf(33L), result.historicalRoutePoints.map { it.tripId }.toSet())
        assertEquals(setOf(31L, 32L), activeIds)
    }

    @Test
    fun detectedOfferWithOnlyDetectionFix_isIncludedAsMapMarker() {
        val detected = TripRecord(
            id = 41L, platform = "Uber", state = "DETECTADA",
            origin = "Origen según app", destination = "Destino según app",
            driverLat = -34.6037, driverLng = -58.3816
        )
        val filtered = SmartMapStyleProvider.filterTripsAndRoutes(
            allTrips = listOf(detected),
            allRoutePoints = emptyList(),
            activeTripIds = emptySet(),
            tripFilter = TripFilter(period = StatsPeriod.ALL_TIME)
        )
        val markers = SmartMapStyleProvider.extractMarkers(
            trips = filtered.trips,
            routePointsByTripId = emptyMap(),
            includePartialMarkers = true
        )

        assertEquals(listOf(41L), filtered.trips.map { it.id })
        assertEquals(1, markers.size)
        assertEquals(41L, markers.single().tripId)
        assertEquals(MapMarkerType.TRIP_DETECTION_FIX, markers.single().type)
    }

}
