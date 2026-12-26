package com.example.domain

import com.example.data.model.DailyShiftSummary
import com.example.data.model.DriverConfig
import com.example.data.model.TripRecord
import com.example.domain.analytics.countsAsCompletedTrip
import java.util.Calendar
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Hourly slot classification for driver strategy.
 */
enum class HourEfficiencyTier(val title: String, val badge: String, val colorHex: Long) {
    GOLD_MINE("Hora de Oro", "⭐⭐⭐ ORO", 0xFFFFD700),
    HIGH_PROFIT("Muy Rentable", "⭐⭐ ALTA", 0xFF00E676),
    MODERATE("Regular", "⭐ MEDIA", 0xFF38BDF8),
    DEAD_ZONE("Zona Muerta / Descanso", "⚠️ BAJA", 0xFFEF4444),
    UNEXPLORED("Sin Datos", "ℹ️ EXPLORAR", 0xFF64748B)
}

data class HourlySlotStats(
    val hourStart: Int, // 0..23
    val label: String,  // e.g. "07:00 - 08:00"
    val shiftName: String, // e.g. "Pico Matutino"
    val tripCount: Int,
    val totalEarnings: Double,
    val avgEarningsPerHour: Double,
    val avgEarningsPerKm: Double,
    val tier: HourEfficiencyTier,
    val recommendation: String
)

data class DayOfWeekStats(
    val dayIndex: Int, // Calendar.MONDAY ...
    val dayName: String,
    val tripCount: Int,
    val totalEarned: Double,
    val avgEarnedPerDay: Double,
    val avgPerHour: Double,
    val isBestDay: Boolean
)

data class StrategyDailyBlueprint(
    val targetDailyIncome: Double,
    val targetHourlyRate: Double,
    val targetRatePerKm: Double,
    val estimatedActiveHoursNeeded: Double,
    val estimatedTripsCount: Int,
    val averageNetPerTrip: Double,
    // Real-time Today Status
    val earnedToday: Double,
    val tripsCompletedToday: Int,
    val remainingAmount: Double,
    val progressPercent: Double,
    val hoursWorkedToday: Double,
    val currentPacePerHour: Double,
    val pacingStatus: PacingStatus,
    val pacingMessage: String,
    val shiftScheduleRecommendation: List<ShiftScheduleBlock>
)

enum class PacingStatus {
    AHEAD_OF_SCHEDULE,
    ON_TRACK,
    BEHIND_SCHEDULE,
    GOAL_COMPLETED,
    NOT_STARTED
}

data class ShiftScheduleBlock(
    val name: String,
    val timeRange: String,
    val hoursDuration: Double,
    val targetEarned: Double,
    val purpose: String,
    val isPrimary: Boolean
)

data class LiveTripPacingEvaluation(
    val status: PacingStatus,
    val badgeText: String,
    val badgeColorHex: Long,
    val explanation: String
)

object StrategyEngine {

    const val DEFAULT_STRATEGY_DAILY_GOAL = 130000.0
    const val DEFAULT_STRATEGY_HOURLY_RATE = 20000.0
    const val DEFAULT_STRATEGY_KM_RATE = 650.0

