package com.example

import com.example.data.model.DailyShiftSummary
import com.example.data.model.DriverConfig
import com.example.data.model.DriverDocument
import com.example.data.model.MaintenanceLog
import com.example.data.model.TripIncident
import com.example.data.model.TripRecord
import com.example.data.model.TripRoutePoint
import com.example.domain.DriverCopilotEngine
import com.example.domain.IncidentReportExporter
import com.example.domain.StrategyEngine
import com.example.domain.VehicleAlertHelper
import com.example.domain.analytics.ExpenseBucket
import com.example.domain.analytics.MapAdvancedFilter
import com.example.domain.analytics.TimeSlotFilter
import com.example.domain.analytics.VehicleCostSummaryCalculator
import com.example.domain.analytics.countsAsCompletedTrip
import com.example.domain.geo.TripGeocodingManager
import com.example.domain.geo.ZoneAnalytics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class Stage4IntegralClosureTest {

    @Test
    fun zoneAnalytics_usesOnlyValidCoordsAndFinalizedRevenue() {
        val trips = listOf(
            TripRecord(
                id = 1,
                platform = "UBER",
                grossFare = 5000.0,
                actualCollectedFare = 5500.0,
                distanceKm = 5.0,
                origin = "Palermo Soho, Buenos Aires",
                originLat = -34.5889,
                originLng = -58.4306,
                state = "FINALIZADA",
                wasAccepted = true
            ),
            TripRecord(
                id = 2,
                platform = "DIDI",
                grossFare = 4000.0,
                distanceKm = 4.0,
                origin = "Palermo Soho",
                originLat = -34.5891,
                originLng = -58.4301,
                state = "ACEPTADA", // No debe sumar dinero realizado
                wasAccepted = true
            ),
            TripRecord(
                id = 3,
                platform = "CABIFY",
                grossFare = 9000.0,
                distanceKm = 9.0,
                origin = "Microcentro",
                originLat = 0.0,
                originLng = 0.0, // Sin coordenadas -> no entra en zonas reales sin GPS
                state = "FINALIZADA",
                wasAccepted = true
            )
        )

        val routePoints = mapOf(
            3L to listOf(TripRoutePoint(tripId = 3L, lat = -34.6037, lng = -58.3816, recordedAt = 1000L))
        )

        val result = ZoneAnalytics.analyze(trips, routePoints)
        assertEquals(3, result.mappedTripsCount)
        assertTrue(result.heatmapPoints.isNotEmpty())
        assertEquals(2, result.topProfitableZones.size)
        // Cabify ($9000 en Microcentro por punto GPS real) supera a Palermo ($5500)
        assertEquals("Microcentro", result.topProfitableZones.first().label)
        assertEquals(9000.0, result.topProfitableZones.first().totalRealizedRevenue, 0.01)
    }

    @Test
    fun mapAdvancedFilter_filtersByDayOfWeekAndTimeSlot() {
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.OCTOBER, 5, 8, 30, 0) // Lunes 08:30
        }
        val mondayMorning = TripRecord(id = 1, timestamp = cal.timeInMillis)

        cal.set(Calendar.HOUR_OF_DAY, 21) // Lunes 21:30
        val mondayNight = TripRecord(id = 2, timestamp = cal.timeInMillis)

        val filter = MapAdvancedFilter(
            daysOfWeek = setOf(Calendar.MONDAY),
            hourSlot = TimeSlotFilter.MORNING
        )

        assertTrue(filter.matches(mondayMorning))
        assertFalse(filter.matches(mondayNight))
    }

    @Test
    fun tripGeocodingManager_rejectsPlaceholdersAndBuildsQuery() {
        assertFalse(TripGeocodingManager.isGeocodableAddress("Origen según app"))
        assertFalse(TripGeocodingManager.isGeocodableAddress("No detectado"))
        assertFalse(TripGeocodingManager.isGeocodableAddress("—"))
        assertTrue(TripGeocodingManager.isGeocodableAddress("Av. Corrientes 1234, Buenos Aires"))
        assertEquals(
            "Av. Santa Fe 2100, Argentina",
            TripGeocodingManager.buildQuery("Av. Santa Fe 2100", "Argentina")
        )
    }

    @Test
    fun vehicleCostSummary_deduplicatesFuelSameDayAndExposesPendingRates() {
        val now = System.currentTimeMillis()
        val config = DriverConfig(maintenanceCostPerKm = 100.0)
        val trips = listOf(
            TripRecord(
                id = 1,
                platform = "UBER",
                grossFare = 20000.0,
                actualCollectedFare = 20000.0,
                distanceKm = 0.0,
                durationMinutes = 0.0,
                state = "FINALIZADA",
                wasAccepted = true,
                timestamp = now
            )
        )
        val shifts = listOf(
            DailyShiftSummary(
                id = 1,
                dateEpochMillis = now,
                dateFormatted = "hoy",
                totalEarnings = 20000.0,
                totalTrips = 1,
                fuelExpense = 5000.0
            )
        )
        val logs = listOf(
            MaintenanceLog(
                id = 1,
                timestamp = now,
                title = "Carga Nafta",
                category = "Combustible",
                cost = 4000.0 // Mismo día que cierre -> toma el mayor (5000) sin sumar 9000
            ),
            MaintenanceLog(
                id = 2,
                timestamp = now,
                title = "Peaje Autopista",
                category = "Gasto Operativo",
                cost = 1500.0
            ),
            MaintenanceLog(
                id = 3,
                timestamp = now,
                title = "Cambio Aceite",
                category = "Mantenimiento / Taller",
                cost = 3500.0
            )
        )

        assertEquals(ExpenseBucket.FUEL, VehicleCostSummaryCalculator.classifyCategory("Combustible / GNC"))
        assertEquals(ExpenseBucket.OPERATING, VehicleCostSummaryCalculator.classifyCategory("Gasto Operativo"))
        assertEquals(ExpenseBucket.MAINTENANCE, VehicleCostSummaryCalculator.classifyCategory("Aceite y Filtros"))

        val summary = VehicleCostSummaryCalculator.calculate(
            trips = trips,
            dailyShifts = shifts,
            maintenanceLogs = logs,
            range = (now - 10_000L)..(now + 10_000L),
            config = config
        )

        assertEquals(5000.0, summary.effectiveFuelCost, 0.01)
        assertEquals(1500.0, summary.operatingExpensesCost, 0.01)
        assertEquals(3500.0, summary.maintenanceCost, 0.01)
        assertEquals(10000.0, summary.totalExplicitExpenses, 0.01)
        assertEquals(10000.0, summary.netProfitAfterExplicitExpenses, 0.01)
        assertFalse(summary.hasKmData)
        assertFalse(summary.hasDurationData)
        assertNull(summary.revenuePerKm)
        assertNull(summary.revenuePerHour)
    }

    @Test
    fun vehicleAlertHelper_detectsOverdueServiceAndExpiredDocs() {
        val now = System.currentTimeMillis()
        val config = DriverConfig(currentVehicleKm = 50200.0)
        val logs = listOf(
            MaintenanceLog(
                id = 10,
                title = "Aceite 10W40",
                odometerKm = 40000.0,
                intervalKm = 10000.0,
                nextDueKm = 50000.0
            )
        )
        val docs = listOf(
            DriverDocument(
                id = 20,
                title = "VTV",
                expiryDateEpoch = now - 2L * 86_400_000L
            )
        )

        val alerts = VehicleAlertHelper.evaluateAlerts(config, logs, docs, now)
        assertEquals(2, alerts.size)
        assertTrue(alerts.any { it.title.contains("Service vencido") })
        assertTrue(alerts.any { it.title.contains("Documento vencido") })
    }

    @Test
    fun copilotAndIncidentReport_useRealPersistedRecords() {
        val now = System.currentTimeMillis()
        val config = DriverConfig(currencySymbol = "$", countryCode = "AR")
        val trip = TripRecord(
            id = 42,
            platform = "DIDI",
            grossFare = 6200.0,
            actualCollectedFare = 6500.0,
            distanceKm = 8.0,
            durationMinutes = 20.0,
            origin = "Caballito",
            destination = "Obelisco",
            state = "FINALIZADA",
            wasAccepted = true,
            timestamp = now
        )
        val incident = TripIncident(
            id = 7,
            tripId = 42,
            platform = "DIDI",
            category = "COBRO",
            title = "Diferencia de peaje",
            description = "Pasajero no abonó peaje de autopista",
            photoPathsRaw = "/tmp/foto_1.jpg",
            createdAt = now
        )

        val response = DriverCopilotEngine.answer(
            question = "Resumen de hoy",
            trips = listOf(trip),
            dailyShifts = emptyList(),
            maintenanceLogs = emptyList(),
            incidents = listOf(incident),
            config = config,
            nowMillis = now
        )

        assertTrue(response.answerText.contains("1 viajes finalizados"))
        assertTrue(response.answerText.contains("1 incidente(s) abierto(s)"))

        val reportText = IncidentReportExporter.formatReportText(incident, trip, config)
        assertTrue(reportText.contains("REPORTE DE INCIDENTE"))
        assertTrue(reportText.contains("Diferencia de peaje"))
        assertTrue(reportText.contains("Caballito"))
        assertTrue(reportText.contains("foto_1.jpg"))
    }

    @Test
    fun strategyEngine_excludesAcceptedAndCountsFinalizedOnly() {
        val now = System.currentTimeMillis()
        val trips = listOf(
            TripRecord(
                id = 1,
                platform = "UBER",
                grossFare = 5000.0,
                actualCollectedFare = 5500.0,
                distanceKm = 5.0,
                durationMinutes = 30.0,
                profitPerHour = 11000.0,
                state = "FINALIZADA",
                wasAccepted = true,
                timestamp = now
            ),
            TripRecord(
                id = 2,
                platform = "UBER",
                grossFare = 50000.0,
                distanceKm = 20.0,
                durationMinutes = 30.0,
                profitPerHour = 100000.0,
                state = "ACEPTADA", // No realizado
                wasAccepted = true,
                timestamp = now
            )
        )

        assertTrue(trips[0].countsAsCompletedTrip())
        assertFalse(trips[1].countsAsCompletedTrip())

        val slots = StrategyEngine.analyzeHourlyHeatmap(trips, DriverConfig())
        val activeSlot = slots.firstOrNull { it.tripCount > 0 }
        assertEquals(1, activeSlot?.tripCount)
        assertEquals(5500.0, activeSlot?.totalEarnings ?: 0.0, 0.01)
    }
}
