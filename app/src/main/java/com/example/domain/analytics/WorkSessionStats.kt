package com.example.domain.analytics

import com.example.data.model.WorkSession

/**
 * Resumen de sesiones de escaneo dentro de un período.
 *
 * No representa conexión a una plataforma ni tiempo de trabajo: solo el
 * tiempo en que la app estuvo observando pantalla.
 */
data class SessionStats(
    val sessions: Int = 0,
    val scanningMinutes: Double = 0.0,
    val openSessions: Int = 0
)

object WorkSessionStats {

    /**
     * Recorta cada sesión al rango [periodStart, periodEnd]. Una sesión abierta
     * se mide hasta [now] y no se descarta: sigue contando mientras la app
     * observa ofertas.
     *
     * Un rango inválido (fin anterior al inicio) devuelve un resumen vacío.
     */
    fun summarize(
        sessions: List<WorkSession>,
        periodStart: Long,
        periodEnd: Long,
        now: Long = System.currentTimeMillis()
    ): SessionStats {
        if (periodEnd < periodStart) return SessionStats()
        val effectiveEnd = if (periodEnd == Long.MAX_VALUE) now else periodEnd

        var count = 0
        var open = 0
        var minutes = 0.0

        for (session in sessions) {
            val end = if (session.endAt > 0L) session.endAt else now
            if (end < periodStart || session.startAt > effectiveEnd) continue

            count++
            if (session.isOpen) open++
            val clippedStart = maxOf(session.startAt, periodStart)
            val clippedEnd = minOf(end, effectiveEnd)
            if (clippedEnd > clippedStart) {
                minutes += (clippedEnd - clippedStart) / 60_000.0
            }
        }

        return SessionStats(sessions = count, scanningMinutes = minutes, openSessions = open)
    }
}
