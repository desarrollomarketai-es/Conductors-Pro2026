package com.example.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.example.data.model.DriverConfig
import com.example.data.model.TripRecord
import com.example.domain.CurrencyFormatter
import com.example.hub.model.OfferState
import java.util.Locale
import kotlin.math.abs

/**
 * Vista única del HUB Flotante unificado de Conductores Pro.
 *
 * Opera en un único WindowManager.LayoutParams sobre Uber, DiDi y Cabify:
 * - Si existe un viaje activo (ASIGNADO / EN CURSO) y llega una nueva oferta,
 *   MANTIENE visible y fijado el panel del viaje activo arriba y muestra la nueva
 *   oferta debajo sin cerrarlo ni reemplazarlo.
 * - La tarjeta de oferta expone únicamente dos acciones: ACEPTAR y RECHAZAR / CERRAR.
 * - En modo minimizado conserva el badge + cronómetro en vivo del viaje activo y
 *   el indicador de oferta entrante simultáneamente.
 */
@SuppressLint("ViewConstructor")
class UnifiedFloatingHubView(
    context: Context,
    private val onDragDelta: (dx: Int, dy: Int) -> Unit,
    private val onDragFinished: () -> Unit,
    private val onToggleMinimized: () -> Unit,
    private val onAcceptOffer: (TripRecord) -> Unit,
    private val onDismissOffer: (TripRecord) -> Unit,
    private val onSelectActiveTrip: (TripRecord) -> Unit,
    private val onFinalizeTrip: (trip: TripRecord, collectedFare: Double?) -> Unit,
    private val onNotAssignedTrip: (TripRecord) -> Unit,
    private val onCancelTrip: (TripRecord) -> Unit,
    private val onOpenGps: (TripRecord) -> Unit,
    private val onOpenAppTrips: () -> Unit,
    private val onNextPendingOffer: () -> Unit = {},
    private val onFinishOverlayVisibilityChanged: (Boolean) -> Unit = {}
) : FrameLayout(context) {

    private val density = context.resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * density).toInt()

    private val rootContainer = FrameLayout(context)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var timerTextView: TextView? = null
    private var bubbleTimerTextView: TextView? = null
    private var offerCountdownView: TextView? = null
    private var bubbleOfferCountdownView: TextView? = null
    private var currentActiveTripStartAt: Long = 0L
    private var lastBoundTripId: Long = -1L

    private var activeTripsList: List<TripRecord> = emptyList()
    private var selectedActiveTrip: TripRecord? = null
    private var activeOfferTrip: TripRecord? = null
    private var offerRemainingSec: Int = 0
    private var pendingOffersCount: Int = 0
    private var currentConfig: DriverConfig = DriverConfig()
    private var isMinimized: Boolean = false
    private var isTestPreview: Boolean = false
    private var tripToFinalize: TripRecord? = null

    private val liveTimerRunnable = object : Runnable {
        override fun run() {
            val active = selectedActiveTrip
            if (active != null && currentActiveTripStartAt > 0L) {
                val elapsed = ((System.currentTimeMillis() - currentActiveTripStartAt) / 1000L).coerceAtLeast(0L)
                val formatted = String.format(Locale.US, "%02d:%02d", elapsed / 60, elapsed % 60)
                timerTextView?.text = "⏱ $formatted"
                bubbleTimerTextView?.text = formatted
            }
            mainHandler.postDelayed(this, 1000L)
        }
    }

    init {
        addView(rootContainer)
        mainHandler.post(liveTimerRunnable)
    }

    fun updateCountdown(seconds: Int) {
        offerRemainingSec = seconds.coerceAtLeast(0)
        offerCountdownView?.text = "${offerRemainingSec}s"
        bubbleOfferCountdownView?.text = "${offerRemainingSec}s"
    }

    fun renderState(
        offer: TripRecord?,
        offerSeconds: Int,
        activeTrips: List<TripRecord>,
        selectedTrip: TripRecord?,
        config: DriverConfig,
        minimized: Boolean,
        testPreview: Boolean,
        pendingCount: Int = if (offer != null) 1 else 0
    ) {
        val prevTripId = lastBoundTripId
        activeOfferTrip = offer
        offerRemainingSec = offerSeconds
        pendingOffersCount = pendingCount.coerceAtLeast(if (offer != null) 1 else 0)
        activeTripsList = activeTrips
        selectedActiveTrip = selectedTrip
        currentConfig = config
        isMinimized = minimized
        isTestPreview = testPreview

        if (selectedTrip == null || selectedTrip.id != prevTripId) {
            lastBoundTripId = selectedTrip?.id ?: -1L
        }

        val canonical = selectedTrip?.let { OfferState.normalize(it.state, OfferState.ACTIVO) }
        currentActiveTripStartAt = if (selectedTrip != null) {
            when {
                canonical == OfferState.ACTIVO && selectedTrip.assignedAt > 0L -> selectedTrip.assignedAt
                selectedTrip.stateUpdatedAt > 0L -> selectedTrip.stateUpdatedAt
                selectedTrip.timestamp > 0L -> selectedTrip.timestamp
                else -> System.currentTimeMillis()
            }
        } else 0L

        rebuildUi()
    }

    fun destroyView() {
        mainHandler.removeCallbacks(liveTimerRunnable)
    }

    private fun rebuildUi() {
        rootContainer.removeAllViews()
        timerTextView = null
        bubbleTimerTextView = null
        offerCountdownView = null
        bubbleOfferCountdownView = null

        val offer = activeOfferTrip
        val active = selectedActiveTrip
        val pendingFinalize = tripToFinalize?.takeIf { target ->
            active?.id == target.id || activeTripsList.any { it.id == target.id }
        }
        tripToFinalize = pendingFinalize

        if (pendingFinalize != null) {
            onFinishOverlayVisibilityChanged(true)
            rootContainer.addView(buildFinishTripOverlay(pendingFinalize))
            return
        }
        onFinishOverlayVisibilityChanged(false)

        when {
            // Un viaje aceptado conserva siempre su mini-HUB visible, aunque el
            // ajuste histórico de minimizado siga activado en preferencias.
            active != null && offer != null -> buildActiveTripWithOfferStack(active, offer)
            active != null -> rootContainer.addView(buildInProgressBubble(active))
            isMinimized -> buildMinimizedBubble(offer, null)
            offer != null -> rootContainer.addView(buildOfferCard(offer, compact = false))
        }
    }

    private fun buildActiveTripWithOfferStack(active: TripRecord, offer: TripRecord) {
        val scroll = ScrollView(context).apply {
            tag = TAG_COMBINED_STACK
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val stack = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        stack.addView(buildInProgressBubble(active))
        stack.addView(
            View(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(6)
                )
            }
        )
        stack.addView(buildOfferCard(offer, compact = true))
        scroll.addView(stack)
        rootContainer.addView(scroll)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDragAndDoubleTap(
        view: View,
        onSingleTap: (() -> Unit)? = null
    ) {
        val gestureDetector = GestureDetector(
            context,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDoubleTap(e: MotionEvent): Boolean {
                    onToggleMinimized()
                    return true
                }

                override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                    onSingleTap?.invoke()
                    return onSingleTap != null
                }
            }
        )
        var lastRawX = 0f
        var lastRawY = 0f
        var isDragging = false

        view.setOnTouchListener { _, event ->
            gestureDetector.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastRawX = event.rawX
                    lastRawY = event.rawY
                    isDragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - lastRawX).toInt()
                    val dy = (event.rawY - lastRawY).toInt()
                    if (abs(dx) > 6 || abs(dy) > 6) {
                        isDragging = true
                    }
                    if (isDragging) {
                        onDragDelta(dx, dy)
                        lastRawX = event.rawX
                        lastRawY = event.rawY
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (isDragging) {
                        onDragFinished()
                    }
                    isDragging = false
                    true
                }
                else -> false
            }
        }
    }

    private fun buildMinimizedBubble(offer: TripRecord?, active: TripRecord?) {
        val primaryTrip = active ?: offer ?: return
        val accent = if (active != null) {
            platformAccentColor(active.platform)
        } else {
            decisionColor(primaryTrip)
        }

        val bubble = LinearLayout(context).apply {
            tag = TAG_MINIMIZED_BUBBLE
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F0101D35"))
                cornerRadius = dp(28).toFloat()
                setStroke(dp(2), if (offer != null && active == null) decisionColor(offer) else accent)
            }
        }

        val dot = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(9), dp(9)).apply {
                marginEnd = dp(7)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(accent)
            }
        }
        bubble.addView(dot)

        if (active != null) {
            val activeTag = shortPlatformTag(active.platform)
            val activeBadge = if (activeTripsList.size > 1) {
                "$activeTag +${activeTripsList.size - 1}"
            } else {
                activeTag
            }
            bubble.addView(
                TextView(context).apply {
                    text = activeBadge
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                    typeface = Typeface.DEFAULT_BOLD
                }
            )
            val elapsed = ((System.currentTimeMillis() - currentActiveTripStartAt) / 1000L).coerceAtLeast(0L)
            val activeTimer = TextView(context).apply {
                tag = TAG_BUBBLE_ACTIVE_TIMER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginStart = dp(6)
                }
                setTextColor(Color.parseColor("#F59E0B"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.MONOSPACE
                text = String.format(Locale.US, "%02d:%02d", elapsed / 60, elapsed % 60)
            }
            bubbleTimerTextView = activeTimer
            bubble.addView(activeTimer)
        }

        if (offer != null) {
            val offerColor = decisionColor(offer)
            val prefix = if (active != null) {
                " · +${shortPlatformTag(offer.platform)} "
            } else {
                val queueSuffix = if (pendingOffersCount > 1) " ($pendingOffersCount)" else ""
                "${shortPlatformTag(offer.platform)}$queueSuffix "
            }
            bubble.addView(
                TextView(context).apply {
                    text = prefix
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    typeface = Typeface.DEFAULT_BOLD
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        if (active != null) marginStart = dp(4)
                    }
                }
            )
            val offerTimer = TextView(context).apply {
                tag = TAG_BUBBLE_OFFER_TIMER
                text = "${offerRemainingSec}s"
                setTextColor(offerColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.MONOSPACE
            }
            bubbleOfferCountdownView = offerTimer
            bubble.addView(offerTimer)
        }

        val expandHint = TextView(context).apply {
            text = " ⤢"
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(4)
            }
        }
        bubble.addView(expandHint)

        attachDragAndDoubleTap(bubble, onSingleTap = { onToggleMinimized() })
        rootContainer.addView(bubble)
    }

    private fun buildOfferCard(trip: TripRecord, compact: Boolean): LinearLayout {
        val statusColor = decisionColor(trip)
        val displayWidth = context.resources.displayMetrics.widthPixels
        val cardWidth = minOf(dp(336), (displayWidth - dp(16)).coerceAtLeast(dp(280)))
        val padH = dp(12)
        val padV = if (compact) dp(8) else dp(10)

        val card = LinearLayout(context).apply {
            tag = TAG_OFFER_CARD
            orientation = LinearLayout.VERTICAL
            setPadding(padH, padV, padH, padV)
            layoutParams = LinearLayout.LayoutParams(cardWidth, LinearLayout.LayoutParams.WRAP_CONTENT)
            background = GradientDrawable().apply {
                setColor(if (currentConfig.hudNightModeEnabled) Color.parseColor("#F7101D35") else Color.parseColor("#F2101D35"))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(3), statusColor)
            }
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(if (compact) 4 else 6) }
        }
        attachDragAndDoubleTap(header)

        header.addView(
            TextView(context).apply {
                text = trip.platform.uppercase(Locale.ROOT).ifBlank { "OFERTA" }
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(7), dp(3), dp(7), dp(3))
                background = GradientDrawable().apply {
                    setColor(platformAccentColor(trip.platform))
                    cornerRadius = dp(6).toFloat()
                }
            }
        )

        header.addView(
            TextView(context).apply {
                text = "  " + offerDecisionLabel(trip)
                setTextColor(statusColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.DEFAULT_BOLD
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
        )

        if (pendingOffersCount > 1) {
            header.addView(
                TextView(context).apply {
                    tag = TAG_NEXT_OFFER_BTN
                    text = "+$pendingOffersCount ↻"
                    setTextColor(Color.parseColor("#38BDF8"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                    typeface = Typeface.DEFAULT_BOLD
                    setPadding(dp(6), dp(3), dp(6), dp(3))
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor("#1E293B"))
                        cornerRadius = dp(8).toFloat()
                        setStroke(dp(1), Color.parseColor("#38BDF8"))
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { marginEnd = dp(4) }
                    setOnClickListener { onNextPendingOffer() }
                }
            )
        }

        val timerBadge = TextView(context).apply {
            tag = TAG_OFFER_COUNTDOWN
            text = "${offerRemainingSec}s"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(7), dp(3), dp(7), dp(3))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1E293B"))
                cornerRadius = dp(8).toFloat()
            }
        }
        offerCountdownView = timerBadge
        header.addView(timerBadge)

        if (!compact) {
            val minBtn = TextView(context).apply {
                text = "—"
                setTextColor(Color.parseColor("#CBD5E1"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                minimumWidth = dp(40)
                minimumHeight = dp(36)
                setPadding(dp(8), dp(2), dp(4), dp(2))
                setOnClickListener { onToggleMinimized() }
            }
            header.addView(minBtn)
        }
        card.addView(header)

        if (trip.isUnsafeZone || trip.isWayHome || trip.stopsCount > 0) {
            card.addView(
                TextView(context).apply {
                    text = when {
                        trip.isUnsafeZone -> "⛔ ZONA A EVITAR" + if (trip.unsafeZoneName.isNotBlank()) ": ${trip.unsafeZoneName}" else ""
                        trip.isWayHome -> "🏠 RUMBO A CASA"
                        else -> "🛑 ${trip.stopsCount} PARADA(S) INTERMEDIA(S)"
                    }
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                    typeface = Typeface.DEFAULT_BOLD
                    setPadding(dp(8), dp(4), dp(8), dp(4))
                    background = GradientDrawable().apply {
                        setColor(if (trip.isUnsafeZone) Color.parseColor("#7F1D1D") else Color.parseColor("#064E3B"))
                        cornerRadius = dp(6).toFloat()
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(4) }
                }
            )
        }

        // Passenger information is always visible when detected. Active filters also
        // warn when the platform did not expose the value: unknown is never treated as safe.
        val passengerFacts = buildList {
            if (trip.passengerRating > 0.0) add("★ ${String.format(Locale.US, "%.2f", trip.passengerRating)}")
            else if (currentConfig.filterPassengerRatingEnabled) add("★ Sin dato")
            if (trip.passengerTrips >= 0) add("${trip.passengerTrips} viajes")
            else if (currentConfig.filterPassengerTripsEnabled) add("Viajes: sin dato")
        }
        val passengerWarnings = buildList {
            if (currentConfig.filterPassengerRatingEnabled) {
                if (trip.passengerRating <= 0.0) add("No se pudo verificar la calificación (mín. ${String.format(Locale.US, "%.2f", currentConfig.minPassengerRating)}★)")
                else if (trip.passengerRating < currentConfig.minPassengerRating) add("Calificación inferior al mínimo: ${String.format(Locale.US, "%.2f", trip.passengerRating)}★ / ${String.format(Locale.US, "%.2f", currentConfig.minPassengerRating)}★")
            }
            if (currentConfig.filterPassengerTripsEnabled) {
                if (trip.passengerTrips < 0) add("No se pudo verificar la cantidad mínima de viajes (${currentConfig.minPassengerTrips})")
                else if (trip.passengerTrips < currentConfig.minPassengerTrips) add("Pasajero con ${trip.passengerTrips} viajes (mín. ${currentConfig.minPassengerTrips})")
            }
        }
        if (passengerFacts.isNotEmpty()) {
            card.addView(TextView(context).apply {
                text = "PASAJERO  ·  ${passengerFacts.joinToString("  ·  ")}"
                setTextColor(Color.parseColor("#CBD5E1"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                typeface = Typeface.DEFAULT_BOLD
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(2), dp(2), dp(2), dp(3))
            })
        }
        val warningText = (passengerWarnings + trip.passengerFilterAlert.takeIf { it.isNotBlank() }.orEmpty())
            .distinct().joinToString(" • ")
        if (warningText.isNotBlank()) {
            card.addView(TextView(context).apply {
                text = "⚠ $warningText"
                setTextColor(Color.parseColor("#FCA5A5"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(8), dp(5), dp(8), dp(5))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#451A1A"))
                    cornerRadius = dp(7).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(5) }
            })
        }

        val metricsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(if (compact) 4 else 6) }
        }
        val fareColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        fareColumn.addView(
            TextView(context).apply {
                text = CurrencyFormatter.format(trip.grossFare, currentConfig)
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (compact) 18f else 21f)
                typeface = Typeface.DEFAULT_BOLD
            }
        )
        metricsRow.addView(fareColumn)

        val statsCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }
        statsCol.addView(
            TextView(context).apply {
                val distStr = String.format(Locale.US, "%.2f %s", trip.distanceKm, currentConfig.distanceUnit)
                val minStr = "${trip.durationMinutes.toInt()} min"
                text = "$distStr · $minStr"
                setTextColor(Color.parseColor("#E2E8F0"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = Typeface.DEFAULT_BOLD
            }
        )
        statsCol.addView(
            TextView(context).apply {
                val grossPerKm = if (trip.distanceKm > 0.0) trip.grossFare / trip.distanceKm else 0.0
                val grossPerHour = if (trip.durationMinutes > 0.0) trip.grossFare / (trip.durationMinutes / 60.0) else 0.0
                val perKm = CurrencyFormatter.format(grossPerKm, currentConfig)
                val perHr = CurrencyFormatter.format(grossPerHour, currentConfig)
                text = "$perKm/${currentConfig.distanceUnit} · $perHr/h  BRUTO"
                setTextColor(statusColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = Typeface.DEFAULT_BOLD
            }
        )
        metricsRow.addView(statsCol)
        card.addView(metricsRow)

        val routeText = listOf(trip.origin, trip.destination)
            .filter { it.isNotBlank() && !it.equals("No detectado", ignoreCase = true) }
            .joinToString(" → ")
        if (routeText.isNotBlank()) {
            card.addView(
                TextView(context).apply {
                    text = routeText
                    setTextColor(Color.parseColor("#CBD5E1"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    maxLines = if (compact) 1 else 2
                    ellipsize = TextUtils.TruncateAt.END
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(if (compact) 6 else 8) }
                }
            )
        }

        // Únicamente dos acciones para la oferta: ACEPTAR y RECHAZAR / CERRAR
        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        if (!isTestPreview) {
            btnRow.addView(
                buildActionButton(
                    label = "ACEPTAR",
                    bgColor = Color.parseColor("#F59E0B"),
                    textColor = Color.BLACK,
                    weight = 1.15f,
                    marginEndDp = 6,
                    viewTag = TAG_ACCEPT_OFFER_BTN
                ) { onAcceptOffer(trip) }
            )
        }
        btnRow.addView(
            buildActionButton(
                label = if (isTestPreview) "CERRAR PRUEBA" else "RECHAZAR / CERRAR",
                bgColor = Color.parseColor("#DC2626"),
                textColor = Color.WHITE,
                weight = 1.25f,
                marginEndDp = 0,
                viewTag = TAG_REJECT_OFFER_BTN
            ) { onDismissOffer(trip) }
        )
        card.addView(btnRow)
        return card
    }

    /**
     * Compatibilidad con llamadas antiguas: el viaje activo siempre se representa
     * mediante la barrita compacta; no se ofrecen cancelar/cerrar ni cambios de estado.
     */
    private fun buildActiveTripCard(trip: TripRecord, compact: Boolean): LinearLayout =
        buildInProgressBubble(trip)

    private fun buildInProgressBubble(trip: TripRecord): LinearLayout {
        val accent = Color.parseColor("#00E676")
        val pill = LinearLayout(context).apply {
            tag = TAG_IN_PROGRESS_BUBBLE
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(34)
            setPadding(dp(9), dp(3), dp(5), dp(3))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F20F172A"))
                cornerRadius = dp(22).toFloat()
                setStroke(dp(2), accent)
            }
        }
        // La barrita no tiene acción de cerrar/minimizar: permanece visible hasta finalizar.

        val queuedCount = activeTripsList.count { it.id != trip.id }
        val platformText = if (queuedCount > 0) {
            "${shortPlatformTag(trip.platform)} +$queuedCount"
        } else {
            shortPlatformTag(trip.platform)
        }
        pill.addView(
            TextView(context).apply {
                text = platformText
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(6), dp(2), dp(6), dp(2))
                background = GradientDrawable().apply {
                    setColor(platformAccentColor(trip.platform))
                    cornerRadius = dp(8).toFloat()
                }
            }
        )

        val elapsed = ((System.currentTimeMillis() - currentActiveTripStartAt) / 1000L).coerceAtLeast(0L)
        val timer = TextView(context).apply {
            tag = TAG_ACTIVE_TRIP_TIMER
            text = String.format(Locale.US, "⏱ %02d:%02d", elapsed / 60, elapsed % 60)
            setTextColor(accent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.MONOSPACE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(6)
                marginEnd = dp(6)
            }
        }
        timerTextView = timer
        pill.addView(timer)

        pill.addView(
            TextView(context).apply {
                text = CurrencyFormatter.format(trip.actualCollectedFare ?: trip.grossFare, currentConfig)
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = Typeface.DEFAULT_BOLD
                maxLines = 1
                setPadding(dp(3), 0, dp(6), 0)
            }
        )

        pill.addView(
            TextView(context).apply {
                tag = TAG_FINALIZE_TRIP_BTN
                text = "FINALIZAR VIAJE"
                setTextColor(Color.BLACK)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                minimumHeight = dp(27)
                setPadding(dp(8), dp(3), dp(8), dp(3))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#00C853"))
                    cornerRadius = dp(14).toFloat()
                }
                setOnClickListener {
                    tripToFinalize = trip
                    rebuildUi()
                }
            }
        )

        return pill
    }

    private fun buildFinishTripOverlay(trip: TripRecord): LinearLayout {
        val displayWidth = context.resources.displayMetrics.widthPixels
        val cardWidth = minOf(dp(336), (displayWidth - dp(16)).coerceAtLeast(dp(280)))

        val card = LinearLayout(context).apply {
            tag = TAG_FINISH_OVERLAY
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(cardWidth, LinearLayout.LayoutParams.WRAP_CONTENT)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F7101D35"))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(2), Color.parseColor("#00E676"))
            }
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        attachDragAndDoubleTap(header)

        header.addView(
            TextView(context).apply {
                text = trip.platform.uppercase(Locale.ROOT).ifBlank { "VIAJE" }
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(7), dp(3), dp(7), dp(3))
                background = GradientDrawable().apply {
                    setColor(platformAccentColor(trip.platform))
                    cornerRadius = dp(6).toFloat()
                }
            }
        )
        header.addView(
            TextView(context).apply {
                text = "  CONFIRMAR FINALIZACIÓN"
                setTextColor(Color.parseColor("#00E676"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.DEFAULT_BOLD
            }
        )
        card.addView(header)

        val routeText = listOf(trip.origin, trip.destination)
            .filter { it.isNotBlank() && !it.equals("No detectado", ignoreCase = true) }
            .joinToString(" → ")
        if (routeText.isNotBlank()) {
            card.addView(
                TextView(context).apply {
                    text = routeText
                    setTextColor(Color.parseColor("#CBD5E1"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(6) }
                }
            )
        }

        card.addView(
            TextView(context).apply {
                text = "Importe ofrecido: ${CurrencyFormatter.format(trip.grossFare, currentConfig)}"
                setTextColor(Color.parseColor("#94A3B8"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) }
            }
        )

        card.addView(
            TextView(context).apply {
                text = "Importe realmente cobrado:"
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.DEFAULT_BOLD
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(4) }
            }
        )

        val preloadedValue = (trip.actualCollectedFare ?: trip.grossFare.takeIf { it > 0.0 }) ?: 0.0
        val preloadedText = if (preloadedValue > 0.0) {
            if (preloadedValue % 1.0 == 0.0) {
                preloadedValue.toLong().toString()
            } else {
                String.format(Locale.US, "%.2f", preloadedValue)
            }
        } else ""

        val fareInput = EditText(context).apply {
            tag = TAG_FINISH_DIALOG_FARE_INPUT
            setText(preloadedText)
            hint = "Ej. 4500"
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1E293B"))
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), Color.parseColor("#38BDF8"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        card.addView(fareInput)

        val farePreview = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(dp(2), 0, dp(2), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        fun refreshFarePreview(rawValue: String) {
            val amount = rawValue.trim().replace(",", ".").toDoubleOrNull()
            if (amount == null || !amount.isFinite() || amount < 0.0) {
                farePreview.text = "Ingresá cuánto pagó el pasajero."
                farePreview.setTextColor(Color.parseColor("#94A3B8"))
                return
            }
            val difference = amount - trip.grossFare
            when {
                difference > 0.0 -> {
                    farePreview.text = "Propina: +${CurrencyFormatter.format(difference, currentConfig)}"
                    farePreview.setTextColor(Color.parseColor("#86EFAC"))
                }
                difference < 0.0 -> {
                    farePreview.text = "Compensación de plataforma por verificar: ${CurrencyFormatter.format(-difference, currentConfig)}"
                    farePreview.setTextColor(Color.parseColor("#FDE68A"))
                }
                else -> {
                    farePreview.text = "Sin diferencia respecto del importe ofrecido."
                    farePreview.setTextColor(Color.parseColor("#94A3B8"))
                }
            }
        }
        refreshFarePreview(fareInput.text?.toString().orEmpty())
        fareInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                refreshFarePreview(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: android.text.Editable?) = Unit
        })
        card.addView(farePreview)

        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        btnRow.addView(
            buildActionButton(
                label = "VOLVER",
                bgColor = Color.parseColor("#334155"),
                textColor = Color.WHITE,
                weight = 0.9f,
                marginEndDp = 6,
                viewTag = TAG_FINISH_DIALOG_CANCEL_BTN
            ) {
                tripToFinalize = null
                onFinishOverlayVisibilityChanged(false)
                rebuildUi()
            }
        )
        btnRow.addView(
            buildActionButton(
                label = "CONFIRMAR FINALIZACIÓN",
                bgColor = Color.parseColor("#00C853"),
                textColor = Color.BLACK,
                weight = 1.4f,
                marginEndDp = 0,
                viewTag = TAG_FINISH_DIALOG_CONFIRM_BTN
            ) {
                val raw = fareInput.text?.toString()?.trim()?.replace(",", ".") ?: ""
                val parsedFare = if (raw.isBlank()) {
                    preloadedValue
                } else {
                    raw.toDoubleOrNull()
                }
                if (parsedFare == null || !parsedFare.isFinite() || parsedFare < 0.0) {
                    fareInput.error = "Ingresá un importe válido (cero o mayor)." 
                    fareInput.requestFocus()
                    return@buildActionButton
                }
                tripToFinalize = null
                onFinishOverlayVisibilityChanged(false)
                onFinalizeTrip(trip, parsedFare)
            }
        )
        card.addView(btnRow)

        return card
    }

    private fun buildActionButton(
        label: String,
        bgColor: Int,
        textColor: Int,
        weight: Float,
        marginEndDp: Int,
        bottomMarginDp: Int = 0,
        viewTag: String? = null,
        onClick: () -> Unit
    ): TextView {
        return TextView(context).apply {
            if (viewTag != null) tag = viewTag
            text = label
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minimumHeight = dp(40)
            setPadding(dp(8), dp(7), dp(8), dp(7))
            background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = dp(10).toFloat()
            }
            layoutParams = if (weight > 0f) {
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, weight).apply {
                    marginEnd = dp(marginEndDp)
                    bottomMargin = dp(bottomMarginDp)
                }
            } else {
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = dp(marginEndDp)
                    bottomMargin = dp(bottomMarginDp)
                }
            }
            setOnClickListener { onClick() }
        }
    }

    private fun buildSecondaryChip(
        label: String,
        color: Int,
        marginEndDp: Int,
        viewTag: String? = null,
        onClick: () -> Unit
    ): TextView {
        return TextView(context).apply {
            if (viewTag != null) tag = viewTag
            text = label
            setTextColor(color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minimumHeight = dp(34)
            setPadding(dp(8), dp(5), dp(8), dp(5))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1E293B"))
                cornerRadius = dp(8).toFloat()
                setStroke(dp(1), color)
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(marginEndDp)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun platformAccentColor(platform: String): Int {
        return when (platform.uppercase(Locale.ROOT)) {
            "DIDI" -> Color.parseColor("#EA580C")
            "CABIFY" -> Color.parseColor("#7C3AED")
            "INDRIVE", "AREMO" -> Color.parseColor("#059669")
            else -> Color.parseColor("#0284C7")
        }
    }

    private fun shortPlatformTag(platform: String): String = when {
        platform.contains("uber", ignoreCase = true) -> "UB"
        platform.contains("didi", ignoreCase = true) -> "DD"
        platform.contains("cabify", ignoreCase = true) -> "CB"
        platform.contains("indrive", ignoreCase = true) || platform.contains("aremo", ignoreCase = true) -> "IN"
        else -> "VJ"
    }

    private fun decisionColor(trip: TripRecord): Int {
        return when {
            trip.isUnsafeZone || trip.decision == "UNSAFE_ZONE" || trip.decision == "REJECT_PASSENGER" -> Color.parseColor("#EF4444")
            trip.decision == "HIGHLY_PROFITABLE" || trip.decision == "BONUS_ELIGIBLE" -> Color.parseColor("#00E676")
            trip.decision == "PROFITABLE" -> Color.parseColor("#10B981")
            trip.decision == "MARGINAL" -> Color.parseColor("#F59E0B")
            else -> Color.parseColor("#EF4444")
        }
    }

    private fun offerDecisionLabel(trip: TripRecord): String = when {
        trip.isUnsafeZone || trip.decision == "UNSAFE_ZONE" -> "⛔ ZONA A EVITAR"
        trip.decision == "HIGHLY_PROFITABLE" -> "★ EXCELENTE"
        trip.decision == "BONUS_ELIGIBLE" -> "✔ APTO BONO"
        trip.decision == "PROFITABLE" -> "✔ RENTABLE"
        trip.decision == "MARGINAL" -> "⚠ REGULAR"
        else -> "✖ NO CONVIENE"
    }

    companion object {
        const val TAG_COMBINED_STACK = "hub_combined_stack"
        const val TAG_MINIMIZED_BUBBLE = "hub_minimized_bubble"
        const val TAG_ACTIVE_TRIP_CARD = "hub_active_trip_card"
        const val TAG_OFFER_CARD = "hub_offer_card"
        const val TAG_ACTIVE_TRIP_TIMER = "hub_active_trip_timer"
        const val TAG_BUBBLE_ACTIVE_TIMER = "hub_bubble_active_timer"
        const val TAG_BUBBLE_OFFER_TIMER = "hub_bubble_offer_timer"
        const val TAG_OFFER_COUNTDOWN = "hub_offer_countdown"
        const val TAG_ACCEPT_OFFER_BTN = "hub_accept_offer_btn"
        const val TAG_REJECT_OFFER_BTN = "hub_reject_offer_btn"
        const val TAG_NEXT_OFFER_BTN = "hub_next_offer_btn"
        const val TAG_FINALIZE_TRIP_BTN = "hub_finalize_trip_btn"
        const val TAG_GPS_BTN = "hub_gps_btn"
        const val TAG_NOT_ASSIGNED_BTN = "hub_not_assigned_btn"
        const val TAG_CANCEL_TRIP_BTN = "hub_cancel_trip_btn"
        const val TAG_OPEN_TRIPS_BTN = "hub_open_trips_btn"
        const val TAG_IN_PROGRESS_BUBBLE = "hub_in_progress_bubble"
        const val TAG_FINISH_OVERLAY = "hub_finish_overlay"
        const val TAG_FINISH_DIALOG_FARE_INPUT = "hub_finish_dialog_fare_input"
        const val TAG_FINISH_DIALOG_CONFIRM_BTN = "hub_finish_dialog_confirm_btn"
        const val TAG_FINISH_DIALOG_CANCEL_BTN = "hub_finish_dialog_cancel_btn"
    }
}
