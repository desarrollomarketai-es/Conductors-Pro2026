package com.example

import com.example.data.model.DriverConfig
import com.example.domain.ProfitCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfitRecommendationGrossOfferTest {
    @Test
    fun recommendationUsesGrossOfferRatesEvenWhenOperatingCostsAreHigh() {
        val config = DriverConfig(
            fuelType = "NAFTA",
            naftaPricePerLiter = 10_000.0,
            naftaConsumptionPer100Km = 8.5,
            maintenanceCostPerKm = 100.0,
            taxPercent = 0.0,
            targetRatePerKm = 500.0,
            targetHourlyRate = 5_000.0,
            recommendationCriteria = "BOTH",
            filterPassengerRatingEnabled = false,
            filterPassengerTripsEnabled = false
        )
        val trip = ProfitCalculator.calculate(
            grossFare = 10_000.0,
            distanceKm = 10.0,
            durationMinutes = 60.0,
            config = config
        )

        // The offer pays $1,000/km and $10,000/hour, exceeding both configured
        // gross thresholds. Costs may make the accounting net negative, but must
        // not change the offer recommendation.
        assertTrue(trip.netProfit < 0.0)
        assertEquals("HIGHLY_PROFITABLE", trip.decision)
        assertEquals(1_000.0, 10_000.0 / trip.distanceKm, 0.01)
        assertEquals(10_000.0, 10_000.0 / (trip.durationMinutes / 60.0), 0.01)
    }

    @Test
    fun recommendationRejectsOfferBelowConfiguredGrossRates() {
        val config = DriverConfig(
            targetRatePerKm = 1_000.0,
            targetHourlyRate = 12_000.0,
            recommendationCriteria = "BOTH",
            filterPassengerRatingEnabled = false,
            filterPassengerTripsEnabled = false
        )
        val trip = ProfitCalculator.calculate(
            grossFare = 5_000.0,
            distanceKm = 10.0,
            durationMinutes = 60.0,
            config = config
        )
        assertEquals("UNPROFITABLE", trip.decision)
    }
    @Test
    fun enabledPassengerFiltersFlagMissingMetadataAsUnknown() {
        val config = DriverConfig(
            filterPassengerRatingEnabled = true,
            minPassengerRating = 4.75,
            filterPassengerTripsEnabled = true,
            minPassengerTrips = 10
        )
        val trip = ProfitCalculator.calculate(
            grossFare = 8_000.0,
            distanceKm = 8.0,
            durationMinutes = 30.0,
            config = config,
            passengerRating = null,
            passengerTrips = null
        )

        assertTrue(trip.passengerFilterAlert.contains("No se pudo verificar la calificación"))
        assertTrue(trip.passengerFilterAlert.contains("No se pudo verificar la cantidad de viajes"))
        assertEquals("REJECT_PASSENGER", trip.decision)
    }

    @Test
    fun disabledPassengerFiltersDoNotFlagMissingMetadata() {
        val config = DriverConfig(
            filterPassengerRatingEnabled = false,
            filterPassengerTripsEnabled = false
        )
        val trip = ProfitCalculator.calculate(
            grossFare = 8_000.0,
            distanceKm = 8.0,
            durationMinutes = 30.0,
            config = config,
            passengerRating = null,
            passengerTrips = null
        )

        assertTrue(trip.passengerFilterAlert.isBlank())
        assertTrue(trip.decision != "REJECT_PASSENGER")
    }

}
