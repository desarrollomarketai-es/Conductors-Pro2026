package com.example.hub.detector

import com.example.hub.model.CaptureMethod
import com.example.hub.model.HubPlatform

/**
 * Única compuerta de admisión entre los detectores y la persistencia/UI.
 *
 * La identidad es la instancia de señal en la ventana fuente, nunca la firma
 * funcional de la oferta. El adaptador debe entregar un sourceSignalId estable
 * durante toda la vida visible de esa señal (p. ej. ventana + nodo/slot fuente).
 *
 * No se libera por timeout, cierre del HUB ni por una captura UNKNOWN.
 */
enum class SourceSignalState { VISIBLE, ABSENT, UNKNOWN }

enum class CentralOfferDecision {
    ADMIT_NEW_INSTANCE,
    SUPPRESS_ALREADY_VISIBLE,
    RELEASED_AFTER_CONFIRMED_ABSENCE,
    IGNORE_UNKNOWN,
    INVALID_IDENTITY
}

data class CentralOfferObservation(
    val platform: HubPlatform,
    val sourceSignalId: String,
    val signature: OfferPresenceSignature?,
    val state: SourceSignalState,
    val snapshotId: String,
    val treeComplete: Boolean,
    val captureMethod: CaptureMethod? = null,
    /** False for a detector presence signal that has not yielded a parsed offer yet. */
    val offerAdmitted: Boolean = true
)

data class CentralOfferPresence(
    val platform: HubPlatform,
    val sourceSignalId: String,
    val signature: OfferPresenceSignature?,
    val consecutiveAbsentSnapshots: Int,
    val lastSnapshotId: String,
    val captureMethod: CaptureMethod?,
    val offerAdmitted: Boolean
)

