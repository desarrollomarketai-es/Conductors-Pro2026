@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package com.example.domain

import com.example.data.model.DailyShiftSummary
import com.example.data.model.DriverConfig
import com.example.data.model.MaintenanceLog
import com.example.data.model.ProcessedOfferEntity
import com.example.data.model.TripIncident
import com.example.data.model.TripRecord
import com.example.data.model.TripRoutePoint
import com.example.data.model.TripStateEvent
import com.example.data.model.WorkSession
import java.security.MessageDigest
import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Formato `.cpbackup` (E1.6, rev. 4 aprobada).
 *
 * - JSON UTF-8 versionado, sin contraseña ni cifrado.
 * - `dataHash` = SHA-256 de la serialización canónica de `data`. Es un checksum
 *   de integridad (detecta archivos dañados o editados por accidente); no es una
 *   firma ni da confidencialidad.
 * - Las categorías incluidas se restauran por reemplazo completo en una
 *   transacción. Los viajes son opcionales y su política se decide en la UI.
 */
object BackupV2 {

    const val FORMAT = "conductorespro-backup"

    /**
     * v3 agregó rutas GPS y sesiones de escaneo.
     * v4 agrega eventos de estado, ofertas procesadas e incidentes con mapeo
     * seguro por índice de viaje. El lector acepta v1/v2/v3 y rechaza futuras.
     */
    const val VERSION = 4
    const val FILE_EXTENSION = "cpbackup"

    const val MAX_FILE_BYTES = 64L * 1024L * 1024L
    const val MAX_TRIPS = 100_000
    const val MAX_SHIFTS = 10_000
    const val MAX_MAINTENANCE = 10_000
    const val MAX_ROUTE_POINTS = 200_000
    const val MAX_WORK_SESSIONS = 50_000
    const val MAX_STATE_EVENTS = 500_000
    const val MAX_PROCESSED_OFFERS = 200_000
    const val MAX_INCIDENTS = 20_000

