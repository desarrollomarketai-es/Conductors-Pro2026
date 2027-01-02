package com.example.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import com.example.data.model.TripRecord
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.QueryStats
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.app.DatePickerDialog
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.model.DailyShiftSummary
import com.example.data.model.DriverConfig
import com.example.domain.CurrencyFormatter
import com.example.ui.components.EmptyScannedTripsCard
import com.example.ui.components.FinancialGoalCard
import com.example.ui.components.FinancialGoalDialog
import com.example.ui.components.ScannedSubFilter
import com.example.ui.components.ScannedTripItemCard
import com.example.ui.components.ScannedTripsAnalyticsView
import com.example.ui.components.ShiftCalendarView
import com.example.ui.components.StrategyPlannerView
import com.example.ui.viewmodel.AppViewModel
import com.example.domain.analytics.VehicleCostSummaryCalculator
import com.example.domain.analytics.countsAsCompletedTrip
import com.example.domain.analytics.statsPeriodBounds
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * El período vive en `domain.analytics` para compartirse con Viajes y Mapa.
 * El alias conserva las referencias existentes de esta pantalla y de los tests.
 */
typealias StatsPeriod = com.example.domain.analytics.StatsPeriod

// Data class holding unified totals for StatisticsScreen
data class UnifiedStatsTotals(
    val totalEarnings: Double = 0.0,
    val totalKm: Double = 0.0,
    val totalFuel: Double = 0.0,
    val totalHours: Double = 0.0,
    val totalTrips: Int = 0,
    val netProfit: Double = 0.0,
    val totalVehicleKm: Double = 0.0,
    val totalDeadKm: Double = 0.0,
    val totalBonus: Double = 0.0,
    val uberEarnings: Double = 0.0,
    val uberKm: Double = 0.0,
    val uberTrips: Int = 0,
    val didiEarnings: Double = 0.0,
    val didiKm: Double = 0.0,
    val didiTrips: Int = 0,
    val cabifyEarnings: Double = 0.0,
    val cabifyKm: Double = 0.0,
    val cabifyTrips: Int = 0,
    val indriveEarnings: Double = 0.0,
    val indriveKm: Double = 0.0,
    val indriveTrips: Int = 0,
    val otherEarnings: Double = 0.0,
    val otherKm: Double = 0.0,
    val otherTrips: Int = 0
)

/**
 * Origen de las cifras para que la UI pueda mostrar las fuentes por separado.
 * El total siempre es la unión por día: nunca suma el cierre y el HUB del
 * mismo viaje dos veces.
 */
private data class SourceComparison(
    val shiftsEarnings: Double,
    val shiftsTrips: Int,
    val hubEarnings: Double,
    val hubTrips: Int,
    val usedEarnings: Double,
    val usedTrips: Int
)

private operator fun UnifiedStatsTotals.plus(other: UnifiedStatsTotals) = UnifiedStatsTotals(
    totalEarnings = totalEarnings + other.totalEarnings,
    totalKm = totalKm + other.totalKm,
    totalFuel = totalFuel + other.totalFuel,
    totalHours = totalHours + other.totalHours,
    totalTrips = totalTrips + other.totalTrips,
    netProfit = netProfit + other.netProfit,
    totalVehicleKm = totalVehicleKm + other.totalVehicleKm,
    totalDeadKm = totalDeadKm + other.totalDeadKm,
    totalBonus = totalBonus + other.totalBonus,
    uberEarnings = uberEarnings + other.uberEarnings,
    uberKm = uberKm + other.uberKm,
    uberTrips = uberTrips + other.uberTrips,
    didiEarnings = didiEarnings + other.didiEarnings,
    didiKm = didiKm + other.didiKm,
    didiTrips = didiTrips + other.didiTrips,
    cabifyEarnings = cabifyEarnings + other.cabifyEarnings,
    cabifyKm = cabifyKm + other.cabifyKm,
    cabifyTrips = cabifyTrips + other.cabifyTrips,
    indriveEarnings = indriveEarnings + other.indriveEarnings,
    indriveKm = indriveKm + other.indriveKm,
    indriveTrips = indriveTrips + other.indriveTrips,
    otherEarnings = otherEarnings + other.otherEarnings,
    otherKm = otherKm + other.otherKm,
    otherTrips = otherTrips + other.otherTrips
)

private fun tripsTotals(trips: List<TripRecord>): UnifiedStatsTotals {
    if (trips.isEmpty()) return UnifiedStatsTotals()
    val uber = trips.filter { it.platform.equals("Uber", ignoreCase = true) }
    val didi = trips.filter { it.platform.equals("DiDi", ignoreCase = true) }
    val cabify = trips.filter { it.platform.equals("Cabify", ignoreCase = true) }
    val indrive = trips.filter {
        it.platform.equals("aRemo", true) || it.platform.equals("inDrive", true)
    }
    val other = trips.filter {
        !it.platform.equals("Uber", true) && !it.platform.equals("DiDi", true) &&
            !it.platform.equals("Cabify", true) &&
            !it.platform.equals("aRemo", true) && !it.platform.equals("inDrive", true)
    }
    // Prioriza el cobro real confirmado; si no existe, usa el bruto ofrecido
    // como estimación. El desglose real vs estimado está en la tarjeta
    // "DINERO REAL VS ESTIMADO", que nunca mezcla ambos conceptos.
    fun TripRecord.realizedOrEstimated(): Double = actualCollectedFare?.let {
        it + platformCompensationReceived.coerceAtLeast(0.0)
    } ?: grossFare

    val earn = trips.sumOf { it.realizedOrEstimated() }
    val km = trips.sumOf { it.distanceKm }
    val fuel = trips.sumOf { it.fuelCost }
    return UnifiedStatsTotals(
        totalEarnings = earn,
        totalKm = km,
        totalFuel = fuel,
        totalHours = trips.sumOf { it.durationMinutes } / 60.0,
        totalTrips = trips.size,
        netProfit = earn - fuel,
        totalVehicleKm = km,
        totalDeadKm = 0.0,
        totalBonus = 0.0,
        uberEarnings = uber.sumOf { it.realizedOrEstimated() },
        uberKm = uber.sumOf { it.distanceKm },
        uberTrips = uber.size,
        didiEarnings = didi.sumOf { it.realizedOrEstimated() },
        didiKm = didi.sumOf { it.distanceKm },
        didiTrips = didi.size,
        cabifyEarnings = cabify.sumOf { it.realizedOrEstimated() },
        cabifyKm = cabify.sumOf { it.distanceKm },
        cabifyTrips = cabify.size,
        indriveEarnings = indrive.sumOf { it.realizedOrEstimated() },
        indriveKm = indrive.sumOf { it.distanceKm },
        indriveTrips = indrive.size,
        otherEarnings = other.sumOf { it.realizedOrEstimated() },
        otherKm = other.sumOf { it.distanceKm },
        otherTrips = other.size
    )
}

private fun shiftsTotals(shifts: List<DailyShiftSummary>): UnifiedStatsTotals {
    if (shifts.isEmpty()) return UnifiedStatsTotals()
    val earn = shifts.sumOf { it.totalEarnings }
    val fuel = shifts.sumOf { it.fuelExpense }
    val bonus = shifts.sumOf { it.bonusEarnings }
    return UnifiedStatsTotals(
        totalEarnings = earn,
        totalKm = shifts.sumOf { it.totalKm },
        totalFuel = fuel,
        totalHours = shifts.sumOf { it.hoursWorked },
        totalTrips = shifts.sumOf { it.totalTrips },
        netProfit = (earn + bonus) - fuel,
        totalVehicleKm = shifts.sumOf { it.effectiveVehicleKm },
        totalDeadKm = shifts.sumOf { it.effectiveDeadKm },
        totalBonus = bonus,
        uberEarnings = shifts.sumOf { it.uberEarnings },
        uberKm = shifts.sumOf { it.uberKm },
        uberTrips = shifts.sumOf { it.uberTrips },
        didiEarnings = shifts.sumOf { it.didiEarnings },
        didiKm = shifts.sumOf { it.didiKm },
        didiTrips = shifts.sumOf { it.didiTrips },
        cabifyEarnings = shifts.sumOf { it.cabifyEarnings },
        cabifyKm = shifts.sumOf { it.cabifyKm },
        cabifyTrips = shifts.sumOf { it.cabifyTrips },
        indriveEarnings = shifts.sumOf { it.indriveEarnings },
        indriveKm = shifts.sumOf { it.indriveKm },
        indriveTrips = shifts.sumOf { it.indriveTrips },
        otherEarnings = shifts.sumOf { it.otherEarnings },
        otherKm = shifts.sumOf { it.otherKm },
        otherTrips = shifts.sumOf { it.otherTrips }
    )
}

private fun dayKey(epochMillis: Long): String {
    val cal = java.util.Calendar.getInstance().apply { timeInMillis = epochMillis }
    return "${cal.get(java.util.Calendar.YEAR)}-${cal.get(java.util.Calendar.DAY_OF_YEAR)}"
}

/**
 * Une cierres diarios y viajes finalizados del HUB sin doble conteo:
 * - Día con un cierre real cargado: manda el cierre y no se suman viajes del
 *   HUB de ese día (el cierre ya los resume).
 * - Día con solo un gasto rápido (fuel, sin ingresos ni viajes): se suman los
 *   viajes del HUB más ese gasto, sin descartar los viajes anteriores.
 * - Día sin cierre: manda el HUB.
 * Un mismo viaje nunca se suma dos veces.
 */
internal fun combineSources(
    shifts: List<DailyShiftSummary>,
    trips: List<TripRecord>
): UnifiedStatsTotals {
    val shiftsByDay = shifts.groupBy { dayKey(it.dateEpochMillis) }
    val tripsByDay = trips.groupBy { dayKey(it.timestamp) }
    val days = shiftsByDay.keys + tripsByDay.keys
    return days.fold(UnifiedStatsTotals()) { acc, day ->
        val dayShifts = shiftsByDay[day].orEmpty()
        val dayTrips = tripsByDay[day].orEmpty()
        val hasRealShift = dayShifts.any {
            it.totalEarnings != 0.0 || it.totalTrips > 0 ||
                it.totalKm > 0.0 || it.hoursWorked > 0.0
        }
        acc + if (hasRealShift) {
            shiftsTotals(dayShifts)
        } else {
            shiftsTotals(dayShifts) + tripsTotals(dayTrips)
        }
    }
}