class CentralOfferEvaluator(
    private val requiredAbsentSnapshots: Int = 2
) {
    init { require(requiredAbsentSnapshots >= 1) }

    private data class ActiveSignal(
        var signature: OfferPresenceSignature?,
        var captureMethod: CaptureMethod?,
        var offerAdmitted: Boolean = true,
        var absentSnapshots: Int = 0,
        var lastSnapshotId: String = ""
    )

    private val active = mutableMapOf<HubPlatform, MutableMap<String, ActiveSignal>>()
    // Every detector-specific ID observed for the same live offer resolves to
    // one canonical instance, so later ABSENT/UNKNOWN snapshots from either
    // detector update and release that same instance.
    private val aliases = mutableMapOf<HubPlatform, MutableMap<String, String>>()

    @Synchronized
    fun evaluate(observation: CentralOfferObservation): CentralOfferDecision {
        val id = observation.sourceSignalId.trim()
        if (id.isEmpty() || observation.snapshotId.isBlank()) {
            return CentralOfferDecision.INVALID_IDENTITY
        }
        val platformSignals = active.getOrPut(observation.platform) { linkedMapOf() }
        val platformAliases = aliases.getOrPut(observation.platform) { linkedMapOf() }
        var canonicalId = platformAliases[id] ?: id
        var current = platformSignals[canonicalId]
        if (current == null && canonicalId != id) {
            platformAliases.remove(id)
            canonicalId = id
        }

        // Resolver el cambio de path para TODOS los estados, no solo VISIBLE.
        // De lo contrario, ABSENT con el path nuevo no incrementaría la ausencia
        // de la instancia original y dejaría una identidad activa huérfana.
        if (current == null) {
            // Accessibility, OCR y otros detectores pueden asignar IDs estructurales
            // distintos a la misma tarjeta visible. La firma comercial exacta actúa
            // como correlación entre fuentes, nunca como sustituto del ciclo de vida:
            // solo se compara contra instancias que siguen activas en esta plataforma.
            val signature = observation.signature
            val signatureMatches = if (observation.state == SourceSignalState.VISIBLE && signature != null) {
                platformSignals.entries.filter { (_, signal) ->
                    signal.signature == signature &&
                        observation.captureMethod != null && signal.captureMethod != null &&
                        observation.captureMethod != signal.captureMethod
                }
            } else emptyList()
            val primaryFallbackMatches = when {
                observation.state == SourceSignalState.VISIBLE &&
                    !observation.offerAdmitted &&
                    observation.captureMethod == CaptureMethod.ACCESSIBILITY ->
                    platformSignals.entries.filter { it.value.captureMethod == CaptureMethod.OCR }
                observation.state == SourceSignalState.VISIBLE &&
                    observation.offerAdmitted &&
                    observation.captureMethod == CaptureMethod.OCR ->
                    platformSignals.entries.filter {
                        it.value.captureMethod == CaptureMethod.ACCESSIBILITY && !it.value.offerAdmitted
                    }
                else -> emptyList()
            }
            val structuralMatches = platformSignals.entries.filter { (activeId, _) ->
                SourceAnchorMatcher.matchSignalIds(activeId, id).stable
            }
            val matches = (signatureMatches + primaryFallbackMatches + structuralMatches).distinctBy { it.key }
            if (matches.size == 1) {
                canonicalId = matches.single().key
                current = matches.single().value
                if (id != canonicalId) platformAliases[id] = canonicalId
            } else if (matches.size > 1) {
                return when (observation.state) {
                    SourceSignalState.VISIBLE -> CentralOfferDecision.SUPPRESS_ALREADY_VISIBLE
                    SourceSignalState.ABSENT, SourceSignalState.UNKNOWN -> CentralOfferDecision.IGNORE_UNKNOWN
                }
            }
        }

        return when (observation.state) {
            SourceSignalState.UNKNOWN -> {
                current?.apply {
                    absentSnapshots = 0
                    lastSnapshotId = observation.snapshotId
                }
                CentralOfferDecision.IGNORE_UNKNOWN
            }
            SourceSignalState.ABSENT -> {
                if (!observation.treeComplete) {
                    current?.apply {
                        absentSnapshots = 0
                        lastSnapshotId = observation.snapshotId
                    }
                    CentralOfferDecision.IGNORE_UNKNOWN
                } else if (current == null) {
                    CentralOfferDecision.RELEASED_AFTER_CONFIRMED_ABSENCE
                } else if (current.lastSnapshotId == observation.snapshotId) {
                    CentralOfferDecision.SUPPRESS_ALREADY_VISIBLE
                } else {
                    current.lastSnapshotId = observation.snapshotId
                    current.absentSnapshots++
                    if (current.absentSnapshots >= requiredAbsentSnapshots) {
                        platformSignals.remove(canonicalId)
                        platformAliases.entries.removeAll { it.key == canonicalId || it.value == canonicalId }
                        if (platformSignals.isEmpty()) active.remove(observation.platform)
                        if (platformAliases.isEmpty()) aliases.remove(observation.platform)
                        CentralOfferDecision.RELEASED_AFTER_CONFIRMED_ABSENCE
                    } else {
                        CentralOfferDecision.SUPPRESS_ALREADY_VISIBLE
                    }
                }
            }
            SourceSignalState.VISIBLE -> {
                val signature = observation.signature
                if (signature != null && signature.platform != observation.platform) {
                    return CentralOfferDecision.INVALID_IDENTITY
                }
                if (!observation.treeComplete) {
                    current?.apply {
                        absentSnapshots = 0
                        lastSnapshotId = observation.snapshotId
                    }
                    return CentralOfferDecision.IGNORE_UNKNOWN
                }
                if (current == null) {
                    platformSignals[id] = ActiveSignal(
                        signature = signature,
                        captureMethod = observation.captureMethod,
                        offerAdmitted = observation.offerAdmitted,
                        lastSnapshotId = observation.snapshotId
                    )
                    platformAliases.remove(id)
                    if (observation.offerAdmitted) CentralOfferDecision.ADMIT_NEW_INSTANCE
                    else CentralOfferDecision.SUPPRESS_ALREADY_VISIBLE
                } else {
                    current.signature = signature ?: current.signature
                    if (observation.captureMethod == CaptureMethod.ACCESSIBILITY || current.captureMethod == null) {
                        current.captureMethod = observation.captureMethod
                    }
                    current.absentSnapshots = 0
                    current.lastSnapshotId = observation.snapshotId
                    val blockedByPrimaryPresence =
                        observation.offerAdmitted &&
                            observation.captureMethod == CaptureMethod.OCR &&
                            current.captureMethod == CaptureMethod.ACCESSIBILITY &&
                            !current.offerAdmitted
                    if (blockedByPrimaryPresence) {
                        CentralOfferDecision.SUPPRESS_ALREADY_VISIBLE
                    } else if (observation.offerAdmitted && !current.offerAdmitted) {
                        current.offerAdmitted = true
                        CentralOfferDecision.ADMIT_NEW_INSTANCE
                    } else {
                        CentralOfferDecision.SUPPRESS_ALREADY_VISIBLE
                    }
                }
            }
        }
    }

    /**
     * Restaura una señal que Room conserva activa tras reiniciar el proceso.
     * No restaura snapshots ni ausencias: vuelve a exigir dos observaciones
     * completas nuevas antes de poder liberarla.
     */
    @Synchronized
    fun restoreActive(
        platform: HubPlatform,
        sourceSignalId: String,
        signature: OfferPresenceSignature? = null,
        captureMethod: CaptureMethod? = if (sourceSignalId.startsWith("ocr|")) CaptureMethod.OCR else CaptureMethod.ACCESSIBILITY,
        offerAdmitted: Boolean = true
    ): Boolean {
        val id = sourceSignalId.trim()
        if (id.isEmpty()) return false
        val signals = active.getOrPut(platform) { linkedMapOf() }
        if (id in signals) return false
        signals[id] = ActiveSignal(signature = signature, captureMethod = captureMethod, offerAdmitted = offerAdmitted)
        return true
    }

    @Synchronized
    fun activeSignals(platform: HubPlatform): List<CentralOfferPresence> =
        active[platform]?.map { (id, signal) ->
            CentralOfferPresence(
                platform = platform,
                sourceSignalId = id,
                signature = signal.signature,
                consecutiveAbsentSnapshots = signal.absentSnapshots,
                lastSnapshotId = signal.lastSnapshotId,
                captureMethod = signal.captureMethod,
                offerAdmitted = signal.offerAdmitted
            )
        }.orEmpty()

    @Synchronized
    fun canonicalSignalId(platform: HubPlatform, sourceSignalId: String): String {
        val id = sourceSignalId.trim()
        return aliases[platform]?.get(id) ?: id
    }

    /** True while at least one live offer instance was admitted from Accessibility. */
    @Synchronized
    fun hasActiveAccessibilitySignal(platform: HubPlatform): Boolean =
        active[platform]?.values?.any { it.captureMethod == CaptureMethod.ACCESSIBILITY } == true

    @Synchronized
    fun clear() { active.clear(); aliases.clear() }
}