    private const val HASH_ALGORITHM = "SHA-256"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = true
    }

    /** Campos de `DriverConfig` que nunca deben viajar en el archivo. */
    private val excludedConfigKeys = setOf(
        "driverId",
        "driverEmail",
        "trialStartDate",
        "subscriptionExpiryDate",
        "isPermanentlyUnlocked",
        "lastServerCheckTimestamp",
        "lastServerSyncMessage",
        "mercadopagoCheckoutUrl",
        "paymentAlias",
        "paymentCbu",
        "paymentHolderName",
        "paymentPriceDescription",
        "supportWhatsappNumber",
        "serverLicenseUrl",
        "isTripInProgress",
        "activeTripPlatform",
        "activeTripFare",
        "activeTripStartTime",
        "activeTripDestination"
    )

    private val includedConfigKeys: Set<String> =
        DriverConfig.serializer().descriptor.elementNames.toSet() - excludedConfigKeys

    private val requiredSettingKeys = setOf(
        "countryCode",
        "currencyCode",
        "currencySymbol",
        "language",
        "fuelPricePerLiter"
    )

    private val requiredTripKeys = setOf("timestamp", "platform", "grossFare")
    private val requiredShiftKeys = setOf("dateEpochMillis")
    private val requiredMaintenanceKeys = setOf("timestamp", "title")
    private val requiredRoutePointKeys = setOf("tripIndex", "lat", "lng", "recordedAt")
    private val requiredWorkSessionKeys = setOf("startAt")
    private val requiredStateEventKeys = setOf("tripIndex", "toState", "changedAt")
    private val requiredProcessedOfferKeys = setOf("platform", "detectedAt", "state")
    private val requiredIncidentKeys = setOf("platform", "category", "createdAt")

    // ---------------------------------------------------------------------
    // Exportación
    // ---------------------------------------------------------------------

    fun build(
        config: DriverConfig,
        trips: List<TripRecord>,
        dailyShifts: List<DailyShiftSummary>,
        maintenanceLogs: List<MaintenanceLog>,
        includesTrips: Boolean,
        appVersionName: String,
        appVersionCode: Int,
        routePoints: List<TripRoutePoint> = emptyList(),
        workSessions: List<WorkSession> = emptyList(),
        tripStateEvents: List<TripStateEvent> = emptyList(),
        processedOffers: List<ProcessedOfferEntity> = emptyList(),
        tripIncidents: List<TripIncident> = emptyList(),
        createdAt: String = Instant.now().toString()
    ): String {
        require(dailyShifts.size <= MAX_SHIFTS) { "Demasiados turnos para una copia de seguridad" }
        require(maintenanceLogs.size <= MAX_MAINTENANCE) {
            "Demasiados registros de mantenimiento para una copia de seguridad"
        }
        require(workSessions.size <= MAX_WORK_SESSIONS) {
            "Demasiadas sesiones para una copia de seguridad"
        }

        val settings = settingsJsonObject(config)

        // Deduplicación exacta de viajes: mismos campos de negocio, sin id ni snippet.
        // El índice exportado se guarda para poder remapear rutas, eventos, ofertas e incidentes.
        val routeIndexByTripId = mutableMapOf<Long, Int>()
        val tripObjects = mutableListOf<JsonObject>()
        if (includesTrips) {
            // La clave canónica debe conservar el índice ORIGINAL del primer
            // viaje equivalente. Usar tripObjects.lastIndex para un duplicado
            // no consecutivo podía asociar sus puntos GPS al viaje intermedio.
            val canonicalIndexByKey = mutableMapOf<String, Int>()
            for (trip in trips) {
                val obj = tripJsonObject(trip)
                val key = canonicalString(obj)
                val canonicalIndex = canonicalIndexByKey[key] ?: run {
                    val newIndex = tripObjects.size
                    tripObjects += obj
                    canonicalIndexByKey[key] = newIndex
                    newIndex
                }
                // Incluso un duplicado exacto apunta al viaje exportado canónico:
                // sus puntos GPS/eventos/incidentes se agrupan con ese mismo viaje.
                routeIndexByTripId[trip.id] = canonicalIndex
            }
        }
        require(tripObjects.size <= MAX_TRIPS) { "Demasiados viajes para una copia de seguridad" }

        val routeObjects = if (includesTrips) {
            routePoints.mapNotNull { point ->
                val tripIndex = routeIndexByTripId[point.tripId] ?: return@mapNotNull null
                json.encodeToJsonElement(
                    BackupRoutePoint.serializer(),
                    BackupRoutePoint(
                        tripIndex = tripIndex,
                        lat = point.lat,
                        lng = point.lng,
                        recordedAt = point.recordedAt,
                        accuracyMeters = point.accuracyMeters,
                        source = point.source
                    )
                ).jsonObject
            }
        } else {
            emptyList()
        }
        require(routeObjects.size <= MAX_ROUTE_POINTS) {
            "Demasiados puntos de ruta para una copia de seguridad"
        }

        val stateEventObjects = if (includesTrips) {
            tripStateEvents.mapNotNull { event ->
                val tripIndex = routeIndexByTripId[event.tripId] ?: return@mapNotNull null
                json.encodeToJsonElement(
                    BackupTripStateEvent.serializer(),
                    BackupTripStateEvent(
                        tripIndex = tripIndex,
                        fromState = event.fromState,
                        toState = event.toState,
                        changedAt = event.changedAt,
                        source = event.source,
                        actor = event.actor,
                        isManual = event.isManual,
                        note = event.note
                    )
                ).jsonObject
            }
        } else {
            emptyList()
        }
        require(stateEventObjects.size <= MAX_STATE_EVENTS) {
            "Demasiados eventos de estado para una copia de seguridad"
        }

        val processedOfferObjects = if (includesTrips) {
            val seenOfferIds = mutableSetOf<String>()
            val exported = mutableListOf<JsonObject>()
            // Recorremos desde el más reciente para conservar el último registro si hubiera offerId repetido.
            for (offer in processedOffers.asReversed()) {
                val linkedTripId = offer.tripId
                val tripIndex = if (linkedTripId != null && linkedTripId > 0L) {
                    routeIndexByTripId[linkedTripId] ?: continue
                } else {
                    null
                }
                val normalizedOfferId = offer.offerId?.trim()?.takeIf { it.isNotEmpty() }
                if (normalizedOfferId != null && !seenOfferIds.add(normalizedOfferId)) {
                    continue
                }
                exported += json.encodeToJsonElement(
                    BackupProcessedOffer.serializer(),
                    BackupProcessedOffer(
                        tripIndex = tripIndex,
                        offerId = normalizedOfferId,
                        platform = offer.platform,
                        fingerprint = offer.fingerprint,
                        detectedAt = offer.detectedAt,
                        acceptedAt = offer.acceptedAt,
                        state = offer.state
                    )
                ).jsonObject
            }
            exported.asReversed()
        } else {
            emptyList()
        }
        require(processedOfferObjects.size <= MAX_PROCESSED_OFFERS) {
            "Demasiadas ofertas procesadas para una copia de seguridad"
        }

        val incidentObjects = tripIncidents.mapNotNull { incident ->
            val mappedTripIndex = when {
                incident.tripId <= 0L -> null
                includesTrips -> routeIndexByTripId[incident.tripId]
                else -> return@mapNotNull null
            }
            json.encodeToJsonElement(
                BackupTripIncident.serializer(),
                BackupTripIncident(
                    tripIndex = mappedTripIndex,
                    platform = incident.platform,
                    category = incident.category,
                    title = incident.title,
                    description = incident.description,
                    photoPathsRaw = incident.photoPathsRaw,
                    status = incident.status,
                    createdAt = incident.createdAt,
                    updatedAt = incident.updatedAt,
                    exportedAt = incident.exportedAt
                )
            ).jsonObject
        }
        require(incidentObjects.size <= MAX_INCIDENTS) {
            "Demasiados incidentes para una copia de seguridad"
        }

        val sessionObjects = workSessions.map { session ->
            json.encodeToJsonElement(
                BackupWorkSession.serializer(),
                BackupWorkSession(
                    startAt = session.startAt,
                    endAt = session.endAt,
                    platform = session.platform,
                    source = session.source,
                    autoClosed = session.autoClosed
                )
            ).jsonObject
        }

        val shiftObjects = dailyShifts.map { shiftJsonObject(it) }
        val maintenanceObjects = maintenanceLogs.map { maintenanceJsonObject(it) }

        val data = buildJsonObject {
            put("settings", settings)
            put("dailyShifts", JsonArray(shiftObjects))
            put("maintenanceLogs", JsonArray(maintenanceObjects))
            put("trips", JsonArray(tripObjects))
            put("routePoints", JsonArray(routeObjects))
            put("workSessions", JsonArray(sessionObjects))
            put("tripStateEvents", JsonArray(stateEventObjects))
            put("processedOffers", JsonArray(processedOfferObjects))
            put("tripIncidents", JsonArray(incidentObjects))
        }

        val counts = buildJsonObject {
            put("trips", tripObjects.size)
            put("dailyShifts", shiftObjects.size)
            put("maintenanceLogs", maintenanceObjects.size)
            put("routePoints", routeObjects.size)
            put("workSessions", sessionObjects.size)
            put("tripStateEvents", stateEventObjects.size)
            put("processedOffers", processedOfferObjects.size)
            put("tripIncidents", incidentObjects.size)
        }

        val root = buildJsonObject {
            put("format", FORMAT)
            put("version", VERSION)
            put("createdAt", createdAt)
            put("appVersionName", appVersionName)
            put("appVersionCode", appVersionCode)
            put("includesTrips", includesTrips)
            put("counts", counts)
            put("integrity", buildJsonObject {
                put("algorithm", HASH_ALGORITHM)
                put("dataHash", sha256Hex(canonicalString(data)))
            })
            put("data", data)
        }

        return json.encodeToString(JsonElement.serializer(), root)
    }

    // ---------------------------------------------------------------------
    // Validación / importación
    // ---------------------------------------------------------------------

    fun parse(raw: String): BackupParseResult {
        if (raw.toByteArray(Charsets.UTF_8).size > MAX_FILE_BYTES) {
            return BackupParseResult.Failure(BackupErrorCode.TOO_LARGE)
        }

        val root = try {
            json.parseToJsonElement(raw) as? JsonObject
                ?: return BackupParseResult.Failure(BackupErrorCode.INVALID_JSON)
        } catch (_: Exception) {
            return BackupParseResult.Failure(BackupErrorCode.INVALID_JSON)
        }

        // Compatibilidad con el exportador v1 (JSON plano sin `format`).
        if (root["format"] == null) {
            val hasLegacyArrays = root["trips"] is JsonArray || root["dailyShifts"] is JsonArray
            val hasLegacySignature = root.keys.any {
                it == "exportDate" || it == "totalTrips" || it == "totalShifts"
            }
            return if (hasLegacyArrays && hasLegacySignature) {
                parseLegacy(root)
            } else {
                BackupParseResult.Failure(BackupErrorCode.WRONG_FORMAT)
            }
        }

        return parseV2(root)
    }

    private fun parseV2(root: JsonObject): BackupParseResult {
        if (root["format"]?.jsonPrimitive?.contentOrNull != FORMAT) {
            return BackupParseResult.Failure(BackupErrorCode.WRONG_FORMAT)
        }

        val version = root["version"]?.jsonPrimitive?.intOrNull
            ?: return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        if (version > VERSION) {
            return BackupParseResult.Failure(BackupErrorCode.UNSUPPORTED_VERSION)
        }
        if (version < 1) {
            return BackupParseResult.Failure(BackupErrorCode.UNSUPPORTED_VERSION)
        }

        val includesTrips = root["includesTrips"]?.jsonPrimitive?.booleanOrNull
            ?: return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)

        val counts = root["counts"] as? JsonObject
            ?: return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        val countTrips = counts["trips"]?.jsonPrimitive?.intOrNull
            ?: return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        val countShifts = counts["dailyShifts"]?.jsonPrimitive?.intOrNull
            ?: return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        val countMaintenance = counts["maintenanceLogs"]?.jsonPrimitive?.intOrNull
            ?: return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        // Los backups v1/v2/v3 no traen todos estos contadores ni arrays.
        val countRoutePoints = counts["routePoints"]?.jsonPrimitive?.intOrNull ?: 0
        val countWorkSessions = counts["workSessions"]?.jsonPrimitive?.intOrNull ?: 0
        val countStateEvents = counts["tripStateEvents"]?.jsonPrimitive?.intOrNull ?: 0
        val countProcessedOffers = counts["processedOffers"]?.jsonPrimitive?.intOrNull ?: 0
        val countIncidents = counts["tripIncidents"]?.jsonPrimitive?.intOrNull ?: 0
        if (countTrips < 0 || countShifts < 0 || countMaintenance < 0 ||
            countRoutePoints < 0 || countWorkSessions < 0 ||
            countStateEvents < 0 || countProcessedOffers < 0 || countIncidents < 0
        ) {
            return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        }

        val integrity = root["integrity"] as? JsonObject
            ?: return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        if (!integrity["algorithm"]?.jsonPrimitive?.contentOrNull.equals(HASH_ALGORITHM, ignoreCase = true)) {
            return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        }
        val expectedHash = integrity["dataHash"]?.jsonPrimitive?.contentOrNull
            ?: return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)

        val data = root["data"] as? JsonObject
            ?: return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        val settings = data["settings"] as? JsonObject
            ?: return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        val shiftArray = data["dailyShifts"] as? JsonArray
            ?: return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        val maintenanceArray = data["maintenanceLogs"] as? JsonArray
            ?: return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        val tripArray = data["trips"] as? JsonArray
            ?: return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        val routePointArray = data["routePoints"] as? JsonArray ?: JsonArray(emptyList())
        val workSessionArray = data["workSessions"] as? JsonArray ?: JsonArray(emptyList())
        val hasStateEventsSection = data["tripStateEvents"] is JsonArray
        val hasProcessedOffersSection = data["processedOffers"] is JsonArray
        val hasIncidentsSection = data["tripIncidents"] is JsonArray
        val stateEventArray = data["tripStateEvents"] as? JsonArray ?: JsonArray(emptyList())
        val processedOfferArray = data["processedOffers"] as? JsonArray ?: JsonArray(emptyList())
        val incidentArray = data["tripIncidents"] as? JsonArray ?: JsonArray(emptyList())

        if (!secureEquals(expectedHash.lowercase(), sha256Hex(canonicalString(data)))) {
            return BackupParseResult.Failure(BackupErrorCode.INTEGRITY)
        }

        if (!includesTrips && (
                tripArray.isNotEmpty() ||
                    routePointArray.isNotEmpty() ||
                    stateEventArray.isNotEmpty() ||
                    processedOfferArray.isNotEmpty()
                )
        ) {
            return BackupParseResult.Failure(BackupErrorCode.TRIPS_FLAG_MISMATCH)
        }
        if (tripArray.size != countTrips ||
            shiftArray.size != countShifts ||
            maintenanceArray.size != countMaintenance ||
            routePointArray.size != countRoutePoints ||
            workSessionArray.size != countWorkSessions ||
            stateEventArray.size != countStateEvents ||
            processedOfferArray.size != countProcessedOffers ||
            incidentArray.size != countIncidents
        ) {
            return BackupParseResult.Failure(BackupErrorCode.COUNT_MISMATCH)
        }
        if (tripArray.size > MAX_TRIPS ||
            shiftArray.size > MAX_SHIFTS ||
            maintenanceArray.size > MAX_MAINTENANCE ||
            routePointArray.size > MAX_ROUTE_POINTS ||
            workSessionArray.size > MAX_WORK_SESSIONS ||
            stateEventArray.size > MAX_STATE_EVENTS ||
            processedOfferArray.size > MAX_PROCESSED_OFFERS ||
            incidentArray.size > MAX_INCIDENTS
        ) {
            return BackupParseResult.Failure(BackupErrorCode.TOO_LARGE)
        }

        if (!settings.keys.containsAll(requiredSettingKeys)) {
            return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        }
        if (!tripArray.all { it is JsonObject && it.keys.containsAll(requiredTripKeys) }) {
            return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        }
        if (!shiftArray.all { it is JsonObject && it.keys.containsAll(requiredShiftKeys) }) {
            return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        }
        if (!maintenanceArray.all { it is JsonObject && it.keys.containsAll(requiredMaintenanceKeys) }) {
            return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        }
        if (!routePointArray.all { it is JsonObject && it.keys.containsAll(requiredRoutePointKeys) }) {
            return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        }
        if (!workSessionArray.all { it is JsonObject && it.keys.containsAll(requiredWorkSessionKeys) }) {
            return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        }
        if (!stateEventArray.all { it is JsonObject && it.keys.containsAll(requiredStateEventKeys) }) {
            return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        }
        if (!processedOfferArray.all { it is JsonObject && it.keys.containsAll(requiredProcessedOfferKeys) }) {
            return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        }
        if (!incidentArray.all { it is JsonObject && it.keys.containsAll(requiredIncidentKeys) }) {
            return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        }

        val config = try {
            val allowedSettings = JsonObject(settings.filterKeys { it in includedConfigKeys })
            json.decodeFromJsonElement(DriverConfig.serializer(), allowedSettings)
        } catch (_: Exception) {
            return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        }

        val trips = try {
            tripArray.mapNotNull { element ->
                element as? JsonObject ?: return@mapNotNull null
                json.decodeFromJsonElement(TripRecord.serializer(), element)
                    .copy(id = 0, rawTextSnippet = "")
            }
        } catch (_: Exception) {
            return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        }
        val shifts = try {
            shiftArray.mapNotNull { element ->
                element as? JsonObject ?: return@mapNotNull null
                json.decodeFromJsonElement(DailyShiftSummary.serializer(), element).copy(id = 0)
            }
        } catch (_: Exception) {
            return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        }
        val maintenance = try {
            maintenanceArray.mapNotNull { element ->
                element as? JsonObject ?: return@mapNotNull null
                json.decodeFromJsonElement(MaintenanceLog.serializer(), element).copy(id = 0)
            }
        } catch (_: Exception) {
            return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        }
        val routePoints = try {
            routePointArray.mapNotNull { element ->
                element as? JsonObject ?: return@mapNotNull null
                json.decodeFromJsonElement(BackupRoutePoint.serializer(), element)
            }
        } catch (_: Exception) {
            return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        }
        if (routePoints.any { it.tripIndex !in trips.indices }) {
            return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        }
        val workSessions = try {
            workSessionArray.mapNotNull { element ->
                element as? JsonObject ?: return@mapNotNull null
                json.decodeFromJsonElement(BackupWorkSession.serializer(), element)
            }
        } catch (_: Exception) {
            return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        }
        val stateEvents = try {
            stateEventArray.mapNotNull { element ->
                element as? JsonObject ?: return@mapNotNull null
                json.decodeFromJsonElement(BackupTripStateEvent.serializer(), element)
            }
        } catch (_: Exception) {
            return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        }
        if (stateEvents.any { it.tripIndex !in trips.indices }) {
            return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        }
        val processedOffers = try {
            processedOfferArray.mapNotNull { element ->
                element as? JsonObject ?: return@mapNotNull null
                val decoded = json.decodeFromJsonElement(BackupProcessedOffer.serializer(), element)
                decoded.copy(offerId = decoded.offerId?.trim()?.takeIf { it.isNotEmpty() })
            }
        } catch (_: Exception) {
            return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        }
        if (processedOffers.any { it.tripIndex != null && it.tripIndex !in trips.indices }) {
            return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        }
        if (!includesTrips && processedOffers.any { it.tripIndex != null }) {
            return BackupParseResult.Failure(BackupErrorCode.TRIPS_FLAG_MISMATCH)
        }
        val seenOfferIds = mutableSetOf<String>()
        for (offer in processedOffers) {
            val id = offer.offerId ?: continue
            if (!seenOfferIds.add(id)) {
                return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
            }
        }
        val tripIncidents = try {
            incidentArray.mapNotNull { element ->
                element as? JsonObject ?: return@mapNotNull null
                json.decodeFromJsonElement(BackupTripIncident.serializer(), element)
            }
        } catch (_: Exception) {
            return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        }
        if (tripIncidents.any { it.tripIndex != null && it.tripIndex !in trips.indices }) {
            return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        }
        if (!includesTrips && tripIncidents.any { it.tripIndex != null }) {
            return BackupParseResult.Failure(BackupErrorCode.TRIPS_FLAG_MISMATCH)
        }

        val preview = BackupPreview(
            createdAt = root["createdAt"]?.jsonPrimitive?.contentOrNull ?: "",
            appVersionName = root["appVersionName"]?.jsonPrimitive?.contentOrNull ?: "",
            appVersionCode = root["appVersionCode"]?.jsonPrimitive?.intOrNull ?: 0,
            includesTrips = includesTrips,
            includesSettings = true,
            tripCount = trips.size,
            shiftCount = shifts.size,
            maintenanceCount = maintenance.size,
            routePointCount = routePoints.size,
            workSessionCount = workSessions.size,
            stateEventCount = stateEvents.size,
            processedOfferCount = processedOffers.size,
            incidentCount = tripIncidents.size
        )

        return BackupParseResult.Success(
            ParsedBackup(
                config = config,
                trips = trips,
                dailyShifts = shifts,
                maintenanceLogs = maintenance,
                includesTrips = includesTrips,
                preview = preview,
                routePoints = routePoints,
                workSessions = workSessions,
                stateEvents = stateEvents,
                processedOffers = processedOffers,
                tripIncidents = tripIncidents,
                includesStateEvents = hasStateEventsSection,
                includesProcessedOffers = hasProcessedOffersSection,
                includesIncidents = hasIncidentsSection
            )
        )
    }

    @Serializable
    private data class LegacyBackup(
        val version: String = "",
        val exportDate: String = "",
        val timestamp: Long = 0L,
        val totalTrips: Int = 0,
        val totalShifts: Int = 0,
        val trips: List<TripRecord> = emptyList(),
        val dailyShifts: List<DailyShiftSummary> = emptyList(),
        val config: DriverConfig? = null
    )

    private fun parseLegacy(root: JsonObject): BackupParseResult {
        val legacy = try {
            json.decodeFromJsonElement(LegacyBackup.serializer(), root)
        } catch (_: Exception) {
            return BackupParseResult.Failure(BackupErrorCode.INVALID_DATA)
        }

        if (legacy.trips.size > MAX_TRIPS ||
            legacy.dailyShifts.size > MAX_SHIFTS
        ) {
            return BackupParseResult.Failure(BackupErrorCode.TOO_LARGE)
        }

        val trips = legacy.trips.map { it.copy(id = 0, rawTextSnippet = "") }
        val shifts = legacy.dailyShifts.map { it.copy(id = 0) }
        val createdAt = legacy.exportDate.ifBlank {
            if (legacy.timestamp > 0L) Instant.ofEpochMilli(legacy.timestamp).toString() else ""
        }

        val preview = BackupPreview(
            createdAt = createdAt,
            appVersionName = legacy.version,
            appVersionCode = 0,
            includesTrips = true,
            includesSettings = legacy.config != null,
            tripCount = trips.size,
            shiftCount = shifts.size,
            maintenanceCount = 0
        )

        return BackupParseResult.Success(
            ParsedBackup(
                config = legacy.config,
                trips = trips,
                dailyShifts = shifts,
                maintenanceLogs = emptyList(),
                includesTrips = true,
                preview = preview
            )
        )
    }

    // ---------------------------------------------------------------------
    // Configuración: allowlist y merge seguro
    // ---------------------------------------------------------------------

    fun includedSettingsEqual(first: DriverConfig, second: DriverConfig): Boolean =
        settingsJsonObject(first) == settingsJsonObject(second)

    /**
     * Traduce la elección del conductor a la operación de viajes:
     * - lista con viajes = reemplazar
     * - `null` = conservar
     * - lista vacía = borrar
     *
     * "Recuperar estado anterior" siempre reemplaza (restaura el estado completo).
     */
    fun tripsForRestore(backup: ParsedBackup, choice: TripRestoreChoice): List<TripRecord>? {
        val effectiveChoice = if (backup.preview.isPreRestore) {
            TripRestoreChoice.REPLACE
        } else {
            choice
        }
        return when {
            backup.includesTrips && effectiveChoice == TripRestoreChoice.REPLACE -> backup.trips
            backup.includesTrips -> null
            effectiveChoice == TripRestoreChoice.DELETE -> emptyList()
            else -> null
        }
    }

    // ---------------------------------------------------------------------
    // Utilidades internas
    // ---------------------------------------------------------------------

    private fun settingsJsonObject(config: DriverConfig): JsonObject {
        val all = json.encodeToJsonElement(DriverConfig.serializer(), config).jsonObject
        return JsonObject(all.filterKeys { it in includedConfigKeys })
    }

    private fun tripJsonObject(trip: TripRecord): JsonObject {
        val all = json.encodeToJsonElement(TripRecord.serializer(), trip).jsonObject
        return JsonObject(all.filterKeys { it != "id" && it != "rawTextSnippet" })
    }

    private fun shiftJsonObject(shift: DailyShiftSummary): JsonObject {
        val all = json.encodeToJsonElement(DailyShiftSummary.serializer(), shift).jsonObject
        return JsonObject(all.filterKeys { it != "id" })
    }

    private fun maintenanceJsonObject(log: MaintenanceLog): JsonObject {
        val all = json.encodeToJsonElement(MaintenanceLog.serializer(), log).jsonObject
        return JsonObject(all.filterKeys { it != "id" })
    }

    private fun canonicalize(element: JsonElement): JsonElement = when (element) {
        is JsonObject -> JsonObject(
            element.entries
                .sortedBy { it.key }
                .associate { it.key to canonicalize(it.value) }
        )
        is JsonArray -> JsonArray(element.map { canonicalize(it) })
        else -> element
    }

    private fun canonicalString(element: JsonElement): String =
        json.encodeToString(JsonElement.serializer(), canonicalize(element))

    private fun sha256Hex(value: String): String {
        val digest = MessageDigest.getInstance(HASH_ALGORITHM).digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }

    /**
     * Recalcula `dataHash` para un bloque `data` ya construido. Es `internal`
     * para que las pruebas puedan simular archivos v1/v2 legítimos sin
     * duplicar la canonicalización.
     */
    internal fun computeDataHash(data: JsonElement): String = sha256Hex(canonicalString(data))

    private fun secureEquals(first: String, second: String): Boolean {
        if (first.length != second.length) return false
        var diff = 0
        for (index in first.indices) {
            diff = diff or (first[index].code xor second[index].code)
        }
        return diff == 0
    }
}