    /**
     * Calculates the daily blueprint and progress towards the target income ($130k / $20k/h).
     */
    fun calculateDailyBlueprint(
        config: DriverConfig,
        trips: List<TripRecord>,
        dailyShifts: List<DailyShiftSummary>
    ): StrategyDailyBlueprint {
        val targetDaily = if (config.dailyIncomeGoal > 0) config.dailyIncomeGoal else DEFAULT_STRATEGY_DAILY_GOAL
        // El mínimo bruto por hora configurado pertenece exclusivamente al filtro de ofertas.
        // La estrategia diaria trabaja con objetivo neto realizado y horas planificadas.
        val targetKm = if (config.targetRatePerKm > 0) config.targetRatePerKm else DEFAULT_STRATEGY_KM_RATE
        val activeHoursNeeded = config.plannedDailyHours.coerceIn(2, 14).toDouble()
        val targetHourly = targetDaily / activeHoursNeeded

        // Filter today's trips
        val now = Calendar.getInstance()
        val currentYear = now.get(Calendar.YEAR)
        val currentDayOfYear = now.get(Calendar.DAY_OF_YEAR)

        val cal = Calendar.getInstance()
        val todayTrips = trips.filter { trip ->
            if (!trip.countsAsCompletedTrip()) return@filter false
            cal.timeInMillis = trip.timestamp
            cal.get(Calendar.YEAR) == currentYear && cal.get(Calendar.DAY_OF_YEAR) == currentDayOfYear
        }

        // Solo viajes FINALIZADOS cuentan para promedios históricos
        val completedHistoricalTrips = trips.filter { it.countsAsCompletedTrip() && realizedNet(it) > 0 }
        val avgNetPerTrip = if (completedHistoricalTrips.isNotEmpty()) {
            completedHistoricalTrips.map { realizedNet(it) }.average()
        } else {
            7500.0 // Default reasonable net per trip in ARS
        }

        val estimatedTripsCount = if (avgNetPerTrip > 0) {
            ceil(targetDaily / avgNetPerTrip).toInt()
        } else {
            17
        }

        val todayEarnedFromTrips = todayTrips.sumOf { realizedNet(it) }
        val todayShifts = dailyShifts.filter { shift ->
            cal.timeInMillis = shift.dateEpochMillis
            cal.get(Calendar.YEAR) == currentYear && cal.get(Calendar.DAY_OF_YEAR) == currentDayOfYear
        }
        val shiftBonusToday = todayShifts.sumOf { it.bonusEarnings.coerceAtLeast(0.0) }
        val shiftNetToday = todayShifts.sumOf { it.netProfit.coerceAtLeast(0.0) }
        val shiftTripsToday = todayShifts.sumOf { it.totalTrips.coerceAtLeast(0) }
        val shiftHoursToday = todayShifts.sumOf { it.hoursWorked.coerceAtLeast(0.0) }

        // No comparar ingresos netos de viajes con `totalEarnings` bruto del cierre.
        // Si hay viajes detallados, ellos son la fuente más bonos; si no, usar el neto del cierre.
        val earnedToday = if (todayTrips.isNotEmpty()) {
            todayEarnedFromTrips + shiftBonusToday
        } else {
            shiftNetToday
        }
        val tripsCompletedToday = maxOf(todayTrips.size, shiftTripsToday)
        val hoursWorkedToday = if (shiftHoursToday > 0.0) shiftHoursToday else (todayTrips.sumOf { it.durationMinutes } / 60.0)

        val remainingAmount = maxOf(0.0, targetDaily - earnedToday)
        val progressPercent = if (targetDaily > 0) (earnedToday / targetDaily) * 100.0 else 0.0

        val currentPacePerHour = if (hoursWorkedToday > 0.3) {
            earnedToday / hoursWorkedToday
        } else if (todayTrips.isNotEmpty()) {
            val totalMinutes = todayTrips.sumOf { it.durationMinutes }
            if (totalMinutes > 0) (earnedToday / totalMinutes) * 60.0 else 0.0
        } else {
            0.0
        }

        val pacingStatus = when {
            earnedToday >= targetDaily -> PacingStatus.GOAL_COMPLETED
            earnedToday == 0.0 -> PacingStatus.NOT_STARTED
            currentPacePerHour >= targetHourly * 1.05 -> PacingStatus.AHEAD_OF_SCHEDULE
            currentPacePerHour >= targetHourly * 0.85 -> PacingStatus.ON_TRACK
            else -> PacingStatus.BEHIND_SCHEDULE
        }

        val targetFormatted = CurrencyFormatter.format(targetDaily, config)
        val targetHourlyFormatted = CurrencyFormatter.format(targetHourly, config)

        val pacingMessage = when (pacingStatus) {
            PacingStatus.GOAL_COMPLETED -> "¡Meta lograda! Superaste tu objetivo de $targetFormatted. Cada nuevo viaje es ganancia neta pura."
            PacingStatus.NOT_STARTED -> "Listo para iniciar. Con ${activeHoursNeeded.toInt()} horas al ritmo neto de $targetHourlyFormatted/h alcanzas tu objetivo de hoy."
            PacingStatus.AHEAD_OF_SCHEDULE -> "Ritmo excelente: Estás obteniendo un neto de ${CurrencyFormatter.format(currentPacePerHour, config)}/h. A este paso llegarás antes a la meta."
            PacingStatus.ON_TRACK -> "Ritmo neto sólido de ${CurrencyFormatter.format(currentPacePerHour, config)}/h. Mantén la selectividad para viajes cortos y dinámicos."
            PacingStatus.BEHIND_SCHEDULE -> "Ritmo neto actual (${CurrencyFormatter.format(currentPacePerHour, config)}/h) por debajo del objetivo. Rechaza viajes largos sin dinámica o con destino muerto."
        }

        // Recommended split shift for maximum efficiency based on user's target
        val totalPlannedHours = activeHoursNeeded.coerceIn(2.0, 14.0)
        val splitTurn1Hours = ((totalPlannedHours * 0.6) * 10).roundToInt() / 10.0
        val splitTurn2Hours = ((totalPlannedHours - splitTurn1Hours) * 10).roundToInt() / 10.0

        val turn1EndTotalMins = (6 * 60 + 30 + (splitTurn1Hours * 60.0).roundToInt()) % (24 * 60)
        val turn2EndTotalMins = (17 * 60 + 30 + (splitTurn2Hours * 60.0).roundToInt()) % (24 * 60)

        val schedule = listOf(
            ShiftScheduleBlock(
                name = "Turno Mañana (Pico)",
                timeRange = "06:30 - ${String.format(Locale.US, "%02d:%02d", turn1EndTotalMins / 60, turn1EndTotalMins % 60)}",
                hoursDuration = splitTurn1Hours,
                targetEarned = targetHourly * splitTurn1Hours,
                purpose = "Pico de entrada a oficinas y colegios. Alta demanda y multiplicadores de tarifa.",
                isPrimary = true
            ),
            ShiftScheduleBlock(
                name = "Corte Inteligente (Valle)",
                timeRange = "11:00 - 16:30",
                hoursDuration = 0.0,
                targetEarned = 0.0,
                purpose = "Descanso, almuerzo y recarga combustible/GNC. Evita quemar combustible en horas de tarifas bajas.",
                isPrimary = false
            ),
            ShiftScheduleBlock(
                name = "Turno Tarde/Noche (Pico)",
                timeRange = "17:30 - ${String.format(Locale.US, "%02d:%02d", turn2EndTotalMins / 60, turn2EndTotalMins % 60)}",
                hoursDuration = splitTurn2Hours,
                targetEarned = targetHourly * splitTurn2Hours,
                purpose = "Regreso a casa y ocio nocturno. Alta tarifa dinámica para completar tu meta de $targetFormatted.",
                isPrimary = true
            )
        )

        return StrategyDailyBlueprint(
            targetDailyIncome = targetDaily,
            targetHourlyRate = targetHourly,
            targetRatePerKm = targetKm,
            estimatedActiveHoursNeeded = activeHoursNeeded,
            estimatedTripsCount = estimatedTripsCount,
            averageNetPerTrip = avgNetPerTrip,
            earnedToday = earnedToday,
            tripsCompletedToday = tripsCompletedToday,
            remainingAmount = remainingAmount,
            progressPercent = progressPercent,
            hoursWorkedToday = hoursWorkedToday,
            currentPacePerHour = currentPacePerHour,
            pacingStatus = pacingStatus,
            pacingMessage = pacingMessage,
            shiftScheduleRecommendation = schedule
        )
    }

