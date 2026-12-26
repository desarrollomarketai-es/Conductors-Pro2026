package com.example.ui.screens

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Propane
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.DriverDocument
import com.example.data.model.MaintenanceLog
import com.example.ui.viewmodel.AppViewModel
import com.example.domain.CurrencyFormatter
import com.example.domain.analytics.ExpenseBucket
import com.example.domain.analytics.VehicleCostSummaryCalculator
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

@Composable
fun MaintenanceDocsScreen(viewModel: AppViewModel) {
    val context = LocalContext.current
    var selectedTab by remember { mutableStateOf(0) }
    val maintenanceLogs by viewModel.maintenanceLogs.collectAsState()
    val documents by viewModel.documents.collectAsState()
    val config by viewModel.config.collectAsState()
    val vehicleAlerts by viewModel.vehicleAlerts.collectAsState()

    var showOdometerDialog by remember { mutableStateOf(false) }
    var showAddMaintenanceDialog by remember { mutableStateOf(false) }
    var editingMaintenance by remember { mutableStateOf<MaintenanceLog?>(null) }

    var showAddDocumentDialog by remember { mutableStateOf(false) }
    var editingDocument by remember { mutableStateOf<DriverDocument?>(null) }

    val expenseTotals = remember(maintenanceLogs) {
        var fuel = 0.0
        var operating = 0.0
        var workshop = 0.0
        maintenanceLogs.forEach { log ->
            when (VehicleCostSummaryCalculator.classifyCategory(log.category)) {
                ExpenseBucket.FUEL -> fuel += log.cost
                ExpenseBucket.OPERATING -> operating += log.cost
                ExpenseBucket.MAINTENANCE -> workshop += log.cost
            }
        }
        Triple(fuel, operating, workshop)
    }

    val numberFormatter = remember {
        NumberFormat.getNumberInstance(Locale.getDefault()).apply { maximumFractionDigits = 0 }
    }

    // Calculations for vehicle health
    val overdueMaintenanceCount = remember(maintenanceLogs, config.currentVehicleKm) {
        maintenanceLogs.count { it.nextDueKm > 0 && config.currentVehicleKm >= it.nextDueKm }
    }

    val expiredDocsCount = remember(documents) {
        val nowEpoch = System.currentTimeMillis()
        documents.count { it.expiryDateEpoch < nowEpoch }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. VEHICLE HEALTH & ODOMETER OVERVIEW CARD
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF181D27)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .background(Color(0xFF00C853).copy(alpha = 0.15f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.DirectionsCar, contentDescription = null, tint = Color(0xFF00C853))
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text("ESTADO DEL VEHÍCULO", color = Color(0xFF94A3B8), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                Text("Panel de Taller y VTV", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        // Fuel tag
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFF0F172A),
                            border = BorderStroke(1.dp, Color(0xFF334155))
                        ) {
                            Text(
                                text = when (config.fuelType) {
                                    "GNC" -> "🔥 GNC"
                                    "MIXED_GNC_NAFTA" -> "🔄 Nafta + GNC"
                                    "ELECTRIC" -> "⚡ Eléctrico"
                                    else -> "⛽ Nafta"
                                },
                                color = Color(0xFF00C853),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    // Odometer Box with quick update
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFF0F172A),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Speed, contentDescription = null, tint = Color(0xFF38BDF8), modifier = Modifier.size(24.dp))
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text("Kilometraje Actual:", color = Color(0xFF94A3B8), fontSize = 11.sp)
                                    Text(
                                        "${numberFormatter.format(config.currentVehicleKm.toInt())} KM",
                                        color = Color.White,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            Button(
                                onClick = { showOdometerDialog = true },
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E293B)),
                                modifier = Modifier.height(34.dp)
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = null, tint = Color(0xFF38BDF8), modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Cambiar Km", color = Color(0xFF38BDF8), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    // Quick Health status pills
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HealthSummaryPill(
                            label = if (overdueMaintenanceCount > 0) "$overdueMaintenanceCount Vencido(s)" else "Services al día",
                            isAlert = overdueMaintenanceCount > 0,
                            modifier = Modifier.weight(1f)
                        )
                        HealthSummaryPill(
                            label = if (expiredDocsCount > 0) "$expiredDocsCount Papel vencido" else "VTV / Papeles OK",
                            isAlert = expiredDocsCount > 0,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Accumulated expenses summary (Combustible / Operativos / Taller)
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFF0F172A),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text("Combustible", color = Color(0xFF94A3B8), fontSize = 9.5.sp)
                                Text(CurrencyFormatter.format(expenseTotals.first, config), color = Color(0xFFFCA5A5), fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                            Column {
                                Text("Operativos", color = Color(0xFF94A3B8), fontSize = 9.5.sp)
                                Text(CurrencyFormatter.format(expenseTotals.second, config), color = Color(0xFFF59E0B), fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("Taller", color = Color(0xFF94A3B8), fontSize = 9.5.sp)
                                Text(CurrencyFormatter.format(expenseTotals.third, config), color = Color(0xFF38BDF8), fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    // Active Alerts Banner (Vencimientos / Km próximos / Combustible)
                    if (vehicleAlerts.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFF451A03),
                            border = BorderStroke(1.dp, Color(0xFFF59E0B)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "⚠️ ${vehicleAlerts.size} alerta(s) activa(s)",
                                        color = Color(0xFFFCD34D),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    TextButton(
                                        onClick = {
                                            viewModel.checkAndNotifyVehicleAlerts { count ->
                                                Toast.makeText(
                                                    context,
                                                    "Alertas revisadas ($count activas)",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        }
                                    ) {
                                        Text("Notificar", color = Color(0xFF38BDF8), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                vehicleAlerts.take(3).forEach { alert ->
                                    Text(
                                        "• ${alert.title}: ${alert.detail}",
                                        color = Color(0xFFFDE68A),
                                        fontSize = 10.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. TAB SELECTOR (Taller vs Documentos / VTV)
        item {
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = Color(0xFF181D27),
                contentColor = Color(0xFF00C853)
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Taller y Services (${maintenanceLogs.size})", fontWeight = FontWeight.Bold, fontSize = 13.sp) },
                    icon = { Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(18.dp)) }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("VTV y Papeles (${documents.size})", fontWeight = FontWeight.Bold, fontSize = 13.sp) },
                    icon = { Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(18.dp)) }
                )
            }
        }

        // 3. TAB CONTENT
        if (selectedTab == 0) {
            // --- TAB 0: TALLER & MANTENIMIENTO ---
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("REGISTROS DE MANTENIMIENTO", color = Color(0xFF94A3B8), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Button(
                        onClick = {
                            editingMaintenance = null
                            showAddMaintenanceDialog = true
                        },
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00C853)),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = Color.Black, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Nuevo Service", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }

            // Quick Template presets
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Atajos rápidos para agregar:", color = Color(0xFF64748B), fontSize = 11.sp)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val templates = listOf(
                            Pair("Carga Combustible / GNC", 0.0),
                            Pair("Peajes / Lavado", 0.0),
                            Pair("Aceite y Filtros", 10000.0),
                            Pair("Pastillas de Freno", 30000.0),
                            Pair("Rotación Neumáticos", 10000.0),
                            Pair("Correa Distribución", 60000.0),
                            Pair("Bujías y Cables", 25000.0),
                            Pair("Service Regulador GNC", 20000.0),
                            Pair("Cambio de Batería", 40000.0)
                        )
                        items(templates) { (title, interval) ->
                            val templateCategory = when {
                                title.contains("Combustible") -> "Combustible"
                                title.contains("Peajes") -> "Gasto Operativo"
                                title.contains("Aceite") -> "Aceite y Filtros"
                                title.contains("GNC") -> "GNC"
                                else -> "Mantenimiento / Taller"
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color(0xFF1E293B),
                                border = BorderStroke(1.dp, Color(0xFF334155)),
                                modifier = Modifier.clickable {
                                    editingMaintenance = MaintenanceLog(
                                        title = title,
                                        category = templateCategory,
                                        odometerKm = config.currentVehicleKm,
                                        intervalKm = interval,
                                        nextDueKm = if (interval > 0.0) config.currentVehicleKm + interval else 0.0
                                    )
                                    showAddMaintenanceDialog = true
                                }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = null, tint = Color(0xFF00C853), modifier = Modifier.size(12.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(title, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                    }
                }
            }

            if (maintenanceLogs.isEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF181D27)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Build, contentDescription = null, tint = Color(0xFF64748B), modifier = Modifier.size(36.dp))
                            Text("No tenés services registrados", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text(
                                "Registrá los cambios de aceite, pastillas de freno y neumáticos para que la app te avise cuándo hacer el próximo service según los kilómetros que recorrés.",
                                color = Color(0xFF94A3B8),
                                fontSize = 12.sp,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                items(maintenanceLogs, key = { it.id }) { log ->
                    MaintenanceCard(
                        log = log,
                        currentKm = config.currentVehicleKm,
                        config = config,
                        numberFormatter = numberFormatter,
                        onEdit = {
                            editingMaintenance = log
                            showAddMaintenanceDialog = true
                        },
                        onDelete = {
                            viewModel.deleteMaintenanceLog(log)
                            Toast.makeText(context, "Registro eliminado", Toast.LENGTH_SHORT).show()
                        },
                        onRenew = {
                            val newLog = log.copy(
                                id = 0,
                                timestamp = System.currentTimeMillis(),
                                odometerKm = config.currentVehicleKm,
                                nextDueKm = config.currentVehicleKm + (if (log.intervalKm > 0) log.intervalKm else 10000.0)
                            )
                            viewModel.addMaintenanceLog(newLog)
                            Toast.makeText(context, "Service actualizado a los Km actuales!", Toast.LENGTH_SHORT).show()
                        }
                    )
                }
            }

        } else {
            // --- TAB 1: VTV Y DOCUMENTACIÓN LEGAL ---
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("PAPELES, VTV Y VENCIMIENTOS", color = Color(0xFF94A3B8), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Button(
                        onClick = {
                            editingDocument = null
                            showAddDocumentDialog = true
                        },
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00C853)),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = Color.Black, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Cargar Papel/VTV", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }

            // Quick Suggestion Chips for Docs
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Cargar rápido:", color = Color(0xFF64748B), fontSize = 11.sp)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val docTemplates = listOf(
                            "VTV / RTO",
                            "Oblea GNC",
                            "Seguro Automotor",
                            "Licencia de Conducir",
                            "Patente / Impuesto",
                            "Cédula Verde / Azul"
                        )
                        items(docTemplates) { title ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color(0xFF1E293B),
                                border = BorderStroke(1.dp, Color(0xFF334155)),
                                modifier = Modifier.clickable {
                                    val calendar = Calendar.getInstance().apply { add(Calendar.YEAR, 1) }
                                    editingDocument = DriverDocument(
                                        title = title,
                                        expiryDateEpoch = calendar.timeInMillis
                                    )
                                    showAddDocumentDialog = true
                                }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = null, tint = Color(0xFF00C853), modifier = Modifier.size(12.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(title, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                    }
                }
            }

            if (documents.isEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF181D27)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Description, contentDescription = null, tint = Color(0xFF64748B), modifier = Modifier.size(36.dp))
                            Text("No tenés documentos cargados", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text(
                                "Cargá los vencimientos de la VTV, Oblea de GNC, Seguro y Licencia para que la app te avise con anticipación antes de que venzan.",
                                color = Color(0xFF94A3B8),
                                fontSize = 12.sp,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                items(documents, key = { it.id }) { doc ->
                    DocumentCard(
                        doc = doc,
                        config = config,
                        onEdit = {
                            editingDocument = doc
                            showAddDocumentDialog = true
                        },
                        onDelete = {
                            viewModel.deleteDocument(doc)
                            Toast.makeText(context, "Documento eliminado", Toast.LENGTH_SHORT).show()
                        },
                        onRenewYear = {
                            val newExpiry = Calendar.getInstance().apply {
                                timeInMillis = if (doc.expiryDateEpoch > System.currentTimeMillis()) doc.expiryDateEpoch else System.currentTimeMillis()
                                add(Calendar.YEAR, 1)
                            }.timeInMillis
                            viewModel.updateDocument(doc.copy(expiryDateEpoch = newExpiry))
                            Toast.makeText(context, "${doc.title} renovado por 1 año!", Toast.LENGTH_SHORT).show()
                        }
                    )
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(80.dp))
        }
    }

    // --- DIALOGS ---

    // 1. ODOMETER UPDATE DIALOG
    if (showOdometerDialog) {
        var inputKm by remember { mutableStateOf(config.currentVehicleKm.toInt().toString()) }
        AlertDialog(
            onDismissRequest = { showOdometerDialog = false },
            containerColor = Color(0xFF181D27),
            title = { Text("Actualizar Kilometraje", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Ingresá los kilómetros actuales que marca el tablero de tu auto:", color = Color(0xFF94A3B8), fontSize = 13.sp)
                    OutlinedTextField(
                        value = inputKm,
                        onValueChange = { inputKm = it },
                        label = { Text("Km Odómetro") },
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
                        val km = inputKm.toDoubleOrNull()
                        if (km != null && km >= 0) {
                            viewModel.updateVehicleKm(km)
                            showOdometerDialog = false
                            Toast.makeText(context, "Kilometraje actualizado", Toast.LENGTH_SHORT).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00C853))
                ) {
                    Text("Guardar", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showOdometerDialog = false }) {
                    Text("Cancelar", color = Color(0xFF94A3B8))
                }
            }
        )
    }

    // 2. ADD / EDIT MAINTENANCE & EXPENSE DIALOG
    if (showAddMaintenanceDialog) {
        val isEditing = editingMaintenance?.id != null && editingMaintenance!!.id > 0
        var title by remember(editingMaintenance) { mutableStateOf(editingMaintenance?.title ?: "") }
        var category by remember(editingMaintenance) { mutableStateOf(editingMaintenance?.category ?: "Mantenimiento / Taller") }
        var cost by remember(editingMaintenance) { mutableStateOf(if ((editingMaintenance?.cost ?: 0.0) > 0) editingMaintenance!!.cost.toInt().toString() else "") }
        var odometer by remember(editingMaintenance) { mutableStateOf(editingMaintenance?.odometerKm?.toInt()?.toString() ?: config.currentVehicleKm.toInt().toString()) }
        var interval by remember(editingMaintenance) {
            mutableStateOf(
                editingMaintenance?.intervalKm?.toInt()?.toString()
                    ?: if (VehicleCostSummaryCalculator.classifyCategory(category) == ExpenseBucket.MAINTENANCE) "10000" else "0"
            )
        }
        var notes by remember(editingMaintenance) { mutableStateOf(editingMaintenance?.notes ?: "") }

        AlertDialog(
            onDismissRequest = { showAddMaintenanceDialog = false },
            containerColor = Color(0xFF181D27),
            title = {
                Text(
                    if (isEditing) "Editar Registro del Vehículo" else "Registrar Gasto o Mantenimiento",
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        Text("Categoría:", color = Color(0xFF94A3B8), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(4.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(listOf("Mantenimiento / Taller", "Combustible", "Gasto Operativo")) { catOption ->
                                val isSel = VehicleCostSummaryCalculator.classifyCategory(category) ==
                                    VehicleCostSummaryCalculator.classifyCategory(catOption)
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (isSel) Color(0xFF00C853) else Color(0xFF0F172A),
                                    border = BorderStroke(1.dp, if (isSel) Color(0xFF00E676) else Color(0xFF334155)),
                                    modifier = Modifier.clickable {
                                        category = catOption
                                        if (catOption != "Mantenimiento / Taller") {
                                            interval = "0"
                                        } else if (interval == "0") {
                                            interval = "10000"
                                        }
                                    }
                                ) {
                                    Text(
                                        text = catOption,
                                        color = if (isSel) Color.Black else Color.White,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }

                    item {
                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = it },
                            label = { Text("Concepto / Trabajo o gasto") },
                            placeholder = { Text("ej. Carga Nafta, Peaje, Aceite + Filtros") },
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

                    item {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = cost,
                                onValueChange = { cost = it },
                                label = { Text("Costo (${config.currencySymbol})") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = Color(0xFF0F172A),
                                    unfocusedContainerColor = Color(0xFF0F172A),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White
                                )
                            )

                            OutlinedTextField(
                                value = odometer,
                                onValueChange = { odometer = it },
                                label = { Text("Km Odómetro") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = Color(0xFF0F172A),
                                    unfocusedContainerColor = Color(0xFF0F172A),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White
                                )
                            )
                        }
                    }

                    if (VehicleCostSummaryCalculator.classifyCategory(category) == ExpenseBucket.MAINTENANCE) {
                        item {
                            OutlinedTextField(
                                value = interval,
                                onValueChange = { interval = it },
                                label = { Text("Repetir cada cuántos Km (0 = único)") },
                                placeholder = { Text("ej. 10000 km") },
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
                    }

                    item {
                        OutlinedTextField(
                            value = notes,
                            onValueChange = { notes = it },
                            label = { Text("Notas / Marca / Estación (opcional)") },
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
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (title.isNotBlank()) {
                            val c = cost.toDoubleOrNull() ?: 0.0
                            val odo = odometer.toDoubleOrNull() ?: config.currentVehicleKm
                            val bucket = VehicleCostSummaryCalculator.classifyCategory(category)
                            val interv = if (bucket == ExpenseBucket.MAINTENANCE) (interval.toDoubleOrNull() ?: 0.0) else 0.0
                            val next = if (interv > 0.0) odo + interv else 0.0

                            if (isEditing) {
                                viewModel.updateMaintenanceLog(
                                    editingMaintenance!!.copy(
                                        title = title,
                                        category = category,
                                        cost = c,
                                        odometerKm = odo,
                                        intervalKm = interv,
                                        nextDueKm = next,
                                        notes = notes
                                    )
                                )
                                Toast.makeText(context, "Registro actualizado", Toast.LENGTH_SHORT).show()
                            } else {
                                val isFuelRefill = bucket == ExpenseBucket.FUEL
                                viewModel.logVehicleExpense(
                                    title = title,
                                    category = category,
                                    amount = c,
                                    odometerKm = odo,
                                    nextDueKm = next,
                                    intervalKm = interv,
                                    notes = notes,
                                    isFuelRefill = isFuelRefill
                                )
                                val msg = if (isFuelRefill) {
                                    "Carga de combustible guardada y recordatorio reiniciado"
                                } else {
                                    "Registro guardado"
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                            showAddMaintenanceDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00C853))
                ) {
                    Text("Guardar", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddMaintenanceDialog = false }) {
                    Text("Cancelar", color = Color(0xFF94A3B8))
                }
            }
        )
    }

    // 3. ADD / EDIT DOCUMENT & VTV DIALOG
    if (showAddDocumentDialog) {
        val isEditing = editingDocument?.id != null && editingDocument!!.id > 0
        var docTitle by remember(editingDocument) { mutableStateOf(editingDocument?.title ?: "VTV / RTO") }
        var policyNumber by remember(editingDocument) { mutableStateOf(editingDocument?.policyNumber ?: "") }
        var docCost by remember(editingDocument) { mutableStateOf(if ((editingDocument?.cost ?: 0.0) > 0) editingDocument!!.cost.toInt().toString() else "") }
        var docNotes by remember(editingDocument) { mutableStateOf(editingDocument?.notes ?: "") }

        // Date breakdown (Day, Month, Year)
        val initialCal = remember(editingDocument) {
            Calendar.getInstance().apply {
                if (editingDocument != null) timeInMillis = editingDocument!!.expiryDateEpoch
                else add(Calendar.YEAR, 1)
            }
        }
        var day by remember(editingDocument) { mutableStateOf(initialCal.get(Calendar.DAY_OF_MONTH).toString()) }
        var month by remember(editingDocument) { mutableStateOf((initialCal.get(Calendar.MONTH) + 1).toString()) }
        var year by remember(editingDocument) { mutableStateOf(initialCal.get(Calendar.YEAR).toString()) }

        AlertDialog(
            onDismissRequest = { showAddDocumentDialog = false },
            containerColor = Color(0xFF181D27),
            title = {
                Text(
                    if (isEditing) "Editar Documento / VTV" else "Cargar Documento / VTV",
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        OutlinedTextField(
                            value = docTitle,
                            onValueChange = { docTitle = it },
                            label = { Text("Tipo de Documentación") },
                            placeholder = { Text("ej. VTV, Oblea GNC, Seguro...") },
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

                    item {
                        Text("Fecha de Vencimiento (Día / Mes / Año):", color = Color(0xFF94A3B8), fontSize = 12.sp)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = day,
                                onValueChange = { if (it.length <= 2) day = it },
                                label = { Text("Día") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = Color(0xFF0F172A),
                                    unfocusedContainerColor = Color(0xFF0F172A),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White
                                )
                            )
                            OutlinedTextField(
                                value = month,
                                onValueChange = { if (it.length <= 2) month = it },
                                label = { Text("Mes") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = Color(0xFF0F172A),
                                    unfocusedContainerColor = Color(0xFF0F172A),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White
                                )
                            )
                            OutlinedTextField(
                                value = year,
                                onValueChange = { if (it.length <= 4) year = it },
                                label = { Text("Año") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1.4f),
                                shape = RoundedCornerShape(10.dp),
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = Color(0xFF0F172A),
                                    unfocusedContainerColor = Color(0xFF0F172A),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White
                                )
                            )
                        }
                    }

                    item {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = policyNumber,
                                onValueChange = { policyNumber = it },
                                label = { Text("N° Póliza / Oblea") },
                                modifier = Modifier.weight(1.2f),
                                shape = RoundedCornerShape(10.dp),
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = Color(0xFF0F172A),
                                    unfocusedContainerColor = Color(0xFF0F172A),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White
                                )
                            )

                            OutlinedTextField(
                                value = docCost,
                                onValueChange = { docCost = it },
                                label = { Text("Costo ($)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = Color(0xFF0F172A),
                                    unfocusedContainerColor = Color(0xFF0F172A),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White
                                )
                            )
                        }
                    }

                    item {
                        OutlinedTextField(
                            value = docNotes,
                            onValueChange = { docNotes = it },
                            label = { Text("Compañía / Notas (opcional)") },
                            placeholder = { Text("ej. La Caja Seguros, Taller VTV Munro...") },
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
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (docTitle.isNotBlank()) {
                            val d = day.toIntOrNull() ?: 1
                            val m = (month.toIntOrNull() ?: 1) - 1
                            val y = year.toIntOrNull() ?: 2026
                            val cal = Calendar.getInstance().apply {
                                set(y, m, d, 12, 0, 0)
                            }
                            val c = docCost.toDoubleOrNull() ?: 0.0

                            if (isEditing) {
                                viewModel.updateDocument(
                                    editingDocument!!.copy(
                                        title = docTitle,
                                        expiryDateEpoch = cal.timeInMillis,
                                        policyNumber = policyNumber,
                                        cost = c,
                                        notes = docNotes
                                    )
                                )
                                Toast.makeText(context, "Documento actualizado", Toast.LENGTH_SHORT).show()
                            } else {
                                viewModel.addDocument(
                                    DriverDocument(
                                        title = docTitle,
                                        expiryDateEpoch = cal.timeInMillis,
                                        policyNumber = policyNumber,
                                        cost = c,
                                        notes = docNotes
                                    )
                                )
                                Toast.makeText(context, "Documento guardado", Toast.LENGTH_SHORT).show()
                            }
                            showAddDocumentDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00C853))
                ) {
                    Text("Guardar", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDocumentDialog = false }) {
                    Text("Cancelar", color = Color(0xFF94A3B8))
                }
            }
        )
    }
}

@Composable
private fun HealthSummaryPill(label: String, isAlert: Boolean, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (isAlert) Color(0xFFEF4444).copy(alpha = 0.15f) else Color(0xFF00C853).copy(alpha = 0.12f),
        border = BorderStroke(1.dp, if (isAlert) Color(0xFFEF4444).copy(alpha = 0.5f) else Color(0xFF00C853).copy(alpha = 0.3f)),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(vertical = 6.dp, horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = if (isAlert) Icons.Default.Warning else Icons.Default.CheckCircle,
                contentDescription = null,
                tint = if (isAlert) Color(0xFFEF4444) else Color(0xFF00C853),
                modifier = Modifier.size(13.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                color = if (isAlert) Color(0xFFEF4444) else Color(0xFF00C853),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun MaintenanceCard(
    log: MaintenanceLog,
    currentKm: Double,
    config: com.example.data.model.DriverConfig,
    numberFormatter: NumberFormat,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onRenew: () -> Unit
) {
    val lang = config.language
    val dateFormatted = remember(log.timestamp) {
        SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date(log.timestamp))
    }

    val diffKm = log.nextDueKm - currentKm
    val isOverdue = log.nextDueKm > 0 && diffKm < 0
    val isClose = log.nextDueKm > 0 && diffKm in 0.0..1500.0

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF181D27)),
        border = if (isOverdue) BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.7f))
        else if (isClose) BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.7f))
        else null,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(log.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    val doneLabel = when (lang) {
                        "en" -> "Serviced:"
                        "pt" -> "Feito:"
                        else -> "Realizado:"
                    }
                    val atKmLabel = when (lang) {
                        "en" -> "at"
                        "pt" -> "aos"
                        else -> "a los"
                    }
                    Text("$doneLabel $dateFormatted $atKmLabel ${numberFormatter.format(log.odometerKm.toInt())} KM", color = Color(0xFF94A3B8), fontSize = 12.sp)
                }

                if (log.cost > 0) {
                    Text(
                        com.example.domain.CurrencyFormatter.format(log.cost, config),
                        color = Color(0xFF38BDF8),
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                }
            }

            if (log.nextDueKm > 0) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = when {
                        isOverdue -> Color(0xFFEF4444).copy(alpha = 0.15f)
                        isClose -> Color(0xFFF59E0B).copy(alpha = 0.15f)
                        else -> Color(0xFF00C853).copy(alpha = 0.12f)
                    }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = when {
                                    isOverdue -> Icons.Default.Error
                                    isClose -> Icons.Default.Warning
                                    else -> Icons.Default.CheckCircle
                                },
                                contentDescription = null,
                                tint = when {
                                    isOverdue -> Color(0xFFEF4444)
                                    isClose -> Color(0xFFF59E0B)
                                    else -> Color(0xFF00C853)
                                },
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            val nextServiceLabel = when (lang) {
                                "en" -> "Next service at"
                                "pt" -> "Próximo serviço aos"
                                else -> "Próximo service: a los"
                            }
                            Text(
                                text = "$nextServiceLabel ${numberFormatter.format(log.nextDueKm.toInt())} KM",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        Text(
                            text = when {
                                isOverdue -> when (lang) {
                                    "en" -> "OVERDUE by ${numberFormatter.format((-diffKm).toInt())} KM!"
                                    "pt" -> "VENCIDO há ${numberFormatter.format((-diffKm).toInt())} KM!"
                                    else -> "¡VENCIDO hace ${numberFormatter.format((-diffKm).toInt())} KM!"
                                }
                                isClose -> when (lang) {
                                    "en" -> "Due soon! (${numberFormatter.format(diffKm.toInt())} KM)"
                                    "pt" -> "Vence em breve! (${numberFormatter.format(diffKm.toInt())} KM)"
                                    else -> "¡Vence pronto! (${numberFormatter.format(diffKm.toInt())} KM)"
                                }
                                else -> when (lang) {
                                    "en" -> "OK (${numberFormatter.format(diffKm.toInt())} KM left)"
                                    "pt" -> "Em dia (restam ${numberFormatter.format(diffKm.toInt())} KM)"
                                    else -> "Al día (faltan ${numberFormatter.format(diffKm.toInt())} KM)"
                                }
                            },
                            color = when {
                                isOverdue -> Color(0xFFEF4444)
                                isClose -> Color(0xFFF59E0B)
                                else -> Color(0xFF00C853)
                            },
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            if (log.notes.isNotBlank()) {
                Text("Nota: ${log.notes}", color = Color(0xFFCBD5E1), fontSize = 11.sp)
            }

            // Card Action Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onRenew,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, Color(0xFF334155)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF00C853)),
                    modifier = Modifier.height(32.dp)
                ) {
                    Icon(Icons.Default.Autorenew, contentDescription = null, modifier = Modifier.size(13.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = when (lang) {
                            "en" -> "Re-do now"
                            "pt" -> "Refazer agora"
                            else -> "Re-hacer ahora"
                        },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.width(6.dp))

                IconButton(onClick = onEdit, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Edit, contentDescription = null, tint = Color(0xFF94A3B8), modifier = Modifier.size(16.dp))
                }

                IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Delete, contentDescription = null, tint = Color(0xFFEF4444), modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun DocumentCard(
    doc: DriverDocument,
    config: com.example.data.model.DriverConfig,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onRenewYear: () -> Unit
) {
    val lang = config.language
    val expiryFormatted = remember(doc.expiryDateEpoch) {
        SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date(doc.expiryDateEpoch))
    }

    val now = System.currentTimeMillis()
    val diffMillis = doc.expiryDateEpoch - now
    val diffDays = TimeUnit.MILLISECONDS.toDays(diffMillis)

    val isExpired = diffDays < 0
    val isSoon = diffDays in 0..30

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF181D27)),
        border = if (isExpired) BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.7f))
        else if (isSoon) BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.7f))
        else null,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(doc.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    if (doc.policyNumber.isNotBlank()) {
                        Text("N° / ID: ${doc.policyNumber}", color = Color(0xFF94A3B8), fontSize = 12.sp)
                    }
                }

                if (doc.cost > 0) {
                    Text(
                        com.example.domain.CurrencyFormatter.format(doc.cost, config),
                        color = Color(0xFF38BDF8),
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }
            }

            // Expiry status bar
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = when {
                    isExpired -> Color(0xFFEF4444).copy(alpha = 0.15f)
                    isSoon -> Color(0xFFF59E0B).copy(alpha = 0.15f)
                    else -> Color(0xFF00C853).copy(alpha = 0.12f)
                }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.CalendarToday,
                            contentDescription = null,
                            tint = when {
                                isExpired -> Color(0xFFEF4444)
                                isSoon -> Color(0xFFF59E0B)
                                else -> Color(0xFF00C853)
                            },
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        val expLabel = when (lang) {
                            "en" -> "Expires:"
                            "pt" -> "Vence:"
                            else -> "Vence:"
                        }
                        Text(
                            text = "$expLabel $expiryFormatted",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    Text(
                        text = when {
                            isExpired -> when (lang) {
                                "en" -> "EXPIRED ${-diffDays} days ago!"
                                "pt" -> "VENCIDO há ${-diffDays} dias!"
                                else -> "¡VENCIDO hace ${-diffDays} días!"
                            }
                            isSoon -> when (lang) {
                                "en" -> "Expires in $diffDays days!"
                                "pt" -> "Vence em $diffDays dias!"
                                else -> "¡Vence en $diffDays días!"
                            }
                            else -> when (lang) {
                                "en" -> "Valid ($diffDays days left)"
                                "pt" -> "Em dia (restam $diffDays dias)"
                                else -> "Vigente (quedan $diffDays días)"
                            }
                        },
                        color = when {
                            isExpired -> Color(0xFFEF4444)
                            isSoon -> Color(0xFFF59E0B)
                            else -> Color(0xFF00C853)
                        },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (doc.notes.isNotBlank()) {
                Text("Detalle: ${doc.notes}", color = Color(0xFFCBD5E1), fontSize = 11.sp)
            }

            // Card Action Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onRenewYear,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, Color(0xFF334155)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF00C853)),
                    modifier = Modifier.height(32.dp)
                ) {
                    Icon(Icons.Default.Autorenew, contentDescription = null, modifier = Modifier.size(13.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = when (lang) {
                            "en" -> "Renew 1 yr"
                            "pt" -> "Renovar 1 ano"
                            else -> "Renovar 1 año"
                        },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.width(6.dp))

                IconButton(onClick = onEdit, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Edit, contentDescription = null, tint = Color(0xFF94A3B8), modifier = Modifier.size(16.dp))
                }

                IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Delete, contentDescription = null, tint = Color(0xFFEF4444), modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}
