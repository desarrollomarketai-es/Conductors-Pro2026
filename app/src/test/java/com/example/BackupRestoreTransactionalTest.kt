package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.model.DailyShiftSummary
import com.example.data.model.DriverConfig
import com.example.data.model.MaintenanceLog
import com.example.data.model.ProcessedOfferEntity
import com.example.data.model.TripIncident
import com.example.data.model.TripRecord
import com.example.data.model.TripRoutePoint
import com.example.data.model.TripStateEvent
import com.example.data.model.WorkSession
import com.example.data.repository.ActiveTripsRestoreBlockedException
import com.example.data.repository.TripRepository
import com.example.domain.BackupParseResult
import com.example.domain.BackupTripIncident
import com.example.domain.BackupV2
import com.example.domain.TripRestoreChoice
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupRestoreTransactionalTest {

    private lateinit var db: AppDatabase
    private lateinit var repository: TripRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = TripRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }


    @Test
    fun `reemplazar historial se bloquea y conserva viajes activos con rutas y referencias`() = runBlocking {
        val activeTripId = repository.saveDetectedOffer(
            TripRecord(
                timestamp = 1_000L,
                platform = "Uber",
                grossFare = 4_200.0,
                offerId = "active-restore-protection",
                state = "DETECTADA",
                offerState = "DETECTADA"
            )
        )
        assertTrue(repository.transitionTrip(activeTripId, "ACTIVO", allowCorrection = true).isSuccess)
        assertTrue(repository.transitionTrip(activeTripId, "EN_CURSO", allowCorrection = true).isSuccess)
        repository.saveRoutePoints(
            listOf(TripRoutePoint(tripId = activeTripId, lat = -34.60, lng = -58.38, recordedAt = 1_500L))
        )
        repository.saveIncident(
            TripIncident(tripId = activeTripId, platform = "UBER", category = "RUTA", title = "Incidente viaje activo")
        )

        val tripsBefore = repository.getAllTripsList()
        val routesBefore = repository.allRoutePoints()
        val eventsBefore = repository.allStateEventsList()
        val offersBefore = repository.allProcessedOffersList()
        val incidentsBefore = repository.allIncidentsList()

        var blocked = false
        try {
            repository.restoreBackupData(
                trips = emptyList(), // intento de borrar el historial
                shifts = emptyList(),
                maintenance = emptyList()
            )
        } catch (_: ActiveTripsRestoreBlockedException) {
            blocked = true
        }

        assertTrue("La restauración destructiva debía bloquearse", blocked)
        assertEquals(tripsBefore, repository.getAllTripsList())
        assertEquals(routesBefore, repository.allRoutePoints())
        assertEquals(eventsBefore, repository.allStateEventsList())
        assertEquals(offersBefore, repository.allProcessedOffersList())
        assertEquals(incidentsBefore, repository.allIncidentsList())
        assertEquals("EN_CURSO", repository.getAllTripsList().single().state)
        assertEquals(activeTripId, repository.routePointsForTrip(activeTripId).single().tripId)
    }

    @Test
    fun `exportacion y restauracion v4 recuperan incidentes eventos ofertas y remapean ids`() = runBlocking {
        val trip1Id = repository.saveDetectedOffer(
            TripRecord(
                timestamp = 1_000L,
                platform = "Uber",
                grossFare = 3_000.0,
                offerId = "uber-1",
                state = "DETECTADA",
                offerState = "DETECTADA"
            )
        )
        val txRes = repository.transitionTrip(
            tripId = trip1Id,
            toState = "FINALIZADO",
            allowCorrection = true,
            note = "Cierre Uber"
        )
        assertTrue(txRes.isSuccess)
        val trip2Id = repository.saveDetectedOffer(
            TripRecord(
                timestamp = 2_000L,
                platform = "DiDi",
                grossFare = 4_500.0,
                offerId = "didi-2",
                state = "DETECTADA",
                offerState = "DETECTADA"
            )
        )
        repository.saveRoutePoints(
            listOf(TripRoutePoint(tripId = trip2Id, lat = -34.6, lng = -58.4, recordedAt = 2_100L))
        )
        val tripIncidentId1 = repository.saveIncident(
            TripIncident(tripId = trip1Id, platform = "UBER", category = "TARIFA", title = "Incidente Uber")
        )
        val tripIncidentId2 = repository.saveIncident(
            TripIncident(tripId = trip2Id, platform = "DIDI", category = "RUTA", title = "Incidente DiDi")
        )
        val generalIncidentId = repository.saveIncident(
            TripIncident(tripId = 0L, platform = "CABIFY", category = "OTRO", title = "Incidente general")
        )
        assertTrue(tripIncidentId1 > 0L && tripIncidentId2 > 0L && generalIncidentId > 0L)

        val raw = BackupV2.build(
            config = DriverConfig(countryCode = "AR", currencyCode = "ARS"),
            trips = repository.getAllTripsList(),
            dailyShifts = listOf(DailyShiftSummary(dateEpochMillis = 10_000L, totalEarnings = 7_500.0)),
            maintenanceLogs = listOf(MaintenanceLog(timestamp = 10_000L, title = "Service")),
            includesTrips = true,
            appVersionName = "1.8.0",
            appVersionCode = 70,
            routePoints = repository.allRoutePoints(),
            workSessions = listOf(WorkSession(startAt = 500L, endAt = 2_500L, platform = "Uber")),
            tripStateEvents = repository.allStateEventsList(),
            processedOffers = repository.allProcessedOffersList(),
            tripIncidents = repository.allIncidentsList()
        )

        val parsed = BackupV2.parse(raw)
        assertTrue(parsed is BackupParseResult.Success)
        val backup = (parsed as BackupParseResult.Success).backup

        // Cambiamos los datos actuales antes de restaurar para asegurar que los IDs nuevos difieran.
        val temporaryTripId = repository.saveManualTrip(
            TripRecord(timestamp = 9_999L, platform = "Cabify", grossFare = 1_000.0, isManual = true)
        )
        assertTrue(temporaryTripId > trip2Id)

        val counts = repository.restoreBackupData(
            trips = backup.trips,
            shifts = backup.dailyShifts,
            maintenance = backup.maintenanceLogs,
            routePoints = backup.routePoints,
            workSessions = backup.workSessions,
            stateEvents = backup.stateEvents,
            processedOffers = backup.processedOffers,
            tripIncidents = backup.tripIncidents,
            restoreStateEvents = backup.includesStateEvents,
            restoreProcessedOffers = backup.includesProcessedOffers,
            restoreIncidents = backup.includesIncidents
        )

        assertEquals(2, counts.trips)
        assertEquals(1, counts.routePoints)
        assertEquals(3, counts.stateEvents) // trip1: DETECTADA + FINALIZADO; trip2: DETECTADA
        assertEquals(2, counts.processedOffers)
        assertEquals(3, counts.incidents)

        val restoredTrips = repository.getAllTripsList().sortedBy { it.timestamp }
        val restoredUber = restoredTrips[0]
        val restoredDidi = restoredTrips[1]
        assertNotEquals(trip1Id, restoredUber.id)
        assertNotEquals(trip2Id, restoredDidi.id)

        val uberEvents = repository.stateEventsList(restoredUber.id)
        assertEquals(listOf("DETECTADA", "FINALIZADO"), uberEvents.map { it.toState })
        val didiEvents = repository.stateEventsList(restoredDidi.id)
        assertEquals(listOf("DETECTADA"), didiEvents.map { it.toState })

        val offersByCode = repository.allProcessedOffersList().associateBy { it.offerId }
        assertEquals(restoredUber.id, offersByCode["uber-1"]?.tripId)
        assertEquals(restoredDidi.id, offersByCode["didi-2"]?.tripId)

        val incidentsByTitle = repository.allIncidentsList().associateBy { it.title }
        assertEquals(restoredUber.id, incidentsByTitle["Incidente Uber"]?.tripId)
        assertEquals(restoredDidi.id, incidentsByTitle["Incidente DiDi"]?.tripId)
        assertEquals(0L, incidentsByTitle["Incidente general"]?.tripId)
    }

    @Test
    fun `restaurar copia v3 previa conserva incidentes existentes y los desvincula para evitar cruce por ID`() = runBlocking {
        val oldTripId = repository.saveManualTrip(
            TripRecord(timestamp = 1_000L, platform = "Uber", grossFare = 2_000.0, isManual = true)
        )
        repository.saveIncident(
            TripIncident(tripId = oldTripId, platform = "UBER", category = "TARIFA", title = "Evidencia local")
        )
        repository.saveIncident(
            TripIncident(tripId = 0L, platform = "DIDI", category = "OTRO", title = "General local")
        )

        val counts = repository.restoreBackupData(
            trips = listOf(TripRecord(timestamp = 5_000L, platform = "DiDi", grossFare = 3_500.0, isManual = true)),
            shifts = emptyList(),
            maintenance = emptyList(),
            restoreStateEvents = false,
            restoreProcessedOffers = false,
            restoreIncidents = false
        )

        assertEquals(1, counts.trips)
        assertEquals(2, counts.incidents)
        val newTripId = repository.getAllTripsList().single().id
        assertNotEquals(oldTripId, newTripId)

        // Ningún incidente viejo queda apuntando al nuevo viaje ni al ID eliminado.
        val allIncidents = repository.allIncidentsList()
        assertEquals(2, allIncidents.size)
        assertTrue(allIncidents.all { it.tripId == 0L })
    }

    @Test
    fun `conservar viajes mantiene eventos ofertas e incidentes vinculados y agrega incidentes generales sin duplicar`() = runBlocking {
        val existingTripId = repository.saveDetectedOffer(
            TripRecord(timestamp = 1_000L, platform = "Uber", grossFare = 2_500.0, offerId = "keep-1", state = "DETECTADA", offerState = "DETECTADA")
        )
        repository.saveIncident(
            TripIncident(tripId = existingTripId, platform = "UBER", category = "RUTA", title = "Vinculado local")
        )

        val backupGeneral = BackupTripIncident(
            tripIndex = null,
            platform = "DIDI",
            category = "OTRO",
            title = "General de copia",
            description = "Nota",
            createdAt = 77_000L
        )

        val counts1 = repository.restoreBackupData(
            trips = null,
            shifts = emptyList(),
            maintenance = emptyList(),
            tripIncidents = listOf(backupGeneral),
            restoreStateEvents = true,
            restoreProcessedOffers = true,
            restoreIncidents = true
        )
        // Segunda ejecución con la misma copia: no duplica el incidente general.
        val counts2 = repository.restoreBackupData(
            trips = null,
            shifts = emptyList(),
            maintenance = emptyList(),
            tripIncidents = listOf(backupGeneral),
            restoreStateEvents = true,
            restoreProcessedOffers = true,
            restoreIncidents = true
        )

        assertEquals(1, counts1.trips)
        assertEquals(1, counts1.stateEvents)
        assertEquals(1, counts1.processedOffers)
        assertEquals(2, counts1.incidents)
        assertEquals(2, counts2.incidents)

        val incidentsByTitle = repository.allIncidentsList().associateBy { it.title }
        assertEquals(existingTripId, incidentsByTitle["Vinculado local"]?.tripId)
        assertEquals(0L, incidentsByTitle["General de copia"]?.tripId)
    }

    @Test
    fun `conservar viajes con copia v4 completa preserva rutas eventos ofertas e incidentes vinculados y suma generales sin duplicar`() = runBlocking {
        val localTripId = repository.saveDetectedOffer(
            TripRecord(
                timestamp = 1_000L,
                platform = "Uber",
                grossFare = 2_800.0,
                offerId = "keep-local-1",
                state = "DETECTADA",
                offerState = "DETECTADA"
            )
        )
        repository.saveRoutePoints(
            listOf(TripRoutePoint(tripId = localTripId, lat = -34.601, lng = -58.381, recordedAt = 1_100L))
        )
        repository.saveIncident(
            TripIncident(tripId = localTripId, platform = "UBER", category = "RUTA", title = "Vinculado local")
        )
        // Guardado directo vía DAO para fijar createdAt determinístico que coincida con el backup.
        db.tripIncidentDao().insert(
            TripIncident(
                tripId = 0L,
                platform = "CABIFY",
                category = "OTRO",
                title = "General ya existente",
                description = "Ya estaba",
                createdAt = 50_000L,
                updatedAt = 50_000L
            )
        )

        val backupRaw = BackupV2.build(
            config = DriverConfig(countryCode = "AR", currencyCode = "ARS"),
            trips = listOf(
                TripRecord(
                    id = 99L,
                    timestamp = 9_000L,
                    platform = "DiDi",
                    grossFare = 6_200.0,
                    offerId = "backup-only-1",
                    state = "FINALIZADO",
                    offerState = "FINALIZADO"
                )
            ),
            dailyShifts = listOf(DailyShiftSummary(dateEpochMillis = 20_000L, totalEarnings = 6_200.0)),
            maintenanceLogs = listOf(MaintenanceLog(timestamp = 20_000L, title = "Alineación")),
            includesTrips = true,
            appVersionName = "1.8.0",
            appVersionCode = 70,
            routePoints = listOf(
                TripRoutePoint(tripId = 99L, lat = -34.700, lng = -58.500, recordedAt = 9_100L)
            ),
            workSessions = listOf(WorkSession(startAt = 8_500L, endAt = 9_500L, platform = "DiDi")),
            tripStateEvents = listOf(
                TripStateEvent(tripId = 99L, fromState = "DETECTADA", toState = "FINALIZADO", changedAt = 9_200L)
            ),
            processedOffers = listOf(
                ProcessedOfferEntity(
                    offerId = "backup-only-1",
                    platform = "didi",
                    detectedAt = 9_000L,
                    tripId = 99L,
                    state = "FINALIZADO"
                )
            ),
            tripIncidents = listOf(
                TripIncident(
                    id = 1L,
                    tripId = 99L,
                    platform = "DIDI",
                    category = "TARIFA",
                    title = "Vinculado del backup",
                    createdAt = 9_300L
                ),
                TripIncident(
                    id = 2L,
                    tripId = 0L,
                    platform = "CABIFY",
                    category = "OTRO",
                    title = "General ya existente",
                    description = "Ya estaba",
                    createdAt = 50_000L
                ),
                TripIncident(
                    id = 3L,
                    tripId = 0L,
                    platform = "UBER",
                    category = "SEGURIDAD",
                    title = "General nuevo v4",
                    description = "Nuevo desde copia",
                    createdAt = 88_000L
                )
            )
        )

        val parsed = BackupV2.parse(backupRaw) as BackupParseResult.Success
        val tripsToRestore = BackupV2.tripsForRestore(parsed.backup, TripRestoreChoice.KEEP)
        assertNull(tripsToRestore)

        val counts = repository.restoreBackupData(
            trips = tripsToRestore,
            shifts = parsed.backup.dailyShifts,
            maintenance = parsed.backup.maintenanceLogs,
            routePoints = parsed.backup.routePoints,
            workSessions = parsed.backup.workSessions,
            stateEvents = parsed.backup.stateEvents,
            processedOffers = parsed.backup.processedOffers,
            tripIncidents = parsed.backup.tripIncidents,
            restoreStateEvents = parsed.backup.includesStateEvents,
            restoreProcessedOffers = parsed.backup.includesProcessedOffers,
            restoreIncidents = parsed.backup.includesIncidents
        )

        assertEquals(1, counts.trips)
        assertEquals(1, counts.routePoints)
        assertEquals(1, counts.stateEvents)
        assertEquals(1, counts.processedOffers)
        assertEquals(1, counts.workSessions)
        assertEquals(3, counts.incidents) // 2 locales + 1 general nuevo; el duplicado no se repite.

        val remainingTrips = repository.getAllTripsList()
        assertEquals(1, remainingTrips.size)
        assertEquals(localTripId, remainingTrips.single().id)
        assertEquals("Uber", remainingTrips.single().platform)

        val remainingPoints = repository.allRoutePoints()
        assertEquals(1, remainingPoints.size)
        assertEquals(localTripId, remainingPoints.single().tripId)
        assertEquals(-34.601, remainingPoints.single().lat, 0.0001)

        val remainingEvents = repository.allStateEventsList()
        assertEquals(1, remainingEvents.size)
        assertEquals(localTripId, remainingEvents.single().tripId)

        val remainingOffers = repository.allProcessedOffersList()
        assertEquals(1, remainingOffers.size)
        assertEquals("keep-local-1", remainingOffers.single().offerId)
        assertEquals(localTripId, remainingOffers.single().tripId)

        val allIncidents = repository.allIncidentsList()
        assertEquals(3, allIncidents.size)
        assertTrue(allIncidents.none { it.title == "Vinculado del backup" })
        assertEquals(1, allIncidents.count { it.title == "General ya existente" })
        val byTitle = allIncidents.associateBy { it.title }
        assertEquals(localTripId, byTitle["Vinculado local"]?.tripId)
        assertEquals(0L, byTitle["General ya existente"]?.tripId)
        assertEquals(0L, byTitle["General nuevo v4"]?.tripId)
    }

    @Test
    fun `borrar viajes sin historial desvincula incidentes sin perder evidencias`() = runBlocking {
        val tripId = repository.saveManualTrip(
            TripRecord(timestamp = 1_000L, platform = "Uber", grossFare = 3_000.0, isManual = true)
        )
        repository.saveIncident(
            TripIncident(tripId = tripId, platform = "UBER", category = "COBRO", title = "Evidencia protegida")
        )

        val counts = repository.restoreBackupData(
            trips = emptyList(),
            shifts = emptyList(),
            maintenance = emptyList(),
            restoreStateEvents = true,
            restoreProcessedOffers = true,
            restoreIncidents = true
        )

        assertEquals(0, counts.trips)
        assertEquals(0, counts.stateEvents)
        assertEquals(0, counts.processedOffers)
        assertEquals(1, counts.incidents)
        assertEquals(0L, repository.allIncidentsList().single().tripId)
    }

    @Test
    fun `si falla la restauracion en transaccion la base de datos queda exactamente intacta`() = runBlocking {
        val tripId = repository.saveDetectedOffer(
            TripRecord(timestamp = 1_000L, platform = "Uber", grossFare = 3_200.0, offerId = "tx-1", state = "DETECTADA", offerState = "DETECTADA")
        )
        repository.saveIncident(
            TripIncident(tripId = tripId, platform = "UBER", category = "TARIFA", title = "Incidente original")
        )
        db.dailyShiftDao().insertDailyShift(DailyShiftSummary(dateEpochMillis = 500L, totalEarnings = 3_200.0))
        db.maintenanceDao().insertLog(MaintenanceLog(timestamp = 600L, title = "Frenos"))

        var thrown: Throwable? = null
        try {
            repository.restoreBackupData(
                trips = listOf(TripRecord(timestamp = 9_000L, platform = "DiDi", grossFare = 1_111.0, isManual = true)),
                shifts = emptyList(),
                maintenance = emptyList(),
                tripIncidents = listOf(
                    // Índice inválido: debe provocar fallo dentro de db.withTransaction y revertir todo.
                    BackupTripIncident(tripIndex = 99, platform = "DIDI", category = "OTRO", title = "Roto", createdAt = 1L)
                ),
                restoreStateEvents = true,
                restoreProcessedOffers = true,
                restoreIncidents = true
            )
        } catch (t: Throwable) {
            thrown = t
        }

        assertTrue("Se esperaba rollback transaccional ante índice inválido", thrown != null)
        assertEquals(1, repository.getAllTripsList().size)
        assertEquals("Uber", repository.getAllTripsList().single().platform)
        assertEquals(1, repository.allStateEventsList().size)
        assertEquals(1, repository.allProcessedOffersList().size)
        assertEquals(1, repository.allIncidentsList().size)
        assertEquals(tripId, repository.allIncidentsList().single().tripId)
        assertEquals(1, db.dailyShiftDao().countAll())
        assertEquals(1, db.maintenanceDao().countAll())
        assertNull(repository.allIncidentsList().firstOrNull { it.title == "Roto" })
    }
}