    /**
     * Evaluates a live offer against the target hourly pace (e.g. $20.000/h).
     */
    fun evaluateOfferAgainstGoal(
        trip: TripRecord,
        config: DriverConfig
    ): LiveTripPacingEvaluation {
        // Este evaluador alternativo también debe evaluar el importe BRUTO ofrecido,
        // nunca el neto contable. Los costos se descuentan al cerrar el día.
        val targetHourly = if (config.targetHourlyRate > 0) config.targetHourlyRate else DEFAULT_STRATEGY_HOURLY_RATE
        val ratePerHour = if (trip.durationMinutes > 0.0) {
            trip.grossFare / (trip.durationMinutes / 60.0)
        } else 0.0

        return when {
            ratePerHour >= targetHourly * 1.1 -> {
                LiveTripPacingEvaluation(
                    status = PacingStatus.AHEAD_OF_SCHEDULE,
                    badgeText = "🚀 IMPULSA META (${CurrencyFormatter.format(ratePerHour, config)}/h)",
                    badgeColorHex = 0xFF00E676,
                    explanation = "Este viaje supera ampliamente tu ritmo de ${CurrencyFormatter.format(targetHourly, config)}/h."
                )
            }
            ratePerHour >= targetHourly * 0.85 -> {
                LiveTripPacingEvaluation(
                    status = PacingStatus.ON_TRACK,
                    badgeText = "✔ EN RITMO (${CurrencyFormatter.format(ratePerHour, config)}/h)",
                    badgeColorHex = 0xFF38BDF8,
                    explanation = "Mantiene tu ritmo de trabajo hacia los ${CurrencyFormatter.format(config.dailyIncomeGoal, config)}."
                )
            }
            else -> {
                LiveTripPacingEvaluation(
                    status = PacingStatus.BEHIND_SCHEDULE,
                    badgeText = "⚠️ TE RETRASA (${CurrencyFormatter.format(ratePerHour, config)}/h)",
                    badgeColorHex = 0xFFEF4444,
                    explanation = "Rendimiento por hora muy bajo para tu objetivo de ${CurrencyFormatter.format(targetHourly, config)}/h."
                )
            }
        }
    }

