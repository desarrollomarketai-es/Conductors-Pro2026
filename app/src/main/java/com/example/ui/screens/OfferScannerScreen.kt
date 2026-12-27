package com.example.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Help
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.MainActivity
import com.example.data.model.DailyShiftSummary
import com.example.data.model.DriverConfig
import com.example.data.model.TripRecord
import com.example.domain.CurrencyFormatter
import com.example.domain.FinancialGoalManager
import com.example.domain.FuelReminderHelper
import com.example.domain.LiveOfferAssistant
import com.example.domain.ScreenCaptureService
import com.example.domain.TripNotificationListenerService
import com.example.domain.TripOfferAccessibilityService
import com.example.hub.diagnostics.AccessibilityHealthMonitor
import com.example.hub.diagnostics.AccessibilityHealthMonitor.HealthAnomaly
import com.example.hub.diagnostics.AccessibilityHealthMonitor.HealthState
import com.example.ui.components.ActiveTripMiniHub
import com.example.ui.components.FinancialGoalDialog
import com.example.ui.components.MiniGoalProgressWidget
import com.example.ui.components.SetDailyGoalDialog
import com.example.ui.viewmodel.AppViewModel
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.graphics.Brush
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.ui.draw.scale

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun OfferScannerScreen(viewModel: AppViewModel) {
    val context = LocalContext.current
    val isScannerEnabled by viewModel.isScannerEnabled.collectAsState()
    val isScreenCaptureRunning by ScreenCaptureService.isRunning.collectAsState()
    val trips by viewModel.trips.collectAsState()
    val dailyShifts by viewModel.dailyShifts.collectAsState()
    val diagnosticLogs by LiveOfferAssistant.diagnosticLogs.collectAsState()
    val config by viewModel.config.collectAsState()
    val a11yHealth by AccessibilityHealthMonitor.snapshot.collectAsState()

    var showGoalDialog by remember { mutableStateOf(false) }
    var showDailyGoalDialog by remember { mutableStateOf(false) }
    var showClearTripsDialog by remember { mutableStateOf(false) }
    var showQuickExpenseDialog by remember { mutableStateOf(false) }
    var showSubscriptionDialog by remember { mutableStateOf(false) }
    var selectedExpenseCategory by remember { mutableStateOf("Combustible GNC") }
    var expenseAmountInput by remember { mutableStateOf("") }
    var testInputText by remember { mutableStateOf("") }
    var hasOverlayPermission by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var hasAccessibilityPermission by remember { mutableStateOf(TripOfferAccessibilityService.isServiceEnabled(context)) }
    var hasNotificationAccess by remember {
        mutableStateOf(TripNotificationListenerService.isNotificationAccessGranted(context))
    }

    var showManualShiftDialog by remember { mutableStateOf(false) }
    var tripFilterTab by remember { mutableStateOf(0) } // 0: Todos, 1: Aceptados, 2: Sin Aceptar
    var searchQuery by remember { mutableStateOf("") }

    val activeTrips = remember(trips) {
        com.example.hub.engine.TripLifecycle.activeTrips(trips)
    }
    val activeTrip = activeTrips.firstOrNull()

    val todayTrips = remember(trips) {
        val cal = Calendar.getInstance()
        val curYear = cal.get(Calendar.YEAR)
        val curDay = cal.get(Calendar.DAY_OF_YEAR)
        trips.filter { trip ->
            cal.timeInMillis = trip.timestamp
            cal.get(Calendar.YEAR) == curYear && cal.get(Calendar.DAY_OF_YEAR) == curDay
        }
    }
    val todayDetectedTrips = remember(todayTrips) { todayTrips.filterNot { it.isManual } }
    val todayAcceptedOffers = remember(todayDetectedTrips) {
        todayDetectedTrips.filter { trip ->
            trip.wasAccepted || com.example.hub.engine.TripLifecycle.countsAsAccepted(trip.state)
        }
    }
    // Los viajes manuales también son ingresos realizados y sí cuentan para la meta,
    // aunque nunca se mezclan con el denominador de ofertas del escáner.
    val todayCompletedTrips = remember(todayTrips) {
        todayTrips.filter { com.example.hub.engine.TripLifecycle.countsAsCompleted(it.state) }
    }
    val todayShift = remember(dailyShifts) {
        val now = Calendar.getInstance()
        dailyShifts.firstOrNull { shift ->
            val shiftCalendar = Calendar.getInstance().apply { timeInMillis = shift.dateEpochMillis }
            shiftCalendar.get(Calendar.YEAR) == now.get(Calendar.YEAR) &&
                shiftCalendar.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR)
        }
    }
    val todayNetEarnings = remember(config, dailyShifts, todayTrips) {
        FinancialGoalManager.calculateProgress(
            config = config,
            dailyShifts = dailyShifts,
            trips = todayTrips,
            overridePeriod = "DAILY"
        ).currentEarnings
    }
    val todayHoursWorked = remember(todayCompletedTrips, todayShift) {
        if (todayCompletedTrips.isNotEmpty()) {
            todayCompletedTrips.sumOf { it.durationMinutes.coerceAtLeast(0.0) } / 60.0
        } else {
            todayShift?.hoursWorked ?: 0.0
        }
    }
    val todayHourlyRate = remember(todayNetEarnings, todayHoursWorked, config) {
        if (todayHoursWorked > 0.3) todayNetEarnings / todayHoursWorked
        else (config.dailyIncomeGoal / config.plannedDailyHours.coerceIn(2, 14)).coerceAtLeast(0.0)
    }

    val dailyTarget = config.dailyIncomeGoal.coerceAtLeast(1000.0)
    val remainingToGoal = (dailyTarget - todayNetEarnings).coerceAtLeast(0.0)
    val estimatedHoursRemaining = if (remainingToGoal > 0 && todayHourlyRate > 0) remainingToGoal / todayHourlyRate else 0.0
    val avgNetPerTrip = when {
        todayCompletedTrips.isNotEmpty() -> todayNetEarnings / todayCompletedTrips.size
        todayShift != null && todayShift.totalTrips > 0 -> todayNetEarnings / todayShift.totalTrips
        else -> 0.0
    }
    val estimatedTripsRemaining = if (remainingToGoal > 0 && avgNetPerTrip > 0) kotlin.math.ceil(remainingToGoal / avgNetPerTrip).toInt() else -1

    val filteredTrips = remember(trips, tripFilterTab, searchQuery) {
        trips.filter { trip ->
            val matchesTab = when (tripFilterTab) {
                1 -> trip.wasAccepted
                2 -> !trip.wasAccepted
                else -> true
            }
            val q = searchQuery.trim().lowercase(Locale.ROOT)
            val matchesQuery = if (q.isBlank()) true else {
                trip.destination.lowercase(Locale.ROOT).contains(q) ||
                trip.origin.lowercase(Locale.ROOT).contains(q) ||
                trip.platform.lowercase(Locale.ROOT).contains(q) ||
                trip.grossFare.toInt().toString().contains(q) ||
                trip.netProfit.toInt().toString().contains(q)
            }
            matchesTab && matchesQuery
        }
    }

    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current

    fun refreshPermissions() {
        hasOverlayPermission = Settings.canDrawOverlays(context)
        hasAccessibilityPermission = TripOfferAccessibilityService.isServiceEnabled(context)
        hasNotificationAccess = TripNotificationListenerService.isNotificationAccessGranted(context)
        AccessibilityHealthMonitor.init(context)
        AccessibilityHealthMonitor.refresh()
    }

    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(Unit) {
        refreshPermissions()
    }

    val isFullActive = isScannerEnabled && hasOverlayPermission && (isScreenCaptureRunning || hasAccessibilityPermission)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(4.dp))
        }

        // 1. MINI HUB DEL VIAJE ACTIVO (independiente de las ofertas)
        activeTrip?.let { trip ->
            stickyHeader(key = "active-trip-mini-hub") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF101D35))
                        .padding(vertical = 4.dp)
                ) {
                    ActiveTripMiniHub(
                        viewModel = viewModel,
                        trip = trip,
                        activeTrips = activeTrips,
                        activeCount = activeTrips.size
                    )
                }
            }
        }



        // 2. BANNER DE SUSCRIPCIÓN COMPACTO (1 LÍNEA)
        item {
            val trialDays = config.getTrialRemainingDays()
            val isValid = config.isSubscriptionValid()

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = when {
                    !isValid -> Color(0xFF7F1D1D)
                    config.isPermanentlyUnlocked -> Color(0xFF78350F)
                    config.subscriptionExpiryDate > System.currentTimeMillis() -> Color(0xFF064E3B)
                    else -> Color(0xFF0C4A6E)
                },
                border = BorderStroke(
                    1.dp,
                    when {
                        !isValid -> Color(0xFFEF4444)
                        config.isPermanentlyUnlocked -> Color(0xFFF59E0B)
                        config.subscriptionExpiryDate > System.currentTimeMillis() -> Color(0xFF10B981)
                        else -> Color(0xFF38BDF8)
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showSubscriptionDialog = true }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = when {
                                !isValid -> "⛔"
                                config.isPermanentlyUnlocked -> "👑"
                                config.subscriptionExpiryDate > System.currentTimeMillis() -> "⭐"
                                else -> "🎁"
                            },
                            fontSize = 14.sp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = when {
                                !isValid -> "Suscripción Vencida • Toca para renovar"
                                config.isPermanentlyUnlocked -> "Licencia Permanente VIP"
                                config.subscriptionExpiryDate > System.currentTimeMillis() -> "Suscripción Activa"
                                else -> "Prueba Gratuita: $trialDays días restantes"
                            },
                            color = Color.White,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Text(
                        text = if (!isValid) "ACTIVAR" else "VER",
                        color = if (!isValid) Color(0xFFFCA5A5) else Color(0xFF38BDF8),
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                }
            }
        }

        // 2.5 PROGRESO DE META DIARIA/SEMANAL: ahora conectado al escáner.
        item {
            MiniGoalProgressWidget(
                config = config,
                dailyShifts = dailyShifts,
                trips = trips,
                onClick = { showDailyGoalDialog = true }
            )
        }

        // 3. BARRA DE ACCIONES RÁPIDAS (CHIPS SUPERIORES SCROLLEABLES / HORIZONTALES)
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Chip 1: estado real de servicios (habilitado + conectado + sin anomalías).
                val a11yOk = a11yHealth.settingEnabled &&
                    a11yHealth.connected &&
                    !a11yHealth.hasRealAnomaly
                val allServicesActive = hasOverlayPermission && a11yOk
                val chipIsWarning = a11yHealth.hasRealAnomaly || !a11yHealth.settingEnabled
                val chipColor = when {
                    allServicesActive -> Color(0xFF064E3B)
                    chipIsWarning -> Color(0xFF7F1D1D)
                    else -> Color(0xFF78350F)
                }
                val chipBorder = when {
                    allServicesActive -> Color(0xFF10B981)
                    chipIsWarning -> Color(0xFFEF4444)
                    else -> Color(0xFFF59E0B)
                }
                val chipText = when {
                    allServicesActive -> "Servicios\nActivos"
                    chipIsWarning -> "Revisar\nServicios"
                    else -> "Sin\nActividad"
                }
                val chipTextColor = when {
                    allServicesActive -> Color(0xFF6EE7B7)
                    chipIsWarning -> Color(0xFFFCA5A5)
                    else -> Color(0xFFFCD34D)
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = chipColor,
                    border = BorderStroke(1.dp, chipBorder),
                    modifier = Modifier.clickable {
                        if (!hasOverlayPermission) {
                            val intent = Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            )
                            context.startActivity(intent)
                        } else {
                            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        }
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (allServicesActive) "✅" else if (chipIsWarning) "⚠️" else "⏳",
                            fontSize = 13.sp
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = chipText,
                            color = chipTextColor,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 12.sp
                        )
                    }
                }

                // Chip 2: Gasto Rápido
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFF1E293B),
                    border = BorderStroke(1.dp, Color(0xFF475569)),
                    modifier = Modifier.clickable { showQuickExpenseDialog = true }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("⛽", fontSize = 14.sp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Gasto\nRápido",
                            color = Color.White,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 12.sp
                        )
                    }
                }

                // Chip 3: Modo HUD Nocturno con Switch
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (config.hudNightModeEnabled) Color(0xFF064E3B) else Color(0xFF1E293B),
                    border = BorderStroke(1.dp, if (config.hudNightModeEnabled) Color(0xFF00E676) else Color(0xFF475569))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Modo\nHUD",
                            color = Color.White,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 12.sp
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        androidx.compose.material3.Switch(
                            checked = config.hudNightModeEnabled,
                            onCheckedChange = { viewModel.toggleHudNightMode(it) },
                            modifier = Modifier.scale(0.8f),
                            colors = androidx.compose.material3.SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = Color(0xFF00C853),
                                uncheckedThumbColor = Color(0xFF94A3B8),
                                uncheckedTrackColor = Color(0xFF334155)
                            )
                        )
                    }
                }

                // Chip 4: Recordatorio de Combustible
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFF1E293B),
                    border = BorderStroke(1.dp, Color(0xFF475569)),
                    modifier = Modifier.clickable {
                        FuelReminderHelper.resetFuelReminder(context)
                        viewModel.updateConfig(config.copy(fuelReminderKmAccumulated = 0.0, fuelReminderLastTimestamp = System.currentTimeMillis()))
                        Toast.makeText(context, "Odómetro de combustible reiniciado a 0 km", Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("⛽", fontSize = 14.sp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Column {
                            Text(
                                text = "Recordatorio",
                                color = Color.White,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "de Combustible",
                                color = Color(0xFF94A3B8),
                                fontSize = 9.5.sp
                            )
                        }
                    }
                }
            }
        }

        // 4. PANEL PRINCIPAL: MONITOR EN VIVO (AUTOMÁTICO) CON BOTÓN DE ESCÁNER Y ÚLTIMO VIAJE INTEGRADO
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                border = BorderStroke(1.5.dp, Color(0xFF00E676)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Header: 🤖 MONITOR EN VIVO (AUTOMÁTICO) + Cargar Día
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("🤖", fontSize = 18.sp)
                            Text(
                                text = "MONITOR EN VIVO (AUTOMÁTICO)",
                                color = Color(0xFF00E676),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Black
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFF00C853),
                            modifier = Modifier.clickable { showManualShiftDialog = true }
                        ) {
                            Text(
                                text = "+ Cargar Día",
                                color = Color.Black,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 10.5.sp,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    // Fila de Métricas del Turno: Aceptados hoy | Ganancia Neta | Ritmo
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF131E2E), RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(horizontalAlignment = Alignment.Start) {
                            Text("Aceptadas hoy", color = Color(0xFF94A3B8), fontSize = 10.sp)
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    text = "${todayAcceptedOffers.size}",
                                    color = Color(0xFF00E676),
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Black
                                )
                                Text(
                                    text = " / ${todayDetectedTrips.size}",
                                    color = Color(0xFF64748B),
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(bottom = 2.dp, start = 2.dp)
                                )
                            }
                        }

                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Neto realizado hoy", color = Color(0xFF94A3B8), fontSize = 10.sp)
                            Text(
                                text = CurrencyFormatter.format(todayNetEarnings, config),
                                color = Color.White,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Black
                            )
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Text("Ritmo", color = Color(0xFF94A3B8), fontSize = 10.sp)
                            Text(
                                text = "${CurrencyFormatter.format(todayHourlyRate, config)}/h",
                                color = Color(0xFF38BDF8),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    // Meta del día con barra de progreso y estimadores
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFF131E2E),
                        border = BorderStroke(1.dp, Color(0xFF38BDF8).copy(alpha = 0.2f)),
                        modifier = Modifier.clickable { showDailyGoalDialog = true }
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "🎯 Meta: ${CurrencyFormatter.format(dailyTarget, config)}",
                                    color = Color.White,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (remainingToGoal <= 0) "¡Lograda! 🏆" else "Faltan ${CurrencyFormatter.format(remainingToGoal, config)}",
                                    color = if (remainingToGoal <= 0) Color(0xFFFFD700) else Color(0xFF38BDF8),
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            val progressFraction = (todayNetEarnings / dailyTarget).toFloat().coerceIn(0f, 1f)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(Color(0xFF334155))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(progressFraction)
                                        .height(5.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(
                                            Brush.horizontalGradient(
                                                listOf(Color(0xFF00C853), Color(0xFF38BDF8))
                                            )
                                        )
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = if (remainingToGoal > 0) "⏱️ ~${String.format(Locale.US, "%.1f", estimatedHoursRemaining)} hs" else "🎉 ¡Superado!",
                                    color = Color(0xFFCBD5E1),
                                    fontSize = 10.5.sp
                                )
                                Text(
                                    text = when {
                                        remainingToGoal <= 0 -> "Cada viaje suma extra"
                                        estimatedTripsRemaining >= 0 -> "🚗 ~${estimatedTripsRemaining} viajes más"
                                        else -> "🚗 Sin promedio disponible"
                                    },
                                    color = if (remainingToGoal > 0) Color(0xFFF87171) else Color(0xFFFFD700),
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    // Botón Principal de Inicio/Detención del Escáner
                    if (!isScreenCaptureRunning) {
                        Button(
                            onClick = {
                                if (!config.isSubscriptionValid()) {
                                    Toast.makeText(context, "⛔ Período de prueba vencido. Activa tu suscripción.", Toast.LENGTH_LONG).show()
                                    showSubscriptionDialog = true
                                    return@Button
                                }
                                if (!hasOverlayPermission) {
                                    val intent = Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:${context.packageName}")
                                    )
                                    context.startActivity(intent)
                                    Toast.makeText(context, "Primero concede 'Mostrar sobre otras apps'", Toast.LENGTH_LONG).show()
                                } else {
                                    MainActivity.launchScreenCapture(context)
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B))
                        ) {
                            Icon(Icons.Default.CameraAlt, contentDescription = null, tint = Color.Black)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "INICIAR LECTOR DE PANTALLA",
                                color = Color.Black,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.5.sp
                            )
                        }
                    } else {
                        Button(
                            onClick = {
                                ScreenCaptureService.stop(context)
                                viewModel.setScannerEnabled(false)
                                Toast.makeText(context, "Lector de pantalla detenido", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                        ) {
                            Icon(Icons.Default.Stop, contentDescription = null, tint = Color.White)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "DETENER LECTOR DE PANTALLA",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.5.sp
                            )
                        }
                    }

                    // Sub-tarjeta de ÚLTIMO VIAJE DETECTADO dentro del panel
                    val latestTrip = trips.firstOrNull()
                    if (latestTrip != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFF131E2E),
                            border = BorderStroke(1.dp, if (latestTrip.wasAccepted) Color(0xFF00E676) else Color(0xFF38BDF8)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(4.dp),
                                            color = Color(0xFF38BDF8).copy(alpha = 0.2f),
                                            border = BorderStroke(0.5.dp, Color(0xFF38BDF8))
                                        ) {
                                            Text(
                                                "⚡ ÚLTIMO VIAJE DETECTADO",
                                                color = Color(0xFF38BDF8),
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Black,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .background(
                                                    when (latestTrip.platform.uppercase()) {
                                                        "UBER" -> Color.Black
                                                        "DIDI" -> Color(0xFFEA580C)
                                                        "CABIFY" -> Color(0xFF7C3AED)
                                                        "INDRIVE" -> Color(0xFF00C853)
                                                        else -> Color(0xFF1E293B)
                                                    },
                                                    RoundedCornerShape(4.dp)
                                                )
                                                .padding(horizontal = 5.dp, vertical = 1.5.dp)
                                        ) {
                                            Text(
                                                latestTrip.platform,
                                                color = Color.White,
                                                fontSize = 9.5.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }

                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            "MONTO OFRECIDO",
                                            color = Color(0xFF94A3B8),
                                            fontSize = 8.sp,
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                        Text(
                                            text = CurrencyFormatter.format(latestTrip.grossFare, config),
                                            color = if (latestTrip.wasAccepted) Color(0xFF00E676) else Color(0xFF38BDF8),
                                            fontSize = 17.sp,
                                            fontWeight = FontWeight.Black
                                        )
                                    }
                                }

                                val hours = if (latestTrip.durationMinutes > 0) latestTrip.durationMinutes / 60.0 else 1.0
                                val grossPerHour = if (hours > 0) latestTrip.grossFare / hours else 0.0
                                val grossPerKm = if (latestTrip.distanceKm > 0) latestTrip.grossFare / latestTrip.distanceKm else 0.0

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(Color(0xFF0B1320), RoundedCornerShape(8.dp))
                                        .padding(vertical = 6.dp, horizontal = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceEvenly
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text("Por Hora", color = Color(0xFF94A3B8), fontSize = 9.sp)
                                        Text(
                                            "${CurrencyFormatter.format(grossPerHour, config)}/h",
                                            color = if (grossPerHour >= config.targetHourlyRate) Color(0xFF00E676) else Color.White,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text("Por Km", color = Color(0xFF94A3B8), fontSize = 9.sp)
                                        Text(
                                            "${CurrencyFormatter.format(grossPerKm, config)}/km",
                                            color = if (grossPerKm >= config.targetRatePerKm) Color(0xFF00E676) else Color.White,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text("Distancia", color = Color(0xFF94A3B8), fontSize = 9.sp)
                                        Text(
                                            "${latestTrip.distanceKm} ${config.distanceUnit}",
                                            color = Color.White,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text("Tiempo", color = Color(0xFF94A3B8), fontSize = 9.sp)
                                        Text(
                                            "${latestTrip.durationMinutes.toInt()} min",
                                            color = Color.White,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }

                                if (latestTrip.origin.isNotBlank() || latestTrip.destination.isNotBlank()) {
                                    if (latestTrip.origin.isNotBlank()) {
                                        Text("De: ${latestTrip.origin}", color = Color(0xFFCBD5E1), fontSize = 10.sp, maxLines = 1)
                                    }
                                    if (latestTrip.destination.isNotBlank()) {
                                        Text("A: ${latestTrip.destination}", color = Color(0xFFCBD5E1), fontSize = 10.sp, maxLines = 1)
                                    }
                                }

                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (latestTrip.wasAccepted) Color(0xFF064E3B) else Color(0xFF00C853),
                                    border = BorderStroke(1.dp, Color(0xFF00E676)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { viewModel.updateTripWasAccepted(latestTrip, !latestTrip.wasAccepted) }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        Icon(
                                            imageVector = if (latestTrip.wasAccepted) Icons.Default.CheckCircle else Icons.Default.Add,
                                            contentDescription = null,
                                            tint = if (latestTrip.wasAccepted) Color(0xFF00E676) else Color.Black,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = if (latestTrip.wasAccepted)
                                                "✓ ACEPTADA POR VOS (Desmarcar)"
                                            else
                                                "+ MARCAR COMO ACEPTADA",
                                            color = if (latestTrip.wasAccepted) Color.White else Color.Black,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 5. FILA DE CONTROLES INFERIORES: MODO BONO + ODÓMETRO DE COMBUSTIBLE
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Modo Bono
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (config.bonusModeEnabled) Color(0xFF064E3B) else Color(0xFF131E2E),
                    border = BorderStroke(1.dp, if (config.bonusModeEnabled) Color(0xFF00E676) else Color(0xFF334155)),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("🎯", fontSize = 12.sp)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "MODO BONO",
                                color = if (config.bonusModeEnabled) Color(0xFF00E676) else Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        androidx.compose.material3.Switch(
                            checked = config.bonusModeEnabled,
                            onCheckedChange = { viewModel.setBonusModeEnabled(it) },
                            modifier = Modifier.scale(0.8f),
                            colors = androidx.compose.material3.SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = Color(0xFF00C853),
                                uncheckedThumbColor = Color(0xFF94A3B8),
                                uncheckedTrackColor = Color(0xFF334155)
                            )
                        )
                    }
                }

                // Odómetro de Combustible
                val accKm = config.fuelReminderKmAccumulated
                val intervalKm = if (config.fuelReminderIntervalKm > 0) config.fuelReminderIntervalKm else 150.0
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFF131E2E),
                    border = BorderStroke(1.dp, Color(0xFF334155)),
                    modifier = Modifier.weight(1.3f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "COMBUSTIBLE: ${String.format(Locale.US, "%.1f", accKm)} / ${intervalKm.toInt()} km",
                            color = Color(0xFF94A3B8),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Reiniciar",
                            color = Color(0xFF38BDF8),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable {
                                FuelReminderHelper.resetFuelReminder(context)
                                viewModel.updateConfig(config.copy(fuelReminderKmAccumulated = 0.0, fuelReminderLastTimestamp = System.currentTimeMillis()))
                                Toast.makeText(context, "Combustible reiniciado", Toast.LENGTH_SHORT).show()
                            }
                        )
                    }
                }
            }
        }

        // 6. SELECTOR DE PESTAÑAS TIPO SEGMENTED CONTROL: [ Historial (N) ] / [ Pruebas/Guías ]
        item {
            var selectedScannerSubTab by remember { mutableStateOf(0) } // 0: Historial, 1: Pruebas/Guías
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF0F172A), RoundedCornerShape(10.dp))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (tripFilterTab != 3) Color(0xFF1E293B) else Color.Transparent,
                    modifier = Modifier
                        .weight(1f)
                        .clickable { tripFilterTab = 0 }
                ) {
                    Text(
                        text = "Historial (${filteredTrips.size})",
                        color = if (tripFilterTab != 3) Color.White else Color(0xFF94A3B8),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.padding(vertical = 7.dp)
                    )
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (tripFilterTab == 3) Color(0xFF1E293B) else Color.Transparent,
                    modifier = Modifier
                        .weight(1f)
                        .clickable { tripFilterTab = 3 }
                ) {
                    Text(
                        text = "Permisos / Pruebas",
                        color = if (tripFilterTab == 3) Color.White else Color(0xFF94A3B8),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.padding(vertical = 7.dp)
                    )
                }
            }
        }

        // Si está en la pestaña de Pruebas / Guías, mostrar los simuladores y accesos rápidos de test
                // Pestaña Permisos / Pruebas y Guías
        if (tripFilterTab == 3) {
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                    border = BorderStroke(1.dp, Color(0xFF334155)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("🔐", fontSize = 16.sp)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "ESTADO DE PERMISOS DEL SISTEMA",
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            IconButton(
                                onClick = { refreshPermissions() },
                                modifier = Modifier.size(24.dp)
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = "Refrescar", tint = Color(0xFF00C853))
                            }
                        }

                        // 1. Mostrar sobre otras apps
                        PermissionStatusRow(
                            title = "1. Mostrar sobre otras apps",
                            subtitle = "Obligatorio para que la ventana flotante no se cierre ni se bloquee",
                            isGranted = hasOverlayPermission,
                            onGrantClick = {
                                val intent = Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${context.packageName}")
                                )
                                context.startActivity(intent)
                            }
                        )

                        // 2. Accesibilidad
                        PermissionStatusRow(
                            title = "2. Servicio de Accesibilidad",
                            subtitle = "Permite leer ofertas en pantalla y detectar viajes de Uber, DiDi y Cabify",
                            isGranted = hasAccessibilityPermission,
                            onGrantClick = {
                                val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                context.startActivity(intent)
                            }
                        )

                        // 3. Captura de Pantalla
                        PermissionStatusRow(
                            title = "3. Captura de pantalla",
                            subtitle = "Lector visual activo para OCR continuo de ofertas",
                            isGranted = isScreenCaptureRunning,
                            onGrantClick = {
                                if (isScreenCaptureRunning) {
                                    ScreenCaptureService.stop(context)
                                } else {
                                    MainActivity.launchScreenCapture(context)
                                }
                            }
                        )

                        // 4. Acceso a notificaciones (canal de detección de ofertas)
                        PermissionStatusRow(
                            title = "4. Acceso a notificaciones (recomendado)",
                            subtitle = "Permite detectar ofertas desde las notificaciones de Uber, DiDi y Cabify",
                            isGranted = hasNotificationAccess,
                            onGrantClick = {
                                context.startActivity(
                                    Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                                )
                            }
                        )
                    }
                }
            }

            item {
                AccessibilitySupervisionCard(
                    snapshot = a11yHealth,
                    onOpenSettings = {
                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    },
                    onRefresh = {
                        AccessibilityHealthMonitor.refresh()
                        Toast.makeText(context, "Estado de accesibilidad actualizado", Toast.LENGTH_SHORT).show()
                    }
                )
            }

        }
