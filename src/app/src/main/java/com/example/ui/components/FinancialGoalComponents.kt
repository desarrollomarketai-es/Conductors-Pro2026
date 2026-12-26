package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.model.DailyShiftSummary
import com.example.data.model.DriverConfig
import com.example.data.model.TripRecord
import com.example.domain.CountryCatalog
import com.example.domain.CurrencyFormatter
import com.example.domain.FinancialGoalManager
import com.example.domain.FinancialGoalProgress
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun FinancialGoalCard(
    config: DriverConfig,
    dailyShifts: List<DailyShiftSummary>,
    trips: List<TripRecord>,
    onEditGoalClicked: () -> Unit,
    modifier: Modifier = Modifier,
    onPeriodChanged: ((String) -> Unit)? = null
) {
    if (!config.financialGoalEnabled) return

    var activePeriod by remember(config.goalPeriod) { mutableStateOf(config.goalPeriod) }

    val progress = remember(config, dailyShifts, trips, activePeriod) {
        FinancialGoalManager.calculateProgress(
            config = config,
            dailyShifts = dailyShifts,
            trips = trips,
            overridePeriod = activePeriod
        )
    }

    val lang = config.language
    val isWeekly = progress.period == "WEEKLY"

    val animatedProgress by animateFloatAsState(
        targetValue = progress.progressFraction,
        animationSpec = tween(durationMillis = 800, easing = FastOutSlowInEasing),
        label = "GoalProgressAnimation"
    )

    // Border & Glow Accent Colors depending on completion
    val cardBorderColor = if (progress.isCompleted) {
        Color(0xFFFFD700).copy(alpha = 0.6f)
    } else {
        Color(0xFF00E676).copy(alpha = 0.25f)
    }

    val gradientColors = if (progress.isCompleted) {
        listOf(Color(0xFFFFD700), Color(0xFF00E676))
    } else {
        listOf(Color(0xFF00E676), Color(0xFF00E5FF))
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
        border = BorderStroke(1.2.dp, cardBorderColor),
        modifier = modifier
            .fillMaxWidth()
            .testTag("financial_goal_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header: Icon + Title + Period Switcher + Edit Button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .background(
                                color = if (progress.isCompleted) Color(0xFFFFD700).copy(alpha = 0.15f) else Color(0xFF00E676).copy(alpha = 0.15f),
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (progress.isCompleted) Icons.Default.CheckCircle else Icons.Default.TrackChanges,
                            contentDescription = null,
                            tint = if (progress.isCompleted) Color(0xFFFFD700) else Color(0xFF00E676),
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(10.dp))

                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = when (lang) {
                                    "en" -> if (isWeekly) "WEEKLY GOAL" else "DAILY GOAL"
                                    "pt" -> if (isWeekly) "META SEMANAL" else "META DIÁRIA"
                                    else -> if (isWeekly) "META SEMANAL" else "META DIARIA"
                                },
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (progress.isCompleted) Color(0xFF78350F) else Color(0xFF064E3B),
                                border = BorderStroke(1.dp, if (progress.isCompleted) Color(0xFFFFD700) else Color(0xFF00E676))
                            ) {
                                Text(
                                    text = if (progress.isCompleted) {
                                        when (lang) {
                                            "en" -> "ACHIEVED"
                                            "pt" -> "BATIDA!"
                                            else -> "CUMPLIDA"
                                        }
                                    } else {
                                        "${progress.progressPercent.roundToInt()}%"
                                    },
                                    color = if (progress.isCompleted) Color(0xFFFFD700) else Color(0xFF00E676),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Text(
                            text = when (lang) {
                                "en" -> if (isWeekly) "Target for Monday to Sunday" else "Target for today's work"
                                "pt" -> if (isWeekly) "Alvo de segunda a domingo" else "Alvo do seu dia de trabalho"
                                else -> if (isWeekly) "Meta de lunes a domingo" else "Meta de tu jornada de hoy"
                            },
                            color = Color(0xFF94A3B8),
                            fontSize = 11.sp
                        )
                    }
                }

                // Edit Button
                IconButton(
                    onClick = onEditGoalClicked,
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("goal_edit_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = "Editar Meta",
                        tint = Color(0xFF38BDF8),
                        modifier = Modifier.size(19.dp)
                    )
                }
            }

            // Period Selector Switcher (Diaria vs Semanal)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = !isWeekly,
                    onClick = {
                        activePeriod = "DAILY"
                        onPeriodChanged?.invoke("DAILY")
                    },
                    label = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.CalendarToday,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = when (lang) {
                                    "en" -> "Daily Goal"
                                    "pt" -> "Diária"
                                    else -> "Meta Diaria"
                                },
                                fontSize = 12.sp,
                                fontWeight = if (!isWeekly) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("goal_period_daily"),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Color(0xFF00C853),
                        selectedLabelColor = Color.Black,
                        selectedLeadingIconColor = Color.Black,
                        containerColor = Color(0xFF1E293B),
                        labelColor = Color(0xFFCBD5E1),
                        iconColor = Color(0xFF94A3B8)
                    )
                )

                FilterChip(
                    selected = isWeekly,
                    onClick = {
                        activePeriod = "WEEKLY"
                        onPeriodChanged?.invoke("WEEKLY")
                    },
                    label = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.DateRange,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = when (lang) {
                                    "en" -> "Weekly Goal"
                                    "pt" -> "Semanal"
                                    else -> "Meta Semanal"
                                },
                                fontSize = 12.sp,
                                fontWeight = if (isWeekly) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("goal_period_weekly"),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Color(0xFF00C853),
                        selectedLabelColor = Color.Black,
                        selectedLeadingIconColor = Color.Black,
                        containerColor = Color(0xFF1E293B),
                        labelColor = Color(0xFFCBD5E1),
                        iconColor = Color(0xFF94A3B8)
                    )
                )
            }

            // Big Numbers Display: Current / Target
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column {
                    Text(
                        text = when (lang) {
                            "en" -> "EARNED SO FAR"
                            "pt" -> "GANHO ATÉ AGORA"
                            else -> "INGRESOS ACUMULADOS"
                        },
                        color = Color(0xFF94A3B8),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = CurrencyFormatter.format(progress.currentEarnings, config),
                        color = if (progress.isCompleted) Color(0xFFFFD700) else Color(0xFF00E676),
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Black
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = when (lang) {
                            "en" -> "TARGET GOAL"
                            "pt" -> "META OBJETIVO"
                            else -> "META A ALCANZAR"
                        },
                        color = Color(0xFF94A3B8),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = CurrencyFormatter.format(progress.targetAmount, config),
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Visual Progress Bar with Milestones
            VisualProgressBar(
                progressFraction = animatedProgress,
                gradientColors = gradientColors,
                isCompleted = progress.isCompleted
            )

            // Status message and pacing guidance
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color(0xFF1E293B).copy(alpha = 0.8f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (progress.isCompleted) Icons.Default.TrendingUp else Icons.Default.Lightbulb,
                        contentDescription = null,
                        tint = if (progress.isCompleted) Color(0xFFFFD700) else Color(0xFF38BDF8),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = when {
                            progress.isCompleted -> when (lang) {
                                "en" -> "🎉 Goal achieved! You have an extra +${CurrencyFormatter.format(progress.surplusAmount, config)}."
                                "pt" -> "🎉 Meta batida com sucesso! Você tem +${CurrencyFormatter.format(progress.surplusAmount, config)} extra."
                                else -> "🎉 ¡Meta superada! Llevas un excedente de +${CurrencyFormatter.format(progress.surplusAmount, config)}."
                            }
                            progress.estimatedTripsRemaining > 0 -> when (lang) {
                                "en" -> "Remaining: ${CurrencyFormatter.format(progress.remainingAmount, config)} (~${progress.estimatedTripsRemaining} more trips needed)."
                                "pt" -> "Faltam ${CurrencyFormatter.format(progress.remainingAmount, config)} (~${progress.estimatedTripsRemaining} corridas para a meta)."
                                else -> "Faltan ${CurrencyFormatter.format(progress.remainingAmount, config)} (~${progress.estimatedTripsRemaining} viajes al promedio actual)."
                            }
                            else -> when (lang) {
                                "en" -> "Remaining: ${CurrencyFormatter.format(progress.remainingAmount, config)} to complete your goal."
                                "pt" -> "Faltam ${CurrencyFormatter.format(progress.remainingAmount, config)} para completar sua meta."
                                else -> "Faltan ${CurrencyFormatter.format(progress.remainingAmount, config)} para alcanzar tu meta."
                            }
                        },
                        color = Color(0xFFE2E8F0),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            // Quick metrics row (Trips count, Average per trip, Pacing)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = when (lang) {
                            "en" -> "Trips:"
                            "pt" -> "Viagens:"
                            else -> "Viajes:"
                        },
                        color = Color(0xFF94A3B8),
                        fontSize = 11.5.sp
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (progress.targetTrips > 0) {
                            "${progress.tripsCount}/${progress.targetTrips} (${progress.tripsProgressPercent.roundToInt()}%)"
                        } else {
                            "${progress.tripsCount}"
                        },
                        color = if (progress.isTripsCompleted) Color(0xFFFFD700) else Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (progress.tripsCount > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = when (lang) {
                                "en" -> "Avg/Trip:"
                                "pt" -> "Média/Corrida:"
                                else -> "Promedio/Viaje:"
                            },
                            color = Color(0xFF94A3B8),
                            fontSize = 11.5.sp
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = CurrencyFormatter.format(progress.averagePerTrip, config),
                            color = Color(0xFF38BDF8),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = when (lang) {
                            "en" -> "Progress:"
                            "pt" -> "Progresso:"
                            else -> "Progreso:"
                        },
                        color = Color(0xFF94A3B8),
                        fontSize = 11.5.sp
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = String.format(java.util.Locale.US, "%.1f%%", progress.progressPercent),
                        color = if (progress.isCompleted) Color(0xFFFFD700) else Color(0xFF00E676),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
        }
    }
}