    /**
     * Generates a 24-hour efficiency breakdown based on historical trips.
     */
    fun analyzeHourlyHeatmap(
        trips: List<TripRecord>,
        config: DriverConfig
    ): List<HourlySlotStats> {
        // El mapa histórico compara resultados NETOS con el ritmo NETO necesario
        // para alcanzar la meta diaria, no con el umbral BRUTO de las ofertas.
        val plannedHours = config.plannedDailyHours.coerceIn(2, 14).toDouble()
        val targetHourly = (config.dailyIncomeGoal.coerceAtLeast(0.0) / plannedHours)
            .takeIf { it > 0.0 } ?: (DEFAULT_STRATEGY_DAILY_GOAL / plannedHours)
        val cal = Calendar.getInstance()

        // Bucket trips by hour of day (0..23)
        val hourlyBuckets = Array(24) { mutableListOf<TripRecord>() }
        for (trip in trips) {
            if (!trip.countsAsCompletedTrip() || trip.profitPerHour <= 0) continue
            cal.timeInMillis = trip.timestamp
            val hour = cal.get(Calendar.HOUR_OF_DAY)
            if (hour in 0..23) {
                hourlyBuckets[hour].add(trip)
            }
        }

        return (0..23).map { hour ->
            val bucket = hourlyBuckets[hour]
            val tripCount = bucket.size
            val totalEarnings = bucket.sumOf { realizedNet(it) }
            val avgPerHour = if (bucket.isNotEmpty()) bucket.map { it.profitPerHour }.average() else 0.0
            val avgPerKm = if (bucket.isNotEmpty()) bucket.map { it.profitPerKm }.average() else 0.0

            val shiftName = when (hour) {
                in 6..9 -> "Pico Matutino"
                in 10..12 -> "Media Mañana"
                in 13..16 -> "Valle Tarde"
                in 17..20 -> "Pico Tarde/Noche"
                in 21..23 -> "Noche / Cenas"
                else -> "Madrugada"
            }

            val tier = when {
                tripCount == 0 -> {
                    // Provide intelligent baseline estimates based on ride-hailing industry heuristics if user has no data yet
                    when (hour) {
                        in 7..9, in 18..20 -> HourEfficiencyTier.HIGH_PROFIT
                        in 13..15 -> HourEfficiencyTier.DEAD_ZONE
                        else -> HourEfficiencyTier.UNEXPLORED
                    }
                }
                avgPerHour >= targetHourly * 0.95 -> HourEfficiencyTier.GOLD_MINE
                avgPerHour >= targetHourly * 0.75 -> HourEfficiencyTier.HIGH_PROFIT
                avgPerHour >= targetHourly * 0.50 -> HourEfficiencyTier.MODERATE
                else -> HourEfficiencyTier.DEAD_ZONE
            }

            val recommendation = when (tier) {
                HourEfficiencyTier.GOLD_MINE -> "¡Franja de Oro! Conectarse sin dudar. Concentrarse en viajes rápidos con dinámica."
                HourEfficiencyTier.HIGH_PROFIT -> "Alta rentabilidad. Buen flujo de pasajeros y poco tiempo de espera."
                HourEfficiencyTier.MODERATE -> "Rentabilidad media. Aceptar solo si el destino es hacia zona céntrica."
                HourEfficiencyTier.DEAD_ZONE -> "Horario de baja demanda. Evitar esperar sin viajes; ideal para cortar o cargar GNC."
                HourEfficiencyTier.UNEXPLORED -> "Franja sin registros suficientes aún. Registra viajes aquí para calibrar tus patrones."
            }

            val startLabel = String.format(Locale.US, "%02d:00", hour)
            val endLabel = String.format(Locale.US, "%02d:00", (hour + 1) % 24)

            HourlySlotStats(
                hourStart = hour,
                label = "$startLabel - $endLabel",
                shiftName = shiftName,
                tripCount = tripCount,
                totalEarnings = totalEarnings,
                avgEarningsPerHour = avgPerHour,
                avgEarningsPerKm = avgPerKm,
                tier = tier,
                recommendation = recommendation
            )
        }
    }