if (filteredTrips.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = if (trips.isEmpty()) "No hay viajes capturados aún" else "No se encontraron viajes con este filtro",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (trips.isEmpty()) "Cuando entre una oferta en Uber o DiDi, se calculará y aparecerá aquí automáticamente." else "Prueba cambiando de pestaña o limpiando el texto de búsqueda.",
                            color = Color(0xFF94A3B8),
                            fontSize = 12.sp
                        )
                    }
                }
            }
        } else {
            items(filteredTrips, key = { it.id }) { trip ->
                TripHistoryCard(
                    trip = trip,
                    config = config,
                    onToggleAccepted = { accepted -> viewModel.updateTripWasAccepted(trip, accepted) },
                    onDelete = { viewModel.deleteTrip(trip) }
                )
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Conductores Pro • Desarrollado por MarketAi",
                        color = Color(0xFF38BDF8),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )

                    // Canal de YouTube Patrocinador Oficial: Entre Viajes y Pasajeros
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFF1E293B),
                        border = BorderStroke(1.dp, Color(0xFFFF0000).copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                try {
                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/@entreviajesypasajero")).apply {
                                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                    }
                                    context.startActivity(intent)
                                } catch (_: Exception) {}
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Color(0xFFFF0000)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                ) {
                                    Text("▶", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text("YouTube", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Canal Patrocinador Oficial",
                                    color = Color(0xFFCBD5E1),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Entre Viajes y Pasajeros",
                                    color = Color.White,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                Text(
                                    text = "Comunidad de choferes Uber & DiDi • Toca para visitar",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 10.sp
                                )
                            }
                        }
                    }
                    Text(
                        text = "© 2026 MarketAi. Todos los derechos reservados.",
                        color = Color(0xFF64748B),
                        fontSize = 10.5.sp
                    )
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(80.dp))
        }
    }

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
            },
            onDismissRequest = { showGoalDialog = false }
        )
    }

    if (showDailyGoalDialog) {
        SetDailyGoalDialog(
            config = config,
            onDismissRequest = { showDailyGoalDialog = false },
            onSaveDailyGoal = { newGoal, plannedHours ->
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
                    "🎯 Meta neta de hoy: ${CurrencyFormatter.format(newGoal, config)} en $plannedHours horas. Tus mínimos brutos de oferta no se modificaron.",
                    Toast.LENGTH_SHORT
                ).show()
                showDailyGoalDialog = false
            }
        )
    }

    if (showClearTripsDialog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showClearTripsDialog = false },
            title = {
                Text(
                    text = "¿Vaciar historial de viajes?",
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "Se eliminarán los ${trips.size} viajes registrados. Esta acción no se puede deshacer.",
                    color = Color(0xFFCBD5E1)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.clearAllTrips()
                        showClearTripsDialog = false
                        Toast.makeText(context, "Historial vaciado", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444))
                ) {
                    Text("Vaciar", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { showClearTripsDialog = false }) {
                    Text("Cancelar", color = Color(0xFF94A3B8))
                }
            },
            containerColor = Color(0xFF1E293B)
        )
    }

    if (showSubscriptionDialog) {
        com.example.ui.components.SubscriptionDialog(
            config = config,
            onDismiss = { showSubscriptionDialog = false },
            onActivateCode = { code ->
                viewModel.activateLicenseCode(code)
            },
            onSyncServer = { email, callback ->
                viewModel.syncLicenseWithServer(email, callback)
            },
            onSaveEmail = { email ->
                viewModel.updateConfig(config.copy(driverEmail = email))
            }
        )
    }

    if (showQuickExpenseDialog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showQuickExpenseDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("⛽", fontSize = 20.sp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Registrar Gasto Rápido", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Selecciona la categoría del gasto:", color = Color(0xFF94A3B8), fontSize = 11.5.sp)

                    // Category chips
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("Combustible GNC", "Nafta", "Peaje", "Otros").forEach { cat ->
                            val isSel = selectedExpenseCategory == cat
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isSel) Color(0xFF00C853) else Color(0xFF0F172A),
                                border = BorderStroke(1.dp, if (isSel) Color(0xFF00E676) else Color(0xFF334155)),
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { selectedExpenseCategory = cat }
                            ) {
                                Text(
                                    text = cat,
                                    color = if (isSel) Color.Black else Color.White,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(vertical = 6.dp, horizontal = 2.dp),
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                            }
                        }
                    }

                    // Presets
                    Text("Montos rápidos sugeridos:", color = Color(0xFF94A3B8), fontSize = 11.sp)
                    val presets = if (selectedExpenseCategory.contains("Peaje")) {
                        listOf(1000, 1500, 2000, 3000)
                    } else {
                        listOf(5000, 10000, 15000, 25000)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        presets.forEach { amt ->
                            val formatted = CurrencyFormatter.format(amt.toDouble(), config)
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Color(0xFF0F172A),
                                border = BorderStroke(1.dp, Color(0xFF475569)),
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { expenseAmountInput = amt.toString() }
                            ) {
                                Text(
                                    text = formatted,
                                    color = Color(0xFF6EE7B7),
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(vertical = 5.dp),
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                            }
                        }
                    }

                    // Custom amount input
                    OutlinedTextField(
                        value = expenseAmountInput,
                        onValueChange = { expenseAmountInput = it.filter { ch -> ch.isDigit() || ch == '.' } },
                        label = { Text("Monto del gasto (${config.currencySymbol})") },
                        placeholder = { Text("Ej: 8000") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color(0xFF0F172A),
                            unfocusedContainerColor = Color(0xFF0F172A),
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        )
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val amount = expenseAmountInput.toDoubleOrNull() ?: 0.0
                        if (amount > 0) {
                            viewModel.logQuickExpense(selectedExpenseCategory, amount)
                            if (selectedExpenseCategory.equals("Combustible GNC", ignoreCase = true) || selectedExpenseCategory.equals("Nafta", ignoreCase = true)) {
                                viewModel.updateConfig(config.copy(fuelReminderKmAccumulated = 0.0, fuelReminderLastTimestamp = System.currentTimeMillis()))
                            }
                            Toast.makeText(context, "✔ Gasto de ${CurrencyFormatter.format(amount, config)} ($selectedExpenseCategory) guardado", Toast.LENGTH_SHORT).show()
                            showQuickExpenseDialog = false
                            expenseAmountInput = ""
                        } else {
                            Toast.makeText(context, "Ingresa un monto válido", Toast.LENGTH_SHORT).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B))
                ) {
                    Text("Guardar Gasto", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { showQuickExpenseDialog = false }) {
                    Text("Cancelar", color = Color(0xFF94A3B8))
                }
            },
            containerColor = Color(0xFF1E293B)
        )
    }

    // Manual Day Closure Dialog (with automatic scanner autofill & comparison)
    if (showManualShiftDialog) {
        DailyShiftEntryDialog(
            shiftToEdit = null,
            config = config,
            trips = trips,
            onDismiss = { showManualShiftDialog = false },
            onSave = { newShift ->
                viewModel.saveDailyShift(newShift)
                showManualShiftDialog = false
                Toast.makeText(context, "✔ Cierre de jornada guardado exitosamente", Toast.LENGTH_SHORT).show()
            }
        )
    }

}

