package com.example.hub.detector

import com.example.domain.AppFilterGuard
import com.example.domain.TripOfferOcrParser
import com.example.hub.model.CaptureMethod
import com.example.hub.model.HubPlatform
import java.util.Locale

sealed class AgentObservation {
    abstract val platform: HubPlatform
    abstract val timestamp: Long

    data class OfferObserved(
        override val platform: HubPlatform,
        override val timestamp: Long = System.currentTimeMillis(),
        val grossFare: Double,
        val distanceKm: Double?,
        val durationMinutes: Double?,
        val origin: String?,
        val destination: String?,
        val captureMethod: CaptureMethod,
        val externalOfferId: String? = null,
        val dynamicBonus: Double = 0.0,
        val passengerRating: Double? = null,
        val passengerTrips: Int? = null,
        val passengerVerified: Boolean = false,
        val stopsCount: Int = 0,
        val pickupDistKm: Double = 0.0,
        val pickupMins: Double = 0.0,
        val tripDistKm: Double = 0.0,
        val tripMins: Double = 0.0,
        val rawText: String = "",
        /** Identidad estructural estable de la tarjeta fuente; nunca derivada del texto comercial. */
        val sourceSignalId: String? = null,
        /** ID único de esta lectura completa del árbol fuente. */
        val sourceSnapshotId: String? = null,
        /** Solo true si el adaptador verificó el recorrido estructural completo. */
        val sourceTreeComplete: Boolean = false
    ) : AgentObservation()

    /** Observación de presencia de la fuente; cerrar el HUB nunca genera ABSENT. */
    data class SourcePresenceObserved(
        override val platform: HubPlatform,
        override val timestamp: Long = System.currentTimeMillis(),
        val sourceSignalId: String,
        val snapshotId: String,
        val state: SourceSignalState,
        val treeComplete: Boolean,
        val signature: OfferPresenceSignature? = null
    ) : AgentObservation()

    data class AcceptanceConfirmed(
        override val platform: HubPlatform,
        override val timestamp: Long = System.currentTimeMillis(),
        val evidence: String,
        /** Identidad de la oferta que estaba visible al producirse el clic, si se conoce. */
        val offerRef: String? = null
    ) : AgentObservation()

    data class OfferClosed(
        override val platform: HubPlatform,
        override val timestamp: Long = System.currentTimeMillis(),
        val reason: String,
        val offerRef: String? = null
    ) : AgentObservation()

    data class TripCompletionObserved(
        override val platform: HubPlatform,
        override val timestamp: Long = System.currentTimeMillis(),
        val evidence: String = "",
        val offerRef: String? = null,
        val tripId: Long? = null
    ) : AgentObservation()

    data class OfferUpdated(
        override val platform: HubPlatform,
        override val timestamp: Long = System.currentTimeMillis(),
        val offerRef: String? = null,
        val externalOfferId: String? = null,
        val grossFare: Double,
        val distanceKm: Double? = null,
        val durationMinutes: Double? = null,
        val origin: String? = null,
        val destination: String? = null,
        val captureMethod: CaptureMethod = CaptureMethod.ACCESSIBILITY,
        val rawText: String = "",
        val sourceSignalId: String? = null,
        val sourceSnapshotId: String? = null,
        val sourceTreeComplete: Boolean = false
    ) : AgentObservation()

    data class OfferExpired(
        override val platform: HubPlatform,
        override val timestamp: Long = System.currentTimeMillis(),
        val offerRef: String? = null,
        val externalOfferId: String? = null,
        val reason: String = "expired"
    ) : AgentObservation()

    data class AcceptanceRequested(
        override val platform: HubPlatform,
        override val timestamp: Long = System.currentTimeMillis(),
        val offerRef: String? = null,
        val externalOfferId: String? = null,
        val source: String = "HUD"
    ) : AgentObservation()

    data class TripAssigned(
        override val platform: HubPlatform,
        override val timestamp: Long = System.currentTimeMillis(),
        val offerRef: String? = null,
        val externalOfferId: String? = null,
        val tripId: Long? = null,
        val evidence: String = ""
    ) : AgentObservation()