    /**
     * Analyzes performance across days of the week.
     */
    fun analyzeDaysOfWeek(
        trips: List<TripRecord>
    ): List<DayOfWeekStats> {
        val days = listOf(
            Calendar.MONDAY to "Lunes",
            Calendar.TUESDAY to "Martes",
            Calendar.WEDNESDAY to "Miércoles",
            Calendar.THURSDAY to "Jueves",
            Calendar.FRIDAY to "Viernes",
            Calendar.SATURDAY to "Sábado",
            Calendar.SUNDAY to "Domingo"
        )

        val cal = Calendar.getInstance()
        val completed = trips.filter { it.countsAsCompletedTrip() && realizedNet(it) > 0 }

        val list = days.map { (dayCal, name) ->
            val dayTrips = completed.filter {
                cal.timeInMillis = it.timestamp
                cal.get(Calendar.DAY_OF_WEEK) == dayCal
            }
            val count = dayTrips.size
            val total = dayTrips.sumOf { realizedNet(it) }
            val avgPerHour = if (dayTrips.isNotEmpty()) dayTrips.map { it.profitPerHour }.average() else 0.0

            DayOfWeekStats(
                dayIndex = dayCal,
                dayName = name,
                tripCount = count,
                totalEarned = total,
                avgEarnedPerDay = total,
                avgPerHour = avgPerHour,
                isBestDay = false
            )
        }

        val bestDay = list.maxByOrNull { it.avgPerHour }
        return list.map { it.copy(isBestDay = it == bestDay && it.tripCount > 0) }
    }

    private fun realizedNet(trip: TripRecord): Double {
        val collected = trip.actualCollectedFare
        return if (collected != null) {
            (collected - trip.totalCost).coerceAtLeast(0.0)
        } else {
            trip.netProfit.coerceAtLeast(0.0)
        }
    }
}
