package com.example.hub.detector

/**
 * Describes where a source-app accessibility snapshot came from.
 * EVENT_FALLBACK is intentionally distinguishable from a recovered window tree.
 */
enum class AccessibilitySnapshotSource {
    INTERACTIVE_WINDOW,
    ACTIVE_WINDOW,
    EVENT_SOURCE,
    EVENT_FALLBACK,
    NONE
}

/**
 * Structural facts collected while traversing one accessibility tree.
 * This records evidence quality; it does not itself classify offer visibility.
 */
data class TreeTraversalAudit(
    val expectedPackage: String,
    val observedPackage: String?,
    val source: AccessibilitySnapshotSource,
    val rootRecovered: Boolean,
    val nodesVisited: Int,
    val expectedChildren: Int,
    val childReadsAttempted: Int,
    val childrenRetrieved: Int,
    val inaccessibleChildren: Int,
    val readErrors: Int,
    val depthLimitHits: Int,
    val traversalInterrupted: Boolean,
    val nodesFilteredByPackage: Int,
    val nodesFilteredByViewId: Int,
    val textCandidates: Int,
    val relevantTexts: Int
) {
    val packageMatches: Boolean
        get() = expectedPackage.isNotBlank() &&
            observedPackage?.trim()?.equals(expectedPackage.trim(), ignoreCase = true) == true

    /**
     * Any skipped node subtree is conservatively incomplete. Text-level
     * relevance filtering is separate and does not hide tree structure.
     */
    val structuralTraversalComplete: Boolean
        get() = rootRecovered &&
            packageMatches &&
            source != AccessibilitySnapshotSource.EVENT_FALLBACK &&
            source != AccessibilitySnapshotSource.NONE &&
            nodesVisited > 0 &&
            readErrors == 0 &&
            inaccessibleChildren == 0 &&
            depthLimitHits == 0 &&
            !traversalInterrupted &&
            nodesFilteredByPackage == 0 &&
            nodesFilteredByViewId == 0 &&
            childReadsAttempted == expectedChildren &&
            childrenRetrieved == expectedChildren

    val mayProveAbsence: Boolean
        get() = structuralTraversalComplete
}

/** Mutable accumulator for a single traversal, not shared between threads. */
class TreeTraversalAuditBuilder(
    private val expectedPackage: String,
    private val observedPackage: String?,
    private val source: AccessibilitySnapshotSource,
    private val rootRecovered: Boolean
) {
    private var nodesVisited = 0
    private var expectedChildren = 0
    private var childReadsAttempted = 0
    private var childrenRetrieved = 0
    private var inaccessibleChildren = 0
    private var readErrors = 0
    private var depthLimitHits = 0
    private var traversalInterrupted = false
    private var nodesFilteredByPackage = 0
    private var nodesFilteredByViewId = 0
    private var textCandidates = 0
    private var relevantTexts = 0

    fun recordNode(childCount: Int) {
        if (childCount < 0) {
            readErrors++
            traversalInterrupted = true
            return
        }
        nodesVisited++
        expectedChildren += childCount
    }

    /** Call exactly once for every child index attempted. */
    fun recordChildRead(retrieved: Boolean) {
        childReadsAttempted++
        if (retrieved) childrenRetrieved++ else {
            inaccessibleChildren++
            readErrors++
        }
    }

    fun recordReadError() { readErrors++ }

    fun recordDepthLimitHit() {
        depthLimitHits++
        traversalInterrupted = true
    }

    fun recordTraversalInterrupted() { traversalInterrupted = true }
    fun recordPackageFilteredNode() { nodesFilteredByPackage++ }
    fun recordViewIdFilteredNode() { nodesFilteredByViewId++ }

    fun recordText(candidate: Boolean, relevant: Boolean) {
        if (candidate) textCandidates++
        if (relevant) relevantTexts++
    }

    fun build(): TreeTraversalAudit = TreeTraversalAudit(
        expectedPackage, observedPackage, source, rootRecovered,
        nodesVisited, expectedChildren, childReadsAttempted, childrenRetrieved,
        inaccessibleChildren, readErrors, depthLimitHits, traversalInterrupted,
        nodesFilteredByPackage, nodesFilteredByViewId, textCandidates, relevantTexts
    )
}
