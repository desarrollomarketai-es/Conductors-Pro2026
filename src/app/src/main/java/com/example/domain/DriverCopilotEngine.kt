package com.example.domain

import com.example.data.model.DailyShiftSummary
import com.example.data.model.DriverConfig
import com.example.data.model.MaintenanceLog
import com.example.data.model.TripIncident
import com.example.data.model.TripRecord
import com.example.domain.analytics.PlatformGroup
import com.example.domain.analytics.StatsEngine
import com.example.domain.analytics.StatsPeriod
import com.example.domain.analytics.TripFilter
import com.example.domain.analytics.VehicleCostSummaryCalculator
import com.example.domain.analytics.startOfDay
import com.example.domain.geo.ZoneAnalytics
import java.util.Locale

data class CopilotResponse(
    val title: String,
    val answerText: String,
    val spokenText: String,
    val highlights: List<Pair<String, String>> = emptyList()
)

/**
 * Copiloto local determinístico para el conductor.
 * Responde consultas sobre jornada, rentabilidad neta, $/km, $/h, metas, plataformas,
 * horarios, zonas e incidentes leyendo los mismos registros reales de Room.
 */
object DriverCopilotEngine {

    val suggestedQuestions = listOf(
        "Resumen de hoy",
        "¿Cuál es mi ganancia neta?",
        "¿Cómo voy con mi meta?",
        "Comparar Uber vs DiDi vs Cabify",
        "Mejores horarios y días",
        "Zonas más rentables",
        "¿Tengo viajes pendientes o reclamos?"
    )

    fun answer(
        question: String,
        trips: List<TripRecord>,
        dailyShifts: List<DailyShiftSummary>,
        maintenanceLogs: List<MaintenanceLog>,
        incidents: List<TripIncident>,
        config: DriverConfig,
        nowMillis: Long = System.currentTimeMillis()
    ): CopilotResponse {
        val q = question.trim().lowercase(Locale.ROOT)
        return when {
            q.contains("meta") || q.contains("objetivo") || q.contains("bono") ->
                answerGoals(trips, dailyShifts, config)
            q.contains("zona") || q.contains("mapa") || q.contains("barrio") || q.contains("calor") ->
                answerZones(trips, config)
            q.contains("hora") || q.contains("horario") || q.contains("día") || q.contains("dia") || q.contains("cuando") ->
                answerSchedule(trips, config)
            q.contains("uber") || q.contains("didi") || q.contains("cabify") || q.contains("plataforma") || q.contains("compar") ->
                answerPlatforms(trips, config)
            q.contains("pendiente") || q.contains("reclamo") || q.contains("incidente") || q.contains("duplicado") || q.contains("revis") ->
                answerPendingAndIncidents(trips, incidents)
            q.contains("rentab") || q.contains("neta") || q.contains("neto") || q.contains("gasto") || q.contains("km") || q.contains("combustible") ->
                answerProfitability(trips, dailyShifts, maintenanceLogs, config, nowMillis)
            else ->
                answerTodaySummary(trips, dailyShifts, maintenanceLogs, incidents, config, nowMillis)
        }
    }

    private fun answerTodaySummary(
        trips: List<TripRecord>,
        dailyShifts: List<DailyShiftSummary>,
        maintenanceLogs: List<MaintenanceLog>,
        incidents: List<TripIncident>,
        config: DriverConfig,
        nowMillis: Long
    ): CopilotResponse {
        val todayStart = startOfDay(nowMillis)
        val todayRange = todayStart..nowMillis
        val todayStats = StatsEngine.compute(
            trips,
            TripFilter(period = StatsPeriod.CUSTOM, customStart = todayStart, customEnd = todayStart)
        )
        val costs = VehicleCostSummaryCalculator.calculate(trips, dailyShifts, maintenanceLogs, todayRange, config)
        val pendingReview = trips.count { it.needsReview }
        val openIncidents = incidents.count { !it.status.equals("RESUELTO", ignoreCase = true) }

        val revStr = CurrencyFormatter.format(costs.realizedRevenue, config)
        val netStr = CurrencyFormatter.format(costs.netProfitAfterExplicitExpenses, config)
        val expStr = CurrencyFormatter.format(costs.totalExplicitExpenses, config)
        val perKmStr = costs.revenuePerKm?.let { "${CurrencyFormatter.format(it, config)}/km" } ?: "Sin datos de km"
        val perHrStr = costs.revenuePerHour?.let { "${CurrencyFormatter.format(it, config)}/h" } ?: "Sin datos de duración"

        val answer = buildString {
            append("Hoy llevás ${costs.completedTripsCount} viajes finalizados con ingresos reales de $revStr. ")
            append("Descontando gastos registrados ($expStr), tu ganancia neta es $netStr. ")
            append("Rendimiento: $perKmStr · $perHrStr.")
            if (todayStats.accepted > todayStats.completed) {
                append(" Tenés ${todayStats.accepted - todayStats.completed} viaje(s) aceptados aún sin finalizar.")
            }
            if (pendingReview > 0 || openIncidents > 0) {
                append(" Atención: $pendingReview pendiente(s) de revisión y $openIncidents incidente(s) abierto(s).")
            }
        }
        return CopilotResponse(
            title = "Resumen de tu jornada",
            answerText = answer,
            spokenText = answer,
            highlights = listOf(
                "Finalizados" to "${costs.completedTripsCount}",
                "Cobrado" to revStr,
                "Gastos" to expStr,
                "Neta" to netStr
            )
        )
    }

