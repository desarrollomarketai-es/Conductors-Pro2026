package com.example.domain

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.local.AppDatabase
import com.example.data.local.PreferencesManager
import com.example.data.model.TripRecord
import com.example.data.repository.TripRepository
import com.example.hub.engine.HubEngine
import com.example.hub.engine.TripLifecycle
import com.example.hub.model.OfferState
import com.example.ui.components.UnifiedFloatingHubView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Servicio independiente del HUB flotante unificado.
 *
 * - Único propietario del overlay sobre Uber, DiDi y Cabify.
 * - Observa Room (viajes activos) y `HubEngine.pendingOfferRecords` (cola de ofertas).
 * - Toda transición de viaje u oferta delega en `HubEngine` para mantener a Room
 *   como única fuente de verdad sin escritores paralelos.
 * - Garantiza que una nueva oferta nunca cierre ni reemplace el HUB del viaje activo.
 */
class FloatingHubService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var roomObserverJob: Job? = null
    private var pendingObserverJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        UnifiedFloatingHubController.attachContext(applicationContext)
        observeActiveTripsFromRoom()
        observePendingOffersFromEngine()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundSafely()

        val action = intent?.action
        if (action == ACTION_STOP) {
            UnifiedFloatingHubController.dismissAll(applicationContext)
            stopSelf()
            return START_NOT_STICKY
        }

        serviceScope.launch {
            val repo = TripRepository.getInstance(AppDatabase.getDatabase(applicationContext))
            val allTrips = runCatching { repo.getAllTripsList() }.getOrDefault(emptyList())
            val activeTrips = TripLifecycle.activeTrips(allTrips)
            UnifiedFloatingHubController.updateActiveTrips(applicationContext, activeTrips)
        }
        return START_STICKY
    }

    private fun observeActiveTripsFromRoom() {
        roomObserverJob?.cancel()
        roomObserverJob = serviceScope.launch {
            val dao = AppDatabase.getDatabase(applicationContext).tripDao()
            dao.getAllTrips().collectLatest { trips ->
                val activeTrips = TripLifecycle.activeTrips(trips)
                UnifiedFloatingHubController.updateActiveTrips(applicationContext, activeTrips)
                TripLocationTrackingService.syncFromHub(applicationContext, activeTrips)
            }
        }
    }

    private fun observePendingOffersFromEngine() {
        pendingObserverJob?.cancel()
        pendingObserverJob = serviceScope.launch {
            HubEngine.getInstance(applicationContext).pendingOfferRecords.collectLatest { records ->
                UnifiedFloatingHubController.syncPendingOfferRecords(applicationContext, records)
            }
        }
    }

    private fun startForegroundSafely() {
        val notification = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo promover a foreground service: ${e.message}")
        }
    }

    private fun createNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "HUB Flotante de Viajes",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Control flotante del viaje activo sobre Uber, DiDi y Cabify"
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_TARGET_TAB, MainActivity.TAB_TRIPS)
        }
        val pendingOpen = PendingIntent.getActivity(
            this,
            204,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Conductores Pro · HUB activo")
            .setContentText("Sincronizado con Uber, DiDi y Cabify")
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(pendingOpen)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    override fun onDestroy() {
        roomObserverJob?.cancel()
        pendingObserverJob?.cancel()
        serviceScope.cancel()
        UnifiedFloatingHubController.detachIfNeeded()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "FloatingHubService"
        private const val CHANNEL_ID = "floating_hub_channel"
        private const val NOTIFICATION_ID = 8891
        private const val ACTION_SYNC = "com.example.action.HUB_SYNC"
        private const val ACTION_STOP = "com.example.action.HUB_STOP"

        fun ensureStarted(context: Context) {
            val appCtx = context.applicationContext
            UnifiedFloatingHubController.attachContext(appCtx)
            if (!Settings.canDrawOverlays(appCtx)) return
            val intent = Intent(appCtx, FloatingHubService::class.java).apply {
                action = ACTION_SYNC
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    appCtx.startForegroundService(intent)
                } else {
                    appCtx.startService(intent)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Inicio FGS diferido desde segundo plano, usando overlay activo: ${e.message}")
                UnifiedFloatingHubController.refreshFromDatabase(appCtx)
            }
        }

        fun dismissOffer(context: Context, resetCooldown: Boolean = false) {
            UnifiedFloatingHubController.attachContext(context.applicationContext)
            UnifiedFloatingHubController.dismissOffer(resetCooldown)
        }

        fun dismissIfMatching(context: Context, trip: TripRecord) {
            UnifiedFloatingHubController.attachContext(context.applicationContext)
            UnifiedFloatingHubController.dismissIfMatching(trip)
        }

        fun showActiveTrip(context: Context, trip: TripRecord) {
            ensureStarted(context)
            UnifiedFloatingHubController.onExternalActiveTripHint(context, trip)
        }

        fun dismissActiveTrip(context: Context) {
            UnifiedFloatingHubController.refreshFromDatabase(context.applicationContext)
        }

        fun releaseAll(context: Context) {
            UnifiedFloatingHubController.dismissAll(context.applicationContext)
            runCatching {
                context.applicationContext.stopService(Intent(context.applicationContext, FloatingHubService::class.java))
            }
        }
    }
}

