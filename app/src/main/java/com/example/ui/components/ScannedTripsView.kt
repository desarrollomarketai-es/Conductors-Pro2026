package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Radar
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.DriverConfig
import com.example.data.model.TripRecord
import com.example.domain.CurrencyFormatter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class ScannedSubFilter {
    ALL,
    ACCEPTED,
    NOT_ASSIGNED
}

@Composable
fun ScannedTripItemCard(
    trip: TripRecord,
    config: DriverConfig,
    onToggleAccepted: (Boolean) -> Unit,
    onDelete: () -> Unit
) {
    val lang = config.language
    val timeFormatted = remember(trip.timestamp) {
        SimpleDateFormat("HH:mm • dd/MM", Locale.getDefault()).format(Date(trip.timestamp))
    }

    val platformColor = when (trip.platform.uppercase()) {
        "UBER" -> Color(0xFF1E293B)
        "DIDI" -> Color(0xFFEA580C)
        "CABIFY" -> Color(0xFF7C3AED)
        "AREMO", "INDRIVE" -> Color(0xFF059669)
        else -> Color(0xFF475569)
    }

    val statusColor = when (trip.decision) {
        "BONUS_ELIGIBLE" -> Color(0xFF00E676)
        "BONUS_INELIGIBLE" -> Color(0xFFEF4444)
        "HIGHLY_PROFITABLE" -> Color(0xFF00E676)
        "PROFITABLE" -> Color(0xFF10B981)
        "MARGINAL" -> Color(0xFFF59E0B)
        else -> Color(0xFFEF4444)
    }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (trip.wasAccepted) Color(0xFF064E3B).copy(alpha = 0.25f) else Color(0xFF181D27)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                if (trip.wasAccepted) Color(0xFF059669) else Color(0xFF334155),
                RoundedCornerShape(14.dp)
            )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            // Header: App Badge, Timestamp, and Net Profit
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .background(platformColor, RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = trip.platform,
                            color = Color.White,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = timeFormatted,
                        color = Color(0xFF94A3B8),
                        fontSize = 11.5.sp
                    )

                    if (trip.stopsCount > 0) {
                        Box(
                            modifier = Modifier
                                .background(Color(0xFF78350F), RoundedCornerShape(4.dp))
                                .border(1.dp, Color(0xFFF59E0B), RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "🛑 ${trip.stopsCount} ${if (trip.stopsCount == 1) "parada" else "paradas"}",
                                color = Color(0xFFFEF3C7),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    if (trip.isWayHome) {
                        Box(
                            modifier = Modifier
                                .background(Color(0xFF0F766E), RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "🏠 A Casa",
                                color = Color(0xFF2DD4BF),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                Text(
                    text = CurrencyFormatter.format(trip.netProfit, config),
                    color = statusColor,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Black
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Metrics Row: Gross, Distance/Time, Hourly Rate
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Bruto: ${CurrencyFormatter.format(trip.grossFare, config)}",
                    color = Color(0xFFCBD5E1),
                    fontSize = 11.5.sp
                )
                Text(
                    text = "${trip.distanceKm} ${config.distanceUnit} • ${trip.durationMinutes.toInt()} min",
                    color = Color(0xFFCBD5E1),
                    fontSize = 11.5.sp
                )
                Text(
                    text = "${CurrencyFormatter.format(trip.profitPerHour, config)}/h",
                    color = statusColor,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            // Warnings/Alerts if any
            if (trip.isUnsafeZone || trip.passengerFilterAlert.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF7F1D1D), RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (trip.isUnsafeZone) "⛔ Zona a evitar: ${trip.unsafeZoneName}" else "⚠️ ${trip.passengerFilterAlert}",
                        color = Color(0xFFFCA5A5),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Passenger Rating/Trips if available
            val hasPassengerInfo = trip.passengerRating > 0.0 || trip.passengerTrips >= 0
            if (hasPassengerInfo) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (trip.passengerRating > 0.0) {
                        Text(
                            text = "★ ${String.format(Locale.US, "%.2f", trip.passengerRating)}",
                            color = Color(0xFFFDE047),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    if (trip.passengerTrips >= 0) {
                        Text(
                            text = "• ${trip.passengerTrips} viajes de pasajero",
                            color = Color(0xFF38BDF8),
                            fontSize = 11.sp
                        )
                    }
                }
            }

            // Rumbo a Casa Badge
            if (trip.isWayHome) {
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF0F766E), RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "🏠 Rumbo a Casa (Destino Favorito)",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Addresses
            if (trip.origin.isNotBlank() || trip.destination.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                if (trip.origin.isNotBlank()) {
                    Text("De: ${trip.origin}", color = Color(0xFF94A3B8), fontSize = 11.sp, maxLines = 1)
                }
                if (trip.destination.isNotBlank()) {
                    Text("A: ${trip.destination}", color = Color(0xFF94A3B8), fontSize = 11.sp, maxLines = 1)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = Color(0xFF334155).copy(alpha = 0.5f))
            Spacer(modifier = Modifier.height(10.dp))

            // Action & Status Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (trip.wasAccepted) {
                    // Already accepted: Show badge and revert option
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFF065F46)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = Color(0xFF34D399),
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "ACEPTADO (SUMADO)",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        Text(
                            text = "Desmarcar",
                            color = Color(0xFF94A3B8),
                            fontSize = 11.sp,
                            modifier = Modifier
                                .clickable { onToggleAccepted(false) }
                                .padding(4.dp)
                        )
                    }
                } else {
                    // Not accepted: Prominent button to mark as accepted
                    Button(
                        onClick = { onToggleAccepted(true) },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669)),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "+ MARCAR COMO ACEPTADO / REALIZADO",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Eliminar viaje",
                        tint = Color(0xFF64748B),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun EmptyScannedTripsCard(scannedSubFilter: ScannedSubFilter, lang: String) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF181D27)),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Color(0xFF334155), RoundedCornerShape(16.dp))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                Icons.Default.Radar,
                contentDescription = null,
                tint = Color(0xFF38BDF8),
                modifier = Modifier.size(36.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = when (scannedSubFilter) {
                    ScannedSubFilter.ACCEPTED -> "No hay viajes marcados como aceptados aún"
                    ScannedSubFilter.NOT_ASSIGNED -> "No hay viajes NO ASIGNADOS registrados"
                    else -> "No hay ofertas escaneadas todavía"
                },
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Todas las ofertas de Uber, DiDi y Cabify que detecte el radar se guardarán automáticamente aquí para estadísticas y para que puedas marcarlas como realizadas.",
                color = Color(0xFF94A3B8),
                fontSize = 11.5.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}
