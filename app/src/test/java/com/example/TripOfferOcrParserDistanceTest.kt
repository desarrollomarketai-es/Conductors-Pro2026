package com.example

import com.example.data.model.DriverConfig
import com.example.data.model.PlatformType
import com.example.domain.ProfitCalculator
import com.example.domain.TripOfferOcrParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pruebas JVM de Etapa 1 para precisión de distancias mixtas (metros + km),
 * decimales con coma/punto, separación de miles, cálculo PARCIAL y viajes largos.
 */
class TripOfferOcrParserDistanceTest {

    @Test
    fun `532 m mas 4 coma 1 km suma 4 punto 632 km en formato Uber`() {
        val raw = """
            UberX
            $ 4.850
            3 min (532 m)
            Av. Santa Fe 2100
            11 min (4,1 km)
            Av. Cabildo 1500
            Aceptar
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(raw, "com.ubercab.driver")
        assertNotNull(parsed)
        assertEquals(PlatformType.UBER, parsed!!.platform)
        assertEquals(0.532, parsed.pickupDistKm, 0.0005)
        assertEquals(4.1, parsed.tripDistKm, 0.0005)
        assertEquals(4.632, parsed.distanceKm, 0.0005)
        assertEquals(14.0, parsed.durationMinutes, 0.1)
    }

    @Test
    fun `linea mixta con punto medio suma metros y kilometros sin multiplicarlos por diez`() {
        val raw = """
            DiDi Express
            $ 4.200
            2 min · 532 m · 10 min · 4,1 km
            Recogida: Av. Corrientes 3200
            Destino: Palermo Soho
            Aceptar
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(raw, "com.didiglobal.driver")
        assertNotNull(parsed)
        assertEquals(4.632, parsed!!.distanceKm, 0.0005)
    }

    @Test
    fun `metros con separador de miles 1200 m equivalen a 1 punto 2 km`() {
        val raw = """
            Cabify Plus
            $ 5.400
            4 min (1.200 m)
            9 min (3,8 km)
            Aceptar
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(raw, "com.cabify.driver")
        assertNotNull(parsed)
        assertEquals(5.0, parsed!!.distanceKm, 0.0005)
    }

    @Test
    fun `resumen total de Uber mas dos tramos no duplica la distancia`() {
        val raw = """
            UberX
            $ 9.500
            Total: 35 min (10.9 km)
            A 6 min (1,7 km) de distancia
            Viaje: 29 min (9,2 km)
            Aceptar
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(raw, "com.ubercab.driver")
        assertNotNull(parsed)
        assertEquals(10.9, parsed!!.distanceKm, 0.05)
    }

    @Test
    fun `viajes largos reales de 35 km y 80 km no se dividen por diez`() {
        val raw35 = """
            UberX
            $ 28.500
            45 min (35 km)
            Aceptar
        """.trimIndent()
        val parsed35 = TripOfferOcrParser.parse(raw35, "com.ubercab.driver")
        assertNotNull(parsed35)
        assertEquals(35.0, parsed35!!.distanceKm, 0.05)

        val raw80 = """
            UberX
            $ 64.000
            85 min (80 km)
            Aceptar
        """.trimIndent()
        val parsed80 = TripOfferOcrParser.parse(raw80, "com.ubercab.driver")
        assertNotNull(parsed80)
        assertEquals(80.0, parsed80!!.distanceKm, 0.05)
    }

    @Test
    fun `coma perdida por OCR en viaje corto urbano se corrige cuando tarifa y velocidad lo corroboran`() {
        val raw = """
            UberX
            $ 4.500
            22 min (77 km)
            Aceptar
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(raw, "com.ubercab.driver")
        assertNotNull(parsed)
        assertEquals(7.7, parsed!!.distanceKm, 0.05)
    }

    @Test
    fun `profit calculator preserva tres decimales y soporta modo parcial en cualquier plataforma`() {
        val config = DriverConfig(
            naftaPricePerLiter = 1200.0,
            naftaConsumptionPer100Km = 10.0,
            maintenanceCostPerKm = 50.0
        )

        val totalCalc = ProfitCalculator.calculate(
            grossFare = 4850.0,
            distanceKm = 4.632,
            durationMinutes = 14.0,
            config = config,
            platform = "DIDI",
            pickupDistKm = 0.532,
            pickupMins = 3.0,
            tripDistKm = 4.1,
            tripMins = 11.0,
            uberDistanceMode = "TOTAL"
        )
        assertEquals(4.632, totalCalc.distanceKm, 0.0005)

        val partialCalc = ProfitCalculator.calculate(
            grossFare = 4850.0,
            distanceKm = 4.632,
            durationMinutes = 14.0,
            config = config,
            platform = "DIDI",
            pickupDistKm = 0.532,
            pickupMins = 3.0,
            tripDistKm = 4.1,
            tripMins = 11.0,
            uberDistanceMode = "PARCIAL"
        )
        // En modo PARCIAL evalúa costos y rentabilidad contra el tramo de viaje (4.1 km / 11 min),
        // manteniendo mayor rentabilidad por km que el modo TOTAL sobre 4.632 km.
        assertEquals(4.1, partialCalc.distanceKm, 0.0005)
        assertTrue(partialCalc.profitPerKm > totalCalc.profitPerKm)
        assertTrue(partialCalc.netProfit > totalCalc.netProfit)
    }
}
