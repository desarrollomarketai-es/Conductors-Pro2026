package com.example.hub.detector

import org.junit.Assert.assertEquals
import org.junit.Test

class SourceOfferVisibilityClassifierTest {
    private fun evidence(
        observedPackage: String? = "com.ubercab.driver",
        recovered: Boolean = true,
        complete: Boolean = true,
        offer: Boolean = false,
        nonOffer: Boolean = false,
        failed: Boolean = false
    ) = SourceWindowEvidence(
        expectedPackage = "com.ubercab.driver",
        observedPackage = observedPackage,
        sourceWindowRecovered = recovered,
        treeComplete = complete,
        authenticOfferDetected = offer,
        explicitNonOfferScreenDetected = nonOffer,
        readFailed = failed
    )

    @Test
    fun authenticOfferIsVisible() {
        assertEquals(
            SourceOfferVisibility.VISIBLE,
            SourceOfferVisibilityClassifier.classify(evidence(offer = true))
        )
    }

    @Test
    fun explicitCompleteSourceScreenWithoutOfferIsAbsent() {
        assertEquals(
            SourceOfferVisibility.ABSENT,
            SourceOfferVisibilityClassifier.classify(evidence(nonOffer = true))
        )
    }

    @Test
    fun incompleteTreeNeverProvesAbsence() {
        assertEquals(
            SourceOfferVisibility.UNKNOWN,
            SourceOfferVisibilityClassifier.classify(
                evidence(complete = false, nonOffer = true)
            )
        )
    }

    @Test
    fun missingSourceWindowNeverProvesAbsence() {
        assertEquals(
            SourceOfferVisibility.UNKNOWN,
            SourceOfferVisibilityClassifier.classify(
                evidence(recovered = false, nonOffer = true)
            )
        )
    }

    @Test
    fun anotherPackageNeverProvesAbsence() {
        assertEquals(
            SourceOfferVisibility.UNKNOWN,
            SourceOfferVisibilityClassifier.classify(
                evidence(observedPackage = "com.android.systemui", nonOffer = true)
            )
        )
    }

    @Test
    fun readFailureNeverProvesAbsence() {
        assertEquals(
            SourceOfferVisibility.UNKNOWN,
            SourceOfferVisibilityClassifier.classify(
                evidence(failed = true, nonOffer = true)
            )
        )
    }

    @Test
    fun noOfferMarkerWithoutExplicitNonOfferSignalIsUnknown() {
        assertEquals(
            SourceOfferVisibility.UNKNOWN,
            SourceOfferVisibilityClassifier.classify(evidence())
        )
    }

    @Test
    fun positiveOfferEvidenceWinsOverConflictingNonOfferSignal() {
        assertEquals(
            SourceOfferVisibility.VISIBLE,
            SourceOfferVisibilityClassifier.classify(
                evidence(offer = true, nonOffer = true)
            )
        )
    }

    @Test
    fun wrongPackageCaseIsNormalizedButStillMustMatchExactly() {
        assertEquals(
            SourceOfferVisibility.VISIBLE,
            SourceOfferVisibilityClassifier.classify(
                evidence(observedPackage = "COM.UBERCAB.DRIVER", offer = true)
            )
        )
    }
}
