package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Highlight
import androidx.compose.material.icons.filled.MilitaryTech
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.DriverConfig
import com.example.data.model.TripRecord
import com.example.domain.CurrencyFormatter
import java.util.Calendar
import java.util.Locale

enum class OcrTimeRange {
    TODAY,
    WEEK,
    MONTH,
    ALL
}

data class AppQualityStats(
    val platformName: String,
    val brandColor: Color,
    val totalOffers: Int,
    val excellentCount: Int,
    val regularCount: Int,
    val badCount: Int,
    val avgGrossFare: Double,
    val maxGrossFare: Double,
    val qualityRatePercent: Double
)

data class TimeSlotStats(
    val title: String,
    val timeRange: String,
    val emoji: String,
    val offerCount: Int,
    val excellentCount: Int,
    val regularCount: Int,
    val badCount: Int,
    val avgFare: Double
)

@Composable
fun ScannedTripsAnalyticsView(
    trips: List<TripRecord>,
    config: DriverConfig,
    selectedSubFilter: ScannedSubFilter,
    onSelectSubFilter: (ScannedSubFilter) -> Unit,
    onExportCsv: () -> Unit,
    onClearAll: () -> Unit
) {
    var selectedTimeRange by remember { mutableStateOf(OcrTimeRange.TODAY) }
    // Esta vista representa lecturas del escáner, no registros manuales.
    val scannedTrips = remember(trips) { trips.filterNot { it.isManual } }

    // 1. Filter trips according to selected time range (Day / Week / Month / All)
    val periodTrips = remember(scannedTrips, selectedTimeRange) {
        val now = Calendar.getInstance()
        when (selectedTimeRange) {
            OcrTimeRange.TODAY -> {
                val cal = Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                val startOfDay = cal.timeInMillis
                scannedTrips.filter { it.timestamp >= startOfDay }
            }
            OcrTimeRange.WEEK -> {
                val cal = Calendar.getInstance().apply {
                    firstDayOfWeek = Calendar.MONDAY
                    set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                val startOfWeek = cal.timeInMillis
                scannedTrips.filter { it.timestamp >= startOfWeek }
            }
            OcrTimeRange.MONTH -> {
                val cal = Calendar.getInstance().apply {
                    set(Calendar.DAY_OF_MONTH, 1)
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                val startOfMonth = cal.timeInMillis
                scannedTrips.filter { it.timestamp >= startOfMonth }
            }
            OcrTimeRange.ALL -> scannedTrips
        }
    }

    // 2. Classify by Quality: Excelente, Regular, Malo
    val totalScanned = periodTrips.size

    val excellentTrips = remember(periodTrips) {
        periodTrips.filter { it.decision == "HIGHLY_PROFITABLE" }
    }
    val regularTrips = remember(periodTrips) {
        periodTrips.filter {
            it.decision == "PROFITABLE" || it.decision == "MARGINAL" || it.decision == "BONUS_ELIGIBLE"
        }
    }
    val badTrips = remember(periodTrips) {
        periodTrips.filter {
            it.decision == "UNPROFITABLE" || it.decision == "BONUS_INELIGIBLE" ||
                    it.decision == "UNSAFE_ZONE" || it.decision == "REJECT_PASSENGER"
        }
    }

    val excellentPercent = if (totalScanned > 0) (excellentTrips.size.toDouble() / totalScanned) * 100.0 else 0.0
    val regularPercent = if (totalScanned > 0) (regularTrips.size.toDouble() / totalScanned) * 100.0 else 0.0
    val badPercent = if (totalScanned > 0) (badTrips.size.toDouble() / totalScanned) * 100.0 else 0.0

    // 3. Breakdown by Application
    val appStatsList = remember(periodTrips) {
        val appKeys = listOf("Uber", "DiDi", "Cabify", "aRemo")
        val result = mutableListOf<AppQualityStats>()

        appKeys.forEach { key ->
            val matching = periodTrips.filter {
                if (key == "aRemo") {
                    it.platform.equals("aRemo", true) || it.platform.equals("inDrive", true)
                } else {
                    it.platform.equals(key, true)
                }
            }

            if (matching.isNotEmpty()) {
                val exc = matching.count { it.decision == "HIGHLY_PROFITABLE" }
                val reg = matching.count {
                    it.decision == "PROFITABLE" || it.decision == "MARGINAL" || it.decision == "BONUS_ELIGIBLE"
                }
                val bad = matching.count {
                    it.decision == "UNPROFITABLE" || it.decision == "BONUS_INELIGIBLE" ||
                            it.decision == "UNSAFE_ZONE" || it.decision == "REJECT_PASSENGER"
                }
                val avgFare = matching.sumOf { it.grossFare } / matching.size
                val maxFare = matching.maxOfOrNull { it.grossFare } ?: 0.0
                val qualityRate = ((exc + reg).toDouble() / matching.size) * 100.0

                val brandColor = when (key) {
                    "Uber" -> Color(0xFF2563EB)
                    "DiDi" -> Color(0xFFFF5722)
                    "Cabify" -> Color(0xFF7C4DFF)
                    else -> Color(0xFF00C853)
                }

                result.add(
                    AppQualityStats(
                        platformName = key,
                        brandColor = brandColor,
                        totalOffers = matching.size,
                        excellentCount = exc,
                        regularCount = reg,
                        badCount = bad,
                        avgGrossFare = avgFare,
                        maxGrossFare = maxFare,
                        qualityRatePercent = qualityRate
                    )
                )
            }
        }

        // Catch other platforms if any
        val others = periodTrips.filter {
            !it.platform.equals("Uber", true) &&
                    !it.platform.equals("DiDi", true) &&
                    !it.platform.equals("Cabify", true) &&
                    !it.platform.equals("aRemo", true) &&
                    !it.platform.equals("inDrive", true)
        }
        if (others.isNotEmpty()) {
            val exc = others.count { it.decision == "HIGHLY_PROFITABLE" }
            val reg = others.count {
                it.decision == "PROFITABLE" || it.decision == "MARGINAL" || it.decision == "BONUS_ELIGIBLE"
            }
            val bad = others.count {
                it.decision == "UNPROFITABLE" || it.decision == "BONUS_INELIGIBLE" ||
                        it.decision == "UNSAFE_ZONE" || it.decision == "REJECT_PASSENGER"
            }
            val avgFare = others.sumOf { it.grossFare } / others.size
            val maxFare = others.maxOfOrNull { it.grossFare } ?: 0.0
            val qualityRate = ((exc + reg).toDouble() / others.size) * 100.0

            result.add(
                AppQualityStats(
                    platformName = "Otras Apps",
                    brandColor = Color(0xFF94A3B8),
                    totalOffers = others.size,
                    excellentCount = exc,
                    regularCount = reg,
                    badCount = bad,
                    avgGrossFare = avgFare,
                    maxGrossFare = maxFare,
                    qualityRatePercent = qualityRate
                )
            )
        }

        // Sort by quality rate descending to form ranking
        result.sortedByDescending { it.qualityRatePercent }
    }

    // 4. Breakdown by Time of Day (Horarios)
    val timeSlotStatsList = remember(periodTrips) {
        val slots = listOf(
            Triple("Mañana Pico", "06:00 - 10:00", "🌅"),
            Triple("Mediodía", "10:00 - 14:00", "☀️"),
            Triple("Tarde", "14:00 - 18:00", "🌇"),
            Triple("Noche Pico", "18:00 - 22:00", "🌙"),
            Triple("Madrugada", "22:00 - 06:00", "🌌")
        )

        val cal = Calendar.getInstance()
        slots.map { (title, rangeStr, emoji) ->
            val matching = periodTrips.filter { trip ->
                cal.timeInMillis = trip.timestamp
                val hour = cal.get(Calendar.HOUR_OF_DAY)
                when (title) {
                    "Mañana Pico" -> hour in 6..9
                    "Mediodía" -> hour in 10..13
                    "Tarde" -> hour in 14..17
                    "Noche Pico" -> hour in 18..21
                    else -> hour >= 22 || hour < 6
                }
            }

            val exc = matching.count { it.decision == "HIGHLY_PROFITABLE" }
            val reg = matching.count {
                it.decision == "PROFITABLE" || it.decision == "MARGINAL" || it.decision == "BONUS_ELIGIBLE"
            }
            val bad = matching.count {
                it.decision == "UNPROFITABLE" || it.decision == "BONUS_INELIGIBLE" ||
                        it.decision == "UNSAFE_ZONE" || it.decision == "REJECT_PASSENGER"
            }
            val avgFare = if (matching.isNotEmpty()) matching.sumOf { it.grossFare } / matching.size else 0.0

            TimeSlotStats(
                title = title,
                timeRange = rangeStr,
                emoji = emoji,
                offerCount = matching.size,
                excellentCount = exc,
                regularCount = reg,
                badCount = bad,
                avgFare = avgFare
            )
        }
    }

    val bestTimeSlot = timeSlotStatsList.filter { it.offerCount > 0 }.maxByOrNull {
        (it.excellentCount * 2 + it.regularCount).toDouble() / it.offerCount
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // Range Filter Buttons (Hoy / Esta Semana / Este Mes / Todo)
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
            modifier = Modifier.fillMaxWidth().border(1.dp, Color(0xFF1E293B), RoundedCornerShape(16.dp))
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Radar, contentDescription = null, tint = Color(0xFF38BDF8), modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Período de Escaneo", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }

                    Row {
                        IconButton(onClick = onExportCsv, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.FileDownload, contentDescription = "Exportar CSV", tint = Color(0xFF38BDF8), modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = onClearAll, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.Delete, contentDescription = "Limpiar", tint = Color(0xFFEF4444), modifier = Modifier.size(18.dp))
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedTimeRange == OcrTimeRange.TODAY,
                        onClick = { selectedTimeRange = OcrTimeRange.TODAY },
                        label = { Text("☀️ Hoy") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFFF59E0B),
                            selectedLabelColor = Color.Black,
                            containerColor = Color(0xFF1E293B),
                            labelColor = Color.White
                        )
                    )
                    FilterChip(
                        selected = selectedTimeRange == OcrTimeRange.WEEK,
                        onClick = { selectedTimeRange = OcrTimeRange.WEEK },
                        label = { Text("📅 Esta Semana") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFFF59E0B),
                            selectedLabelColor = Color.Black,
                            containerColor = Color(0xFF1E293B),
                            labelColor = Color.White
                        )
                    )
                    FilterChip(
                        selected = selectedTimeRange == OcrTimeRange.MONTH,
                        onClick = { selectedTimeRange = OcrTimeRange.MONTH },
                        label = { Text("📈 Este Mes") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFFF59E0B),
                            selectedLabelColor = Color.Black,
                            containerColor = Color(0xFF1E293B),
                            labelColor = Color.White
                        )
                    )
                    FilterChip(
                        selected = selectedTimeRange == OcrTimeRange.ALL,
                        onClick = { selectedTimeRange = OcrTimeRange.ALL },
                        label = { Text("🌐 Todo") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFFF59E0B),
                            selectedLabelColor = Color.Black,
                            containerColor = Color(0xFF1E293B),
                            labelColor = Color.White
                        )
                    )
                }
            }
        }

        // Primary Hero Quality Breakdown Card
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
            modifier = Modifier.fillMaxWidth().border(1.2.dp, Color(0xFF334155), RoundedCornerShape(20.dp))
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = when (selectedTimeRange) {
                                OcrTimeRange.TODAY -> "VIAJES ESCANEADOS HOY"
                                OcrTimeRange.WEEK -> "VIAJES ESCANEADOS ESTA SEMANA"
                                OcrTimeRange.MONTH -> "VIAJES ESCANEADOS ESTE MES"
                                OcrTimeRange.ALL -> "TOTAL HISTÓRICO ESCANEADO"
                            },
                            color = Color(0xFF94A3B8),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "$totalScanned ofertas detectadas",
                            color = Color.White,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Black
                        )
                    }

                    Box(
                        modifier = Modifier
                            .background(Color(0xFF0369A1), RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "${String.format(Locale.US, "%.0f", (excellentPercent + regularPercent))}% Útiles",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Proportional Quality Segment Bar
                if (totalScanned > 0) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .background(Color(0xFF334155), RoundedCornerShape(5.dp))
                    ) {
                        if (excellentPercent > 0) {
                            Box(
                                modifier = Modifier
                                    .weight(excellentPercent.toFloat())
                                    .height(10.dp)
                                    .background(Color(0xFF00E676), RoundedCornerShape(topStart = 5.dp, bottomStart = 5.dp))
                            )
                        }
                        if (regularPercent > 0) {
                            Box(
                                modifier = Modifier
                                    .weight(regularPercent.toFloat())
                                    .height(10.dp)
                                    .background(Color(0xFFF59E0B))
                            )
                        }
                        if (badPercent > 0) {
                            Box(
                                modifier = Modifier
                                    .weight(badPercent.toFloat())
                                    .height(10.dp)
                                    .background(Color(0xFFEF4444), RoundedCornerShape(topEnd = 5.dp, bottomEnd = 5.dp))
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                }

                // 3 Quality Columns: Excelentes / Regulares / Malos
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Excelentes
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFF064E3B),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF10B981)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("★ EXCELENTES", color = Color(0xFF6EE7B7), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Text("${excellentTrips.size}", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Black)
                            Text("${String.format(Locale.US, "%.1f", excellentPercent)}%", color = Color(0xFF34D399), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    // Regulares
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFF451A03),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFF59E0B)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("⚠ REGULARES", color = Color(0xFFFCD34D), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Text("${regularTrips.size}", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Black)
                            Text("${String.format(Locale.US, "%.1f", regularPercent)}%", color = Color(0xFFFBBF24), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    // Malos
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFF450A0A),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFEF4444)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("✖ MALOS", color = Color(0xFFFCA5A5), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Text("${badTrips.size}", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Black)
                            Text("${String.format(Locale.US, "%.1f", badPercent)}%", color = Color(0xFFF87171), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // Section: Breakdown by Application (Uber vs DiDi vs Cabify vs aRemo)
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
            modifier = Modifier.fillMaxWidth().border(1.dp, Color(0xFF1E293B), RoundedCornerShape(18.dp))
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.MilitaryTech, contentDescription = null, tint = Color(0xFFFFD700), modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Column {
                        Text("Ranking de Calidad por Aplicación", color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                        Text("¿Cuál app te envía mejores ofertas y paga más?", color = Color(0xFF94A3B8), fontSize = 11.sp)
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                if (appStatsList.isEmpty()) {
                    Text(
                        text = "Sin ofertas registradas en este período.",
                        color = Color(0xFF64748B),
                        fontSize = 12.sp,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                } else {
                    appStatsList.forEachIndexed { rank, app ->
                        AppQualityRowCard(rank = rank + 1, stats = app, config = config)
                        if (rank < appStatsList.size - 1) {
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    }
                }
            }
        }

        // Section: Time of Day Breakdown (Horarios Más y Menos Rentables)
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
            modifier = Modifier.fillMaxWidth().border(1.dp, Color(0xFF1E293B), RoundedCornerShape(18.dp))
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.AccessTime, contentDescription = null, tint = Color(0xFF38BDF8), modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Column {
                            Text("Calidad de Viajes por Horario", color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                            Text("Descubre las horas con mejores viajes", color = Color(0xFF94A3B8), fontSize = 11.sp)
                        }
                    }

                    if (bestTimeSlot != null) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFF78350F)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("🌟 Top: ${bestTimeSlot.title}", color = Color(0xFFFDE047), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                timeSlotStatsList.forEach { slot ->
                    TimeSlotRowCard(slot = slot, config = config)
                    Spacer(modifier = Modifier.height(6.dp))
                }
            }
        }

        // Filter Subchips (Todos / Aceptados / Omitidos)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = selectedSubFilter == ScannedSubFilter.ALL,
                onClick = { onSelectSubFilter(ScannedSubFilter.ALL) },
                label = { Text("Todos ($totalScanned)") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = Color(0xFFF59E0B),
                    selectedLabelColor = Color.Black,
                    containerColor = Color(0xFF1E293B),
                    labelColor = Color.White
                )
            )

            FilterChip(
                selected = selectedSubFilter == ScannedSubFilter.ACCEPTED,
                onClick = { onSelectSubFilter(ScannedSubFilter.ACCEPTED) },
                label = { Text("Aceptados (${periodTrips.count { it.wasAccepted }})") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = Color(0xFF00C853),
                    selectedLabelColor = Color.Black,
                    containerColor = Color(0xFF1E293B),
                    labelColor = Color.White
                )
            )

            FilterChip(
                selected = selectedSubFilter == ScannedSubFilter.NOT_ASSIGNED,
                onClick = { onSelectSubFilter(ScannedSubFilter.NOT_ASSIGNED) },
                label = { Text("NO ASIGNADOS (${periodTrips.count { com.example.hub.model.OfferState.normalizeOrNull(it.state) == com.example.hub.model.OfferState.NO_ASIGNADA }})") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = Color(0xFFEF4444),
                    selectedLabelColor = Color.White,
                    containerColor = Color(0xFF1E293B),
                    labelColor = Color.White
                )
            )
        }
    }
}

