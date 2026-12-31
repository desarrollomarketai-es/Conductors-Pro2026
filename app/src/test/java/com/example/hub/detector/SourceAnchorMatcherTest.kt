package com.example.hub.detector

import org.junit.Assert.assertEquals
import org.junit.Test

class SourceAnchorMatcherTest {
    private val expected = "view=com.uber:id/offer|class=android.widget.FrameLayout|path=0.2.1"

    @Test
    fun exactAnchorConfirmsSameStructuralNode() {
        assertEquals(SourceAnchorMatch(exact = true, stable = true),
            SourceAnchorMatcher.match(expected, expected))
    }

    @Test
    fun shiftedPathIsStableCandidateButNotExactPresence() {
        val shifted = "view=com.uber:id/offer|class=android.widget.FrameLayout|path=0.3.1"
        assertEquals(SourceAnchorMatch(exact = false, stable = true),
            SourceAnchorMatcher.match(expected, shifted))
    }

    @Test
    fun differentViewOrClassDoesNotMatchStableIdentity() {
        val different = "view=com.uber:id/button|class=android.widget.Button|path=0.2.1"
        assertEquals(SourceAnchorMatch(exact = false, stable = false),
            SourceAnchorMatcher.match(expected, different))
    }

    @Test
    fun blankAnchorsNeverConfirmPresenceOrBlockAbsence() {
        assertEquals(SourceAnchorMatch(exact = false, stable = false),
            SourceAnchorMatcher.match("", expected))
        assertEquals(SourceAnchorMatch(exact = false, stable = false),
            SourceAnchorMatcher.match(expected, ""))
    }
}