@Composable
fun StatisticsScreen(viewModel: AppViewModel) {
    val context = LocalContext.current
    val dailyShifts by viewModel.dailyShifts.collectAsState()
    val trips by viewModel.trips.collectAsState()
    val maintenanceLogs by viewModel.maintenanceLogs.collectAsState()
    val workSessions by viewModel.workSessions.collectAsState()
    val config by viewModel.config.collectAsState()
    val lang = config.language

    var selectedPeriod by remember { mutableStateOf(StatsPeriod.WEEK) }
    var scannedSubFilter by remember { mutableStateOf(ScannedSubFilter.ALL) }
    var showShiftDialog by remember { mutableStateOf(false) }
    var showGoalDialog by remember { mutableStateOf(false) }
    var showClearOcrDialog by remember { mutableStateOf(false) }
    var shiftToEdit by remember { mutableStateOf<DailyShiftSummary?>(null) }
    var shiftToDelete by remember { mutableStateOf<DailyShiftSummary?>(null) }
    var compensationTripToReview by remember { mutableStateOf<TripRecord?>(null) }
    var compensationAmountInput by remember { mutableStateOf("") }
    var customShiftDateEpoch by remember { mutableStateOf<Long?>(null) }
    var customShiftDateFormatted by remember { mutableStateOf<String?>(null) }
    var customStartEpoch by remember { mutableStateOf<Long?>(null) }
    var customEndEpoch by remember { mutableStateOf<Long?>(null) }

    val periodRange = remember(selectedPeriod, customStartEpoch, customEndEpoch) {
        statsPeriodBounds(selectedPeriod, customStartEpoch, customEndEpoch)
    }

    // Filter shifts according to period
    val filteredShifts = remember(dailyShifts, periodRange) {
        dailyShifts.filter { it.dateEpochMillis in periodRange }
    }

    // Viajes finalizados del período: solo estos cuentan como realizados.
    // Un registro manual vinculado a una detección automática queda fuera
    // mientras el conductor no confirme que no es un duplicado.
    val periodAcceptedTrips = remember(trips, periodRange) {
        trips.filter { it.countsAsCompletedTrip() && it.timestamp in periodRange }
    }

    // Aceptados/asignados/en curso: ingresos estimados, todavía no confirmados.
    val periodCompensationTrips = remember(periodAcceptedTrips) {
        periodAcceptedTrips.filter {
            val paid = it.actualCollectedFare
            paid != null && it.grossFare > paid && it.platformCompensationStatus != "NONE"
        }.sortedByDescending { it.finalizedAt.takeIf { value -> value > 0L } ?: it.timestamp }
    }

    val periodPendingTrips = remember(trips, periodRange) {
        trips.filter {
            com.example.hub.engine.TripLifecycle.isActive(it.state) &&
                it.timestamp in periodRange
        }
    }

    // Todos los registros del período (incluye rechazos y pérdidas) para que el
    // motor calcule tasas y actividad sin inventar importes.
    val periodAllTrips = remember(trips, periodRange) {
        trips.filter { it.timestamp in periodRange }
    }
    val smartStats = remember(periodAllTrips) {
        com.example.domain.analytics.StatsEngine.computeFiltered(periodAllTrips)
    }

    // Sesiones de escaneo del período. No son "tiempo conectado a una
    // plataforma" ni "tiempo de trabajo": solo el tiempo en que la app estuvo
    // observando ofertas. `WorkSessionStats` recorta cada sesión al rango.
    val sessionStats = remember(workSessions, periodRange) {
        com.example.domain.analytics.WorkSessionStats.summarize(
            sessions = workSessions,
            periodStart = periodRange.first,
            periodEnd = periodRange.last
        )
    }
    val scanningMinutes = sessionStats.scanningMinutes
    val openSessions = sessionStats.openSessions

    // Unión por día de cierres diarios y viajes finalizados del HUB: el total
    // nunca suma dos veces el mismo viaje. Si el día tiene cierre cargado, se
    // usa el cierre y solo se agregan viajes posteriores a ese cierre; si no
    // hay cierre, se usan los viajes finalizados del HUB.
    val combinedTotals = remember(filteredShifts, periodAcceptedTrips, config) {
        combineSources(filteredShifts, periodAcceptedTrips)
    }

    val vehicleCostSummary = remember(trips, dailyShifts, maintenanceLogs, periodRange, config) {
        VehicleCostSummaryCalculator.calculate(
            trips = trips,
            dailyShifts = dailyShifts,
            maintenanceLogs = maintenanceLogs,
            range = periodRange,
            config = config
        )
    }

    val sourceComparison = remember(filteredShifts, periodAcceptedTrips) {
        val shiftTotals = shiftsTotals(filteredShifts)
        val hubTotals = tripsTotals(periodAcceptedTrips)
        val used = combineSources(filteredShifts, periodAcceptedTrips)
        SourceComparison(
            shiftsEarnings = shiftTotals.totalEarnings,
            shiftsTrips = shiftTotals.totalTrips,
            hubEarnings = hubTotals.totalEarnings,
            hubTrips = hubTotals.totalTrips,
            usedEarnings = used.totalEarnings,
            usedTrips = used.totalTrips
        )
    }

    val totalEarnings    = combinedTotals.totalEarnings
    val totalKm          = combinedTotals.totalKm
    val totalFuel        = vehicleCostSummary.effectiveFuelCost
    val totalHours       = combinedTotals.totalHours
    val totalTrips       = combinedTotals.totalTrips
    val netProfit        = (totalEarnings + combinedTotals.totalBonus) - vehicleCostSummary.totalExplicitExpenses

    val avgEarningsPerKm = if (totalKm > 0) totalEarnings / totalKm else 0.0
    val avgNetPerKm = if (totalKm > 0) netProfit / totalKm else 0.0
    val avgEarningsPerHour = if (totalHours > 0) totalEarnings / totalHours else 0.0

    val totalVehicleKm      = combinedTotals.totalVehicleKm
    val totalDeadKm         = combinedTotals.totalDeadKm
    val deadKmPercent       = if (totalVehicleKm > 0) ((totalDeadKm / totalVehicleKm) * 100.0).toDouble() else 0.0
    val productiveKmPercent = if (totalVehicleKm > 0) ((totalKm / totalVehicleKm) * 100.0).toDouble() else 0.0
    val avgEarningsPerCarKm = if (totalVehicleKm > 0) totalEarnings / totalVehicleKm else avgEarningsPerKm
    val avgNetPerCarKm      = if (totalVehicleKm > 0) netProfit / totalVehicleKm else avgNetPerKm

    val uberEarnings = combinedTotals.uberEarnings
    val uberKm       = combinedTotals.uberKm
    val uberTrips    = combinedTotals.uberTrips

    val didiEarnings = combinedTotals.didiEarnings
    val didiKm       = combinedTotals.didiKm
    val didiTrips    = combinedTotals.didiTrips

    val cabifyEarnings = combinedTotals.cabifyEarnings
    val cabifyKm       = combinedTotals.cabifyKm
    val cabifyTrips    = combinedTotals.cabifyTrips

    val indriveEarnings = combinedTotals.indriveEarnings
    val indriveKm       = combinedTotals.indriveKm
    val indriveTrips    = combinedTotals.indriveTrips

    val otherEarnings = combinedTotals.otherEarnings
    val otherKm       = combinedTotals.otherKm
    val otherTrips    = combinedTotals.otherTrips

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Spacer(modifier = Modifier.height(8.dp))
                // Title & Action Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = when (lang) {
                                "en" -> "Earnings & Shift Statistics"
                                "pt" -> "Estatísticas & Fechamento"
                                else -> "Estadísticas y Cierres Diarios"
                            },
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Black
                        )
                        Text(
                            text = when (lang) {
                                "en" -> "Track profits and kilometers by app"
                                "pt" -> "Controle ganhos e quilômetros por app"
                                else -> "Controla ganancias y km por cada aplicación"
                            },
                            color = Color(0xFF94A3B8),
                            fontSize = 12.sp
                        )
                    }
                }
            }

            // Fuentes comparables: cierres diarios vs viajes finalizados del HUB.
            // No se suman entre sí en la misma columna; el total ya resuelve la
            // unión por día para no contar dos veces.
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                    border = BorderStroke(1.dp, Color(0xFF1E293B))
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = when (lang) {
                                "en" -> "SOURCES (NO DOUBLE COUNTING)"
                                "pt" -> "FONTES (SEM CONTAGEM DUPLA)"
                                else -> "FUENTES (SIN DOBLE CONTEO)"
                            },
                            color = Color(0xFF94A3B8),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth()) {
                            SourceStatColumn(
                                title = when (lang) {
                                    "en" -> "Daily close"
                                    "pt" -> "Fechamento"
                                    else -> "Cierre diario"
                                },
                                earnings = sourceComparison.shiftsEarnings,
                                trips = sourceComparison.shiftsTrips,
                                color = Color(0xFF38BDF8),
                                config = config,
                                modifier = Modifier.weight(1f)
                            )
                            SourceStatColumn(
                                title = when (lang) {
                                    "en" -> "HUB finished"
                                    "pt" -> "HUB finalizados"
                                    else -> "HUB finalizados"
                                },
                                earnings = sourceComparison.hubEarnings,
                                trips = sourceComparison.hubTrips,
                                color = Color(0xFF00E676),
                                config = config,
                                modifier = Modifier.weight(1f)
                            )
                            SourceStatColumn(
                                title = when (lang) {
                                    "en" -> "Used total"
                                    "pt" -> "Total usado"
                                    else -> "Total usado"
                                },
                                earnings = sourceComparison.usedEarnings,
                                trips = sourceComparison.usedTrips,
                                color = Color(0xFFFFD700),
                                config = config,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = when (lang) {
                                "en" -> "If a day has a daily close, its trips are not added again."
                                "pt" -> "Se um dia tem fechamento, seus viagens não são somadas de novo."
                                else -> "Si un día tiene cierre cargado, sus viajes no se vuelven a sumar."
                            },
                            color = Color(0xFF64748B),
                            fontSize = 9.sp
                        )
                    }
                }
            }

            // Resumen confirmado vs estimado. Lo ofrecido no es ingreso realizado.
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                    border = BorderStroke(1.dp, Color(0xFF1E293B))
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = when (lang) {
                                "en" -> "REAL MONEY VS ESTIMATE"
                                "pt" -> "DINHEIRO REAL VS ESTIMATIVA"
                                else -> "DINERO REAL VS ESTIMADO"
                            },
                            color = Color(0xFF94A3B8),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth()) {
                            SummaryMetric(
                                title = when (lang) {
                                    "en" -> "Confirmed"
                                    "pt" -> "Confirmado"
                                    else -> "Confirmado"
                                },
                                value = CurrencyFormatter.format(smartStats.earnings.confirmed, config),
                                subtitle = "${smartStats.confirmedShare.toInt()}% de lo realizado",
                                color = Color(0xFF00E676),
                                modifier = Modifier.weight(1f)
                            )
                            SummaryMetric(
                                title = when (lang) {
                                    "en" -> "Finished, unconfirmed"
                                    "pt" -> "Terminado, sem confirmar"
                                    else -> "Terminado sin confirmar"
                                },
                                value = CurrencyFormatter.format(
                                    smartStats.earnings.estimatedCompleted,
                                    config
                                ),
                                subtitle = "estimado",
                                color = Color(0xFFF59E0B),
                                modifier = Modifier.weight(1f)
                            )
                            SummaryMetric(
                                title = when (lang) {
                                    "en" -> "In progress"
                                    "pt" -> "Em andamento"
                                    else -> "En curso"
                                },
                                value = CurrencyFormatter.format(
                                    smartStats.earnings.estimatedPending,
                                    config
                                ),
                                subtitle = "estimado",
                                color = Color(0xFF38BDF8),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = when (lang) {
                                "en" -> "Offers that are not assigned never add money."
                                "pt" -> "Ofertas NO ASIGNADAS nunca suman ingresos."
                                else -> "Las ofertas NO ASIGNADAS nunca suman ingresos."
                            },
                            color = Color(0xFF64748B),
                            fontSize = 9.sp
                        )
                    }
                }
            }

            // Actividad y rentabilidad: mismas filas para Viajes, Estadísticas y Mapa.
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                    border = BorderStroke(1.dp, Color(0xFF1E293B))
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = when (lang) {
                                "en" -> "ACTIVITY & PROFITABILITY"
                                "pt" -> "ATIVIDADE E RENTABILIDADE"
                                else -> "ACTIVIDAD Y RENTABILIDAD"
                            },
                            color = Color(0xFF94A3B8),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth()) {
                            SummaryMetric(
                                title = "Ofertas",
                                value = smartStats.offers.toString(),
                                subtitle = "en el período",
                                color = Color(0xFFE2E8F0),
                                modifier = Modifier.weight(1f)
                            )
                            SummaryMetric(
                                title = "Aceptadas",
                                value = smartStats.accepted.toString(),
                                subtitle = "${smartStats.acceptanceRate.toInt()}%",
                                color = Color(0xFF38BDF8),
                                modifier = Modifier.weight(1f)
                            )
                            SummaryMetric(
                                title = "NO ASIGNADOS",
                                value = smartStats.notAssigned.toString(),
                                subtitle = "${if (smartStats.offers > 0) (smartStats.notAssigned * 100 / smartStats.offers) else 0}% de ofertas",
                                color = Color(0xFFF97316),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(modifier = Modifier.fillMaxWidth()) {
                            SummaryMetric(
                                title = "Realizados",
                                value = smartStats.completed.toString(),
                                subtitle = "${smartStats.completionRate.toInt()}% de aceptadas",
                                color = Color(0xFF00E676),
                                modifier = Modifier.weight(1f)
                            )
                            SummaryMetric(
                                title = "$/hora",
                                value = if (vehicleCostSummary.revenuePerHour != null) {
                                    CurrencyFormatter.format(vehicleCostSummary.revenuePerHour, config)
                                } else {
                                    "Pendiente"
                                },
                                subtitle = if (vehicleCostSummary.hasDurationData) "sobre tiempo real" else "sin horas cargadas",
                                color = Color(0xFFFFD700),
                                modifier = Modifier.weight(1f)
                            )
                            SummaryMetric(
                                title = "$/km",
                                value = if (vehicleCostSummary.revenuePerKm != null) {
                                    CurrencyFormatter.format(vehicleCostSummary.revenuePerKm, config)
                                } else {
                                    "Pendiente"
                                },
                                subtitle = if (vehicleCostSummary.hasKmData) "sobre km reales" else "sin km cargados",
                                color = Color(0xFFA78BFA),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (smartStats.platforms.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(10.dp))
                            smartStats.platforms.forEach { platform ->
                                if (platform.offers == 0) return@forEach
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            platform.group.label,
                                            color = Color.White,
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            "${platform.offers} ofertas · ${platform.completed} hechas · " +
                                                "${platform.acceptanceRate.toInt()}% aceptación",
                                            color = Color(0xFF64748B),
                                            fontSize = 8.5.sp
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            CurrencyFormatter.format(
                                                platform.earnings.confirmed,
                                                config
                                            ),
                                            color = Color(0xFF00E676),
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Black
                                        )
                                        val estimated = platform.earnings.totalEstimated
                                        if (estimated > 0) {
                                            Text(
                                                "est. ${CurrencyFormatter.format(estimated, config)}",
                                                color = Color(0xFFF59E0B),
                                                fontSize = 8.5.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Tiempo de escaneo vs tiempo de trabajo: métricas distintas que
            // nunca deben confundirse con "estar conectado" a una plataforma.
            item {
                Card(
                    shape = RoundedCornerShape(10.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                    border = BorderStroke(1.dp, Color(0xFF1E293B))
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = when (lang) {
                                "en" -> "SCANNING VS WORK TIME"
                                "pt" -> "ESCANEAMENTO VS TEMPO DE TRABALHO"
                                else -> "ESCANEO VS TIEMPO DE TRABAJO"
                            },
                            color = Color(0xFF94A3B8),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth()) {
                            SummaryMetric(
                                title = "Escaneo",
                                value = formatMinutes(scanningMinutes),
                                subtitle = "${sessionStats.sessions} sesiones" +
                                    if (openSessions > 0) " · 1 activa" else "",
                                color = Color(0xFF38BDF8),
                                modifier = Modifier.weight(1f)
                            )
                            SummaryMetric(
                                title = "En viaje",
                                value = formatMinutes(smartStats.completedMinutes),
                                subtitle = "${smartStats.completed} realizados",
                                color = Color(0xFF00E676),
                                modifier = Modifier.weight(1f)
                            )
                            SummaryMetric(
                                title = "Viajes/hora",
                                value = String.format(Locale.US, "%.1f", smartStats.tripsPerHour),
                                subtitle = "sobre tiempo en viaje",
                                color = Color(0xFFA78BFA),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "El escaneo no prueba conexión a la plataforma: solo mide " +
                                "cuánto observó la app. El tiempo en viaje sale de viajes " +
                                "finalizados con duración registrada.",
                            color = Color(0xFF64748B),
                            fontSize = 8.5.sp,
                            lineHeight = 11.sp
                        )
                    }
                }
            }

            // Historial financiero rastreable: cada movimiento conserva su origen.
            item {
                Text(
                    text = when (lang) {
                        "en" -> "FINANCIAL HISTORY"
                        "pt" -> "HISTÓRICO FINANCEIRO"
                        else -> "HISTORIAL FINANCIERO"
                    },
                    color = Color(0xFF94A3B8),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            if (periodAcceptedTrips.isEmpty()) {
                item {
                    Text(
                        "No hay movimientos confirmados en este período.",
                        color = Color(0xFF64748B),
                        fontSize = 10.sp
                    )
                }
            } else {
                items(
                    periodAcceptedTrips.sortedByDescending { it.timestamp }.take(20),
                    key = { "fin-${it.id}" }
                ) { trip ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF0F172A), RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${trip.platform} · ${if (trip.isManual) "Manual" else "HUB"}",
                                color = Color.White,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                SimpleDateFormat("dd/MM HH:mm", Locale.getDefault())
                                    .format(Date(trip.timestamp)),
                                color = Color(0xFF94A3B8),
                                fontSize = 9.sp
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                CurrencyFormatter.format(
                                    trip.actualCollectedFare ?: trip.grossFare,
                                    config
                                ),
                                color = Color(0xFF00E676),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Black
                            )
                            Text(
                                "ofrecido ${CurrencyFormatter.format(trip.grossFare, config)}",
                                color = Color(0xFF64748B),
                                fontSize = 8.5.sp
                            )
                        }
                    }
                }
            }

            // Period Filter Selector Chips
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedPeriod == StatsPeriod.STRATEGY,
                        onClick = { selectedPeriod = StatsPeriod.STRATEGY },
                        label = {
                            val goalTitle = if (config.dailyIncomeGoal > 0) {
                                CurrencyFormatter.format(config.dailyIncomeGoal, config)
                            } else {
                                "Meta"
                            }
                            Text(
                                text = when (lang) {
                                    "en" -> "🎯 Daily Goal ($goalTitle)"
                                    "pt" -> "🎯 Meta de Hoje ($goalTitle)"
                                    else -> "🎯 Meta de Hoy ($goalTitle)"
                                },
                                fontWeight = if (selectedPeriod == StatsPeriod.STRATEGY) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFFFFD700),
                            selectedLabelColor = Color.Black,
                            containerColor = Color(0xFF1E293B),
                            labelColor = Color(0xFFCBD5E1)
                        )
                    )

                    FilterChip(
                        selected = selectedPeriod == StatsPeriod.TODAY,
                        onClick = { selectedPeriod = StatsPeriod.TODAY },
                        label = {
                            Text(
                                text = when (lang) {
                                    "en" -> "☀️ Today"
                                    "pt" -> "☀️ Hoje"
                                    else -> "☀️ Hoy"
                                },
                                fontWeight = if (selectedPeriod == StatsPeriod.TODAY) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFFF59E0B),
                            selectedLabelColor = Color.Black,
                            containerColor = Color(0xFF1E293B),
                            labelColor = Color(0xFFCBD5E1)
                        )
                    )

                    FilterChip(
                        selected = selectedPeriod == StatsPeriod.YESTERDAY,
                        onClick = { selectedPeriod = StatsPeriod.YESTERDAY },
                        label = {
                            Text(
                                text = when (lang) {
                                    "en" -> "🌙 Yesterday"
                                    "pt" -> "🌙 Ontem"
                                    else -> "🌙 Ayer"
                                },
                                fontWeight = if (selectedPeriod == StatsPeriod.YESTERDAY) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFFF59E0B),
                            selectedLabelColor = Color.Black,
                            containerColor = Color(0xFF1E293B),
                            labelColor = Color(0xFFCBD5E1)
                        )
                    )

                    FilterChip(
                        selected = selectedPeriod == StatsPeriod.CUSTOM,
                        onClick = {
                            val contextActivity = context
                            val startCal = java.util.Calendar.getInstance()
                            android.app.DatePickerDialog(
                                contextActivity,
                                { _, y, m, d ->
                                    val start = java.util.Calendar.getInstance().apply {
                                        set(y, m, d, 0, 0, 0)
                                        set(java.util.Calendar.MILLISECOND, 0)
                                    }.timeInMillis
                                    android.app.DatePickerDialog(
                                        contextActivity,
                                        { _, y2, m2, d2 ->
                                            val end = java.util.Calendar.getInstance().apply {
                                                set(y2, m2, d2, 0, 0, 0)
                                                set(java.util.Calendar.MILLISECOND, 0)
                                            }.timeInMillis
                                            customStartEpoch = start
                                            customEndEpoch = maxOf(start, end)
                                            selectedPeriod = StatsPeriod.CUSTOM
                                        },
                                        startCal.get(java.util.Calendar.YEAR),
                                        startCal.get(java.util.Calendar.MONTH),
                                        startCal.get(java.util.Calendar.DAY_OF_MONTH)
                                    ).show()
                                },
                                startCal.get(java.util.Calendar.YEAR),
                                startCal.get(java.util.Calendar.MONTH),
                                startCal.get(java.util.Calendar.DAY_OF_MONTH)
                            ).show()
                        },
                        label = {
                            val label = if (customStartEpoch != null && customEndEpoch != null) {
                                val fmt = java.text.SimpleDateFormat("dd/MM", java.util.Locale.getDefault())
                                "🗓️ ${fmt.format(java.util.Date(customStartEpoch!!))}-${fmt.format(java.util.Date(customEndEpoch!!))}"
                            } else when (lang) {
                                "en" -> "🗓️ Custom"
                                "pt" -> "🗓️ Personalizado"
                                else -> "🗓️ Personalizado"
                            }
                            Text(
                                text = label,
                                fontWeight = if (selectedPeriod == StatsPeriod.CUSTOM) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFFF59E0B),
                            selectedLabelColor = Color.Black,
                            containerColor = Color(0xFF1E293B),
                            labelColor = Color(0xFFCBD5E1)
                        )
                    )

                    FilterChip(
                        selected = selectedPeriod == StatsPeriod.WEEK,
                        onClick = { selectedPeriod = StatsPeriod.WEEK },
                        label = {
                            Text(
                                text = when (lang) {
                                    "en" -> "📅 This Week"
                                    "pt" -> "📅 Esta Semana"
                                    else -> "📅 Esta Semana"
                                },
                                fontWeight = if (selectedPeriod == StatsPeriod.WEEK) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFFF59E0B),
                            selectedLabelColor = Color.Black,
                            containerColor = Color(0xFF1E293B),
                            labelColor = Color(0xFFCBD5E1)
                        )
                    )

                    FilterChip(
                        selected = selectedPeriod == StatsPeriod.PREVIOUS_WEEK,
                        onClick = { selectedPeriod = StatsPeriod.PREVIOUS_WEEK },
                        label = {
                            Text(
                                text = when (lang) {
                                    "en" -> "⏮️ Last Week"
                                    "pt" -> "⏮️ Semana Passada"
                                    else -> "⏮️ Semana Anterior"
                                },
                                fontWeight = if (selectedPeriod == StatsPeriod.PREVIOUS_WEEK) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFFF59E0B),
                            selectedLabelColor = Color.Black,
                            containerColor = Color(0xFF1E293B),
                            labelColor = Color(0xFFCBD5E1)
                        )
                    )

                    FilterChip(
                        selected = selectedPeriod == StatsPeriod.MONTH,
                        onClick = { selectedPeriod = StatsPeriod.MONTH },
                        label = {
                            Text(
                                text = when (lang) {
                                    "en" -> "📈 This Month"
                                    "pt" -> "📈 Este Mês"
                                    else -> "📈 Este Mes"
                                },
                                fontWeight = if (selectedPeriod == StatsPeriod.MONTH) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFFF59E0B),
                            selectedLabelColor = Color.Black,
                            containerColor = Color(0xFF1E293B),
                            labelColor = Color(0xFFCBD5E1)
                        )
                    )

                    FilterChip(
                        selected = selectedPeriod == StatsPeriod.ALL_TIME,
                        onClick = { selectedPeriod = StatsPeriod.ALL_TIME },
                        label = {
                            Text(
                                text = when (lang) {
                                    "en" -> "🌐 All Time"
                                    "pt" -> "🌐 Histórico Geral"
                                    else -> "🌐 Histórico Total"
                                },
                                fontWeight = if (selectedPeriod == StatsPeriod.ALL_TIME) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFFF59E0B),
                            selectedLabelColor = Color.Black,
                            containerColor = Color(0xFF1E293B),
                            labelColor = Color(0xFFCBD5E1)
                        )
                    )

                    FilterChip(
                        selected = selectedPeriod == StatsPeriod.LIVE_OCR,
                        onClick = { selectedPeriod = StatsPeriod.LIVE_OCR },
                        label = {
                            Text(
                                text = when (lang) {
                                    "en" -> "⚡ Live Scanner"
                                    "pt" -> "⚡ Radar ao Vivo"
                                    else -> "⚡ Viajes Escaneados"
                                },
                                fontWeight = if (selectedPeriod == StatsPeriod.LIVE_OCR) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFF38BDF8),
                            selectedLabelColor = Color.Black,
                            containerColor = Color(0xFF1E293B),
                            labelColor = Color(0xFFCBD5E1)
                        )
                    )
                }
            }

            if (selectedPeriod == StatsPeriod.STRATEGY) {
                item {
                    StrategyPlannerView(
                        config = config,
                        trips = trips,
                        dailyShifts = dailyShifts,
                        onApplyPreset130k = {
                            viewModel.updateConfig(
                                config.copy(
                                    financialGoalEnabled = true,
                                    goalPeriod = "DAILY",
                                    dailyIncomeGoal = 130000.0,
                                    targetHourlyRate = 20000.0,
                                    targetRatePerKm = 650.0
                                )
                            )
                            Toast.makeText(context, "🎯 Meta neta $130.000; mínimo bruto de oferta $20.000/h y $650/km", Toast.LENGTH_SHORT).show()
                        },
                        onOpenGoalDialog = { showGoalDialog = true },
                        onUpdateGoal = { newGoal, plannedHours ->
                            viewModel.updateConfig(
                                config.copy(
                                    financialGoalEnabled = true,
                                    goalPeriod = "DAILY",
                                    dailyIncomeGoal = newGoal,
                                    plannedDailyHours = plannedHours
                                )
                            )
                            Toast.makeText(
                                context,
                                "🎯 Meta neta ${CurrencyFormatter.format(newGoal, config)} en $plannedHours horas. Mínimos brutos de oferta conservados.",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    )
                }
            } else if (selectedPeriod == StatsPeriod.LIVE_OCR) {
                // LIVE OCR SCANNED TRIPS STATISTICS & HISTORY (Día / Semana / Mes + Calidad y Apps)
                item {
                    ScannedTripsAnalyticsView(
                        trips = trips,
                        config = config,
                        selectedSubFilter = scannedSubFilter,
                        onSelectSubFilter = { scannedSubFilter = it },
                        onExportCsv = { viewModel.exportTripsToCsv(context) },
                        onClearAll = { showClearOcrDialog = true }
                    )
                }

                val scannedOnlyTrips = trips.filterNot { it.isManual }
                val filteredScannedTrips = when (scannedSubFilter) {
                    ScannedSubFilter.ACCEPTED -> scannedOnlyTrips.filter { it.wasAccepted || com.example.hub.engine.TripLifecycle.countsAsAccepted(it.state) }
                    ScannedSubFilter.NOT_ASSIGNED -> scannedOnlyTrips.filter { com.example.hub.model.OfferState.normalizeOrNull(it.state) == com.example.hub.model.OfferState.NO_ASIGNADA }
                    else -> scannedOnlyTrips
                }

                if (filteredScannedTrips.isEmpty()) {
                    item {
                        EmptyScannedTripsCard(scannedSubFilter = scannedSubFilter, lang = lang)
                    }
                } else {
                    items(filteredScannedTrips, key = { it.id }) { trip ->
                        ScannedTripItemCard(
                            trip = trip,
                            config = config,
                            onToggleAccepted = { accepted ->
                                viewModel.updateTripWasAccepted(trip, accepted)
                            },
                            onDelete = {
                                viewModel.deleteTrip(trip)
                            }
                        )
                    }
                }
            } else {
                // Ajustes por promociones/descuentos, separados de ingresos y propinas.
                if (periodCompensationTrips.isNotEmpty()) {
                    item {
                        val expectedTotal = periodCompensationTrips.sumOf {
                            (it.grossFare - (it.actualCollectedFare ?: it.grossFare)).coerceAtLeast(0.0)
                        }
                        val receivedTotal = periodCompensationTrips.sumOf {
                            it.platformCompensationReceived.coerceAtLeast(0.0)
                        }
                        val pendingTotal = periodCompensationTrips
                            .filter { it.platformCompensationStatus != "NOT_PAID" }
                            .sumOf { ((it.grossFare - (it.actualCollectedFare ?: it.grossFare)) - it.platformCompensationReceived).coerceAtLeast(0.0) }
                        val notPaidTotal = periodCompensationTrips
                            .filter { it.platformCompensationStatus == "NOT_PAID" }
                            .sumOf { (it.grossFare - (it.actualCollectedFare ?: it.grossFare)).coerceAtLeast(0.0) }
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF172554)),
                            border = BorderStroke(1.dp, Color(0xFF2563EB))
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text("AJUSTES DE PLATAFORMA", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text(
                                    "Diferencias por promociones o descuentos. No se suman a tus ingresos hasta confirmar la acreditación.",
                                    color = Color(0xFFBFDBFE), fontSize = 12.sp
                                )
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Esperado", color = Color(0xFFBFDBFE), fontSize = 10.sp)
                                        Text(CurrencyFormatter.format(expectedTotal, config), color = Color.White, fontWeight = FontWeight.Bold)
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text("Acreditado", color = Color(0xFFBFDBFE), fontSize = 10.sp)
                                        Text(CurrencyFormatter.format(receivedTotal, config), color = Color(0xFF86EFAC), fontWeight = FontWeight.Bold)
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text("Pendiente", color = Color(0xFFBFDBFE), fontSize = 10.sp)
                                        Text(CurrencyFormatter.format(pendingTotal, config), color = Color(0xFFFDE68A), fontWeight = FontWeight.Bold)
                                    }
                                }
                                if (notPaidTotal > 0.0) {
                                    Text("Confirmado no acreditado: " + CurrencyFormatter.format(notPaidTotal, config), color = Color(0xFFFCA5A5), fontSize = 11.sp)
                                }
                                HorizontalDivider(color = Color(0xFF334155))
                                periodCompensationTrips.forEach { trip ->
                                    val expected = (trip.grossFare - (trip.actualCollectedFare ?: trip.grossFare)).coerceAtLeast(0.0)
                                    val received = trip.platformCompensationReceived.coerceAtLeast(0.0)
                                    val remaining = (expected - received).coerceAtLeast(0.0)
                                    val status = when (trip.platformCompensationStatus) {
                                        "PAID" -> "Acreditada"
                                        "PARTIAL" -> "Parcial"
                                        "NOT_PAID" -> "No acreditada"
                                        else -> "Pendiente de verificar"
                                    }
                                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Text(trip.platform + " · Viaje #" + trip.id + " · " + SimpleDateFormat("dd/MM HH:mm", Locale("es", "AR")).format(Date(trip.finalizedAt.takeIf { it > 0L } ?: trip.timestamp)), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                            Text(status, color = if (trip.platformCompensationStatus == "PAID") Color(0xFF86EFAC) else Color(0xFFFDE68A), fontSize = 11.sp)
                                        }
                                        Text(trip.origin.ifBlank { "Origen no registrado" } + " → " + trip.destination.ifBlank { "Destino no registrado" }, color = Color(0xFFCBD5E1), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("Ofrecido " + CurrencyFormatter.format(trip.grossFare, config) + " · Pasajero " + CurrencyFormatter.format(trip.actualCollectedFare ?: 0.0, config), color = Color(0xFFCBD5E1), fontSize = 11.sp)
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Text("Esperado " + CurrencyFormatter.format(expected, config) + " · Falta " + CurrencyFormatter.format(remaining, config), color = Color(0xFFFDE68A), fontSize = 11.sp)
                                            TextButton(onClick = {
                                                compensationTripToReview = trip
                                                compensationAmountInput = received.toString()
                                            }) { Text("Revisar", color = Color(0xFF93C5FD)) }
                                        }
                                    }
                                    if (trip.id != periodCompensationTrips.last().id) HorizontalDivider(color = Color(0xFF334155))
                                }
                            }
                        }
                    }
                }
                // Financial Goal Card with Visual Progress Bar
                item {
                    if (config.financialGoalEnabled) {
                    FinancialGoalCard(
                        config = config,
                        dailyShifts = dailyShifts,
                        trips = trips,
                        onEditGoalClicked = { showGoalDialog = true },
                        onPeriodChanged = { newPeriod ->
                            viewModel.setGoalPeriod(newPeriod)
                        }
                    )
                } else {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B).copy(alpha = 0.7f)),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF334155)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showGoalDialog = true }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Default.TrackChanges,
                                    contentDescription = null,
                                    tint = Color(0xFF00C853),
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = when (lang) {
                                            "en" -> "Financial Goals (Disabled)"
                                            "pt" -> "Metas Financeiras (Desativadas)"
                                            else -> "Metas Financieras (Desactivadas)"
                                        },
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = when (lang) {
                                            "en" -> "Tap to activate daily & weekly goals"
                                            "pt" -> "Toque para ativar metas diárias e semanais"
                                            else -> "Toca para configurar metas de ingresos diarias o semanales"
                                        },
                                        color = Color(0xFF94A3B8),
                                        fontSize = 11.sp
                                    )
                                }
                            }
                            Text(
                                text = when (lang) {
                                    "en" -> "Activate →"
                                    "pt" -> "Ativar →"
                                    else -> "Activar →"
                                },
                                color = Color(0xFF00C853),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Interactive Weekly Calendar & Day Selector (Carga y edición de cualquier día de la semana)
            item {
                ShiftCalendarView(
                    dailyShifts = dailyShifts,
                    config = config,
                    onLoadShiftForDate = { epoch, formatted ->
                        shiftToEdit = null
                        customShiftDateEpoch = epoch
                        customShiftDateFormatted = formatted
                        showShiftDialog = true
                    },
                    onEditShift = { shift ->
                        shiftToEdit = shift
                        customShiftDateEpoch = shift.dateEpochMillis
                        customShiftDateFormatted = shift.dateFormatted
                        showShiftDialog = true
                    }
                )
            }

            // New Daily Shift Button Card
            item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, Color(0xFF334155), RoundedCornerShape(16.dp))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(42.dp)
                                        .background(Color(0xFF00C853).copy(alpha = 0.15f), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.Add,
                                        contentDescription = null,
                                        tint = Color(0xFF00C853),
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = when (lang) {
                                            "en" -> "End of Day / Daily Shift"
                                            "pt" -> "Fechamento do Dia"
                                            else -> "Cierre de Turno / Fin del Día"
                                        },
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = when (lang) {
                                            "en" -> "Record earnings & km by app"
                                            "pt" -> "Lançar ganhos e km de cada app"
                                            else -> "Carga cuánto hiciste en Uber, DiDi, etc."
                                        },
                                        color = Color(0xFF94A3B8),
                                        fontSize = 11.sp
                                    )
                                }
                            }

                            Button(
                                onClick = {
                                    shiftToEdit = null
                                    showShiftDialog = true
                                },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B))
                            ) {
                                Text(
                                    text = when (lang) {
                                        "en" -> "+ Record Day"
                                        "pt" -> "+ Lançar Dia"
                                        else -> "+ Cargar Día"
                                    },
                                    color = Color.Black,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }

                // Main Period Summary Big Card
                item {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                brush = Brush.verticalGradient(
                                    colors = listOf(Color(0xFF064E3B), Color(0xFF022C22))
                                ),
                                shape = RoundedCornerShape(20.dp)
                            )
                            .border(1.dp, Color(0xFF059669).copy(alpha = 0.4f), RoundedCornerShape(20.dp))
                    ) {
                        Column(modifier = Modifier.padding(20.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = when (selectedPeriod) {
                                        StatsPeriod.TODAY -> when (lang) {
                                            "en" -> "TODAY'S EARNINGS"
                                            "pt" -> "GANHOS DE HOJE"
                                            else -> "GANANCIAS DE HOY"
                                        }
                                        StatsPeriod.WEEK -> when (lang) {
                                            "en" -> "THIS WEEK'S EARNINGS"
                                            "pt" -> "GANHOS DESTA SEMANA"
                                            else -> "GANANCIAS DE ESTA SEMANA"
                                        }
                                        StatsPeriod.PREVIOUS_WEEK -> when (lang) {
                                            "en" -> "LAST WEEK'S EARNINGS"
                                            "pt" -> "GANHOS DA SEMANA PASSADA"
                                            else -> "GANANCIAS SEMANA ANTERIOR"
                                        }
                                        StatsPeriod.MONTH -> when (lang) {
                                            "en" -> "THIS MONTH'S EARNINGS"
                                            "pt" -> "GANHOS DESTE MÊS"
                                            else -> "GANANCIAS DE ESTE MES"
                                        }
                                        else -> when (lang) {
                                            "en" -> "TOTAL ACCUMULATED EARNINGS"
                                            "pt" -> "GANHOS TOTAIS ACUMULADOS"
                                            else -> "GANANCIAS TOTALES ACUMULADAS"
                                        }
                                    },
                                    color = Color(0xFF6EE7B7),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = 0.8.sp
                                )

                                Text(
                                    text = if (periodAcceptedTrips.isNotEmpty() && filteredShifts.isEmpty()) {
                                        "${periodAcceptedTrips.size} viajes escaneados"
                                    } else if (periodAcceptedTrips.isNotEmpty()) {
                                        "${filteredShifts.size} d • ${periodAcceptedTrips.size} viajes OCR"
                                    } else {
                                        "${filteredShifts.size} ${if (filteredShifts.size == 1) "día" else "días"}"
                                    },
                                    color = Color(0xFFA7F3D0),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            Text(
                                text = CurrencyFormatter.format(totalEarnings, config),
                                color = Color.White,
                                fontSize = 34.sp,
                                fontWeight = FontWeight.Black
                            )

                            if (smartStats.earnings.estimatedCompleted > 0) {
                                Text(
                                    text = "Incluye estimado sin confirmar: " +
                                        CurrencyFormatter.format(
                                            smartStats.earnings.estimatedCompleted,
                                            config
                                        ),
                                    color = Color(0xFFF59E0B),
                                    fontSize = 10.sp
                                )
                            }

                            val totalBonus = combinedTotals.totalBonus
                            if (totalBonus > 0 || totalFuel > 0) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (totalBonus > 0) {
                                        Text(
                                            text = "Bonos: +${CurrencyFormatter.format(totalBonus, config)}",
                                            color = Color(0xFFFBBF24),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text("•", color = Color(0xFF6EE7B7))
                                    }
                                    if (totalFuel > 0) {
                                        Text(
                                            text = "Combustible: -${CurrencyFormatter.format(totalFuel, config)}",
                                            color = Color(0xFFFCA5A5),
                                            fontSize = 12.sp
                                        )
                                        Text("•", color = Color(0xFF6EE7B7))
                                    }
                                    Text(
                                        text = "Ganancia Neta: ${CurrencyFormatter.format(netProfit, config)}",
                                        color = Color(0xFF6EE7B7),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(16.dp))
                            HorizontalDivider(color = Color(0xFF047857).copy(alpha = 0.5f))
                            Spacer(modifier = Modifier.height(14.dp))

                            // Key Period Indicators
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text(
                                        text = when (lang) {
                                            "en" -> "Total Distance"
                                            "pt" -> "Km Rodados"
                                            else -> "Km Totales"
                                        },
                                        color = Color(0xFFA7F3D0),
                                        fontSize = 11.sp
                                    )
                                    Text(
                                        text = "${String.format(Locale.US, "%.1f", totalKm)} km",
                                        color = Color.White,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                Column {
                                    Text(
                                        text = when (lang) {
                                            "en" -> "Yield per Km"
                                            "pt" -> "Rendimento/Km"
                                            else -> "Rendimiento/Km"
                                        },
                                        color = Color(0xFFA7F3D0),
                                        fontSize = 11.sp
                                    )
                                    Text(
                                        text = "${CurrencyFormatter.format(avgEarningsPerKm, config)}/km",
                                        color = Color(0xFF34D399),
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                Column {
                                    Text(
                                        text = when (lang) {
                                            "en" -> "Daily Average"
                                            "pt" -> "Média Diária"
                                            else -> "Promedio x Día"
                                        },
                                        color = Color(0xFFA7F3D0),
                                        fontSize = 11.sp
                                    )
                                    val avgDaily = if (filteredShifts.isNotEmpty()) totalEarnings / filteredShifts.size else 0.0
                                    Text(
                                        text = CurrencyFormatter.format(avgDaily, config),
                                        color = Color.White,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            // Goal Progress Indicator within the Period Card (Weekly or Monthly Target Tracking)
                            if (config.financialGoalEnabled && (selectedPeriod == StatsPeriod.WEEK || selectedPeriod == StatsPeriod.MONTH)) {
                                val targetForPeriod = if (selectedPeriod == StatsPeriod.MONTH) config.dailyIncomeGoal * 30.0 else config.weeklyIncomeGoal
                                val periodGoalPercent = if (targetForPeriod > 0) ((totalEarnings / targetForPeriod) * 100.0).coerceAtLeast(0.0) else 0.0
                                val periodGoalFraction = (totalEarnings / (if (targetForPeriod > 0) targetForPeriod else 1.0)).toFloat().coerceIn(0f, 1f)
                                val periodRemaining = (targetForPeriod - totalEarnings).coerceAtLeast(0.0)
                                val periodLabel = if (selectedPeriod == StatsPeriod.MONTH) "Objetivo Mensual" else "Objetivo Semanal"

                                Spacer(modifier = Modifier.height(14.dp))
                                HorizontalDivider(color = Color(0xFF047857).copy(alpha = 0.5f))
                                Spacer(modifier = Modifier.height(12.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("🎯", fontSize = 13.sp)
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = periodLabel.uppercase(Locale.ROOT),
                                            color = Color(0xFF6EE7B7),
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Black,
                                            letterSpacing = 0.6.sp
                                        )
                                    }
                                    Text(
                                        text = "${periodGoalPercent.roundToInt()}% (${CurrencyFormatter.format(totalEarnings, config)} / ${CurrencyFormatter.format(targetForPeriod, config)})",
                                        color = if (periodGoalPercent >= 100.0) Color(0xFFFFD700) else Color(0xFFA7F3D0),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                Spacer(modifier = Modifier.height(6.dp))

                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(Color(0xFF064E3B))
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(periodGoalFraction)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(
                                                if (periodGoalPercent >= 100.0)
                                                    Brush.horizontalGradient(listOf(Color(0xFFFFD700), Color(0xFF00E676)))
                                                else
                                                    Brush.horizontalGradient(listOf(Color(0xFF00E676), Color(0xFF38BDF8)))
                                            )
                                    )
                                }

                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = if (periodGoalPercent >= 100.0) {
                                        "🎉 ¡Objetivo completado! Superaste tu meta por ${CurrencyFormatter.format(totalEarnings - targetForPeriod, config)}"
                                    } else {
                                        "Faltan ${CurrencyFormatter.format(periodRemaining, config)} para alcanzar tu meta de ${if (selectedPeriod == StatsPeriod.MONTH) "este mes" else "esta semana"}"
                                    },
                                    color = if (periodGoalPercent >= 100.0) Color(0xFFFFD700) else Color(0xFFCBD5E1),
                                    fontSize = 10.5.sp,
                                    fontWeight = if (periodGoalPercent >= 100.0) FontWeight.Bold else FontWeight.Normal
                                )
                            }

                            // DEAD KILOMETERS & VEHICLE RUN EFFICIENCY
                            if (totalVehicleKm > 0 || totalDeadKm > 0) {
                                Spacer(modifier = Modifier.height(14.dp))
                                HorizontalDivider(color = Color(0xFF047857).copy(alpha = 0.5f))
                                Spacer(modifier = Modifier.height(12.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "ANÁLISIS DE KM MUERTOS Y ODÓMETRO",
                                        color = Color(0xFF6EE7B7),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Black,
                                        letterSpacing = 0.6.sp
                                    )
                                    Text(
                                        text = "Auto: ${String.format(Locale.US, "%.1f", totalVehicleKm)} km",
                                        color = Color.White,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                // Split progress bar for productive vs dead km
                                val prodWeight = (productiveKmPercent / 100.0).toFloat().coerceIn(0.01f, 1f)
                                val deadWeight = (deadKmPercent / 100.0).toFloat().coerceIn(0.01f, 1f)

                                ClipProgressBar(
                                    productivePercent = productiveKmPercent,
                                    deadPercent = deadKmPercent
                                )

                                Spacer(modifier = Modifier.height(8.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .background(Color(0xFF00E676), CircleShape)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "Con Viaje: ${String.format(Locale.US, "%.1f", totalKm)} km (${String.format(Locale.US, "%.0f", productiveKmPercent)}%)",
                                            color = Color(0xFFA7F3D0),
                                            fontSize = 10.sp
                                        )
                                    }

                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .background(Color(0xFFF97316), CircleShape)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "Km Muertos: ${String.format(Locale.US, "%.1f", totalDeadKm)} km (${String.format(Locale.US, "%.0f", deadKmPercent)}%)",
                                            color = Color(0xFFFDBA74),
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Rendimiento Real: ${CurrencyFormatter.format(avgEarningsPerCarKm, config)}/km auto rodado",
                                    color = Color(0xFF6EE7B7),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                // Desglose de Costos Reales del Vehículo y Rentabilidad Neta
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                        border = BorderStroke(1.dp, Color(0xFF1E293B)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "COSTOS DEL VEHÍCULO Y RENTABILIDAD NETA REAL",
                                color = Color(0xFF94A3B8),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                SummaryMetric(
                                    title = "Combustible",
                                    value = CurrencyFormatter.format(vehicleCostSummary.effectiveFuelCost, config),
                                    subtitle = "sin doble conteo",
                                    color = Color(0xFFFCA5A5),
                                    modifier = Modifier.weight(1f)
                                )
                                SummaryMetric(
                                    title = "Operativos",
                                    value = CurrencyFormatter.format(vehicleCostSummary.operatingExpensesCost, config),
                                    subtitle = "peaje / lavado",
                                    color = Color(0xFFF59E0B),
                                    modifier = Modifier.weight(1f)
                                )
                                SummaryMetric(
                                    title = "Taller",
                                    value = CurrencyFormatter.format(vehicleCostSummary.maintenanceCost, config),
                                    subtitle = "services / rep.",
                                    color = Color(0xFF38BDF8),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            HorizontalDivider(color = Color(0xFF1E293B))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text("Desgaste est. (${String.format(Locale.US, "%.1f", vehicleCostSummary.completedKm)} km):", color = Color(0xFF94A3B8), fontSize = 10.sp)
                                    Text(
                                        if (vehicleCostSummary.hasKmData) CurrencyFormatter.format(vehicleCostSummary.estimatedWearCost, config) else "Sin km registrados",
                                        color = Color(0xFFCBD5E1),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text("GANANCIA NETA REAL", color = Color(0xFF6EE7B7), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    Text(
                                        CurrencyFormatter.format(netProfit, config),
                                        color = if (netProfit >= 0.0) Color(0xFF00E676) else Color(0xFFEF4444),
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Black
                                    )
                                }
                            }
                        }
                    }
                }

                // Native Visual Chart: Daily Breakdown Bar Chart (Days of the week or period)
                if (filteredShifts.isNotEmpty() || periodAcceptedTrips.isNotEmpty()) {
                    item {
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            Icons.AutoMirrored.Filled.TrendingUp,
                                            contentDescription = null,
                                            tint = Color(0xFF00C853),
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = when (lang) {
                                                "en" -> "DAILY REVENUE EVOLUTION"
                                                "pt" -> "EVOLUÇÃO DIÁRIA DE FATURAMENTO"
                                                else -> "EVOLUCIÓN DIARIA DE INGRESOS"
                                            },
                                            color = Color(0xFF94A3B8),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(16.dp))

                                // Daily Bar Chart
                                DailyEarningsBarChart(
                                    shifts = filteredShifts,
                                    config = config
                                )
                            }
                        }
                    }

                    // Native Visual Chart: Apps Share Distribution Bar & Breakdown
                    item {
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(
                                        Icons.Default.PieChart,
                                        contentDescription = null,
                                        tint = Color(0xFF38BDF8),
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = when (lang) {
                                            "en" -> "BREAKDOWN BY APPLICATION"
                                            "pt" -> "DISTRIBUIÇÃO POR APLICATIVO"
                                            else -> "DISTRIBUCIÓN Y RENDIMIENTO POR APP"
                                        },
                                        color = Color(0xFF94A3B8),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                Spacer(modifier = Modifier.height(14.dp))

                                // Multi-segment percentage bar
                                AppShareSegmentBar(
                                    uber = uberEarnings,
                                    didi = didiEarnings,
                                    cabify = cabifyEarnings,
                                    indrive = indriveEarnings,
                                    other = otherEarnings,
                                    total = totalEarnings
                                )

                                Spacer(modifier = Modifier.height(16.dp))

                                // Detailed Card for each Application
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    AppStatRow(
                                        appName = "Uber",
                                        brandColor = Color(0xFFFFFFFF),
                                        accentColor = Color(0xFF2563EB),
                                        earnings = uberEarnings,
                                        km = uberKm,
                                        trips = uberTrips,
                                        totalEarnings = totalEarnings,
                                        config = config
                                    )

                                    AppStatRow(
                                        appName = "DiDi",
                                        brandColor = Color(0xFFFF5722),
                                        accentColor = Color(0xFFFF5722),
                                        earnings = didiEarnings,
                                        km = didiKm,
                                        trips = didiTrips,
                                        totalEarnings = totalEarnings,
                                        config = config
                                    )

                                    AppStatRow(
                                        appName = "Cabify",
                                        brandColor = Color(0xFF7C4DFF),
                                        accentColor = Color(0xFF7C4DFF),
                                        earnings = cabifyEarnings,
                                        km = cabifyKm,
                                        trips = cabifyTrips,
                                        totalEarnings = totalEarnings,
                                        config = config
                                    )

                                    AppStatRow(
                                        appName = "aRemo",
                                        brandColor = Color(0xFF00C853),
                                        accentColor = Color(0xFF00C853),
                                        earnings = indriveEarnings,
                                        km = indriveKm,
                                        trips = indriveTrips,
                                        totalEarnings = totalEarnings,
                                        config = config
                                    )

                                    if (otherEarnings > 0 || otherKm > 0) {
                                        AppStatRow(
                                            appName = when (lang) {
                                                "en" -> "Private / Other"
                                                "pt" -> "Particular / Outros"
                                                else -> "Particular / Otros"
                                            },
                                            brandColor = Color(0xFF94A3B8),
                                            accentColor = Color(0xFF64748B),
                                            earnings = otherEarnings,
                                            km = otherKm,
                                            trips = otherTrips,
                                            totalEarnings = totalEarnings,
                                            config = config
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    // Empty State for period
                    item {
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(32.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    Icons.Default.CalendarToday,
                                    contentDescription = null,
                                    tint = Color(0xFF64748B),
                                    modifier = Modifier.size(48.dp)
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = when (lang) {
                                        "en" -> "No shift records in this period"
                                        "pt" -> "Nenhum fechamento neste período"
                                        else -> "Aún no has registrado cierres en este período"
                                    },
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = when (lang) {
                                        "en" -> "Tap the button below to log your earnings and kilometers by app for today."
                                        "pt" -> "Toque no botão abaixo para registrar o que você fez hoje com cada app."
                                        else -> "Toca el botón para registrar cuánto dinero e hiciste en km hoy con Uber, DiDi, Cabify y aRemo."
                                    },
                                    color = Color(0xFF94A3B8),
                                    fontSize = 12.sp,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                Button(
                                    onClick = {
                                        shiftToEdit = null
                                        showShiftDialog = true
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B)),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = null, tint = Color.Black)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = when (lang) {
                                            "en" -> "Log Daily Shift"
                                            "pt" -> "Registrar Dia de Hoje"
                                            else -> "Registrar Cierre de Hoy"
                                        },
                                        color = Color.Black,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }

                // Recent Daily Shifts History Section
                if (filteredShifts.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = when (lang) {
                                    "en" -> "RECORDED SHIFTS HISTORY"
                                    "pt" -> "HISTÓRICO DE DIAS FECHADOS"
                                    else -> "HISTORIAL DE CIERRES DIARIOS"
                                },
                                color = Color(0xFF94A3B8),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${filteredShifts.size} registros",
                                color = Color(0xFF64748B),
                                fontSize = 12.sp
                            )
                        }
                    }

                    items(filteredShifts) { shift ->
                        DailyShiftCard(
                            shift = shift,
                            config = config,
                            onEdit = {
                                shiftToEdit = shift
                                showShiftDialog = true
                            },
                            onDelete = {
                                shiftToDelete = shift
                            }
                        )
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(90.dp))
            }
        }
    }

    // Modal Dialog: Add / Edit Daily Shift Report
    if (showShiftDialog) {
        DailyShiftEntryDialog(
            shiftToEdit = shiftToEdit,
            config = config,
            initialDateEpoch = customShiftDateEpoch,
            initialDateFormatted = customShiftDateFormatted,
            trips = trips,
            onDismiss = {
                showShiftDialog = false
                shiftToEdit = null
                customShiftDateEpoch = null
                customShiftDateFormatted = null
            },
            onSave = { newShift ->
                if (shiftToEdit == null) {
                    viewModel.saveDailyShift(newShift)
                    Toast.makeText(context, "✅ Cierre guardado correctamente", Toast.LENGTH_SHORT).show()
                } else {
                    viewModel.updateDailyShift(newShift)
                    Toast.makeText(context, "✅ Cierre actualizado", Toast.LENGTH_SHORT).show()
                }
                showShiftDialog = false
                shiftToEdit = null
                customShiftDateEpoch = null
                customShiftDateFormatted = null
            }
        )
    }

    // Modal Dialog: Financial Goals Configuration
    if (showGoalDialog) {
        var pendingDailyTrips by remember(config.dailyTripsGoal) { mutableIntStateOf(config.dailyTripsGoal) }
        var pendingWeeklyTrips by remember(config.weeklyTripsGoal) { mutableIntStateOf(config.weeklyTripsGoal) }
        FinancialGoalDialog(
            config = config,
            onSaveTripsGoal = { dTrips, wTrips ->
                pendingDailyTrips = dTrips
                pendingWeeklyTrips = wTrips
            },
            onSaveGoal = { dGoal, wGoal, period, enabled ->
                viewModel.setFinancialGoal(
                    dailyGoal = dGoal,
                    weeklyGoal = wGoal,
                    period = period,
                    enabled = enabled,
                    dailyTripsGoal = pendingDailyTrips,
                    weeklyTripsGoal = pendingWeeklyTrips
                )
                Toast.makeText(
                    context,
                    when (lang) {
                        "en" -> "🎯 Financial goals saved!"
                        "pt" -> "🎯 Metas financeiras salvas!"
                        else -> "🎯 ¡Metas financieras guardadas!"
                    },
                    Toast.LENGTH_SHORT
                ).show()
            },
            onDismissRequest = { showGoalDialog = false }
        )
    }

    if (compensationTripToReview != null) {
        val trip = compensationTripToReview!!
        val expected = (trip.grossFare - (trip.actualCollectedFare ?: trip.grossFare)).coerceAtLeast(0.0)
        val remaining = (expected - trip.platformCompensationReceived).coerceAtLeast(0.0)
        AlertDialog(
            onDismissRequest = { compensationTripToReview = null },
            title = { Text("Verificar compensación de " + trip.platform, color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Ofrecido: " + CurrencyFormatter.format(trip.grossFare, config), color = Color(0xFFCBD5E1))
                    Text("Pagado por pasajero: " + CurrencyFormatter.format(trip.actualCollectedFare ?: 0.0, config), color = Color(0xFFCBD5E1))
                    Text("Compensación esperada: " + CurrencyFormatter.format(expected, config), color = Color(0xFFCBD5E1))
                    Text("Ya acreditado: " + CurrencyFormatter.format(trip.platformCompensationReceived, config), color = Color(0xFF86EFAC))
                    OutlinedTextField(
                        value = compensationAmountInput,
                        onValueChange = { compensationAmountInput = it },
                        label = { Text("Total acreditado por la plataforma") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                    )
                    Text("Máximo esperado: " + CurrencyFormatter.format(expected, config) + " · Pendiente actual: " + CurrencyFormatter.format(remaining, config), color = Color(0xFF94A3B8), fontSize = 11.sp)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val amount = compensationAmountInput.trim().replace(",", ".").toDoubleOrNull()
                    if (amount == null || !amount.isFinite() || amount < 0.0 || amount > expected) {
                        Toast.makeText(context, "Ingresá un total acreditado válido, hasta " + CurrencyFormatter.format(expected, config) + ".", Toast.LENGTH_LONG).show()
                    } else {
                        viewModel.confirmPlatformCompensation(trip.id, amount) { result ->
                            result.onSuccess {
                                Toast.makeText(context, "Acreditación registrada.", Toast.LENGTH_SHORT).show()
                            }.onFailure {
                                Toast.makeText(context, it.message ?: "No se pudo registrar.", Toast.LENGTH_LONG).show()
                            }
                        }
                        compensationTripToReview = null
                    }
                }) { Text("Guardar acreditación") }
            },
            dismissButton = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (trip.platformCompensationReceived <= 0.0) {
                        TextButton(onClick = {
                            viewModel.confirmPlatformCompensation(trip.id, 0.0, confirmedNotPaid = true) { result ->
                                result.onSuccess {
                                    Toast.makeText(context, "Viaje marcado como no acreditado.", Toast.LENGTH_SHORT).show()
                                }.onFailure {
                                    Toast.makeText(context, it.message ?: "No se pudo actualizar.", Toast.LENGTH_LONG).show()
                                }
                            }
                            compensationTripToReview = null
                        }) { Text("No acreditado", color = Color(0xFFFCA5A5)) }
                    }
                    TextButton(onClick = { compensationTripToReview = null }) { Text("Cancelar", color = Color(0xFFCBD5E1)) }
                }
            },
            containerColor = Color(0xFF1E293B)
        )
    }

    // Clear All Scanned Trips Confirmation Dialog
    if (showClearOcrDialog) {
        AlertDialog(
            onDismissRequest = { showClearOcrDialog = false },
            title = {
                Text(
                    text = "Limpiar Historial de Viajes Escaneados",
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "¿Estás seguro de que deseas vaciar el historial de viajes detectados y escaneados? Esta acción no se puede deshacer.",
                    color = Color(0xFFCBD5E1)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.clearScannedHistory { deleted ->
                            Toast.makeText(context, "Se eliminaron $deleted registros escaneados. Los viajes manuales y activos se conservaron.", Toast.LENGTH_LONG).show()
                        }
                        showClearOcrDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444))
                ) {
                    Text("Eliminar Todo", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearOcrDialog = false }) {
                    Text("Cancelar", color = Color(0xFF94A3B8))
                }
            },
            containerColor = Color(0xFF1E293B)
        )
    }

    // Delete Confirmation Dialog
    if (shiftToDelete != null) {
        AlertDialog(
            onDismissRequest = { shiftToDelete = null },
            title = {
                Text(
                    text = when (lang) {
                        "en" -> "Delete Shift Record"
                        "pt" -> "Excluir Registro"
                        else -> "Eliminar Cierre Diario"
                    },
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = when (lang) {
                        "en" -> "Are you sure you want to delete the shift for ${shiftToDelete?.dateFormatted}?"
                        "pt" -> "Tem certeza que deseja excluir o fechamento de ${shiftToDelete?.dateFormatted}?"
                        else -> "¿Estás seguro de eliminar el registro de cierre del día ${shiftToDelete?.dateFormatted}?"
                    },
                    color = Color(0xFFCBD5E1)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        shiftToDelete?.let { viewModel.deleteDailyShift(it) }
                        shiftToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444))
                ) {
                    Text("Eliminar", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { shiftToDelete = null }) {
                    Text("Cancelar", color = Color(0xFF94A3B8))
                }
            },
            containerColor = Color(0xFF1E293B)
        )
    }
}