    private fun answerProfitability(
        trips: List<TripRecord>,
        dailyShifts: List<DailyShiftSummary>,
        maintenanceLogs: List<MaintenanceLog>,
        config: DriverConfig,
        nowMillis: Long
    ): CopilotResponse {
        val weekRange = startOfDay(nowMillis - 6L * 86_400_000L)..nowMillis
        val todayRange = startOfDay(nowMillis)..nowMillis
        val todayCosts = VehicleCostSummaryCalculator.calculate(trips, dailyShifts, maintenanceLogs, todayRange, config)
        val weekCosts = VehicleCostSummaryCalculator.calculate(trips, dailyShifts, maintenanceLogs, weekRange, config)

        val todayNet = CurrencyFormatter.format(todayCosts.netProfitAfterExplicitExpenses, config)
        val weekNet = CurrencyFormatter.format(weekCosts.netProfitAfterExplicitExpenses, config)
        val fuelStr = CurrencyFormatter.format(weekCosts.effectiveFuelCost, config)
        val maintStr = CurrencyFormatter.format(weekCosts.maintenanceCost + weekCosts.operatingExpensesCost, config)
        val kmRate = weekCosts.netPerKm?.let { "${CurrencyFormatter.format(it, config)}/km" } ?: "Sin datos de km"

        val text = "Hoy tu ganancia neta real es $todayNet. En los últimos 7 días sumás $weekNet netos " +
            "(combustible: $fuelStr, taller y operativos: $maintStr). Promedio neto semanal por km: $kmRate."

        return CopilotResponse(
            title = "Rentabilidad neta y costos",
            answerText = text,
            spokenText = text,
            highlights = listOf(
                "Neta hoy" to todayNet,
                "Neta 7 días" to weekNet,
                "Combustible 7d" to fuelStr,
                "Neto $/km" to kmRate
            )
        )
    }

    private fun answerGoals(
        trips: List<TripRecord>,
        dailyShifts: List<DailyShiftSummary>,
        config: DriverConfig
    ): CopilotResponse {
        val daily = FinancialGoalManager.calculateProgress(config, dailyShifts, trips, overridePeriod = "DAILY")
        val weekly = FinancialGoalManager.calculateProgress(config, dailyShifts, trips, overridePeriod = "WEEKLY")

        val currDaily = CurrencyFormatter.format(daily.currentEarnings, config)
        val targetDaily = CurrencyFormatter.format(daily.targetAmount, config)
        val remDaily = CurrencyFormatter.format(daily.remainingAmount, config)
        val pct = String.format(Locale.US, "%.0f%%", daily.progressPercent)

        val tripsClause = if (daily.targetTrips > 0) {
            " Objetivo de viajes: ${daily.tripsCount}/${daily.targetTrips}."
        } else ""

        val bonusClause = if (config.bonusModeEnabled) {
            val tier = config.getCurrentTierProgress()
            " Misión de bonos: ${config.bonusCompletedTrips}/${config.totalBonusTargetTrips} viajes" +
                if (!tier.isCompleted) " (faltan ${tier.tripsRemainingForNextReward} para el próximo nivel)." else " (¡completa!)."
        } else ""

        val text = if (daily.isCompleted) {
            "¡Meta diaria cumplida ($pct)! Llevás $currDaily sobre $targetDaily.$tripsClause$bonusClause"
        } else {
            "Llevás $currDaily de tu meta de $targetDaily ($pct). Te faltan $remDaily" +
                (if (daily.estimatedTripsRemaining > 0) " (~${daily.estimatedTripsRemaining} viajes)." else ".") +
                tripsClause + bonusClause
        }

        return CopilotResponse(
            title = "Progreso de objetivos",
            answerText = text,
            spokenText = text,
            highlights = listOf(
                "Meta hoy" to "$pct ($currDaily)",
                "Falta hoy" to remDaily,
                "Meta semanal" to "${String.format(Locale.US, "%.0f%%", weekly.progressPercent)}",
                "Viajes hoy" to if (daily.targetTrips > 0) "${daily.tripsCount}/${daily.targetTrips}" else "${daily.tripsCount}"
            )
        )
    }

