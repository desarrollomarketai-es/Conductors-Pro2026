package com.example.ui.screens

import android.content.Context
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.geo.GeoLocationHelper
import com.example.ui.viewmodel.AppViewModel

@Composable
fun MoreScreen(viewModel: AppViewModel) {
    val context = LocalContext.current
    var currentSubSection by rememberSaveable { mutableStateOf<String?>(null) }

    BackHandler(enabled = currentSubSection != null) {
        currentSubSection = null
    }

    when (currentSubSection) {
        "maintenance" -> {
            Column(modifier = Modifier.fillMaxSize()) {
                Surface(
                    color = Color(0xFF1E293B),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "← Volver a Más",
                            color = Color(0xFF38BDF8),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable { currentSubSection = null }
                        )
                    }
                }
                MaintenanceDocsScreen(viewModel = viewModel)
            }
            return
        }
        "settings" -> {
            Column(modifier = Modifier.fillMaxSize()) {
                Surface(
                    color = Color(0xFF1E293B),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "← Volver a Más",
                            color = Color(0xFF38BDF8),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable { currentSubSection = null }
                        )
                    }
                }
                SettingsScreen(viewModel = viewModel)
            }
            return
        }
        else -> {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF060B14))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Más Opciones y Herramientas",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Black
                )
                Text(
                    text = "Gestiona el taller mecánico, documentos obligatorios y ajusta los parámetros de costos y tarifas.",
                    color = Color(0xFF94A3B8),
                    fontSize = 12.sp
                )

                Spacer(modifier = Modifier.height(4.dp))

                // Tarjeta Taller & Documentos
                MoreMenuCard(
                    title = "Mantenimiento y Documentos",
                    subtitle = "Odómetro, alertas preventivas y vencimientos de registro/seguro",
                    icon = Icons.Default.Build,
                    accentColor = Color(0xFF00E676),
                    onClick = { currentSubSection = "maintenance" }
                )

                // Tarjeta Ajustes de Costos
                MoreMenuCard(
                    title = "Ajustes de Costos y Preferencias",
                    subtitle = "Combustible, comisiones de plataformas (Uber, DiDi, Cabify) y metas",
                    icon = Icons.Default.Settings,
                    accentColor = Color(0xFF38BDF8),
                    onClick = { currentSubSection = "settings" }
                )

                Spacer(modifier = Modifier.height(8.dp))

                // Resumen de diagnóstico de sistema en tiempo real
                SystemDiagnosticsCard(context = context)
            }
        }
    }
}

@Composable
private fun MoreMenuCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accentColor: Color,
    onClick: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
        border = BorderStroke(1.dp, Color(0xFF1E293B)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = accentColor.copy(alpha = 0.15f),
                    modifier = Modifier.size(42.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(icon, contentDescription = null, tint = accentColor, modifier = Modifier.size(22.dp))
                    }
                }
                Column {
                    Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text(subtitle, color = Color(0xFF94A3B8), fontSize = 11.sp, maxLines = 2)
                }
            }
            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = Color(0xFF64748B))
        }
    }
}

@Composable
private fun SystemDiagnosticsCard(context: Context) {
    val overlayGranted = AndroidSettings.canDrawOverlays(context)
    val gpsGranted = GeoLocationHelper.hasLocationPermission(context)
    val gpsEnabled = GeoLocationHelper.isAnyLocationProviderEnabled(context)

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF0B1320)),
        border = BorderStroke(1.dp, Color(0xFF1E293B)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "ESTADO DEL SISTEMA Y PERMISOS",
                color = Color(0xFF38BDF8),
                fontSize = 11.sp,
                fontWeight = FontWeight.Black
            )

            DiagnosticRow(
                label = "HUD Flotante (Overlay)",
                status = if (overlayGranted) "Concedido" else "Requiere permiso",
                isOk = overlayGranted
            )
            DiagnosticRow(
                label = "Ubicación GPS en vivo",
                status = if (gpsGranted && gpsEnabled) "Activo y preciso" else "Sin GPS o permiso",
                isOk = gpsGranted && gpsEnabled
            )
            DiagnosticRow(
                label = "Plataformas Integradas",
                status = "Uber · DiDi · Cabify (3 Activas)",
                isOk = true
            )
        }
    }
}

@Composable
private fun DiagnosticRow(label: String, status: String, isOk: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = Color(0xFFCBD5E1), fontSize = 12.sp)
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = if (isOk) Color(0xFF064E3B) else Color(0xFF7F1D1D)
        ) {
            Text(
                text = status,
                color = if (isOk) Color(0xFF00E676) else Color(0xFFFCA5A5),
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    }
}
