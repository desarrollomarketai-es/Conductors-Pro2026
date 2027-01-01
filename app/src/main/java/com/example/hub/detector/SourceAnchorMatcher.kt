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
    /**
     * Matches two persisted Accessibility signal IDs by their stable source slot.
     * Android may reorder siblings while the same offer card remains visible.
     */
    fun matchSignalIds(expectedSignalId: String, candidateSignalId: String): SourceAnchorMatch {
        fun parts(value: String): Triple<String, String, String>? {
            val packageName = value.substringAfter("pkg=", "").substringBefore("|")
            val windowId = value.substringAfter("|window=", "").substringBefore("|")
            if (packageName.isBlank() || windowId.isBlank()) return null
            val anchor = value.substringAfter("|window=$windowId|", "")
            if (anchor.isBlank()) return null
            return Triple(packageName, windowId, anchor)
        }

        val expected = parts(expectedSignalId)
            ?: return SourceAnchorMatch(exact = false, stable = false)
        val candidate = parts(candidateSignalId)
            ?: return SourceAnchorMatch(exact = false, stable = false)
        if (expected.first != candidate.first || expected.second != candidate.second) {
            return SourceAnchorMatch(exact = false, stable = false)
        }
        return match(expected.third, candidate.third)
    }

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