/**
 * Política pura de capacidad: solo cuentan ofertas reales y se expulsa la real
 * más antigua. Las vistas previas nunca ocupan ni provocan expulsión del cupo.
 */
internal object HubOfferQueuePolicy {
    fun evictionIndex(isTestPreview: List<Boolean>, maxRealOffers: Int): Int {
        require(maxRealOffers > 0)
        val realCount = isTestPreview.count { !it }
        if (realCount < maxRealOffers) return -1
        return isTestPreview.indexOfFirst { !it }
    }
}

/**
 * Controlador único de la ventana flotante del HUB.
 *
 * - Administra múltiples viajes activos y múltiples ofertas pendientes en cola sin
 *   sobrescribir ni interrumpir el viaje en curso seleccionado.
 * - Mantiene supresión estricta para ofertas rechazadas/expiradas.
 * - Delega todas las transiciones persistentes a `HubEngine`.
 */
object UnifiedFloatingHubController {
    private const val TAG = "UnifiedFloatingHub"
    private const val MAX_PENDING_REAL_OFFERS = 3
    private const val SUPPRESSION_PREFS = "hub_offer_suppression"
    private const val SUPPRESSION_KEYS = "suppressed_offer_instance_ids"
    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private data class QueuedOffer(
        val trip: TripRecord,
        var remainingSec: Int,
        val isTestPreview: Boolean
    )

    data class HubSnapshot(
        val activeTrips: List<TripRecord>,
        val selectedActiveTrip: TripRecord?,
        val currentOffer: TripRecord?,
        val pendingOffersCount: Int,
        val offerCountdownSec: Int
    )

    @Volatile
    private var appContext: Context? = null
    private var windowManager: WindowManager? = null
    private var hubView: UnifiedFloatingHubView? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    private var activeTrips: List<TripRecord> = emptyList()
    private var selectedActiveTripId: Long = 0L
    private val pendingOffersQueue = mutableListOf<QueuedOffer>()
    private var selectedOfferIdx: Int = 0

    private val suppressedOfferIds = LinkedHashMap<String, Long>()
    private var suppressionLoaded = false

    private fun loadSuppressedOfferIds(context: Context) {
        if (suppressionLoaded) return
        synchronized(suppressedOfferIds) {
            if (suppressionLoaded) return
            val saved = context.getSharedPreferences(SUPPRESSION_PREFS, Context.MODE_PRIVATE)
                .getStringSet(SUPPRESSION_KEYS, emptySet()).orEmpty()
            saved.forEach { suppressedOfferIds[it] = 0L }
            while (suppressedOfferIds.size > 512) {
                val iterator = suppressedOfferIds.entries.iterator()
                if (iterator.hasNext()) {
                    iterator.next()
                    iterator.remove()
                } else break
            }
            suppressionLoaded = true
        }
    }

