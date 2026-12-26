package com.example.domain

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.example.data.model.DriverConfig
import com.example.data.model.TripRecord
import java.util.Locale

/**
 * Intelligent Driver Voice Assistant that reads trip offers aloud via Text-To-Speech (TTS).
 * Allows drivers to evaluate rides safely without taking their eyes off the road.
 */
object VoiceAssistant : TextToSpeech.OnInitListener {

    private const val TAG = "VoiceAssistant"
    private const val UTTERANCE_ID = "OFFER_READOUT"

    private var tts: TextToSpeech? = null
    private var appContext: Context? = null
    private var isInitialized = false
    private var pendingText: String? = null
    private var pendingLang: String = "es"

    fun init(context: Context) {
        appContext = context.applicationContext
        if (tts == null) {
            try {
                tts = TextToSpeech(context.applicationContext, this)
            } catch (e: Exception) {
                Log.e(TAG, "Error initializing TextToSpeech: ${e.message}")
            }
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            isInitialized = true
            tts?.setSpeechRate(1.08f) // Slightly faster for quick driving comprehension
            tts?.setPitch(1.0f)

            // Setup audio attributes for voice communication / assistant playback
            val audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            tts?.setAudioAttributes(audioAttributes)

            // If there was a pending utterance waiting for init, speak it now
            pendingText?.let { text ->
                speakInternal(text, pendingLang)
                pendingText = null
            }
            Log.i(TAG, "TextToSpeech initialized successfully")
        } else {
            isInitialized = false
            Log.e(TAG, "Failed to initialize TextToSpeech, status: $status")
        }
    }

    /**
     * Reads a trip offer aloud according to user preferences and language.
     */
    fun speakTripOffer(context: Context, trip: TripRecord, config: DriverConfig) {
        if (!config.audioAlertEnabled) {
            stop()
            return
        }

        init(context)

        val speechText = buildOfferSpeechText(trip, config)
        speak(speechText, config.language)
    }

    fun speak(text: String, languageCode: String = "es") {
        if (text.isBlank()) return

        if (!isInitialized || tts == null) {
            pendingText = text
            pendingLang = languageCode
            return
        }

        speakInternal(text, languageCode)
    }

    private fun speakInternal(text: String, languageCode: String) {
        try {
            val ttsEngine = tts ?: return

            // Configure Locale according to driver configuration
            val targetLocale = when (languageCode) {
                "pt" -> Locale("pt", "BR")
                "en" -> Locale.US
                else -> Locale("es", "ES")
            }

            val langResult = ttsEngine.setLanguage(targetLocale)
            if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                // Fallback to generic Spanish or default
                ttsEngine.setLanguage(Locale("es"))
            }

            val params = Bundle().apply {
                putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
            }
            val result = ttsEngine.speak(text, TextToSpeech.QUEUE_FLUSH, params, UTTERANCE_ID)
            if (result == TextToSpeech.ERROR) {
                Log.w(TAG, "TextToSpeech.speak devolvió ERROR; reiniciando motor TTS...")
                try {
                    ttsEngine.shutdown()
                } catch (_: Exception) {}
                tts = null
                isInitialized = false
                pendingText = text
                pendingLang = languageCode
                appContext?.let { init(it) }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error speaking text: ${e.message}", e)
        }
    }

    /**
     * Generates concise, driver-optimized spoken text.
     * Order requested by user:
     * 1. Monto ofrecido (gross fare)
     * 2. Distancia (km recorridos)
     * 3. Tiempo total de trayecto (minutos)
     * 4. Ganancia final (net profit)
     */
    private fun spokenCurrencyUnit(currencyCode: String, lang: String): String {
        return when (currencyCode.uppercase(Locale.ROOT)) {
            "BRL" -> if (lang == "pt") "reais" else if (lang == "en") "reais" else "reales"
            "USD", "CAD" -> if (lang == "en") "dollars" else if (lang == "pt") "dólares" else "dólares"
            "EUR" -> "euros"
            "PEN" -> "soles"
            "CRC" -> "colones"
            "PYG" -> "guaraníes"
            "BOB" -> "bolivianos"
            "GTQ" -> "quetzales"
            else -> "pesos"
        }
    }