@Composable
fun VisualProgressBar(
    progressFraction: Float,
    gradientColors: List<Color>,
    isCompleted: Boolean,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(Color(0xFF1E293B))
                .border(1.dp, Color(0xFF334155), RoundedCornerShape(7.dp))
                .testTag("goal_progress_bar")
        ) {
            // Animated Progress Fill
            if (progressFraction > 0.005f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progressFraction.coerceIn(0.01f, 1.0f))
                        .height(14.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(
                            brush = Brush.horizontalGradient(gradientColors)
                        )
                )
            }

            // Milestone indicators at 25%, 50%, 75%
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(14.dp)
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(0.25f, 0.50f, 0.75f).forEach { fraction ->
                    Box(
                        modifier = Modifier
                            .size(3.dp)
                            .background(Color.White.copy(alpha = 0.4f), CircleShape)
                    )
                }
            }
        }

        // Milestone Labels (0%, 50%, 100%)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, start = 2.dp, end = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("0%", color = Color(0xFF64748B), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            Text("50%", color = Color(0xFF64748B), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            Text(
                text = if (isCompleted) "100% 🏆" else "100%",
                color = if (isCompleted) Color(0xFFFFD700) else Color(0xFF64748B),
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

/**
 * Compact Mini Goal Progress Widget for Quick Glance on Scanner & Evaluator screens
 */
