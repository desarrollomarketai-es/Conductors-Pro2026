package com.example.domain.geo

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.core.content.ContextCompat

data class RealDriverFix(
    val lat: Double,
    val lng: Double,
    val accuracyMeters: Float,
    val timestamp: Long,
    val provider: String
)

/**
 * Opción de ciudad/zona para centrado manual del mapa cuando no hay señal GPS
 * o el permiso de ubicación no fue concedido. Solo mueve la cámara del mapa:
 * nunca genera pines, rutas ni puntos de demanda falsos.
 */
data class ManualZoneOption(
    val code: String,
    val label: String,
    val country: String,
    val lat: Double,
    val lng: Double,
    val defaultZoom: Double = 12.2
)

object ManualZoneCatalog {
    val zones: List<ManualZoneOption> = listOf(
        ManualZoneOption("AR_CABA", "Buenos Aires (CABA)", "AR", -34.6037, -58.3816, 12.3),
        ManualZoneOption("AR_GBA_NORTE", "GBA Norte (Vicente López / San Isidro)", "AR", -34.5078, -58.5082, 12.0),
        ManualZoneOption("AR_GBA_OESTE", "GBA Oeste (Morón / Ramos Mejía)", "AR", -34.6494, -58.5906, 12.0),
        ManualZoneOption("AR_GBA_SUR", "GBA Sur (Avellaneda / Quilmes / Lomas)", "AR", -34.7203, -58.3292, 11.8),
        ManualZoneOption("AR_LA_PLATA", "La Plata", "AR", -34.9214, -57.9544, 12.4),
        ManualZoneOption("AR_CORDOBA", "Córdoba Capital", "AR", -31.4201, -64.1888, 12.3),
        ManualZoneOption("AR_ROSARIO", "Rosario", "AR", -32.9442, -60.6505, 12.4),
        ManualZoneOption("AR_MENDOZA", "Mendoza", "AR", -32.8895, -68.8458, 12.4),
        ManualZoneOption("AR_MDP", "Mar del Plata", "AR", -38.0055, -57.5426, 12.3),
        ManualZoneOption("AR_TUCUMAN", "San Miguel de Tucumán", "AR", -26.8083, -65.2176, 12.4),
        ManualZoneOption("AR_SALTA", "Salta", "AR", -24.7821, -65.4232, 12.4),
        ManualZoneOption("AR_NEUQUEN", "Neuquén", "AR", -38.9516, -68.0591, 12.3),
        ManualZoneOption("UY_MVD", "Montevideo", "UY", -34.9011, -56.1645, 12.3),
        ManualZoneOption("CL_SCL", "Santiago de Chile", "CL", -33.4489, -70.6693, 12.1),
        ManualZoneOption("CO_BOG", "Bogotá", "CO", 4.7110, -74.0721, 12.0),
        ManualZoneOption("MX_CDMX", "Ciudad de México", "MX", 19.4326, -99.1332, 11.8),
        ManualZoneOption("PE_LIM", "Lima", "PE", -12.0464, -77.0428, 12.0),
        ManualZoneOption("ES_MAD", "Madrid", "ES", 40.4168, -3.7038, 12.2)
    )

    fun findByCode(code: String?): ManualZoneOption? {
        if (code.isNullOrBlank()) return null
        return zones.firstOrNull { it.code.equals(code.trim(), ignoreCase = true) }
    }

    fun defaultForCountry(countryCode: String?): ManualZoneOption {
        val cc = countryCode.orEmpty().trim().uppercase()
        return zones.firstOrNull { it.country == cc } ?: zones.first()
    }
}

object GeoLocationHelper {

    fun hasLocationPermission(context: Context): Boolean {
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

    fun isAnyLocationProviderEnabled(context: Context): Boolean {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
        return runCatching {
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }.getOrDefault(false)
    }

    /**
     * Lee únicamente la última ubicación real del sistema si hay permiso concedido.
     * Devuelve `null` si no hay permiso o no existe fix válido (nunca inventa coords).
     */
    fun getRealDriverLocation(context: Context): RealDriverFix? {
        if (!hasLocationPermission(context)) return null
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val gps: Location? = runCatching { lm.getLastKnownLocation(LocationManager.GPS_PROVIDER) }.getOrNull()
        val net: Location? = runCatching { lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) }.getOrNull()
        val passive: Location? = runCatching { lm.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER) }.getOrNull()

        val candidates = listOfNotNull(gps, net, passive)
            .filter { GeoProjection.isValidCoordinate(it.latitude, it.longitude) }
            .sortedByDescending { it.time }

        val best = candidates.firstOrNull() ?: return null
        return RealDriverFix(
            lat = best.latitude,
            lng = best.longitude,
            accuracyMeters = best.accuracy,
            timestamp = best.time,
            provider = best.provider ?: "gps"
        )
    }
}
