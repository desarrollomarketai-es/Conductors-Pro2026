package com.example.domain

import com.example.data.model.PlatformType
import java.util.Locale
import java.util.regex.Pattern

data class ParsedTripOffer(
    val platform: PlatformType,
    val grossFare: Double,
    val distanceKm: Double,
    val durationMinutes: Double,
    val dynamicBonus: Double,
    val origin: String,
    val destination: String,
    val rawExtractedText: String,
    val confidenceScore: Float,
    val passengerRating: Double? = null,
    val passengerTrips: Int? = null,
    val passengerVerified: Boolean = false,
    val stopsCount: Int = 0,
    // Uber desglose: recogida + viaje por separado (para HUD y cálculo configurable)
    val pickupDistKm: Double = 0.0,
    val pickupMins: Double = 0.0,
    val tripDistKm: Double = 0.0,
    val tripMins: Double = 0.0
)

data class AddressExtractionResult(
    val origin: String,
    val destination: String,
    val pickupDistKm: Double = 0.0,
    val pickupMins: Double = 0.0,
    val tripDistKm: Double = 0.0,
    val tripMins: Double = 0.0,
    val summaryDistKm: Double = 0.0,
    val summaryMins: Double = 0.0
)

object TripOfferOcrParser {

    /**
     * Parse raw text captured from accessibility or screen capture OCR.
     * Returns ParsedTripOffer ONLY when a legitimate, active ride offer is present.
     */
    fun parse(rawText: String, sourcePackage: String = ""): ParsedTripOffer? {
        return try {
            parseInternal(rawText, sourcePackage)
        } catch (e: Throwable) {
            android.util.Log.e("TripOfferOcrParser", "Safe catch in parse: ${e.message}")
            null
        }
    }

    private fun parseInternal(rawText: String, sourcePackage: String): ParsedTripOffer? {
        if (rawText.isBlank() || rawText.length < 5) return null

        // Quick rejection of blocked messaging, photos, social or system packages
        if (AppFilterGuard.isBlockedPackage(sourcePackage) || AppFilterGuard.containsBlockedChatOrMediaSignals(rawText)) {
            return null
        }
        // Nunca interpretar el dinero acumulado de Uber como tarifa de un viaje.
        // Esta guarda prevalece sobre métricas km/min que puedan pertenecer al mapa.
        if (AppFilterGuard.isEarningsOrWalletScreen(rawText)) return null

        // 0. Filter out our own app's overlay/dialog text lines
        val filteredLines = rawText.split("\n", "\r").map { it.trim() }.filter { line ->
            if (line.isBlank()) return@filter false
            val lower = line.lowercase(Locale.ROOT)
            !lower.contains("ganancia limpia") &&
                    !lower.contains("tocar para cerrar") &&
                    !lower.contains("monitor de actividad") &&
                    !lower.contains("prueba directa de ventana") &&
                    !lower.contains("asistente en vivo") &&
                    !lower.contains("historial de viajes") &&
                    !lower.contains("servicio de accesibilidad") &&
                    !lower.contains("superposición de pantalla") &&
                    !lower.contains("calculadora conductor") &&
                    !lower.contains("lector de pantalla") &&
                    !lower.contains("monto ofrecido") &&
                    !lower.contains("arrastrar burbuja") &&
                    !lower.contains("burbuja") &&
                    !lower.contains("conductores pro") &&
                    !lower.contains("impulsa meta")
        }

        // Deduplicate exact repeated lines and drop composite parent contentDescription lines
        // whose individual child lines are already present in the capture.
        val rawLines = deduplicateLinesAndComposites(filteredLines)

        val cleanText = rawLines.joinToString("\n")
        if (cleanText.isBlank() || cleanText.length < 5) return null

        // Require positive proof of an authentic rideshare offer brand/marker
        if (!AppFilterGuard.hasAuthenticDriverOfferBrand(cleanText, sourcePackage)) {
            return null
        }

        // 0.1 Strict check: REJECT non-offer screens (Earnings summary, wallet, historical trips, promo, GPS nav)
        if (isNonOfferScreen(cleanText)) {
            return null
        }

        // =====================================================================
        // EXTRACCIÓN DE DIRECCIONES Y VALIDACIÓN INTELIGENTE:
        // Las apps (especialmente Uber y DiDi) a menudo ocultan el destino ("Destino oculto"),
        // muestran solo una zona/barrio, o la oferta solo muestra el punto de recogida.
        // Si no se detectan direcciones de calle estructuradas, pero hay una tarjeta de oferta
        // auténtica con métricas de viaje válidas, se sintetiza la dirección faltante.
        // =====================================================================
        val addressResult = extractAddresses(cleanText, rawLines)
        var origin = addressResult.origin.trim()
        var destination = addressResult.destination.trim()

        if (origin.isBlank() && destination.isNotBlank()) {
            origin = "Punto de recogida según app"
        } else if (destination.isBlank() && origin.isNotBlank()) {
            destination = "Destino según app"
        } else if (origin.isBlank() && destination.isBlank()) {
            // Solo se permite si la pantalla tiene tarjeta de oferta explícita (para no tomar mapas en reposo)
            origin = "Origen según app"
            destination = "Destino según app"
        } else if (origin.equals(destination, ignoreCase = true)) {
            destination = "$destination (Destino)"
        }

        // =====================================================================
        // CONTINUAR CON EL RESTO DE PATRONES Y CÁLCULOS (PRECIO, DISTANCIA KM, DURACIÓN)
        // =====================================================================

        // 1. Detect Platform (strictly returns null if not an authentic rideshare platform)
        val platform = detectPlatform(cleanText, sourcePackage) ?: return null

        // 2. Extract Dynamic Bonus (surge) first so it can be cleanly isolated
        val dynamicBonus = extractDynamicBonus(cleanText)

        // 3. Extract Gross Fare accurately (ignores ratings, points, trip counts, and bid buttons)
        val grossFare = extractGrossFare(cleanText, rawLines)
        if (grossFare < 150.0) {
            return null
        }

        // 4. Extract Distances (pickup + trip distance, using address cues for accuracy)
        val distanceKm = extractDistance(cleanText, rawLines, grossFare, addressResult)

        // 5. Extract Duration (pickup + trip minutes, using address cues for accuracy)
        val durationMins = extractDurationMinutes(cleanText, rawLines, addressResult)

        // 6. Validate Offer Legitimacy:
        // A REAL offer MUST have at least one explicit physical metric: distance (> 0.1 km) OR time (>= 1.0 min)
        if (distanceKm <= 0.1 && durationMins < 1.0) {
            return null
        }

        val hasContext = hasOfferContext(cleanText, sourcePackage, distanceKm, durationMins)
        if (!hasContext) {
            return null
        }

        // Proportional estimates if one metric is present and the other is missing
        var finalDistance = when {
            distanceKm > 0.0 -> distanceKm
            durationMins > 0.0 -> ((durationMins / 60.0) * 22.0).coerceIn(0.5, 150.0)
            else -> 0.0
        }

        var finalDuration = when {
            durationMins > 0.0 -> durationMins
            distanceKm > 0.0 -> ((distanceKm / 22.0) * 60.0).coerceIn(2.0, 180.0)
            else -> 0.0
        }

        // --- SANITY CHECK & CROSS-VALIDATION ---
        // 1. Duration sanity: No single urban rideshare offer is 4+ hours (240+ min).
        // If finalDuration is abnormally large (e.g. 2820 min = 47 hs from OCR artifact), normalize back to minutes!
        if (finalDuration >= 240.0) {
            val div60 = finalDuration / 60.0
            if (div60 in 3.0..180.0) {
                finalDuration = div60
            } else {
                finalDuration = 180.0
            }
        }

        // 2. Speed sanity: In urban traffic, average speed cannot exceed 75 km/h for a trip with pickup.
        // If distance is >= 25 km and implied speed is impossible (> 75 km/h), OCR dropped a decimal point (e.g. 77 km in 47 min = 98 km/h -> 7.7 km)
        if (finalDistance >= 25.0 && finalDuration > 0.0) {
            val speedKmH = finalDistance / (finalDuration / 60.0)
            if (speedKmH > 75.0) {
                val candidateDist = finalDistance / 10.0
                val candidateSpeed = candidateDist / (finalDuration / 60.0)
                if (candidateSpeed in 5.0..65.0) {
                    finalDistance = candidateDist
                }
            }
        }

        // 3. Gross Fare vs Distance sanity:
        // In Argentina (ARS), a trip pays at least $300 - $1,500/km gross. If gross fare is normal ($3,000 - $8,000)
        // and distance is >= 25 km yielding < $180/km, distance has a dropped comma (e.g. 77 km -> 7.7 km).
        if (grossFare > 500.0 && finalDistance >= 25.0) {
            val grossPerKm = grossFare / finalDistance
            if (grossPerKm < 180.0) {
                val candidateDist = finalDistance / 10.0
                if ((grossFare / candidateDist) in 250.0..8000.0) {
                    finalDistance = candidateDist
                }
            }
        }

        if (finalDistance <= 0.05 && finalDuration <= 0.0) {
            return null
        }

        val confidence = calculateConfidence(grossFare, finalDistance, finalDuration, origin, destination)

        val passengerInfo = extractPassengerInfo(cleanText, rawLines)
        val stopsCount = extractStopsCount(cleanText, rawLines)

        return ParsedTripOffer(
            platform = platform,
            grossFare = grossFare,
            distanceKm = roundThreeDecimals(finalDistance),
            durationMinutes = roundOneDecimal(finalDuration),
            dynamicBonus = dynamicBonus,
            origin = origin,
            destination = destination,
            rawExtractedText = rawText,
            confidenceScore = confidence,
            passengerRating = passengerInfo.rating,
            passengerTrips = passengerInfo.tripCount,
            passengerVerified = passengerInfo.isVerified,
            stopsCount = stopsCount,
            pickupDistKm = roundThreeDecimals(addressResult.pickupDistKm),
            pickupMins = roundOneDecimal(addressResult.pickupMins),
            tripDistKm = roundThreeDecimals(addressResult.tripDistKm),
            tripMins = roundOneDecimal(addressResult.tripMins)
        )
    }

