package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.model.DailyShiftSummary
import com.example.data.model.DriverDocument
import com.example.data.model.MaintenanceLog
import com.example.data.model.ProcessedOfferEntity
import com.example.data.model.SourceSignalEntity
import com.example.data.model.TripIncident
import com.example.data.model.TripRecord
import com.example.data.model.TripRoutePoint
import com.example.data.model.TripStateEvent
import com.example.data.model.WorkSession
import kotlinx.coroutines.flow.Flow

@Dao
interface TripDao {
    @Query("SELECT * FROM trips ORDER BY timestamp DESC")
    fun getAllTrips(): Flow<List<TripRecord>>

    @Query("SELECT * FROM trips ORDER BY timestamp DESC LIMIT 50")
    fun getRecentTrips(): Flow<List<TripRecord>>

    @Query("SELECT * FROM trips WHERE timestamp >= :startOfDay ORDER BY timestamp DESC")
    fun getTripsSince(startOfDay: Long): Flow<List<TripRecord>>

    @Query("SELECT * FROM trips ORDER BY timestamp DESC LIMIT 1")
    suspend fun getLatestTrip(): TripRecord?

    @Query(
        "SELECT * FROM trips WHERE platform = :platform COLLATE NOCASE " +
            "ORDER BY timestamp DESC LIMIT 1"
    )
    suspend fun getLatestTripForPlatform(platform: String): TripRecord?

    @Query("SELECT * FROM trips WHERE offerId = :offerId ORDER BY id DESC LIMIT 1")
    suspend fun getTripByOfferId(offerId: String): TripRecord?

    @Query("SELECT * FROM trips WHERE hubOfferId = :hubOfferId ORDER BY id DESC LIMIT 1")
    suspend fun getTripByHubOfferId(hubOfferId: String): TripRecord?

    @Query("SELECT * FROM trips WHERE id = :id LIMIT 1")
    suspend fun getTripById(id: Long): TripRecord?

    /** Fila del viaje en curso del HUB. */
    @Query("SELECT * FROM trips WHERE state IN ('EN_CURSO','EN_VIAJE') ORDER BY timestamp DESC LIMIT 1")
    suspend fun getActiveTripRow(): TripRecord?

    /** Todos los viajes activos actuales (soporte multi-viaje simultáneo entre plataformas). */
    @Query(
        "SELECT * FROM trips WHERE state IN ('ACTIVO','EN_CURSO','ACTIVA','ACEPTADA','ASIGNADA','EN_VIAJE') " +
            "ORDER BY stateUpdatedAt DESC, timestamp DESC"
    )
    suspend fun getActiveTripRows(): List<TripRecord>

    /**
     * Viaje activo más reciente que todavía no terminó. Se usa cuando la app
     * detecta el fin del viaje en la app nativa y debe cerrar el registro real
     * sin depender de que el conductor lo encuentre en una lista llena de ofertas.
     */
    @Query(
        "SELECT * FROM trips WHERE state IN ('ACTIVO','EN_CURSO','ACTIVA','ACEPTADA','ASIGNADA','EN_VIAJE') " +
            "ORDER BY stateUpdatedAt DESC, timestamp DESC LIMIT 1"
    )
    suspend fun getLatestActiveTripRow(): TripRecord?

    /**
     * Viaje activo más reciente para una plataforma concreta, evitando que una señal de
     * finalización de una app cierre el viaje de otra plataforma distinta.
     */
    @Query(
        "SELECT * FROM trips WHERE state IN ('ACTIVO','EN_CURSO','ACTIVA','ACEPTADA','ASIGNADA','EN_VIAJE') " +
            "AND platform = :platform COLLATE NOCASE " +
            "ORDER BY stateUpdatedAt DESC, timestamp DESC LIMIT 1"
    )
    suspend fun getLatestActiveTripRowForPlatform(platform: String): TripRecord?

    /** Historial del HUB (incluye viajes manuales) para reconstruir el estado en memoria. */
    @Query(
        "SELECT * FROM trips WHERE state IN ('FINALIZADO','FINALIZADA') " +
            "AND (hubOfferId != '' OR offerId != '' OR isManual = 1) " +
            "ORDER BY timestamp DESC LIMIT :limit"
    )
    suspend fun getCompletedTripRows(limit: Int): List<TripRecord>

