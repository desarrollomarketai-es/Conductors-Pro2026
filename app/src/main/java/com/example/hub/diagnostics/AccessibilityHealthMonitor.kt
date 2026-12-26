package com.example.hub.diagnostics

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.example.domain.AppFilterGuard
import com.example.domain.LiveOfferAssistant
import com.example.domain.TripOfferAccessibilityService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * Supervisión de salud del servicio de accesibilidad.
 *
 * Este módulo NO decide ni cambia la aceptación, el rechazo, el OCR, la
 * persistencia de viajes ni las estadísticas. Solo observa y comunica:
 *
 * - si el servicio está habilitado en Ajustes (`ACCESSIBILITY_ENABLED` +
 *   `ENABLED_ACCESSIBILITY_SERVICES`, dos comprobaciones independientes);
 * - si está realmente conectado (instancia viva del servicio);
 * - si están llegando eventos (último evento y contador por paquete/tipo);
 * - si el heartbeat del propio servicio sigue latiendo.
 *
 * Diferencia explícitamente "sin actividad reciente" de "desconectado".
 * La ausencia de eventos NO se interpreta como caída del servicio.
 */
object AccessibilityHealthMonitor {
    private const val TAG = "HUB_HEALTH"
    private const val PREFS_NAME = "a11y_health"

    const val RECENT_EVENT_WINDOW_MS = 90_000L
    const val NO_ACTIVITY_WARN_MS = 120_000L
    const val HEARTBEAT_INTERVAL_MS = 20_000L
    const val HEARTBEAT_TIMEOUT_MS = 60_000L
    const val DRIVER_EXPECTED_WINDOW_MS = 180_000L
    const val WATCHDOG_INTERVAL_MS = 5_000L
    const val STATE_LOG_INTERVAL_MS = 60_000L
    const val EVENT_LOG_THROTTLE_MS = 5_000L

    enum class HealthState {
        DESHABILITADO,
        HABILITADO_NO_CONECTADO,
        DESCONECTADO,
        RECIBIENDO_EVENTOS,
        SIN_ACTIVIDAD_RECIENTE
    }

    enum class HealthAnomaly {
        NONE,
        SETTING_OFF,
        ENABLED_NOT_CONNECTED,
        DISCONNECTED,
        HEARTBEAT_MISSING,
        NO_EVENTS_WHILE_DRIVING
    }

    data class Snapshot(
        val state: HealthState = HealthState.DESHABILITADO,
        val anomaly: HealthAnomaly = HealthAnomaly.SETTING_OFF,
        val masterEnabled: Boolean = false,
        val componentListed: Boolean = false,
        val settingEnabled: Boolean = false,
        val connected: Boolean = false,
        val everConnected: Boolean = false,
        val heartbeatAlive: Boolean = false,
        val lastHeartbeatAgeMs: Long? = null,
        val lastEventAgeMs: Long? = null,
        val lastDriverEventAgeMs: Long? = null,
        val lastPartnerOfferAgeMs: Long? = null,
        val driverExpected: Boolean = false,
        val eventsTotal: Long = 0,
        val driverEvents: Long = 0,
        val partnerOffersTotal: Long = 0,
        val countersByPackage: Map<String, Long> = emptyMap(),
        val countersByPackageAndType: Map<String, Long> = emptyMap(),
        val lastEventByPackage: Map<String, String> = emptyMap(),
        val previousSessionGapMs: Long? = null,
        val checkedAt: Long = System.currentTimeMillis()
    ) {
        val hasRealAnomaly: Boolean
            get() = when (anomaly) {
                HealthAnomaly.ENABLED_NOT_CONNECTED,
                HealthAnomaly.DISCONNECTED,
                HealthAnomaly.HEARTBEAT_MISSING,
                HealthAnomaly.NO_EVENTS_WHILE_DRIVING -> true
                else -> false
            }

        fun stateLabel(): String = when (state) {
            HealthState.DESHABILITADO -> "Desactivado"
            HealthState.HABILITADO_NO_CONECTADO -> "Habilitado, sin conexión"
            HealthState.DESCONECTADO -> "Desconectado"
            HealthState.RECIBIENDO_EVENTOS -> "Recibiendo eventos"
            HealthState.SIN_ACTIVIDAD_RECIENTE -> "Sin actividad reciente"
        }

        fun anomalyMessage(): String? = when (anomaly) {
            HealthAnomaly.NONE -> null
            HealthAnomaly.SETTING_OFF ->
                "El servicio de accesibilidad está desactivado en Ajustes."
            HealthAnomaly.ENABLED_NOT_CONNECTED ->
                "Figura habilitado en Ajustes, pero el servicio no se conectó. Desactivalo y activalo de nuevo."
            HealthAnomaly.DISCONNECTED ->
                "El servicio estaba conectado y se desconectó. Volvé a activarlo en Ajustes."
            HealthAnomaly.HEARTBEAT_MISSING ->
                "El servicio no responde (heartbeat perdido). Desactivalo y activalo de nuevo."
            HealthAnomaly.NO_EVENTS_WHILE_DRIVING ->
                "Se detectaron ofertas, pero no llegan eventos de accesibilidad. La aceptación no se va a poder confirmar."
        }
    }

