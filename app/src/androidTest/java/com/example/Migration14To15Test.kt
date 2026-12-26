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
 * Migración 14→15: repara el histórico inflado por la migración 12→13.
 *
 * - Ofertas nunca aceptadas dejan de figurar como FINALIZADA.
 * - Aceptadas sin finalización confirmada pasan a ACEPTADA + needsReview.
 * - Viajes realmente finalizados y los manuales no se tocan.
 */
@RunWith(AndroidJUnit4::class)
class Migration14To15Test {

    private val testDb = "migration-test-v14-v15"

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory()
    )

    @Test
    fun migrate14To15_repairsNeverAcceptedAndUnconfirmedTrips() {
        helper.createDatabase(testDb, 14).apply {
            insertTrip(this, 1, 1000, "UBER", 4500.0, "MOSTRADA", "FINALIZADA", 0, 0, 0)
            insertTrip(this, 2, 2000, "DIDI", 3200.0, "DETECTADA", "FINALIZADA", 0, 0, 0)
            insertTrip(this, 3, 3000, "CABIFY", 2100.0, "MOSTRADA", "FINALIZADA", 1, 0, 0)
            insertTrip(this, 4, 4000, "UBER", 5000.0, "FINALIZADA", "FINALIZADA", 1, 0, 5000)
            insertTrip(this, 5, 6000, "UBER", 1200.0, "MOSTRADA", "FINALIZADA", 1, 1, 0)
            insertTrip(this, 6, 7000, "DIDI", 1500.0, "RECHAZADA", "FINALIZADA", 0, 0, 0)
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 15, true, AppDatabase.MIGRATION_14_15)

        val cursor = db.query(
            "SELECT id, grossFare, state, needsReview, stateSource, finalizedAt " +
                "FROM trips ORDER BY id ASC"
        )
        val rows = mutableListOf<List<Any>>()
        while (cursor.moveToNext()) {
            rows.add(
                listOf(
                    cursor.getLong(0),
                    cursor.getDouble(1),
                    cursor.getString(2),
                    cursor.getInt(3),
                    cursor.getString(4),
                    cursor.getLong(5)
                )
            )
        }
        cursor.close()

        assertEquals(6, rows.size)
        // Ofertas nunca aceptadas: recuperan su estado real y dejan de contar.
        assertEquals("MOSTRADA", rows[0][2] as String)
        assertEquals(0, rows[0][3] as Int)
        assertEquals(4500.0, rows[0][1] as Double, 0.0)
        assertEquals("DETECTADA", rows[1][2] as String)

        // Aceptada sin finalización confirmada: pasa a revisión.
        assertEquals("ACEPTADA", rows[2][2] as String)
        assertEquals(1, rows[2][3] as Int)

        // Viaje finalizado real y manual: no se tocan.
        assertEquals("FINALIZADA", rows[3][2] as String)
        assertEquals(0, rows[3][3] as Int)
        assertEquals(5000L, rows[3][5] as Long)
        assertEquals("FINALIZADA", rows[4][2] as String)
        assertEquals(0, rows[4][3] as Int)

        // Rechazo: no cuenta como realizado.
        assertEquals("RECHAZADA", rows[5][2] as String)

        // Solo las filas reparadas generan evento de migración.
        val eventCursor = db.query(
            "SELECT tripId, fromState, toState, source FROM trip_state_events ORDER BY tripId ASC"
        )
        val events = mutableListOf<Triple<Long, String, String>>()
        while (eventCursor.moveToNext()) {
            assertEquals("FINALIZADA", eventCursor.getString(1))
            assertEquals("MIGRACION", eventCursor.getString(3))
            events.add(
                Triple(
                    eventCursor.getLong(0),
                    eventCursor.getString(1),
                    eventCursor.getString(2)
                )
            )
        }
        eventCursor.close()

        assertEquals(4, events.size)
        assertEquals(listOf(1L, 2L, 3L, 6L), events.map { it.first })
        assertEquals(
            listOf("MOSTRADA", "DETECTADA", "ACEPTADA", "RECHAZADA"),
            events.map { it.third }
        )
        assertTrue(db.query("SELECT COUNT(*) FROM trips").use { it.moveToFirst() && it.getInt(0) == 6 })
    }

    private fun insertTrip(
        db: SupportSQLiteDatabase,
        id: Long,
        timestamp: Long,
        platform: String,
        grossFare: Double,
        offerState: String,
        state: String,
        wasAccepted: Int,
        isManual: Int,
        finalizedAt: Long
    ) {
        db.execSQL(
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
                ") VALUES (?, ?, ?, ?, 0.0, 0.0, 0.0, '', '', 0.0, 0.0, 0.0, 0.0, 0.0, " +
                "0.0, 0.0, 0.0, 0.0, 'PROFITABLE', ?, '', 0, '', 0.0, -1, 0, '', 0, 0, " +
                "0.0, 0.0, 0.0, 0.0, '', '', ?, '', 0.0, NULL, NULL, ?, '', 0, ?, " +
                "?, 0, ?, 0, 0, 'CENTRO', ?, 0, 0, 0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0, '')",
            arrayOf(
                id, timestamp, platform, grossFare, wasAccepted, offerState,
                isManual, timestamp, state, finalizedAt, timestamp
            )
        )
    }
}