    data class TripStarted(
        override val platform: HubPlatform,
        override val timestamp: Long = System.currentTimeMillis(),
        val offerRef: String? = null,
        val tripId: Long? = null,
        val signalUptimeMs: Long? = null,
        val evidence: String = ""
    ) : AgentObservation()

    data class CaptureUnavailable(
        override val platform: HubPlatform,
        override val timestamp: Long = System.currentTimeMillis(),
        val captureMethod: CaptureMethod,
        val reason: String
    ) : AgentObservation()

    data class AgentError(
        override val platform: HubPlatform,
        override val timestamp: Long = System.currentTimeMillis(),
        val code: String,
        val message: String,
        val offerRef: String? = null
    ) : AgentObservation()
}

interface PlatformAgent {
    val platform: HubPlatform

    fun matchesPackage(packageName: String): Boolean

    fun matchesTextBrand(rawText: String): Boolean

    fun observeText(
        rawText: String,
        sourcePackage: String,
        captureMethod: CaptureMethod
    ): AgentObservation?

    fun observeAcceptanceClick(
        sourcePackage: String,
        clickedText: String,
        clickedDescription: String = "",
        offerRef: String? = null
    ): AgentObservation.AcceptanceConfirmed?

    fun observeInProgressScreen(
        sourcePackage: String,
        screenText: String
    ): AgentObservation.AcceptanceConfirmed?

    fun observeFinishClick(
        sourcePackage: String,
        clickedText: String,
        clickedDescription: String = ""
    ): AgentObservation.TripCompletionObserved?

    fun observeCompletionScreen(
        sourcePackage: String,
        screenText: String
    ): AgentObservation.TripCompletionObserved?
}

