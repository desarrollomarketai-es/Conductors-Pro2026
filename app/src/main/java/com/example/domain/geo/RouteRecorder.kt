package com.example.domain.geo

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import androidx.core.content.ContextCompat

/**
 * Captura optativa de recorridos GPS reales con los proveedores del sistema.
 *
 * - Sin permiso, [start] / [startWithProvider] devuelven `false` y la app sigue
 *   funcionando con los datos que ya tenga. Nunca se inventan coordenadas.
 * - Solo se emiten ubicaciones reales de `GPS_PROVIDER` / `NETWORK_PROVIDER`.
 * - Puede ejecutarse desde `TripLocationTrackingService` (primer plano con
 *   notificación persistente y `foregroundServiceType="location"`).
 */
class RouteRecorder(private val context: Context) {

    private val locationManager: LocationManager? =
        context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    private val lock = Any()
    private var listener: LocationListener? = null

    fun hasPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    fun hasEnabledProvider(): Boolean {
        val manager = locationManager ?: return false
        return runCatching {
            manager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }.getOrDefault(false)
    }

    fun start(onLocation: (lat: Double, lng: Double, accuracy: Float, at: Long) -> Unit): Boolean =
        startWithProvider { lat, lng, accuracy, at, _ ->
            onLocation(lat, lng, accuracy, at)
        }

    fun startWithProvider(
        onLocation: (lat: Double, lng: Double, accuracy: Float, at: Long, provider: String) -> Unit
    ): Boolean = synchronized(lock) {
        if (!hasPermission()) return@synchronized false
        val manager = locationManager ?: return@synchronized false
        stopLocked()

        val callback = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                val isActive = synchronized(lock) { listener === this }
                if (!isActive) return
                // `elapsedRealtimeNanos` puede ser 0 en proveedores simulados; en
                // ese caso se usa la hora del sistema.
                val at = if (location.time > 0L) location.time else System.currentTimeMillis()
                val providerName = location.provider ?: LocationManager.GPS_PROVIDER
                onLocation(
                    location.latitude,
                    location.longitude,
                    if (location.hasAccuracy()) location.accuracy else 0f,
                    at,
                    providerName
                )
            }
        }
        listener = callback

        return@synchronized try {
            val providers = listOf(
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER
            ).filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
            if (providers.isEmpty()) {
                listener = null
                false
            } else {
                var registered = 0
                providers.forEach { provider ->
                    try {
                        manager.requestLocationUpdates(
                            provider,
                            MIN_TIME_MS,
                            MIN_DISTANCE_METERS,
                            callback,
                            Looper.getMainLooper()
                        )
                        registered++
                    } catch (_: SecurityException) {
                        // Este proveedor no está permitido (ej. solo ubicación aproximada).
                    } catch (_: IllegalArgumentException) {
                        // Proveedor no disponible en este dispositivo.
                    }
                }
                if (registered == 0) {
                    listener = null
                    false
                } else {
                    true
                }
            }
        } catch (_: SecurityException) {
            listener = null
            false
        } catch (_: IllegalArgumentException) {
            listener = null
            false
        }
    }

    fun stop() {
        synchronized(lock) {
            stopLocked()
        }
    }

    private fun stopLocked() {
        val manager = locationManager
        val callback = listener
        listener = null
        if (manager == null || callback == null) return
        try {
            manager.removeUpdates(callback)
        } catch (_: SecurityException) {
            // Sin permiso ya no hay updates que quitar.
        } catch (_: IllegalArgumentException) {
            // El proveedor ya no existe.
        }
    }

    companion object {
        /** Cada 5 s o 20 m: suficiente para un recorrido y bajo consumo. */
        private const val MIN_TIME_MS = 5_000L
        private const val MIN_DISTANCE_METERS = 20f
    }
}
