package com.example.ui.components

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.DriverConfig
import com.example.data.model.TripRecord
import com.example.hub.model.OfferState
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Formulario de carga manual integrado al Centro de Gestión.
 *
 * Reutiliza los campos y el cálculo de rentabilidad del formulario de alta de
 * viajes del sistema central y agrega fecha/hora real, estado del viaje, cobro confirmado,
 * observaciones y coordenadas opcionales. El viaje siempre queda marcado como
 * manual y entra al mismo repositorio central que los detectados por el HUB.
 */
@Composable
fun ManualTripDialog(
    config: DriverConfig,
    onDismiss: () -> Unit,
    onSave: (TripRecord) -> Unit
) {
    val context = LocalContext.current
    var platform by remember { mutableStateOf("UBER") }
    var grossFareInput by remember { mutableStateOf("") }
    var distanceInput by remember { mutableStateOf("") }
    var durationInput by remember { mutableStateOf("") }
    var dynamicInput by remember { mutableStateOf("") }
    var collectedInput by remember { mutableStateOf("") }
    var originInput by remember { mutableStateOf("") }
    var destinationInput by remember { mutableStateOf("") }
    var observationsInput by remember { mutableStateOf("") }
    var originLatInput by remember { mutableStateOf("") }
    var originLngInput by remember { mutableStateOf("") }
    var destinationLatInput by remember { mutableStateOf("") }
    var destinationLngInput by remember { mutableStateOf("") }
    var selectedState by remember { mutableStateOf(OfferState.FINALIZADO) }
    var timestamp by remember { mutableStateOf(System.currentTimeMillis()) }

    val dateLabel = remember(timestamp) {
        SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(timestamp))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = null,
                    tint = Color(0xFF00C853),
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    "Agregar viaje manual",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            }
        },
        text = {
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Text(
                        "Quedará identificado como REGISTRO MANUAL y no exige datos que no conozcas.",
                        color = Color(0xFF94A3B8),
                        fontSize = 10.5.sp
                    )
                }

                item {
                    Text("Fecha y hora", color = Color(0xFF94A3B8), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFF0F172A),
                            border = BorderStroke(1.dp, Color(0xFF334155)),
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    val cal = Calendar.getInstance().apply { timeInMillis = timestamp }
                                    DatePickerDialog(
                                        context,
                                        { _, y, m, d ->
                                            cal.set(Calendar.YEAR, y)
                                            cal.set(Calendar.MONTH, m)
                                            cal.set(Calendar.DAY_OF_MONTH, d)
                                            timestamp = cal.timeInMillis
                                        },
                                        cal.get(Calendar.YEAR),
                                        cal.get(Calendar.MONTH),
                                        cal.get(Calendar.DAY_OF_MONTH)
                                    ).show()
                                }
                        ) {
                            Text(
                                dateLabel,
                                color = Color.White,
                                fontSize = 10.5.sp,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFF0F172A),
                            border = BorderStroke(1.dp, Color(0xFF334155)),
                            modifier = Modifier.clickable {
                                val cal = Calendar.getInstance().apply { timeInMillis = timestamp }
                                TimePickerDialog(
                                    context,
                                    { _, h, min ->
                                        cal.set(Calendar.HOUR_OF_DAY, h)
                                        cal.set(Calendar.MINUTE, min)
                                        timestamp = cal.timeInMillis
                                    },
                                    cal.get(Calendar.HOUR_OF_DAY),
                                    cal.get(Calendar.MINUTE),
                                    true
                                ).show()
                            }
                        ) {
                            Text(
                                "Cambiar hora",
                                color = Color(0xFF38BDF8),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }

                item {
                    Text("Estado actual", color = Color(0xFF94A3B8), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            OfferState.ACTIVO,
                            OfferState.EN_CURSO,
                            OfferState.FINALIZADO,
                            OfferState.RECHAZADA,
                            OfferState.EXPIRADA,
                            OfferState.CANCELADA,
                            OfferState.NO_ASIGNADA
                        ).forEach { state ->
                            val selected = selectedState == state
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (selected) Color(0xFF00C853) else Color(0xFF0F172A),
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) Color(0xFF00E676) else Color(0xFF334155)
                                ),
                                modifier = Modifier.clickable { selectedState = state }
                            ) {
                                Text(
                                    text = when (state) {
                                        OfferState.ACTIVO -> "ASIGNADO"
                                        OfferState.EN_CURSO -> "En curso"
                                        OfferState.FINALIZADO -> "Finalizado"
                                        OfferState.RECHAZADA -> "Rechazado"
                                        OfferState.EXPIRADA -> "Expirado"
                                        OfferState.NO_ASIGNADA -> "NO ASIGNADO"
                                        else -> "Cancelado"
                                    },
                                    color = if (selected) Color.Black else Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }
                    if (selectedState != OfferState.FINALIZADO) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            "No se contará como viaje realizado hasta que lo finalices.",
                            color = Color(0xFFF59E0B),
                            fontSize = 10.sp
                        )
                    }
                }

                item {
                    Text("Plataforma", color = Color(0xFF94A3B8), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("UBER", "DIDI", "CABIFY", "INDRIVE", "PARTICULAR").forEach { p ->
                            val isSel = platform == p
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isSel) Color(0xFF00C853) else Color(0xFF0F172A),
                                border = BorderStroke(
                                    1.dp,
                                    if (isSel) Color(0xFF00E676) else Color(0xFF334155)
                                ),
                                modifier = Modifier.clickable { platform = p }
                            ) {
                                Text(
                                    text = p,
                                    color = if (isSel) Color.Black else Color.White,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }

                item {
                    OutlinedTextField(
                        value = grossFareInput,
                        onValueChange = { grossFareInput = it.filter { ch -> ch.isDigit() || ch == '.' } },
                        label = { Text("Importe ofrecido / bruto (${config.currencySymbol})") },
                        placeholder = { Text("Opcional si no lo conocés") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = fieldColors()
                    )
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = distanceInput,
                            onValueChange = { distanceInput = it.filter { ch -> ch.isDigit() || ch == '.' } },
                            label = { Text("Distancia (${config.distanceUnit})") },
                            placeholder = { Text("Opcional") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            colors = fieldColors()
                        )
                        OutlinedTextField(
                            value = durationInput,
                            onValueChange = { durationInput = it.filter { ch -> ch.isDigit() || ch == '.' } },
                            label = { Text("Minutos") },
                            placeholder = { Text("Opcional") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            colors = fieldColors()
                        )
                    }
                }

                item {
                    OutlinedTextField(
                        value = dynamicInput,
                        onValueChange = { dynamicInput = it.filter { ch -> ch.isDigit() || ch == '.' } },
                        label = { Text("Bono o dinámica (${config.currencySymbol})") },
                        placeholder = { Text("0") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = fieldColors()
                    )
                }

                if (selectedState == OfferState.FINALIZADO) {
                    item {
                        OutlinedTextField(
                            value = collectedInput,
                            onValueChange = { collectedInput = it.filter { ch -> ch.isDigit() || ch == '.' } },
                            label = { Text("Importe realmente cobrado (${config.currencySymbol})") },
                            placeholder = { Text("Vacío = pendiente de confirmar") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            colors = fieldColors()
                        )
                    }
                }

                item {
                    OutlinedTextField(
                        value = originInput,
                        onValueChange = { originInput = it },
                        label = { Text("Origen (opcional)") },
                        placeholder = { Text("Ej: Centro / Aeropuerto") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = fieldColors()
                    )
                }

                item {
                    OutlinedTextField(
                        value = destinationInput,
                        onValueChange = { destinationInput = it },
                        label = { Text("Destino (opcional)") },
                        placeholder = { Text("Ej: Palermo / Recoleta") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = fieldColors()
                    )
                }

                item {
                    Text(
                        "Coordenadas (opcionales, solo si las conocés)",
                        color = Color(0xFF94A3B8),
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = originLatInput,
                            onValueChange = { originLatInput = it.filter { ch -> ch.isDigit() || ch == '.' || ch == '-' } },
                            label = { Text("Lat. origen") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            colors = fieldColors()
                        )
                        OutlinedTextField(
                            value = originLngInput,
                            onValueChange = { originLngInput = it.filter { ch -> ch.isDigit() || ch == '.' || ch == '-' } },
                            label = { Text("Lng. origen") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            colors = fieldColors()
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = destinationLatInput,
                            onValueChange = { destinationLatInput = it.filter { ch -> ch.isDigit() || ch == '.' || ch == '-' } },
                            label = { Text("Lat. destino") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            colors = fieldColors()
                        )
                        OutlinedTextField(
                            value = destinationLngInput,
                            onValueChange = { destinationLngInput = it.filter { ch -> ch.isDigit() || ch == '.' || ch == '-' } },
                            label = { Text("Lng. destino") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            colors = fieldColors()
                        )
                    }
                }

                item {
                    OutlinedTextField(
                        value = observationsInput,
                        onValueChange = { observationsInput = it },
                        label = { Text("Observaciones (opcional)") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = fieldColors()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val gross = grossFareInput.toDoubleOrNull() ?: 0.0
                    val dist = distanceInput.toDoubleOrNull() ?: 0.0
                    val dur = durationInput.toDoubleOrNull() ?: 0.0
                    val dyn = dynamicInput.toDoubleOrNull() ?: 0.0
                    val collected = collectedInput.toDoubleOrNull()

                    val calc = com.example.domain.ProfitCalculator.calculate(
                        grossFare = gross,
                        distanceKm = dist,
                        durationMinutes = dur,
                        dynamicBonus = dyn,
                        config = config,
                        platform = platform
                    )

                    val newRecord = calc.copy(
                        timestamp = timestamp,
                        wasAccepted = selectedState.countsAsAccepted(),
                        origin = originInput.trim(),
                        destination = destinationInput.trim(),
                        state = selectedState.name,
                        offerState = selectedState.name,
                        isManual = true,
                        manualSource = "MANUAL",
                        captureMethod = "MANUAL",
                        observations = observationsInput.trim(),
                        actualCollectedFare = if (selectedState == OfferState.FINALIZADO) collected else null,
                        fareDifference = if (selectedState == OfferState.FINALIZADO && collected != null) {
                            collected - gross
                        } else null,
                        originLat = originLatInput.toDoubleOrNull() ?: 0.0,
                        originLng = originLngInput.toDoubleOrNull() ?: 0.0,
                        destinationLat = destinationLatInput.toDoubleOrNull() ?: 0.0,
                        destinationLng = destinationLngInput.toDoubleOrNull() ?: 0.0,
                        routeRecorded = originLatInput.isNotBlank() && destinationLatInput.isNotBlank()
                    )
                    onSave(newRecord)
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B))
            ) {
                Text("Guardar viaje", color = Color.Black, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar", color = Color(0xFF94A3B8))
            }
        },
        containerColor = Color(0xFF1E293B)
    )
}

@Composable
private fun fieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = Color(0xFF0F172A),
    unfocusedContainerColor = Color(0xFF0F172A),
    focusedTextColor = Color.White,
    unfocusedTextColor = Color.White
)