abstract class BasePlatformAgent(
    override val platform: HubPlatform
) : PlatformAgent {

    protected abstract val defaultSyntheticPackage: String
    protected abstract val acceptClickMarkers: List<String>
    protected abstract val inProgressScreenMarkers: List<String>
    protected abstract val finishClickMarkers: List<String>
    protected abstract val completionScreenMarkers: List<String>

    override fun observeText(
        rawText: String,
        sourcePackage: String,
        captureMethod: CaptureMethod
    ): AgentObservation? {
        if (rawText.isBlank()) return null
        if (AppFilterGuard.isBlockedPackage(sourcePackage)) return null
        if (AppFilterGuard.containsBlockedChatOrMediaSignals(rawText)) return null
        if (CaptureDispatcher.isUnsupportedPlatformPackage(sourcePackage)) return null

        val genericSource = CaptureDispatcher.isGenericSourcePackage(sourcePackage)
        // Si el caller especificó un paquete real de otra plataforma, este agente no debe apropiarse del evento.
        if (!genericSource && !matchesPackage(sourcePackage)) {
            return null
        }

        val parsePkg = if (genericSource && matchesTextBrand(rawText)) {
            defaultSyntheticPackage
        } else {
            sourcePackage
        }

        if (!AppFilterGuard.hasAuthenticDriverOfferBrand(rawText, parsePkg)) return null
        val parsed = TripOfferOcrParser.parse(rawText, parsePkg) ?: return null
        if (HubPlatform.fromString(parsed.platform.name) != platform) return null

        return AgentObservation.OfferObserved(
            platform = platform,
            grossFare = parsed.grossFare,
            distanceKm = parsed.distanceKm.takeIf { it > 0.0 },
            durationMinutes = parsed.durationMinutes.takeIf { it > 0.0 },
            origin = parsed.origin.takeIf { it.isNotBlank() && !it.contains("según app", ignoreCase = true) },
            destination = parsed.destination.takeIf { it.isNotBlank() && !it.contains("según app", ignoreCase = true) },
            captureMethod = captureMethod,
            dynamicBonus = parsed.dynamicBonus,
            passengerRating = parsed.passengerRating,
            passengerTrips = parsed.passengerTrips,
            passengerVerified = parsed.passengerVerified,
            stopsCount = parsed.stopsCount,
            pickupDistKm = parsed.pickupDistKm,
            pickupMins = parsed.pickupMins,
            tripDistKm = parsed.tripDistKm,
            tripMins = parsed.tripMins,
            rawText = parsed.rawExtractedText
        )
    }

    override fun observeAcceptanceClick(
        sourcePackage: String,
        clickedText: String,
        clickedDescription: String,
        offerRef: String?
    ): AgentObservation.AcceptanceConfirmed? {
        if (!matchesPackage(sourcePackage)) return null
        val text = clickedText.lowercase(Locale.ROOT).trim()
        val desc = clickedDescription.lowercase(Locale.ROOT).trim()
        val match = acceptClickMarkers.firstOrNull { marker ->
            text.contains(marker) || desc.contains(marker)
        } ?: return null
        return AgentObservation.AcceptanceConfirmed(
            platform = platform,
            evidence = "click:$match",
            offerRef = offerRef
        )
    }

    override fun observeInProgressScreen(
        sourcePackage: String,
        screenText: String
    ): AgentObservation.AcceptanceConfirmed? {
        if (screenText.isBlank()) return null
        if (AppFilterGuard.containsBlockedChatOrMediaSignals(screenText)) return null
        val canHandle = matchesPackage(sourcePackage) ||
            (CaptureDispatcher.isGenericSourcePackage(sourcePackage) && matchesTextBrand(screenText))
        if (!canHandle) return null

        if (isIncomingOfferOrIdleContext(screenText, sourcePackage)) return null
        if (observeCompletionScreen(sourcePackage, screenText) != null) return null

        val lower = screenText.lowercase(Locale.ROOT)
        val marker = inProgressScreenMarkers.firstOrNull { lower.contains(it) } ?: return null
        return AgentObservation.AcceptanceConfirmed(
            platform = platform,
            evidence = "screen:$marker"
        )
    }

    override fun observeFinishClick(
        sourcePackage: String,
        clickedText: String,
        clickedDescription: String
    ): AgentObservation.TripCompletionObserved? {
        if (!matchesPackage(sourcePackage)) return null
        val text = clickedText.lowercase(Locale.ROOT).trim()
        val desc = clickedDescription.lowercase(Locale.ROOT).trim()
        val match = finishClickMarkers.firstOrNull { marker ->
            text.contains(marker) || desc.contains(marker)
        } ?: return null
        return AgentObservation.TripCompletionObserved(
            platform = platform,
            evidence = "click:$match"
        )
    }

    override fun observeCompletionScreen(
        sourcePackage: String,
        screenText: String
    ): AgentObservation.TripCompletionObserved? {
        if (screenText.isBlank()) return null
        if (AppFilterGuard.containsBlockedChatOrMediaSignals(screenText)) return null
        val canHandle = matchesPackage(sourcePackage) ||
            (CaptureDispatcher.isGenericSourcePackage(sourcePackage) && matchesTextBrand(screenText))
        if (!canHandle) return null

        // Guardia estricta: una oferta entrante o pantalla en espera/resumen histórico NUNCA finaliza un viaje.
        if (isIncomingOfferOrIdleContext(screenText, sourcePackage)) return null
        if (isStillPickingUpOrNavigating(screenText)) return null

        val lower = screenText.lowercase(Locale.ROOT)
        val marker = completionScreenMarkers.firstOrNull { lower.contains(it) } ?: return null
        return AgentObservation.TripCompletionObserved(
            platform = platform,
            evidence = "screen:$marker"
        )
    }

    companion object {
        private val OFFER_AND_IDLE_BLOCKERS = listOf(
            "radar de viajes",
            "radar de viagens",
            "radar de solicitud de viaje",
            "toca para aceptar",
            "toque para aceitar",
            "desliza para aceptar",
            "deslize para aceitar",
            "aceptar viaje",
            "aceptar petición",
            "aceptar peticion",
            "aceptar reserva",
            "aceptar por",
            "me interesa",
            "poné tu precio",
            "pone tu precio",
            "solicitud de viaje",
            "solicitudes de viaje",
            "petición de viaje",
            "peticion de viaje",
            "nueva solicitud",
            "nueva petición",
            "nueva peticion",
            "viaje disponible",
            "viajes disponibles",
            "oferta de viaje",
            "tarifa base dinámica",
            "tarifa base dinamica",
            "rechazo permitido",
            "buscando viajes",
            "buscando corridas",
            "buscando solicitudes",
            "estás en línea",
            "estas en linea",
            "historial de viajes",
            "detalle del servicio",
            "resumen de ganancias",
            "ganancias de hoy",
            "saldo actual",
            "billetera"
        )

        private val STILL_IN_PROGRESS_BLOCKERS = listOf(
            "en camino al punto de recogida",
            "punto de recogida",
            "esperando al pasajero",
            "esperando al cliente",
            "llegué al punto",
            "llegue al punto",
            "desliza para arribar",
            "deslizar para arribar",
            "iniciar viaje",
            "iniciar trayecto"
        )

        internal fun isIncomingOfferOrIdleContext(text: String, sourcePackage: String): Boolean {
            val lower = text.lowercase(Locale.ROOT)
            if (OFFER_AND_IDLE_BLOCKERS.any { lower.contains(it) }) return true
            if (Regex("""\baccept\b""").containsMatchIn(lower) &&
                (lower.contains("km") || lower.contains("min") || lower.contains("$"))
            ) {
                return true
            }
            if ((lower.contains("exclusivo") || lower.contains("uberx") || lower.contains("cabify")) &&
                (lower.contains("aceptar") || lower.contains("km") || lower.contains("min"))
            ) {
                return true
            }
            if (AppFilterGuard.hasAuthenticDriverOfferBrand(text, sourcePackage)) return true
            return false
        }

        private fun isStillPickingUpOrNavigating(text: String): Boolean {
            val lower = text.lowercase(Locale.ROOT)
            return STILL_IN_PROGRESS_BLOCKERS.any { lower.contains(it) }
        }
    }
}

