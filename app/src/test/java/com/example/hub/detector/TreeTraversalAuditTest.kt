package com.example.hub.detector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TreeTraversalAuditTest {
    private fun completeBuilder() = TreeTraversalAuditBuilder(
        "com.ubercab.driver", "com.ubercab.driver",
        AccessibilitySnapshotSource.INTERACTIVE_WINDOW, true
    )

    @Test
    fun fullyVisitedTreeCanBeUsedAsStructuralEvidence() {
        val builder = completeBuilder()
        builder.recordNode(2)
        builder.recordChildRead(true)
        builder.recordChildRead(true)
        builder.recordNode(0)
        builder.recordNode(0)
        val audit = builder.build()
        assertEquals(3, audit.nodesVisited)
        assertEquals(2, audit.expectedChildren)
        assertEquals(2, audit.childReadsAttempted)
        assertEquals(2, audit.childrenRetrieved)
        assertTrue(audit.structuralTraversalComplete)
        assertTrue(audit.mayProveAbsence)
    }

    @Test
    fun inaccessibleChildMakesTreeIncomplete() {
        val builder = completeBuilder()
        builder.recordNode(2)
        builder.recordChildRead(true)
        builder.recordChildRead(false)
        val audit = builder.build()
        assertEquals(1, audit.inaccessibleChildren)
        assertEquals(1, audit.readErrors)
        assertFalse(audit.mayProveAbsence)
    }

    @Test
    fun unattemptedChildrenRevealTruncatedTraversal() {
        val builder = completeBuilder()
        builder.recordNode(3)
        builder.recordChildRead(true)
        val audit = builder.build()
        assertEquals(3, audit.expectedChildren)
        assertEquals(1, audit.childReadsAttempted)
        assertFalse(audit.structuralTraversalComplete)
    }

    @Test
    fun depthLimitAndInterruptedTraversalCannotProveAbsence() {
        val depthLimited = completeBuilder()
        depthLimited.recordNode(0)
        depthLimited.recordDepthLimitHit()
        assertFalse(depthLimited.build().mayProveAbsence)

        val interrupted = completeBuilder()
        interrupted.recordNode(0)
        interrupted.recordTraversalInterrupted()
        assertFalse(interrupted.build().mayProveAbsence)
    }

    @Test
    fun fallbackOrWrongPackageCannotProveAbsence() {
        val fallback = TreeTraversalAuditBuilder(
            "com.ubercab.driver", "com.ubercab.driver",
            AccessibilitySnapshotSource.EVENT_FALLBACK, true
        )
        fallback.recordNode(0)
        assertFalse(fallback.build().mayProveAbsence)

        val wrongPackage = TreeTraversalAuditBuilder(
            "com.ubercab.driver", "com.android.systemui",
            AccessibilitySnapshotSource.INTERACTIVE_WINDOW, true
        )
        wrongPackage.recordNode(0)
        assertFalse(wrongPackage.build().mayProveAbsence)
    }

    @Test
    fun readFailureAndMissingRootCannotProveAbsence() {
        val failed = completeBuilder()
        failed.recordNode(0)
        failed.recordReadError()
        assertFalse(failed.build().mayProveAbsence)

        val missingRoot = TreeTraversalAuditBuilder(
            "com.ubercab.driver", null, AccessibilitySnapshotSource.NONE, false
        )
        assertFalse(missingRoot.build().mayProveAbsence)
    }

    @Test
    fun skippedNodeSubtreesAreNotMistakenForCompleteTraversal() {
        val builder = completeBuilder()
        builder.recordNode(0)
        builder.recordPackageFilteredNode()
        builder.recordViewIdFilteredNode()
        builder.recordText(candidate = true, relevant = false)
        val audit = builder.build()
        assertEquals(1, audit.nodesFilteredByPackage)
        assertEquals(1, audit.nodesFilteredByViewId)
        assertEquals(1, audit.textCandidates)
        assertEquals(0, audit.relevantTexts)
        assertFalse(audit.structuralTraversalComplete)
    }

    @Test
    fun textRelevanceFilteringAloneDoesNotHideTreeStructure() {
        val builder = completeBuilder()
        builder.recordNode(0)
        builder.recordText(candidate = true, relevant = false)
        val audit = builder.build()
        assertEquals(1, audit.textCandidates)
        assertEquals(0, audit.relevantTexts)
        assertTrue(audit.structuralTraversalComplete)
    }
}