@Composable
fun MiniGoalProgressWidget(
    config: DriverConfig,
    dailyShifts: List<DailyShiftSummary>,
    trips: List<TripRecord>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!config.financialGoalEnabled) return

    val progress = remember(config, dailyShifts, trips) {
        FinancialGoalManager.calculateProgress(
            config = config,
            dailyShifts = dailyShifts,
            trips = trips,
            overridePeriod = config.goalPeriod
        )
    }

    val lang = config.language
    val isWeekly = progress.period == "WEEKLY"

    val animatedProgress by animateFloatAsState(
        targetValue = progress.progressFraction,
        animationSpec = tween(durationMillis = 600, easing = FastOutSlowInEasing),
        label = "MiniGoalProgressAnimation"
    )

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF131A29)),
        border = BorderStroke(
            1.dp,
            if (progress.isCompleted) Color(0xFFFFD700).copy(alpha = 0.5f) else Color(0xFF00E676).copy(alpha = 0.3f)
        ),
        modifier = modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .testTag("mini_goal_widget")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (progress.isCompleted) Icons.Default.CheckCircle else Icons.Default.TrackChanges,
                        contentDescription = null,
                        tint = if (progress.isCompleted) Color(0xFFFFD700) else Color(0xFF00E676),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isWeekly) {
                            when (lang) {
                                "en" -> "Weekly Goal Progress"
                                "pt" -> "Progresso Meta Semanal"
                                else -> "Progreso Meta Semanal"
                            }
                        } else {
                            when (lang) {
                                "en" -> "Daily Goal Progress"
                                "pt" -> "Progresso Meta Diária"
                                else -> "Progreso Meta de Hoy"
                            }
                        },
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Text(
                    text = "${CurrencyFormatter.format(progress.currentEarnings, config)} / ${CurrencyFormatter.format(progress.targetAmount, config)}",
                    color = if (progress.isCompleted) Color(0xFFFFD700) else Color(0xFF00E676),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Black
                )
            }

            // Compact Bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(RoundedCornerShape(3.5.dp))
                    .background(Color(0xFF1E293B))
            ) {
                if (animatedProgress > 0.01f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(animatedProgress.coerceIn(0.01f, 1.0f))
                            .height(7.dp)
                            .clip(RoundedCornerShape(3.5.dp))
                            .background(
                                brush = Brush.horizontalGradient(
                                    if (progress.isCompleted) {
                                        listOf(Color(0xFFFFD700), Color(0xFF00E676))
                                    } else {
                                        listOf(Color(0xFF00E676), Color(0xFF00E5FF))
                                    }
                                )
                            )
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (progress.isCompleted) {
                        when (lang) {
                            "en" -> "🏆 Goal achieved! (+${CurrencyFormatter.format(progress.surplusAmount, config)})"
                            "pt" -> "🏆 Meta batida! (+${CurrencyFormatter.format(progress.surplusAmount, config)})"
                            else -> "🏆 ¡Meta lograda! (+${CurrencyFormatter.format(progress.surplusAmount, config)})"
                        }
                    } else {
                        when (lang) {
                            "en" -> "Remaining: ${CurrencyFormatter.format(progress.remainingAmount, config)}"
                            "pt" -> "Faltam: ${CurrencyFormatter.format(progress.remainingAmount, config)}"
                            else -> "Faltan: ${CurrencyFormatter.format(progress.remainingAmount, config)}"
                        }
                    },
                    color = Color(0xFF94A3B8),
                    fontSize = 10.5.sp
                )

                Text(
                    text = "${progress.progressPercent.roundToInt()}%",
                    color = if (progress.isCompleted) Color(0xFFFFD700) else Color(0xFF38BDF8),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }
    }
}