/**
 * Bar chart showing daily earnings evolution.
 */
@Composable
fun DailyEarningsBarChart(
    shifts: List<DailyShiftSummary>,
    config: DriverConfig
) {
    // Sort shifts chronologically for chart display
    val sortedShifts = remember(shifts) { shifts.sortedBy { it.dateEpochMillis }.takeLast(7) }
    val maxEarnings = remember(sortedShifts) { (sortedShifts.maxOfOrNull { it.totalEarnings } ?: 1.0).coerceAtLeast(100.0) }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(130.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.Bottom
        ) {
            sortedShifts.forEach { shift ->
                val barFraction = (shift.totalEarnings / maxEarnings).toFloat().coerceIn(0.08f, 1.0f)
                val dayLabel = try {
                    val sdf = SimpleDateFormat("EEE dd", Locale("es", "ES"))
                    sdf.format(Date(shift.dateEpochMillis)).replaceFirstChar { it.uppercase() }
                } catch (e: Exception) {
                    shift.dateFormatted.take(5)
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(horizontal = 4.dp)
                ) {
                    // Amount on top
                    Text(
                        text = if (shift.totalEarnings >= 1000) "${(shift.totalEarnings / 1000).toInt()}k" else "${shift.totalEarnings.toInt()}",
                        color = Color(0xFF6EE7B7),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(4.dp))

                    // Bar
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(barFraction)
                            .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color(0xFF00E676), Color(0xFF00897B))
                                )
                            )
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    // Day label
                    Text(
                        text = dayLabel,
                        color = Color(0xFF94A3B8),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Segmented horizontal bar representing percentage share of each app.
 */
@Composable
fun AppShareSegmentBar(
    uber: Double,
    didi: Double,
    cabify: Double,
    indrive: Double,
    other: Double,
    total: Double
) {
    if (total <= 0) return

    val uberWeight = (uber / total).toFloat().coerceAtLeast(0f)
    val didiWeight = (didi / total).toFloat().coerceAtLeast(0f)
    val cabifyWeight = (cabify / total).toFloat().coerceAtLeast(0f)
    val indriveWeight = (indrive / total).toFloat().coerceAtLeast(0f)
    val otherWeight = (other / total).toFloat().coerceAtLeast(0f)

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(Color(0xFF0F172A))
        ) {
            if (uberWeight > 0) {
                Box(
                    modifier = Modifier
                        .weight(uberWeight)
                        .fillMaxHeight()
                        .background(Color(0xFFE2E8F0))
                )
            }
            if (didiWeight > 0) {
                Box(
                    modifier = Modifier
                        .weight(didiWeight)
                        .fillMaxHeight()
                        .background(Color(0xFFFF5722))
                )
            }
            if (cabifyWeight > 0) {
                Box(
                    modifier = Modifier
                        .weight(cabifyWeight)
                        .fillMaxHeight()
                        .background(Color(0xFF7C4DFF))
                )
            }
            if (indriveWeight > 0) {
                Box(
                    modifier = Modifier
                        .weight(indriveWeight)
                        .fillMaxHeight()
                        .background(Color(0xFF00C853))
                )
            }
            if (otherWeight > 0) {
                Box(
                    modifier = Modifier
                        .weight(otherWeight)
                        .fillMaxHeight()
                        .background(Color(0xFF64748B))
                )
            }
        }
    }
}

