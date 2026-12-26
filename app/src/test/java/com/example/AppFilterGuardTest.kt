package com.example

import com.example.domain.AppFilterGuard
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppFilterGuardTest {

    @Test
    fun `rejects idle online Uber screen without active offer`() {
        val idleScreen = """
            Estás en línea
            Buscando viajes
            Ganancias de hoy: $18.450
        """.trimIndent()

        assertFalse(AppFilterGuard.hasAuthenticDriverOfferBrand(idleScreen, "com.ubercab.driver"))
    }

    @Test
    fun `allows active Uber offer even when background status says estas en linea and shows todays earnings`() {
        val offerOverMap = """
            Estás en línea
            Ganancias de hoy: $18.450
            UberX
            Exclusivo
            $6.400
            A 1.2 km (4 min)
            Av. Santa Fe 2450, Palermo
            Viaje: 7.5 km (18 min)
            Av. Corrientes 1200, San Nicolás
            Toca para aceptar
        """.trimIndent()

        assertFalse(AppFilterGuard.containsBlockedChatOrMediaSignals(offerOverMap))
        assertFalse("La tarjeta explícita debe prevalecer sobre las ganancias del mapa de fondo", AppFilterGuard.isEarningsOrWalletScreen(offerOverMap))
        assertTrue(AppFilterGuard.hasAuthenticDriverOfferBrand(offerOverMap, "com.ubercab.driver"))
    }


    @Test
    fun `blocks earnings summary even when background map exposes distance and duration`() {
        val earnings = """
            Ganancias de hoy $18.450
            Tiempo conectado 8 h
            4.2 km · 12 min
            Saldo disponible $2.300
        """.trimIndent()
        assertTrue(AppFilterGuard.isEarningsOrWalletScreen(earnings))
        assertFalse(AppFilterGuard.hasAuthenticDriverOfferBrand(earnings, "com.ubercab.driver"))
    }

    @Test
    fun `allows active offer when a mission counter 3_10 is visible on screen`() {
        val offerWithMissionCounter = """
            3/10
            UberX
            Aceptar
            $5.200
            6.8 km • 15 min
            Av. Cabildo 1800
            Av. Córdoba 3200
        """.trimIndent()

        assertFalse(AppFilterGuard.containsBlockedChatOrMediaSignals(offerWithMissionCounter))
        assertTrue(AppFilterGuard.hasAuthenticDriverOfferBrand(offerWithMissionCounter, "com.ubercab.driver"))
    }

    @Test
    fun `blocks WhatsApp chat signals cleanly`() {
        val whatsappScreen = """
            ~ Carlos
            10:05 ✓✓
            jajaja nos vemos mas tarde
            Escribe un mensaje
        """.trimIndent()

        assertTrue(AppFilterGuard.containsBlockedChatOrMediaSignals(whatsappScreen))
        assertFalse(AppFilterGuard.hasAuthenticDriverOfferBrand(whatsappScreen, "com.whatsapp"))
    }
}
