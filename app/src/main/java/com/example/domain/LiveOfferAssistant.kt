package com.example.domain

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.util.Log
import com.example.data.model.DriverConfig
import com.example.data.model.TripRecord
import com.example.hub.diagnostics.AccessibilityHealthMonitor
import com.example.hub.diagnostics.HubTrace
import com.example.hub.diagnostics.Stage0Diagnostics
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class DiagnosticLog(
    val timestamp: Long,
    val sourcePackage: String,
    val summary: String,
    val isSuccess: Boolean
)

/**
 * Puente único hacia el servicio del HUB flotante ([FloatingHubService]) y feedback sensorial.
 *
 * Eliminados el pipeline paralelo (`processRawText`, `autoAcceptDetectedTrip`,
 * `saveTripToDatabase`) y las vistas heredadas (`FloatingOverlayLayout`, `ActiveTripHudLayout`).
 * Toda detección y transición fluye por los agentes -> `HubEngine` -> Room -> `FloatingHubService`.
 */
object LiveOfferAssistant {
    private const val TAG = "LiveOfferAssistant"
    private val mainHandler = Handler(Looper.getMainLooper())

    // Evita repetir el mismo feedback si una observación de accesibilidad vuelve a
    // entregar la misma oferta. La identidad prioriza el ID estable del HUB.
    private val feedbackLock = Any()
    private val spokenOfferKeys = LinkedHashSet<String>()

    private fun offerFeedbackKey(trip: TripRecord): String =
        trip.hubOfferId.ifBlank { trip.offerId }.ifBlank {
            "${trip.platform}:${trip.id}:${trip.timestamp}:${trip.grossFare}:${trip.origin}:${trip.destination}"
        }

    private fun claimOfferFeedback(trip: TripRecord): Boolean = synchronized(feedbackLock) {
        val key = offerFeedbackKey(trip)
        if (!spokenOfferKeys.add(key)) return@synchronized false
        while (spokenOfferKeys.size > 64) {
            val oldest = spokenOfferKeys.firstOrNull() ?: break
            spokenOfferKeys.remove(oldest)
        }
        true
    }

    private val _currentTripState = MutableStateFlow<TripRecord?>(null)
    val currentTripState: StateFlow<TripRecord?> = _currentTripState.asStateFlow()

    private val _remainingSecondsState = MutableStateFlow(10)
    val remainingSecondsState: StateFlow<Int> = _remainingSecondsState.asStateFlow()

    private val _diagnosticLogs = MutableStateFlow<List<DiagnosticLog>>(emptyList())
    val diagnosticLogs: StateFlow<List<DiagnosticLog>> = _diagnosticLogs.asStateFlow()

    @Volatile
    private var lastWindowOpenTimestamp = 0L

    @Volatile
    private var lastAppContext: Context? = null

    fun isOverlayShowing(): Boolean =
        UnifiedFloatingHubController.isShowingOffer() || _currentTripState.value != null

    fun getWindowOpenElapsed(): Long =
        if (lastWindowOpenTimestamp > 0L) System.currentTimeMillis() - lastWindowOpenTimestamp else Long.MAX_VALUE

    fun recordDiagnostic(log: DiagnosticLog) {
        val current = _diagnosticLogs.value.toMutableList()
        current.add(0, log)
        _diagnosticLogs.value = if (current.size > 20) current.take(20) else current
    }

    fun triggerOfferFeedback(context: Context, trip: TripRecord, config: DriverConfig) {
        if (!claimOfferFeedback(trip)) {
            Log.d(TAG, "Feedback omitido: oferta ya anunciada (${offerFeedbackKey(trip)})")
            return
        }
        val appContext = context.applicationContext
        if (config.audioChimeEnabled) {
            SoundChimeHelper.playChimeForTrip(trip)
        }
        if (config.vibrationEnabled) {
            vibrateFeedback(appContext)
        }
        if (config.audioAlertEnabled) {
            VoiceAssistant.speakTripOffer(appContext, trip, config)
        }
    }