    /**
     * Reglas puras, sin Android, para poder testearlas en JVM.
     */
    object Rules {
        fun resolveState(
            masterEnabled: Boolean,
            componentListed: Boolean,
            connected: Boolean,
            everConnected: Boolean,
            lastEventAgeMs: Long?
        ): HealthState {
            val settingEnabled = masterEnabled && componentListed
            if (connected) {
                return if (lastEventAgeMs != null && lastEventAgeMs <= RECENT_EVENT_WINDOW_MS) {
                    HealthState.RECIBIENDO_EVENTOS
                } else {
                    HealthState.SIN_ACTIVIDAD_RECIENTE
                }
            }
            if (!settingEnabled) return HealthState.DESHABILITADO
            return if (everConnected) HealthState.DESCONECTADO else HealthState.HABILITADO_NO_CONECTADO
        }

        fun resolveAnomaly(
            masterEnabled: Boolean,
            componentListed: Boolean,
            connected: Boolean,
            everConnected: Boolean,
            heartbeatAlive: Boolean,
            hadHeartbeat: Boolean,
            driverExpected: Boolean,
            lastDriverEventAgeMs: Long?
        ): HealthAnomaly {
            val settingEnabled = masterEnabled && componentListed
            if (connected) {
                if (hadHeartbeat && !heartbeatAlive) return HealthAnomaly.HEARTBEAT_MISSING
                if (driverExpected &&
                    (lastDriverEventAgeMs == null || lastDriverEventAgeMs > NO_ACTIVITY_WARN_MS)
                ) {
                    return HealthAnomaly.NO_EVENTS_WHILE_DRIVING
                }
                return HealthAnomaly.NONE
            }
            return when {
                !settingEnabled -> HealthAnomaly.SETTING_OFF
                everConnected -> HealthAnomaly.DISCONNECTED
                else -> HealthAnomaly.ENABLED_NOT_CONNECTED
            }
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var prefs: SharedPreferences? = null

    @Volatile
    private var serviceConnected = false

    @Volatile
    private var everConnected = false

    @Volatile
    private var connectedAt = 0L

    @Volatile
    private var lastHeartbeatAt = 0L

    @Volatile
    private var lastEventAt = 0L

    @Volatile
    private var lastDriverEventAt = 0L

    @Volatile
    private var lastPartnerOfferAt = 0L

    @Volatile
    private var eventsTotal = 0L

    @Volatile
    private var driverEvents = 0L

    @Volatile
    private var partnerOffersTotal = 0L

    @Volatile
    private var heartbeatMissingLogged = false

    @Volatile
    private var previousSessionGapMs: Long? = null

    @Volatile
    private var lastPublishAt = 0L

    private var lastStateLoggedAt = 0L
    private var lastLoggedState: HealthState? = null
    private var watchdogStarted = false

    private val counters = object : LinkedHashMap<String, Long>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean =
            size > 128
    }

