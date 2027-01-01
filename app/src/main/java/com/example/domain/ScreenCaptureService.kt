package com.example.domain

import android.app.Activity
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

open class ScreenCaptureService : Service() {

    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(Dispatchers.Default + serviceJob)

    private var projectionSession: ProjectionSessionHandle? = null
    private var virtualDisplayHandle: VirtualDisplayHandle? = null
    private var imageReader: ImageReader? = null
    private var ocrJob: Job? = null

    @Volatile
    private var isInForeground = false

    private val recognizerLazy = lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }
    private val recognizer by recognizerLazy

    private val isAnalyzing = AtomicBoolean(false)
    private val ocrSnapshotCounter = AtomicLong(0L)
    private val activeOcrSignalIds = ConcurrentHashMap<com.example.hub.model.HubPlatform, String>()
    private var lastExtractedTextHash = 0
    private var lastProcessTimestamp = 0L

    private var screenWidth = 720
    private var screenHeight = 1280
    private var screenDensity = DisplayMetrics.DENSITY_MEDIUM

    // Sesión de escaneo: mide el tiempo que la app observó ofertas. No implica
    // estar conectado a ninguna plataforma ni cuenta como tiempo de trabajo.
    @Volatile
    private var workSessionId = 0L
    @Volatile
    private var sessionStopRequested = false
    private val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        _isRunning.value = false
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == ACTION_STOP) {
            stopCapture()
            stopSelfSafely()
            return START_NOT_STICKY
        }

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        val resultData = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }

        // MediaProjection en Android 14+ es de un solo uso: nunca reintentar
        // automáticamente sin autorización explícita y válida del usuario.
        if (intent == null || resultCode != Activity.RESULT_OK || resultData == null) {
            Log.w(TAG, "ScreenCaptureService detenido: falta autorización MediaProjection vigente.")
            stopCapture()
            stopSelfSafely()
            return START_NOT_STICKY
        }

        val notification = buildForegroundNotification()
        val promoted = promoteToForegroundSafely(notification)
        if (!promoted) {
            cleanupOnFailure("No se pudo iniciar la captura de pantalla en primer plano.")
            stopSelfSafely()
            return START_NOT_STICKY
        }

        val initialized = initMediaProjection(resultCode, resultData)
        if (!initialized) {
            cleanupOnFailure("No se pudo iniciar la captura de pantalla. Volvé a autorizar el lector.")
            stopSelfSafely()
            return START_NOT_STICKY
        }

        _lastError.value = null
        _isRunning.value = true
        serviceScope.launch {
            runCatching {
                com.example.hub.engine.HubEngine.getInstance(applicationContext).activeSourceSignalIds()
            }.getOrDefault(emptyMap()).forEach { (platform, signalIds) ->
                signalIds.filter { it.startsWith("ocr|") }.forEach { signalId ->
                    activeOcrSignalIds[platform] = signalId
                }
            }
        }
        openWorkSession()
        return START_NOT_STICKY
    }

    internal interface VirtualDisplayHandle {
        fun release()
    }

    internal interface ProjectionSessionHandle {
        fun createVirtualDisplay(
            width: Int,
            height: Int,
            densityDpi: Int,
            surface: android.view.Surface?
        ): VirtualDisplayHandle?

        fun close(fromSystemStop: Boolean)
    }

    internal open fun startForegroundCompat(notification: Notification, fgsType: Int) {
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
    }

    internal open fun openProjectionSession(
        projectionManager: MediaProjectionManager,
        resultCode: Int,
        resultData: Intent,
        onSystemStop: () -> Unit
    ): ProjectionSessionHandle? {
        val projection = projectionManager.getMediaProjection(resultCode, resultData) ?: return null
        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                onSystemStop()
            }
        }
        projection.registerCallback(callback, Handler(Looper.getMainLooper()))
        return object : ProjectionSessionHandle {
            override fun createVirtualDisplay(
                width: Int,
                height: Int,
                densityDpi: Int,
                surface: android.view.Surface?
            ): VirtualDisplayHandle? {
                val vd = projection.createVirtualDisplay(
                    "OfferScreenCapture",
                    width,
                    height,
                    densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    surface,
                    null,
                    null
                ) ?: return null
                return object : VirtualDisplayHandle {
                    override fun release() {
                        vd.release()
                    }
                }
            }

            override fun close(fromSystemStop: Boolean) {
                runCatching { projection.unregisterCallback(callback) }
                if (!fromSystemStop) {
                    runCatching { projection.stop() }
                }
            }
        }
    }

    private fun promoteToForegroundSafely(notification: Notification): Boolean {
        return try {
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            } else {
                0
            }
            startForegroundCompat(notification, fgsType)
            isInForeground = true
            true
        } catch (e: Exception) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && e is ForegroundServiceStartNotAllowedException) {
                Log.w(TAG, "Android 14+ bloqueó inicio del lector de pantalla: ${e.message}")
            } else if (e is SecurityException) {
                Log.w(TAG, "SecurityException al iniciar primer plano MediaProjection: ${e.message}")
            } else {
                Log.w(TAG, "Error al iniciar primer plano de captura: ${e.message}")
            }
            isInForeground = false
            false
        }
    }

    private fun initMediaProjection(resultCode: Int, resultData: Intent): Boolean {
        releaseMediaResources()
        return try {
            val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
            if (projectionManager == null) {
                Log.e(TAG, "MediaProjectionManager no disponible")
                return false
            }

            val session = openProjectionSession(
                projectionManager = projectionManager,
                resultCode = resultCode,
                resultData = resultData,
                onSystemStop = {
                    Log.w(TAG, "MediaProjection detenido por el sistema o el usuario")
                    runCatching {
                        com.example.data.local.PreferencesManager.getInstance(applicationContext)
                            .setScannerEnabled(false)
                    }
                    stopCapture(fromProjectionStop = true)
                    stopSelfSafely()
                }
            )
            if (session == null) {
                Log.e(TAG, "MediaProjection resultó nulo")
                return false
            }
            projectionSession = session

            val windowManager = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            if (windowManager == null) {
                Log.e(TAG, "WindowManager no disponible")
                releaseMediaResources()
                return false
            }
            val rawWidth: Int
            val rawHeight: Int
            val densityDpi: Int
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bounds = windowManager.currentWindowMetrics.bounds
                rawWidth = bounds.width().coerceAtLeast(1)
                rawHeight = bounds.height().coerceAtLeast(1)
                densityDpi = resources.configuration.densityDpi
            } else {
                val metrics = DisplayMetrics()
                @Suppress("DEPRECATION")
                windowManager.defaultDisplay.getRealMetrics(metrics)
                rawWidth = metrics.widthPixels.coerceAtLeast(1)
                rawHeight = metrics.heightPixels.coerceAtLeast(1)
                densityDpi = metrics.densityDpi
            }

            // Scale down capture frame for super fast on-device ML Kit OCR (saves battery & CPU)
            val maxDimension = 960
            val aspect = rawWidth.toFloat() / rawHeight.toFloat()
            if (rawWidth > rawHeight) {
                screenWidth = maxDimension
                screenHeight = (maxDimension / aspect).toInt()
            } else {
                screenHeight = maxDimension
                screenWidth = (maxDimension * aspect).toInt()
            }
            // Ensure even numbers
            screenWidth = ((screenWidth / 2) * 2).coerceAtLeast(2)
            screenHeight = ((screenHeight / 2) * 2).coerceAtLeast(2)
            screenDensity = densityDpi.coerceAtLeast(DisplayMetrics.DENSITY_LOW)

            val reader = ImageReader.newInstance(screenWidth, screenHeight, PixelFormat.RGBA_8888, 2)
            imageReader = reader

            val display = session.createVirtualDisplay(
                width = screenWidth,
                height = screenHeight,
                densityDpi = screenDensity,
                surface = reader.surface
            )
            if (display == null) {
                Log.e(TAG, "No se pudo crear VirtualDisplay para MediaProjection")
                releaseMediaResources()
                return false
            }
            virtualDisplayHandle = display

            startOcrLoop()
            Log.d(TAG, "ScreenCaptureService started successfully ($screenWidth x $screenHeight)")
            true
        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException al inicializar MediaProjection: ${e.message}", e)
            releaseMediaResources()
            false
        } catch (e: Exception) {
            Log.e(TAG, "Error initializing MediaProjection: ${e.message}", e)
            releaseMediaResources()
            false
        }
    }

    private fun startOcrLoop() {
        ocrJob?.cancel()
        ocrJob = serviceScope.launch {
            while (isActive) {
                delay(500) // Scan screen every 500ms for rapid back-to-back offers
                if (com.example.CalculadoraApp.isAppInForeground) {
                    // User is inside our own app configuring
                    continue
                }
                if (!isAnalyzing.get()) {
                    captureAndProcessFrame()
                }
            }
        }
    }

    private fun captureAndProcessFrame() {
        if (com.example.CalculadoraApp.isAppInForeground) {
            return
        }

        // PROTECTION AGAINST NON-DRIVER APPS (WhatsApp, Telegram, Photos, etc.)
        // Only skip capture if AccessibilityService explicitly reports a blocked third-party app in foreground
        val fgPkg = TripOfferAccessibilityService.currentForegroundPackage
        if (!TripOfferAccessibilityService.isDriverAppInForeground()) return
        val platform = com.example.hub.detector.CaptureDispatcher.platformForPackage(fgPkg) ?: return

        // Accessibility is primary. The central evaluator, not a local detector
        // cache, decides whether a live Accessibility signal already owns this offer.
        if (com.example.hub.engine.HubEngine.getInstance(applicationContext)
                .hasActiveAccessibilityOffer(platform)
        ) {
            return
        }

        val reader = imageReader ?: return
        var image: Image? = null
        try {
            image = reader.acquireLatestImage() ?: return
            if (isAnalyzing.compareAndSet(false, true)) {
                val bitmap = imageToBitmap(image)
                image.close()
                image = null

                if (bitmap != null) {
                    processBitmapWithMlKit(bitmap, fgPkg)
                } else {
                    isAnalyzing.set(false)
                }
            }
        } catch (e: Throwable) {
            Log.e(TAG, "Error acquiring frame: ${e.message}")
            isAnalyzing.set(false)
        } finally {
            image?.close()
        }
    }

    private fun imageToBitmap(image: Image): Bitmap? {
        return try {
            val planes = image.planes
            val buffer = planes[0].buffer
            val pixelStride = planes[0].pixelStride
            val rowStride = planes[0].rowStride
            val rowPadding = rowStride - pixelStride * image.width

            val bitmap = Bitmap.createBitmap(
                image.width + rowPadding / pixelStride,
                image.height,
                Bitmap.Config.ARGB_8888
            )
            bitmap.copyPixelsFromBuffer(buffer)

            // Crop bitmap if there was row padding
            if (rowPadding > 0) {
                val cropped = Bitmap.createBitmap(bitmap, 0, 0, image.width, image.height)
                bitmap.recycle()
                cropped
            } else {
                bitmap
            }
        } catch (e: Throwable) {
            Log.e(TAG, "Error converting image to bitmap: ${e.message}")
            null
        }
    }

    private fun processBitmapWithMlKit(bitmap: Bitmap, sourcePackage: String) {
        try {
            val inputImage = InputImage.fromBitmap(bitmap, 0)
            recognizer.process(inputImage)
                .addOnSuccessListener { visionText ->
                    val text = visionText.text.trim()
                    bitmap.recycle()
                    val sourcePlatform = com.example.hub.detector.CaptureDispatcher.platformForPackage(sourcePackage)
                    if (sourcePlatform == null) {
                        isAnalyzing.set(false)
                        return@addOnSuccessListener
                    }
                    val engine = com.example.hub.engine.HubEngine.getInstance(applicationContext)

                    if (text.length < 8) {
                        activeOcrSignalIds[sourcePlatform]?.let { signalId ->
                            publishOcrPresence(engine, sourcePlatform, signalId,
                                com.example.hub.detector.SourceSignalState.UNKNOWN, treeComplete = false)
                        }
                        isAnalyzing.set(false)
                        return@addOnSuccessListener
                    }

                        // Los resúmenes de ganancias/saldo nunca son pantallas de
                        // finalización ni ofertas; aplicar la misma puerta que Accesibilidad.
                        if (AppFilterGuard.isEarningsOrWalletScreen(text)) {
                            activeOcrSignalIds[sourcePlatform]?.let { signalId ->
                                publishOcrPresence(engine, sourcePlatform, signalId,
                                    com.example.hub.detector.SourceSignalState.UNKNOWN, treeComplete = false)
                            }
                            isAnalyzing.set(false)
                            return@addOnSuccessListener
                        }
                        // 1. REJECT WhatsApp, Telegram, photos, gallery or camera signals (sin cerrar un HUD ya abierto)
                        if (AppFilterGuard.containsBlockedChatOrMediaSignals(text)) {
                            activeOcrSignalIds[sourcePlatform]?.let { signalId ->
                                publishOcrPresence(engine, sourcePlatform, signalId,
                                    com.example.hub.detector.SourceSignalState.UNKNOWN, treeComplete = false)
                            }
                            isAnalyzing.set(false)
                            return@addOnSuccessListener
                        }

                        // 2. Si NO es una oferta entrante auténtica, comprobar si corresponde a pantalla de fin de viaje
                        if (!AppFilterGuard.hasAuthenticDriverOfferBrand(text, sourcePackage)) {
                            activeOcrSignalIds[sourcePlatform]?.let { signalId ->
                                publishOcrPresence(engine, sourcePlatform, signalId,
                                    com.example.hub.detector.SourceSignalState.ABSENT, treeComplete = true)
                            }
                            val activePlatforms = engine.activeTrips.value.map { it.platform }.toSet()
                            val currentConfig = com.example.data.local.PreferencesManager
                                .getInstance(applicationContext)
                                .getConfig()
                            if (currentConfig.autoDetectTripEnd && activePlatforms.isNotEmpty()) {
                                val textHash = com.example.hub.detector.OfferTextNormalizer.stableScreenHash(text)
                                val now = System.currentTimeMillis()
                                if (textHash != lastExtractedTextHash || (now - lastProcessTimestamp) > 4000) {
                                    val completionObs = com.example.hub.detector.CaptureDispatcher
                                        .detectCompletionScreen("screen_capture_ocr", text)
                                    val activeForPlatform = engine.activeTrips.value.filter {
                                        it.platform == completionObs?.platform
                                    }
                                    val identifiedCompletionObs = completionObs
                                        ?.takeIf { activeForPlatform.size == 1 }
                                        ?.copy(
                                            offerRef = activeForPlatform.single().offerId
                                        )
                                    if (identifiedCompletionObs != null) {
                                        lastExtractedTextHash = textHash
                                        lastProcessTimestamp = now
                                        Log.i(TAG, "Fin de viaje detectado por OCR (${identifiedCompletionObs.platform}).")
                                        engine.processObservation(identifiedCompletionObs)
                                        SoundChimeHelper.playProfitChime()
                                    }
                                }
                            }
                            isAnalyzing.set(false)
                            return@addOnSuccessListener
                        }

                        val signalId = activeOcrSignalIds[sourcePlatform]
                            ?: "ocr|pkg=$sourcePackage|platform=${sourcePlatform.name}|slot=primary-offer"
                        val snapshotId = "ocr-${android.os.SystemClock.uptimeMillis()}-${ocrSnapshotCounter.incrementAndGet()}"
                        // Cada frame OCR completo actualiza la misma instancia. La
                        // Central suprime repeticiones; no se usa hash ni ventana temporal.
                        val obs = com.example.hub.detector.CaptureDispatcher.dispatch(
                            rawText = text,
                            sourcePackage = sourcePackage,
                            captureMethod = com.example.hub.model.CaptureMethod.OCR,
                            sourceSignalId = signalId,
                            sourceSnapshotId = snapshotId,
                            sourceTreeComplete = true
                        )
                        if (obs != null) {
                            activeOcrSignalIds[sourcePlatform] = signalId
                            engine.processObservation(obs)
                        } else {
                            activeOcrSignalIds[sourcePlatform]?.let { activeId ->
                                publishOcrPresence(engine, sourcePlatform, activeId,
                                    com.example.hub.detector.SourceSignalState.UNKNOWN, treeComplete = false)
                            }
                        }
                    isAnalyzing.set(false)
                }
                .addOnFailureListener { e ->
                    bitmap.recycle()
                    Log.e(TAG, "ML Kit OCR failed: ${e.message}")
                    isAnalyzing.set(false)
                }
        } catch (e: Throwable) {
            bitmap.recycle()
            isAnalyzing.set(false)
        }
    }

    private fun publishOcrPresence(
        engine: com.example.hub.engine.HubEngine,
        platform: com.example.hub.model.HubPlatform,
        signalId: String,
        state: com.example.hub.detector.SourceSignalState,
        treeComplete: Boolean
    ) {
        val observation = com.example.hub.detector.AgentObservation.SourcePresenceObserved(
            platform = platform,
            sourceSignalId = signalId,
            snapshotId = "ocr-presence-${android.os.SystemClock.uptimeMillis()}-${ocrSnapshotCounter.incrementAndGet()}",
            state = state,
            treeComplete = treeComplete
        )
        val decision = engine.observeSourcePresence(observation)
        if (decision == com.example.hub.detector.CentralOfferDecision.RELEASED_AFTER_CONFIRMED_ABSENCE) {
            activeOcrSignalIds.remove(platform, signalId)
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Lector de Ofertas en Pantalla",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Mantiene el escaneo visual de ofertas de Uber, DiDi y Cabify"
            setShowBadge(false)
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannel(channel)
    }

    private fun buildForegroundNotification(): Notification {
        val stopIntent = Intent(this, ScreenCaptureService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val openAppIntent = Intent(this, MainActivity::class.java)
        val openAppPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Lector de Ofertas Activo")
            .setContentText("Detectando ofertas en tiempo real (Uber, DiDi y Cabify)...")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentIntent(openAppPendingIntent)
            .addAction(0, "Detener", stopPendingIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    /**
     * Registra una sesión abierta en `work_sessions`. Si el escaneo se detiene
     * antes de que termine el insert, la sesión se cierra igualmente.
     */
    private fun openWorkSession() {
        if (workSessionId > 0L) return
        sessionStopRequested = false
        val dao = com.example.data.local.AppDatabase
            .getDatabase(applicationContext)
            .workSessionDao()
        sessionScope.launch {
            try {
                val id = dao.insert(
                    com.example.data.model.WorkSession(
                        startAt = System.currentTimeMillis(),
                        endAt = 0L,
                        platform = "",
                        source = "SCREEN_CAPTURE",
                        autoClosed = false
                    )
                )
                if (sessionStopRequested) {
                    dao.closeSession(id, System.currentTimeMillis(), false)
                } else {
                    workSessionId = id
                }
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo abrir la sesión de escaneo: ${e.message}")
            }
        }
    }

    private fun closeWorkSession() {
        sessionStopRequested = true
        val id = workSessionId
        workSessionId = 0L
        if (id <= 0L) return
        val dao = com.example.data.local.AppDatabase
            .getDatabase(applicationContext)
            .workSessionDao()
        sessionScope.launch {
            try {
                dao.closeSession(id, System.currentTimeMillis(), false)
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo cerrar la sesión de escaneo: ${e.message}")
            }
        }
    }

    private fun cleanupOnFailure(message: String) {
        _lastError.value = message
        runCatching {
            com.example.data.local.PreferencesManager.getInstance(applicationContext)
                .setScannerEnabled(false)
        }
        stopCapture()
    }

    private fun releaseMediaResources(fromProjectionStop: Boolean = false) {
        val display = virtualDisplayHandle
        virtualDisplayHandle = null
        runCatching { display?.release() }

        val reader = imageReader
        imageReader = null
        runCatching { reader?.close() }

        val session = projectionSession
        projectionSession = null
        runCatching { session?.close(fromProjectionStop) }
    }

    private fun stopCapture(fromProjectionStop: Boolean = false) {
        ocrJob?.cancel()
        ocrJob = null
        isAnalyzing.set(false)
        closeWorkSession()
        releaseMediaResources(fromProjectionStop = fromProjectionStop)
        _isRunning.value = false
    }

    private fun stopSelfSafely() {
        if (isInForeground) {
            runCatching {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            }
            isInForeground = false
        }
        stopSelf()
    }

    override fun onDestroy() {
        stopCapture()
        if (isInForeground) {
            runCatching {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            }
            isInForeground = false
        }
        if (recognizerLazy.isInitialized()) {
            try {
                recognizer.close()
            } catch (_: Exception) {}
        }
        serviceJob.cancel()
        _isRunning.value = false
        super.onDestroy()
    }

    companion object {
        private const val TAG = "ScreenCaptureService"
        const val CHANNEL_ID = "screen_capture_channel"
        const val NOTIFICATION_ID = 2026
        const val ACTION_STOP = "com.example.action.STOP_CAPTURE"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _lastError = MutableStateFlow<String?>(null)
        val lastError: StateFlow<String?> = _lastError.asStateFlow()

        fun start(context: Context, resultCode: Int, data: Intent): Boolean {
            val intent = Intent(context, ScreenCaptureService::class.java).apply {
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }
            return try {
                ContextCompat.startForegroundService(context, intent)
                _lastError.value = null
                true
            } catch (e: Exception) {
                val msg = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && e is ForegroundServiceStartNotAllowedException) {
                    Log.w(TAG, "Android 14+ bloqueó inicio del lector de pantalla: ${e.message}")
                    "Android restringió el inicio de la captura de pantalla. Intentá nuevamente con la app abierta."
                } else if (e is SecurityException) {
                    Log.w(TAG, "SecurityException al iniciar lector de pantalla: ${e.message}")
                    "Falta permiso válido para capturar la pantalla."
                } else {
                    Log.w(TAG, "Error al iniciar lector de pantalla: ${e.message}")
                    "No se pudo iniciar el lector de pantalla."
                }
                _isRunning.value = false
                _lastError.value = msg
                false
            }
        }

        fun stop(context: Context) {
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, ScreenCaptureService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching {
                if (_isRunning.value) {
                    appCtx.startService(intent)
                } else {
                    appCtx.stopService(intent)
                }
            }.onFailure {
                runCatching { appCtx.stopService(intent) }
                _isRunning.value = false
            }
        }
    }
}
