package com.example

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.data.local.AppDatabase
import com.example.data.model.TripRecord
import com.example.data.model.TripRoutePoint
import com.example.data.model.WorkSession
import com.example.data.repository.TripRepository
import com.example.domain.BackupParseResult
import com.example.domain.BackupV2
import com.example.domain.ParsedBackup
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Restauración v3: los puntos GPS viajan con índice de viaje y se remapean a
 * los ids nuevos. Las sesiones de escaneo se reemplazan completas.
 */
@RunWith(AndroidJUnit4::class)
class BackupRestoreRemapTest {

    private lateinit var db: AppDatabase
    private lateinit var repository: TripRepository

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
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
    fun restoreRemapsRoutePointsToNewTripIds() = runBlocking {
        val firstId = repository.saveManualTrip(trip(timestamp = 1_000L, platform = "Uber"))
        val secondId = repository.saveManualTrip(trip(timestamp = 2_000L, platform = "DiDi"))
        repository.saveRoutePoints(
            listOf(
                TripRoutePoint(tripId = firstId, lat = -34.1, lng = -58.1, recordedAt = 1_100L),
                TripRoutePoint(tripId = secondId, lat = -34.2, lng = -58.2, recordedAt = 2_100L)
            )
        )
        repository.saveWorkSession(
            WorkSession(startAt = 500L, endAt = 1_500L, platform = "Uber", source = "scan")
        )

        val raw = BackupV2.build(
            config = com.example.data.model.DriverConfig(countryCode = "AR", currencyCode = "ARS"),
            trips = repository.getAllTripsList(),
            dailyShifts = emptyList(),
            maintenanceLogs = emptyList(),
            includesTrips = true,
            appVersionName = "1.8.0",
            appVersionCode = 70,
            routePoints = repository.allRoutePoints(),
            workSessions = repository.allWorkSessions()
        )
        val parsed = BackupV2.parse(raw)
        assertTrue(parsed is BackupParseResult.Success)
        val backup: ParsedBackup = (parsed as BackupParseResult.Success).backup
        assertEquals(2, backup.routePoints.size)
        assertEquals(1, backup.workSessions.size)

        val counts = repository.restoreBackupData(
            trips = backup.trips,
            shifts = backup.dailyShifts,
            maintenance = backup.maintenanceLogs,
            routePoints = backup.routePoints,
            workSessions = backup.workSessions
        )

        assertEquals(2, counts.trips)
        assertEquals(2, counts.routePoints)
        assertEquals(1, counts.workSessions)

        val restored = repository.getAllTripsList().sortedBy { it.timestamp }
        assertEquals(2, restored.size)
        assertNotEquals(firstId, restored[0].id)
        assertNotEquals(secondId, restored[1].id)

        // Cada punto quedó en el viaje correcto (por timestamp del viaje).
        val firstPoints = repository.routePointsForTrip(restored[0].id)
        val secondPoints = repository.routePointsForTrip(restored[1].id)
        assertEquals(1_100L, firstPoints.single().recordedAt)
        assertEquals(2_100L, secondPoints.single().recordedAt)

        assertEquals(1, repository.allWorkSessions().size)
    }

    @Test
    fun keepTripsKeepsExistingRoutePointsAndReplacesSessions() = runBlocking {
        val tripId = repository.saveManualTrip(trip(timestamp = 1_000L, platform = "Uber"))
        repository.saveRoutePoints(
            listOf(TripRoutePoint(tripId = tripId, lat = -34.1, lng = -58.1, recordedAt = 1_100L))
        )
        repository.saveWorkSession(WorkSession(startAt = 100L, endAt = 200L, platform = "Uber"))

        val counts = repository.restoreBackupData(
            trips = null,
            shifts = emptyList(),
            maintenance = emptyList(),
            routePoints = emptyList(),
            workSessions = emptyList()
        )

        assertEquals(1, counts.trips)
        assertEquals(1, counts.routePoints)
        assertEquals(0, counts.workSessions)
        assertEquals(1, repository.routePointsForTrip(tripId).size)
    }

    private fun trip(timestamp: Long, platform: String) = TripRecord(
        timestamp = timestamp,
        platform = platform,
        grossFare = 1_000.0,
        isManual = true,
        manualSource = "TEST"
    )
}