/**
 * Aplica solo los campos portables del backup. Licencia, suscripción, pagos,
 * URLs de servidor y estado transitorio se conservan siempre del teléfono.
 */
fun DriverConfig.applyingBackup(backup: DriverConfig): DriverConfig = backup.copy(
    driverId = this.driverId,
    driverEmail = this.driverEmail,
    serverLicenseUrl = this.serverLicenseUrl,
    mercadopagoCheckoutUrl = this.mercadopagoCheckoutUrl,
    lastServerCheckTimestamp = this.lastServerCheckTimestamp,
    lastServerSyncMessage = this.lastServerSyncMessage,
    trialStartDate = this.trialStartDate,
    subscriptionExpiryDate = this.subscriptionExpiryDate,
    isPermanentlyUnlocked = this.isPermanentlyUnlocked,
    paymentAlias = this.paymentAlias,
    paymentCbu = this.paymentCbu,
    paymentHolderName = this.paymentHolderName,
    paymentPriceDescription = this.paymentPriceDescription,
    supportWhatsappNumber = this.supportWhatsappNumber,
    isTripInProgress = this.isTripInProgress,
    activeTripPlatform = this.activeTripPlatform,
    activeTripFare = this.activeTripFare,
    activeTripStartTime = this.activeTripStartTime,
    activeTripDestination = this.activeTripDestination
)

