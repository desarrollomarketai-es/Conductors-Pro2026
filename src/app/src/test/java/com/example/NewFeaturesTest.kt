package com.example

import com.example.data.model.DriverConfig
import com.example.data.model.PlatformType
import com.example.domain.FuelReminderHelper
import com.example.domain.ProfitCalculator
import com.example.domain.TripOfferOcrParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NewFeaturesTest {

    @Test
    fun testMultipleStopsOcrExtraction() {
        val rawTextWithStops = """
            UberX
            ARS 8,500
            ★ 4.88 (420)
            2 paradas
            A 3 min (1.2 km)
            Av. Cabildo 2000, Belgrano
            Viaje: 35 min (14.5 km)
            Av. Santa Fe 3400, Palermo
            Aceptar
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(rawTextWithStops, "com.ubercab.driver")
        assertNotNull(parsed)
        assertEquals(2, parsed!!.stopsCount)
        assertEquals(PlatformType.UBER, parsed.platform)
        assertEquals(8500.0, parsed.grossFare, 0.01)
    }

    @Test
    fun testSingleIntermediateStopExtraction() {
        val rawTextSingleStop = """
            Solicitud de viaje
            $ 6.200
            DiDi Express
            Parada intermedia
            5,8 km • 18 min
            Av. Rivadavia 5000
            Destino: Av. La Plata 800
            Aceptar
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(rawTextSingleStop, "com.didiglobal.driver")
        assertNotNull(parsed)
        assertEquals(1, parsed!!.stopsCount)
    }

    @Test
    fun testMultipleStopsPenaltyAffectsHourlyRate() {
        val baseConfig = DriverConfig(
            alertMultipleStops = true,
            stopWaitPenaltyMinutes = 5
        )

        // Trip with 0 stops: duration 20 min (0.333 hours)
        val tripWithoutStops = ProfitCalculator.calculate(
            grossFare = 6000.0,
            distanceKm = 10.0,
            durationMinutes = 20.0,
            config = baseConfig,
            stopsCount = 0
        )

        // Trip with 2 stops: duration 20 min + 2*5 = 30 min (0.5 hours)
        val tripWith2Stops = ProfitCalculator.calculate(
            grossFare = 6000.0,
            distanceKm = 10.0,
            durationMinutes = 20.0,
            config = baseConfig,
            stopsCount = 2
        )

        // Net profit is similar (same distance and fuel), but profitPerHour should be lower due to 10 min waiting penalty
        assertTrue(
            "Hourly profit with stops penalty should be lower than without stops",
            tripWith2Stops.profitPerHour < tripWithoutStops.profitPerHour
        )
        assertEquals(2, tripWith2Stops.stopsCount)
    }

    @Test
    fun testFuelReminderDueLogic() {
        val configNotDue = DriverConfig(
            fuelReminderEnabled = true,
            fuelReminderIntervalKm = 150.0,
            fuelReminderKmAccumulated = 110.0
        )
        assertFalse(FuelReminderHelper.isFuelReminderDue(configNotDue))

        val configDue = DriverConfig(
            fuelReminderEnabled = true,
            fuelReminderIntervalKm = 150.0,
            fuelReminderKmAccumulated = 152.4
        )
        assertTrue(FuelReminderHelper.isFuelReminderDue(configDue))

        val configDisabled = DriverConfig(
            fuelReminderEnabled = false,
            fuelReminderIntervalKm = 150.0,
            fuelReminderKmAccumulated = 200.0
        )
        assertFalse(FuelReminderHelper.isFuelReminderDue(configDisabled))
    }

    @Test
    fun testDriverConfigNewFieldsDefaults() {
        val config = DriverConfig()
        assertTrue(config.fuelReminderEnabled)
        assertEquals(150.0, config.fuelReminderIntervalKm, 0.01)
        assertEquals(0.0, config.fuelReminderKmAccumulated, 0.01)
        assertTrue(config.alertMultipleStops)
        assertEquals(5, config.stopWaitPenaltyMinutes)
        assertFalse(config.floatingBubbleMode)
    }
}
