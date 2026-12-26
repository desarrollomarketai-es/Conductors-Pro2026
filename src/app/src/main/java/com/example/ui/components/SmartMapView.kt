package com.example.ui.components

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.location.Location
import android.location.LocationManager
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.model.TripRecord
import com.example.data.model.TripRoutePoint
import com.example.domain.geo.GeoDataSource
import com.example.domain.geo.GeoProjection
import com.example.domain.geo.HeatmapPoint
import com.example.domain.geo.MapMarkerType
import com.example.domain.geo.MapThemeStyle
import com.example.domain.geo.SmartMapStyleProvider
import org.maplibre.android.annotations.IconFactory
import org.maplibre.android.annotations.Marker
import org.maplibre.android.annotations.MarkerOptions
import org.maplibre.android.annotations.PolylineOptions
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression.color
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.expressions.Expression.interpolate
import org.maplibre.android.style.expressions.Expression.linear
import org.maplibre.android.style.expressions.Expression.stop
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.circleBlur
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleOpacity
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.visibility
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

private const val HEATMAP_SOURCE_ID = "heatmap-source"
private const val HEATMAP_LAYER_ID = "heatmap-layer"

/**
 * Componente de Mapa Inteligente Real implementado sobre MapLibre Native SDK.
 *
 * Optimizaciones y reglas de integridad (Etapa A):
 * - Separa la carga del estilo (`map.setStyle`) de la actualización de marcadores,
 *   polilíneas y mapa de calor para evitar recargar todo el mapa al cambiar datos.
 * - Diferencia visualmente: coordenadas guardadas, direcciones geocodificadas
 *   (borde discontinuo ámbar), puntos GPS reales y ubicación puntual de detección.
 * - Solo traza polilíneas cuando existen >= 2 puntos GPS reales del mismo viaje.
 */
