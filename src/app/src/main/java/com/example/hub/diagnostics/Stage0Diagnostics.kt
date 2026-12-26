package com.example.hub.diagnostics

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.example.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * ETAPA 0 - instrumentacion diagnostica.
 *
 * Este objeto NO decide ni modifica estados. Solo observa y persiste evidencia:
 * - identidad inequivoca del build;
 * - jerarquia de ventanas/nodos de la app de conductor;
 * - bounds de los controles y del HUD;
 * - resultado real de dispatchGesture y ACTION_CLICK;
 * - capturas de pantalla antes/despues de aceptar o rechazar.
 *
 * Los archivos crudos se guardan en `filesDir/stage0/`. En `hub_trace.log` solo
 * se escriben resumenes y etiquetas de UI; los textos desconocidos se enmascaran
 * para reducir datos personales.
 */
object Stage0Diagnostics {
    private const val TAG = "HUB_STAGE0"
    private const val DIR_NAME = "stage0"
    private const val HUD_TRACE = "S0"

    private val io = Executors.newSingleThreadExecutor()
    private val sequence = AtomicInteger(0)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val throttle = HashMap<String, Long>()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var hudBounds: Rect? = null

    @Volatile
    private var buildLogged = false

    private val uiWords = listOf(
        "aceptar", "aceitar", "accept", "me interesa", "rechazar", "rejeitar", "reject",
        "decline", "cerrar", "close", "descartar", "cancelar", "cancel", "omitir", "ignorar",
        "no gracias", "navegar", "finalizar", "completar", "iniciar", "llegar", "recoger",
        "en camino", "pasajero", "viaje", "oferta", "ganancias", "ingresos", "saldo",
        "billetera", "tarifa", "pago", "efectivo", "uber", "didi", "cabify", "indrive"
    )

    private val closeWords = listOf(
        "cerrar", "close", "rechazar", "rejeitar", "reject", "decline", "descartar",
        "cancelar", "cancel", "omitir", "ignorar", "no gracias", "dismiss"
    )

    private val acceptWords = listOf(
        "aceptar", "aceitar", "accept", "me interesa", "tomar viaje", "confirmar"
    )

    private val inProgressWords = listOf(
        "en camino", "recoger a", "punto de recogida", "desliza para iniciar",
        "deslizar para iniciar", "pasajero a bordo", "cliente a bordo", "iniciar viaje",
        "viaje en curso", "finalizar viaje", "completar viaje"
    )