@Composable
private fun AccessibilitySupervisionCard(
    snapshot: AccessibilityHealthMonitor.Snapshot,
    onOpenSettings: () -> Unit,
    onRefresh: () -> Unit
) {
    val stateColor = when (snapshot.state) {
        HealthState.RECIBIENDO_EVENTOS -> Color(0xFF00E676)
        HealthState.SIN_ACTIVIDAD_RECIENTE ->
            if (snapshot.hasRealAnomaly) Color(0xFFEF4444) else Color(0xFFF59E0B)
        HealthState.HABILITADO_NO_CONECTADO,
        HealthState.DESCONECTADO,
        HealthState.DESHABILITADO -> Color(0xFFEF4444)
    }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
        border = BorderStroke(1.dp, stateColor.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("🩺", fontSize = 16.sp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "SUPERVISIÓN DE ACCESIBILIDAD",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = stateColor.copy(alpha = 0.18f),
                    border = BorderStroke(1.dp, stateColor.copy(alpha = 0.7f))
                ) {
                    Text(
                        text = snapshot.stateLabel(),
                        color = stateColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }

            Text(
                text = "Habilitado ≠ conectado ≠ recibiendo eventos. Acá se muestran las tres cosas por separado.",
                color = Color(0xFF94A3B8),
                fontSize = 10.5.sp
            )

            HealthInfoRow(
                label = "Habilitado en Ajustes (maestro + componente)",
                value = when {
                    snapshot.settingEnabled -> "Sí"
                    snapshot.masterEnabled -> "Maestro ON, componente no listado"
                    snapshot.componentListed -> "Componente listado, maestro OFF"
                    else -> "No"
                },
                ok = snapshot.settingEnabled
            )
            HealthInfoRow(
                label = "Servicio conectado (instancia viva)",
                value = if (snapshot.connected) "Sí" else "No",
                ok = snapshot.connected
            )
            HealthInfoRow(
                label = "Heartbeat del servicio",
                value = when {
                    !snapshot.connected -> "—"
                    snapshot.heartbeatAlive -> "OK (${formatHealthAge(snapshot.lastHeartbeatAgeMs)})"
                    snapshot.lastHeartbeatAgeMs != null ->
                        "Perdido hace ${formatHealthAge(snapshot.lastHeartbeatAgeMs)}"
                    else -> "Sin datos"
                },
                ok = if (snapshot.connected) snapshot.heartbeatAlive else null
            )
            HealthInfoRow(
                label = "Último evento de accesibilidad",
                value = formatHealthAge(snapshot.lastEventAgeMs),
                ok = snapshot.lastEventAgeMs != null &&
                    snapshot.lastEventAgeMs <= AccessibilityHealthMonitor.RECENT_EVENT_WINDOW_MS
            )
            HealthInfoRow(
                label = "Último evento de app de conductor",
                value = formatHealthAge(snapshot.lastDriverEventAgeMs),
                ok = snapshot.lastDriverEventAgeMs != null &&
                    snapshot.lastDriverEventAgeMs <= AccessibilityHealthMonitor.NO_ACTIVITY_WARN_MS
            )
            HealthInfoRow(
                label = "Ofertas detectadas (OCR/HUD, no accesibilidad)",
                value = "${snapshot.partnerOffersTotal} · ${formatHealthAge(snapshot.lastPartnerOfferAgeMs)}",
                ok = null
            )

            val packages = snapshot.countersByPackage.entries
                .sortedByDescending { it.value }
                .take(3)
            if (packages.isNotEmpty()) {
                Text(
                    text = "Eventos a11y por app: " + packages.joinToString(" · ") { entry ->
                        val lastType = snapshot.lastEventByPackage[entry.key]
                            ?.replace("TYPE_", "")
                            ?.replace('_', ' ')
                            ?.lowercase(Locale.ROOT)
                        if (lastType.isNullOrBlank()) "${entry.key}: ${entry.value}"
                        else "${entry.key}: ${entry.value} (últ. $lastType)"
                    },
                    color = Color(0xFFCBD5E1),
                    fontSize = 10.sp
                )
            } else {
                Text(
                    text = "Eventos a11y por app: todavía no llegó ninguno en esta sesión.",
                    color = Color(0xFFCBD5E1),
                    fontSize = 10.sp
                )
            }

            snapshot.anomalyMessage()?.let { message ->
                val warningColor = when (snapshot.anomaly) {
                    HealthAnomaly.SETTING_OFF -> Color(0xFFF59E0B)
                    else -> Color(0xFFEF4444)
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = warningColor.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, warningColor.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(if (snapshot.anomaly == HealthAnomaly.SETTING_OFF) "⚠️" else "🚨", fontSize = 13.sp)
                        Spacer(modifier = Modifier.width(7.dp))
                        Text(
                            text = message,
                            color = Color(0xFFFEE2E2),
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onRefresh,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Actualizar", fontSize = 11.sp, color = Color(0xFF38BDF8))
                }
                Button(
                    onClick = onOpenSettings,
                    modifier = Modifier.weight(1.4f),
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B))
                ) {
                    Text(
                        "Abrir Ajustes de accesibilidad",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.Black
                    )
                }
            }

            Text(
                text = "La falta de eventos NO se considera caída. Solo se marca desconectado cuando la instancia del servicio desaparece.",
                color = Color(0xFF64748B),
                fontSize = 9.5.sp,
                lineHeight = 12.sp
            )
        }
    }
}

