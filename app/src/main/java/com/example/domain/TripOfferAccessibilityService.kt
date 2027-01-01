package com.example.domain

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.graphics.Path
import android.graphics.Rect
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.hub.detector.OfferPresenceObservation
import com.example.hub.detector.SourceSignalState
import com.example.hub.detector.SourceOfferVisibility
import com.example.hub.detector.SourceOfferVisibilityClassifier
import com.example.hub.detector.SourceWindowEvidence
import com.example.hub.detector.OfferRejectionDetector
import com.example.hub.detector.RejectionClick
import com.example.hub.detector.RejectionDecision
import com.example.hub.detector.hubPlatformForPackage
import com.example.hub.diagnostics.AccessibilityHealthMonitor
import com.example.hub.diagnostics.HubTrace
import com.example.hub.diagnostics.Stage0Diagnostics
import com.example.hub.model.HubPlatform
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.regex.Pattern
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class TripOfferAccessibilityService : AccessibilityService() {

    private data class AccessibilityExtraction(
        val text: String,
        val packageName: String,
        val sourceSignalId: String?,
        val snapshotId: String,
        val treeComplete: Boolean,
        val visibility: SourceOfferVisibility
    )

    private val sourceSnapshotCounter = AtomicLong(0L)
    private val activeSourceSignalsByPlatform = ConcurrentHashMap<HubPlatform, MutableSet<String>>()


    private var serviceJob = SupervisorJob()
    private var serviceScope = CoroutineScope(serviceJob + Dispatchers.Default)

    /**
     * Evita únicamente despachos concurrentes de la misma captura. La deduplicación
     * temporal/funcional definitiva pertenece a CaptureDispatcher/HubEngine; esta
     * capa no debe bloquear para siempre una oferta que reaparezca legítimamente.
     */
    private val inFlightOfferScreenKeys = LinkedHashSet<String>()

    @Synchronized
    private fun claimOfferScreenKey(key: String): Boolean =
        inFlightOfferScreenKeys.add(key)

    @Synchronized
    private fun releaseOfferScreenKey(key: String) {
        inFlightOfferScreenKeys.remove(key)
    }

    private var lastScanTraceMs = 0L
    private var lastSnapshotEnqueuedAtMs = 0L
    private val accessibilityScanMutex = Mutex()

    private val watcherHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var isOfferWatcherRunning = false
    private val rejectionDetector = OfferRejectionDetector()

    /**
     * Vigila el ciclo de vida de cada señal activa aunque el HUB se cierre o
     * el detector de rechazo de Uber se detenga. UNKNOWN jamás libera señales.
     */
    private val centralPresenceWatcher = object : Runnable {
        override fun run() {
            try {
                val activeSnapshot = activeSourceSignalsByPlatform.entries
                    .flatMap { entry -> entry.value.toList().map { entry.key to it } }
                if (activeSnapshot.isEmpty()) return

                val currentWindows = try { windows } catch (_: Throwable) { null }
                activeSnapshot.forEach { (platform, signalId) ->
                    val sourcePackage = signalId.substringAfter("pkg=", "").substringBefore("|")
                    val expectedWindowId = signalId.substringAfter("|window=", "").substringBefore("|")
                    val expectedAnchor = signalId.substringAfter("|window=" + expectedWindowId + "|", "")
                    var sourceWindowRecovered = false
                    var treeComplete = true
                    var signalNodeFound = false
                    // Si el árbol reordena nodos, el path puede cambiar aunque
                    // siga existiendo el mismo componente fuente. Una coincidencia
                    // de viewId+class sin path no prueba presencia exacta, pero sí
                    // impide declarar ausencia: en ese caso enviamos UNKNOWN.
                    var stableAnchorCandidateFound = false
                    val screenText = StringBuilder()

                    if (currentWindows != null && sourcePackage.isNotBlank() && expectedWindowId.isNotBlank()) {
                        for (window in currentWindows) {
                            if (window.id.toString() != expectedWindowId) continue
                            val root = try { window.root } catch (_: Throwable) { null } ?: continue
                            try {
                                val pkg = root.packageName?.toString()?.lowercase(Locale.ROOT).orEmpty()
                                if (pkg != sourcePackage) continue
                                sourceWindowRecovered = true

                                fun walk(node: AccessibilityNodeInfo?, depth: Int, path: MutableList<Int>): Boolean {
                                    if (node == null || depth > 40) return false
                                    return try {
                                        val nodePkg = node.packageName?.toString()?.lowercase(Locale.ROOT).orEmpty()
                                        if (nodePkg.isNotBlank() && nodePkg != sourcePackage) return false
                                        val ownText = node.text?.toString()?.trim().orEmpty()
                                        val ownDescription = node.contentDescription?.toString()?.trim().orEmpty()
                                        if (ownText.isNotBlank()) screenText.append(ownText).append(' ')
                                        if (ownDescription.isNotBlank()) screenText.append(ownDescription).append(' ')

                                        val candidateText = sequenceOf(ownText, ownDescription)
                                            .firstOrNull {
                                                it.length > 1 && !isOurAppText(it) &&
                                                    (isRelevantOfferText(it) || AppFilterGuard.hasAuthenticDriverOfferBrand(it, sourcePackage))
                                            }.orEmpty()
                                        if (candidateText.isNotBlank()) {
                                            val viewId = try { node.viewIdResourceName.orEmpty() } catch (_: Throwable) { "" }
                                            val className = node.className?.toString().orEmpty()
                                            val structuralPath = path.takeLast(8).joinToString(".")
                                            val anchor = if (viewId.isNotBlank()) {
                                                "view=" + viewId + "|class=" + className + "|path=" + structuralPath
                                            } else {
                                                "class=" + className + "|path=" + structuralPath
                                            }
                                            val anchorMatch = com.example.hub.detector.SourceAnchorMatcher.match(
                                                expectedAnchor = expectedAnchor,
                                                candidateAnchor = anchor
                                            )
                                            if (anchorMatch.exact) signalNodeFound = true
                                            if (anchorMatch.stable) stableAnchorCandidateFound = true
                                        }

                                        for (index in 0 until node.childCount) {
                                            val child = try { node.getChild(index) } catch (_: Throwable) { null } ?: return false
                                            path.add(index)
                                            val childOk = try { walk(child, depth + 1, path) } finally {
                                                path.removeAt(path.lastIndex)
                                                try { child.recycle() } catch (_: Throwable) {}
                                            }
                                            if (!childOk) return false
                                        }
                                        true
                                    } catch (_: Throwable) { false }
                                }
                                if (!walk(root, 0, mutableListOf())) treeComplete = false
                            } finally {
                                try { root.recycle() } catch (_: Throwable) {}
                            }
                        }
                    } else {
                        treeComplete = false
                    }

                    // Se libera por ausencia del nodo/slot estructural exacto en
                    // la misma ventana y con traversal completo; otra oferta en
                    // otra tarjeta no mantiene viva la instancia anterior.
                    val state = if (
                        sourceWindowRecovered && treeComplete &&
                        !signalNodeFound && !stableAnchorCandidateFound
                    ) {
                        SourceSignalState.ABSENT
                    } else {
                        // Coincidencia estructural parcial o path cambiado:
                        // nunca liberar hasta que la ausencia sea inequívoca.
                        SourceSignalState.UNKNOWN
                    }
                    val snapshotId = "presence-" + android.os.SystemClock.uptimeMillis() + "-" + sourceSnapshotCounter.incrementAndGet()
                    val decision = com.example.hub.engine.HubEngine.getInstance(applicationContext)
                        .observeSourcePresence(
                            com.example.hub.detector.AgentObservation.SourcePresenceObserved(
                                platform = platform,
                                sourceSignalId = signalId,
                                snapshotId = snapshotId,
                                state = state,
                                treeComplete = sourceWindowRecovered && treeComplete
                            )
                        )
                    if (decision == com.example.hub.detector.CentralOfferDecision.RELEASED_AFTER_CONFIRMED_ABSENCE) {
                        activeSourceSignalsByPlatform[platform]?.remove(signalId)
                        if (activeSourceSignalsByPlatform[platform]?.isEmpty() == true) {
                            activeSourceSignalsByPlatform.remove(platform)
                        }
                    }
                }
            } catch (error: Throwable) {
                HubTrace.mark("CENTRAL_PRESENCE_WATCHER_ERROR", null, "error" to (error.message ?: error.javaClass.simpleName))
            } finally {
                watcherHandler.postDelayed(this, 750L)
            }
        }
    }

    private val uberOfferWatcher = object : Runnable {
        override fun run() {
            // La presencia de la señal fuente se vigila independientemente
            // de que el conductor haya cerrado el HUB. Cerrar nuestra UI no
            // significa que Uber haya retirado la oferta.
            try {
                val captureTs = System.currentTimeMillis()
                val captureUptimeMs = android.os.SystemClock.uptimeMillis()
                // Leer ventanas interactivas de la app conductora, no solo
                // rootInActiveWindow: el overlay propio puede tener el foco y
                // ocultar la ventana fuente aunque Uber siga mostrando la oferta.
                val sourceWindows = try { windows } catch (_: Throwable) { null }
                if (sourceWindows == null) {
                    HubTrace.mark(
                        "WATCHER_VISIBILITY_UNKNOWN",
                        rejectionDetector.activeRef(HubPlatform.UBER),
                        "reason" to "interactive windows unavailable"
                    )
                    watcherHandler.postDelayed(this, 500L)
                    return
                }

                val combinedText = StringBuilder()
                var sourceWindowRecovered = false
                var treeComplete = true
                var sourceWindowCount = 0

                fun collectText(node: AccessibilityNodeInfo?, depth: Int, output: StringBuilder): Boolean {
                    if (node == null || depth > 40) return false
                    return try {
                        node.text?.let { output.append(it).append(' ') }
                        node.contentDescription?.let { output.append(it).append(' ') }
                        val childCount = node.childCount
                        for (i in 0 until childCount) {
                            val child = try { node.getChild(i) } catch (_: Throwable) { null }
                                ?: return false
                            val childComplete = try {
                                collectText(child, depth + 1, output)
                            } finally {
                                try { child.recycle() } catch (_: Throwable) {}
                            }
                            if (!childComplete) return false
                        }
                        true
                    } catch (_: Throwable) {
                        false
                    }
                }

                for (window in sourceWindows) {
                    val root = try { window.root } catch (_: Throwable) { null } ?: continue
                    try {
                        val rootPkg = root.packageName?.toString()?.lowercase(Locale.ROOT) ?: ""
                        if (!rootPkg.contains("uber") || !isDriverPackage(rootPkg)) continue
                        sourceWindowRecovered = true
                        sourceWindowCount++
                        if (!collectText(root, 0, combinedText)) treeComplete = false
                    } finally {
                        try { root.recycle() } catch (_: Throwable) {}
                    }
                }

                if (!sourceWindowRecovered || !treeComplete) {
                    HubTrace.mark(
                        "WATCHER_VISIBILITY_UNKNOWN",
                        rejectionDetector.activeRef(HubPlatform.UBER),
                        "sourceWindowRecovered" to sourceWindowRecovered,
                        "treeComplete" to treeComplete,
                        "sourceWindowCount" to sourceWindowCount
                    )
                    watcherHandler.postDelayed(this, 500L)
                    return
                }

                val screenText = combinedText.toString().trim()
                if (screenText.length >= 15) {
                    val isEarningsScreen = AppFilterGuard.isEarningsOrWalletScreen(screenText)
                    val hasOffer = !isEarningsScreen && AppFilterGuard.hasAuthenticDriverOfferBrand(
                        screenText,
                        "com.ubercab.driver"
                    )
                    val inProgress = !isEarningsScreen && com.example.hub.detector.CaptureDispatcher
                        .detectInProgressScreen(
                            sourcePackage = "com.ubercab.driver",
                            screenText = screenText,
                            signalTimestamp = captureTs,
                            signalUptimeMs = captureUptimeMs
                        ) != null
                    // No inferir ausencia por la mera falta de palabras de oferta.
                    // Solo una pantalla explícita de saldo/ganancias o viaje en curso
                    // puede alimentar el detector como señal negativa completa.
                    val explicitNonOfferScreen = isEarningsScreen || inProgress
                    if (!hasOffer && !explicitNonOfferScreen) {
                        HubTrace.mark(
                            "WATCHER_VISIBILITY_UNKNOWN",
                            rejectionDetector.activeRef(HubPlatform.UBER),
                            "chars" to screenText.length,
                            "treeComplete" to treeComplete,
                            "sourceWindowCount" to sourceWindowCount
                        )
                        watcherHandler.postDelayed(this, 500L)
                        return
                    }
                    val decision = rejectionDetector.onPresence(
                        OfferPresenceObservation(
                            platform = HubPlatform.UBER,
                            visible = hasOffer,
                            now = System.currentTimeMillis(),
                            inProgressSignal = inProgress
                        )
                    )
                    val decisionLabel = when (decision) {
                        is RejectionDecision.Rejected -> "REJECTED"
                        is RejectionDecision.Ignored -> "IGNORED:${decision.reason}"
                        RejectionDecision.None -> "NONE"
                    }
                    HubTrace.mark(
                        "WATCHER_TICK",
                        rejectionDetector.activeRef(HubPlatform.UBER),
                        "len" to screenText.length,
                        "visible" to hasOffer,
                        "inProgress" to inProgress,
                        "sourceWindowCount" to sourceWindowCount,
                        "decision" to decisionLabel
                    )
                    if (decision is RejectionDecision.Rejected) {
                        Log.i(
                            TAG,
                            "UBER_WATCHER: rechazo confirmado (${decision.evidence}). Cerrando oferta."
                        )
                        try {
                            com.example.hub.engine.HubEngine.getInstance(applicationContext)
                                .processObservation(
                                    com.example.hub.detector.AgentObservation.OfferClosed(
                                        platform = HubPlatform.UBER,
                                        reason = decision.evidence,
                                        offerRef = decision.offerRef
                                    )
                                )
                        } catch (_: Exception) {}
                        LiveOfferAssistant.dismissFloatingOverlay(resetCooldown = false)
                        isOfferWatcherRunning = false
                        return
                    }
                }
            } catch (_: Exception) {}
            watcherHandler.postDelayed(this, 500L)
        }
    }

    internal fun startUberOfferWatcherIfNeeded(offerRef: String? = null) {
        if (offerRef != null) {
            rejectionDetector.onOfferShown(HubPlatform.UBER, offerRef)
        }
        if (isOfferWatcherRunning) return
        isOfferWatcherRunning = true
        HubTrace.mark(
            "WATCHER_START",
            offerRef,
            "overlay" to LiveOfferAssistant.isOverlayShowing()
        )
        watcherHandler.removeCallbacks(uberOfferWatcher)
        watcherHandler.postDelayed(uberOfferWatcher, 500L)
    }

    internal fun onOfferDismissedFromHub(offerRef: String? = null) {
        // El cierre/rechazo desde nuestro HUB solo afecta la presentación.
        // Se conserva el watcher y la identidad de la señal hasta recibir
        // evidencia fiable de que la app conductora la retiró.
        HubTrace.mark(
            "SOURCE_PRESENCE_KEEP_AFTER_HUB_DISMISS",
            offerRef ?: rejectionDetector.activeRef(HubPlatform.UBER),
            "watcherRunning" to isOfferWatcherRunning,
            "overlayVisible" to LiveOfferAssistant.isOverlayShowing()
        )
    }

    internal fun onOfferAcceptedFromHub(platformName: String, offerRef: String? = null) {
        watcherHandler.removeCallbacks(uberOfferWatcher)
        isOfferWatcherRunning = false
        val platform = HubPlatform.fromString(platformName)
        rejectionDetector.onAccepted(platform, offerRef = offerRef)
        if (offerRef != null && platform != null && rejectionDetector.activeRef(platform) == offerRef) {
            rejectionDetector.reset(platform)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        HubTrace.init(applicationContext)
        AccessibilityHealthMonitor.init(applicationContext)
        AccessibilityHealthMonitor.onServiceConnected()
        Stage0Diagnostics.onServiceConnected(this)
        watcherHandler.removeCallbacks(centralPresenceWatcher)
        watcherHandler.postDelayed(centralPresenceWatcher, 750L)
        HubTrace.mark(
            "SERVICE_CONNECTED",
            null,
            "overlay" to LiveOfferAssistant.isOverlayShowing()
        )
        try {
            if (serviceJob.isCancelled) {
                serviceJob = SupervisorJob()
                serviceScope = CoroutineScope(serviceJob + Dispatchers.Default)
            }
            val info = this.serviceInfo ?: AccessibilityServiceInfo()
            info.eventTypes = AccessibilityEvent.TYPES_ALL_MASK
            info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            info.notificationTimeout = 50
            info.flags = info.flags or
                    AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                    AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                    AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
            this.serviceInfo = info
            serviceScope.launch {
                runCatching {
                    com.example.hub.engine.HubEngine.getInstance(applicationContext)
                        .activeSourceSignalIds()
                }.getOrDefault(emptyMap()).forEach { (platform, signalIds) ->
                    val active = activeSourceSignalsByPlatform.computeIfAbsent(platform) {
                        ConcurrentHashMap.newKeySet<String>()
                    }
                    active.addAll(signalIds)
                }
            }
            Log.i(TAG, "TripOfferAccessibilityService Connected & Configured")
        } catch (e: Exception) {
            Log.e(TAG, "Error configuring service info: ${e.message}")
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        try {
            val eventUptimeMs = event.eventTime
            val eventCapturedAtMs = resolveEventCaptureTimestamp(eventUptimeMs)
            val eventPkg = event.packageName?.toString()?.lowercase(Locale.ROOT) ?: ""
            val myPkg = applicationContext.packageName.lowercase(Locale.ROOT)

            // Supervisión de salud: cuenta cualquier evento antes de los filtros
            // funcionales. No altera ninguna decisión de aceptar/rechazar.
            AccessibilityHealthMonitor.onAccessibilityEvent(eventPkg, event.eventType)

            // Solo actualizar currentForegroundPackage si es un paquete real de app (ignorar systemui, teclado o nuestra propia app)
            if (eventPkg.isNotBlank() &&
                !eventPkg.contains("systemui") &&
                !eventPkg.contains("inputmethod") &&
                !eventPkg.contains("keyboard") &&
                eventPkg != myPkg &&
                !eventPkg.contains("com.marketai.conductorespro")
            ) {
                currentForegroundPackage = eventPkg
            }

            // 1. FAST EXCLUSION OF BLOCKED PACKAGES (solo cerrar el HUD si el usuario cambió realmente a una app bloqueada y salió de Uber/DiDi/Cabify)
            if (AppFilterGuard.isBlockedPackage(eventPkg) || eventPkg == myPkg || eventPkg.contains("com.aistudio.calculadoraconductor") || eventPkg.contains("com.marketai.conductorespro")) {
                if (AppFilterGuard.isBlockedPackage(eventPkg) &&
                    event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                    !eventPkg.contains("miui") &&
                    !eventPkg.contains("xiaomi") &&
                    !eventPkg.contains("systemui") &&
                    eventPkg != "android" &&
                    !isDriverPackage(currentForegroundPackage)
                ) {
                    LiveOfferAssistant.dismissFloatingOverlay()
                }
                return
            }

            // 2. CHECK IF USER DISABLED SCANNER OR SUBSCRIPTION EXPIRED
            val prefs = com.example.data.local.PreferencesManager.getInstance(applicationContext)
            val currentConfig = prefs.getConfig()
            if (!prefs.getScannerEnabled() || !currentConfig.isSubscriptionValid()) {
                LiveOfferAssistant.dismissFloatingOverlay()
                return
            }

            // Diagnóstico de volumen: una línea cada 400 ms por app de conductor
            // para ver si los eventos llegan tarde o si el árbol tarda en poblarse.
            if (isDriverPackage(eventPkg) &&
                (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
                    event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
            ) {
                val scanNow = System.currentTimeMillis()
                if (scanNow - lastScanTraceMs >= 400L) {
                    lastScanTraceMs = scanNow
                    HubTrace.mark(
                        "A11Y_SCAN",
                        null,
                        "pkg" to eventPkg,
                        "type" to event.eventType,
                        "eventAgeMs" to (android.os.SystemClock.uptimeMillis() - event.eventTime),
                        "eventChars" to (event.text?.joinToString(" ")?.length ?: 0)
                    )
                }
            }

            // 3.5 FAST CLICK DETECTION:
            // Detecta clic en la cruz (X), Rechazar o Aceptar aunque el nodo tenga poco texto o el texto esté en un hijo.
            val isClickEvent = event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED
            val overlayShowing = LiveOfferAssistant.isOverlayShowing()
            if (isClickEvent) {
                val hubEngine = com.example.hub.engine.HubEngine.getInstance(applicationContext)
                val currentOffer = hubEngine.currentOffer.value

                // Diagnóstico: registrar el clic SIEMPRE que venga de una app de
                // conductor, aunque el HUD ya no esté visible. Esto permite saber
                // si la X llega y si el problema es la puerta `overlayShowing`.
                if (isDriverPackage(eventPkg)) {
                    Stage0Diagnostics.onRawClick(this, event, currentOffer?.id)
                    val rawText = event.text?.joinToString(" ")?.take(120).orEmpty()
                    val rawDesc = event.contentDescription?.toString()?.take(120).orEmpty()
                    val source = try { event.source } catch (_: Exception) { null }
                    val rawResId = source?.viewIdResourceName?.take(120).orEmpty()
                    val rawClass = source?.className?.toString()?.take(120).orEmpty()
                    HubTrace.mark(
                        "CLICK_RAW",
                        currentOffer?.id,
                        "pkg" to eventPkg,
                        "class" to rawClass.ifBlank { "<blank>" },
                        "text" to rawText.ifBlank { "<blank>" },
                        "desc" to rawDesc.ifBlank { "<blank>" },
                        "resId" to rawResId.ifBlank { "<blank>" },
                        "overlay" to overlayShowing,
                        "engineOffer" to (currentOffer?.id ?: "null"),
                        "detectorRef" to (rejectionDetector.activeRef() ?: "null"),
                        "detectorPlatform" to (rejectionDetector.activePlatform()?.name ?: "null"),
                        "eventAgeMs" to (android.os.SystemClock.uptimeMillis() - event.eventTime)
                    )
                }

                if (overlayShowing) {
                    var clickedText = event.text?.joinToString(" ")?.lowercase(Locale.ROOT)?.trim() ?: ""
                    val clickedDesc = event.contentDescription?.toString()?.lowercase(Locale.ROOT)?.trim() ?: ""
                    val clickedResId = try { event.source?.viewIdResourceName?.lowercase(Locale.ROOT) ?: "" } catch (_: Exception) { "" }
                    val clickedClass = try { event.source?.className?.toString() ?: "" } catch (_: Exception) { "" }
                    Log.d(TAG, "CLICK_DEBUG pkg=$eventPkg class=$clickedClass text='$clickedText' desc='$clickedDesc' resId='$clickedResId'")

                    if (clickedText.isBlank() && event.source != null) {
                        try {
                            val src = event.source!!
                            val sb = StringBuilder()
                            src.text?.let { sb.append(it).append(" ") }
                            for (i in 0 until src.childCount) {
                                src.getChild(i)?.let { child ->
                                    child.text?.let { sb.append(it).append(" ") }
                                    child.contentDescription?.let { sb.append(it).append(" ") }
                                }
                            }
                            clickedText = sb.toString().lowercase(Locale.ROOT).trim()
                        } catch (_: Exception) {}
                    }

                    val clickPlatform = hubPlatformForPackage(eventPkg) ?: currentOffer?.platform
                    val visibleOfferRef = clickPlatform?.let { platform ->
                        rejectionDetector.activeRef(platform)
                            ?: currentOffer?.takeIf { it.platform == platform }?.id
                    }
                    val acceptObs = com.example.hub.detector.CaptureDispatcher.detectAcceptanceClick(
                        sourcePackage = eventPkg,
                        clickedText = clickedText,
                        clickedDescription = clickedDesc,
                        offerRef = visibleOfferRef
                    )
                    if (acceptObs != null) {
                        val platformName = acceptObs.platform.displayName
                        rejectionDetector.onAccepted(acceptObs.platform, offerRef = acceptObs.offerRef)
                        Log.i(TAG, "Aceptación detectada en $platformName (${acceptObs.evidence}). Coordinando via HubEngine.")
                        // processObservation es el único dueño de la transición.
                        // No volver a aceptar por plataforma: eso duplicaba el intento
                        // y podía seleccionar una oferta distinta de la visible.
                        try {
                            hubEngine.processObservation(acceptObs)
                        } catch (e: Exception) {
                            HubTrace.mark(
                                "ACCEPT_CLICK_ERROR",
                                acceptObs.offerRef,
                                "platform" to platformName,
                                "error" to (e.message ?: e.javaClass.simpleName)
                            )
                        }
                        HubTrace.mark(
                            "ACCEPT_CLICK",
                            acceptObs.offerRef ?: currentOffer?.id,
                            "platform" to platformName,
                            "engineTrip" to "room_confirmation_pending",
                            "engineOfferAfter" to (hubEngine.currentOffer.value?.id ?: "null"),
                            "engineActiveTrip" to (hubEngine.activeTrip.value?.id ?: "null"),
                            "text" to clickedText.take(100),
                            "desc" to clickedDesc.take(100)
                        )
                        LiveOfferAssistant.dismissFloatingOverlay(resetCooldown = false)
                        SoundChimeHelper.playProfitChime()
                        return
                    }

                    // 3.5.1 RECHAZO X: la decisión se delega al detector común, que
                    // identifica la oferta, ignora clics repetidos y protege viajes
                    // aceptados/finalizados.
                    val rejectDecision = rejectionDetector.onRejectionClick(
                        click = RejectionClick(
                            packageName = eventPkg,
                            text = clickedText,
                            contentDescription = clickedDesc,
                            viewIdResourceName = clickedResId,
                            className = clickedClass
                        ),
                        platform = clickPlatform,
                        fallbackOfferRef = currentOffer?.id
                    )

                    when (rejectDecision) {
                        is RejectionDecision.Rejected -> {
                            Log.i(
                                TAG,
                                "Rechazo X confirmado en ${rejectDecision.platform} " +
                                    "ref=${rejectDecision.offerRef} (${rejectDecision.evidence}). Cerrando oferta."
                            )
                            val rejected = try {
                                hubEngine.processObservation(
                                    com.example.hub.detector.AgentObservation.OfferClosed(
                                        platform = rejectDecision.platform,
                                        reason = rejectDecision.evidence,
                                        offerRef = rejectDecision.offerRef
                                    )
                                )
                                true
                            } catch (_: Exception) {
                                false
                            }
                            HubTrace.mark(
                                "REJECT_CONFIRMED",
                                rejectDecision.offerRef,
                                "platform" to rejectDecision.platform.name,
                                "evidence" to rejectDecision.evidence,
                                "engineResult" to rejected,
                                "engineOfferAfter" to (hubEngine.currentOffer.value?.id ?: "null")
                            )
                            LiveOfferAssistant.dismissFloatingOverlay(resetCooldown = false)
                            return
                        }
                        is RejectionDecision.Ignored -> {
                            HubTrace.mark(
                                "REJECT_IGNORED",
                                currentOffer?.id,
                                "reason" to rejectDecision.reason,
                                "detectorRef" to (rejectionDetector.activeRef() ?: "null"),
                                "clickText" to clickedText.take(80),
                                "clickDesc" to clickedDesc.take(80),
                                "clickResId" to clickedResId.take(80)
                            )
                            if (rejectDecision.reason == "sin oferta activa") {
                                LiveOfferAssistant.dismissFloatingOverlay(resetCooldown = false)
                                return
                            }
                        }
                        RejectionDecision.None -> {
                            HubTrace.mark(
                                "REJECT_NONE",
                                currentOffer?.id,
                                "clickText" to clickedText.take(80),
                                "clickDesc" to clickedDesc.take(80),
                                "clickResId" to clickedResId.take(80),
                                "detectorRef" to (rejectionDetector.activeRef() ?: "null")
                            )
                        }
                    }
                }
            }

            // 3.6 FAST FINISH TRIP DETECTION BY CLICK (aislado por plataforma activa real en HubEngine/Room)
            val hubEngine = com.example.hub.engine.HubEngine.getInstance(applicationContext)
            val activeTrips = hubEngine.activeTrips.value
            if (activeTrips.isNotEmpty() && event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
                var finishText = event.text?.joinToString(" ")?.lowercase(Locale.ROOT)?.trim() ?: ""
                val finishDesc = event.contentDescription?.toString()?.lowercase(Locale.ROOT)?.trim() ?: ""
                if (finishText.isBlank() && event.source != null) {
                    try {
                        val src = event.source!!
                        val sb = StringBuilder()
                        src.text?.let { sb.append(it).append(" ") }
                        for (i in 0 until src.childCount) {
                            src.getChild(i)?.let { child ->
                                child.text?.let { sb.append(it).append(" ") }
                            }
                        }
                        finishText = sb.toString().lowercase(Locale.ROOT).trim()
                    } catch (_: Exception) {}
                }
                val finishObs = com.example.hub.detector.CaptureDispatcher.detectFinishClick(
                    sourcePackage = eventPkg,
                    clickedText = finishText,
                    clickedDescription = finishDesc
                )
                val matchingActiveTrips = activeTrips.filter { it.platform == finishObs?.platform }
                val identifiedFinishObs = finishObs?.takeIf { matchingActiveTrips.size == 1 }?.copy(
                    offerRef = matchingActiveTrips.single().offerId
                )
                if (identifiedFinishObs != null) {
                    Log.i(TAG, "Clic de finalización detectado en ${identifiedFinishObs.platform} (${identifiedFinishObs.evidence}).")
                    rejectionDetector.onFinished(identifiedFinishObs.platform)
                    HubTrace.mark(
                        "FINISH_CLICK",
                        identifiedFinishObs.offerRef,
                        "pkg" to eventPkg,
                        "platform" to identifiedFinishObs.platform.name,
                        "tripId" to (identifiedFinishObs.tripId ?: 0L),
                        "text" to finishText.take(100)
                    )
                    hubEngine.processObservation(identifiedFinishObs)
                    SoundChimeHelper.playProfitChime()
                    return
                }
            }

            // La lectura de árboles de accesibilidad puede ser costosa. Copiamos el
            // evento dentro del callback y movemos recorrido/clasificación a IO/Default;
            // nunca retenemos el objeto efímero original del sistema.
            val enqueueNow = android.os.SystemClock.uptimeMillis()
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
                enqueueNow - lastSnapshotEnqueuedAtMs < 90L
            ) return
            lastSnapshotEnqueuedAtMs = enqueueNow
            val eventSnapshot = AccessibilityEvent.obtain(event)
            serviceScope.launch {
                try {
                    accessibilityScanMutex.withLock {
                        processDriverAccessibilitySnapshot(
                        event = eventSnapshot,
                        myPackageName = myPkg,
                        eventPackage = eventPkg,
                        config = currentConfig,
                        eventUptimeMs = eventUptimeMs,
                        eventCapturedAtMs = eventCapturedAtMs
                        )
                    }
                } catch (error: Throwable) {
                    Log.e(TAG, "Error procesando snapshot de accesibilidad: ${error.message}", error)
                    HubTrace.mark("A11Y_SNAPSHOT_ERROR", null, "error" to (error.message ?: error.javaClass.simpleName))
                } finally {
                    try { eventSnapshot.recycle() } catch (_: Throwable) {}
                }
            }
            return
        } catch (e: Throwable) {
            Log.e(TAG, "Safe catch in onAccessibilityEvent: ${e.message}")
        }
    }

    fun isTripCompletedScreen(text: String): Boolean =
        com.example.hub.detector.CaptureDispatcher.detectCompletionScreen("screen_capture_ocr", text) != null

    /**
     * Primary extractor:
     * Traverses active driver windows without re-walking already visited window trees
     * and suppresses composite parent contentDescriptions when children already provide text.
     */
    @Volatile
    private var lastOfferPresenceCheckMs: Long = 0L

    private fun isDriverOfferStillVisible(driverPkg: String): Boolean? {
        return try {
            val allWindows = windows ?: return null
            var foundDriverWindow = false
            val sb = StringBuilder()
            for (win in allWindows) {
                val root = win.root ?: continue
                val pkg = root.packageName?.toString()?.lowercase(Locale.ROOT) ?: ""
                if (pkg == driverPkg) {
                    foundDriverWindow = true
                    collectAllTextFromNode(root, sb)
                }
            }
            if (!foundDriverWindow) return null
            val fullText = sb.toString().trim()
            fullText.length >= 8 && AppFilterGuard.hasAuthenticDriverOfferBrand(fullText, driverPkg)
        } catch (_: Exception) {
            null
        }
    }

    private fun collectAllTextFromNode(node: AccessibilityNodeInfo?, sb: StringBuilder, depth: Int = 0) {
        if (node == null || depth > 15) return
        node.text?.let { if (it.isNotBlank()) sb.append(it).append(" ") }
        node.contentDescription?.let { if (it.isNotBlank()) sb.append(it).append(" ") }
        for (i in 0 until node.childCount) {
            collectAllTextFromNode(node.getChild(i), sb, depth + 1)
        }
    }

    /** Procesa una copia independiente del evento fuera del callback del sistema. */
    private fun processDriverAccessibilitySnapshot(
        event: AccessibilityEvent,
        myPackageName: String,
        eventPackage: String,
        config: com.example.data.model.DriverConfig,
        eventUptimeMs: Long,
        eventCapturedAtMs: Long
    ) {
        try {
        val hubEngine = com.example.hub.engine.HubEngine.getInstance(applicationContext)
        val activeTrips = hubEngine.activeTrips.value
        // 4. Extract text strictly from supported driver windows and nodes
        val extractionStartedAt = System.nanoTime()
        val extraction = extractTargetedOfferText(event, myPackageName, eventPackage)
        val extractedText = extraction.text
        val detectedPkg = extraction.packageName
        val extractionMs = (System.nanoTime() - extractionStartedAt) / 1_000_000L

        val effectivePkg = if (isDriverPackage(eventPackage)) {
            eventPackage
        } else if (detectedPkg.isNotBlank() && isDriverPackage(detectedPkg)) {
            detectedPkg
        } else {
            eventPackage
        }
        if (!com.example.hub.detector.CaptureDispatcher.isSupportedDriverPackage(effectivePkg)) {
            // Si la fuente no pudo identificarse (System UI, ventana perdida, etc.),
            // toda señal previamente activa recibe UNKNOWN: nunca se libera por ello.
            if (extraction.visibility == SourceOfferVisibility.UNKNOWN) {
                activeSourceSignalsByPlatform.forEach { (platform, signalIds) ->
                    signalIds.toList().forEach { signalId ->
                        val decision = hubEngine.observeSourcePresence(
                            com.example.hub.detector.AgentObservation.SourcePresenceObserved(
                                platform = platform,
                                sourceSignalId = signalId,
                                snapshotId = extraction.snapshotId,
                                state = SourceSignalState.UNKNOWN,
                                treeComplete = false
                            )
                        )
                        if (decision == com.example.hub.detector.CentralOfferDecision.RELEASED_AFTER_CONFIRMED_ABSENCE) {
                            activeSourceSignalsByPlatform[platform]?.remove(signalId)
                            if (activeSourceSignalsByPlatform[platform]?.isEmpty() == true) {
                                activeSourceSignalsByPlatform.remove(platform)
                            }
                        }
                    }
                }
            }
            return
        }

        val sourcePlatform = com.example.hub.detector.CaptureDispatcher.platformForPackage(effectivePkg)
            ?: return
        if (extraction.visibility != SourceOfferVisibility.VISIBLE) {
            val activeSignalIds = activeSourceSignalsByPlatform[sourcePlatform]?.toList().orEmpty()
            val sourceState = if (
                extraction.visibility == SourceOfferVisibility.ABSENT && extraction.treeComplete
            ) SourceSignalState.ABSENT else SourceSignalState.UNKNOWN
            activeSignalIds.forEach { activeSignalId ->
                val decision = hubEngine.observeSourcePresence(
                    com.example.hub.detector.AgentObservation.SourcePresenceObserved(
                        platform = sourcePlatform,
                        sourceSignalId = activeSignalId,
                        snapshotId = extraction.snapshotId,
                        state = sourceState,
                        treeComplete = extraction.treeComplete
                    )
                )
                if (decision == com.example.hub.detector.CentralOfferDecision.RELEASED_AFTER_CONFIRMED_ABSENCE) {
                    activeSourceSignalsByPlatform[sourcePlatform]?.remove(activeSignalId)
                    if (activeSourceSignalsByPlatform[sourcePlatform]?.isEmpty() == true) {
                        activeSourceSignalsByPlatform.remove(sourcePlatform)
                    }
                }
            }
            HubTrace.mark(
                "CENTRAL_SOURCE_SNAPSHOT",
                activeSignalIds.joinToString(",").take(120),
                "platform" to sourcePlatform.name,
                "visibility" to extraction.visibility.name,
                "treeComplete" to extraction.treeComplete,
                "snapshot" to extraction.snapshotId
            )
        }

        val sourceSignalId = extraction.sourceSignalId
        if (extraction.visibility == SourceOfferVisibility.VISIBLE &&
            (sourceSignalId.isNullOrBlank() || !extraction.treeComplete)
        ) {
            HubTrace.mark(
                "CENTRAL_SOURCE_IDENTITY_UNAVAILABLE",
                null,
                "platform" to sourcePlatform.name,
                "snapshot" to extraction.snapshotId,
                "treeComplete" to extraction.treeComplete
            )
            return
        }

        // Árbol parcial: no se usa para admisión ni para señales de ciclo de viaje.
        if (!extraction.treeComplete || extractedText.length < 8) {
            return
        }

        HubTrace.mark(
            "A11Y_EXTRACT",
            null,
            "pkg" to effectivePkg,
            "chars" to extractedText.length,
            "hash" to extractedText.hashCode(),
            "ms" to extractionMs,
            "eventAgeMs" to (android.os.SystemClock.uptimeMillis() - event.eventTime)
        )

        // Los resúmenes de ganancias/saldo nunca son ofertas ni señales de
        // aceptación/finalización, incluso si el mapa conserva textos km/min.
        if (AppFilterGuard.isEarningsOrWalletScreen(extractedText)) {
            HubTrace.mark(
                "A11Y_EARNINGS_SCREEN_IGNORED",
                null,
                "pkg" to effectivePkg,
                "chars" to extractedText.length
            )
            return
        }

        // 4.1 Auto-detect end of trip strictly for platforms with an active trip in Room
        val activePlatforms = activeTrips.map { it.platform }.toSet()
        if (config.autoDetectTripEnd && activePlatforms.isNotEmpty()) {
            val completionObs = com.example.hub.detector.CaptureDispatcher.detectCompletionScreen(
                sourcePackage = effectivePkg,
                screenText = extractedText
            )
            // Una oferta encadenada ACTIVO de la misma plataforma no debe volver
            // ambigua la finalización del viaje que sí está EN_CURSO.
            // Solo el único EN_CURSO puede recibir esta señal; ACTIVO queda en espera.
            val matchingInProgressTrip = completionObs?.let { observation ->
                com.example.hub.engine.TripLifecycle.singleInProgressTripForPlatform(
                    hubEngine.activeTripRecords.value,
                    observation.platform.displayName
                )
            }
            val identifiedCompletionObs = completionObs?.takeIf { matchingInProgressTrip != null }?.copy(
                tripId = matchingInProgressTrip?.id,
                offerRef = matchingInProgressTrip?.let { it.hubOfferId.ifBlank { it.offerId } }
            )
            if (identifiedCompletionObs != null) {
                Log.i(TAG, "Fin de viaje detectado automáticamente en ${identifiedCompletionObs.platform} (${identifiedCompletionObs.evidence}).")
                rejectionDetector.onFinished(identifiedCompletionObs.platform)
                HubTrace.mark(
                    "FINISH_SCREEN",
                    identifiedCompletionObs.offerRef,
                    "pkg" to effectivePkg,
                    "platform" to identifiedCompletionObs.platform.name,
                    "tripId" to (identifiedCompletionObs.tripId ?: 0L),
                    "chars" to extractedText.length
                )
                hubEngine.processObservation(identifiedCompletionObs)
                SoundChimeHelper.playProfitChime()
                return
            }
        }

        // 4.2 Native acceptance / in-progress screen detection for pending offers or queued ACTIVO trips
        val pendingPlatforms = hubEngine.pendingOffers.value.map { it.platform }.toSet()
        val enCursoPlatforms = activeTrips
            .filter { it.state == com.example.hub.model.OfferState.EN_CURSO }
            .map { it.platform }
            .toSet()
        val assignedPlatforms = activeTrips
            .filter { it.state == com.example.hub.model.OfferState.ACTIVO }
            .map { it.platform }
            .toSet()
        if ((pendingPlatforms.isNotEmpty() || assignedPlatforms.isNotEmpty()) && eventCapturedAtMs > 0L) {
            val inProgressObs = com.example.hub.detector.CaptureDispatcher.detectInProgressScreen(
                sourcePackage = effectivePkg,
                screenText = extractedText,
                signalTimestamp = eventCapturedAtMs,
                signalUptimeMs = eventUptimeMs
            )
            if (inProgressObs != null && inProgressObs.platform !in enCursoPlatforms) {
                if (inProgressObs.platform in assignedPlatforms) {
                    val platformName = inProgressObs.platform.displayName
                    Log.i(TAG, "Viaje ASIGNADO pasó a EN_CURSO pasivamente en $platformName (${inProgressObs.evidence}).")
                    val assignedForPlatform = activeTrips.filter {
                        it.platform == inProgressObs.platform && it.state == com.example.hub.model.OfferState.ACTIVO
                    }
                    val identifiedStart = inProgressObs.copy(
                        offerRef = assignedForPlatform.singleOrNull()?.offerId
                    )
                    serviceScope.launch {
                        hubEngine.markFirstAssignedTripInProgress(
                            platform = identifiedStart.platform,
                            evidence = identifiedStart.evidence,
                            signalTimestamp = eventCapturedAtMs,
                            signalUptimeMs = eventUptimeMs,
                            offerRef = identifiedStart.offerRef
                        )
                    }
                    SoundChimeHelper.playProfitChime()
                    return
                } else if (inProgressObs.platform in pendingPlatforms &&
                    inProgressObs.platform !in activePlatforms
                ) {
                    val platformName = inProgressObs.platform.displayName
                    Log.i(TAG, "Viaje en curso detectado nativamente en $platformName (${inProgressObs.evidence}).")
                    Stage0Diagnostics.onHeuristicSignal(
                        this,
                        "ACCEPT_SCREEN",
                        effectivePkg,
                        extractedText,
                        hubEngine.currentOffer.value?.id
                    )
                    val identifiedAcceptance = inProgressObs.copy(
                        offerRef = rejectionDetector.activeRef(inProgressObs.platform)
                            ?: hubEngine.pendingOffers.value
                                .filter { it.platform == inProgressObs.platform }
                                .singleOrNull()?.id
                    )
                    rejectionDetector.onAccepted(inProgressObs.platform, offerRef = identifiedAcceptance.offerRef)
                    HubTrace.mark(
                        "ACCEPT_SCREEN",
                        identifiedAcceptance.offerRef,
                        "platform" to platformName,
                        "pkg" to effectivePkg,
                        "chars" to extractedText.length
                    )
                    hubEngine.processObservation(identifiedAcceptance)
                    // No descartar aquí la oferta visible por posición de cola: entre la
                    // detección y este callback puede haber llegado otra oferta de la misma
                    // plataforma. HubEngine retira la oferta aceptada por offerRef al
                    // confirmar su transición en Room; el HUD del viaje EN_CURSO queda intacto.
                    watcherHandler.post {
                        SoundChimeHelper.playProfitChime()
                    }
                    return
                }
            }
        }

        // Las pantallas completas sin oferta ya alimentaron la liberación/UNKNOWN
        // y todavía pudieron confirmar aceptación o avance del viaje. No se despachan.
        if (extraction.visibility != SourceOfferVisibility.VISIBLE) return

        // 5. STRICT AUTHENTIC OFFER FILTER: Must contain an authentic incoming offer alert
        if (!AppFilterGuard.hasAuthenticDriverOfferBrand(extractedText, effectivePkg)) {
            return
        }

        // Register Accessibility signal presence before parsing. Even if the
        // parser cannot extract every field, OCR must not take over a signal
        // already detected by the primary detector.
        if (!sourceSignalId.isNullOrBlank()) {
            hubEngine.observeSourcePresence(
                com.example.hub.detector.AgentObservation.SourcePresenceObserved(
                    platform = sourcePlatform,
                    sourceSignalId = sourceSignalId,
                    snapshotId = extraction.snapshotId,
                    state = SourceSignalState.VISIBLE,
                    treeComplete = extraction.treeComplete,
                    captureMethod = com.example.hub.model.CaptureMethod.ACCESSIBILITY
                )
            )
            activeSourceSignalsByPlatform.computeIfAbsent(sourcePlatform) {
                ConcurrentHashMap.newKeySet<String>()
            }.add(sourceSignalId)
        }

        val textHash = com.example.hub.detector.OfferTextNormalizer.stableScreenHash(extractedText)

        val now = System.currentTimeMillis()
        val screenKey = "$effectivePkg:$textHash"

        // Solo bloqueamos la misma captura mientras su despacho anterior sigue
        // ejecutándose. Las repeticiones posteriores quedan a cargo del throttle
        // común de PlatformAgents y de la identidad funcional del HubEngine.
        if (!claimOfferScreenKey(screenKey)) {
            HubTrace.mark("A11Y_DUPLICATE_SCREEN_SUPPRESSED", null, "pkg" to effectivePkg, "hash" to textHash)
            return
        }

        // Process text asynchronously via CaptureDispatcher -> HubEngine
        serviceScope.launch {
            try {
                val dispatchStartedAt = System.nanoTime()
                HubTrace.mark(
                    "A11Y_DISPATCH",
                    null,
                    "pkg" to effectivePkg,
                    "chars" to extractedText.length,
                    "hash" to textHash
                )
                val obs = com.example.hub.detector.CaptureDispatcher.dispatch(
                    rawText = extractedText,
                    sourcePackage = effectivePkg,
                    captureMethod = com.example.hub.model.CaptureMethod.ACCESSIBILITY,
                    sourceSignalId = sourceSignalId,
                    sourceSnapshotId = extraction.snapshotId,
                    sourceTreeComplete = extraction.treeComplete
                )
                if (obs != null) {
                    val engine = com.example.hub.engine.HubEngine.getInstance(applicationContext)
                    val shown = engine.processObservation(obs)
                    // Even when OCR admitted the offer first, the Central evaluator
                    // may correlate this Accessibility observation to that instance.
                    // Track this detector ID as an alias so its own watcher can later
                    // confirm ABSENT and release the canonical signal.
                    if (!sourceSignalId.isNullOrBlank() &&
                        (shown != null || engine.hasActiveAccessibilityOffer(sourcePlatform))
                    ) {
                        activeSourceSignalsByPlatform.computeIfAbsent(sourcePlatform) {
                            ConcurrentHashMap.newKeySet<String>()
                        }.add(sourceSignalId)
                    }
                    HubTrace.mark(
                        "A11Y_DISPATCH_DONE",
                        shown?.id,
                        "ms" to (System.nanoTime() - dispatchStartedAt) / 1_000_000L,
                        "engineOffer" to (shown?.id ?: "null"),
                        "obs" to obs::class.simpleName
                    )
                    if (shown != null) {
                        // Vincula el rechazo con esta oferta concreta.
                        rejectionDetector.onOfferShown(shown.platform, shown.id)
                        if (effectivePkg.contains("uber", ignoreCase = true)) {
                            startUberOfferWatcherIfNeeded(shown.id)
                        }
                    }
                } else {
                    releaseOfferScreenKey(screenKey)
                    HubTrace.mark(
                        "A11Y_DISPATCH_DONE",
                        null,
                        "ms" to (System.nanoTime() - dispatchStartedAt) / 1_000_000L,
                        "obs" to "null"
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error in CaptureDispatcher/HubEngine: ${e.message}")
                HubTrace.mark("A11Y_DISPATCH_ERROR", null, "error" to e.message)
            } finally {
                releaseOfferScreenKey(screenKey)
            }
        }
        } catch (error: Throwable) {
            Log.e(TAG, "Error en procesamiento diferido de accesibilidad: ${error.message}", error)
            HubTrace.mark("A11Y_DEFERRED_PROCESS_ERROR", null, "error" to (error.message ?: error.javaClass.simpleName))
        }
    }

    /**
     * Captura una sola ventana de la app conductora y conserva procedencia,
     * identidad estructural y calidad del recorrido. No combina ventanas ni
     * convierte una lectura parcial en ausencia.
     */
    private fun extractTargetedOfferText(
        event: AccessibilityEvent,
        myPackageName: String,
        fallbackPkg: String
    ): AccessibilityExtraction {
        val snapshotId = "a11y-${android.os.SystemClock.uptimeMillis()}-${sourceSnapshotCounter.incrementAndGet()}"
        val targetPkg = fallbackPkg.lowercase(Locale.ROOT).takeIf { isDriverPackage(it) }.orEmpty()
        val currentWindows = try { windows } catch (_: Throwable) { null }
            ?: return AccessibilityExtraction("", targetPkg, null, snapshotId, false, SourceOfferVisibility.UNKNOWN)

        var unknownCandidate: AccessibilityExtraction? = null
        var absentCandidate: AccessibilityExtraction? = null

        for (window in currentWindows) {
            val root = try { window.root } catch (_: Throwable) { null } ?: continue
            try {
                val observedPkg = try {
                    root.packageName?.toString()?.lowercase(Locale.ROOT).orEmpty()
                } catch (_: Throwable) {
                    ""
                }
                if (observedPkg == myPackageName ||
                    !isDriverPackage(observedPkg) ||
                    (targetPkg.isNotBlank() && observedPkg != targetPkg)
                ) continue

                val lines = LinkedHashSet<String>()
                val normalized = HashSet<String>()
                var anchor = ""

                fun visit(node: AccessibilityNodeInfo?, depth: Int, path: MutableList<Int>): Boolean {
                    if (node == null || depth > 40) return false
                    return try {
                        val nodePkg = node.packageName?.toString()?.lowercase(Locale.ROOT).orEmpty()
                        if (nodePkg.isNotBlank() && nodePkg != observedPkg) return false

                        val ownText = node.text?.toString()?.trim().orEmpty()
                        val ownDescription = node.contentDescription?.toString()?.trim().orEmpty()
                        val candidateText = sequenceOf(ownText, ownDescription)
                            .firstOrNull {
                                it.length > 1 && !isOurAppText(it) &&
                                    (isRelevantOfferText(it) || AppFilterGuard.hasAuthenticDriverOfferBrand(it, observedPkg))
                            }
                            .orEmpty()

                        if (candidateText.isNotBlank()) {
                            addUniqueNormalizedLine(lines, normalized, candidateText)
                            if (anchor.isBlank()) {
                                val bounds = android.graphics.Rect()
                                node.getBoundsInScreen(bounds)
                                val viewId = try { node.viewIdResourceName.orEmpty() } catch (_: Throwable) { "" }
                                val className = node.className?.toString().orEmpty()
                                val structuralPath = path.takeLast(8).joinToString(".")
                                val structuralAnchor = if (viewId.isNotBlank()) {
                                    "view=$viewId|class=$className|path=$structuralPath"
                                } else {
                                    "class=$className|path=$structuralPath"
                                }
                                anchor = structuralAnchor
                            }
                        }

                        val childCount = node.childCount
                        for (index in 0 until childCount) {
                            val child = try { node.getChild(index) } catch (_: Throwable) { null }
                                ?: return false
                            path.add(index)
                            val childComplete = try {
                                visit(child, depth + 1, path)
                            } finally {
                                path.removeAt(path.lastIndex)
                                try { child.recycle() } catch (_: Throwable) {}
                            }
                            if (!childComplete) return false
                        }
                        true
                    } catch (_: Throwable) {
                        false
                    }
                }

                val complete = visit(root, 0, mutableListOf())
                val fullText = lines.joinToString("\n").trim()
                val authenticOffer = fullText.length >= 8 &&
                    !AppFilterGuard.isEarningsOrWalletScreen(fullText) &&
                    AppFilterGuard.hasAuthenticDriverOfferBrand(fullText, observedPkg)
                val explicitNonOffer = hasExplicitNonOfferScreenEvidence(fullText)
                val visibility = SourceOfferVisibilityClassifier.classify(
                    SourceWindowEvidence(
                        expectedPackage = observedPkg,
                        observedPackage = observedPkg,
                        sourceWindowRecovered = true,
                        treeComplete = complete,
                        authenticOfferDetected = authenticOffer,
                        explicitNonOfferScreenDetected = explicitNonOffer,
                        readFailed = !complete
                    )
                )
                val sourceSignalId = if (authenticOffer && anchor.isNotBlank()) {
                    "pkg=$observedPkg|window=${window.id}|$anchor"
                } else null
                val extraction = AccessibilityExtraction(
                    text = fullText,
                    packageName = observedPkg,
                    sourceSignalId = sourceSignalId,
                    snapshotId = snapshotId,
                    treeComplete = complete,
                    visibility = visibility
                )

                if (visibility == SourceOfferVisibility.VISIBLE) return extraction
                if (visibility == SourceOfferVisibility.ABSENT) absentCandidate = extraction
                else if (unknownCandidate == null) unknownCandidate = extraction
            } finally {
                try { root.recycle() } catch (_: Throwable) {}
            }
        }
        return absentCandidate ?: unknownCandidate
            ?: AccessibilityExtraction("", targetPkg.ifBlank { fallbackPkg }, null, snapshotId, false, SourceOfferVisibility.UNKNOWN)
    }

    private fun hasExplicitNonOfferScreenEvidence(text: String): Boolean {
        if (text.isBlank()) return false
        if (AppFilterGuard.isEarningsOrWalletScreen(text)) return true
        val lower = text.lowercase(Locale.ROOT)
        val explicitMarkers = listOf(
            "estás en línea", "estas en linea", "estás conectado", "estas conectado",
            "buscando viajes", "buscando corridas", "buscando solicitudes",
            "no hay solicitudes", "sin solicitudes disponibles",
            "esperando solicitudes", "ganancias de hoy", "saldo disponible",
            "billetera", "viaje en curso", "navegando hacia el pasajero",
            "en camino al punto de recogida", "esperando al pasajero"
        )
        return explicitMarkers.any { lower.contains(it) }
    }

    private fun isDriverPackage(pkg: String): Boolean {
        return AppFilterGuard.isAllowedDriverPackage(pkg)
    }

    private fun addUniqueNormalizedLine(
        lines: LinkedHashSet<String>,
        seenNormalized: HashSet<String>,
        raw: String
    ) {
        val cleaned = raw.trim().replace(Regex("\\s+"), " ")
        if (cleaned.length <= 1) return
        val key = cleaned.lowercase(Locale.ROOT)
        if (seenNormalized.add(key)) {
            lines.add(cleaned)
        }
    }

    private fun collectNodeTexts(
        node: AccessibilityNodeInfo?,
        lines: LinkedHashSet<String>,
        seenNormalized: HashSet<String>,
        depth: Int,
        myPackageName: String
    ) {
        if (node == null || depth > 40) return

        try {
            val nodePkg = node.packageName?.toString()?.lowercase(Locale.ROOT) ?: ""
            if (nodePkg.isNotEmpty()) {
                if (AppFilterGuard.isBlockedPackage(nodePkg) || nodePkg == myPackageName || nodePkg.contains("com.aistudio.calculadoraconductor") || nodePkg.contains("com.marketai.conductorespro")) {
                    return
                }
                if (!AppFilterGuard.isAllowedDriverPackage(nodePkg)) {
                    return
                }
            }

            val viewId = node.viewIdResourceName?.lowercase(Locale.ROOT) ?: ""
            if (isIrrelevantViewId(viewId)) {
                return
            }

            val text = node.text?.toString()?.trim()
            if (!text.isNullOrBlank() && text.length > 1 && !isOurAppText(text) && isRelevantOfferText(text)) {
                addUniqueNormalizedLine(lines, seenNormalized, text)
            }

            val childCount = node.childCount
            val beforeChildrenCount = lines.size
            for (i in 0 until childCount) {
                val child = try { node.getChild(i) } catch (e: Throwable) { null } ?: continue
                try {
                    collectNodeTexts(child, lines, seenNormalized, depth + 1, myPackageName)
                } finally {
                    try { child.recycle() } catch (_: Throwable) {}
                }
            }
            val childrenAddedText = lines.size > beforeChildrenCount

            // Only collect container contentDescription if children did NOT already emit text,
            // preventing Uber's composite summary contentDescriptions from duplicating km/min/fare.
            val desc = node.contentDescription?.toString()?.trim()
            if (!desc.isNullOrBlank() &&
                desc != text &&
                desc.length > 1 &&
                (!childrenAddedText || childCount == 0) &&
                !isOurAppText(desc) &&
                isRelevantOfferText(desc)
            ) {
                addUniqueNormalizedLine(lines, seenNormalized, desc)
            }
        } catch (e: Throwable) {
            // safely ignore
        }
    }

    private fun isOurAppText(str: String): Boolean {
        val lower = str.lowercase(Locale.ROOT)
        return lower.contains("ganancia limpia") ||
                lower.contains("tocar para cerrar") ||
                lower.contains("calculadora conductor") ||
                lower.contains("monto ofrecido") ||
                lower.contains("asistente en vivo") ||
                lower.contains("monitor de actividad") ||
                lower.contains("tarifa neta") ||
                lower.contains("arrastrar burbuja") ||
                lower.contains("burbuja") ||
                lower.contains("impulsa meta") ||
                lower.contains("conductores pro") ||
                lower.contains("maxymo") ||
                lower.contains("mystro") ||
                lower.contains("muver") ||
                lower.contains("rodar app") ||
                lower.contains("driver companion")
    }

    private fun isIrrelevantViewId(viewId: String): Boolean {
        if (viewId.isEmpty()) return false
        val v = viewId.lowercase(Locale.ROOT)
        return v.contains("status_bar") ||
                v.contains("battery") ||
                v.contains("clock") ||
                v.contains("signal") ||
                v.contains("toolbar_balance") ||
                v.contains("wallet_balance") ||
                v.contains("daily_goal") ||
                v.contains("driver_earnings_summary") ||
                v.contains("today_income") ||
                v.contains("tv_today_income") ||
                v.contains("account_balance") ||
                v.contains("acceptance_rate") ||
                v.contains("cancellation_rate") ||
                v.contains("tv_acceptance_rate") ||
                v.contains("tv_driver_score") ||
                v.contains("tv_service_score") ||
                v.contains("reward_points") ||
                v.contains("avatar") ||
                v.contains("profile_photo") ||
                v.contains("maneuver") ||
                v.contains("turn_icon") ||
                v.contains("nav_step") ||
                v.contains("speedometer") ||
                v.contains("speed_limit") ||
                v.contains("traffic_light") ||
                v.contains("semaphore")
    }

    // =========================================================================
    // TEXT CONTENT PATTERN MATCHER & NOISE FILTER
    // =========================================================================

    private fun isPriceText(str: String): Boolean {
        val s = str.trim()
        // Starts or ends with currency or contains typical price format
        return s.startsWith("$") ||
                s.startsWith("R$") ||
                s.startsWith("US$") ||
                s.startsWith("ARS") ||
                s.startsWith("MXN") ||
                s.startsWith("COP") ||
                s.startsWith("CLP") ||
                s.startsWith("PEN") ||
                s.startsWith("UYU") ||
                s.startsWith("BOB") ||
                s.startsWith("S/") ||
                s.startsWith("Gs") ||
                s.startsWith("Bs") ||
                s.startsWith("₡") ||
                s.startsWith("RD$") ||
                s.startsWith("C$") ||
                s.startsWith("CAD") ||
                Regex("(?:\\$|ARS|R\\$|MXN|COP|USD|UYU|CLP|PEN)\\s*[\\d.,]+", RegexOption.IGNORE_CASE).containsMatchIn(s)
    }

    private fun isDistanceOrEtaText(str: String): Boolean {
        val lower = str.lowercase(Locale.ROOT)
        return lower.contains("km") ||
                lower.contains(" mi") ||
                lower.endsWith("mi") ||
                lower.contains("min") ||
                lower.contains("metros") ||
                lower.matches(Regex("^[0-9]+(?:[.,][0-9]+)?\\s*(?:km|mi|min|m)$", RegexOption.IGNORE_CASE))
    }

    private fun isRelevantOfferText(str: String): Boolean {
        if (str.isBlank() || str.length < 2) return false
        val lower = str.lowercase(Locale.ROOT)

        // 1. REJECT our own app's UI elements
        if (lower.contains("ganancia limpia") ||
            lower.contains("tocar para cerrar") ||
            lower.contains("calculadora conductor") ||
            lower.contains("monto ofrecido") ||
            lower.contains("por hora") ||
            lower.contains("por km") ||
            lower.contains("asistente en vivo") ||
            lower.contains("escanear viajes") ||
            lower.contains("monitor de actividad") ||
            lower.contains("tarifa por distancia") ||
            lower.contains("no conviene") ||
            lower.contains("não compensa")
        ) {
            return false
        }

        // 2. REJECT Driver Tiers, Levels, Acceptance / Cancellation Rates & Percentages
        // e.g. "85%", "92% Tasa de aceptación", "88% aceitação", "Tasa de cancelación 2%", "Nivel Oro", "Uber Pro Platino", "350 pts"
        if (isDriverTierOrAcceptanceNoise(lower, str)) {
            return false
        }

        // 3. REJECT System & Device Metrics (Clock, Battery, Standalone percentages)
        if (str.matches(Regex("^[0-2]?[0-9]:[0-5][0-9]$"))) return false // 14:30
        if (str.matches(Regex("^\\d{1,3}%$"))) return false // Standalone percentage e.g. 98%
        if (str.matches(Regex("^(?:★|⭐)?\\s*[0-5](?:[.,]\\d{1,2})?\\s*\\([0-9]+\\)$"))) return false // Rating ★ 4.90 (895)
        if (lower.contains("gps buscando") || lower.contains("conectando") || lower.contains("modo seguro") || lower.contains("batería")) {
            return false
        }

        // 4. REJECT Wallet / Historical summaries
        if (lower.contains("ganancias de hoy") ||
            lower.contains("ganancias de la semana") ||
            lower.contains("meta diaria") ||
            lower.contains("ganhos de hoje") ||
            lower.contains("saldo actual") ||
            lower.contains("billetera") ||
            lower.contains("ver saldo")
        ) {
            return false
        }

        return true
    }

    private fun isDriverTierOrAcceptanceNoise(lower: String, original: String): Boolean {
        // Acceptance / Cancellation / Completion rates
        if (lower.contains("aceptaci") ||
            lower.contains("aceita") ||
            lower.contains("cancelaci") ||
            lower.contains("cancelamento") ||
            lower.contains("completaci") ||
            lower.contains("acceptance rate") ||
            lower.contains("cancellation rate") ||
            lower.contains("tasa de") ||
            lower.contains("taxa de")
        ) {
            return true
        }

        // Driver Tier / Status levels
        if (lower.contains("uber pro") ||
            lower.contains("nivel oro") ||
            lower.contains("nivel plata") ||
            lower.contains("nivel platino") ||
            lower.contains("nivel diamante") ||
            lower.contains("nível ouro") ||
            lower.contains("nível prata") ||
            lower.contains("nível platina") ||
            lower.contains("nível diamante") ||
            lower.contains("tier gold") ||
            lower.contains("tier platinum") ||
            lower.contains("tier diamond") ||
            lower.contains("conductor pro") ||
            lower.contains("motorista pro") ||
            lower.contains("satisfacción") ||
            lower.contains("satisfação") ||
            lower.contains("desempeño") ||
            lower.contains("desempenho")
        ) {
            return true
        }

        // Reward points (e.g. "350 pts", "120 puntos", "80 pontos")
        if (original.matches(Regex("^\\d{1,5}\\s*(?:pts|puntos|pontos|points)$", RegexOption.IGNORE_CASE))) {
            return true
        }

        return false
    }

    override fun onInterrupt() {
        Log.w(TAG, "TripOfferAccessibilityService Interrupted")
        try {
            AccessibilityHealthMonitor.onServiceInterrupted("interrupt")
        } catch (_: Throwable) {}
        try {
            LiveOfferAssistant.dismissFloatingOverlay()
        } catch (e: Exception) {
            Log.e(TAG, "Error in onInterrupt: ${e.message}")
        }
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        watcherHandler.removeCallbacks(centralPresenceWatcher)
        watcherHandler.removeCallbacks(uberOfferWatcher)
        Log.i(TAG, "TripOfferAccessibilityService Unbound")
        try {
            AccessibilityHealthMonitor.onServiceLost("unbind")
        } catch (_: Throwable) {}
        try {
            serviceJob.cancel()
            LiveOfferAssistant.releaseAllResources()
        } catch (e: Exception) {
            Log.e(TAG, "Error in onUnbind: ${e.message}")
        }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        watcherHandler.removeCallbacks(centralPresenceWatcher)
        watcherHandler.removeCallbacks(uberOfferWatcher)
        super.onDestroy()
        Log.i(TAG, "TripOfferAccessibilityService Destroyed")
        try {
            AccessibilityHealthMonitor.onServiceLost("destroy")
        } catch (_: Throwable) {}
        try {
            if (instance == this) {
                instance = null
            }
            serviceJob.cancel()
            LiveOfferAssistant.releaseAllResources()
        } catch (e: Exception) {
            Log.e(TAG, "Error in onDestroy: ${e.message}")
        }
    }

    /**
     * Deshabilitado por política de uso pasivo: nunca automatiza toques ni aceptaciones
     * dentro de apps de terceros (Uber, DiDi, Cabify, InDrive).
     */
    fun clickAcceptButton(): Boolean {
        Log.i(TAG, "clickAcceptButton omitido: modo pasivo sin automatización de toques")
        return false
    }

    private fun performClickOrTap(node: AccessibilityNodeInfo, strategyTag: String = "MATCH_TEXT"): Boolean {
        var targetNode = node
        var usedParent = false
        if (!node.isClickable) {
            var parent = node.parent
            var depth = 0
            while (parent != null && depth < 5) {
                if (parent.isClickable && parent.isEnabled) {
                    targetNode = parent
                    usedParent = true
                    break
                }
                parent = parent.parent
                depth++
            }
        }

        val finalTag = if (usedParent) "MATCH_PARENT_CLICKABLE" else strategyTag
        val rect = Rect()
        targetNode.getBoundsInScreen(rect)
        val gestureTag = "NODE:$finalTag"
        if (rect.width() > 10 && rect.height() > 10) {
            val tapped = dispatchTapGesture(
                rect.centerX().toFloat(),
                rect.centerY().toFloat(),
                gestureTag,
                targetNode
            )
            if (tapped) {
                Log.i(TAG, "1-Tap [$finalTag] ejecutado en (${rect.centerX()}, ${rect.centerY()})")
                return true
            }
        }

        val clickSuccess = try {
            targetNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        } catch (_: Throwable) {
            false
        }
        // Etapa 0: ACTION_CLICK devuelve si la accion fue aceptada por el nodo,
        // no si Uber asigno el viaje. Queda registrado el valor real.
        Stage0Diagnostics.onNodeAction(
            finalTag,
            currentOfferRef(),
            targetNode,
            rect,
            usedParent,
            clickSuccess
        )
        if (clickSuccess) {
            Log.i(TAG, "1-Tap [$finalTag] ejecutado vía ACTION_CLICK")
        }
        return clickSuccess
    }

    private fun dispatchTapGesture(
        x: Float,
        y: Float,
        tag: String = "TAP",
        node: AccessibilityNodeInfo? = null
    ): Boolean {
        val offerRef = currentOfferRef()
        return try {
            val path = Path().apply { moveTo(x, y) }
            val stroke = GestureDescription.StrokeDescription(path, 0L, 60L)
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            val callback = object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    Stage0Diagnostics.onGestureResult(tag, x, y, "completed", offerRef)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    Stage0Diagnostics.onGestureResult(tag, x, y, "cancelled", offerRef)
                }
            }
            val dispatched = dispatchGesture(gesture, callback, null)
            Stage0Diagnostics.onGestureDispatched(tag, x, y, dispatched, offerRef)
            if (node != null) {
                val rect = Rect()
                node.getBoundsInScreen(rect)
                Stage0Diagnostics.onGestureTarget(
                    tag,
                    offerRef,
                    node,
                    rect,
                    dispatched
                )
            }
            dispatched
        } catch (e: Throwable) {
            Log.e(TAG, "dispatchTapGesture error: ${e.message}")
            false
        }
    }

    private fun currentOfferRef(): String? = try {
        com.example.hub.engine.HubEngine.getInstance(applicationContext)
            .currentOffer.value?.id
    } catch (_: Throwable) {
        null
    }

    private fun getTargetAcceptTextsForPackage(pkg: String): List<String> {
        return when (resolvePlatformNameForPackage(pkg)) {
            "UBER" -> listOf("me interesa", "aceptar")
            "INDRIVE" -> listOf("aceptar", "accept")
            "DIDI" -> listOf("aceptar", "accept")
            "CABIFY" -> listOf("aceptar petición", "aceptar peticion", "aceptar reserva", "aceptar", "accept")
            else -> listOf("aceptar", "aceitar", "accept", "me interesa")
        }
    }

    private fun normalizeAcceptText(raw: String): String {
        val nfd = java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFD)
        return nfd.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .lowercase(Locale.ROOT)
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    /**
     * Accion nativa de rechazo disparada por el HUB sobre la oferta activa.
     * Ejecuta la decision de rechazo del detector para la plataforma actual y,
     * si se confirma, cierra el ciclo en el engine (oferta -> RECHAZADA).
     */
    fun performNativeReject(): Boolean {
        val engine = com.example.hub.engine.HubEngine.getInstance(applicationContext)
        val offer = engine.currentOffer.value ?: return false
        val platform = offer.platform
        // Etapa 0: se registra explicitamente que este camino NO busca ni toca
        // la X nativa. La captura previa/post permite comprobar si Uber sigue
        // mostrando la oferta despues de esta llamada.
        HubTrace.mark(
            "S0_REJECT_PATH",
            offer.id,
            "mode" to "internal_only",
            "nativeNodeSearched" to false,
            "hudBounds" to (LiveOfferAssistant.isOverlayShowing())
        )
        val decision = rejectionDetector.onRejectionClick(
            click = RejectionClick(
                packageName = applicationContext.packageName,
                text = "rechazar",
                contentDescription = "rechazar",
                viewIdResourceName = "reject"
            ),
            platform = platform,
            fallbackOfferRef = offer.id
        )
        return when (decision) {
            is RejectionDecision.Rejected -> {
                engine.rejectOffer(decision.offerRef)
                LiveOfferAssistant.dismissFloatingOverlay(resetCooldown = true)
                true
            }
            is RejectionDecision.Ignored -> false
            RejectionDecision.None -> false
        }
    }

    private fun findAndClickAcceptNode(node: AccessibilityNodeInfo?): Boolean {
        if (node == null) return false
        val pkg = try { rootInActiveWindow?.packageName?.toString() ?: currentForegroundPackage } catch (_: Throwable) { currentForegroundPackage }
        val targetTexts = getTargetAcceptTextsForPackage(pkg)

        // Priorizar según el orden de targetTexts para la app activa
        for (target in targetTexts) {
            if (findAndClickByTargetText(node, target)) return true
        }

        // Fallback por coordenadas en la franja inferior si es nodo raíz y no hubo coincidencia en árbol
        if (node.parent == null) {
            val dm = resources.displayMetrics
            val fx = dm.widthPixels * 0.5f
            val fy = dm.heightPixels * 0.87f
            Log.i(TAG, "1-Tap [FALLBACK_COORDS] ejecutado en ($fx, $fy) para pkg=$pkg")
            return dispatchTapGesture(fx, fy, "FALLBACK_087")
        }
        return false
    }

    private fun findAndClickByTargetText(node: AccessibilityNodeInfo?, target: String): Boolean {
        if (node == null) return false
        if (node.isVisibleToUser && node.isEnabled) {
            val text = normalizeAcceptText(node.text?.toString() ?: "")
            val desc = normalizeAcceptText(node.contentDescription?.toString() ?: "")
            val viewId = node.viewIdResourceName?.lowercase(Locale.ROOT) ?: ""

            val matched = text == target || text.contains(target) ||
                    desc == target || desc.contains(target) ||
                    viewId.contains("accept") || viewId.contains("take_trip")

            if (matched && performClickOrTap(node, "MATCH_TEXT")) {
                return true
            }
        }

        for (i in 0 until node.childCount) {
            val child = try { node.getChild(i) } catch (_: Throwable) { null } ?: continue
            val clicked = try {
                findAndClickByTargetText(child, target)
            } finally {
                try { child.recycle() } catch (_: Throwable) {}
            }
            if (clicked) return true
        }
        return false
    }

    companion object {
        private const val TAG = "TripAccessibility"

        @Volatile
        var instance: TripOfferAccessibilityService? = null
            private set

        /**
         * Deshabilitado por política de uso pasivo: nunca automatiza toques ni aceptaciones
         * dentro de apps de terceros.
         */
        fun triggerAcceptOffer(): Boolean = false

        /**
         * Deshabilitado por política de uso pasivo: nunca automatiza rechazos ni cierres
         * dentro de apps de terceros.
         */
        fun triggerNativeReject(): Boolean = false

        fun resolvePlatformNameForPackage(pkg: String): String {
            val lower = pkg.lowercase(Locale.ROOT)
            return when {
                lower.contains("uber") -> "UBER"
                lower.contains("cabify") -> "CABIFY"
                lower.contains("indriver") || lower.contains("indrive") || lower.contains("aremo") -> "INDRIVE"
                lower.contains("didi") || lower.contains("taxis99") || lower.contains("didiglobal") -> "DIDI"
                else -> "AUTO"
            }
        }

        fun resolveEventCaptureTimestamp(
            eventTimeUptimeMs: Long,
            nowUptimeMs: Long = android.os.SystemClock.uptimeMillis(),
            nowWallMs: Long = System.currentTimeMillis()
        ): Long {
            if (eventTimeUptimeMs <= 0L || nowUptimeMs <= 0L || eventTimeUptimeMs > nowUptimeMs) {
                return 0L
            }
            val eventAgeMs = nowUptimeMs - eventTimeUptimeMs
            return (nowWallMs - eventAgeMs).coerceAtLeast(1L)
        }

        fun isTripCompletedScreen(text: String): Boolean =
            com.example.hub.detector.CaptureDispatcher.detectCompletionScreen("screen_capture_ocr", text) != null

        @Volatile
        var currentForegroundPackage: String = ""
            private set

        fun isDriverAppInForeground(): Boolean {
            val pkg = currentForegroundPackage.lowercase(Locale.ROOT)
            if (pkg.isBlank()) return false
            if (AppFilterGuard.isBlockedPackage(pkg)) return false
            return AppFilterGuard.isAllowedDriverPackage(pkg)
        }

        /**
         * Interruptor maestro de accesibilidad. Es independiente de la lista de
         * servicios: puede estar en 0 aunque el componente siga listado.
         */
        fun isAccessibilityMasterEnabled(context: Context?): Boolean {
            if (context == null) return false
            return try {
                Settings.Secure.getInt(
                    context.contentResolver,
                    Settings.Secure.ACCESSIBILITY_ENABLED,
                    0
                ) == 1
            } catch (_: Throwable) {
                false
            }
        }

        /** El componente de esta app figura en ENABLED_ACCESSIBILITY_SERVICES. */
        fun isComponentListed(context: Context?): Boolean {
            if (context == null) return false
            return try {
                val expectedComponentName = ComponentName(context, TripOfferAccessibilityService::class.java)
                val enabledServicesSetting = Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                ) ?: return false

                val colonSplitter = TextUtils.SimpleStringSplitter(':')
                colonSplitter.setString(enabledServicesSetting)

                while (colonSplitter.hasNext()) {
                    val componentNameString = colonSplitter.next()
                    val enabledComponent = ComponentName.unflattenFromString(componentNameString)
                    if (enabledComponent != null && (enabledComponent == expectedComponentName ||
                                componentNameString.contains(TripOfferAccessibilityService::class.java.simpleName))) {
                        return true
                    }
                }
                false
            } catch (_: Throwable) {
                false
            }
        }

        /**
         * Habilitado = interruptor maestro encendido Y componente listado.
         * Esto no garantiza que esté conectado ni recibiendo eventos; para eso
         * está [AccessibilityHealthMonitor].
         */
        fun isServiceEnabled(context: Context): Boolean =
            isAccessibilityMasterEnabled(context) && isComponentListed(context)
    }
}