    @Query("SELECT * FROM trips WHERE timestamp >= :since ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getTripsSinceList(since: Long, limit: Int): List<TripRecord>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrip(trip: TripRecord): Long

    @Delete
    suspend fun deleteTrip(trip: TripRecord)

    @Query("DELETE FROM trips")
    suspend fun clearAllTrips()

    /** IDs de historial escaneado: excluye registros manuales y viajes todavía activos. */
    @Query(
        "SELECT id FROM trips WHERE isManual = 0 " +
            "AND state NOT IN ('DETECTADA','MOSTRADA','PENDIENTE_CONFIRMACION','ACTIVO','EN_CURSO','ACTIVA','ACEPTADA','ASIGNADA','EN_VIAJE')"
    )
    suspend fun getScannedHistoryTripIds(): List<Long>

    @Query("DELETE FROM trips WHERE id IN (:tripIds)")
    suspend fun deleteTripsByIds(tripIds: List<Long>): Int

    /**
     * La retención nunca borra un viaje que todavía está en operación: un viaje
     * activo puede ser más viejo que la ventana configurada y aun así debe
     * poder cerrarse desde el Mini HUB.
     */
    @Query(
        "DELETE FROM trips WHERE timestamp < :cutoffEpoch " +
            "AND state NOT IN ('ACTIVO', 'EN_CURSO', 'ACTIVA', 'ACEPTADA', 'ASIGNADA', 'EN_VIAJE')"
    )
    suspend fun deleteTripsOlderThan(cutoffEpoch: Long): Int

    @Query(
        "SELECT COUNT(*) FROM trips WHERE timestamp < :cutoffEpoch " +
            "AND state NOT IN ('ACTIVO', 'EN_CURSO', 'ACTIVA', 'ACEPTADA', 'ASIGNADA', 'EN_VIAJE')"
    )
    suspend fun countTripsOlderThan(cutoffEpoch: Long): Int

    /** IDs que la retención puede borrar; excluye viajes activos. */
    @Query(
        "SELECT id FROM trips WHERE timestamp < :cutoffEpoch " +
            "AND state NOT IN ('ACTIVO', 'EN_CURSO', 'ACTIVA', 'ACEPTADA', 'ASIGNADA', 'EN_VIAJE')"
    )
    suspend fun getTripIdsOlderThan(cutoffEpoch: Long): List<Long>

    /** Marca que el viaje ya tiene al menos un punto GPS real. */
    @Query("UPDATE trips SET routeRecorded = 1 WHERE id = :id")
    suspend fun markRouteRecorded(id: Long): Int

    @Query(
        "UPDATE trips SET originLat = :originLat, originLng = :originLng, " +
            "destinationLat = :destinationLat, destinationLng = :destinationLng, " +
            "updatedAt = :updatedAt WHERE id = :id"
    )
    suspend fun updateCoordinates(
        id: Long,
        originLat: Double,
        originLng: Double,
        destinationLat: Double,
        destinationLng: Double,
        updatedAt: Long
    ): Int

    @Query("SELECT * FROM trips ORDER BY timestamp ASC")
    suspend fun getAllTripsList(): List<TripRecord>

    @Query("SELECT COUNT(*) FROM trips")
    suspend fun countAllTrips(): Int

    /**
     * Paginación estable para el historial: `timestamp` puede repetirse, por lo que
     * `id` actúa como clave de desempate y evita duplicados u omisiones entre páginas.
     */
    @Query("SELECT * FROM trips ORDER BY timestamp DESC, id DESC LIMIT :limit OFFSET :offset")
    suspend fun getTripsPage(limit: Int, offset: Int): List<TripRecord>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrips(trips: List<TripRecord>)

    /** Inserción por lote que devuelve los IDs nuevos, en el mismo orden. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTripsReturningIds(trips: List<TripRecord>): List<Long>

    /** Filas que requieren revisión del conductor (aceptadas sin resolución). */
    @Query("SELECT * FROM trips WHERE needsReview = 1 ORDER BY timestamp DESC")
    fun getTripsNeedingReview(): Flow<List<TripRecord>>
}

@Dao
interface TripStateEventDao {
    @Insert
    suspend fun insert(event: TripStateEvent): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(events: List<TripStateEvent>)

    @Query(
        "SELECT * FROM trip_state_events WHERE tripId = :tripId " +
            "ORDER BY changedAt ASC, id ASC"
    )
    fun getForTrip(tripId: Long): Flow<List<TripStateEvent>>

    @Query(
        "SELECT * FROM trip_state_events WHERE tripId = :tripId " +
            "ORDER BY changedAt ASC, id ASC"
    )
    suspend fun getForTripList(tripId: Long): List<TripStateEvent>

    @Query("SELECT * FROM trip_state_events ORDER BY tripId ASC, changedAt ASC, id ASC")
    suspend fun getAllList(): List<TripStateEvent>

    @Query("SELECT COUNT(*) FROM trip_state_events")
    suspend fun countAll(): Int

    @Query("DELETE FROM trip_state_events WHERE tripId = :tripId")
    suspend fun deleteForTrip(tripId: Long): Int

    @Query("DELETE FROM trip_state_events WHERE tripId IN (:tripIds)")
    suspend fun deleteForTrips(tripIds: List<Long>): Int

    @Query("DELETE FROM trip_state_events")
    suspend fun clearAll(): Int
}

/**
 * Puntos GPS reales por viaje (DB v16). Solo lectura/escritura local: no se
 * envían a ningún servidor.
 */
@Dao
interface TripRoutePointDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(point: TripRoutePoint): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(points: List<TripRoutePoint>)

    @Query(
        "SELECT * FROM trip_route_points WHERE tripId = :tripId " +
            "ORDER BY recordedAt ASC, id ASC"
    )
    fun getForTrip(tripId: Long): Flow<List<TripRoutePoint>>

    @Query(
        "SELECT * FROM trip_route_points WHERE tripId = :tripId " +
            "ORDER BY recordedAt ASC, id ASC"
    )
    suspend fun getForTripList(tripId: Long): List<TripRoutePoint>

    @Query(
        "SELECT * FROM trip_route_points WHERE tripId IN (:tripIds) " +
            "ORDER BY tripId ASC, recordedAt ASC, id ASC"
    )
    suspend fun getForTrips(tripIds: List<Long>): List<TripRoutePoint>

    @Query("SELECT COUNT(*) FROM trip_route_points WHERE tripId = :tripId")
    suspend fun countForTrip(tripId: Long): Int

    @Query(
        "SELECT * FROM trip_route_points WHERE tripId = :tripId " +
            "ORDER BY recordedAt DESC, id DESC LIMIT 1"
    )
    suspend fun getLatestForTrip(tripId: Long): TripRoutePoint?

    @Query("SELECT COUNT(*) FROM trip_route_points")
    suspend fun countAll(): Int

    @Query("DELETE FROM trip_route_points WHERE tripId = :tripId")
    suspend fun deleteForTrip(tripId: Long): Int

    @Query("DELETE FROM trip_route_points WHERE tripId IN (:tripIds)")
    suspend fun deleteForTrips(tripIds: List<Long>): Int

    /** Limpieza defensiva: puntos cuyo viaje ya no existe. */
    @Query("DELETE FROM trip_route_points WHERE tripId NOT IN (SELECT id FROM trips)")
    suspend fun deleteOrphans(): Int

    @Query("SELECT * FROM trip_route_points ORDER BY tripId ASC, recordedAt ASC, id ASC")
    fun getAllFlow(): Flow<List<TripRoutePoint>>

    @Query("SELECT * FROM trip_route_points ORDER BY tripId ASC, recordedAt ASC, id ASC")
    suspend fun getAllList(): List<TripRoutePoint>

    @Query("DELETE FROM trip_route_points")
    suspend fun clearAll(): Int
}