    private fun persistSuppressedOfferIds() {
        val context = appContext ?: return
        val snapshot = synchronized(suppressedOfferIds) { suppressedOfferIds.keys.toSet() }
        context.getSharedPreferences(SUPPRESSION_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(SUPPRESSION_KEYS, snapshot)
            .apply()
    }

    private fun currentOfferEntry(): QueuedOffer? {
        if (pendingOffersQueue.isEmpty()) return null
        val safeIdx = selectedOfferIdx.coerceIn(0, pendingOffersQueue.lastIndex)
        selectedOfferIdx = safeIdx
        return pendingOffersQueue[safeIdx]
    }

    fun isShowingOffer(): Boolean = pendingOffersQueue.isNotEmpty()

    fun currentSnapshotForTest(): HubSnapshot {
        val selectedActive = resolveSelectedActiveTrip()
        val cur = currentOfferEntry()
        return HubSnapshot(
            activeTrips = activeTrips.toList(),
            selectedActiveTrip = selectedActive,
            currentOffer = cur?.trip,
            pendingOffersCount = pendingOffersQueue.size,
            offerCountdownSec = cur?.remainingSec ?: 0
        )
    }

    private val countdownRunnable = object : Runnable {
        override fun run() {
            if (pendingOffersQueue.isEmpty()) return

            val expiredEntries = mutableListOf<QueuedOffer>()
            val iterator = pendingOffersQueue.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                entry.remainingSec--
                if (entry.remainingSec <= 0) {
                    iterator.remove()
                    expiredEntries.add(entry)
                }
            }

            if (expiredEntries.isNotEmpty()) {
                expiredEntries.forEach { expired ->
                    if (!expired.isTestPreview) {
                        markSuppressed(expired.trip)
                        LiveOfferAssistant.clearOfferStateOnly(resetCooldown = false)
                        TripOfferAccessibilityService.instance?.onOfferDismissedFromHub(expired.trip.offerId)
                        appContext?.let { ctx ->
                            ioScope.launch {
                                HubEngine.getInstance(ctx).expireOfferFromHub(expired.trip)
                            }
                        }
                    }
                }
                if (selectedOfferIdx >= pendingOffersQueue.size) {
                    selectedOfferIdx = (pendingOffersQueue.size - 1).coerceAtLeast(0)
                }
                renderNow()
            } else {
                currentOfferEntry()?.let { cur ->
                    hubView?.updateCountdown(cur.remainingSec)
                }
            }

            if (pendingOffersQueue.isNotEmpty()) {
                mainHandler.postDelayed(this, 1000L)
            }
        }
    }

    fun attachContext(context: Context) {
        appContext = context.applicationContext
        loadSuppressedOfferIds(context.applicationContext)
    }

    fun refreshFromDatabase(context: Context) {
        val ctx = context.applicationContext
        attachContext(ctx)
        ioScope.launch {
            val repo = TripRepository.getInstance(AppDatabase.getDatabase(ctx))
            val trips = runCatching { repo.getAllTripsList() }.getOrDefault(emptyList())
            val active = TripLifecycle.activeTrips(trips)
            updateActiveTrips(ctx, active)
        }
    }

    fun onExternalActiveTripHint(context: Context, trip: TripRecord) {
        val ctx = context.applicationContext
        attachContext(ctx)
        mainHandler.post {
            if (activeTrips.none { it.id == trip.id }) {
                activeTrips = listOf(trip) + activeTrips
            }
            val currentSelected = resolveSelectedActiveTrip()
            val currentIsEnCurso = currentSelected != null &&
                OfferState.normalize(currentSelected.state, OfferState.ACTIVO) == OfferState.EN_CURSO
            if (currentSelected == null || !currentIsEnCurso) {
                selectedActiveTripId = trip.id
            }
            removeMatchingQueuedOffers(trip)
            if (pendingOffersQueue.isEmpty()) {
                stopOfferTimer()
            }
            renderNow()
        }
        refreshFromDatabase(ctx)
    }

    fun updateActiveTrips(context: Context, trips: List<TripRecord>) {
        val ctx = context.applicationContext
        attachContext(ctx)
        mainHandler.post {
            applyActiveTripsInternal(trips)
            renderNow()
        }
    }

