package com.example.hub.detector

import com.example.hub.model.HubPlatform
import java.util.Locale

/**
 * Evidencia de un clic capturado por accesibilidad.
 *
 * No depende de Android para poder probarse en JVM. El servicio traduce el
 * `AccessibilityEvent` a este modelo y el detector decide si es un rechazo.
 */
data class RejectionClick(
    val packageName: String = "",
    val text: String = "",
    val contentDescription: String = "",
    val viewIdResourceName: String = "",
    val className: String = ""
) {
    val normalizedText: String get() = text.lowercase(Locale.ROOT).trim()
    val normalizedDescription: String get() = contentDescription.lowercase(Locale.ROOT).trim()
    val normalizedViewId: String get() = viewIdResourceName.lowercase(Locale.ROOT).trim()
}

/**
 * Observación de presencia de la oferta en la pantalla de la plataforma.
 *
 * `inProgressSignal` y `completionSignal` tienen prioridad sobre la ausencia:
 * si el viaje fue aceptado o finalizado, una desaparición posterior nunca es
 * un rechazo.
 */
data class OfferPresenceObservation(
    val platform: HubPlatform,
    val visible: Boolean,
    val now: Long,
    val inProgressSignal: Boolean = false,
    val completionSignal: Boolean = false
)

sealed class RejectionDecision {
    data class Rejected(
        val platform: HubPlatform,
        val offerRef: String?,
        val evidence: String
    ) : RejectionDecision()

    data class Ignored(val reason: String) : RejectionDecision()

    object None : RejectionDecision()
}

/**
 * Adaptador específico de cada plataforma. La lógica común (identidad, guardas
 * de viaje aceptado/finalizado, deduplicación) vive en [OfferRejectionDetector].
 */
interface PlatformRejectionStrategy {
    val platform: HubPlatform

    /**
     * Uber puede inferir el rechazo cuando la oferta desaparece de forma
     * sostenida. DiDi y Cabify siguen requiriendo una señal explícita de clic.
     */
    val allowsPresenceFallback: Boolean

    fun matchesClick(click: RejectionClick): Boolean
}

object UberRejectionStrategy : PlatformRejectionStrategy {
    override val platform = HubPlatform.UBER
    override val allowsPresenceFallback = true
    override fun matchesClick(click: RejectionClick): Boolean =
        hasExplicitXMarker(click) ||
            hasTextMarker(click, UBER_TEXT_MARKERS) ||
            hasResourceMarker(click, UBER_RESOURCE_MARKERS)
}

object DiDiRejectionStrategy : PlatformRejectionStrategy {
    override val platform = HubPlatform.DIDI
    override val allowsPresenceFallback = false
    override fun matchesClick(click: RejectionClick): Boolean =
        hasExplicitXMarker(click) ||
            hasTextMarker(click, DIDI_TEXT_MARKERS) ||
            hasResourceMarker(click, DIDI_RESOURCE_MARKERS)
}

object CabifyRejectionStrategy : PlatformRejectionStrategy {
    override val platform = HubPlatform.CABIFY
    override val allowsPresenceFallback = false
    override fun matchesClick(click: RejectionClick): Boolean =
        hasExplicitXMarker(click) ||
            hasTextMarker(click, CABIFY_TEXT_MARKERS) ||
            hasResourceMarker(click, CABIFY_RESOURCE_MARKERS)
}

/**
 * Resuelve la plataforma a partir del paquete de la app del conductor.
 * No usa "driver" como comodín ni admite variantes de pasajero/eats.
 */
fun hubPlatformForPackage(packageName: String): HubPlatform? {
    val pkg = packageName.lowercase(Locale.ROOT)
    if (pkg.contains("passenger") || pkg.contains("eats") || pkg.contains("rider") || pkg.contains("cliente")) {
        return null
    }
    return when {
        pkg.contains("uber") -> HubPlatform.UBER
        pkg.contains("indriver") || pkg.contains("indrive") -> HubPlatform.INDRIVE
        pkg.contains("aremo") -> null
        pkg.contains("didi") || pkg.contains("taxis99") || pkg.contains("didiglobal") -> HubPlatform.DIDI
        pkg.contains("cabify") -> HubPlatform.CABIFY
        else -> null
    }
}

/**
 * Detector común de rechazo (X) para Uber, DiDi y Cabify.
 * Soporta ofertas simultáneas por plataforma sin sobrescribir una plataforma con otra.
 */
