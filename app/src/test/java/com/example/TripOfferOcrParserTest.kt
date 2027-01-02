package com.example

import com.example.data.model.PlatformType
import com.example.domain.AppFilterGuard
import com.example.domain.TripOfferOcrParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripOfferOcrParserTest {

    @Test
    fun testUberOfferFromScreenshot() {
        val rawText = """
            Juntos Exclusivo X
            ARS5,992
            Identidad digital verificada
            ★ 4.90 (895)
            A 4 min (1.5 km)
            Avenida Bartolomé Mitre, San Miguel, San Miguel
            Viaje: 23 min (9.2 km)
            Potosí, Trujui, Moreno
            Aceptar
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(rawText, "com.ubercab.driver")
        assertNotNull(parsed)
        assertEquals(PlatformType.UBER, parsed!!.platform)
        assertEquals(5992.0, parsed.grossFare, 0.01)
        assertEquals(10.7, parsed.distanceKm, 0.1)
        assertEquals(27.0, parsed.durationMinutes, 0.1)
        assertEquals("Avenida Bartolomé Mitre, San Miguel, San Miguel", parsed.origin)
        assertEquals("Potosí, Trujui, Moreno", parsed.destination)
    }

    @Test
    fun testNonOfferEarningsSummaryIsRejected() {
        val rawText = """
            Ganancias de hoy
            $ 25.400
            Saldo actual: $ 18.200
            4 viajes completados
            Billetera
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(rawText, "com.ubercab.driver")
        org.junit.Assert.assertNull("Earnings screen must NOT trigger offer", parsed)
    }

    @Test
    fun testUberDailyEarningsAreRejectedEvenWhenMapShowsKmAndMinutes() {
        val rawText = """
            Uber Driver
            Ganancias de hoy
            $ 25.400
            4 viajes completados
            Tiempo en línea 5 h 32 min
            Mapa de demanda
            2.4 km
            8 min
            Saldo actual $ 18.200
        """.trimIndent()

        assertTrue(
            "Daily earnings panel must be classified as non-offer even with background map metrics",
            com.example.domain.AppFilterGuard.isEarningsOrWalletScreen(rawText)
        )
        org.junit.Assert.assertFalse(
            "Earnings panel must not pass the authentic-offer gate",
            com.example.domain.AppFilterGuard.hasAuthenticDriverOfferBrand(rawText, "com.ubercab.driver")
        )
        org.junit.Assert.assertNull(
            "Accumulated earnings must never become a trip fare",
            TripOfferOcrParser.parse(rawText, "com.ubercab.driver")
        )
    }

    @Test
    fun testRealUberOfferNotBlockedByBackgroundEarningsWhenExplicitOfferCardExists() {
        val rawText = """
            Ganancias de hoy $ 25.400
            Saldo actual $ 18.200
            UberX
            $ 5.200
            2.1 km · 6 min de distancia
            5.8 km · 14 min de viaje
            Av. Santa Fe 1234
            Av. Cabildo 2500
            Toca para aceptar
        """.trimIndent()

        assertTrue(
            "An explicit offer card must be allowed even if the app background shows daily earnings",
            com.example.domain.AppFilterGuard.hasAuthenticDriverOfferBrand(rawText, "com.ubercab.driver")
        )
        val parsed = TripOfferOcrParser.parse(rawText, "com.ubercab.driver")
        assertNotNull("The actual offer fare must still be parsed", parsed)
        assertEquals(5200.0, parsed!!.grossFare, 0.1)
    }

    @Test
    fun testNonOfferPromoQuestIsRejected() {
        val rawText = """
            Desafío de la semana
            Completa 20 viajes para ganar $15.000 extra
            Progreso: 12/20
            Aceptar
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(rawText, "com.ubercab.driver")
        org.junit.Assert.assertNull("Promo quest must NOT trigger offer", parsed)
    }

    @Test
    fun testDiDiPoneTuPrecioOfferFromUserScreenshot() {
        val rawText = """
            Poné Tu Precio · Pago en efecti...
            $2.700
            4 punto(s)
            ★ 4,89 · 154 viajes
            6min (1,6km)
            Marcos Sastre 1463, B1663LAC San Miguel, Provincia de Buen...
            6min (2,3km)
            Penta San Miguel, José M. Zapiola 1350, B1663FIE San Mi...
            Aceptar por $2.700
            $2.800
            $2.900
            $2.900
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(rawText, "com.didiglobal.driver")
        assertNotNull("Must parse DiDi offer from user screenshot", parsed)
        assertEquals(PlatformType.DIDI, parsed!!.platform)
        assertEquals(2700.0, parsed.grossFare, 0.01)
        assertEquals(3.9, parsed.distanceKm, 0.1)
        assertEquals(12.0, parsed.durationMinutes, 0.1)
    }

    @Test
    fun testGpsNavigationTrafficLightIsRejected() {
        val rawText = """
            Semáforo a 150 m
            En 300 m gire a la derecha
            Av. Dr. Ricardo Balbín
            Llegada 16:45
            14 min (5.2 km)
            Velocidad actual 42 km/h
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(rawText, "com.google.android.apps.maps")
        org.junit.Assert.assertNull("GPS navigation / Traffic light screen must NEVER trigger offer", parsed)
    }

    @Test
    fun testInProgressTripWithPassengerIsRejected() {
        val rawText = """
            Pasajero a bordo
            En camino al destino
            Av. Santa Fe 2100
            Llegada en 18 min (6.8 km)
            Finalizar viaje
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(rawText, "com.didiglobal.driver")
        org.junit.Assert.assertNull("Active in-progress ride must NEVER trigger offer", parsed)
    }

    @Test
    fun testThirdPartyOverlayHelperIsRejected() {
        val rawText = """
            Maxymo Driver Companion
            Ganancia limpia: $ 3.500
            Por hora: $ 9.000/h
            Distancia: 4.2 km
            Tocar para cerrar
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(rawText, "com.example.otherapp")
        org.junit.Assert.assertNull("Other overlay apps must NEVER trigger offer", parsed)
    }

    @Test
    fun testInDriveOffer() {
        val rawText = """
            Oferta del pasajero
            $ 4.500
            Efectivo
            2.5 km • 8 min
            Origen: Calle 50
            Destino: Carrera 7
            Aceptar
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(rawText, "com.indriver")
        assertNotNull(parsed)
        assertEquals(PlatformType.AREMO, parsed!!.platform)
        assertEquals(4500.0, parsed.grossFare, 0.01)
        assertEquals(2.5, parsed.distanceKm, 0.1)
        assertEquals(8.0, parsed.durationMinutes, 0.1)
    }

    @Test
    fun testDiDiDynamicSurgeOffer() {
        val rawText = """
            Pago en efectivo
            $6.600
            $1.900 de tarifa base dinámica
            ★ 4,89 • 35 viajes
            ⬆ 3min (384m)
            César H. Malnatti 2296, San Miguel
            ⬇ 28min (10,7km)
            Peru 8502, Moreno
            Aceptar
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(rawText, "com.didiglobal.driver")
        assertNotNull("Must parse DiDi surge offer", parsed)
        assertEquals(PlatformType.DIDI, parsed!!.platform)
        assertEquals(6600.0, parsed.grossFare, 0.01)
        assertEquals(1900.0, parsed.dynamicBonus, 0.01)
        assertEquals(11.1, parsed.distanceKm, 0.2)
        assertEquals(31.0, parsed.durationMinutes, 0.2)
    }

    @Test
    fun testDiDiOfferWith4Points() {
        val rawText = """
            Pago en efectivo
            $3.100
            4 punto(s)
            $1.900 de tarifa base dinámica
            ★ 4,94 · 244 viajes
            ⬆ 4min (993m)
            Güemes 954, San Miguel
            ⬇ 13min (4,4km)
            Benito Juárez 4144, San Miguel
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(rawText, "com.didiglobal.driver")
        assertNotNull("Must parse DiDi offer with points", parsed)
        assertEquals(3100.0, parsed!!.grossFare, 0.01)
        assertEquals(1900.0, parsed.dynamicBonus, 0.01)
        assertEquals(5.4, parsed.distanceKm, 0.2)
        assertEquals(17.0, parsed.durationMinutes, 0.2)
    }

    @Test
    fun testRejectIdleSearchingMapAndReferral() {
        val rawText = """
            Centro de viajes ... Nuevo Más
            Referí y genera $100,000
            Invita amigos a registrarse y gana FACILÍSIMO
            Conocé más
            Buscando
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(rawText, "com.didiglobal.driver")
        org.junit.Assert.assertNull("Must reject idle searching map and referral banners", parsed)
    }

    @Test
    fun testRejectPostAcceptanceScreenWithPassengerName() {
        val rawText = """
            Recoger a Juan
            Güemes 954, San Miguel
            13min (4,4km)
            Desliza para arribar
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(rawText, "com.didiglobal.driver")
        org.junit.Assert.assertNull("Must reject post-acceptance in-progress trip screen", parsed)
    }

    @Test
    fun testRejectUberProLevelAndRewardScreen() {
        val rawText = """
            Uber Pro
            Nivel Platino
            85% para acceder al nivel diamante
            450 puntos acumulados
            Saldo actual: $42.500
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(rawText, "com.ubercab.driver")
        org.junit.Assert.assertNull("Must reject Uber Pro level stats and saldo", parsed)
    }

    @Test
    fun testParseUberXRealOffer() {
        val rawText = """
            UberX
            $ 4.250,00
            ★ 4.91
            2.1 km • 6 min de distancia
            Av. Santa Fe 1234
            5.8 km • 14 min de viaje
            Av. Cabildo 2500
            Toca para aceptar
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(rawText, "com.ubercab.driver")
        assertNotNull("Must parse UberX offer", parsed)
        assertEquals(PlatformType.UBER, parsed!!.platform)
        assertEquals(4250.0, parsed.grossFare, 0.1)
        assertEquals(7.9, parsed.distanceKm, 0.2)
        assertEquals(20.0, parsed.durationMinutes, 0.2)
    }

    @Test
    fun testRejectOurOwnAppSettingsScreen() {
        val rawText = """
            DATOS DEL VEHÍCULO Y ODÓMETRO
            Kilómetros Actuales del Auto (Km Odómetro): 120000
            Consumo por 100 km: 8.5
            Precio por litro: 1150
            Guardar Parámetros
            ZONAS A EVITAR / SEGURIDAD
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(rawText, "com.aistudio.calculadoraconductor")
        org.junit.Assert.assertNull("Must reject our own app's internal screen", parsed)
    }

    @Test
    fun testProfitCalculatorDetectsRestrictedZone() {
        val config = com.example.data.model.DriverConfig(
            restrictedZones = listOf("Fuerte Apache", "Villa 1-11-14", "José C. Paz")
        )
        val trip = com.example.domain.ProfitCalculator.calculate(
            grossFare = 9500.0,
            distanceKm = 10.0,
            durationMinutes = 20.0,
            config = config,
            origin = "Av Santa Fe 1200",
            destination = "Entrada Fuerte Apache bloque 2",
            rawText = "UberX $9500 Entrada Fuerte Apache bloque 2"
        )

        org.junit.Assert.assertTrue("Trip in restricted zone must be flagged unsafe", trip.isUnsafeZone)
        assertEquals("Fuerte Apache", trip.unsafeZoneName)
        assertEquals("UNSAFE_ZONE", trip.decision)
    }

    @Test
    fun testUberOfferWithNumber99IsNotClassifiedAsDiDi() {
        val rawText = """
            UberX
            $ 4.990,00
            ★ 4.95 (99 viajes)
            2.5 km • 8 min
            Calle 99 N° 1234
            Destino: Av. San Martín 500
            Toca para aceptar
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(rawText, "")
        assertNotNull(parsed)
        assertEquals("Must be classified as UBER and NOT DiDi", PlatformType.UBER, parsed!!.platform)
        assertEquals(4990.0, parsed.grossFare, 0.1)
    }

    @Test
    fun testDiDiOfferClassification() {
        val rawText = """
            DiDi Express
            $ 3.800,00
            Tarifa base dinámica +$300
            3.2 km • 10 min
            Origen: Av. Callao 1200
            Destino: Av. Las Heras 2300
            Aceptar por $3.800
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(rawText, "com.didiglobal.driver")
        assertNotNull(parsed)
        assertEquals("Must be classified as DIDI", PlatformType.DIDI, parsed!!.platform)
    }

    @Test
    fun testWhatsAppSharedDiDiQuestScreenshotIsCompletelyRejected() {
        val rawText = """
            ← ~ Carlos
            +54 9 11 3469-0237
            ¡Te esperan hasta $105.000 en premios!
            Total: $105.000
            01 de sep. - 06 de sep.
            Completa 20 viaje(s) 0/20
            $15.000
            Completa 35 viaje(s) Bloqueado
            $90.000
            en uber de hecho daba bonos???
            Jajajaj hace tanto de eso ... 🥺
            10:05 ✓
            Mensaje
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(rawText, "com.whatsapp")
        org.junit.Assert.assertNull("WhatsApp chat with promo quest screenshot MUST be rejected", parsed)

        // Even if sourcePackage was screen_capture_ocr without package identity
        val parsedNoPkg = TripOfferOcrParser.parse(rawText, "screen_capture_ocr")
        org.junit.Assert.assertNull("WhatsApp text must be rejected even from screen capture OCR", parsedNoPkg)

        val hasBlockedSignals = com.example.domain.AppFilterGuard.containsBlockedChatOrMediaSignals(rawText)
        org.junit.Assert.assertTrue("Must detect blocked chat/media signals in WhatsApp screenshot", hasBlockedSignals)
    }

    @Test
    fun testDiDiQuestRewardScreenAloneIsRejected() {
        val rawText = """
            ¡Te esperan hasta $105.000 en premios!
            Total: $105.000
            01 de sep. - 06 de sep.
            Completa 20 viaje(s) 0/20
            $15.000
            Completa 35 viaje(s) Bloqueado
            $90.000
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(rawText, "com.didiglobal.driver")
        org.junit.Assert.assertNull("DiDi promotional quest screen must NEVER trigger a trip offer", parsed)
    }

    @Test
    fun testVoiceAssistantGeneratesClearSpeech() {
        val config = com.example.data.model.DriverConfig(language = "es")
        val trip = com.example.data.model.TripRecord(
            platform = "UBER",
            grossFare = 4500.0,
            netProfit = 3600.0,
            distanceKm = 6.0,
            durationMinutes = 15.0,
            decision = "PROFITABLE"
        )
        val speech = com.example.domain.VoiceAssistant.buildOfferSpeechText(trip, config)
        org.junit.Assert.assertTrue("Speech must contain Uber", speech.contains("Uber", ignoreCase = true))
        org.junit.Assert.assertTrue("Speech must contain 3600", speech.contains("3600"))
        org.junit.Assert.assertTrue("Speech must contain rentable", speech.contains("rentable", ignoreCase = true))
    }

    @Test
    fun testCsvReportContentGeneration() {
        val trips = listOf(
            com.example.data.model.TripRecord(
                id = 1L,
                platform = "UBER",
                grossFare = 5000.0,
                netProfit = 3800.0,
                fuelCost = 800.0,
                maintenanceCost = 400.0,
                distanceKm = 10.0,
                durationMinutes = 25.0,
                profitPerHour = 9120.0,
                profitPerKm = 380.0,
                origin = "Palermo, Buenos Aires",
                destination = "Belgrano, Buenos Aires",
                passengerRating = 4.95,
                passengerTrips = 150,
                passengerVerified = true,
                decision = "PROFITABLE"
            )
        )

        val csvContent = com.example.domain.TripReportExporter.generateCsvContent(trips)
        org.junit.Assert.assertTrue("CSV must have header with Plataforma", csvContent.contains("Plataforma"))
        org.junit.Assert.assertTrue("CSV must have Net Profit header", csvContent.contains("Ganancia Neta"))
        org.junit.Assert.assertTrue("CSV must include Uber trip", csvContent.contains("UBER"))
        org.junit.Assert.assertTrue("CSV must include Palermo", csvContent.contains("Palermo"))
        org.junit.Assert.assertTrue("CSV must include 4.95", csvContent.contains("4.95"))
    }

    @Test
    fun testHistoryRetentionConfigDefaultsAndBounds() {
        val defaultConfig = com.example.data.model.DriverConfig()
        org.junit.Assert.assertEquals(0, defaultConfig.historyRetentionDays)
        org.junit.Assert.assertEquals(10, defaultConfig.autoDismissSeconds)

        val customConfig = defaultConfig.copy(historyRetentionDays = 90, autoDismissSeconds = 15)
        org.junit.Assert.assertEquals(90, customConfig.historyRetentionDays)
        org.junit.Assert.assertEquals(15, customConfig.autoDismissSeconds)
    }

    @Test
    fun testRejectChatWithPassengerInDriverApp() {
        val chatText = """
            Chat con el pasajero
            Escribe un mensaje...
            Estoy en camino, llego en 3 min
            Llamar al pasajero
        """.trimIndent()

        val parsedUber = TripOfferOcrParser.parse(chatText, "com.ubercab.driver")
        org.junit.Assert.assertNull("Must reject chat screens in Uber", parsedUber)

        val parsedDiDi = TripOfferOcrParser.parse(chatText, "com.didiglobal.driver")
        org.junit.Assert.assertNull("Must reject chat screens in DiDi", parsedDiDi)

        val parsedCabify = TripOfferOcrParser.parse(chatText, "com.cabify.driver")
        org.junit.Assert.assertNull("Must reject chat screens in Cabify", parsedCabify)
    }

    @Test
    fun testRejectActiveTripScreensInCabifyAndUber() {
        val activeCabifyText = """
            Punto de recogida
            Llegada al punto de recogida
            Esperando al pasajero
            Iniciar trayecto
            Cobro en efectivo: $5.200
        """.trimIndent()

        val parsedCabify = TripOfferOcrParser.parse(activeCabifyText, "com.cabify.driver")
        org.junit.Assert.assertNull("Must reject active ongoing ride screens in Cabify", parsedCabify)

        val activeUberText = """
            En camino al punto de recogida
            Pasajero a bordo
            Detener solicitudes
            Finalizar viaje
        """.trimIndent()

        val parsedUber = TripOfferOcrParser.parse(activeUberText, "com.ubercab.driver")
        org.junit.Assert.assertNull("Must reject ongoing active ride in Uber", parsedUber)
    }

    @Test
    fun testRejectScheduledReservationsAgendaBrowsing() {
        val agendaText = """
            Agenda de reservas
            Reservas disponibles
            Viajes programados para mañana
            10:30 AM • 15 km • 35 min
            Ver agenda
        """.trimIndent()

        val parsedCabify = TripOfferOcrParser.parse(agendaText, "com.cabify.driver")
        org.junit.Assert.assertNull("Must reject scheduled reservations list browsing in Cabify", parsedCabify)

        val parsedUber = TripOfferOcrParser.parse(agendaText, "com.ubercab.driver")
        org.junit.Assert.assertNull("Must reject scheduled reservations list browsing in Uber", parsedUber)
    }

    @Test
    fun testRejectLooseWordsInCabifyWithoutAlertMarkers() {
        val nonAlertText = """
            Historial de viajes
            Detalle del servicio
            Viaje completado ayer
            Cobro realizado: $3.500
            Calificar pasajero
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(nonAlertText, "com.cabify.driver")
        org.junit.Assert.assertNull("Must reject loose words in Cabify past trip receipts", parsed)
    }

    @Test
    fun testParseCabifyAuthenticOfferAlert() {
        val authenticCabifyAlert = """
            Petición de viaje
            $ 4.500,00
            Cabify Lite
            3,5 km • 12 min
            Av. Corrientes 1500
            Destino: Av. Santa Fe 2200
            Aceptar viaje
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(authenticCabifyAlert, "com.cabify.driver")
        org.junit.Assert.assertNotNull("Must parse authentic Cabify offer alert", parsed)
        org.junit.Assert.assertEquals(PlatformType.CABIFY, parsed!!.platform)
        org.junit.Assert.assertEquals(4500.0, parsed.grossFare, 0.01)
        org.junit.Assert.assertEquals(3.5, parsed.distanceKm, 0.1)
        org.junit.Assert.assertEquals(12.0, parsed.durationMinutes, 0.1)
        org.junit.Assert.assertEquals("Av. Corrientes 1500", parsed.origin)
        org.junit.Assert.assertEquals("Av. Santa Fe 2200", parsed.destination)
    }

    @Test
    fun testParseDiDiAuthenticOfferAlert() {
        val authenticDiDiAlert = """
            Solicitud de viaje
            $ 3.800
            DiDi Express
            6,2 km • 15 min
            Av. Rivadavia 2000
            Destino: Calle Florida 400
            Aceptar
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(authenticDiDiAlert, "com.didiglobal.driver")
        org.junit.Assert.assertNotNull("Must parse authentic DiDi offer alert", parsed)
        org.junit.Assert.assertEquals(PlatformType.DIDI, parsed!!.platform)
        org.junit.Assert.assertEquals(3800.0, parsed.grossFare, 0.01)
        org.junit.Assert.assertEquals(6.2, parsed.distanceKm, 0.1)
        org.junit.Assert.assertEquals(15.0, parsed.durationMinutes, 0.1)
        org.junit.Assert.assertEquals("Av. Rivadavia 2000", parsed.origin)
        org.junit.Assert.assertEquals("Calle Florida 400", parsed.destination)
    }

    @Test
    fun testUserReportedDistanceDecimalDropFixed() {
        // User report: "viaje 3.5 km y el otro viaje 4.2 km y debe 7,7 km sin embargo el sistema lo toma como 77 km"
        val rawTextWithDroppedComma = """
            UberX
            ARS 4.800
            A 12 min (3.5 km)
            Av. San Martín 1200
            Viaje: 35 min (4.2 km)
            77 km
            Hipólito Yrigoyen 450
            Aceptar
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(rawTextWithDroppedComma, "com.ubercab.driver")
        org.junit.Assert.assertNotNull(parsed)
        org.junit.Assert.assertEquals(4800.0, parsed!!.grossFare, 0.01)
        org.junit.Assert.assertEquals(7.7, parsed.distanceKm, 0.1)
        org.junit.Assert.assertEquals(47.0, parsed.durationMinutes, 0.1)
    }

    @Test
    fun testUserReportedHoursMisreadAsHsFixed() {
        // User report: "dice 35 min uno y 12 min el otro y en vez de marcar como 47 hs... da todo negativo"
        val rawTextWithHs = """
            Solicitud de viaje
            $ 4.200
            DiDi Express
            12 min (3.5 km) • 35 min (4.2 km)
            47 hs
            Av. Maipú 800
            Destino: Hipólito Yrigoyen 450
            Aceptar
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(rawTextWithHs, "com.didiglobal.driver")
        org.junit.Assert.assertNotNull(parsed)
        org.junit.Assert.assertEquals(4200.0, parsed!!.grossFare, 0.01)
        org.junit.Assert.assertEquals(7.7, parsed.distanceKm, 0.1)
        org.junit.Assert.assertEquals(47.0, parsed.durationMinutes, 0.1)
        org.junit.Assert.assertEquals("Av. Maipú 800", parsed.origin)
        org.junit.Assert.assertEquals("Hipólito Yrigoyen 450", parsed.destination)
    }

    @Test
    fun testSingleFaintCommaDistanceCorrected() {
        val singleFaintComma = """
            Cabify
            Solicitud de viaje
            $ 4.500
            77 km • 25 min
            Av. Corrientes 3200
            Destino: Av. Córdoba 1400
            Aceptar
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(singleFaintComma, "com.cabify.driver")
        org.junit.Assert.assertNotNull(parsed)
        // 77 km with 25 min and $4.500 fare should be corrected to 7.7 km
        org.junit.Assert.assertEquals(7.7, parsed!!.distanceKm, 0.1)
        org.junit.Assert.assertEquals(25.0, parsed.durationMinutes, 0.1)
        org.junit.Assert.assertEquals("Av. Corrientes 3200", parsed.origin)
        org.junit.Assert.assertEquals("Av. Córdoba 1400", parsed.destination)
    }

    @Test
    fun testOfferWithHiddenAddressesOnMapCardIsParsedWithMetrics() {
        // Cuando Uber o DiDi muestran la oferta en pantalla chica o destino oculto sin nombres de calle:
        val offerWithoutAddresses = """
            UberX
            ARS 5.200
            A 5 min (2.1 km)
            Viaje: 18 min (7.4 km)
            Aceptar
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(offerWithoutAddresses, "com.ubercab.driver")
        assertNotNull("Offer with valid metrics and action must be accepted even if streets are omitted", parsed)
        assertEquals(PlatformType.UBER, parsed!!.platform)
        assertEquals(5200.0, parsed.grossFare, 0.1)
        assertEquals(9.5, parsed.distanceKm, 0.1) // 2.1 + 7.4
        assertEquals(23.0, parsed.durationMinutes, 0.1) // 5 + 18
    }

    @Test
    fun testOfferWithDestinationHiddenOrSingleAddressIsParsedSuccessfully() {
        // En Uber y DiDi es muy común que el destino esté oculto o solo figure 1 dirección (punto de recogida)
        val offerWithOnlyOne = """
            Solicitud de viaje
            $ 3.500
            DiDi Express
            3.5 km • 10 min
            Av. Cabildo 2000
            Aceptar
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(offerWithOnlyOne, "com.didiglobal.driver")
        assertNotNull("Offer with single address or hidden destination must be parsed", parsed)
        assertEquals(PlatformType.DIDI, parsed!!.platform)
        assertEquals(3500.0, parsed.grossFare, 0.1)
        assertTrue(parsed.origin.contains("Cabildo"))
        assertEquals("Destino según app", parsed.destination)
    }

    @Test
    fun testUberSummaryWithLegsDoesNotDoubleKmOrMinutes() {
        val rawText = """
            UberX
            Total: ARS 8,162
            ★ 4.92 (180)
            Total: 35 min (10.9 km)
            A 6 min (1.7 km)
            Av. Bartolomé Mitre 1450, San Miguel
            Viaje: 29 min (9.2 km)
            Av. Gaspar Campos 2100, José C. Paz
            Toca para aceptar
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(rawText, "com.ubercab.driver")
        assertNotNull("Must parse Uber offer with summary + legs", parsed)
        assertEquals(PlatformType.UBER, parsed!!.platform)
        assertEquals(8162.0, parsed.grossFare, 0.01)
        assertEquals(10.9, parsed.distanceKm, 0.1)
        assertEquals(35.0, parsed.durationMinutes, 0.1)
        assertEquals("Av. Bartolomé Mitre 1450, San Miguel", parsed.origin)
        assertEquals("Av. Gaspar Campos 2100, José C. Paz", parsed.destination)
    }

    @Test
    fun testUberUnlabeledSummaryAboveLegsIsNotAddedToPickup() {
        val rawText = """
            UberX
            ARS 8,162
            35 min (10.9 km)
            A 6 min (1.7 km)
            Av. Bartolomé Mitre 1450, San Miguel
            Viaje: 29 min (9.2 km)
            Potosí 400, Moreno
            Toca para aceptar
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(rawText, "com.ubercab.driver")
        assertNotNull("Must parse Uber offer with unlabeled header summary", parsed)
        assertEquals(8162.0, parsed!!.grossFare, 0.01)
        assertEquals(10.9, parsed.distanceKm, 0.1)
        assertEquals(35.0, parsed.durationMinutes, 0.1)
    }

    @Test
    fun testUberAccessibilityCompositeAndDuplicateNodesDoNotDouble() {
        val rawText = """
            UberX
            ARS 8,162
            35 min (10.9 km)
            A 6 min (1.7 km)
            Av. Bartolomé Mitre 1450, San Miguel
            Viaje: 29 min (9.2 km)
            Potosí 400, Moreno
            Toca para aceptar
            A 6 min (1.7 km)
            Viaje: 29 min (9.2 km)
            UberX ARS 8,162 35 min (10.9 km) A 6 min (1.7 km) Av. Bartolomé Mitre 1450, San Miguel Viaje: 29 min (9.2 km) Potosí 400, Moreno Toca para aceptar
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(rawText, "com.ubercab.driver")
        assertNotNull(parsed)
        assertEquals(8162.0, parsed!!.grossFare, 0.01)
        assertEquals(10.9, parsed.distanceKm, 0.1)
        assertEquals(35.0, parsed.durationMinutes, 0.1)
    }

    @Test
    fun testUberSummaryRepeatedTwiceWithoutLegsIsNotDoubled() {
        val rawText = """
            UberX
            ARS 8,162
            35 min (10.9 km)
            10.9 km • 35 min
            Av. Bartolomé Mitre 1450, San Miguel
            Potosí 400, Moreno
            Toca para aceptar
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(rawText, "com.ubercab.driver")
        assertNotNull(parsed)
        assertEquals(8162.0, parsed!!.grossFare, 0.01)
        assertEquals(10.9, parsed.distanceKm, 0.1)
        assertEquals(35.0, parsed.durationMinutes, 0.1)
    }

    @Test
    fun testUberFareWithTotalLabelUnitRatesAndIncludedSurgeIsAccurate() {
        val rawText = """
            UberX
            Total: ARS 8,162
            Incluye +ARS 1,500 de tarifa dinámica
            ARS 16.324/h • ARS 749/km
            Gana hasta ARS 25.000
            A 6 min (1.7 km)
            Av. Bartolomé Mitre 1450, San Miguel
            Viaje: 29 min (9.2 km)
            Potosí 400, Moreno
            Toca para aceptar
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(rawText, "com.ubercab.driver")
        assertNotNull(parsed)
        assertEquals(8162.0, parsed!!.grossFare, 0.01)
        assertEquals(1500.0, parsed.dynamicBonus, 0.01)
        assertEquals(10.9, parsed.distanceKm, 0.1)
        assertEquals(35.0, parsed.durationMinutes, 0.1)
    }

    @Test
    fun testUberRadarDeViajesWithSummaryAndLegs() {
        val rawText = """
            Radar de viajes
            ARS 6,400
            Total: 25 min (8.4 km)
            A 5 min (1.4 km)
            Av. Rivadavia 5400, CABA
            Viaje: 20 min (7.0 km)
            Av. Cabildo 2100, CABA
            Aceptar
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(rawText, "com.ubercab.driver")
        assertNotNull(parsed)
        assertEquals(PlatformType.UBER, parsed!!.platform)
        assertEquals(6400.0, parsed.grossFare, 0.01)
        assertEquals(8.4, parsed.distanceKm, 0.1)
        assertEquals(25.0, parsed.durationMinutes, 0.1)
    }

    @Test
    fun testRealUberMeInteresaRadarCard() {
        val raw = """
            Radar de solicitud de viaje 2
            UberX
            ARS4,330
            20 min • 6.5 km • ARS666/km est.
            Identidad digital verificada
            ★ 4.93 (691)
            +ARS545.00 incluido
            A 4 min (1.1 km) de distancia
            Avenida Primera Junta, San Miguel, San Miguel
            Viaje: 16 min (5.4 km)
            Coronel Suárez, Jose C. Paz
            Me interesa
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(raw, "com.ubercab.driver")
        assertNotNull(parsed)
        assertEquals(PlatformType.UBER, parsed!!.platform)
        assertEquals(4330.0, parsed.grossFare, 0.1)
        assertEquals(545.0, parsed.dynamicBonus, 0.1)
        assertEquals(6.5, parsed.distanceKm, 0.1)
        assertEquals(20.0, parsed.durationMinutes, 0.1)
        assertTrue(parsed.origin.contains("Primera Junta"))
        assertTrue(parsed.destination.contains("Coronel"))
    }

    @Test
    fun testRealUberExclusivoAceptarCard() {
        val raw = """
            UberX Exclusivo
            ARS6,807
            26 min • 9.4 km • ARS724/km est.
            Identidad digital verificada
            ★ 4.93 (958)
            +ARS405.00 incluido
            A 2 min (0.4 km) de distancia
            César H. Malnatti, San Miguel, San Miguel
            Viaje: 24 min (9.0 km)
            E. Zeballos, El Talar, Tigre
            Aceptar
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(raw, "com.ubercab.driver")
        assertNotNull(parsed)
        assertEquals(PlatformType.UBER, parsed!!.platform)
        assertEquals(6807.0, parsed.grossFare, 0.1)
        assertEquals(405.0, parsed.dynamicBonus, 0.1)
        assertEquals(9.4, parsed.distanceKm, 0.1)
        assertEquals(26.0, parsed.durationMinutes, 0.1)
        assertTrue(parsed.origin.contains("Malnatti"))
        assertTrue(parsed.destination.contains("Zeballos"))
    }

    @Test
    fun testRealDiDiAcceptButtonWithDynamicBonus() {
        val raw = """
            Pago en efectivo
            $3.900 ⚡1,1x
            4 points
            $2.100 de tarifa base dinámica
            ★ 4,94 • 506 viajes
            Tarjeta bancaria verificada
            6 min (1,6 km)
            Romain Rolland 1895, Los Polvorines, Malvinas Argentinas
            11 min (2,9 km)
            EES 5 "Belgrano educador", Campo de Mayo, San Miguel
            Accept
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(raw, "com.didiglobal.driver")
        assertNotNull(parsed)
        assertEquals(PlatformType.DIDI, parsed!!.platform)
        assertEquals(3900.0, parsed.grossFare, 0.1)
        assertEquals(2100.0, parsed.dynamicBonus, 0.1)
        assertEquals(4.5, parsed.distanceKm, 0.1) // 1.6 + 2.9 km
        assertEquals(17.0, parsed.durationMinutes, 0.1) // 6 + 11 min
        assertTrue(parsed.origin.contains("Romain Rolland"))
        assertTrue(parsed.destination.contains("Belgrano"))
    }

    @Test
    fun testRealCabifyReservaAceptarReserva() {
        val raw = """
            HOY, 10:22 • CABIFY
            $ 5.035 en app
            CORPORATIVO
            10:22 h
            Nueva Pompeya | Ancaste 3651, Capital Federal, Argentina
            14 min • 4 km
            Balvanera | La Rioja 682, C1221ACD Cdad. Autónoma de Buenos Aires, Argentina
            Aceptar reserva
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(raw, "com.cabify.driver")
        assertNotNull(parsed)
        assertEquals(PlatformType.CABIFY, parsed!!.platform)
        assertEquals(5035.0, parsed.grossFare, 0.1)
        assertEquals(4.0, parsed.distanceKm, 0.1)
        assertEquals(14.0, parsed.durationMinutes, 0.1)
        assertTrue(parsed.origin.contains("Ancaste"))
        assertTrue(parsed.destination.contains("La Rioja"))
    }

    @Test
    fun testRealCabifyPrioritarioAceptar() {
        val raw = """
            CABIFY PRIORITARIO
            $ 4.651 en app
            $ 1.362/km
            58 viajes • 100% • Verificado
            7 min • 1.4 km
            Constitución - Avenida Independencia, 950
            16 min • 3.4 km
            San Nicolás - Tucumán, 1
            Aceptar
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(raw, "com.cabify.driver")
        assertNotNull(parsed)
        assertEquals(PlatformType.CABIFY, parsed!!.platform)
        assertEquals(4651.0, parsed.grossFare, 0.1)
        assertEquals(4.8, parsed.distanceKm, 0.1) // 1.4 + 3.4 km
        assertEquals(23.0, parsed.durationMinutes, 0.1) // 7 + 16 min
        assertTrue(parsed.origin.contains("Independencia"))
        assertTrue(parsed.destination.contains("Tucumán"))
    }

    @Test
    fun testRealDiDiTwoLegs7Min30Min() {
        val raw = """
            Pago en efectivo
            $12.300
            1 point
            $3.400 de tarifa base dinámica
            4,94 • 274 viajes
            7 min (1,9 km)
            Pedro de Mendoza, La Matanza - Villa Madero
            30 min (14,5 km)
            German Abdala 2865, La Matanza - Isidro Casanova
            Accept
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(raw, "com.didiglobal.driver")
        assertNotNull(parsed)
        assertEquals(PlatformType.DIDI, parsed!!.platform)
        assertEquals(12300.0, parsed.grossFare, 0.1)
        assertEquals(16.4, parsed.distanceKm, 0.1) // 1.9 + 14.5 km
        assertEquals(37.0, parsed.durationMinutes, 0.1) // 7 + 30 min
        assertEquals(1.9, parsed.pickupDistKm, 0.1)
        assertEquals(7.0, parsed.pickupMins, 0.1)
        assertEquals(14.5, parsed.tripDistKm, 0.1)
        assertEquals(30.0, parsed.tripMins, 0.1)
    }

    @Test
    fun testRealDiDiSplitNodesAccessibilityFormat() {
        // En Accesibilidad de Android, a menudo los TextViews de minutos y km vienen como nodos separados
        val rawSplit = """
            Pago en efectivo
            $12.300
            1 point
            $3.400 de tarifa base dinámica
            4,94 • 274 viajes
            7 min
            (1,9 km)
            Pedro de Mendoza, La Matanza - Villa Madero
            30 min
            (14,5 km)
            German Abdala 2865, La Matanza - Isidro Casanova
            Accept
        """.trimIndent()

        val parsed = TripOfferOcrParser.parse(rawSplit, "com.didiglobal.driver")
        assertNotNull(parsed)
        assertEquals(PlatformType.DIDI, parsed!!.platform)
        assertEquals(12300.0, parsed.grossFare, 0.1)
        assertEquals(16.4, parsed.distanceKm, 0.1) // 1.9 + 14.5 km
        assertEquals(37.0, parsed.durationMinutes, 0.1) // 7 + 30 min
        assertEquals(1.9, parsed.pickupDistKm, 0.1)
        assertEquals(7.0, parsed.pickupMins, 0.1)
        assertEquals(14.5, parsed.tripDistKm, 0.1)
        assertEquals(30.0, parsed.tripMins, 0.1)
        assertTrue(parsed.origin.contains("Pedro de Mendoza"))
        assertTrue(parsed.destination.contains("German Abdala"))
    }

    @Test
    fun testDefectiveAndMalformedOfferCards() {
        // 1. Uber solo con barrio/zona y sin altura de calle
        val uberZoneOnly = """
            UberX
            $ 3.450
            4 min (1.2 km)
            12 min (4.8 km)
            Palermo
            Toca para aceptar
        """.trimIndent()
        val parsedZone = TripOfferOcrParser.parse(uberZoneOnly, "com.ubercab.driver")
        assertNotNull("Debe aceptar oferta Uber con solo barrio/zona", parsedZone)
        assertEquals(3450.0, parsedZone!!.grossFare, 0.1)

        // 2. Uber sin distancia (solo minutos) -> debe estimar distancia proporcional
        val uberNoKm = """
            Uber Priority
            $ 4.800
            15 min
            Av. Santa Fe 1200
            Toca para aceptar
        """.trimIndent()
        val parsedNoKm = TripOfferOcrParser.parse(uberNoKm, "com.ubercab.driver")
        assertNotNull("Debe aceptar oferta Uber sin km explícitos", parsedNoKm)
        assertTrue(parsedNoKm!!.distanceKm > 0.5)

        // 3. Pantalla idle de Uber solo con saldo (sin acción de oferta) -> debe rechazarse
        val uberIdleBalanceOnly = """
            $ 45.200
            En línea
            Buscando viajes
        """.trimIndent()
        val parsedIdle = TripOfferOcrParser.parse(uberIdleBalanceOnly, "com.ubercab.driver")
        org.junit.Assert.assertNull("No debe confundir pantalla idle con saldo como oferta", parsedIdle)

        // 4. Cabify Plus con texto mínimo
        val cabifyPlus = """
            Cabify Plus
            $ 5.100
            8 min · 3.2 km
            Aceptar
        """.trimIndent()
        val parsedCabifyPlus = TripOfferOcrParser.parse(cabifyPlus, "com.cabify.driver")
        assertNotNull("Debe reconocer Cabify Plus", parsedCabifyPlus)
        assertEquals(PlatformType.CABIFY, parsedCabifyPlus!!.platform)
    }

    @Test
    fun testUberOfferWithoutDestinationOrVisibleAcceptActionIsAdmitted() {
        val rawText = """
            UberX
            ARS 5.200
            A 3 min (1.2 km) de distancia
            Viaje: 12 min (5.8 km)
            Av. Presidente Perón 1200, San Miguel
        """.trimIndent()

        assertTrue(
            "A corroborated Uber request card must pass even without destination or visible Accept text",
            AppFilterGuard.hasAuthenticDriverOfferBrand(rawText, "com.ubercab.driver")
        )
        val parsed = TripOfferOcrParser.parse(rawText, "com.ubercab.driver")
        assertNotNull("Destination must not be required to admit the offer", parsed)
        assertEquals(PlatformType.UBER, parsed!!.platform)
        assertEquals(5200.0, parsed.grossFare, 0.1)
        assertEquals(7.0, parsed.distanceKm, 0.1)
        assertTrue(parsed.origin.contains("Perón"))
    }

    @Test
    fun testUberDemandMapAmountsAndMetricsWithoutRequestCardAreRejected() {
        val mapText = """
            Uber Driver
            Alta demanda
            +ARS 3.780
            +ARS 1.510
            Champagnat
            Pilar Sur
            2.4 km
            8 min
        """.trimIndent()

        assertTrue(
            "Demand map pins must not be classified as a request card",
            !AppFilterGuard.hasAuthenticDriverOfferBrand(mapText, "com.ubercab.driver")
        )
        org.junit.Assert.assertNull(
            "Demand map amounts and background metrics must never become a trip",
            TripOfferOcrParser.parse(mapText, "com.ubercab.driver")
        )
    }

}