    fun syncPendingOfferRecords(context: Context, records: List<TripRecord>) {
        val ctx = context.applicationContext
        attachContext(ctx)
        mainHandler.post {
            // El collector puede haber encolado varias emisiones antes de que el
            // main thread procese la primera. Leer el StateFlow actual evita aplicar
            // snapshots antiguos que resuciten ofertas ya aceptadas/rechazadas.
            val latestRecords = HubEngine.getInstance(ctx).pendingOfferRecords.value
            val activeKeys = latestRecords.mapNotNull { rec ->
                rec.hubOfferId.ifBlank { rec.offerId }.takeIf { it.isNotBlank() }
            }.toSet()
            var changed = false
            // Actualizar métricas enriquecidas de registros que ya estén en cola
            for (i in pendingOffersQueue.indices) {
                val entry = pendingOffersQueue[i]
                if (entry.isTestPreview) continue
                val ref = entry.trip.hubOfferId.ifBlank { entry.trip.offerId }
                val updated = latestRecords.firstOrNull {
                    (ref.isNotBlank() && (it.hubOfferId == ref || it.offerId == ref)) ||
                        (entry.trip.id > 0L && it.id == entry.trip.id)
                }
                if (updated != null && updated != entry.trip) {
                    pendingOffersQueue[i] = entry.copy(trip = updated)
                    changed = true
                }
            }
            // Reponer en la vista cualquier pendiente restaurada por HubEngine
            // después de un fallo de persistencia. También cubre el arranque si Room
            // publica la cola antes de que llegue el callback de presentación.
            val retrySeconds = runCatching {
                PreferencesManager.getInstance(ctx).getConfig().autoDismissSeconds
            }.getOrDefault(15).coerceIn(5, 60)
            latestRecords.forEach { record ->
                // HubEngine publishes a provisional id=0 record while Room persistence
                // is pending. Never present it: only durable rows may reach the HUD.
                if (record.id <= 0L) return@forEach
                val ref = record.hubOfferId.ifBlank { record.offerId }
                val alreadyQueued = pendingOffersQueue.any { sameOfferOrRow(it.trip, record) }
                val alreadyActive = activeTrips.any { sameOfferOrRow(it, record) }
                if (ref.isNotBlank() && !alreadyQueued && !alreadyActive && !isOfferSuppressed(record)) {
                    showOfferInternal(record, retrySeconds, testPreview = false)
                    changed = true
                }
            }
            // Retirar ofertas no-preview que ya dejaron de estar pendientes en HubEngine
            val removed = pendingOffersQueue.removeAll { entry ->
                if (entry.isTestPreview) false
                else {
                    val ref = entry.trip.hubOfferId.ifBlank { entry.trip.offerId }
                    ref.isNotBlank() && ref !in activeKeys
                }
            }
            if (removed) {
                changed = true
                if (selectedOfferIdx >= pendingOffersQueue.size) {
                    selectedOfferIdx = (pendingOffersQueue.size - 1).coerceAtLeast(0)
                }
                if (pendingOffersQueue.isEmpty()) stopOfferTimer()
            }
            if (changed) {
                renderNow()
            }
        }
    }

    fun showOffer(
        context: Context,
        trip: TripRecord,
        durationSeconds: Int,
        testPreview: Boolean = false
    ) {
        val ctx = context.applicationContext
        attachContext(ctx)
        mainHandler.post {
            showOfferInternal(trip, durationSeconds, testPreview)
            renderNow()
        }
    }

    fun dismissOffer(resetCooldown: Boolean = false) {
        mainHandler.post {
            val cur = currentOfferEntry()
            if (cur != null) {
                if (!cur.isTestPreview) {
                    markSuppressed(cur.trip)
                }
                pendingOffersQueue.removeAt(selectedOfferIdx)
                if (selectedOfferIdx >= pendingOffersQueue.size) {
                    selectedOfferIdx = (pendingOffersQueue.size - 1).coerceAtLeast(0)
                }
            }
            if (pendingOffersQueue.isEmpty()) {
                stopOfferTimer()
            }
            renderNow()
        }
    }

