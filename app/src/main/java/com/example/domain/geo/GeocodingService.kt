package com.example.domain.geo

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Servicio desacoplado de geocodificación y búsqueda de direcciones.
 *
 * Permite resolver direcciones y coordenadas sin atar la aplicación
 * a un único proveedor de pago.
 */
interface GeocodingService {
    suspend fun reverseGeocode(lat: Double, lng: Double): String?
    suspend fun geocode(address: String): GeoPoint?
}

/**
 * Implementación basada en el Geocoder oficial de la plataforma Android.
 *
 * En dispositivos comerciales (incluyendo Xiaomi / Redmi con Google Play Services),
 * utiliza los servidores geográficos de alta precisión de forma nativa y sin costo
 * ni consumo de cuotas de APIs externas.
 */
class AndroidPlatformGeocoder(
    private val context: Context,
    private val locale: Locale = Locale.getDefault()
) : GeocodingService {

    override suspend fun reverseGeocode(lat: Double, lng: Double): String? = withContext(Dispatchers.IO) {
        if (!GeoProjection.isValidCoordinate(lat, lng)) return@withContext null
        if (!Geocoder.isPresent()) return@withContext null

        try {
            val geocoder = Geocoder(context, locale)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine { continuation ->
                    geocoder.getFromLocation(lat, lng, 1, object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) {
                            val addr = addresses.firstOrNull()
                            val formatted = addr?.let { formatAddress(it) }
                            continuation.resume(formatted)
                        }

                        override fun onError(errorMessage: String?) {
                            continuation.resume(null)
                        }
                    })
                }
            } else {
                @Suppress("DEPRECATION")
                val addresses = geocoder.getFromLocation(lat, lng, 1)
                addresses?.firstOrNull()?.let { formatAddress(it) }
            }
        } catch (e: Exception) {
            null
        }
    }

    override suspend fun geocode(address: String): GeoPoint? = withContext(Dispatchers.IO) {
        val query = address.trim()
        if (query.isBlank()) return@withContext null
        if (!Geocoder.isPresent()) return@withContext null

        try {
            val geocoder = Geocoder(context, locale)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine { continuation ->
                    geocoder.getFromLocationName(query, 1, object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) {
                            val addr = addresses.firstOrNull()
                            val point = addr?.let {
                                if (GeoProjection.isValidCoordinate(it.latitude, it.longitude)) {
                                    GeoPoint(it.latitude, it.longitude)
                                } else null
                            }
                            continuation.resume(point)
                        }

                        override fun onError(errorMessage: String?) {
                            continuation.resume(null)
                        }
                    })
                }
            } else {
                @Suppress("DEPRECATION")
                val addresses = geocoder.getFromLocationName(query, 1)
                val addr = addresses?.firstOrNull()
                addr?.let {
                    if (GeoProjection.isValidCoordinate(it.latitude, it.longitude)) {
                        GeoPoint(it.latitude, it.longitude)
                    } else null
                }
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun formatAddress(address: Address): String {
        val thoroughfare = address.thoroughfare // Calle
        val subThoroughfare = address.subThoroughfare // Altura
        val subLocality = address.subLocality ?: address.locality // Barrio o ciudad
        return when {
            !thoroughfare.isNullOrBlank() && !subThoroughfare.isNullOrBlank() -> "$thoroughfare $subThoroughfare, $subLocality"
            !thoroughfare.isNullOrBlank() -> "$thoroughfare, $subLocality"
            !address.getAddressLine(0).isNullOrBlank() -> address.getAddressLine(0)
            else -> subLocality ?: "${address.latitude}, ${address.longitude}"
        }
    }
}
