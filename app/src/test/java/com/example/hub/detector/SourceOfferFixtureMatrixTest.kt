package com.example.hub.detector

import com.example.hub.model.HubPlatform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Synthetic, privacy-safe Accessibility fixtures.
 *
 * These fixtures model evidence quality and state transitions, not literal UI
 * strings from driver apps. No screenshots, passenger data, or real offers are used.
 */
class SourceOfferFixtureMatrixTest {
    private data class PlatformFixture(
        val platform: HubPlatform,
        val packageName: String
    )

    private val platforms = listOf(
        PlatformFixture(HubPlatform.UBER, "com.ubercab.driver"),
        PlatformFixture(HubPlatform.DIDI, "com.didiglobal.driver"),
        PlatformFixture(HubPlatform.DIDI, "com.sdu.didi.gui"),
        PlatformFixture(HubPlatform.DIDI, "com.didichuxing.driver"),
        PlatformFixture(HubPlatform.CABIFY, "com.cabify.driver")
    )

    private fun evidence(
        pkg: String,
        offer: Boolean = false,
        nonOffer: Boolean = false,
        complete: Boolean = true,
        recovered: Boolean = true,
        observed: String? = pkg,
        failed: Boolean = false
    ) = SourceWindowEvidence(
        expectedPackage = pkg,
        observedPackage = observed,
        sourceWindowRecovered = recovered,
        treeComplete = complete,
        authenticOfferDetected = offer,
        explicitNonOfferScreenDetected = nonOffer,
        readFailed = failed
    )

    @Test
    fun everyKnownDriverPackageClassifiesSyntheticOfferAsVisible() {
        platforms.forEach { fixture ->
            assertEquals(
                fixture.packageName,
                SourceOfferVisibility.VISIBLE,
                SourceOfferVisibilityClassifier.classify(
                    evidence(fixture.packageName, offer = true)
                )
            )
        }
    }

    @Test
    fun everyKnownDriverPackageRequiresPositiveNonOfferEvidenceForAbsent() {
        platforms.forEach { fixture ->
            assertEquals(
                fixture.packageName,
                SourceOfferVisibility.ABSENT,
                SourceOfferVisibilityClassifier.classify(
                    evidence(fixture.packageName, nonOffer = true)
                )
            )
            assertEquals(
                fixture.packageName,
                SourceOfferVisibility.UNKNOWN,
                SourceOfferVisibilityClassifier.classify(
                    evidence(fixture.packageName)
                )
            )
        }
    }

    @Test
    fun overlayAndSystemWindowsNeverMasqueradeAsSourceAbsence() {
        platforms.forEach { fixture ->
            listOf("com.android.systemui", "com.marketai.conductorespro").forEach { other ->
                assertEquals(
                    "${fixture.packageName} / ${other}",
                    SourceOfferVisibility.UNKNOWN,
                    SourceOfferVisibilityClassifier.classify(
                        evidence(fixture.packageName, nonOffer = true, observed = other)
                    )
                )
            }
        }
    }

    @Test
    fun incompleteMissingAndFailedSourceReadsRemainUnknown() {
        platforms.forEach { fixture ->
            val cases = listOf(
                evidence(fixture.packageName, nonOffer = true, complete = false),
                evidence(fixture.packageName, nonOffer = true, recovered = false),
                evidence(fixture.packageName, nonOffer = true, failed = true),
                evidence(fixture.packageName, nonOffer = true, observed = null)
            )
            cases.forEach { sample ->
                assertEquals(
                    fixture.packageName,
                    SourceOfferVisibility.UNKNOWN,
                    SourceOfferVisibilityClassifier.classify(sample)
                )
            }
        }
    }

    @Test
    fun contradictoryEvidenceConservativelyKeepsOfferVisible() {
        platforms.forEach { fixture ->
            assertEquals(
                fixture.packageName,
                SourceOfferVisibility.VISIBLE,
                SourceOfferVisibilityClassifier.classify(
                    evidence(fixture.packageName, offer = true, nonOffer = true)
                )
            )
        }
    }

    @Test
    fun dismissedHubDoesNotReleaseOfferAcrossRepeatedSyntheticPolling() {
        platforms.forEach { fixture ->
            val coordinator = OfferPresenceCoordinator(requiredAbsentObservations = 2)
            val signature = OfferPresenceSignature.create(
                fixture.platform, 4200.0, "Origen sintético", "Destino sintético"
            )!!
            assertEquals(
                PresenceAdmission.ADMITTED_NEW_INSTANCE,
                coordinator.observeVisible(fixture.platform, signature, "source-A")
            )
            assertEquals(true, coordinator.onHubDismissed(fixture.platform, "source-A"))

            repeat(40) { index ->
                val result = SourceOfferVisibilityClassifier.classify(
                    evidence(fixture.packageName, offer = true)
                )
                assertEquals(SourceOfferVisibility.VISIBLE, result)
                assertEquals(
                    PresenceAdmission.SUPPRESSED_SAME_VISIBLE_INSTANCE,
                    coordinator.observeVisible(fixture.platform, signature, "capture-$index")
                )
            }

            assertNotNull(coordinator.snapshot(fixture.platform))
            assertEquals("source-A", coordinator.snapshot(fixture.platform)?.sourceRef)
            assertEquals(true, coordinator.snapshot(fixture.platform)?.hubDismissed)
            assertEquals(0, coordinator.snapshot(fixture.platform)?.consecutiveAbsentObservations)
            assertNull(coordinator.snapshot(fixture.platform)?.let {
                if (it.consecutiveAbsentObservations >= 2) it else null
            })
        }
    }

    @Test
    fun unknownEvidenceBreaksAbsenceSequenceForEveryPlatformFixture() {
        platforms.forEach { fixture ->
            val coordinator = OfferPresenceCoordinator(requiredAbsentObservations = 2)
            val signature = OfferPresenceSignature.create(
                fixture.platform, 4200.0, "Origen sintético", "Destino sintético"
            )!!
            coordinator.observeVisible(fixture.platform, signature, "source-A")
            assertEquals(
                SourceOfferVisibility.ABSENT,
                SourceOfferVisibilityClassifier.classify(
                    evidence(fixture.packageName, nonOffer = true)
                )
            )
            coordinator.observeAbsent(fixture.platform)
            assertEquals(1, coordinator.snapshot(fixture.platform)?.consecutiveAbsentObservations)

            val unknown = SourceOfferVisibilityClassifier.classify(
                evidence(fixture.packageName, nonOffer = true, complete = false)
            )
            assertEquals(SourceOfferVisibility.UNKNOWN, unknown)
            coordinator.observeUnknown(fixture.platform)

            assertEquals(0, coordinator.snapshot(fixture.platform)?.consecutiveAbsentObservations)
            assertNotNull(coordinator.snapshot(fixture.platform))
        }
    }
}
