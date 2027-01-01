package com.example.hub.detector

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
    val treeComplete: Boolean
)

data class CentralOfferPresence(
    val platform: HubPlatform,
    val sourceSignalId: String,
    val signature: OfferPresenceSignature?,
    val consecutiveAbsentSnapshots: Int,
    val lastSnapshotId: String
)

class CentralOfferEvaluator(
    private val requiredAbsentSnapshots: Int = 2
) {
    init { require(requiredAbsentSnapshots >= 1) }

    private data class ActiveSignal(
        var signature: OfferPresenceSignature?,
        var absentSnapshots: Int = 0,
        var lastSnapshotId: String = ""
    )

    private val active = mutableMapOf<HubPlatform, MutableMap<String, ActiveSignal>>()

    @Synchronized
    fun evaluate(observation: CentralOfferObservation): CentralOfferDecision {
        val id = observation.sourceSignalId.trim()
        if (id.isEmpty() || observation.snapshotId.isBlank()) {
            return CentralOfferDecision.INVALID_IDENTITY
        }
        val platformSignals = active.getOrPut(observation.platform) { linkedMapOf() }
        var current = platformSignals[id]
        if (current == null && observation.state == SourceSignalState.VISIBLE) {
            // Un mismo nodo fuente puede cambiar de path cuando Android reordena
            // hijos. Si paquete, ventana y ancla estable coinciden, sigue siendo
            // la misma instancia visible y no debe abrirse una segunda oferta.
            val structuralMatches = platformSignals.entries.filter { (activeId, _) ->
                SourceAnchorMatcher.matchSignalIds(activeId, id).stable
            }
            if (structuralMatches.size == 1) {
                current = structuralMatches.single().value
            } else if (structuralMatches.size > 1) {
                // Identidad ambigua: fail closed antes que apilar otra ventana.
                return CentralOfferDecision.SUPPRESS_ALREADY_VISIBLE
            }
        }

        return when (observation.state) {
            SourceSignalState.UNKNOWN -> {
                // Una lectura incompleta no es ausencia y rompe la secuencia.
                current?.apply {
                    absentSnapshots = 0
                    lastSnapshotId = observation.snapshotId
                }
                CentralOfferDecision.IGNORE_UNKNOWN
            }
            SourceSignalState.ABSENT -> {
                // ABSENT solo es válido con evidencia estructural completa.
                if (!observation.treeComplete) {
                    current?.apply {
                        absentSnapshots = 0
                        lastSnapshotId = observation.snapshotId
                    }
                    CentralOfferDecision.IGNORE_UNKNOWN
                } else if (current == null) {
                    CentralOfferDecision.RELEASED_AFTER_CONFIRMED_ABSENCE
                } else if (current.lastSnapshotId == observation.snapshotId) {
                    // Reprocesar el mismo snapshot/evento no constituye una
                    // segunda observación independiente de ausencia.
                    CentralOfferDecision.SUPPRESS_ALREADY_VISIBLE
                } else {
                    current.lastSnapshotId = observation.snapshotId
                    current.absentSnapshots++
                    if (current.absentSnapshots >= requiredAbsentSnapshots) {
                        platformSignals.remove(id)
                        if (platformSignals.isEmpty()) active.remove(observation.platform)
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
                    platformSignals[id] = ActiveSignal(signature, lastSnapshotId = observation.snapshotId)
                    CentralOfferDecision.ADMIT_NEW_INSTANCE
                } else {
                    // La misma identidad estructural sigue visible. La firma
                    // comercial es solo metadato opcional y jamás decide admisión.
                    current.signature = signature ?: current.signature
                    current.absentSnapshots = 0
                    current.lastSnapshotId = observation.snapshotId
                    CentralOfferDecision.SUPPRESS_ALREADY_VISIBLE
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
    fun restoreActive(platform: HubPlatform, sourceSignalId: String): Boolean {
        val id = sourceSignalId.trim()
        if (id.isEmpty()) return false
        val signals = active.getOrPut(platform) { linkedMapOf() }
        if (id in signals) return false
        signals[id] = ActiveSignal(signature = null)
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
                lastSnapshotId = signal.lastSnapshotId
            )
        }.orEmpty()

    @Synchronized
    fun clear() { active.clear() }
}