/**
 * Dialog to configure and set Daily / Weekly Financial Goals
 */
@Composable
fun FinancialGoalDialog(
    config: DriverConfig,
    onSaveGoal: (dailyGoal: Double, weeklyGoal: Double, period: String, enabled: Boolean) -> Unit,
    onDismissRequest: () -> Unit,
    onSaveTripsGoal: ((dailyTripsGoal: Int, weeklyTripsGoal: Int) -> Unit)? = null
) {
    val lang = config.language
    val currSym = config.currencySymbol
    val usesDecimals = CountryCatalog.getCountryByCode(config.countryCode).usesDecimals

    var goalEnabled by remember { mutableStateOf(config.financialGoalEnabled) }
    var selectedPeriod by remember { mutableStateOf(config.goalPeriod) }

    var dailyGoalText by remember {
        mutableStateOf(
            if (usesDecimals) String.format(java.util.Locale.US, "%.2f", config.dailyIncomeGoal)
            else config.dailyIncomeGoal.roundToInt().toString()
        )
    }

    var weeklyGoalText by remember {
        mutableStateOf(
            if (usesDecimals) String.format(java.util.Locale.US, "%.2f", config.weeklyIncomeGoal)
            else config.weeklyIncomeGoal.roundToInt().toString()
        )
    }

    var dailyTripsText by remember {
        mutableStateOf(if (config.dailyTripsGoal > 0) config.dailyTripsGoal.toString() else "")
    }

    var weeklyTripsText by remember {
        mutableStateOf(if (config.weeklyTripsGoal > 0) config.weeklyTripsGoal.toString() else "")
    }

    val countryPreset = remember(config.countryCode) {
        CountryCatalog.getCountryByCode(config.countryCode)
    }

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = Color(0xFF0B1120),
            border = BorderStroke(1.2.dp, Color(0xFF1E293B)),
            modifier = Modifier
                .padding(16.dp)
                .fillMaxWidth()
                .testTag("financial_goal_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Dialog Title Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .background(Color(0xFF00C853).copy(alpha = 0.15f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.TrackChanges,
                                contentDescription = null,
                                tint = Color(0xFF00E676),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = when (lang) {
                                    "en" -> "Financial Goals"
                                    "pt" -> "Metas Financeiras"
                                    else -> "Metas Financieras"
                                },
                                color = Color.White,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = when (lang) {
                                    "en" -> "Set your daily & weekly income targets"
                                    "pt" -> "Defina suas metas de ganhos no app"
                                    else -> "Establece tus objetivos de ingresos"
                                },
                                color = Color(0xFF94A3B8),
                                fontSize = 11.5.sp
                            )
                        }
                    }
                }

                HorizontalDivider(color = Color(0xFF1E293B))

                // Enable/Disable Switch
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF131A29))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = when (lang) {
                                "en" -> "Track Financial Goals"
                                "pt" -> "Acompanhar Metas"
                                else -> "Seguimiento de Metas"
                            },
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = when (lang) {
                                "en" -> "Show progress bar in app and dashboard"
                                "pt" -> "Exibir barra de progresso no app"
                                else -> "Mostrar barra de progreso visual"
                            },
                            color = Color(0xFF94A3B8),
                            fontSize = 11.sp
                        )
                    }

                    Switch(
                        checked = goalEnabled,
                        onCheckedChange = { goalEnabled = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.Black,
                            checkedTrackColor = Color(0xFF00C853)
                        )
                    )
                }

                AnimatedVisibility(visible = goalEnabled) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        // Default Active Period
                        Text(
                            text = when (lang) {
                                "en" -> "Default Active Period"
                                "pt" -> "Período Principal"
                                else -> "Período Predeterminado"
                            },
                            color = Color(0xFF94A3B8),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { selectedPeriod = "DAILY" },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (selectedPeriod == "DAILY") Color(0xFF00C853) else Color(0xFF1E293B)
                                )
                            ) {
                                Text(
                                    text = when (lang) {
                                        "en" -> "Daily Goal"
                                        "pt" -> "Meta Diária"
                                        else -> "Meta Diaria"
                                    },
                                    color = if (selectedPeriod == "DAILY") Color.Black else Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Button(
                                onClick = { selectedPeriod = "WEEKLY" },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (selectedPeriod == "WEEKLY") Color(0xFF00C853) else Color(0xFF1E293B)
                                )
                            ) {
                                Text(
                                    text = when (lang) {
                                        "en" -> "Weekly Goal"
                                        "pt" -> "Meta Semanal"
                                        else -> "Meta Semanal"
                                    },
                                    color = if (selectedPeriod == "WEEKLY") Color.Black else Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        // Preset Conductor Pro $130k button
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFF064E3B),
                            border = BorderStroke(1.dp, Color(0xFF10B981)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    dailyGoalText = "130000"
                                    weeklyGoalText = "780000"
                                    selectedPeriod = "DAILY"
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.TrendingUp,
                                        contentDescription = null,
                                        tint = Color(0xFFFFD700),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column {
                                        Text(
                                            text = "🎯 Meta Conductor Pro: $130.000 / día",
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "Ritmo recomendado de $20.000/hora (6.5 hs)",
                                            color = Color(0xFFA7F3D0),
                                            fontSize = 10.5.sp
                                        )
                                    }
                                }
                                Text(
                                    text = "Aplicar",
                                    color = Color(0xFF34D399),
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        // Daily Goal Input
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = dailyGoalText,
                                onValueChange = { dailyGoalText = it },
                                label = {
                                    Text(
                                        when (lang) {
                                            "en" -> "Daily Income Target ($currSym)"
                                            "pt" -> "Meta de Ingresso Diário ($currSym)"
                                            else -> "Meta de Ingresos Diarios ($currSym)"
                                        }
                                    )
                                },
                                prefix = { Text("$currSym ", color = Color(0xFF00E676), fontWeight = FontWeight.Bold) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("daily_goal_input"),
                                shape = RoundedCornerShape(12.dp),
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = Color(0xFF0F172A),
                                    unfocusedContainerColor = Color(0xFF0F172A),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    focusedIndicatorColor = Color(0xFF00E676)
                                )
                            )

                            // Quick add chips for Daily Goal
                            val dailyIncrements = if (usesDecimals) listOf(25.0, 50.0, 100.0) else listOf(5000.0, 10000.0, 20000.0)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                dailyIncrements.forEach { inc ->
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = Color(0xFF1E293B),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .clickable {
                                                val current = dailyGoalText.toDoubleOrNull() ?: 0.0
                                                val next = current + inc
                                                dailyGoalText = if (usesDecimals) String.format(java.util.Locale.US, "%.2f", next) else next.roundToInt().toString()
                                            }
                                    ) {
                                        Text(
                                            text = "+$currSym${if (usesDecimals) inc.roundToInt() else (inc.roundToInt() / 1000).toString() + "k"}",
                                            color = Color(0xFF38BDF8),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Weekly Goal Input
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = weeklyGoalText,
                                onValueChange = { weeklyGoalText = it },
                                label = {
                                    Text(
                                        when (lang) {
                                            "en" -> "Weekly Income Target ($currSym)"
                                            "pt" -> "Meta de Ingresso Semanal ($currSym)"
                                            else -> "Meta de Ingresos Semanales ($currSym)"
                                        }
                                    )
                                },
                                prefix = { Text("$currSym ", color = Color(0xFF00E676), fontWeight = FontWeight.Bold) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("weekly_goal_input"),
                                shape = RoundedCornerShape(12.dp),
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = Color(0xFF0F172A),
                                    unfocusedContainerColor = Color(0xFF0F172A),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    focusedIndicatorColor = Color(0xFF00E676)
                                )
                            )

                            // Quick add chips for Weekly Goal
                            val weeklyIncrements = if (usesDecimals) listOf(100.0, 250.0, 500.0) else listOf(25000.0, 50000.0, 100000.0)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                weeklyIncrements.forEach { inc ->
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = Color(0xFF1E293B),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .clickable {
                                                val current = weeklyGoalText.toDoubleOrNull() ?: 0.0
                                                val next = current + inc
                                                weeklyGoalText = if (usesDecimals) String.format(java.util.Locale.US, "%.2f", next) else next.roundToInt().toString()
                                            }
                                    ) {
                                        Text(
                                            text = "+$currSym${if (usesDecimals) inc.roundToInt() else (inc.roundToInt() / 1000).toString() + "k"}",
                                            color = Color(0xFF38BDF8),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Trip-count optional targets
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = dailyTripsText,
                                onValueChange = { dailyTripsText = it.filter { ch -> ch.isDigit() } },
                                label = { Text("Viajes/día (opc.)") },
                                placeholder = { Text("Ej: 18") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("daily_trips_goal_input"),
                                shape = RoundedCornerShape(12.dp),
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = Color(0xFF0F172A),
                                    unfocusedContainerColor = Color(0xFF0F172A),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    focusedIndicatorColor = Color(0xFF00E676)
                                )
                            )
                            OutlinedTextField(
                                value = weeklyTripsText,
                                onValueChange = { weeklyTripsText = it.filter { ch -> ch.isDigit() } },
                                label = { Text("Viajes/sem (opc.)") },
                                placeholder = { Text("Ej: 90") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("weekly_trips_goal_input"),
                                shape = RoundedCornerShape(12.dp),
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = Color(0xFF0F172A),
                                    unfocusedContainerColor = Color(0xFF0F172A),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    focusedIndicatorColor = Color(0xFF00E676)
                                )
                            )
                        }

                        // Reset to country defaults
                        TextButton(
                            onClick = {
                                dailyGoalText = if (usesDecimals) String.format(java.util.Locale.US, "%.2f", countryPreset.defaultDailyGoal) else countryPreset.defaultDailyGoal.roundToInt().toString()
                                weeklyGoalText = if (usesDecimals) String.format(java.util.Locale.US, "%.2f", countryPreset.defaultWeeklyGoal) else countryPreset.defaultWeeklyGoal.roundToInt().toString()
                            },
                            modifier = Modifier.align(Alignment.End)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, tint = Color(0xFF94A3B8), modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = when (lang) {
                                    "en" -> "Reset to ${countryPreset.name} defaults"
                                    "pt" -> "Padrão para ${countryPreset.name}"
                                    else -> "Valores sugeridos para ${countryPreset.name}"
                                },
                                color = Color(0xFF94A3B8),
                                fontSize = 11.sp
                            )
                        }
                    }
                }

                // Action Buttons (Cancel / Save)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismissRequest,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = when (lang) {
                                "en" -> "Cancel"
                                "pt" -> "Cancelar"
                                else -> "Cancelar"
                            },
                            color = Color(0xFFCBD5E1)
                        )
                    }

                    Button(
                        onClick = {
                            val dGoal = dailyGoalText.toDoubleOrNull() ?: config.dailyIncomeGoal
                            val wGoal = weeklyGoalText.toDoubleOrNull() ?: config.weeklyIncomeGoal
                            val dTrips = dailyTripsText.toIntOrNull() ?: 0
                            val wTrips = weeklyTripsText.toIntOrNull() ?: 0
                            onSaveTripsGoal?.invoke(dTrips, wTrips)
                            onSaveGoal(dGoal, wGoal, selectedPeriod, goalEnabled)
                            onDismissRequest()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("save_goal_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00C853))
                    ) {
                        Text(
                            text = when (lang) {
                                "en" -> "Save Goal"
                                "pt" -> "Salvar Meta"
                                else -> "Guardar Meta"
                            },
                            color = Color.Black,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

/**
 * Express Daily Goal Dialog: Allows any driver to easily set or customize their target income for today,
 * choose planned hours, and calculates the necessary hourly rate in real-time.
 */
@Composable
fun SetDailyGoalDialog(
    config: DriverConfig,
    onDismissRequest: () -> Unit,
    onSaveDailyGoal: (dailyGoal: Double, plannedHours: Int) -> Unit
) {
    val lang = config.language
    val currSym = config.currencySymbol
    val usesDecimals = config.currencyCode in listOf("USD", "EUR", "BRL")

    // Quick presets appropriate for currency scale
    val defaultPresets = if (usesDecimals) {
        listOf(60.0, 100.0, 130.0, 160.0, 200.0, 250.0)
    } else {
        listOf(50000.0, 80000.0, 100000.0, 130000.0, 160000.0, 200000.0)
    }

    var goalText by remember {
        val initial = if (config.dailyIncomeGoal > 0) config.dailyIncomeGoal else 130000.0
        mutableStateOf(if (usesDecimals) String.format(Locale.US, "%.0f", initial) else initial.toLong().toString())
    }

    var plannedHours by remember {
        val initialHours = config.plannedDailyHours.coerceIn(4, 10)
        mutableIntStateOf(initialHours)
    }

    val currentGoalAmount = goalText.toDoubleOrNull() ?: 0.0
    val calculatedHourlyRate = if (plannedHours > 0 && currentGoalAmount > 0) {
        currentGoalAmount / plannedHours
    } else {
        if (config.dailyIncomeGoal > 0) config.dailyIncomeGoal / config.plannedDailyHours.coerceIn(2, 14) else 20000.0
    }



    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
            border = BorderStroke(1.5.dp, Color(0xFF10B981).copy(alpha = 0.6f)),
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .padding(16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(22.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .background(Color(0xFF10B981).copy(alpha = 0.15f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.TrendingUp,
                                contentDescription = null,
                                tint = Color(0xFF10B981),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "DEFINIR META DE HOY",
                                color = Color(0xFF10B981),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 0.8.sp
                            )
                            Text(
                                text = "¿Cuánto deseas ganar hoy?",
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    IconButton(onClick = onDismissRequest) {
                        Icon(Icons.Default.Close, contentDescription = "Cerrar", tint = Color(0xFF94A3B8))
                    }
                }

                // Quick Presets Row
                Text(
                    text = "Selecciona un objetivo rápido o escribe tu monto:",
                    color = Color(0xFF94A3B8),
                    fontSize = 11.5.sp
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    defaultPresets.take(3).forEach { amount ->
                        val isSelected = (currentGoalAmount - amount).let { kotlin.math.abs(it) < 0.01 }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) Color(0xFF10B981) else Color(0xFF1E293B),
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    goalText = if (usesDecimals) String.format(Locale.US, "%.0f", amount) else amount.toLong().toString()
                                }
                        ) {
                            Text(
                                text = CurrencyFormatter.format(amount, config),
                                color = if (isSelected) Color.Black else Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(vertical = 8.dp)
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    defaultPresets.drop(3).take(3).forEach { amount ->
                        val isSelected = (currentGoalAmount - amount).let { kotlin.math.abs(it) < 0.01 }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) Color(0xFF10B981) else Color(0xFF1E293B),
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    goalText = if (usesDecimals) String.format(Locale.US, "%.0f", amount) else amount.toLong().toString()
                                }
                        ) {
                            Text(
                                text = CurrencyFormatter.format(amount, config),
                                color = if (isSelected) Color.Black else Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(vertical = 8.dp)
                            )
                        }
                    }
                }

                // Custom Amount Input Field
                OutlinedTextField(
                    value = goalText,
                    onValueChange = { goalText = it.filter { char -> char.isDigit() || char == '.' } },
                    label = { Text("Monto Objetivo del Día") },
                    prefix = { Text("$currSym ", color = Color(0xFF10B981), fontWeight = FontWeight.Bold) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color(0xFF10B981),
                        unfocusedBorderColor = Color(0xFF334155),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    )
                )

                // Planned Active Hours Selector
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "⏱️ Horas que planeas manejar hoy:",
                            color = Color.White,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "$plannedHours horas",
                            color = Color(0xFFFFD700),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(4, 5, 6, 7, 8, 10).forEach { h ->
                            val isSel = plannedHours == h
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isSel) Color(0xFFFFD700) else Color(0xFF1E293B),
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { plannedHours = h }
                            ) {
                                Text(
                                    text = "${h}h",
                                    color = if (isSel) Color.Black else Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(vertical = 6.dp)
                                )
                            }
                        }
                    }
                }

                // Resulting Pacing Card
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                    border = BorderStroke(1.dp, Color(0xFF334155)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "RITMO OBJETIVO RESULTANTE",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "${CurrencyFormatter.format(calculatedHourlyRate, config)} / hora",
                                    color = Color(0xFF00E676),
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Black
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .background(Color(0xFF064E3B), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = "Automático",
                                    color = Color(0xFF6EE7B7),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Para alcanzar la meta neta de ${CurrencyFormatter.format(currentGoalAmount, config)} en $plannedHours hs, necesitás un promedio neto de ${CurrencyFormatter.format(calculatedHourlyRate, config)}/h. Esto no cambia tus mínimos brutos por km ni por hora para evaluar ofertas.",
                            color = Color(0xFFCBD5E1),
                            fontSize = 11.sp
                        )
                    }
                }

                // Action Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismissRequest,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Cancelar", color = Color(0xFF94A3B8))
                    }

                    Button(
                        onClick = {
                            val finalGoal = goalText.toDoubleOrNull() ?: config.dailyIncomeGoal
                            onSaveDailyGoal(finalGoal, plannedHours)
                            onDismissRequest()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00C853)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1.4f)
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, tint = Color.Black, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Fijar Meta de Hoy", color = Color.Black, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
