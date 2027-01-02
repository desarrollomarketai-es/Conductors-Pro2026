package com.example

import com.example.data.model.PlatformType
import com.example.domain.TripOfferOcrParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Matriz sintética determinista de 500 tarjetas de solicitud.
 * No sustituye capturas reales: comprueba el parser con variantes controladas
 * de Uber, DiDi y Cabify, incluyendo destinos completos, por barrio y ocultos.
 */
class TripOfferParser500ScenarioTest {
    private data class Fixture(
        val platform: PlatformType,
        val packageName: String,
        val raw: String,
        val expectedFare: Double
    )

    private fun fixture(index: Int): Fixture {
        val platformIndex = (index - 1) % 3
        val fare = 3_000 + (index * 37 % 7_000)
        // Formato argentino realista: separador de miles con punto.
        val formattedFare = "%,d".format(java.util.Locale.US, fare).replace(",", ".")
        // Las apps alternan símbolo $, código ARS antes/después y decimales OCR.
        val fareText = when (index % 4) {
            0 -> "ARS $formattedFare"
            1 -> "$formattedFare ARS"
            2 -> "$ $formattedFare"
            else -> "ARS $formattedFare,00"
        }
        val origin = if (index % 4 == 0) "San Miguel" else "Av. Presidente Perón $index, San Miguel, Buenos Aires"
        val destination = when (index % 3) {
            0 -> null
            1 -> "Palermo"
            else -> "Av. Santa Fe $index, CABA, Buenos Aires"
        }
        return when (platformIndex) {
            0 -> Fixture(
                PlatformType.UBER,
                "com.ubercab.driver",
                """
                    UberX
                    $fareText
                    A 3 min (1.2 km) de distancia
                    $origin
                    Viaje: 12 min (5.8 km)
                    ${destination.orEmpty()}
                    Me interesa
                """.trimIndent(),
                fare.toDouble()
            )
            1 -> Fixture(
                PlatformType.DIDI,
                "com.didiglobal.driver",
                """
                    Solicitud de viaje
                    $fareText
                    DiDi Express
                    6,2 km • 15 min
                    $origin
                    ${destination?.let { "Destino: $it" }.orEmpty()}
                    Aceptar
                """.trimIndent(),
                fare.toDouble()
            )
            else -> Fixture(
                PlatformType.CABIFY,
                "com.cabify.driver",
                """
                    Petición de viaje
                    $fareText
                    Cabify Lite
                    3,5 km • 12 min
                    $origin
                    ${destination?.let { "Destino: $it" }.orEmpty()}
                    Aceptar viaje
                """.trimIndent(),
                fare.toDouble()
            )
        }
    }

    @Test
    fun parses500CrossPlatformOfferScenariosWithCompleteAndIncompleteAddresses() {
        val counts = mutableMapOf<PlatformType, Int>()
        var missingDestination = 0
        var neighborhoodDestination = 0
        var abbreviatedOrigin = 0

        for (index in 1..500) {
            val fixture = fixture(index)
            val parsed = TripOfferOcrParser.parse(fixture.raw, fixture.packageName)
            assertNotNull(
                "La oferta sintética #$index (${fixture.platform}) debe reconocerse. Texto: ${fixture.raw}",
                parsed
            )
            assertEquals("Plataforma incorrecta en caso #$index", fixture.platform, parsed!!.platform)
            assertEquals("Importe incorrecto en caso #$index", fixture.expectedFare, parsed.grossFare, 0.1)
            assertEquals("Origen no debe quedar vacío en caso #$index", false, parsed.origin.isBlank())

            counts[fixture.platform] = (counts[fixture.platform] ?: 0) + 1
            if (index % 4 == 0) abbreviatedOrigin++
            when (index % 3) {
                0 -> missingDestination++
                1 -> neighborhoodDestination++
            }
        }

        assertEquals(167, counts[PlatformType.UBER])
        assertEquals(167, counts[PlatformType.DIDI])
        assertEquals(166, counts[PlatformType.CABIFY])
        assertEquals(166, missingDestination)
        assertEquals(167, neighborhoodDestination)
        assertEquals(125, abbreviatedOrigin)
    }

    @Test
    fun rejects150NonOfferScreensAcrossAllThreeDriverApps() {
        val packages = listOf(
            "com.ubercab.driver",
            "com.didiglobal.driver",
            "com.cabify.driver"
        )
        repeat(150) { index ->
            val pkg = packages[index % packages.size]
            val text = """
                Ganancias de hoy
                Saldo actual: $ ${10_000 + index * 13}
                ${index % 5 + 1} viajes completados
                Tiempo en línea ${index % 8 + 1} h
                Mapa de demanda
                ${index % 9 + 1}.4 km
                ${index % 7 + 1} min
                Billetera
            """.trimIndent()
            assertNull("Pantalla no-oferta #$index de $pkg no debe crear viaje", TripOfferOcrParser.parse(text, pkg))
        }
    }
}