    fun dismissIfMatching(trip: TripRecord) {
        mainHandler.post {
            markSuppressed(trip)
            if (removeMatchingQueuedOffers(trip)) {
                if (pendingOffersQueue.isEmpty()) {
                    stopOfferTimer()
                }
                renderNow()
            }
        }
    }

    fun dismissAll(context: Context) {
        attachContext(context)
        mainHandler.post {
            stopOfferTimer()
            pendingOffersQueue.clear()
            selectedOfferIdx = 0
            activeTrips = emptyList()
            selectedActiveTripId = 0L
            removeWindowView()
        }
    }

    fun detachIfNeeded() {
        mainHandler.post {
            if (activeTrips.isEmpty() && pendingOffersQueue.isEmpty()) {
                removeWindowView()
            }
        }
    }

    internal fun applyStateSynchronouslyForTest(
        context: Context,
        trips: List<TripRecord>,
        incomingOffer: TripRecord? = null,
        offerSeconds: Int = 15
    ): HubSnapshot {
        attachContext(context)
        applyActiveTripsInternal(trips)
        if (incomingOffer != null) {
            // Los tests deben aislarse de supresiones persistentes creadas por otros casos.
            showOfferInternal(incomingOffer, offerSeconds, testPreview = true)
        }
        return currentSnapshotForTest()
    }

    private fun applyActiveTripsInternal(trips: List<TripRecord>) {
        activeTrips = trips
        val currentStillPresent = selectedActiveTripId != 0L && trips.any { it.id == selectedActiveTripId }
        if (!currentStillPresent) {
            val firstEnCurso = trips.firstOrNull {
                OfferState.normalize(it.state, OfferState.ACTIVO) == OfferState.EN_CURSO
            }
            selectedActiveTripId = (firstEnCurso ?: trips.firstOrNull())?.id ?: 0L
        }
        // Si alguna oferta pendiente ya pasó a estar activa en Room, retirarla sin cerrar las demás ofertas ni el viaje
        if (trips.isNotEmpty() && pendingOffersQueue.isNotEmpty()) {
            val removed = pendingOffersQueue.removeAll { entry ->
                !entry.isTestPreview && trips.any { active -> sameOfferOrRow(active, entry.trip) }
            }
            if (removed) {
                if (selectedOfferIdx >= pendingOffersQueue.size) {
                    selectedOfferIdx = (pendingOffersQueue.size - 1).coerceAtLeast(0)
                }
                if (pendingOffersQueue.isEmpty()) {
                    stopOfferTimer()
                }
            }
        }
    }

    private fun showOfferInternal(
        trip: TripRecord,
        durationSeconds: Int,
        testPreview: Boolean
    ) {
        if (!testPreview && isOfferSuppressed(trip)) {
            return
        }
        val ttl = durationSeconds.coerceIn(3, 60)
        val existingIdx = pendingOffersQueue.indexOfFirst { sameOfferOrRow(it.trip, trip) }
        if (existingIdx >= 0) {
            // Una segunda fuente puede volver a solicitar la misma tarjeta mientras
            // ya está visible. No actualizar, no volver a seleccionarla y no reiniciar
            // su ciclo visual: una admisión repetida nunca reabre el HUB.
            Log.d(
                TAG,
                "HUD_DUPLICATE_PRESENTATION_SUPPRESSED offer=${trip.hubOfferId.ifBlank { trip.offerId }} " +
                    "rowId=${trip.id} queueSize=${pendingOffersQueue.size}"
            )
            return
        } else {
            val evictIndex = if (testPreview) -1 else HubOfferQueuePolicy.evictionIndex(
                pendingOffersQueue.map { it.isTestPreview },
                MAX_PENDING_REAL_OFFERS
            )
            if (evictIndex >= 0) {
                val evicted = pendingOffersQueue.removeAt(evictIndex)
                // La expulsión visual debe quedar suprimida mientras Room termina
                // la expiración asíncrona; de lo contrario, una emisión antigua de
                // pendingOfferRecords podría volver a insertar esta misma fila.
                markSuppressed(evicted.trip)
                appContext?.let { ctx ->
                    HubEngine.getInstance(ctx).expireOfferFromHub(evicted.trip)
                }
                if (selectedOfferIdx > evictIndex) selectedOfferIdx--
                else if (selectedOfferIdx == evictIndex) {
                    selectedOfferIdx = selectedOfferIdx.coerceAtMost((pendingOffersQueue.size - 1).coerceAtLeast(0))
                }
                Log.w(TAG, "HUB_QUEUE_CAP_EVICT offer=${evicted.trip.hubOfferId.ifBlank { evicted.trip.offerId }}")
            }
            val wasEmpty = pendingOffersQueue.isEmpty()
            pendingOffersQueue.add(QueuedOffer(trip, ttl, testPreview))
            selectedOfferIdx = pendingOffersQueue.lastIndex
            if (wasEmpty) {
                mainHandler.removeCallbacks(countdownRunnable)
                mainHandler.postDelayed(countdownRunnable, 1000L)
            }
        }
    }

