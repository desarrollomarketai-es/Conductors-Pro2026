package com.example.ui.components

import android.app.DatePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Today
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.DailyShiftSummary
import com.example.data.model.DriverConfig
import com.example.domain.CurrencyFormatter
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class CalendarDayItem(
    val dayOfWeekName: String,
    val dayOfMonth: Int,
    val monthName: String,
    val dateEpoch: Long,
    val dateFormatted: String,
    val isToday: Boolean,
    val shift: DailyShiftSummary?
)

@Composable
fun ShiftCalendarView(
    dailyShifts: List<DailyShiftSummary>,
    config: DriverConfig,
    onLoadShiftForDate: (Long, String) -> Unit,
    onEditShift: (DailyShiftSummary) -> Unit
) {
    val context = LocalContext.current
    var weekOffset by remember { mutableIntStateOf(0) } // 0 = current week, -1 = last week, etc.

    // Compute Monday to Sunday for the current offset
    val weekDays = remember(dailyShifts, weekOffset) {
        val cal = Calendar.getInstance().apply {
            firstDayOfWeek = Calendar.MONDAY
            add(Calendar.WEEK_OF_YEAR, weekOffset)
            set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        val todayCal = Calendar.getInstance()
        val todayKey = todayCal.get(Calendar.YEAR) * 1000 + todayCal.get(Calendar.DAY_OF_YEAR)

        val sdfFormat = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())
        val dayNames = listOf("Lun", "Mar", "Mié", "Jue", "Vie", "Sáb", "Dom")
        val monthNames = listOf("Ene", "Feb", "Mar", "Abr", "May", "Jun", "Jul", "Ago", "Sep", "Oct", "Nov", "Dic")

        val days = mutableListOf<CalendarDayItem>()
        for (i in 0..6) {
            val epoch = cal.timeInMillis
            val formatted = sdfFormat.format(cal.time)
            val dayKey = cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR)

            val matchingShift = dailyShifts.firstOrNull { shift ->
                val sCal = Calendar.getInstance().apply { timeInMillis = shift.dateEpochMillis }
                (sCal.get(Calendar.YEAR) * 1000 + sCal.get(Calendar.DAY_OF_YEAR)) == dayKey
            }

            days.add(
                CalendarDayItem(
                    dayOfWeekName = dayNames[i],
                    dayOfMonth = cal.get(Calendar.DAY_OF_MONTH),
                    monthName = monthNames[cal.get(Calendar.MONTH)],
                    dateEpoch = epoch,
                    dateFormatted = formatted,
                    isToday = (dayKey == todayKey),
                    shift = matchingShift
                )
            )
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        days
    }

    var selectedDayIndex by remember(weekOffset) {
        val todayIndex = weekDays.indexOfFirst { it.isToday }
        mutableIntStateOf(if (todayIndex >= 0) todayIndex else 0)
    }

    val selectedDay = weekDays.getOrNull(selectedDayIndex) ?: weekDays.first()

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.2.dp, Color(0xFF1E293B), RoundedCornerShape(16.dp))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            // Header with navigation
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.CalendarMonth,
                            contentDescription = null,
                            tint = Color(0xFF38BDF8),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (weekOffset == 0) "📅 Esta Semana" else if (weekOffset == -1) "📅 Semana Pasada" else "📅 Semana (${weekDays.first().dateFormatted})",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = "Selecciona cualquier día para cargar o editar",
                        color = Color(0xFF94A3B8),
                        fontSize = 11.sp
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { weekOffset -= 1 },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Semana anterior",
                            tint = Color(0xFF94A3B8),
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    if (weekOffset != 0) {
                        OutlinedButton(
                            onClick = { weekOffset = 0 },
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text("Hoy", color = Color(0xFF38BDF8), fontSize = 10.sp)
                        }
                    }

                    IconButton(
                        onClick = { weekOffset += 1 },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = "Semana siguiente",
                            tint = Color(0xFF94A3B8),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 7 Days Horizontal Selector Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                weekDays.forEachIndexed { index, day ->
                    val isSelected = (index == selectedDayIndex)
                    val hasShift = (day.shift != null && day.shift.totalEarnings > 0)

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = when {
                            isSelected -> Color(0xFF0284C7)
                            hasShift -> Color(0xFF064E3B)
                            day.isToday -> Color(0xFF1E293B)
                            else -> Color(0xFF0F172A)
                        },
                        border = androidx.compose.foundation.BorderStroke(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = when {
                                isSelected -> Color(0xFF38BDF8)
                                hasShift -> Color(0xFF10B981)
                                day.isToday -> Color(0xFF64748B)
                                else -> Color(0xFF1E293B)
                            }
                        ),
                        modifier = Modifier
                            .width(62.dp)
                            .clickable { selectedDayIndex = index }
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = day.dayOfWeekName,
                                color = if (isSelected) Color.White else Color(0xFF94A3B8),
                                fontSize = 11.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "${day.dayOfMonth}",
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Black
                            )
                            Spacer(modifier = Modifier.height(4.dp))

                            if (hasShift) {
                                Box(
                                    modifier = Modifier
                                        .background(Color(0xFF059669), RoundedCornerShape(4.dp))
                                        .padding(horizontal = 3.dp, vertical = 1.dp)
                                ) {
                                    Text(
                                        text = CurrencyFormatter.format(day.shift?.totalEarnings ?: 0.0, config),
                                        color = Color.White,
                                        fontSize = 8.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                }
                            } else {
                                Text(
                                    text = if (day.isToday) "Hoy" else "Sin datos",
                                    color = if (isSelected) Color(0xFFE0F2FE) else Color(0xFF64748B),
                                    fontSize = 8.5.sp
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = Color(0xFF1E293B))
            Spacer(modifier = Modifier.height(12.dp))

            // Selected Day Card with Details and Direct Edit/Load Action
            val shift = selectedDay.shift
            if (shift != null && shift.totalEarnings > 0) {
                // Day already has shift recorded -> Show breakdown and Edit button
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF0F172A), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = Color(0xFF10B981),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "${selectedDay.dayOfWeekName} ${selectedDay.dayOfMonth} ${selectedDay.monthName} (${selectedDay.dateFormatted})",
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                text = "Turno Registrado: ${CurrencyFormatter.format(shift.totalEarnings, config)} • ${shift.totalTrips} viajes • ${shift.totalKm} km",
                                color = Color(0xFF34D399),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Button(
                            onClick = { onEditShift(shift) },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Editar Día", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // App Breakdown Pills
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (shift.uberEarnings > 0) {
                            AppMiniPill("Uber", shift.uberEarnings, Color(0xFF2563EB), config)
                        }
                        if (shift.didiEarnings > 0) {
                            AppMiniPill("DiDi", shift.didiEarnings, Color(0xFFFF5722), config)
                        }
                        if (shift.cabifyEarnings > 0) {
                            AppMiniPill("Cabify", shift.cabifyEarnings, Color(0xFF7C4DFF), config)
                        }
                        if (shift.indriveEarnings > 0) {
                            AppMiniPill("aRemo", shift.indriveEarnings, Color(0xFF00C853), config)
                        }
                        if (shift.otherEarnings > 0) {
                            AppMiniPill("Otros", shift.otherEarnings, Color(0xFF94A3B8), config)
                        }
                    }
                }
            } else {
                // Day NOT recorded yet -> Show prompt to load data for this specific day
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF0F172A), RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${selectedDay.dayOfWeekName} ${selectedDay.dayOfMonth} ${selectedDay.monthName} (${selectedDay.dateFormatted})",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Aún no cargaste los datos de este día",
                            color = Color(0xFF94A3B8),
                            fontSize = 11.sp
                        )
                    }

                    Button(
                        onClick = { onLoadShiftForDate(selectedDay.dateEpoch, selectedDay.dateFormatted) },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00C853)),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Cargar Día", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Choose ANY Date Dialog Launcher
            OutlinedButton(
                onClick = {
                    val cal = Calendar.getInstance()
                    DatePickerDialog(
                        context,
                        { _, year, month, dayOfMonth ->
                            val pickedCal = Calendar.getInstance().apply {
                                set(year, month, dayOfMonth, 12, 0, 0)
                            }
                            val sdf = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())
                            val formatted = sdf.format(pickedCal.time)
                            val epoch = pickedCal.timeInMillis

                            val matching = dailyShifts.firstOrNull { shiftItem ->
                                val sCal = Calendar.getInstance().apply { timeInMillis = shiftItem.dateEpochMillis }
                                sCal.get(Calendar.YEAR) == year && sCal.get(Calendar.MONTH) == month && sCal.get(Calendar.DAY_OF_MONTH) == dayOfMonth
                            }

                            if (matching != null) {
                                onEditShift(matching)
                            } else {
                                onLoadShiftForDate(epoch, formatted)
                            }
                        },
                        cal.get(Calendar.YEAR),
                        cal.get(Calendar.MONTH),
                        cal.get(Calendar.DAY_OF_MONTH)
                    ).show()
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(
                    Icons.Default.Today,
                    contentDescription = null,
                    tint = Color(0xFF38BDF8),
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Elegir cualquier otra fecha en el Calendario",
                    color = Color(0xFF38BDF8),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun AppMiniPill(appName: String, amount: Double, color: Color, config: DriverConfig) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = color.copy(alpha = 0.2f),
        border = androidx.compose.foundation.BorderStroke(1.dp, color.copy(alpha = 0.6f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(color, CircleShape)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = "$appName: ${CurrencyFormatter.format(amount, config)}",
                color = Color.White,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