class OfferRejectionDetector(
    strategies: List<PlatformRejectionStrategy> = listOf(
        UberRejectionStrategy,
        DiDiRejectionStrategy,
        CabifyRejectionStrategy
    ),
    private val absenceConfirmationMs: Long = 1_200L,
    private val minAbsenceObservations: Int = 2
) {
    private val strategies: Map<HubPlatform, PlatformRejectionStrategy> =
        strategies.associateBy { it.platform }

    private data class ActiveOffer(
        val platform: HubPlatform,
        val ref: String?,
        var absentSince: Long? = null,
        var absenceObservations: Int = 0
    )

    private val activeByPlatform = mutableMapOf<HubPlatform, ActiveOffer>()
    private var lastShownPlatform: HubPlatform? = null

    /**
     * Ofertas ya aceptadas o finalizadas. Protegen contra eventos tardíos que
     * lleguen con el mismo `offerRef` después de cerrar el ciclo.
     */
    private val closedOffers = mutableMapOf<String, Long>()
    private val closedTtlMs = 10 * 60_000L

    /** Registra la oferta que el HUB acaba de mostrar por plataforma sin borrar otras plataformas activas. */
    @Synchronized
    fun onOfferShown(platform: HubPlatform, offerRef: String?, now: Long = System.currentTimeMillis()) {
        val current = activeByPlatform[platform]
        if (current != null && current.ref == offerRef) {
            lastShownPlatform = platform
            return
        }
        activeByPlatform[platform] = ActiveOffer(platform = platform, ref = offerRef)
        lastShownPlatform = platform
    }

    /** La oferta fue aceptada: cualquier evento tardío de rechazo debe ignorarse. */
    @Synchronized
    fun onAccepted(
        platform: HubPlatform? = null,
        now: Long = System.currentTimeMillis(),
        offerRef: String? = null
    ) {
        if (platform == null) {
            activeByPlatform.values.forEach { entry ->
                entry.ref?.takeIf { it.isNotBlank() }?.let { closedOffers[it] = now }
            }
            activeByPlatform.clear()
            lastShownPlatform = null
        } else {
            val current = activeByPlatform[platform]
            // Si conocemos la identidad, no borrar otra oferta de la misma
            // plataforma que haya quedado pendiente detrás de la aceptada.
            if (current != null && (offerRef.isNullOrBlank() || current.ref == offerRef)) {
                activeByPlatform.remove(platform)?.let { entry ->
                    entry.ref?.takeIf { it.isNotBlank() }?.let { closedOffers[it] = now }
                }
            }
            if (lastShownPlatform == platform && !activeByPlatform.containsKey(platform)) {
                lastShownPlatform = activeByPlatform.keys.lastOrNull()
            }
        }
        closedOffers.entries.removeAll { now - it.value > closedTtlMs }
    }

    /** El viaje terminó: nunca puede convertirse en rechazado por un evento tardío. */
    @Synchronized
    fun onFinished(platform: HubPlatform? = null, now: Long = System.currentTimeMillis()) {
        onAccepted(platform, now)
    }

    @Synchronized
    fun onRejectionClick(
        click: RejectionClick,
        platform: HubPlatform? = null,
        fallbackOfferRef: String? = null,
        now: Long = System.currentTimeMillis()
    ): RejectionDecision {
        val resolved = platform
            ?: hubPlatformForPackage(click.packageName)
            ?: lastShownPlatform
            ?: activeByPlatform.keys.lastOrNull()
            ?: return RejectionDecision.Ignored("plataforma desconocida")

        val strategy = strategies[resolved]
            ?: return RejectionDecision.Ignored("plataforma sin estrategia")

        if (!strategy.matchesClick(click)) {
            return RejectionDecision.None
        }

        closedOffers.entries.removeAll { now - it.value > closedTtlMs }
        if (fallbackOfferRef != null && closedOffers.containsKey(fallbackOfferRef)) {
            return RejectionDecision.Ignored("oferta ya aceptada o finalizada")
        }

        val currentForPlatform = activeByPlatform[resolved]
        if (currentForPlatform == null) {
            if (fallbackOfferRef != null) {
                val created = ActiveOffer(platform = resolved, ref = fallbackOfferRef)
                activeByPlatform[resolved] = created
                return reject(created, "clic X (${describe(click)})", now)
            }
            return if (activeByPlatform.isNotEmpty()) {
                RejectionDecision.Ignored("clic de otra plataforma")
            } else {
                RejectionDecision.Ignored("sin oferta activa")
            }
        }

        if (currentForPlatform.ref != null && closedOffers.containsKey(currentForPlatform.ref)) {
            activeByPlatform.remove(resolved)
            return RejectionDecision.Ignored("oferta ya aceptada o finalizada")
        }

        return reject(currentForPlatform, "clic X (${describe(click)})", now)
    }

    @Synchronized
    fun onPresence(observation: OfferPresenceObservation): RejectionDecision {
        if (activeByPlatform.isEmpty()) {
            return RejectionDecision.Ignored("sin oferta activa")
        }
        val current = activeByPlatform[observation.platform]
            ?: return RejectionDecision.Ignored("presencia de otra plataforma")

        if (current.ref != null && closedOffers.containsKey(current.ref)) {
            activeByPlatform.remove(observation.platform)
            return RejectionDecision.Ignored("oferta ya aceptada o finalizada")
        }

        if (observation.inProgressSignal || observation.completionSignal) {
            activeByPlatform.remove(observation.platform)
            return RejectionDecision.Ignored("viaje aceptado o finalizado")
        }

        if (observation.visible) {
            current.absentSince = null
            current.absenceObservations = 0
            return RejectionDecision.Ignored("oferta visible")
        }

        if (current.absentSince == null) {
            current.absentSince = observation.now
        }
        current.absenceObservations++

        val absentFor = observation.now - (current.absentSince ?: observation.now)
        if (current.absenceObservations < minAbsenceObservations ||
            absentFor < absenceConfirmationMs
        ) {
            return RejectionDecision.Ignored("ausencia temporal")
        }

        val strategy = strategies[current.platform]
        if (strategy?.allowsPresenceFallback != true) {
            return RejectionDecision.Ignored("ausencia no concluyente")
        }

        return reject(current, "ausencia sostenida ${absentFor}ms", observation.now)
    }

    /** Solo para diagnóstico: referencia de la oferta que el detector considera activa. */
    @Synchronized
    fun activeRef(platform: HubPlatform? = null): String? =
        if (platform != null) {
            activeByPlatform[platform]?.ref
        } else {
            lastShownPlatform?.let { activeByPlatform[it]?.ref }
                ?: activeByPlatform.values.lastOrNull()?.ref
        }

    /** Solo para diagnóstico: plataforma de la oferta activa del detector. */
    @Synchronized
    fun activePlatform(): HubPlatform? =
        lastShownPlatform?.takeIf { activeByPlatform.containsKey(it) }
            ?: activeByPlatform.keys.lastOrNull()

    @Synchronized
    fun reset(platform: HubPlatform? = null) {
        if (platform == null) {
            activeByPlatform.clear()
            lastShownPlatform = null
        } else {
            activeByPlatform.remove(platform)
            if (lastShownPlatform == platform) {
                lastShownPlatform = activeByPlatform.keys.lastOrNull()
            }
        }
    }

    private fun reject(current: ActiveOffer, evidence: String, now: Long): RejectionDecision {
        activeByPlatform.remove(current.platform)
        if (lastShownPlatform == current.platform) {
            lastShownPlatform = activeByPlatform.keys.lastOrNull()
        }
        return RejectionDecision.Rejected(
            platform = current.platform,
            offerRef = current.ref,
            evidence = evidence
        )
    }

    private fun describe(click: RejectionClick): String = listOf(
        click.normalizedText,
        click.normalizedDescription,
        click.normalizedViewId
    ).filter { it.isNotBlank() }.joinToString(" / ")
}