    fun buildOfferSpeechText(trip: TripRecord, config: DriverConfig): String {
        val lang = config.language
        val netAmount = trip.netProfit.toInt()
        val grossAmount = trip.grossFare.toInt()
        val distance = trip.distanceKm
        val kmText = if (distance % 1.0 == 0.0) "${distance.toInt()}" else String.format(Locale.getDefault(), "%.1f", distance)
        val duration = trip.durationMinutes.toInt()
        val platform = trip.platform
        val platformPrefix = if (platform.isNotBlank()) "${platform.lowercase().replaceFirstChar { it.uppercase() }}. " else ""
        val currencyWord = spokenCurrencyUnit(config.currencyCode, lang)

        return when (lang) {
            "pt" -> {
                val homeSuffix = if (trip.isWayHome) " Ótimo, corrida a caminho de casa!" else ""
                val stopsSuffix = if (trip.stopsCount > 1) " Atenção: viagem com ${trip.stopsCount} paradas." else if (trip.stopsCount == 1) " Atenção: viagem com parada intermediária." else ""
                val core = "${platformPrefix}Valor oferecido: $grossAmount $currencyWord. $kmText quilômetros. $duration minutos. Ganho final: $netAmount $currencyWord.$homeSuffix$stopsSuffix"
                if (trip.isUnsafeZone) {
                    val zone = if (trip.unsafeZoneName.isNotBlank()) " em ${trip.unsafeZoneName}" else ""
                    "Atenção! Área de risco$zone. $core"
                } else if (trip.passengerFilterAlert.isNotBlank()) {
                    "Atenção! Filtro de passageiro. $core"
                } else when (trip.decision) {
                    "BONUS_ELIGIBLE" -> "$core Corrida apta para bônus!"
                    "BONUS_INELIGIBLE" -> "$core Corrida não apta para bônus."
                    "HIGHLY_PROFITABLE" -> "$core Excelente corrida!"
                    "PROFITABLE" -> "$core Corrida rentável."
                    "MARGINAL" -> "$core Margem regular."
                    else -> "$core Não compensa."
                }
            }
            "en" -> {
                val homeSuffix = if (trip.isWayHome) " Awesome, trip heading towards home!" else ""
                val stopsSuffix = if (trip.stopsCount > 1) " Warning: trip with ${trip.stopsCount} stops." else if (trip.stopsCount == 1) " Warning: trip with multiple stops." else ""
                val core = "${platformPrefix}Offered fare: $grossAmount $currencyWord. $kmText kilometers. $duration minutes. Final net profit: $netAmount $currencyWord.$homeSuffix$stopsSuffix"
                if (trip.isUnsafeZone) {
                    val zone = if (trip.unsafeZoneName.isNotBlank()) " in ${trip.unsafeZoneName}" else ""
                    "Warning! Restricted zone$zone. $core"
                } else if (trip.passengerFilterAlert.isNotBlank()) {
                    "Warning! Passenger filter alert. $core"
                } else when (trip.decision) {
                    "BONUS_ELIGIBLE" -> "$core Trip eligible for bonus!"
                    "BONUS_INELIGIBLE" -> "$core Trip not eligible for bonus."
                    "HIGHLY_PROFITABLE" -> "$core Highly profitable!"
                    "PROFITABLE" -> "$core Good profit."
                    "MARGINAL" -> "$core Marginal."
                    else -> "$core Unprofitable."
                }
            }
            else -> { // Spanish (Default)
                val homeSuffix = if (trip.isWayHome) " ¡Excelente, viaje rumbo a tu casa!" else ""
                val stopsSuffix = if (trip.stopsCount > 1) " ¡Atención: viaje con ${trip.stopsCount} paradas!" else if (trip.stopsCount == 1) " ¡Atención: viaje con paradas intermedias!" else ""
                val core = "${platformPrefix}Monto ofrecido: $grossAmount $currencyWord. $kmText kilómetros. $duration minutos. Ganancia final: $netAmount $currencyWord.$homeSuffix$stopsSuffix"
                if (trip.isUnsafeZone) {
                    val zone = if (trip.unsafeZoneName.isNotBlank()) ": ${trip.unsafeZoneName}" else ""
                    "¡Atención! Zona a evitar$zone. $core"
                } else if (trip.passengerFilterAlert.isNotBlank()) {
                    "¡Atención! Alerta de pasajero. $core"
                } else when (trip.decision) {
                    "BONUS_ELIGIBLE" -> "$core ¡Viaje apto para bono!"
                    "BONUS_INELIGIBLE" -> "$core Viaje no apto para bono."
                    "HIGHLY_PROFITABLE" -> "$core ¡Excelente viaje!"
                    "PROFITABLE" -> "$core Viaje rentable."
                    "MARGINAL" -> "$core Margen regular."
                    else -> "$core No conviene."
                }
            }
        }
    }

    fun stop() {
        try {
            tts?.stop()
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping TTS: ${e.message}")
        }
    }

    fun shutdown() {
        try {
            tts?.stop()
            tts?.shutdown()
            tts = null
            isInitialized = false
        } catch (e: Exception) {
            Log.e(TAG, "Error shutting down TTS: ${e.message}")
        }
    }
}
