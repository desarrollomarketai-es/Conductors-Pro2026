package com.example.hub.detector

/**
 * Platform-neutral evidence supplied by the Android Accessibility adapter.
 *
 * A missing/partial tree is UNKNOWN. ABSENT requires a positively identified
 * source-app window and an explicit non-offer screen signal; absence of offer
 * keywords alone is deliberately insufficient.
 */
data class SourceWindowEvidence(
    val expectedPackage: String,
    val observedPackage: String?,
    val sourceWindowRecovered: Boolean,
    val treeComplete: Boolean,
    val authenticOfferDetected: Boolean,
    val explicitNonOfferScreenDetected: Boolean,
    val readFailed: Boolean = false
)

enum class SourceOfferVisibility {
    VISIBLE,
    ABSENT,
    UNKNOWN
}

object SourceOfferVisibilityClassifier {
    fun classify(evidence: SourceWindowEvidence): SourceOfferVisibility {
        if (evidence.expectedPackage.isBlank()) return SourceOfferVisibility.UNKNOWN
        if (evidence.readFailed || !evidence.sourceWindowRecovered) {
            return SourceOfferVisibility.UNKNOWN
        }
        val observed = evidence.observedPackage?.lowercase()?.trim().orEmpty()
        val expected = evidence.expectedPackage.lowercase().trim()
        if (observed != expected) return SourceOfferVisibility.UNKNOWN
        if (!evidence.treeComplete) return SourceOfferVisibility.UNKNOWN

        // Positive evidence wins: never call a screen absent if offer evidence
        // is simultaneously present or the screen classifier is ambiguous.
        if (evidence.authenticOfferDetected) return SourceOfferVisibility.VISIBLE
        if (evidence.explicitNonOfferScreenDetected) return SourceOfferVisibility.ABSENT
        return SourceOfferVisibility.UNKNOWN
    }
}