/**
 * Sesiones de escaneo (DB v16). Sirven para medir "tiempo conectado" de la app,
 * que es distinto del tiempo de trabajo y del tiempo conectado a una plataforma.
 */
@Dao
interface WorkSessionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(session: WorkSession): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(sessions: List<WorkSession>)

    @Update
    suspend fun update(session: WorkSession)

    @Query("SELECT * FROM work_sessions ORDER BY startAt DESC")
    fun getAll(): Flow<List<WorkSession>>

    @Query("SELECT * FROM work_sessions ORDER BY startAt ASC")
    suspend fun getAllList(): List<WorkSession>

    @Query("SELECT * FROM work_sessions WHERE endAt <= 0 ORDER BY startAt DESC LIMIT 1")
    suspend fun getOpenSession(): WorkSession?

    @Query("SELECT * FROM work_sessions WHERE endAt <= 0 ORDER BY startAt ASC")
    suspend fun getOpenSessions(): List<WorkSession>

    @Query("SELECT COUNT(*) FROM work_sessions")
    suspend fun countAll(): Int

    @Query("DELETE FROM work_sessions")
    suspend fun clearAll(): Int

    /** Cierra una sesión abierta sin necesitar leerla antes. */
    @Query("UPDATE work_sessions SET endAt = :endAt, autoClosed = :autoClosed WHERE id = :id")
    suspend fun closeSession(id: Long, endAt: Long, autoClosed: Boolean): Int

    /**
     * Cierra sesiones que quedaron abiertas por un cierre abrupto del proceso.
     * Solo toca sesiones viejas: una grabación en curso no se interrumpe.
     */
    @Query(
        "UPDATE work_sessions SET endAt = :endAt, autoClosed = 1 " +
            "WHERE endAt <= 0 AND startAt < :before"
    )
    suspend fun closeStaleSessions(before: Long, endAt: Long): Int

    /** Retención: solo sesiones cerradas y viejas; nunca la sesión abierta. */
    @Query("DELETE FROM work_sessions WHERE endAt > 0 AND endAt < :cutoffEpoch")
    suspend fun deleteClosedSessionsBefore(cutoffEpoch: Long): Int
}

@Dao
interface MaintenanceDao {
    @Query("SELECT * FROM maintenance_logs ORDER BY timestamp DESC")
    fun getAllLogs(): Flow<List<MaintenanceLog>>

    @Query("SELECT * FROM maintenance_logs ORDER BY timestamp ASC")
    suspend fun getAllLogsList(): List<MaintenanceLog>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: MaintenanceLog): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLogs(logs: List<MaintenanceLog>)

    @Update
    suspend fun updateLog(log: MaintenanceLog)

    @Delete
    suspend fun deleteLog(log: MaintenanceLog)

    @Query("DELETE FROM maintenance_logs")
    suspend fun clearAllLogs()

    @Query("SELECT COUNT(*) FROM maintenance_logs")
    suspend fun countAll(): Int
}

@Dao
interface DocumentDao {
    @Query("SELECT * FROM documents ORDER BY expiryDateEpoch ASC")
    fun getAllDocuments(): Flow<List<DriverDocument>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDocument(doc: DriverDocument): Long

    @Update
    suspend fun updateDocument(doc: DriverDocument)

    @Delete
    suspend fun deleteDocument(doc: DriverDocument)
}

@Dao
interface DailyShiftDao {
    @Query("SELECT * FROM daily_shifts ORDER BY dateEpochMillis DESC")
    fun getAllDailyShifts(): Flow<List<DailyShiftSummary>>

    @Query("SELECT * FROM daily_shifts WHERE dateEpochMillis >= :startEpoch AND dateEpochMillis <= :endEpoch ORDER BY dateEpochMillis DESC")
    fun getDailyShiftsBetween(startEpoch: Long, endEpoch: Long): Flow<List<DailyShiftSummary>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDailyShift(shift: DailyShiftSummary): Long

    @Update
    suspend fun updateDailyShift(shift: DailyShiftSummary)

    @Delete
    suspend fun deleteDailyShift(shift: DailyShiftSummary)

    @Query("SELECT * FROM daily_shifts ORDER BY dateEpochMillis ASC")
    suspend fun getAllDailyShiftsList(): List<DailyShiftSummary>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDailyShifts(shifts: List<DailyShiftSummary>)

    @Query("DELETE FROM daily_shifts")
    suspend fun clearAllDailyShifts()

    @Query("SELECT COUNT(*) FROM daily_shifts")
    suspend fun countAll(): Int
}

@Dao
interface ProcessedOfferDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(record: ProcessedOfferEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(records: List<ProcessedOfferEntity>)

    @Query("SELECT * FROM processed_offers ORDER BY detectedAt ASC, id ASC")
    suspend fun getAllList(): List<ProcessedOfferEntity>

    @Query("SELECT COUNT(*) FROM processed_offers")
    suspend fun countAll(): Int

    @Query("SELECT * FROM processed_offers WHERE offerId = :offerId LIMIT 1")
    suspend fun findByOfferId(offerId: String): ProcessedOfferEntity?

    /**
     * Actualiza el estado de una oferta ya registrada. A diferencia del `insert`
     * con `IGNORE`, este `UPDATE` mantiene sincronizadas las dos tablas cuando la
     * oferta pasa a aceptada, rechazada o finalizada.
     */
    @Query(
        "UPDATE processed_offers SET state = :state, " +
            "acceptedAt = CASE WHEN :acceptedAt IS NOT NULL THEN :acceptedAt ELSE acceptedAt END " +
            "WHERE offerId = :offerId"
    )
    suspend fun updateStateByOfferId(offerId: String, state: String, acceptedAt: Long?): Int

    @Query(
        "SELECT * FROM processed_offers " +
            "WHERE platform = :platform AND fingerprint = :fingerprint " +
            "AND detectedAt >= :since ORDER BY detectedAt DESC LIMIT 1"
    )
    suspend fun findRecentByFingerprint(
        platform: String,
        fingerprint: String,
        since: Long
    ): ProcessedOfferEntity?

    /**
     * Retención de deduplicación: no elimina la huella de una oferta vinculada
     * a un viaje que sigue activo. Un viaje puede durar más que la ventana de
     * historial configurada; perder esta fila rompería la reconciliación del HUB.
     */
    @Query(
        "DELETE FROM processed_offers WHERE detectedAt < :cutoffEpoch " +
            "AND (tripId <= 0 OR tripId NOT IN (" +
            "SELECT id FROM trips WHERE state IN " +
            "('ACTIVO','EN_CURSO','ACTIVA','ACEPTADA','ASIGNADA','EN_VIAJE')))"
    )
    suspend fun deleteOlderThan(cutoffEpoch: Long): Int

    @Query("DELETE FROM processed_offers WHERE tripId IN (:tripIds)")
    suspend fun deleteForTrips(tripIds: List<Long>): Int

    @Query("DELETE FROM processed_offers")
    suspend fun clearAll(): Int
}