    private fun answerPlatforms(trips: List<TripRecord>, config: DriverConfig): CopilotResponse {
        val summary = StatsEngine.compute(trips, TripFilter(period = StatsPeriod.ALL_TIME))
        val targetPlatforms = summary.platforms.filter {
            it.group in setOf(PlatformGroup.UBER, PlatformGroup.DIDI, PlatformGroup.CABIFY, PlatformGroup.INDRIVE)
        }
        if (targetPlatforms.isEmpty()) {
            val msg = "Todavía no tenés viajes registrados por plataforma para comparar."
            return CopilotResponse("Comparativa por plataforma", msg, msg)
        }
        val best = targetPlatforms.maxByOrNull { it.earnings.realized }
        val lines = targetPlatforms.joinToString(" | ") { p ->
            val rev = CurrencyFormatter.format(p.earnings.realized, config)
            "${p.group.label}: ${p.completed} fin. ($rev)"
        }
        val bestLabel = best?.let {
            " La que más ingresos reales te generó fue ${it.group.label} con ${CurrencyFormatter.format(it.earnings.realized, config)}."
        } ?: ""
        val text = "Comparativa acumulada: $lines.$bestLabel"
        return CopilotResponse(
            title = "Uber vs DiDi vs Cabify",
            answerText = text,
            spokenText = text,
            highlights = targetPlatforms.take(4).map {
                it.group.label to "${it.completed} fin · ${CurrencyFormatter.format(it.earnings.realized, config)}"
            }
        )
    }

    private fun answerSchedule(trips: List<TripRecord>, config: DriverConfig): CopilotResponse {
        val hours = StrategyEngine.analyzeHourlyHeatmap(trips, config)
            .filter { it.tripCount > 0 }
            .sortedByDescending { it.avgEarningsPerHour }
        val days = StrategyEngine.analyzeDaysOfWeek(trips)
            .filter { it.tripCount > 0 }
            .sortedByDescending { it.avgPerHour }

        if (hours.isEmpty()) {
            val msg = "Aún no hay viajes finalizados con duración para calcular tus mejores horarios reales."
            return CopilotResponse("Mejores horarios y días", msg, msg)
        }

        val topHour = hours.first()
        val topDay = days.firstOrNull()
        val hourStr = "${topHour.label} (${CurrencyFormatter.format(topHour.avgEarningsPerHour, config)}/h)"
        val dayStr = topDay?.let { "${it.dayName} (${CurrencyFormatter.format(it.avgPerHour, config)}/h)" } ?: "Sin datos"

        val text = "Tu franja horaria más rentable registrada es $hourStr (${topHour.tripCount} viajes). " +
            if (topDay != null) "Tu mejor día de la semana es $dayStr." else ""

        return CopilotResponse(
            title = "Horarios y días más rentables",
            answerText = text,
            spokenText = text,
            highlights = buildList {
                add("Mejor franja" to topHour.label)
                add("Rendimiento" to "${CurrencyFormatter.format(topHour.avgEarningsPerHour, config)}/h")
                if (topDay != null) add("Mejor día" to topDay.dayName)
            }
        )
    }

    private fun answerZones(trips: List<TripRecord>, config: DriverConfig): CopilotResponse {
        val analysis = ZoneAnalytics.analyze(trips, maxZones = 4)
        if (analysis.topProfitableZones.isEmpty()) {
            val msg = "No hay viajes finalizados con coordenadas válidas todavía. Activá el GPS en Viajes o ejecutá 'Geocodificar pendientes' para analizar zonas."
            return CopilotResponse("Zonas más rentables", msg, msg)
        }
        val top = analysis.topProfitableZones.first()
        val revStr = CurrencyFormatter.format(top.totalRealizedRevenue, config)
        val text = "Tu zona más rentable es ${top.label} con ${top.completedTrips} viajes finalizados y $revStr acumulados."
        return CopilotResponse(
            title = "Top zonas reales",
            answerText = text,
            spokenText = text,
            highlights = analysis.topProfitableZones.take(4).map { z ->
                z.label.take(20) to "${z.completedTrips}v · ${CurrencyFormatter.format(z.totalRealizedRevenue, config)}"
            }
        )
    }

    private fun answerPendingAndIncidents(
        trips: List<TripRecord>,
        incidents: List<TripIncident>
    ): CopilotResponse {
        val needsReview = trips.count { it.needsReview }
        val activeUnfinished = trips.count { com.example.hub.engine.TripLifecycle.isActive(it.state) }
        val duplicates = trips.count { it.isManual && it.matchedTripId > 0L && !it.manualMatchConfirmed }
        val openIncidents = incidents.count { !it.status.equals("RESUELTO", ignoreCase = true) }

        val text = if (needsReview == 0 && activeUnfinished == 0 && duplicates == 0 && openIncidents == 0) {
            "Todo está al día: no tenés viajes pendientes de revisión, duplicados sin resolver ni incidentes abiertos."
        } else {
            "Tenés $activeUnfinished viaje(s) en operación, $needsReview pendiente(s) de confirmación/revisión, $duplicates posible(s) duplicado(s) y $openIncidents incidente(s)/reclamo(s) abierto(s)."
        }

        return CopilotResponse(
            title = "Estado de pendientes e incidentes",
            answerText = text,
            spokenText = text,
            highlights = listOf(
                "En operación" to "$activeUnfinished",
                "Por revisar" to "$needsReview",
                "Duplicados" to "$duplicates",
                "Incidentes" to "$openIncidents"
            )
        )
    }
}
