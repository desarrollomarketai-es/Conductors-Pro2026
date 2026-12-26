package com.example.ui.components

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.DriverConfig
import com.example.data.model.TripIncident
import com.example.data.model.TripRecord
import com.example.domain.CurrencyFormatter
import com.example.domain.IncidentReportExporter
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val INCIDENT_CATEGORIES = listOf("TARIFA", "RUTA", "PASAJERO", "SEGURIDAD", "COBRO", "OTRO")
private val INCIDENT_PLATFORMS = listOf("UBER", "DIDI", "CABIFY", "INDRIVE", "OTRO")
private val INCIDENT_STATUSES = listOf("ABIERTO", "LISTO_PARA_REPORTAR", "RESUELTO")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IncidentClaimsSheet(
    incidents: List<TripIncident>,
    trips: List<TripRecord>,
    config: DriverConfig,
    initialTrip: TripRecord? = null,
    onSaveIncident: (TripIncident) -> Unit,
    onDeleteIncident: (TripIncident) -> Unit,
    onMarkExported: (TripIncident) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var showCreateForm by remember(initialTrip) { mutableStateOf(initialTrip != null || incidents.isEmpty()) }
    var editingId by remember { mutableStateOf(0L) }
    var linkedTripId by remember(initialTrip) { mutableStateOf(initialTrip?.id ?: 0L) }
    var platform by remember(initialTrip) {
        mutableStateOf(
            initialTrip?.platform?.uppercase(Locale.ROOT)?.takeIf { it in INCIDENT_PLATFORMS } ?: "UBER"
        )
    }
    var category by remember { mutableStateOf("TARIFA") }
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("ABIERTO") }
    var photoPaths by remember { mutableStateOf<List<String>>(emptyList()) }
    var statusFilter by remember { mutableStateOf("TODOS") }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(5)
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            val savedPaths = uris.mapNotNull { uri -> copyPhotoToInternalStorage(context, uri) }
            photoPaths = (photoPaths + savedPaths).distinct()
            if (savedPaths.isNotEmpty()) {
                Toast.makeText(context, "📷 ${savedPaths.size} foto(s) adjuntada(s)", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val tripsById = remember(trips) { trips.associateBy { it.id } }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF0F172A),
        contentColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 640.dp)
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.Warning,
                        contentDescription = "Evidencias e Incidentes",
                        tint = Color(0xFFF59E0B),
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "Evidencias y Reclamos",
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "Registro local y armado de reportes (no se envían solos)",
                            color = Color(0xFF94A3B8),
                            fontSize = 11.sp
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Cerrar", tint = Color(0xFF94A3B8))
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        editingId = 0L
                        title = ""
                        description = ""
                        photoPaths = emptyList()
                        status = "ABIERTO"
                        showCreateForm = !showCreateForm
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (showCreateForm) Color(0xFF334155) else Color(0xFFF59E0B),
                        contentColor = if (showCreateForm) Color.White else Color.Black
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("toggle_incident_form_button")
                ) {
                    Text(
                        if (showCreateForm) "Ver historial (${incidents.size})" else "+ Nuevo incidente",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (showCreateForm) {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        val linkedTrip = tripsById[linkedTripId]
                        if (linkedTrip != null) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0xFF1E293B),
                                border = BorderStroke(1.dp, Color(0xFF38BDF8).copy(alpha = 0.5f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Viaje asociado #${linkedTrip.id} · ${linkedTrip.platform}",
                                            color = Color(0xFF38BDF8),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "${CurrencyFormatter.format(linkedTrip.actualCollectedFare ?: linkedTrip.grossFare, config)} · ${linkedTrip.origin.ifBlank { "Sin origen" }} → ${linkedTrip.destination.ifBlank { "Sin destino" }}",
                                            color = Color(0xFFCBD5E1),
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(onClick = { linkedTripId = 0L }) {
                                        Icon(Icons.Default.Close, contentDescription = "Desvincular", tint = Color(0xFF94A3B8))
                                    }
                                }
                            }
                        } else {
                            Text(
                                text = "Incidente general (podés abrirlo desde cualquier viaje para vincularlo)",
                                color = Color(0xFF94A3B8),
                                fontSize = 11.sp
                            )
                        }
                    }

                    item {
                        Text("Plataforma", color = Color(0xFFCBD5E1), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            INCIDENT_PLATFORMS.forEach { p ->
                                FilterChip(
                                    selected = platform == p,
                                    onClick = { platform = p },
                                    label = { Text(p, fontSize = 11.sp) }
                                )
                            }
                        }
                    }

                    item {
                        Text("Categoría", color = Color(0xFFCBD5E1), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            INCIDENT_CATEGORIES.forEach { cat ->
                                FilterChip(
                                    selected = category == cat,
                                    onClick = { category = cat },
                                    label = { Text(cat, fontSize = 11.sp) }
                                )
                            }
                        }
                    }

                    item {
                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = it },
                            label = { Text("Título del incidente (ej. Peaje no sumado)") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Color(0xFFF59E0B),
                                unfocusedBorderColor = Color(0xFF334155),
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("incident_title_input")
                        )
                    }

                    item {
                        OutlinedTextField(
                            value = description,
                            onValueChange = { description = it },
                            label = { Text("Observaciones detalladas para el reclamo") },
                            minLines = 3,
                            maxLines = 5,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Color(0xFFF59E0B),
                                unfocusedBorderColor = Color(0xFF334155),
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("incident_description_input")
                        )
                    }

                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Evidencia fotográfica (${photoPaths.size})",
                                color = Color(0xFFCBD5E1),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            OutlinedButton(
                                onClick = {
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                modifier = Modifier.testTag("pick_incident_photo_button")
                            ) {
                                Icon(Icons.Default.AddPhotoAlternate, contentDescription = "Adjuntar fotos", modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Adjuntar foto", fontSize = 11.sp)
                            }
                        }
                        if (photoPaths.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(photoPaths) { path ->
                                    PhotoThumbnailItem(
                                        path = path,
                                        onRemove = { photoPaths = photoPaths.filterNot { it == path } }
                                    )
                                }
                            }
                        }
                    }

                    item {
                        Text("Estado del reclamo", color = Color(0xFFCBD5E1), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            INCIDENT_STATUSES.forEach { st ->
                                FilterChip(
                                    selected = status == st,
                                    onClick = { status = st },
                                    label = { Text(st.replace('_', ' '), fontSize = 11.sp) }
                                )
                            }
                        }
                    }

                    item {
                        Button(
                            onClick = {
                                if (title.isBlank() && description.isBlank()) {
                                    Toast.makeText(context, "Ingresá un título o descripción", Toast.LENGTH_SHORT).show()
                                    return@Button
                                }
                                val existing = if (editingId > 0L) incidents.firstOrNull { it.id == editingId } else null
                                val item = TripIncident(
                                    id = editingId,
                                    tripId = linkedTripId,
                                    platform = platform,
                                    category = category,
                                    title = title.trim().ifBlank { "Incidente $category" },
                                    description = description.trim(),
                                    photoPathsRaw = photoPaths.joinToString("\n"),
                                    status = status,
                                    createdAt = existing?.createdAt ?: System.currentTimeMillis(),
                                    updatedAt = System.currentTimeMillis(),
                                    exportedAt = existing?.exportedAt ?: 0L
                                )
                                onSaveIncident(item)
                                Toast.makeText(context, "✅ Incidente guardado", Toast.LENGTH_SHORT).show()
                                showCreateForm = false
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00C853), contentColor = Color.Black),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("save_incident_button")
                        ) {
                            Text("Guardar evidencia", fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    (listOf("TODOS") + INCIDENT_STATUSES).forEach { f ->
                        FilterChip(
                            selected = statusFilter == f,
                            onClick = { statusFilter = f },
                            label = { Text(f.replace('_', ' '), fontSize = 10.sp) }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                val filtered = incidents.filter {
                    statusFilter == "TODOS" || it.status.equals(statusFilter, ignoreCase = true)
                }
                if (filtered.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No hay incidentes registrados en este filtro.",
                            color = Color(0xFF94A3B8),
                            fontSize = 12.sp
                        )
                    }
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(filtered, key = { it.id }) { incident ->
                            val linked = tripsById[incident.tripId]
                            IncidentHistoryCard(
                                incident = incident,
                                linkedTrip = linked,
                                onEdit = {
                                    editingId = incident.id
                                    linkedTripId = incident.tripId
                                    platform = incident.platform
                                    category = incident.category
                                    title = incident.title
                                    description = incident.description
                                    status = incident.status
                                    photoPaths = incident.photoPaths()
                                    showCreateForm = true
                                },
                                onShareReport = {
                                    val ok = IncidentReportExporter.shareIncidentReport(
                                        context = context,
                                        incident = incident,
                                        linkedTrip = linked,
                                        config = config
                                    )
                                    if (ok) {
                                        onMarkExported(incident)
                                    } else {
                                        Toast.makeText(context, "No se pudo preparar el reporte", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                onDelete = { onDeleteIncident(incident) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PhotoThumbnailItem(path: String, onRemove: () -> Unit) {
    val bitmap = remember(path) {
        runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
    }
    Box(
        modifier = Modifier
            .size(72.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF1E293B))
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = "Evidencia fotográfica",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                Icons.Default.Description,
                contentDescription = "Archivo adjunto",
                tint = Color(0xFF94A3B8),
                modifier = Modifier.align(Alignment.Center)
            )
        }
        Surface(
            shape = CircleShape,
            color = Color.Black.copy(alpha = 0.7f),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(2.dp)
                .size(20.dp)
                .clickable { onRemove() }
        ) {
            Icon(
                Icons.Default.Close,
                contentDescription = "Quitar foto",
                tint = Color.White,
                modifier = Modifier.padding(3.dp)
            )
        }
    }
}

@Composable
private fun IncidentHistoryCard(
    incident: TripIncident,
    linkedTrip: TripRecord?,
    onEdit: () -> Unit,
    onShareReport: () -> Unit,
    onDelete: () -> Unit
) {
    val dateFormat = remember { SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()) }
    val statusColor = when (incident.status.uppercase(Locale.ROOT)) {
        "RESUELTO" -> Color(0xFF00E676)
        "LISTO_PARA_REPORTAR" -> Color(0xFF38BDF8)
        else -> Color(0xFFF59E0B)
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Surface(
                        color = statusColor.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = "${incident.platform} · ${incident.category}",
                            color = statusColor,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = dateFormat.format(Date(incident.createdAt)),
                        color = Color(0xFF94A3B8),
                        fontSize = 10.sp
                    )
                }
                Text(
                    text = incident.status.replace('_', ' '),
                    color = statusColor,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = incident.title.ifBlank { "Incidente #${incident.id}" },
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
            if (incident.description.isNotBlank()) {
                Text(
                    text = incident.description,
                    color = Color(0xFFCBD5E1),
                    fontSize = 12.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (linkedTrip != null) {
                Text(
                    text = "Viaje #${linkedTrip.id}: ${linkedTrip.origin.ifBlank { "Origen" }} → ${linkedTrip.destination.ifBlank { "Destino" }}",
                    color = Color(0xFF38BDF8),
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            val photoCount = incident.photoPaths().size
            if (photoCount > 0) {
                Text(
                    text = "📷 $photoCount foto(s) adjunta(s)",
                    color = Color(0xFF94A3B8),
                    fontSize = 11.sp
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onEdit,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Editar", fontSize = 11.sp)
                }
                Button(
                    onClick = onShareReport,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF38BDF8), contentColor = Color.Black),
                    modifier = Modifier.weight(1.3f)
                ) {
                    Icon(Icons.Default.Share, contentDescription = "Preparar reporte", modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Preparar reporte", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "Eliminar incidente", tint = Color(0xFFEF4444))
                }
            }
        }
    }
}

private fun copyPhotoToInternalStorage(context: Context, uri: Uri): String? {
    return try {
        val dir = File(context.filesDir, "incident_photos").apply { mkdirs() }
        val file = File(dir, "evidencia_${System.currentTimeMillis()}_${uri.lastPathSegment?.hashCode() ?: 0}.jpg")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(file).use { output ->
                input.copyTo(output)
            }
        } ?: return null
        file.absolutePath
    } catch (_: Exception) {
        null
    }
}