/**
 * Individual row displaying stats and performance for one application.
 */
@Composable
fun AppStatRow(
    appName: String,
    brandColor: Color,
    accentColor: Color,
    earnings: Double,
    km: Double,
    trips: Int,
    totalEarnings: Double,
    config: DriverConfig
) {
    val sharePercent = if (totalEarnings > 0) (earnings / totalEarnings) * 100.0 else 0.0
    val ratePerKm = if (km > 0) earnings / km else 0.0

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF0F172A), RoundedCornerShape(12.dp))
            .padding(12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .background(brandColor, CircleShape)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = appName,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "${String.format(Locale.US, "%.1f", sharePercent)}%",
                        color = Color(0xFF94A3B8),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "${String.format(Locale.US, "%.1f", km)} km",
                        color = Color(0xFF64748B),
                        fontSize = 11.sp
                    )
                    if (trips > 0) {
                        Text("•", color = Color(0xFF475569), fontSize = 11.sp)
                        Text("$trips viajes", color = Color(0xFF64748B), fontSize = 11.sp)
                    }
                    if (km > 0) {
                        Text("•", color = Color(0xFF475569), fontSize = 11.sp)
                        Text(
                            text = "${CurrencyFormatter.format(ratePerKm, config)}/km",
                            color = Color(0xFF00E676),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        Text(
            text = CurrencyFormatter.format(earnings, config),
            color = if (earnings > 0) Color.White else Color(0xFF64748B),
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

/**
 * Card displaying a saved daily shift.
 */
@Composable
fun DailyShiftCard(
    shift: DailyShiftSummary,
    config: DriverConfig,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E222D)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.CalendarToday,
                        contentDescription = null,
                        tint = Color(0xFF00C853),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = shift.dateFormatted,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = CurrencyFormatter.format(shift.totalEarnings, config),
                        color = Color(0xFF00E676),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Black
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    IconButton(onClick = onEdit, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Edit, contentDescription = "Editar", tint = Color(0xFF94A3B8), modifier = Modifier.size(16.dp))
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Delete, contentDescription = "Eliminar", tint = Color(0xFFEF4444), modifier = Modifier.size(16.dp))
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Badges for each app
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (shift.uberEarnings > 0) {
                    AppSmallChip(name = "Uber", amount = shift.uberEarnings, km = shift.uberKm, color = Color(0xFFE2E8F0), config = config)
                }
                if (shift.didiEarnings > 0) {
                    AppSmallChip(name = "DiDi", amount = shift.didiEarnings, km = shift.didiKm, color = Color(0xFFFF5722), config = config)
                }
                if (shift.cabifyEarnings > 0) {
                    AppSmallChip(name = "Cabify", amount = shift.cabifyEarnings, km = shift.cabifyKm, color = Color(0xFF7C4DFF), config = config)
                }
                if (shift.indriveEarnings > 0) {
                    AppSmallChip(name = "aRemo", amount = shift.indriveEarnings, km = shift.indriveKm, color = Color(0xFF00C853), config = config)
                }
                if (shift.otherEarnings > 0) {
                    AppSmallChip(name = "Otro", amount = shift.otherEarnings, km = shift.otherKm, color = Color(0xFF94A3B8), config = config)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = Color(0xFF334155).copy(alpha = 0.5f))
            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "Viajes: ${String.format(Locale.US, "%.1f", shift.totalKm)} km",
                        color = Color(0xFFA7F3D0),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                    if (shift.effectiveDeadKm > 0) {
                        Text(
                            text = "Muertos: ${String.format(Locale.US, "%.1f", shift.effectiveDeadKm)} km (${String.format(Locale.US, "%.0f", shift.deadKmPercentage)}%)",
                            color = Color(0xFFFDBA74),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "Rendimiento: ${CurrencyFormatter.format(shift.earningsPerKm, config)}/km",
                        color = Color(0xFF6EE7B7),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (shift.effectiveVehicleKm > shift.totalKm) {
                        Text(
                            text = "Auto total: ${String.format(Locale.US, "%.1f", shift.effectiveVehicleKm)} km (${CurrencyFormatter.format(shift.earningsPerVehicleKm, config)}/km)",
                            color = Color(0xFF94A3B8),
                            fontSize = 10.sp
                        )
                    }
                }
            }

            if (shift.fuelExpense > 0) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Combustible: -${CurrencyFormatter.format(shift.fuelExpense, config)}",
                    color = Color(0xFFFCA5A5),
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
fun ClipProgressBar(
    productivePercent: Double,
    deadPercent: Double,
    modifier: Modifier = Modifier
) {
    val prodWeight = (productivePercent / 100.0).toFloat().coerceIn(0f, 1f)
    val deadWeight = (deadPercent / 100.0).toFloat().coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(Color(0xFF0F172A))
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            if (prodWeight > 0.001f) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .weight(prodWeight)
                        .background(Color(0xFF00E676))
                )
            }
            if (deadWeight > 0.001f) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .weight(deadWeight)
                        .background(Color(0xFFF97316))
                )
            }
        }
    }
}

