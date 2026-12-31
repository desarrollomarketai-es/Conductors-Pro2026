package com.example.hub.detector

import com.example.hub.model.HubPlatform
import kotlin.math.round

/**
 * JVM-only contract for separating source-offer presence from HUB presentation.
 *
 * This coordinator is intentionally not wired into Android services yet. It
 * provides a deterministic contract that can be exercised with synthetic
 * observations before changing the live capture path.
 */
data class OfferPresenceSignature(
    val platform: HubPlatform,
    val fareCents: Long,
    val normalizedOrigin: String,
    val normalizedDestination: String
) {
    companion object {
        fun create(
            platform: HubPlatform,
            fare: Double,
            origin: String?,
            destination: String?
        ): OfferPresenceSignature? {
            val normalizedOrigin = OfferTextNormalizer.normalizeAddress(origin)
            val normalizedDestination = OfferTextNormalizer.normalizeAddress(destination)
            if (normalizedOrigin.isBlank() || normalizedDestination.isBlank()) return null
            if (!fare.isFinite() || fare < 0.0) return null
            return OfferPresenceSignature(
                platform = platform,
                fareCents = round(fare * 100.0).toLong(),
                normalizedOrigin = normalizedOrigin,
                normalizedDestination = normalizedDestination
            )
        }
    }
}

enum class PresenceAdmission {
    ADMITTED_NEW_INSTANCE,
    SUPPRESSED_SAME_VISIBLE_INSTANCE,
    BLOCKED_DIFFERENT_INSTANCE_UNTIL_ABSENCE,
    INVALID_SIGNATURE
}

data class PresenceSnapshot(
    val signature: OfferPresenceSignature,
    val sourceRef: String?,
    val hubDismissed: Boolean,
    val consecutiveAbsentObservations: Int
)

/**
 * Tracks one source-app offer instance per platform.
 *
 * Dismissing the HUB changes only the presentation flag. It does not release
 * source presence. A new instance with an identical signature is admissible
 * only after two explicit source-screen absence observations.
 *
 * No wall-clock timeout is used to infer disappearance.
 */
class OfferPresenceCoordinator(
    private val requiredAbsentObservations: Int = 2
) {
    init {
        require(requiredAbsentObservations >= 1)
    }

    private data class ActivePresence(
        val signature: OfferPresenceSignature,
        var sourceRef: String?,
        var hubDismissed: Boolean = false,
        var absentObservations: Int = 0
    )

    private val active = mutableMapOf<HubPlatform, ActivePresence>()

    @Synchronized
    fun observeVisible(
        platform: HubPlatform,
        signature: OfferPresenceSignature?,
        sourceRef: String? = null
    ): PresenceAdmission {
        if (signature == null || signature.platform != platform) {
            return PresenceAdmission.INVALID_SIGNATURE
        }

        val current = active[platform]
        if (current == null) {
            active[platform] = ActivePresence(signature, sourceRef)
            return PresenceAdmission.ADMITTED_NEW_INSTANCE
        }

        if (current.signature == signature) {
            current.absentObservations = 0
            // Preserve the first source identity. Accessibility/OCR capture IDs may
            // change on every poll and must not replace the offer instance reference.
            if (current.sourceRef.isNullOrBlank() && !sourceRef.isNullOrBlank()) {
                current.sourceRef = sourceRef
            }
            return PresenceAdmission.SUPPRESSED_SAME_VISIBLE_INSTANCE
        }

        // A different signature cannot silently overwrite an instance that has
        // not yet been proven absent from the source app.
        return PresenceAdmission.BLOCKED_DIFFERENT_INSTANCE_UNTIL_ABSENCE
    }

    /**
     * Records an explicit source-screen observation that no offer is present.
     * A visible offer observation resets this counter.
     */
    @Synchronized
    fun observeAbsent(platform: HubPlatform): Boolean {
        val current = active[platform] ?: return false
        current.absentObservations++
        if (current.absentObservations < requiredAbsentObservations) return false
        active.remove(platform)
        return true
    }

    /**
     * An inconclusive source read interrupts the consecutive-absence sequence.
     * It never releases the active offer and never counts as absence.
     */
    @Synchronized
    fun observeUnknown(platform: HubPlatform) {
        active[platform]?.absentObservations = 0
    }

    /**
     * HUB close/dismiss is not source-app disappearance. Preserve the active
     * source instance and its identity until explicit absence is observed.
     */
    @Synchronized
    fun onHubDismissed(platform: HubPlatform, sourceRef: String? = null): Boolean {
        val current = active[platform] ?: return false
        if (!sourceRef.isNullOrBlank() &&
            !current.sourceRef.isNullOrBlank() &&
            current.sourceRef != sourceRef
        ) return false
        current.hubDismissed = true
        return true
    }

    @Synchronized
    fun snapshot(platform: HubPlatform): PresenceSnapshot? =
        active[platform]?.let {
            PresenceSnapshot(
                signature = it.signature,
                sourceRef = it.sourceRef,
                hubDismissed = it.hubDismissed,
                consecutiveAbsentObservations = it.absentObservations
            )
        }

    @Synchronized
    fun clear(platform: HubPlatform) {
        active.remove(platform)
    }

    @Synchronized
    fun clearAll() {
        active.clear()
    }
}
