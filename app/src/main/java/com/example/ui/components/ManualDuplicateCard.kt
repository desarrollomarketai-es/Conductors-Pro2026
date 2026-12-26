package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.DriverConfig
import com.example.data.model.TripRecord
import com.example.domain.CurrencyFormatter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Tarjeta comparativa para resolver un registro manual vinculado por posible
 * coincidencia (`matchedTripId > 0`) con un viaje detectado automáticamente.
 */
@Composable
fun ManualDuplicateReviewCard(
    manualTrip: TripRecord,
    matchedTrip: TripRecord?,
    config: DriverConfig,
    stateLabel: (String) -> String,
    onConfirmDistinct: () -> Unit,
    onDiscardManual: () -> Unit,
    onInspectManual: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showDiscardConfirm by remember(manualTrip.id) { mutableStateOf(false) }
    val fmt = remember { SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()) }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1F160A)),
        border = BorderStroke(1.2.dp, Color(0xFFF59E0B)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("manual_duplicate_card_${manualTrip.id}")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = "Posible duplicado manual",
                        tint = Color(0xFFF59E0B),
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "POSIBLE DUPLICADO MANUAL",
                        color = Color(0xFFFCD34D),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Black
                    )
                }
                TextButton(onClick = onInspectManual) {
                    Text("Ver ficha", color = Color(0xFF38BDF8), fontSize = 10.5.sp)
                }
            }

            Text(
                text = "Este viaje manual coincide en plataforma, horario y tarifa con una detección automática. Mientras no confirmes, no se suma en Estadísticas para evitar doble conteo.",
                color = Color(0xFFCBD5E1),
                fontSize = 10.5.sp
            )

            // Comparativa: Manual vs Automático
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF0F172A), RoundedCornerShape(10.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DuplicateSideRow(
                    badge = "MANUAL #${manualTrip.id}",
                    badgeColor = Color(0xFF38BDF8),
                    platform = manualTrip.platform,
                    timeText = fmt.format(Date(manualTrip.timestamp)),
                    fareText = CurrencyFormatter.format(
                        manualTrip.actualCollectedFare ?: manualTrip.grossFare,
                        config
                    ),
                    stateText = stateLabel(manualTrip.state),
                    routeText = listOf(manualTrip.origin, manualTrip.destination)
                        .filter { it.isNotBlank() }
                        .joinToString(" → ")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.CompareArrows,
                        contentDescription = null,
                        tint = Color(0xFFF59E0B),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Posible coincidencia",
                        color = Color(0xFFF59E0B),
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                if (matchedTrip != null) {
                    DuplicateSideRow(
                        badge = "AUTOMÁTICO #${matchedTrip.id}",
                        badgeColor = Color(0xFF00E676),
                        platform = matchedTrip.platform,
                        timeText = fmt.format(Date(matchedTrip.timestamp)),
                        fareText = CurrencyFormatter.format(
                            matchedTrip.actualCollectedFare ?: matchedTrip.grossFare,
                            config
                        ),
                        stateText = stateLabel(matchedTrip.state),
                        routeText = listOf(matchedTrip.origin, matchedTrip.destination)
                            .filter { it.isNotBlank() }
                            .joinToString(" → ")
                    )
                } else {
                    Text(
                        text = "AUTOMÁTICO #${manualTrip.matchedTripId} (el registro original ya no está en el historial)",
                        color = Color(0xFF94A3B8),
                        fontSize = 10.sp
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onConfirmDistinct,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00C853)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .testTag("confirm_distinct_trip_${manualTrip.id}")
                ) {
                    Text(
                        text = "Son viajes distintos",
                        color = Color.Black,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = { showDiscardConfirm = true },
                    border = BorderStroke(1.dp, Color(0xFFEF4444)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .testTag("discard_manual_duplicate_${manualTrip.id}")
                ) {
                    Text(
                        text = "Descartar manual",
                        color = Color(0xFFEF4444),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }

    if (showDiscardConfirm) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirm = false },
            title = {
                Text(
                    "Descartar registro manual",
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    "Se eliminará el registro manual #${manualTrip.id} y se conservará intacto el viaje automático #${manualTrip.matchedTripId} con constancia en su historial.",
                    color = Color(0xFFCBD5E1),
                    fontSize = 12.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDiscardConfirm = false
                        onDiscardManual()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text("Descartar manual", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardConfirm = false }) {
                    Text("Cancelar", color = Color(0xFF94A3B8))
                }
            },
            containerColor = Color(0xFF1E293B)
        )
    }
}

@Composable
private fun DuplicateSideRow(
    badge: String,
    badgeColor: Color,
    platform: String,
    timeText: String,
    fareText: String,
    stateText: String,
    routeText: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = badgeColor.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.6f))
                ) {
                    Text(
                        text = badge,
                        color = badgeColor,
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
                Text(
                    text = "$platform · $timeText",
                    color = Color.White,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Text(
                text = fareText,
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Black
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = routeText.ifBlank { "Sin origen/destino registrado" },
                color = Color(0xFF94A3B8),
                fontSize = 9.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stateText,
                color = badgeColor,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
