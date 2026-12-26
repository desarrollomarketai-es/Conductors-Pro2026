package com.example

import androidx.room.testing.MigrationTestHelper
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
 * Migración 13→14: aditiva, sin pérdida y sin inventar transiciones.
 *
 * Reconstruye el caso real auditado: ofertas mostradas, 7 aceptadas que nunca
 * avanzaron, rechazos y viajes activos. Cada fila recibe un evento inicial de
 * migración con su estado actual.
 */
@RunWith(AndroidJUnit4::class)
class Migration13To14Test {

    private val testDb = "migration-test-v13-v14"

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory()
    )

    @Test
    fun migrate13To14_preservesRowsAndBackfillsCurrentState() {
        helper.createDatabase(testDb, 13).apply {
            // Oferta mostrada sin aceptar (mayoría del histórico real).
            insertTrip(this, 1, 1000, "UBER", 4500.0, "MOSTRADA", "MOSTRADA", 0)
            // Aceptada que nunca avanzó: se reclasifica y queda en revisión.
            insertTrip(this, 2, 2000, "DIDI", 3200.0, "ACEPTADA", "MOSTRADA", 1)
            // Rechazada.
            insertTrip(this, 3, 3000, "CABIFY", 2100.0, "RECHAZADA", "RECHAZADA", 0)
            // Viaje activo.
            insertTrip(this, 4, 4000, "UBER", 5000.0, "EN_VIAJE", "EN_VIAJE", 1)
            // Finalizado real.
            insertTrip(this, 5, 5000, "INDRIVE", 2600.0, "FINALIZADA", "FINALIZADA", 1)
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 14, true, AppDatabase.MIGRATION_13_14)

        val cursor = db.query(
            "SELECT id, grossFare, state, needsReview, stateSource, stateUpdatedAt " +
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

        assertEquals(5, rows.size)
        assertEquals(4500.0, rows[0][1] as Double, 0.0)
        assertEquals("MOSTRADA", rows[0][2] as String)
        assertEquals(0, rows[0][3] as Int)
        assertEquals("MIGRACION", rows[0][4] as String)

        // La aceptada sin asignación deja de contar como realizada.
        assertEquals("ACEPTADA", rows[1][2] as String)
        assertEquals(1, rows[1][3] as Int)

        assertEquals("RECHAZADA", rows[2][2] as String)
        assertEquals("EN_VIAJE", rows[3][2] as String)
        assertEquals("FINALIZADA", rows[4][2] as String)
        assertEquals(0, rows[4][3] as Int)

        // Un evento inicial por fila, con el estado actual (no inventado).
        val countCursor = db.query("SELECT COUNT(*) FROM trip_state_events")
        assertTrue(countCursor.moveToFirst())
        assertEquals(5, countCursor.getInt(0))
        countCursor.close()

        val eventCursor = db.query(
            "SELECT fromState, toState, source FROM trip_state_events ORDER BY tripId ASC"
        )
        val toStates = mutableListOf<String>()
        while (eventCursor.moveToNext()) {
            assertEquals("", eventCursor.getString(0))
            assertEquals("MIGRACION", eventCursor.getString(2))
            toStates.add(eventCursor.getString(1))
        }
        eventCursor.close()
        assertEquals(
            listOf("MOSTRADA", "ACEPTADA", "RECHAZADA", "EN_VIAJE", "FINALIZADA"),
            toStates
        )
    }

    private fun insertTrip(
        db: androidx.sqlite.db.SupportSQLiteDatabase,
        id: Long,
        timestamp: Long,
        platform: String,
        grossFare: Double,
        offerState: String,
        state: String,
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
                "pickupDistKm, pickupMins, tripDistKm, tripMins, offerState, state" +
                ") VALUES (?, ?, ?, ?, 0.0, 0.0, 0.0, '', '', 0.0, 0.0, 0.0, 0.0, " +
                "0.0, 0.0, 0.0, 0.0, 0.0, 'PROFITABLE', ?, '', 0, '', 0.0, -1, 0, '', " +
                "0, 0, 0.0, 0.0, 0.0, 0.0, ?, ?)",
            arrayOf(id, timestamp, platform, grossFare, wasAccepted, offerState, state)
        )
    }
}
