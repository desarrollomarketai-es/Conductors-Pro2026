package com.example

import com.example.data.model.TripRecord
import com.example.domain.analytics.PlatformGroup
import com.example.domain.analytics.StatsPeriod
import com.example.domain.analytics.TripFilter
import com.example.domain.analytics.TripSourceFilter
import com.example.domain.analytics.filterTrips
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class TripFiltersTest {

    private fun startOfToday(): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun trip(
        id: Long,
        timestamp: Long,
        platform: String = "Uber",
        state: String = "FINALIZADA",
        isManual: Boolean = false,
        origin: String = "",
        destination: String = "",
        observations: String = "",
        manualSource: String = ""
    ) = TripRecord(
        id = id,
        timestamp = timestamp,
        platform = platform,
        state = state,
        isManual = isManual,
        origin = origin,
        destination = destination,
        observations = observations,
        manualSource = manualSource
    )

    @Test
    fun platformGroupNormalizesAliasesAndCase() {
        assertEquals(PlatformGroup.UBER, PlatformGroup.from("Uber"))
        assertEquals(PlatformGroup.UBER, PlatformGroup.from(" UBER "))
        assertEquals(PlatformGroup.DIDI, PlatformGroup.from("DiDi"))
        assertEquals(PlatformGroup.CABIFY, PlatformGroup.from("Cabify"))
        assertEquals(PlatformGroup.INDRIVE, PlatformGroup.from("inDrive"))
        assertEquals(PlatformGroup.INDRIVE, PlatformGroup.from("aRemo"))
        assertEquals(PlatformGroup.OTHER, PlatformGroup.from("PARTICULAR"))
        assertEquals(PlatformGroup.OTHER, PlatformGroup.from(""))
    }

    @Test
    fun dateFilterKeepsOnlyTripsInsidePeriod() {
        val today = startOfToday() + 3_600_000L
        val yesterday = startOfToday() - 3_600_000L
        val trips = listOf(trip(1, today), trip(2, yesterday))

        val result = filterTrips(trips, TripFilter(period = StatsPeriod.TODAY))

        assertEquals(listOf(1L), result.map { it.id })
    }

    @Test
    fun emptyPlatformsMeansAllButSelectedPlatformsFilter() {
        val now = System.currentTimeMillis()
        val trips = listOf(
            trip(1, now, platform = "Uber"),
            trip(2, now, platform = "aRemo"),
            trip(3, now, platform = "Cabify")
        )

        val all = filterTrips(trips, TripFilter())
        assertEquals(3, all.size)

        val indrive = filterTrips(
            trips,
            TripFilter(platforms = setOf(PlatformGroup.INDRIVE))
        )
        assertEquals(listOf(2L), indrive.map { it.id })
    }

    @Test
    fun stateFilterIsCaseInsensitive() {
        val now = System.currentTimeMillis()
        val trips = listOf(
            trip(1, now, state = "finalizada"),
            trip(2, now, state = "RECHAZADA"),
            trip(3, now, state = "ACEPTADA")
        )

        val result = filterTrips(trips, TripFilter(states = setOf("FINALIZADA")))

        assertEquals(listOf(1L), result.map { it.id })
    }

    @Test
    fun sourceFilterSeparatesManualAndScannerTrips() {
        val now = System.currentTimeMillis()
        val trips = listOf(
            trip(1, now, isManual = true),
            trip(2, now, isManual = false)
        )

        assertEquals(
            listOf(1L),
            filterTrips(trips, TripFilter(source = TripSourceFilter.MANUAL)).map { it.id }
        )
        assertEquals(
            listOf(2L),
            filterTrips(trips, TripFilter(source = TripSourceFilter.SCANNER)).map { it.id }
        )
        assertEquals(2, filterTrips(trips, TripFilter(source = TripSourceFilter.ALL)).size)
    }

    @Test
    fun searchLooksInTextFields() {
        val now = System.currentTimeMillis()
        val trips = listOf(
            trip(1, now, origin = "Palermo", destination = "Retiro"),
            trip(2, now, origin = "Belgrano", destination = "Microcentro"),
            trip(3, now, observations = "cliente con equipaje")
        )

        assertEquals(
            listOf(1L),
            filterTrips(trips, TripFilter(search = "palermo")).map { it.id }
        )
        assertEquals(
            listOf(3L),
            filterTrips(trips, TripFilter(search = "EQUIPAJE")).map { it.id }
        )
    }

    @Test
    fun combinedFiltersApplyTogether() {
        val today = startOfToday() + 1_000L
        val yesterday = startOfToday() - 1_000L
        val trips = listOf(
            trip(1, today, platform = "Uber", state = "FINALIZADA"),
            trip(2, today, platform = "Uber", state = "RECHAZADA"),
            trip(3, yesterday, platform = "Uber", state = "FINALIZADA"),
            trip(4, today, platform = "DiDi", state = "FINALIZADA")
        )

        val result = filterTrips(
            trips,
            TripFilter(
                period = StatsPeriod.TODAY,
                platforms = setOf(PlatformGroup.UBER),
                states = setOf("FINALIZADA")
            )
        )

        assertEquals(listOf(1L), result.map { it.id })
    }

    @Test
    fun resultsAreSortedNewestFirst() {
        val now = System.currentTimeMillis()
        val trips = listOf(
            trip(1, now - 2_000L),
            trip(2, now),
            trip(3, now - 1_000L)
        )

        assertEquals(listOf(2L, 3L, 1L), filterTrips(trips, TripFilter()).map { it.id })
    }

    @Test
    fun invalidCustomRangeMatchesNothing() {
        val now = System.currentTimeMillis()
        val filter = TripFilter(
            period = StatsPeriod.CUSTOM,
            customStart = now,
            customEnd = now - 86_400_000L
        )

        assertFalse(filter.matches(trip(1, now)))
    }

    @Test
    fun blankSearchDoesNotFilterAnything() {
        val now = System.currentTimeMillis()
        assertTrue(TripFilter(search = "   ").matches(trip(1, now)))
    }
}
