package com.example.hub.detector

import com.example.hub.model.HubPlatform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfferPresenceCoordinatorTest {
    private fun signature(
        platform: HubPlatform = HubPlatform.UBER,
        fare: Double = 4500.0,
        origin: String = "Av. Corrientes 1234",
        destination: String = "Palermo"
    ) = OfferPresenceSignature.create(platform, fare, origin, destination)

    @Test
    fun hubDismissalDoesNotReleaseStillVisibleSourceOffer() {
        val coordinator = OfferPresenceCoordinator()
        val original = signature()!!

        assertEquals(
            PresenceAdmission.ADMITTED_NEW_INSTANCE,
            coordinator.observeVisible(HubPlatform.UBER, original, "source-A")
        )
        assertTrue(coordinator.onHubDismissed(HubPlatform.UBER, "source-A"))

        // Accessibility/OCR may report the same offer repeatedly, even with a
        // changed external capture ID. The source instance remains one offer.
        repeat(30) { index ->
            assertEquals(
                PresenceAdmission.SUPPRESSED_SAME_VISIBLE_INSTANCE,
                coordinator.observeVisible(HubPlatform.UBER, original, "capture-$index")
            )
        }

        val state = coordinator.snapshot(HubPlatform.UBER)
        assertNotNull(state)
        assertTrue(state!!.hubDismissed)
        assertEquals(0, state.consecutiveAbsentObservations)
    }

    @Test
    fun aBriefAbsenceFollowedByVisibilityDoesNotReleaseTheInstance() {
        val coordinator = OfferPresenceCoordinator(requiredAbsentObservations = 2)
        val original = signature()!!

        coordinator.observeVisible(HubPlatform.UBER, original, "A")
        assertFalse(coordinator.observeAbsent(HubPlatform.UBER))
        assertEquals(
            PresenceAdmission.SUPPRESSED_SAME_VISIBLE_INSTANCE,
            coordinator.observeVisible(HubPlatform.UBER, original, "A-again")
        )
        assertFalse(coordinator.observeAbsent(HubPlatform.UBER))
        assertNotNull(coordinator.snapshot(HubPlatform.UBER))
    }

    @Test
    fun sameRouteAndFareCanBeAdmittedAsNewInstanceAfterConfirmedAbsence() {
        val coordinator = OfferPresenceCoordinator(requiredAbsentObservations = 2)
        val original = signature()!!

        assertEquals(
            PresenceAdmission.ADMITTED_NEW_INSTANCE,
            coordinator.observeVisible(HubPlatform.UBER, original, "A")
        )
        assertFalse(coordinator.observeAbsent(HubPlatform.UBER))
        assertTrue(coordinator.observeAbsent(HubPlatform.UBER))
        assertNull(coordinator.snapshot(HubPlatform.UBER))

        // New offer B has the exact same signature but belongs to a later
        // visible instance after A's disappearance was explicitly confirmed.
        assertEquals(
            PresenceAdmission.ADMITTED_NEW_INSTANCE,
            coordinator.observeVisible(HubPlatform.UBER, original, "B")
        )
        assertEquals("B", coordinator.snapshot(HubPlatform.UBER)?.sourceRef)
    }

    @Test
    fun differentOfferCannotOverwriteCurrentInstanceWithoutAbsenceEvidence() {
        val coordinator = OfferPresenceCoordinator()
        val original = signature()!!
        val other = signature(fare = 5200.0)

        coordinator.observeVisible(HubPlatform.UBER, original, "A")
        assertEquals(
            PresenceAdmission.BLOCKED_DIFFERENT_INSTANCE_UNTIL_ABSENCE,
            coordinator.observeVisible(HubPlatform.UBER, other, "B")
        )
        assertEquals(original, coordinator.snapshot(HubPlatform.UBER)?.signature)
    }

    @Test
    fun absenceMustBeExplicitAndRepeatedRatherThanInferredFromElapsedTime() {
        val coordinator = OfferPresenceCoordinator(requiredAbsentObservations = 2)
        val original = signature()!!
        coordinator.observeVisible(HubPlatform.UBER, original, "A")

        // No timer or clock advancement API exists: only source observations
        // can release the active instance.
        assertNotNull(coordinator.snapshot(HubPlatform.UBER))
        assertFalse(coordinator.observeAbsent(HubPlatform.UBER))
        assertTrue(coordinator.observeAbsent(HubPlatform.UBER))
        assertNull(coordinator.snapshot(HubPlatform.UBER))
    }

    @Test
    fun invalidOrCrossPlatformSignatureIsNotAdmitted() {
        val coordinator = OfferPresenceCoordinator()
        assertEquals(
            PresenceAdmission.INVALID_SIGNATURE,
            coordinator.observeVisible(HubPlatform.UBER, null, "bad")
        )
        assertEquals(
            PresenceAdmission.INVALID_SIGNATURE,
            coordinator.observeVisible(
                HubPlatform.UBER,
                signature(platform = HubPlatform.DIDI),
                "cross-platform"
            )
        )
        assertNull(coordinator.snapshot(HubPlatform.UBER))
    }

    @Test
    fun repeatedCaptureIdsDoNotReplaceStableSourceIdentityUsedForDismissal() {
        val coordinator = OfferPresenceCoordinator()
        val original = signature()!!

        assertEquals(
            PresenceAdmission.ADMITTED_NEW_INSTANCE,
            coordinator.observeVisible(HubPlatform.UBER, original, "source-A")
        )
        repeat(12) { index ->
            assertEquals(
                PresenceAdmission.SUPPRESSED_SAME_VISIBLE_INSTANCE,
                coordinator.observeVisible(HubPlatform.UBER, original, "capture-$index")
            )
        }

        assertEquals("source-A", coordinator.snapshot(HubPlatform.UBER)?.sourceRef)
        assertTrue(coordinator.onHubDismissed(HubPlatform.UBER, "source-A"))
        assertTrue(coordinator.snapshot(HubPlatform.UBER)?.hubDismissed == true)
    }

}
