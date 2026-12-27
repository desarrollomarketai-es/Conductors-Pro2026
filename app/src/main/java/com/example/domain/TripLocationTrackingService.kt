package com.example.domain

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.local.AppDatabase
import com.example.data.local.PreferencesManager
import com.example.data.model.TripRecord
import com.example.data.repository.TripRepository
import com.example.domain.geo.CoordinatorAction
import com.example.domain.geo.GeoLocationHelper
import com.example.domain.geo.RouteRecorder
import com.example.domain.geo.TripLocationCoordinator
import com.example.domain.geo.TripLocationSnapshot
import com.example.domain.geo.TripLocationStatus
import com.example.domain.geo.TripLocationTrackingState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch

/**
 * Servicio independiente de grabación GPS en primer plano (`foregroundServiceType="location"`).
 *
 * - NO requiere ni solicita `ACCESS_BACKGROUND_LOCATION`.
 * - Funciona únicamente con consentimiento explícito del usuario (switch activado en Ajustes).
 * - Muestra notificación persistente con información del viaje activo y acciones para
 *   Pausar, Reanudar y Detener.
 * - Se detiene automáticamente cuando no quedan viajes activos, cuando se revoca el permiso
 *   o cuando el usuario desactiva la grabación.
 * - Maneja de forma segura `ForegroundServiceStartNotAllowedException` y restricciones de Android 14+.
 * - Nunca modifica ni reemplaza viajes activos, ofertas ni el funcionamiento del HUB.
 */
