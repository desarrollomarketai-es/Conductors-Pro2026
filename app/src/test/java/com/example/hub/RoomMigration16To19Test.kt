package com.example.hub

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Verifica las migraciones Room 16 -> 17 -> 18 -> 19 -> 20 sobre SQLite real usando el esquema
 * exportado real `app/schemas/com.example.data.local.AppDatabase/16.json` y validando
 * el resultado con Room (`onValidateSchema`) al abrir `AppDatabase` v20.
 *
 * La migración 16→17 se valida directamente contra la estructura SQL declarada por
 * la entidad Room actual. No se depende de snapshots históricos 17.json/18.json ausentes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RoomMigration16To20Test {

    private fun resolveSchemaFile(version: Int): File {
        val candidates = listOf(
            File("schemas/com.example.data.local.AppDatabase/$version.json"),
            File("app/schemas/com.example.data.local.AppDatabase/$version.json")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("No se encontró $version.json en: ${candidates.joinToString { it.absolutePath }}")
    }

    private fun createExactSchemaFromJson(db: SupportSQLiteDatabase, schemaFile: File) {
        val root = JSONObject(schemaFile.readText(Charsets.UTF_8))
        val database = root.getJSONObject("database")
        val entities = database.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val entity = entities.getJSONObject(i)
            val tableName = entity.getString("tableName")
            db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", tableName))
            val indices = entity.optJSONArray("indices")
            if (indices != null) {
                for (j in 0 until indices.length()) {
                    val index = indices.getJSONObject(j)
                    db.execSQL(index.getString("createSql").replace("\${TABLE_NAME}", tableName))
                }
            }
        }
        val setupQueries = database.optJSONArray("setupQueries")
        if (setupQueries != null) {
            for (i in 0 until setupQueries.length()) {
                db.execSQL(setupQueries.getString(i))
            }
        }
    }

    @Test
    fun migration16To17_createsTripIncidentsMatchingRoomEntitySchema() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val schema16 = resolveSchemaFile(16)
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(null)
                .callback(object : SupportSQLiteOpenHelper.Callback(16) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        createExactSchemaFromJson(db, schema16)
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        val db = helper.writableDatabase
        try {
            AppDatabase.MIGRATION_16_17.migrate(db)

            data class Column(val name: String, val type: String, val notNull: Int, val defaultValue: String?, val pk: Int)
            val columns = mutableListOf<Column>()
            db.query("PRAGMA table_info('trip_incidents')").use { cursor ->
                while (cursor.moveToNext()) {
                    columns += Column(
                        name = cursor.getString(1),
                        type = cursor.getString(2),
                        notNull = cursor.getInt(3),
                        defaultValue = if (cursor.isNull(4)) null else cursor.getString(4),
                        pk = cursor.getInt(5)
                    )
                }
            }

            assertEquals(
                listOf(
                    "id", "tripId", "platform", "category", "title", "description",
                    "photoPathsRaw", "status", "createdAt", "updatedAt", "exportedAt"
                ),
                columns.map { it.name }
            )
            assertTrue(columns.all { it.type == "INTEGER" || it.type == "TEXT" })
            assertTrue(columns.all { it.notNull == 1 })
            assertTrue(columns.all { it.defaultValue == null })
            assertEquals(1, columns.first { it.name == "id" }.pk)
            assertTrue(columns.drop(1).all { it.pk == 0 })

            val actualIndices = mutableSetOf<String>()
            db.query("PRAGMA index_list('trip_incidents')").use { cursor ->
                while (cursor.moveToNext()) actualIndices += cursor.getString(1)
            }
            assertEquals(
                setOf("index_trip_incidents_tripId", "index_trip_incidents_createdAt"),
                actualIndices
            )
        } finally {
            helper.close()
        }
    }

    @Test
    fun fullSchema16MigratedThrough21PassesRoomValidationAndPreservesAcceptanceHistory() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val schema16 = resolveSchemaFile(16)
        val dbFile = File.createTempFile("room-mig-16-20-", ".db", context.cacheDir)
        if (dbFile.exists()) dbFile.delete()

        // 1. Crear BD SQLite real v16 con las 8 tablas e índices exactos de 16.json
        val rawHelper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbFile.absolutePath)
                .callback(object : SupportSQLiteOpenHelper.Callback(16) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        createExactSchemaFromJson(db, schema16)
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        try {
            val db = rawHelper.writableDatabase
            // Sembrar las 6 filas en trips con todos los campos NOT NULL sin default
            val baseCols = "id, timestamp, platform, grossFare, distanceKm, durationMinutes, dynamicBonus, " +
                "origin, destination, fuelCost, maintenanceCost, platformCommission, taxCost, totalCost, " +
                "netProfit, profitPerHour, profitPerKm, profitMarginPercent, decision, wasAccepted, " +
                "rawTextSnippet, isUnsafeZone, unsafeZoneName, passengerRating, passengerTrips, " +
                "passengerVerified, passengerFilterAlert, isWayHome, stopsCount, pickupDistKm, pickupMins, " +
                "tripDistKm, tripMins, state, offerState, stateUpdatedAt, isManual"
            val baseVals = "'UBER', 1000.0, 5.0, 10.0, 0.0, '', '', 0.0, 0.0, 0.0, 0.0, 0.0, " +
                "1000.0, 0.0, 0.0, 0.0, 'PROFITABLE', %d, '', 0, '', 0.0, -1, 0, '', 0, 0, 0.0, 0.0, 0.0, 0.0, " +
                "'%s', '%s', %d, %d"
            db.execSQL("INSERT INTO trips ($baseCols) VALUES (1, 1000, ${baseVals.format(0, "ACEPTADA", "ACEPTADA", 1100, 1)})")
            db.execSQL("INSERT INTO trips ($baseCols) VALUES (2, 2000, ${baseVals.format(0, "EN_VIAJE", "EN_VIAJE", 2100, 0)})")
            db.execSQL("INSERT INTO trips ($baseCols) VALUES (3, 3000, ${baseVals.format(0, "FINALIZADA", "FINALIZADA", 3100, 0)})")
            db.execSQL("INSERT INTO trips ($baseCols) VALUES (4, 4000, ${baseVals.format(1, "NO_ASIGNADO", "NO_ASIGNADO", 4100, 1)})")
            db.execSQL("INSERT INTO trips ($baseCols) VALUES (5, 5000, ${baseVals.format(0, "PERDIDA", "PERDIDA", 5100, 0)})")
            db.execSQL("INSERT INTO trips ($baseCols) VALUES (6, 6000, ${baseVals.format(1, "CANCELADO", "CANCELADO", 6100, 1)})")

            db.execSQL("INSERT INTO processed_offers (offerId, platform, fingerprint, detectedAt, state) VALUES ('off-1', 'UBER', 'fp1', 1000, 'MOSTRADA')")
            db.execSQL("INSERT INTO processed_offers (offerId, platform, fingerprint, detectedAt, state) VALUES ('off-2', 'DIDI', 'fp2', 2000, 'FINALIZADA')")
            db.execSQL("INSERT INTO processed_offers (offerId, platform, fingerprint, detectedAt, state) VALUES ('off-3', 'CABIFY', 'fp3', 3000, 'NO_ASIGNADO')")
            // Caso histórico: pasajero pagó menos que el bruto ofrecido.
            db.execSQL("UPDATE trips SET actualCollectedFare = 400.0 WHERE id = 1")
        } finally {
            rawHelper.close()
        }

        // 2. Abrir con Room real: ejecuta la cadena completa hasta la versión 21.
        val roomDb = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.absolutePath)
            .addMigrations(AppDatabase.MIGRATION_16_17, AppDatabase.MIGRATION_17_18, AppDatabase.MIGRATION_18_19, AppDatabase.MIGRATION_19_20, AppDatabase.MIGRATION_20_21)
            .allowMainThreadQueries()
            .build()
        try {
            val sdb = roomDb.openHelper.writableDatabase

            // Verificar versión final 21
            assertEquals(21, sdb.version)

            // 1) Tabla trip_incidents creada y validada por Room
            sdb.query("SELECT name FROM sqlite_master WHERE type='table' AND name='trip_incidents'").use { cursor ->
                assertTrue("MIGRATION_16_17 debe crear trip_incidents", cursor.moveToFirst())
            }

            // 2) Normalización a los 8 estados canónicos sin pérdida de registros
            val stateById = mutableMapOf<Long, Pair<String, Int>>()
            sdb.query("SELECT id, state, wasAccepted FROM trips ORDER BY id ASC").use { cursor ->
                while (cursor.moveToNext()) {
                    stateById[cursor.getLong(0)] = cursor.getString(1) to cursor.getInt(2)
                }
            }
            assertEquals(6, stateById.size)
            assertEquals("ACTIVO" to 1, stateById[1L])
            assertEquals("EN_CURSO" to 1, stateById[2L])
            assertEquals("FINALIZADO" to 1, stateById[3L])
            assertEquals("NO_ASIGNADA" to 1, stateById[4L]) // conserva wasAccepted histórico
            assertEquals("EXPIRADA" to 0, stateById[5L])
            assertEquals("CANCELADA" to 1, stateById[6L]) // conserva wasAccepted histórico

            // 3) Auditoría registrada en trip_state_events
            sdb.query("SELECT COUNT(*) FROM trip_state_events WHERE source = 'MIGRACION'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(6, cursor.getInt(0))
            }

            // 4) processed_offers normalizada
            val poStates = mutableMapOf<String, String>()
            sdb.query("SELECT offerId, state FROM processed_offers").use { cursor ->
                while (cursor.moveToNext()) {
                    poStates[cursor.getString(0)] = cursor.getString(1)
                }
            }
            assertEquals("DETECTADA", poStates["off-1"])
            assertEquals("FINALIZADO", poStates["off-2"])
            assertEquals("NO_ASIGNADA", poStates["off-3"])

            // 5) La migración 19→20 crea la identidad de la señal fuente sin tocar el historial.
            sdb.query("SELECT name FROM sqlite_master WHERE type='table' AND name='source_signal_presence'").use { cursor ->
                assertTrue("MIGRATION_19_20 debe crear source_signal_presence", cursor.moveToFirst())
            }
            val sourceColumns = mutableListOf<String>()
            sdb.query("PRAGMA table_info('source_signal_presence')").use { cursor ->
                while (cursor.moveToNext()) sourceColumns += cursor.getString(1)
            }
            assertEquals(listOf("platform", "sourceSignalId", "offerId", "active", "updatedAt"), sourceColumns)

            val sourceIndices = mutableSetOf<String>()
            sdb.query("PRAGMA index_list('source_signal_presence')").use { cursor ->
                while (cursor.moveToNext()) sourceIndices += cursor.getString(1)
            }
            assertEquals(setOf("index_source_signal_presence_active", "sqlite_autoindex_source_signal_presence_1"), sourceIndices)

            // Verifica las nuevas columnas sin alterar cobros históricos.
            val compensationColumns = mutableSetOf<String>()
            sdb.query("PRAGMA table_info('trips')").use { cursor ->
                while (cursor.moveToNext()) compensationColumns += cursor.getString(1)
            }
            assertTrue(compensationColumns.contains("platformCompensationReceived"))
            assertTrue(compensationColumns.contains("platformCompensationStatus"))
            sdb.query("SELECT platformCompensationReceived, platformCompensationStatus FROM trips WHERE id = 1").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(0.0, cursor.getDouble(0), 0.0)
                assertEquals("PENDING", cursor.getString(1))
            }

            // Room abrió y validó el esquema v21; identity_hash debe estar presente.
            sdb.query("SELECT identity_hash FROM room_master_table WHERE id = 42").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertTrue(cursor.getString(0).isNotBlank())
            }
        } finally {
            roomDb.close()
            dbFile.delete()
        }
    }
}
