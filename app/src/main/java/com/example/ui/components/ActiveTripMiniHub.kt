package com.example.ui.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.TripRecord
import com.example.domain.CurrencyFormatter
import com.example.hub.model.OfferState
import com.example.ui.viewmodel.AppViewModel
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Mini HUB de viaje activo.
 *
 * Muestra los viajes activos confirmados (ACEPTADA / ASIGNADA / EN_VIAJE), con
 * selector cuando hay más de uno, acceso directo a confirmar asignación, iniciar,
 * finalizar, marcar como NO ASIGNADO o corregir estado.
 */
@Composable
fun ActiveTripMiniHub(
    viewModel: AppViewModel,
    trip: TripRecord,
    activeTrips: List<TripRecord> = listOf(trip),
    activeCount: Int = activeTrips.size,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val config by viewModel.config.collectAsState()

    val resolvedTrips = remember(activeTrips, trip) {
        if (activeTrips.isNotEmpty()) activeTrips else listOf(trip)
    }
    var selectedTripId by rememberSaveable { mutableLongStateOf(trip.id) }
    val selectedTrip = remember(resolvedTrips, selectedTripId) {
        resolvedTrips.firstOrNull { it.id == selectedTripId } ?: resolvedTrips.first()
    }
    LaunchedEffect(resolvedTrips, selectedTripId) {
        if (resolvedTrips.none { it.id == selectedTripId }) {
            selectedTripId = resolvedTrips.first().id
        }
    }

    var now by remember(selectedTrip.id) { mutableLongStateOf(System.currentTimeMillis()) }
    var showFinish by remember(selectedTrip.id) { mutableStateOf(false) }
    var showCancel by remember(selectedTrip.id) { mutableStateOf(false) }
    var showCorrectState by remember(selectedTrip.id) { mutableStateOf(false) }

    LaunchedEffect(selectedTrip.id) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000L)
        }
    }

    val canonicalState = OfferState.normalize(selectedTrip.state, OfferState.ACTIVO)
    val state = canonicalState.name
    val startAt = when {
        canonicalState == OfferState.ACTIVO && selectedTrip.assignedAt > 0 -> selectedTrip.assignedAt
        selectedTrip.stateUpdatedAt > 0 -> selectedTrip.stateUpdatedAt
        else -> selectedTrip.timestamp
    }
    val elapsed = ((now - startAt) / 1_000L).coerceAtLeast(0L)
    val elapsedText = "%02d:%02d".format(elapsed / 60, elapsed % 60)
    val timeFormatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val tripHour = remember(selectedTrip.id, selectedTrip.timestamp) {
        timeFormatter.format(Date(selectedTrip.timestamp))
    }
    val updatedHour = remember(selectedTrip.id, selectedTrip.stateUpdatedAt, selectedTrip.timestamp) {
        timeFormatter.format(Date(if (selectedTrip.stateUpdatedAt > 0) selectedTrip.stateUpdatedAt else selectedTrip.timestamp))
    }

    val accent = when (canonicalState) {
        OfferState.EN_CURSO -> Color(0xFF00E676)
        OfferState.ACTIVO -> Color(0xFF38BDF8)
        else -> Color(0xFFFBBF24)
    }
    val totalActive = maxOf(activeCount, resolvedTrips.size)

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFF0B1F16),
        border = BorderStroke(1.5.dp, accent),
        modifier = modifier
            .fillMaxWidth()
            .testTag("active_trip_mini_hub")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .background(accent, CircleShape)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    val headerPrefix = if (canonicalState == OfferState.EN_CURSO) "VIAJE EN CURSO" else "VIAJE ASIGNADO"
                    Text(
                        text = if (totalActive > 1) "$headerPrefix · $totalActive ACTIVOS" else headerPrefix,
                        color = accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = labelForState(state),
                    color = accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            if (resolvedTrips.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    resolvedTrips.forEach { item ->
                        val isSelected = item.id == selectedTrip.id
                        val itemHour = timeFormatter.format(Date(item.timestamp))
                        val itemPlatform = item.platform.uppercase(Locale.ROOT).ifBlank { "VIAJE" }
                        val itemColor = when (OfferState.normalizeOrNull(item.state)) {
                            OfferState.EN_CURSO -> Color(0xFF00E676)
                            OfferState.ACTIVO -> Color(0xFF38BDF8)
                            else -> Color(0xFF22D3EE)
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) itemColor.copy(alpha = 0.2f) else Color(0xFF0F172A),
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) itemColor else Color(0xFF334155)
                            ),
                            modifier = Modifier
                                .heightIn(min = 38.dp)
                                .clickable { selectedTripId = item.id }
                                .testTag("mini_hub_selector_${item.id}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "$itemPlatform · $itemHour",
                                    color = if (isSelected) Color.White else Color(0xFFCBD5E1),
                                    fontSize = 10.5.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                )
                                Text(
                                    text = labelForState(item.state),
                                    color = itemColor,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "🚗 ${selectedTrip.platform.uppercase(Locale.ROOT)} · $tripHour" +
                            if (selectedTrip.isManual) " · MANUAL" else "",
                        color = Color.White,
                        fontSize = 16.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (selectedTrip.origin.isNotBlank() || selectedTrip.destination.isNotBlank()) {
                        Text(
                            text = listOf(selectedTrip.origin, selectedTrip.destination)
                                .filter { it.isNotBlank() }
                                .joinToString("  →  "),
                            color = Color(0xFFCBD5E1),
                            fontSize = 11.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = CurrencyFormatter.format(selectedTrip.grossFare, config),
                        color = Color.White,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Act. $updatedHour · $elapsedText",
                        color = Color(0xFF94A3B8),
                        fontSize = 10.sp
                    )
                }
            }

            if (selectedTrip.actualCollectedFare != null) {
                Text(
                    text = "Cobrado: ${CurrencyFormatter.format(selectedTrip.actualCollectedFare, config)}",
                    color = Color(0xFF38BDF8),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (canonicalState == OfferState.ACTIVO) {
                    Button(
                        onClick = {
                            viewModel.transitionTrip(
                                trip = selectedTrip,
                                toState = OfferState.EN_CURSO.name,
                                note = "Viaje iniciado desde Mini HUB"
                            ) { result ->
                                result.onSuccess {
                                    Toast.makeText(context, "Viaje iniciado", Toast.LENGTH_SHORT).show()
                                }.onFailure {
                                    Toast.makeText(context, it.message ?: "No se pudo iniciar", Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1D4ED8)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("mini_hub_start_trip")
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "INICIAR VIAJE",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Button(
                    onClick = { showFinish = true },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00C853)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1.25f)
                        .height(50.dp)
                        .testTag("mini_hub_finish_trip")
                ) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color.Black)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "FINALIZAR VIAJE",
                        color = Color.Black,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Acciones operativas directas: confirmar asignación, marcar NO ASIGNADO, corregir estado o cancelar.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (canonicalState == OfferState.ACTIVO || canonicalState == OfferState.EN_CURSO) {
                    MiniHubActionChip(
                        label = "NO ASIGNADO",
                        color = Color(0xFFF97316),
                        tag = "mini_hub_not_assigned"
                    ) {
                        viewModel.transitionTrip(
                            trip = selectedTrip,
                            toState = OfferState.NO_ASIGNADA.name,
                            note = "Marcado NO ASIGNADO desde Mini HUB"
                        ) { result ->
                            result.onSuccess {
                                Toast.makeText(context, "Marcado como NO ASIGNADO", Toast.LENGTH_SHORT).show()
                            }.onFailure {
                                Toast.makeText(context, it.message ?: "No se pudo actualizar", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }

                MiniHubActionChip(
                    label = "Corregir estado",
                    color = Color(0xFF38BDF8),
                    tag = "mini_hub_correct_state"
                ) {
                    showCorrectState = true
                }

                MiniHubActionChip(
                    label = "Cancelar",
                    color = Color(0xFFEF4444),
                    tag = "mini_hub_cancel_trip"
                ) {
                    showCancel = true
                }
            }
        }
    }

    if (showFinish) {
        FinishTripDialog(
            trip = selectedTrip,
            config = config,
            onDismiss = { showFinish = false },
            onConfirm = { collected, distance, duration, observations ->
                showFinish = false
                viewModel.finishTrip(
                    trip = selectedTrip,
                    collectedFare = collected,
                    distanceKm = distance,
                    durationMinutes = duration,
                    observations = observations
                ) { result ->
                    result.onSuccess {
                        Toast.makeText(context, "Viaje finalizado", Toast.LENGTH_SHORT).show()
                    }.onFailure {
                        Toast.makeText(context, it.message ?: "No se pudo finalizar", Toast.LENGTH_LONG).show()
                    }
                }
            }
        )
    }

    if (showCorrectState) {
        AlertDialog(
            onDismissRequest = { showCorrectState = false },
            title = { Text("Corregir estado", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "${selectedTrip.platform} · $tripHour · Actual: ${labelForState(state)}. Se conserva el historial completo.",
                        color = Color(0xFF94A3B8),
                        fontSize = 11.sp
                    )
                    OfferState.values()
                        .filter { it.name != state }
                        .forEach { target ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color(0xFF0F172A),
                                border = BorderStroke(1.dp, Color(0xFF334155)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 42.dp)
                                    .clickable {
                                        showCorrectState = false
                                        viewModel.transitionTrip(
                                            trip = selectedTrip,
                                            toState = target.name,
                                            note = "Corrección desde Mini HUB",
                                            allowCorrection = true
                                        ) { result ->
                                            result.onSuccess {
                                                Toast.makeText(
                                                    context,
                                                    "Estado corregido a ${labelForState(target.name)}",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }.onFailure {
                                                Toast.makeText(
                                                    context,
                                                    it.message ?: "No se pudo corregir",
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            }
                                        }
                                    }
                                    .testTag("mini_hub_correct_to_${target.name}")
                            ) {
                                Text(
                                    text = labelForState(target.name),
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                )
                            }
                        }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCorrectState = false }) {
                    Text("Cerrar", color = Color(0xFF94A3B8))
                }
            },
            containerColor = Color(0xFF1E293B)
        )
    }

    if (showCancel) {
        AlertDialog(
            onDismissRequest = { showCancel = false },
            title = { Text("Cancelar viaje", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Se guardará como CANCELADA (${selectedTrip.platform} · $tripHour). No contará como realizado.",
                    color = Color(0xFF94A3B8),
                    fontSize = 12.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showCancel = false
                        viewModel.transitionTrip(
                            trip = selectedTrip,
                            toState = OfferState.CANCELADA.name,
                            note = "Cancelado desde Mini HUB",
                            allowCorrection = true
                        ) { result ->
                            result.onSuccess {
                                Toast.makeText(context, "Viaje cancelado", Toast.LENGTH_SHORT).show()
                            }.onFailure {
                                Toast.makeText(context, it.message ?: "No se pudo cancelar", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) { Text("Sí, cancelar", color = Color.White, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showCancel = false }) {
                    Text("Volver", color = Color(0xFF94A3B8))
                }
            },
            containerColor = Color(0xFF1E293B)
        )
    }
}

@Composable
private fun MiniHubActionChip(
    label: String,
    color: Color,
    tag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.65f)),
        modifier = Modifier
            .heightIn(min = 38.dp)
            .clickable { onClick() }
            .testTag(tag)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
        ) {
            Text(
                text = label,
                color = color,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun FinishTripDialog(
    trip: TripRecord,
    config: com.example.data.model.DriverConfig,
    onDismiss: () -> Unit,
    onConfirm: (Double?, Double?, Double?, String?) -> Unit
) {
    var collected by remember(trip.id) {
        mutableStateOf(trip.actualCollectedFare?.toString() ?: "")
    }
    var distance by remember(trip.id) {
        mutableStateOf(trip.distanceKm.takeIf { it > 0.0 }?.toString() ?: "")
    }
    var duration by remember(trip.id) {
        mutableStateOf(trip.durationMinutes.takeIf { it > 0.0 }?.toString() ?: "")
    }
    var observations by remember(trip.id) { mutableStateOf("") }

    fun number(raw: String): Double? = raw.trim().replace(',', '.').toDoubleOrNull()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Terminar viaje", color = Color.White, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Ofrecido: ${CurrencyFormatter.format(trip.grossFare, config)}",
                    color = Color(0xFFCBD5E1),
                    fontSize = 12.sp
                )
                Text(
                    "Solo se cuentan como realizados los viajes finalizados. Los datos de abajo son opcionales.",
                    color = Color(0xFF94A3B8),
                    fontSize = 11.sp
                )
                OutlinedTextField(
                    value = collected,
                    onValueChange = { collected = it.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' } },
                    label = { Text("Importe cobrado (${config.currencySymbol})") },
                    placeholder = { Text("Vacío = completar después") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = distance,
                        onValueChange = { distance = it.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' } },
                        label = { Text("Km") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = duration,
                        onValueChange = { duration = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Minutos") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = observations,
                    onValueChange = { observations = it },
                    label = { Text("Observaciones (opcional)") },
                    singleLine = false,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(
                        number(collected),
                        number(distance),
                        number(duration),
                        observations.trim().ifBlank { null }
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00C853))
            ) { Text("Finalizar viaje", color = Color.Black, fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar", color = Color(0xFF94A3B8))
            }
        },
        containerColor = Color(0xFF1E293B)
    )
}

internal fun labelForState(state: String): String = when (state.uppercase(Locale.ROOT)) {
    "DETECTADA", "MOSTRADA", "PENDIENTE_CONFIRMACION" -> "DETECTADA"
    "ACTIVO", "ACTIVA", "ACEPTADA", "ASIGNADA" -> "ASIGNADO"
    "EN_CURSO", "EN_VIAJE" -> "EN CURSO"
    "FINALIZADO", "FINALIZADA" -> "FINALIZADO"
    "CANCELADA", "CANCELADO" -> "CANCELADA"
    "NO_ASIGNADA", "NO_ASIGNADO" -> "NO ASIGNADO"
    "RECHAZADA" -> "RECHAZADA"
    "EXPIRADA", "NO_TOMADA", "DESAPARECIDA", "PERDIDA" -> "EXPIRADA"
    else -> state
}