/**
 * Punto GPS dentro de un backup v3. `tripIndex` es la posición del viaje en la
 * lista exportada (sin ids locales), lo que permite remapearlo al restaurar.
 */
@Serializable
data class BackupRoutePoint(
    val tripIndex: Int,
    val lat: Double,
    val lng: Double,
    val recordedAt: Long,
    val accuracyMeters: Double = 0.0,
    val source: String = ""
)

/** Sesión de escaneo dentro de un backup v3/v4. */
@Serializable
data class BackupWorkSession(
    val startAt: Long,
    val endAt: Long = 0L,
    val platform: String = "",
    val source: String = "",
    val autoClosed: Boolean = false
)

/** Evento de cambio de estado dentro de un backup v4, vinculado por índice de viaje. */
@Serializable
data class BackupTripStateEvent(
    val tripIndex: Int,
    val fromState: String = "",
    val toState: String = "",
    val changedAt: Long,
    val source: String = "",
    val actor: String = "SYSTEM",
    val isManual: Boolean = false,
    val note: String = ""
)

/** Oferta procesada dentro de un backup v4, vinculada por índice de viaje cuando aplica. */
@Serializable
data class BackupProcessedOffer(
    val tripIndex: Int? = null,
    val offerId: String? = null,
    val platform: String = "",
    val fingerprint: String = "",
    val detectedAt: Long = 0L,
    val acceptedAt: Long? = null,
    val state: String = ""
)

