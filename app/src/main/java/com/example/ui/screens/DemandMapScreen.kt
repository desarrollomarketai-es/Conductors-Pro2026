package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.TripRecord
import com.example.domain.CurrencyFormatter
import com.example.domain.analytics.MapAdvancedFilter
import com.example.domain.analytics.PlatformGroup
import com.example.domain.analytics.StatsPeriod
import com.example.domain.analytics.TimeSlotFilter
import com.example.domain.analytics.TripFilter
import com.example.domain.geo.GeoLocationHelper
import com.example.domain.geo.ManualZoneCatalog
import com.example.domain.geo.RealDriverFix
import com.example.domain.geo.SmartMapStyleProvider
import com.example.domain.geo.TripGeoStatus
import com.example.domain.geo.ZoneAnalytics
import com.example.hub.engine.TripLifecycle
import com.example.ui.components.MapFilterBar
import com.example.ui.components.SmartMapView
import com.example.ui.viewmodel.AppViewModel
import org.maplibre.android.geometry.LatLng

@Composable
fun DemandMapScreen(
    viewModel: AppViewModel,
    onInspectTrip: (TripRecord) -> Unit
) {
    val context = LocalContext.current
    val trips by viewModel.trips.collectAsState()
    val config by viewModel.config.collectAsState()
    val allRoutePoints by viewModel.allRoutePoints.collectAsState()
    val gpsRecordingEnabled by viewModel.gpsRecordingEnabled.collectAsState()
    val gpsLocationState by viewModel.gpsLocationState.collectAsState()

    var hasLocationPerm by remember {
        mutableStateOf(GeoLocationHelper.hasLocationPermission(context))
    }
    var liveDriverFix by remember { mutableStateOf<RealDriverFix?>(null) }
    var manualZoneChoice by remember {
        mutableStateOf(ManualZoneCatalog.defaultForCountry(config.countryCode))
    }
    var showZoneDropdown by remember { mutableStateOf(false) }

    var platformFilter by remember { mutableStateOf("TODAS") }
    var periodFilter by remember { mutableStateOf(StatsPeriod.ALL_TIME) }
    var daysFilter by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var hourFilter by remember { mutableStateOf(TimeSlotFilter.ALL) }
    var showHeatmap by remember { mutableStateOf(false) }
    var showRoutes by remember { mutableStateOf(true) }
    var showTripPoints by remember { mutableStateOf(true) }
    var showFilters by remember { mutableStateOf(false) }
    var isGeocoding by remember { mutableStateOf(false) }
    var lastGeocodeSummary by remember { mutableStateOf<String?>(null) }
    var selectedMapTrip by remember { mutableStateOf<TripRecord?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasLocationPerm = results.values.any { it }
        if (hasLocationPerm) {
            liveDriverFix = GeoLocationHelper.getRealDriverLocation(context)
        }
    }

    DisposableEffect(hasLocationPerm) {
        if (!hasLocationPerm) {
            return@DisposableEffect object : androidx.compose.runtime.DisposableEffectResult {
                override fun dispose() {}
            }
        }
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val listener = object : LocationListener {
            override fun onLocationChanged(loc: Location) {
                liveDriverFix = RealDriverFix(
                    lat = loc.latitude,
                    lng = loc.longitude,
                    accuracyMeters = loc.accuracy,
                    timestamp = loc.time,
                    provider = loc.provider ?: "gps"
                )
            }
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        }

        try {
            liveDriverFix = GeoLocationHelper.getRealDriverLocation(context)
            lm?.requestLocationUpdates(LocationManager.GPS_PROVIDER, 4000L, 5f, listener)
            lm?.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 4000L, 5f, listener)
        } catch (_: SecurityException) {}

        onDispose {
            runCatching { lm?.removeUpdates(listener) }
        }
    }

    val tripFilter = remember(periodFilter, platformFilter) {
        TripFilter(
            period = periodFilter,
            platforms = if (platformFilter == "TODAS") emptySet() else setOf(PlatformGroup.from(platformFilter))
        )
    }
    val advFilter = remember(daysFilter, hourFilter) {
        MapAdvancedFilter(daysOfWeek = daysFilter, hourSlot = hourFilter)
    }

    // Todos los viajes activos deben conservar su clasificación de recorrido activo.
    // No limitarlo al primero de la cola: puede haber viajes encadenados/asignados
    // que ya tengan puntos GPS persistidos y deben llegar al mapa con su propio ID.
    val activeTripIds = remember(trips) {
        TripLifecycle.activeTrips(trips)
            .asSequence()
            .map { it.id }
            .filter { it > 0L }
            .toSet()
    }

    val mapData = remember(trips, allRoutePoints, activeTripIds, tripFilter, advFilter) {
        SmartMapStyleProvider.filterTripsAndRoutes(
            allTrips = trips,
            allRoutePoints = allRoutePoints,
            activeTripIds = activeTripIds,
            tripFilter = tripFilter,
            advancedFilter = advFilter
        )
    }

    val routePointsByTripId = remember(allRoutePoints) {
        allRoutePoints.groupBy { it.tripId }
    }

    val coverage = remember(mapData.trips, routePointsByTripId) {
        SmartMapStyleProvider.summarizeCoverage(mapData.trips, routePointsByTripId)
    }

    val zoneAnalysis = remember(mapData.trips, routePointsByTripId) {
        ZoneAnalytics.analyze(mapData.trips, routePointsByTripId)
    }

    val triggerGeocode = {
        if (!isGeocoding) {
            isGeocoding = true
            lastGeocodeSummary = null
            viewModel.geocodePendingTrips { result ->
                isGeocoding = false
                val msg = when {
                    result.resolved > 0 ->
                        "Se ubicaron ${result.resolved} de ${result.attempted} direcciones por geocodificación (sin ruta GPS)."
                    result.attempted > 0 ->
                        "No se pudieron resolver direcciones (${result.attempted} intentos). Verificá conexión."
                    result.skippedNoAddress > 0 ->
                        "${result.skippedNoAddress} viajes no tienen dirección válida para ubicar."
                    else ->
                        "No hay direcciones pendientes de geocodificar."
                }
                lastGeocodeSummary = msg
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF101D35))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Cabecera compacta: estado GPS y zona manual
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
            border = BorderStroke(1.dp, Color(0xFF263B56)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Mapa de Demanda y Recorridos",
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.1.sp
                        )
                        val routeStateLabel = when (gpsLocationState.status) {
                            com.example.domain.geo.TripLocationStatus.RECORDING ->
                                "grabando (${gpsLocationState.recordedPointsForTrip} pts)"
                            com.example.domain.geo.TripLocationStatus.PAUSED ->
                                "en pausa (${gpsLocationState.recordedPointsForTrip} pts)"
                            com.example.domain.geo.TripLocationStatus.WAITING_TRIP ->
                                "esperando viaje activo"
                            com.example.domain.geo.TripLocationStatus.NO_PROVIDER ->
                                "GPS del teléfono apagado"
                            com.example.domain.geo.TripLocationStatus.START_BLOCKED ->
                                "bloqueada por Android"
                            com.example.domain.geo.TripLocationStatus.PERMISSION_MISSING ->
                                "sin permiso GPS"
                            com.example.domain.geo.TripLocationStatus.STOPPED ->
                                if (gpsRecordingEnabled) "lista (esperando viaje)" else "apagada"
                        }
                        val gpsStatus = when {
                            liveDriverFix != null ->
                                "GPS en vivo (${liveDriverFix!!.accuracyMeters.toInt()}m) · Ruta: $routeStateLabel"
                            hasLocationPerm ->
                                "Buscando señal GPS · Ruta: $routeStateLabel"
                            else ->
                                "Sin permiso GPS · Centro manual: ${manualZoneChoice.label}"
                        }
                        val gpsStatusColor = when (gpsLocationState.status) {
                            com.example.domain.geo.TripLocationStatus.RECORDING -> Color(0xFF00E676)
                            com.example.domain.geo.TripLocationStatus.START_BLOCKED,
                            com.example.domain.geo.TripLocationStatus.NO_PROVIDER,
                            com.example.domain.geo.TripLocationStatus.PERMISSION_MISSING -> Color(0xFFF59E0B)
                            else -> if (liveDriverFix != null) Color(0xFF00E676) else Color(0xFFFF9800)
                        }
                        Text(
                            text = gpsStatus,
                            color = gpsStatusColor,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    if (liveDriverFix == null) {
                        Button(
                            onClick = {
                                if (!hasLocationPerm) {
                                    permissionLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.ACCESS_FINE_LOCATION,
                                            Manifest.permission.ACCESS_COARSE_LOCATION
                                        )
                                    )
                                } else {
                                    liveDriverFix = GeoLocationHelper.getRealDriverLocation(context)
                                    if (liveDriverFix == null) {
                                        Toast.makeText(
                                            context,
                                            "Asegurate de activar el GPS en el dispositivo",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B)),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text("Activar GPS", color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                val showServiceControls = gpsRecordingEnabled && (
                    gpsLocationState.status == com.example.domain.geo.TripLocationStatus.RECORDING ||
                        gpsLocationState.status == com.example.domain.geo.TripLocationStatus.PAUSED ||
                        gpsLocationState.status == com.example.domain.geo.TripLocationStatus.NO_PROVIDER ||
                        gpsLocationState.status == com.example.domain.geo.TripLocationStatus.START_BLOCKED
                    )
                if (showServiceControls) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val isPaused = gpsLocationState.status == com.example.domain.geo.TripLocationStatus.PAUSED
                        val isBlocked = gpsLocationState.status == com.example.domain.geo.TripLocationStatus.START_BLOCKED
                        Text(
                            text = gpsLocationState.message
                                ?: if (gpsLocationState.activePlatform.isNotBlank()) {
                                    "Viaje ${gpsLocationState.activePlatform} · ${gpsLocationState.recordedPointsForTrip} pts reales"
                                } else {
                                    "Servicio GPS activo"
                                },
                            color = if (isBlocked) Color(0xFFFDE68A) else Color(0xFFCBD5E1),
                            fontSize = 10.sp,
                            maxLines = 2,
                            modifier = Modifier.weight(1f)
                        )
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isPaused || isBlocked) Color(0xFF064E3B) else Color(0xFF1E293B),
                            border = BorderStroke(1.dp, if (isPaused || isBlocked) Color(0xFF00E676) else Color(0xFF334155)),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable {
                                    if (isPaused || isBlocked) viewModel.resumeGpsTracking() else viewModel.pauseGpsTracking()
                                }
                                .testTag("map_gps_toggle_pause_button")
                        ) {
                            Text(
                                text = if (isPaused || isBlocked) "Reanudar" else "Pausar",
                                color = if (isPaused || isBlocked) Color(0xFF00E676) else Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFF3F1D24),
                            border = BorderStroke(1.dp, Color(0xFFEF4444)),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable { viewModel.stopGpsTracking() }
                                .testTag("map_gps_stop_button")
                        ) {
                            Text(
                                text = "Detener",
                                color = Color(0xFFFCA5A5),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                if (liveDriverFix == null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Zona manual:", color = Color(0xFF94A3B8), fontSize = 11.sp)
                        Box {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color(0xFF1E293B),
                                border = BorderStroke(1.dp, Color(0xFF334155)),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clickable { showZoneDropdown = true }
                                    .testTag("map_manual_zone_selector")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        manualZoneChoice.label,
                                        color = Color.White,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Icon(
                                        Icons.Default.ArrowDropDown,
                                        contentDescription = "Elegir zona manual",
                                        tint = Color(0xFF38BDF8),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                            DropdownMenu(
                                expanded = showZoneDropdown,
                                onDismissRequest = { showZoneDropdown = false }
                            ) {
                                ManualZoneCatalog.zones.forEach { zone ->
                                    DropdownMenuItem(
                                        text = { Text(zone.label, fontSize = 12.sp) },
                                        onClick = {
                                            manualZoneChoice = zone
                                            showZoneDropdown = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Fila rápida de estado geográfico + toggle de filtros + geocodificación
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (showFilters) Color(0xFF1E3A5F) else Color(0xFF0F172A),
                border = BorderStroke(1.dp, if (showFilters) Color(0xFF38BDF8) else Color(0xFF1E293B)),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clickable { showFilters = !showFilters }
                    .testTag("map_filters_toggle")
            ) {
                Text(
                    text = if (showFilters) "Ocultar filtros" else "Filtros · ${periodLabel(periodFilter)}",
                    color = if (showFilters) Color(0xFF38BDF8) else Color.White,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }

            if (coverage.pendingGeocode > 0 || isGeocoding) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFF1E293B),
                    border = BorderStroke(1.dp, if (isGeocoding) Color(0xFFF59E0B) else Color(0xFF38BDF8)),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable(enabled = !isGeocoding) { triggerGeocode() }
                        .testTag("map_quick_geocode_button")
                ) {
                    Text(
                        text = if (isGeocoding) "Ubicando..." else "Ubicar dir. (${coverage.pendingGeocode})",
                        color = if (isGeocoding) Color(0xFFF59E0B) else Color(0xFF38BDF8),
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            Text(
                text = "${coverage.totalMapped}/${coverage.totalFiltered} en mapa",
                color = if (coverage.totalMapped > 0) Color(0xFF00E676) else Color(0xFFF59E0B),
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold
            )
        }

        // Resumen honesto de cobertura por origen de datos
        Text(
            text = buildCoverageText(coverage),
            color = Color(0xFF94A3B8),
            fontSize = 10.sp,
            modifier = Modifier.testTag("map_coverage_summary")
        )

        lastGeocodeSummary?.let { summary ->
            Text(
                text = summary,
                color = Color(0xFF38BDF8),
                fontSize = 10.sp
            )
        }

        if (showFilters) {
            MapFilterBar(
                selectedPlatform = platformFilter,
                onPlatformSelected = { platformFilter = it },
                selectedPeriod = periodFilter,
                onPeriodSelected = { periodFilter = it },
                selectedDays = daysFilter,
                onToggleDay = { day ->
                    daysFilter = if (day in daysFilter) daysFilter - day else daysFilter + day
                },
                selectedHourSlot = hourFilter,
                onHourSlotSelected = { hourFilter = it },
                showHeatmap = showHeatmap,
                showRoutes = showRoutes,
                showTripPoints = showTripPoints,
                onToggleRoutes = { showRoutes = !showRoutes },
                onToggleTripPoints = { showTripPoints = !showTripPoints },
                heatmapCount = zoneAnalysis.heatmapPoints.size,
                onToggleHeatmap = { showHeatmap = !showHeatmap },
                pendingGeocodeCount = coverage.pendingGeocode,
                isGeocoding = isGeocoding,
                onGeocodePending = triggerGeocode
            )
        }

        // Mapa principal
        Box(modifier = Modifier.weight(1f)) {
            SmartMapView(
                trips = mapData.trips,
                activeRoutePoints = mapData.activeRoutePoints,
                historicalRoutePoints = mapData.historicalRoutePoints,
                selectedTripId = selectedMapTrip?.id,
                onTripSelected = { trip -> selectedMapTrip = trip },
                heatmapPoints = zoneAnalysis.heatmapPoints,
                showHeatmap = showHeatmap,
                showRoutes = showRoutes,
                showTripPoints = showTripPoints,
                manualCenter = LatLng(manualZoneChoice.lat, manualZoneChoice.lng),
                manualZoom = manualZoneChoice.defaultZoom,
                modifier = Modifier.fillMaxSize()
            )
        }

        if (coverage.totalFiltered > 0 && coverage.totalMapped == 0) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color(0xFF1E293B),
                border = BorderStroke(1.dp, Color(0xFFF59E0B)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (coverage.pendingGeocode > 0) {
                        "Ningún viaje del filtro tiene coordenadas todavía. Tocá \"Ubicar dir.\" para geocodificar direcciones reales (sin ruta GPS), o activá la grabación GPS en Ajustes."
                    } else {
                        "Los viajes del filtro no tienen coordenadas ni puntos GPS reales guardados. No se dibujan rutas inventadas."
                    },
                    color = Color(0xFFFDE68A),
                    fontSize = 10.5.sp,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        if (zoneAnalysis.topProfitableZones.isNotEmpty()) {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                border = BorderStroke(1.dp, Color(0xFF263B56)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        "Zonas más rentables (coordenadas reales)",
                        color = Color(0xFF38BDF8),
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    val topZone = zoneAnalysis.topProfitableZones.maxByOrNull { it.revenuePerKm }
                    if (topZone != null) {
                        Text(
                            text = "${topZone.label}: ${CurrencyFormatter.format(topZone.revenuePerKm, config)}/${config.distanceUnit} (${topZone.completedTrips} finalizados)",
                            color = Color(0xFF00E676),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        selectedMapTrip?.let { trip ->
            val geoSummary = SmartMapStyleProvider.describeTripGeo(
                trip,
                routePointsByTripId[trip.id].orEmpty()
            )
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF14243A)),
                border = BorderStroke(1.dp, Color(0xFF2DD4BF)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "${trip.platform} · ${CurrencyFormatter.format(trip.actualCollectedFare ?: trip.grossFare, config)}",
                            color = Color.White,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "${trip.origin} → ${trip.destination}",
                            color = Color(0xFFCBD5E1),
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            geoSummary.detailLabel,
                            color = when (geoSummary.status) {
                                TripGeoStatus.GPS_ROUTE -> Color(0xFF00E676)
                                TripGeoStatus.GPS_SINGLE_POINT -> Color(0xFF14B8A6)
                                TripGeoStatus.ORIGIN_DEST_COORDS -> Color(0xFF38BDF8)
                                TripGeoStatus.DETECTION_FIX_ONLY -> Color(0xFFF59E0B)
                                TripGeoStatus.NONE -> Color(0xFF94A3B8)
                            },
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(
                            onClick = { onInspectTrip(trip) },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.testTag("map_inspect_trip_button")
                        ) {
                            Text("Ver", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = { selectedMapTrip = null },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF334155)),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text("✕", color = Color.White, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}

private fun periodLabel(period: StatsPeriod): String = when (period) {
    StatsPeriod.TODAY -> "HOY"
    StatsPeriod.YESTERDAY -> "AYER"
    StatsPeriod.WEEK -> "SEMANA"
    StatsPeriod.PREVIOUS_WEEK -> "SEM. ANT."
    StatsPeriod.MONTH -> "MES"
    StatsPeriod.ALL_TIME -> "TODO"
    StatsPeriod.CUSTOM -> "RANGO"
    StatsPeriod.STRATEGY, StatsPeriod.LIVE_OCR -> "FILTRO"
}

private fun buildCoverageText(summary: com.example.domain.geo.MapCoverageSummary): String {
    if (summary.totalFiltered == 0) return "No hay viajes en este filtro."
    return buildList {
        add("Rutas GPS: ${summary.withGpsRoute}")
        if (summary.withSingleGpsPoint > 0) add("GPS 1p: ${summary.withSingleGpsPoint}")
        add("Dir. geo/manual: ${summary.withOriginDestCoords}")
        add("Detección: ${summary.withDetectionFixOnly}")
        add("Sin coords: ${summary.withoutGeo}")
    }.joinToString(" · ")
}