@Composable
fun SmartMapView(
    trips: List<TripRecord>,
    activeRoutePoints: List<TripRoutePoint>,
    selectedTripId: Long?,
    onTripSelected: (TripRecord) -> Unit,
    modifier: Modifier = Modifier,
    historicalRoutePoints: List<TripRoutePoint> = emptyList(),
    heatmapPoints: List<HeatmapPoint> = emptyList(),
    showHeatmap: Boolean = false,
    showRoutes: Boolean = true,
    showTripPoints: Boolean = true,
    manualCenter: LatLng? = null,
    manualZoom: Double = 12.2
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var maplibreMapInstance by remember { mutableStateOf<MapLibreMap?>(null) }
    var currentMapStyle by remember { mutableStateOf(MapThemeStyle.DARK_MODE) }
    var loadedStyle by remember { mutableStateOf<Style?>(null) }
    var styleRequestToken by remember { mutableIntStateOf(0) }
    var lastDriverLocation by remember { mutableStateOf<Location?>(null) }
    // El encuadre automático se aplica una sola vez cuando aparecen datos reales.
    // Así, cambiar filtros visuales o seleccionar un viaje no roba el control de la cámara.
    var hasInitialCameraFrame by remember { mutableStateOf(false) }

    val defaultCenter = remember { LatLng(-34.6037, -58.3816) }

    fun getDriverLocation(): Location? {
        val hasFine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) return null

        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val gps = try { lm.getLastKnownLocation(LocationManager.GPS_PROVIDER) } catch (_: Exception) { null }
        val net = try { lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) } catch (_: Exception) { null }
        return when {
            gps != null && net != null -> if (gps.time >= net.time) gps else net
            gps != null -> gps
            else -> net
        }
    }

    LaunchedEffect(Unit) {
        lastDriverLocation = getDriverLocation()
    }

    val mapView = remember {
        MapView(context).apply {
            getMapAsync { map ->
                maplibreMapInstance = map
                map.uiSettings.isAttributionEnabled = false
                map.uiSettings.isLogoEnabled = false
                map.uiSettings.isCompassEnabled = true
                map.uiSettings.isRotateGesturesEnabled = true
                map.uiSettings.isTiltGesturesEnabled = false
            }
        }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        var isDestroyed = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> {
                    mapView.onResume()
                    lastDriverLocation = getDriverLocation()
                }
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> {
                    if (!isDestroyed) {
                        isDestroyed = true
                        mapView.onDestroy()
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (!isDestroyed) {
                isDestroyed = true
                mapView.onDestroy()
            }
        }
    }

    // 1) Carga de estilo: SOLO cuando cambia la instancia del mapa o el tema día/noche.
    LaunchedEffect(maplibreMapInstance, currentMapStyle) {
        val map = maplibreMapInstance ?: return@LaunchedEffect
        val token = styleRequestToken + 1
        styleRequestToken = token
        loadedStyle = null
        map.setStyle(SmartMapStyleProvider.getStyleUrl(currentMapStyle)) { style ->
            if (styleRequestToken == token) {
                loadedStyle = style
            }
        }
    }

    // 2) Actualización incremental de capas, marcadores y polilíneas SIN recargar el estilo.
    LaunchedEffect(
        maplibreMapInstance,
        loadedStyle,
        trips,
        activeRoutePoints,
        historicalRoutePoints,
        heatmapPoints,
        showHeatmap,
        showRoutes,
        showTripPoints,
        selectedTripId,
        manualCenter,
        manualZoom
    ) {
        val map = maplibreMapInstance ?: return@LaunchedEffect
        val style = loadedStyle ?: return@LaunchedEffect
        if (!style.isFullyLoaded) return@LaunchedEffect

        map.clear()
        val iconFactory = IconFactory.getInstance(context)
        val markerTripMap = mutableMapOf<Marker, TripRecord>()
        val latLngBoundsBuilder = LatLngBounds.Builder()
        // Solo los datos del mapa (viajes/GPS/calor) participan del encuadre.
        // La ubicación actual del conductor se dibuja, pero no debe alejar el zoom
        // cuando está lejos de los viajes históricos.
        var mapDataPointsCount = 0

        // 0. Capa de mapa de calor actualizada in-place
        try {
            val features = if (showHeatmap) {
                heatmapPoints
                    .filter { GeoProjection.isValidCoordinate(it.lat, it.lng) }
                    .map { hp ->
                        Feature.fromGeometry(Point.fromLngLat(hp.lng, hp.lat)).apply {
                            addNumberProperty("weight", hp.weight.coerceIn(0.1, 1.5))
                        }
                    }
            } else {
                emptyList()
            }

            val collection = FeatureCollection.fromFeatures(features)
            val existingSource = style.getSourceAs<GeoJsonSource>(HEATMAP_SOURCE_ID)
            if (existingSource != null) {
                existingSource.setGeoJson(collection)
            } else if (features.isNotEmpty()) {
                style.addSource(GeoJsonSource(HEATMAP_SOURCE_ID, collection))
            }

            val existingLayer = style.getLayer(HEATMAP_LAYER_ID)
            if (features.isNotEmpty()) {
                if (existingLayer == null) {
                    val heatLayer = CircleLayer(HEATMAP_LAYER_ID, HEATMAP_SOURCE_ID).withProperties(
                        circleRadius(
                            interpolate(
                                linear(),
                                get("weight"),
                                stop(0.3, 18f),
                                stop(1.0, 32f)
                            )
                        ),
                        circleColor(
                            interpolate(
                                linear(),
                                get("weight"),
                                stop(0.3, color(0xFFF59E0B.toInt())),
                                stop(0.75, color(0xFFF97316.toInt())),
                                stop(1.0, color(0xFFEF4444.toInt()))
                            )
                        ),
                        circleOpacity(0.42f),
                        circleBlur(0.85f),
                        visibility(Property.VISIBLE)
                    )
                    style.addLayer(heatLayer)
                } else {
                    existingLayer.setProperties(visibility(Property.VISIBLE))
                }
                heatmapPoints.forEach { hp ->
                    if (GeoProjection.isValidCoordinate(hp.lat, hp.lng)) {
                        latLngBoundsBuilder.include(LatLng(hp.lat, hp.lng))
                        mapDataPointsCount++
                    }
                }
            } else {
                existingLayer?.setProperties(visibility(Property.NONE))
            }
        } catch (_: Throwable) {
            // Si la capa GPU no está lista, los marcadores y rutas siguen funcionando.
        }

        // 1. Marcador actual del conductor (si hay GPS real disponible)
        val driverLoc = getDriverLocation() ?: lastDriverLocation
        if (driverLoc != null && GeoProjection.isValidCoordinate(driverLoc.latitude, driverLoc.longitude)) {
            val driverLatLng = LatLng(driverLoc.latitude, driverLoc.longitude)
            val driverIcon = iconFactory.fromBitmap(createDriverMarkerBitmap(context))
            map.addMarker(
                MarkerOptions()
                    .position(driverLatLng)
                    .title("Tu ubicación actual")
                    .snippet("Precisión: ${driverLoc.accuracy.toInt()}m")
                    .icon(driverIcon)
            )
            // No agregar la posición actual al bounds histórico: puede estar
            // a muchos kilómetros y reducir innecesariamente el zoom de los viajes.
        }

        // 2. Agrupar puntos GPS reales por viaje para marcadores parciales
        val allVisibleRoutePoints = activeRoutePoints + historicalRoutePoints
        val routePointsByTripId = allVisibleRoutePoints
            .filter { it.tripId > 0L && GeoProjection.isValidCoordinate(it.lat, it.lng) }
            .groupBy { it.tripId }

        // 3. Marcadores diferenciados según origen del dato
        val markers = if (showTripPoints) {
            SmartMapStyleProvider.extractMarkers(
                trips = trips,
                routePointsByTripId = routePointsByTripId,
                includePartialMarkers = true
            )
        } else emptyList()
        val tripsById = trips.associateBy { it.id }
        markers.forEach { m ->
            val trip = tripsById[m.tripId]
            val latLng = LatLng(m.lat, m.lng)
            val isSelected = m.tripId == selectedTripId
            val bitmap = createTripMarkerBitmap(
                context = context,
                platform = m.platform,
                type = m.type,
                source = m.source,
                colorHex = m.colorHex,
                isSelected = isSelected
            )
            val addedMarker = map.addMarker(
                MarkerOptions()
                    .position(latLng)
                    .title(m.title)
                    .snippet(m.snippet)
                    .icon(iconFactory.fromBitmap(bitmap))
            )
            if (trip != null) {
                markerTripMap[addedMarker] = trip
            }
            latLngBoundsBuilder.include(latLng)
            mapDataPointsCount++
        }

        // 4. Polilíneas históricas: SOLO >= 2 puntos GPS reales del mismo viaje
        val activePolylines = if (showRoutes) {
            SmartMapStyleProvider.extractRealGpsPolylineSegments(activeRoutePoints)
        } else emptyMap()
        val historicalPolylines = if (showRoutes) {
            SmartMapStyleProvider.extractRealGpsPolylineSegments(historicalRoutePoints)
                .filterKeys { it !in activePolylines }
        } else emptyMap()

        historicalPolylines.forEach { (tripId, segments) ->
            val polyPoints = segments.flatten().map { LatLng(it.lat, it.lng) }
            val tripPlatform = tripsById[tripId]?.platform ?: ""
            val isTripSelected = tripId == selectedTripId
            val lineColor = when {
                isTripSelected -> 0xFFFFD700.toInt()
                tripPlatform.isNotBlank() -> SmartMapStyleProvider.colorForPlatform(tripPlatform)
                else -> 0xFF38BDF8.toInt()
            }
            segments.forEach { segment ->
                map.addPolyline(
                    PolylineOptions()
                        .addAll(segment.map { LatLng(it.lat, it.lng) })
                        .color(lineColor)
                        .width(if (isTripSelected) 5.5f else 3.8f)
                )
            }
            polyPoints.forEach {
                latLngBoundsBuilder.include(it)
                mapDataPointsCount++
            }
        }

        // 5. Polilínea del recorrido activo: SOLO >= 2 puntos GPS reales
        activePolylines.forEach { (tripId, segments) ->
            val polyPoints = segments.flatten().map { LatLng(it.lat, it.lng) }
            val tripPlatform = tripsById[tripId]?.platform.orEmpty()
            val isTripSelected = tripId == selectedTripId
            val lineColor = when {
                isTripSelected -> 0xFFFFD166.toInt()
                tripPlatform.isNotBlank() -> SmartMapStyleProvider.colorForPlatform(tripPlatform)
                else -> 0xFF2DD4BF.toInt()
            }
            segments.forEach { segment ->
                map.addPolyline(
                    PolylineOptions()
                        .addAll(segment.map { LatLng(it.lat, it.lng) })
                        .color(lineColor)
                        .width(if (isTripSelected) 6f else 4.5f)
                )
            }
            polyPoints.forEach {
                latLngBoundsBuilder.include(it)
                mapDataPointsCount++
            }
        }

        map.setOnMarkerClickListener { marker ->
            val clickedTrip = markerTripMap[marker]
            if (clickedTrip != null) {
                onTripSelected(clickedTrip)
                Toast.makeText(
                    context,
                    "${clickedTrip.platform}: ${clickedTrip.origin} → ${clickedTrip.destination}",
                    Toast.LENGTH_SHORT
                ).show()
                true
            } else {
                false
            }
        }

        // 6. Encuadre inicial: una sola vez, cuando ya existen coordenadas reales.
        // Las actualizaciones de filtros, capas y selección no deben recentrar el mapa:
        // el conductor conserva el zoom y la posición que eligió manualmente.
        if (!hasInitialCameraFrame) {
            try {
                if (mapDataPointsCount > 1) {
                    val bounds = latLngBoundsBuilder.build()
                    map.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, 80))
                    hasInitialCameraFrame = true
                } else if (mapDataPointsCount == 1) {
                    val target = when {
                        markers.isNotEmpty() -> LatLng(markers.first().lat, markers.first().lng)
                        heatmapPoints.isNotEmpty() -> LatLng(heatmapPoints.first().lat, heatmapPoints.first().lng)
                        else -> manualCenter ?: defaultCenter
                    }
                    map.animateCamera(CameraUpdateFactory.newLatLngZoom(target, 14.5))
                    hasInitialCameraFrame = true
                } else {
                    val target = when {
                        driverLoc != null && GeoProjection.isValidCoordinate(driverLoc.latitude, driverLoc.longitude) ->
                            LatLng(driverLoc.latitude, driverLoc.longitude)
                        manualCenter != null && GeoProjection.isValidCoordinate(manualCenter.latitude, manualCenter.longitude) ->
                            manualCenter
                        else -> defaultCenter
                    }
                    val zoom = if (driverLoc != null) 13.0 else manualZoom
                    map.setCameraPosition(CameraPosition.Builder().target(target).zoom(zoom).build())
                    // No marcar el encuadre como aplicado: esperamos viajes/GPS reales.
                }
            } catch (_: Exception) {
                val fallback = manualCenter ?: defaultCenter
                map.setCameraPosition(CameraPosition.Builder().target(fallback).zoom(12.0).build())
            }
        }
    }

    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF0B1422)),
        border = BorderStroke(1.2.dp, Color(0xFF29415E)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("smart_map_card")
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(6.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Color(0xFF070D18))
        ) {
            AndroidView(
                factory = { mapView },
                modifier = Modifier.fillMaxSize()
            )

            // Controles flotantes (área táctil mínima 48.dp)
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                MapControlFab(
                    icon = if (currentMapStyle == MapThemeStyle.DARK_MODE) Icons.Default.LightMode else Icons.Default.DarkMode,
                    contentDescription = "Cambiar estilo de mapa",
                    tag = "map_toggle_theme_button",
                    onClick = {
                        currentMapStyle = if (currentMapStyle == MapThemeStyle.DARK_MODE) {
                            MapThemeStyle.STREET_STANDARD
                        } else {
                            MapThemeStyle.DARK_MODE
                        }
                    }
                )
                MapControlFab(
                    icon = Icons.Default.MyLocation,
                    contentDescription = "Centrar en mi ubicación",
                    tag = "map_my_location_button",
                    tint = Color(0xFF00E676),
                    onClick = {
                        val loc = getDriverLocation()
                        if (loc != null && GeoProjection.isValidCoordinate(loc.latitude, loc.longitude)) {
                            maplibreMapInstance?.animateCamera(
                                CameraUpdateFactory.newLatLngZoom(LatLng(loc.latitude, loc.longitude), 15.5)
                            )
                            Toast.makeText(context, "Centrado en tu ubicación", Toast.LENGTH_SHORT).show()
                        } else if (manualCenter != null) {
                            maplibreMapInstance?.animateCamera(
                                CameraUpdateFactory.newLatLngZoom(manualCenter, manualZoom)
                            )
                            Toast.makeText(context, "Sin GPS: centrado en zona manual", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "Buscando señal GPS...", Toast.LENGTH_SHORT).show()
                        }
                    }
                )
                MapControlFab(
                    icon = Icons.Default.Add,
                    contentDescription = "Acercar mapa",
                    tag = "map_zoom_in_button",
                    onClick = { maplibreMapInstance?.animateCamera(CameraUpdateFactory.zoomIn()) }
                )
                MapControlFab(
                    icon = Icons.Default.Remove,
                    contentDescription = "Alejar mapa",
                    tag = "map_zoom_out_button",
                    onClick = { maplibreMapInstance?.animateCamera(CameraUpdateFactory.zoomOut()) }
                )
            }

            // Leyenda honesta diferenciando GPS real, geocodificación y detección puntual
            Surface(
                color = Color(0xE6101B2D),
                shape = RoundedCornerShape(topEnd = 8.dp),
                modifier = Modifier.align(Alignment.BottomStart)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    LegendDot(Color(0xFF00E676), "GPS real")
                    LegendDot(Color(0xFF38BDF8), "Dir. geo", dashedBorder = true)
                    LegendDot(Color(0xFFF59E0B), "Detec.")
                    LegendDot(Color(0xFFFFD700), "Dest.")
                }
            }
        }
    }
}

