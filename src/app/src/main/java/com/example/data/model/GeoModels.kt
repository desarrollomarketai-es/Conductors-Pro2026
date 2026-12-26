package com.example.data.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/**
 * Punto real del recorrido GPS de un viaje (DB v16).
 *
 * Solo se guardan posiciones obtenidas del sistema. `tripId = 0` no es válido:
 * un punto siempre pertenece a un viaje existente. Si el conductor no concede
 * el permiso de ubicación, esta tabla permanece vacía y el mapa muestra
 * únicamente los datos que existan.
 */
@Entity(
    tableName = "trip_route_points",
    indices = [
        Index(
            value = ["tripId", "recordedAt"],
            name = "index_trip_route_points_trip_recorded"
        )
    ]
)
@Serializable
data class TripRoutePoint(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val tripId: Long = 0,
    val lat: Double = 0.0,
    val lng: Double = 0.0,
    val recordedAt: Long = 0L,
    @ColumnInfo(defaultValue = "0")
    val accuracyMeters: Double = 0.0,
    @ColumnInfo(defaultValue = "''")
    val source: String = ""
)

/**
 * Sesión de escaneo registrada (DB v16).
 *
 * No significa que el conductor esté conectado a una plataforma: solo mide el
 * tiempo en que la app estuvo observando ofertas. Es una métrica distinta del
 * tiempo de trabajo (cierres/duraciones de viaje).
 */
@Entity(
    tableName = "work_sessions",
    indices = [
        Index(value = ["startAt"], name = "index_work_sessions_start")
    ]
)
@Serializable
data class WorkSession(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val startAt: Long = 0L,
    @ColumnInfo(defaultValue = "0")
    val endAt: Long = 0L,
    @ColumnInfo(defaultValue = "''")
    val platform: String = "",
    @ColumnInfo(defaultValue = "''")
    val source: String = "",
    @ColumnInfo(defaultValue = "0")
    val autoClosed: Boolean = false
) {
    /** Una sesión sin `endAt` sigue abierta. */
    val isOpen: Boolean get() = endAt <= 0L
}
