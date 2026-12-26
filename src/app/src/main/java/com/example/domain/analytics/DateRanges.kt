package com.example.domain.analytics

import java.util.Calendar

/**
 * Períodos de análisis compartidos por Viajes, Estadísticas y Mapa.
 *
 * Se movieron desde `StatisticsScreen` para que las tres pantallas usen
 * exactamente el mismo rango. El comportamiento es idéntico al de la 1.7.2.
 */
enum class StatsPeriod {
    STRATEGY,
    TODAY,
    YESTERDAY,
    WEEK,
    PREVIOUS_WEEK,
    MONTH,
    ALL_TIME,
    LIVE_OCR,
    CUSTOM
}

/** Inicio del día local que contiene [epochMillis]. */
internal fun startOfDay(epochMillis: Long = System.currentTimeMillis()): Long {
    val cal = Calendar.getInstance().apply {
        timeInMillis = epochMillis
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    return cal.timeInMillis
}

/**
 * Rango [start, end] inclusivo del período elegido.
 *
 * Un rango inválido devuelve un rango vacío (`1L..0L`), nunca un rango
 * abierto por accidente.
 */
internal fun statsPeriodBounds(
    period: StatsPeriod,
    customStart: Long?,
    customEnd: Long?
): LongRange {
    val cal = Calendar.getInstance()

    fun startOfToday(): Long {
        val c = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return c.timeInMillis
    }

    return when (period) {
        StatsPeriod.STRATEGY, StatsPeriod.LIVE_OCR -> 1L..0L
        StatsPeriod.TODAY -> startOfToday()..Long.MAX_VALUE
        StatsPeriod.YESTERDAY -> {
            val end = startOfToday()
            (end - 86_400_000L)..(end - 1L)
        }
        StatsPeriod.WEEK -> {
            cal.firstDayOfWeek = Calendar.MONDAY
            cal.set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            cal.timeInMillis..Long.MAX_VALUE
        }
        StatsPeriod.PREVIOUS_WEEK -> {
            val calStart = Calendar.getInstance().apply {
                firstDayOfWeek = Calendar.MONDAY
                add(Calendar.WEEK_OF_YEAR, -1)
                set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val end = (calStart.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, 7)
            }
            calStart.timeInMillis..(end.timeInMillis - 1L)
        }
        StatsPeriod.MONTH -> {
            cal.set(Calendar.DAY_OF_MONTH, 1)
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            cal.timeInMillis..Long.MAX_VALUE
        }
        StatsPeriod.ALL_TIME -> 0L..Long.MAX_VALUE
        StatsPeriod.CUSTOM -> {
            if (customStart == null || customEnd == null || customEnd < customStart) 1L..0L
            else customStart..(customEnd + 86_400_000L - 1L)
        }
    }
}

/** `true` si [epochMillis] cae dentro del período. */
internal fun StatsPeriod.contains(
    epochMillis: Long,
    customStart: Long? = null,
    customEnd: Long? = null
): Boolean = epochMillis in statsPeriodBounds(this, customStart, customEnd)
