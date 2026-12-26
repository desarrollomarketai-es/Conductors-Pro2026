package com.example.hub.detector

import java.text.Normalizer
import java.util.Locale

/**
 * Normaliza texto capturado por Accesibilidad / OCR para evitar que los
 * temporizadores regresivos ("14 s", "13 seg", "0:12") o la hora del sistema
 * rompan los throttles de pantalla o generen falsas re-detecciones de la
 * misma oferta.
 */
object OfferTextNormalizer {

    private val DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val COUNTDOWN_SECONDS_REGEX = Regex("\\b\\d{1,2}\\s*(?:s|seg|segs|sec|secs)\\b", RegexOption.IGNORE_CASE)
    private val CLOCK_OR_SHORT_TIMER_REGEX = Regex("\\b(?:[01]?\\d|2[0-3]):[0-5]\\d\\b")
    private val STANDALONE_COUNTER_LINE_REGEX = Regex("(?m)^\\s*\\d{1,2}\\s*$")
    private val MULTI_SPACE_REGEX = Regex("\\s+")

    /**
     * Genera una versión estable del texto de pantalla removiendo únicamente
     * contadores regresivos y relojes volátiles, manteniendo tarifas, km,
     * minutos de viaje y direcciones intactos.
     */
    fun stableScreenSignature(rawText: String): String {
        if (rawText.isBlank()) return ""
        return rawText
            .replace(COUNTDOWN_SECONDS_REGEX, " ")
            .replace(CLOCK_OR_SHORT_TIMER_REGEX, " ")
            .replace(STANDALONE_COUNTER_LINE_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
            .lowercase(Locale.ROOT)
    }

    fun stableScreenHash(rawText: String): Int = stableScreenSignature(rawText).hashCode()

    fun normalizeAddress(raw: String?): String {
        val text = raw?.trim().orEmpty()
        if (text.isBlank()) return ""
        val decomposed = Normalizer.normalize(text, Normalizer.Form.NFD)
        val noAccents = DIACRITICS_REGEX.replace(decomposed, "")
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
        if (noAccents in PLACEHOLDER_ADDRESSES) return ""
        return noAccents
    }

    private val PLACEHOLDER_ADDRESSES = setOf(
        "no detectado",
        "no detectada",
        "sin origen",
        "sin destino",
        "desconocido",
        "desconocida",
        "segun app",
        "origen segun app",
        "destino segun app"
    )
}
