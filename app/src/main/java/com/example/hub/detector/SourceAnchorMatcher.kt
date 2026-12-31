package com.example.hub.detector

/**
 * Compara anclas estructurales de Accessibility sin usar tarifa ni texto comercial.
 * Una coincidencia estable sin path impide inferir ausencia, pero no confirma
 * que sea exactamente el mismo nodo.
 */
internal data class SourceAnchorMatch(
    val exact: Boolean,
    val stable: Boolean
)

internal object SourceAnchorMatcher {
    fun match(expectedAnchor: String, candidateAnchor: String): SourceAnchorMatch {
        if (expectedAnchor.isBlank() || candidateAnchor.isBlank()) {
            return SourceAnchorMatch(exact = false, stable = false)
        }
        val expectedStable = expectedAnchor.substringBefore("|path=")
        val candidateStable = candidateAnchor.substringBefore("|path=")
        val stableMatch = expectedStable.isNotBlank() && expectedStable == candidateStable
        return SourceAnchorMatch(
            exact = expectedAnchor == candidateAnchor,
            stable = stableMatch
        )
    }
}