class DiDiAgent : BasePlatformAgent(HubPlatform.DIDI) {
    override val defaultSyntheticPackage: String = "com.didiglobal.driver"

    override val acceptClickMarkers: List<String> = listOf(
        "aceptar", "aceitar", "accept", "aceptar por", "toca para aceptar",
        "desliza para aceptar", "tomar viaje"
    )

    override val inProgressScreenMarkers: List<String> = listOf(
        "en camino al punto de recogida", "en camino a ", "recoger a ", "recoge a ",
        "punto de recogida", "llegué al punto", "llegue al punto", "llegada al origen",
        "desliza para iniciar", "deslizar para iniciar", "desliza para arribar",
        "deslizar para arribar", "pasajero a bordo", "iniciar viaje",
        "viaje en curso", "esperando al pasajero", "contactar al pasajero",
        "recoger al pasajero", "he llegado"
    )

    override val finishClickMarkers: List<String> = listOf(
        "finalizar viaje", "terminar viaje", "completar viaje",
        "finalizar corrida", "concluir corrida", "end trip", "complete trip", "finish trip"
    )

    override val completionScreenMarkers: List<String> = listOf(
        "califica al pasajero", "calificar al pasajero", "califica al usuario",
        "calificar al usuario", "calificar usuario", "califica tu viaje", "calificar viaje",
        "avaliar passageiro", "¿cómo estuvo tu viaje?", "como estuvo tu viaje",
        "viaje finalizado", "viaje completado", "viaje terminado", "corrida finalizada",
        "confirmar cobro", "aceptar cobro", "monto cobrado", "recibiste el pago",
        "marcar como pagado", "cobrar en destino", "total a cobrar", "entregar cambio"
    )

    override fun matchesPackage(packageName: String): Boolean {
        val lower = packageName.lowercase(Locale.ROOT)
        if (CaptureDispatcher.isExcludedAppVariant(lower)) return false
        return lower.contains("didi") || lower.contains("taxis99") || lower.contains("didiglobal")
    }