/** Incidente dentro de un backup v4 (`tripIndex == null` representa un incidente general). */
@Serializable
data class BackupTripIncident(
    val tripIndex: Int? = null,
    val platform: String = "UBER",
    val category: String = "TARIFA",
    val title: String = "",
    val description: String = "",
    val photoPathsRaw: String = "",
    val status: String = "ABIERTO",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val exportedAt: Long = 0L
)

enum class BackupErrorCode {
    TOO_LARGE,
    UNREADABLE,
    INVALID_JSON,
    WRONG_FORMAT,
    UNSUPPORTED_VERSION,
    INTEGRITY,
    COUNT_MISMATCH,
    TRIPS_FLAG_MISMATCH,
    INVALID_DATA,
    NOT_FOUND
}

data class BackupPreview(
    val createdAt: String,
    val appVersionName: String,
    val appVersionCode: Int,
    val includesTrips: Boolean,
    val includesSettings: Boolean,
    val tripCount: Int,
    val shiftCount: Int,
    val maintenanceCount: Int,
    val isPreRestore: Boolean = false,
    val currentTripCount: Int = 0,
    val currentShiftCount: Int = 0,
    val currentMaintenanceCount: Int = 0,
    val routePointCount: Int = 0,
    val workSessionCount: Int = 0,
    val stateEventCount: Int = 0,
    val processedOfferCount: Int = 0,
    val incidentCount: Int = 0,
    val currentIncidentCount: Int = 0
)

