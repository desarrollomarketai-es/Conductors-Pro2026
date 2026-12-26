package com.example

import com.example.data.model.DailyShiftSummary
import com.example.data.model.DriverConfig
import com.example.data.model.MaintenanceLog
import com.example.data.model.ProcessedOfferEntity
import com.example.data.model.TripIncident
import com.example.data.model.TripRecord
import com.example.data.model.TripStateEvent
import com.example.domain.BackupErrorCode
import com.example.domain.BackupParseResult
import com.example.domain.BackupV2
import com.example.domain.ParsedBackup
import com.example.domain.TripRestoreChoice
import com.example.domain.applyingBackup
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupV2Test {

    private fun config() = DriverConfig(
        countryCode = "AR",
        currencyCode = "ARS",
        language = "es",
        fuelPricePerLiter = 1_250.0,
        dailyIncomeGoal = 50_000.0,
        driverId = "driver-license-123",
        driverEmail = "conductor@example.com",
        isPermanentlyUnlocked = true,
        paymentAlias = "pago-secreto",
        serverLicenseUrl = "https://licencias.example.com",
        activeTripPlatform = "Uber",
        activeTripFare = 999.0
    )

    private fun trip(id: Long = 1L, timestamp: Long = 1_000L) = TripRecord(
        id = id,
        timestamp = timestamp,
        platform = "Uber",
        grossFare = 2_500.0,
        rawTextSnippet = "texto crudo de pantalla con datos personales"
    )

    private fun shift(id: Long = 1L) = DailyShiftSummary(
        id = id,
        dateEpochMillis = 10_000L,
        totalEarnings = 15_000.0,
        totalTrips = 8
    )

    private fun maintenance(id: Long = 1L) = MaintenanceLog(
        id = id,
        timestamp = 20_000L,
        title = "Cambio de aceite",
        cost = 30_000.0
    )

    private fun build(
        trips: List<TripRecord> = emptyList(),
        shifts: List<DailyShiftSummary> = emptyList(),
        maintenance: List<MaintenanceLog> = emptyList(),
        includesTrips: Boolean = false,
        config: DriverConfig = config(),
        routePoints: List<com.example.data.model.TripRoutePoint> = emptyList(),
        workSessions: List<com.example.data.model.WorkSession> = emptyList(),
        tripStateEvents: List<TripStateEvent> = emptyList(),
        processedOffers: List<ProcessedOfferEntity> = emptyList(),
        tripIncidents: List<TripIncident> = emptyList()
    ): String = BackupV2.build(
        config = config,
        trips = trips,
        dailyShifts = shifts,
        maintenanceLogs = maintenance,
        includesTrips = includesTrips,
        appVersionName = "1.8.0",
        appVersionCode = 70,
        routePoints = routePoints,
        workSessions = workSessions,
        tripStateEvents = tripStateEvents,
        processedOffers = processedOffers,
        tripIncidents = tripIncidents,
        createdAt = "2026-12-08T15:30:00Z"
    )

    private fun parsed(raw: String): ParsedBackup {
        val result = BackupV2.parse(raw)
        assertTrue("Se esperaba un backup válido: $result", result is BackupParseResult.Success)
        return (result as BackupParseResult.Success).backup
    }

    private fun error(raw: String): BackupErrorCode {
        val result = BackupV2.parse(raw)
        assertTrue("Se esperaba un error: $result", result is BackupParseResult.Failure)
        return (result as BackupParseResult.Failure).code
    }

    private fun tamper(raw: String, transform: (MutableMap<String, JsonElement>) -> Unit): String {
        val root = Json.parseToJsonElement(raw).jsonObject
        val mutable = root.toMutableMap()
        transform(mutable)
        return Json.encodeToString(JsonElement.serializer(), JsonObject(mutable))
    }

    // ------------------------------------------------------------------
    // Creación
    // ------------------------------------------------------------------

    @Test
    fun `backup sin viajes incluye configuracion turnos y mantenimiento`() {
        val raw = build(shifts = listOf(shift()), maintenance = listOf(maintenance()))

        assertTrue(raw.contains("\"format\":\"conductorespro-backup\""))
        assertTrue(raw.contains("\"includesTrips\":false"))

        val backup = parsed(raw)
        assertEquals(0, backup.trips.size)
        assertEquals(1, backup.dailyShifts.size)
        assertEquals(1, backup.maintenanceLogs.size)
        assertFalse(backup.includesTrips)
        assertEquals("AR", backup.config?.countryCode)
    }

    @Test
    fun `el archivo no contiene licencia pagos estado transitorio ni snippet crudo`() {
        val raw = build(trips = listOf(trip()), includesTrips = true)

        assertFalse(raw.contains("driver-license-123"))
        assertFalse(raw.contains("\"driverId\""))
        assertFalse(raw.contains("\"driverEmail\""))
        assertFalse(raw.contains("\"isPermanentlyUnlocked\""))
        assertFalse(raw.contains("\"paymentAlias\""))
        assertFalse(raw.contains("\"serverLicenseUrl\""))
        assertFalse(raw.contains("\"activeTripPlatform\""))
        assertFalse(raw.contains("\"activeTripFare\""))
        assertFalse(raw.contains("rawTextSnippet"))
        assertFalse(raw.contains("texto crudo de pantalla"))
    }

    @Test
    fun `backup con viajes los incluye y no arrastra ids locales`() {
        val raw = build(trips = listOf(trip(id = 77L)), includesTrips = true)

        assertTrue(raw.contains("\"includesTrips\":true"))
        assertFalse(raw.contains("\"id\":77"))

        val backup = parsed(raw)
        assertEquals(1, backup.trips.size)
        assertEquals(0L, backup.trips.first().id)
        assertEquals("", backup.trips.first().rawTextSnippet)
    }

    @Test
    fun `los duplicados exactos de viajes se exportan una sola vez`() {
        val raw = build(
            trips = listOf(trip(id = 1L), trip(id = 2L)),
            includesTrips = true
        )

        val backup = parsed(raw)
        assertEquals(1, backup.trips.size)
    }

    @Test
    fun `pedir no incluir viajes descarta el historial aunque se pase la lista`() {
        val raw = build(trips = listOf(trip()), includesTrips = false)

        val backup = parsed(raw)
        assertEquals(0, backup.trips.size)
        assertEquals(0, backup.preview.tripCount)
    }

    @Test
    fun `un conductor nuevo puede crear backup con viajes en cero`() {
        val raw = build(trips = emptyList(), includesTrips = true)

        val backup = parsed(raw)
        assertTrue(backup.includesTrips)
        assertEquals(0, backup.trips.size)
    }

    // ------------------------------------------------------------------
    // Validación
    // ------------------------------------------------------------------

    @Test
    fun `json corrupto se rechaza`() {
        assertEquals(BackupErrorCode.INVALID_JSON, error("{esto no es json"))
    }

    @Test
    fun `formato incorrecto se rechaza`() {
        val raw = tamper(build()) { it["format"] = JsonPrimitive("otra-app") }
        assertEquals(BackupErrorCode.WRONG_FORMAT, error(raw))
    }

    @Test
    fun `version futura se rechaza`() {
        val raw = tamper(build()) { it["version"] = JsonPrimitive(BackupV2.VERSION + 1) }
        assertEquals(BackupErrorCode.UNSUPPORTED_VERSION, error(raw))
    }

    @Test
    fun `backup v2 anterior se sigue aceptando sin rutas ni sesiones`() {
        val raw = tamper(build(trips = listOf(trip()), includesTrips = true)) {
            it["version"] = JsonPrimitive(2)
            val data = (it["data"] as JsonObject).toMutableMap()
            data.remove("routePoints")
            data.remove("workSessions")
            data.remove("tripStateEvents")
            data.remove("processedOffers")
            data.remove("tripIncidents")
            val newData = JsonObject(data)
            it["data"] = newData
            val counts = (it["counts"] as JsonObject).toMutableMap()
            counts.remove("routePoints")
            counts.remove("workSessions")
            counts.remove("tripStateEvents")
            counts.remove("processedOffers")
            counts.remove("tripIncidents")
            it["counts"] = JsonObject(counts)
            it["integrity"] = JsonObject(
                mapOf(
                    "algorithm" to JsonPrimitive("SHA-256"),
                    "dataHash" to JsonPrimitive(BackupV2.computeDataHash(newData))
                )
            )
        }

        val backup = parsed(raw)
        assertEquals(1, backup.trips.size)
        assertTrue(backup.routePoints.isEmpty())
        assertTrue(backup.workSessions.isEmpty())
        assertFalse(backup.includesStateEvents)
        assertFalse(backup.includesProcessedOffers)
        assertFalse(backup.includesIncidents)
    }

    @Test
    fun `backup v3 anterior se acepta sin incidentes eventos ni ofertas procesadas`() {
        val raw = tamper(build(trips = listOf(trip()), includesTrips = true)) {
            it["version"] = JsonPrimitive(3)
            val data = (it["data"] as JsonObject).toMutableMap()
            data.remove("tripStateEvents")
            data.remove("processedOffers")
            data.remove("tripIncidents")
            val newData = JsonObject(data)
            it["data"] = newData
            val counts = (it["counts"] as JsonObject).toMutableMap()
            counts.remove("tripStateEvents")
            counts.remove("processedOffers")
            counts.remove("tripIncidents")
            it["counts"] = JsonObject(counts)
            it["integrity"] = JsonObject(
                mapOf(
                    "algorithm" to JsonPrimitive("SHA-256"),
                    "dataHash" to JsonPrimitive(BackupV2.computeDataHash(newData))
                )
            )
        }

        val backup = parsed(raw)
        assertEquals(1, backup.trips.size)
        assertFalse(backup.includesStateEvents)
        assertFalse(backup.includesProcessedOffers)
        assertFalse(backup.includesIncidents)
        assertTrue(backup.stateEvents.isEmpty())
        assertTrue(backup.processedOffers.isEmpty())
        assertTrue(backup.tripIncidents.isEmpty())
    }

    @Test
    fun `backup v4 incluye rutas por indice sesiones eventos ofertas e incidentes`() {
        val raw = build(
            trips = listOf(trip(1L, 1_000L), trip(2L, 2_000L)),
            includesTrips = true,
            routePoints = listOf(
                com.example.data.model.TripRoutePoint(
                    id = 99L,
                    tripId = 2L,
                    lat = -34.6037,
                    lng = -58.3816,
                    recordedAt = 1_500L,
                    accuracyMeters = 4.5,
                    source = "gps"
                )
            ),
            workSessions = listOf(
                com.example.data.model.WorkSession(
                    startAt = 100L,
                    endAt = 200L,
                    platform = "Uber",
                    source = "scan",
                    autoClosed = false
                )
            ),
            tripStateEvents = listOf(
                TripStateEvent(
                    id = 10L,
                    tripId = 2L,
                    fromState = "DETECTADA",
                    toState = "FINALIZADO",
                    changedAt = 2_100L,
                    source = "HUD",
                    actor = "DRIVER",
                    isManual = true,
                    note = "Ok"
                )
            ),
            processedOffers = listOf(
                ProcessedOfferEntity(
                    id = 20L,
                    offerId = "offer-abc",
                    platform = "uber",
                    fingerprint = "fp-1",
                    detectedAt = 1_900L,
                    acceptedAt = 1_950L,
                    tripId = 2L,
                    state = "FINALIZADO"
                )
            ),
            tripIncidents = listOf(
                TripIncident(
                    id = 30L,
                    tripId = 1L,
                    platform = "UBER",
                    category = "TARIFA",
                    title = "Diferencia de tarifa",
                    description = "Cobró menos",
                    createdAt = 1_200L
                ),
                TripIncident(
                    id = 31L,
                    tripId = 0L,
                    platform = "DIDI",
                    category = "OTRO",
                    title = "Incidente general",
                    description = "Sin viaje asociado",
                    createdAt = 1_300L
                )
            )
        )

        assertTrue(raw.contains("\"version\":4"))
        val backup = parsed(raw)
        assertTrue(backup.includesStateEvents)
        assertTrue(backup.includesProcessedOffers)
        assertTrue(backup.includesIncidents)
        assertEquals(2, backup.trips.size)
        assertEquals(1, backup.routePoints.size)
        // El viaje con id 2 es el segundo exportado.
        assertEquals(1, backup.routePoints.first().tripIndex)
        assertEquals(1, backup.stateEvents.size)
        assertEquals(1, backup.stateEvents.first().tripIndex)
        assertEquals(1, backup.processedOffers.size)
        assertEquals(1, backup.processedOffers.first().tripIndex)
        assertEquals("offer-abc", backup.processedOffers.first().offerId)
        assertEquals(2, backup.tripIncidents.size)
        assertEquals(0, backup.tripIncidents[0].tripIndex)
        assertNull(backup.tripIncidents[1].tripIndex)
        assertEquals(1, backup.preview.stateEventCount)
        assertEquals(1, backup.preview.processedOfferCount)
        assertEquals(2, backup.preview.incidentCount)
    }

    @Test
    fun `backup sin viajes omite eventos ofertas e incidentes de viaje pero conserva generales`() {
        val raw = build(
            trips = listOf(trip(10L)),
            tripStateEvents = listOf(TripStateEvent(tripId = 10L, toState = "FINALIZADO", changedAt = 1_000L)),
            processedOffers = listOf(ProcessedOfferEntity(offerId = "o1", platform = "uber", detectedAt = 1_000L, tripId = 10L, state = "FINALIZADO")),
            tripIncidents = listOf(
                TripIncident(id = 1L, tripId = 10L, title = "De viaje", createdAt = 1_000L),
                TripIncident(id = 2L, tripId = 0L, title = "General", createdAt = 2_000L)
            ),
            includesTrips = false
        )

        val backup = parsed(raw)
        assertTrue(backup.trips.isEmpty())
        assertTrue(backup.stateEvents.isEmpty())
        assertTrue(backup.processedOffers.isEmpty())
        assertEquals(1, backup.tripIncidents.size)
        assertNull(backup.tripIncidents.single().tripIndex)
        assertEquals("General", backup.tripIncidents.single().title)
    }

    @Test
    fun `backup v4 rechaza indice de incidente o evento fuera de rango`() {
        val base = build(
            trips = listOf(trip(1L)),
            tripStateEvents = listOf(TripStateEvent(tripId = 1L, toState = "FINALIZADO", changedAt = 100L)),
            includesTrips = true
        )
        val corrupted = base.replace("\"tripIndex\":0", "\"tripIndex\":4")
        val root = Json.parseToJsonElement(corrupted).jsonObject.toMutableMap()
        root["integrity"] = JsonObject(
            mapOf(
                "algorithm" to JsonPrimitive("SHA-256"),
                "dataHash" to JsonPrimitive(BackupV2.computeDataHash(root["data"]!!))
            )
        )
        val raw = Json.encodeToString(JsonElement.serializer(), JsonObject(root))
        assertEquals(BackupErrorCode.INVALID_DATA, error(raw))
    }

    @Test
    fun `pedir no incluir viajes descarta rutas aunque se pasen`() {
        val raw = build(
            trips = listOf(trip()),
            routePoints = listOf(
                com.example.data.model.TripRoutePoint(
                    tripId = 1L,
                    lat = -34.0,
                    lng = -58.0,
                    recordedAt = 1L
                )
            ),
            includesTrips = false
        )

        val backup = parsed(raw)
        assertTrue(backup.trips.isEmpty())
        assertTrue(backup.routePoints.isEmpty())
    }

    @Test
    fun `hash que no coincide se rechaza`() {
        val raw = build()
        val tampered = raw.replace("\"countryCode\":\"AR\"", "\"countryCode\":\"BR\"")
        assertTrue(tampered != raw)
        assertEquals(BackupErrorCode.INTEGRITY, error(tampered))
    }

    @Test
    fun `conteos que no coinciden se rechazan`() {
        val raw = build(shifts = listOf(shift()))
        val tampered = tamper(raw) {
            it["counts"] = JsonObject(
                mapOf(
                    "trips" to JsonPrimitive(0),
                    "dailyShifts" to JsonPrimitive(5),
                    "maintenanceLogs" to JsonPrimitive(0)
                )
            )
        }
        assertEquals(BackupErrorCode.COUNT_MISMATCH, error(tampered))
    }

    @Test
    fun `includesTrips falso con viajes presentes se rechaza`() {
        val raw = build(trips = listOf(trip()), includesTrips = true)
        val tampered = tamper(raw) { it["includesTrips"] = JsonPrimitive(false) }
        assertEquals(BackupErrorCode.TRIPS_FLAG_MISMATCH, error(tampered))
    }

    @Test
    fun `archivo de otra app se rechaza`() {
        assertEquals(BackupErrorCode.WRONG_FORMAT, error("{\"hola\":\"mundo\"}"))
    }

    @Test
    fun `json con trips pero sin firma de backup v1 se rechaza`() {
        assertEquals(BackupErrorCode.WRONG_FORMAT, error("{\"trips\":[]}"))
    }

    @Test
    fun `backup v1 antiguo se acepta y sanitiza`() {
        val legacy = """
            {
              "version": "1.0.2",
              "exportDate": "08/12/2026 10:00",
              "timestamp": 1000,
              "totalTrips": 1,
              "totalShifts": 1,
              "trips": [
                {
                  "id": 9,
                  "timestamp": 500,
                  "platform": "Uber",
                  "grossFare": 1500.0,
                  "rawTextSnippet": "texto sensible"
                }
              ],
              "dailyShifts": [
                { "id": 4, "dateEpochMillis": 300, "totalEarnings": 1000.0 }
              ],
              "config": {
                "countryCode": "AR",
                "currencyCode": "ARS",
                "language": "es",
                "driverId": "licencia-vieja",
                "isPermanentlyUnlocked": true
              }
            }
        """.trimIndent()

        val backup = parsed(legacy)
        assertTrue(backup.includesTrips)
        assertEquals(1, backup.trips.size)
        assertEquals(0L, backup.trips.first().id)
        assertEquals("", backup.trips.first().rawTextSnippet)
        assertEquals(1, backup.dailyShifts.size)
        assertEquals(0L, backup.dailyShifts.first().id)
        assertEquals("AR", backup.config?.countryCode)
    }

    // ------------------------------------------------------------------
    // Restauración: configuración y decisión de viajes
    // ------------------------------------------------------------------

    @Test
    fun `al aplicar la configuracion se conservan licencia pagos y estado transitorio`() {
        val backup = parsed(build())
        val current = DriverConfig(
            countryCode = "BR",
            driverId = "licencia-actual",
            driverEmail = "actual@example.com",
            isPermanentlyUnlocked = false,
            subscriptionExpiryDate = 123_456L,
            paymentAlias = "alias-actual",
            activeTripPlatform = "DiDi",
            activeTripFare = 4321.0
        )

        val restored = current.applyingBackup(backup.config!!)

        assertEquals("AR", restored.countryCode)
        assertEquals(1_250.0, restored.fuelPricePerLiter, 0.0)
        assertEquals("licencia-actual", restored.driverId)
        assertEquals("actual@example.com", restored.driverEmail)
        assertFalse(restored.isPermanentlyUnlocked)
        assertEquals(123_456L, restored.subscriptionExpiryDate)
        assertEquals("alias-actual", restored.paymentAlias)
        assertEquals("DiDi", restored.activeTripPlatform)
        assertEquals(4321.0, restored.activeTripFare, 0.0)
    }


    @Test
    fun `puntos GPS de viajes duplicados no consecutivos conservan el indice canonico`() {
        val first = trip(id = 10L, timestamp = 1_000L)
        val middle = trip(id = 20L, timestamp = 2_000L).copy(platform = "DiDi")
        // Mismo contenido de negocio que first, pero separado por otro viaje.
        val duplicate = first.copy(id = 30L)
        val raw = build(
            trips = listOf(first, middle, duplicate),
            includesTrips = true,
            routePoints = listOf(
                com.example.data.model.TripRoutePoint(tripId = 10L, lat = -34.60, lng = -58.38, recordedAt = 10_000L),
                com.example.data.model.TripRoutePoint(tripId = 20L, lat = -34.61, lng = -58.39, recordedAt = 20_000L),
                com.example.data.model.TripRoutePoint(tripId = 30L, lat = -34.62, lng = -58.40, recordedAt = 30_000L)
            )
        )
        val backup = parsed(raw)

        assertEquals("Los dos viajes Uber equivalentes se consolidan", 2, backup.trips.size)
        assertEquals("El viaje intermedio DiDi mantiene su propio índice", 1, backup.routePoints[1].tripIndex)
        assertEquals("El punto del duplicado Uber vuelve al primer viaje Uber", 0, backup.routePoints[2].tripIndex)
        assertEquals(0, backup.routePoints[0].tripIndex)
    }

    @Test
    fun `conservar con backup que incluye viajes no importa ni mezcla`() {
        val backup = parsed(build(trips = listOf(trip()), includesTrips = true))

        assertNull(BackupV2.tripsForRestore(backup, TripRestoreChoice.KEEP))
    }

    @Test
    fun `reemplazar con backup que incluye viajes usa los viajes del backup`() {
        val backup = parsed(build(trips = listOf(trip()), includesTrips = true))

        val trips = BackupV2.tripsForRestore(backup, TripRestoreChoice.REPLACE)
        assertEquals(1, trips?.size)
    }

    @Test
    fun `conservar con backup sin viajes deja el historial actual`() {
        val backup = parsed(build(includesTrips = false))

        assertNull(BackupV2.tripsForRestore(backup, TripRestoreChoice.KEEP))
    }

    @Test
    fun `borrar con backup sin viajes devuelve lista vacia`() {
        val backup = parsed(build(includesTrips = false))

        val trips = BackupV2.tripsForRestore(backup, TripRestoreChoice.DELETE)
        assertTrue(trips != null && trips.isEmpty())
    }

    @Test
    fun `recuperar estado anterior siempre reemplaza los viajes`() {
        val base = parsed(build(trips = listOf(trip()), includesTrips = true))
        val preRestore = base.copy(
            preview = base.preview.copy(isPreRestore = true)
        )

        val trips = BackupV2.tripsForRestore(preRestore, TripRestoreChoice.KEEP)
        assertEquals(1, trips?.size)
    }
}
