package com.example

import com.example.data.model.DriverConfig
import com.example.domain.ProfitCalculator
import com.example.domain.VoiceAssistant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BonusModeTest {

    @Test
    fun testBonusModeEligibleWhenUnderMaxDuration() {
        val config = DriverConfig(
            bonusModeEnabled = true,
            filterPassengerRatingEnabled = false,
            filterPassengerTripsEnabled = false,
            maxBonusDurationMinutes = 10,
            targetHourlyRate = 20000.0,
            targetRatePerKm = 1000.0
        )

        // Trip with duration 8 minutes (under 10 min)
        val trip = ProfitCalculator.calculate(
            grossFare = 2500.0,
            distanceKm = 3.0,
            durationMinutes = 8.0,
            config = config,
            platform = "UBER"
        )

        assertEquals("BONUS_ELIGIBLE", trip.decision)

        // Voice readout check
        val speech = VoiceAssistant.buildOfferSpeechText(trip, config)
        assertTrue(speech.contains("¡Viaje apto para bono!"))
    }

    @Test
    fun testBonusModeIneligibleWhenOverMaxDuration() {
        val config = DriverConfig(
            bonusModeEnabled = true,
            filterPassengerRatingEnabled = false,
            filterPassengerTripsEnabled = false,
            maxBonusDurationMinutes = 10,
            targetHourlyRate = 20000.0,
            targetRatePerKm = 1000.0
        )

        // Trip with duration 15 minutes (over 10 min) even if high fare
        val trip = ProfitCalculator.calculate(
            grossFare = 15000.0,
            distanceKm = 12.0,
            durationMinutes = 15.0,
            config = config,
            platform = "DIDI"
        )

        assertEquals("BONUS_INELIGIBLE", trip.decision)

        // Voice readout check
        val speech = VoiceAssistant.buildOfferSpeechText(trip, config)
        assertTrue(speech.contains("Viaje no apto para bono."))
    }

    @Test
    fun testNormalModeWhenBonusDisabled() {
        val config = DriverConfig(
            bonusModeEnabled = false,
            filterPassengerRatingEnabled = false,
            filterPassengerTripsEnabled = false,
            maxBonusDurationMinutes = 10,
            targetHourlyRate = 12000.0,
            targetRatePerKm = 950.0
        )

        // Good trip in normal mode
        val trip = ProfitCalculator.calculate(
            grossFare = 15000.0,
            distanceKm = 5.0,
            durationMinutes = 15.0,
            config = config,
            platform = "UBER"
        )

        assertTrue(trip.decision == "PROFITABLE" || trip.decision == "HIGHLY_PROFITABLE")
    }

    @Test
    fun testWayHomeFilterDetection() {
        val config = DriverConfig(
            wayHomeFilterEnabled = true,
            filterPassengerRatingEnabled = false,
            filterPassengerTripsEnabled = false,
            homeDestinationKeywords = "Caballito, Flores, Rivadavia"
        )

        val tripToHome = ProfitCalculator.calculate(
            grossFare = 6000.0,
            distanceKm = 6.0,
            durationMinutes = 14.0,
            destination = "Av. Rivadavia 5200, Caballito",
            config = config,
            platform = "UBER"
        )

        assertTrue(tripToHome.isWayHome)
        val speech = VoiceAssistant.buildOfferSpeechText(tripToHome, config)
        assertTrue(speech.contains("rumbo a tu casa"))

        val tripElsewhere = ProfitCalculator.calculate(
            grossFare = 6000.0,
            distanceKm = 6.0,
            durationMinutes = 14.0,
            destination = "Av. Santa Fe 3200, Palermo",
            config = config,
            platform = "UBER"
        )

        assertTrue(!tripElsewhere.isWayHome)
    }

    @Test
    fun testBonusMissionTrackerConfig() {
        val config = DriverConfig(
            bonusModeEnabled = true,
            bonusMissionTargetTrips = 15,
            bonusMissionReward = 20000.0,
            bonusCompletedTrips = 5
        )

        val percentage = (config.bonusCompletedTrips.toDouble() / config.bonusMissionTargetTrips) * 100
        assertEquals(33.33, percentage, 0.1)
    }
}
