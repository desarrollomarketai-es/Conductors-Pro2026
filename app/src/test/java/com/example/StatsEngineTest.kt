package com.example

import com.example.data.model.TripRecord
import com.example.domain.analytics.StatsEngine
import com.example.domain.analytics.StatsPeriod
import com.example.domain.analytics.TripFilter
import com.example.domain.analytics.TripSourceFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class StatsEngineTest {

    private fun trip(
        id: Long = 1L,
        timestamp: Long = System.currentTimeMillis(),
        platform: String = "Uber",
        state: String = "FINALIZADA",
        grossFare: Double = 1_000.0,
        actualCollectedFare: Double? = null,
        platformCompensationReceived: Double = 0.0,
        distanceKm: Double = 10.0,
        durationMinutes: Double = 30.0,
        isManual: Boolean = false,
        needsReview: Boolean = false,
        matchedTripId: Long = 0L,
        manualMatchConfirmed: Boolean = false
    ) = TripRecord(
        id = id,
        timestamp = timestamp,
        platform = platform,
        state = state,
        grossFare = grossFare,
        actualCollectedFare = actualCollectedFare,
        platformCompensationReceived = platformCompensationReceived,
        distanceKm = distanceKm,
        durationMinutes = durationMinutes,
        isManual = isManual,
        needsReview = needsReview,
        matchedTripId = matchedTripId,
        manualMatchConfirmed = manualMatchConfirmed
    )

    @Test
    fun rejectedAndLostTripsNeverAddMoney() {
        val summary = StatsEngine.compute(
            listOf(
                trip(1, state = "RECHAZADA", grossFare = 5_000.0),
                trip(2, state = "PERDIDA", grossFare = 7_000.0),
                trip(3, state = "NO_ASIGNADA", grossFare = 9_000.0),
                trip(4, state = "CANCELADA", grossFare = 11_000.0)
            )
        )

        assertEquals(4, summary.offers)
        assertEquals(0, summary.rejected)
        assertEquals(4, summary.lost)
        assertEquals(0, summary.accepted)
        assertEquals(0.0, summary.earnings.confirmed, 0.0)
        assertEquals(0.0, summary.earnings.estimatedCompleted, 0.0)
        assertEquals(0.0, summary.earnings.estimatedPending, 0.0)
        assertEquals(0.0, summary.earnings.realized, 0.0)
    }

    @Test
    fun discountedPassengerPaymentCountsOnlyCreditedCompensationAsRealizedIncome() {
        val pending = StatsEngine.compute(
            listOf(trip(1, grossFare = 3_000.0, actualCollectedFare = 1_000.0))
        )
        assertEquals(1_000.0, pending.earnings.realized, 0.0)
        assertEquals(2_000.0, pending.platformCompensationExpected, 0.0)
        assertEquals(0.0, pending.platformCompensationReceived, 0.0)
        assertEquals(2_000.0, pending.platformCompensationPending, 0.0)

        val partial = StatsEngine.compute(
            listOf(trip(
                2,
                grossFare = 3_000.0,
                actualCollectedFare = 1_000.0,
                platformCompensationReceived = 1_000.0
            ))
        )
        assertEquals(2_000.0, partial.earnings.realized, 0.0)
        assertEquals(1_000.0, partial.platformCompensationPending, 0.0)
    }

    @Test
    fun confirmedFareIsPreferredOverGrossFare() {
        val summary = StatsEngine.compute(
            listOf(
                trip(1, grossFare = 2_000.0, actualCollectedFare = 2_300.0)
            )
        )

        assertEquals(2_300.0, summary.earnings.confirmed, 0.0)
        assertEquals(0.0, summary.earnings.estimatedCompleted, 0.0)
        assertEquals(2_300.0, summary.earnings.realized, 0.0)
        assertEquals(100.0, summary.confirmedShare, 0.0)
    }

    @Test
    fun completedWithoutConfirmationIsEstimatedNotConfirmed() {
        val summary = StatsEngine.compute(
            listOf(
                trip(1, grossFare = 1_500.0),
                trip(2, grossFare = 2_500.0, actualCollectedFare = 2_000.0)
            )
        )

        assertEquals(2, summary.completed)
        assertEquals(2_000.0, summary.earnings.confirmed, 0.0)
        assertEquals(1_500.0, summary.earnings.estimatedCompleted, 0.0)
        assertEquals(3_500.0, summary.earnings.realized, 0.0)
        assertEquals(2_000.0 / 3_500.0 * 100.0, summary.confirmedShare, 0.0001)
    }

    @Test
    fun pendingTripsAreEstimatedSeparatelyAndDoNotCountAsCompleted() {
        val summary = StatsEngine.compute(
            listOf(
                trip(1, state = "ACEPTADA", grossFare = 1_200.0, distanceKm = 0.0, durationMinutes = 0.0),
                trip(2, state = "EN_VIAJE", grossFare = 800.0, distanceKm = 0.0, durationMinutes = 0.0)
            )
        )

        assertEquals(2, summary.accepted)
        assertEquals(0, summary.completed)
        assertEquals(2_000.0, summary.earnings.estimatedPending, 0.0)
        assertEquals(0.0, summary.earnings.confirmed, 0.0)
        assertEquals(0.0, summary.earnings.realized, 0.0)
    }

    @Test
    fun ratesUseOffersAndAcceptedAsDenominators() {
        val summary = StatsEngine.compute(
            listOf(
                trip(1, state = "FINALIZADA"),
                trip(2, state = "ACEPTADA"),
                trip(3, state = "RECHAZADA"),
                trip(4, state = "NO_ASIGNADA")
            )
        )

        assertEquals(4, summary.offers)
        assertEquals(2, summary.accepted)
        assertEquals(50.0, summary.acceptanceRate, 0.0)
        assertEquals(0.0, summary.rejectionRate, 0.0)
        assertEquals(50.0, summary.completionRate, 0.0)
    }

    @Test
    fun platformBreakdownGroupsAliasesAndKeepsSameTotals() {
        val summary = StatsEngine.compute(
            listOf(
                trip(1, platform = "Uber", actualCollectedFare = 1_000.0),
                trip(2, platform = "aRemo", actualCollectedFare = 500.0),
                trip(3, platform = "inDrive", actualCollectedFare = 700.0),
                trip(4, platform = "DiDi", actualCollectedFare = 300.0)
            )
        )

        assertEquals(4, summary.platforms.sumOf { it.offers })
        assertEquals(2_500.0, summary.platforms.sumOf { it.earnings.confirmed }, 0.0)

        val indrive = summary.platforms.first { it.group.name == "INDRIVE" }
        assertEquals(2, indrive.offers)
        assertEquals(1_200.0, indrive.earnings.confirmed, 0.0)
    }

    @Test
    fun daysAreGroupedAndSorted() {
        val today = StatsEngine.startOfDay(System.currentTimeMillis())
        val yesterday = today - 86_400_000L

        val summary = StatsEngine.compute(
            listOf(
                trip(1, timestamp = today + 1_000L, actualCollectedFare = 100.0),
                trip(2, timestamp = today + 2_000L, actualCollectedFare = 200.0),
                trip(3, timestamp = yesterday + 5_000L, actualCollectedFare = 300.0)
            )
        )

        assertEquals(2, summary.days.size)
        assertEquals(yesterday, summary.days[0].dayStart)
        assertEquals(today, summary.days[1].dayStart)
        assertEquals(2, summary.days[1].completed)
        assertEquals(300.0, summary.days[1].earnings.confirmed, 0.0)
    }

    @Test
    fun unconfirmedManualDuplicateDoesNotCountAsCompleted() {
        val duplicate = trip(
            state = "FINALIZADA",
            isManual = true,
            needsReview = true,
            matchedTripId = 99L,
            manualMatchConfirmed = false
        )
        val summary = StatsEngine.compute(listOf(duplicate))

        assertEquals(0, summary.completed)
        assertEquals(0.0, summary.earnings.realized, 0.0)
    }

    @Test
    fun confirmedManualDuplicateCounts() {
        val confirmed = trip(
            state = "FINALIZADA",
            isManual = true,
            needsReview = true,
            matchedTripId = 99L,
            manualMatchConfirmed = true,
            actualCollectedFare = 800.0
        )
        val summary = StatsEngine.compute(listOf(confirmed))

        assertEquals(1, summary.completed)
        assertEquals(800.0, summary.earnings.confirmed, 0.0)
    }

    @Test
    fun completedKmAndTimeComeOnlyFromCompletedTrips() {
        val summary = StatsEngine.compute(
            listOf(
                trip(1, state = "FINALIZADA", distanceKm = 10.0, durationMinutes = 30.0),
                trip(2, state = "RECHAZADA", distanceKm = 99.0, durationMinutes = 99.0),
                trip(3, state = "ACEPTADA", distanceKm = 5.0, durationMinutes = 10.0)
            )
        )

        assertEquals(10.0, summary.completedKm, 0.0)
        assertEquals(30.0, summary.completedMinutes, 0.0)
        assertEquals(2_000.0, summary.earningsPerHour, 0.0) // 1.000 en 0,5 h
        assertEquals(100.0, summary.earningsPerKm, 0.0)
        assertEquals(2.0, summary.tripsPerHour, 0.0)
    }

    @Test
    fun filterIsAppliedInsideTheEngine() {
        val today = StatsEngine.startOfDay(System.currentTimeMillis()) + 1_000L
        val yesterday = today - 86_400_000L

        val summary = StatsEngine.compute(
            trips = listOf(
                trip(1, timestamp = today, platform = "Uber", actualCollectedFare = 100.0),
                trip(2, timestamp = yesterday, platform = "Uber", actualCollectedFare = 200.0),
                trip(3, timestamp = today, platform = "DiDi", actualCollectedFare = 300.0),
                trip(4, timestamp = today, platform = "Uber", isManual = true, actualCollectedFare = 400.0)
            ),
            filter = TripFilter(
                period = StatsPeriod.TODAY,
                platforms = setOf(com.example.domain.analytics.PlatformGroup.UBER),
                source = TripSourceFilter.SCANNER
            )
        )

        assertEquals(1, summary.offers)
        assertEquals(100.0, summary.earnings.confirmed, 0.0)
    }

    @Test
    fun emptyInputReturnsCleanSummary() {
        val summary = StatsEngine.compute(emptyList())

        assertEquals(0, summary.offers)
        assertEquals(0.0, summary.earnings.realized, 0.0)
        assertEquals(0.0, summary.earningsPerHour, 0.0)
        assertTrue(summary.platforms.isEmpty())
        assertTrue(summary.days.isEmpty())
        assertFalse(summary.completed > 0)
    }
    @Test
    fun manualCompletedTripsAffectAccountingButNotOfferRates() {
        val summary = StatsEngine.compute(
            listOf(
                trip(1, state = "FINALIZADO", grossFare = 4_000.0, actualCollectedFare = 4_000.0, isManual = true),
                trip(2, state = "RECHAZADA", grossFare = 2_000.0, isManual = false)
            )
        )

        assertEquals(1, summary.offers)
        assertEquals(0, summary.accepted)
        assertEquals(0, summary.rejected)
        assertEquals(1, summary.completed)
        assertEquals(0, summary.completedOffers)
        assertEquals(0.0, summary.completionRate, 0.0)
        assertEquals(4_000.0, summary.earnings.confirmed, 0.0)
        assertEquals(1, summary.platforms.sumOf { it.offers })
        assertEquals(1, summary.days.sumOf { it.offers })
    }

    @Test
    fun acceptedThenCancelledRemainsAcceptedInOfferStatistics() {
        val cancelledAfterAcceptance = trip(
            10,
            state = "CANCELADA",
            grossFare = 3_000.0
        ).copy(wasAccepted = true, acceptedFare = 3_000.0)

        val summary = StatsEngine.compute(listOf(cancelledAfterAcceptance))
        assertEquals(1, summary.offers)
        assertEquals(1, summary.accepted)
        assertEquals(1, summary.cancelled)
        assertEquals(100.0, summary.acceptanceRate, 0.0)
        assertEquals(0.0, summary.earnings.estimatedPending, 0.0)
        assertEquals(0.0, summary.earnings.realized, 0.0)
    }

}
