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
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Verifica las migraciones Room 16 -> 17 -> 18 -> 19 sobre SQLite real usando el esquema
 * exportado real `app/schemas/com.example.data.local.AppDatabase/16.json` y validando
 * el resultado con Room (`onValidateSchema`) al abrir `AppDatabase` v19.
 *
 * PENDIENTE DOCUMENTADO — `17.json`:
 * `app/schemas/com.example.data.local.AppDatabase/17.json` NO existe en el proyecto
 * ni hay historial `.git` para recuperar el commit histórico de `version = 17`.
 * Además, `MIGRATION_16_17` declara cláusulas SQL `DEFAULT` en las 10 columnas no-PK
 * de `trip_incidents`, mientras que la entidad `TripIncident` actual (`18.json`) omite
 * `@ColumnInfo(defaultValue = ...)`. Por ello no se genera ni reconstruye manualmente
 * un `17.json` sintético; debe recuperarse del commit/exportación real de v17 si se
 * desea habilitar `MigrationTestHelper` partiendo desde v17.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RoomMigration16To19Test {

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
    fun migration16To17_matchesTripIncidentsStructureWhenSchema18IsAvailable() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val schema16 = resolveSchemaFile(16)
        val schema18Candidates = listOf(
            File("schemas/com.example.data.local.AppDatabase/18.json"),
            File("app/schemas/com.example.data.local.AppDatabase/18.json")
        )
        val schema18 = schema18Candidates.firstOrNull { it.exists() }
        assumeTrue("18.json no está versionado; se omite la comparación exacta de trip_incidents", schema18 != null)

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

            val root18 = JSONObject(requireNotNull(schema18).readText(Charsets.UTF_8))
            val entities18 = root18.getJSONObject("database").getJSONArray("entities")
            var tripIncidents18: JSONObject? = null
            for (i in 0 until entities18.length()) {
                val e = entities18.getJSONObject(i)
                if (e.getString("tableName") == "trip_incidents") {
                    tripIncidents18 = e
                    break
                }
            }
            requireNotNull(tripIncidents18) { "trip_incidents debe existir en 18.json" }

            // Comparar columnas reales creadas por MIGRATION_16_17 vs 18.json
            data class ColInfo(val name: String, val type: String, val notNull: Int, val dflt: String?, val pk: Int)
            val actualCols = mutableListOf<ColInfo>()
            db.query("PRAGMA table_info('trip_incidents')").use { c ->
                while (c.moveToNext()) {
                    actualCols += ColInfo(
                        name = c.getString(1),
                        type = c.getString(2),
                        notNull = c.getInt(3),
                        dflt = if (c.isNull(4)) null else c.getString(4),
                        pk = c.getInt(5)
                    )
                }
            }

            val fields18 = tripIncidents18.getJSONArray("fields")
            assertEquals(fields18.length(), actualCols.size)

            val columnsWithSqlDefaultOnly = mutableListOf<String>()
            for (i in 0 until fields18.length()) {
                val f = fields18.getJSONObject(i)
                val col = actualCols[i]
                assertEquals(f.getString("columnName"), col.name)
                assertEquals(f.getString("affinity"), col.type)
                assertEquals(if (f.getBoolean("notNull")) 1 else 0, col.notNull)
                assertEquals(if (col.name == "id") 1 else 0, col.pk)
                val dflt18 = if (f.has("defaultValue")) f.getString("defaultValue") else null
                if (col.dflt != dflt18) {
                    columnsWithSqlDefaultOnly += col.name
                }
            }

            // Documentar y confirmar la diferencia exacta de DEFAULT entre MIGRATION_16_17 y 18.json
            assertEquals(
                listOf(
                    "tripId", "platform", "category", "title", "description",
                    "photoPathsRaw", "status", "createdAt", "updatedAt", "exportedAt"
                ),
                columnsWithSqlDefaultOnly
            )

            // Comparar índices
            val actualIndices = mutableSetOf<String>()
            db.query("PRAGMA index_list('trip_incidents')").use { c ->
                while (c.moveToNext()) {
                    actualIndices += c.getString(1)
                }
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
    fun fullSchema16MigratedThrough19PassesRoomValidationAndPreservesAcceptanceHistory() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val schema16 = resolveSchemaFile(16)
        val dbFile = File.createTempFile("room-mig-16-18-", ".db", context.cacheDir)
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
        } finally {
            rawHelper.close()
        }

        // 2. Abrir con Room real: ejecuta MIGRATION_16_17 -> MIGRATION_17_18 -> MIGRATION_18_19.
        val roomDb = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.absolutePath)
            .addMigrations(AppDatabase.MIGRATION_16_17, AppDatabase.MIGRATION_17_18, AppDatabase.MIGRATION_18_19)
            .allowMainThreadQueries()
            .build()
        try {
            val sdb = roomDb.openHelper.writableDatabase

            // Verificar versión final 19
            assertEquals(19, sdb.version)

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

            // 5) room_master_table conserva el identityHash de entidades (18→19 no altera tablas)
            sdb.query("SELECT identity_hash FROM room_master_table WHERE id = 42").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("687109fa2e700678e46edd63cb47ef77", cursor.getString(0))
            }
        } finally {
            roomDb.close()
            dbFile.delete()
        }
    }
}