@Composable
private fun HealthInfoRow(label: String, value: String, ok: Boolean?) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val color = when (ok) {
                true -> Color(0xFF00E676)
                false -> Color(0xFFF59E0B)
                null -> Color(0xFF64748B)
            }
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(color)
            )
            Spacer(modifier = Modifier.width(7.dp))
            Text(text = label, color = Color(0xFFCBD5E1), fontSize = 10.5.sp)
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value,
            color = Color.White,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

private fun formatHealthAge(ageMs: Long?): String {
    if (ageMs == null) return "nunca"
    return when {
        ageMs < 1_000L -> "<1 s"
        ageMs < 60_000L -> "${ageMs / 1_000L} s"
        ageMs < 3_600_000L -> "${ageMs / 60_000L} min"
        else -> {
            val hours = ageMs / 3_600_000L
            val minutes = (ageMs % 3_600_000L) / 60_000L
            "${hours} h ${minutes} min"
        }
    }
}

@Composable
private fun PermissionStatusRow(
    title: String,
    subtitle: String,
    isGranted: Boolean,
    onGrantClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (isGranted) Icons.Default.CheckCircle else Icons.Default.Warning,
                    contentDescription = null,
                    tint = if (isGranted) Color(0xFF00E676) else Color(0xFFF59E0B),
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            Text(text = subtitle, color = Color(0xFF94A3B8), fontSize = 11.sp)
        }
        Spacer(modifier = Modifier.width(8.dp))
        Button(
            onClick = onGrantClick,
            shape = RoundedCornerShape(8.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (isGranted) Color(0xFF1E293B) else Color(0xFF00C853)
            )
        ) {
            Text(
                text = if (isGranted) "Activo" else "Activar",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = if (isGranted) Color(0xFF00E676) else Color.Black
            )
        }
    }
}