@Composable
private fun MapControlFab(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tag: String,
    tint: Color = Color.White,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable { onClick() }
            .testTag(tag)
    ) {
        Surface(
            shape = CircleShape,
            color = Color(0xF2122033),
            border = BorderStroke(1.dp, Color(0xFF45617F)),
            modifier = Modifier.size(40.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = tint,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String, dashedBorder: Boolean = false) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(if (dashedBorder) color.copy(alpha = 0.55f) else color, CircleShape)
        )
        Text(label, color = Color(0xFFCBD5E1), fontSize = 8.5.sp, fontWeight = FontWeight.Bold)
    }
}

private fun createDriverMarkerBitmap(context: Context): Bitmap {
    val size = (34 * context.resources.displayMetrics.density).toInt()
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    paint.color = 0x4400E676
    paint.style = Paint.Style.FILL
    canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)

    paint.color = 0xFFFFFFFF.toInt()
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 2.5f * context.resources.displayMetrics.density
    canvas.drawCircle(size / 2f, size / 2f, size * 0.32f, paint)

    paint.color = 0xFF00E676.toInt()
    paint.style = Paint.Style.FILL
    canvas.drawCircle(size / 2f, size / 2f, size * 0.30f, paint)
    return bitmap
}

/**
 * Genera marcadores visualmente distintos según origen:
 * - GPS real (inicio/fin): círculo verde / marcador cuadrado teal sólido.
 * - Dirección geocodificada: borde discontinuo ámbar para no confundirla con GPS real.
 * - Coordenada guardada/manual: borde blanco sólido.
 * - Fijación de detección: rombo translúcido ámbar (sin ruta ni dirección).
 */
