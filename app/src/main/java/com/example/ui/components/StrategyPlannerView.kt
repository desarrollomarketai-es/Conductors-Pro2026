package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stars
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.DailyShiftSummary
import com.example.data.model.DriverConfig
import com.example.data.model.TripRecord
import com.example.domain.CurrencyFormatter
import com.example.domain.HourEfficiencyTier
import com.example.domain.HourlySlotStats
import com.example.domain.PacingStatus
import com.example.domain.StrategyEngine
import kotlin.math.roundToInt

@Composable
fun StrategyPlannerView(
    config: DriverConfig,
    trips: List<TripRecord>,
    dailyShifts: List<DailyShiftSummary>,
    onApplyPreset130k: () -> Unit,
    onOpenGoalDialog: () -> Unit,
    modifier: Modifier = Modifier,
    onUpdateGoal: (dailyGoal: Double, plannedHours: Int) -> Unit = { _, _ -> }
) {
    val lang = config.language
    val blueprint = remember(config, trips, dailyShifts) {
        StrategyEngine.calculateDailyBlueprint(config, trips, dailyShifts)
    }

    val hourlyHeatmap = remember(trips, config) {
        StrategyEngine.analyzeHourlyHeatmap(trips, config)
    }

    val dayOfWeekStats = remember(trips) {
        StrategyEngine.analyzeDaysOfWeek(trips)
    }

    var selectedHourDetail by remember { mutableStateOf<HourlySlotStats?>(null) }
    var showTacticalGuide by remember { mutableStateOf(false) }
    var showDailyGoalDialog by remember { mutableStateOf(false) }

    if (showDailyGoalDialog) {
        SetDailyGoalDialog(
            config = config,
            onDismissRequest = { showDailyGoalDialog = false },
            onSaveDailyGoal = { newGoal, newHourlyRate ->
                onUpdateGoal(newGoal, newHourlyRate)
                showDailyGoalDialog = false
            }
        )
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. HERO BANNER: Strategy Blueprint Target
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
            border = BorderStroke(1.5.dp, Color(0xFF10B981).copy(alpha = 0.6f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .background(Color(0xFF10B981).copy(alpha = 0.15f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Psychology,
                                contentDescription = null,
                                tint = Color(0xFF10B981),
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "ESTRATEGIA INTELIGENTE",
                                color = Color(0xFF10B981),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 1.sp
                            )
                            Text(
                                text = "Objetivo: ${CurrencyFormatter.format(blueprint.targetDailyIncome, config)} / día",
                                color = Color.White,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Button(
                        onClick = { showDailyGoalDialog = true },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = null, tint = Color.Black, modifier = Modifier.size(13.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Cambiar",
                            color = Color.Black,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Key Strategy Metrics: Hours needed, Hourly rate target, Trips needed
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF1E293B), RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(horizontalAlignment = Alignment.Start) {
                        Text("Ritmo neto necesario", color = Color(0xFF94A3B8), fontSize = 10.sp)
                        Text(
                            text = "${CurrencyFormatter.format(blueprint.targetHourlyRate, config)}/h",
                            color = Color(0xFFFFD700),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Box(modifier = Modifier.width(1.dp).height(30.dp).background(Color(0xFF334155)))

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Horas Activas", color = Color(0xFF94A3B8), fontSize = 10.sp)
                        Text(
                            text = "~${String.format(java.util.Locale.US, "%.1f", blueprint.estimatedActiveHoursNeeded)} hs",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Box(modifier = Modifier.width(1.dp).height(30.dp).background(Color(0xFF334155)))

                    Column(horizontalAlignment = Alignment.End) {
                        Text("Viajes Promedio", color = Color(0xFF94A3B8), fontSize = 10.sp)
                        Text(
                            text = "~${blueprint.estimatedTripsCount} viajes",
                            color = Color(0xFF38BDF8),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Fast Daily Goal Quick Selection Chips
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Metas de Hoy (elige tu objetivo):",
                        color = Color(0xFF94A3B8),
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Personalizar ✏️",
                        color = Color(0xFF38BDF8),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { showDailyGoalDialog = true }
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                val usesDecimals = config.currencyCode in listOf("USD", "EUR", "BRL")
                val quickGoalOptions = if (usesDecimals) {
                    listOf(60.0 to 15.0, 100.0 to 20.0, 130.0 to 20.0, 160.0 to 25.0, 200.0 to 28.0)
                } else {
                    listOf(60000.0 to 15000.0, 80000.0 to 16000.0, 100000.0 to 20000.0, 130000.0 to 20000.0, 160000.0 to 22000.0)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    quickGoalOptions.forEach { (amount, hourly) ->
                        val isCurrent = kotlin.math.abs(config.dailyIncomeGoal - amount) < 0.01
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isCurrent) Color(0xFF10B981) else Color(0xFF1E293B),
                            border = if (isCurrent) null else BorderStroke(1.dp, Color(0xFF334155)),
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    onUpdateGoal(amount, hourly)
                                }
                        ) {
                            Text(
                                text = CurrencyFormatter.format(amount, config),
                                color = if (isCurrent) Color.Black else Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(vertical = 6.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Button(
                    onClick = { showDailyGoalDialog = true },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E293B)),
                    border = BorderStroke(1.dp, Color(0xFF10B981).copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().height(36.dp)
                ) {
                    Icon(Icons.Default.RocketLaunch, contentDescription = null, tint = Color(0xFF10B981), modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Fijar Otra Meta Diaria / Horas de Trabajo",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF6EE7B7)
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Progress Bar of Today's Goal
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Progreso de Hoy: ${CurrencyFormatter.format(blueprint.earnedToday, config)}",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${blueprint.progressPercent.roundToInt()}%",
                        color = if (blueprint.progressPercent >= 100) Color(0xFFFFD700) else Color(0xFF10B981),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Black
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                // Visual progress line
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xFF334155))
                ) {
                    val progressFraction = (blueprint.progressPercent / 100.0).toFloat().coerceIn(0.0f, 1.0f)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progressFraction)
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(Color(0xFF059669), Color(0xFF10B981), Color(0xFFFFD700))
                                )
                            )
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Pacing Advice Note
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF1E293B).copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val statusIcon = when (blueprint.pacingStatus) {
                        PacingStatus.GOAL_COMPLETED, PacingStatus.AHEAD_OF_SCHEDULE -> Icons.Default.Stars
                        PacingStatus.ON_TRACK -> Icons.Default.CheckCircle
                        PacingStatus.BEHIND_SCHEDULE -> Icons.Default.Warning
                        PacingStatus.NOT_STARTED -> Icons.Default.Lightbulb
                    }
                    val statusColor = when (blueprint.pacingStatus) {
                        PacingStatus.GOAL_COMPLETED -> Color(0xFFFFD700)
                        PacingStatus.AHEAD_OF_SCHEDULE -> Color(0xFF00E676)
                        PacingStatus.ON_TRACK -> Color(0xFF38BDF8)
                        PacingStatus.BEHIND_SCHEDULE -> Color(0xFFEF4444)
                        PacingStatus.NOT_STARTED -> Color(0xFF94A3B8)
                    }

                    Icon(statusIcon, contentDescription = null, tint = statusColor, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = blueprint.pacingMessage,
                        color = Color(0xFFE2E8F0),
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )
                }
            }
        }

        // 2. THE SPLIT-SHIFT BLUEPRINT: Why 2 shifts hit $130k without burning fuel
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF131A29)),
            border = BorderStroke(1.dp, Color(0xFF334155)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Timeline,
                            contentDescription = null,
                            tint = Color(0xFFFFD700),
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Jornada Dividida para $130.000",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = Color(0xFF1E293B),
                        modifier = Modifier.clickable { showTacticalGuide = !showTacticalGuide }
                    ) {
                        Text(
                            text = if (showTacticalGuide) "Ocultar Tips" else "Ver Tips",
                            color = Color(0xFF38BDF8),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                blueprint.shiftScheduleRecommendation.forEach { block ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .background(
                                if (block.isPrimary) Color(0xFF0F172A) else Color(0xFF1E293B).copy(alpha = 0.5f),
                                RoundedCornerShape(10.dp)
                            )
                            .border(
                                1.dp,
                                if (block.isPrimary) Color(0xFF10B981).copy(alpha = 0.4f) else Color(0xFF475569).copy(alpha = 0.3f),
                                RoundedCornerShape(10.dp)
                            )
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .background(
                                    if (block.isPrimary) Color(0xFF10B981).copy(alpha = 0.15f) else Color(0xFF64748B).copy(alpha = 0.15f),
                                    CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (block.isPrimary) Icons.Default.Speed else Icons.Default.LocalGasStation,
                                contentDescription = null,
                                tint = if (block.isPrimary) Color(0xFF10B981) else Color(0xFF94A3B8),
                                modifier = Modifier.size(16.dp)
                            )
                        }

                        Spacer(modifier = Modifier.width(10.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = block.name,
                                    color = if (block.isPrimary) Color.White else Color(0xFF94A3B8),
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = block.timeRange,
                                    color = if (block.isPrimary) Color(0xFFFFD700) else Color(0xFFCBD5E1),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = block.purpose,
                                color = Color(0xFF94A3B8),
                                fontSize = 11.sp,
                                lineHeight = 14.sp
                            )
                        }
                    }
                }

                AnimatedVisibility(visible = showTacticalGuide) {
                    Column(
                        modifier = Modifier
                            .padding(top = 10.dp)
                            .background(Color(0xFF0F172A), RoundedCornerShape(10.dp))
                            .padding(12.dp)
                    ) {
                        Text(
                            text = "💡 Reglas de Oro para promediar $20.000/h:",
                            color = Color(0xFFFFD700),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "1. No aceptar búsquedas de más de 8-10 minutos al pasajero.\n" +
                                   "2. En horas pico (7 a 9 y 18 a 20 hs), preferir viajes cortos (15-20 min) que tengan multiplicador dinámico.\n" +
                                   "3. Cortar entre las 11:30 y las 16:30. Esperar viajes en la calle al mediodía desgasta el auto y baja tu promedio.\n" +
                                   "4. Monitorea el HUD flotante: si te marca '⚠️ TE RETRASA', descarta el viaje.",
                            color = Color(0xFFCBD5E1),
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp
                        )
                    }
                }
            }
        }

        // 3. HOURLY HEATMAP: 24-Hour Gold Mines Breakdown
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF131A29)),
            border = BorderStroke(1.dp, Color(0xFF334155)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.AccessTime,
                            contentDescription = null,
                            tint = Color(0xFF38BDF8),
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Mapa de Horas de Oro (24 hs)",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Text(
                        text = "Toca una franja",
                        color = Color(0xFF94A3B8),
                        fontSize = 11.sp
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Aprende de tus viajes guardados para predecir cuándo conviene salir a trabajar.",
                    color = Color(0xFF94A3B8),
                    fontSize = 11.sp
                )

                Spacer(modifier = Modifier.height(12.dp))

                // Horizontal scrollable heatmap list
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    hourlyHeatmap.forEach { slot ->
                        val isSelected = selectedHourDetail?.hourStart == slot.hourStart
                        val badgeBg = Color(slot.tier.colorHex)

                        Column(
                            modifier = Modifier
                                .width(74.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSelected) Color(0xFF1E293B) else Color(0xFF0F172A))
                                .border(
                                    if (isSelected) 1.5.dp else 1.dp,
                                    if (isSelected) badgeBg else Color(0xFF334155),
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable { selectedHourDetail = slot }
                                .padding(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = String.format(java.util.Locale.US, "%02d:00", slot.hourStart),
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )

                            Spacer(modifier = Modifier.height(4.dp))

                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = badgeBg.copy(alpha = 0.2f)
                            ) {
                                Text(
                                    text = when (slot.tier) {
                                        HourEfficiencyTier.GOLD_MINE -> "ORO"
                                        HourEfficiencyTier.HIGH_PROFIT -> "ALTA"
                                        HourEfficiencyTier.MODERATE -> "MEDIA"
                                        HourEfficiencyTier.DEAD_ZONE -> "BAJA"
                                        HourEfficiencyTier.UNEXPLORED -> "-"
                                    },
                                    color = badgeBg,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Black,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                )
                            }

                            Spacer(modifier = Modifier.height(4.dp))

                            Text(
                                text = if (slot.avgEarningsPerHour > 0) {
                                    "${(slot.avgEarningsPerHour / 1000).roundToInt()}k/h"
                                } else {
                                    "—"
                                },
                                color = if (slot.avgEarningsPerHour >= 18000) Color(0xFF00E676) else Color(0xFF94A3B8),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                // Detail card when an hour is selected
                selectedHourDetail?.let { detail ->
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFF0F172A),
                        border = BorderStroke(1.dp, Color(detail.tier.colorHex).copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${detail.label} • ${detail.shiftName}",
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = detail.tier.badge,
                                    color = Color(detail.tier.colorHex),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Black
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = detail.recommendation,
                                color = Color(0xFFCBD5E1),
                                fontSize = 11.5.sp,
                                lineHeight = 15.sp
                            )
                            if (detail.tripCount > 0) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text(
                                        text = "Viajes registrados: ${detail.tripCount}",
                                        color = Color(0xFF94A3B8),
                                        fontSize = 10.5.sp
                                    )
                                    Text(
                                        text = "Promedio: ${CurrencyFormatter.format(detail.avgEarningsPerHour, config)}/h",
                                        color = Color(0xFF00E676),
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. DAY OF THE WEEK ANALYSIS
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF131A29)),
            border = BorderStroke(1.dp, Color(0xFF334155)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.CalendarMonth,
                        contentDescription = null,
                        tint = Color(0xFF10B981),
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Rendimiento por Día de la Semana",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                dayOfWeekStats.forEach { day ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (day.isBestDay) {
                                Icon(
                                    Icons.Default.Stars,
                                    contentDescription = null,
                                    tint = Color(0xFFFFD700),
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                            }
                            Text(
                                text = day.dayName,
                                color = if (day.isBestDay) Color(0xFFFFD700) else Color.White,
                                fontSize = 12.sp,
                                fontWeight = if (day.isBestDay) FontWeight.Bold else FontWeight.Normal
                            )
                        }

                        Text(
                            text = if (day.tripCount > 0) {
                                "${day.tripCount} viajes • ${CurrencyFormatter.format(day.avgPerHour, config)}/h"
                            } else {
                                "Sin registros"
                            },
                            color = if (day.tripCount > 0) Color(0xFF38BDF8) else Color(0xFF64748B),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}