    private fun resolveSelectedActiveTrip(): TripRecord? {
        return activeTrips.firstOrNull { it.id == selectedActiveTripId }
            ?: activeTrips.firstOrNull { OfferState.normalize(it.state, OfferState.ACTIVO) == OfferState.EN_CURSO }
            ?: activeTrips.firstOrNull()
    }

    private fun sameOfferOrRow(a: TripRecord, b: TripRecord): Boolean {
        if (a.id > 0L && b.id > 0L && a.id == b.id) return true
        val aIds = listOf(a.offerId, a.hubOfferId).filter { it.isNotBlank() }
        val bIds = listOf(b.offerId, b.hubOfferId).filter { it.isNotBlank() }
        return aIds.any { it in bIds }
    }

    private fun removeMatchingQueuedOffers(trip: TripRecord): Boolean {
        // Preservar la oferta seleccionada si un callback tardío elimina otra
        // tarjeta. Solo la identidad persistida exacta puede retirar una entrada.
        val selectedBefore = currentOfferEntry()?.trip
        val removed = pendingOffersQueue.removeAll { entry ->
            !entry.isTestPreview && sameOfferOrRow(entry.trip, trip)
        }
        if (removed) {
            val preservedIndex = selectedBefore?.let { selected ->
                pendingOffersQueue.indexOfFirst { sameOfferOrRow(it.trip, selected) }
            } ?: -1
            selectedOfferIdx = if (preservedIndex >= 0) {
                preservedIndex
            } else {
                selectedOfferIdx.coerceIn(0, (pendingOffersQueue.size - 1).coerceAtLeast(0))
            }
        }
        return removed
    }

    private fun stopOfferTimer() {
        mainHandler.removeCallbacks(countdownRunnable)
    }

    // La supresión de presentación se limita al ID de esta instancia admitida.
    // Nunca compara tarifa/ruta: una instancia nueva con los mismos datos debe pasar.

    private fun isOfferSuppressed(trip: TripRecord): Boolean {
        val now = System.currentTimeMillis()
        val keys = buildList {
            addAll(listOf(trip.offerId, trip.hubOfferId).filter { it.isNotBlank() })
            if (trip.id > 0L) add("row:${trip.id}")
        }
        if (keys.any { suppressedOfferIds.containsKey(it) }) {
            keys.forEach { if (suppressedOfferIds.containsKey(it)) suppressedOfferIds[it] = now }
            return true
        }
        return false
    }

    private fun markSuppressed(trip: TripRecord) {
        val now = System.currentTimeMillis()
        listOf(trip.offerId, trip.hubOfferId)
            .filter { it.isNotBlank() }
            .forEach { suppressedOfferIds[it] = now }
        if (trip.id > 0L) {
            suppressedOfferIds["row:${trip.id}"] = now
        }
        while (suppressedOfferIds.size > 512) {
            val iterator = suppressedOfferIds.entries.iterator()
            if (iterator.hasNext()) {
                iterator.next()
                iterator.remove()
            } else break
        }
        persistSuppressedOfferIds()
    }

