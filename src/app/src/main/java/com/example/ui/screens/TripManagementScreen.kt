package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.example.data.model.DriverConfig
import com.example.data.model.TripRecord
import com.example.data.model.TripStateEvent
import com.example.domain.CurrencyFormatter
import com.example.domain.analytics.PlatformGroup
import com.example.domain.analytics.StatsPeriod
import com.example.domain.analytics.TripFilter
import com.example.domain.analytics.TripSourceFilter
import com.example.domain.analytics.filterTrips
import com.example.domain.geo.GeoProjection
import com.example.domain.geo.SmartMapStyleProvider
import com.example.domain.geo.TripGeoStatus
import com.example.domain.geo.TripGeoSummary
import com.example.hub.engine.TripLifecycle
import com.example.hub.model.OfferState
import com.example.ui.components.ActiveTripMiniHub
import com.example.ui.components.IncidentClaimsSheet
import com.example.ui.components.ManualDuplicateReviewCard
import com.example.ui.components.ManualTripDialog
import com.example.ui.viewmodel.AppViewModel
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Centro de Operaciones del Conductor (Etapa 2).
 *
 * Organizado en tres sectores claros y funcionales:
 * - SECTOR A · EN OPERACIÓN: Mini-HUB de viajes activos, selector múltiple y pendientes de confirmación.
 * - SECTOR B · MAPA INTELIGENTE: Mapa geográfico real (calles, GPS del chofer, marcadores por plataforma y recorridos).
 * - SECTOR C · HISTORIAL UNIFICADO: Historial completo consolidado sin duplicaciones de registros.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TripManagementScreen(
    viewModel: AppViewModel,
    onOpenDemandMap: () -> Unit = {},
    initialInspectTripId: Long? = null,
    onInspectTripConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val trips by viewModel.trips.collectAsState()
    val config by viewModel.config.collectAsState()
    val allRoutePoints by viewModel.allRoutePoints.collectAsState()
    val incidents by viewModel.incidents.collectAsState()

    var showManualDialog by remember { mutableStateOf(false) }
    var finalizeTrip by remember { mutableStateOf<TripRecord?>(null) }
    var collectedInput by remember { mutableStateOf("") }
    var collectTrip by remember { mutableStateOf<TripRecord?>(null) }
    var historyTrip by remember { mutableStateOf<TripRecord?>(null) }
    var detailTrip by remember { mutableStateOf<TripRecord?>(null) }
    var correctTrip by remember { mutableStateOf<TripRecord?>(null) }
    var showClaimsSheet by remember { mutableStateOf(false) }
    var claimInitialTrip by remember { mutableStateOf<TripRecord?>(null) }

    // Al venir desde el botón "Ver" del Mapa, abrir exactamente ese viaje.
    LaunchedEffect(initialInspectTripId, trips) {
        val targetId = initialInspectTripId ?: return@LaunchedEffect
        val matched = trips.firstOrNull { it.id == targetId }
        if (matched != null) {
            detailTrip = matched
            onInspectTripConsumed()
        } else if (trips.isNotEmpty()) {
            Toast.makeText(context, "Viaje #$targetId no encontrado en el historial", Toast.LENGTH_SHORT).show()
            onInspectTripConsumed()
        }
    }

    // Filtros del Historial Unificado (Sector C)
    var search by remember { mutableStateOf("") }
    var platformFilter by remember { mutableStateOf("TODAS") }
    var stateFilter by remember { mutableStateOf("TODOS") }
    var sourceFilter by remember { mutableStateOf("TODAS") }
    var historyPeriod by remember { mutableStateOf(StatsPeriod.ALL_TIME) }
    var showFilters by remember { mutableStateOf(false) }
    var visibleHistoryLimit by remember { mutableIntStateOf(30) }

    val manualDuplicates = remember(trips) {
        trips.filter { TripLifecycle.isUnresolvedManualDuplicate(it) }
            .sortedByDescending { it.timestamp }
    }
    val manualDuplicateIds = remember(manualDuplicates) {
        manualDuplicates.map { it.id }.toSet()
    }
    val pending = remember(trips, manualDuplicateIds) {
        trips.filter {
            val canonical = OfferState.normalizeOrNull(it.state)
            it.id !in manualDuplicateIds &&
                canonical?.isActive() != true &&
                canonical != OfferState.FINALIZADO &&
                (it.needsReview || canonical == OfferState.DETECTADA)
        }.sortedByDescending { it.timestamp }
    }
    val active = remember(trips) {
        TripLifecycle.activeTrips(trips)
    }

    val finalizedToday = remember(trips) {
        val cal = Calendar.getInstance()
        val day = cal.get(Calendar.DAY_OF_YEAR)
        val year = cal.get(Calendar.YEAR)
        trips.count { trip ->
            if (!TripLifecycle.countsAsCompleted(trip.state)) return@count false
            cal.timeInMillis = trip.timestamp
            cal.get(Calendar.DAY_OF_YEAR) == day && cal.get(Calendar.YEAR) == year
        }
    }

    val routePointsByTripId = remember(allRoutePoints) {
        allRoutePoints.groupBy { it.tripId }
    }

    // Viajes con coordenadas reales (origen/destino, detección o recorrido GPS)
    val allGeoTrips = remember(trips, routePointsByTripId) {
        trips.filter { trip ->
            SmartMapStyleProvider.describeTripGeo(trip, routePointsByTripId[trip.id].orEmpty())
                .status != TripGeoStatus.NONE
        }
    }

    // Historial Unificado: unifica finalizados y registros en una sola consulta limpia
    val historyFilter = remember(
        historyPeriod,
        search,
        platformFilter,
        stateFilter,
        sourceFilter
    ) {
        TripFilter(
            period = historyPeriod,
            platforms = if (platformFilter == "TODAS") emptySet() else setOf(PlatformGroup.from(platformFilter)),
            states = if (stateFilter == "TODOS") emptySet() else setOf(stateFilter.uppercase(Locale.ROOT)),
            source = when (sourceFilter) {
                "MANUAL" -> TripSourceFilter.MANUAL
                "ESCANER" -> TripSourceFilter.SCANNER
                else -> TripSourceFilter.ALL
            },
            search = search
        )
    }
    val unifiedHistory = remember(trips, historyFilter) {
        filterTrips(trips, historyFilter)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Cabecera principal con Indicadores Resumidos
        item {
            HeaderCard(
                pendingCount = pending.size + manualDuplicates.size,
                activeCount = active.size,
                finalizedToday = finalizedToday,
                geoCount = allGeoTrips.size,
                incidentsCount = incidents.size,
                onAddManual = { showManualDialog = true },
                onToggleFilters = { showFilters = !showFilters },
                onOpenIncidents = {
                    claimInitialTrip = null
                    showClaimsSheet = true
                }
            )
        }

        // =====================================================================
        // SECTOR A · EN OPERACIÓN
        // =====================================================================
        item {
            SectionHeaderBadge(
                badge = "SECTOR A",
                title = "EN OPERACIÓN",
                count = active.size + pending.size + manualDuplicates.size,
                subtitle = "Mini-HUB de viajes activos y ofertas pendientes de confirmación"
            )
        }

        // Mini-HUB fijo del viaje activo
        active.firstOrNull()?.let { trip ->
            stickyHeader(key = "active-mini-hub") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF0B1120))
                        .padding(vertical = 4.dp)
                ) {
                    ActiveTripMiniHub(
                        viewModel = viewModel,
                        trip = trip,
                        activeTrips = active,
                        activeCount = active.size
                    )
                }
            }
        }

        if (active.isEmpty()) {
            item {
                EmptyHint(
                    "Sin viajes en curso. El Mini-HUB se fijará aquí al aceptar un viaje o al registrar uno manualmente."
                )
            }
        }

        // Duplicados manuales que requieren revisión
        if (manualDuplicates.isNotEmpty()) {
            items(manualDuplicates, key = { "dup-${it.id}" }) { manual ->
                val matched = remember(trips, manual.matchedTripId) {
                    trips.firstOrNull { it.id == manual.matchedTripId }
                }
                ManualDuplicateReviewCard(
                    manualTrip = manual,
                    matchedTrip = matched,
                    config = config,
                    stateLabel = ::labelFor,
                    onConfirmDistinct = {
                        viewModel.confirmManualTripDistinct(manual) { res ->
                            res.onSuccess {
                                Toast.makeText(context, "Confirmado: son viajes distintos", Toast.LENGTH_SHORT).show()
                            }.onFailure {
                                Toast.makeText(context, it.message ?: "No se pudo confirmar", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    onDiscardManual = {
                        viewModel.discardManualDuplicate(manual) { res ->
                            res.onSuccess {
                                Toast.makeText(context, "Registro manual descartado", Toast.LENGTH_SHORT).show()
                            }.onFailure {
                                Toast.makeText(context, it.message ?: "No se pudo descartar", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    onInspectManual = { detailTrip = manual }
                )
            }
        }

        // Ofertas pendientes de decisión
        if (pending.isNotEmpty()) {
            items(pending.take(40), key = { "p-${it.id}" }) { trip ->
                val geoSummary = SmartMapStyleProvider.describeTripGeo(
                    trip,
                    routePointsByTripId[trip.id].orEmpty()
                )
                TripCard(
                    trip = trip,
                    config = config,
                    geoSummary = geoSummary,
                    showPendingActions = true,
                    onTransition = { to, collected, note ->
                        viewModel.transitionTrip(trip, to, note = note, collectedFare = collected) { result ->
                            result.onSuccess {
                                Toast.makeText(context, "Guardado: ${labelFor(to)}", Toast.LENGTH_SHORT).show()
                            }.onFailure {
                                Toast.makeText(context, it.message ?: "No se pudo guardar", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    onFinalize = {
                        collectedInput = ""
                        finalizeTrip = trip
                    },
                    onCollect = { collectTrip = trip },
                    onHistory = { historyTrip = trip },
                    onCorrect = { correctTrip = trip },
                    onDetail = { detailTrip = trip }
                )
            }
        } else if (active.isEmpty() && manualDuplicates.isEmpty()) {
            item { EmptyHint("No hay viajes en curso ni ofertas pendientes de confirmación.") }
        }

        // =====================================================================
        // SECTOR B · MAPA INTELIGENTE (Pestaña Principal del Mapa)
        // =====================================================================
        item {
            Spacer(modifier = Modifier.height(6.dp))
            SectionHeaderBadge(
                badge = "SECTOR B",
                title = "MAPA INTELIGENTE & RECORRIDOS",
                count = allGeoTrips.size,
                subtitle = "Mapa geográfico de demanda, calles reales y rutas GPS"
            )
        }

        item {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
                border = BorderStroke(1.dp, Color(0xFF00C853)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        // Navegar a la pestaña Mapa
                        onOpenDemandMap()
                    }
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = Color(0xFF064E3B),
                            modifier = Modifier.size(44.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text("🗺️", fontSize = 20.sp)
                            }
                        }
                        Column {
                            Text("Abrir Mapa de Demanda en Pantalla Completa", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Text("Visualiza calles, tráfico, zonas rentables y recorridos GPS detallados.", color = Color(0xFF94A3B8), fontSize = 11.sp)
                        }
                    }
                    Text("→", color = Color(0xFF00E676), fontSize = 20.sp, fontWeight = FontWeight.Black)
                }
            }
        }

        // =====================================================================
        // SECTOR C · HISTORIAL UNIFICADO
        // =====================================================================
        item {
            Spacer(modifier = Modifier.height(6.dp))
            SectionHeaderBadge(
                badge = "SECTOR C",
                title = "HISTORIAL DE VIAJES",
                count = unifiedHistory.size,
                subtitle = "Viajes finalizados y anteriores unificados sin duplicaciones"
            )
        }

        if (showFilters) {
            item {
                HistoryFilters(
                    search = search,
                    onSearch = { search = it },
                    platformFilter = platformFilter,
                    onPlatform = { platformFilter = it },
                    stateFilter = stateFilter,
                    onState = { stateFilter = it },
                    sourceFilter = sourceFilter,
                    onSource = { sourceFilter = it },
                    period = historyPeriod,
                    onPeriod = { historyPeriod = it }
                )
            }
        }

        if (unifiedHistory.isEmpty()) {
            item { EmptyHint("No hay viajes que coincidan con los filtros de historial.") }
        } else {
            items(unifiedHistory.take(visibleHistoryLimit), key = { "h-${it.id}" }) { trip ->
                val geoSummary = SmartMapStyleProvider.describeTripGeo(
                    trip,
                    routePointsByTripId[trip.id].orEmpty()
                )
                TripCard(
                    trip = trip,
                    config = config,
                    geoSummary = geoSummary,
                    compact = true,
                    showPendingActions = false,
                    onTransition = { to, collected, note ->
                        viewModel.transitionTrip(trip, to, note = note, collectedFare = collected) { result ->
                            result.onSuccess {
                                Toast.makeText(context, "Guardado: ${labelFor(to)}", Toast.LENGTH_SHORT).show()
                            }.onFailure {
                                Toast.makeText(context, it.message ?: "No se pudo guardar", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    onFinalize = {
                        collectedInput = ""
                        finalizeTrip = trip
                    },
                    onCollect = { collectTrip = trip },
                    onHistory = { historyTrip = trip },
                    onCorrect = { correctTrip = trip },
                    onDetail = { detailTrip = trip }
                )
            }

            if (unifiedHistory.size > visibleHistoryLimit) {
                item {
                    TextButton(
                        onClick = { visibleHistoryLimit += 30 },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "Ver más viajes (${unifiedHistory.size - visibleHistoryLimit} restantes)",
                            color = Color(0xFF38BDF8),
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(90.dp)) }
    }

    // Modal de Carga de Viaje Manual
    if (showManualDialog) {
        ManualTripDialog(
            config = config,
            onDismiss = { showManualDialog = false },
            onSave = { newTrip ->
                viewModel.saveManualTrip(newTrip)
                showManualDialog = false
                Toast.makeText(context, "Viaje manual guardado", Toast.LENGTH_SHORT).show()
            }
        )
    }

    // Modal de Finalizar Viaje
    finalizeTrip?.let { trip ->
        AlertDialog(
            onDismissRequest = { finalizeTrip = null },
            title = { Text("Finalizar viaje", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Confirmá que el viaje terminó. Solo los viajes finalizados alimentan estadísticas.",
                        color = Color(0xFF94A3B8),
                        fontSize = 11.sp
                    )
                    Text(
                        "Ofrecido: ${CurrencyFormatter.format(trip.grossFare, config)}",
                        color = Color(0xFFCBD5E1),
                        fontSize = 11.sp
                    )
                    OutlinedTextField(
                        value = collectedInput,
                        onValueChange = { collectedInput = it.filter { ch -> ch.isDigit() || ch == '.' } },
                        label = { Text("Importe realmente cobrado (opcional)") },
                        placeholder = { Text("Vacío = pendiente de confirmar") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.transitionTrip(
                            trip = trip,
                            toState = OfferState.FINALIZADO.name,
                            collectedFare = collectedInput.toDoubleOrNull()
                        ) { result ->
                            result.onSuccess {
                                Toast.makeText(context, "Viaje finalizado", Toast.LENGTH_SHORT).show()
                            }.onFailure {
                                Toast.makeText(context, it.message ?: "No se pudo finalizar", Toast.LENGTH_LONG).show()
                            }
                        }
                        finalizeTrip = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00C853))
                ) { Text("Finalizar", color = Color.Black, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { finalizeTrip = null }) {
                    Text("Cancelar", color = Color(0xFF94A3B8))
                }
            },
            containerColor = Color(0xFF1E293B)
        )
    }

    // Modal de Confirmar Importe Cobrado
    collectTrip?.let { trip ->
        var input by remember(trip.id) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { collectTrip = null },
            title = { Text("Confirmar importe cobrado", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Ofrecido: ${CurrencyFormatter.format(trip.grossFare, config)}",
                        color = Color(0xFF94A3B8),
                        fontSize = 11.sp
                    )
                    if (trip.actualCollectedFare != null) {
                        Text(
                            "Cobrado actual: ${CurrencyFormatter.format(trip.actualCollectedFare, config)}",
                            color = Color(0xFF38BDF8),
                            fontSize = 11.sp
                        )
                    }
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it.filter { ch -> ch.isDigit() || ch == '.' } },
                        label = { Text("Cobrado real (${config.currencySymbol})") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val value = input.toDoubleOrNull()
                        if (value != null) {
                            viewModel.confirmCollectedFare(trip, value) { result ->
                                result.onSuccess {
                                    Toast.makeText(context, "Cobro confirmado", Toast.LENGTH_SHORT).show()
                                }.onFailure {
                                    Toast.makeText(context, it.message ?: "No se pudo guardar", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                        collectTrip = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00C853))
                ) { Text("Guardar", color = Color.Black, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { collectTrip = null }) {
                    Text("Cancelar", color = Color(0xFF94A3B8))
                }
            },
            containerColor = Color(0xFF1E293B)
        )
    }

    // Modal de Corregir Estado
    correctTrip?.let { trip ->
        AlertDialog(
            onDismissRequest = { correctTrip = null },
            title = { Text("Corregir estado", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Estado actual: ${labelFor(trip.state)}. Se conserva el historial de eventos.",
                        color = Color(0xFF94A3B8),
                        fontSize = 11.sp
                    )
                    val currentCanon = OfferState.normalizeOrNull(trip.state)?.name ?: trip.state.uppercase(Locale.ROOT)
                    OfferState.values()
                        .filter { it.name != currentCanon }
                        .forEach { target ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color(0xFF0F172A),
                                border = BorderStroke(1.dp, Color(0xFF334155)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        viewModel.transitionTrip(
                                            trip = trip,
                                            toState = target.name,
                                            note = "Corrección manual",
                                            allowCorrection = true
                                        ) { result ->
                                            result.onSuccess {
                                                Toast.makeText(context, "Corregido a ${labelFor(target.name)}", Toast.LENGTH_SHORT).show()
                                            }.onFailure {
                                                Toast.makeText(context, it.message ?: "No se pudo corregir", Toast.LENGTH_LONG).show()
                                            }
                                        }
                                        correctTrip = null
                                    }
                            ) {
                                Text(
                                    labelFor(target.name),
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                )
                            }
                        }
                }
            },
            confirmButton = {
                TextButton(onClick = { correctTrip = null }) {
                    Text("Cerrar", color = Color(0xFF94A3B8))
                }
            },
            containerColor = Color(0xFF1E293B)
        )
    }

    // Modal de Detalle de Viaje
    detailTrip?.let { trip ->
        val events by viewModel.observeStateEvents(trip.id).collectAsState(initial = emptyList())
        AlertDialog(
            onDismissRequest = { detailTrip = null },
            title = { Text("Detalle del viaje", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    item { DetailRow("Estado", labelFor(trip.state)) }
                    item { DetailRow("Plataforma", trip.platform) }
                    item { DetailRow("Procedencia", if (trip.isManual) "MANUAL" else "ESCÁNER / HUB") }
                    item {
                        DetailRow(
                            "Fecha",
                            SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(trip.timestamp))
                        )
                    }
                    item { DetailRow("Ofrecido", CurrencyFormatter.format(trip.grossFare, config)) }
                    item {
                        DetailRow(
                            "Cobrado",
                            trip.actualCollectedFare?.let { CurrencyFormatter.format(it, config) } ?: "Pendiente"
                        )
                    }
                    item { DetailRow("Distancia", "${trip.distanceKm} ${config.distanceUnit}") }
                    item { DetailRow("Duración", "${trip.durationMinutes.toInt()} min") }
                    item { DetailRow("Origen", trip.origin.ifBlank { "—" }) }
                    item { DetailRow("Destino", trip.destination.ifBlank { "—" }) }
                    item {
                        val geoSummary = SmartMapStyleProvider.describeTripGeo(
                            trip,
                            routePointsByTripId[trip.id].orEmpty()
                        )
                        DetailRow("Ubicación / Ruta", geoSummary.detailLabel)
                    }
                    item {
                        val hasOrig = GeoProjection.isValidCoordinate(trip.originLat, trip.originLng)
                        val hasDest = GeoProjection.isValidCoordinate(trip.destinationLat, trip.destinationLng)
                        DetailRow(
                            if (trip.isManual) "Coord. guardadas" else "Coord. geocodificadas",
                            if (hasOrig || hasDest) {
                                val origTxt = if (hasOrig) "${trip.originLat},${trip.originLng}" else "—"
                                val destTxt = if (hasDest) "${trip.destinationLat},${trip.destinationLng}" else "—"
                                "$origTxt → $destTxt"
                            } else {
                                "Ninguna"
                            }
                        )
                    }
                    if (GeoProjection.isValidCoordinate(trip.driverLat, trip.driverLng)) {
                        item {
                            DetailRow(
                                "Fix al detectar",
                                "${trip.driverLat}, ${trip.driverLng} (puntual, sin ruta)"
                            )
                        }
                    }
                    if (trip.observations.isNotBlank()) {
                        item { DetailRow("Observaciones", trip.observations) }
                    }
                    if (TripLifecycle.isUnresolvedManualDuplicate(trip)) {
                        item {
                            DetailRow(
                                "Duplicado",
                                "Posible coincidencia con automático #${trip.matchedTripId}"
                            )
                        }
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        viewModel.confirmManualTripDistinct(trip) { res ->
                                            res.onSuccess {
                                                Toast.makeText(context, "Confirmado: son distintos", Toast.LENGTH_SHORT).show()
                                                detailTrip = null
                                            }.onFailure {
                                                Toast.makeText(context, it.message ?: "Error", Toast.LENGTH_LONG).show()
                                            }
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00C853)),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Son distintos", color = Color.Black, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                                }
                                Button(
                                    onClick = {
                                        viewModel.discardManualDuplicate(trip) { res ->
                                            res.onSuccess {
                                                Toast.makeText(context, "Descartado", Toast.LENGTH_SHORT).show()
                                                detailTrip = null
                                            }.onFailure {
                                                Toast.makeText(context, it.message ?: "Error", Toast.LENGTH_LONG).show()
                                            }
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Descartar", color = Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                    item {
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = {
                                claimInitialTrip = trip
                                detailTrip = null
                                showClaimsSheet = true
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, Color(0xFFF59E0B))
                        ) {
                            Icon(Icons.Default.Warning, contentDescription = null, tint = Color(0xFFF59E0B), modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Reportar incidente / evidencia", color = Color(0xFFFCD34D), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    item {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            "Eventos de estado (${events.size})",
                            color = Color(0xFF00E676),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    items(events, key = { it.id }) { event -> StateEventRow(event) }
                }
            },
            confirmButton = {
                TextButton(onClick = { detailTrip = null }) {
                    Text("Cerrar", color = Color(0xFF38BDF8))
                }
            },
            containerColor = Color(0xFF1E293B)
        )
    }

    // Modal de Historial de Estados
    historyTrip?.let { trip ->
        val events by viewModel.observeStateEvents(trip.id).collectAsState(initial = emptyList())
        AlertDialog(
            onDismissRequest = { historyTrip = null },
            title = { Text("Historial de estados", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (events.isEmpty()) {
                        item { Text("Sin eventos registrados.", color = Color(0xFF94A3B8), fontSize = 11.sp) }
                    }
                    items(events, key = { it.id }) { event -> StateEventRow(event) }
                }
            },
            confirmButton = {
                TextButton(onClick = { historyTrip = null }) {
                    Text("Cerrar", color = Color(0xFF38BDF8))
                }
            },
            containerColor = Color(0xFF1E293B)
        )
    }

    if (showClaimsSheet) {
        IncidentClaimsSheet(
            incidents = incidents,
            trips = trips,
            config = config,
            initialTrip = claimInitialTrip,
            onSaveIncident = { incident ->
                viewModel.saveIncident(incident) {
                    Toast.makeText(context, "Incidente guardado en el historial", Toast.LENGTH_SHORT).show()
                }
            },
            onDeleteIncident = { incident ->
                viewModel.deleteIncident(incident)
                Toast.makeText(context, "Incidente eliminado", Toast.LENGTH_SHORT).show()
            },
            onMarkExported = { incident ->
                viewModel.markIncidentExported(incident)
            },
            onDismiss = {
                showClaimsSheet = false
                claimInitialTrip = null
            }
        )
    }
}

@Composable
private fun SectionHeaderBadge(
    badge: String,
    title: String,
    count: Int,
    subtitle: String = ""
) {
    Column(modifier = Modifier.padding(top = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(
                shape = RoundedCornerShape(4.dp),
                color = Color(0xFF064E3B),
                border = BorderStroke(1.dp, Color(0xFF00E676))
            ) {
                Text(
                    text = badge,
                    color = Color(0xFF00E676),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = title,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Spacer(modifier = Modifier.width(6.dp))
            Surface(shape = RoundedCornerShape(20.dp), color = Color(0xFF1E293B)) {
                Text(
                    text = "$count",
                    color = Color(0xFFCBD5E1),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                )
            }
        }
        if (subtitle.isNotBlank()) {
            Text(subtitle, color = Color(0xFF94A3B8), fontSize = 9.5.sp)
        }
    }
}

@Composable
private fun HeaderCard(
    pendingCount: Int,
    activeCount: Int,
    finalizedToday: Int,
    geoCount: Int,
    incidentsCount: Int,
    onAddManual: () -> Unit,
    onToggleFilters: () -> Unit,
    onOpenIncidents: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF0B1320)),
        border = BorderStroke(1.2.dp, Color(0xFF00E676))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "CENTRO DE OPERACIONES",
                    color = Color(0xFF00E676),
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Black
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xFF451A03),
                    border = BorderStroke(1.dp, Color(0xFFF59E0B)),
                    modifier = Modifier
                        .clickable { onOpenIncidents() }
                        .testTag("open_incidents_button")
                ) {
                    Text(
                        "⚠️ Reclamos ($incidentsCount)",
                        color = Color(0xFFFCD34D),
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "Aceptar no es asignar. Asignar no es finalizar. Solo un viaje finalizado cuenta como realizado.",
                color = Color(0xFF94A3B8),
                fontSize = 10.5.sp
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SummaryPill("Pendientes", pendingCount, Color(0xFFF59E0B))
                SummaryPill("Asignados", activeCount, Color(0xFF38BDF8))
                SummaryPill("Finalizados hoy", finalizedToday, Color(0xFF00E676))
                SummaryPill("Con mapa GPS", geoCount, Color(0xFFA78BFA))
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onAddManual,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("add_manual_trip_button"),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00C853))
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, tint = Color.Black, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        "AGREGAR VIAJE MANUAL",
                        color = Color.Black,
                        fontWeight = FontWeight.Black,
                        fontSize = 10.5.sp
                    )
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFF0F172A),
                    border = BorderStroke(1.dp, Color(0xFF334155)),
                    modifier = Modifier
                        .clickable { onToggleFilters() }
                        .testTag("toggle_filters_button")
                ) {
                    Text(
                        "Filtros",
                        color = Color(0xFF38BDF8),
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}


@Composable
private fun HistoryFilters(
    search: String,
    onSearch: (String) -> Unit,
    platformFilter: String,
    onPlatform: (String) -> Unit,
    stateFilter: String,
    onState: (String) -> Unit,
    sourceFilter: String,
    onSource: (String) -> Unit,
    period: StatsPeriod,
    onPeriod: (StatsPeriod) -> Unit
) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
        border = BorderStroke(1.dp, Color(0xFF1E293B))
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = search,
                onValueChange = onSearch,
                label = { Text("Buscar plataforma, origen, destino u observación") },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp)
            )
            FilterRow(
                label = "Fecha",
                options = listOf("TODO", "HOY", "AYER", "SEMANA", "MES"),
                selected = when (period) {
                    StatsPeriod.TODAY -> "HOY"
                    StatsPeriod.YESTERDAY -> "AYER"
                    StatsPeriod.WEEK -> "SEMANA"
                    StatsPeriod.MONTH -> "MES"
                    else -> "TODO"
                },
                onSelect = {
                    onPeriod(
                        when (it) {
                            "HOY" -> StatsPeriod.TODAY
                            "AYER" -> StatsPeriod.YESTERDAY
                            "SEMANA" -> StatsPeriod.WEEK
                            "MES" -> StatsPeriod.MONTH
                            else -> StatsPeriod.ALL_TIME
                        }
                    )
                }
            )
            FilterRow(
                label = "Plataforma",
                options = listOf("TODAS", "UBER", "DIDI", "CABIFY", "INDRIVE", "PARTICULAR"),
                selected = platformFilter,
                onSelect = onPlatform
            )
            FilterRow(
                label = "Estado",
                options = listOf(
                    "TODOS", "DETECTADA", "ASIGNADO", "EN_CURSO",
                    "FINALIZADO", "RECHAZADA", "EXPIRADA",
                    "CANCELADA", "NO_ASIGNADO"
                ),
                selected = stateFilter,
                onSelect = onState
            )
            FilterRow(
                label = "Procedencia",
                options = listOf("TODAS", "MANUAL", "ESCANER"),
                selected = sourceFilter,
                onSelect = onSource
            )
        }
    }
}

@Composable
private fun FilterRow(
    label: String,
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit
) {
    Column {
        Text(label, color = Color(0xFF94A3B8), fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            options.forEach { option ->
                val isSel = option == selected
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = if (isSel) Color(0xFF00C853) else Color(0xFF1E293B),
                    border = BorderStroke(1.dp, if (isSel) Color(0xFF00E676) else Color(0xFF334155)),
                    modifier = Modifier.clickable { onSelect(option) }
                ) {
                    Text(
                        option.replace('_', ' '),
                        color = if (isSel) Color.Black else Color(0xFFCBD5E1),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun TripCard(
    trip: TripRecord,
    config: DriverConfig,
    onTransition: (String, Double?, String) -> Unit,
    onFinalize: () -> Unit,
    onCollect: () -> Unit,
    onHistory: () -> Unit,
    onCorrect: () -> Unit,
    onDetail: () -> Unit,
    geoSummary: TripGeoSummary? = null,
    compact: Boolean = false,
    showPendingActions: Boolean = false
) {
    val color = stateColor(trip.state)
    val time = remember(trip.timestamp) {
        SimpleDateFormat("HH:mm - dd/MM", Locale.getDefault()).format(Date(trip.timestamp))
    }
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF181D27)),
        border = BorderStroke(1.dp, color.copy(alpha = 0.65f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onDetail() }
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(trip.platform, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text(time, color = Color(0xFF94A3B8), fontSize = 10.sp)
                    if (trip.isManual) {
                        Surface(shape = RoundedCornerShape(4.dp), color = Color(0xFF1E3A5F)) {
                            Text(
                                "MANUAL",
                                color = Color(0xFF38BDF8),
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }
                    val resolvedGeo = geoSummary ?: SmartMapStyleProvider.describeTripGeo(trip)
                    if (resolvedGeo.badgeLabel.isNotBlank()) {
                        val (bgColor, fgColor) = when (resolvedGeo.status) {
                            TripGeoStatus.GPS_ROUTE -> Color(0xFF064E3B) to Color(0xFF00E676)
                            TripGeoStatus.GPS_SINGLE_POINT -> Color(0xFF134E4A) to Color(0xFF5EEAD4)
                            TripGeoStatus.ORIGIN_DEST_COORDS -> Color(0xFF0C4A6E) to Color(0xFF38BDF8)
                            TripGeoStatus.DETECTION_FIX_ONLY -> Color(0xFF451A03) to Color(0xFFFBBF24)
                            TripGeoStatus.NONE -> Color(0xFF1E293B) to Color(0xFF94A3B8)
                        }
                        Surface(shape = RoundedCornerShape(4.dp), color = bgColor) {
                            Text(
                                resolvedGeo.badgeLabel,
                                color = fgColor,
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = color.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, color.copy(alpha = 0.7f))
                ) {
                    Text(
                        labelFor(trip.state),
                        color = color,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        CurrencyFormatter.format(
                            trip.actualCollectedFare ?: trip.grossFare,
                            config
                        ),
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Black
                    )
                    Text(
                        if (trip.actualCollectedFare != null) "Cobrado" else "Ofrecido (estimado)",
                        color = if (trip.actualCollectedFare != null) Color(0xFF00E676) else Color(0xFF94A3B8),
                        fontSize = 8.5.sp
                    )
                }
                Text(
                    "${trip.distanceKm} ${config.distanceUnit} · ${trip.durationMinutes.toInt()} min",
                    color = Color(0xFFCBD5E1),
                    fontSize = 10.5.sp
                )
            }

            if (!compact && (trip.origin.isNotBlank() || trip.destination.isNotBlank())) {
                Text(
                    "${trip.origin.ifBlank { "—" }} → ${trip.destination.ifBlank { "—" }}",
                    color = Color(0xFF94A3B8),
                    fontSize = 10.sp
                )
            }

            if (trip.actualCollectedFare != null) {
                Text(
                    "Ofrecido: ${CurrencyFormatter.format(trip.grossFare, config)}" +
                        (trip.fareDifference?.let { " · dif. ${CurrencyFormatter.format(it, config)}" } ?: ""),
                    color = Color(0xFF38BDF8),
                    fontSize = 10.sp
                )
            }

            val isManualDuplicate = TripLifecycle.isUnresolvedManualDuplicate(trip)
            if (trip.needsReview || isManualDuplicate) {
                Spacer(modifier = Modifier.height(5.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = Color(0xFFF59E0B), modifier = Modifier.size(13.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (isManualDuplicate) {
                            "Posible duplicado del viaje #${trip.matchedTripId}. Resolvé en Pendientes o en la ficha."
                        } else {
                            "Requiere revisión: aceptada sin asignación confirmada."
                        },
                        color = Color(0xFFFCD34D),
                        fontSize = 9.5.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(9.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (showPendingActions) {
                    ActionChip("ACEPTAR", Color(0xFF00E676)) {
                        onTransition(OfferState.ACTIVO.name, null, "Aceptada desde Viajes (ASIGNADO)")
                    }
                    ActionChip("RECHAZAR", Color(0xFFEF4444)) {
                        onTransition(OfferState.RECHAZADA.name, null, "Rechazada desde Viajes")
                    }
                    ActionChip("Expiró", Color(0xFFF97316)) {
                        onTransition(OfferState.EXPIRADA.name, null, "Oferta expirada o no tomada")
                    }
                } else {
                    when (OfferState.normalizeOrNull(trip.state)) {
                        OfferState.DETECTADA -> {
                            ActionChip("ACEPTAR", Color(0xFF00E676)) {
                                onTransition(OfferState.ACTIVO.name, null, "Aceptada desde Viajes (ASIGNADO)")
                            }
                            ActionChip("Rechazar", Color(0xFF64748B)) {
                                onTransition(OfferState.RECHAZADA.name, null, "Oferta rechazada")
                            }
                            ActionChip("Expirada", Color(0xFFF97316)) {
                                onTransition(OfferState.EXPIRADA.name, null, "Oferta expirada")
                            }
                        }
                        OfferState.ACTIVO -> {
                            ActionChip("Iniciar viaje", Color(0xFF22D3EE)) {
                                onTransition(OfferState.EN_CURSO.name, null, "Viaje iniciado")
                            }
                            ActionChip("Finalizar", Color(0xFF00E676), onFinalize)
                            ActionChip("NO ASIGNADO", Color(0xFFF97316)) {
                                onTransition(OfferState.NO_ASIGNADA.name, null, "No se asignó")
                            }
                            ActionChip("Cancelado", Color(0xFFEF4444)) {
                                onTransition(OfferState.CANCELADA.name, null, "Cancelado después de aceptar")
                            }
                        }
                        OfferState.EN_CURSO -> {
                            ActionChip("Finalizar", Color(0xFF00E676), onFinalize)
                            ActionChip("NO ASIGNADO", Color(0xFFF97316)) {
                                onTransition(OfferState.NO_ASIGNADA.name, null, "No se asignó")
                            }
                            ActionChip("Cancelado", Color(0xFFEF4444)) {
                                onTransition(OfferState.CANCELADA.name, null, "Cancelado en curso")
                            }
                        }
                        OfferState.FINALIZADO -> {
                            ActionChip("Confirmar cobro", Color(0xFF38BDF8), onCollect)
                        }
                        else -> Unit
                    }
                }
                ActionChip("Historial", Color(0xFF64748B), onHistory)
                ActionChip("Corregir", Color(0xFF64748B), onCorrect)
            }
        }
    }
}

@Composable
private fun ActionChip(label: String, color: Color, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.65f)),
        modifier = Modifier.clickable { onClick() }
    ) {
        Text(
            label,
            color = color,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
        )
    }
}

@Composable
private fun StateEventRow(event: TripStateEvent) {
    val time = remember(event.changedAt) {
        SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(event.changedAt))
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF0F172A), RoundedCornerShape(8.dp))
            .padding(8.dp)
    ) {
        Text(
            "${labelFor(event.fromState.ifBlank { "—" })} → ${labelFor(event.toState)}",
            color = stateColor(event.toState),
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            "$time · ${event.source} · ${if (event.isManual) "manual" else "automático"}",
            color = Color(0xFF94A3B8),
            fontSize = 9.5.sp
        )
        if (event.note.isNotBlank()) {
            Text(event.note, color = Color(0xFFCBD5E1), fontSize = 9.5.sp)
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = Color(0xFF94A3B8), fontSize = 10.sp)
        Text(
            value,
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.SummaryPill(label: String, count: Int, color: Color) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = color.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.55f)),
        modifier = Modifier.weight(1f)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 7.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("$count", color = color, fontSize = 16.sp, fontWeight = FontWeight.Black)
            Text(label, color = Color(0xFFCBD5E1), fontSize = 8.5.sp, maxLines = 1)
        }
    }
}

@Composable
private fun EmptyHint(text: String) {
    Text(
        text,
        color = Color(0xFF64748B),
        fontSize = 10.5.sp,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
    )
}

private fun labelFor(state: String): String = when (OfferState.normalizeOrNull(state)) {
    OfferState.DETECTADA -> "Detectada"
    OfferState.ACTIVO -> "ASIGNADO"
    OfferState.EN_CURSO -> "En curso"
    OfferState.FINALIZADO -> "Finalizado"
    OfferState.RECHAZADA -> "Rechazada"
    OfferState.EXPIRADA -> "Expirada"
    OfferState.CANCELADA -> "Cancelada"
    OfferState.NO_ASIGNADA -> "NO ASIGNADO"
    null -> state.ifBlank { "Sin estado" }
}

private fun stateColor(state: String): Color = when (OfferState.normalizeOrNull(state)) {
    OfferState.DETECTADA -> Color(0xFF38BDF8)
    OfferState.ACTIVO -> Color(0xFFF59E0B)
    OfferState.EN_CURSO -> Color(0xFF34D399)
    OfferState.FINALIZADO -> Color(0xFF00E676)
    OfferState.RECHAZADA, OfferState.CANCELADA -> Color(0xFFEF4444)
    OfferState.NO_ASIGNADA -> Color(0xFFF97316)
    OfferState.EXPIRADA -> Color(0xFF64748B)
    null -> Color(0xFF94A3B8)
}