    override fun matchesTextBrand(rawText: String): Boolean {
        val lower = rawText.lowercase(Locale.ROOT)
        return lower.contains("didi") ||
            lower.contains("didi express") ||
            lower.contains("tarifa base dinámica") ||
            lower.contains("tarifa base dinamica") ||
            lower.contains("tarjeta bancaria verificada") ||
            lower.contains("rechazo permitido") ||
            lower.contains("poné tu precio") ||
            lower.contains("pone tu precio") ||
            lower.contains("centro de viajes") ||
            lower.contains("centro de solicitudes") ||
            lower.contains("99pop") ||
            Regex("""\baccept\b""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
    }
}

class UberAgent : BasePlatformAgent(HubPlatform.UBER) {
    override val defaultSyntheticPackage: String = "com.ubercab.driver"

    override val acceptClickMarkers: List<String> = listOf(
        "aceptar", "aceitar", "accept", "me interesa", "toca para aceptar",
        "toque para aceitar", "desliza para aceptar", "coincidir", "igualar"
    )

    override val inProgressScreenMarkers: List<String> = listOf(
        "en camino al punto de recogida", "en camino a ", "recoger a ", "recoge a ",
        "punto de recogida", "llegué al punto", "llegue al punto", "desliza para iniciar",
        "deslizar para iniciar", "pasajero a bordo", "iniciar viaje", "viaje en curso",
        "hacia el destino", "hacia el pasajero", "esperando al pasajero",
        "contactar pasajero", "contactar al pasajero", "he llegado"
    )

    override val finishClickMarkers: List<String> = listOf(
        "finalizar viaje", "terminar viaje", "completar viaje",
        "end trip", "complete trip", "finish trip"
    )

    override val completionScreenMarkers: List<String> = listOf(
        "califica al usuario", "calificar al usuario", "califica al pasajero",
        "calificar al pasajero", "calificar usuario", "califica a tu pasajero",
        "califica tu viaje", "calificar viaje", "rate your rider", "rate passenger",
        "¿cómo estuvo tu viaje?", "como estuvo tu viaje", "¿cómo te fue con",
        "¿cómo fue el viaje?", "viaje finalizado", "viaje completado", "viaje terminado",
        "trip completed", "confirmar cobro", "monto cobrado", "recibiste el pago",
        "marcar como pagado", "total a cobrar", "entregar cambio"
    )

    override fun matchesPackage(packageName: String): Boolean {
        val lower = packageName.lowercase(Locale.ROOT)
        if (CaptureDispatcher.isExcludedAppVariant(lower)) return false
        return lower.contains("uber")
    }

    override fun matchesTextBrand(rawText: String): Boolean {
        val lower = rawText.lowercase(Locale.ROOT)
        return Regex("""\buber\b""", RegexOption.IGNORE_CASE).containsMatchIn(lower) ||
            lower.contains("uberx") ||
            lower.contains("uber comfort") ||
            lower.contains("uber flash") ||
            lower.contains("uber moto") ||
            lower.contains("uber black") ||
            lower.contains("uber planet") ||
            lower.contains("uber priority") ||
            lower.contains("uber promo") ||
            lower.contains("uber reserve") ||
            lower.contains("uber taxi") ||
            lower.contains("uber green") ||
            lower.contains("radar de viajes") ||
            lower.contains("radar de viagens") ||
            lower.contains("radar de solicitud de viaje") ||
            lower.contains("me interesa") ||
            lower.contains("viaje exclusivo") ||
            lower.contains("solicitud exclusiva") ||
            lower.contains("identidad digital verificada")
    }
}

class CabifyAgent : BasePlatformAgent(HubPlatform.CABIFY) {
    override val defaultSyntheticPackage: String = "com.cabify.driver"

    override val acceptClickMarkers: List<String> = listOf(
        "aceptar", "accept", "aceptar viaje", "aceptar petición",
        "aceptar peticion", "aceptar reserva"
    )

    override val inProgressScreenMarkers: List<String> = listOf(
        "en camino al origen", "en camino al punto de recogida", "punto de recogida",
        "llegada al punto", "llegada al origen", "cliente a bordo", "pasajero a bordo",
        "iniciar trayecto", "servicio en curso", "trayecto en curso",
        "esperando al pasajero", "esperando al cliente", "confirmar recogida",
        "he llegado"
    )

    override val finishClickMarkers: List<String> = listOf(
        "finalizar trayecto", "terminar trayecto", "completar trayecto",
        "finalizar servicio", "terminar servicio", "finalizar viaje",
        "terminar viaje", "completar viaje", "complete trip", "finish trip"
    )

    override val completionScreenMarkers: List<String> = listOf(
        "califica al usuario", "calificar al usuario", "califica al pasajero",
        "calificar al pasajero", "califica al cliente", "califica tu viaje",
        "trayecto finalizado", "servicio finalizado", "viaje finalizado",
        "viaje completado", "carrera finalizada", "confirmar cobro",
        "monto cobrado", "recibiste el pago", "marcar como pagado",
        "total a cobrar", "entregar cambio"
    )

    override fun matchesPackage(packageName: String): Boolean {
        val lower = packageName.lowercase(Locale.ROOT)
        if (CaptureDispatcher.isExcludedAppVariant(lower)) return false
        return lower.contains("cabify")
    }

    override fun matchesTextBrand(rawText: String): Boolean {
        val lower = rawText.lowercase(Locale.ROOT)
        return Regex("""\bcabify\b""", RegexOption.IGNORE_CASE).containsMatchIn(lower) ||
            lower.contains("cabify prioritario") ||
            lower.contains("cabify corporativo") ||
            lower.contains("cabify lite") ||
            lower.contains("cabify executive") ||
            lower.contains("cabify plus") ||
            lower.contains("cabify comfort") ||
            lower.contains("cabify envíos") ||
            lower.contains("cabify envios") ||
            lower.contains("cabify taxi") ||
            lower.contains("easy taxi")
    }
}

object CaptureDispatcher {

    /**
     * Plataformas con agente multiagente real implementado.
     * InDrive y aRemo NO cuentan con detección automatizada activa.
     */
    val SUPPORTED_PLATFORMS: Set<HubPlatform> = setOf(
        HubPlatform.UBER,
        HubPlatform.DIDI,
        HubPlatform.CABIFY
    )

    private val agents: List<PlatformAgent> = listOf(
        DiDiAgent(),
        UberAgent(),
        CabifyAgent()
    )

    // Evita volver a ejecutar los parsers por el mismo frame capturado desde
    // Accessibility/OCR en ráfagas. Una pantalla distinta se procesa de inmediato.
    private val dispatchLock = Any()
    private val lastDispatchByScreen = LinkedHashMap<String, Long>()
    private const val DUPLICATE_SCREEN_INTERVAL_MS = 3_500L

    /** Limpia el throttle entre pruebas; no se expone al flujo de producción. */
    internal fun resetDispatchThrottleForTests() {
        synchronized(dispatchLock) { lastDispatchByScreen.clear() }
    }

    private fun claimDispatch(rawText: String, platform: HubPlatform, now: Long): Boolean =
        synchronized(dispatchLock) {
            // La misma oferta puede llegar desde Accessibility con el paquete nativo
            // y desde OCR con un paquete genérico. La identidad de plataforma evita
            // que esas dos fuentes creen claves distintas para el mismo frame.
            val key = "${platform.name}:${OfferTextNormalizer.stableScreenHash(rawText)}"
            val previous = lastDispatchByScreen[key]
            if (previous != null && now - previous < DUPLICATE_SCREEN_INTERVAL_MS) {
                return@synchronized false
            }
            lastDispatchByScreen[key] = now
            while (lastDispatchByScreen.size > 512) {
                val iterator = lastDispatchByScreen.entries.iterator()
                if (iterator.hasNext()) {
                    iterator.next()
                    iterator.remove()
                } else break
            }
            true
        }

    fun isExcludedAppVariant(packageName: String): Boolean {
        val lower = packageName.lowercase(Locale.ROOT)
        return lower.contains("passenger") ||
            lower.contains("eats") ||
            lower.contains("rider") ||
            lower.contains("cliente")
    }

    fun isUnsupportedPlatformPackage(packageName: String): Boolean {
        val lower = packageName.lowercase(Locale.ROOT)
        return lower.contains("indrive") ||
            lower.contains("indriver") ||
            lower.contains("aremo")
    }

    fun isSupportedDriverPackage(packageName: String): Boolean {
        if (packageName.isBlank() || AppFilterGuard.isBlockedPackage(packageName)) return false
        if (isUnsupportedPlatformPackage(packageName) || isExcludedAppVariant(packageName)) return false
        return agents.any { it.matchesPackage(packageName) }
    }

    fun platformForPackage(packageName: String): HubPlatform? {
        if (packageName.isBlank() || AppFilterGuard.isBlockedPackage(packageName)) return null
        if (isUnsupportedPlatformPackage(packageName) || isExcludedAppVariant(packageName)) return null
        return agents.firstOrNull { it.matchesPackage(packageName) }?.platform
    }

    fun isGenericSourcePackage(packageName: String): Boolean =
        packageName.isBlank() ||
            packageName.equals("screen_capture_ocr", ignoreCase = true) ||
            packageName.equals("test.app", ignoreCase = true)

    @Synchronized
    fun dispatch(
        rawText: String,
        sourcePackage: String,
        captureMethod: CaptureMethod,
        sourceSignalId: String? = null,
        sourceSnapshotId: String? = null,
        sourceTreeComplete: Boolean = false
    ): AgentObservation? {
        if (rawText.isBlank()) return null
        if (AppFilterGuard.isBlockedPackage(sourcePackage)) return null
        if (isUnsupportedPlatformPackage(sourcePackage) || isExcludedAppVariant(sourcePackage)) return null

        val generic = isGenericSourcePackage(sourcePackage)
        val observation = if (!generic) {
            val byPackage = agents.firstOrNull { it.matchesPackage(sourcePackage) }
            val direct = byPackage?.observeText(rawText, sourcePackage, captureMethod)
            if (direct != null) {
                direct
            } else {
                // No perder ofertas si otro agente reconoce inequívocamente su propia marca en texto.
                val brandMatchedOther = agents.firstOrNull { agent ->
                    agent !== byPackage && agent.matchesTextBrand(rawText)
                }
                brandMatchedOther?.observeText(rawText, "", captureMethod)
            }
        } else {
            // Fuente genérica (OCR o sin paquete): priorizar la marca explícita.
            val byBrand = agents.filter { it.matchesTextBrand(rawText) }
            var parsed: AgentObservation? = null
            for (agent in byBrand) {
                parsed = agent.observeText(rawText, sourcePackage, captureMethod)
                if (parsed != null) break
            }
            parsed ?: agents.firstNotNullOfOrNull {
                it.observeText(rawText, sourcePackage, captureMethod)
            }
        }

        // Solo consumir el intervalo cuando se obtuvo una oferta válida. Un frame
        // ilegible o una pantalla ajena no debe bloquear el reintento del mismo texto.
        if (observation is AgentObservation.OfferObserved &&
            !claimDispatch(rawText, observation.platform, System.currentTimeMillis())
        ) {
            return null
        }
        return if (observation is AgentObservation.OfferObserved) {
            observation.copy(
                sourceSignalId = sourceSignalId,
                sourceSnapshotId = sourceSnapshotId,
                sourceTreeComplete = sourceTreeComplete
            )
        } else {
            observation
        }
    }

    fun detectAcceptanceClick(
        sourcePackage: String,
        clickedText: String,
        clickedDescription: String = "",
        offerRef: String? = null
    ): AgentObservation.AcceptanceConfirmed? {
        if (!isSupportedDriverPackage(sourcePackage)) return null
        val agent = agents.firstOrNull { it.matchesPackage(sourcePackage) } ?: return null
        return agent.observeAcceptanceClick(sourcePackage, clickedText, clickedDescription, offerRef)
    }

    private val lastFinishedTimestampByPlatform = java.util.concurrent.ConcurrentHashMap<HubPlatform, Long>()
    private val lastFinishedUptimeByPlatform = java.util.concurrent.ConcurrentHashMap<HubPlatform, Long>()

    private fun currentUptimeMillis(): Long = try {
        android.os.SystemClock.uptimeMillis()
    } catch (_: Throwable) {
        0L
    }

    fun recordTripFinished(
        platform: HubPlatform,
        timestamp: Long = System.currentTimeMillis(),
        uptimeTimestamp: Long = if (timestamp > 0L) currentUptimeMillis() else 0L
    ) {
        lastFinishedTimestampByPlatform[platform] = timestamp
        if (timestamp <= 0L || uptimeTimestamp <= 0L) {
            lastFinishedUptimeByPlatform.remove(platform)
        } else {
            lastFinishedUptimeByPlatform[platform] = uptimeTimestamp
        }
    }

    fun getLastFinishedTimestamp(platform: HubPlatform): Long =
        lastFinishedTimestampByPlatform[platform] ?: 0L

    fun getLastFinishedUptime(platform: HubPlatform): Long =
        lastFinishedUptimeByPlatform[platform] ?: 0L

    fun isSignalSubsequentToFinish(
        platform: HubPlatform,
        signalTimestamp: Long,
        signalUptimeMs: Long? = null
    ): Boolean {
        if (signalTimestamp <= 0L) return false
        val lastFinished = lastFinishedTimestampByPlatform[platform] ?: 0L
        if (signalTimestamp <= lastFinished) return false
        if (signalUptimeMs != null) {
            if (signalUptimeMs <= 0L) return false
            val lastFinishedUptime = lastFinishedUptimeByPlatform[platform] ?: 0L
            if (lastFinishedUptime > 0L && signalUptimeMs <= lastFinishedUptime) {
                return false
            }
        }
        return true
    }

    fun detectInProgressScreen(
        sourcePackage: String,
        screenText: String,
        signalTimestamp: Long = System.currentTimeMillis(),
        signalUptimeMs: Long? = null
    ): AgentObservation.AcceptanceConfirmed? {
        if (signalTimestamp <= 0L) return null
        if (screenText.isBlank() || AppFilterGuard.isBlockedPackage(sourcePackage)) return null
        val agent = if (!isGenericSourcePackage(sourcePackage)) {
            agents.firstOrNull { it.matchesPackage(sourcePackage) }
        } else {
            agents.firstOrNull { it.matchesTextBrand(screenText) }
        } ?: return null

        if (!isSignalSubsequentToFinish(agent.platform, signalTimestamp, signalUptimeMs)) {
            return null // Señal inválida, residual o anterior/igual al cierre previo
        }

        return agent.observeInProgressScreen(sourcePackage, screenText)
    }

    fun detectFinishClick(
        sourcePackage: String,
        clickedText: String,
        clickedDescription: String = ""
    ): AgentObservation.TripCompletionObserved? {
        if (!isSupportedDriverPackage(sourcePackage)) return null
        val agent = agents.firstOrNull { it.matchesPackage(sourcePackage) } ?: return null
        return agent.observeFinishClick(sourcePackage, clickedText, clickedDescription)
    }

    fun detectCompletionScreen(
        sourcePackage: String,
        screenText: String
    ): AgentObservation.TripCompletionObserved? {
        if (screenText.isBlank() || AppFilterGuard.isBlockedPackage(sourcePackage)) return null
        if (!isGenericSourcePackage(sourcePackage)) {
            val agent = agents.firstOrNull { it.matchesPackage(sourcePackage) } ?: return null
            return agent.observeCompletionScreen(sourcePackage, screenText)
        }
        return agents.firstOrNull { it.matchesTextBrand(screenText) }
            ?.observeCompletionScreen(sourcePackage, screenText)
    }
}
