package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.analytics.StatsPeriod
import com.example.domain.analytics.TimeSlotFilter
import com.example.domain.geo.SmartMapStyleProvider
import java.util.Calendar

private val Panel = Color(0xFF101B2D)
private val Muted = Color(0xFF8FA3BC)
private val Cyan = Color(0xFF38BDF8)

/** Filtros visuales del mapa. Conserva los mismos criterios y callbacks del filtro original. */
@Composable
fun MapFilterBar(
    selectedPlatform: String,
    onPlatformSelected: (String) -> Unit,
    selectedPeriod: StatsPeriod,
    onPeriodSelected: (StatsPeriod) -> Unit,
    selectedDays: Set<Int>,
    onToggleDay: (Int) -> Unit,
    selectedHourSlot: TimeSlotFilter,
    onHourSlotSelected: (TimeSlotFilter) -> Unit,
    showHeatmap: Boolean,
    showRoutes: Boolean,
    showTripPoints: Boolean,
    onToggleRoutes: () -> Unit,
    onToggleTripPoints: () -> Unit,
    heatmapCount: Int,
    onToggleHeatmap: () -> Unit,
    pendingGeocodeCount: Int,
    isGeocoding: Boolean,
    onGeocodePending: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Panel),
        border = BorderStroke(1.dp, Color(0xFF263B56)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(horizontal = 13.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("FILTRAR MAPA", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                Text("· ajustá qué recorridos ver", color = Muted, fontSize = 10.sp)
            }
            FilterRow("PERÍODO") {
                listOf(StatsPeriod.TODAY to "HOY", StatsPeriod.WEEK to "7 DÍAS", StatsPeriod.MONTH to "MES", StatsPeriod.ALL_TIME to "TODO").forEach { (period, label) ->
                    FilterChipItem(label, period == selectedPeriod, Cyan, "map_period_${period.name.lowercase()}") { onPeriodSelected(period) }
                }
            }
            FilterRow("PLATAFORMA") {
                listOf("TODAS", "UBER", "DIDI", "CABIFY", "INDRIVE").forEach { p ->
                    val accent = if (p == "TODAS") Color(0xFF2DD4BF) else Color(SmartMapStyleProvider.colorForPlatform(p))
                    FilterChipItem(p, p.equals(selectedPlatform, true), accent, "map_platform_${p.lowercase()}") { onPlatformSelected(p) }
                }
            }
            FilterRow("DÍAS") {
                listOf(Calendar.MONDAY to "LUN", Calendar.TUESDAY to "MAR", Calendar.WEDNESDAY to "MIÉ", Calendar.THURSDAY to "JUE", Calendar.FRIDAY to "VIE", Calendar.SATURDAY to "SÁB", Calendar.SUNDAY to "DOM").forEach { (day, label) ->
                    FilterChipItem(label, day in selectedDays, Color(0xFF2DD4BF), "map_day_$day") { onToggleDay(day) }
                }
            }
            FilterRow("HORARIO") {
                TimeSlotFilter.values().forEach { slot ->
                    FilterChipItem(slot.label, slot == selectedHourSlot, Color(0xFFA78BFA), "map_hour_${slot.name.lowercase()}") { onHourSlotSelected(slot) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                ActionChip(
                    label = if (showRoutes) "RECORRIDOS · ON" else "RECORRIDOS · OFF",
                    active = showRoutes, accent = Color(0xFF2DD4BF), tag = "map_routes_toggle",
                    modifier = Modifier.weight(1f), onClick = onToggleRoutes
                )
                ActionChip(
                    label = if (showTripPoints) "PUNTOS · ON" else "PUNTOS · OFF",
                    active = showTripPoints, accent = Color(0xFF38BDF8), tag = "map_trip_points_toggle",
                    modifier = Modifier.weight(1f), onClick = onToggleTripPoints
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                ActionChip(
                    label = if (showHeatmap) "● CALOR ACTIVO · $heatmapCount" else "MAPA DE CALOR · $heatmapCount",
                    active = showHeatmap, accent = Color(0xFFF97316), tag = "map_heatmap_toggle",
                    modifier = Modifier.weight(1f), onClick = onToggleHeatmap
                )
                ActionChip(
                    label = when { isGeocoding -> "UBICANDO…"; pendingGeocodeCount > 0 -> "UBICAR DIR. · $pendingGeocodeCount"; else -> "DIRECCIONES OK" },
                    active = pendingGeocodeCount > 0 && !isGeocoding, accent = Cyan, tag = "map_geocode_button",
                    modifier = Modifier.weight(1f), enabled = !isGeocoding && pendingGeocodeCount > 0, onClick = onGeocodePending
                )
            }
        }
    }
}

@Composable
private fun FilterRow(title: String, content: @Composable RowScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, color = Muted, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.1.sp)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

@Composable
private fun FilterChipItem(label: String, selected: Boolean, accent: Color, tag: String, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(11.dp),
        color = if (selected) accent.copy(alpha = 0.22f) else Color(0xFF1A2A40),
        border = BorderStroke(if (selected) 1.3.dp else 1.dp, if (selected) accent else Color(0xFF2A405B)),
        modifier = Modifier.minimumInteractiveComponentSize().clickable { onClick() }.testTag(tag)
    ) {
        Text(label, color = if (selected) Color.White else Color(0xFFB8C7D9), fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp))
    }
}

@Composable
private fun ActionChip(label: String, active: Boolean, accent: Color, tag: String, modifier: Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(12.dp), color = if (active) accent.copy(alpha = 0.17f) else Color(0xFF1A2A40),
        border = BorderStroke(1.dp, if (active) accent.copy(alpha = 0.8f) else Color(0xFF2A405B)),
        modifier = modifier.minimumInteractiveComponentSize().clickable(enabled = enabled, onClick = onClick).testTag(tag)
    ) {
        Text(label, color = if (enabled || active) Color.White else Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp))
    }
}
