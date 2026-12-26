package com.example

import android.database.sqlite.SQLiteConstraintException
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.data.local.AppDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Migration12To13Test {

    private val testDb = "migration-test-v12-v13"

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory()
    )

    @Test
    fun migrate12To13_preservesTripsStatesAndEnforcesSingleActiveTrip() {
        helper.createDatabase(testDb, 12).apply {
            insertTrip(this, 1, 1000, "UBER", 4500.0, "EN_VIAJE", 0)
            insertTrip(this, 2, 2000, "DIDI", 3200.0, "PENDIENTE_CONFIRMACION", 0)
            insertTrip(this, 3, 3000, "CABIFY", 2100.0, "CANCELADA", 0)
            insertTrip(this, 4, 4000, "UBER", 5000.0, "MOSTRADA", 0)
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 13, true, AppDatabase.MIGRATION_12_13)

        val cursor = db.query("SELECT id, grossFare, state FROM trips ORDER BY id ASC")
        val results = mutableListOf<Triple<Long, Double, String>>()
        while (cursor.moveToNext()) {
            results.add(Triple(cursor.getLong(0), cursor.getDouble(1), cursor.getString(2)))
        }
        cursor.close()

        assertEquals(4, results.size)
        assertEquals(Triple(1L, 4500.0, "EN_VIAJE"), results[0])
        assertEquals(Triple(2L, 3200.0, "PENDIENTE_CONFIRMACION"), results[1])
        assertEquals(Triple(3L, 2100.0, "CANCELADA"), results[2])
        assertEquals(Triple(4L, 5000.0, "FINALIZADA"), results[3])

        val idxCursor = db.query(
            "SELECT name FROM sqlite_master WHERE type='index' AND name='idx_single_active_trip'"
        )
        assertTrue(idxCursor.moveToFirst())
        idxCursor.close()

        try {
            db.execSQL(
                "INSERT INTO trips (id, timestamp, platform, grossFare, state) " +
                    "VALUES (5, 5000, 'DIDI', 6000.0, 'EN_VIAJE')"
            )
            fail("Se esperaba SQLiteConstraintException al insertar segundo viaje EN_VIAJE")
        } catch (_: SQLiteConstraintException) {
            // Esperado: índice único parcial impide dos viajes EN_VIAJE
        }
        db.close()
    }

    private fun insertTrip(
        db: androidx.sqlite.db.SupportSQLiteDatabase,
        id: Long,
        timestamp: Long,
        platform: String,
        grossFare: Double,
        offerState: String,
        wasAccepted: Int
    ) {
        db.execSQL(
            "INSERT INTO trips (" +
                "id, timestamp, platform, grossFare, distanceKm, durationMinutes, " +
                "dynamicBonus, origin, destination, fuelCost, maintenanceCost, " +
                "platformCommission, taxCost, totalCost, netProfit, profitPerHour, " +
                "profitPerKm, profitMarginPercent, decision, wasAccepted, rawTextSnippet, " +
                "isUnsafeZone, unsafeZoneName, passengerRating, passengerTrips, " +
                "passengerVerified, passengerFilterAlert, isWayHome, stopsCount, " +
                "pickupDistKm, pickupMins, tripDistKm, tripMins, offerState" +
                ") VALUES (?, ?, ?, ?, 0.0, 0.0, 0.0, '', '', 0.0, 0.0, 0.0, 0.0, " +
                "0.0, 0.0, 0.0, 0.0, 0.0, 'PROFITABLE', ?, '', 0, '', 0.0, -1, 0, '', " +
                "0, 0, 0.0, 0.0, 0.0, 0.0, ?)",
            arrayOf(id, timestamp, platform, grossFare, wasAccepted, offerState)
        )
    }
}
