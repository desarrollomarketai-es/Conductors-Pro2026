package com.example.domain

import com.example.data.model.DailyShiftSummary
import com.example.data.model.DriverConfig
import com.example.data.model.TripRecord
import com.example.domain.analytics.countsAsCompletedTrip
import java.util.Calendar

data class FinancialGoalProgress(
    val period: String, // "DAILY" or "WEEKLY"
    val targetAmount: Double,
    val currentEarnings: Double,
    val remainingAmount: Double,
    val progressPercent: Double,
    val progressFraction: Float, // 0.0f to 1.0f
    val isCompleted: Boolean,
    val surplusAmount: Double,
    val tripsCount: Int,
    val averagePerTrip: Double,
    val estimatedTripsRemaining: Int,
    val targetTrips: Int = 0,
    val tripsRemaining: Int = 0,
    val tripsProgressPercent: Double = 0.0,
    val isTripsCompleted: Boolean = false
)

object FinancialGoalManager {

    /** Meta diaria/semanal = resultado NETO realizado, no tarifa bruta ofrecida. */
    private fun realizedNet(trip: TripRecord): Double = if (trip.actualCollectedFare != null) {
        (trip.actualCollectedFare - trip.totalCost).coerceAtLeast(0.0)
    } else {
        trip.netProfit.coerceAtLeast(0.0)
    }

    fun calculateProgress(
        config: DriverConfig,
        dailyShifts: List<DailyShiftSummary>,
        trips: List<TripRecord>,
        overridePeriod: String? = null
    ): FinancialGoalProgress {
        val activePeriod = (overridePeriod ?: config.goalPeriod).uppercase()
        val isWeekly = activePeriod == "WEEKLY"
        val target = if (isWeekly) config.weeklyIncomeGoal else config.dailyIncomeGoal
        val targetTrips = if (isWeekly) config.weeklyTripsGoal else config.dailyTripsGoal

        val now = Calendar.getInstance()
        val currentYear = now.get(Calendar.YEAR)
        val currentDayOfYear = now.get(Calendar.DAY_OF_YEAR)

        val cal = Calendar.getInstance()
        fun isSameDayAsToday(epochMillis: Long): Boolean {
            cal.timeInMillis = epochMillis
            return cal.get(Calendar.YEAR) == currentYear && cal.get(Calendar.DAY_OF_YEAR) == currentDayOfYear
        }

        val (currentEarnings, tripsCount) = if (isWeekly) {
            val weekCal = Calendar.getInstance().apply {
                firstDayOfWeek = Calendar.MONDAY
                set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val startOfWeek = weekCal.timeInMillis

            val weekShifts = dailyShifts.filter { it.dateEpochMillis >= startOfWeek }
            // Solo viajes FINALIZADOS cuentan como realizados e ingresos efectivos
            val weekTrips = trips.filter { it.countsAsCompletedTrip() && it.timestamp >= startOfWeek }

            // Group by day key (Year * 1000 + DayOfYear) to avoid duplication between daily shifts and OCR trips
            val allDayKeys = mutableSetOf<Int>()
            weekShifts.forEach {
                cal.timeInMillis = it.dateEpochMillis
                allDayKeys.add(cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR))
            }
            weekTrips.forEach {
                cal.timeInMillis = it.timestamp
                allDayKeys.add(cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR))
            }

            var sumEarnings = 0.0
            var sumTrips = 0

            for (dayKey in allDayKeys) {
                val dayShifts = weekShifts.filter {
                    cal.timeInMillis = it.dateEpochMillis
                    (cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR)) == dayKey
                }
                val dayTrips = weekTrips.filter {
                    cal.timeInMillis = it.timestamp
                    (cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR)) == dayKey
                }

                val shiftNet = dayShifts.sumOf { it.netProfit.coerceAtLeast(0.0) }
                val tripsNet = dayTrips.sumOf { realizedNet(it) } + dayShifts.sumOf { it.bonusEarnings.coerceAtLeast(0.0) }
                // Si existen viajes detallados, usar su neto más bonos; si no, usar el neto del cierre.
                sumEarnings += if (dayTrips.isNotEmpty()) tripsNet else shiftNet

                val shiftTrips = dayShifts.sumOf { it.totalTrips }
                val tripsTotal = dayTrips.size
                sumTrips += maxOf(shiftTrips, tripsTotal)
            }

            Pair(sumEarnings, sumTrips)
        } else {
            // Daily: Today's shifts & today's FINALIZADA trips
            val todayShifts = dailyShifts.filter { isSameDayAsToday(it.dateEpochMillis) }
            val todayTrips = trips.filter { it.countsAsCompletedTrip() && isSameDayAsToday(it.timestamp) }

            val shiftNet = todayShifts.sumOf { it.netProfit.coerceAtLeast(0.0) }
            val tripsNet = todayTrips.sumOf { realizedNet(it) } + todayShifts.sumOf { it.bonusEarnings.coerceAtLeast(0.0) }
            val earnings = if (todayTrips.isNotEmpty()) tripsNet else shiftNet

            val shiftTrips = todayShifts.sumOf { it.totalTrips }
            val tripsTotal = todayTrips.size
            val totalTrips = maxOf(shiftTrips, tripsTotal)

            Pair(earnings, totalTrips)
        }

        val safeTarget = if (target > 0.0) target else 1.0
        val remaining = maxOf(0.0, target - currentEarnings)
        val surplus = maxOf(0.0, currentEarnings - target)
        val isCompleted = currentEarnings >= target && target > 0.0
        val percent = if (target > 0.0) (currentEarnings / target) * 100.0 else 0.0
        val fraction = (currentEarnings / safeTarget).toFloat().coerceIn(0.0f, 1.0f)

        val avgPerTrip = if (tripsCount > 0) currentEarnings / tripsCount else 0.0
        val estimatedRemaining = if (remaining > 0.0) {
            if (avgPerTrip > 0.0) {
                kotlin.math.ceil(remaining / avgPerTrip).toInt()
            } else {
                -1
            }
        } else {
            0
        }

        val safeTargetTrips = targetTrips.coerceAtLeast(0)
        val tripsRemaining = if (safeTargetTrips > 0) maxOf(0, safeTargetTrips - tripsCount) else 0
        val tripsPercent = if (safeTargetTrips > 0) (tripsCount.toDouble() / safeTargetTrips) * 100.0 else 0.0
        val tripsDone = safeTargetTrips > 0 && tripsCount >= safeTargetTrips

        return FinancialGoalProgress(
            period = if (isWeekly) "WEEKLY" else "DAILY",
            targetAmount = target,
            currentEarnings = currentEarnings,
            remainingAmount = remaining,
            progressPercent = percent,
            progressFraction = fraction,
            isCompleted = isCompleted,
            surplusAmount = surplus,
            tripsCount = tripsCount,
            averagePerTrip = avgPerTrip,
            estimatedTripsRemaining = estimatedRemaining,
            targetTrips = safeTargetTrips,
            tripsRemaining = tripsRemaining,
            tripsProgressPercent = tripsPercent,
            isTripsCompleted = tripsDone
        )
    }
}