    fun init(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
        }
        ensureDir()
        if (!buildLogged) {
            buildLogged = true
            logBuildIdentity(context.applicationContext)
        }
    }

    fun logBuildIdentity(context: Context) {
        HubTrace.mark(
            "${HUD_TRACE}_BUILD",
            null,
            "versionName" to BuildConfig.VERSION_NAME,
            "versionCode" to BuildConfig.VERSION_CODE,
            "gitSha" to BuildConfig.GIT_SHA,
            "gitDirty" to BuildConfig.GIT_DIRTY,
            "builtAt" to BuildConfig.BUILD_TIME,
            "debug" to BuildConfig.DEBUG,
            "sdk" to Build.VERSION.SDK_INT,
            "device" to "${Build.MANUFACTURER} ${Build.MODEL}",
            "package" to context.packageName,
            "stage0Enabled" to BuildConfig.STAGE0_DIAGNOSTICS
        )
    }

    fun onServiceConnected(service: AccessibilityService) {
        init(service.applicationContext)
        val info = try { service.serviceInfo } catch (_: Throwable) { null }
        val windowCount = try { service.windows?.size ?: 0 } catch (_: Throwable) { 0 }
        HubTrace.mark(
            "${HUD_TRACE}_SERVICE",
            null,
            "windows" to windowCount,
            "flags" to (info?.flags ?: -1),
            "eventTypes" to (info?.eventTypes ?: -1),
            "notificationTimeout" to (info?.notificationTimeout ?: -1),
            "accessibilityTool" to (
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    info?.isAccessibilityTool ?: false
                } else {
                    false
                }
                ),
            "stage0Enabled" to BuildConfig.STAGE0_DIAGNOSTICS
        )
        // Prueba de capacidad: si canTakeScreenshot no esta declarado, el callback
        // devuelve error y queda registrado sin afectar ninguna accion funcional.
        capture(service, "service_connected", null)
    }

    fun onHudShown(service: AccessibilityService?, offerRef: String?, bounds: Rect) {
        hudBounds = Rect(bounds)
        logHudBounds(offerRef, "shown")
        if (service != null) {
            mainHandler.postDelayed({
                runCatching { capture(service, "hud_shown", offerRef) }
            }, 350L)
        }
    }

    fun onHudMoved(offerRef: String?, bounds: Rect) {
        hudBounds = Rect(bounds)
        logHudBounds(offerRef, "moved")
    }

    fun onHudDismissed(offerRef: String?) {
        val old = hudBounds ?: return
        hudBounds = null
        HubTrace.mark(
            "${HUD_TRACE}_HUD_BOUNDS",
            offerRef,
            "event" to "dismissed",
            "bounds" to old.toShortString()
        )
    }

    private fun logHudBounds(offerRef: String?, event: String) {
        val b = hudBounds ?: return
        val ctx = appContext ?: return
        val dm = ctx.resources.displayMetrics
        HubTrace.mark(
            "${HUD_TRACE}_HUD_BOUNDS",
            offerRef,
            "event" to event,
            "left" to b.left,
            "top" to b.top,
            "right" to b.right,
            "bottom" to b.bottom,
            "w" to b.width(),
            "h" to b.height(),
            "screenW" to dm.widthPixels,
            "screenH" to dm.heightPixels,
            "bounds" to b.toShortString()
        )
    }

    fun beforeAction(service: AccessibilityService, action: String, offerRef: String?) {
        if (!shouldCapture("action:$action:${offerRef ?: "none"}", 800L)) return
        HubTrace.mark(
            "${HUD_TRACE}_ACTION_BEFORE",
            offerRef,
            "action" to action,
            "hudBounds" to (hudBounds?.toShortString() ?: "null")
        )
        capture(service, "before_$action", offerRef)
    }

    fun afterAction(
        service: AccessibilityService,
        action: String,
        offerRef: String?,
        result: Boolean
    ) {
        HubTrace.mark(
            "${HUD_TRACE}_ACTION_AFTER",
            offerRef,
            "action" to action,
            "result" to result,
            "hudBounds" to (hudBounds?.toShortString() ?: "null")
        )
        // Capturas diferidas: si Uber pide un segundo paso o tarda en asignar,
        // se ve el estado real a 1 s y a 3 s sin tocar la logica.
        mainHandler.postDelayed({
            runCatching { capture(service, "after1s_$action", offerRef) }
        }, 1_000L)
        mainHandler.postDelayed({
            runCatching { capture(service, "after3s_$action", offerRef) }
        }, 3_000L)
    }

    fun onGestureDispatched(
        tag: String,
        x: Float,
        y: Float,
        dispatched: Boolean,
        offerRef: String?
    ) {
        HubTrace.mark(
            "${HUD_TRACE}_GESTURE_DISPATCH",
            offerRef,
            "tag" to tag,
            "x" to x.toInt(),
            "y" to y.toInt(),
            "returned" to dispatched
        )
    }

    fun onGestureResult(
        tag: String,
        x: Float,
        y: Float,
        result: String,
        offerRef: String?
    ) {
        HubTrace.mark(
            "${HUD_TRACE}_GESTURE_RESULT",
            offerRef,
            "tag" to tag,
            "x" to x.toInt(),
            "y" to y.toInt(),
            "result" to result
        )
    }

    fun onGestureTarget(
        tag: String,
        offerRef: String?,
        node: AccessibilityNodeInfo?,
        rect: Rect,
        dispatched: Boolean
    ) {
        HubTrace.mark(
            "${HUD_TRACE}_GESTURE_TARGET",
            offerRef,
            "tag" to tag,
            "dispatched" to dispatched,
            "class" to (node?.className?.toString() ?: ""),
            "viewId" to (node?.viewIdResourceName ?: ""),
            "text" to safeText(node?.text?.toString(), false),
            "desc" to safeText(node?.contentDescription?.toString(), false),
            "bounds" to rect.toShortString(),
            "clickable" to (node?.isClickable ?: false),
            "enabled" to (node?.isEnabled ?: false)
        )
    }

    fun onNodeAction(
        tag: String,
        offerRef: String?,
        node: AccessibilityNodeInfo?,
        rect: Rect,
        usedParent: Boolean,
        clickResult: Boolean
    ) {
        HubTrace.mark(
            "${HUD_TRACE}_ACTION_CLICK",
            offerRef,
            "tag" to tag,
            "usedParent" to usedParent,
            "clickResult" to clickResult,
            "class" to (node?.className?.toString() ?: ""),
            "viewId" to (node?.viewIdResourceName ?: ""),
            "text" to safeText(node?.text?.toString(), false),
            "desc" to safeText(node?.contentDescription?.toString(), false),
            "bounds" to rect.toShortString(),
            "clickable" to (node?.isClickable ?: false),
            "enabled" to (node?.isEnabled ?: false)
        )
    }

    fun onRawClick(service: AccessibilityService, event: AccessibilityEvent, offerRef: String?) {
        val source = try { event.source } catch (_: Throwable) { null }
        val rect = Rect()
        try { source?.getBoundsInScreen(rect) } catch (_: Throwable) {}
        val overlap = if (rect.width() > 0 && rect.height() > 0) {
            hudBounds?.let { hud ->
                val copy = Rect(rect)
                if (copy.intersect(hud)) copy.width().toLong() * copy.height() else 0L
            } ?: 0L
        } else 0L
        HubTrace.mark(
            "${HUD_TRACE}_RAW_CLICK",
            offerRef,
            "pkg" to (event.packageName?.toString() ?: ""),
            "class" to (source?.className?.toString() ?: ""),
            "viewId" to (source?.viewIdResourceName ?: ""),
            "text" to safeText(event.text?.joinToString(" "), false),
            "desc" to safeText(event.contentDescription?.toString(), false),
            "bounds" to rect.toShortString(),
            "clickable" to (source?.isClickable ?: false),
            "hudOverlapArea" to overlap,
            "hudBounds" to (hudBounds?.toShortString() ?: "null"),
            "eventAgeMs" to (android.os.SystemClock.uptimeMillis() - event.eventTime)
        )
        capture(service, "rawclick", offerRef)
    }

    fun onHeuristicSignal(
        service: AccessibilityService,
        signal: String,
        pkg: String,
        text: String,
        offerRef: String?
    ) {
        val lower = text.lowercase(Locale.ROOT)
        val markers = buildList {
            if (acceptWords.any { lower.contains(it) }) add("accept")
            if (closeWords.any { lower.contains(it) }) add("close")
            if (inProgressWords.any { lower.contains(it) }) add("in_progress")
            if (lower.contains("ganancia") || lower.contains("ingreso") || lower.contains("saldo")) add("earnings")
        }.joinToString("|").ifBlank { "none" }
        HubTrace.mark(
            "${HUD_TRACE}_HEURISTIC",
            offerRef,
            "signal" to signal,
            "pkg" to pkg,
            "chars" to text.length,
            "textHash" to text.hashCode(),
            "markers" to markers
        )
        if (shouldCapture("heuristic:$signal", 3_000L)) {
            capture(service, "heuristic_$signal", offerRef)
        }
    }

    private fun shouldCapture(key: String, minIntervalMs: Long): Boolean {
        val now = System.currentTimeMillis()
        synchronized(throttle) {
            val last = throttle[key] ?: 0L
            if (now - last < minIntervalMs) return false
            throttle[key] = now
            return true
        }
    }

    private fun ensureDir(): File? {
        val ctx = appContext ?: return null
        val dir = File(ctx.filesDir, DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun capture(service: AccessibilityService, tag: String, offerRef: String?) {
        if (!BuildConfig.STAGE0_DIAGNOSTICS) return
        val dir = ensureDir() ?: return
        val stamp = System.currentTimeMillis()
        val seq = sequence.incrementAndGet()
        val base = "${stamp}_${seq}_${safeTag(tag)}"
        dumpHierarchy(service, dir, base, tag, offerRef)
        captureScreenshot(service, dir, base, tag, offerRef)
    }

    private fun captureScreenshot(
        service: AccessibilityService,
        dir: File,
        base: String,
        tag: String,
        offerRef: String?
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            HubTrace.mark(
                "${HUD_TRACE}_SCREENSHOT",
                offerRef,
                "tag" to tag,
                "result" to "unsupported_sdk",
                "sdk" to Build.VERSION.SDK_INT
            )
            return
        }
        mainHandler.post {
            try {
                service.takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    service.mainExecutor,
                    object : AccessibilityService.TakeScreenshotCallback {
                        override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                            val buffer = screenshot.hardwareBuffer
                            try {
                                val hardwareBitmap =
                                    Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                                if (hardwareBitmap == null) {
                                    HubTrace.mark(
                                        "${HUD_TRACE}_SCREENSHOT",
                                        offerRef,
                                        "tag" to tag,
                                        "result" to "null_bitmap"
                                    )
                                    return
                                }
                                // Convertir a bitmap software antes de cerrar el buffer.
                                val softwareBitmap =
                                    hardwareBitmap.copy(Bitmap.Config.ARGB_8888, false)
                                hardwareBitmap.recycle()
                                if (softwareBitmap == null) {
                                    HubTrace.mark(
                                        "${HUD_TRACE}_SCREENSHOT",
                                        offerRef,
                                        "tag" to tag,
                                        "result" to "copy_failed"
                                    )
                                    return
                                }
                                val file = File(dir, "$base.png")
                                io.execute {
                                    runCatching {
                                        file.outputStream().use { out ->
                                            softwareBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                                        }
                                        HubTrace.mark(
                                            "${HUD_TRACE}_SCREENSHOT",
                                            offerRef,
                                            "tag" to tag,
                                            "result" to "ok",
                                            "file" to file.name,
                                            "bytes" to file.length()
                                        )
                                    }.onFailure {
                                        HubTrace.mark(
                                            "${HUD_TRACE}_SCREENSHOT",
                                            offerRef,
                                            "tag" to tag,
                                            "result" to "write_error",
                                            "error" to it.message
                                        )
                                    }
                                    softwareBitmap.recycle()
                                }
                            } catch (e: Throwable) {
                                HubTrace.mark(
                                    "${HUD_TRACE}_SCREENSHOT",
                                    offerRef,
                                    "tag" to tag,
                                    "result" to "exception",
                                    "error" to e.message
                                )
                            } finally {
                                buffer.close()
                            }
                        }

                        override fun onFailure(errorCode: Int) {
                            HubTrace.mark(
                                "${HUD_TRACE}_SCREENSHOT",
                                offerRef,
                                "tag" to tag,
                                "result" to "failure",
                                "errorCode" to errorCode
                            )
                        }
                    }
                )
            } catch (e: Throwable) {
                HubTrace.mark(
                    "${HUD_TRACE}_SCREENSHOT",
                    offerRef,
                    "tag" to tag,
                    "result" to "exception",
                    "error" to e.message
                )
            }
        }
    }

    private fun dumpHierarchy(
        service: AccessibilityService,
        dir: File,
        base: String,
        tag: String,
        offerRef: String?
    ) {
        try {
            val ctx = appContext ?: return
            val dm = ctx.resources.displayMetrics
            val screenW = dm.widthPixels
            val screenH = dm.heightPixels
            val hud = hudBounds
            val file = File(dir, "$base.hierarchy.txt")
            val sb = StringBuilder(16_384)
            val stats = Stats()

            sb.appendLine("stage0 hierarchy")
            sb.appendLine("time=${formatTime(System.currentTimeMillis())}")
            sb.appendLine("tag=$tag ref=${offerRef ?: ""}")
            sb.appendLine("build=${BuildConfig.VERSION_NAME}/${BuildConfig.VERSION_CODE} git=${BuildConfig.GIT_SHA} dirty=${BuildConfig.GIT_DIRTY} built=${BuildConfig.BUILD_TIME}")
            sb.appendLine("package=${ctx.packageName} sdk=${Build.VERSION.SDK_INT}")
            sb.appendLine("screen=${screenW}x$screenH density=${dm.densityDpi}")
            sb.appendLine("hudBounds=${hud?.toShortString() ?: "null"}")
            sb.appendLine()

            val windows = try { service.windows } catch (_: Throwable) { null }
            if (!windows.isNullOrEmpty()) {
                for ((index, window) in windows.withIndex()) {
                    val root = try { window.root } catch (_: Throwable) { null }
                    if (root == null) {
                        sb.appendLine("window[$index] root=null")
                        continue
                    }
                    val winRect = Rect()
                    try { window.getBoundsInScreen(winRect) } catch (_: Throwable) {}
                    sb.appendLine(
                        "window[$index] id=${window.id} type=${window.type} layer=${window.layer} " +
                            "active=${window.isActive} focused=${window.isFocused} bounds=${winRect.toShortString()}"
                    )
                    dumpNode(sb, root, 0, "w$index", screenW, screenH, hud, stats)
                    sb.appendLine()
                }
            } else {
                val root = try { service.rootInActiveWindow } catch (_: Throwable) { null }
                if (root == null) {
                    sb.appendLine("window[active] root=null")
                } else {
                    sb.appendLine("window[active] fallback")
                    dumpNode(sb, root, 0, "active", screenW, screenH, hud, stats)
                }
            }

            val summary = buildString {
                append("nodes=").append(stats.nodes)
                append(" clickable=").append(stats.clickable)
                append(" xCandidates=").append(stats.xCandidates)
                append(" acceptCandidates=").append(stats.acceptCandidates)
                append(" hudIntersects=").append(stats.hudIntersects)
                append(" windows=").append(windows?.size ?: 0)
            }
            sb.appendLine()
            sb.appendLine("summary $summary")

            io.execute {
                runCatching { file.writeText(sb.toString()) }
            }

            HubTrace.mark(
                "${HUD_TRACE}_HIERARCHY",
                offerRef,
                "tag" to tag,
                "file" to file.name,
                "nodes" to stats.nodes,
                "clickable" to stats.clickable,
                "xCandidates" to stats.xCandidates,
                "acceptCandidates" to stats.acceptCandidates,
                "hudIntersects" to stats.hudIntersects,
                "hudBounds" to (hud?.toShortString() ?: "null"),
                "screen" to "${screenW}x$screenH"
            )
        } catch (e: Throwable) {
            Log.e(TAG, "dumpHierarchy error: ${e.message}")
            HubTrace.mark(
                "${HUD_TRACE}_HIERARCHY_ERROR",
                offerRef,
                "tag" to tag,
                "error" to e.message
            )
        }
    }

    private fun dumpNode(
        sb: StringBuilder,
        node: AccessibilityNodeInfo,
        depth: Int,
        prefix: String,
        screenW: Int,
        screenH: Int,
        hud: Rect?,
        stats: Stats
    ) {
        if (depth > 40) return
        stats.nodes++
        val rect = Rect()
        try { node.getBoundsInScreen(rect) } catch (_: Throwable) {}
        val cls = node.className?.toString()?.substringAfterLast('.') ?: "?"
        val pkg = node.packageName?.toString() ?: ""
        val vid = node.viewIdResourceName ?: ""
        val rawText = node.text?.toString()
        val rawDesc = node.contentDescription?.toString()
        val text = safeText(rawText, node.isPassword)
        val desc = safeText(rawDesc, node.isPassword)
        val normalized = normalize("${rawText ?: ""} ${rawDesc ?: ""}")
        val closeHit = closeWords.any { normalized == it || normalized.contains(it) }
        val acceptHit = acceptWords.any { normalized == it || normalized.contains(it) }
        val viewIdHint = vid.lowercase(Locale.ROOT)
        val closeIdHint = listOf("close", "reject", "decline", "dismiss", "cancel", "back").any {
            viewIdHint.contains(it)
        }
        val acceptIdHint = listOf("accept", "take_trip", "interest", "confirm").any {
            viewIdHint.contains(it)
        }
        val classHint = cls.contains("Image", ignoreCase = true) ||
            cls.contains("Button", ignoreCase = true) ||
            cls.contains("View", ignoreCase = true)
        val area = rect.width().toLong() * rect.height().toLong()
        val maxSmallArea = screenW.toLong() * screenH.toLong() / 12L
        val smallClickableTop = node.isClickable && node.isVisibleToUser &&
            rect.top < (screenH * 0.55).toInt() && area in 1..maxSmallArea && classHint
        val xCandidate = node.isClickable && node.isVisibleToUser &&
            (closeHit || closeIdHint || (smallClickableTop &&
                (rawText.isNullOrBlank() && rawDesc.isNullOrBlank())))
        val acceptCandidate = (node.isClickable || node.isVisibleToUser) &&
            (acceptHit || acceptIdHint)

        val hudOverlap = if (hud != null && rect.width() > 0 && rect.height() > 0) {
            val copy = Rect(rect)
            if (copy.intersect(hud)) copy.width().toLong() * copy.height() else 0L
        } else 0L

        if (node.isClickable) stats.clickable++
        if (xCandidate) stats.xCandidates++
        if (acceptCandidate) stats.acceptCandidates++
        if (hudOverlap > 0) stats.hudIntersects++

        val marks = buildList {
            if (xCandidate) add("X?")
            if (acceptCandidate) add("ACCEPT?")
            if (hudOverlap > 0) add("HUD_OVERLAP")
            if (node.isPassword) add("PASSWORD")
        }.joinToString(",")

        sb.append("  ".repeat(depth.coerceAtMost(40)))
            .append(prefix)
            .append(" cls=").append(cls)
            .append(" pkg=").append(pkg)
            .append(" vid=").append(vid.ifBlank { "-" })
            .append(" text=").append(text.ifBlank { "-" })
            .append(" desc=").append(desc.ifBlank { "-" })
            .append(" bounds=").append(rect.toShortString())
            .append(" clickable=").append(node.isClickable)
            .append(" enabled=").append(node.isEnabled)
            .append(" visible=").append(node.isVisibleToUser)
            .append(" focusable=").append(node.isFocusable)
            .append(" scrollable=").append(node.isScrollable)
            .append(" checkable=").append(node.isCheckable)
            .append(" checked=").append(node.isChecked)
            .append(" selected=").append(node.isSelected)
            .append(" actions=").append(node.actionList.joinToString("|") { it.id.toString() })
            .append(" hudOverlapArea=").append(hudOverlap)
            .append(" marks=").append(marks.ifBlank { "-" })
            .appendLine()

        if (xCandidate) {
            HubTrace.mark(
                "${HUD_TRACE}_X_CANDIDATE",
                null,
                "cls" to cls,
                "vid" to vid,
                "text" to text,
                "desc" to desc,
                "bounds" to rect.toShortString(),
                "clickable" to node.isClickable,
                "hudOverlapArea" to hudOverlap,
                "hudBounds" to (hud?.toShortString() ?: "null")
            )
        }
        if (acceptCandidate) {
            HubTrace.mark(
                "${HUD_TRACE}_ACCEPT_CANDIDATE",
                null,
                "cls" to cls,
                "vid" to vid,
                "text" to text,
                "desc" to desc,
                "bounds" to rect.toShortString(),
                "clickable" to node.isClickable
            )
        }

        val maxChildren = minOf(node.childCount, 80)
        for (i in 0 until maxChildren) {
            val child = try { node.getChild(i) } catch (_: Throwable) { null } ?: continue
            dumpNode(sb, child, depth + 1, "$prefix.$i", screenW, screenH, hud, stats)
        }
    }

    private fun safeText(raw: String?, password: Boolean): String {
        if (raw.isNullOrBlank()) return ""
        if (password) return "<password:${raw.length}>"
        val text = raw.replace('\n', ' ').replace('\r', ' ').trim()
        val normalized = normalize(text)
        val isUiLabel = uiWords.any { normalized.contains(it) } ||
            text == "X" || text == "×" || text == "✕"
        val isShortMetric = text.length <= 24 && text.any { it.isDigit() }
        return if (isUiLabel || isShortMetric) text.take(80) else {
            "<masked:${text.hashCode()}:${text.length}>"
        }
    }

    private fun normalize(value: String): String {
        val nfd = java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFD)
        return nfd.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .lowercase(Locale.ROOT)
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun safeTag(tag: String): String =
        tag.replace(Regex("[^A-Za-z0-9_.-]"), "_").take(48).ifBlank { "capture" }

    private fun formatTime(ms: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date(ms))

    private class Stats {
        var nodes = 0
        var clickable = 0
        var xCandidates = 0
        var acceptCandidates = 0
        var hudIntersects = 0
    }
}