    private fun renderNow() {
        val ctx = appContext ?: return
        if (!Settings.canDrawOverlays(ctx)) return

        val cur = currentOfferEntry()
        val selectedActive = resolveSelectedActiveTrip()

        if (cur == null && selectedActive == null) {
            removeWindowView()
            return
        }

        val prefs = PreferencesManager.getInstance(ctx)
        val config = prefs.getConfig()
        val minimized = prefs.isHubMinimized()

        val view = ensureViewCreated(ctx, prefs) ?: return
        view.renderState(
            offer = cur?.trip,
            offerSeconds = cur?.remainingSec ?: 0,
            activeTrips = activeTrips,
            selectedTrip = selectedActive,
            config = config,
            minimized = minimized,
            testPreview = cur?.isTestPreview ?: false,
            pendingCount = pendingOffersQueue.size
        )
    }

    private fun ensureViewCreated(ctx: Context, prefs: PreferencesManager): UnifiedFloatingHubView? {
        if (hubView != null) return hubView

        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return null
        windowManager = wm

        val metrics = ctx.resources.displayMetrics
        val savedX = prefs.getHubWindowX()
        val defaultX = ((metrics.widthPixels - (336 * metrics.density).toInt()) / 2).coerceAtLeast(0)
        val initialX = if (savedX == Int.MIN_VALUE) defaultX else savedX.coerceIn(0, (metrics.widthPixels - 80).coerceAtLeast(0))
        val initialY = prefs.getHubWindowY().coerceIn(0, (metrics.heightPixels - 120).coerceAtLeast(0))

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initialX
            y = initialY
        }

        val view = UnifiedFloatingHubView(
            context = ctx,
            onDragDelta = { dx, dy ->
                val p = layoutParams ?: return@UnifiedFloatingHubView
                val m = ctx.resources.displayMetrics
                val maxX = (m.widthPixels - (hubView?.width ?: 120)).coerceAtLeast(0)
                val maxY = (m.heightPixels - (hubView?.height ?: 80)).coerceAtLeast(0)
                p.x = (p.x + dx).coerceIn(0, maxX)
                p.y = (p.y + dy).coerceIn(0, maxY)
                runCatching { windowManager?.updateViewLayout(hubView, p) }
            },
            onDragFinished = {
                layoutParams?.let { p ->
                    prefs.saveHubWindowPosition(p.x, p.y)
                }
            },
            onToggleMinimized = {
                val next = !prefs.isHubMinimized()
                prefs.setHubMinimized(next)
                renderNow()
            },
            onAcceptOffer = { acceptedOffer ->
                // HubEngine reserva la identidad sincrónicamente. No retirar la
                // tarjeta ni limpiar el detector si la oferta ya no admite aceptación.
                val reserved = acceptOfferViaEngine(ctx, acceptedOffer)
                if (reserved) {
                    removeMatchingQueuedOffers(acceptedOffer)
                    if (pendingOffersQueue.isEmpty()) stopOfferTimer()
                    LiveOfferAssistant.clearOfferStateOnly(resetCooldown = false)
                    TripOfferAccessibilityService.instance?.onOfferAcceptedFromHub(
                        acceptedOffer.platform,
                        acceptedOffer.hubOfferId.ifBlank { acceptedOffer.offerId }
                    )
                } else {
                    showToast("La oferta ya no está pendiente; no se modificó el viaje.")
                }
                renderNow()
            },
            onDismissOffer = { dismissedOffer ->
                val wasPreview = currentOfferEntry()?.isTestPreview == true
                if (!wasPreview) {
                    // La supresión definitiva solo se aplica cuando Room confirma
                    // el rechazo en HubEngine. Si falla la escritura, la pendiente
                    // restaurada debe poder reaparecer para un nuevo intento.
                    LiveOfferAssistant.clearOfferStateOnly(resetCooldown = false)
                    TripOfferAccessibilityService.instance?.onOfferDismissedFromHub(
                        dismissedOffer.hubOfferId.ifBlank { dismissedOffer.offerId }
                    )
                    ioScope.launch {
                        HubEngine.getInstance(ctx).rejectOfferFromHub(dismissedOffer)
                    }
                }
                removeMatchingQueuedOffers(dismissedOffer)
                if (pendingOffersQueue.isEmpty()) {
                    pendingOffersQueue.clear()
                    selectedOfferIdx = 0
                    stopOfferTimer()
                }
                renderNow()
            },
            onSelectActiveTrip = { selected ->
                selectedActiveTripId = selected.id
                renderNow()
            },
            onFinalizeTrip = { trip, collectedFare ->
                ioScope.launch {
                    val result = HubEngine.getInstance(ctx).finalizeTripFromHub(trip, collectedFare)
                    when {
                        result.success && result.partial ->
                            showToast("Viaje finalizado, pero no se pudo activar el siguiente. Revisá el HUB.")
                        result.success ->
                            showToast("Viaje finalizado")
                        result.partial ->
                            showToast("El viaje quedó finalizado, pero hubo un error al actualizar el HUB. Revisá el estado.")
                        else ->
                            showToast("No se pudo finalizar el viaje. Sigue pendiente; volvé a intentarlo.")
                    }
                    mainHandler.post { renderNow() }
                }
            },
            onNotAssignedTrip = { trip ->
                ioScope.launch {
                    val result = HubEngine.getInstance(ctx).notAssignedTripFromHub(trip)
                    showToast(if (result.success) "Marcado como no asignado" else "No se pudo registrar como no asignado.")
                    mainHandler.post { renderNow() }
                }
            },
            onCancelTrip = { trip ->
                ioScope.launch {
                    val result = HubEngine.getInstance(ctx).cancelTripFromHub(trip)
                    showToast(if (result.success) "Viaje cancelado" else "No se pudo cancelar el viaje.")
                    mainHandler.post { renderNow() }
                }
            },
            onOpenGps = { trip ->
                val cfg = prefs.getConfig()
                val dest = trip.destination
                    .ifBlank { cfg.activeTripDestination }
                    .ifBlank { trip.origin }
                MultiAppTripManager.openPreferredGps(ctx, dest, cfg.preferredGpsApp)
            },
            onOpenAppTrips = {
                val openIntent = Intent(ctx, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra(MainActivity.EXTRA_TARGET_TAB, MainActivity.TAB_TRIPS)
                }
                runCatching { ctx.startActivity(openIntent) }
            },
            onNextPendingOffer = {
                if (pendingOffersQueue.size > 1) {
                    selectedOfferIdx = (selectedOfferIdx + 1) % pendingOffersQueue.size
                    renderNow()
                }
            },
            onFinishOverlayVisibilityChanged = { visible ->
                val p = layoutParams ?: return@UnifiedFloatingHubView
                val nextFlags = if (visible) {
                    p.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
                } else {
                    p.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                }
                if (p.flags != nextFlags) {
                    p.flags = nextFlags
                    runCatching { windowManager?.updateViewLayout(hubView, p) }
                }
            }
        )

