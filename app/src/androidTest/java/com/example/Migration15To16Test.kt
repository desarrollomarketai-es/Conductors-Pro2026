package com.example

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.data.local.AppDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Migración 15→16: solo agrega las tablas de rutas GPS y sesiones de escaneo.
 * No modifica ninguna fila existente del historial ni los eventos de estado.
 */
@RunWith(AndroidJUnit4::class)
class Migration15To16Test {

    private val testDb = "migration-test-v15-v16"

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory()
    )

    @Test
    fun migrate15To16_addsEmptyTablesAndKeepsTrips() {
        helper.createDatabase(testDb, 15).apply {
            execSQL(
                "INSERT INTO trips (" +
                    "id, timestamp, platform, grossFare, distanceKm, durationMinutes, " +
                    "dynamicBonus, origin, destination, fuelCost, maintenanceCost, " +
                    "platformCommission, taxCost, totalCost, netProfit, profitPerHour, " +
                    "profitPerKm, profitMarginPercent, decision, wasAccepted, rawTextSnippet, " +
                    "isUnsafeZone, unsafeZoneName, passengerRating, passengerTrips, " +
                    "passengerVerified, passengerFilterAlert, isWayHome, stopsCount, " +
                    "pickupDistKm, pickupMins, tripDistKm, tripMins, offerId, hubOfferId, " +
                    "offerState, captureMethod, acceptedFare, actualCollectedFare, fareDifference, " +
                    "isManual, manualSource, syncedAt, updatedAt, state, assignedAt, finalizedAt, " +
                    "notAssignedAt, cancelledAt, stateSource, stateUpdatedAt, needsReview, " +
                    "matchedTripId, manualMatchConfirmed, originLat, originLng, destinationLat, " +
                    "destinationLng, driverLat, driverLng, routeRecorded, observations" +
                    ") VALUES (1, 5000, 'UBER', 4500.0, 0.0, 0.0, 0.0, '', '', 0.0, 0.0, " +
                    "0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 'PROFITABLE', 1, '', 0, '', 0.0, -1, " +
                    "0, '', 0, 0, 0.0, 0.0, 0.0, 0.0, '', '', 'EN_VIAJE', '', 0.0, NULL, NULL, " +
                    "0, '', 0, 5000, 'EN_VIAJE', 5000, 0, 0, 0, 'CENTRO', 5000, 0, 0, 0, " +
                    "0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0, '')"
            )
            execSQL(
                "INSERT INTO trip_state_events " +
                    "(tripId, fromState, toState, occurredAt, source, note) " +
                    "VALUES (1, 'ASIGNADA', 'EN_VIAJE', 5000, 'CENTRO', '')"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 16, true, AppDatabase.MIGRATION_15_16)

        assertTrue(tableExists(db, "trip_route_points"))
        assertTrue(tableExists(db, "work_sessions"))
        assertEquals(0, count(db, "trip_route_points"))
        assertEquals(0, count(db, "work_sessions"))
        // El historial preexistente queda intacto.
        assertEquals(1, count(db, "trips"))
        assertEquals(1, count(db, "trip_state_events"))

        db.execSQL(
            "INSERT INTO trip_route_points (tripId, lat, lng, recordedAt, accuracyMeters, source) " +
                "VALUES (1, -34.6, -58.4, 5100, 5.0, 'gps')"
        )
        assertEquals(1, count(db, "trip_route_points"))

        db.execSQL(
            "INSERT INTO work_sessions (startAt, endAt, platform, source, autoClosed) " +
                "VALUES (4000, 0, 'UBER', 'scan', 0)"
        )
        assertEquals(1, count(db, "work_sessions"))
    }

    private fun tableExists(db: SupportSQLiteDatabase, name: String): Boolean =
        db.query(
            "SELECT name FROM sqlite_master WHERE type = 'table' AND name = ?",
            arrayOf(name)
        ).use { it.moveToFirst() }

    private fun count(db: SupportSQLiteDatabase, table: String): Int =
        db.query("SELECT COUNT(*) FROM $table").use { cursor ->
            cursor.moveToFirst()
            cursor.getInt(0)
        }
}