    /**
     * Rejects screens that are clearly NOT incoming trip offers (e.g. daily/weekly earnings summaries,
     * wallet, driver performance tiers, promo quests/missions, historical ride receipts,
     * AND active GPS navigation / in-progress ride screens).
     */
    private fun isNonOfferScreen(text: String): Boolean {
        // Fast-fail if text contains WhatsApp, Telegram, photos, gallery or social signatures
        if (AppFilterGuard.containsBlockedChatOrMediaSignals(text)) {
            return true
        }

        val lower = text.lowercase(Locale.ROOT)

        // 1. Third-party overlay helper apps & our own app's internal UI
        if (lower.contains("maxymo") ||
            lower.contains("mystro") ||
            lower.contains("muver") ||
            lower.contains("rodar app") ||
            lower.contains("driver companion") ||
            lower.contains("para driver") ||
            lower.contains("ganancia limpia") ||
            lower.contains("guardar parámetros") ||
            lower.contains("guardar parametros") ||
            lower.contains("salvar parâmetros") ||
            lower.contains("save parameters") ||
            lower.contains("consumo por 100") ||
            lower.contains("precio por litro") ||
            lower.contains("precio por m3") ||
            lower.contains("odómetro") ||
            lower.contains("odometro") ||
            lower.contains("zonas a evitar") ||
            lower.contains("zonas restringidas") ||
            lower.contains("simulador de viaje") ||
            lower.contains("evaluador de viajes") ||
            lower.contains("control de mantenimiento") ||
            lower.contains("calculadora conductor")
        ) {
            return true
        }

        // 2. Active GPS Turn-by-Turn Navigation & Traffic HUD
        if (lower.contains("semáforo") ||
            lower.contains("semaforo") ||
            lower.contains("gire a ") ||
            lower.contains("gire hacia") ||
            lower.contains("doble a ") ||
            lower.contains("doble hacia") ||
            lower.contains("vire a ") ||
            lower.contains("vire à ") ||
            lower.contains("curva a ") ||
            lower.contains("continúe por") ||
            lower.contains("continue por") ||
            lower.contains("siga por") ||
            lower.contains("siga derecho") ||
            lower.contains("mantenete a la") ||
            lower.contains("detener navegación") ||
            lower.contains("parar navegação") ||
            lower.contains("silenciar navegación") ||
            lower.contains("velocidad actual") ||
            lower.contains("límite de velocidad") ||
            lower.contains("radar de velocidad") ||
            lower.contains("cámara de velocidad") ||
            lower.contains("fotomulta") ||
            lower.contains("desvío en") ||
            lower.contains("tráfico lento")
        ) {
            return true
        }

        // 2.1 Chat & In-App Messaging with Passenger (Strict exclusion: never an incoming offer alert)
        if (lower.contains("chat con el pasajero") ||
            lower.contains("chat con el usuario") ||
            lower.contains("chat con el cliente") ||
            lower.contains("escribe un mensaje") ||
            lower.contains("escribí un mensaje") ||
            lower.contains("escribir un mensaje") ||
            lower.contains("escreva uma mensagem") ||
            lower.contains("type a message") ||
            lower.contains("enviar mensaje") ||
            lower.contains("mensaje al pasajero") ||
            lower.contains("mensaje para el pasajero") ||
            lower.contains("estoy en camino") ||
            lower.contains("ya llegué") ||
            lower.contains("ya llegue") ||
            lower.contains("estoy afuera") ||
            lower.contains("te estoy esperando") ||
            lower.contains("estou a caminho") ||
            lower.contains("já cheguei") ||
            lower.contains("llamar al pasajero") ||
            lower.contains("llamar al usuario") ||
            lower.contains("llamar al cliente") ||
            lower.contains("llamada al pasajero") ||
            lower.contains("llamada de seguridad")
        ) {
            return true
        }

        // 3. Ongoing / In-Progress ride controls (Driver already accepted, passenger name shown, or navigating)
        if (lower.contains("en curso") ||
            lower.contains("viaje en curso") ||
            lower.contains("servicio en curso") ||
            lower.contains("trayecto en curso") ||
            lower.contains("corrida em andamento") ||
            lower.contains("finalizar viaje") ||
            lower.contains("completar viaje") ||
            lower.contains("terminar viaje") ||
            lower.contains("finalizar corrida") ||
            lower.contains("concluir corrida") ||
            lower.contains("finalizar servicio") ||
            lower.contains("finalizar trayecto") ||
            lower.contains("iniciar viaje") ||
            lower.contains("iniciar corrida") ||
            lower.contains("iniciar servicio") ||
            lower.contains("iniciar trayecto") ||
            lower.contains("desliza para iniciar") ||
            lower.contains("deslizar para iniciar") ||
            lower.contains("desliza para arribar") ||
            lower.contains("deslizar para arribar") ||
            lower.contains("desliza para confirmar") ||
            lower.contains("desliza para completar") ||
            lower.contains("desliza para finalizar") ||
            lower.contains("deslizar para finalizar") ||
            lower.contains("llegué al punto") ||
            lower.contains("llegue al punto") ||
            lower.contains("llegada al punto") ||
            lower.contains("llegada al origen") ||
            lower.contains("punto de recogida") ||
            lower.contains("recoger a ") ||
            lower.contains("recoge a ") ||
            lower.contains("buscar a ") ||
            lower.contains("buscando a ") ||
            lower.contains("llegar a ") ||
            lower.contains("en camino a ") ||
            lower.contains("hacia el punto") ||
            lower.contains("hacia el pasajero") ||
            lower.contains("pasajero a bordo") ||
            lower.contains("passageiro a bordo") ||
            lower.contains("cliente a bordo") ||
            lower.contains("pasajero en el vehículo") ||
            lower.contains("esperando al pasajero") ||
            lower.contains("esperando al cliente") ||
            lower.contains("aguardando passageiro") ||
            lower.contains("contactar pasajero") ||
            lower.contains("contactar a ") ||
            lower.contains("cobrar en destino") ||
            lower.contains("cobrar servicio") ||
            lower.contains("cobro en efectivo") ||
            lower.contains("cancelar viaje") ||
            lower.contains("cancelar corrida") ||
            lower.contains("cancelar trayecto") ||
            lower.contains("en camino al punto de recogida") ||
            lower.contains("llegada al punto de recogida") ||
            lower.contains("detener nuevos pedidos") ||
            lower.contains("detener solicitudes")
        ) {
            return true
        }

        // 3.1 Historical / Completed Ride Screens & Receipts (NEVER an incoming offer!)
        if (lower.contains("viaje finalizado") ||
            lower.contains("viaje completado") ||
            lower.contains("corrida finalizada") ||
            lower.contains("corrida concluída") ||
            lower.contains("servicio finalizado") ||
            lower.contains("trayecto finalizado") ||
            lower.contains("trayecto completado") ||
            lower.contains("recibo de viaje") ||
            lower.contains("recibo del viaje") ||
            lower.contains("recibo del servicio") ||
            lower.contains("recibo da corrida") ||
            lower.contains("recibo de trayecto") ||
            lower.contains("detalle del viaje") ||
            lower.contains("detalles del viaje") ||
            lower.contains("detalle del servicio") ||
            lower.contains("detalle del trayecto") ||
            lower.contains("califica al pasajero") ||
            lower.contains("calificar pasajero") ||
            lower.contains("calificar usuario") ||
            lower.contains("califica al usuario") ||
            lower.contains("cómo estuvo tu viaje") ||
            lower.contains("como estuvo tu viaje") ||
            lower.contains("historial de viajes") ||
            lower.contains("histórico de corridas") ||
            lower.contains("historial de trayectos") ||
            lower.contains("viajes anteriores") ||
            lower.contains("viaje anterior") ||
            lower.contains("último viaje") ||
            lower.contains("ultimo viaje") ||
            lower.contains("calificar viaje") ||
            lower.contains("dejar reseña")
        ) {
            return true
        }

        // 3.2 Scheduled Reservations List & Opportunities (Browsing future rides, NOT an incoming offer alert)
        if (lower.contains("agenda de reservas") ||
            lower.contains("reservas disponibles") ||
            lower.contains("reservas programadas") ||
            lower.contains("viajes programados") ||
            lower.contains("ver agenda") ||
            lower.contains("lista de reservas") ||
            lower.contains("oportunidades")
        ) {
            val hasActiveIncomingAlert = lower.contains("toca para aceptar") ||
                    lower.contains("desliza para aceptar") ||
                    lower.contains("tienes una nueva reserva") ||
                    lower.contains("reserva asignada") ||
                    lower.contains("nueva solicitud") ||
                    lower.contains("oferta de viaje")
            if (!hasActiveIncomingAlert) {
                return true
            }
        }

        // 3.3 Dynamic Surge Heat Map Screen without an active trip offer card
        // (e.g. Uber showing "+ARS 3,780", "+ARS 1,510", "Champagnat", "Pilar Sur" on map)
        val hasSurgeMapPins = lower.contains("+ars") || lower.contains("+$") || lower.contains("+ $") ||
                lower.contains("+usd") || lower.contains("+r$") ||
                lower.contains("alta demanda") || lower.contains("demanda alta")
        val hasExplicitOfferAction = lower.contains("toca para aceptar") ||
                lower.contains("toque para aceitar") ||
                lower.contains("desliza para aceptar") ||
                lower.contains("deslize para aceitar") ||
                lower.contains("solicitud de viaje") ||
                lower.contains("viaje disponible") ||
                lower.contains("nueva solicitud") ||
                lower.contains("oferta del pasajero") ||
                lower.contains("oferta de viaje") ||
                (lower.contains("aceptar") && (lower.contains("km") || lower.contains("min")))

        if (hasSurgeMapPins && !hasExplicitOfferAction) {
            return true
        }

        // 4. Idle Waiting / Searching on Map without an incoming offer card
        // e.g. "Buscando", "Buscando viajes...", "Centro de viajes", "Referí y genera"
        val hasIncomingOfferCard = (lower.contains("toca para aceptar") ||
                lower.contains("toque para aceitar") ||
                lower.contains("desliza para aceptar") ||
                lower.contains("deslize para aceitar") ||
                lower.contains("me interesa") ||
                lower.contains("accept") ||
                lower.contains("radar de viajes") ||
                lower.contains("radar de viagens") ||
                lower.contains("radar de solicitud de viaje") ||
                lower.contains("radar de solicitude") ||
                lower.contains("aceptar por") ||
                lower.contains("poné tu precio") ||
                lower.contains("pone tu precio") ||
                lower.contains("rechazo permitido") ||
                lower.contains("oferta del pasajero") ||
                lower.contains("oferta do passageiro") ||
                lower.contains("tarifa base dinámica") ||
                lower.contains("tarifa base dinamica") ||
                lower.contains("solicitud de viaje") ||
                lower.contains("solicitudes de viaje") ||
                lower.contains("centro de viajes") ||
                lower.contains("centro de solicitudes") ||
                lower.contains("petición de viaje") ||
                lower.contains("nueva petición") ||
                lower.contains("aceptar reserva") ||
                lower.contains("reserva asignada") ||
                lower.contains("viaje disponible") ||
                lower.contains("viajes disponibles") ||
                lower.contains("nueva solicitud") ||
                lower.contains("oferta de viaje") ||
                (lower.contains("aceptar") && (lower.contains("km") || lower.contains("min"))))

        if (!hasIncomingOfferCard) {
            if (lower.contains("buscando") ||
                lower.contains("referí y genera") ||
                lower.contains("referi y genera") ||
                lower.contains("invita amigos") ||
                lower.contains("desconectado") ||
                lower.contains("sin conexión") ||
                lower.contains("conectarse") ||
                lower.contains("conectar") ||
                lower.contains("estás conectado") ||
                lower.contains("estas conectado") ||
                lower.contains("estás en línea") ||
                lower.contains("estas en linea") ||
                lower.contains("você está online") ||
                lower.contains("voce esta online") ||
                lower.contains("alta demanda") ||
                lower.contains("mapa de demanda") ||
                lower.contains("zona de alta demanda") ||
                lower.contains("preferencias de viaje") ||
                lower.contains("configuración de servicios")
            ) {
                return true
            }
        }

        // 5. Wallet & Summaries & Saldo & Daily Earnings (NEVER an incoming offer!)
        if (lower.contains("saldo") ||
            lower.contains("tu saldo") ||
            lower.contains("saldo actual") ||
            lower.contains("saldo disponible") ||
            lower.contains("saldo:") ||
            lower.contains("ganancias de hoy") ||
            lower.contains("ganancias del día") ||
            lower.contains("ganancias de la semana") ||
            lower.contains("ganancias de esta semana") ||
            lower.contains("resumen de ganancias") ||
            lower.contains("mis ganancias") ||
            lower.contains("ingresos de hoy") ||
            lower.contains("ganhos de hoje") ||
            lower.contains("ganhos da semana") ||
            lower.contains("total de hoy") ||
            lower.contains("total del día") ||
            lower.contains("ganado hoy") ||
            lower.contains("resumo semanal") ||
            lower.contains("tu billetera") ||
            lower.contains("billetera") ||
            lower.contains("carteira") ||
            lower.contains("cuenta bancaria") ||
            lower.contains("transferir") ||
            lower.contains("retirar dinero") ||
            lower.contains("retirar fondos") ||
            lower.contains("retirar") ||
            lower.contains("detalles de ganancias") ||
            lower.contains("ganancias por hora") ||
            lower.contains("tiempo conectado") ||
            lower.contains("tiempo en línea") ||
            lower.contains("ganancias totales") ||
            lower.contains("payout") ||
            lower.contains("extrato") ||
            Regex("""(?i)\b(?:hoy|total|ganancias|ingresos|saldo|billetera|semana|meta|ganado)\s*[:=\n]?\s*(?:ARS|USD|BRL|\$)\s*[0-9.,]+""").containsMatchIn(text) ||
            Regex("""(?i)(?:ARS|USD|BRL|\$)\s*[0-9.,]+\s*(?:hoy|total|en total|ganados|esta semana|al día|de hoy)\b""").containsMatchIn(text)
        ) {
            if (!hasIncomingOfferCard) {
                return true
            }
        }

        // 5. Promo quests & challenges (e.g. "Completa 15 viajes para ganar $20.000", "¡Te esperan hasta $105.000 en premios!")
        if (lower.contains("misiones activas") ||
            lower.contains("desafío") ||
            lower.contains("desafio") ||
            lower.contains("misión") ||
            lower.contains("mision") ||
            lower.contains("en premios") ||
            lower.contains("en premio") ||
            lower.contains("te esperan hasta") ||
            lower.contains("te espera hasta") ||
            lower.contains("premios!") ||
            lower.contains("bloqueado") ||
            lower.contains("desbloqueado") ||
            Regex("""\b(completa|completá|complete)\s+\d+\s*(?:viaje|viajes|corrida|corridas)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) ||
            Regex("""\b\d+\s*/\s*\d+\b""").containsMatchIn(text) ||
            Regex("""\b\d{1,2}\s+de\s+(?:sep|oct|nov|dic|ene|feb|mar|abr|may|jun|jul|ago)\b""", RegexOption.IGNORE_CASE).containsMatchIn(lower) ||
            (lower.contains("completa") && lower.contains("viajes para")) ||
            (lower.contains("completá") && lower.contains("viajes para"))
        ) {
            return true
        }

        // 6. Driver rating, performance report, Uber Pro / rewards level screens
        // e.g. "Uber Pro", "Nivel Platino", "85% para acceder", "Puntos para mantener", "Puntos para el siguiente nivel"
        if (lower.contains("uber pro") ||
            lower.contains("nivel platino") ||
            lower.contains("nivel platinum") ||
            lower.contains("nivel diamante") ||
            lower.contains("nivel diamond") ||
            lower.contains("nivel oro") ||
            lower.contains("nivel gold") ||
            lower.contains("nivel azul") ||
            lower.contains("puntos para acceder") ||
            lower.contains("puntos para llegar") ||
            lower.contains("puntos para mantener") ||
            lower.contains("para acceder al nivel") ||
            lower.contains("para llegar al nivel") ||
            lower.contains("nivel siguiente") ||
            lower.contains("tasa de aceptación") ||
            lower.contains("tasa de cancelación") ||
            lower.contains("taxa de aceitação") ||
            lower.contains("tasa de satisfacción")
        ) {
            if (!hasIncomingOfferCard) {
                return true
            }
        }

        return false
    }

    private fun isStrongOfferKeywordPresent(text: String): Boolean {
        val lower = text.lowercase(Locale.ROOT)
        return lower.contains("juntos") ||
                lower.contains("exclusivo") ||
                lower.contains("uberx") ||
                lower.contains("uber comfort") ||
                lower.contains("uber flash") ||
                lower.contains("uber moto") ||
                lower.contains("uber black") ||
                lower.contains("radar de viajes") ||
                lower.contains("radar de viagens") ||
                lower.contains("toca para aceptar") ||
                lower.contains("toque para aceitar") ||
                lower.contains("desliza para aceptar") ||
                lower.contains("didi express") ||
                lower.contains("didi taxi") ||
                lower.contains("oferta del pasajero") ||
                lower.contains("oferta do passageiro") ||
                lower.contains("poné tu precio") ||
                lower.contains("pone tu precio") ||
                lower.contains("rechazo permitido") ||
                lower.contains("aceptar por")
    }

    /**
     * Checks if the text belongs to a real rideshare offer alert.
     * Strictly requires verified offer keywords. No arbitrary screen fallback.
     */
    private fun hasOfferContext(text: String, sourcePackage: String, distanceKm: Double, durationMins: Double): Boolean {
        val lower = text.lowercase(Locale.ROOT)
        val isUberPackage = sourcePackage.contains("uber", ignoreCase = true)
        val isDiDiPackage = sourcePackage.contains("didi", ignoreCase = true) || sourcePackage.contains("taxis99", ignoreCase = true)
        val isCabifyPackage = sourcePackage.contains("cabify", ignoreCase = true)
        val isARemoPackage = sourcePackage.contains("aremo", ignoreCase = true) || sourcePackage.contains("indrive", ignoreCase = true)

        // Uber Authentic Incoming Offer Indicators. A product card with fare and
        // parsed trip metrics is itself reliable evidence even when Uber renders
        // neither "Aceptar" nor "Me interesa" as readable text.
        val hasUberProductCardMarker = listOf(
            "uberx", "uber comfort", "uber flash", "uber moto", "uber black",
            "uber planet", "uber priority", "uber promo", "uber taxi", "uber green"
        ).any { lower.contains(it) }
        val hasUberFareAmount = Regex(
            """(?i)(?:ARS|USD|BRL|R\$|\$)\s*[0-9][0-9.,]*|[0-9][0-9.,]*\s*(?:ARS|USD|BRL)"""
        ).containsMatchIn(text)
        val hasCorroboratedUberProductCard =
            isUberPackage && hasUberProductCardMarker && hasUberFareAmount &&
                distanceKm > 0.1 && durationMins >= 1.0

        val hasUberAction = lower.contains("me interesa") ||
                lower.contains("toca para aceptar") ||
                lower.contains("toque para aceitar") ||
                lower.contains("desliza para aceptar") ||
                lower.contains("deslize para aceitar") ||
                lower.contains("radar de viajes") ||
                lower.contains("radar de viagens") ||
                lower.contains("radar de solicitud de viaje") ||
                lower.contains("exclusivo") ||
                lower.contains("juntos") ||
                lower.contains("solicitud de viaje") ||
                lower.contains("viaje disponible") ||
                lower.contains("nueva solicitud") ||
                (lower.contains("aceptar") && (lower.contains("km") || lower.contains("min"))) ||
                hasCorroboratedUberProductCard

        val isUberAlert = hasUberAction && (
                lower.contains("uberx") ||
                lower.contains("uber comfort") ||
                lower.contains("uber flash") ||
                lower.contains("uber moto") ||
                lower.contains("uber black") ||
                lower.contains("uber planet") ||
                lower.contains("uber priority") ||
                lower.contains("uber promo") ||
                lower.contains("uber taxi") ||
                lower.contains("uber green") ||
                lower.contains("radar de viajes") ||
                lower.contains("radar de solicitud de viaje") ||
                lower.contains("me interesa") ||
                lower.contains("identidad digital verificada") ||
                lower.contains("exclusivo") ||
                lower.contains("juntos") ||
                isUberPackage
        )

        // DiDi Authentic Incoming Offer Indicators (incluye botón naranja "Accept", "Aceptar", etc.)
        val hasDiDiAction = lower.contains("accept") ||
                lower.contains("toca para aceptar") ||
                lower.contains("desliza para aceptar") ||
                lower.contains("aceptar por") ||
                lower.contains("poné tu precio") ||
                lower.contains("pone tu precio") ||
                lower.contains("centro de viajes") ||
                lower.contains("centro de solicitudes") ||
                (lower.contains("aceptar") && (lower.contains("km") || lower.contains("min") || lower.contains("recogida") || lower.contains("destino") || lower.contains("tarifa")))

        val isDiDiAlert = (lower.contains("tarifa base dinámica") ||
                lower.contains("tarifa base dinamica") ||
                lower.contains("poné tu precio") ||
                lower.contains("pone tu precio") ||
                lower.contains("rechazo permitido") ||
                lower.contains("aceptar por") ||
                lower.contains("99pop") ||
                lower.contains("99 motorista") ||
                lower.contains("centro de viajes") ||
                lower.contains("centro de solicitudes") ||
                lower.contains("tarjeta bancaria verificada") ||
                ((lower.contains("didi") || isDiDiPackage) && (lower.contains("solicitud de viaje") || lower.contains("solicitudes de viaje") || lower.contains("viaje disponible") || lower.contains("viajes disponibles") || lower.contains("nueva solicitud") || lower.contains("oferta de viaje") || lower.contains("solicitação de corrida") || lower.contains("nova corrida") || lower.contains("corrida disponível"))) ||
                (isDiDiPackage && hasDiDiAction) ||
                (lower.contains("accept") && (lower.contains("tarifa base dinámica") || lower.contains("tarifa base dinamica") || lower.contains("tarjeta bancaria verificada") || isDiDiPackage)))

        // Cabify Authentic Indicators - STRICT: Must be a genuine incoming ride or reservation offer
        val isCabifyAlert = (lower.contains("cabify") || isCabifyPackage) && (
                lower.contains("solicitud de viaje") ||
                lower.contains("petición de viaje") ||
                lower.contains("peticion de viaje") ||
                lower.contains("nueva petición") ||
                lower.contains("nueva peticion") ||
                lower.contains("nueva solicitud") ||
                lower.contains("oferta de viaje") ||
                lower.contains("tienes una nueva reserva") ||
                lower.contains("reserva asignada") ||
                lower.contains("nueva reserva asignada") ||
                lower.contains("aceptar reserva") ||
                lower.contains("aceptar viaje") ||
                lower.contains("aceptar petición") ||
                lower.contains("aceptar peticion") ||
                lower.contains("cabify prioritario") ||
                lower.contains("cabify corporativo") ||
                lower.contains("cabify lite") ||
                lower.contains("cabify executive") ||
                lower.contains("cabify plus") ||
                lower.contains("cabify comfort") ||
                lower.contains("cabify envíos") ||
                lower.contains("cabify envios") ||
                lower.contains("cabify taxi") ||
                lower.contains("toca para aceptar") ||
                lower.contains("desliza para aceptar") ||
                (isCabifyPackage && (lower.contains("aceptar") || lower.contains("accept"))) ||
                (lower.contains("aceptar") && (lower.contains("km") || lower.contains("min") || lower.contains("origen") || lower.contains("destino") || lower.contains("trayecto")))
        )

        // aRemo / inDrive Authentic Indicators
        val isARemoAlert = lower.contains("aremo") ||
                lower.contains("a remo") ||
                lower.contains("oferta del pasajero") ||
                lower.contains("oferta do passageiro") ||
                lower.contains("contraoferta") ||
                lower.contains("subir oferta") ||
                ((lower.contains("aremo") || lower.contains("indrive")) && lower.contains("aceptar") && (lower.contains("km") || lower.contains("min"))) ||
                (isARemoPackage && (lower.contains("aceptar") || lower.contains("km") || lower.contains("min")))

        val hasValidMetrics = distanceKm > 0.0 || durationMins > 0.0

        // Strict: Must have an authentic incoming offer alert indicator AND valid distance/duration metrics
        return (isUberAlert || isDiDiAlert || isCabifyAlert || isARemoAlert) && hasValidMetrics
    }

    private fun detectPlatformFromPackage(pkg: String): PlatformType? {
        if (pkg.isBlank()) return null
        val lowerPkg = pkg.lowercase(Locale.ROOT)
        if (lowerPkg.contains("passenger") || lowerPkg.contains("eats") || lowerPkg.contains("rider") || lowerPkg.contains("cliente")) {
            return null
        }
        return when {
            lowerPkg.contains("cabify") -> PlatformType.CABIFY
            lowerPkg.contains("didiglobal") || lowerPkg.contains("didi") || lowerPkg.contains("didichuxing") || lowerPkg.contains("sdu.didi") || lowerPkg.contains("taxis99") -> PlatformType.DIDI
            lowerPkg.contains("aremo") || lowerPkg.contains("indrive") || lowerPkg.contains("indriver") -> PlatformType.AREMO
            lowerPkg.contains("ubercab") || lowerPkg.contains("uber") -> PlatformType.UBER
            else -> null
        }
    }

    private fun detectPlatformFromText(text: String): PlatformType? {
        val lowerText = text.lowercase(Locale.ROOT)

        // Cabify detection: EXCLUSIVAMENTE si contiene la marca Cabify o sus sub-servicios específicos
        if (lowerText.contains("cabify") ||
            lowerText.contains("easy taxi") ||
            lowerText.contains("cabify prioritario") ||
            lowerText.contains("cabify lite") ||
            lowerText.contains("cabify executive") ||
            lowerText.contains("cabify envíos") ||
            lowerText.contains("cabify envios") ||
            lowerText.contains("cabify corporativo") ||
            lowerText.contains("cabify taxi") ||
            Regex("""\bcabify\b""", RegexOption.IGNORE_CASE).containsMatchIn(lowerText)
        ) {
            return PlatformType.CABIFY
        }

        // Uber detection: Marcas inequívocas de Uber, botón "Me interesa", "Radar de viajes/solicitud", "UberX", "Exclusivo"
        if (lowerText.contains("uber") ||
            lowerText.contains("uberx") ||
            lowerText.contains("uber promo") ||
            lowerText.contains("uber acuerdo") ||
            lowerText.contains("uber planet") ||
            lowerText.contains("uber moto") ||
            lowerText.contains("uber flash") ||
            lowerText.contains("uber comfort") ||
            lowerText.contains("uber reserve") ||
            lowerText.contains("uber black") ||
            lowerText.contains("uber taxi") ||
            lowerText.contains("radar de viajes") ||
            lowerText.contains("radar de viagens") ||
            lowerText.contains("radar de solicitud de viaje") ||
            lowerText.contains("me interesa") ||
            lowerText.contains("viaje exclusivo") ||
            lowerText.contains("solicitud exclusiva") ||
            lowerText.contains("juntos") ||
            lowerText.contains("viaje hacia tu destino") ||
            lowerText.contains("corrida exclusiva") ||
            Regex("""\buber\b""", RegexOption.IGNORE_CASE).containsMatchIn(lowerText)
        ) {
            return PlatformType.UBER
        }

        // DiDi detection: Marca DiDi, botón "Accept", "Tarifa base dinámica", "Poné tu precio", etc.
        if (lowerText.contains("didi") ||
            lowerText.contains("didi express") ||
            lowerText.contains("didifood") ||
            lowerText.contains("tarifa base dinámica") ||
            lowerText.contains("tarifa base dinamica") ||
            lowerText.contains("tarjeta bancaria verificada") ||
            lowerText.contains("rechazo permitido") ||
            lowerText.contains("poné tu precio") ||
            lowerText.contains("pone tu precio") ||
            lowerText.contains("centro de viajes") ||
            lowerText.contains("centro de solicitudes") ||
            lowerText.contains("solicitudes de viaje") ||
            lowerText.contains("viajes disponibles") ||
            Regex("""\bdidi\s*express\b""", RegexOption.IGNORE_CASE).containsMatchIn(lowerText) ||
            lowerText.contains("99pop") ||
            Regex("""\b99\s*(?:app|pop|motorista|driver)\b""", RegexOption.IGNORE_CASE).containsMatchIn(lowerText) ||
            Regex("""\baccept\b""", RegexOption.IGNORE_CASE).containsMatchIn(lowerText)
        ) {
            return PlatformType.DIDI
        }

        // aRemo / InDrive detection
        if (lowerText.contains("aremo") ||
            lowerText.contains("a remo") ||
            lowerText.contains("indrive") ||
            lowerText.contains("indriver") ||
            lowerText.contains("oferta del pasajero") ||
            lowerText.contains("oferta do passageiro") ||
            lowerText.contains("contraoferta")
        ) {
            return PlatformType.AREMO
        }

        return null
    }

    private fun detectPlatform(text: String, sourcePackage: String): PlatformType? {
        val isGenericSource = sourcePackage.isBlank() ||
            sourcePackage.equals("screen_capture_ocr", ignoreCase = true) ||
            sourcePackage.equals("test.app", ignoreCase = true)

        if (isGenericSource) {
            // En OCR o captura sin paquete confiable, evaluar primero marcas inequívocas del texto
            // para no atribuir erróneamente un banner de DiDi/Cabify a Uber en primer plano.
            detectPlatformFromText(text)?.let { return it }
            val fg = TripOfferAccessibilityService.currentForegroundPackage
            if (fg.isNotBlank() && AppFilterGuard.isAllowedDriverPackage(fg)) {
                detectPlatformFromPackage(fg)?.let { return it }
            }
            return null
        }

        // Paquete explícito conocido (ej. evento directo de Accesibilidad o Notificación)
        detectPlatformFromPackage(sourcePackage)?.let { return it }
        return detectPlatformFromText(text)
    }

    private fun deduplicateLinesAndComposites(lines: List<String>): List<String> {
        if (lines.isEmpty()) return emptyList()

        // 1. Collapse exact normalized duplicate lines preserving first occurrence order
        val seen = HashSet<String>()
        val uniqueLines = mutableListOf<String>()
        for (raw in lines) {
            val cleaned = raw.trim().replace(Regex("\\s+"), " ")
            if (cleaned.isEmpty()) continue
            val norm = cleaned.lowercase(Locale.ROOT)
            if (seen.add(norm)) {
                uniqueLines.add(cleaned)
            }
        }

        // 2. Remove composite Accessibility parent lines (e.g. "UberX ARS 8,162 A 6 min ... Viaje: 29 min ...")
        // when 2+ distinct shorter lines already appear inside them.
        return uniqueLines.filter { candidate ->
            if (candidate.length < 35) return@filter true
            val candLower = candidate.lowercase(Locale.ROOT)
            val containedChildren = uniqueLines.count { other ->
                other != candidate &&
                    other.length >= 4 &&
                    other.length < candidate.length &&
                    candLower.contains(other.lowercase(Locale.ROOT))
            }
            containedChildren < 2
        }
    }

    /**
     * Extracts gross fare amount accurately from currency symbols, keywords, or formatted amounts.
     * Prevents picking up rating stars, number of trips, points, unit rates (/km, /h),
     * included dynamic bonuses, or secondary counter-bid suggestions.
     */
    private fun extractGrossFare(text: String, lines: List<String>): Double {
        // 1. Isolate and strip passenger ratings, user score, points, percentages, trip counts,
        // per-unit rates ($/km, $/h), and daily/wallet earnings summaries (while preserving "Total: ARS X" on trip cards!)
        var clean = text
            .replace("TARIFA:", " ")
            .replace("METRICA:", " ")
            .replace(Regex("(?:★|⭐)\\s*[0-5](?:[.,]\\d{1,2})?(?:\\s*(?:•|·|\\()\\s*[0-9]+\\s*(?:viajes|corridas|trips|\\)))?", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\b[0-5][.,]\\d{1,2}\\s*(?:•|·|\\()\\s*[0-9]+\\s*(?:viajes|corridas|trips|\\))?", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\b[0-9]+\\s*(?:viajes|corridas|trips)\\b", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\b[0-9]+\\s*punto\\(s\\)", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\b[0-9]+\\s*(?:puntos|pts|ponto|pontos|pts\\.)\\b", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("[0-9]+(?:[.,][0-9]+)?\\s*%", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("(?:uber\\s*pro|platino|platinum|diamante|diamond|oro|gold|azul|blue)\\b", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("(?:para acceder|para llegar|para mantener|nivel siguiente)[^\n]*", RegexOption.IGNORE_CASE), " ")
            // Strip per-unit rates like "$1.200/km", "ARS 14.000/h", "$950 por km", "ARS 12.000 por hora"
            .replace(Regex("""(?i)(?:ARS|USD|COP|MXN|CLP|PEN|UYU|BOB|PYG|CRC|DOP|CAD|BRL|R\$|S/|Bs|Gs|RD\$|₡|C\$|€|\$)?\s*[0-9.,]+\s*(?:/\s*(?:km|kms|mi|h|hr|hrs|hora|horas|min)|\s+por\s+(?:km|kil[oó]metro|milla|hora|minuto))"""), " ")
            // Aggressively scrub daily earnings, wallet balance, and goals (do NOT blindly wipe "total: ARS X" trip fare!)
            .replace(Regex("""(?i)\b(?:saldo|balance|billetera|ganancias|ganancia|ganado|ingresos|hoy|hoje|semana|meta|promedio|carteira|extrato|ganhos|total\s+de\s+hoy|total\s+del\s+d[ií]a|total\s+semanal|ganancias\s+totales)\s*[:=\n]?\s*(?:ARS|USD|BRL|R\$|MXN|COP|CLP|PEN|\$)?\s*[0-9.,]+"""), " ")
            // Uber suele mostrar importes de resumen en líneas como "Saldo actual $18.200"
            // o "Ganancias de hoy $25.400". Quitar el bloque completo, no solo el token dinero.
            .replace(Regex("""(?i)\b(?:saldo|balance)\s+(?:actual|disponible)\s*[:=]?\s*(?:ARS|USD|BRL|R\$|MXN|COP|CLP|PEN|\$)?\s*[0-9.,]+"""), " ")
            .replace(Regex("""(?i)\b(?:ganancias?|ganado|ingresos|total)\s+(?:de\s+hoy|del\s+d[ií]a|de\s+la\s+semana|de\s+esta\s+semana|semanal|totales)\s*[:=]?\s*(?:ARS|USD|BRL|R\$|MXN|COP|CLP|PEN|\$)?\s*[0-9.,]+"""), " ")
            .replace(Regex("""(?i)\bhoy\s+(?:llevas|ganaste|total)\s*[:=]?\s*(?:ARS|USD|BRL|R\$|MXN|COP|CLP|PEN|\$)?\s*[0-9.,]+"""), " ")
            .replace(Regex("""(?i)(?:ARS|USD|BRL|R\$|MXN|COP|CLP|PEN|\$)\s*[0-9.,]+\s*(?:hoy|hoje|ganados|esta semana|al día|del día|de hoy)\b"""), " ")
            .replace(Regex("""(?i)(?:complet[aá]|misi[oó]n|desaf[íi]o|gana\s+hasta|ganhe\s+at[eé]|hasta|refer[íi]|referi|invita|invit[aá]|amigos|bono\s+de)\s*(?:ARS|USD|BRL|R\$|MXN|COP|CLP|PEN|\$)?\s*[0-9.,]+[^\n]*"""), " ")
            .replace(Regex("(?:refer[íi]|referi)\\s+y\\s+genera\\s*(?:ARS|USD|\\$)?\\s*[0-9.,]+", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("invita\\s+amigos[^\n]*", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("[0-9]+(?:[.,][0-9]+)?\\s*(?:km|kms|kil[oó]metros|metros|m)\\b", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("[0-9]+(?:[.,][0-9]+)?\\s*(?:min|mins|minutos|seg|segundos|h|hr|hrs|horas)\\b", RegexOption.IGNORE_CASE), " ")

        // 2. Remove included dynamic surge phrases, plus-prefixed surge pins, coin badges, and bonus tags
        // so they don't get extracted as the total fare candidate!
        clean = clean.replace(Regex("""(?i)\bincluye\b(?:\s+\w+){0,5}?\s*(?:\+\s*)?(?:ARS|USD|COP|MXN|CLP|PEN|UYU|BOB|PYG|CRC|DOP|CAD|BRL|R\$|S/|Bs|Gs|RD\$|₡|C\$|€|\$)?\s*[0-9.,]+(?:\s*(?:extra|din[aá]mica|bono|surge))?"""), " ")
        clean = clean.replace(Regex("""\+\s*(?:ARS|USD|COP|MXN|CLP|PEN|UYU|BOB|PYG|CRC|DOP|CAD|BRL|R\$|S/|Bs|Gs|RD\$|₡|C\$|€|\$)?\s*[0-9.,]+""", RegexOption.IGNORE_CASE), " ")
        clean = clean.replace(Regex("""(?:ARS|USD|COP|MXN|CLP|PEN|UYU|BOB|PYG|CRC|DOP|CAD|BRL|R\$|S/|Bs|Gs|RD\$|₡|C\$|€|\$)?\s*[0-9.,]+\s*\+""", RegexOption.IGNORE_CASE), " ")
        clean = clean.replace(Regex("""(?:🪙|\uD83E\uDE99|\uD83D\uDCB0|\uD83D\uDCB5)\s*(?:\$|ARS|USD)?\s*[0-9.,]+""", RegexOption.IGNORE_CASE), " ")
        clean = clean.replace(Regex("""(?:\+|bono|din[aá]mica|surge|extra|incentivo)\s*[:=]?\s*(?:\$|ARS|USD)?\s*[0-9.,]+""", RegexOption.IGNORE_CASE), " ")
        clean = clean.replace(Regex("(?:\\$|ARS|USD)?\\s*[0-9.,]+\\s*(?:de\\s+tarifa\\s+base\\s+din[aá]mica|din[aá]mica|surge|bono|extra)", RegexOption.IGNORE_CASE), " ")

        val lower = clean.lowercase(Locale.ROOT)
        val isPoneTuPrecio = lower.contains("poné tu precio") || lower.contains("pone tu precio") || lower.contains("oferta del pasajero")

        // 3. High-Priority for "Aceptar por $X" or "Oferta del pasajero: $X" (e.g. DiDi Poné tu precio or InDrive)
        val directAcceptPattern = Pattern.compile(
            "(?:aceptar por|oferta del pasajero|oferta do passageiro|tu ganancia|pago en efectivo|pago con tarjeta|dinheiro|voc[êe] ganha)\\s*[:=]?\\s*(?:ARS|USD|MXN|COP|CLP|PEN|UYU|BOB|PYG|CRC|DOP|CAD|BRL|R\\$|S/|Bs|Gs|RD\\$|₡|C\\$|\\$|€)?\\s*([0-9]{1,3}(?:[.,][0-9]{3})*(?:[.,][0-9]{1,2})?|[0-9]{1,7}(?:[.,][0-9]{1,2})?)",
            Pattern.CASE_INSENSITIVE
        )
        val directMatcher = directAcceptPattern.matcher(clean)
        if (directMatcher.find()) {
            val numStr = directMatcher.group(1) ?: ""
            val fare = cleanNumber(numStr)
            if (fare in 150.0..5000000.0 && fare !in 2024.0..2028.0) {
                return fare
            }
        }

        val candidates = mutableListOf<Double>()

        // 4. Explicit total trip fare labels ("Total: ARS 8.162", "Total del viaje: $X", "Tarifa: $X")
        val kwPattern = Pattern.compile(
            "(?:total\\s+del\\s+viaje|total\\s+estimado|monto\\s+total|tarifa\\s+total|total|tarifa|precio|pre[çc]o|cobro|pasajero paga|passageiro paga|you earn|gross fare|fare|price|payout|monto)\\s*[:=]?\\s*(?:ARS|USD|MXN|COP|CLP|PEN|UYU|BOB|PYG|CRC|DOP|CAD|BRL|R\\$|S/|Bs|Gs|RD\\$|₡|C\\$|\\$|€)?\\s*([0-9]{1,3}(?:[.,][0-9]{3})*(?:[.,][0-9]{1,2})?|[0-9]{1,7}(?:[.,][0-9]{1,2})?)",
            Pattern.CASE_INSENSITIVE
        )
        val kwMatcher = kwPattern.matcher(clean)
        while (kwMatcher.find()) {
            val numStr = kwMatcher.group(1) ?: continue
            val fare = cleanNumber(numStr)
            if (fare in 150.0..5000000.0 && fare !in 2024.0..2028.0) {
                candidates.add(fare)
            }
        }

        // 5. Explicit currency prefix/suffix e.g. "ARS5,992", "ARS 5.992", "R$ 24,50", "$8.162", "$ 6.600", "USD 14.50", "$2.700"
        val currPattern = Pattern.compile(
            "(?:ARS|USD|COP|MXN|CLP|PEN|UYU|BOB|PYG|CRC|DOP|CAD|BRL|R\\$|S/|Bs|Gs|RD\\$|₡|C\\$|€|\\$)\\s*([0-9]{1,3}(?:[.,][0-9]{3})*(?:[.,][0-9]{1,2})?|[0-9]{1,7}(?:[.,][0-9]{1,2})?)|([0-9]{1,3}(?:[.,][0-9]{3})*(?:[.,][0-9]{1,2})?|[0-9]{1,7}(?:[.,][0-9]{1,2})?)\\s*(?:ARS|USD|COP|MXN|CLP|PEN|UYU|BOB|PYG|CRC|DOP|CAD|BRL|R\\$|S/|Bs|Gs|RD\\$|₡|C\\$|€|\\$)",
            Pattern.CASE_INSENSITIVE
        )
        val currMatcher = currPattern.matcher(clean)
        while (currMatcher.find()) {
            val numStr = currMatcher.group(1) ?: currMatcher.group(2) ?: continue
            val fare = cleanNumber(numStr)
            if (fare in 150.0..5000000.0 && fare !in 2024.0..2028.0) {
                candidates.add(fare)
            }
        }

        // 5.1 Fallback: Si no hay símbolo de moneda pero hay una línea que contiene un número de tarifa aislado
        // o asociado a Cabify/DiDi/Uber (ej: en Cabify reservas donde la tarifa aparece en una línea separada sin símbolo),
        // pero descartando números de puerta conocidos de las direcciones o números que sean parte de una dirección.
        if (candidates.isEmpty()) {
            for (line in lines) {
                val lTrim = line.trim()
                if (Regex("""^[0-9]{1,3}(?:[.,][0-9]{3})+$""").matches(lTrim)) {
                    val candidate = cleanNumber(lTrim)
                    if (candidate in 1500.0..500000.0) {
                        candidates.add(candidate)
                    }
                }
            }
        }

        if (candidates.isEmpty()) return 0.0

        // FILTRO DE SEGURIDAD CONTRA NÚMEROS DE CALLE / DIRECCIONES:
        // Si un candidato numérico coincide exactamente con el número de puerta de la dirección de origen
        // o destino (ej. "Puerto de Palos, 140" -> 140.000 si se parseó como miles o 140), descartarlo.
        val filteredCandidates = candidates.filter { cand ->
            val isDoorNumber = lines.any { line ->
                val l = line.lowercase(Locale.ROOT)
                val matchesStreetAndNum = (l.contains("calle") || l.contains("av") || l.contains("puerto") ||
                        l.contains("palos") || l.contains("villa") || l.contains("pasaje") || l.contains(",")) &&
                        (line.contains(cand.toInt().toString()) || (cand >= 1000.0 && line.contains((cand / 1000.0).toInt().toString())))
                matchesStreetAndNum && !l.contains("$") && !l.contains("ars") && !l.contains("tarifa") && !l.contains("total")
            }
            !isDoorNumber
        }

        val effectiveCandidates = if (filteredCandidates.isNotEmpty()) filteredCandidates else candidates

        // If it's a "Poné tu precio" screen with multiple bid suggestions ($2700, $2800, $2900),
        // take the minimum/base offer from the passenger!
        if (isPoneTuPrecio) {
            return effectiveCandidates.minOrNull() ?: 0.0
        }

        // If multiple candidates exist and the highest is > 10,000 while another valid offer amount exists (e.g. 150..10,000),
        // check if text has signals of daily wallet summary. If so, discard the abnormally high daily total!
        if (effectiveCandidates.size >= 2) {
            val maxCandidate = effectiveCandidates.maxOrNull() ?: 0.0
            val reasonableCandidates = effectiveCandidates.filter { it in 200.0..10000.0 }
            if (maxCandidate > 10000.0 && reasonableCandidates.isNotEmpty()) {
                val hasDailyKeywords = lower.contains("hoy") || lower.contains("saldo") || lower.contains("semana") || lower.contains("billetera")
                if (hasDailyKeywords) {
                    return reasonableCandidates.maxOrNull() ?: maxCandidate
                }
            }

            // Guard against an isolated 2x OCR concatenation/outlier alongside a repeated genuine fare
            val grouped = effectiveCandidates.groupBy { Math.round(it) }
            val mostFrequentEntry = grouped.maxByOrNull { it.value.size }
            if (mostFrequentEntry != null && mostFrequentEntry.value.size >= 2) {
                val commonFare = mostFrequentEntry.value.first()
                if (maxCandidate > commonFare * 1.95 && Math.abs(maxCandidate - commonFare * 2.0) / commonFare < 0.03) {
                    return commonFare
                }
            }
        }

        // For standard offers with main fare, return the maximum valid candidate
        return effectiveCandidates.maxOrNull() ?: 0.0
    }

    private fun extractDistance(
        text: String,
        lines: List<String>,
        grossFare: Double = 0.0,
        addressResult: AddressExtractionResult? = null
    ): Double {
        if (addressResult != null) {
            // 1. If Uber (or another app) explicitly displayed a Trip Summary distance:
            // never double it by adding a leg distance on top of the summary!
            if (addressResult.summaryDistKm > 0.0) {
                if (addressResult.pickupDistKm > 0.0 && addressResult.tripDistKm > 0.0) {
                    val sumLegs = addressResult.pickupDistKm + addressResult.tripDistKm
                    if (Math.abs(sumLegs - addressResult.summaryDistKm) <= 0.6) {
                        return sanitizeSingleDistance(addressResult.summaryDistKm, grossFare)
                    }
                }
                return sanitizeSingleDistance(addressResult.summaryDistKm, grossFare)
            }

            // 2. Two distinct legs explicitly identified (pickup + trip)
            if (addressResult.pickupDistKm > 0.0 && addressResult.tripDistKm > 0.0) {
                val total = addressResult.pickupDistKm + addressResult.tripDistKm
                return sanitizeSingleDistance(total, grossFare)
            }
        }

        // Strip passenger ratings like "★ 4.90 (895)", "★ 4,89 · 154 viajes", points, battery, and clocks
        val clean = text
            .replace("TARIFA:", " ")
            .replace("METRICA:", " ")
            .replace(Regex("""(?:★|⭐)\s*[0-5](?:[.,'’]\d{1,2})?(?:\s*(?:•|·|\()\s*[0-9]+\s*(?:viajes|corridas|trips|\)))?""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""\b[0-5][.,'’]\d{1,2}\s*(?:•|·|\()\s*[0-9]+\s*(?:viajes|corridas|trips|\))?""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""\b[0-9]+\s*(?:viajes|corridas|trips)\b""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""\b[0-9]+\s*(?:punto\(s\)|puntos|point\(s\)|points|pts)\b""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""\b[0-9]{1,3}%\b"""), " ")
            .replace(Regex("""\b[0-2]?[0-9]:[0-5][0-9]\b"""), " ")
            .replace(Regex("""[0-9]+(?:[.,'’][0-9]+)?\s*x\b""", RegexOption.IGNORE_CASE), " ")

        val foundDistances = mutableListOf<Double>()

        // 1. Match Kilometer patterns (supporting spaces around separators, apostrophes and commas e.g. "7,7 km", "7 . 7 km", "7'7 km", "77 km")
        val kmPattern = Pattern.compile("([0-9]+(?:\\s*[.,'’`\\-]\\s*[0-9]+)?)\\s*(?:km|kms|kil[oó]metros)\\b", Pattern.CASE_INSENSITIVE)
        val kmMatcher = kmPattern.matcher(clean)
        while (kmMatcher.find()) {
            val raw = kmMatcher.group(1)
                ?.replace(" ", "")
                ?.replace("'", ".")
                ?.replace("’", ".")
                ?.replace("`", ".")
                ?.replace("-", ".")
                ?.replace(",", ".") ?: continue
            val dist = raw.toDoubleOrNull() ?: continue
            if (dist in 0.1..250.0) {
                foundDistances.add(dist)
            }
        }

        // 2. Match Miles patterns
        val miPattern = Pattern.compile("([0-9]+(?:\\s*[.,'’`\\-]\\s*[0-9]+)?)\\s*(?:mi|mis|millas?|miles)\\b", Pattern.CASE_INSENSITIVE)
        val miMatcher = miPattern.matcher(clean)
        while (miMatcher.find()) {
            val raw = miMatcher.group(1)
                ?.replace(" ", "")
                ?.replace("'", ".")
                ?.replace("’", ".")
                ?.replace("`", ".")
                ?.replace("-", ".")
                ?.replace(",", ".") ?: continue
            val dist = raw.toDoubleOrNull() ?: continue
            if (dist in 0.1..250.0) {
                foundDistances.add(dist * 1.60934)
            }
        }

        // 3. Match Meter patterns e.g. "(384m)", "384 m", "500 metros", "532 mts", "1.200 m"
        val mPattern = Pattern.compile("([0-9]{1,5}(?:[.,][0-9]{3})*)\\s*(?:m|mts|metros)\\b(?![²2])", Pattern.CASE_INSENSITIVE)
        val mMatcher = mPattern.matcher(clean)
        while (mMatcher.find()) {
            val raw = mMatcher.group(1) ?: continue
            val meters = parseMetersValue(raw) ?: continue
            if (meters in 20.0..25000.0) {
                foundDistances.add(meters / 1000.0)
            }
        }

        if (foundDistances.isEmpty()) return 0.0

        // Collapse duplicate occurrences of the same distance (within 0.05 km, preserving finer meter precision)
        // so repeated summary/node metrics like [10.9, 10.9] or [1.7, 1.7, 9.2, 9.2] are never double-counted,
        // while keeping distinct short legs like 400 m (0.4) and 532 m (0.532) separate.
        val distinct = clusterDistinctMetrics(foundDistances, tolerance = 0.05, preferHigherPrecision = true)

        return when {
            distinct.size == 1 -> {
                // Only exception: two equal legs on a single inline bullet pair ("2.0 km • 2.0 km")
                val hasInlinePair = foundDistances.size == 2 && lines.any { countMetricPairsInLine(it) >= 2 }
                if (hasInlinePair) {
                    sanitizeSingleDistance(distinct[0] * 2.0, grossFare)
                } else {
                    sanitizeSingleDistance(distinct[0], grossFare)
                }
            }
            distinct.size == 2 -> {
                val smaller = distinct[0]
                val larger = distinct[1]

                // Dropped-comma check ONLY when fare corroborates an impossible < $180/km rate
                if (grossFare > 500.0 && larger >= 25.0 && (grossFare / larger) < 180.0) {
                    val largerDiv10 = larger / 10.0
                    if (largerDiv10 > smaller && (grossFare / largerDiv10) in 250.0..8000.0) {
                        return largerDiv10
                    } else if ((grossFare / (smaller + largerDiv10)) in 250.0..8000.0) {
                        return smaller + largerDiv10
                    }
                }

                if (addressResult != null && (addressResult.pickupDistKm > 0.0 || addressResult.tripDistKm > 0.0)) {
                    // One explicit leg was found (pickup OR trip) and the other distance has no leg label:
                    // If an unlabeled larger metric sits as a header summary (e.g. "10.9 km" + "Viaje: 9.2 km" or "10.9 km" above "A 1.7 km"),
                    // it is ALREADY the total summary — do NOT add it to the leg!
                    val isKnownTripWithUnlabeledLarger = addressResult.tripDistKm > 0.0 &&
                        addressResult.pickupDistKm == 0.0 &&
                        Math.abs(addressResult.tripDistKm - smaller) < 0.25 &&
                        larger > smaller
                    val isKnownPickupWithHeaderSummary = addressResult.pickupDistKm > 0.0 &&
                        addressResult.tripDistKm == 0.0 &&
                        hasHeaderMetricAbovePickup(lines, larger, isDistance = true)
                    val bothLegsKnown = addressResult.pickupDistKm > 0.0 && addressResult.tripDistKm > 0.0
                    val largerIsTotal = bothLegsKnown &&
                        Math.abs(larger - (addressResult.pickupDistKm + addressResult.tripDistKm)) <= 0.4 &&
                        Math.abs(smaller - addressResult.tripDistKm) <= 0.3
                    val tripLegWithHeaderTotal = !bothLegsKnown &&
                        addressResult.tripDistKm > 0.0 &&
                        Math.abs(addressResult.tripDistKm - smaller) < 0.3 &&
                        larger > smaller * 1.05
                    if (largerIsTotal || tripLegWithHeaderTotal) {
                        sanitizeSingleDistance(larger, grossFare)
                    } else if (isKnownTripWithUnlabeledLarger || isKnownPickupWithHeaderSummary) {
                        sanitizeSingleDistance(larger, grossFare)
                    } else if (smaller <= 50.0 && larger <= 250.0) {
                        smaller + larger
                    } else {
                        smaller
                    }
                } else if (smaller <= 50.0 && larger <= 250.0) {
                    // Normal two legs: pickup + trip (e.g. 0.532 km + 4.1 km = 4.632 km)
                    smaller + larger
                } else {
                    smaller
                }
            }
            else -> {
                // 3 or more distinct distances (e.g. [1.7, 9.2, 10.9] or [3.5, 4.2, 77.0]):
                // Search for exact triple (a + b ≈ total) so we never sum two legs AND the total.
                val matchingTripleTotal = findAdditiveTripleTotal(distinct, tolerance = 0.45)
                if (matchingTripleTotal != null) {
                    return matchingTripleTotal
                }

                // Also check if one entry is a dropped-comma total matching a + b (e.g. 77.0 / 10.0 == 3.5 + 4.2)
                for (i in 0 until distinct.size) {
                    for (j in i + 1 until distinct.size) {
                        val legSum = distinct[i] + distinct[j]
                        if (distinct.any { it >= 25.0 && Math.abs((it / 10.0) - legSum) < 0.5 }) {
                            return legSum
                        }
                    }
                }

                // Fallback to two smallest reasonable urban legs
                val leg1 = distinct[0]
                val leg2 = distinct[1]
                if (leg1 <= 50.0 && leg2 <= 150.0) {
                    leg1 + leg2
                } else {
                    distinct.find { it in 0.5..80.0 } ?: (leg1 + leg2)
                }
            }
        }
    }

    private fun sanitizeSingleDistance(distance: Double, grossFare: Double = 0.0): Double {
        if (distance < 25.0) return distance

        // In urban rideshare, if distance >= 25.0 km and gross fare gives < $180/km in ARS,
        // it is an OCR dropped comma (e.g. $4,500 for 77 km is $58/km -> 7.7 km is $584/km).
        val div10 = distance / 10.0
        if (grossFare > 500.0) {
            val rateOriginal = grossFare / distance
            val rateDiv10 = grossFare / div10
            if (rateOriginal < 180.0 && rateDiv10 in 250.0..8000.0) {
                return div10
            }
        }

        // Real long trips (e.g. 35 km, 80 km with proportional fare >= $180/km) are preserved untouched;
        // speed cross-validation still runs in parseInternal once duration is known.
        return distance
    }

    private fun parseMetersValue(raw: String): Double? {
        val trimmed = raw.trim()
        val thousandMatch = Regex("""^(\d{1,2})[.,](\d{3})$""").matchEntire(trimmed)
        if (thousandMatch != null) {
            return (thousandMatch.groupValues[1] + thousandMatch.groupValues[2]).toDoubleOrNull()
        }
        return trimmed.replace(",", ".").toDoubleOrNull()
    }

    private fun roundOneDecimal(value: Double): Double =
        kotlin.math.round(value * 10.0) / 10.0

    private fun roundThreeDecimals(value: Double): Double =
        kotlin.math.round(value * 1000.0) / 1000.0

    private fun extractDurationMinutes(
        text: String,
        lines: List<String>,
        addressResult: AddressExtractionResult? = null
    ): Double {
        if (addressResult != null) {
            // 1. If a Trip Summary duration was explicitly present, use it directly
            if (addressResult.summaryMins > 0.0) {
                return addressResult.summaryMins
            }
            // 2. Two distinct legs explicitly identified (pickup + trip)
            if (addressResult.pickupMins > 0.0 && addressResult.tripMins > 0.0) {
                return addressResult.pickupMins + addressResult.tripMins
            }
        }

        // Strip passenger ratings, points, reward markers, battery, and clock patterns
        val clean = text
            .replace(Regex("""(?:★|⭐)\s*[0-5](?:[.,]\d{1,2})?(?:\s*(?:•|·|\()\s*[0-9]+\s*(?:viajes|corridas|trips|\)))?""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""\b[0-5][.,]\d{1,2}\s*(?:•|·|\()\s*[0-9]+\s*(?:viajes|corridas|trips|\))?""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""\b[0-9]+\s*(?:viajes|corridas|trips)\b""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""\b[0-9]+\s*(?:punto\(s\)|puntos|point\(s\)|points|pts)\b""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""\b[0-9]{1,3}%\b"""), " ")
            .replace(Regex("""\b[0-2]?[0-9]:[0-5][0-9]\b"""), " ")
            .replace(Regex("""\d+\s*-\s*\d+\s*(?:min|mins)?""", RegexOption.IGNORE_CASE), " ")
        val foundMinutes = mutableListOf<Double>()

        // 1. FIRST: Extract all explicit minute indicators (e.g. "35 min", "12 min", "47 min", "6min", "23 min")
        val minPattern = Pattern.compile("([0-9]+(?:[.,][0-9]+)?)\\s*(?:min|mins|minutos)\\b", Pattern.CASE_INSENSITIVE)
        val minMatcher = minPattern.matcher(clean)
        while (minMatcher.find()) {
            val raw = minMatcher.group(1)?.replace(",", ".") ?: continue
            val mins = raw.toDoubleOrNull() ?: continue
            if (mins in 1.0..360.0) {
                foundMinutes.add(mins)
            }
        }

        if (foundMinutes.isNotEmpty()) {
            val distinct = clusterDistinctMetrics(foundMinutes, tolerance = 0.5)
            return when {
                distinct.size == 1 -> {
                    val hasInlinePair = foundMinutes.size == 2 && lines.any { countMetricPairsInLine(it) >= 2 }
                    if (hasInlinePair) distinct[0] * 2.0 else distinct[0]
                }
                distinct.size == 2 -> {
                    val smaller = distinct[0]
                    val larger = distinct[1]

                    if (addressResult != null && (addressResult.pickupMins > 0.0 || addressResult.tripMins > 0.0)) {
                        val isKnownTripWithUnlabeledLarger = addressResult.tripMins > 0.0 &&
                            addressResult.pickupMins == 0.0 &&
                            Math.abs(addressResult.tripMins - smaller) <= 1.0 &&
                            larger > smaller
                        val isKnownPickupWithHeaderSummary = addressResult.pickupMins > 0.0 &&
                            addressResult.tripMins == 0.0 &&
                            hasHeaderMetricAbovePickup(lines, larger, isDistance = false)
                        // FIX: Ambas piernas conocidas → larger es el total, no sumar
                        val bothLegsKnown = addressResult.pickupMins > 0.0 && addressResult.tripMins > 0.0
                        val largerIsTotal = bothLegsKnown &&
                            Math.abs(larger - (addressResult.pickupMins + addressResult.tripMins)) <= 2.0 &&
                            Math.abs(smaller - addressResult.tripMins) <= 1.5
                        // FIX adicional: tripMins conocido + un valor mayor (header total) → el mayor es el total
                        val tripLegWithHeaderTotal = !bothLegsKnown &&
                            addressResult.tripMins > 0.0 &&
                            Math.abs(addressResult.tripMins - smaller) <= 1.5 &&
                            larger > smaller * 1.05
                        if (largerIsTotal || tripLegWithHeaderTotal) {
                            return larger
                        } else if (isKnownTripWithUnlabeledLarger || isKnownPickupWithHeaderSummary) {
                            return larger
                        }
                    }

                    // Otherwise two distinct legs (e.g. 4 min + 23 min = 27 min, or 12 min + 35 min = 47 min)
                    if (smaller <= 35.0 && larger <= 180.0) {
                        smaller + larger
                    } else {
                        larger
                    }
                }
                else -> {
                    // 3 or more distinct durations (e.g. [6, 29, 35]):
                    // Check if a + b ≈ total so we return the exact summary total
                    val matchingTripleTotal = findAdditiveTripleTotal(distinct, tolerance = 2.0)
                    if (matchingTripleTotal != null) {
                        return matchingTripleTotal
                    }

                    val leg1 = distinct[0]
                    val leg2 = distinct[1]
                    if (leg1 <= 35.0 && leg2 <= 180.0) {
                        leg1 + leg2
                    } else {
                        distinct.last()
                    }
                }
            }
        }

        // 2. Hour patterns: ONLY checked when no explicit minutes were found (e.g. "1 h 15 min", "2 horas", or OCR misreading "47 hs")
        val hourMinPattern = Pattern.compile("(\\d+)\\s*(?:h|hr|hrs|horas)\\s*(?:(\\d+)\\s*(?:min|mins|minutos)?)?", Pattern.CASE_INSENSITIVE)
        val hmMatcher = hourMinPattern.matcher(clean)
        if (hmMatcher.find()) {
            val hVal = hmMatcher.group(1)?.toDoubleOrNull() ?: 0.0
            val mVal = hmMatcher.group(2)?.toDoubleOrNull() ?: 0.0

            if (hVal in 1.0..3.0) {
                // Legitimate hours (1, 2, or 3 hours): e.g. 1 h 15 min -> 75 min
                return (hVal * 60.0) + mVal
            } else if (hVal in 4.0..240.0) {
                // In rideshare offers, a number >= 4 followed by "h", "hr", "hs" is NEVER 4+ hours!
                // It is OCR reading "min" as "h"/"hs" (e.g. "47 hs" is 47 MINUTES!)
                return hVal
            }
        }

        return 0.0
    }

    private fun clusterDistinctMetrics(
        values: List<Double>,
        tolerance: Double,
        preferHigherPrecision: Boolean = false
    ): List<Double> {
        if (values.isEmpty()) return emptyList()
        val sorted = values.sorted()
        val distinct = mutableListOf<Double>()
        for (v in sorted) {
            if (distinct.isEmpty() || Math.abs(v - distinct.last()) > tolerance) {
                distinct.add(v)
            } else if (preferHigherPrecision) {
                val prev = distinct.last()
                val prevDecimals = decimalPlaces(prev)
                val curDecimals = decimalPlaces(v)
                if (curDecimals > prevDecimals) {
                    distinct[distinct.lastIndex] = v
                }
            }
        }
        return distinct
    }

    private fun decimalPlaces(v: Double): Int {
        val text = v.toString()
        val dotIdx = text.indexOf('.')
        if (dotIdx < 0) return 0
        return text.substring(dotIdx + 1).trimEnd('0').length
    }

    private fun findAdditiveTripleTotal(sortedDistinct: List<Double>, tolerance: Double): Double? {
        // Iterate from largest candidate total downward to find c ≈ a + b
        for (k in sortedDistinct.indices.reversed()) {
            val total = sortedDistinct[k]
            for (i in 0 until k) {
                for (j in i + 1 until k) {
                    val sum = sortedDistinct[i] + sortedDistinct[j]
                    if (Math.abs(sum - total) <= tolerance) {
                        return total
                    }
                }
            }
        }
        return null
    }

    private fun countMetricPairsInLine(line: String): Int {
        val minCount = Regex("""[0-9]+(?:[.,][0-9]+)?\s*(?:min|mins|minutos)\b""", RegexOption.IGNORE_CASE).findAll(line).count()
        val kmCount = Regex("""[0-9]+(?:[.,][0-9]+)?\s*(?:km|kms|kil[oó]metros|mi|mis|millas?|miles)\b""", RegexOption.IGNORE_CASE).findAll(line).count()
        val mCount = Regex("""[0-9]{1,5}(?:[.,][0-9]{3})*\s*(?:m|mts|metros)\b(?![²2])""", RegexOption.IGNORE_CASE).findAll(line).count()
        return maxOf(minCount, kmCount + mCount)
    }

    private fun hasHeaderMetricAbovePickup(lines: List<String>, metricValue: Double, isDistance: Boolean): Boolean {
        val pickupIndex = lines.indexOfFirst { isExplicitPickupCue(it) }
        if (pickupIndex <= 0) return false
        for (i in 0 until pickupIndex) {
            val line = lines[i]
            if (isSummaryMetricLine(line) || isUnlabeledSingleMetricLine(line)) {
                val (d, m) = extractMetricFromCueLine(line)
                val target = if (isDistance) d else m
                if (target > 0.0 && Math.abs(target - metricValue) <= 0.6) {
                    return true
                }
            }
        }
        return false
    }

    private fun extractDynamicBonus(text: String): Double {
        // Coin badge pattern (e.g. DiDi 🪙$500 or 🪙 500)
        val coinPattern = Pattern.compile("(?:🪙|\\uD83E\\uDE99|\\uD83D\\uDCB0|\\uD83D\\uDCB5)\\s*(?:\\$|ARS|USD)?\\s*([0-9]+(?:[.,][0-9]{3})*(?:[.,][0-9]{1,2})?)", Pattern.CASE_INSENSITIVE)
        val cm = coinPattern.matcher(text)
        if (cm.find()) {
            val match = cm.group(1) ?: "0"
            val bonus = cleanNumber(match)
            if (bonus in 50.0..100000.0) return bonus
        }

        val bonusPattern1 = Pattern.compile("(?:\\$|ARS|USD)?\\s*([0-9]+(?:[.,][0-9]{3})*(?:[.,][0-9]{1,2})?)\\s*(?:de\\s+tarifa\\s+base\\s+din[aá]mica|din[aá]mica|surge|bono|extra)", Pattern.CASE_INSENSITIVE)
        val m1 = bonusPattern1.matcher(text)
        if (m1.find()) {
            val match = m1.group(1) ?: "0"
            val bonus = cleanNumber(match)
            if (bonus in 50.0..100000.0) return bonus
        }

        val bonusPattern2 = Pattern.compile("(?:\\+|bono|din[aá]mica|surge|extra)\\s*[:=]?\\s*(?:\\$|ARS|USD)?\\s*([0-9]+(?:[.,][0-9]{3})*(?:[.,][0-9]{1,2})?)", Pattern.CASE_INSENSITIVE)
        val m2 = bonusPattern2.matcher(text)
        if (m2.find()) {
            val match = m2.group(1) ?: "0"
            val bonus = cleanNumber(match)
            if (bonus in 50.0..100000.0) return bonus
        }

        return 0.0
    }

    private fun extractAddresses(text: String, lines: List<String>): AddressExtractionResult {
        var origin = ""
        var destination = ""
        var pickupDistKm = 0.0
        var pickupMins = 0.0
        var tripDistKm = 0.0
        var tripMins = 0.0
        var summaryDistKm = 0.0
        var summaryMins = 0.0

        // Step 1: Explicit keyword prefixes in lines (e.g. "Origen: ...", "Destino: ...", "Recogida: ...")
        for (line in lines) {
            if (origin.isBlank()) {
                val mOrig = Regex("""(?:recogida|origen|desde|pickup|recoger en|partida|embarque)[:\s]+(.+)""", RegexOption.IGNORE_CASE).find(line)
                if (mOrig != null) {
                    val cand = cleanAddressString(mOrig.groupValues[1])
                    if (isLikelyAddress(cand)) {
                        origin = cand
                    }
                }
            }
            if (destination.isBlank()) {
                val mDest = Regex("""(?:destino|hacia|hacia el destino|entrega en|llevar a|llegada|bajada|punto de entrega)[:\s]+(.+)""", RegexOption.IGNORE_CASE).find(line)
                if (mDest != null) {
                    val cand = cleanAddressString(mDest.groupValues[1])
                    if (isLikelyAddress(cand) && !cand.equals(origin, ignoreCase = true)) {
                        destination = cand
                    }
                }
            }
        }

        // Step 2A: Explicit summary, explicit pickup cues ("A X min", "⬆", "de distancia"),
        // and explicit dropoff cues ("Viaje: Y min", "⬇", "de viaje").
        for (i in lines.indices) {
            val line = lines[i]

            if (isSummaryMetricLine(line)) {
                val (d, m) = extractMetricFromCueLine(line)
                if (d > 0.0 && summaryDistKm == 0.0) summaryDistKm = d
                if (m > 0.0 && summaryMins == 0.0) summaryMins = m
                continue
            }

            if (isExplicitPickupCue(line)) {
                val (d, m) = extractMetricFromCueLine(line)
                if (d > 0.0 && pickupDistKm == 0.0) pickupDistKm = d
                if (m > 0.0 && pickupMins == 0.0) pickupMins = m

                if (origin.isBlank()) {
                    for (step in 1..2) {
                        if (i + step < lines.size) {
                            val next = cleanAddressString(lines[i + step])
                            if (isLikelyAddress(next)) {
                                origin = next
                                break
                            }
                        }
                    }
                }
            } else if (isExplicitDropoffCue(line)) {
                val (d, m) = extractMetricFromCueLine(line)
                if (d > 0.0 && tripDistKm == 0.0) tripDistKm = d
                if (m > 0.0 && tripMins == 0.0) tripMins = m

                if (destination.isBlank()) {
                    for (step in 1..2) {
                        if (i + step < lines.size) {
                            val next = cleanAddressString(lines[i + step])
                            if (isLikelyAddress(next) && !next.equals(origin, ignoreCase = true)) {
                                destination = next
                                break
                            }
                        }
                    }
                }
            }
        }

        // Step 2B: Inspect unlabeled metric lines (e.g. DiDi "7 min (1,9 km)" or split nodes "7 min" / "(1,9 km)",
        // or Uber header summary "35 min (10.9 km)").
        val unlabeledMetricIndices = lines.indices.filter { idx ->
            val l = lines[idx]
            !isSummaryMetricLine(l) && !isExplicitPickupCue(l) && !isExplicitDropoffCue(l) && isUnlabeledSingleMetricLine(l)
        }

        if (unlabeledMetricIndices.isNotEmpty()) {
            val hasBothExplicitLegs = (pickupDistKm > 0.0 || pickupMins > 0.0) && (tripDistKm > 0.0 || tripMins > 0.0)
            val hasOneExplicitLeg = (pickupDistKm > 0.0 || pickupMins > 0.0) xor (tripDistKm > 0.0 || tripMins > 0.0)

            if (hasBothExplicitLegs) {
                // Any unlabeled metric line alongside two explicit legs matching their sum or >= max is a summary!
                for (idx in unlabeledMetricIndices) {
                    val (d, m) = extractMetricFromCueLine(lines[idx])
                    if (summaryDistKm == 0.0 && d > 0.0 && (d >= maxOf(pickupDistKm, tripDistKm))) {
                        summaryDistKm = d
                    }
                    if (summaryMins == 0.0 && m > 0.0 && (m >= maxOf(pickupMins, tripMins))) {
                        summaryMins = m
                    }
                }
            } else if (hasOneExplicitLeg) {
                val firstPickupIdx = lines.indexOfFirst { isExplicitPickupCue(it) }
                for (idx in unlabeledMetricIndices) {
                    val (d, m) = extractMetricFromCueLine(lines[idx])
                    val isAbovePickup = firstPickupIdx > 0 && idx < firstPickupIdx
                    val isLargerThanKnownTrip = tripDistKm > 0.0 && d > tripDistKm && pickupDistKm == 0.0
                    if (isAbovePickup || isLargerThanKnownTrip) {
                        if (summaryDistKm == 0.0 && d > 0.0) summaryDistKm = d
                        if (summaryMins == 0.0 && m > 0.0) summaryMins = m
                    }
                }
            } else {
                // Neither leg had explicit keywords (e.g. DiDi "7 min (1,9 km)" -> addr1 -> "30 min (14,5 km)" -> addr2,
                // OR split accessibility nodes "7 min" -> "(1,9 km)" -> addr1 -> "30 min" -> "(14,5 km)" -> addr2,
                // OR Uber summary-only card "35 min (10.9 km)" -> addr1 -> addr2).
                val rawUnlabeled = mutableListOf<Pair<Int, Pair<Double, Double>>>()
                for (idx in unlabeledMetricIndices) {
                    val metrics = extractMetricFromCueLine(lines[idx])
                    if (metrics.first > 0.0 || metrics.second > 0.0) {
                        rawUnlabeled.add(idx to metrics)
                    }
                }

                // Fusionar métricas adyacentes si una línea tiene solo minutos y la siguiente/cercana solo distancia
                val mergedLegs = mutableListOf<Pair<Int, Pair<Double, Double>>>()
                var mIdx = 0
                while (mIdx < rawUnlabeled.size) {
                    val cur = rawUnlabeled[mIdx]
                    if (mIdx + 1 < rawUnlabeled.size && Math.abs(rawUnlabeled[mIdx + 1].first - cur.first) <= 2) {
                        val next = rawUnlabeled[mIdx + 1]
                        val curHasMinsOnly = cur.second.second > 0.0 && cur.second.first == 0.0
                        val nextHasDistOnly = next.second.first > 0.0 && next.second.second == 0.0
                        val curHasDistOnly = cur.second.first > 0.0 && cur.second.second == 0.0
                        val nextHasMinsOnly = next.second.second > 0.0 && next.second.first == 0.0

                        if ((curHasMinsOnly && nextHasDistOnly) || (curHasDistOnly && nextHasMinsOnly)) {
                            val combinedDist = if (cur.second.first > 0.0) cur.second.first else next.second.first
                            val combinedMins = if (cur.second.second > 0.0) cur.second.second else next.second.second
                            mergedLegs.add(cur.first to Pair(combinedDist, combinedMins))
                            mIdx += 2
                            continue
                        }
                    }
                    mergedLegs.add(cur)
                    mIdx++
                }

                val uniqueUnlabeled = mutableListOf<Pair<Int, Pair<Double, Double>>>()
                for (entry in mergedLegs) {
                    val metrics = entry.second
                    val alreadySame = uniqueUnlabeled.any { existing ->
                        Math.abs(existing.second.first - metrics.first) < 0.05 &&
                            Math.abs(existing.second.second - metrics.second) < 0.1
                    }
                    if (!alreadySame) {
                        uniqueUnlabeled.add(entry)
                    }
                }

                if (uniqueUnlabeled.size >= 2) {
                    if (uniqueUnlabeled.size >= 3) {
                        val m0 = uniqueUnlabeled[0].second
                        val m1 = uniqueUnlabeled[1].second
                        val m2 = uniqueUnlabeled[2].second
                        val distConsistent = m0.first == 0.0 || m1.first == 0.0 || m2.first == 0.0 ||
                            Math.abs(m0.first - (m1.first + m2.first)) <= 0.6
                        val minsConsistent = m0.second == 0.0 || m1.second == 0.0 || m2.second == 0.0 ||
                            Math.abs(m0.second - (m1.second + m2.second)) <= 2.0
                        val hasDistSum = m0.first > 0.0 && m1.first > 0.0 && m2.first > 0.0 &&
                            Math.abs(m0.first - (m1.first + m2.first)) <= 0.6
                        val hasMinsSum = m0.second > 0.0 && m1.second > 0.0 && m2.second > 0.0 &&
                            Math.abs(m0.second - (m1.second + m2.second)) <= 2.0
                        val isHeaderSummary = distConsistent && minsConsistent && (hasDistSum || hasMinsSum)
                        if (isHeaderSummary) {
                            summaryDistKm = m0.first
                            summaryMins = m0.second
                            uniqueUnlabeled.removeAt(0)
                        }
                    }

                    val (idx1, m1) = uniqueUnlabeled[0]
                    val (idx2, m2) = uniqueUnlabeled[1]
                    if (pickupDistKm == 0.0 && m1.first > 0.0) pickupDistKm = m1.first
                    if (pickupMins == 0.0 && m1.second > 0.0) pickupMins = m1.second
                    if (tripDistKm == 0.0 && m2.first > 0.0) tripDistKm = m2.first
                    if (tripMins == 0.0 && m2.second > 0.0) tripMins = m2.second

                    if (summaryDistKm == 0.0 && pickupDistKm > 0.0 && tripDistKm > 0.0) {
                        summaryDistKm = pickupDistKm + tripDistKm
                    }
                    if (summaryMins == 0.0 && pickupMins > 0.0 && tripMins > 0.0) {
                        summaryMins = pickupMins + tripMins
                    }

                    if (origin.isBlank()) {
                        for (step in 1..3) {
                            if (idx1 + step < lines.size) {
                                val next = cleanAddressString(lines[idx1 + step])
                                if (isLikelyAddress(next)) {
                                    origin = next
                                    break
                                }
                            }
                        }
                    }
                    if (destination.isBlank()) {
                        for (step in 1..3) {
                            if (idx2 + step < lines.size) {
                                val next = cleanAddressString(lines[idx2 + step])
                                if (isLikelyAddress(next) && !next.equals(origin, ignoreCase = true)) {
                                    destination = next
                                    break
                                }
                            }
                        }
                    }
                } else if (uniqueUnlabeled.size == 1) {
                    val (_, m1) = uniqueUnlabeled[0]
                    if (summaryDistKm == 0.0 && m1.first > 0.0) summaryDistKm = m1.first
                    if (summaryMins == 0.0 && m1.second > 0.0) summaryMins = m1.second
                }
            }
        }

        // Step 3: If either is still blank, gather all distinct candidate address lines that have authentic street structure
        if (origin.isBlank() || destination.isBlank()) {
            val candidates = mutableListOf<String>()
            for (line in lines) {
                // Si la línea contiene pipes como en Cabify ("Nueva Pompeya | Ancaste 3651, Capital Federal, Argentina")
                if (line.contains("|")) {
                    val segments = line.split("|").map { cleanAddressString(it) }.filter { isLikelyAddress(it) }
                    for (seg in segments) {
                        if (hasStreetAddressStructure(seg) && !candidates.any { it.equals(seg, ignoreCase = true) }) {
                            candidates.add(seg)
                        }
                    }
                } else {
                    val cand = cleanAddressString(line)
                    if (isLikelyAddress(cand) && hasStreetAddressStructure(cand) && !candidates.any { it.equals(cand, ignoreCase = true) }) {
                        candidates.add(cand)
                    }
                }
            }

            if (origin.isBlank() && candidates.isNotEmpty()) {
                origin = candidates[0]
            }
            if (destination.isBlank() && candidates.size >= 2) {
                destination = candidates.firstOrNull { !it.equals(origin, ignoreCase = true) } ?: ""
            }
        }

        // Step 4: Text-level regex fallback for inline arrows (e.g. "Av. Corrientes 1500 -> Av. Cabildo 2500")
        if (origin.isBlank() || destination.isBlank()) {
            val arrowMatch = Regex("""([a-zA-Z0-9\s.,-]{4,60})\s*(?:➔|->|-->)\s*([a-zA-Z0-9\s.,-]{4,60})""").find(text)
            if (arrowMatch != null) {
                val c1 = cleanAddressString(arrowMatch.groupValues[1])
                val c2 = cleanAddressString(arrowMatch.groupValues[2])
                if (isLikelyAddress(c1) && isLikelyAddress(c2) && !c1.equals(c2, ignoreCase = true)) {
                    if (origin.isBlank()) origin = c1
                    if (destination.isBlank()) destination = c2
                }
            }
        }

        // Si falta alguna dirección, intentar sintetizar usando las referencias capturadas
        if (origin.isBlank() && destination.isNotBlank()) {
            origin = "Punto de recogida según app"
        } else if (destination.isBlank() && origin.isNotBlank()) {
            destination = "Destino según app"
        } else if (origin.equals(destination, ignoreCase = true)) {
            destination = "$destination (Destino)"
        }

        return AddressExtractionResult(
            origin = origin,
            destination = destination,
            pickupDistKm = pickupDistKm,
            pickupMins = pickupMins,
            tripDistKm = tripDistKm,
            tripMins = tripMins,
            summaryDistKm = summaryDistKm,
            summaryMins = summaryMins
        )
    }

    private fun isSummaryMetricLine(line: String): Boolean {
        val lower = line.lowercase(Locale.ROOT).trim()
        val hasMetric = lower.contains("km") || lower.contains("min") || lower.contains("mi") ||
            Regex("""[0-9]+\s*(?:m|mts|metros)\b(?![²2])""").containsMatchIn(lower)
        if (!hasMetric) return false
        // Detecta resúmenes totales de Uber/DiDi: "20 min • 6.5 km • ARS666/km est.", "26 min • 9.4 km • ARS724/km est.", "Total: 35 min (10.9 km)"
        if (lower.contains("/km") || lower.contains("/h") || lower.contains("est.")) {
            return true
        }
        return lower.contains("total") ||
            lower.contains("en total") ||
            lower.contains("resumen") ||
            lower.contains("trayecto total") ||
            lower.contains("recorrido total") ||
            lower.contains("distancia total") ||
            lower.contains("tiempo total") ||
            lower.contains("duración total") ||
            lower.contains("duracion total") ||
            lower.contains("trip total")
    }

    private fun isExplicitPickupCue(line: String): Boolean {
        val lower = line.lowercase(Locale.ROOT).trim()
        if (isSummaryMetricLine(lower)) return false
        if (lower.startsWith("viaje") || lower.contains("viaje:") || lower.contains("de viaje") || lower.contains("⬇")) {
            return false
        }
        if (lower.contains("⬆") || lower.startsWith("●")) return true
        if (lower.startsWith("a ") && (lower.contains("min") || lower.contains("km") || Regex("""[0-9]+\s*(?:m|mts|metros)\b""").containsMatchIn(lower))) return true
        return lower.contains("recogida") || lower.contains("origen") || lower.contains("desde") ||
            lower.contains("pickup") || lower.contains("recoger") || lower.contains("embarque") ||
            lower.contains("partida") || lower.contains("de distancia")
    }

    private fun isExplicitDropoffCue(line: String): Boolean {
        val lower = line.lowercase(Locale.ROOT).trim()
        if (isSummaryMetricLine(lower)) return false
        if (lower.contains("⬇") || lower.startsWith("■")) return true
        if (lower.startsWith("viaje") || lower.contains("viaje:") || lower.contains("de viaje")) return true
        return lower.contains("destino") || lower.contains("hacia") || lower.contains("entrega") ||
            lower.contains("dropoff") || lower.contains("llevar a") || lower.contains("bajada") ||
            lower.contains("desembarque") || lower.contains("descenso")
    }

    private fun isUnlabeledSingleMetricLine(line: String): Boolean {
        val lower = line.lowercase(Locale.ROOT).trim()
        if (countMetricPairsInLine(lower) > 1) return false
        return lower.matches(Regex("""^[0-9\s.,•·()\-]+(?:min|mins|minutos|km|kms|m|mts|metros).*""", RegexOption.IGNORE_CASE))
    }

    private fun extractMetricFromCueLine(line: String): Pair<Double, Double> {
        var dist = 0.0
        var mins = 0.0

        // Sum all km tokens + mi tokens + meter tokens on the line so mixed lines like
        // "532 m + 4,1 km" never drop the meter component.
        Regex("""([0-9]+(?:[.,][0-9]+)?)\s*(?:km|kms|kil[oó]metros)\b""", RegexOption.IGNORE_CASE)
            .findAll(line)
            .forEach { m ->
                val v = m.groupValues[1].replace(",", ".").toDoubleOrNull() ?: 0.0
                if (v in 0.05..250.0) dist += v
            }

        Regex("""([0-9]+(?:[.,][0-9]+)?)\s*(?:mi|mis|millas?|miles)\b""", RegexOption.IGNORE_CASE)
            .findAll(line)
            .forEach { m ->
                val v = m.groupValues[1].replace(",", ".").toDoubleOrNull() ?: 0.0
                if (v in 0.05..250.0) dist += v * 1.60934
            }

        Regex("""([0-9]{1,5}(?:[.,][0-9]{3})*)\s*(?:m|mts|metros)\b(?![²2])""", RegexOption.IGNORE_CASE)
            .findAll(line)
            .forEach { m ->
                val meters = parseMetersValue(m.groupValues[1]) ?: 0.0
                if (meters in 20.0..25000.0) {
                    dist += meters / 1000.0
                }
            }

        // Duration in minutes e.g. "4 min", "23 min", "3min", "28min", "6 min"
        Regex("""([0-9]+(?:[.,][0-9]+)?)\s*(?:min|mins|minutos)\b""", RegexOption.IGNORE_CASE)
            .findAll(line)
            .forEach { m ->
                val v = m.groupValues[1].replace(",", ".").toDoubleOrNull() ?: 0.0
                if (v in 0.5..360.0) mins += v
            }

        return Pair(dist, mins)
    }

    private fun cleanAddressString(raw: String): String {
        return raw.trim()
            .replace(Regex("""^(?:•|●|■|⬆|⬇|\*|-|–|—|\d+\.)\s*"""), "")
            .replace(Regex("""^(?:recogida|origen|desde|pickup|recoger en|partida|embarque|destino|hacia|hacia el destino|entrega en|llevar a|llegada|bajada)[:\s]+""", RegexOption.IGNORE_CASE), "")
            .trim()
    }

    private fun hasStreetAddressStructure(str: String): Boolean {
        val s = str.trim().lowercase(Locale.ROOT)
        // Street keywords common across rideshare regions
        val hasStreetKw = Regex("""\b(?:av|av\.|avenida|calle|pasaje|pje|ruta|camino|boulevard|bv|diag|diagonal|esq|esquina|autopista|acc|acceso)\b""").containsMatchIn(s)
        // Street numbers
        val hasNumber = Regex("""\b[0-9]{1,5}\b""").containsMatchIn(s)
        // Recognized place markers
        val hasPlaceType = Regex("""\b(?:san|villa|barrio|plaza|parque|estaci[oó]n|aeropuerto|shopping|terminal|hospital|facultad|universidad|puerto)\b""").containsMatchIn(s)

        return (hasStreetKw && hasNumber) || (hasStreetKw && s.length >= 7) || (hasPlaceType && s.length >= 7) || (hasNumber && s.length >= 6)
    }

    private fun isLikelyAddress(str: String): Boolean {
        val s = str.trim()
        if (s.length < 4 || s.length > 100) return false
        val lower = s.lowercase(Locale.ROOT)

        // Metric/cue rows must never be mistaken for pickup or dropoff addresses.
        // Uber places "Viaje: 12 min (5.8 km)" directly between the pickup cue
        // and the actual origin address in some accessibility/OCR layouts.
        if (isSummaryMetricLine(s) || isExplicitPickupCue(s) || isExplicitDropoffCue(s)) {
            return false
        }

        // Negative check: System/UI action prompts
        if (lower.contains("aceptar") || lower.contains("rechazar") || lower.contains("toca para") ||
            lower.contains("desliza") || lower.contains("ignorar") || lower.contains("cancelar") ||
            lower.contains("ver detalle") || lower.contains("solicitud") || lower.contains("petición") ||
            lower.contains("iniciar trayecto") || lower.contains("finalizar viaje") ||
            Regex("""\b(?:reserva|agenda|disponible|detalles)\b""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        ) {
            return false
        }

        // Negative check: Idle screen status, map HUD, and app controls
        if (lower.contains("centro de ayuda") || lower.contains("modo conductor") ||
            lower.contains("estás en línea") || lower.contains("estas en linea") ||
            lower.contains("estás conectado") || lower.contains("estas conectado") ||
            lower.contains("en línea") || lower.contains("en linea") ||
            lower.contains("preferencias") || lower.contains("configuración") ||
            lower.contains("configuracion") || lower.contains("perfil") ||
            lower.contains("vehículo") || lower.contains("vehiculo") ||
            lower.contains("soporte") || lower.contains("seguridad") ||
            lower.contains("notificaciones") || lower.contains("actividad") ||
            lower.contains("hoy") || lower.contains("total") || lower.contains("ganado") ||
            lower.contains("mensajes") || lower.contains("ver mapa") ||
            lower.contains("alta demanda") || lower.contains("mapa de demanda")
        ) {
            return false
        }

        // Negative check: Financial & Money (Must use word boundaries or direct currency prefixes)
        if (Regex("""\b(?:ars|usd|brl|mxn|cop|clp|pen)\b""", RegexOption.IGNORE_CASE).containsMatchIn(lower) ||
            Regex("""^(?:ars|usd|brl|mxn|cop|clp|pen)\s*[0-9]""", RegexOption.IGNORE_CASE).containsMatchIn(lower) ||
            lower.contains("precio") || lower.contains("tarifa") || lower.contains("monto") ||
            lower.contains("cobro") || lower.contains("ganancia") || lower.contains("saldo") ||
            lower.contains("billetera") || lower.contains("balance") || s.startsWith("$")
        ) {
            return false
        }

        // Negative check: App category or brand tier
        if (lower.contains("uberx") || lower.contains("uber comfort") || lower.contains("uber black") ||
            lower.contains("uber flash") || lower.contains("uber moto") || lower.contains("didi express") ||
            lower.contains("didi taxi") || lower.contains("didi entrega") || lower.contains("cabify lite") ||
            lower.contains("cabify executive") || lower.contains("indrive") || lower.contains("juntos exclusivo")
        ) {
            return false
        }

        // Negative check: Ratings & badging
        if (lower.contains("★") || lower.contains("⭐") || lower.contains("viajes") || lower.contains("punto(s)") ||
            lower.contains("puntos") || lower.contains("nivel platino") || lower.contains("verificada") ||
            lower.contains("identidad digital")
        ) {
            return false
        }

        // Negative check: Payment method, surge
        if (lower.contains("pago en efectivo") || lower.contains("dinheiro") || lower.contains("tarjeta") ||
            lower.contains("cartão") || lower.contains("poné tu precio") || lower.contains("pone tu precio") ||
            lower.contains("oferta del pasajero") || lower.contains("tarifa base dinámica") || lower.contains("bono extra")
        ) {
            return false
        }

        // Negative check: Pure metric line
        if (lower.matches(Regex("""^(?:a\s+)?[0-9\s.,]+(?:min|mins|minutos|km|kms|m|metros|h|hr|hrs|horas)(?:\s*\([^)]+\))?.*""", RegexOption.IGNORE_CASE))) {
            return false
        }

        // Must contain at least 3 letters
        val letterCount = s.count { it.isLetter() }
        if (letterCount < 3) return false

        return true
    }

    private fun cleanNumber(str: String): Double {
        val s = str.trim().replace(" ", "").replace("ARS", "", ignoreCase = true).replace("$", "")
        if (s.isEmpty()) return 0.0

        return if (s.contains(",") && s.contains(".")) {
            if (s.lastIndexOf(",") > s.lastIndexOf(".")) {
                s.replace(".", "").replace(",", ".").toDoubleOrNull() ?: 0.0
            } else {
                s.replace(",", "").toDoubleOrNull() ?: 0.0
            }
        } else if (s.contains(",")) {
            val parts = s.split(",")
            if (parts.size == 2 && parts[1].length == 3) {
                // "5,992" -> 5992
                s.replace(",", "").toDoubleOrNull() ?: 0.0
            } else if (parts.size == 2 && parts[1].length <= 2) {
                // "14,50" -> 14.50
                s.replace(",", ".").toDoubleOrNull() ?: 0.0
            } else {
                s.replace(",", "").toDoubleOrNull() ?: 0.0
            }
        } else if (s.contains(".")) {
            val parts = s.split(".")
            if (parts.size == 2 && parts[1].length == 3) {
                // "5.992" -> 5992. Si termina en 000 (ej. "140.000"), verificar si es un número entero de miles.
                s.replace(".", "").toDoubleOrNull() ?: 0.0
            } else if (parts.size == 2 && parts[1].length <= 2) {
                // "14.50" -> 14.50
                s.toDoubleOrNull() ?: 0.0
            } else {
                s.replace(".", "").toDoubleOrNull() ?: 0.0
            }
        } else {
            s.toDoubleOrNull() ?: 0.0
        }
    }

    private fun calculateConfidence(fare: Double, distance: Double, mins: Double, origin: String, dest: String): Float {
        var score = 0.5f
        if (fare > 0.0) score += 0.2f
        if (distance > 0.0) score += 0.15f
        if (mins > 0.0) score += 0.1f
        if (origin.isNotBlank() || dest.isNotBlank()) score += 0.05f
        return score.coerceAtMost(1.0f)
    }

    /**
     * Extracts passenger rating (e.g. 4.88), trip count (e.g. 410 viajes),
     * and identity verification signals from ride offer screens.
     */
    private fun extractPassengerInfo(text: String, lines: List<String>): ParsedPassenger {
        val lower = text.lowercase(Locale.ROOT)
        val isVerified = lower.contains("dni verificado") ||
                lower.contains("identidad verificada") ||
                lower.contains("verificado") ||
                lower.contains("verified") ||
                text.contains("✔")

        var rating: Double? = null
        var tripsCount: Int? = null

        // Detect explicitly new account keywords
        if (lower.contains("nuevo pasajero") || lower.contains("cuenta nueva") ||
            lower.contains("novo passageiro") || lower.contains("sin viajes") || lower.contains("0 viajes")) {
            tripsCount = 0
        }

        // Pattern 1: Star then rating and optional trips in parens or with bullets
        // e.g. "★ 4.88 (410)", "★ 4.95 • 120 viajes", "★ 4.92"
        val p1 = Pattern.compile(
            "(?:★|⭐|\\*|calificaci[oó]n|nota)\\s*[:=]?\\s*([3-5][.,][0-9]{1,2})(?:\\s*(?:\\(|•|-)?\\s*([0-9]{1,5})\\s*(?:viajes|corridas|trips)?\\)?)?",
            Pattern.CASE_INSENSITIVE
        )
        val m1 = p1.matcher(text)
        if (m1.find()) {
            val rStr = m1.group(1)?.replace(',', '.')
            val candidate = rStr?.toDoubleOrNull()
            if (candidate != null && candidate in 3.0..5.0) {
                rating = candidate
            }
            val tStr = m1.group(2)
            if (tStr != null && tripsCount == null) {
                tripsCount = tStr.toIntOrNull()
            }
        }

        // Pattern 2: Rating then star and optional trips
        // e.g. "4.88 ★ (410)", "4.95 ★ • 120 viajes", "4.80 ★"
        if (rating == null) {
            val p2 = Pattern.compile(
                "([3-5][.,][0-9]{1,2})\\s*(?:★|⭐|\\*)(?:\\s*(?:\\(|•|-)?\\s*([0-9]{1,5})\\s*(?:viajes|corridas|trips)?\\)?)?",
                Pattern.CASE_INSENSITIVE
            )
            val m2 = p2.matcher(text)
            if (m2.find()) {
                val rStr = m2.group(1)?.replace(',', '.')
                val candidate = rStr?.toDoubleOrNull()
                if (candidate != null && candidate in 3.0..5.0) {
                    rating = candidate
                }
                val tStr = m2.group(2)
                if (tStr != null && tripsCount == null) {
                    tripsCount = tStr.toIntOrNull()
                }
            }
        }

        // Pattern 3: Rating followed directly by trips in parens without star icon
        // e.g. Uber new layout: "4,93 (303)" or "4.85 (120)" or "4.90 • 350 viajes"
        if (rating == null || tripsCount == null) {
            val p3 = Pattern.compile(
                "\\b([3-5][.,][0-9]{1,2})\\s*(?:\\(|•|-)\\s*([0-9]{1,5})\\s*(?:viajes|corridas|trips|\\))\\b",
                Pattern.CASE_INSENSITIVE
            )
            val m3 = p3.matcher(text)
            if (m3.find()) {
                if (rating == null) {
                    val rStr = m3.group(1)?.replace(',', '.')
                    val candidate = rStr?.toDoubleOrNull()
                    if (candidate != null && candidate in 3.0..5.0) {
                        rating = candidate
                    }
                }
                if (tripsCount == null) {
                    val tStr = m3.group(2)
                    tripsCount = tStr?.toIntOrNull()
                }
            }
        }

        // Pattern 4: Standalone rating decimal on its own line or next to identity badge e.g. "4,93" or "4.88"
        if (rating == null) {
            val p4 = Pattern.compile("\\b([4-5][.,][0-9]{2})\\b")
            for (line in lines) {
                val lTrim = line.trim()
                val m4 = p4.matcher(lTrim)
                if (m4.find()) {
                    val rStr = m4.group(1)?.replace(',', '.')
                    val candidate = rStr?.toDoubleOrNull()
                    if (candidate != null && candidate in 4.0..5.0) {
                        // Confirm this line isn't a distance (e.g. "4.5 km") or fare
                        if (!lTrim.contains("km", ignoreCase = true) && !lTrim.contains("$") && !lTrim.contains("min", ignoreCase = true)) {
                            rating = candidate
                            break
                        }
                    }
                }
            }
        }

        // If trip count was not in the star group, search for "X viajes" or standalone "(X)" strictly near the rating or passenger line
        if (tripsCount == null) {
            for (line in lines) {
                val lowerLine = line.lowercase(Locale.ROOT)
                // Skip quest, mission, promo lines
                if (lowerLine.contains("completa") || lowerLine.contains("completá") ||
                    lowerLine.contains("misión") || lowerLine.contains("desafío") ||
                    lowerLine.contains("premio") || lowerLine.contains("bloqueado") ||
                    lowerLine.contains("ganar") || lowerLine.contains("bono")
                ) {
                    continue
                }

                // If line relates to passenger or rating
                if (rating != null || lowerLine.contains("pasajer") || lowerLine.contains("passageir") || lowerLine.contains("★") || lowerLine.contains("⭐")) {
                    val tripsPattern = Pattern.compile("([0-9]{1,5})\\s*(?:viajes|corridas|trips)", Pattern.CASE_INSENSITIVE)
                    val tripsMatcher = tripsPattern.matcher(line)
                    if (tripsMatcher.find()) {
                        tripsCount = tripsMatcher.group(1)?.toIntOrNull()
                        break
                    }

                    val parenMatch = Regex("\\(\\s*([0-9]{1,5})\\s*\\)").find(line)
                    if (parenMatch != null) {
                        tripsCount = parenMatch.groupValues[1].toIntOrNull()
                        break
                    }
                }
            }
        }

        return ParsedPassenger(
            rating = rating?.let { ((it * 100.0).toInt()) / 100.0 },
            tripCount = tripsCount,
            isVerified = isVerified
        )
    }

    /**
     * Detects if the ride offer includes intermediate stops (e.g. "2 paradas", "Parada intermedia", "Múltiples paradas", "Multiple stops", "1 parada").
     */
    private fun extractStopsCount(text: String, lines: List<String>): Int {
        val lower = text.lowercase(Locale.ROOT)

        // Regex 1: "X parada(s)" or "X parada"
        val mCount = Regex("""\b([1-9])\s*(?:paradas?|stops?|parada)\b""", RegexOption.IGNORE_CASE).find(lower)
        if (mCount != null) {
            val count = mCount.groupValues[1].toIntOrNull() ?: 1
            return count
        }

        // Regex 2: Phrases like "múltiples paradas", "multiplas paradas", "parada intermedia", "con parada"
        if (lower.contains("múltiples paradas") ||
            lower.contains("multiples paradas") ||
            lower.contains("múltiplas paradas") ||
            lower.contains("multiplas paradas") ||
            lower.contains("multiple stops") ||
            lower.contains("parada intermedia") ||
            lower.contains("parada intermediária") ||
            lower.contains("con parada") ||
            lower.contains("com parada")
        ) {
            return 1
        }

        // Check individual lines
        for (line in lines) {
            val l = line.lowercase(Locale.ROOT)
            if (l.contains("parada") || l.contains("stop")) {
                val match = Regex("""\b([1-9])\s*(?:paradas?|stops?)\b""").find(l)
                if (match != null) {
                    return match.groupValues[1].toIntOrNull() ?: 1
                }
                if (l.contains("parada adicional") || l.contains("paradas adicionales")) {
                    return 1
                }
            }
        }

        return 0
    }
}

data class ParsedPassenger(
    val rating: Double? = null,
    val tripCount: Int? = null,
    val isVerified: Boolean = false
)