        return try {
            wm.addView(view, params)
            hubView = view
            layoutParams = params
            view
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo agregar UnifiedFloatingHubView: ${e.message}")
            view.destroyView()
            null
        }
    }

    private fun removeWindowView() {
        hubView?.let { v ->
            v.destroyView()
            runCatching { windowManager?.removeViewImmediate(v) }
                .onFailure { runCatching { windowManager?.removeView(v) } }
        }
        hubView = null
        layoutParams = null
    }

    private fun acceptOfferViaEngine(ctx: Context, trip: TripRecord): Boolean {
        val offerRef = trip.hubOfferId.ifBlank { trip.offerId }.takeIf { it.isNotBlank() }
        // Reservar la decisión de aceptación de forma síncrona antes de devolver
        // el callback de UI. Si se difiere a IO, un callback RECHAZAR atrasado de
        // otra ventana duplicada puede ganar la carrera y marcar la misma oferta
        // como rechazada aunque el conductor ya haya pulsado ACEPTAR.
        return HubEngine.getInstance(ctx).acceptOffer(
            offerId = offerRef,
            tripRecord = trip,
            source = TripLifecycle.SOURCE_HUD,
            actor = TripLifecycle.ACTOR_DRIVER,
            isManual = true,
            note = "Aceptada desde HUB flotante (ASIGNADO)"
        ) != null
    }

    private fun showToast(msg: String) {
        val ctx = appContext ?: return
        mainHandler.post {
            Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
        }
    }
}