private val EXACT_X_MARKERS = setOf("x", "✕", "×", "╳", "✖", "❌")

private val UBER_TEXT_MARKERS = listOf(
    "cerrar", "close", "dismiss", "descartar", "rechazar", "declinar",
    "decline", "omitir", "no gracias", "cancelar"
)

private val UBER_RESOURCE_MARKERS = listOf(
    "close", "dismiss", "reject", "decline", "cancel", "cross",
    "btn_close", "action_close", "icon_close", "close_button", "dismiss_button"
)

private val DIDI_TEXT_MARKERS = listOf(
    "rechazar", "recusar", "rejeitar", "declinar", "decline", "descartar",
    "omitir", "ignorar", "no gracias", "cerrar", "cancelar", "close", "dismiss", "skip"
)

private val DIDI_RESOURCE_MARKERS = listOf(
    "close", "dismiss", "reject", "decline", "cancel", "cross",
    "btn_close", "icon_close", "iv_close", "close_btn", "reject_btn",
    "btn_reject", "decline_btn", "skip_btn"
)

private val CABIFY_TEXT_MARKERS = listOf(
    "rechazar", "declinar", "decline", "descartar", "omitir", "ignorar",
    "no gracias", "cerrar", "cancelar", "cancel", "close", "dismiss", "skip"
)

private val CABIFY_RESOURCE_MARKERS = listOf(
    "close", "dismiss", "reject", "decline", "cancel", "cross",
    "btn_close", "icon_close", "close_button", "reject_button", "decline_button"
)

private fun hasExplicitXMarker(click: RejectionClick): Boolean =
    click.normalizedText in EXACT_X_MARKERS ||
        click.normalizedDescription in EXACT_X_MARKERS

private fun hasTextMarker(click: RejectionClick, markers: List<String>): Boolean {
    val text = click.normalizedText
    val desc = click.normalizedDescription
    return markers.any { marker ->
        text == marker || text.contains(marker) || desc == marker || desc.contains(marker)
    }
}

private fun hasResourceMarker(click: RejectionClick, markers: List<String>): Boolean {
    val resId = click.normalizedViewId
    if (resId.isBlank()) return false
    return markers.any { resId.contains(it) }
}