data class ParsedBackup(
    val config: DriverConfig?,
    val trips: List<TripRecord>,
    val dailyShifts: List<DailyShiftSummary>,
    val maintenanceLogs: List<MaintenanceLog>,
    val includesTrips: Boolean,
    val preview: BackupPreview,
    val routePoints: List<BackupRoutePoint> = emptyList(),
    val workSessions: List<BackupWorkSession> = emptyList(),
    val stateEvents: List<BackupTripStateEvent> = emptyList(),
    val processedOffers: List<BackupProcessedOffer> = emptyList(),
    val tripIncidents: List<BackupTripIncident> = emptyList(),
    val includesStateEvents: Boolean = false,
    val includesProcessedOffers: Boolean = false,
    val includesIncidents: Boolean = false
)

sealed class BackupParseResult {
    data class Success(val backup: ParsedBackup) : BackupParseResult()
    data class Failure(val code: BackupErrorCode) : BackupParseResult()
}

sealed class BackupLoadResult {
    data class Preview(val preview: BackupPreview) : BackupLoadResult()
    data class Failure(val code: BackupErrorCode) : BackupLoadResult()
}

enum class TripRestoreChoice {
    /** Reemplaza el historial actual por el del backup. */
    REPLACE,

    /** Conserva el historial actual y no importa los viajes del backup. */
    KEEP,

    /** Borra el historial actual (solo si el backup no incluye viajes). */
    DELETE
}

enum class BackupRestoreErrorCode {
    NOTHING_PENDING,
    PRE_RESTORE_FAILED,
    RESTORE_FAILED,
    ACTIVE_TRIPS_PRESENT,
    CONFIG_APPLY_FAILED
}

sealed class BackupRestoreResult {
    data class Success(
        val tripCount: Int,
        val shiftCount: Int,
        val maintenanceCount: Int,
        val keptTrips: Boolean,
        val preRestorePath: String?,
        val routePointCount: Int = 0,
        val workSessionCount: Int = 0,
        val stateEventCount: Int = 0,
        val processedOfferCount: Int = 0,
        val incidentCount: Int = 0
    ) : BackupRestoreResult()

    data class Failure(
        val code: BackupRestoreErrorCode,
        val preRestorePath: String? = null
    ) : BackupRestoreResult()
}
