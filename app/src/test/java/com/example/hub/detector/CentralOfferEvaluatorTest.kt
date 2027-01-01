package com.example.hub.detector

import com.example.hub.model.CaptureMethod
import com.example.hub.model.HubPlatform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CentralOfferEvaluatorTest {
    private val evaluator = CentralOfferEvaluator()
    private val signature = OfferPresenceSignature.create(
        HubPlatform.UBER, 4500.0, "Av. Corrientes 1234", "Palermo"
    )!!

    private fun observation(
        state: SourceSignalState,
        snapshot: String,
        id: String = "uber-window-7:offer-slot-A",
        complete: Boolean = true,
        value: OfferPresenceSignature? = signature,
        method: CaptureMethod = CaptureMethod.ACCESSIBILITY
    ) = CentralOfferObservation(
        platform = HubPlatform.UBER,
        sourceSignalId = id,
        signature = value,
        state = state,
        snapshotId = snapshot,
        treeComplete = complete,
        captureMethod = method
    )

    @Test fun thousandRepeatedEventsAdmitOnlyOnce() {
        assertEquals(CentralOfferDecision.ADMIT_NEW_INSTANCE,
            evaluator.evaluate(observation(SourceSignalState.VISIBLE, "s0")))
        repeat(1000) { index ->
            assertEquals(CentralOfferDecision.SUPPRESS_ALREADY_VISIBLE,
                evaluator.evaluate(observation(SourceSignalState.VISIBLE, "s$index")))
        }
        assertEquals(1, evaluator.activeSignals(HubPlatform.UBER).size)
    }

    @Test fun hubDismissalIsNotAReleaseOperation() {
        evaluator.evaluate(observation(SourceSignalState.VISIBLE, "s0"))
        repeat(50) { index ->
            assertEquals(CentralOfferDecision.SUPPRESS_ALREADY_VISIBLE,
                evaluator.evaluate(observation(SourceSignalState.VISIBLE, "dismissed-$index")))
        }
        assertEquals(1, evaluator.activeSignals(HubPlatform.UBER).size)
    }

    @Test fun unknownOrIncompleteAbsenceNeverReleases() {
        evaluator.evaluate(observation(SourceSignalState.VISIBLE, "s0"))
        assertEquals(CentralOfferDecision.IGNORE_UNKNOWN,
            evaluator.evaluate(observation(SourceSignalState.ABSENT, "bad-absent", complete = false)))
        assertEquals(CentralOfferDecision.IGNORE_UNKNOWN,
            evaluator.evaluate(observation(SourceSignalState.UNKNOWN, "unknown")))
        assertEquals(1, evaluator.activeSignals(HubPlatform.UBER).size)
        assertEquals(0, evaluator.activeSignals(HubPlatform.UBER).single().consecutiveAbsentSnapshots)
    }

    @Test fun twoCompleteAbsentSnapshotsReleaseOnlyThatSignalInstance() {
        evaluator.evaluate(observation(SourceSignalState.VISIBLE, "s0"))
        assertEquals(CentralOfferDecision.SUPPRESS_ALREADY_VISIBLE,
            evaluator.evaluate(observation(SourceSignalState.ABSENT, "absent-1")))
        assertEquals(CentralOfferDecision.RELEASED_AFTER_CONFIRMED_ABSENCE,
            evaluator.evaluate(observation(SourceSignalState.ABSENT, "absent-2")))
        assertTrue(evaluator.activeSignals(HubPlatform.UBER).isEmpty())
        assertEquals(CentralOfferDecision.ADMIT_NEW_INSTANCE,
            evaluator.evaluate(observation(SourceSignalState.VISIBLE, "new-visible")))
    }

    @Test fun replayingSameAbsentSnapshotDoesNotCountTwice() {
        evaluator.evaluate(observation(SourceSignalState.VISIBLE, "s0"))
        assertEquals(CentralOfferDecision.SUPPRESS_ALREADY_VISIBLE,
            evaluator.evaluate(observation(SourceSignalState.ABSENT, "same-absent")))
        assertEquals(CentralOfferDecision.SUPPRESS_ALREADY_VISIBLE,
            evaluator.evaluate(observation(SourceSignalState.ABSENT, "same-absent")))
        assertEquals(1, evaluator.activeSignals(HubPlatform.UBER).single().consecutiveAbsentSnapshots)
        assertEquals(CentralOfferDecision.RELEASED_AFTER_CONFIRMED_ABSENCE,
            evaluator.evaluate(observation(SourceSignalState.ABSENT, "different-absent")))
    }

    @Test fun unknownBetweenAbsencesResetsConsecutiveCount() {
        evaluator.evaluate(observation(SourceSignalState.VISIBLE, "s0"))
        evaluator.evaluate(observation(SourceSignalState.ABSENT, "a1"))
        evaluator.evaluate(observation(SourceSignalState.UNKNOWN, "u"))
        assertEquals(CentralOfferDecision.SUPPRESS_ALREADY_VISIBLE,
            evaluator.evaluate(observation(SourceSignalState.ABSENT, "a2")))
        assertEquals(1, evaluator.activeSignals(HubPlatform.UBER).single().consecutiveAbsentSnapshots)
    }

    @Test fun sameSignatureAcrossSignalIdsCorrelatesAndReleasedSignalCanReturn() {
        evaluator.evaluate(observation(SourceSignalState.VISIBLE, "a0", id = "signal-A"))
        assertEquals(CentralOfferDecision.SUPPRESS_ALREADY_VISIBLE,
            evaluator.evaluate(observation(SourceSignalState.VISIBLE, "b0", id = "signal-B", method = CaptureMethod.OCR)))
        assertEquals(1, evaluator.activeSignals(HubPlatform.UBER).size)
        evaluator.evaluate(observation(SourceSignalState.ABSENT, "a1", id = "signal-A"))
        evaluator.evaluate(observation(SourceSignalState.ABSENT, "a2", id = "signal-A"))
        assertTrue(evaluator.activeSignals(HubPlatform.UBER).isEmpty())
        assertEquals(CentralOfferDecision.ADMIT_NEW_INSTANCE,
            evaluator.evaluate(observation(SourceSignalState.VISIBLE, "a3", id = "signal-A")))
    }

    @Test fun shiftedAccessibilityPathDoesNotAdmitTheSameVisibleOfferTwice() {
        val firstId = "pkg=com.ubercab.driver|window=7|view=com.uber:id/offer|class=android.widget.FrameLayout|path=0.2.1"
        val shiftedId = "pkg=com.ubercab.driver|window=7|view=com.uber:id/offer|class=android.widget.FrameLayout|path=0.3.1"

        assertEquals(CentralOfferDecision.ADMIT_NEW_INSTANCE,
            evaluator.evaluate(observation(SourceSignalState.VISIBLE, "s0", id = firstId)))
        assertEquals(CentralOfferDecision.SUPPRESS_ALREADY_VISIBLE,
            evaluator.evaluate(observation(SourceSignalState.VISIBLE, "s1", id = shiftedId)))
        assertEquals(1, evaluator.activeSignals(HubPlatform.UBER).size)
        assertEquals(firstId, evaluator.activeSignals(HubPlatform.UBER).single().sourceSignalId)
    }

    @Test fun shiftedPathAbsenceReleasesTheOriginalSignalAfterTwoSnapshots() {
        val firstId = "pkg=com.ubercab.driver|window=7|view=com.uber:id/offer|class=android.widget.FrameLayout|path=0.2.1"
        val shiftedId = "pkg=com.ubercab.driver|window=7|view=com.uber:id/offer|class=android.widget.FrameLayout|path=0.3.1"

        assertEquals(CentralOfferDecision.ADMIT_NEW_INSTANCE,
            evaluator.evaluate(observation(SourceSignalState.VISIBLE, "visible-1", id = firstId)))
        assertEquals(CentralOfferDecision.SUPPRESS_ALREADY_VISIBLE,
            evaluator.evaluate(observation(SourceSignalState.ABSENT, "absent-1", id = shiftedId)))
        assertEquals(1, evaluator.activeSignals(HubPlatform.UBER).single().consecutiveAbsentSnapshots)
        assertEquals(CentralOfferDecision.RELEASED_AFTER_CONFIRMED_ABSENCE,
            evaluator.evaluate(observation(SourceSignalState.ABSENT, "absent-2", id = shiftedId)))
        assertTrue(evaluator.activeSignals(HubPlatform.UBER).isEmpty())
        assertEquals(CentralOfferDecision.ADMIT_NEW_INSTANCE,
            evaluator.evaluate(observation(SourceSignalState.VISIBLE, "visible-new", id = shiftedId)))
    }

    @Test fun shiftedPathUnknownResetsAbsenceOnOriginalSignal() {
        val firstId = "pkg=com.ubercab.driver|window=7|view=com.uber:id/offer|class=android.widget.FrameLayout|path=0.2.1"
        val shiftedId = "pkg=com.ubercab.driver|window=7|view=com.uber:id/offer|class=android.widget.FrameLayout|path=0.3.1"

        evaluator.evaluate(observation(SourceSignalState.VISIBLE, "visible-1", id = firstId))
        evaluator.evaluate(observation(SourceSignalState.ABSENT, "absent-1", id = shiftedId))
        assertEquals(CentralOfferDecision.IGNORE_UNKNOWN,
            evaluator.evaluate(observation(SourceSignalState.UNKNOWN, "unknown", id = shiftedId)))
        assertEquals(0, evaluator.activeSignals(HubPlatform.UBER).single().consecutiveAbsentSnapshots)
        assertEquals(CentralOfferDecision.SUPPRESS_ALREADY_VISIBLE,
            evaluator.evaluate(observation(SourceSignalState.ABSENT, "absent-2", id = shiftedId)))
    }

    @Test fun differentDetectorIdsForSameVisibleOfferAreCorrelatedCentrally() {
        assertEquals(CentralOfferDecision.ADMIT_NEW_INSTANCE,
            evaluator.evaluate(observation(SourceSignalState.VISIBLE, "accessibility-1", id = "accessibility-card-1")))
        assertEquals(CentralOfferDecision.SUPPRESS_ALREADY_VISIBLE,
            evaluator.evaluate(observation(SourceSignalState.VISIBLE, "ocr-1", id = "ocr-capture-99", method = CaptureMethod.OCR)))
        assertEquals(1, evaluator.activeSignals(HubPlatform.UBER).size)
    }

    @Test fun differentCommercialOfferCanBeAdmittedWhileAnotherIsVisible() {
        val other = OfferPresenceSignature.create(
            HubPlatform.UBER, 6200.0, "Retiro", "Belgrano"
        )!!
        assertEquals(CentralOfferDecision.ADMIT_NEW_INSTANCE,
            evaluator.evaluate(observation(SourceSignalState.VISIBLE, "s0", id = "signal-A")))
        assertEquals(CentralOfferDecision.ADMIT_NEW_INSTANCE,
            evaluator.evaluate(observation(SourceSignalState.VISIBLE, "s1", id = "signal-B", value = other)))
        assertEquals(2, evaluator.activeSignals(HubPlatform.UBER).size)
    }


    @Test fun sameCommercialSignatureFromSameDetectorCanBeTwoDistinctVisibleInstances() {
        assertEquals(CentralOfferDecision.ADMIT_NEW_INSTANCE,
            evaluator.evaluate(observation(SourceSignalState.VISIBLE, "same-a", id = "slot-A")))
        assertEquals(CentralOfferDecision.ADMIT_NEW_INSTANCE,
            evaluator.evaluate(observation(SourceSignalState.VISIBLE, "same-b", id = "slot-B")))
        assertEquals(2, evaluator.activeSignals(HubPlatform.UBER).size)
    }

    @Test fun structuralIdentityAdmitsWithoutCommercialSignature() {
        assertEquals(CentralOfferDecision.ADMIT_NEW_INSTANCE,
            evaluator.evaluate(observation(SourceSignalState.VISIBLE, "s0", value = null)))
    }

    @Test fun restoredEvaluatorSuppressesRepeatedVisibleSignalsUntilFreshAbsenceCycle() {
        val beforeRestart = CentralOfferEvaluator()
        assertEquals(CentralOfferDecision.ADMIT_NEW_INSTANCE,
            beforeRestart.evaluate(observation(SourceSignalState.VISIBLE, "before-restart")))

        val afterRestart = CentralOfferEvaluator()
        assertTrue(afterRestart.restoreActive(HubPlatform.UBER, "uber-window-7:offer-slot-A"))
        assertEquals(CentralOfferDecision.SUPPRESS_ALREADY_VISIBLE,
            afterRestart.evaluate(observation(SourceSignalState.VISIBLE, "after-restart-1")))
        assertEquals(CentralOfferDecision.IGNORE_UNKNOWN,
            afterRestart.evaluate(observation(SourceSignalState.UNKNOWN, "after-restart-unknown")))
        assertEquals(CentralOfferDecision.SUPPRESS_ALREADY_VISIBLE,
            afterRestart.evaluate(observation(SourceSignalState.ABSENT, "after-restart-absent-1")))
        assertEquals(CentralOfferDecision.RELEASED_AFTER_CONFIRMED_ABSENCE,
            afterRestart.evaluate(observation(SourceSignalState.ABSENT, "after-restart-absent-2")))
        assertEquals(CentralOfferDecision.ADMIT_NEW_INSTANCE,
            afterRestart.evaluate(observation(SourceSignalState.VISIBLE, "after-restart-new-instance")))
    }

    @Test fun emptyStructuralIdentityOrMismatchedSignatureIsRejected() {
        assertEquals(CentralOfferDecision.INVALID_IDENTITY,
            evaluator.evaluate(observation(SourceSignalState.VISIBLE, "s0", id = " ", value = signature)))
        val mismatched = CentralOfferObservation(
            platform = HubPlatform.DIDI,
            sourceSignalId = "didi-slot-1",
            signature = signature,
            state = SourceSignalState.VISIBLE,
            snapshotId = "didi-s0",
            treeComplete = true
        )
        assertEquals(CentralOfferDecision.INVALID_IDENTITY, evaluator.evaluate(mismatched))
    }

    @Test fun crossSourceAliasAbsenceReleasesTheCanonicalSignal() {
        assertEquals(CentralOfferDecision.ADMIT_NEW_INSTANCE,
            evaluator.evaluate(observation(SourceSignalState.VISIBLE, "a11y-visible", id = "accessibility-slot")))
        assertEquals(CentralOfferDecision.SUPPRESS_ALREADY_VISIBLE,
            evaluator.evaluate(observation(SourceSignalState.VISIBLE, "ocr-visible", id = "ocr|uber|primary", method = CaptureMethod.OCR)))
        assertTrue(evaluator.hasActiveAccessibilitySignal(HubPlatform.UBER))
        assertEquals("accessibility-slot",
            evaluator.canonicalSignalId(HubPlatform.UBER, "ocr|uber|primary"))

        assertEquals(CentralOfferDecision.SUPPRESS_ALREADY_VISIBLE,
            evaluator.evaluate(observation(SourceSignalState.ABSENT, "ocr-absent-1", id = "ocr|uber|primary", method = CaptureMethod.OCR)))
        assertEquals(CentralOfferDecision.RELEASED_AFTER_CONFIRMED_ABSENCE,
            evaluator.evaluate(observation(SourceSignalState.ABSENT, "ocr-absent-2", id = "ocr|uber|primary", method = CaptureMethod.OCR)))
        assertTrue(evaluator.activeSignals(HubPlatform.UBER).isEmpty())
        assertEquals(CentralOfferDecision.ADMIT_NEW_INSTANCE,
            evaluator.evaluate(observation(SourceSignalState.VISIBLE, "new-visible", id = "accessibility-slot")))
    }

    @Test fun accessibilityTakesOwnershipWhenItConfirmsAnOcrFallbackOffer() {
        assertEquals(CentralOfferDecision.ADMIT_NEW_INSTANCE,
            evaluator.evaluate(observation(SourceSignalState.VISIBLE, "ocr-visible", id = "ocr|uber|primary", method = CaptureMethod.OCR)))
        assertFalse(evaluator.hasActiveAccessibilitySignal(HubPlatform.UBER))
        assertEquals(CentralOfferDecision.SUPPRESS_ALREADY_VISIBLE,
            evaluator.evaluate(observation(SourceSignalState.VISIBLE, "a11y-visible", id = "accessibility-slot", method = CaptureMethod.ACCESSIBILITY)))
        assertTrue(evaluator.hasActiveAccessibilitySignal(HubPlatform.UBER))
        assertEquals(CentralOfferDecision.SUPPRESS_ALREADY_VISIBLE,
            evaluator.evaluate(observation(SourceSignalState.ABSENT, "a11y-absent-1", id = "accessibility-slot")))
        assertEquals(CentralOfferDecision.RELEASED_AFTER_CONFIRMED_ABSENCE,
            evaluator.evaluate(observation(SourceSignalState.ABSENT, "a11y-absent-2", id = "accessibility-slot")))
        assertTrue(evaluator.activeSignals(HubPlatform.UBER).isEmpty())
    }


    @Test fun restoredOcrSignalCorrelatesWithAccessibilityUsingPersistedSignature() {
        val restored = CentralOfferEvaluator()
        assertTrue(restored.restoreActive(
            HubPlatform.UBER,
            "ocr|pkg=com.ubercab.driver|platform=UBER|slot=primary-offer",
            signature,
            CaptureMethod.OCR
        ))
        assertEquals(CentralOfferDecision.SUPPRESS_ALREADY_VISIBLE,
            restored.evaluate(observation(
                SourceSignalState.VISIBLE,
                "accessibility-after-restart",
                id = "pkg=com.ubercab.driver|window=7|view=offer|path=0",
                method = CaptureMethod.ACCESSIBILITY
            )))
        assertTrue(restored.hasActiveAccessibilitySignal(HubPlatform.UBER))
        assertEquals(
            "ocr|pkg=com.ubercab.driver|platform=UBER|slot=primary-offer",
            restored.canonicalSignalId(
                HubPlatform.UBER,
                "pkg=com.ubercab.driver|window=7|view=offer|path=0"
            )
        )
    }


    @Test fun accessibilityPresenceAloneBlocksOcrUntilItIsGone() {
        val presenceOnly = observation(
            SourceSignalState.VISIBLE,
            "a11y-presence",
            id = "accessibility-slot",
            method = CaptureMethod.ACCESSIBILITY
        ).copy(signature = null, offerAdmitted = false)
        assertEquals(CentralOfferDecision.SUPPRESS_ALREADY_VISIBLE, evaluator.evaluate(presenceOnly))
        assertTrue(evaluator.hasActiveAccessibilitySignal(HubPlatform.UBER))

        assertEquals(CentralOfferDecision.SUPPRESS_ALREADY_VISIBLE,
            evaluator.evaluate(observation(
                SourceSignalState.VISIBLE,
                "ocr-in-flight",
                id = "ocr|uber|primary",
                method = CaptureMethod.OCR
            )))
        assertEquals(1, evaluator.activeSignals(HubPlatform.UBER).size)

        assertEquals(CentralOfferDecision.ADMIT_NEW_INSTANCE,
            evaluator.evaluate(observation(
                SourceSignalState.VISIBLE,
                "a11y-parsed",
                id = "accessibility-slot",
                method = CaptureMethod.ACCESSIBILITY
            )))
    }

    @Test fun accessibilityPresenceAliasesAnAlreadyAdmittedOcrSignal() {
        assertEquals(CentralOfferDecision.ADMIT_NEW_INSTANCE,
            evaluator.evaluate(observation(
                SourceSignalState.VISIBLE,
                "ocr-offer",
                id = "ocr|uber|primary",
                method = CaptureMethod.OCR
            )))
        val presenceOnly = observation(
            SourceSignalState.VISIBLE,
            "a11y-presence",
            id = "accessibility-slot",
            method = CaptureMethod.ACCESSIBILITY
        ).copy(signature = null, offerAdmitted = false)
        assertEquals(CentralOfferDecision.SUPPRESS_ALREADY_VISIBLE, evaluator.evaluate(presenceOnly))
        assertTrue(evaluator.hasActiveAccessibilitySignal(HubPlatform.UBER))
        assertEquals("ocr|uber|primary",
            evaluator.canonicalSignalId(HubPlatform.UBER, "accessibility-slot"))

        assertEquals(CentralOfferDecision.SUPPRESS_ALREADY_VISIBLE,
            evaluator.evaluate(observation(SourceSignalState.ABSENT, "a11y-absent-1", id = "accessibility-slot")))
        assertEquals(CentralOfferDecision.RELEASED_AFTER_CONFIRMED_ABSENCE,
            evaluator.evaluate(observation(SourceSignalState.ABSENT, "a11y-absent-2", id = "accessibility-slot")))
        assertTrue(evaluator.activeSignals(HubPlatform.UBER).isEmpty())
    }

}