private fun createTripMarkerBitmap(
    context: Context,
    platform: String,
    type: MapMarkerType,
    source: GeoDataSource,
    colorHex: Int,
    isSelected: Boolean
): Bitmap {
    val density = context.resources.displayMetrics.density
    val size = ((if (isSelected) 36 else 30) * density).toInt()
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val cx = size / 2f
    val cy = size / 2f
    val radius = size / 2f - 2.5f * density

    if (type == MapMarkerType.TRIP_DETECTION_FIX) {
        val diamond = Path().apply {
            moveTo(cx, cy - radius)
            lineTo(cx + radius, cy)
            lineTo(cx, cy + radius)
            lineTo(cx - radius, cy)
            close()
        }
        paint.color = 0xAA1E293B.toInt()
        paint.style = Paint.Style.FILL
        canvas.drawPath(diamond, paint)

        paint.color = if (isSelected) 0xFFFFD700.toInt() else 0xFFF59E0B.toInt()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = (if (isSelected) 3f else 2f) * density
        paint.pathEffect = DashPathEffect(floatArrayOf(4f * density, 3f * density), 0f)
        canvas.drawPath(diamond, paint)
        paint.pathEffect = null

        paint.color = 0xFFFDE68A.toInt()
        paint.style = Paint.Style.FILL
        paint.textSize = 11f * density
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textAlign = Paint.Align.CENTER
        val yPos = cy - (paint.descent() + paint.ascent()) / 2f
        canvas.drawText("~", cx, yPos, paint)
        return bitmap
    }

    // Sombra suave
    paint.color = 0x55000000
    paint.style = Paint.Style.FILL
    canvas.drawCircle(cx, cy + 2f * density, radius, paint)

    // Relleno
    val isGeocoded = source == GeoDataSource.GEOCODED
    paint.color = if (isGeocoded) (colorHex and 0x00FFFFFF) or 0xCC000000.toInt() else colorHex
    paint.style = Paint.Style.FILL
    canvas.drawCircle(cx, cy, radius, paint)

    // Borde: discontinuo si es geocodificado, sólido dorado si está seleccionado, blanco en otro caso
    paint.color = when {
        isSelected -> 0xFFFFD166.toInt()
        isGeocoded -> 0xFFF59E0B.toInt()
        else -> 0xFFFFFFFF.toInt()
    }
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = (if (isSelected) 3f else 2f) * density
    if (isGeocoded && !isSelected) {
        paint.pathEffect = DashPathEffect(floatArrayOf(5f * density, 3f * density), 0f)
    }
    canvas.drawCircle(cx, cy, radius, paint)
    paint.pathEffect = null

    val symbol = when (type) {
        MapMarkerType.TRIP_DESTINATION -> "▼"
        MapMarkerType.TRIP_ROUTE_START -> "●"
        MapMarkerType.TRIP_ROUTE_END -> "■"
        else -> when {
            platform.contains("uber", ignoreCase = true) -> "U"
            platform.contains("didi", ignoreCase = true) -> "D"
            platform.contains("cabify", ignoreCase = true) -> "C"
            platform.contains("indrive", ignoreCase = true) || platform.contains("aremo", ignoreCase = true) -> "I"
            else -> "●"
        }
    }

    paint.color = if (type == MapMarkerType.TRIP_DESTINATION || colorHex == 0xFF38BDF8.toInt()) {
        0xFF000000.toInt()
    } else {
        0xFFFFFFFF.toInt()
    }
    paint.style = Paint.Style.FILL
    paint.textSize = (if (isSelected) 13f else 11.5f) * density
    paint.typeface = Typeface.DEFAULT_BOLD
    paint.textAlign = Paint.Align.CENTER
    val yPos = cy - (paint.descent() + paint.ascent()) / 2f
    canvas.drawText(symbol, cx, yPos, paint)

    return bitmap
}