@Composable
private fun TripHistoryCard(
    trip: TripRecord,
    config: com.example.data.model.DriverConfig,
    onToggleAccepted: (Boolean) -> Unit,
    onDelete: () -> Unit
) {
    val lang = config.language
    val statusColor = when (trip.decision) {
        "BONUS_ELIGIBLE" -> Color(0xFF00E676)
        "BONUS_INELIGIBLE" -> Color(0xFFEF4444)
        "HIGHLY_PROFITABLE" -> Color(0xFF00E676)
        "PROFITABLE" -> Color(0xFF10B981)
        "MARGINAL" -> Color(0xFFF59E0B)
        else -> Color(0xFFEF4444)
    }

    val timeFormatted = remember(trip.timestamp) {
        SimpleDateFormat("HH:mm - dd/MM", Locale.getDefault()).format(Date(trip.timestamp))
    }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (trip.wasAccepted) Color(0xFF0F1E1B) else Color(0xFF181D27)
        ),
        border = BorderStroke(
            1.2.dp,
            if (trip.wasAccepted) Color(0xFF00E676) else Color(0xFF334155)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            // Header Row: Platform Badge + Time + Acceptance Pill + Net Profit
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .background(
                                when (trip.platform.uppercase()) {
                                    "UBER" -> Color.Black
                                    "DIDI" -> Color(0xFFEA580C)
                                    "CABIFY" -> Color(0xFF7C3AED)
                                    "INDRIVE" -> Color(0xFF00C853)
                                    else -> Color(0xFF1E293B)
                                },
                                RoundedCornerShape(6.dp)
                            )
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(trip.platform, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }

                    Text(timeFormatted, color = Color(0xFF94A3B8), fontSize = 10.5.sp)

                    // Acceptance status pill
                    if (trip.wasAccepted) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = Color(0xFF00E676).copy(alpha = 0.2f),
                            border = BorderStroke(0.5.dp, Color(0xFF00E676))
                        ) {
                            Text(
                                text = "✓ ACEPTADO",
                                color = Color(0xFF00E676),
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Black,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    } else {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = Color(0xFF475569).copy(alpha = 0.25f)
                        ) {
                            Text(
                                text = "OFERTA",
                                color = Color(0xFF94A3B8),
                                fontSize = 9.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }
                }

                Text(
                    text = com.example.domain.CurrencyFormatter.format(trip.grossFare, config),
                    color = if (trip.wasAccepted) Color(0xFF00E676) else statusColor,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Black
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            val grossLabel = when (lang) {
                "en" -> "Gross:"
                "pt" -> "Bruto:"
                else -> "Bruto:"
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("$grossLabel ${com.example.domain.CurrencyFormatter.format(trip.grossFare, config)}", color = Color(0xFFCBD5E1), fontSize = 11.sp)
                Text("${trip.distanceKm} ${config.distanceUnit} • ${trip.durationMinutes.toInt()} min", color = Color(0xFFCBD5E1), fontSize = 11.sp)
                Text("${com.example.domain.CurrencyFormatter.format(trip.profitPerHour, config)}/h", color = statusColor, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }

            if (trip.isUnsafeZone || trip.passengerFilterAlert.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF7F1D1D), RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = if (trip.isUnsafeZone) "⛔ Zona a evitar: ${trip.unsafeZoneName}" else "⚠️ ${trip.passengerFilterAlert}",
                        color = Color(0xFFFCA5A5),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            val hasPass = trip.passengerRating > 0.0 || trip.passengerTrips >= 0
            if (hasPass) {
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (trip.passengerRating > 0.0) {
                        Text(
                            text = "★ ${String.format(Locale.US, "%.2f", trip.passengerRating)}",
                            color = Color(0xFFFDE047),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    if (trip.passengerTrips >= 0) {
                        Text(
                            text = "• ${trip.passengerTrips} viajes",
                            color = Color(0xFF38BDF8),
                            fontSize = 10.sp
                        )
                    }
                }
            }

            if (trip.origin.isNotBlank() || trip.destination.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                if (trip.origin.isNotBlank()) {
                    Text("De: ${trip.origin}", color = Color(0xFF94A3B8), fontSize = 10.sp, maxLines = 1)
                }
                if (trip.destination.isNotBlank()) {
                    Text("A: ${trip.destination}", color = Color(0xFF94A3B8), fontSize = 10.sp, maxLines = 1)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Action Row: botón compacto de aceptar/rechazar + papelera de borrar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Botón principal ocupa todo el espacio disponible
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (trip.wasAccepted) Color(0xFF064E3B) else Color(0xFF0F172A),
                    border = BorderStroke(1.dp, if (trip.wasAccepted) Color(0xFF00E676) else Color(0xFF334155)),
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onToggleAccepted(!trip.wasAccepted) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = if (trip.wasAccepted) Icons.Default.CheckCircle else Icons.Default.Add,
                            contentDescription = null,
                            tint = if (trip.wasAccepted) Color(0xFF00E676) else Color(0xFF64748B),
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = if (trip.wasAccepted) "✓ Aceptada por vos" else "+ Marcar como aceptada",
                            color = if (trip.wasAccepted) Color(0xFF34D399) else Color(0xFF94A3B8),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (trip.wasAccepted) {
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "• Desmarcar",
                                color = Color(0xFF64748B),
                                fontSize = 9.5.sp
                            )
                        }
                    }
                }

                // Papelera de borrar
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xFF0F172A),
                    border = BorderStroke(1.dp, Color(0xFF334155)),
                    modifier = Modifier
                        .size(34.dp)
                        .clickable { onDelete() }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Eliminar",
                            tint = Color(0xFF64748B),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