    private val lastEventTypeByPackage = object : LinkedHashMap<String, String>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
            size > 32
    }

    private val lastEventLogByPackage = HashMap<String, Long>()

    private val _snapshot = MutableStateFlow(Snapshot())
    val snapshot: StateFlow<Snapshot> = _snapshot.asStateFlow()

    private val heartbeatRunnable = object : Runnable {
        override fun run() {
            if (!serviceConnected) return
            val now = System.currentTimeMillis()
            lastHeartbeatAt = now
            persistHeartbeat(now)
            HubTrace.mark(
                "S0_ALIVE",
                null,
                "uptimeMs" to (now - connectedAt).coerceAtLeast(0L),
                "events" to eventsTotal,
                "driverEvents" to driverEvents,
                "lastEventAgeMs" to ageOf(lastEventAt, now),
                "lastDriverEventAgeMs" to ageOf(lastDriverEventAt, now),
                "state" to _snapshot.value.state.name
            )
            publish()
            mainHandler.postDelayed(this, HEARTBEAT_INTERVAL_MS)
        }
    }

    private val watchdogRunnable = object : Runnable {
        override fun run() {
            publish()
            mainHandler.postDelayed(this, WATCHDOG_INTERVAL_MS)
        }
    }

    fun init(context: Context) {
        val app = context.applicationContext
        if (appContext == null) {
            appContext = app
            prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            previousSessionGapMs = readPreviousSessionGap()
        }
        if (!watchdogStarted) {
            watchdogStarted = true
            HubTrace.mark(
                "S0_A11Y_STATE",
                null,
                "event" to "monitor_start",
                "previousSessionGapMs" to previousSessionGapMs
            )
            mainHandler.post(watchdogRunnable)
        }
        publish(forceLog = true)
    }

    /** Fuerza una relectura de Ajustes y una publicación inmediata. */
    fun refresh() {
        publish(forceLog = true)
    }

    fun onServiceConnected() {
        val now = System.currentTimeMillis()
        serviceConnected = true
        everConnected = true
        connectedAt = now
        lastHeartbeatAt = now
        heartbeatMissingLogged = false
        persistHeartbeat(now)
        HubTrace.mark(
            "S0_A11Y_STATE",
            null,
            "event" to "connected",
            "masterEnabled" to TripOfferAccessibilityService.isAccessibilityMasterEnabled(appContext),
            "componentListed" to TripOfferAccessibilityService.isComponentListed(appContext)
        )
        mainHandler.removeCallbacks(heartbeatRunnable)
        mainHandler.post(heartbeatRunnable)
        publish(forceLog = true)
    }

    fun onServiceLost(reason: String) {
        val wasConnected = serviceConnected
        val now = System.currentTimeMillis()
        serviceConnected = false
        mainHandler.removeCallbacks(heartbeatRunnable)
        if (!wasConnected) {
            // onUnbind + onDestroy pueden llegar seguidos: no duplicar la pérdida.
            publish(forceLog = true)
            return
        }
        HubTrace.mark(
            "S0_SERVICE_LOST",
            null,
            "reason" to reason,
            "wasConnected" to wasConnected,
            "lastHeartbeatAgeMs" to ageOf(lastHeartbeatAt, now),
            "lastEventAgeMs" to ageOf(lastEventAt, now),
            "events" to eventsTotal,
            "driverEvents" to driverEvents,
            "state" to _snapshot.value.state.name
        )
        publish(forceLog = true)
    }