class TripLocationTrackingService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var prefs: PreferencesManager
    private lateinit var repository: TripRepository
    private lateinit var coordinator: TripLocationCoordinator
    private lateinit var routeRecorder: RouteRecorder

    private val recorderLock = Any()
    private var observerJob: Job? = null
    @Volatile
    private var recordingForTripId: Long = 0L
    @Volatile
    private var latestStartId: Int = 0
    @Volatile
    private var isInForeground: Boolean = false
    private var lastNotificationKey: String = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = PreferencesManager.getInstance(applicationContext)
        repository = TripRepository.getInstance(AppDatabase.getDatabase(applicationContext))
        coordinator = TripLocationCoordinator(repository)
        routeRecorder = RouteRecorder(applicationContext)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        val action = intent?.action

        val isStoppingOrNoConsent = action == ACTION_STOP || !prefs.getGpsRecordingEnabled()
        val initialStatus = when (action) {
            ACTION_PAUSE -> TripLocationStatus.PAUSED
            ACTION_RESUME -> TripLocationStatus.RECORDING
            ACTION_STOP -> TripLocationStatus.STOPPED
            else -> when {
                !prefs.getGpsRecordingEnabled() -> TripLocationStatus.STOPPED
                prefs.isGpsTrackingPaused() -> TripLocationStatus.PAUSED
                else -> TripLocationStatus.RECORDING
            }
        }

        // Promover inmediatamente a primer plano antes de hacer trabajo async
        // (requisito estricto de Android 8+ y 14+).
        val initialTrip = TripLocationTrackingState.state.value
        val promoted = promoteToForegroundSafely(
            notification = buildNotification(snapshot = initialTrip.copy(status = initialStatus)),
            reportPermissionError = !isStoppingOrNoConsent
        )
        if (!promoted) {
            stopRecorder()
            if (isStoppingOrNoConsent) {
                if (action == ACTION_STOP) prefs.setGpsRecordingEnabled(false)
                TripLocationTrackingState.reset(TripLocationStatus.STOPPED)
            }
            stopSelfSafely()
            return START_NOT_STICKY
        }

        when (action) {
            ACTION_PAUSE -> {
                prefs.setGpsTrackingPaused(true)
                stopRecorder()
                val pausedSnap = TripLocationTrackingState.state.value.copy(status = TripLocationStatus.PAUSED)
                TripLocationTrackingState.update(pausedSnap)
                updateNotificationIfChanged(pausedSnap)
            }
            ACTION_RESUME -> {
                prefs.setGpsTrackingPaused(false)
                val resumingSnap = TripLocationTrackingState.state.value.copy(status = TripLocationStatus.RECORDING)
                TripLocationTrackingState.update(resumingSnap)
                updateNotificationIfChanged(resumingSnap)
            }
            ACTION_STOP -> {
                prefs.setGpsRecordingEnabled(false)
                stopRecorder()
                serviceScope.launch {
                    coordinator.finalizeCurrentTripMissingCoords()
                    TripLocationTrackingState.reset(TripLocationStatus.STOPPED)
                    stopSelfSafely()
                }
                return START_NOT_STICKY
            }
        }

        // Recuperación segura tras reinicio del proceso (`intent == null`) o sincronización normal.
        val consent = prefs.getGpsRecordingEnabled()
        val hasPermission = GeoLocationHelper.hasLocationPermission(applicationContext)
        if (!consent) {
            stopRecorder()
            TripLocationTrackingState.reset(TripLocationStatus.STOPPED)
            stopSelfSafely()
            return START_NOT_STICKY
        }
        if (!hasPermission) {
            stopRecorder()
            TripLocationTrackingState.reset(
                TripLocationStatus.PERMISSION_MISSING,
                "Falta permiso de ubicación para grabar el recorrido."
            )
            stopSelfSafely()
            return START_NOT_STICKY
        }

        ensureObserving()
        return START_STICKY
    }

    private fun ensureObserving() {
        if (observerJob?.isActive == true) return
        val dao = AppDatabase.getDatabase(applicationContext).tripDao()
        observerJob = serviceScope.launch {
            // Room puede emitir una instantánea anterior si una invalidación y una escritura
            // concurrente se cruzan. Reconciliamos contra la DB con una cadencia corta;
            // también detecta cambios del proveedor GPS sin depender de otra emisión.
            val providerRefresh = flow {
                while (true) {
                    emit(Unit)
                    delay(PROVIDER_RECHECK_INTERVAL_MS)
                }
            }
            combine(
                dao.getAllTrips(),
                prefs.gpsRecordingEnabledFlow,
                prefs.gpsTrackingPausedFlow,
                providerRefresh
            ) { trips, consentEnabled, paused, _ ->
                Triple(trips, consentEnabled, paused)
            }.collect { (trips, consentEnabled, paused) ->
                // Room Flow puede entregar una lista ya invalidada pero todavía
                // anterior mientras se procesan escrituras concurrentes. Antes de
                // decidir si el GPS sigue asociado a un viaje, reconciliamos contra
                // una lectura puntual de la misma DB. Esto evita conservar PAUSED /
                // un viaje ACTIVO fantasma después de que la transacción ya finalizó.
                val authoritativeTrips = runCatching { dao.getAllTripsList() }
                    .getOrElse { trips }
                val hasPermission = runCatching {
                    GeoLocationHelper.hasLocationPermission(applicationContext)
                }.getOrDefault(false)
                val hasProvider = runCatching {
                    routeRecorder.hasEnabledProvider()
                }.getOrDefault(false)
                val decision = coordinator.evaluate(
                    allTrips = authoritativeTrips,
                    consentEnabled = consentEnabled,
                    paused = paused,
                    hasPermission = hasPermission,
                    hasProvider = hasProvider
                )

                val snapshot = coordinator.snapshotFor(
                    activeTrip = decision.activeTrip,
                    status = decision.status,
                    message = decision.message
                )
                TripLocationTrackingState.update(snapshot)

                val stopTargetStartId = latestStartId
                when (decision.action) {
                    CoordinatorAction.STOP_SERVICE -> {
                        stopRecorder()
                        if (consentEnabled && hasPermission && decision.activeTrip == null) {
                            // No quedan viajes activos: resetear pausa para el próximo viaje sin apagar el switch.
                            prefs.setGpsTrackingPaused(false)
                        }
                        stopSelfSafely(stopTargetStartId)
                    }
                    CoordinatorAction.PAUSE_KEEP_NOTIFICATION,
                    CoordinatorAction.NO_PROVIDER_KEEP_NOTIFICATION,
                    CoordinatorAction.WAIT_FOR_TRIP_START_KEEP_NOTIFICATION,
                    CoordinatorAction.AMBIGUOUS_ACTIVE_TRIPS_KEEP_NOTIFICATION -> {
                        stopRecorder()
                        updateNotificationIfChanged(snapshot)
                    }
                    CoordinatorAction.START_RECORDING -> {
                        val targetTrip = decision.activeTrip ?: return@collect
                        val started = ensureRecordingTrip(targetTrip.id)
                        val finalSnapshot = if (started) {
                            snapshot
                        } else {
                            snapshot.copy(
                                status = TripLocationStatus.NO_PROVIDER,
                                message = "No hay proveedor GPS/Red disponible en este momento."
                            )
                        }
                        TripLocationTrackingState.update(finalSnapshot)
                        updateNotificationIfChanged(finalSnapshot)
                    }
                }
            }
        }
    }

    private fun ensureRecordingTrip(tripId: Long): Boolean = synchronized(recorderLock) {
        if (recordingForTripId == tripId) return@synchronized true
        stopRecorderLocked()
        recordingForTripId = tripId

        val started = routeRecorder.startWithProvider { lat, lng, accuracy, at, provider ->
            serviceScope.launch {
                val stillRecordingThisTrip = synchronized(recorderLock) { recordingForTripId == tripId }
                if (!stillRecordingThisTrip) return@launch
                val consentNow = prefs.getGpsRecordingEnabled()
                val pausedNow = prefs.isGpsTrackingPaused()
                val saved = coordinator.recordFix(
                    expectedTripId = tripId,
                    lat = lat,
                    lng = lng,
                    accuracyMeters = accuracy,
                    recordedAt = at,
                    consentEnabled = consentNow,
                    paused = pausedNow,
                    provider = provider,
                    nowMillis = System.currentTimeMillis()
                )
                if (saved) {
                    val current = TripLocationTrackingState.state.value
                    val updated = current.copy(
                        status = TripLocationStatus.RECORDING,
                        activeTripId = tripId,
                        recordedPointsForTrip = coordinator.recordedPointsForCurrentTrip,
                        lastAccuracyMeters = accuracy,
                        lastPointAt = at,
                        message = null
                    )
                    TripLocationTrackingState.update(updated)
                    updateNotificationIfChanged(updated)
                }
            }
        }

        if (!started) {
            recordingForTripId = 0L
        }
        started
    }

    private fun stopRecorder() {
        synchronized(recorderLock) {
            stopRecorderLocked()
        }
    }

    private fun stopRecorderLocked() {
        routeRecorder.stop()
        recordingForTripId = 0L
    }

    private fun promoteToForegroundSafely(
        notification: Notification,
        reportPermissionError: Boolean = true
    ): Boolean {
        return try {
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
            isInForeground = true
            true
        } catch (e: Exception) {
            if (reportPermissionError) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && e is ForegroundServiceStartNotAllowedException) {
                    Log.w(TAG, "Android 14+ bloqueó inicio del servicio GPS: ${e.message}")
                    TripLocationTrackingState.reset(
                        TripLocationStatus.START_BLOCKED,
                        "Android restringió el inicio del GPS en segundo plano. Abrí Conductores Pro para reanudar."
                    )
                } else if (e is SecurityException) {
                    Log.w(TAG, "Permiso insuficiente para servicio de ubicación: ${e.message}")
                    TripLocationTrackingState.reset(
                        TripLocationStatus.PERMISSION_MISSING,
                        "Permiso de ubicación requerido para grabar el recorrido."
                    )
                } else {
                    Log.w(TAG, "No se pudo iniciar primer plano GPS: ${e.message}")
                    TripLocationTrackingState.reset(
                        TripLocationStatus.START_BLOCKED,
                        "No se pudo iniciar la grabación GPS: ${e.message ?: "restricción del sistema"}"
                    )
                }
            }
            false
        }
    }

    private fun updateNotificationIfChanged(snapshot: TripLocationSnapshot) {
        if (!isInForeground) return
        val key = "${snapshot.status}|${snapshot.activeTripId}|${snapshot.recordedPointsForTrip}|${snapshot.activeTripRouteLabel}|${snapshot.lastAccuracyMeters.toInt()}"
        if (key == lastNotificationKey) return
        lastNotificationKey = key
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching {
            nm.notify(NOTIFICATION_ID, buildNotification(snapshot))
        }
    }

    private fun buildNotification(snapshot: TripLocationSnapshot): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_TARGET_TAB, MainActivity.TAB_MAP)
        }
        val pendingOpen = PendingIntent.getActivity(
            this,
            REQ_OPEN_MAP,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, TripLocationTrackingService::class.java).apply {
            action = ACTION_STOP
        }
        val pendingStop = PendingIntent.getService(
            this,
            REQ_STOP,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val isPaused = snapshot.status == TripLocationStatus.PAUSED
        val toggleIntent = Intent(this, TripLocationTrackingService::class.java).apply {
            action = if (isPaused) ACTION_RESUME else ACTION_PAUSE
        }
        val pendingToggle = PendingIntent.getService(
            this,
            if (isPaused) REQ_RESUME else REQ_PAUSE,
            toggleIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val platformSuffix = snapshot.activePlatform.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
        val title = when (snapshot.status) {
            TripLocationStatus.PAUSED -> "GPS en pausa$platformSuffix"
            TripLocationStatus.NO_PROVIDER -> "GPS del teléfono apagado$platformSuffix"
            else -> "GPS grabando$platformSuffix"
        }

        val routePart = snapshot.activeTripRouteLabel.ifBlank {
            if (snapshot.activeTripId > 0L) "Viaje #${snapshot.activeTripId}" else "Preparando recorrido"
        }
        val pointsPart = "${snapshot.recordedPointsForTrip} pts reales"
        val accPart = if (snapshot.lastAccuracyMeters > 0f) {
            " · ±${snapshot.lastAccuracyMeters.toInt()}m"
        } else {
            ""
        }
        val contentText = "$routePart · $pointsPart$accPart"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pendingOpen)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(
                0,
                if (isPaused) "Reanudar" else "Pausar",
                pendingToggle
            )
            .addAction(
                0,
                "Detener",
                pendingStop
            )
            .build()
    }

    private fun createNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Grabación GPS de viajes",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Notificación persistente mientras Conductores Pro graba el recorrido real de un viaje activo"
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun stopSelfSafely(targetStartId: Int = latestStartId) {
        if (targetStartId > 0 && latestStartId > 0 && targetStartId != latestStartId) {
            return
        }
        if (isInForeground) {
            runCatching {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            }
            isInForeground = false
        }
        if (targetStartId > 0) {
            stopSelf(targetStartId)
        } else {
            stopSelf()
        }
    }

    override fun onDestroy() {
        observerJob?.cancel()
        stopRecorder()
        serviceScope.cancel()
        isInForeground = false
        super.onDestroy()
    }

    companion object {
        private const val TAG = "TripLocationService"
        private const val PROVIDER_RECHECK_INTERVAL_MS = 1_000L
        const val CHANNEL_ID = "trip_location_tracking_channel"
        const val NOTIFICATION_ID = 4208

        const val ACTION_START_OR_SYNC = "com.example.action.TRIP_LOCATION_START_OR_SYNC"
        const val ACTION_PAUSE = "com.example.action.TRIP_LOCATION_PAUSE"
        const val ACTION_RESUME = "com.example.action.TRIP_LOCATION_RESUME"
        const val ACTION_STOP = "com.example.action.TRIP_LOCATION_STOP"

        private const val REQ_OPEN_MAP = 401
        private const val REQ_PAUSE = 402
        private const val REQ_RESUME = 403
        private const val REQ_STOP = 404

        /**
         * Sincroniza el servicio con el estado actual de consentimiento, permiso y viajes activos.
         * Captura de forma segura `ForegroundServiceStartNotAllowedException` en Android 12/14+.
         */
        fun sync(context: Context, activeTrips: List<TripRecord>) {
            val appCtx = context.applicationContext
            val prefs = PreferencesManager.getInstance(appCtx)
            if (!prefs.getGpsRecordingEnabled()) {
                TripLocationTrackingState.reset(TripLocationStatus.STOPPED)
                stopIfRunning(appCtx)
                return
            }
            if (!GeoLocationHelper.hasLocationPermission(appCtx)) {
                TripLocationTrackingState.reset(
                    TripLocationStatus.PERMISSION_MISSING,
                    "Falta permiso de ubicación para grabar el recorrido."
                )
                stopIfRunning(appCtx)
                return
            }
            // `activeTrips` proviene del estado de pantalla y puede estar
            // momentáneamente vacío/desactualizado durante la reconstrucción de
            // MainActivity o después de que Android recrea el proceso. No usar
            // esa instantánea para apagar el servicio: Room, observado dentro
            // del servicio, es la fuente de verdad y decide si hay un viaje
            // EN_CURSO, uno ACTIVO en espera o ninguno.
            // Iniciar/sincronizar aquí también permite recuperar el viaje tras
            // un reinicio aunque la lista entregada por la UI todavía no esté
            // completa. Si Room confirma que no hay viajes, el observer detiene
            // el servicio de forma segura.
            startServiceSafely(appCtx, ACTION_START_OR_SYNC)
        }

        /**
         * Llamado opcional desde el HUB al cambiar la lista de viajes activos.
         * Solo actúa si el consentimiento ya está encendido y nunca lanza excepciones.
         */
        fun syncFromHub(context: Context, activeTrips: List<TripRecord>) {
            runCatching {
                val appCtx = context.applicationContext
                if (!PreferencesManager.getInstance(appCtx).getGpsRecordingEnabled()) return
                sync(appCtx, activeTrips)
            }.onFailure {
                Log.w(TAG, "syncFromHub omitido por seguridad: ${it.message}")
            }
        }

        fun pause(context: Context) {
            val appCtx = context.applicationContext
            PreferencesManager.getInstance(appCtx).setGpsTrackingPaused(true)
            val current = TripLocationTrackingState.state.value
            if (current.activeTripId > 0L) {
                TripLocationTrackingState.update(current.copy(status = TripLocationStatus.PAUSED))
                startServiceSafely(appCtx, ACTION_PAUSE)
            }
        }

        fun resume(context: Context) {
            val appCtx = context.applicationContext
            val prefs = PreferencesManager.getInstance(appCtx)
            if (!prefs.getGpsRecordingEnabled()) return
            prefs.setGpsTrackingPaused(false)
            if (!GeoLocationHelper.hasLocationPermission(appCtx)) {
                TripLocationTrackingState.reset(
                    TripLocationStatus.PERMISSION_MISSING,
                    "Falta permiso de ubicación para grabar el recorrido."
                )
                return
            }
            startServiceSafely(appCtx, ACTION_RESUME)
        }

        fun stop(context: Context) {
            val appCtx = context.applicationContext
            PreferencesManager.getInstance(appCtx).setGpsRecordingEnabled(false)
            TripLocationTrackingState.reset(TripLocationStatus.STOPPED)
            stopIfRunning(appCtx)
        }

        private fun stopIfRunning(context: Context) {
            runCatching {
                context.stopService(Intent(context, TripLocationTrackingService::class.java))
            }
        }

        private fun startServiceSafely(context: Context, action: String) {
            val intent = Intent(context, TripLocationTrackingService::class.java).apply {
                this.action = action
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: Exception) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && e is ForegroundServiceStartNotAllowedException) {
                    Log.w(TAG, "No se pudo iniciar servicio GPS desde segundo plano (Android 14+): ${e.message}")
                    TripLocationTrackingState.update(
                        TripLocationTrackingState.state.value.copy(
                            status = TripLocationStatus.START_BLOCKED,
                            message = "Android restringió el inicio del GPS en segundo plano. Abrí Conductores Pro para reanudar."
                        )
                    )
                } else if (e is SecurityException) {
                    Log.w(TAG, "SecurityException al iniciar servicio GPS: ${e.message}")
                    TripLocationTrackingState.reset(
                        TripLocationStatus.PERMISSION_MISSING,
                        "Falta permiso de ubicación para grabar el recorrido."
                    )
                } else {
                    Log.w(TAG, "Error al iniciar servicio GPS: ${e.message}")
                    TripLocationTrackingState.update(
                        TripLocationTrackingState.state.value.copy(
                            status = TripLocationStatus.START_BLOCKED,
                            message = "No se pudo iniciar la grabación GPS: ${e.message ?: "restricción del sistema"}"
                        )
                    )
                }
            }
        }
    }
}
