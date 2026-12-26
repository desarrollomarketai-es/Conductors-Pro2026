package com.example.domain

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import com.example.data.local.AppDatabase
import com.example.data.local.PreferencesManager
import com.example.data.model.TripRecord
import com.example.data.repository.TripRepository
import com.example.hub.engine.HubEngine
import com.example.hub.engine.TripLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Coordinador de navegación GPS y sincronización de indicadores de viaje activo.
 *
 * Política Punto A y B:
 * - No desconecta, silencia ni bloquea ofertas de otras plataformas.
 * - No abre ni reconecta aplicaciones externas automáticamente ni muestra mini-HUBs de reconexión.
 * - La conexión y desconexión en Uber, DiDi y Cabify permanece 100% bajo control manual del conductor.
 */
object MultiAppTripManager {
    private const val TAG = "MultiAppTripManager"
    private const val NOTIFICATION_ID = 8850

    private fun showToast(context: Context, message: String, duration: Int = Toast.LENGTH_SHORT) {
        val appContext = context.applicationContext
        if (Looper.myLooper() == Looper.getMainLooper()) {
            Toast.makeText(appContext, message, duration).show()
        } else {
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(appContext, message, duration).show()
            }
        }
    }

    /**
     * Sincroniza los indicadores de viaje activo tras aceptar un viaje y actualiza el HUB único.
     */
    fun onTripAccepted(context: Context, platform: String, trip: TripRecord?) {
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val prefs = PreferencesManager.getInstance(appContext)
                val currentConfig = prefs.getConfig()
                val repo = TripRepository.getInstance(AppDatabase.getDatabase(appContext))
                val activeRows = repo.getActiveTripRows()

                // Aceptar un viaje encadenado (incluso de la misma plataforma) no
                // significa que haya terminado ni que deba reemplazar al que ya se
                // está realizando. El HUD y los indicadores siguen apuntando al
                // único EN_CURSO; el nuevo queda ACTIVO/en espera.
                val hudTrip = ActiveTripHudSelection.resolve(activeRows, trip)

                if (hudTrip == null) {
                    Log.w(TAG, "Aceptación sincronizada, pero no hay un viaje activo inequívoco para el HUD.")
                    return@launch
                }

                val updatedConfig = currentConfig.copy(
                    isTripInProgress = true,
                    activeTripPlatform = hudTrip.platform,
                    activeTripFare = hudTrip.grossFare,
                    activeTripStartTime = hudTrip.stateUpdatedAt.takeIf { it > 0L }
                        ?: hudTrip.assignedAt.takeIf { it > 0L }
                        ?: hudTrip.timestamp,
                    activeTripDestination = hudTrip.destination
                )
                prefs.saveConfig(updatedConfig)

                // No descartar el overlay global ni sustituir el HUD del viaje EN_CURSO
                // por la nueva asignación que queda esperando.
                LiveOfferAssistant.showActiveTripHud(appContext, hudTrip, updatedConfig)
            } catch (e: Exception) {
                Log.e(TAG, "Error en onTripAccepted: ${e.message}")
            }
        }
    }

    /**
     * Libera o actualiza los indicadores de viaje activo según el estado real en Room,
     * sin cerrar otros viajes ni mostrar avisos de reconexión.
     */
    fun releaseIndicatorsOnly(
        context: Context,
        remainingActiveTrip: TripRecord?
    ) {
        try {
            val appContext = context.applicationContext
            val prefs = PreferencesManager.getInstance(appContext)
            val currentConfig = prefs.getConfig()
            val reconciled = TripLifecycle.reconcileMultiAppConfig(
                config = currentConfig,
                activeTrip = remainingActiveTrip
            )
            if (reconciled != currentConfig) {
                prefs.saveConfig(reconciled)
            }

            if (remainingActiveTrip == null) {
                LiveOfferAssistant.dismissActiveTripHud()
                dismissActiveTripNotification(appContext)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error en releaseIndicatorsOnly: ${e.message}")
        }
    }

    /**
     * Finaliza el último viaje activo en Room si la acción proviene de una fuente externa
     * sin plataforma específica, sincronizando después Room y el HUB.
     */
    fun onTripFinished(context: Context) {
        try {
            val appContext = context.applicationContext
            CoroutineScope(Dispatchers.IO).launch {
                runCatching {
                    val repo = TripRepository.getInstance(AppDatabase.getDatabase(appContext))
                    val finalized = repo.finalizeLatestActiveTrip()?.getOrNull()?.trip
                    if (finalized == null) {
                        Log.w(TAG, "Señal genérica de fin ignorada: no existe un único viaje activo identificable.")
                        return@runCatching
                    }
                    val remaining = repo.getLatestActiveTripRow()
                    // Solo reconciliar indicadores después de confirmar la transición Room.
                    releaseIndicatorsOnly(appContext, remaining)
                    val clearedIds = listOfNotNull(finalized.offerId, finalized.hubOfferId)
                        .filter { it.isNotBlank() }
                        .toSet()
                    HubEngine.getInstance(appContext).syncWithDatabase(clearedIds)
                }.onFailure {
                    Log.e(TAG, "Error al finalizar viaje activo: ${it.message}")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error en onTripFinished: ${e.message}")
        }
    }

    /**
     * Navegación GPS en 1 toque hacia el destino del viaje (Waze / Google Maps).
     */
    fun openPreferredGps(context: Context, destinationAddress: String, preferredGps: String = "MAPS") {
        try {
            val cleanAddr = destinationAddress
                .replace("Destino según app", "")
                .replace("Destino en app", "")
                .replace("(Destino)", "")
                .trim()

            if (cleanAddr.isBlank()) {
                Log.w(TAG, "No hay dirección de destino específica para enviar al GPS.")
                showToast(context, "Destino no disponible en la app")
                return
            }

            val encodedQuery = Uri.encode(cleanAddr)

            if (preferredGps.equals("WAZE", ignoreCase = true)) {
                try {
                    val wazeUri = Uri.parse("https://waze.com/ul?q=$encodedQuery&navigate=yes")
                    val wazeIntent = Intent(Intent.ACTION_VIEW, wazeUri).apply {
                        setPackage("com.waze")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    }
                    context.startActivity(wazeIntent)
                    return
                } catch (_: Exception) {
                    try {
                        val wazeDeepUri = Uri.parse("waze://?q=$encodedQuery&navigate=yes")
                        val wazeDeepIntent = Intent(Intent.ACTION_VIEW, wazeDeepUri).apply {
                            setPackage("com.waze")
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        }
                        context.startActivity(wazeDeepIntent)
                        return
                    } catch (wazeEx: Exception) {
                        Log.w(TAG, "Waze no disponible, usando Google Maps: ${wazeEx.message}")
                    }
                }
            }

            try {
                val dirUri = Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$encodedQuery&travelmode=driving")
                val mapsIntent = Intent(Intent.ACTION_VIEW, dirUri).apply {
                    setPackage("com.google.android.apps.maps")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }
                context.startActivity(mapsIntent)
            } catch (_: Exception) {
                val geoUri = Uri.parse("geo:0,0?q=$encodedQuery")
                val fallbackIntent = Intent(Intent.ACTION_VIEW, geoUri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }
                context.startActivity(fallbackIntent)
            }
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo abrir la app de GPS: ${e.message}")
            showToast(context, "No se pudo abrir la app de GPS")
        }
    }

    private fun dismissActiveTripNotification(context: Context) {
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(NOTIFICATION_ID)
        } catch (_: Exception) {}
    }

    const val ACTION_FINISH_TRIP = "com.example.action.FINISH_TRIP"
}