    /**
     * `onInterrupt` no confirma una desconexión: el servicio puede seguir
     * conectado. Solo se registra como señal de atención.
     */
    fun onServiceInterrupted(reason: String) {
        HubTrace.mark(
            "S0_A11Y_STATE",
            null,
            "event" to "interrupt",
            "reason" to reason,
            "connected" to serviceConnected,
            "lastEventAgeMs" to ageOf(lastEventAt, System.currentTimeMillis())
        )
        publish(forceLog = true)
    }

    fun onAccessibilityEvent(packageName: String, eventType: Int) {
        try {
            val now = System.currentTimeMillis()
            val pkg = packageName.ifBlank { "<unknown>" }.lowercase(Locale.ROOT)
            val typeName = eventTypeName(eventType)

            // Los eventos de nuestra propia app (incluido el HUD) no deben
            // hacer parecer que la accesibilidad de la app de conductor fluye.
            val myPkg = appContext?.packageName?.lowercase(Locale.ROOT)
            if (!myPkg.isNullOrBlank() && pkg.contains(myPkg)) return

            lastEventAt = now
            eventsTotal++

            synchronized(counters) {
                val key = "$pkg|$typeName"
                counters[key] = (counters[key] ?: 0L) + 1L
            }
            synchronized(lastEventTypeByPackage) {
                lastEventTypeByPackage[pkg] = typeName
            }

            val isDriver = AppFilterGuard.isAllowedDriverPackage(pkg)
            if (isDriver) {
                driverEvents++
                lastDriverEventAt = now
            }

            val lastLog = lastEventLogByPackage[pkg] ?: 0L
            if (isDriver && now - lastLog >= EVENT_LOG_THROTTLE_MS) {
                lastEventLogByPackage[pkg] = now
                val countForType = synchronized(counters) { counters["$pkg|$typeName"] ?: 0L }
                HubTrace.mark(
                    "S0_EVENT_RX",
                    null,
                    "pkg" to pkg,
                    "type" to typeName,
                    "count" to countForType,
                    "total" to eventsTotal,
                    "driverEvents" to driverEvents,
                    "lastDriverEventAgeMs" to ageOf(lastDriverEventAt, now)
                )
            }

            if (now - lastPublishAt >= 1_000L) {
                publish()
            }
        } catch (_: Throwable) {
            // La supervisión nunca debe afectar el flujo de eventos.
        }
    }

    /**
     * Se llama cuando el HUD muestra una oferta (OCR o accesibilidad). Sirve
     * para saber que hay una app de conductor activa sin confundirlo con la
     * recepción real de eventos de accesibilidad.
     */
    fun onPartnerOfferDetected(platform: String?) {
        try {
            lastPartnerOfferAt = System.currentTimeMillis()
            partnerOffersTotal++
            if (partnerOffersTotal == 1L) {
                HubTrace.mark(
                    "S0_A11Y_STATE",
                    null,
                    "event" to "partner_offer_observed",
                    "platform" to (platform ?: "unknown")
                )
            }
        } catch (_: Throwable) {
        }
    }

    fun isEnabledInSettings(context: Context): Boolean =
        TripOfferAccessibilityService.isAccessibilityMasterEnabled(context) &&
            TripOfferAccessibilityService.isComponentListed(context)

