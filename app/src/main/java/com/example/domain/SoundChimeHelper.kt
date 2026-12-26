package com.example.domain

import android.media.AudioManager
import android.media.ToneGenerator
import android.util.Log
import com.example.data.model.TripRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * SoundChimeHelper provides instant (0ms latency) audio tones using Android's native ToneGenerator.
 * This gives drivers immediate ear-level feedback on trip qualification without needing
 * external audio files or waiting for speech synthesis.
 */
object SoundChimeHelper {
    private const val TAG = "SoundChimeHelper"
    private val chimeScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var toneGenerator: ToneGenerator? = null

    init {
        initToneGenerator()
    }

    private fun initToneGenerator() {
        try {
            toneGenerator = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 85)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize ToneGenerator: ${e.message}")
        }
    }

    private fun getToneGen(): ToneGenerator? {
        if (toneGenerator == null) {
            initToneGenerator()
        }
        return toneGenerator
    }

    /**
     * Dual cheerful beep for profitable trips (Rentable / Excelente).
     */
    fun playProfitChime() {
        chimeScope.launch {
            try {
                val tg = getToneGen() ?: return@launch
                tg.startTone(ToneGenerator.TONE_PROP_BEEP2, 100)
                delay(120)
                tg.startTone(ToneGenerator.TONE_PROP_ACK, 140)
            } catch (e: Exception) {
                Log.e(TAG, "Error playing profit chime: ${e.message}")
            }
        }
    }

    /**
     * Upbeat chime for bonus eligible trips.
     */
    fun playBonusChime() {
        chimeScope.launch {
            try {
                val tg = getToneGen() ?: return@launch
                tg.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 100)
                delay(120)
                tg.startTone(ToneGenerator.TONE_PROP_BEEP2, 180)
            } catch (e: Exception) {
                Log.e(TAG, "Error playing bonus chime: ${e.message}")
            }
        }
    }

    /**
     * Special harmonic chime when a trip heads towards the driver's home / preferred return area.
     */
    fun playWayHomeChime() {
        chimeScope.launch {
            try {
                val tg = getToneGen() ?: return@launch
                tg.startTone(ToneGenerator.TONE_PROP_PROMPT, 130)
                delay(150)
                tg.startTone(ToneGenerator.TONE_PROP_ACK, 200)
            } catch (e: Exception) {
                Log.e(TAG, "Error playing way home chime: ${e.message}")
            }
        }
    }

    /**
     * Low negative tone for non-profitable or ineligible trips.
     */
    fun playRejectChime() {
        chimeScope.launch {
            try {
                val tg = getToneGen() ?: return@launch
                tg.startTone(ToneGenerator.TONE_PROP_NACK, 200)
            } catch (e: Exception) {
                Log.e(TAG, "Error playing reject chime: ${e.message}")
            }
        }
    }

    /**
     * Urgent triple tone for emergency SOS or unsafe zone.
     */
    fun playSosAlertChime() {
        chimeScope.launch {
            try {
                val tg = getToneGen() ?: return@launch
                for (i in 0..2) {
                    tg.startTone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK, 160)
                    delay(200)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error playing SOS alert: ${e.message}")
            }
        }
    }

    /**
     * Dispatches the appropriate chime according to trip qualification.
     */
    fun playChimeForTrip(trip: TripRecord) {
        when {
            trip.isUnsafeZone || trip.decision == "UNSAFE_ZONE" || trip.decision == "REJECT_PASSENGER" -> playRejectChime()
            trip.isWayHome -> playWayHomeChime()
            trip.decision == "BONUS_ELIGIBLE" -> playBonusChime()
            trip.decision == "BONUS_INELIGIBLE" -> playRejectChime()
            trip.decision == "HIGHLY_PROFITABLE" || trip.decision == "PROFITABLE" -> playProfitChime()
            trip.decision == "UNPROFITABLE" -> playRejectChime()
            else -> playRejectChime()
        }
    }

    /**
     * Releases audio tone generator resources when app is closed.
     */
    fun release() {
        try {
            toneGenerator?.release()
            toneGenerator = null
        } catch (e: Exception) {
            Log.e(TAG, "Error releasing ToneGenerator: ${e.message}")
        }
    }
}
