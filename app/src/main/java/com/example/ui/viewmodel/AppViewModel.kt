package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.example.data.local.AppDatabase
import com.example.data.local.PreferencesManager
import com.example.data.model.DailyShiftSummary
import com.example.data.model.DriverConfig
import com.example.data.model.DriverDocument
import com.example.data.model.MaintenanceLog
import com.example.data.model.TripIncident
import com.example.data.model.TripRecord
import com.example.data.model.TripRoutePoint
import com.example.data.model.WorkSession
import com.example.BuildConfig
import com.example.data.repository.TripRepository
import com.example.data.repository.ActiveTripsRestoreBlockedException
import com.example.domain.BackupErrorCode
import com.example.domain.BackupLoadResult
import com.example.domain.BackupParseResult
import com.example.domain.BackupReadException
import com.example.domain.BackupRestoreErrorCode
import com.example.domain.BackupRestoreResult
import com.example.domain.BackupV2
import com.example.domain.DataBackupManager
import com.example.domain.FuelReminderHelper
import com.example.domain.ParsedBackup
import com.example.domain.ProfitCalculator
import com.example.domain.TripRestoreChoice
import com.example.domain.VehicleAlertHelper
import com.example.domain.VehicleAlertItem
import com.example.domain.applyingBackup
import com.example.domain.geo.AndroidPlatformGeocoder
import com.example.domain.geo.GeocodeBatchResult
import com.example.domain.geo.TripGeocodingManager
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class AppViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AppDatabase.getDatabase(application)
    private val prefs = PreferencesManager.getInstance(application)
    private val tripRepository = TripRepository.getInstance(db)

    val config: StateFlow<DriverConfig> = prefs.configFlow
    val isScannerEnabled: StateFlow<Boolean> = prefs.scannerEnabledFlow

    private val _showHelpDialog = MutableStateFlow(false)
    val showHelpDialog: StateFlow<Boolean> = _showHelpDialog.asStateFlow()

    fun openHelpDialog() {
        _showHelpDialog.value = true
    }

    fun closeHelpDialog() {
        _showHelpDialog.value = false
    }

    private val loadedTrips: StateFlow<List<TripRecord>?> = db.tripDao().getAllTrips()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val trips: StateFlow<List<TripRecord>> = loadedTrips
        .filterNotNull()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val maintenanceLogs: StateFlow<List<MaintenanceLog>> = db.maintenanceDao().getAllLogs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val documents: StateFlow<List<DriverDocument>> = db.documentDao().getAllDocuments()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val dailyShifts: StateFlow<List<DailyShiftSummary>> = db.dailyShiftDao().getAllDailyShifts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val workSessions: StateFlow<List<WorkSession>> = db.workSessionDao().getAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allRoutePoints: StateFlow<List<TripRoutePoint>> = tripRepository.allRoutePointsFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val incidents: StateFlow<List<TripIncident>> = tripRepository.allIncidentsFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val vehicleAlerts: StateFlow<List<VehicleAlertItem>> = combine(
        config,
        maintenanceLogs,
        documents
    ) { cfg, logs, docs ->
        VehicleAlertHelper.evaluateAlerts(cfg, logs, docs)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Opt-in de GPS: por defecto desactivado; la app funciona sin permiso. */
    val gpsRecordingEnabled: StateFlow<Boolean> = prefs.gpsRecordingEnabledFlow
    val gpsTrackingPaused: StateFlow<Boolean> = prefs.gpsTrackingPausedFlow
    val gpsLocationState: StateFlow<com.example.domain.geo.TripLocationSnapshot> =
        com.example.domain.geo.TripLocationTrackingState.state

    fun setGpsRecordingEnabled(enabled: Boolean) {
        prefs.setGpsRecordingEnabled(enabled)
        if (!enabled) {
            com.example.domain.TripLocationTrackingService.sync(getApplication(), emptyList())
            return
        }
        val currentTrips = loadedTrips.value ?: return
        com.example.domain.TripLocationTrackingService.sync(getApplication(), currentTrips)
    }

    fun pauseGpsTracking() {
        com.example.domain.TripLocationTrackingService.pause(getApplication())
    }

    fun resumeGpsTracking() {
        com.example.domain.TripLocationTrackingService.resume(getApplication())
    }

    fun stopGpsTracking() {
        com.example.domain.TripLocationTrackingService.stop(getApplication())
    }

    /**
     * Puntos reales del viaje activo. Si no hay viaje activo o no hay permiso,
     * la lista queda vacía: el mapa nunca inventa un recorrido.
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val activeRoutePoints: StateFlow<List<TripRoutePoint>> = trips
        .map { list ->
            com.example.hub.engine.TripLifecycle.activeTrips(list).firstOrNull()?.id ?: 0L
        }
        .distinctUntilChanged()
        .flatMapLatest { tripId ->
            if (tripId > 0L) db.tripRoutePointDao().getForTrip(tripId) else flowOf(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        // Initialize Driver ID and 7-day trial if needed
        com.example.domain.LicenseManager.initLicenseIfNeeded(getApplication(), config.value)

        // Automatic cleanup on app start if user configured a retention policy
        viewModelScope.launch {
            val retentionDays = config.value.historyRetentionDays
            if (retentionDays > 0) {
                val cutoff = System.currentTimeMillis() - (retentionDays.toLong() * 86_400_000L)
                try {
                    val deleted = tripRepository.deleteTripsOlderThan(cutoff)
                    if (deleted > 0) {
                        android.util.Log.i("AppViewModel", "Auto-cleaned $deleted trips older than $retentionDays days")
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
            // Si el proceso murió durante un viaje, el flag multi-app puede
            // haber quedado activo sin ningún viaje real en Room. Se limpia al
            // arrancar para no bloquear ofertas de otras plataformas.
            try {
                if (config.value.isTripInProgress &&
                    tripRepository.getLatestActiveTripRow() == null
                ) {
                    prefs.saveConfig(
                        config.value.copy(
                            isTripInProgress = false,
                            activeTripPlatform = "",
                            activeTripFare = 0.0,
                            activeTripStartTime = 0L,
                            activeTripDestination = ""
                        )
                    )
                }
            } catch (e: Exception) {
                android.util.Log.e("AppViewModel", "No se pudo limpiar el flag multi-app: ${e.message}")
            }

            // Sesiones de escaneo que quedaron abiertas por un cierre abrupto.
            try {
                val closed = tripRepository.closeStaleWorkSessions()
                if (closed > 0) {
                    android.util.Log.i("AppViewModel", "Sesiones huérfanas cerradas: $closed")
                }
            } catch (e: Exception) {
                android.util.Log.e("AppViewModel", "No se pudieron cerrar sesiones: ${e.message}")
            }
        }

        // GPS optativo mediante TripLocationTrackingService (Etapa B):
        // solo con switch activado, permiso concedido y viaje activo real en Room.
        // Espera a la primera emisión real de Room (`filterNotNull()`) para no confundir
        // estado sin cargar con una lista vacía.
        viewModelScope.launch {
            combine(
                prefs.gpsRecordingEnabledFlow,
                loadedTrips.filterNotNull()
            ) { enabled, list ->
                enabled to list
            }
                .distinctUntilChanged { old, new ->
                    if (!old.first && !new.first) {
                        true
                    } else {
                        val oldId = com.example.hub.engine.TripLifecycle.activeTrips(old.second).firstOrNull()?.id ?: 0L
                        val newId = com.example.hub.engine.TripLifecycle.activeTrips(new.second).firstOrNull()?.id ?: 0L
                        old.first == new.first && oldId == newId
                    }
                }
                .collect { (enabled, list) ->
                    if (enabled) {
                        com.example.domain.TripLocationTrackingService.sync(getApplication(), list)
                    } else {
                        com.example.domain.TripLocationTrackingService.sync(getApplication(), emptyList())
                    }
                }
        }

        // Evalúa vencimientos de documentos y próximos services del vehículo.
        viewModelScope.launch {
            vehicleAlerts.collect { alerts ->
                if (alerts.isNotEmpty()) {
                    VehicleAlertHelper.dispatchPendingNotifications(getApplication(), alerts)
                }
            }
        }
    }

    /**
     * No detiene el servicio GPS al pasar a segundo plano: la grabación activa
     * continúa en `TripLocationTrackingService` con notificación persistente.
     */
    fun pauseRouteRecording() {
        // Intencionalmente sin efecto: la pausa/detención se controla desde la notificación o la UI.
    }

    /**
     * Re-sincroniza `TripLocationTrackingService` al volver a abrir Conductores Pro,
     * solo cuando Room ya emitió la lista real de viajes (`loadedTrips.value != null`).
     */
    fun resumeRouteRecordingIfNeeded() {
        if (!prefs.getGpsRecordingEnabled()) return
        // MainActivity puede volver antes de la primera emisión de Room.
        // Esperar esa emisión real evita perder la resincronización al reabrir.
        viewModelScope.launch {
            val currentTrips = loadedTrips.value ?: loadedTrips.filterNotNull().first()
            if (prefs.getGpsRecordingEnabled()) {
                com.example.domain.TripLocationTrackingService.sync(getApplication(), currentTrips)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
    }

    fun activateLicenseCode(code: String): Pair<Boolean, String> {
        return com.example.domain.LicenseManager.validateAndApplyCode(getApplication(), code)
    }

    fun syncLicenseWithServer(emailOverride: String? = null, onResult: ((Boolean, String) -> Unit)? = null) {
        viewModelScope.launch {
            val res = com.example.domain.LicenseManager.checkServerLicense(
                context = getApplication(),
                config = config.value,
                emailOverride = emailOverride
            )
            onResult?.invoke(res.first, res.second)
        }
    }

    fun updateConfig(newConfig: DriverConfig) {
        prefs.saveConfig(newConfig)
    }

    fun selectCountry(countryCode: String) {
        val preset = com.example.domain.CountryCatalog.getCountryByCode(countryCode)
        val current = config.value
        val updated = current.copy(
            countryCode = preset.code,
            currencyCode = preset.currencyCode,
            currencySymbol = preset.currencySymbol,
            language = preset.defaultLanguage,
            fuelUnit = preset.fuelUnit,
            distanceUnit = preset.defaultDistanceUnit,
            fuelType = preset.defaultFuelType,
            naftaPricePerLiter = preset.defaultFuelPrice,
            fuelPricePerLiter = preset.defaultFuelPrice,
            gncPricePerM3 = preset.defaultGncPrice,
            maintenanceCostPerKm = preset.defaultWearCost,
            targetHourlyRate = preset.defaultTargetHourly,
            targetRatePerKm = preset.defaultTargetKm,
            dailyIncomeGoal = preset.defaultDailyGoal,
            weeklyIncomeGoal = preset.defaultWeeklyGoal
        )
        prefs.saveConfig(updated)
    }

    fun setFinancialGoal(
        dailyGoal: Double,
        weeklyGoal: Double,
        period: String = config.value.goalPeriod,
        enabled: Boolean = config.value.financialGoalEnabled,
        dailyTripsGoal: Int = config.value.dailyTripsGoal,
        weeklyTripsGoal: Int = config.value.weeklyTripsGoal
    ) {
        val updated = config.value.copy(
            dailyIncomeGoal = dailyGoal.coerceAtLeast(0.0),
            weeklyIncomeGoal = weeklyGoal.coerceAtLeast(0.0),
            dailyTripsGoal = dailyTripsGoal.coerceAtLeast(0),
            weeklyTripsGoal = weeklyTripsGoal.coerceAtLeast(0),
            goalPeriod = if (period.equals("WEEKLY", ignoreCase = true)) "WEEKLY" else "DAILY",
            financialGoalEnabled = enabled
        )
        prefs.saveConfig(updated)
    }

    fun setGoalPeriod(period: String) {
        val updated = config.value.copy(
            goalPeriod = if (period.equals("WEEKLY", ignoreCase = true)) "WEEKLY" else "DAILY"
        )
        prefs.saveConfig(updated)
    }

    fun setFinancialGoalEnabled(enabled: Boolean) {
        val updated = config.value.copy(financialGoalEnabled = enabled)
        prefs.saveConfig(updated)
    }

    fun setBonusModeEnabled(enabled: Boolean) {
        val updated = config.value.copy(bonusModeEnabled = enabled)
        prefs.saveConfig(updated)
    }

    fun setBonusTiers(tiers: List<com.example.data.model.BonusTier>) {
        val totalTrips = tiers.sumOf { it.extraTrips }
        val totalReward = tiers.sumOf { it.reward }
        val updated = config.value.copy(
            bonusTiers = tiers,
            bonusMissionTargetTrips = totalTrips,
            bonusMissionReward = totalReward
        )
        prefs.saveConfig(updated)
    }

    fun setMaxBonusDurationMinutes(minutes: Int) {
        val updated = config.value.copy(maxBonusDurationMinutes = minutes.coerceIn(1, 120))
        prefs.saveConfig(updated)
    }

    fun setLanguage(langCode: String) {
        val updated = config.value.copy(language = langCode)
        prefs.saveConfig(updated)
    }

    fun setDistanceUnit(unit: String) {
        val updated = config.value.copy(distanceUnit = unit)
        prefs.saveConfig(updated)
    }

    fun setFuelUnit(unit: String) {
        val updated = config.value.copy(fuelUnit = unit)
        prefs.saveConfig(updated)
    }

    fun resetToCountryDefaults() {
        selectCountry(config.value.countryCode)
    }

    fun updateVehicleKm(km: Double) {
        val updated = config.value.copy(currentVehicleKm = km)
        prefs.saveConfig(updated)
    }

    fun setFuelType(type: String) {
        val updated = config.value.copy(fuelType = type)
        prefs.saveConfig(updated)
    }

    fun setScannerEnabled(enabled: Boolean) {
        prefs.setScannerEnabled(enabled)
        if (!enabled) {
            com.example.domain.LiveOfferAssistant.releaseAllResources()
            // No enviar automáticamente a cerrar el día ni cargar datos al apagar el escáner.
            // El chofer cerrará su jornada manualmente cuando finalice el día.
        }
    }

    fun addRestrictedZone(zone: String) {
        val trimmed = zone.trim()
        if (trimmed.isNotBlank() && !config.value.restrictedZones.any { it.equals(trimmed, ignoreCase = true) }) {
            val updated = config.value.copy(restrictedZones = config.value.restrictedZones + trimmed)
            prefs.saveConfig(updated)
        }
    }

    fun removeRestrictedZone(zone: String) {
        val updated = config.value.copy(
            restrictedZones = config.value.restrictedZones.filter { !it.equals(zone, ignoreCase = true) }
        )
        prefs.saveConfig(updated)
    }

    fun setRestrictedZonesFilterEnabled(enabled: Boolean) {
        val updated = config.value.copy(filterRestrictedZonesEnabled = enabled)
        prefs.saveConfig(updated)
    }

    fun setPassengerRatingFilter(enabled: Boolean, minRating: Double = config.value.minPassengerRating) {
        val safeRating = ((minRating * 100.0).roundToInt()) / 100.0
        val updated = config.value.copy(
            filterPassengerRatingEnabled = enabled,
            minPassengerRating = safeRating.coerceIn(3.0, 5.0)
        )
        prefs.saveConfig(updated)
    }

    fun setPassengerTripsFilter(enabled: Boolean, minTrips: Int = config.value.minPassengerTrips) {
        val updated = config.value.copy(
            filterPassengerTripsEnabled = enabled,
            minPassengerTrips = minTrips.coerceIn(1, 1000)
        )
        prefs.saveConfig(updated)
    }

    fun deleteTrip(trip: TripRecord) {
        viewModelScope.launch {
            tripRepository.deleteTrip(trip)
            val remainingActive = runCatching { tripRepository.getLatestActiveTripRow() }.getOrNull()
            com.example.domain.MultiAppTripManager.releaseIndicatorsOnly(
                context = getApplication(),
                remainingActiveTrip = remainingActive
            )
            // El motor conserva oferta/activo/dedup en memoria: se recarga para
            // que no siga bloqueando ofertas con un viaje que ya no existe.
            com.example.hub.engine.HubEngine.getInstance(getApplication())
                .refreshAfterHistoryChange()
        }
    }

    fun clearAllTrips() {
        viewModelScope.launch {
            tripRepository.clearAllTrips()
            com.example.domain.MultiAppTripManager.releaseIndicatorsOnly(
                context = getApplication(),
                remainingActiveTrip = null
            )
            com.example.hub.engine.HubEngine.getInstance(getApplication())
                .refreshAfterHistoryChange()
        }
    }

    fun clearScannedHistory(onResult: ((Int) -> Unit)? = null) {
        viewModelScope.launch {
            val deleted = tripRepository.clearScannedHistory()
            val remainingActive = runCatching { tripRepository.getLatestActiveTripRow() }.getOrNull()
            com.example.domain.MultiAppTripManager.releaseIndicatorsOnly(
                context = getApplication(),
                remainingActiveTrip = remainingActive
            )
            com.example.hub.engine.HubEngine.getInstance(getApplication())
                .refreshAfterHistoryChange()
            onResult?.invoke(deleted)
        }
    }

    fun cleanHistoryAccordingToRetention(onResult: ((Int) -> Unit)? = null) {
        viewModelScope.launch {
            val days = config.value.historyRetentionDays
            if (days > 0) {
                val cutoff = System.currentTimeMillis() - (days.toLong() * 86_400_000L)
                try {
                    val deleted = tripRepository.deleteTripsOlderThan(cutoff)
                    onResult?.invoke(deleted)
                } catch (e: Exception) {
                    onResult?.invoke(0)
                }
            } else {
                onResult?.invoke(0)
            }
        }
    }

    fun cleanHistoryOlderThanDays(days: Int, onResult: ((Int) -> Unit)? = null) {
        viewModelScope.launch {
            if (days > 0) {
                val cutoff = System.currentTimeMillis() - (days.toLong() * 86_400_000L)
                try {
                    val deleted = tripRepository.deleteTripsOlderThan(cutoff)
                    onResult?.invoke(deleted)
                } catch (e: Exception) {
                    onResult?.invoke(0)
                }
            } else {
                onResult?.invoke(0)
            }
        }
    }

    fun setHistoryRetentionDays(days: Int) {
        val updated = config.value.copy(historyRetentionDays = days.coerceAtLeast(0))
        prefs.saveConfig(updated)
        if (days > 0) {
            cleanHistoryAccordingToRetention()
        }
    }

    fun setAutoDismissSeconds(seconds: Int) {
        val updated = config.value.copy(autoDismissSeconds = seconds.coerceIn(3, 60))
        prefs.saveConfig(updated)
    }

    fun setAutoSaveTrips(enabled: Boolean) {
        val updated = config.value.copy(autoSaveTrips = enabled)
        prefs.saveConfig(updated)
    }

    fun saveTrip(trip: TripRecord) {
        viewModelScope.launch {
            tripRepository.markAccepted(trip)
        }
    }

    fun exportTripsToCsv(context: android.content.Context) {
        viewModelScope.launch {
            try {
                val currentTrips = tripRepository.getAllTripsList()
                com.example.domain.TripReportExporter.exportTripsToCsv(context, currentTrips, config.value)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    private var pendingBackup: ParsedBackup? = null

    fun createBackup(
        context: android.content.Context,
        includeTrips: Boolean,
        onResult: (Boolean) -> Unit
    ) {
        viewModelScope.launch {
            val ok = try {
                DataBackupManager.createAndShareBackup(
                    context = context,
                    config = config.value,
                    trips = tripRepository.getAllTripsList(),
                    dailyShifts = db.dailyShiftDao().getAllDailyShiftsList(),
                    maintenanceLogs = db.maintenanceDao().getAllLogsList(),
                    includesTrips = includeTrips,
                    appVersionName = BuildConfig.VERSION_NAME,
                    appVersionCode = BuildConfig.VERSION_CODE,
                    // Las rutas, eventos y ofertas procesadas viajan dentro del historial;
                    // las sesiones e incidentes generales son independientes y se incluyen siempre.
                    routePoints = if (includeTrips) tripRepository.allRoutePoints() else emptyList(),
                    workSessions = tripRepository.allWorkSessions(),
                    tripStateEvents = if (includeTrips) tripRepository.allStateEventsList() else emptyList(),
                    processedOffers = if (includeTrips) tripRepository.allProcessedOffersList() else emptyList(),
                    tripIncidents = tripRepository.allIncidentsList()
                )
            } catch (e: Exception) {
                e.printStackTrace()
                false
            }
            onResult(ok)
        }
    }

    /**
     * Lee y valida un archivo elegido por el conductor. No toca la base.
     * Deja el resultado válido en memoria para el paso de confirmación.
     */
    fun loadBackupForRestore(
        context: android.content.Context,
        uri: android.net.Uri,
        onLoaded: (BackupLoadResult) -> Unit
    ) {
        viewModelScope.launch {
            val raw = try {
                DataBackupManager.readFromUri(context, uri)
            } catch (e: BackupReadException) {
                pendingBackup = null
                onLoaded(BackupLoadResult.Failure(e.code))
                return@launch
            } catch (e: Exception) {
                pendingBackup = null
                onLoaded(BackupLoadResult.Failure(BackupErrorCode.UNREADABLE))
                return@launch
            }
            handleRawBackup(raw, isPreRestore = false, onLoaded = onLoaded)
        }
    }

    /**
     * Carga la última copia previa interna para "Recuperar estado anterior".
     */
    fun loadPreRestoreBackup(
        onLoaded: (BackupLoadResult) -> Unit
    ) {
        viewModelScope.launch {
            val file = DataBackupManager.latestPreRestoreBackup(getApplication())
            if (file == null) {
                pendingBackup = null
                onLoaded(BackupLoadResult.Failure(BackupErrorCode.NOT_FOUND))
                return@launch
            }
            val raw = try {
                DataBackupManager.readFile(file)
            } catch (e: BackupReadException) {
                pendingBackup = null
                onLoaded(BackupLoadResult.Failure(e.code))
                return@launch
            } catch (e: Exception) {
                pendingBackup = null
                onLoaded(BackupLoadResult.Failure(BackupErrorCode.UNREADABLE))
                return@launch
            }
            handleRawBackup(raw, isPreRestore = true, onLoaded = onLoaded)
        }
    }

    private suspend fun handleRawBackup(
        raw: String,
        isPreRestore: Boolean,
        onLoaded: (BackupLoadResult) -> Unit
    ) {
        when (val parsed = BackupV2.parse(raw)) {
            is BackupParseResult.Success -> {
                val currentTripsCount = runCatching { db.tripDao().countAllTrips() }.getOrDefault(0)
                val currentShiftsCount = runCatching { db.dailyShiftDao().countAll() }.getOrDefault(0)
                val currentMaintCount = runCatching { db.maintenanceDao().countAll() }.getOrDefault(0)
                val currentIncidentsCount = runCatching { db.tripIncidentDao().countAll() }.getOrDefault(0)

                val preview = parsed.backup.preview.copy(
                    isPreRestore = isPreRestore,
                    currentTripCount = currentTripsCount,
                    currentShiftCount = currentShiftsCount,
                    currentMaintenanceCount = currentMaintCount,
                    currentIncidentCount = currentIncidentsCount
                )
                val backup = parsed.backup.copy(preview = preview)
                pendingBackup = backup
                onLoaded(BackupLoadResult.Preview(preview))
            }
            is BackupParseResult.Failure -> {
                pendingBackup = null
                onLoaded(BackupLoadResult.Failure(parsed.code))
            }
        }
    }

    /**
     * Aplica la copia ya validada. Primero crea la copia previa automática; si
     * eso falla, no se toca la base. La DB se reemplaza en una transacción y la
     * configuración se aplica después, conservando licencia/PIN/pagos.
     */
    fun restorePendingBackup(
        choice: TripRestoreChoice,
        onResult: (BackupRestoreResult) -> Unit
    ) {
        viewModelScope.launch {
            val backup = pendingBackup
            if (backup == null) {
                onResult(BackupRestoreResult.Failure(BackupRestoreErrorCode.NOTHING_PENDING))
                return@launch
            }

            val app = getApplication<Application>()
            val preRestore = try {
                DataBackupManager.createPreRestoreBackup(
                    context = app,
                    config = config.value,
                    trips = tripRepository.getAllTripsList(),
                    dailyShifts = db.dailyShiftDao().getAllDailyShiftsList(),
                    maintenanceLogs = db.maintenanceDao().getAllLogsList(),
                    appVersionName = BuildConfig.VERSION_NAME,
                    appVersionCode = BuildConfig.VERSION_CODE,
                    routePoints = tripRepository.allRoutePoints(),
                    workSessions = tripRepository.allWorkSessions(),
                    tripStateEvents = tripRepository.allStateEventsList(),
                    processedOffers = tripRepository.allProcessedOffersList(),
                    tripIncidents = tripRepository.allIncidentsList()
                )
            } catch (e: Exception) {
                e.printStackTrace()
                onResult(BackupRestoreResult.Failure(BackupRestoreErrorCode.PRE_RESTORE_FAILED))
                return@launch
            }

            val previousConfig = prefs.getConfig()
            val backupConfig = backup.config
            val mergedConfig = backupConfig?.let { previousConfig.applyingBackup(it) }
            if (mergedConfig != null && !prefs.saveConfigVerified(mergedConfig)) {
                onResult(
                    BackupRestoreResult.Failure(
                        BackupRestoreErrorCode.CONFIG_APPLY_FAILED,
                        preRestore.absolutePath
                    )
                )
                return@launch
            }

            try {
                // "Recuperar estado anterior" restaura el estado completo, con viajes.
                val tripsToRestore = BackupV2.tripsForRestore(backup, choice)
                val counts = tripRepository.restoreBackupData(
                    trips = tripsToRestore,
                    shifts = backup.dailyShifts,
                    maintenance = backup.maintenanceLogs,
                    routePoints = backup.routePoints,
                    workSessions = backup.workSessions,
                    stateEvents = backup.stateEvents,
                    processedOffers = backup.processedOffers,
                    tripIncidents = backup.tripIncidents,
                    restoreStateEvents = backup.includesStateEvents,
                    restoreProcessedOffers = backup.includesProcessedOffers,
                    restoreIncidents = backup.includesIncidents
                )


                pendingBackup = null
                onResult(
                    BackupRestoreResult.Success(
                        tripCount = counts.trips,
                        shiftCount = counts.shifts,
                        maintenanceCount = counts.maintenance,
                        keptTrips = tripsToRestore == null,
                        preRestorePath = preRestore.absolutePath,
                        routePointCount = counts.routePoints,
                        workSessionCount = counts.workSessions,
                        stateEventCount = counts.stateEvents,
                        processedOfferCount = counts.processedOffers,
                        incidentCount = counts.incidents
                    )
                )
            } catch (e: Exception) {
                // La DB revierte toda la transacción. Revertimos también la configuración
                // ya escrita para que ambos almacenes vuelvan al mismo estado lógico.
                val configRolledBack = mergedConfig == null || prefs.saveConfigVerified(previousConfig)
                e.printStackTrace()
                onResult(
                    BackupRestoreResult.Failure(
                        when {
                            !configRolledBack -> BackupRestoreErrorCode.CONFIG_APPLY_FAILED
                            e is ActiveTripsRestoreBlockedException -> BackupRestoreErrorCode.ACTIVE_TRIPS_PRESENT
                            else -> BackupRestoreErrorCode.RESTORE_FAILED
                        },
                        preRestore.absolutePath
                    )
                )
            }
        }
    }

    fun addMaintenanceLog(log: MaintenanceLog) {
        viewModelScope.launch {
            db.maintenanceDao().insertLog(log)
            if (log.odometerKm > config.value.currentVehicleKm) {
                updateVehicleKm(log.odometerKm)
            }
        }
    }

    fun logVehicleExpense(
        title: String,
        category: String,
        amount: Double,
        odometerKm: Double = config.value.currentVehicleKm,
        nextDueKm: Double = 0.0,
        intervalKm: Double = 0.0,
        notes: String = "",
        isFuelRefill: Boolean = false
    ) {
        viewModelScope.launch {
            val safeOdo = odometerKm.coerceAtLeast(0.0)
            db.maintenanceDao().insertLog(
                MaintenanceLog(
                    timestamp = System.currentTimeMillis(),
                    title = title.trim(),
                    category = category.trim(),
                    cost = amount.coerceAtLeast(0.0),
                    odometerKm = safeOdo,
                    nextDueKm = nextDueKm.coerceAtLeast(0.0),
                    intervalKm = intervalKm.coerceAtLeast(0.0),
                    notes = notes.trim()
                )
            )
            if (safeOdo > config.value.currentVehicleKm) {
                updateVehicleKm(safeOdo)
            }
            if (isFuelRefill) {
                FuelReminderHelper.resetFuelReminder(getApplication())
            }
        }
    }

    fun updateMaintenanceLog(log: MaintenanceLog) {
        viewModelScope.launch {
            db.maintenanceDao().updateLog(log)
        }
    }

    fun deleteMaintenanceLog(log: MaintenanceLog) {
        viewModelScope.launch {
            db.maintenanceDao().deleteLog(log)
        }
    }

    fun addDocument(doc: DriverDocument) {
        viewModelScope.launch {
            db.documentDao().insertDocument(doc)
        }
    }

    fun updateDocument(doc: DriverDocument) {
        viewModelScope.launch {
            db.documentDao().updateDocument(doc)
        }
    }

    fun deleteDocument(doc: DriverDocument) {
        viewModelScope.launch {
            db.documentDao().deleteDocument(doc)
        }
    }

    fun saveIncident(incident: TripIncident, onSaved: ((Long) -> Unit)? = null) {
        viewModelScope.launch {
            val id = tripRepository.saveIncident(incident)
            onSaved?.invoke(id)
        }
    }

    fun deleteIncident(incident: TripIncident) {
        viewModelScope.launch {
            tripRepository.deleteIncident(incident)
        }
    }

    fun markIncidentExported(incident: TripIncident) {
        viewModelScope.launch {
            tripRepository.updateIncident(
                incident.copy(
                    exportedAt = System.currentTimeMillis(),
                    status = if (incident.status == "ABIERTO") "LISTO_PARA_REPORTAR" else incident.status
                )
            )
        }
    }

    fun geocodePendingTrips(onResult: (GeocodeBatchResult) -> Unit) {
        viewModelScope.launch {
            val result = TripGeocodingManager.geocodePendingTrips(
                trips = trips.value,
                countryCode = config.value.countryCode,
                geocoder = AndroidPlatformGeocoder(getApplication()),
                repository = tripRepository
            )
            onResult(result)
        }
    }

    fun checkAndNotifyVehicleAlerts(onResult: (Int) -> Unit) {
        val currentAlerts = VehicleAlertHelper.evaluateAlerts(
            config = config.value,
            logs = maintenanceLogs.value,
            documents = documents.value
        )
        VehicleAlertHelper.dispatchPendingNotifications(getApplication(), currentAlerts)
        onResult(currentAlerts.size)
    }

    fun calculateManualTrip(
        grossFare: Double,
        distanceKm: Double,
        durationMinutes: Double,
        dynamicBonus: Double = 0.0,
        platform: String = "UBER"
    ): TripRecord {
        return ProfitCalculator.calculate(
            grossFare = grossFare,
            distanceKm = distanceKm,
            durationMinutes = durationMinutes,
            dynamicBonus = dynamicBonus,
            config = config.value,
            platform = platform
        )
    }

    fun saveManualTrip(trip: TripRecord) {
        viewModelScope.launch {
            // Guardar viaje cargado manualmente marcándolo como aceptado y manual
            tripRepository.saveManualTrip(trip)
            syncHubAndMultiAppAfterRoomChange()
        }
    }

    fun confirmPlatformCompensation(
        tripId: Long,
        amountReceived: Double,
        confirmedNotPaid: Boolean = false,
        onResult: ((Result<TripRecord>) -> Unit)? = null
    ) {
        viewModelScope.launch {
            val result = tripRepository.confirmPlatformCompensation(
                tripId = tripId,
                amountReceived = amountReceived,
                confirmedNotPaid = confirmedNotPaid
            )
            onResult?.invoke(result)
        }
    }

    fun updateTripWasAccepted(trip: TripRecord, wasAccepted: Boolean) {
        viewModelScope.launch {
            val updated = trip.copy(wasAccepted = wasAccepted)
            tripRepository.setAccepted(trip, wasAccepted)
            // Si el conductor marca el viaje como realizado/aceptado, activar protección multi-app y píldora si corresponde
            if (wasAccepted) {
                com.example.domain.MultiAppTripManager.onTripAccepted(
                    context = getApplication(),
                    platform = trip.platform,
                    trip = updated
                )
                com.example.hub.engine.HubEngine.getInstance(getApplication()).syncWithDatabase()
            } else {
                // Al desmarcar, si no queda ningún viaje activo, se libera el
                // bloqueo multi-app que se había activado al aceptar.
                syncHubAndMultiAppAfterRoomChange(changedTrip = trip)
            }
        }
    }

    private suspend fun syncHubAndMultiAppAfterRoomChange(
        changedTrip: TripRecord? = null
    ) {
        val remainingActive = runCatching {
            tripRepository.getLatestActiveTripRow()
        }.getOrNull()

        com.example.domain.MultiAppTripManager.releaseIndicatorsOnly(
            context = getApplication(),
            remainingActiveTrip = remainingActive
        )

        val clearedOfferIds = changedTrip
            ?.takeIf { !com.example.hub.engine.TripLifecycle.isActive(it.state) }
            ?.let { listOf(it.offerId, it.hubOfferId).filter { ref -> ref.isNotBlank() }.toSet() }
            ?: emptySet()

        com.example.hub.engine.HubEngine.getInstance(getApplication())
            .syncWithDatabase(clearedOfferIds)
    }

    /**
     * Cambia el estado de un viaje por el camino centralizado.
     * Devuelve el resultado por callback para que la UI pueda mostrar el error.
     */
    fun transitionTrip(
        trip: TripRecord,
        toState: String,
        note: String = "",
        collectedFare: Double? = null,
        allowCorrection: Boolean = false,
        onResult: ((Result<TripRecord>) -> Unit)? = null
    ) {
        viewModelScope.launch {
            val result = tripRepository.transitionTrip(
                tripId = trip.id,
                toState = toState,
                source = com.example.hub.engine.TripLifecycle.SOURCE_CENTRO,
                actor = com.example.hub.engine.TripLifecycle.ACTOR_DRIVER,
                isManual = true,
                note = note,
                collectedFare = collectedFare,
                allowCorrection = allowCorrection
            )
            val transitionedTrip = result.getOrNull()?.trip
            if (result.isSuccess) {
                val canonicalTarget = com.example.hub.model.OfferState.normalizeOrNull(toState)
                if (canonicalTarget == com.example.hub.model.OfferState.RECHAZADA ||
                    canonicalTarget == com.example.hub.model.OfferState.EXPIRADA
                ) {
                    val effectiveTrip = transitionedTrip ?: trip
                    val offerRef = effectiveTrip.offerId.ifBlank { effectiveTrip.hubOfferId }
                    com.example.domain.FloatingHubService.dismissIfMatching(getApplication(), effectiveTrip)
                    com.example.domain.LiveOfferAssistant.clearOfferStateOnly(resetCooldown = false)
                    com.example.domain.TripOfferAccessibilityService.instance?.onOfferDismissedFromHub(offerRef)
                    com.example.hub.engine.HubEngine.getInstance(getApplication())
                        .markOfferSuppressedFromUi(effectiveTrip, canonicalTarget)
                }
                syncHubAndMultiAppAfterRoomChange(changedTrip = transitionedTrip)
            }
            onResult?.invoke(result.map { it.trip })
        }
    }

    /**
     * Finalización desde el Mini HUB: cierra el viaje y, si el conductor los
     * aporta, guarda cobro real, distancia, duración y observaciones.
     * Todos los datos son opcionales salvo la decisión de terminar.
     */
    fun finishTrip(
        trip: TripRecord,
        collectedFare: Double? = null,
        distanceKm: Double? = null,
        durationMinutes: Double? = null,
        observations: String? = null,
        onResult: ((Result<TripRecord>) -> Unit)? = null
    ) {
        val currentState = com.example.hub.model.OfferState.normalizeOrNull(trip.state)
        if (currentState != com.example.hub.model.OfferState.EN_CURSO) {
            onResult?.invoke(Result.failure(IllegalStateException("Solo se puede finalizar el viaje que está EN CURSO.")))
            return
        }
        val confirmedFare = collectedFare
        if (confirmedFare == null || !confirmedFare.isFinite() || confirmedFare < trip.grossFare) {
            onResult?.invoke(Result.failure(IllegalArgumentException("Confirmá un importe igual o superior al ofrecido.")))
            return
        }
        viewModelScope.launch {
            val result = tripRepository.transitionTrip(
                tripId = trip.id,
                toState = com.example.hub.model.OfferState.FINALIZADO.name,
                source = com.example.hub.engine.TripLifecycle.SOURCE_CENTRO,
                actor = com.example.hub.engine.TripLifecycle.ACTOR_DRIVER,
                isManual = true,
                note = "Finalizado desde Mini HUB",
                collectedFare = confirmedFare,
                allowCorrection = false,
                distanceKm = distanceKm,
                durationMinutes = durationMinutes,
                observations = observations
            )
            if (result.isSuccess) {
                // Tras confirmar el cobro, promover automáticamente el siguiente
                // ACTIVO de la cola FIFO. El contador comienza en esta transición.
                runCatching {
                    val activeRows = tripRepository.getActiveTripRows()
                    val hasCurrentTrip = activeRows.any {
                        com.example.hub.model.OfferState.normalize(
                            it.state,
                            com.example.hub.model.OfferState.ACTIVO
                        ) == com.example.hub.model.OfferState.EN_CURSO
                    }
                    if (!hasCurrentTrip) {
                        val nextQueued = com.example.hub.engine.TripLifecycle.activeTrips(activeRows)
                            .firstOrNull {
                                com.example.hub.model.OfferState.normalize(
                                    it.state,
                                    com.example.hub.model.OfferState.ACTIVO
                                ) == com.example.hub.model.OfferState.ACTIVO
                            }
                        if (nextQueued != null) {
                            tripRepository.transitionTrip(
                                tripId = nextQueued.id,
                                toState = com.example.hub.model.OfferState.EN_CURSO.name,
                                source = com.example.hub.engine.TripLifecycle.SOURCE_HUD,
                                actor = com.example.hub.engine.TripLifecycle.ACTOR_SYSTEM,
                                isManual = false,
                                note = "Promoción FIFO automática tras confirmar el cobro del viaje #${trip.id}",
                                allowCorrection = false
                            )
                        }
                    }
                }
                syncHubAndMultiAppAfterRoomChange(changedTrip = result.getOrNull()?.trip)
            }
            onResult?.invoke(result.map { it.trip })
        }
    }

    fun confirmCollectedFare(
        trip: TripRecord,
        actualCollectedFare: Double,
        onResult: ((Result<TripRecord>) -> Unit)? = null
    ) {
        viewModelScope.launch {
            val result = tripRepository.confirmCollectedFare(trip.id, actualCollectedFare)
            onResult?.invoke(result.map { it.trip })
        }
    }

    fun confirmManualTripDistinct(
        trip: TripRecord,
        onResult: ((Result<TripRecord>) -> Unit)? = null
    ) {
        viewModelScope.launch {
            val result = tripRepository.confirmManualTripDistinct(trip.id)
            if (result.isSuccess) {
                syncHubAndMultiAppAfterRoomChange(changedTrip = result.getOrNull())
            }
            onResult?.invoke(result)
        }
    }

    fun discardManualDuplicate(
        trip: TripRecord,
        onResult: ((Result<Long>) -> Unit)? = null
    ) {
        viewModelScope.launch {
            val result = tripRepository.discardManualDuplicate(trip.id)
            if (result.isSuccess) {
                syncHubAndMultiAppAfterRoomChange(changedTrip = trip)
            }
            onResult?.invoke(result)
        }
    }

    fun observeStateEvents(tripId: Long) = tripRepository.stateEvents(tripId)

    fun saveDailyShift(shift: DailyShiftSummary) {
        viewModelScope.launch {
            db.dailyShiftDao().insertDailyShift(shift)
        }
    }

    fun updateDailyShift(shift: DailyShiftSummary) {
        viewModelScope.launch {
            db.dailyShiftDao().updateDailyShift(shift)
        }
    }

    fun deleteDailyShift(shift: DailyShiftSummary) {
        viewModelScope.launch {
            db.dailyShiftDao().deleteDailyShift(shift)
        }
    }

    fun incrementBonusTrips() {
        val updated = config.value.copy(bonusCompletedTrips = config.value.bonusCompletedTrips + 1)
        prefs.saveConfig(updated)
    }

    fun resetBonusTrips() {
        val updated = config.value.copy(bonusCompletedTrips = 0)
        prefs.saveConfig(updated)
    }

    fun updateBonusMission(targetTrips: Int, reward: Double) {
        val updated = config.value.copy(
            bonusMissionTargetTrips = targetTrips.coerceAtLeast(1),
            bonusMissionReward = reward.coerceAtLeast(0.0)
        )
        prefs.saveConfig(updated)
    }

    fun toggleHudNightMode(enabled: Boolean) {
        val updated = config.value.copy(hudNightModeEnabled = enabled)
        prefs.saveConfig(updated)
    }

    fun toggleAudioChime(enabled: Boolean) {
        val updated = config.value.copy(audioChimeEnabled = enabled)
        prefs.saveConfig(updated)
    }

    fun updateWayHomeFilter(enabled: Boolean, keywords: String) {
        val updated = config.value.copy(
            wayHomeFilterEnabled = enabled,
            homeDestinationKeywords = keywords
        )
        prefs.saveConfig(updated)
    }

    fun logQuickExpense(category: String, amount: Double, notes: String = "") {
        viewModelScope.launch {
            try {
                val calendar = java.util.Calendar.getInstance()
                calendar.set(java.util.Calendar.HOUR_OF_DAY, 0)
                calendar.set(java.util.Calendar.MINUTE, 0)
                calendar.set(java.util.Calendar.SECOND, 0)
                calendar.set(java.util.Calendar.MILLISECOND, 0)
                val startOfDay = calendar.timeInMillis
                val endOfDay = startOfDay + 86_400_000L - 1

                val formattedDate = java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.getDefault()).format(java.util.Date())

                db.withTransaction {
                    val existingShifts = db.dailyShiftDao().getAllDailyShiftsList()
                    val todayShift = existingShifts.firstOrNull { it.dateEpochMillis in startOfDay..endOfDay }
                    if (todayShift != null) {
                        val updatedShift = todayShift.copy(
                            fuelExpense = todayShift.fuelExpense + amount,
                            notes = if (notes.isNotBlank()) "${todayShift.notes} • $category: $notes" else todayShift.notes
                        )
                        db.dailyShiftDao().updateDailyShift(updatedShift)
                    } else {
                        val newShift = DailyShiftSummary(
                            dateEpochMillis = startOfDay,
                            dateFormatted = formattedDate,
                            fuelExpense = amount,
                            notes = "$category: $notes"
                        )
                        db.dailyShiftDao().insertDailyShift(newShift)
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("AppViewModel", "Error logging quick expense: ${e.message}")
            }
        }
    }
}