@Composable
fun AppSmallChip(
    name: String,
    amount: Double,
    km: Double,
    color: Color,
    config: DriverConfig
) {
    Box(
        modifier = Modifier
            .background(Color(0xFF0F172A), RoundedCornerShape(8.dp))
            .border(1.dp, color.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(color, CircleShape)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = "$name: ${CurrencyFormatter.format(amount, config)}",
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
            if (km > 0) {
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "(${String.format(Locale.US, "%.0f", km)}k)",
                    color = Color(0xFF94A3B8),
                    fontSize = 10.sp
                )
            }
        }
    }
}

/**
 * Interactive Dialog to add or edit end-of-day shift earnings and km by app.
 */
@Composable
fun DailyShiftEntryDialog(
    shiftToEdit: DailyShiftSummary?,
    config: DriverConfig,
    initialDateEpoch: Long? = null,
    initialDateFormatted: String? = null,
    trips: List<TripRecord> = emptyList(),
    onDismiss: () -> Unit,
    onSave: (DailyShiftSummary) -> Unit
) {
    val context = LocalContext.current
    val lang = config.language
    val todayFormatted = remember {
        val sdf = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())
        sdf.format(Date())
    }

    val defaultDateFormatted = shiftToEdit?.dateFormatted ?: initialDateFormatted ?: todayFormatted
    val defaultDateEpoch = shiftToEdit?.dateEpochMillis ?: initialDateEpoch ?: System.currentTimeMillis()

    var dateFormatted by remember(shiftToEdit, initialDateFormatted) { mutableStateOf(defaultDateFormatted) }
    var dateEpoch by remember(shiftToEdit, initialDateEpoch) { mutableStateOf(defaultDateEpoch) }

    // Estimación automática basada en los viajes escaneados que fueron efectivamente aceptados
    val autoTripsForDate by remember(trips, dateEpoch, dateFormatted) {
        derivedStateOf {
            val cal = Calendar.getInstance()
            cal.timeInMillis = dateEpoch
            val targetYear = cal.get(Calendar.YEAR)
            val targetDay = cal.get(Calendar.DAY_OF_YEAR)
            trips.filter { trip ->
                trip.countsAsCompletedTrip() && run {
                    cal.timeInMillis = trip.timestamp
                    cal.get(Calendar.YEAR) == targetYear && cal.get(Calendar.DAY_OF_YEAR) == targetDay
                }
            }
        }
    }

    val autoUberTrips by remember(autoTripsForDate) {
        derivedStateOf { autoTripsForDate.filter { it.platform.equals("UBER", ignoreCase = true) } }
    }
    val autoDidiTrips by remember(autoTripsForDate) {
        derivedStateOf { autoTripsForDate.filter { it.platform.equals("DIDI", ignoreCase = true) } }
    }
    val autoCabifyTrips by remember(autoTripsForDate) {
        derivedStateOf { autoTripsForDate.filter { it.platform.equals("CABIFY", ignoreCase = true) } }
    }
    val autoIndriveTrips by remember(autoTripsForDate) {
        derivedStateOf { autoTripsForDate.filter { it.platform.equals("AREMO", ignoreCase = true) || it.platform.equals("INDRIVE", ignoreCase = true) } }
    }

    val autoTotalGross by remember(autoTripsForDate) {
        derivedStateOf { autoTripsForDate.sumOf { it.actualCollectedFare ?: it.grossFare } }
    }
    val autoTotalKm by remember(autoTripsForDate) {
        derivedStateOf { autoTripsForDate.sumOf { it.distanceKm } }
    }
    val autoTotalFuel by remember(autoTripsForDate) {
        derivedStateOf { autoTripsForDate.sumOf { it.fuelCost } }
    }
    val autoTotalHours by remember(autoTripsForDate) {
        derivedStateOf {
            val totalMin = autoTripsForDate.sumOf { it.durationMinutes }
            totalMin / 60.0
        }
    }

    var uberEarnings by remember { mutableStateOf(if (shiftToEdit != null && shiftToEdit.uberEarnings > 0) shiftToEdit.uberEarnings.toInt().toString() else "") }
    var uberKm by remember { mutableStateOf(if (shiftToEdit != null && shiftToEdit.uberKm > 0) shiftToEdit.uberKm.toString() else "") }
    var uberTrips by remember { mutableStateOf(if (shiftToEdit != null && shiftToEdit.uberTrips > 0) shiftToEdit.uberTrips.toString() else "") }

    var didiEarnings by remember { mutableStateOf(if (shiftToEdit != null && shiftToEdit.didiEarnings > 0) shiftToEdit.didiEarnings.toInt().toString() else "") }
    var didiKm by remember { mutableStateOf(if (shiftToEdit != null && shiftToEdit.didiKm > 0) shiftToEdit.didiKm.toString() else "") }
    var didiTrips by remember { mutableStateOf(if (shiftToEdit != null && shiftToEdit.didiTrips > 0) shiftToEdit.didiTrips.toString() else "") }

    var cabifyEarnings by remember { mutableStateOf(if (shiftToEdit != null && shiftToEdit.cabifyEarnings > 0) shiftToEdit.cabifyEarnings.toInt().toString() else "") }
    var cabifyKm by remember { mutableStateOf(if (shiftToEdit != null && shiftToEdit.cabifyKm > 0) shiftToEdit.cabifyKm.toString() else "") }
    var cabifyTrips by remember { mutableStateOf(if (shiftToEdit != null && shiftToEdit.cabifyTrips > 0) shiftToEdit.cabifyTrips.toString() else "") }

    var indriveEarnings by remember { mutableStateOf(if (shiftToEdit != null && shiftToEdit.indriveEarnings > 0) shiftToEdit.indriveEarnings.toInt().toString() else "") }
    var indriveKm by remember { mutableStateOf(if (shiftToEdit != null && shiftToEdit.indriveKm > 0) shiftToEdit.indriveKm.toString() else "") }
    var indriveTrips by remember { mutableStateOf(if (shiftToEdit != null && shiftToEdit.indriveTrips > 0) shiftToEdit.indriveTrips.toString() else "") }

    var otherEarnings by remember { mutableStateOf(if (shiftToEdit != null && shiftToEdit.otherEarnings > 0) shiftToEdit.otherEarnings.toInt().toString() else "") }
    var otherKm by remember { mutableStateOf(if (shiftToEdit != null && shiftToEdit.otherKm > 0) shiftToEdit.otherKm.toString() else "") }

    var fuelExpense by remember { mutableStateOf(if (shiftToEdit != null && shiftToEdit.fuelExpense > 0) shiftToEdit.fuelExpense.toInt().toString() else "") }
    var hoursWorked by remember { mutableStateOf(if (shiftToEdit != null && shiftToEdit.hoursWorked > 0) shiftToEdit.hoursWorked.toString() else "") }
    // bonusEarnings: pre-populate from stored shift if editing, else auto-calculate from live config
    var bonusEarnings by remember {
        mutableStateOf(
            when {
                shiftToEdit != null && shiftToEdit.bonusEarnings > 0 -> shiftToEdit.bonusEarnings.toInt().toString()
                config.bonusModeEnabled -> {
                    val earned = config.calculateEarnedBonus(config.bonusCompletedTrips)
                    if (earned > 0) earned.toInt().toString() else ""
                }
                else -> ""
            }
        )
    }
    var notes by remember { mutableStateOf(shiftToEdit?.notes ?: "") }

    // Live calculated sums
    val sumEarnings by remember {
        derivedStateOf {
            (uberEarnings.toDoubleOrNull() ?: 0.0) +
            (didiEarnings.toDoubleOrNull() ?: 0.0) +
            (cabifyEarnings.toDoubleOrNull() ?: 0.0) +
            (indriveEarnings.toDoubleOrNull() ?: 0.0) +
            (otherEarnings.toDoubleOrNull() ?: 0.0)
        }
    }

    val sumKm by remember {
        derivedStateOf {
            (uberKm.toDoubleOrNull() ?: 0.0) +
            (didiKm.toDoubleOrNull() ?: 0.0) +
            (cabifyKm.toDoubleOrNull() ?: 0.0) +
            (indriveKm.toDoubleOrNull() ?: 0.0) +
            (otherKm.toDoubleOrNull() ?: 0.0)
        }
    }

    val sumTrips by remember {
        derivedStateOf {
            (uberTrips.toIntOrNull() ?: 0) +
            (didiTrips.toIntOrNull() ?: 0) +
            (cabifyTrips.toIntOrNull() ?: 0) +
            (indriveTrips.toIntOrNull() ?: 0)
        }
    }

    val liveRatePerKm by remember {
        derivedStateOf {
            if (sumKm > 0) sumEarnings / sumKm else 0.0
        }
    }

    // Vehicle Odometer and Dead Km inputs
    var vehicleTotalKmInput by remember {
        mutableStateOf(
            if (shiftToEdit != null && shiftToEdit.vehicleTotalKm > 0) String.format(Locale.US, "%.1f", shiftToEdit.vehicleTotalKm)
            else if (shiftToEdit != null && shiftToEdit.deadKm > 0) String.format(Locale.US, "%.1f", shiftToEdit.totalKm + shiftToEdit.deadKm)
            else ""
        )
    }

    var deadKmInput by remember {
        mutableStateOf(
            if (shiftToEdit != null && shiftToEdit.deadKm > 0) String.format(Locale.US, "%.1f", shiftToEdit.deadKm)
            else if (shiftToEdit != null && shiftToEdit.vehicleTotalKm > shiftToEdit.totalKm) String.format(Locale.US, "%.1f", shiftToEdit.vehicleTotalKm - shiftToEdit.totalKm)
            else ""
        )
    }

    val parsedVehicleTotalKm by remember {
        derivedStateOf { vehicleTotalKmInput.toDoubleOrNull() ?: 0.0 }
    }

    val parsedDeadKm by remember {
        derivedStateOf { deadKmInput.toDoubleOrNull() ?: 0.0 }
    }

    val effectiveDialogDeadKm by remember {
        derivedStateOf {
            when {
                parsedDeadKm > 0.0 -> parsedDeadKm
                parsedVehicleTotalKm > sumKm -> parsedVehicleTotalKm - sumKm
                else -> 0.0
            }
        }
    }

    val effectiveDialogCarKm by remember {
        derivedStateOf {
            when {
                parsedVehicleTotalKm > 0.0 -> parsedVehicleTotalKm
                parsedDeadKm > 0.0 -> sumKm + parsedDeadKm
                else -> sumKm
            }
        }
    }

    val dialogDeadKmPercent by remember {
        derivedStateOf {
            if (effectiveDialogCarKm > 0.0) (effectiveDialogDeadKm / effectiveDialogCarKm) * 100.0 else 0.0
        }
    }

    val dialogProductivePercent by remember {
        derivedStateOf {
            if (effectiveDialogCarKm > 0.0) (sumKm / effectiveDialogCarKm) * 100.0 else 0.0
        }
    }

    val dialogRatePerCarKm by remember {
        derivedStateOf {
            if (effectiveDialogCarKm > 0.0) sumEarnings / effectiveDialogCarKm else liveRatePerKm
        }
    }

    val parsedFuelExpense by remember {
        derivedStateOf { fuelExpense.toDoubleOrNull() ?: 0.0 }
    }

    val parsedBonusEarnings by remember {
        derivedStateOf { bonusEarnings.toDoubleOrNull() ?: 0.0 }
    }

    // Costo estimado de desgaste/mantenimiento por los kilómetros recorridos por el vehículo
    val estimatedKmWearCost by remember {
        derivedStateOf { effectiveDialogCarKm * config.maintenanceCostPerKm }
    }

    // Ganancia neta real del día: (Ganancias Apps + Bonos) - Gastos de Combustible
    val dialogNetProfit by remember {
        derivedStateOf { (sumEarnings + parsedBonusEarnings) - parsedFuelExpense }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            shape = RoundedCornerShape(20.dp),
            color = Color(0xFF0F172A)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = if (shiftToEdit == null) "➕ Cierre de Turno / Fin del Día" else "✏️ Editar Cierre Diario",
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Black
                        )
                        Text(
                            text = "Ingresa lo generado en cada aplicación",
                            color = Color(0xFF94A3B8),
                            fontSize = 12.sp
                        )
                    }

                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Cerrar", tint = Color.White)
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Live Summary Strip Card
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF064E3B)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("TOTAL GENERADO (BRUTO)", color = Color(0xFF6EE7B7), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    CurrencyFormatter.format(sumEarnings, config),
                                    color = Color.White,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Black
                                )
                            }

                            Column(horizontalAlignment = Alignment.End) {
                                Text("KM TOTALES", color = Color(0xFF6EE7B7), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    "${String.format(Locale.US, "%.1f", sumKm)} km",
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                if (sumKm > 0) {
                                    Text(
                                        "${CurrencyFormatter.format(liveRatePerKm, config)}/km",
                                        color = Color(0xFF34D399),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        // Discriminación de Gastos y Ganancia Neta Final del Día
                        if (parsedFuelExpense > 0 || parsedBonusEarnings > 0) {
                            HorizontalDivider(color = Color(0xFF047857).copy(alpha = 0.5f), thickness = 0.8.dp)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (parsedBonusEarnings > 0) {
                                        Text(
                                            "Bonos: +${CurrencyFormatter.format(parsedBonusEarnings, config)}",
                                            color = Color(0xFFFBBF24),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    if (parsedFuelExpense > 0) {
                                        Text(
                                            "Combustible: -${CurrencyFormatter.format(parsedFuelExpense, config)}",
                                            color = Color(0xFFFCA5A5),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                Text(
                                    "Ganancia Neta: ${CurrencyFormatter.format(dialogNetProfit, config)}",
                                    color = Color(0xFF6EE7B7),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Black
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Form Content
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Date & Shifts Quick Select with Interactive Calendar
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = dateFormatted,
                                    onValueChange = { dateFormatted = it },
                                    label = { Text("Fecha (dd/mm/aaaa)") },
                                    modifier = Modifier.weight(1f),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = Color(0xFF00C853),
                                        unfocusedBorderColor = Color(0xFF334155),
                                        focusedTextColor = Color.White,
                                        unfocusedTextColor = Color.White
                                    ),
                                    shape = RoundedCornerShape(10.dp)
                                )

                                IconButton(
                                    onClick = {
                                        val cal = Calendar.getInstance().apply { timeInMillis = dateEpoch }
                                        DatePickerDialog(
                                            context,
                                            { _, year, month, dayOfMonth ->
                                                val pickedCal = Calendar.getInstance().apply {
                                                    set(year, month, dayOfMonth, 12, 0, 0)
                                                }
                                                val sdf = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())
                                                dateFormatted = sdf.format(pickedCal.time)
                                                dateEpoch = pickedCal.timeInMillis
                                            },
                                            cal.get(Calendar.YEAR),
                                            cal.get(Calendar.MONTH),
                                            cal.get(Calendar.DAY_OF_MONTH)
                                        ).show()
                                    },
                                    modifier = Modifier
                                        .size(46.dp)
                                        .background(Color(0xFF1E293B), RoundedCornerShape(10.dp))
                                        .border(1.dp, Color(0xFF38BDF8), RoundedCornerShape(10.dp))
                                ) {
                                    Icon(
                                        Icons.Default.CalendarMonth,
                                        contentDescription = "Abrir Calendario",
                                        tint = Color(0xFF38BDF8)
                                    )
                                }

                                Button(
                                    onClick = {
                                        val sdf = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())
                                        val cal = Calendar.getInstance()
                                        dateFormatted = sdf.format(cal.time)
                                        dateEpoch = cal.timeInMillis
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E293B))
                                ) {
                                    Text("Hoy", color = Color.White, fontSize = 12.sp)
                                }

                                Button(
                                    onClick = {
                                        val sdf = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())
                                        val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
                                        dateFormatted = sdf.format(cal.time)
                                        dateEpoch = cal.timeInMillis
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E293B))
                                ) {
                                    Text("Ayer", color = Color.White, fontSize = 12.sp)
                                }
                            }
                        }
                    }

                    // 🤖 TARJETA COMPARATIVA: ESTIMACIÓN AUTOMÁTICA DEL ESCÁNER
                    item {
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                            border = BorderStroke(1.2.dp, Color(0xFF38BDF8).copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("🤖", fontSize = 18.sp)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Column {
                                            Text(
                                                text = "ESTIMACIÓN AUTOMÁTICA DEL ESCÁNER",
                                                color = Color(0xFF38BDF8),
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = "${autoTripsForDate.size} viajes aceptados registrados para esta fecha",
                                                color = Color(0xFF94A3B8),
                                                fontSize = 10.5.sp
                                            )
                                        }
                                    }
                                    Text(
                                        text = CurrencyFormatter.format(autoTotalGross, config),
                                        color = Color.White,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Black
                                    )
                                }

                                if (autoTripsForDate.isNotEmpty()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        if (autoUberTrips.isNotEmpty()) {
                                            Text(
                                                "Uber: ${autoUberTrips.size}v (${CurrencyFormatter.format(autoUberTrips.sumOf { it.actualCollectedFare ?: it.grossFare }, config)})",
                                                color = Color(0xFFE2E8F0),
                                                fontSize = 10.5.sp,
                                                modifier = Modifier
                                                    .background(Color(0xFF0F172A), RoundedCornerShape(6.dp))
                                                    .padding(horizontal = 6.dp, vertical = 3.dp)
                                            )
                                        }
                                        if (autoDidiTrips.isNotEmpty()) {
                                            Text(
                                                "DiDi: ${autoDidiTrips.size}v (${CurrencyFormatter.format(autoDidiTrips.sumOf { it.actualCollectedFare ?: it.grossFare }, config)})",
                                                color = Color(0xFFFF9800),
                                                fontSize = 10.5.sp,
                                                modifier = Modifier
                                                    .background(Color(0xFF0F172A), RoundedCornerShape(6.dp))
                                                    .padding(horizontal = 6.dp, vertical = 3.dp)
                                            )
                                        }
                                        if (autoIndriveTrips.isNotEmpty()) {
                                            Text(
                                                "aRemo: ${autoIndriveTrips.size}v (${CurrencyFormatter.format(autoIndriveTrips.sumOf { it.actualCollectedFare ?: it.grossFare }, config)})",
                                                color = Color(0xFF00E676),
                                                fontSize = 10.5.sp,
                                                modifier = Modifier
                                                    .background(Color(0xFF0F172A), RoundedCornerShape(6.dp))
                                                    .padding(horizontal = 6.dp, vertical = 3.dp)
                                            )
                                        }
                                    }

                                    Button(
                                        onClick = {
               
                                         if (autoUberTrips.isNotEmpty()) {
                                                uberEarnings = autoUberTrips.sumOf { it.actualCollectedFare ?: it.grossFare }.toInt().toString()
                                                uberTrips = autoUberTrips.size.toString()
                                                uberKm = String.format(Locale.US, "%.1f", autoUberTrips.sumOf { it.distanceKm })
                                            }
                                            if (autoDidiTrips.isNotEmpty()) {
                                                didiEarnings = autoDidiTrips.sumOf { it.actualCollectedFare ?: it.grossFare }.toInt().toString()
                                                didiTrips = autoDidiTrips.size.toString()
                                                didiKm = String.format(Locale.US, "%.1f", autoDidiTrips.sumOf { it.distanceKm })
                                            }
                                            if (autoCabifyTrips.isNotEmpty()) {
                                                cabifyEarnings = autoCabifyTrips.sumOf { it.actualCollectedFare ?: it.grossFare }.toInt().toString()
                                                cabifyTrips = autoCabifyTrips.size.toString()
                                                cabifyKm = String.format(Locale.US, "%.1f", autoCabifyTrips.sumOf { it.distanceKm })
                                            }
                                            if (autoIndriveTrips.isNotEmpty()) {
                                                indriveEarnings = autoIndriveTrips.sumOf { it.actualCollectedFare ?: it.grossFare }.toInt().toString()
                                                indriveTrips = autoIndriveTrips.size.toString()
                                                indriveKm = String.format(Locale.US, "%.1f", autoIndriveTrips.sumOf { it.distanceKm })
                                            }
                                            if (autoTotalFuel > 0) {
                                                fuelExpense = autoTotalFuel.toInt().toString()
                                            }
                                            if (autoTotalHours > 0) {
                                                hoursWorked = String.format(Locale.US, "%.1f", autoTotalHours)
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(Icons.Default.Bolt, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("⚡ Autocompletar con Datos del Escáner", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                } else {
                                    Text(
                                        text = "ℹ️ No hay viajes marcados como aceptados para este día. Los campos están libres para que ingreses los montos de tus aplicaciones.",
                                        color = Color(0xFF94A3B8),
                                        fontSize = 11.sp
                                    )
                                }

                                // Comparativa en tiempo real con lo ingresado (Dinero y Cantidad de Viajes)
                                val diffMoney = sumEarnings - autoTotalGross
                                val diffTrips = sumTrips - autoTripsForDate.size

                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(Color(0xFF0F172A), RoundedCornerShape(10.dp))
                                        .border(
                                            1.dp,
                                            if (diffTrips > 0 || diffMoney > 0) Color(0xFF10B981).copy(alpha = 0.5f)
                                            else if (diffTrips < 0 || diffMoney < 0) Color(0xFFEF4444).copy(alpha = 0.4f)
                                            else Color(0xFF334155),
                                            RoundedCornerShape(10.dp)
                                        )
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Diferencia en Dinero:", color = Color(0xFF94A3B8), fontSize = 11.sp)
                                        Text(
                                            text = if (diffMoney >= 0) "+${CurrencyFormatter.format(diffMoney, config)} a favor" else "-${CurrencyFormatter.format(-diffMoney, config)} faltante",
                                            color = if (diffMoney >= 0) Color(0xFF34D399) else Color(0xFFF87171),
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Viajes: Real vs Escáner:", color = Color(0xFF94A3B8), fontSize = 11.sp)
                                        val tripsBadgeText = when {
                                            diffTrips > 0 -> "Te faltaron cargar $diffTrips viajes en escáner"
                                            diffTrips < 0 -> "${-diffTrips} viajes más en escáner"
                                            else -> "Coincide exacto (${sumTrips} viajes)"
                                        }
                                        Text(
                                            text = tripsBadgeText,
                                            color = if (diffTrips >= 0) Color(0xFF38BDF8) else Color(0xFFFBBF24),
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }

                                    if (diffTrips > 0 && diffMoney > 0) {
                                        Text(
                                            text = "💡 Al guardar este cierre, la app toma tus montos reales cargados como verdad absoluta para tus estadísticas.",
                                            color = Color(0xFF6EE7B7),
                                            fontSize = 10.sp,
                                            lineHeight = 14.sp
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 1. UBER CARD
                    item {
                        AppInputSection(
                            appName = "UBER",
                            brandColor = Color(0xFFFFFFFF),
                            earnings = uberEarnings,
                            onEarningsChange = { uberEarnings = it },
                            km = uberKm,
                            onKmChange = { uberKm = it },
                            trips = uberTrips,
                            onTripsChange = { uberTrips = it },
                            currencySymbol = config.currencySymbol
                        )
                    }

                    // 2. DIDI CARD
                    item {
                        AppInputSection(
                            appName = "DiDi",
                            brandColor = Color(0xFFFF5722),
                            earnings = didiEarnings,
                            onEarningsChange = { didiEarnings = it },
                            km = didiKm,
                            onKmChange = { didiKm = it },
                            trips = didiTrips,
                            onTripsChange = { didiTrips = it },
                            currencySymbol = config.currencySymbol
                        )
                    }

                    // 3. CABIFY CARD
                    item {
                        AppInputSection(
                            appName = "CABIFY",
                            brandColor = Color(0xFF7C4DFF),
                            earnings = cabifyEarnings,
                            onEarningsChange = { cabifyEarnings = it },
                            km = cabifyKm,
                            onKmChange = { cabifyKm = it },
                            trips = cabifyTrips,
                            onTripsChange = { cabifyTrips = it },
                            currencySymbol = config.currencySymbol
                        )
                    }

                    // 4. AREMO CARD
                    item {
                        AppInputSection(
                            appName = "aRemo",
                            brandColor = Color(0xFF00C853),
                            earnings = indriveEarnings,
                            onEarningsChange = { indriveEarnings = it },
                            km = indriveKm,
                            onKmChange = { indriveKm = it },
                            trips = indriveTrips,
                            onTripsChange = { indriveTrips = it },
                            currencySymbol = config.currencySymbol
                        )
                    }

                    // 5. OTHER / PRIVATE TRIPS
                    item {
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Text("VIAJES PARTICULARES / OTROS", color = Color(0xFF94A3B8), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = otherEarnings,
                                        onValueChange = { otherEarnings = it },
                                        label = { Text("Dinero (${config.currencySymbol})") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                    OutlinedTextField(
                                        value = otherKm,
                                        onValueChange = { otherKm = it },
                                        label = { Text("Km recorridos") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                }
                            }
                        }
                    }

                    // 5.5 KILÓMETROS MUERTOS Y ODÓMETRO
                    item {
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "ODÓMETRO Y KM MUERTOS (EN VACÍO)",
                                        color = Color(0xFFF97316),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    if (effectiveDialogDeadKm > 0) {
                                        Text(
                                            "${String.format(Locale.US, "%.0f", dialogDeadKmPercent)}% en vacío",
                                            color = Color(0xFFFDBA74),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }

                                Text(
                                    "Ingresa el odómetro total que rodó el auto o los km en vacío (sin viaje). Al ingresar uno, el otro se calcula automáticamente restando los km de viajes.",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 11.sp
                                )

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = vehicleTotalKmInput,
                                        onValueChange = { newVal ->
                                            vehicleTotalKmInput = newVal
                                            val carVal = newVal.toDoubleOrNull()
                                            if (carVal != null && carVal >= sumKm) {
                                                deadKmInput = String.format(Locale.US, "%.1f", carVal - sumKm)
                                            } else if (carVal != null && carVal < sumKm) {
                                                deadKmInput = "0"
                                            }
                                        },
                                        label = { Text("Km Totales del Auto") },
                                        placeholder = { Text(if (sumKm > 0) "Ej: ${String.format(Locale.US, "%.0f", sumKm + 25)}" else "Odómetro") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(10.dp)
                                    )

                                    OutlinedTextField(
                                        value = deadKmInput,
                                        onValueChange = { newVal ->
                                            deadKmInput = newVal
                                            val deadVal = newVal.toDoubleOrNull()
                                            if (deadVal != null) {
                                                vehicleTotalKmInput = String.format(Locale.US, "%.1f", sumKm + deadVal)
                                            }
                                        },
                                        label = { Text("Km Muertos (vacío)") },
                                        placeholder = { Text("Ej: 25.0") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                }

                                if (effectiveDialogCarKm > 0) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(Color(0xFF0F172A), RoundedCornerShape(10.dp))
                                            .padding(10.dp)
                                    ) {
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    "Con viaje: ${String.format(Locale.US, "%.1f", sumKm)} km",
                                                    color = Color(0xFF00E676),
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                Text(
                                                    "En vacío: ${String.format(Locale.US, "%.1f", effectiveDialogDeadKm)} km",
                                                    color = Color(0xFFF97316),
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                Text(
                                                    "Auto: ${String.format(Locale.US, "%.1f", effectiveDialogCarKm)} km",
                                                    color = Color.White,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }

                                            ClipProgressBar(
                                                productivePercent = dialogProductivePercent,
                                                deadPercent = dialogDeadKmPercent
                                            )

                                            if (sumEarnings > 0 && effectiveDialogCarKm > 0) {
                                                Text(
                                                    "Rendimiento real del auto: ${CurrencyFormatter.format(dialogRatePerCarKm, config)}/km total",
                                                    color = Color(0xFF6EE7B7),
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 6. EXPENSES & HOURS
                    item {
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("GASTOS Y HORAS DEL DÍA (OPCIONAL)", color = Color(0xFF94A3B8), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = fuelExpense,
                                        onValueChange = { fuelExpense = it },
                                        label = { Text("Gasto Nafta/GNC (${config.currencySymbol})") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                    OutlinedTextField(
                                        value = hoursWorked,
                                        onValueChange = { hoursWorked = it },
                                        label = { Text("Horas trabajadas") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                }

                                if (parsedFuelExpense > 0 || estimatedKmWearCost > 0) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = Color(0xFF0F172A),
                                        border = BorderStroke(1.dp, Color(0xFF334155)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text("Gastos de Combustible ingresados:", color = Color(0xFF94A3B8), fontSize = 11.sp)
                                                Text("- ${CurrencyFormatter.format(parsedFuelExpense, config)}", color = Color(0xFFFCA5A5), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                            }
                                            if (estimatedKmWearCost > 0) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Text("Desgaste est. (${String.format(Locale.US, "%.1f", effectiveDialogCarKm)} km x ${CurrencyFormatter.format(config.maintenanceCostPerKm, config)}):", color = Color(0xFF64748B), fontSize = 10.5.sp)
                                                    Text("~ ${CurrencyFormatter.format(estimatedKmWearCost, config)}", color = Color(0xFF94A3B8), fontSize = 10.5.sp)
                                                }
                                            }
                                            HorizontalDivider(color = Color(0xFF334155), thickness = 0.5.dp)
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text("GANANCIA NETA FINAL (Limpia):", color = Color(0xFF38BDF8), fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                                Text(
                                                    CurrencyFormatter.format(dialogNetProfit, config),
                                                    color = if (dialogNetProfit >= 0) Color(0xFF00E676) else Color(0xFFEF4444),
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Black
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 7. BONUS / MISSIONS (only shown when bonus mode is active or editing a shift with bonus)
                    if (config.bonusModeEnabled || (shiftToEdit != null && shiftToEdit.bonusEarnings > 0)) {
                        item {
                            Card(
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("🎯 BONOS / MISIONES (OPCIONAL)", color = Color(0xFFFBBF24), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    OutlinedTextField(
                                        value = bonusEarnings,
                                        onValueChange = { bonusEarnings = it },
                                        label = { Text("Dinero ganado por bonos (${config.currencySymbol})") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                    if (bonusEarnings.isNotEmpty() && (bonusEarnings.toDoubleOrNull() ?: 0.0) > 0) {
                                        Text(
                                            "✅ Se mostrará discriminado del resto de las ganancias",
                                            color = Color(0xFF6EE7B7),
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                    // 7.5 PRE-CLOSE SUMMARY REVIEW (Sin pérdida ni duplicación)
                    item {
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                            border = BorderStroke(1.dp, Color(0xFF10B981)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    "REVISIÓN PREVIA AL CIERRE ($dateFormatted)",
                                    color = Color(0xFF6EE7B7),
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Black
                                )
                                Text(
                                    "Viajes finalizados: $sumTrips · Cobrado: ${CurrencyFormatter.format(sumEarnings + parsedBonusEarnings, config)} · Gasto combustible: ${CurrencyFormatter.format(parsedFuelExpense, config)}",
                                    color = Color(0xFFE2E8F0),
                                    fontSize = 11.sp
                                )
                                Text(
                                    "Rentabilidad neta a guardar: ${CurrencyFormatter.format(dialogNetProfit, config)} (sin duplicar viajes ni cargas del mismo día).",
                                    color = if (dialogNetProfit >= 0) Color(0xFF00E676) else Color(0xFFEF4444),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Actions Button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Cancelar", color = Color(0xFF94A3B8))
                    }

                    Button(
                        onClick = {
                            val finalDateEpoch = try {
                                val sdf = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())
                                sdf.parse(dateFormatted)?.time ?: dateEpoch
                            } catch (e: Exception) {
                                dateEpoch
                            }

                            val newShift = DailyShiftSummary(
                                id = shiftToEdit?.id ?: 0L,
                                dateEpochMillis = finalDateEpoch,
                                dateFormatted = dateFormatted,
                                uberEarnings = uberEarnings.toDoubleOrNull() ?: 0.0,
                                uberKm = uberKm.toDoubleOrNull() ?: 0.0,
                                uberTrips = uberTrips.toIntOrNull() ?: 0,
                                didiEarnings = didiEarnings.toDoubleOrNull() ?: 0.0,
                                didiKm = didiKm.toDoubleOrNull() ?: 0.0,
                                didiTrips = didiTrips.toIntOrNull() ?: 0,
                                cabifyEarnings = cabifyEarnings.toDoubleOrNull() ?: 0.0,
                                cabifyKm = cabifyKm.toDoubleOrNull() ?: 0.0,
                                cabifyTrips = cabifyTrips.toIntOrNull() ?: 0,
                                indriveEarnings = indriveEarnings.toDoubleOrNull() ?: 0.0,
                                indriveKm = indriveKm.toDoubleOrNull() ?: 0.0,
                                indriveTrips = indriveTrips.toIntOrNull() ?: 0,
                                otherEarnings = otherEarnings.toDoubleOrNull() ?: 0.0,
                                otherKm = otherKm.toDoubleOrNull() ?: 0.0,
                                otherTrips = 0,
                                totalEarnings = sumEarnings,
                                totalKm = sumKm,
                                totalTrips = sumTrips,
                                fuelExpense = fuelExpense.toDoubleOrNull() ?: 0.0,
                                hoursWorked = hoursWorked.toDoubleOrNull() ?: 0.0,
                                bonusEarnings = bonusEarnings.toDoubleOrNull() ?: 0.0,
                                vehicleTotalKm = effectiveDialogCarKm,
                                deadKm = effectiveDialogDeadKm,
                                notes = notes
                            )
                            onSave(newShift)
                        },
                        modifier = Modifier.weight(2f),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B))
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color.Black)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("💾 Guardar Cierre del Día", color = Color.Black, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

/**
 * Reusable row input component for an app inside the shift closing dialog.
 */
@Composable
fun AppInputSection(
    appName: String,
    brandColor: Color,
    earnings: String,
    onEarningsChange: (String) -> Unit,
    km: String,
    onKmChange: (String) -> Unit,
    trips: String,
    onTripsChange: (String) -> Unit,
    currencySymbol: String
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .background(brandColor, CircleShape)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = appName,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = earnings,
                    onValueChange = onEarningsChange,
                    label = { Text("Ganancia ($currencySymbol)") },
                    placeholder = { Text("0") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1.3f),
                    shape = RoundedCornerShape(10.dp)
                )

                OutlinedTextField(
                    value = km,
                    onValueChange = onKmChange,
                    label = { Text("Km") },
                    placeholder = { Text("0.0") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                )

                OutlinedTextField(
                    value = trips,
                    onValueChange = onTripsChange,
                    label = { Text("Viajes (#)") },
                    placeholder = { Text("0") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                )
            }
        }
    }
}

@Composable
private fun SourceStatColumn(
    title: String,
    earnings: Double,
    trips: Int,
    color: Color,
    config: DriverConfig,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.padding(end = 8.dp)) {
        Text(title, color = Color(0xFFCBD5E1), fontSize = 9.5.sp, maxLines = 1)
        Text(
            CurrencyFormatter.format(earnings, config),
            color = color,
            fontSize = 13.sp,
            fontWeight = FontWeight.Black
        )
        Text("$trips viajes", color = Color(0xFF94A3B8), fontSize = 9.sp)
    }
}

@Composable
private fun SummaryMetric(
    title: String,
    value: String,
    subtitle: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.padding(end = 8.dp)) {
        Text(title, color = Color(0xFFCBD5E1), fontSize = 9.5.sp, maxLines = 1)
        Text(value, color = color, fontSize = 13.sp, fontWeight = FontWeight.Black)
        Text(subtitle, color = Color(0xFF64748B), fontSize = 8.5.sp, maxLines = 1)
    }
}

/** Duración legible: "1 h 05 min", "42 min" o "0 min". */
private fun formatMinutes(minutes: Double): String {
    if (!minutes.isFinite() || minutes <= 0.0) return "0 min"
    val total = minutes.toInt().coerceAtLeast(0)
    val hours = total / 60
    val mins = total % 60
    return when {
        hours > 0 && mins > 0 -> "${hours} h ${mins.toString().padStart(2, '0')} min"
        hours > 0 -> "${hours} h"
        else -> "$mins min"
    }
}
