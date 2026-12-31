package com.example.hub.detector

import com.example.hub.model.HubPlatform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceOfferPresencePipelineTest {
    private val coordinator = OfferPresenceCoordinator(requiredAbsentObservations = 2)
    private val signature = OfferPresenceSignature.create(
        HubPlatform.UBER, 4500.0, "Av. Corrientes 1234", "Palermo"
    )!!

    private fun evidence(
        offer: Boolean = false,
        nonOffer: Boolean = false,
        complete: Boolean = true,
        recovered: Boolean = true,
        observedPackage: String? = "com.ubercab.driver"
    ) = SourceWindowEvidence(
        expectedPackage = "com.ubercab.driver",
        observedPackage = observedPackage,
        sourceWindowRecovered = recovered,
        treeComplete = complete,
        authenticOfferDetected = offer,
        explicitNonOfferScreenDetected = nonOffer
    )

    private fun apply(e: SourceWindowEvidence, captureId: String = "capture"): PresenceAdmission? {
        return when (SourceOfferVisibilityClassifier.classify(e)) {
            SourceOfferVisibility.VISIBLE ->
                coordinator.observeVisible(HubPlatform.UBER, signature, captureId)
            SourceOfferVisibility.ABSENT -> {
                coordinator.observeAbsent(HubPlatform.UBER)
                null
            }
            SourceOfferVisibility.UNKNOWN -> {
                coordinator.observeUnknown(HubPlatform.UBER)
                null
            }
        }
    }

    @Test
    fun unknownEvidenceNeverCountsAsAbsenceAndBreaksConsecutiveAbsenceSequence() {
        assertEquals(PresenceAdmission.ADMITTED_NEW_INSTANCE, apply(evidence(offer = true), "A"))
        apply(evidence(nonOffer = true))
        assertEquals(1, coordinator.snapshot(HubPlatform.UBER)?.consecutiveAbsentObservations)

        apply(evidence(nonOffer = true, complete = false))
        assertEquals(0, coordinator.snapshot(HubPlatform.UBER)?.consecutiveAbsentObservations)
        assertNotNull(coordinator.snapshot(HubPlatform.UBER))

        apply(evidence(nonOffer = true))
        assertNotNull(coordinator.snapshot(HubPlatform.UBER))
        assertEquals(1, coordinator.snapshot(HubPlatform.UBER)?.consecutiveAbsentObservations)
    }

    @Test
    fun onlyTwoConsecutiveExplicitAbsencesReleaseOfferAndAllowSameSignatureAgain() {
        assertEquals(PresenceAdmission.ADMITTED_NEW_INSTANCE, apply(evidence(offer = true), "A"))
        apply(evidence(nonOffer = true))
        assertNotNull(coordinator.snapshot(HubPlatform.UBER))
        apply(evidence(nonOffer = true))
        assertNull(coordinator.snapshot(HubPlatform.UBER))

        assertEquals(PresenceAdmission.ADMITTED_NEW_INSTANCE, apply(evidence(offer = true), "B"))
        assertEquals("B", coordinator.snapshot(HubPlatform.UBER)?.sourceRef)
    }

    @Test
    fun repeatedVisibleEvidenceResetsAbsenceAndKeepsSameInstanceSuppressed() {
        assertEquals(PresenceAdmission.ADMITTED_NEW_INSTANCE, apply(evidence(offer = true), "A"))
        apply(evidence(nonOffer = true))
        assertEquals(1, coordinator.snapshot(HubPlatform.UBER)?.consecutiveAbsentObservations)

        assertEquals(
            PresenceAdmission.SUPPRESSED_SAME_VISIBLE_INSTANCE,
            apply(evidence(offer = true), "capture-new")
        )
        assertEquals(0, coordinator.snapshot(HubPlatform.UBER)?.consecutiveAbsentObservations)
        assertEquals("A", coordinator.snapshot(HubPlatform.UBER)?.sourceRef)
    }

    @Test
    fun anotherPackageOrIncompleteTreeCannotReleaseTheOffer() {
        assertEquals(PresenceAdmission.ADMITTED_NEW_INSTANCE, apply(evidence(offer = true), "A"))
        repeat(5) {
            apply(evidence(nonOffer = true, observedPackage = "com.android.systemui"))
            apply(evidence(nonOffer = true, complete = false))
        }
        assertNotNull(coordinator.snapshot(HubPlatform.UBER))
        assertEquals(0, coordinator.snapshot(HubPlatform.UBER)?.consecutiveAbsentObservations)
    }
}