    private fun publish(forceLog: Boolean = false) {
        try {
            val ctx = appContext ?: return
            val now = System.currentTimeMillis()
            lastPublishAt = now

            val masterEnabled = TripOfferAccessibilityService.isAccessibilityMasterEnabled(ctx)
            val componentListed = TripOfferAccessibilityService.isComponentListed(ctx)
            val settingEnabled = masterEnabled && componentListed
            val connected = serviceConnected && TripOfferAccessibilityService.instance != null
            val heartbeatAlive = connected && lastHeartbeatAt > 0L &&
                (now - lastHeartbeatAt) <= HEARTBEAT_TIMEOUT_MS

            if (connected && lastHeartbeatAt > 0L && !heartbeatAlive && !heartbeatMissingLogged) {
                heartbeatMissingLogged = true
                HubTrace.mark(
                    "S0_SERVICE_LOST",
                    null,
                    "reason" to "heartbeat_missing",
                    "heartbeatAgeMs" to (now - lastHeartbeatAt),
                    "lastEventAgeMs" to ageOf(lastEventAt, now),
                    "events" to eventsTotal
                )
            }
            if (heartbeatAlive) heartbeatMissingLogged = false

            val lastEventAge = ageOf(lastEventAt, now)
            val lastDriverEventAge = ageOf(lastDriverEventAt, now)
            val lastPartnerOfferAge = ageOf(lastPartnerOfferAt, now)
            val driverExpected = (lastPartnerOfferAge != null &&
                lastPartnerOfferAge <= DRIVER_EXPECTED_WINDOW_MS) ||
                LiveOfferAssistant.isOverlayShowing()

            val state = Rules.resolveState(
                masterEnabled = masterEnabled,
                componentListed = componentListed,
                connected = connected,
                everConnected = everConnected,
                lastEventAgeMs = lastEventAge
            )
            val anomaly = Rules.resolveAnomaly(
                masterEnabled = masterEnabled,
                componentListed = componentListed,
                connected = connected,
                everConnected = everConnected,
                heartbeatAlive = heartbeatAlive,
                hadHeartbeat = lastHeartbeatAt > 0L,
                driverExpected = driverExpected,
                lastDriverEventAgeMs = lastDriverEventAge
            )

            val byPackage = HashMap<String, Long>()
            val byPackageAndType = LinkedHashMap<String, Long>()
            val lastTypeByPackage = HashMap<String, String>()
            synchronized(counters) {
                counters.entries
                    .sortedByDescending { it.value }
                    .take(24)
                    .forEach { entry ->
                        byPackageAndType[entry.key] = entry.value
                        val pkg = entry.key.substringBefore('|')
                        byPackage[pkg] = (byPackage[pkg] ?: 0L) + entry.value
                    }
            }
            synchronized(lastEventTypeByPackage) {
                lastTypeByPackage.putAll(lastEventTypeByPackage)
            }

            val newSnapshot = Snapshot(
                state = state,
                anomaly = anomaly,
                masterEnabled = masterEnabled,
                componentListed = componentListed,
                settingEnabled = settingEnabled,
                connected = connected,
                everConnected = everConnected,
                heartbeatAlive = heartbeatAlive,
                lastHeartbeatAgeMs = ageOf(lastHeartbeatAt, now),
                lastEventAgeMs = lastEventAge,
                lastDriverEventAgeMs = lastDriverEventAge,
                lastPartnerOfferAgeMs = lastPartnerOfferAge,
                driverExpected = driverExpected,
                eventsTotal = eventsTotal,
                driverEvents = driverEvents,
                partnerOffersTotal = partnerOffersTotal,
                countersByPackage = byPackage,
                countersByPackageAndType = byPackageAndType,
                lastEventByPackage = lastTypeByPackage,
                previousSessionGapMs = previousSessionGapMs,
                checkedAt = now
            )
            _snapshot.value = newSnapshot

            val shouldLog = forceLog ||
                state != lastLoggedState ||
                (now - lastStateLoggedAt) >= STATE_LOG_INTERVAL_MS
            if (shouldLog) {
                lastLoggedState = state
                lastStateLoggedAt = now
                HubTrace.mark(
                    "S0_A11Y_STATE",
                    null,
                    "event" to "tick",
                    "masterEnabled" to masterEnabled,
                    "componentListed" to componentListed,
                    "settingEnabled" to settingEnabled,
                    "connected" to connected,
                    "everConnected" to everConnected,
                    "heartbeatAlive" to heartbeatAlive,
                    "heartbeatAgeMs" to ageOf(lastHeartbeatAt, now),
                    "lastEventAgeMs" to lastEventAge,
                    "lastDriverEventAgeMs" to lastDriverEventAge,
                    "lastPartnerOfferAgeMs" to lastPartnerOfferAge,
                    "driverExpected" to driverExpected,
                    "events" to eventsTotal,
                    "driverEvents" to driverEvents,
                    "partnerOffers" to partnerOffersTotal,
                    "state" to state.name,
                    "anomaly" to anomaly.name,
                    "packages" to summarizeCounters(byPackage)
                )
            }
            persistHeartbeat(now)
        } catch (t: Throwable) {
            Log.e(TAG, "Error publicando salud de accesibilidad: ${t.message}")
        }
    }