@Dao
interface SourceSignalDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfMissing(signal: SourceSignalEntity): Long

    @Query("UPDATE source_signal_presence SET offerId = :offerId, active = 1, updatedAt = :observedAt WHERE platform = :platform AND sourceSignalId = :sourceSignalId AND updatedAt <= :observedAt")
    suspend fun reactivateIfNotNewer(
        platform: String,
        sourceSignalId: String,
        offerId: String,
        observedAt: Long
    ): Int

    @Transaction
    suspend fun upsertActive(signal: SourceSignalEntity) {
        insertIfMissing(signal)
        reactivateIfNotNewer(
            signal.platform,
            signal.sourceSignalId,
            signal.offerId,
            signal.updatedAt
        )
    }

    @Query("SELECT * FROM source_signal_presence WHERE active = 1")
    suspend fun getActiveSignals(): List<SourceSignalEntity>

    @Query("SELECT * FROM source_signal_presence WHERE platform = :platform AND sourceSignalId = :sourceSignalId LIMIT 1")
    suspend fun find(platform: String, sourceSignalId: String): SourceSignalEntity?

    @Query("UPDATE source_signal_presence SET active = 0, updatedAt = :observedAt WHERE platform = :platform AND sourceSignalId = :sourceSignalId AND updatedAt <= :observedAt")
    suspend fun updateInactive(
        platform: String,
        sourceSignalId: String,
        observedAt: Long
    ): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertInactive(signal: SourceSignalEntity): Long

    @Transaction
    suspend fun markInactive(platform: String, sourceSignalId: String, observedAt: Long): Int {
        val existing = find(platform, sourceSignalId)
        if (existing == null) {
            return if (insertInactive(
                SourceSignalEntity(
                    platform = platform,
                    sourceSignalId = sourceSignalId,
                    offerId = "",
                    active = false,
                    updatedAt = observedAt
                )
            ) != -1L) 1 else 0
        }
        return updateInactive(platform, sourceSignalId, observedAt)
    }
}

@Dao
interface TripIncidentDao {
    @Query("SELECT * FROM trip_incidents ORDER BY createdAt DESC, id DESC")
    fun getAllFlow(): Flow<List<TripIncident>>

    @Query("SELECT * FROM trip_incidents WHERE tripId = :tripId ORDER BY createdAt DESC, id DESC")
    fun getForTripFlow(tripId: Long): Flow<List<TripIncident>>

    @Query("SELECT * FROM trip_incidents ORDER BY createdAt DESC, id DESC")
    suspend fun getAllList(): List<TripIncident>

