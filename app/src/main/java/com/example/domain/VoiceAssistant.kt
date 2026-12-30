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
            pendingText = null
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
        val grossAmount = trip.grossFare.toInt()
        val netAmount = trip.netProfit.toInt()
        val distance = trip.distanceKm.coerceAtLeast(0.0)
        val kmText = if (distance % 1.0 == 0.0) "${distance.toInt()}" else String.format(Locale.US, "%.1f", distance)
        val duration = trip.durationMinutes.toInt().coerceAtLeast(0)
        val grossPerKm = if (distance > 0.0) trip.grossFare / distance else 0.0
        val grossPerHour = if (trip.durationMinutes > 0.0) trip.grossFare / (trip.durationMinutes / 60.0) else 0.0
        val platformPrefix = trip.platform.takeIf { it.isNotBlank() }?.let { "${it.lowercase().replaceFirstChar { c -> c.uppercase() }}. " }.orEmpty()
        val currencyWord = spokenCurrencyUnit(config.currencyCode, lang)

        val passengerDetails = buildList {
            if (trip.passengerRating > 0.0) add("${String.format(Locale.US, "%.2f", trip.passengerRating)} estrellas")
            else if (config.filterPassengerRatingEnabled) add("calificación del pasajero no disponible")
            if (trip.passengerTrips >= 0) add("${trip.passengerTrips} viajes del pasajero")
            else if (config.filterPassengerTripsEnabled) add("cantidad de viajes del pasajero no disponible")
        }.joinToString(if (lang == "en") ". " else ". ")

        val passengerWarnings = buildList {
            if (config.filterPassengerRatingEnabled) {
                if (trip.passengerRating <= 0.0) add("no se pudo verificar el mínimo de ${config.minPassengerRating} estrellas")
                else if (trip.passengerRating < config.minPassengerRating) add("alerta: calificación inferior al mínimo de ${config.minPassengerRating} estrellas")
            }
            if (config.filterPassengerTripsEnabled) {
                if (trip.passengerTrips < 0) add("no se pudo verificar el mínimo de ${config.minPassengerTrips} viajes")
                else if (trip.passengerTrips < config.minPassengerTrips) add("alerta: pasajero con ${trip.passengerTrips} viajes, mínimo ${config.minPassengerTrips}")
            }
        }
        // Los filtros ya se verbalizan con umbral y valor; la alerta persistida
        // puede repetir el mismo aviso, por eso no se concatena una segunda vez.
        val warningText = passengerWarnings.distinct().joinToString(". ")
        val zoneWarning = if (trip.isUnsafeZone) {
            if (lang == "en") "Warning, restricted zone ${trip.unsafeZoneName}. " else if (lang == "pt") "Atenção, área de risco ${trip.unsafeZoneName}. " else "Atención, zona a evitar ${trip.unsafeZoneName}. "
        } else ""

        return when (lang) {
            "pt" -> buildString {
                append(zoneWarning).append(platformPrefix)
                append("Valor bruto oferecido: $grossAmount $currencyWord. ")
                append("$kmText quilômetros, $duration minutos. ")
                append("Valor bruto por quilômetro: ${grossPerKm.toInt()} $currencyWord. ")
                append("Valor bruto por hora: ${grossPerHour.toInt()} $currencyWord. ")
                append("Ganancia neta estimada: $netAmount $currencyWord. ")
                if (passengerDetails.isNotBlank()) append("Passageiro: $passengerDetails. ")
                if (warningText.isNotBlank()) append("Atenção aos filtros do passageiro: $warningText. ")
                if (trip.isWayHome) append("Viagem rumo a casa. ")
                if (trip.stopsCount > 0) append("Atenção: ${trip.stopsCount} paradas. ")
                append(when (trip.decision) { "BONUS_ELIGIBLE" -> "Viagem apta para bônus!"; "BONUS_INELIGIBLE" -> "Viagem não apta para bônus."; "HIGHLY_PROFITABLE" -> "Excelente corrida."; "PROFITABLE" -> "Corrida rentável."; "MARGINAL" -> "Margem regular."; else -> "Não compensa." })
            }
            "en" -> buildString {
                append(zoneWarning).append(platformPrefix)
                append("Gross offered fare: $grossAmount $currencyWord. ")
                append("$kmText kilometers, $duration minutes. ")
                append("Gross per kilometer: ${grossPerKm.toInt()} $currencyWord. ")
                append("Gross per hour: ${grossPerHour.toInt()} $currencyWord. ")
                append("Estimated net earnings: $netAmount $currencyWord. ")
                if (passengerDetails.isNotBlank()) append("Passenger: $passengerDetails. ")
                if (warningText.isNotBlank()) append("Passenger filter warning: $warningText. ")
                if (trip.isWayHome) append("Trip heading home. ")
                if (trip.stopsCount > 0) append("Warning: ${trip.stopsCount} stops. ")
                append(when (trip.decision) { "BONUS_ELIGIBLE" -> "Bonus-eligible trip!"; "BONUS_INELIGIBLE" -> "Trip not eligible for bonus."; "HIGHLY_PROFITABLE" -> "Excellent trip."; "PROFITABLE" -> "Profitable trip."; "MARGINAL" -> "Marginal trip."; else -> "Not worthwhile." })
            }
            else -> buildString {
                append(zoneWarning).append(platformPrefix)
                append("Monto bruto ofrecido: $grossAmount $currencyWord. ")
                append("$kmText kilómetros, $duration minutos. ")
                append("Bruto por kilómetro: ${grossPerKm.toInt()} $currencyWord. ")
                append("Bruto por hora: ${grossPerHour.toInt()} $currencyWord. ")
                append("Ganancia neta estimada: $netAmount $currencyWord. ")
                if (passengerDetails.isNotBlank()) append("Pasajero: $passengerDetails. ")
                if (warningText.isNotBlank()) append("Atención, filtros del pasajero: $warningText. ")
                if (trip.isWayHome) append("Viaje rumbo a tu casa. ")
                if (trip.stopsCount > 0) append("Atención: ${trip.stopsCount} paradas. ")
                append(when (trip.decision) { "BONUS_ELIGIBLE" -> "¡Viaje apto para bono!"; "BONUS_INELIGIBLE" -> "Viaje no apto para bono."; "HIGHLY_PROFITABLE" -> "Excelente viaje."; "PROFITABLE" -> "Viaje rentable."; "MARGINAL" -> "Margen regular."; else -> "No conviene." })
            }
        }
    }

    fun stop() {
        // Do not let an offer dismissed before TTS initialization be spoken later.
        pendingText = null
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