    private fun summarizeCounters(map: Map<String, Long>): String {
        if (map.isEmpty()) return "none"
        return map.entries
            .sortedByDescending { it.value }
            .take(4)
            .joinToString(",") { "${it.key}:${it.value}" }
    }

    private fun eventTypeName(type: Int): String = when (type) {
        1 -> "TYPE_VIEW_CLICKED"
        2 -> "TYPE_VIEW_LONG_CLICKED"
        4 -> "TYPE_VIEW_SELECTED"
        8 -> "TYPE_VIEW_FOCUSED"
        16 -> "TYPE_VIEW_TEXT_CHANGED"
        32 -> "TYPE_WINDOW_STATE_CHANGED"
        64 -> "TYPE_NOTIFICATION_STATE_CHANGED"
        128 -> "TYPE_VIEW_HOVER_ENTER"
        256 -> "TYPE_VIEW_HOVER_EXIT"
        512 -> "TYPE_TOUCH_EXPLORATION_GESTURE_START"
        1024 -> "TYPE_TOUCH_EXPLORATION_GESTURE_END"
        2048 -> "TYPE_WINDOW_CONTENT_CHANGED"
        4096 -> "TYPE_VIEW_SCROLLED"
        8192 -> "TYPE_VIEW_TEXT_SELECTION_CHANGED"
        16384 -> "TYPE_ANNOUNCEMENT"
        32768 -> "TYPE_VIEW_ACCESSIBILITY_FOCUSED"
        65536 -> "TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED"
        131072 -> "TYPE_VIEW_TEXT_TRAVERSED_AT_MOVEMENT_GRANULARITY"
        262144 -> "TYPE_GESTURE_DETECTION_START"
        524288 -> "TYPE_GESTURE_DETECTION_END"
        1048576 -> "TYPE_TOUCH_INTERACTION_START"
        2097152 -> "TYPE_TOUCH_INTERACTION_END"
        4194304 -> "TYPE_WINDOWS_CHANGED"
        8388608 -> "TYPE_VIEW_CONTEXT_CLICKED"
        else -> "TYPE_$type"
    }

    private fun ageOf(timestamp: Long, now: Long): Long? =
        if (timestamp <= 0L) null else (now - timestamp).coerceAtLeast(0L)

    private fun persistHeartbeat(now: Long) {
        try {
            prefs?.edit()
                ?.putLong("last_heartbeat_at", lastHeartbeatAt)
                ?.putLong("updated_at", now)
                ?.putString("last_state", _snapshot.value.state.name)
                ?.apply()
        } catch (_: Throwable) {
        }
    }

    private fun readPreviousSessionGap(): Long? {
        return try {
            val p = prefs ?: return null
            val last = p.getLong("last_heartbeat_at", 0L)
            val lastState = p.getString("last_state", null)
            val now = System.currentTimeMillis()
            if (last > 0L && lastState != null &&
                lastState != HealthState.DESHABILITADO.name &&
                now - last > HEARTBEAT_TIMEOUT_MS * 2
            ) {
                val gap = now - last
                // Un cierre normal de la app no confirma una caída del servicio:
                // se registra como antecedente, no como S0_SERVICE_LOST.
                HubTrace.mark(
                    "S0_A11Y_STATE",
                    null,
                    "event" to "previous_session_gap",
                    "gapMs" to gap,
                    "lastState" to lastState
                )
                gap
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
    }
}
