package com.example.domain.analytics

import com.example.data.model.DailyShiftSummary
import com.example.data.model.DriverConfig
import com.example.data.model.MaintenanceLog
import com.example.data.model.TripRecord
import java.util.Calendar
import java.util.Locale

enum class ExpenseBucket {
    FUEL,
    OPERATING,
    MAINTENANCE
}

data class VehicleCostSummary(
    val realizedRevenue: Double,
    val shiftFuelCost: Double,
    val fuelLogsCost: Double,
    val effectiveFuelCost: Double,
    val operatingExpensesCost: Double,
    val maintenanceCost: Double,
    val estimatedWearCost: Double,
    val totalExplicitExpenses: Double,
    val netProfitAfterExplicitExpenses: Double,
    val completedTripsCount: Int,
    val completedKm: Double,
    val completedMinutes: Double,
    val hasKmData: Boolean,
    val hasDurationData: Boolean,
    val revenuePerKm: Double?,
    val netPerKm: Double?,
    val revenuePerHour: Double?,
    val netPerHour: Double?
)

/**
 * Consolida ingresos reales de viajes finalizados y gastos reales del vehículo
 * (combustible, gastos operativos y taller) evitando doble conteo de combustible
 * entre el cierre de jornada y los registros de carga del mismo día.
 */
object VehicleCostSummaryCalculator {

    private val FUEL_KEYWORDS = listOf(
        "combustible", "gnc", "nafta", "gasolina", "etanol", "carga", "electricidad", "bencina"
    )
    private val OPERATING_KEYWORDS = listOf(
        "peaje", "estacionamiento", "lavado", "gasto operativo", "operativo", "alquiler", "multa", "cochera"
    )

    fun classifyCategory(category: String): ExpenseBucket {
        val normalized = category.trim().lowercase(Locale.ROOT)
        return when {
            FUEL_KEYWORDS.any { normalized.contains(it) } -> ExpenseBucket.FUEL
            OPERATING_KEYWORDS.any { normalized.contains(it) } -> ExpenseBucket.OPERATING
            else -> ExpenseBucket.MAINTENANCE
        }
    }

    fun calculate(
        trips: List<TripRecord>,
        dailyShifts: List<DailyShiftSummary>,
        maintenanceLogs: List<MaintenanceLog>,
        range: LongRange,
        config: DriverConfig
    ): VehicleCostSummary {
        val completedTrips = trips.filter { it.countsAsCompletedTrip() && it.timestamp in range }
        val shiftsInRange = dailyShifts.filter { it.dateEpochMillis in range }
        val logsInRange = maintenanceLogs.filter { it.timestamp in range }

        val tripRevenue = sumConfirmedCollectedFares(completedTrips.map { it.actualCollectedFare })
        val shiftRevenue = shiftsInRange.sumOf { (it.totalEarnings + it.bonusEarnings).coerceAtLeast(0.0) }
        val realizedRevenue = maxOf(tripRevenue, shiftRevenue)

        val tripKm = completedTrips.sumOf { it.distanceKm.coerceAtLeast(0.0) }
        val shiftKm = shiftsInRange.sumOf { it.totalKm.coerceAtLeast(0.0) }
        val completedKm = maxOf(tripKm, shiftKm)

        val tripMinutes = completedTrips.sumOf { it.durationMinutes.coerceAtLeast(0.0) }
        val shiftMinutes = shiftsInRange.sumOf { (it.hoursWorked * 60.0).coerceAtLeast(0.0) }
        val completedMinutes = maxOf(tripMinutes, shiftMinutes)

        val completedCount = maxOf(completedTrips.size, shiftsInRange.sumOf { it.totalTrips })

        var fuelLogsCost = 0.0
        var operatingExpensesCost = 0.0
        var maintenanceCost = 0.0

        val fuelLogsByDay = HashMap<Int, Double>()
        val cal = Calendar.getInstance()
        fun dayKey(epoch: Long): Int {
            cal.timeInMillis = epoch
            return cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR)
        }

        for (log in logsInRange) {
            val cost = log.cost.coerceAtLeast(0.0)
            when (classifyCategory(log.category)) {
                ExpenseBucket.FUEL -> {
                    fuelLogsCost += cost
                    val dk = dayKey(log.timestamp)
                    fuelLogsByDay[dk] = (fuelLogsByDay[dk] ?: 0.0) + cost
                }
                ExpenseBucket.OPERATING -> operatingExpensesCost += cost
                ExpenseBucket.MAINTENANCE -> maintenanceCost += cost
            }
        }

        val shiftFuelByDay = HashMap<Int, Double>()
        var shiftFuelTotal = 0.0
        for (shift in shiftsInRange) {
            val f = shift.fuelExpense.coerceAtLeast(0.0)
            shiftFuelTotal += f
            val dk = dayKey(shift.dateEpochMillis)
            shiftFuelByDay[dk] = (shiftFuelByDay[dk] ?: 0.0) + f
        }

        val allFuelDays = fuelLogsByDay.keys + shiftFuelByDay.keys
        val effectiveFuelCost = allFuelDays.sumOf { dk ->
            maxOf(fuelLogsByDay[dk] ?: 0.0, shiftFuelByDay[dk] ?: 0.0)
        }

        val totalExplicitExpenses = effectiveFuelCost + operatingExpensesCost + maintenanceCost
        val netProfit = realizedRevenue - totalExplicitExpenses
        val estimatedWear = if (completedKm > 0.0) {
            completedKm * config.maintenanceCostPerKm.coerceAtLeast(0.0)
        } else {
            0.0
        }

        val hasKmData = completedKm > 0.0
        val hasDurationData = completedMinutes > 0.0

        return VehicleCostSummary(
            realizedRevenue = realizedRevenue,
            shiftFuelCost = shiftFuelTotal,
            fuelLogsCost = fuelLogsCost,
            effectiveFuelCost = effectiveFuelCost,
            operatingExpensesCost = operatingExpensesCost,
            maintenanceCost = maintenanceCost,
            estimatedWearCost = estimatedWear,
            totalExplicitExpenses = totalExplicitExpenses,
            netProfitAfterExplicitExpenses = netProfit,
            completedTripsCount = completedCount,
            completedKm = completedKm,
            completedMinutes = completedMinutes,
            hasKmData = hasKmData,
            hasDurationData = hasDurationData,
            revenuePerKm = if (hasKmData) realizedRevenue / completedKm else null,
            netPerKm = if (hasKmData) netProfit / completedKm else null,
            revenuePerHour = if (hasDurationData) realizedRevenue / (completedMinutes / 60.0) else null,
            netPerHour = if (hasDurationData) netProfit / (completedMinutes / 60.0) else null
        )
    }
}


/**
 * Suma exclusivamente cobros confirmados por el conductor.
 * grossFare es el importe ofrecido y nunca debe presentarse como dinero cobrado.
 */
internal fun sumConfirmedCollectedFares(fares: Iterable<Double?>): Double =
    fares.sumOf { it?.coerceAtLeast(0.0) ?: 0.0 }