    fun showFloatingOverlay(
        context: Context,
        trip: TripRecord,
        config: DriverConfig = DriverConfig(),
        durationSeconds: Int = 10
    ) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { showFloatingOverlay(context, trip, config, durationSeconds) }
            return
        }

        val appContext = context.applicationContext
        lastAppContext = appContext
        if (!Settings.canDrawOverlays(appContext)) {
            Log.w(TAG, "Permiso de superposición no concedido.")
            HubTrace.mark("HUD_PERMISSION_DENIED", trip.offerId, "rowId" to trip.id)
            runCatching {
                val overlayIntent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${appContext.packageName}")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                appContext.startActivity(overlayIntent)
            }
            return
        }

        _currentTripState.value = trip
        _remainingSecondsState.value = durationSeconds
        lastWindowOpenTimestamp = System.currentTimeMillis()
        runCatching {
            AccessibilityHealthMonitor.onPartnerOfferDetected(trip.platform)
        }

        FloatingHubService.showDetectedOffer(
            context = appContext,
            trip = trip,
            durationSeconds = durationSeconds,
            isTestPreview = trip.id <= 0L && trip.offerId.isBlank()
        )
        HubTrace.mark(
            "HUD_ADDED",
            trip.offerId,
            "rowId" to trip.id,
            "ageMs" to (System.currentTimeMillis() - trip.timestamp),
            "seconds" to durationSeconds
        )
    }

    fun clearOfferStateOnly(resetCooldown: Boolean = false) {
        if (resetCooldown) {
            lastWindowOpenTimestamp = 0L
        }
        _currentTripState.value = null
        _remainingSecondsState.value = 0
        VoiceAssistant.stop()
    }

    fun dismissFloatingOverlay(resetCooldown: Boolean = false) {
        val current = _currentTripState.value
        HubTrace.mark(
            "HUD_DISMISS",
            current?.offerId,
            "rowId" to (current?.id ?: -1L),
            "resetCooldown" to resetCooldown,
            "overlayShowing" to isOverlayShowing()
        )
        Stage0Diagnostics.onHudDismissed(current?.offerId)
        if (resetCooldown) {
            lastWindowOpenTimestamp = 0L
        }
        _currentTripState.value = null
        _remainingSecondsState.value = 0
        VoiceAssistant.stop()
        val ctx = lastAppContext
        if (ctx != null) {
            FloatingHubService.dismissOffer(ctx, resetCooldown)
        } else {
            UnifiedFloatingHubController.dismissOffer(resetCooldown)
        }
    }

    fun showActiveTripHud(context: Context, trip: TripRecord, config: DriverConfig) {
        lastAppContext = context.applicationContext
        FloatingHubService.showActiveTrip(context, trip)
    }

    fun dismissActiveTripHud() {
        lastAppContext?.let { FloatingHubService.dismissActiveTrip(it) }
    }

    fun releaseAllResources() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            releaseAllResourcesInternal()
        } else {
            mainHandler.post { releaseAllResourcesInternal() }
        }
    }

    private fun releaseAllResourcesInternal() {
        try {
            VoiceAssistant.stop()
            mainHandler.removeCallbacksAndMessages(null)
            _currentTripState.value = null
            _remainingSecondsState.value = 0
            UnifiedFloatingHubController.dismissOffer(resetCooldown = false)
        } catch (e: Exception) {
            Log.e(TAG, "Error liberando recursos de LiveOfferAssistant: ${e.message}")
        }
    }

    private fun vibrateFeedback(context: Context) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vibratorManager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vibratorManager?.defaultVibrator?.vibrate(
                    VibrationEffect.createOneShot(120, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                @Suppress("DEPRECATION")
                val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                vibrator?.vibrate(VibrationEffect.createOneShot(120, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        } catch (_: Exception) {}
    }
}
