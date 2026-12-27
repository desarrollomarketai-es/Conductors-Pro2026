package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ElectricCar
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.Paid
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Propane
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.data.model.DriverConfig
import com.example.domain.CountryCatalog
import com.example.domain.CurrencyFormatter
import com.example.domain.Localization
import com.example.ui.components.BackupRestoreSection
import com.example.ui.viewmodel.AppViewModel


enum class SettingsSection {
    MAIN,
    REGION,
    VEHICLE,
    GOALS,
    TRIPS,
    FLOATING,
    MULTIAPP,
    PASSENGERS,
    ALERTS
}

@Composable
fun SettingsHubCategoryCard(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFF131B28),
        border = BorderStroke(1.dp, Color(0xFF1E293B)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape,
                color = iconTint.copy(alpha = 0.15f),
                border = BorderStroke(1.dp, iconTint.copy(alpha = 0.4f)),
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    color = Color(0xFF94A3B8),
                    fontSize = 12.sp,
                    maxLines = 1
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = Color(0xFF64748B),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(viewModel: AppViewModel) {
    val context = LocalContext.current
    val currentConfig by viewModel.config.collectAsState()
    val lang = currentConfig.language
    val gpsEnabled by viewModel.gpsRecordingEnabled.collectAsState()
    val gpsLocationState by viewModel.gpsLocationState.collectAsState()

    // GPS solo se activa con permiso real. Si el usuario lo niega, la opción
    // queda apagada y la app sigue funcionando sin ubicación.
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val granted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        viewModel.setGpsRecordingEnabled(granted)
        if (!granted) {
            Toast.makeText(
                context,
                "Sin permiso de ubicación: la app funciona igual, sin registrar recorridos",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    var activeSection by remember { mutableStateOf(SettingsSection.MAIN) }

    val currentCountry = remember(currentConfig.countryCode) {
        CountryCatalog.getCountryByCode(currentConfig.countryCode)
    }

    var selectedFuelType by remember { mutableStateOf(currentConfig.fuelType) }

    var naftaPrice by remember { mutableStateOf(currentConfig.naftaPricePerLiter.toString()) }
    var naftaConsumption by remember { mutableStateOf(currentConfig.naftaConsumptionPer100Km.toString()) }

    var gncPrice by remember { mutableStateOf(currentConfig.gncPricePerM3.toString()) }
    var gncConsumption by remember { mutableStateOf(currentConfig.gncConsumptionPer100Km.toString()) }
    var mixedGncPercent by remember { mutableStateOf(currentConfig.mixedGncPercent.toString()) }

    var electricPrice by remember { mutableStateOf(currentConfig.electricPricePerKwh.toString()) }
    var electricConsumption by remember { mutableStateOf(currentConfig.electricConsumptionPer100Km.toString()) }

    var currentVehicleKm by remember { mutableStateOf(currentConfig.currentVehicleKm.toInt().toString()) }
    var maintenancePerKm by remember { mutableStateOf(currentConfig.maintenanceCostPerKm.toString()) }

    var taxPercent by remember { mutableStateOf(currentConfig.taxPercent.toString()) }
    var targetHourlyRate by remember { mutableStateOf(currentConfig.targetHourlyRate.toString()) }
    var targetRatePerKm by remember { mutableStateOf(currentConfig.targetRatePerKm.toString()) }
    var recommendationCriteria by remember { mutableStateOf(currentConfig.recommendationCriteria) }
    var maxTripDistanceKm by remember { mutableStateOf(if (currentConfig.maxTripDistanceKm > 0) currentConfig.maxTripDistanceKm.toString() else "") }
    var autoDismissSecs by remember { mutableStateOf(currentConfig.autoDismissSeconds.toString()) }
    var historyRetentionDays by remember { mutableIntStateOf(currentConfig.historyRetentionDays) }
    var showClearConfirmDialog by remember { mutableStateOf(false) }
    var retentionDropdownExpanded by remember { mutableStateOf(false) }
    var vibrationEnabled by remember { mutableStateOf(currentConfig.vibrationEnabled) }
    var audioAlertEnabled by remember { mutableStateOf(currentConfig.audioAlertEnabled) }
    var autoSaveTrips by remember { mutableStateOf(currentConfig.autoSaveTrips) }

    var filterPassengerRatingEnabled by remember { mutableStateOf(currentConfig.filterPassengerRatingEnabled) }
    var minPassengerRating by remember { mutableStateOf(String.format(java.util.Locale.US, "%.2f", currentConfig.minPassengerRating)) }

    var filterPassengerTripsEnabled by remember { mutableStateOf(currentConfig.filterPassengerTripsEnabled) }
    var minPassengerTrips by remember { mutableStateOf(currentConfig.minPassengerTrips.toString()) }

    var filterRestrictedZonesEnabled by remember { mutableStateOf(currentConfig.filterRestrictedZonesEnabled) }

    var financialGoalEnabled by remember { mutableStateOf(currentConfig.financialGoalEnabled) }
    var goalPeriod by remember { mutableStateOf(currentConfig.goalPeriod) }
    var dailyIncomeGoal by remember {
        mutableStateOf(
            if (currentCountry.usesDecimals) String.format(java.util.Locale.US, "%.2f", currentConfig.dailyIncomeGoal)
            else currentConfig.dailyIncomeGoal.toInt().toString()
        )
    }
    var weeklyIncomeGoal by remember {
        mutableStateOf(
            if (currentCountry.usesDecimals) String.format(java.util.Locale.US, "%.2f", currentConfig.weeklyIncomeGoal)
            else currentConfig.weeklyIncomeGoal.toInt().toString()
        )
    }

    var bonusModeEnabled by remember { mutableStateOf(currentConfig.bonusModeEnabled) }
    var maxBonusDurationMinutes by remember { mutableStateOf(currentConfig.maxBonusDurationMinutes.toString()) }
    var bonusMissionTargetTrips by remember { mutableStateOf(currentConfig.bonusMissionTargetTrips.toString()) }
    var bonusMissionReward by remember { mutableStateOf(currentConfig.bonusMissionReward.toInt().toString()) }
    var bonusCompletedTrips by remember { mutableIntStateOf(currentConfig.bonusCompletedTrips) }
    var bonusTiersList by remember {
        mutableStateOf(currentConfig.bonusTiers.ifEmpty {
            listOf(
                com.example.data.model.BonusTier(tierNumber = 1, extraTrips = 9, reward = 10000.0),
                com.example.data.model.BonusTier(tierNumber = 2, extraTrips = 3, reward = 4000.0),
                com.example.data.model.BonusTier(tierNumber = 3, extraTrips = 2, reward = 9000.0)
            )
        })
    }

    var wayHomeFilterEnabled by remember { mutableStateOf(currentConfig.wayHomeFilterEnabled) }
    var homeDestinationKeywords by remember { mutableStateOf(currentConfig.homeDestinationKeywords) }

    var hudNightModeEnabled by remember { mutableStateOf(currentConfig.hudNightModeEnabled) }
    var sosEmergencyPhone by remember { mutableStateOf(currentConfig.sosEmergencyPhone) }
    var audioChimeEnabled by remember { mutableStateOf(currentConfig.audioChimeEnabled) }

    var fuelReminderEnabled by remember { mutableStateOf(currentConfig.fuelReminderEnabled) }
    var fuelReminderIntervalKm by remember { mutableStateOf(currentConfig.fuelReminderIntervalKm.toInt().toString()) }
    var fuelReminderKmAccumulated by remember { mutableStateOf(currentConfig.fuelReminderKmAccumulated) }

    var alertMultipleStops by remember { mutableStateOf(currentConfig.alertMultipleStops) }
    var stopWaitPenaltyMinutes by remember { mutableStateOf(currentConfig.stopWaitPenaltyMinutes.toString()) }

    var compactOverlayMode by remember { mutableStateOf(currentConfig.compactOverlayMode) }
    var floatingBubbleMode by remember { mutableStateOf(currentConfig.floatingBubbleMode) }

    var showActiveTripPill by remember { mutableStateOf(currentConfig.showActiveTripPill) }
    var autoDetectTripEnd by remember { mutableStateOf(currentConfig.autoDetectTripEnd) }
    var preferredGpsApp by remember { mutableStateOf(currentConfig.preferredGpsApp) }
    var autoOpenGpsOnAccept by remember { mutableStateOf(currentConfig.autoOpenGpsOnAccept) }

    var autoDismissUnprofitable by remember { mutableStateOf(currentConfig.autoDismissUnprofitable) }
    var autoDismissUnprofitableSeconds by remember { mutableStateOf(currentConfig.autoDismissUnprofitableSeconds.toString()) }

    var uberDistanceCalculationMode by remember { mutableStateOf(currentConfig.uberDistanceCalculationMode) }

    var newZoneInput by remember { mutableStateOf("") }

    var countryMenuExpanded by remember { mutableStateOf(false) }

    val currSym = currentConfig.currencySymbol
    val fuelUnit = currentConfig.fuelUnit

    // Sincronizar automáticamente estados locales si cambia la configuración de fondo
    LaunchedEffect(currentConfig) {
        selectedFuelType = currentConfig.fuelType
        naftaPrice = currentConfig.naftaPricePerLiter.toString()
        naftaConsumption = currentConfig.naftaConsumptionPer100Km.toString()
        gncPrice = currentConfig.gncPricePerM3.toString()
        gncConsumption = currentConfig.gncConsumptionPer100Km.toString()
        mixedGncPercent = currentConfig.mixedGncPercent.toString()
        electricPrice = currentConfig.electricPricePerKwh.toString()
        electricConsumption = currentConfig.electricConsumptionPer100Km.toString()
        currentVehicleKm = currentConfig.currentVehicleKm.toInt().toString()
        maintenancePerKm = currentConfig.maintenanceCostPerKm.toString()
        taxPercent = currentConfig.taxPercent.toString()
        targetHourlyRate = currentConfig.targetHourlyRate.toString()
        targetRatePerKm = currentConfig.targetRatePerKm.toString()
        recommendationCriteria = currentConfig.recommendationCriteria
        maxTripDistanceKm = if (currentConfig.maxTripDistanceKm > 0) currentConfig.maxTripDistanceKm.toString() else ""
        autoDismissSecs = currentConfig.autoDismissSeconds.toString()
        historyRetentionDays = currentConfig.historyRetentionDays
        vibrationEnabled = currentConfig.vibrationEnabled
        audioAlertEnabled = currentConfig.audioAlertEnabled
        autoSaveTrips = currentConfig.autoSaveTrips
        filterPassengerRatingEnabled = currentConfig.filterPassengerRatingEnabled
        minPassengerRating = String.format(java.util.Locale.US, "%.2f", currentConfig.minPassengerRating)
        filterPassengerTripsEnabled = currentConfig.filterPassengerTripsEnabled
        minPassengerTrips = currentConfig.minPassengerTrips.toString()
        filterRestrictedZonesEnabled = currentConfig.filterRestrictedZonesEnabled
        financialGoalEnabled = currentConfig.financialGoalEnabled
        goalPeriod = currentConfig.goalPeriod
        dailyIncomeGoal = if (currentCountry.usesDecimals) String.format(java.util.Locale.US, "%.2f", currentConfig.dailyIncomeGoal) else currentConfig.dailyIncomeGoal.toInt().toString()
        weeklyIncomeGoal = if (currentCountry.usesDecimals) String.format(java.util.Locale.US, "%.2f", currentConfig.weeklyIncomeGoal) else currentConfig.weeklyIncomeGoal.toInt().toString()
        bonusModeEnabled = currentConfig.bonusModeEnabled
        maxBonusDurationMinutes = currentConfig.maxBonusDurationMinutes.toString()
        bonusMissionTargetTrips = currentConfig.bonusMissionTargetTrips.toString()
        bonusMissionReward = currentConfig.bonusMissionReward.toInt().toString()
        bonusCompletedTrips = currentConfig.bonusCompletedTrips
        if (currentConfig.bonusTiers.isNotEmpty()) {
            bonusTiersList = currentConfig.bonusTiers
        }
        wayHomeFilterEnabled = currentConfig.wayHomeFilterEnabled
        homeDestinationKeywords = currentConfig.homeDestinationKeywords
        hudNightModeEnabled = currentConfig.hudNightModeEnabled
        sosEmergencyPhone = currentConfig.sosEmergencyPhone
        audioChimeEnabled = currentConfig.audioChimeEnabled
        fuelReminderEnabled = currentConfig.fuelReminderEnabled
        fuelReminderIntervalKm = currentConfig.fuelReminderIntervalKm.toInt().toString()
        fuelReminderKmAccumulated = currentConfig.fuelReminderKmAccumulated
        alertMultipleStops = currentConfig.alertMultipleStops
        stopWaitPenaltyMinutes = currentConfig.stopWaitPenaltyMinutes.toString()
        compactOverlayMode = currentConfig.compactOverlayMode
        floatingBubbleMode = currentConfig.floatingBubbleMode
        showActiveTripPill = currentConfig.showActiveTripPill
        autoDetectTripEnd = currentConfig.autoDetectTripEnd
        preferredGpsApp = currentConfig.preferredGpsApp
        autoOpenGpsOnAccept = currentConfig.autoOpenGpsOnAccept
        autoDismissUnprofitable = currentConfig.autoDismissUnprofitable
        autoDismissUnprofitableSeconds = currentConfig.autoDismissUnprofitableSeconds.toString()
        uberDistanceCalculationMode = currentConfig.uberDistanceCalculationMode
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 0. COUNTRY, REGION & LANGUAGE SELECTOR (AMERICA EXPANSION)

        if (activeSection != SettingsSection.MAIN) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF1E293B))
                        .clickable { activeSection = SettingsSection.MAIN }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Volver",
                        tint = Color(0xFF00C853),
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = when (activeSection) {
                                SettingsSection.REGION -> "Región, Idioma y Unidades"
                                SettingsSection.VEHICLE -> "Vehículo y Combustible"
                                SettingsSection.GOALS -> "Metas y Rentabilidad"
                                SettingsSection.TRIPS -> "Viajes y Gestión"
                                SettingsSection.FLOATING -> "Ventana Flotante (HUD)"
                                SettingsSection.MULTIAPP -> "Multi-App y GPS"
                                SettingsSection.PASSENGERS -> "Filtros de Pasajero"
                                SettingsSection.ALERTS -> "Alertas y Sonidos"
                                else -> "Ajustes"
                            },
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = when (lang) {
                                "en" -> "Tap to return to settings menu"
                                "pt" -> "Toque para voltar ao menu"
                                else -> "Toca para volver al menú principal"
                            },
                            color = Color(0xFF94A3B8),
                            fontSize = 11.5.sp
                        )
                    }
                }
            }
        }


        if (activeSection == SettingsSection.MAIN) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    // 1. Región, Idioma y Unidades
                    SettingsHubCategoryCard(
                        icon = Icons.Default.Public,
                        iconTint = Color(0xFF38BDF8),
                        title = when (lang) {
                            "en" -> "Region, Language & Units"
                            "pt" -> "Região, Idioma e Unidades"
                            else -> "Región, Idioma y Unidades"
                        },
                        subtitle = "${currentCountry.name} • ${currentCountry.currencyCode} • ${if (lang == "pt") "Português" else if (lang == "en") "English" else "Español"} • ${currentConfig.distanceUnit}",
                        onClick = { activeSection = SettingsSection.REGION }
                    )

                    // 2. Vehículo y Combustible
                    val vehFuelSummary = when (selectedFuelType) {
                        "GNC" -> "${currentVehicleKm.toDoubleOrNull()?.toInt() ?: 120000} km • GNC ($currSym${gncPrice}/m³)"
                        "ELECTRIC" -> "${currentVehicleKm.toDoubleOrNull()?.toInt() ?: 120000} km • Eléctrico ($currSym${electricPrice}/kWh)"
                        "MIXED_GNC_NAFTA" -> "${currentVehicleKm.toDoubleOrNull()?.toInt() ?: 120000} km • Mixto GNC+Nafta"
                        else -> "${currentVehicleKm.toDoubleOrNull()?.toInt() ?: 120000} km • Nafta ($currSym${naftaPrice}/${fuelUnit})"
                    }
                    SettingsHubCategoryCard(
                        icon = Icons.Default.LocalGasStation,
                        iconTint = Color(0xFF10B981),
                        title = when (lang) {
                            "en" -> "Vehicle & Fuel"
                            "pt" -> "Veículo e Combustível"
                            else -> "Vehículo y Combustible"
                        },
                        subtitle = vehFuelSummary,
                        onClick = { activeSection = SettingsSection.VEHICLE }
                    )

                    // 3. Metas y Rentabilidad
                    val hourlyStr = CurrencyFormatter.format(targetHourlyRate.toDoubleOrNull() ?: currentCountry.defaultTargetHourly, currentConfig)
                    val kmStr = CurrencyFormatter.format(targetRatePerKm.toDoubleOrNull() ?: currentCountry.defaultTargetKm, currentConfig)
                    SettingsHubCategoryCard(
                        icon = Icons.Default.Paid,
                        iconTint = Color(0xFFF59E0B),
                        title = when (lang) {
                            "en" -> "Goals & Profitability"
                            "pt" -> "Metas e Rentabilidade"
                            else -> "Metas y Rentabilidad"
                        },
                        subtitle = "$hourlyStr/h • Mín $kmStr/km • ${if (goalPeriod == "WEEKLY") "Semanal" else "Diario"}",
                        onClick = { activeSection = SettingsSection.GOALS }
                    )

                    // 4. Viajes y Gestión
                    SettingsHubCategoryCard(
                        icon = Icons.Default.TouchApp,
                        iconTint = Color(0xFFF97316),
                        title = when (lang) {
                            "en" -> "Trips & Management"
                            "pt" -> "Corridas e Gestão"
                            else -> "Viajes y Gestión"
                        },
                        subtitle = "Manual • Paradas: +${stopWaitPenaltyMinutes} min • Retención: ${if (historyRetentionDays == 0) "Siempre" else "$historyRetentionDays d"}",
                        onClick = { activeSection = SettingsSection.TRIPS }
                    )

                    // 4b. Ventana Flotante (HUD) - Centralizada
                    SettingsHubCategoryCard(
                        icon = Icons.Default.Layers,
                        iconTint = Color(0xFF00C853),
                        title = when (lang) {
                            "en" -> "Floating Window (HUD)"
                            "pt" -> "Janela Flutuante (HUD)"
                            else -> "Ventana Flotante (HUD)"
                        },
                        subtitle = "${if (compactOverlayMode) "Compacto" else "Estándar"} • ${if (floatingBubbleMode) "Burbuja" else "Cartel"} • ${if (showActiveTripPill) "Pill ON" else "Pill OFF"} • ${autoDismissSecs}s",
                        onClick = { activeSection = SettingsSection.FLOATING }
                    )

                    // 5. Multi-App y GPS
                    SettingsHubCategoryCard(
                        icon = Icons.Default.Speed,
                        iconTint = Color(0xFF6366F1),
                        title = "Multi-App y GPS",
                        subtitle = "${if (preferredGpsApp == "WAZE") "Waze" else "Google Maps"} • Uber, DiDi y Cabify",
                        onClick = { activeSection = SettingsSection.MULTIAPP }
                    )

                    // 6. Filtros de Pasajero
                    SettingsHubCategoryCard(
                        icon = Icons.Default.Security,
                        iconTint = Color(0xFFEAB308),
                        title = when (lang) {
                            "en" -> "Passenger Filters"
                            "pt" -> "Filtros de Passageiro"
                            else -> "Filtros de Pasajero"
                        },
                        subtitle = "Mín. $minPassengerRating ★ • Mín. $minPassengerTrips viajes • ${currentConfig.restrictedZones.size} zonas",
                        onClick = { activeSection = SettingsSection.PASSENGERS }
                    )

                    // 7. Alertas y Sonidos
                    SettingsHubCategoryCard(
                        icon = Icons.AutoMirrored.Filled.VolumeUp,
                        iconTint = Color(0xFFEC4899),
                        title = when (lang) {
                            "en" -> "Alerts & Sounds"
                            "pt" -> "Alertas e Sons"
                            else -> "Alertas y Sonidos"
                        },
                        subtitle = "Chime ${if (audioChimeEnabled) "ON" else "OFF"} • Voz ${if (audioAlertEnabled) "ON" else "OFF"} • HUD ${if (hudNightModeEnabled) "Nocturno" else "Normal"}",
                        onClick = { activeSection = SettingsSection.ALERTS }
                    )
                }
            }

            // Pie de página con copia de seguridad, ayuda y créditos
            
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Storage,
                            contentDescription = null,
                            tint = Color(0xFFA78BFA),
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = when (lang) {
                                    "en" -> "STORAGE & HISTORY RETENTION"
                                    "pt" -> "ARMAZENAMENTO E RETENÇÃO DE DADOS"
                                    else -> "ALMACENAMIENTO Y RETENCIÓN DE DATOS"
                                },
                                color = Color(0xFFA78BFA),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = when (lang) {
                                    "en" -> "Control how long trips are stored in your device memory"
                                    "pt" -> "Controle por quanto tempo as viagens ficam gravadas no celular"
                                    else -> "Elige cuánto tiempo guardar los viajes en tu teléfono"
                                },
                                color = Color(0xFF94A3B8),
                                fontSize = 11.sp
                            )
                        }
                    }

                    // Storage explanation box
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFF0F172A),
                        border = BorderStroke(1.dp, Color(0xFF334155)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = when (lang) {
                                    "en" -> "💾 Local Storage Info:"
                                    "pt" -> "💾 Informações de Espaço:"
                                    else -> "💾 Información de Almacenamiento:"
                                },
                                color = Color(0xFFA78BFA),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = when (lang) {
                                    "en" -> "Each trip takes less than 500 bytes. 1 full year of continuous driving (10,000 trips) uses less than 5 MB of phone storage. It will not slow down your phone."
                                    "pt" -> "Cada corrida ocupa menos de 500 bytes. 1 ano de trabalho (10.000 viagens) usa menos de 5 MB de memória. Não deixa o celular lento."
                                    else -> "Cada viaje ocupa menos de 500 bytes. 1 año completo de uso continuo (10.000 viajes) ocupa menos de 5 MB de espacio. No ralentiza el teléfono."
                                },
                                color = Color(0xFFCBD5E1),
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            )
                        }
                    }

                    // Retention period dropdown / selection
                    val retentionOptions = listOf(
                        0 to when (lang) {
                            "en" -> "No limit (Keep forever)"
                            "pt" -> "Sem limite (Guardar sempre)"
                            else -> "Sin límite (Conservar siempre)"
                        },
                        7 to when (lang) {
                            "en" -> "7 days (1 week)"
                            "pt" -> "7 dias (1 semana)"
                            else -> "7 días (1 semana)"
                        },
                        15 to when (lang) {
                            "en" -> "15 days (2 weeks)"
                            "pt" -> "15 dias (2 semanas)"
                            else -> "15 días (2 semanas)"
                        },
                        30 to when (lang) {
                            "en" -> "30 days (1 month)"
                            "pt" -> "30 dias (1 mês)"
                            else -> "30 días (1 mes)"
                        },
                        60 to when (lang) {
                            "en" -> "60 days (2 months)"
                            "pt" -> "60 dias (2 meses)"
                            else -> "60 días (2 meses)"
                        },
                        90 to when (lang) {
                            "en" -> "90 days (3 months)"
                            "pt" -> "90 dias (3 meses)"
                            else -> "90 días (3 meses)"
                        },
                        180 to when (lang) {
                            "en" -> "180 days (6 months)"
                            "pt" -> "180 dias (6 meses)"
                            else -> "180 días (6 meses)"
                        },
                        365 to when (lang) {
                            "en" -> "365 days (1 year)"
                            "pt" -> "365 dias (1 ano)"
                            else -> "365 días (1 año)"
                        }
                    )

                    val currentOptionLabel = retentionOptions.firstOrNull { it.first == historyRetentionDays }?.second
                        ?: "$historyRetentionDays días"

                    Column {
                        Text(
                            text = when (lang) {
                                "en" -> "Automatic History Retention Policy:"
                                "pt" -> "Política de Retenção Automática:"
                                else -> "¿Cuánto tiempo deseas conservar el historial?"
                            },
                            color = Color.White,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(6.dp))

                        Box(modifier = Modifier.fillMaxWidth()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0xFF0F172A),
                                border = BorderStroke(1.dp, Color(0xFFA78BFA).copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { retentionDropdownExpanded = true }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = currentOptionLabel,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp
                                    )
                                    Icon(
                                        Icons.Default.ArrowDropDown,
                                        contentDescription = null,
                                        tint = Color(0xFFA78BFA)
                                    )
                                }
                            }

                            DropdownMenu(
                                expanded = retentionDropdownExpanded,
                                onDismissRequest = { retentionDropdownExpanded = false },
                                modifier = Modifier.background(Color(0xFF1E293B))
                            ) {
                                retentionOptions.forEach { (days, label) ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = label,
                                                color = if (days == historyRetentionDays) Color(0xFF00E676) else Color.White,
                                                fontWeight = if (days == historyRetentionDays) FontWeight.Bold else FontWeight.Normal
                                            )
                                        },
                                        onClick = {
                                            historyRetentionDays = days
                                            retentionDropdownExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = if (historyRetentionDays == 0) {
                            when (lang) {
                                "en" -> "Trips will never be deleted automatically."
                                "pt" -> "As viagens nunca serão apagadas automaticamente."
                                else -> "Los viajes nunca se borrarán automáticamente."
                            }
                        } else {
                            when (lang) {
                                "en" -> "Trips older than $historyRetentionDays days will be purged on app launch and when saving."
                                "pt" -> "Viagens com mais de $historyRetentionDays dias serão excluídas ao iniciar o app."
                                else -> "Los viajes con más de $historyRetentionDays días de antigüedad se depurarán al iniciar la app y al guardar cambios."
                            }
                        },
                        color = Color(0xFF94A3B8),
                        fontSize = 11.sp
                    )

                    BackupRestoreSection(viewModel = viewModel, lang = lang)

                    // Action buttons: Clean now & Export to CSV/Excel
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                if (historyRetentionDays <= 0) {
                                    Toast.makeText(
                                        context,
                                        "Tienes seleccionada la opción 'Sin límite'. Elige 7, 15, 30, 60, 90 o 365 días para aplicar una limpieza por tiempo.",
                                        Toast.LENGTH_LONG
                                    ).show()
                                } else {
                                    viewModel.cleanHistoryOlderThanDays(historyRetentionDays) { deleted ->
                                        val msg = if (deleted > 0) {
                                            "Se limpiaron $deleted viajes con más de $historyRetentionDays días."
                                        } else {
                                            "No se encontraron viajes con más de $historyRetentionDays días."
                                        }
                                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E293B)),
                            border = BorderStroke(1.dp, Color(0xFFA78BFA).copy(alpha = 0.5f)),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.CleaningServices, contentDescription = null, tint = Color(0xFFA78BFA), modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = when (lang) {
                                    "en" -> "Purge Now"
                                    "pt" -> "Limpar Agora"
                                    else -> "Limpiar Antiguos"
                                },
                                color = Color(0xFFA78BFA),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Button(
                            onClick = {
                                viewModel.exportTripsToCsv(context)
                            },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.FileDownload, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = when (lang) {
                                    "en" -> "Export CSV"
                                    "pt" -> "Exportar CSV"
                                    else -> "Exportar CSV"
                                },
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    // Clear all button (red text)
                    OutlinedButton(
                        onClick = { showClearConfirmDialog = true },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = null, tint = Color(0xFFEF4444), modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = when (lang) {
                                "en" -> "Clear Entire Trip History"
                                "pt" -> "Apagar Todo o Histórico"
                                else -> "Vaciar Todo el Historial de Viajes"
                            },
                            color = Color(0xFFEF4444),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
            
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                border = BorderStroke(1.dp, Color(0xFF0284C7).copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.HelpOutline,
                            contentDescription = null,
                            tint = Color(0xFF38BDF8),
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = when (lang) {
                                "en" -> "HELP & FREQUENTLY ASKED QUESTIONS"
                                "pt" -> "AJUDA E PERGUNTAS FREQUENTES"
                                else -> "CENTRO DE AYUDA Y PREGUNTAS FRECUENTES (FAQ)"
                            },
                            color = Color(0xFF38BDF8),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Text(
                        text = when (lang) {
                            "en" -> "Learn everything about permissions, how the floating overlay detects offers, profit calculation, passenger filters, and dangerous zones."
                            "pt" -> "Aprenda tudo sobre permissões, como a janela flutuante detecta corridas, cálculo de lucro e filtros de segurança."
                            else -> "¿Tienes dudas sobre los permisos necesarios (Superposición, Captura de pantalla), cómo se calcula la ganancia neta o cómo funcionan los filtros de pasajeros y zonas a evitar? Consulta nuestra guía completa interactiva."
                        },
                        color = Color(0xFF94A3B8),
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )

                    Button(
                        onClick = { viewModel.openHelpDialog() },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.HelpOutline, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = when (lang) {
                                "en" -> "Open Full Help & FAQ Guide"
                                "pt" -> "Abrir Guia de Ajuda e Perguntas"
                                else -> "Abrir Guía y Preguntas Frecuentes (FAQ)"
                            },
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }

        // COPYRIGHT Y CRÉDITOS DE DESARROLLO - MARKETAI
            
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF07111D)),
                border = BorderStroke(1.dp, Color(0xFF1E293B)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "Conductores Pro",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = Color(0xFF064E3B),
                            border = BorderStroke(1.dp, Color(0xFF00E676))
                        ) {
                            Text(
                                text = "v${BuildConfig.VERSION_NAME}",
                                color = Color(0xFF00E676),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }

                    Text(
                        text = "Desarrollado por MarketAi",
                        color = Color(0xFF38BDF8),
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold
                    )

                    // Canal de YouTube Patrocinador Oficial: Entre Viajes y Pasajeros
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFF1E293B),
                        border = BorderStroke(1.dp, Color(0xFFFF0000).copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                try {
                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/@entreviajesypasajero")).apply {
                                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                    }
                                    context.startActivity(intent)
                                } catch (_: Exception) {}
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Color(0xFFFF0000)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                ) {
                                    Text("▶", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text("YouTube", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Canal Patrocinador Oficial",
                                    color = Color(0xFFCBD5E1),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Entre Viajes y Pasajeros",
                                    color = Color.White,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                Text(
                                    text = "Comunidad de choferes Uber & DiDi • Toca para visitar",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 10.sp
                                )
                            }
                        }
                    }

                    Text(
                        text = "© 2026 MarketAi. Todos los derechos reservados.",
                        color = Color(0xFF94A3B8),
                        fontSize = 11.5.sp
                    )

                    Text(
                        text = "Soluciones tecnológicas e inteligencia aplicada para conductores de Uber, DiDi, Cabify y aRemo.",
                        color = Color(0xFF64748B),
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )
                }
            }
        }
        }


        if (activeSection == SettingsSection.REGION) {
            
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                border = BorderStroke(1.dp, Color(0xFF00C853).copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Public, contentDescription = null, tint = Color(0xFF00C853), modifier = Modifier.padding(end = 8.dp))
                            Text(
                                text = when (lang) {
                                    "en" -> "REGION, CURRENCY & LANGUAGE"
                                    "pt" -> "REGIÃO, MOEDA & IDIOMA"
                                    else -> "PAÍS, MONEDA LOCAL E IDIOMA"
                                },
                                color = Color(0xFF00C853),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Text(
                        text = when (lang) {
                            "en" -> "Select your country to auto-adapt local currency, fuel standards, and terminology across the Americas."
                            "pt" -> "Selecione seu país para adaptar moeda local, parâmetros de combustível e termos de corrida em toda a América."
                            else -> "Seleccioná tu país para adaptar la moneda local, formatos de precios y costos sugeridos para toda América."
                        },
                        color = Color(0xFF94A3B8),
                        fontSize = 12.sp
                    )

                    // Country Dropdown Selector
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFF0F172A),
                            border = BorderStroke(1.dp, Color(0xFF334155)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { countryMenuExpanded = true }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(text = currentCountry.flagEmoji, fontSize = 22.sp, modifier = Modifier.padding(end = 10.dp))
                                    Column {
                                        Text(text = currentCountry.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                        Text(
                                            text = "Moneda: ${currentCountry.currencyCode} (${currentCountry.currencySymbol}) • Combustible: /${currentCountry.fuelUnit}",
                                            color = Color(0xFF94A3B8),
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                                Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = Color.White)
                            }
                        }

                        DropdownMenu(
                            expanded = countryMenuExpanded,
                            onDismissRequest = { countryMenuExpanded = false }
                        ) {
                            CountryCatalog.countries.forEach { preset ->
                                DropdownMenuItem(
                                    text = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(preset.flagEmoji, fontSize = 18.sp, modifier = Modifier.padding(end = 8.dp))
                                            Text("${preset.name} (${preset.currencyCode} - ${preset.currencySymbol})", color = Color.Black)
                                        }
                                    },
                                    onClick = {
                                        viewModel.selectCountry(preset.code)
                                        countryMenuExpanded = false
                                        Toast.makeText(
                                            context,
                                            "País cambiado a ${preset.name} (${preset.currencyCode})",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                )
                            }
                        }
                    }

                    // Language Selection Tabs
                    Text(
                        text = when (lang) {
                            "en" -> "Language"
                            "pt" -> "Idioma"
                            else -> "Idioma de la Aplicación"
                        },
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LanguageChip(
                            label = "Español 🇪🇸",
                            selected = lang == "es",
                            modifier = Modifier.weight(1f),
                            onClick = { viewModel.setLanguage("es") }
                        )
                        LanguageChip(
                            label = "Português 🇧🇷",
                            selected = lang == "pt",
                            modifier = Modifier.weight(1f),
                            onClick = { viewModel.setLanguage("pt") }
                        )
                        LanguageChip(
                            label = "English 🇺🇸",
                            selected = lang == "en",
                            modifier = Modifier.weight(1f),
                            onClick = { viewModel.setLanguage("en") }
                        )
                    }

                    // Distance & Fuel Units Controls
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Distance Unit
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = when (lang) {
                                    "en" -> "Distance Unit"
                                    "pt" -> "Unidade de Distância"
                                    else -> "Unidad de Distancia"
                                },
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                LanguageChip(
                                    label = "KM (km)",
                                    selected = currentConfig.distanceUnit.equals("km", ignoreCase = true),
                                    modifier = Modifier.weight(1f),
                                    onClick = { viewModel.setDistanceUnit("km") }
                                )
                                LanguageChip(
                                    label = "Millas (mi)",
                                    selected = currentConfig.distanceUnit.equals("mi", ignoreCase = true),
                                    modifier = Modifier.weight(1f),
                                    onClick = { viewModel.setDistanceUnit("mi") }
                                )
                            }
                        }

                        // Fuel Unit
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = when (lang) {
                                    "en" -> "Fuel Unit"
                                    "pt" -> "Unidade de Combustível"
                                    else -> "Unidad Combustible"
                                },
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                LanguageChip(
                                    label = "Litros (L)",
                                    selected = currentConfig.fuelUnit.equals("L", ignoreCase = true),
                                    modifier = Modifier.weight(1f),
                                    onClick = { viewModel.setFuelUnit("L") }
                                )
                                LanguageChip(
                                    label = "Galones (gal)",
                                    selected = currentConfig.fuelUnit.equals("gal", ignoreCase = true),
                                    modifier = Modifier.weight(1f),
                                    onClick = { viewModel.setFuelUnit("gal") }
                                )
                            }
                        }
                    }

                    // Live Regional Preview Card
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFF0F172A),
                        border = BorderStroke(1.dp, Color(0xFF334155).copy(alpha = 0.7f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = when (lang) {
                                    "en" -> "LIVE REGIONAL FORMATTING PREVIEW"
                                    "pt" -> "PRÉVIA DE FORMATAÇÃO REGIONAL"
                                    else -> "VISTA PREVIA DE FORMATO REGIONAL"
                                },
                                color = Color(0xFF38BDF8),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.5.sp
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text(
                                        text = when (lang) {
                                            "en" -> "Sample Fare:"
                                            "pt" -> "Exemplo Tarifa:"
                                            else -> "Ejemplo Tarifa:"
                                        },
                                        color = Color(0xFF94A3B8),
                                        fontSize = 11.sp
                                    )
                                    Text(
                                        text = CurrencyFormatter.format(1850.0, currentConfig),
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp
                                    )
                                }
                                Column {
                                    Text(
                                        text = when (lang) {
                                            "en" -> "Distance:"
                                            "pt" -> "Distância:"
                                            else -> "Distancia:"
                                        },
                                        color = Color(0xFF94A3B8),
                                        fontSize = 11.sp
                                    )
                                    Text(
                                        text = CurrencyFormatter.formatDistance(14.5, currentConfig),
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp
                                    )
                                }
                                Column {
                                    Text(
                                        text = when (lang) {
                                            "en" -> "Rate Target:"
                                            "pt" -> "Meta Ganho:"
                                            else -> "Meta Tarifa:"
                                        },
                                        color = Color(0xFF94A3B8),
                                        fontSize = 11.sp
                                    )
                                    Text(
                                        text = CurrencyFormatter.formatRatePerDistance(currentConfig.targetRatePerKm, currentConfig),
                                        color = Color(0xFF00C853),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp
                                    )
                                }
                            }
                        }
                    }

                    // Reset to country benchmark defaults
                    OutlinedButton(
                        onClick = {
                            viewModel.resetToCountryDefaults()
                            Toast.makeText(
                                context,
                                when (lang) {
                                    "en" -> "Restored recommended benchmark defaults for ${currentCountry.name}"
                                    "pt" -> "Valores recomendados de ${currentCountry.name} restaurados"
                                    else -> "Valores sugeridos restaurados para ${currentCountry.name}"
                                },
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, Color(0xFF00C853).copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Sync, contentDescription = null, tint = Color(0xFF00C853), modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = when (lang) {
                                "en" -> "Apply ${currentCountry.name} Benchmark Defaults"
                                "pt" -> "Aplicar Padrões de ${currentCountry.name}"
                                else -> "Aplicar Valores Sugeridos de ${currentCountry.name}"
                            },
                            color = Color(0xFF00C853),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // 1. VEHICLE ODOMETER & GENERAL
            
        item {
            Button(
                onClick = {

                    val nPrice = naftaPrice.toDoubleOrNull() ?: currentCountry.defaultFuelPrice
                    val nCons = naftaConsumption.toDoubleOrNull() ?: 8.5
                    val gPrice = gncPrice.toDoubleOrNull() ?: currentCountry.defaultGncPrice
                    val gCons = gncConsumption.toDoubleOrNull() ?: 10.0
                    val mGncPerc = (mixedGncPercent.toDoubleOrNull() ?: 85.0).coerceIn(0.0, 100.0)
                    val ePrice = electricPrice.toDoubleOrNull() ?: 120.0
                    val eCons = electricConsumption.toDoubleOrNull() ?: 16.0
                    val vKm = currentVehicleKm.toDoubleOrNull() ?: 120000.0

                    val updated = currentConfig.copy(
                        fuelType = selectedFuelType,
                        naftaPricePerLiter = nPrice,
                        naftaConsumptionPer100Km = nCons,
                        gncPricePerM3 = gPrice,
                        gncConsumptionPer100Km = gCons,
                        mixedGncPercent = mGncPerc,
                        electricPricePerKwh = ePrice,
                        electricConsumptionPer100Km = eCons,
                        currentVehicleKm = vKm,
                        fuelPricePerLiter = if (selectedFuelType == "GNC") gPrice else nPrice,
                        fuelConsumptionPer100Km = if (selectedFuelType == "GNC") gCons else nCons,
                        maintenanceCostPerKm = maintenancePerKm.toDoubleOrNull() ?: currentCountry.defaultWearCost,
                        platformCommissionPercent = 0.0,
                        taxPercent = taxPercent.toDoubleOrNull() ?: 0.0,
                        targetHourlyRate = targetHourlyRate.toDoubleOrNull() ?: currentCountry.defaultTargetHourly,
                        targetRatePerKm = targetRatePerKm.toDoubleOrNull() ?: currentCountry.defaultTargetKm,
                        recommendationCriteria = recommendationCriteria,
                        maxTripDistanceKm = (maxTripDistanceKm.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                        autoDismissSeconds = (autoDismissSecs.toIntOrNull() ?: 10).coerceIn(3, 60),
                        autoSaveTrips = autoSaveTrips,
                        historyRetentionDays = historyRetentionDays,
                        audioAlertEnabled = audioAlertEnabled,
                        vibrationEnabled = vibrationEnabled,
                        filterPassengerRatingEnabled = filterPassengerRatingEnabled,
                        minPassengerRating = (minPassengerRating.toDoubleOrNull() ?: 4.75).coerceIn(3.0, 5.0),
                        filterPassengerTripsEnabled = filterPassengerTripsEnabled,
                        minPassengerTrips = (minPassengerTrips.toIntOrNull() ?: 10).coerceIn(1, 1000),
                        filterRestrictedZonesEnabled = filterRestrictedZonesEnabled,
                        financialGoalEnabled = financialGoalEnabled,
                        goalPeriod = goalPeriod,
                        dailyIncomeGoal = (dailyIncomeGoal.toDoubleOrNull() ?: currentCountry.defaultDailyGoal).coerceAtLeast(0.0),
                        weeklyIncomeGoal = (weeklyIncomeGoal.toDoubleOrNull() ?: currentCountry.defaultWeeklyGoal).coerceAtLeast(0.0),
                        bonusModeEnabled = bonusModeEnabled,
                        maxBonusDurationMinutes = (maxBonusDurationMinutes.toIntOrNull() ?: 10).coerceIn(1, 120),
                        bonusMissionTargetTrips = bonusTiersList.sumOf { it.extraTrips }.coerceAtLeast(1),
                        bonusMissionReward = bonusTiersList.sumOf { it.reward }.coerceAtLeast(0.0),
                        bonusCompletedTrips = bonusCompletedTrips.coerceAtLeast(0),
                        bonusTiers = bonusTiersList,
                        autoAcceptEnabled = currentConfig.autoAcceptEnabled,
                        autoAcceptBonusOnly = currentConfig.autoAcceptBonusOnly,
                        autoAcceptDelaySeconds = currentConfig.autoAcceptDelaySeconds,
                        wayHomeFilterEnabled = wayHomeFilterEnabled,
                        homeDestinationKeywords = homeDestinationKeywords.trim(),
                        hudNightModeEnabled = hudNightModeEnabled,
                        sosEmergencyPhone = sosEmergencyPhone.trim().ifEmpty { "911" },
                        audioChimeEnabled = audioChimeEnabled,
                        fuelReminderEnabled = fuelReminderEnabled,
                        fuelReminderIntervalKm = (fuelReminderIntervalKm.toDoubleOrNull() ?: 150.0).coerceAtLeast(10.0),
                        fuelReminderKmAccumulated = fuelReminderKmAccumulated,
                        alertMultipleStops = alertMultipleStops,
                        stopWaitPenaltyMinutes = (stopWaitPenaltyMinutes.toIntOrNull() ?: 5).coerceIn(0, 60),
                        compactOverlayMode = compactOverlayMode,
                        floatingBubbleMode = floatingBubbleMode,
                        showActiveTripPill = showActiveTripPill,
                        autoDetectTripEnd = autoDetectTripEnd,
                        preferredGpsApp = preferredGpsApp,
                        autoOpenGpsOnAccept = autoOpenGpsOnAccept,
                        autoDismissUnprofitable = autoDismissUnprofitable,
                        autoDismissUnprofitableSeconds = (autoDismissUnprofitableSeconds.toIntOrNull() ?: 3).coerceIn(1, 5),
                        showShiftSummaryOnStop = currentConfig.showShiftSummaryOnStop,
                        uberDistanceCalculationMode = uberDistanceCalculationMode
                    )
                    viewModel.updateConfig(updated)
                    if (historyRetentionDays > 0) {
                        viewModel.cleanHistoryAccordingToRetention()
                    }
                    val saveMsg = when (lang) {
                        "en" -> "Configuration saved successfully!"
                        "pt" -> "Configurações salvas com sucesso!"
                        else -> "¡Configuración guardada exitosamente!"
                    }
                    Toast.makeText(context, saveMsg, Toast.LENGTH_SHORT).show()
                
                    activeSection = SettingsSection.MAIN
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B))
            ) {
                Icon(Icons.Default.Save, contentDescription = null, tint = Color.Black)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = when (lang) {
                        "en" -> "Save Parameters"
                        "pt" -> "Salvar Parâmetros"
                        else -> "Guardar Parámetros"
                    },
                    color = Color.Black,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            }
        }

        }

        if (activeSection == SettingsSection.VEHICLE) {
            
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    // Preloaded expenses badge
                    Surface(
                        color = Color(0xFF00C853).copy(alpha = 0.12f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.Check,
                                contentDescription = null,
                                tint = Color(0xFF00C853),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = when (lang) {
                                    "en" -> "Expenses preloaded for Argentina (Nafta $1,250/L, GNC $790/m³, Maintenance $45/km). You can customize any value below."
                                    "pt" -> "Custos pré-carregados para Argentina (Nafta $1.250/L, GNV $790/m³, Manutenção $45/km). Edite qualquer valor abaixo."
                                    else -> "Gastos precargados para Argentina (Nafta $1.250/L, GNC $790/m³, Aceite/Neumáticos $45/km). Podés modificar cualquiera según tus costos reales."
                                },
                                color = Color(0xFFE2E8F0),
                                fontSize = 12.sp,
                                lineHeight = 16.sp
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Speed, contentDescription = null, tint = Color(0xFF00C853), modifier = Modifier.padding(end = 8.dp))
                        Text(
                            text = when (lang) {
                                "en" -> "VEHICLE & ODOMETER DATA"
                                "pt" -> "DADOS DO VEÍCULO E ODÔMETRO"
                                else -> "DATOS DEL VEHÍCULO Y ODÓMETRO"
                            },
                            color = Color(0xFF94A3B8),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    OutlinedTextField(
                        value = currentVehicleKm,
                        onValueChange = { currentVehicleKm = it },
                        label = {
                            Text(
                                when (lang) {
                                    "en" -> "Current Odometer (km)"
                                    "pt" -> "Quilometragem Atual (km)"
                                    else -> "Kilómetros Actuales del Auto (Km Odómetro)"
                                }
                            )
                        },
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

                    OutlinedTextField(
                        value = maintenancePerKm,
                        onValueChange = { maintenancePerKm = it },
                        label = {
                            Text(
                                when (lang) {
                                    "en" -> "Wear, Oil & Tires cost ($currSym/km)"
                                    "pt" -> "Desgaste, Óleo e Pneus ($currSym/km)"
                                    else -> "Desgaste, Aceite y Neumáticos ($currSym/km)"
                                }
                            )
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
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
        }

        // 2. FUEL TYPE SELECTION (Nafta/Gasolina, GNC/GNV, EV, Híbrido)
            
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = when (lang) {
                            "en" -> "FUEL / ENERGY TYPE"
                            "pt" -> "TIPO DE COMBUSTÍVEL / ENERGIA"
                            else -> "TIPO DE COMBUSTIBLE / ENERGÍA"
                        },
                        color = Color(0xFF94A3B8),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )

                    // 4 Fuel options chips
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val mainFuelName = when {
                            currentCountry.code == "BR" -> "Gasolina / Etanol"
                            currentCountry.code == "CL" -> "Bencina"
                            currentCountry.code in listOf("US", "CA") -> "Gasoline"
                            currentCountry.code in listOf("MX", "CO", "PE", "EC", "BO", "DO", "CR", "PA") -> "Gasolina"
                            else -> "Nafta"
                        }

                        val gncName = if (currentCountry.code == "BR") "GNV" else "GNC"

                        FuelOptionChip(
                            title = mainFuelName,
                            icon = Icons.Default.LocalGasStation,
                            selected = selectedFuelType == "NAFTA" || selectedFuelType == "GASOLINA" || selectedFuelType == "BENCINA" || selectedFuelType == "GASOLINE",
                            modifier = Modifier.weight(1f),
                            onClick = { selectedFuelType = "NAFTA" }
                        )
                        FuelOptionChip(
                            title = gncName,
                            icon = Icons.Default.Propane,
                            selected = selectedFuelType == "GNC" || selectedFuelType == "GNV",
                            modifier = Modifier.weight(1f),
                            onClick = { selectedFuelType = "GNC" }
                        )
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FuelOptionChip(
                            title = if (lang == "pt") "Híbrido (Flex/GNV)" else "Híbrido / Mixto",
                            icon = Icons.Default.Sync,
                            selected = selectedFuelType == "MIXED_GNC_NAFTA",
                            modifier = Modifier.weight(1f),
                            onClick = { selectedFuelType = "MIXED_GNC_NAFTA" }
                        )
                        FuelOptionChip(
                            title = if (lang == "pt") "Elétrico (EV)" else if (lang == "en") "Electric (EV)" else "Eléctrico",
                            icon = Icons.Default.ElectricCar,
                            selected = selectedFuelType == "ELECTRIC",
                            modifier = Modifier.weight(1f),
                            onClick = { selectedFuelType = "ELECTRIC" }
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    // Dynamic Fields according to selection
                    when {
                        selectedFuelType == "GNC" || selectedFuelType == "GNV" -> {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = gncPrice,
                                    onValueChange = { gncPrice = it },
                                    label = { Text("Precio GNC/GNV ($currSym/m³)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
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
                                    value = gncConsumption,
                                    onValueChange = { gncConsumption = it },
                                    label = { Text("Consumo (m³/100km)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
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
                        selectedFuelType == "MIXED_GNC_NAFTA" -> {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedTextField(
                                        value = gncPrice,
                                        onValueChange = { gncPrice = it },
                                        label = { Text("GNC/GNV ($currSym/m³)") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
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
                                        value = naftaPrice,
                                        onValueChange = { naftaPrice = it },
                                        label = { Text("Líquido ($currSym/$fuelUnit)") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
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

                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedTextField(
                                        value = gncConsumption,
                                        onValueChange = { gncConsumption = it },
                                        label = { Text("Consumo GNC (m³/100km)") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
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
                                        value = mixedGncPercent,
                                        onValueChange = { mixedGncPercent = it },
                                        label = { Text("% Uso en GNC (%)") },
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
                        }
                        selectedFuelType == "ELECTRIC" -> {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = electricPrice,
                                    onValueChange = { electricPrice = it },
                                    label = { Text("Precio Luz ($currSym/kWh)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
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
                                    value = electricConsumption,
                                    onValueChange = { electricConsumption = it },
                                    label = { Text("Consumo (kWh/100km)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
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
                        else -> { // Liquid Fuel
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = naftaPrice,
                                    onValueChange = { naftaPrice = it },
                                    label = { Text("Precio ($currSym/$fuelUnit)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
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
                                    value = naftaConsumption,
                                    onValueChange = { naftaConsumption = it },
                                    label = { Text("Consumo ($fuelUnit/100km)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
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
                    }
                }
            }
        }

        // 3. TARGETS & TAXES
            
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                border = BorderStroke(
                    1.5.dp,
                    if (fuelReminderEnabled) Color(0xFF0284C7) else Color(0xFF334155)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("⛽", fontSize = 22.sp)
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "RECORDATORIO DE COMBUSTIBLE / GNC",
                                    color = if (fuelReminderEnabled) Color(0xFF38BDF8) else Color.White,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Avisa antes de que el tanque o tubo quede vacío",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 11.sp
                                )
                            }
                        }

                        Switch(
                            checked = fuelReminderEnabled,
                            onCheckedChange = { fuelReminderEnabled = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = Color(0xFF0284C7),
                                uncheckedThumbColor = Color(0xFF94A3B8),
                                uncheckedTrackColor = Color(0xFF334155)
                            )
                        )
                    }

                    Text(
                        text = "Lleva un contador automático de los kilómetros recorridos en cada viaje completado o aceptado. Cuando alcances el umbral fijado, emitirá una alerta sonora y notificación para recargar.",
                        color = Color(0xFF94A3B8),
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )

                    if (fuelReminderEnabled) {
                        val intVal = fuelReminderIntervalKm.toDoubleOrNull() ?: 150.0
                        val progress = (fuelReminderKmAccumulated / (if (intVal > 0) intVal else 150.0)).toFloat().coerceIn(0f, 1f)
                        val isDue = fuelReminderKmAccumulated >= intVal

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF0F172A), RoundedCornerShape(12.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Odómetro de Combustible:",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 12.sp
                                )
                                Text(
                                    text = "${String.format(java.util.Locale.US, "%.1f", fuelReminderKmAccumulated)} / ${intVal.toInt()} km",
                                    color = if (isDue) Color(0xFFEF4444) else Color(0xFF38BDF8),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            androidx.compose.material3.LinearProgressIndicator(
                                progress = progress,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                color = if (isDue) Color(0xFFEF4444) else if (progress > 0.75f) Color(0xFFF59E0B) else Color(0xFF0284C7),
                                trackColor = Color(0xFF1E293B)
                            )

                            if (isDue) {
                                Text(
                                    text = "⚠️ ¡Límite alcanzado! Recuerda recargar combustible o GNC.",
                                    color = Color(0xFFFCA5A5),
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        OutlinedTextField(
                            value = fuelReminderIntervalKm,
                            onValueChange = { fuelReminderIntervalKm = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Avisar cada cuántos kilómetros (ej: 150)") },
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

                        Button(
                            onClick = {
                                com.example.domain.FuelReminderHelper.resetFuelReminder(context)
                                fuelReminderKmAccumulated = 0.0
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("⛽ Reiniciar Odómetro a 0 km (Cargué Combustible)", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                        }
                    }
                }
            }
        }

        // DETECCIÓN Y ALERTA DE MÚLTIPLES PARADAS
            
        item {
            Button(
                onClick = {

                    val nPrice = naftaPrice.toDoubleOrNull() ?: currentCountry.defaultFuelPrice
                    val nCons = naftaConsumption.toDoubleOrNull() ?: 8.5
                    val gPrice = gncPrice.toDoubleOrNull() ?: currentCountry.defaultGncPrice
                    val gCons = gncConsumption.toDoubleOrNull() ?: 10.0
                    val mGncPerc = (mixedGncPercent.toDoubleOrNull() ?: 85.0).coerceIn(0.0, 100.0)
                    val ePrice = electricPrice.toDoubleOrNull() ?: 120.0
                    val eCons = electricConsumption.toDoubleOrNull() ?: 16.0
                    val vKm = currentVehicleKm.toDoubleOrNull() ?: 120000.0

                    val updated = currentConfig.copy(
                        fuelType = selectedFuelType,
                        naftaPricePerLiter = nPrice,
                        naftaConsumptionPer100Km = nCons,
                        gncPricePerM3 = gPrice,
                        gncConsumptionPer100Km = gCons,
                        mixedGncPercent = mGncPerc,
                        electricPricePerKwh = ePrice,
                        electricConsumptionPer100Km = eCons,
                        currentVehicleKm = vKm,
                        fuelPricePerLiter = if (selectedFuelType == "GNC") gPrice else nPrice,
                        fuelConsumptionPer100Km = if (selectedFuelType == "GNC") gCons else nCons,
                        maintenanceCostPerKm = maintenancePerKm.toDoubleOrNull() ?: currentCountry.defaultWearCost,
                        platformCommissionPercent = 0.0,
                        taxPercent = taxPercent.toDoubleOrNull() ?: 0.0,
                        targetHourlyRate = targetHourlyRate.toDoubleOrNull() ?: currentCountry.defaultTargetHourly,
                        targetRatePerKm = targetRatePerKm.toDoubleOrNull() ?: currentCountry.defaultTargetKm,
                        recommendationCriteria = recommendationCriteria,
                        maxTripDistanceKm = (maxTripDistanceKm.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                        autoDismissSeconds = (autoDismissSecs.toIntOrNull() ?: 10).coerceIn(3, 60),
                        autoSaveTrips = autoSaveTrips,
                        historyRetentionDays = historyRetentionDays,
                        audioAlertEnabled = audioAlertEnabled,
                        vibrationEnabled = vibrationEnabled,
                        filterPassengerRatingEnabled = filterPassengerRatingEnabled,
                        minPassengerRating = (minPassengerRating.toDoubleOrNull() ?: 4.75).coerceIn(3.0, 5.0),
                        filterPassengerTripsEnabled = filterPassengerTripsEnabled,
                        minPassengerTrips = (minPassengerTrips.toIntOrNull() ?: 10).coerceIn(1, 1000),
                        filterRestrictedZonesEnabled = filterRestrictedZonesEnabled,
                        financialGoalEnabled = financialGoalEnabled,
                        goalPeriod = goalPeriod,
                        dailyIncomeGoal = (dailyIncomeGoal.toDoubleOrNull() ?: currentCountry.defaultDailyGoal).coerceAtLeast(0.0),
                        weeklyIncomeGoal = (weeklyIncomeGoal.toDoubleOrNull() ?: currentCountry.defaultWeeklyGoal).coerceAtLeast(0.0),
                        bonusModeEnabled = bonusModeEnabled,
                        maxBonusDurationMinutes = (maxBonusDurationMinutes.toIntOrNull() ?: 10).coerceIn(1, 120),
                        bonusMissionTargetTrips = bonusTiersList.sumOf { it.extraTrips }.coerceAtLeast(1),
                        bonusMissionReward = bonusTiersList.sumOf { it.reward }.coerceAtLeast(0.0),
                        bonusCompletedTrips = bonusCompletedTrips.coerceAtLeast(0),
                        bonusTiers = bonusTiersList,
                        autoAcceptEnabled = currentConfig.autoAcceptEnabled,
                        autoAcceptBonusOnly = currentConfig.autoAcceptBonusOnly,
                        autoAcceptDelaySeconds = currentConfig.autoAcceptDelaySeconds,
                        wayHomeFilterEnabled = wayHomeFilterEnabled,
                        homeDestinationKeywords = homeDestinationKeywords.trim(),
                        hudNightModeEnabled = hudNightModeEnabled,
                        sosEmergencyPhone = sosEmergencyPhone.trim().ifEmpty { "911" },
                        audioChimeEnabled = audioChimeEnabled,
                        fuelReminderEnabled = fuelReminderEnabled,
                        fuelReminderIntervalKm = (fuelReminderIntervalKm.toDoubleOrNull() ?: 150.0).coerceAtLeast(10.0),
                        fuelReminderKmAccumulated = fuelReminderKmAccumulated,
                        alertMultipleStops = alertMultipleStops,
                        stopWaitPenaltyMinutes = (stopWaitPenaltyMinutes.toIntOrNull() ?: 5).coerceIn(0, 60),
                        compactOverlayMode = compactOverlayMode,
                        floatingBubbleMode = floatingBubbleMode,
                        showActiveTripPill = showActiveTripPill,
                        autoDetectTripEnd = autoDetectTripEnd,
                        preferredGpsApp = preferredGpsApp,
                        autoOpenGpsOnAccept = autoOpenGpsOnAccept,
                        autoDismissUnprofitable = autoDismissUnprofitable,
                        autoDismissUnprofitableSeconds = (autoDismissUnprofitableSeconds.toIntOrNull() ?: 3).coerceIn(1, 5),
                        showShiftSummaryOnStop = currentConfig.showShiftSummaryOnStop,
                        uberDistanceCalculationMode = uberDistanceCalculationMode
                    )
                    viewModel.updateConfig(updated)
                    if (historyRetentionDays > 0) {
                        viewModel.cleanHistoryAccordingToRetention()
                    }
                    val saveMsg = when (lang) {
                        "en" -> "Configuration saved successfully!"
                        "pt" -> "Configurações salvas com sucesso!"
                        else -> "¡Configuración guardada exitosamente!"
                    }
                    Toast.makeText(context, saveMsg, Toast.LENGTH_SHORT).show()
                
                    activeSection = SettingsSection.MAIN
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B))
            ) {
                Icon(Icons.Default.Save, contentDescription = null, tint = Color.Black)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = when (lang) {
                        "en" -> "Save Parameters"
                        "pt" -> "Salvar Parâmetros"
                        else -> "Guardar Parámetros"
                    },
                    color = Color.Black,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            }
        }

        }

        if (activeSection == SettingsSection.GOALS) {
            
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = when (lang) {
                            "en" -> "PROFIT TARGETS & TAXES"
                            "pt" -> "METAS DE LUCRO E IMPOSTOS"
                            else -> "METAS DE GANANCIA E IMPUESTOS"
                        },
                        color = Color(0xFF94A3B8),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )

                    OutlinedTextField(
                        value = targetHourlyRate,
                        onValueChange = { targetHourlyRate = it },
                        label = {
                            Text(
                                when (lang) {
                                    "en" -> "Minimum App Offer per Hour ($currSym/h)"
                                    "pt" -> "Oferta mínima por hora ($currSym/h)"
                                    else -> "Oferta mínima por hora ($currSym/h)"
                                }
                            )
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color(0xFF0F172A),
                            unfocusedContainerColor = Color(0xFF0F172A),
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        )
                    )

                    OutlinedTextField(
                        value = targetRatePerKm,
                        onValueChange = { targetRatePerKm = it },
                        label = {
                            Text(
                                when (lang) {
                                    "en" -> "Minimum Rate per Km ($currSym/km)"
                                    "pt" -> "Meta Mínima por Km ($currSym/km)"
                                    else -> "Meta Mínima por Km ($currSym/km)"
                                }
                            )
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color(0xFF0F172A),
                            unfocusedContainerColor = Color(0xFF0F172A),
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        )
                    )

                    // CRITERIO DE EVALUACIÓN DE OFERTAS
                    Text(
                        text = when (lang) {
                            "en" -> "RECOMMENDATION CRITERIA:"
                            "pt" -> "CRITÉRIO DE RECOMENDAÇÃO:"
                            else -> "CRITERIO DE RECOMENDACIÓN:"
                        },
                        color = Color(0xFF38BDF8),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 4.dp)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val criteriaOptions = remember {
                            listOf(
                                Triple("BOTH", "Ambos (Km y Hora)", "Equilibrado"),
                                Triple("KM_ONLY", "Solo por Km", "Prioriza ganancia x Km"),
                                Triple("HOURLY_ONLY", "Solo por Hora", "Prioriza ganancia x Hora"),
                                Triple("SHORT_TRIPS", "Viajes cortos", "Máx. km totales")
                            )
                        }
                        for (opt in criteriaOptions) {
                            val key = opt.first
                            val title = opt.second
                            val subtitle = opt.third
                            val isSel = recommendationCriteria == key
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSel) Color(0xFF0284C7).copy(alpha = 0.25f) else Color(0xFF0F172A),
                                border = BorderStroke(1.dp, if (isSel) Color(0xFF38BDF8) else Color(0xFF334155)),
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { recommendationCriteria = key }
                            ) {
                                Column(
                                    modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = title,
                                        color = if (isSel) Color(0xFF38BDF8) else Color.White,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = subtitle,
                                        color = Color(0xFF94A3B8),
                                        fontSize = 9.sp,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                        lineHeight = 11.sp
                                    )
                                }
                            }
                        }
                    }

                    // FILTRO DE VIAJES CORTOS (DISTANCIA MÁXIMA EN KM)
                    OutlinedTextField(
                        value = maxTripDistanceKm,
                        onValueChange = { maxTripDistanceKm = it },
                        label = {
                            Text(
                                when (lang) {
                                    "en" -> "Max Trip Distance (km) • 0 = No Limit"
                                    "pt" -> "Distância Máx de Corrida (km) • 0 = Sem Limite"
                                    else -> "Distancia Máxima de Viaje (km) • 0 = Sin Límite"
                                }
                            )
                        },
                        supportingText = {
                            val supportText = when (lang) {
                                "en" -> "Ideal for drivers who only want short trips (e.g. 8 km). Longer trips will be marked 'Unprofitable'."
                                "pt" -> "Ideal para motoristas que so querem viagens curtas (ex. 8 km). Corridas maiores serao rejeitadas."
                                else -> "Ideal para conductores que solo quieren viajes cortos (ej: 8 km). Viajes mayores se marcaran 'No Conviene'."
                            }
                            Text(
                                text = supportText,
                                color = Color(0xFF94A3B8),
                                fontSize = 11.sp
                            )
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color(0xFF0F172A),
                            unfocusedContainerColor = Color(0xFF0F172A),
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        )
                    )

                    OutlinedTextField(
                        value = taxPercent,
                        onValueChange = { taxPercent = it },
                        label = {
                            Text(
                                when (lang) {
                                    "en" -> "Taxes / Local withholding share (%)"
                                    "pt" -> "Impostos / Retenção opcional (%)"
                                    else -> "Impuestos / IIBB / Retenciones (%)"
                                }
                            )
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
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
        }

        // METAS FINANCIERAS DE INGRESOS (DIARIAS Y SEMANALES)
            
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                border = BorderStroke(1.dp, Color(0xFF00E676).copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    // Header
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.TrackChanges,
                                contentDescription = null,
                                tint = Color(0xFF00E676),
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = when (lang) {
                                    "en" -> "FINANCIAL INCOME GOALS"
                                    "pt" -> "METAS FINANCEIRAS DE GANHOS"
                                    else -> "METAS FINANCIERAS DE INGRESOS"
                                },
                                color = Color(0xFF00E676),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Switch(
                            checked = financialGoalEnabled,
                            onCheckedChange = { financialGoalEnabled = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.Black,
                                checkedTrackColor = Color(0xFF00C853)
                            )
                        )
                    }

                    Text(
                        text = when (lang) {
                            "en" -> "Set your target income for each day or week. The app displays a visual progress bar and predicts how many trips you need to reach it."
                            "pt" -> "Defina sua meta de ganhos diária ou semanal. O aplicativo mostra uma barra de progresso visual e calcula quantas corridas faltam."
                            else -> "Establece tu meta de ingresos para cada jornada o semana. La app te mostrará una barra de progreso visual y proyectará cuántos viajes te faltan para alcanzarla."
                        },
                        color = Color(0xFF94A3B8),
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )

                    if (financialGoalEnabled) {
                        // Period selector
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { goalPeriod = "DAILY" },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (goalPeriod == "DAILY") Color(0xFF00C853) else Color(0xFF0F172A)
                                )
                            ) {
                                Text(
                                    text = when (lang) {
                                        "en" -> "Daily Goal"
                                        "pt" -> "Meta Diária"
                                        else -> "Meta Diaria"
                                    },
                                    color = if (goalPeriod == "DAILY") Color.Black else Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Button(
                                onClick = { goalPeriod = "WEEKLY" },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (goalPeriod == "WEEKLY") Color(0xFF00C853) else Color(0xFF0F172A)
                                )
                            ) {
                                Text(
                                    text = when (lang) {
                                        "en" -> "Weekly Goal"
                                        "pt" -> "Meta Semanal"
                                        else -> "Meta Semanal"
                                    },
                                    color = if (goalPeriod == "WEEKLY") Color.Black else Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        // Daily Goal
                        OutlinedTextField(
                            value = dailyIncomeGoal,
                            onValueChange = { dailyIncomeGoal = it },
                            label = {
                                Text(
                                    when (lang) {
                                        "en" -> "Daily Income Goal ($currSym)"
                                        "pt" -> "Meta de Ingresso Diário ($currSym)"
                                        else -> "Meta de Ingresos Diarios ($currSym)"
                                    }
                                )
                            },
                            prefix = { Text("$currSym ", color = Color(0xFF00E676), fontWeight = FontWeight.Bold) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color(0xFF0F172A),
                                unfocusedContainerColor = Color(0xFF0F172A),
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            )
                        )

                        // Weekly Goal
                        OutlinedTextField(
                            value = weeklyIncomeGoal,
                            onValueChange = { weeklyIncomeGoal = it },
                            label = {
                                Text(
                                    when (lang) {
                                        "en" -> "Weekly Income Goal ($currSym)"
                                        "pt" -> "Meta de Ingresso Semanal ($currSym)"
                                        else -> "Meta de Ingresos Semanales ($currSym)"
                                    }
                                )
                            },
                            prefix = { Text("$currSym ", color = Color(0xFF00E676), fontWeight = FontWeight.Bold) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color(0xFF0F172A),
                                unfocusedContainerColor = Color(0xFF0F172A),
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            )
                        )

                        // Reset button
                        OutlinedButton(
                            onClick = {
                                dailyIncomeGoal = if (currentCountry.usesDecimals) String.format(java.util.Locale.US, "%.2f", currentCountry.defaultDailyGoal) else currentCountry.defaultDailyGoal.toInt().toString()
                                weeklyIncomeGoal = if (currentCountry.usesDecimals) String.format(java.util.Locale.US, "%.2f", currentCountry.defaultWeeklyGoal) else currentCountry.defaultWeeklyGoal.toInt().toString()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = when (lang) {
                                    "en" -> "Reset to ${currentCountry.name} defaults"
                                    "pt" -> "Padrão para ${currentCountry.name}"
                                    else -> "Valores sugeridos para ${currentCountry.name}"
                                },
                                color = Color(0xFF94A3B8),
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }

        // MODO TRABAJO CON BONOS / MISIONES POR TIEMPO
            
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                border = BorderStroke(
                    1.5.dp,
                    if (bonusModeEnabled) Color(0xFF00E676) else Color(0xFF334155)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    // Header con Switch
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                Icons.Default.Timer,
                                contentDescription = null,
                                tint = if (bonusModeEnabled) Color(0xFF00E676) else Color(0xFF94A3B8),
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = when (lang) {
                                        "en" -> "BONUS & MISSION MODE"
                                        "pt" -> "MODO TRABALHO COM BÔNUS"
                                        else -> "MODO TRABAJO CON BONOS"
                                    },
                                    color = if (bonusModeEnabled) Color(0xFF00E676) else Color.White,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = when (lang) {
                                        "en" -> "Evaluate by ride duration (minutes)"
                                        "pt" -> "Avalia por duração da corrida (minutos)"
                                        else -> "Califica por minutos de viaje (no km/h)"
                                    },
                                    color = Color(0xFF94A3B8),
                                    fontSize = 11.sp
                                )
                            }
                        }

                        Switch(
                            checked = bonusModeEnabled,
                            onCheckedChange = {
                                bonusModeEnabled = it
                                viewModel.setBonusModeEnabled(it)
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.Black,
                                checkedTrackColor = Color(0xFF00C853),
                                uncheckedThumbColor = Color(0xFF94A3B8),
                                uncheckedTrackColor = Color(0xFF334155)
                            )
                        )
                    }

                    Text(
                        text = when (lang) {
                            "en" -> "Activate when working for hourly bonuses or quota missions. The app ignores $/km and $/h metrics and classifies rides as 'Bonus Eligible' (Green) or 'Not Eligible' (Red) based only on duration."
                            "pt" -> "Ative para cumprir metas de corridas ou bônus. O sistema ignora as taxas de $/km e $/hora e classifica as corridas como 'Apta para Bônus' (Verde) ou 'Não Apta' (Vermelha) apenas pela duração."
                            else -> "Activa esta opción cuando trabajes para completar metas de cantidad de viajes o bonos. El sistema no tomará en cuenta los $/km ni $/hora, sino los minutos de duración para decirte si el viaje es Apto para Bono (Verde) o No Apto (Roja)."
                        },
                        color = Color(0xFF94A3B8),
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )

                    if (bonusModeEnabled) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF0F172A), RoundedCornerShape(12.dp))
                                .border(1.dp, Color(0xFF00E676).copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = when (lang) {
                                    "en" -> "Maximum ride duration allowed:"
                                    "pt" -> "Duração máxima da corrida permitida:"
                                    else -> "Tiempo máximo de viaje para bono:"
                                },
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )

                            OutlinedTextField(
                                value = maxBonusDurationMinutes,
                                onValueChange = { maxBonusDurationMinutes = it.filter { ch -> ch.isDigit() } },
                                label = {
                                    Text(
                                        when (lang) {
                                            "en" -> "Maximum time (minutes)"
                                            "pt" -> "Tempo máximo (minutos)"
                                            else -> "Tiempo máximo (minutos)"
                                        }
                                    )
                                },
                                placeholder = { Text("10") },
                                trailingIcon = {
                                    Text("min", color = Color(0xFF94A3B8), modifier = Modifier.padding(end = 12.dp))
                                },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp),
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = Color(0xFF1E293B),
                                    unfocusedContainerColor = Color(0xFF1E293B),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White
                                )
                            )

                            // Botones rápidos de minutos (Presets 8, 10, 12, 15, 20)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(8, 10, 12, 15, 20).forEach { mins ->
                                    val isSelected = maxBonusDurationMinutes == mins.toString()
                                    Button(
                                        onClick = { maxBonusDurationMinutes = mins.toString() },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(8.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (isSelected) Color(0xFF00C853) else Color(0xFF1E293B)
                                        ),
                                        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 4.dp, horizontal = 2.dp)
                                    ) {
                                        Text(
                                            text = "$mins m",
                                            color = if (isSelected) Color.Black else Color.White,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }

                            // Banner explicativo visual
                            val currentLimit = maxBonusDurationMinutes.toIntOrNull() ?: 10
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFF181D27), RoundedCornerShape(8.dp))
                                    .padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .background(Color(0xFF00E676), RoundedCornerShape(5.dp))
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "≤ $currentLimit min: APTO PARA BONO (Ventana Verde)",
                                        color = Color(0xFF00E676),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .background(Color(0xFFEF4444), RoundedCornerShape(5.dp))
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "> $currentLimit min: NO APTO PARA BONOS (Ventana Roja)",
                                        color = Color(0xFFFCA5A5),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            // Tramos del Bono / Misiones Escalonadas (Multi-Tier)
                            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF334155)))
                            Text(
                                text = "🎯 Tramos de Bonos / Misiones (Ej: DiDi):",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Configura cada tramo del bono. Si no llegas a completarlo todo, el sistema calculará y registrará exactamente el importe real que ganaste con los tramos completados.",
                                color = Color(0xFF94A3B8),
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            )

                            // List of Tiers
                            bonusTiersList.forEachIndexed { index, tier ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = Color(0xFF1E293B),
                                    border = BorderStroke(1.dp, Color(0xFF334155)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "Tramo ${index + 1}${if (index == 0) " (Primeros viajes)" else " (Viajes adicionales)"}",
                                                color = Color(0xFF38BDF8),
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            if (bonusTiersList.size > 1) {
                                                IconButton(
                                                    onClick = {
                                                        bonusTiersList = bonusTiersList.toMutableList().apply { removeAt(index) }
                                                    },
                                                    modifier = Modifier.size(24.dp)
                                                ) {
                                                    Icon(
                                                        Icons.Default.Delete,
                                                        contentDescription = "Eliminar tramo",
                                                        tint = Color(0xFFEF4444),
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            }
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            OutlinedTextField(
                                                value = tier.extraTrips.toString(),
                                                onValueChange = { input ->
                                                    val tripsVal = input.filter { it.isDigit() }.toIntOrNull() ?: 0
                                                    bonusTiersList = bonusTiersList.toMutableList().apply {
                                                        this[index] = tier.copy(extraTrips = tripsVal)
                                                    }
                                                },
                                                label = { Text("Viajes ${if (index == 0) "Meta" else "+Extra"}") },
                                                placeholder = { Text("9") },
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                                modifier = Modifier.weight(1f),
                                                shape = RoundedCornerShape(8.dp),
                                                colors = TextFieldDefaults.colors(
                                                    focusedContainerColor = Color(0xFF0F172A),
                                                    unfocusedContainerColor = Color(0xFF0F172A),
                                                    focusedTextColor = Color.White,
                                                    unfocusedTextColor = Color.White
                                                )
                                            )

                                            OutlinedTextField(
                                                value = tier.reward.toInt().toString(),
                                                onValueChange = { input ->
                                                    val rewardVal = input.filter { it.isDigit() }.toDoubleOrNull() ?: 0.0
                                                    bonusTiersList = bonusTiersList.toMutableList().apply {
                                                        this[index] = tier.copy(reward = rewardVal)
                                                    }
                                                },
                                                label = { Text("Premio ($currSym)") },
                                                placeholder = { Text("10000") },
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                                modifier = Modifier.weight(1f),
                                                shape = RoundedCornerShape(8.dp),
                                                colors = TextFieldDefaults.colors(
                                                    focusedContainerColor = Color(0xFF0F172A),
                                                    unfocusedContainerColor = Color(0xFF0F172A),
                                                    focusedTextColor = Color.White,
                                                    unfocusedTextColor = Color.White
                                                )
                                            )
                                        }
                                    }
                                }
                            }

                            // Botón para agregar más tramos
                            OutlinedButton(
                                onClick = {
                                    val nextNumber = bonusTiersList.size + 1
                                    bonusTiersList = bonusTiersList + com.example.data.model.BonusTier(
                                        tierNumber = nextNumber,
                                        extraTrips = 3,
                                        reward = 5000.0
                                    )
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, Color(0xFF00C853))
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, tint = Color(0xFF00C853), modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("+ Agregar Otro Tramo al Bono", color = Color(0xFF00C853), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }

                            // Resumen del Bono Escalonado y Progreso Actual
                            val totalBonusTrips = bonusTiersList.sumOf { it.extraTrips }.coerceAtLeast(1)
                            val totalBonusPotential = bonusTiersList.sumOf { it.reward }
                            val tempConfig = currentConfig.copy(bonusTiers = bonusTiersList, bonusCompletedTrips = bonusCompletedTrips)
                            val currentEarnedReal = tempConfig.calculateEarnedBonus(bonusCompletedTrips)
                            val tierStatus = tempConfig.getCurrentTierProgress(bonusCompletedTrips)

                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0xFF064E3B),
                                border = BorderStroke(1.dp, Color(0xFF059669)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("TOTAL OBJETIVO DEL BONO", color = Color(0xFF6EE7B7), fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                                        Text("$totalBonusTrips viajes • ${CurrencyFormatter.format(totalBonusPotential, currentConfig)}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Black)
                                    }

                                    HorizontalDivider(color = Color(0xFF059669).copy(alpha = 0.5f))

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column {
                                            Text(
                                                text = "Completados: $bonusCompletedTrips / $totalBonusTrips viajes",
                                                color = Color.White,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = if (tierStatus.isCompleted) "🎉 ¡Bono 100% completado!" else "Ganado de tramos completados: ${CurrencyFormatter.format(currentEarnedReal, currentConfig)}",
                                                color = Color(0xFF34D399),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.ExtraBold
                                            )
                                        }

                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Button(
                                                onClick = { bonusCompletedTrips += 1 },
                                                shape = RoundedCornerShape(6.dp),
                                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B)),
                                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                            ) {
                                                Text("+1", color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                            }
                                            OutlinedButton(
                                                onClick = { bonusCompletedTrips = 0 },
                                                shape = RoundedCornerShape(6.dp),
                                                border = BorderStroke(1.dp, Color(0xFFEF4444)),
                                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                            ) {
                                                Text("Reset", color = Color(0xFFFCA5A5), fontSize = 10.sp)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // AUTO-ACEPTADOR INTELIGENTE Y BOTÓN 1-TAP
            
        item {
            Button(
                onClick = {

                    val nPrice = naftaPrice.toDoubleOrNull() ?: currentCountry.defaultFuelPrice
                    val nCons = naftaConsumption.toDoubleOrNull() ?: 8.5
                    val gPrice = gncPrice.toDoubleOrNull() ?: currentCountry.defaultGncPrice
                    val gCons = gncConsumption.toDoubleOrNull() ?: 10.0
                    val mGncPerc = (mixedGncPercent.toDoubleOrNull() ?: 85.0).coerceIn(0.0, 100.0)
                    val ePrice = electricPrice.toDoubleOrNull() ?: 120.0
                    val eCons = electricConsumption.toDoubleOrNull() ?: 16.0
                    val vKm = currentVehicleKm.toDoubleOrNull() ?: 120000.0

                    val updated = currentConfig.copy(
                        fuelType = selectedFuelType,
                        naftaPricePerLiter = nPrice,
                        naftaConsumptionPer100Km = nCons,
                        gncPricePerM3 = gPrice,
                        gncConsumptionPer100Km = gCons,
                        mixedGncPercent = mGncPerc,
                        electricPricePerKwh = ePrice,
                        electricConsumptionPer100Km = eCons,
                        currentVehicleKm = vKm,
                        fuelPricePerLiter = if (selectedFuelType == "GNC") gPrice else nPrice,
                        fuelConsumptionPer100Km = if (selectedFuelType == "GNC") gCons else nCons,
                        maintenanceCostPerKm = maintenancePerKm.toDoubleOrNull() ?: currentCountry.defaultWearCost,
                        platformCommissionPercent = 0.0,
                        taxPercent = taxPercent.toDoubleOrNull() ?: 0.0,
                        targetHourlyRate = targetHourlyRate.toDoubleOrNull() ?: currentCountry.defaultTargetHourly,
                        targetRatePerKm = targetRatePerKm.toDoubleOrNull() ?: currentCountry.defaultTargetKm,
                        recommendationCriteria = recommendationCriteria,
                        maxTripDistanceKm = (maxTripDistanceKm.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                        autoDismissSeconds = (autoDismissSecs.toIntOrNull() ?: 10).coerceIn(3, 60),
                        autoSaveTrips = autoSaveTrips,
                        historyRetentionDays = historyRetentionDays,
                        audioAlertEnabled = audioAlertEnabled,
                        vibrationEnabled = vibrationEnabled,
                        filterPassengerRatingEnabled = filterPassengerRatingEnabled,
                        minPassengerRating = (minPassengerRating.toDoubleOrNull() ?: 4.75).coerceIn(3.0, 5.0),
                        filterPassengerTripsEnabled = filterPassengerTripsEnabled,
                        minPassengerTrips = (minPassengerTrips.toIntOrNull() ?: 10).coerceIn(1, 1000),
                        filterRestrictedZonesEnabled = filterRestrictedZonesEnabled,
                        financialGoalEnabled = financialGoalEnabled,
                        goalPeriod = goalPeriod,
                        dailyIncomeGoal = (dailyIncomeGoal.toDoubleOrNull() ?: currentCountry.defaultDailyGoal).coerceAtLeast(0.0),
                        weeklyIncomeGoal = (weeklyIncomeGoal.toDoubleOrNull() ?: currentCountry.defaultWeeklyGoal).coerceAtLeast(0.0),
                        bonusModeEnabled = bonusModeEnabled,
                        maxBonusDurationMinutes = (maxBonusDurationMinutes.toIntOrNull() ?: 10).coerceIn(1, 120),
                        bonusMissionTargetTrips = bonusTiersList.sumOf { it.extraTrips }.coerceAtLeast(1),
                        bonusMissionReward = bonusTiersList.sumOf { it.reward }.coerceAtLeast(0.0),
                        bonusCompletedTrips = bonusCompletedTrips.coerceAtLeast(0),
                        bonusTiers = bonusTiersList,
                        autoAcceptEnabled = currentConfig.autoAcceptEnabled,
                        autoAcceptBonusOnly = currentConfig.autoAcceptBonusOnly,
                        autoAcceptDelaySeconds = currentConfig.autoAcceptDelaySeconds,
                        wayHomeFilterEnabled = wayHomeFilterEnabled,
                        homeDestinationKeywords = homeDestinationKeywords.trim(),
                        hudNightModeEnabled = hudNightModeEnabled,
                        sosEmergencyPhone = sosEmergencyPhone.trim().ifEmpty { "911" },
                        audioChimeEnabled = audioChimeEnabled,
                        fuelReminderEnabled = fuelReminderEnabled,
                        fuelReminderIntervalKm = (fuelReminderIntervalKm.toDoubleOrNull() ?: 150.0).coerceAtLeast(10.0),
                        fuelReminderKmAccumulated = fuelReminderKmAccumulated,
                        alertMultipleStops = alertMultipleStops,
                        stopWaitPenaltyMinutes = (stopWaitPenaltyMinutes.toIntOrNull() ?: 5).coerceIn(0, 60),
                        compactOverlayMode = compactOverlayMode,
                        floatingBubbleMode = floatingBubbleMode,
                        showActiveTripPill = showActiveTripPill,
                        autoDetectTripEnd = autoDetectTripEnd,
                        preferredGpsApp = preferredGpsApp,
                        autoOpenGpsOnAccept = autoOpenGpsOnAccept,
                        autoDismissUnprofitable = autoDismissUnprofitable,
                        autoDismissUnprofitableSeconds = (autoDismissUnprofitableSeconds.toIntOrNull() ?: 3).coerceIn(1, 5),
                        showShiftSummaryOnStop = currentConfig.showShiftSummaryOnStop,
                        uberDistanceCalculationMode = uberDistanceCalculationMode
                    )
                    viewModel.updateConfig(updated)
                    if (historyRetentionDays > 0) {
                        viewModel.cleanHistoryAccordingToRetention()
                    }
                    val saveMsg = when (lang) {
                        "en" -> "Configuration saved successfully!"
                        "pt" -> "Configurações salvas com sucesso!"
                        else -> "¡Configuración guardada exitosamente!"
                    }
                    Toast.makeText(context, saveMsg, Toast.LENGTH_SHORT).show()
                
                    activeSection = SettingsSection.MAIN
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B))
            ) {
                Icon(Icons.Default.Save, contentDescription = null, tint = Color.Black)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = when (lang) {
                        "en" -> "Save Parameters"
                        "pt" -> "Salvar Parâmetros"
                        else -> "Guardar Parámetros"
                    },
                    color = Color.Black,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            }
        }

        }

        if (activeSection == SettingsSection.TRIPS) {
            
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                border = BorderStroke(1.dp, Color(0xFF00C853).copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .background(Color(0xFF00C853).copy(alpha = 0.15f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.TouchApp,
                                contentDescription = null,
                                tint = Color(0xFF00C853),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "ACEPTACIÓN MANUAL DE VIAJES",
                                color = Color.White,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Protección de estadísticas y exactitud del día",
                                color = Color(0xFF00C853),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Text(
                        text = "El sistema utiliza aceptación estrictamente MANUAL. Para evitar viajes fantasma o conteos erróneos en el cierre de caja (cuando una oferta no se concreta o la toma otro chofer), solo se contabilizan los viajes que aceptas tocando el botón del HUD flotante o que marcas manualmente en el historial.",
                        color = Color(0xFF94A3B8),
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )

                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color(0xFF064E3B).copy(alpha = 0.5f),
                        border = BorderStroke(1.dp, Color(0xFF059669).copy(alpha = 0.5f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("💡", fontSize = 14.sp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Si tomaste un viaje en Uber o DiDi y no alcanzaste a presionar el botón, puedes buscarlo en el historial de viajes y tocar '+ MARCAR COMO ACEPTADO'.",
                                color = Color(0xFFA7F3D0),
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            )
                        }
                    }
                }
            }
        }

        // FILTRO "RUMBO A CASA" (DESTINO PREFERIDO)
            
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                border = BorderStroke(
                    1.5.dp,
                    if (wayHomeFilterEnabled) Color(0xFF0D9488) else Color(0xFF334155)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                Icons.Default.TrackChanges,
                                contentDescription = null,
                                tint = if (wayHomeFilterEnabled) Color(0xFF2DD4BF) else Color(0xFF94A3B8),
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "FILTRO 'RUMBO A CASA'",
                                    color = if (wayHomeFilterEnabled) Color(0xFF2DD4BF) else Color.White,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Detecta viajes hacia tu zona de retorno",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 11.sp
                                )
                            }
                        }

                        Switch(
                            checked = wayHomeFilterEnabled,
                            onCheckedChange = { wayHomeFilterEnabled = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = Color(0xFF0D9488),
                                uncheckedThumbColor = Color(0xFF94A3B8),
                                uncheckedTrackColor = Color(0xFF334155)
                            )
                        )
                    }

                    Text(
                        text = "Ingresa los barrios, zonas o calles de tu casa separados por coma. Si el destino del viaje coincide, aparecerá una insignia esmeralda '🏠 RUMBO A CASA' y la voz te avisará de inmediato.",
                        color = Color(0xFF94A3B8),
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )

                    if (wayHomeFilterEnabled) {
                        OutlinedTextField(
                            value = homeDestinationKeywords,
                            onValueChange = { homeDestinationKeywords = it },
                            label = { Text("Zonas de casa (ej: Caballito, Flores, Morón)") },
                            placeholder = { Text("Centro, Palermo, Casa, Mi Barrio") },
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
            }
        }

        // MODO NOCTURNO HUD & SEGURIDAD SOS / CHIMES
            
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                border = BorderStroke(
                    1.5.dp,
                    if (alertMultipleStops) Color(0xFFF59E0B) else Color(0xFF334155)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("🛑", fontSize = 22.sp)
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "MÚLTIPLES PARADAS INTERMEDIAS",
                                    color = if (alertMultipleStops) Color(0xFFFBBF24) else Color.White,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Detecta y alerta si el viaje tiene paradas intermedias",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 11.sp
                                )
                            }
                        }

                        Switch(
                            checked = alertMultipleStops,
                            onCheckedChange = { alertMultipleStops = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = Color(0xFFD97706),
                                uncheckedThumbColor = Color(0xFF94A3B8),
                                uncheckedTrackColor = Color(0xFF334155)
                            )
                        )
                    }

                    Text(
                        text = "Los viajes con múltiples paradas suelen implicar largos tiempos de espera no remunerados. La app resalta una insignia 🛑 prominente en pantalla, la voz te advierte y suma los minutos de espera previstos al cálculo de rentabilidad horaria.",
                        color = Color(0xFF94A3B8),
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )

                    if (alertMultipleStops) {
                        OutlinedTextField(
                            value = stopWaitPenaltyMinutes,
                            onValueChange = { stopWaitPenaltyMinutes = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Minutos estimados de espera extra por parada (ej: 5)") },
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
            }
        }

        // Auto-guardado de ofertas
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when (lang) {
                                    "en" -> "Auto-save all offers to history"
                                    "pt" -> "Salvar todas as ofertas no histórico"
                                    else -> "Guardar todas las ofertas automáticamente"
                                },
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = when (lang) {
                                    "en" -> "Scanned offers are logged in history for review and earnings calculation."
                                    "pt" -> "Ofertas lidas são registradas no histórico para consulta e cálculos."
                                    else -> "Las ofertas leídas se registran en el historial para consulta y cálculos."
                                },
                                color = Color(0xFF94A3B8),
                                fontSize = 11.sp
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Switch(
                            checked = autoSaveTrips,
                            onCheckedChange = { autoSaveTrips = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = Color(0xFF10B981),
                                uncheckedThumbColor = Color(0xFF94A3B8),
                                uncheckedTrackColor = Color(0xFF334155)
                            )
                        )
                    }
                }
            }
        }

        // 6. ALMACENAMIENTO Y RETENCIÓN DE HISTORIAL
            
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Storage,
                            contentDescription = null,
                            tint = Color(0xFFA78BFA),
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = when (lang) {
                                    "en" -> "STORAGE & HISTORY RETENTION"
                                    "pt" -> "ARMAZENAMENTO E RETENÇÃO DE DADOS"
                                    else -> "ALMACENAMIENTO Y RETENCIÓN DE DATOS"
                                },
                                color = Color(0xFFA78BFA),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = when (lang) {
                                    "en" -> "Control how long trips are stored in your device memory"
                                    "pt" -> "Controle por quanto tempo as viagens ficam gravadas no celular"
                                    else -> "Elige cuánto tiempo guardar los viajes en tu teléfono"
                                },
                                color = Color(0xFF94A3B8),
                                fontSize = 11.sp
                            )
                        }
                    }

                    // Storage explanation box
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFF0F172A),
                        border = BorderStroke(1.dp, Color(0xFF334155)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = when (lang) {
                                    "en" -> "💾 Local Storage Info:"
                                    "pt" -> "💾 Informações de Espaço:"
                                    else -> "💾 Información de Almacenamiento:"
                                },
                                color = Color(0xFFA78BFA),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = when (lang) {
                                    "en" -> "Each trip takes less than 500 bytes. 1 full year of continuous driving (10,000 trips) uses less than 5 MB of phone storage. It will not slow down your phone."
                                    "pt" -> "Cada corrida ocupa menos de 500 bytes. 1 ano de trabalho (10.000 viagens) usa menos de 5 MB de memória. Não deixa o celular lento."
                                    else -> "Cada viaje ocupa menos de 500 bytes. 1 año completo de uso continuo (10.000 viajes) ocupa menos de 5 MB de espacio. No ralentiza el teléfono."
                                },
                                color = Color(0xFFCBD5E1),
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            )
                        }
                    }

                    // Retention period dropdown / selection
                    val retentionOptions = listOf(
                        0 to when (lang) {
                            "en" -> "No limit (Keep forever)"
                            "pt" -> "Sem limite (Guardar sempre)"
                            else -> "Sin límite (Conservar siempre)"
                        },
                        7 to when (lang) {
                            "en" -> "7 days (1 week)"
                            "pt" -> "7 dias (1 semana)"
                            else -> "7 días (1 semana)"
                        },
                        15 to when (lang) {
                            "en" -> "15 days (2 weeks)"
                            "pt" -> "15 dias (2 semanas)"
                            else -> "15 días (2 semanas)"
                        },
                        30 to when (lang) {
                            "en" -> "30 days (1 month)"
                            "pt" -> "30 dias (1 mês)"
                            else -> "30 días (1 mes)"
                        },
                        60 to when (lang) {
                            "en" -> "60 days (2 months)"
                            "pt" -> "60 dias (2 meses)"
                            else -> "60 días (2 meses)"
                        },
                        90 to when (lang) {
                            "en" -> "90 days (3 months)"
                            "pt" -> "90 dias (3 meses)"
                            else -> "90 días (3 meses)"
                        },
                        180 to when (lang) {
                            "en" -> "180 days (6 months)"
                            "pt" -> "180 dias (6 meses)"
                            else -> "180 días (6 meses)"
                        },
                        365 to when (lang) {
                            "en" -> "365 days (1 year)"
                            "pt" -> "365 dias (1 ano)"
                            else -> "365 días (1 año)"
                        }
                    )

                    val currentOptionLabel = retentionOptions.firstOrNull { it.first == historyRetentionDays }?.second
                        ?: "$historyRetentionDays días"

                    Column {
                        Text(
                            text = when (lang) {
                                "en" -> "Automatic History Retention Policy:"
                                "pt" -> "Política de Retenção Automática:"
                                else -> "¿Cuánto tiempo deseas conservar el historial?"
                            },
                            color = Color.White,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(6.dp))

                        Box(modifier = Modifier.fillMaxWidth()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0xFF0F172A),
                                border = BorderStroke(1.dp, Color(0xFFA78BFA).copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { retentionDropdownExpanded = true }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = currentOptionLabel,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp
                                    )
                                    Icon(
                                        Icons.Default.ArrowDropDown,
                                        contentDescription = null,
                                        tint = Color(0xFFA78BFA)
                                    )
                                }
                            }

                            DropdownMenu(
                                expanded = retentionDropdownExpanded,
                                onDismissRequest = { retentionDropdownExpanded = false },
                                modifier = Modifier.background(Color(0xFF1E293B))
                            ) {
                                retentionOptions.forEach { (days, label) ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = label,
                                                color = if (days == historyRetentionDays) Color(0xFF00E676) else Color.White,
                                                fontWeight = if (days == historyRetentionDays) FontWeight.Bold else FontWeight.Normal
                                            )
                                        },
                                        onClick = {
                                            historyRetentionDays = days
                                            retentionDropdownExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = if (historyRetentionDays == 0) {
                            when (lang) {
                                "en" -> "Trips will never be deleted automatically."
                                "pt" -> "As viagens nunca serão apagadas automaticamente."
                                else -> "Los viajes nunca se borrarán automáticamente."
                            }
                        } else {
                            when (lang) {
                                "en" -> "Trips older than $historyRetentionDays days will be purged on app launch and when saving."
                                "pt" -> "Viagens com mais de $historyRetentionDays dias serão excluídas ao iniciar o app."
                                else -> "Los viajes con más de $historyRetentionDays días de antigüedad se depurarán al iniciar la app y al guardar cambios."
                            }
                        },
                        color = Color(0xFF94A3B8),
                        fontSize = 11.sp
                    )

                    BackupRestoreSection(viewModel = viewModel, lang = lang)

                    // Action buttons: Clean now & Export to CSV/Excel
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                if (historyRetentionDays <= 0) {
                                    Toast.makeText(
                                        context,
                                        "Tienes seleccionada la opción 'Sin límite'. Elige 7, 15, 30, 60, 90 o 365 días para aplicar una limpieza por tiempo.",
                                        Toast.LENGTH_LONG
                                    ).show()
                                } else {
                                    viewModel.cleanHistoryOlderThanDays(historyRetentionDays) { deleted ->
                                        val msg = if (deleted > 0) {
                                            "Se limpiaron $deleted viajes con más de $historyRetentionDays días."
                                        } else {
                                            "No se encontraron viajes con más de $historyRetentionDays días."
                                        }
                                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E293B)),
                            border = BorderStroke(1.dp, Color(0xFFA78BFA).copy(alpha = 0.5f)),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.CleaningServices, contentDescription = null, tint = Color(0xFFA78BFA), modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = when (lang) {
                                    "en" -> "Purge Now"
                                    "pt" -> "Limpar Agora"
                                    else -> "Limpiar Antiguos"
                                },
                                color = Color(0xFFA78BFA),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Button(
                            onClick = {
                                viewModel.exportTripsToCsv(context)
                            },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.FileDownload, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = when (lang) {
                                    "en" -> "Export CSV"
                                    "pt" -> "Exportar CSV"
                                    else -> "Exportar CSV"
                                },
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    // Clear all button (red text)
                    OutlinedButton(
                        onClick = { showClearConfirmDialog = true },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = null, tint = Color(0xFFEF4444), modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = when (lang) {
                                "en" -> "Clear Entire Trip History"
                                "pt" -> "Apagar Todo o Histórico"
                                else -> "Vaciar Todo el Historial de Viajes"
                            },
                            color = Color(0xFFEF4444),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
            
        item {
            Button(
                onClick = {

                    val nPrice = naftaPrice.toDoubleOrNull() ?: currentCountry.defaultFuelPrice
                    val nCons = naftaConsumption.toDoubleOrNull() ?: 8.5
                    val gPrice = gncPrice.toDoubleOrNull() ?: currentCountry.defaultGncPrice
                    val gCons = gncConsumption.toDoubleOrNull() ?: 10.0
                    val mGncPerc = (mixedGncPercent.toDoubleOrNull() ?: 85.0).coerceIn(0.0, 100.0)
                    val ePrice = electricPrice.toDoubleOrNull() ?: 120.0
                    val eCons = electricConsumption.toDoubleOrNull() ?: 16.0
                    val vKm = currentVehicleKm.toDoubleOrNull() ?: 120000.0

                    val updated = currentConfig.copy(
                        fuelType = selectedFuelType,
                        naftaPricePerLiter = nPrice,
                        naftaConsumptionPer100Km = nCons,
                        gncPricePerM3 = gPrice,
                        gncConsumptionPer100Km = gCons,
                        mixedGncPercent = mGncPerc,
                        electricPricePerKwh = ePrice,
                        electricConsumptionPer100Km = eCons,
                        currentVehicleKm = vKm,
                        fuelPricePerLiter = if (selectedFuelType == "GNC") gPrice else nPrice,
                        fuelConsumptionPer100Km = if (selectedFuelType == "GNC") gCons else nCons,
                        maintenanceCostPerKm = maintenancePerKm.toDoubleOrNull() ?: currentCountry.defaultWearCost,
                        platformCommissionPercent = 0.0,
                        taxPercent = taxPercent.toDoubleOrNull() ?: 0.0,
                        targetHourlyRate = targetHourlyRate.toDoubleOrNull() ?: currentCountry.defaultTargetHourly,
                        targetRatePerKm = targetRatePerKm.toDoubleOrNull() ?: currentCountry.defaultTargetKm,
                        recommendationCriteria = recommendationCriteria,
                        maxTripDistanceKm = (maxTripDistanceKm.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                        autoDismissSeconds = (autoDismissSecs.toIntOrNull() ?: 10).coerceIn(3, 60),
                        autoSaveTrips = autoSaveTrips,
                        historyRetentionDays = historyRetentionDays,
                        audioAlertEnabled = audioAlertEnabled,
                        vibrationEnabled = vibrationEnabled,
                        filterPassengerRatingEnabled = filterPassengerRatingEnabled,
                        minPassengerRating = (minPassengerRating.toDoubleOrNull() ?: 4.75).coerceIn(3.0, 5.0),
                        filterPassengerTripsEnabled = filterPassengerTripsEnabled,
                        minPassengerTrips = (minPassengerTrips.toIntOrNull() ?: 10).coerceIn(1, 1000),
                        filterRestrictedZonesEnabled = filterRestrictedZonesEnabled,
                        financialGoalEnabled = financialGoalEnabled,
                        goalPeriod = goalPeriod,
                        dailyIncomeGoal = (dailyIncomeGoal.toDoubleOrNull() ?: currentCountry.defaultDailyGoal).coerceAtLeast(0.0),
                        weeklyIncomeGoal = (weeklyIncomeGoal.toDoubleOrNull() ?: currentCountry.defaultWeeklyGoal).coerceAtLeast(0.0),
                        bonusModeEnabled = bonusModeEnabled,
                        maxBonusDurationMinutes = (maxBonusDurationMinutes.toIntOrNull() ?: 10).coerceIn(1, 120),
                        bonusMissionTargetTrips = bonusTiersList.sumOf { it.extraTrips }.coerceAtLeast(1),
                        bonusMissionReward = bonusTiersList.sumOf { it.reward }.coerceAtLeast(0.0),
                        bonusCompletedTrips = bonusCompletedTrips.coerceAtLeast(0),
                        bonusTiers = bonusTiersList,
                        autoAcceptEnabled = currentConfig.autoAcceptEnabled,
                        autoAcceptBonusOnly = currentConfig.autoAcceptBonusOnly,
                        autoAcceptDelaySeconds = currentConfig.autoAcceptDelaySeconds,
                        wayHomeFilterEnabled = wayHomeFilterEnabled,
                        homeDestinationKeywords = homeDestinationKeywords.trim(),
                        hudNightModeEnabled = hudNightModeEnabled,
                        sosEmergencyPhone = sosEmergencyPhone.trim().ifEmpty { "911" },
                        audioChimeEnabled = audioChimeEnabled,
                        fuelReminderEnabled = fuelReminderEnabled,
                        fuelReminderIntervalKm = (fuelReminderIntervalKm.toDoubleOrNull() ?: 150.0).coerceAtLeast(10.0),
                        fuelReminderKmAccumulated = fuelReminderKmAccumulated,
                        alertMultipleStops = alertMultipleStops,
                        stopWaitPenaltyMinutes = (stopWaitPenaltyMinutes.toIntOrNull() ?: 5).coerceIn(0, 60),
                        compactOverlayMode = compactOverlayMode,
                        floatingBubbleMode = floatingBubbleMode,
                        showActiveTripPill = showActiveTripPill,
                        autoDetectTripEnd = autoDetectTripEnd,
                        preferredGpsApp = preferredGpsApp,
                        autoOpenGpsOnAccept = autoOpenGpsOnAccept,
                        autoDismissUnprofitable = autoDismissUnprofitable,
                        autoDismissUnprofitableSeconds = (autoDismissUnprofitableSeconds.toIntOrNull() ?: 3).coerceIn(1, 5),
                        showShiftSummaryOnStop = currentConfig.showShiftSummaryOnStop,
                        uberDistanceCalculationMode = uberDistanceCalculationMode
                    )
                    viewModel.updateConfig(updated)
                    if (historyRetentionDays > 0) {
                        viewModel.cleanHistoryAccordingToRetention()
                    }
                    val saveMsg = when (lang) {
                        "en" -> "Configuration saved successfully!"
                        "pt" -> "Configurações salvas com sucesso!"
                        else -> "¡Configuración guardada exitosamente!"
                    }
                    Toast.makeText(context, saveMsg, Toast.LENGTH_SHORT).show()
                
                    activeSection = SettingsSection.MAIN
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B))
            ) {
                Icon(Icons.Default.Save, contentDescription = null, tint = Color.Black)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = when (lang) {
                        "en" -> "Save Parameters"
                        "pt" -> "Salvar Parâmetros"
                        else -> "Guardar Parámetros"
                    },
                    color = Color.Black,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            }
        }

        }

        if (activeSection == SettingsSection.FLOATING) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF131B28)),
                    border = BorderStroke(1.dp, Color(0xFF1E293B)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // 1. Cartel flotante compacto
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Cartel flotante compacto",
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "Reduce altura del cartel sobre el mapa",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 11.5.sp
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Switch(
                                    checked = compactOverlayMode,
                                    onCheckedChange = { compactOverlayMode = it },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color.White,
                                        checkedTrackColor = Color(0xFF00C853),
                                        uncheckedThumbColor = Color(0xFF94A3B8),
                                        uncheckedTrackColor = Color(0xFF334155)
                                    )
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = "Info",
                                    tint = Color(0xFF64748B),
                                    modifier = Modifier
                                    .size(18.dp)
                                    .clickable {
                                        Toast.makeText(context, "Reduce la altura del cartel un 45% para mayor visibilidad del mapa.", Toast.LENGTH_SHORT).show()
                                    }
                                )
                            }
                        }

                        HorizontalDivider(color = Color(0xFF1E293B), thickness = 0.8.dp)

                        // 2. Burbuja flotante arrastrable
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("💬", fontSize = 13.sp)
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text(
                                        text = "Burbuja flotante arrastrable",
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "Arrastrable o iniciar minimizada",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 11.5.sp
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Switch(
                                    checked = floatingBubbleMode,
                                    onCheckedChange = { floatingBubbleMode = it },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color.White,
                                        checkedTrackColor = Color(0xFF00C853),
                                        uncheckedThumbColor = Color(0xFF94A3B8),
                                        uncheckedTrackColor = Color(0xFF334155)
                                    )
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = "Info",
                                    tint = Color(0xFF64748B),
                                    modifier = Modifier
                                    .size(18.dp)
                                    .clickable {
                                        Toast.makeText(context, "Permite mover la ventana con el dedo y minimizarla a una burbuja flotante compacta.", Toast.LENGTH_SHORT).show()
                                    }
                                )
                            }
                        }

                        HorizontalDivider(color = Color(0xFF1E293B), thickness = 0.8.dp)

                        // 3. Widget flotante (Pill HUD)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.Timer,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text(
                                        text = "Widget flotante (Pill HUD)",
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "Cronómetro, tarifa y fin de viaje sobre el mapa",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 11.5.sp
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Switch(
                                    checked = showActiveTripPill,
                                    onCheckedChange = { showActiveTripPill = it },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color.White,
                                        checkedTrackColor = Color(0xFF00C853),
                                        uncheckedThumbColor = Color(0xFF94A3B8),
                                        uncheckedTrackColor = Color(0xFF334155)
                                    )
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = "Info",
                                    tint = Color(0xFF64748B),
                                    modifier = Modifier
                                    .size(18.dp)
                                    .clickable {
                                        Toast.makeText(context, "Muestra una píldora flotante con cronómetro y tarifa en tiempo real sobre tu GPS.", Toast.LENGTH_SHORT).show()
                                    }
                                )
                            }
                        }

                        HorizontalDivider(color = Color(0xFF1E293B), thickness = 0.8.dp)

                        // 4. Modo nocturno HUD (AMOLED)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Modo nocturno HUD (AMOLED)",
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "Negro puro para evitar reflejos de noche",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 11.5.sp
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Switch(
                                    checked = hudNightModeEnabled,
                                    onCheckedChange = { hudNightModeEnabled = it },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color.White,
                                        checkedTrackColor = Color(0xFF00C853),
                                        uncheckedThumbColor = Color(0xFF94A3B8),
                                        uncheckedTrackColor = Color(0xFF334155)
                                    )
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = "Info",
                                    tint = Color(0xFF64748B),
                                    modifier = Modifier
                                    .size(18.dp)
                                    .clickable {
                                        Toast.makeText(context, "Fondo negro puro 100% AMOLED que minimiza reflejos nocturnos en el parabrisas.", Toast.LENGTH_SHORT).show()
                                    }
                                )
                            }
                        }

                        HorizontalDivider(color = Color(0xFF1E293B), thickness = 0.8.dp)

                        // 5. Auto-descartar no rentables
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Ocultar cartel si no conviene",
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "Oculta el cartel flotante en 2-3s (nunca rechaza en Uber/DiDi)",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 11.5.sp
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Switch(
                                    checked = autoDismissUnprofitable,
                                    onCheckedChange = { autoDismissUnprofitable = it },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color.White,
                                        checkedTrackColor = Color(0xFF00C853),
                                        uncheckedThumbColor = Color(0xFF94A3B8),
                                        uncheckedTrackColor = Color(0xFF334155)
                                    )
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = "Info",
                                    tint = Color(0xFF64748B),
                                    modifier = Modifier
                                    .size(18.dp)
                                    .clickable {
                                        Toast.makeText(context, "Oculta solo el cartel de Conductores Pro en 2-3 segundos si la oferta no supera tu criterio; nunca toca Uber ni DiDi.", Toast.LENGTH_SHORT).show()
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // PRIORIDAD VISUAL EN CARTEL
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF131B28)),
                    border = BorderStroke(1.dp, Color(0xFF1E293B)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "PRIORIDAD VISUAL EN CARTEL",
                            color = Color(0xFF94A3B8),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.5.sp
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val isEquilibrado = recommendationCriteria == "BOTH" && !wayHomeFilterEnabled
                            val isRumboCasa = wayHomeFilterEnabled
                            val isViajesCortos = maxTripDistanceKm.toDoubleOrNull()?.let { it > 0.0 } ?: false

                            // Chip 1: Equilibrado
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isEquilibrado) Color(0xFF00C853) else Color(0xFF0F172A),
                                border = BorderStroke(1.dp, if (isEquilibrado) Color(0xFF00C853) else Color(0xFF334155)),
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        recommendationCriteria = "BOTH"
                                        wayHomeFilterEnabled = false
                                    }
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Equilibrado",
                                        color = if (isEquilibrado) Color.Black else Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp
                                    )
                                }
                            }

                            // Chip 2: Rumbo a casa
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isRumboCasa) Color(0xFF00C853) else Color(0xFF0F172A),
                                border = BorderStroke(1.dp, if (isRumboCasa) Color(0xFF00C853) else Color(0xFF334155)),
                                modifier = Modifier
                                    .weight(1.1f)
                                    .clickable {
                                        wayHomeFilterEnabled = !wayHomeFilterEnabled
                                    }
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Rumbo a casa",
                                        color = if (isRumboCasa) Color.Black else Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp
                                    )
                                }
                            }

                            // Chip 3: Viajes cortos
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isViajesCortos) Color(0xFF00C853) else Color(0xFF0F172A),
                                border = BorderStroke(1.dp, if (isViajesCortos) Color(0xFF00C853) else Color(0xFF334155)),
                                modifier = Modifier
                                    .weight(1.1f)
                                    .clickable {
                                        maxTripDistanceKm = if (isViajesCortos) "0" else "6"
                                    }
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Viajes cortos",
                                        color = if (isViajesCortos) Color.Black else Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }

                        if (wayHomeFilterEnabled) {
                            Spacer(modifier = Modifier.height(4.dp))
                            OutlinedTextField(
                                value = homeDestinationKeywords,
                                onValueChange = { homeDestinationKeywords = it },
                                label = { Text("Destino / Barrio casa (ej: Belgrano, Pilar, Centro)") },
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
                }
            }

            // TEMPORIZADOR HUD (Duración en pantalla)
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF131B28)),
                    border = BorderStroke(1.dp, Color(0xFF1E293B)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "TEMPORIZADOR HUD",
                            color = Color(0xFF94A3B8),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.5.sp
                        )
                        // Botón Probar Ventana Flotante (10s)
                        OutlinedButton(
                            onClick = {
                                val secs = 10

                                if (android.provider.Settings.canDrawOverlays(context)) {
                                    val testTrip = com.example.domain.ProfitCalculator.calculate(
                                        grossFare = currentCountry.defaultTargetHourly * 0.45,
                                        distanceKm = 6.2,
                                        durationMinutes = 14.0,
                                        dynamicBonus = 0.0,
                                        config = currentConfig.copy(
                                            autoDismissSeconds = secs,
                                            compactOverlayMode = compactOverlayMode,
                                            hudNightModeEnabled = hudNightModeEnabled,
                                            floatingBubbleMode = floatingBubbleMode,
                                            showActiveTripPill = showActiveTripPill,
                                            autoDismissUnprofitable = autoDismissUnprofitable,
                                            recommendationCriteria = recommendationCriteria,
                                            wayHomeFilterEnabled = wayHomeFilterEnabled
                                        ),
                                        platform = "UBER"
                                    )
                                    com.example.domain.LiveOfferAssistant.showFloatingOverlay(
                                        context = context,
                                        trip = testTrip,
                                        config = currentConfig.copy(
                                            autoDismissSeconds = secs,
                                            compactOverlayMode = compactOverlayMode,
                                            hudNightModeEnabled = hudNightModeEnabled,
                                            floatingBubbleMode = floatingBubbleMode,
                                            showActiveTripPill = showActiveTripPill,
                                            autoDismissUnprofitable = autoDismissUnprofitable,
                                            recommendationCriteria = recommendationCriteria,
                                            wayHomeFilterEnabled = wayHomeFilterEnabled
                                        ),
                                        durationSeconds = secs
                                    )
                                    Toast.makeText(context, "Mostrando HUD de prueba por ${secs}s", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, "Concede primero el permiso de superposición para probar el HUD", Toast.LENGTH_LONG).show()
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, Color(0xFF00C853).copy(alpha = 0.6f))
                        ) {
                            Text("⚡", fontSize = 14.sp)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Probar Ventana Flotante",
                                color = Color(0xFF00E676),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // BOTÓN GUARDAR PARÁMETROS
            item {
                Button(
                    onClick = {
                        val nPrice = naftaPrice.toDoubleOrNull() ?: currentCountry.defaultFuelPrice
                        val nCons = naftaConsumption.toDoubleOrNull() ?: 8.5
                        val gPrice = gncPrice.toDoubleOrNull() ?: currentCountry.defaultGncPrice
                        val gCons = gncConsumption.toDoubleOrNull() ?: 10.0
                        val mGncPerc = (mixedGncPercent.toDoubleOrNull() ?: 85.0).coerceIn(0.0, 100.0)
                        val ePrice = electricPrice.toDoubleOrNull() ?: 120.0
                        val eCons = electricConsumption.toDoubleOrNull() ?: 16.0
                        val vKm = currentVehicleKm.toDoubleOrNull() ?: 120000.0

                        val updated = currentConfig.copy(
                            fuelType = selectedFuelType,
                            naftaPricePerLiter = nPrice,
                            naftaConsumptionPer100Km = nCons,
                            gncPricePerM3 = gPrice,
                            gncConsumptionPer100Km = gCons,
                            mixedGncPercent = mGncPerc,
                            electricPricePerKwh = ePrice,
                            electricConsumptionPer100Km = eCons,
                            currentVehicleKm = vKm,
                            fuelPricePerLiter = if (selectedFuelType == "GNC") gPrice else nPrice,
                            fuelConsumptionPer100Km = if (selectedFuelType == "GNC") gCons else nCons,
                            maintenanceCostPerKm = maintenancePerKm.toDoubleOrNull() ?: currentCountry.defaultWearCost,
                            platformCommissionPercent = 0.0,
                            taxPercent = taxPercent.toDoubleOrNull() ?: 0.0,
                            targetHourlyRate = targetHourlyRate.toDoubleOrNull() ?: currentCountry.defaultTargetHourly,
                            targetRatePerKm = targetRatePerKm.toDoubleOrNull() ?: currentCountry.defaultTargetKm,
                            recommendationCriteria = recommendationCriteria,
                            maxTripDistanceKm = (maxTripDistanceKm.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                            autoDismissSeconds = (autoDismissSecs.toIntOrNull() ?: 10).coerceIn(3, 60),
                            autoSaveTrips = autoSaveTrips,
                            historyRetentionDays = historyRetentionDays,
                            audioAlertEnabled = audioAlertEnabled,
                            vibrationEnabled = vibrationEnabled,
                            filterPassengerRatingEnabled = filterPassengerRatingEnabled,
                            minPassengerRating = (minPassengerRating.toDoubleOrNull() ?: 4.75).coerceIn(3.0, 5.0),
                            filterPassengerTripsEnabled = filterPassengerTripsEnabled,
                            minPassengerTrips = (minPassengerTrips.toIntOrNull() ?: 10).coerceIn(1, 1000),
                            filterRestrictedZonesEnabled = filterRestrictedZonesEnabled,
                            financialGoalEnabled = financialGoalEnabled,
                            goalPeriod = goalPeriod,
                            dailyIncomeGoal = (dailyIncomeGoal.toDoubleOrNull() ?: currentCountry.defaultDailyGoal).coerceAtLeast(0.0),
                            weeklyIncomeGoal = (weeklyIncomeGoal.toDoubleOrNull() ?: currentCountry.defaultWeeklyGoal).coerceAtLeast(0.0),
                            bonusModeEnabled = bonusModeEnabled,
                            maxBonusDurationMinutes = (maxBonusDurationMinutes.toIntOrNull() ?: 10).coerceIn(1, 120),
                            bonusMissionTargetTrips = bonusTiersList.sumOf { it.extraTrips }.coerceAtLeast(1),
                            bonusMissionReward = bonusTiersList.sumOf { it.reward }.coerceAtLeast(0.0),
                            bonusCompletedTrips = bonusCompletedTrips.coerceAtLeast(0),
                            bonusTiers = bonusTiersList,
                            autoAcceptEnabled = currentConfig.autoAcceptEnabled,
                            autoAcceptBonusOnly = currentConfig.autoAcceptBonusOnly,
                            autoAcceptDelaySeconds = currentConfig.autoAcceptDelaySeconds,
                            wayHomeFilterEnabled = wayHomeFilterEnabled,
                            homeDestinationKeywords = homeDestinationKeywords.trim(),
                            hudNightModeEnabled = hudNightModeEnabled,
                            sosEmergencyPhone = sosEmergencyPhone.trim().ifEmpty { "911" },
                            audioChimeEnabled = audioChimeEnabled,
                            fuelReminderEnabled = fuelReminderEnabled,
                            fuelReminderIntervalKm = (fuelReminderIntervalKm.toDoubleOrNull() ?: 150.0).coerceAtLeast(10.0),
                            fuelReminderKmAccumulated = fuelReminderKmAccumulated,
                            alertMultipleStops = alertMultipleStops,
                            stopWaitPenaltyMinutes = (stopWaitPenaltyMinutes.toIntOrNull() ?: 5).coerceIn(0, 60),
                            compactOverlayMode = compactOverlayMode,
                            floatingBubbleMode = floatingBubbleMode,
                            showActiveTripPill = showActiveTripPill,
                            autoDetectTripEnd = autoDetectTripEnd,
                            preferredGpsApp = preferredGpsApp,
                            autoOpenGpsOnAccept = autoOpenGpsOnAccept,
                            autoDismissUnprofitable = autoDismissUnprofitable,
                            autoDismissUnprofitableSeconds = (autoDismissUnprofitableSeconds.toIntOrNull() ?: 3).coerceIn(1, 5),
                            showShiftSummaryOnStop = currentConfig.showShiftSummaryOnStop,
                            uberDistanceCalculationMode = uberDistanceCalculationMode
                        )
                        viewModel.updateConfig(updated)
                        Toast.makeText(context, "¡Parámetros de ventana flotante guardados!", Toast.LENGTH_SHORT).show()
                        activeSection = SettingsSection.MAIN
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B))
                ) {
                    Icon(Icons.Default.Save, contentDescription = null, tint = Color.Black)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Guardar Parámetros",
                        color = Color.Black,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                }
            }
        }

        if (activeSection == SettingsSection.MULTIAPP) {
            
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                border = BorderStroke(
                    1.5.dp,
                    Color(0xFF334155)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("🔀", fontSize = 22.sp)
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "GESTOR MULTI-APP INTELIGENTE",
                                    color = Color.White,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Uber • DiDi • Cabify simultáneos",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }

                    // Explicación técnica clara
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF0F172A), RoundedCornerShape(10.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "💡 ¿Tener todas las apps abiertas causa conflicto?",
                            color = Color(0xFF38BDF8),
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                        Text(
                            text = "No causa conflicto. Cada agente (Uber, DiDi y Cabify) opera de forma aislada según su aplicación y puedes tener las plataformas activas bajo tu propio control manual de conexión y desconexión.",
                            color = Color(0xFFCBD5E1),
                            fontSize = 11.5.sp,
                            lineHeight = 15.sp
                        )
                    }

                    // Opción: Detección Automática de Fin de Viaje por Pantalla
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Detección Automática de Fin de Viaje",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Detecta la pantalla de cobro o calificación de la misma plataforma (Uber, DiDi o Cabify) y finaliza solo ese viaje sin cerrar viajes de otras apps.",
                                color = Color(0xFF94A3B8),
                                fontSize = 11.sp
                            )
                        }
                        Switch(
                            checked = autoDetectTripEnd,
                            onCheckedChange = { autoDetectTripEnd = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color(0xFF10B981),
                                checkedTrackColor = Color(0xFF064E3B)
                            )
                        )
                    }

                    HorizontalDivider(color = Color(0xFF334155), thickness = 0.8.dp)

                    // Opción GPS: grabación optativa de recorridos reales en servicio de primer plano.
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Grabar recorridos con GPS (opcional)",
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Usa una notificación persistente con Pausar, Reanudar y Detener mientras haya un viaje activo (incluso usando Uber/DiDi). No solicita ubicación en segundo plano y arranca desactivado por defecto.",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 11.sp
                                )
                            }
                            Switch(
                                checked = gpsEnabled,
                                onCheckedChange = { enabled ->
                                    if (!enabled) {
                                        viewModel.stopGpsTracking()
                                    } else {
                                        val fineGranted = ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.ACCESS_FINE_LOCATION
                                        ) == PackageManager.PERMISSION_GRANTED
                                        val coarseGranted = ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.ACCESS_COARSE_LOCATION
                                        ) == PackageManager.PERMISSION_GRANTED
                                        if (fineGranted || coarseGranted) {
                                            viewModel.setGpsRecordingEnabled(true)
                                        } else {
                                            locationPermissionLauncher.launch(
                                                arrayOf(
                                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                                )
                                            )
                                        }
                                    }
                                },
                                modifier = Modifier.testTag("settings_gps_recording_switch"),
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color(0xFF10B981),
                                    checkedTrackColor = Color(0xFF064E3B)
                                )
                            )
                        }

                        if (gpsEnabled || gpsLocationState.message != null) {
                            val statusText = buildString {
                                append("Estado: ${gpsLocationState.status.label}")
                                if (gpsLocationState.activePlatform.isNotBlank()) {
                                    append(" · ${gpsLocationState.activePlatform}")
                                }
                                if (gpsLocationState.recordedPointsForTrip > 0) {
                                    append(" (${gpsLocationState.recordedPointsForTrip} pts)")
                                }
                                gpsLocationState.message?.let { append(" — $it") }
                            }
                            val statusColor = when (gpsLocationState.status) {
                                com.example.domain.geo.TripLocationStatus.RECORDING -> Color(0xFF10B981)
                                com.example.domain.geo.TripLocationStatus.START_BLOCKED,
                                com.example.domain.geo.TripLocationStatus.NO_PROVIDER,
                                com.example.domain.geo.TripLocationStatus.PERMISSION_MISSING -> Color(0xFFF59E0B)
                                else -> Color(0xFF94A3B8)
                            }
                            Text(
                                text = statusText,
                                color = statusColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (gpsEnabled && gpsLocationState.activeTripId > 0L) {
                                val isPaused = gpsLocationState.status == com.example.domain.geo.TripLocationStatus.PAUSED
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            if (isPaused) viewModel.resumeGpsTracking() else viewModel.pauseGpsTracking()
                                        },
                                        modifier = Modifier.testTag("settings_gps_pause_resume_button")
                                    ) {
                                        Text(if (isPaused) "Reanudar" else "Pausar", fontSize = 11.sp)
                                    }
                                    OutlinedButton(
                                        onClick = { viewModel.stopGpsTracking() },
                                        modifier = Modifier.testTag("settings_gps_stop_button")
                                    ) {
                                        Text("Detener", color = Color(0xFFFCA5A5), fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = Color(0xFF334155), thickness = 0.8.dp)

                    // Opción 7: Modo de cálculo de distancia para Uber / DiDi
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("🚗", fontSize = 18.sp, modifier = Modifier.padding(end = 8.dp))
                            Column {
                                Text(
                                    text = "Cálculo de distancia Uber & DiDi",
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Define cómo calcular $/km y $/h: incluyendo la recogida (TOTAL) o solo el tramo con pasajero (PARCIAL).",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp
                                )
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            LanguageChip(
                                label = "🗺 Viaje completo",
                                selected = uberDistanceCalculationMode == "TOTAL",
                                modifier = Modifier.weight(1f),
                                onClick = { uberDistanceCalculationMode = "TOTAL" }
                            )
                            LanguageChip(
                                label = "👤 Solo con pasajero",
                                selected = uberDistanceCalculationMode == "PARCIAL",
                                modifier = Modifier.weight(1f),
                                onClick = { uberDistanceCalculationMode = "PARCIAL" }
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFF0F172A),
                            border = BorderStroke(1.dp, Color(0xFF334155)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (uberDistanceCalculationMode == "TOTAL")
                                    "📊 Rentabilidad calculada sobre: recogida + viaje con pasajero."
                                else
                                    "📊 Rentabilidad calculada sobre: solo el tramo con pasajero a bordo.",
                                color = Color(0xFF94A3B8),
                                fontSize = 11.sp,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                        Text(
                            text = "El HUD siempre mostrará ambos tramos por separado (🚗 Recogida + 📍 Viaje).",
                            color = Color(0xFF64748B),
                            fontSize = 10.5.sp,
                            fontStyle = androidx.compose.ui.text.font.FontStyle.Italic
                        )
                    }
                }
            }
        }

        // 4. FILTROS DE PASAJERO Y SEGURIDAD PERSONALIZABLES
            
        item {
            Button(
                onClick = {

                    val nPrice = naftaPrice.toDoubleOrNull() ?: currentCountry.defaultFuelPrice
                    val nCons = naftaConsumption.toDoubleOrNull() ?: 8.5
                    val gPrice = gncPrice.toDoubleOrNull() ?: currentCountry.defaultGncPrice
                    val gCons = gncConsumption.toDoubleOrNull() ?: 10.0
                    val mGncPerc = (mixedGncPercent.toDoubleOrNull() ?: 85.0).coerceIn(0.0, 100.0)
                    val ePrice = electricPrice.toDoubleOrNull() ?: 120.0
                    val eCons = electricConsumption.toDoubleOrNull() ?: 16.0
                    val vKm = currentVehicleKm.toDoubleOrNull() ?: 120000.0

                    val updated = currentConfig.copy(
                        fuelType = selectedFuelType,
                        naftaPricePerLiter = nPrice,
                        naftaConsumptionPer100Km = nCons,
                        gncPricePerM3 = gPrice,
                        gncConsumptionPer100Km = gCons,
                        mixedGncPercent = mGncPerc,
                        electricPricePerKwh = ePrice,
                        electricConsumptionPer100Km = eCons,
                        currentVehicleKm = vKm,
                        fuelPricePerLiter = if (selectedFuelType == "GNC") gPrice else nPrice,
                        fuelConsumptionPer100Km = if (selectedFuelType == "GNC") gCons else nCons,
                        maintenanceCostPerKm = maintenancePerKm.toDoubleOrNull() ?: currentCountry.defaultWearCost,
                        platformCommissionPercent = 0.0,
                        taxPercent = taxPercent.toDoubleOrNull() ?: 0.0,
                        targetHourlyRate = targetHourlyRate.toDoubleOrNull() ?: currentCountry.defaultTargetHourly,
                        targetRatePerKm = targetRatePerKm.toDoubleOrNull() ?: currentCountry.defaultTargetKm,
                        recommendationCriteria = recommendationCriteria,
                        maxTripDistanceKm = (maxTripDistanceKm.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                        autoDismissSeconds = (autoDismissSecs.toIntOrNull() ?: 10).coerceIn(3, 60),
                        autoSaveTrips = autoSaveTrips,
                        historyRetentionDays = historyRetentionDays,
                        audioAlertEnabled = audioAlertEnabled,
                        vibrationEnabled = vibrationEnabled,
                        filterPassengerRatingEnabled = filterPassengerRatingEnabled,
                        minPassengerRating = (minPassengerRating.toDoubleOrNull() ?: 4.75).coerceIn(3.0, 5.0),
                        filterPassengerTripsEnabled = filterPassengerTripsEnabled,
                        minPassengerTrips = (minPassengerTrips.toIntOrNull() ?: 10).coerceIn(1, 1000),
                        filterRestrictedZonesEnabled = filterRestrictedZonesEnabled,
                        financialGoalEnabled = financialGoalEnabled,
                        goalPeriod = goalPeriod,
                        dailyIncomeGoal = (dailyIncomeGoal.toDoubleOrNull() ?: currentCountry.defaultDailyGoal).coerceAtLeast(0.0),
                        weeklyIncomeGoal = (weeklyIncomeGoal.toDoubleOrNull() ?: currentCountry.defaultWeeklyGoal).coerceAtLeast(0.0),
                        bonusModeEnabled = bonusModeEnabled,
                        maxBonusDurationMinutes = (maxBonusDurationMinutes.toIntOrNull() ?: 10).coerceIn(1, 120),
                        bonusMissionTargetTrips = bonusTiersList.sumOf { it.extraTrips }.coerceAtLeast(1),
                        bonusMissionReward = bonusTiersList.sumOf { it.reward }.coerceAtLeast(0.0),
                        bonusCompletedTrips = bonusCompletedTrips.coerceAtLeast(0),
                        bonusTiers = bonusTiersList,
                        autoAcceptEnabled = currentConfig.autoAcceptEnabled,
                        autoAcceptBonusOnly = currentConfig.autoAcceptBonusOnly,
                        autoAcceptDelaySeconds = currentConfig.autoAcceptDelaySeconds,
                        wayHomeFilterEnabled = wayHomeFilterEnabled,
                        homeDestinationKeywords = homeDestinationKeywords.trim(),
                        hudNightModeEnabled = hudNightModeEnabled,
                        sosEmergencyPhone = sosEmergencyPhone.trim().ifEmpty { "911" },
                        audioChimeEnabled = audioChimeEnabled,
                        fuelReminderEnabled = fuelReminderEnabled,
                        fuelReminderIntervalKm = (fuelReminderIntervalKm.toDoubleOrNull() ?: 150.0).coerceAtLeast(10.0),
                        fuelReminderKmAccumulated = fuelReminderKmAccumulated,
                        alertMultipleStops = alertMultipleStops,
                        stopWaitPenaltyMinutes = (stopWaitPenaltyMinutes.toIntOrNull() ?: 5).coerceIn(0, 60),
                        compactOverlayMode = compactOverlayMode,
                        floatingBubbleMode = floatingBubbleMode,
                        showActiveTripPill = showActiveTripPill,
                        autoDetectTripEnd = autoDetectTripEnd,
                        preferredGpsApp = preferredGpsApp,
                        autoOpenGpsOnAccept = autoOpenGpsOnAccept,
                        autoDismissUnprofitable = autoDismissUnprofitable,
                        autoDismissUnprofitableSeconds = (autoDismissUnprofitableSeconds.toIntOrNull() ?: 3).coerceIn(1, 5),
                        showShiftSummaryOnStop = currentConfig.showShiftSummaryOnStop,
                        uberDistanceCalculationMode = uberDistanceCalculationMode
                    )
                    viewModel.updateConfig(updated)
                    if (historyRetentionDays > 0) {
                        viewModel.cleanHistoryAccordingToRetention()
                    }
                    val saveMsg = when (lang) {
                        "en" -> "Configuration saved successfully!"
                        "pt" -> "Configurações salvas com sucesso!"
                        else -> "¡Configuración guardada exitosamente!"
                    }
                    Toast.makeText(context, saveMsg, Toast.LENGTH_SHORT).show()
                
                    activeSection = SettingsSection.MAIN
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B))
            ) {
                Icon(Icons.Default.Save, contentDescription = null, tint = Color.Black)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = when (lang) {
                        "en" -> "Save Parameters"
                        "pt" -> "Salvar Parâmetros"
                        else -> "Guardar Parámetros"
                    },
                    color = Color.Black,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            }
        }

        }

        if (activeSection == SettingsSection.PASSENGERS) {
            
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                border = BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    // Header
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Security,
                            contentDescription = null,
                            tint = Color(0xFFEF4444),
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = when (lang) {
                                "en" -> "PASSENGER & SAFETY FILTERS"
                                "pt" -> "FILTROS DE PASSAGEIRO E SEGURANÇA"
                                else -> "FILTROS DE PASAJERO Y SEGURIDAD"
                            },
                            color = Color(0xFFEF4444),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Text(
                        text = when (lang) {
                            "en" -> "Activate or deactivate each safety filter individually. Set your custom thresholds (stars, trip count, dangerous zones). Offers violating these criteria will trigger prominent alerts on your screen."
                            "pt" -> "Ative ou desative cada filtro de segurança individualmente e configure seus parâmetros desejados (estrelas, viagens, áreas). Alertas detalhados serão mostrados na tela."
                            else -> "Activa o desactiva cada filtro de forma individual y personaliza sus parámetros (estrellas mínimas, cantidad de viajes del pasajero y zonas a evitar). La alerta en pantalla te mostrará los datos y avisos correspondientes."
                        },
                        color = Color(0xFF94A3B8),
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )

                    // -------------------------------------------------------------
                    // FILTRO 1: CALIFICACIÓN MÍNIMA DE ESTRELLAS
                    // -------------------------------------------------------------
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF0F172A), RoundedCornerShape(12.dp))
                            .border(
                                width = 1.dp,
                                color = if (filterPassengerRatingEnabled) Color(0xFFFDE047).copy(alpha = 0.5f) else Color(0xFF334155),
                                shape = RoundedCornerShape(12.dp)
                            )
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    Icons.Default.Star,
                                    contentDescription = null,
                                    tint = if (filterPassengerRatingEnabled) Color(0xFFFDE047) else Color(0xFF64748B),
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = when (lang) {
                                            "en" -> "Filter by Star Rating"
                                            "pt" -> "Filtro por Avaliação (Estrelas)"
                                            else -> "Filtro por Estrellas del Pasajero"
                                        },
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp
                                    )
                                    Text(
                                        text = when (lang) {
                                            "en" -> "Detects rating on Uber, DiDi, Cabify, aRemo"
                                            "pt" -> "Detecta nota em Uber, DiDi, Cabify, aRemo"
                                            else -> "Detecta estrellas en Uber, DiDi, Cabify y aRemo"
                                        },
                                        color = Color(0xFF94A3B8),
                                        fontSize = 11.sp
                                    )
                                }
                            }
                            Switch(
                                checked = filterPassengerRatingEnabled,
                                onCheckedChange = { filterPassengerRatingEnabled = it },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color(0xFF0F172A),
                                    checkedTrackColor = Color(0xFFFDE047),
                                    uncheckedThumbColor = Color(0xFF94A3B8),
                                    uncheckedTrackColor = Color(0xFF334155)
                                )
                            )
                        }

                        if (filterPassengerRatingEnabled) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFF1E293B).copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = when (lang) {
                                            "en" -> "Minimum rating accepted:"
                                            "pt" -> "Nota mínima aceita:"
                                            else -> "Calificación mínima exigida:"
                                        },
                                        color = Color(0xFFE2E8F0),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = Color(0xFF78350F),
                                        border = BorderStroke(1.dp, Color(0xFFFDE047))
                                    ) {
                                        Text(
                                            text = "$minPassengerRating ★",
                                            color = Color(0xFFFDE047),
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                }

                                // Quick preset rating buttons
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf("4.70", "4.75", "4.80", "4.85", "4.90").forEach { preset ->
                                        val isSelected = minPassengerRating == preset
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (isSelected) Color(0xFFFDE047) else Color(0xFF0F172A),
                                            border = BorderStroke(1.dp, if (isSelected) Color(0xFFFDE047) else Color(0xFF334155)),
                                            modifier = Modifier
                                                .weight(1f)
                                                .clickable { minPassengerRating = preset }
                                        ) {
                                            Box(
                                                modifier = Modifier.padding(vertical = 8.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = "$preset★",
                                                    color = if (isSelected) Color.Black else Color.White,
                                                    fontSize = 11.sp,
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                                )
                                            }
                                        }
                                    }
                                }

                                Text(
                                    text = when (lang) {
                                        "en" -> "Passengers with less than $minPassengerRating★ will show a prominent warning alert on screen."
                                        "pt" -> "Passageiros com menos de $minPassengerRating★ exibirão um alerta em destaque na tela."
                                        else -> "Pasajeros con menos de $minPassengerRating★ mostrarán una advertencia destacada en pantalla."
                                    },
                                    color = Color(0xFF94A3B8),
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }

                    // -------------------------------------------------------------
                    // FILTRO 2: CANTIDAD MÍNIMA DE VIAJES DEL PASAJERO
                    // -------------------------------------------------------------
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF0F172A), RoundedCornerShape(12.dp))
                            .border(
                                width = 1.dp,
                                color = if (filterPassengerTripsEnabled) Color(0xFF38BDF8).copy(alpha = 0.5f) else Color(0xFF334155),
                                shape = RoundedCornerShape(12.dp)
                            )
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    Icons.Default.Person,
                                    contentDescription = null,
                                    tint = if (filterPassengerTripsEnabled) Color(0xFF38BDF8) else Color(0xFF64748B),
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = when (lang) {
                                            "en" -> "Filter by Trip Count"
                                            "pt" -> "Filtro por Quantidade de Viagens"
                                            else -> "Filtro por Cantidad de Viajes"
                                        },
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp
                                    )
                                    Text(
                                        text = when (lang) {
                                            "en" -> "Avoid brand new or low-history accounts"
                                            "pt" -> "Evita contas novas ou sem histórico"
                                            else -> "Evita cuentas nuevas o sin viajes previos"
                                        },
                                        color = Color(0xFF94A3B8),
                                        fontSize = 11.sp
                                    )
                                }
                            }
                            Switch(
                                checked = filterPassengerTripsEnabled,
                                onCheckedChange = { filterPassengerTripsEnabled = it },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color(0xFF0F172A),
                                    checkedTrackColor = Color(0xFF38BDF8),
                                    uncheckedThumbColor = Color(0xFF94A3B8),
                                    uncheckedTrackColor = Color(0xFF334155)
                                )
                            )
                        }

                        if (filterPassengerTripsEnabled) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFF1E293B).copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = when (lang) {
                                            "en" -> "Minimum trips required:"
                                            "pt" -> "Viagens mínimas exigidas:"
                                            else -> "Viajes mínimos requeridos:"
                                        },
                                        color = Color(0xFFE2E8F0),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = Color(0xFF1E3A8A),
                                        border = BorderStroke(1.dp, Color(0xFF38BDF8))
                                    ) {
                                        Text(
                                            text = "$minPassengerTrips viajes",
                                            color = Color(0xFF38BDF8),
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                }

                                // Quick preset trip buttons
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf("5", "10", "20", "30", "50").forEach { preset ->
                                        val isSelected = minPassengerTrips == preset
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (isSelected) Color(0xFF38BDF8) else Color(0xFF0F172A),
                                            border = BorderStroke(1.dp, if (isSelected) Color(0xFF38BDF8) else Color(0xFF334155)),
                                            modifier = Modifier
                                                .weight(1f)
                                                .clickable { minPassengerTrips = preset }
                                        ) {
                                            Box(
                                                modifier = Modifier.padding(vertical = 8.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = "$preset",
                                                    color = if (isSelected) Color.Black else Color.White,
                                                    fontSize = 12.sp,
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                                )
                                            }
                                        }
                                    }
                                }

                                Text(
                                    text = when (lang) {
                                        "en" -> "Accounts with fewer than $minPassengerTrips trips or 'New Passenger' will trigger a warning alert."
                                        "pt" -> "Passageiros com menos de $minPassengerTrips corridas ou 'Novo passageiro' acionarão um alerta."
                                        else -> "Pasajeros con menos de $minPassengerTrips viajes o cuentas nuevas activarán la alerta preventiva en pantalla."
                                    },
                                    color = Color(0xFF94A3B8),
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }

                    // -------------------------------------------------------------
                    // FILTRO 3: ZONAS A EVITAR / RESTRINGIDAS
                    // -------------------------------------------------------------
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF0F172A), RoundedCornerShape(12.dp))
                            .border(
                                width = 1.dp,
                                color = if (filterRestrictedZonesEnabled) Color(0xFFEF4444).copy(alpha = 0.5f) else Color(0xFF334155),
                                shape = RoundedCornerShape(12.dp)
                            )
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    Icons.Default.Block,
                                    contentDescription = null,
                                    tint = if (filterRestrictedZonesEnabled) Color(0xFFEF4444) else Color(0xFF64748B),
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = when (lang) {
                                            "en" -> "Filter by Restricted Zones"
                                            "pt" -> "Filtro por Áreas a Evitar"
                                            else -> "Filtro por Zonas a Evitar"
                                        },
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp
                                    )
                                    Text(
                                        text = when (lang) {
                                            "en" -> "Triggers alert if pickup or dropoff touches these areas"
                                            "pt" -> "Alerta sobre áreas perigosas no trajeto"
                                            else -> "Alerta si el origen o destino toca barrios a evitar"
                                        },
                                        color = Color(0xFF94A3B8),
                                        fontSize = 11.sp
                                    )
                                }
                            }
                            Switch(
                                checked = filterRestrictedZonesEnabled,
                                onCheckedChange = { filterRestrictedZonesEnabled = it },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color(0xFF0F172A),
                                    checkedTrackColor = Color(0xFFEF4444),
                                    uncheckedThumbColor = Color(0xFF94A3B8),
                                    uncheckedTrackColor = Color(0xFF334155)
                                )
                            )
                        }

                        if (filterRestrictedZonesEnabled) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedTextField(
                                        value = newZoneInput,
                                        onValueChange = { newZoneInput = it },
                                        placeholder = {
                                            Text(
                                                when (lang) {
                                                    "en" -> "e.g. Danger Zone, Slum 14, High Crime Ave"
                                                    "pt" -> "Ex: Bairro Perigoso, Favela X, Av. Y"
                                                    else -> "Ej: Villa 1-11-14, Fuerte Apache, Trujui..."
                                                },
                                                color = Color(0xFF64748B),
                                                fontSize = 12.sp
                                            )
                                        },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(10.dp),
                                        colors = TextFieldDefaults.colors(
                                            focusedContainerColor = Color(0xFF0F172A),
                                            unfocusedContainerColor = Color(0xFF0F172A),
                                            focusedTextColor = Color.White,
                                            unfocusedTextColor = Color.White
                                        )
                                    )

                                    Button(
                                        onClick = {
                                            if (newZoneInput.isNotBlank()) {
                                                viewModel.addRestrictedZone(newZoneInput.trim())
                                                newZoneInput = ""
                                            }
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444))
                                    ) {
                                        Icon(Icons.Default.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = when (lang) {
                                                "en" -> "Add"
                                                "pt" -> "Adicionar"
                                                else -> "Agregar"
                                            },
                                            color = Color.White,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp
                                        )
                                    }
                                }

                                val activeZones = currentConfig.restrictedZones
                                if (activeZones.isEmpty()) {
                                    Text(
                                        text = when (lang) {
                                            "en" -> "No restricted zones defined yet. Add keywords or neighborhoods above."
                                            "pt" -> "Nenhuma área restrita cadastrada. Adicione nomes de bairros acima."
                                            else -> "No tienes zonas agregadas. Agrega barrios o zonas arriba para protegerte."
                                        },
                                        color = Color(0xFF64748B),
                                        fontSize = 12.sp
                                    )
                                } else {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        activeZones.forEach { zone ->
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = Color(0xFF7F1D1D),
                                                border = BorderStroke(1.dp, Color(0xFFEF4444)),
                                                modifier = Modifier.padding(vertical = 2.dp)
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                                ) {
                                                    Text(
                                                        text = "⛔ $zone",
                                                        color = Color.White,
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Icon(
                                                        Icons.Default.Close,
                                                        contentDescription = "Eliminar",
                                                        tint = Color(0xFFFCA5A5),
                                                        modifier = Modifier
                                                            .size(16.dp)
                                                            .clickable {
                                                                viewModel.removeRestrictedZone(zone)
                                                            }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            Text(
                                text = when (lang) {
                                    "en" -> "Zone filter is temporarily disabled. You can reactivate it anytime."
                                    "pt" -> "Filtro de áreas está desativado temporariamente."
                                    else -> "Filtro de zonas desactivado temporalmente. No se generarán alertas de zona hasta que lo actives."
                                },
                                color = Color(0xFF64748B),
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
        }

        // 5. FLOATING HUD & VOICE ASSISTANT
            
        item {
            Button(
                onClick = {

                    val nPrice = naftaPrice.toDoubleOrNull() ?: currentCountry.defaultFuelPrice
                    val nCons = naftaConsumption.toDoubleOrNull() ?: 8.5
                    val gPrice = gncPrice.toDoubleOrNull() ?: currentCountry.defaultGncPrice
                    val gCons = gncConsumption.toDoubleOrNull() ?: 10.0
                    val mGncPerc = (mixedGncPercent.toDoubleOrNull() ?: 85.0).coerceIn(0.0, 100.0)
                    val ePrice = electricPrice.toDoubleOrNull() ?: 120.0
                    val eCons = electricConsumption.toDoubleOrNull() ?: 16.0
                    val vKm = currentVehicleKm.toDoubleOrNull() ?: 120000.0

                    val updated = currentConfig.copy(
                        fuelType = selectedFuelType,
                        naftaPricePerLiter = nPrice,
                        naftaConsumptionPer100Km = nCons,
                        gncPricePerM3 = gPrice,
                        gncConsumptionPer100Km = gCons,
                        mixedGncPercent = mGncPerc,
                        electricPricePerKwh = ePrice,
                        electricConsumptionPer100Km = eCons,
                        currentVehicleKm = vKm,
                        fuelPricePerLiter = if (selectedFuelType == "GNC") gPrice else nPrice,
                        fuelConsumptionPer100Km = if (selectedFuelType == "GNC") gCons else nCons,
                        maintenanceCostPerKm = maintenancePerKm.toDoubleOrNull() ?: currentCountry.defaultWearCost,
                        platformCommissionPercent = 0.0,
                        taxPercent = taxPercent.toDoubleOrNull() ?: 0.0,
                        targetHourlyRate = targetHourlyRate.toDoubleOrNull() ?: currentCountry.defaultTargetHourly,
                        targetRatePerKm = targetRatePerKm.toDoubleOrNull() ?: currentCountry.defaultTargetKm,
                        recommendationCriteria = recommendationCriteria,
                        maxTripDistanceKm = (maxTripDistanceKm.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                        autoDismissSeconds = (autoDismissSecs.toIntOrNull() ?: 10).coerceIn(3, 60),
                        autoSaveTrips = autoSaveTrips,
                        historyRetentionDays = historyRetentionDays,
                        audioAlertEnabled = audioAlertEnabled,
                        vibrationEnabled = vibrationEnabled,
                        filterPassengerRatingEnabled = filterPassengerRatingEnabled,
                        minPassengerRating = (minPassengerRating.toDoubleOrNull() ?: 4.75).coerceIn(3.0, 5.0),
                        filterPassengerTripsEnabled = filterPassengerTripsEnabled,
                        minPassengerTrips = (minPassengerTrips.toIntOrNull() ?: 10).coerceIn(1, 1000),
                        filterRestrictedZonesEnabled = filterRestrictedZonesEnabled,
                        financialGoalEnabled = financialGoalEnabled,
                        goalPeriod = goalPeriod,
                        dailyIncomeGoal = (dailyIncomeGoal.toDoubleOrNull() ?: currentCountry.defaultDailyGoal).coerceAtLeast(0.0),
                        weeklyIncomeGoal = (weeklyIncomeGoal.toDoubleOrNull() ?: currentCountry.defaultWeeklyGoal).coerceAtLeast(0.0),
                        bonusModeEnabled = bonusModeEnabled,
                        maxBonusDurationMinutes = (maxBonusDurationMinutes.toIntOrNull() ?: 10).coerceIn(1, 120),
                        bonusMissionTargetTrips = bonusTiersList.sumOf { it.extraTrips }.coerceAtLeast(1),
                        bonusMissionReward = bonusTiersList.sumOf { it.reward }.coerceAtLeast(0.0),
                        bonusCompletedTrips = bonusCompletedTrips.coerceAtLeast(0),
                        bonusTiers = bonusTiersList,
                        autoAcceptEnabled = currentConfig.autoAcceptEnabled,
                        autoAcceptBonusOnly = currentConfig.autoAcceptBonusOnly,
                        autoAcceptDelaySeconds = currentConfig.autoAcceptDelaySeconds,
                        wayHomeFilterEnabled = wayHomeFilterEnabled,
                        homeDestinationKeywords = homeDestinationKeywords.trim(),
                        hudNightModeEnabled = hudNightModeEnabled,
                        sosEmergencyPhone = sosEmergencyPhone.trim().ifEmpty { "911" },
                        audioChimeEnabled = audioChimeEnabled,
                        fuelReminderEnabled = fuelReminderEnabled,
                        fuelReminderIntervalKm = (fuelReminderIntervalKm.toDoubleOrNull() ?: 150.0).coerceAtLeast(10.0),
                        fuelReminderKmAccumulated = fuelReminderKmAccumulated,
                        alertMultipleStops = alertMultipleStops,
                        stopWaitPenaltyMinutes = (stopWaitPenaltyMinutes.toIntOrNull() ?: 5).coerceIn(0, 60),
                        compactOverlayMode = compactOverlayMode,
                        floatingBubbleMode = floatingBubbleMode,
                        showActiveTripPill = showActiveTripPill,
                        autoDetectTripEnd = autoDetectTripEnd,
                        preferredGpsApp = preferredGpsApp,
                        autoOpenGpsOnAccept = autoOpenGpsOnAccept,
                        autoDismissUnprofitable = autoDismissUnprofitable,
                        autoDismissUnprofitableSeconds = (autoDismissUnprofitableSeconds.toIntOrNull() ?: 3).coerceIn(1, 5),
                        showShiftSummaryOnStop = currentConfig.showShiftSummaryOnStop,
                        uberDistanceCalculationMode = uberDistanceCalculationMode
                    )
                    viewModel.updateConfig(updated)
                    if (historyRetentionDays > 0) {
                        viewModel.cleanHistoryAccordingToRetention()
                    }
                    val saveMsg = when (lang) {
                        "en" -> "Configuration saved successfully!"
                        "pt" -> "Configurações salvas com sucesso!"
                        else -> "¡Configuración guardada exitosamente!"
                    }
                    Toast.makeText(context, saveMsg, Toast.LENGTH_SHORT).show()
                
                    activeSection = SettingsSection.MAIN
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B))
            ) {
                Icon(Icons.Default.Save, contentDescription = null, tint = Color.Black)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = when (lang) {
                        "en" -> "Save Parameters"
                        "pt" -> "Salvar Parâmetros"
                        else -> "Guardar Parámetros"
                    },
                    color = Color.Black,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            }
        }

        }

        if (activeSection == SettingsSection.ALERTS) {
            
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                border = BorderStroke(1.dp, Color(0xFF64748B)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(
                        text = "🌙 MODO NOCTURNO HUD, SOS Y SONIDOS",
                        color = Color.White,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold
                    )

                    // Switch HUD Night Mode
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Modo Nocturno HUD (AMOLED Negro puro)", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            Text("Elimina el reflejo y encandilamiento en el parabrisas de noche", color = Color(0xFF94A3B8), fontSize = 11.sp)
                        }
                        Switch(
                            checked = hudNightModeEnabled,
                            onCheckedChange = { hudNightModeEnabled = it }
                        )
                    }

                    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF334155)))

                    // Switch Audio Chimes
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Alerta Sonora Instantánea (Chime)", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            Text("Beep instantáneo (0ms): agudo para viaje apto, grave para rechazo", color = Color(0xFF94A3B8), fontSize = 11.sp)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Button(
                                onClick = { com.example.domain.SoundChimeHelper.playProfitChime() },
                                shape = RoundedCornerShape(6.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF334155)),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                modifier = Modifier.padding(end = 6.dp)
                            ) {
                                Text("Probar", fontSize = 10.sp, color = Color.White)
                            }
                            Switch(
                                checked = audioChimeEnabled,
                                onCheckedChange = { audioChimeEnabled = it }
                            )
                        }
                    }

                    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF334155)))

                    // Teléfono de Emergencia SOS
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("🚨 Teléfono Botón SOS Rápido:", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        OutlinedTextField(
                            value = sosEmergencyPhone,
                            onValueChange = { sosEmergencyPhone = it },
                            label = { Text("Número de Emergencia (ej: 911)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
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
            }
        }

        // RECORDATORIO INTELIGENTE DE CARGA DE COMBUSTIBLE / GNC
            
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(
                        text = when (lang) {
                            "en" -> "FLOATING HUD & VOICE ASSISTANT"
                            "pt" -> "JANELA FLUTUANTE & ASSISTENTE DE VOZ"
                            else -> "VENTANA FLOTANTE Y ASISTENTE DE VOZ (TTS)"
                        },
                        color = Color(0xFF94A3B8),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )

                    OutlinedTextField(
                        value = autoDismissSecs,
                        onValueChange = { autoDismissSecs = it },
                        label = {
                            Text(
                                when (lang) {
                                    "en" -> "Auto-dismiss HUD after (seconds)"
                                    "pt" -> "Fechar HUD automaticamente após (segundos)"
                                    else -> "Cerrar HUD automáticamente tras (segundos)"
                                }
                            )
                        },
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

                    // 1. Voice Assistant (TTS) Switch
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF0F172A), RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.VolumeUp,
                                    contentDescription = null,
                                    tint = if (audioAlertEnabled) Color(0xFF00C853) else Color(0xFF64748B),
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = when (lang) {
                                            "en" -> "Voice Assistant (Read aloud)"
                                            "pt" -> "Assistente de Voz (Leitura em voz alta)"
                                            else -> "Asistente de Voz (Lectura en voz alta)"
                                        },
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = when (lang) {
                                            "en" -> "Speaks fare, net profit, distance and safety alert"
                                            "pt" -> "Fala o valor, lucro líquido, km e avisos de segurança"
                                            else -> "Dice en voz alta la app, ganancia limpia, km y alertas"
                                        },
                                        color = Color(0xFF94A3B8),
                                        fontSize = 11.sp
                                    )
                                }
                            }
                            Switch(
                                checked = audioAlertEnabled,
                                onCheckedChange = { audioAlertEnabled = it },
                                colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFF00C853))
                            )
                        }

                        if (audioAlertEnabled) {
                            OutlinedButton(
                                onClick = {
                                    val testSample = when (lang) {
                                        "pt" -> "Oferta da Uber. Lucro líquido de 25 reais. 5 quilômetros, 12 minutos. Corrida rentável."
                                        "en" -> "Uber offer. Net profit 15 dollars. 4 miles, 10 minutes. Profitable trip."
                                        else -> "Oferta de Uber. Ganancia limpia 3500 pesos. 6 kilómetros, 14 minutos. ¡Excelente viaje!"
                                    }
                                    com.example.domain.VoiceAssistant.speak(testSample, lang)
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, tint = Color(0xFF38BDF8), modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = when (lang) {
                                        "en" -> "Test Voice Sound"
                                        "pt" -> "Testar Voz de Leitura"
                                        else -> "🔊 Probar Voz del Asistente"
                                    },
                                    color = Color(0xFF38BDF8),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    // 2. Vibration Switch
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = when (lang) {
                                "en" -> "Haptic vibration on new offer"
                                "pt" -> "Vibração ao receber corrida"
                                else -> "Vibración al recibir oferta"
                            },
                            color = Color.White,
                            fontSize = 13.sp
                        )
                        Switch(
                            checked = vibrationEnabled,
                            onCheckedChange = { vibrationEnabled = it },
                            colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFF00C853))
                        )
                    }
                }
            }
        }

        // 5. DURACIÓN DEL HUD FLOTANTE (TEMPORIZADOR EN PANTALLA)
            
        item {
            Button(
                onClick = {

                    val nPrice = naftaPrice.toDoubleOrNull() ?: currentCountry.defaultFuelPrice
                    val nCons = naftaConsumption.toDoubleOrNull() ?: 8.5
                    val gPrice = gncPrice.toDoubleOrNull() ?: currentCountry.defaultGncPrice
                    val gCons = gncConsumption.toDoubleOrNull() ?: 10.0
                    val mGncPerc = (mixedGncPercent.toDoubleOrNull() ?: 85.0).coerceIn(0.0, 100.0)
                    val ePrice = electricPrice.toDoubleOrNull() ?: 120.0
                    val eCons = electricConsumption.toDoubleOrNull() ?: 16.0
                    val vKm = currentVehicleKm.toDoubleOrNull() ?: 120000.0

                    val updated = currentConfig.copy(
                        fuelType = selectedFuelType,
                        naftaPricePerLiter = nPrice,
                        naftaConsumptionPer100Km = nCons,
                        gncPricePerM3 = gPrice,
                        gncConsumptionPer100Km = gCons,
                        mixedGncPercent = mGncPerc,
                        electricPricePerKwh = ePrice,
                        electricConsumptionPer100Km = eCons,
                        currentVehicleKm = vKm,
                        fuelPricePerLiter = if (selectedFuelType == "GNC") gPrice else nPrice,
                        fuelConsumptionPer100Km = if (selectedFuelType == "GNC") gCons else nCons,
                        maintenanceCostPerKm = maintenancePerKm.toDoubleOrNull() ?: currentCountry.defaultWearCost,
                        platformCommissionPercent = 0.0,
                        taxPercent = taxPercent.toDoubleOrNull() ?: 0.0,
                        targetHourlyRate = targetHourlyRate.toDoubleOrNull() ?: currentCountry.defaultTargetHourly,
                        targetRatePerKm = targetRatePerKm.toDoubleOrNull() ?: currentCountry.defaultTargetKm,
                        recommendationCriteria = recommendationCriteria,
                        maxTripDistanceKm = (maxTripDistanceKm.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                        autoDismissSeconds = (autoDismissSecs.toIntOrNull() ?: 10).coerceIn(3, 60),
                        autoSaveTrips = autoSaveTrips,
                        historyRetentionDays = historyRetentionDays,
                        audioAlertEnabled = audioAlertEnabled,
                        vibrationEnabled = vibrationEnabled,
                        filterPassengerRatingEnabled = filterPassengerRatingEnabled,
                        minPassengerRating = (minPassengerRating.toDoubleOrNull() ?: 4.75).coerceIn(3.0, 5.0),
                        filterPassengerTripsEnabled = filterPassengerTripsEnabled,
                        minPassengerTrips = (minPassengerTrips.toIntOrNull() ?: 10).coerceIn(1, 1000),
                        filterRestrictedZonesEnabled = filterRestrictedZonesEnabled,
                        financialGoalEnabled = financialGoalEnabled,
                        goalPeriod = goalPeriod,
                        dailyIncomeGoal = (dailyIncomeGoal.toDoubleOrNull() ?: currentCountry.defaultDailyGoal).coerceAtLeast(0.0),
                        weeklyIncomeGoal = (weeklyIncomeGoal.toDoubleOrNull() ?: currentCountry.defaultWeeklyGoal).coerceAtLeast(0.0),
                        bonusModeEnabled = bonusModeEnabled,
                        maxBonusDurationMinutes = (maxBonusDurationMinutes.toIntOrNull() ?: 10).coerceIn(1, 120),
                        bonusMissionTargetTrips = bonusTiersList.sumOf { it.extraTrips }.coerceAtLeast(1),
                        bonusMissionReward = bonusTiersList.sumOf { it.reward }.coerceAtLeast(0.0),
                        bonusCompletedTrips = bonusCompletedTrips.coerceAtLeast(0),
                        bonusTiers = bonusTiersList,
                        autoAcceptEnabled = currentConfig.autoAcceptEnabled,
                        autoAcceptBonusOnly = currentConfig.autoAcceptBonusOnly,
                        autoAcceptDelaySeconds = currentConfig.autoAcceptDelaySeconds,
                        wayHomeFilterEnabled = wayHomeFilterEnabled,
                        homeDestinationKeywords = homeDestinationKeywords.trim(),
                        hudNightModeEnabled = hudNightModeEnabled,
                        sosEmergencyPhone = sosEmergencyPhone.trim().ifEmpty { "911" },
                        audioChimeEnabled = audioChimeEnabled,
                        fuelReminderEnabled = fuelReminderEnabled,
                        fuelReminderIntervalKm = (fuelReminderIntervalKm.toDoubleOrNull() ?: 150.0).coerceAtLeast(10.0),
                        fuelReminderKmAccumulated = fuelReminderKmAccumulated,
                        alertMultipleStops = alertMultipleStops,
                        stopWaitPenaltyMinutes = (stopWaitPenaltyMinutes.toIntOrNull() ?: 5).coerceIn(0, 60),
                        compactOverlayMode = compactOverlayMode,
                        floatingBubbleMode = floatingBubbleMode,
                        showActiveTripPill = showActiveTripPill,
                        autoDetectTripEnd = autoDetectTripEnd,
                        preferredGpsApp = preferredGpsApp,
                        autoOpenGpsOnAccept = autoOpenGpsOnAccept,
                        autoDismissUnprofitable = autoDismissUnprofitable,
                        autoDismissUnprofitableSeconds = (autoDismissUnprofitableSeconds.toIntOrNull() ?: 3).coerceIn(1, 5),
                        showShiftSummaryOnStop = currentConfig.showShiftSummaryOnStop,
                        uberDistanceCalculationMode = uberDistanceCalculationMode
                    )
                    viewModel.updateConfig(updated)
                    if (historyRetentionDays > 0) {
                        viewModel.cleanHistoryAccordingToRetention()
                    }
                    val saveMsg = when (lang) {
                        "en" -> "Configuration saved successfully!"
                        "pt" -> "Configurações salvas com sucesso!"
                        else -> "¡Configuración guardada exitosamente!"
                    }
                    Toast.makeText(context, saveMsg, Toast.LENGTH_SHORT).show()
                
                    activeSection = SettingsSection.MAIN
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B))
            ) {
                Icon(Icons.Default.Save, contentDescription = null, tint = Color.Black)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = when (lang) {
                        "en" -> "Save Parameters"
                        "pt" -> "Salvar Parâmetros"
                        else -> "Guardar Parámetros"
                    },
                    color = Color.Black,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            }
        }

        }

        item {
            Spacer(modifier = Modifier.height(80.dp))
        }

    }

    if (showClearConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showClearConfirmDialog = false },
            title = {
                Text(
                    text = when (lang) {
                        "en" -> "Clear trip history?"
                        "pt" -> "Apagar histórico de viagens?"
                        else -> "¿Vaciar historial de viajes?"
                    },
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            },
            text = {
                Text(
                    text = when (lang) {
                        "en" -> "All recorded trips will be permanently deleted. This action cannot be undone."
                        "pt" -> "Todas as viagens gravadas serão excluídas permanentemente. Esta ação não pode ser desfeita."
                        else -> "Todos los viajes registrados se eliminarán permanentemente de la base de datos de tu teléfono. Te recomendamos exportar un archivo CSV antes de vaciar."
                    },
                    color = Color(0xFFCBD5E1)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.clearAllTrips()
                        showClearConfirmDialog = false
                        Toast.makeText(context, "Historial vaciado correctamente", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444))
                ) {
                    Text(
                        when (lang) {
                            "en" -> "Delete All"
                            "pt" -> "Apagar Tudo"
                            else -> "Sí, Vaciar Todo"
                        },
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirmDialog = false }) {
                    Text(
                        when (lang) {
                            "en" -> "Cancel"
                            "pt" -> "Cancelar"
                            else -> "Cancelar"
                        },
                        color = Color(0xFF94A3B8)
                    )
                }
            },
            containerColor = Color(0xFF1E293B)
        )
    }
}

@Composable
private fun LanguageChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) Color(0xFF00C853).copy(alpha = 0.2f) else Color(0xFF0F172A),
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) Color(0xFF00C853) else Color(0xFF334155)
        ),
        modifier = modifier.clickable { onClick() }
    ) {
        Box(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = if (selected) Color(0xFF00C853) else Color.White,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun FuelOptionChip(
    title: String,
    icon: ImageVector,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) Color(0xFF00C853).copy(alpha = 0.18f) else Color(0xFF0F172A),
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) Color(0xFF00C853) else Color(0xFF334155)
        ),
        modifier = modifier.clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) Color(0xFF00C853) else Color(0xFF94A3B8),
                modifier = Modifier.padding(end = 6.dp)
            )
            Text(
                text = title,
                color = if (selected) Color(0xFF00C853) else Color.White,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                fontSize = 12.sp
            )
        }
    }
}