    @Query("SELECT COUNT(*) FROM trip_incidents")
    suspend fun countAll(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(incident: TripIncident): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(incidents: List<TripIncident>)

    @Update
    suspend fun update(incident: TripIncident)

    @Delete
    suspend fun delete(incident: TripIncident)

    @Query("UPDATE trip_incidents SET tripId = 0 WHERE tripId = :tripId")
    suspend fun clearTripReference(tripId: Long): Int

    @Query("UPDATE trip_incidents SET tripId = 0 WHERE tripId > 0")
    suspend fun clearLinkedTripReferences(): Int

    @Query("DELETE FROM trip_incidents")
    suspend fun clearAll(): Int
}

@Database(
    entities = [
        TripRecord::class,
        MaintenanceLog::class,
        DriverDocument::class,
        DailyShiftSummary::class,
        ProcessedOfferEntity::class,
        TripStateEvent::class,
        TripRoutePoint::class,
        WorkSession::class,
        TripIncident::class,
        SourceSignalEntity::class
    ],
    version = 21,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun tripDao(): TripDao
    abstract fun maintenanceDao(): MaintenanceDao
    abstract fun documentDao(): DocumentDao
    abstract fun dailyShiftDao(): DailyShiftDao
    abstract fun processedOfferDao(): ProcessedOfferDao
    abstract fun tripStateEventDao(): TripStateEventDao
    abstract fun tripRoutePointDao(): TripRoutePointDao
    abstract fun workSessionDao(): WorkSessionDao
    abstract fun tripIncidentDao(): TripIncidentDao
    abstract fun sourceSignalDao(): SourceSignalDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Version 1 to 2 migration
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try {
                    db.execSQL("ALTER TABLE trips ADD COLUMN isUnsafeZone INTEGER NOT NULL DEFAULT 0")
                } catch (_: Exception) {}
                try {
                    db.execSQL("ALTER TABLE trips ADD COLUMN unsafeZoneName TEXT NOT NULL DEFAULT ''")
                } catch (_: Exception) {}
            }
        }

        private val MIGRATION_1_3 = object : Migration(1, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try {
                    db.execSQL("ALTER TABLE trips ADD COLUMN isUnsafeZone INTEGER NOT NULL DEFAULT 0")
                } catch (_: Exception) {}
                try {
                    db.execSQL("ALTER TABLE trips ADD COLUMN unsafeZoneName TEXT NOT NULL DEFAULT ''")
                } catch (_: Exception) {}
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS daily_shifts (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        dateEpochMillis INTEGER NOT NULL,
                        dateFormatted TEXT NOT NULL,
                        uberEarnings REAL NOT NULL,
                        uberKm REAL NOT NULL,
                        uberTrips INTEGER NOT NULL,
                        didiEarnings REAL NOT NULL,
                        didiKm REAL NOT NULL,
                        didiTrips INTEGER NOT NULL,
                        cabifyEarnings REAL NOT NULL,
                        cabifyKm REAL NOT NULL,
                        cabifyTrips INTEGER NOT NULL,
                        indriveEarnings REAL NOT NULL,
                        indriveKm REAL NOT NULL,
                        indriveTrips INTEGER NOT NULL,
                        otherEarnings REAL NOT NULL,
                        otherKm REAL NOT NULL,
                        otherTrips INTEGER NOT NULL,
                        totalEarnings REAL NOT NULL,
                        totalKm REAL NOT NULL,
                        totalTrips INTEGER NOT NULL,
                        fuelExpense REAL NOT NULL,
                        hoursWorked REAL NOT NULL,
                        notes TEXT NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try {
                    db.execSQL("ALTER TABLE daily_shifts ADD COLUMN vehicleTotalKm REAL NOT NULL DEFAULT 0.0")
                } catch (_: Exception) {}
                try {
                    db.execSQL("ALTER TABLE daily_shifts ADD COLUMN deadKm REAL NOT NULL DEFAULT 0.0")
                } catch (_: Exception) {}
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try {
                    db.execSQL("ALTER TABLE trips ADD COLUMN passengerRating REAL NOT NULL DEFAULT 0.0")
                } catch (_: Exception) {}
                try {
                    db.execSQL("ALTER TABLE trips ADD COLUMN passengerTrips INTEGER NOT NULL DEFAULT -1")
                } catch (_: Exception) {}
                try {
                    db.execSQL("ALTER TABLE trips ADD COLUMN passengerVerified INTEGER NOT NULL DEFAULT 0")
                } catch (_: Exception) {}
                try {
                    db.execSQL("ALTER TABLE trips ADD COLUMN passengerFilterAlert TEXT NOT NULL DEFAULT ''")
                } catch (_: Exception) {}
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try {
                    db.execSQL("ALTER TABLE trips ADD COLUMN isWayHome INTEGER NOT NULL DEFAULT 0")
                } catch (_: Exception) {}
            }
        }

        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try {
                    db.execSQL("ALTER TABLE trips ADD COLUMN stopsCount INTEGER NOT NULL DEFAULT 0")
                } catch (_: Exception) {}
            }
        }

        // MIGRATION 8→9: agrega bonusEarnings a daily_shifts
        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try {
                    db.execSQL("ALTER TABLE daily_shifts ADD COLUMN bonusEarnings REAL NOT NULL DEFAULT 0.0")
                } catch (_: Exception) {}
            }
        }

        // MIGRATION 8→10: migración directa de versión 8 a versión 10
        private val MIGRATION_8_10 = object : Migration(8, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try { db.execSQL("ALTER TABLE daily_shifts ADD COLUMN bonusEarnings REAL NOT NULL DEFAULT 0.0") } catch (_: Exception) {}
                try { db.execSQL("ALTER TABLE trips ADD COLUMN pickupDistKm REAL NOT NULL DEFAULT 0.0") } catch (_: Exception) {}
                try { db.execSQL("ALTER TABLE trips ADD COLUMN pickupMins REAL NOT NULL DEFAULT 0.0") } catch (_: Exception) {}
                try { db.execSQL("ALTER TABLE trips ADD COLUMN tripDistKm REAL NOT NULL DEFAULT 0.0") } catch (_: Exception) {}
                try { db.execSQL("ALTER TABLE trips ADD COLUMN tripMins REAL NOT NULL DEFAULT 0.0") } catch (_: Exception) {}
            }
        }

        // MIGRATION 9→10: agrega los campos de desglose Uber (pickup y trip) a trips
        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try { db.execSQL("ALTER TABLE trips ADD COLUMN pickupDistKm REAL NOT NULL DEFAULT 0.0") } catch (_: Exception) {}
                try { db.execSQL("ALTER TABLE trips ADD COLUMN pickupMins REAL NOT NULL DEFAULT 0.0") } catch (_: Exception) {}
                try { db.execSQL("ALTER TABLE trips ADD COLUMN tripDistKm REAL NOT NULL DEFAULT 0.0") } catch (_: Exception) {}
                try { db.execSQL("ALTER TABLE trips ADD COLUMN tripMins REAL NOT NULL DEFAULT 0.0") } catch (_: Exception) {}
            }
        }

        // MIGRATION 10→11: modelo unificado de viaje (preparación del HUB) + índices de consulta.
        // Solo columnas aditivas: no se renombra ni se elimina nada existente.
        private val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE trips ADD COLUMN offerId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE trips ADD COLUMN hubOfferId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE trips ADD COLUMN offerState TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE trips ADD COLUMN captureMethod TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE trips ADD COLUMN acceptedFare REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE trips ADD COLUMN actualCollectedFare REAL")
                db.execSQL("ALTER TABLE trips ADD COLUMN fareDifference REAL")
                db.execSQL("ALTER TABLE trips ADD COLUMN isManual INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE trips ADD COLUMN manualSource TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE trips ADD COLUMN syncedAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE trips ADD COLUMN updatedAt INTEGER NOT NULL DEFAULT 0")

                db.execSQL("CREATE INDEX IF NOT EXISTS index_trips_timestamp ON trips(timestamp)")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_trips_platform_timestamp " +
                        "ON trips(platform, timestamp)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_daily_shifts_dateEpochMillis " +
                        "ON daily_shifts(dateEpochMillis)"
                )
            }
        }

        // MIGRATION 11→12: tabla interna de idempotencia/deduplicación de ofertas.
        // Solo crea una tabla nueva; no toca las tablas existentes.
        private val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS processed_offers (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        offerId TEXT,
                        platform TEXT NOT NULL,
                        fingerprint TEXT NOT NULL,
                        detectedAt INTEGER NOT NULL,
                        acceptedAt INTEGER,
                        tripId INTEGER,
                        state TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_processed_offers_offerId " +
                        "ON processed_offers(offerId)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_processed_offers_lookup " +
                        "ON processed_offers(platform, fingerprint, detectedAt)"
                )
            }
        }

        internal val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE trips ADD COLUMN state TEXT NOT NULL DEFAULT 'FINALIZADA'")
                db.execSQL(
                    "UPDATE trips SET state = offerState " +
                        "WHERE offerState IN ('EN_VIAJE', 'PENDIENTE_CONFIRMACION', 'CANCELADA')"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS idx_single_active_trip " +
                        "ON trips(state) WHERE state = 'EN_VIAJE'"
                )
            }
        }

        /**
         * MIGRATION 13→14: ciclo de vida explícito + historial de estados.
         *
         * Solo columnas y tablas nuevas. No borra ni renombra nada. El backfill
         * reconstruye el estado *actual* de cada fila y deja un evento marcado
         * como MIGRACION: no inventa transiciones que no ocurrieron.
         */
        internal val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE trips ADD COLUMN assignedAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE trips ADD COLUMN finalizedAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE trips ADD COLUMN notAssignedAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE trips ADD COLUMN cancelledAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE trips ADD COLUMN stateSource TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE trips ADD COLUMN stateUpdatedAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE trips ADD COLUMN needsReview INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE trips ADD COLUMN matchedTripId INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE trips ADD COLUMN manualMatchConfirmed INTEGER NOT NULL DEFAULT 0")

                db.execSQL("ALTER TABLE trips ADD COLUMN originLat REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE trips ADD COLUMN originLng REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE trips ADD COLUMN destinationLat REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE trips ADD COLUMN destinationLng REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE trips ADD COLUMN driverLat REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE trips ADD COLUMN driverLng REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE trips ADD COLUMN routeRecorded INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE trips ADD COLUMN observations TEXT NOT NULL DEFAULT ''")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS trip_state_events (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        tripId INTEGER NOT NULL,
                        fromState TEXT NOT NULL,
                        toState TEXT NOT NULL,
                        changedAt INTEGER NOT NULL,
                        source TEXT NOT NULL,
                        actor TEXT NOT NULL,
                        isManual INTEGER NOT NULL,
                        note TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_trip_state_events_trip " +
                        "ON trip_state_events(tripId, changedAt)"
                )

                // El índice parcial de v13 no forma parte del esquema declarado
                // por la entidad (Room no soporta índices parciales), por lo que
                // se retira al consolidar v14: evita un fallo de validación en
                // aperturas posteriores. La regla de un solo viaje activo se
                // mantiene en el repositorio/estado.
                db.execSQL("DROP INDEX IF EXISTS idx_single_active_trip")

                // 7 filas aceptadas que nunca avanzaron: aceptada pendiente de
                // asignación. Se marcan para revisión y dejan de contar como
                // realizadas hasta que el conductor confirme.
                db.execSQL(
                    "UPDATE trips SET state = 'ACEPTADA', needsReview = 1 " +
                        "WHERE wasAccepted = 1 " +
                        "AND state NOT IN ('EN_VIAJE', 'FINALIZADA', 'CANCELADA', 'NO_ASIGNADA')"
                )
                // Rechazos que quedaron en otro estado.
                db.execSQL(
                    "UPDATE trips SET state = 'RECHAZADA' " +
                        "WHERE offerState = 'RECHAZADA' AND state != 'RECHAZADA'"
                )
                // Marca temporal del último estado conocido.
                db.execSQL(
                    "UPDATE trips SET stateUpdatedAt = " +
                        "CASE WHEN updatedAt > 0 THEN updatedAt ELSE timestamp END " +
                        "WHERE stateUpdatedAt = 0"
                )
                db.execSQL(
                    "UPDATE trips SET stateSource = 'MIGRACION' WHERE stateSource = ''"
                )
                // Un evento inicial por fila: reconstruye el estado actual, no
                // una transición histórica inventada.
                db.execSQL(
                    "INSERT INTO trip_state_events " +
                        "(tripId, fromState, toState, changedAt, source, actor, isManual, note) " +
                        "SELECT id, '', state, " +
                        "CASE WHEN stateUpdatedAt > 0 THEN stateUpdatedAt ELSE timestamp END, " +
                        "'MIGRACION', 'SYSTEM', wasAccepted, 'Backfill de migracion 13->14' " +
                        "FROM trips"
                )
            }
        }

        /**
         * MIGRATION 14→15: reparación del histórico inflado por la migración 12→13.
         *
         * En v12 no existía `state`; al migrar a v13 toda fila que no fuera
         * EN_VIAJE/PENDIENTE/CANCELADA quedó con el default `FINALIZADA`. Eso
         * incluyó ofertas que el conductor nunca aceptó (MOSTRADA/DETECTADA/...)
         * y aceptadas que nunca se finalizaron: las estadísticas las contaban
         * como viajes realizados.
         *
         * - Oferta nunca aceptada: recupera su estado real de oferta (deja de
         *   contar como FINALIZADA).
         * - Aceptada sin finalización confirmada: pasa a ACEPTADA + needsReview
         *   para que el conductor la revise, sin inventar un cobro.
         * - Viaje realmente finalizado (offerState FINALIZADA) y los manuales no
         *   se tocan.
         */
        internal val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val repairable =
                    "isManual = 0 AND state = 'FINALIZADA' AND (" +
                        "(wasAccepted = 0 AND offerState IN (" +
                        "'DETECTADA','MOSTRADA','EXPIRADA','NO_TOMADA','DESAPARECIDA'," +
                        "'NO_ASIGNADA','RECHAZADA')) " +
                        "OR (wasAccepted = 1 AND offerState IN (" +
                        "'DETECTADA','MOSTRADA','ACEPTADA','ASIGNADA','NO_ASIGNADA'," +
                        "'NO_TOMADA','EXPIRADA','DESAPARECIDA'))" +
                        ")"
                val repairedState =
                    "CASE WHEN wasAccepted = 1 THEN 'ACEPTADA' " +
                        "WHEN offerState = 'RECHAZADA' THEN 'RECHAZADA' " +
                        "ELSE offerState END"

                db.execSQL(
                    "INSERT INTO trip_state_events " +
                        "(tripId, fromState, toState, changedAt, source, actor, isManual, note) " +
                        "SELECT id, state, $repairedState, " +
                        "CASE WHEN stateUpdatedAt > 0 THEN stateUpdatedAt ELSE timestamp END, " +
                        "'MIGRACION', 'SYSTEM', isManual, " +
                        "CASE WHEN wasAccepted = 1 " +
                        "THEN 'Reparacion 14->15: aceptada sin finalizacion confirmada' " +
                        "ELSE 'Reparacion 14->15: oferta no aceptada' END " +
                        "FROM trips WHERE $repairable"
                )
                db.execSQL(
                    "UPDATE trips SET state = $repairedState, " +
                        "needsReview = CASE WHEN wasAccepted = 1 THEN 1 ELSE needsReview END, " +
                        "stateSource = 'MIGRACION', " +
                        "stateUpdatedAt = CASE WHEN stateUpdatedAt > 0 THEN stateUpdatedAt ELSE timestamp END, " +
                        "updatedAt = CASE WHEN updatedAt > 0 THEN updatedAt ELSE timestamp END " +
                        "WHERE $repairable"
                )
            }
        }

        /**
         * MIGRATION 15→16: datos geográficos y sesiones de escaneo.
         *
         * Solo agrega tablas nuevas. No toca ni reinterpreta ninguna fila
         * existente: la 1.7.2 y su reparación 14→15 quedan intactas.
         */
        internal val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS trip_route_points (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        tripId INTEGER NOT NULL,
                        lat REAL NOT NULL,
                        lng REAL NOT NULL,
                        recordedAt INTEGER NOT NULL,
                        accuracyMeters REAL NOT NULL DEFAULT 0,
                        source TEXT NOT NULL DEFAULT ''
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_trip_route_points_trip_recorded " +
                        "ON trip_route_points(tripId, recordedAt)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS work_sessions (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        startAt INTEGER NOT NULL,
                        endAt INTEGER NOT NULL DEFAULT 0,
                        platform TEXT NOT NULL DEFAULT '',
                        source TEXT NOT NULL DEFAULT '',
                        autoClosed INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_work_sessions_start " +
                        "ON work_sessions(startAt)"
                )
            }
        }

        internal val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS trip_incidents (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        tripId INTEGER NOT NULL,
                        platform TEXT NOT NULL,
                        category TEXT NOT NULL,
                        title TEXT NOT NULL,
                        description TEXT NOT NULL,
                        photoPathsRaw TEXT NOT NULL,
                        status TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        exportedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_trip_incidents_tripId " +
                        "ON trip_incidents(tripId)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_trip_incidents_createdAt " +
                        "ON trip_incidents(createdAt)"
                )
            }
        }

        /**
         * MIGRATION 17→18 (Etapa 1): unifica los estados heredados en el modelo
         * canónico de 8 estados:
         * - MOSTRADA, PENDIENTE_CONFIRMACION → DETECTADA
         * - NO_TOMADA, DESAPARECIDA, PERDIDA → EXPIRADA
         * - ACEPTADA, ASIGNADA, ACTIVA → ACTIVO
         * - EN_VIAJE → EN_CURSO
         * - FINALIZADA → FINALIZADO
         * - NO_ASIGNADO → NO_ASIGNADA
         * Mantiene diferenciados RECHAZADA, EXPIRADA, CANCELADA y NO_ASIGNADA
         * y registra trazabilidad en `trip_state_events`.
         */
        internal val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val mappedStateExpr = """
                    CASE UPPER(TRIM(state))
                        WHEN 'MOSTRADA' THEN 'DETECTADA'
                        WHEN 'PENDIENTE_CONFIRMACION' THEN 'DETECTADA'
                        WHEN 'NO_TOMADA' THEN 'EXPIRADA'
                        WHEN 'DESAPARECIDA' THEN 'EXPIRADA'
                        WHEN 'PERDIDA' THEN 'EXPIRADA'
                        WHEN 'ACEPTADA' THEN 'ACTIVO'
                        WHEN 'ASIGNADA' THEN 'ACTIVO'
                        WHEN 'ACTIVA' THEN 'ACTIVO'
                        WHEN 'EN_VIAJE' THEN 'EN_CURSO'
                        WHEN 'FINALIZADA' THEN 'FINALIZADO'
                        WHEN 'NO_ASIGNADO' THEN 'NO_ASIGNADA'
                        WHEN 'CANCELADO' THEN 'CANCELADA'
                        ELSE UPPER(TRIM(state))
                    END
                """.trimIndent()

                val mappedOfferStateExpr = """
                    CASE UPPER(TRIM(offerState))
                        WHEN 'MOSTRADA' THEN 'DETECTADA'
                        WHEN 'PENDIENTE_CONFIRMACION' THEN 'DETECTADA'
                        WHEN 'NO_TOMADA' THEN 'EXPIRADA'
                        WHEN 'DESAPARECIDA' THEN 'EXPIRADA'
                        WHEN 'PERDIDA' THEN 'EXPIRADA'
                        WHEN 'ACEPTADA' THEN 'ACTIVO'
                        WHEN 'ASIGNADA' THEN 'ACTIVO'
                        WHEN 'ACTIVA' THEN 'ACTIVO'
                        WHEN 'EN_VIAJE' THEN 'EN_CURSO'
                        WHEN 'FINALIZADA' THEN 'FINALIZADO'
                        WHEN 'NO_ASIGNADO' THEN 'NO_ASIGNADA'
                        WHEN 'CANCELADO' THEN 'CANCELADA'
                        WHEN '' THEN ''
                        ELSE UPPER(TRIM(offerState))
                    END
                """.trimIndent()

                db.execSQL(
                    """
                    INSERT INTO trip_state_events
                        (tripId, fromState, toState, changedAt, source, actor, isManual, note)
                    SELECT id, state, $mappedStateExpr,
                        CASE WHEN stateUpdatedAt > 0 THEN stateUpdatedAt ELSE timestamp END,
                        'MIGRACION', 'SYSTEM', isManual,
                        'Normalización 17->18: modelo de 8 estados'
                    FROM trips
                    WHERE UPPER(TRIM(state)) IN (
                        'MOSTRADA','PENDIENTE_CONFIRMACION','NO_TOMADA','DESAPARECIDA',
                        'PERDIDA','ACEPTADA','ASIGNADA','ACTIVA','EN_VIAJE',
                        'FINALIZADA','NO_ASIGNADO','CANCELADO'
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    UPDATE trips SET
                        state = $mappedStateExpr,
                        offerState = $mappedOfferStateExpr,
                        wasAccepted = CASE
                            WHEN wasAccepted = 1 OR $mappedStateExpr IN ('ACTIVO','EN_CURSO','FINALIZADO') THEN 1
                            ELSE 0
                        END
                    WHERE UPPER(TRIM(state)) IN (
                        'MOSTRADA','PENDIENTE_CONFIRMACION','NO_TOMADA','DESAPARECIDA',
                        'PERDIDA','ACEPTADA','ASIGNADA','ACTIVA','EN_VIAJE',
                        'FINALIZADA','NO_ASIGNADO','CANCELADO'
                    )
                    OR UPPER(TRIM(offerState)) IN (
                        'MOSTRADA','PENDIENTE_CONFIRMACION','NO_TOMADA','DESAPARECIDA',
                        'PERDIDA','ACEPTADA','ASIGNADA','ACTIVA','EN_VIAJE',
                        'FINALIZADA','NO_ASIGNADO','CANCELADO'
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    UPDATE processed_offers SET state = CASE UPPER(TRIM(state))
                        WHEN 'MOSTRADA' THEN 'DETECTADA'
                        WHEN 'PENDIENTE_CONFIRMACION' THEN 'DETECTADA'
                        WHEN 'NO_TOMADA' THEN 'EXPIRADA'
                        WHEN 'DESAPARECIDA' THEN 'EXPIRADA'
                        WHEN 'PERDIDA' THEN 'EXPIRADA'
                        WHEN 'ACEPTADA' THEN 'ACTIVO'
                        WHEN 'ASIGNADA' THEN 'ACTIVO'
                        WHEN 'ACTIVA' THEN 'ACTIVO'
                        WHEN 'EN_VIAJE' THEN 'EN_CURSO'
                        WHEN 'FINALIZADA' THEN 'FINALIZADO'
                        WHEN 'NO_ASIGNADO' THEN 'NO_ASIGNADA'
                        WHEN 'CANCELADO' THEN 'CANCELADA'
                        ELSE UPPER(TRIM(state))
                    END
                    WHERE UPPER(TRIM(state)) IN (
                        'MOSTRADA','PENDIENTE_CONFIRMACION','NO_TOMADA','DESAPARECIDA',
                        'PERDIDA','ACEPTADA','ASIGNADA','ACTIVA','EN_VIAJE',
                        'FINALIZADA','NO_ASIGNADO','CANCELADO'
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * MIGRATION 18→19: repara la marca histórica de aceptación.
         * Conserva cualquier aceptación demostrable por el estado, acceptedFare,
         * assignedAt o los eventos/ProcessedOfferEntity asociados. No inventa
         * aceptaciones para ofertas meramente detectadas/rechazadas.
         */
        internal val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    UPDATE trips SET wasAccepted = 1
                    WHERE wasAccepted = 1
                       OR UPPER(TRIM(state)) IN ('ACTIVO','EN_CURSO','FINALIZADO','ACEPTADA','ASIGNADA','ACTIVA','EN_VIAJE','FINALIZADA')
                       OR UPPER(TRIM(offerState)) IN ('ACTIVO','EN_CURSO','FINALIZADO','ACEPTADA','ASIGNADA','ACTIVA','EN_VIAJE','FINALIZADA')
                       OR acceptedFare > 0
                       OR assignedAt > 0
                       OR EXISTS (
                           SELECT 1 FROM trip_state_events e
                           WHERE e.tripId = trips.id
                             AND UPPER(TRIM(e.toState)) IN ('ACTIVO','EN_CURSO','FINALIZADO','ACEPTADA','ASIGNADA','ACTIVA','EN_VIAJE','FINALIZADA')
                       )
                       OR EXISTS (
                           SELECT 1 FROM processed_offers p
                           WHERE p.tripId = trips.id AND p.acceptedAt IS NOT NULL
                       )
                    """.trimIndent()
                )
            }
        }

        internal val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS source_signal_presence (
                        platform TEXT NOT NULL,
                        sourceSignalId TEXT NOT NULL,
                        offerId TEXT NOT NULL,
                        active INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        PRIMARY KEY(platform, sourceSignalId)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_source_signal_presence_active " +
                        "ON source_signal_presence(active)"
                )
            }
        }

        internal val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE trips ADD COLUMN platformCompensationReceived REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE trips ADD COLUMN platformCompensationStatus TEXT NOT NULL DEFAULT 'NONE'")
                // Cobros históricos menores al bruto quedan pendientes de revisión,
                // nunca se interpretan como una deuda confirmada.
                db.execSQL("""
                    UPDATE trips
                    SET platformCompensationStatus = 'PENDING'
                    WHERE actualCollectedFare IS NOT NULL
                      AND actualCollectedFare < grossFare
                      AND grossFare > 0
                """.trimIndent())
            }
        }

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "calculadora_conductor.db"
                )
                    .addMigrations(
                        MIGRATION_1_2, MIGRATION_2_3, MIGRATION_1_3,
                        MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6,
                        MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9,
                        MIGRATION_8_10, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13
                        , MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17, MIGRATION_17_18, MIGRATION_18_19, MIGRATION_19_20, MIGRATION_20_21
                    )
                    // Sin fallback destructivo: una migración faltante debe fallar de forma
                    // explícita antes que borrar los datos del conductor.
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