@Composable
private fun AppQualityRowCard(
    rank: Int,
    stats: AppQualityStats,
    config: DriverConfig
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFF0F172A),
        border = androidx.compose.foundation.BorderStroke(1.dp, stats.brandColor.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .background(if (rank == 1) Color(0xFFFFD700) else Color(0xFF334155), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "#$rank",
                            color = if (rank == 1) Color.Black else Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Black
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stats.platformName,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .background(stats.brandColor.copy(alpha = 0.2f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "${stats.totalOffers} viajes",
                            color = stats.brandColor,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Text(
                    text = "${String.format(Locale.US, "%.0f", stats.qualityRatePercent)}% convenientes",
                    color = if (stats.qualityRatePercent >= 60.0) Color(0xFF10B981) else Color(0xFFF59E0B),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Black
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Pills Breakdown: Excelentes, Regulares, Malos
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                QualityPill("★ Excelentes", stats.excellentCount, Color(0xFF10B981), Modifier.weight(1f))
                QualityPill("✔ Regulares", stats.regularCount, Color(0xFFF59E0B), Modifier.weight(1f))
                QualityPill("✖ Malos", stats.badCount, Color(0xFFEF4444), Modifier.weight(1f))
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Fares info
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Tarifa Promedio: ${CurrencyFormatter.format(stats.avgGrossFare, config)}",
                    color = Color(0xFF94A3B8),
                    fontSize = 11.sp
                )
                Text(
                    text = "Máx: ${CurrencyFormatter.format(stats.maxGrossFare, config)}",
                    color = Color(0xFF38BDF8),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun QualityPill(label: String, count: Int, color: Color, modifier: Modifier) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = color.copy(alpha = 0.15f),
        border = androidx.compose.foundation.BorderStroke(1.dp, color.copy(alpha = 0.4f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 4.dp, horizontal = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(label, color = color, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            Text("$count", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Black)
        }
    }
}

@Composable
private fun TimeSlotRowCard(
    slot: TimeSlotStats,
    config: DriverConfig
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = Color(0xFF0F172A),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF1E293B)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(slot.emoji, fontSize = 16.sp)
                Spacer(modifier = Modifier.width(6.dp))
                Column {
                    Text(slot.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text(slot.timeRange, color = Color(0xFF94A3B8), fontSize = 10.sp)
                }
            }

            if (slot.offerCount > 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${slot.offerCount} ofertas (${slot.excellentCount + slot.regularCount} buenas)",
                        color = Color(0xFFCBD5E1),
                        fontSize = 11.sp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = CurrencyFormatter.format(slot.avgFare, config),
                        color = Color(0xFF38BDF8),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            } else {
                Text("Sin registros", color = Color(0xFF64748B), fontSize = 10.5.sp)
            }
        }
    }
}
