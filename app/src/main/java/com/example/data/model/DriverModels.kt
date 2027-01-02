package com.example.data.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

enum class PlatformType(val displayName: String, val brandColorHex: Long) {
    UBER("Uber", 0xFF000000),
    DIDI("DiDi", 0xFFFF5722),
    CABIFY("Cabify", 0xFF7B1FA2),
    AREMO("aRemo", 0xFF00C853),
    INDRIVE("InDrive", 0xFF00C853),
    OTHER("Otro", 0xFF455A64)
}

enum class ProfitDecision(val label: String, val colorHex: Long) {
    HIGHLY_PROFITABLE("EXCELENTE", 0xFF00C853),
    PROFITABLE("RENTABLE", 0xFF2E7D32),
    MARGINAL("REGULAR", 0xFFF57C00),
    UNPROFITABLE("NO RENTABLE", 0xFFD32F2F),
    BONUS_ELIGIBLE("APTO PARA BONO", 0xFF00C853),
    BONUS_INELIGIBLE("NO APTO PARA BONO", 0xFFD32F2F)
}

@Serializable
@Entity(
    tableName = "trips",
    indices = [
        Index(value = ["timestamp"], name = "index_trips_timestamp"),
        Index(value = ["platform", "timestamp"], name = "index_trips_platform_timestamp")
    ]
)
data class TripRecord(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val platform: String = "UBER",
    val grossFare: Double = 0.0,
    val distanceKm: Double = 0.0,
    val durationMinutes: Double = 0.0,
    val dynamicBonus: Double = 0.0,
    val origin: String = "",
    val destination: String = "",
    val fuelCost: Double = 0.0,
    val maintenanceCost: Double = 0.0,
    val platformCommission: Double = 0.0,
    val taxCost: Double = 0.0,
    val totalCost: Double = 0.0,
    val netProfit: Double = 0.0,
    val profitPerHour: Double = 0.0,
    val profitPerKm: Double = 0.0,
    val profitMarginPercent: Double = 0.0,
    val decision: String = "PROFITABLE",
    val wasAccepted: Boolean = false,
    val rawTextSnippet: String = "",
    val isUnsafeZone: Boolean = false,
    val unsafeZoneName: String = "",
    val passengerRating: Double = 0.0,
    val passengerTrips: Int = -1,
    val passengerVerified: Boolean = false,
    val passengerFilterAlert: String = "",
    val isWayHome: Boolean = false,
    val stopsCount: Int = 0,
    // Desglose Uber: recogida + viaje (persistidos en DB v9)
    val pickupDistKm: Double = 0.0,
    val pickupMins: Double = 0.0,
    val tripDistKm: Double = 0.0,
    val tripMins: Double = 0.0,

    // --- Modelo unificado de viaje (DB v11, preparación del HUB) ---
    // Columnas aditivas: no renombran ni eliminan campos existentes.
    @ColumnInfo(defaultValue = "''")
    val offerId: String = "",
    @ColumnInfo(defaultValue = "''")
    val hubOfferId: String = "",
    @ColumnInfo(defaultValue = "''")
    val offerState: String = "",
    @ColumnInfo(defaultValue = "''")
    val captureMethod: String = "",
    @ColumnInfo(defaultValue = "0.0")
    val acceptedFare: Double = 0.0,
    /** Importe realmente cobrado. `null` = todavía no confirmado (no asumir 0). */
    val actualCollectedFare: Double? = null,
    /** `actualCollectedFare - grossFare`; `null` mientras no haya importe cobrado confirmado. */
    val fareDifference: Double? = null,
    /** Compensación de plataforma efectivamente acreditada; admite pagos parciales. */
    @ColumnInfo(defaultValue = "0.0")
    val platformCompensationReceived: Double = 0.0,
    /** NONE, PENDING, PARTIAL, PAID o NOT_PAID. */
    @ColumnInfo(defaultValue = "'NONE'")
    val platformCompensationStatus: String = "NONE",
    @ColumnInfo(defaultValue = "0")
    val isManual: Boolean = false,
    @ColumnInfo(defaultValue = "''")
    val manualSource: String = "",
    @ColumnInfo(defaultValue = "0")
    val syncedAt: Long = 0L,
    @ColumnInfo(defaultValue = "0")
    val updatedAt: Long = 0L,
    @ColumnInfo(defaultValue = "'FINALIZADA'")
    val state: String = "FINALIZADO",

    // --- Ciclo de vida explícito (DB v14) ---
    // Fechas por hito: aceptar no es asignar; asignar no es finalizar.
    @ColumnInfo(defaultValue = "0")
    val assignedAt: Long = 0L,
    @ColumnInfo(defaultValue = "0")
    val finalizedAt: Long = 0L,
    @ColumnInfo(defaultValue = "0")
    val notAssignedAt: Long = 0L,
    @ColumnInfo(defaultValue = "0")
    val cancelledAt: Long = 0L,
    /** Origen del último cambio de estado: HUD, CENTRO, OCR, MIGRACION, CORRECCION... */
    @ColumnInfo(defaultValue = "''")
    val stateSource: String = "",
    @ColumnInfo(defaultValue = "0")
    val stateUpdatedAt: Long = 0L,
    /** Fila que requiere una decisión del conductor (p. ej. aceptada sin asignación). */
    @ColumnInfo(defaultValue = "0")
    val needsReview: Boolean = false,
    /** Vínculo con la oferta detectada cuando un viaje manual coincide con una existente. */
    @ColumnInfo(defaultValue = "0")
    val matchedTripId: Long = 0L,
    @ColumnInfo(defaultValue = "0")
    val manualMatchConfirmed: Boolean = false,

    // --- Geografía disponible (DB v14) ---
    // 0.0 = sin dato. Nunca se inventan coordenadas para viajes sin GPS.
    @ColumnInfo(defaultValue = "0.0")
    val originLat: Double = 0.0,
    @ColumnInfo(defaultValue = "0.0")
    val originLng: Double = 0.0,
    @ColumnInfo(defaultValue = "0.0")
    val destinationLat: Double = 0.0,
    @ColumnInfo(defaultValue = "0.0")
    val destinationLng: Double = 0.0,
    @ColumnInfo(defaultValue = "0.0")
    val driverLat: Double = 0.0,
    @ColumnInfo(defaultValue = "0.0")
    val driverLng: Double = 0.0,
    @ColumnInfo(defaultValue = "0")
    val routeRecorded: Boolean = false,
    @ColumnInfo(defaultValue = "''")
    val observations: String = ""
)

/**
 * Registro interno de ofertas procesadas. No es una tabla de negocio visible.
 *
 * Separa dos conceptos:
 * - `offerId`: identidad real de la oferta cuando la plataforma la expone. Es única
 *   (índice único) y sirve para idempotencia ante reintentos.
 * - `fingerprint`: huella normalizada de apoyo (plataforma + tarifa + origen/destino).
 *   No es única ni demuestra por sí sola que dos ofertas sean iguales.
 *
 * En esta etapa la tabla solo se escribe; todavía no se usa para descartar ofertas.
 */
@Entity(
    tableName = "processed_offers",
    indices = [
        Index(value = ["offerId"], unique = true, name = "index_processed_offers_offerId"),
        Index(
            value = ["platform", "fingerprint", "detectedAt"],
            name = "index_processed_offers_lookup"
        )
    ]
)
data class ProcessedOfferEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val offerId: String? = null,
    val platform: String = "",
    val fingerprint: String = "",
    val detectedAt: Long = 0L,
    val acceptedAt: Long? = null,
    val tripId: Long? = null,
    val state: String = ""
)

/**
 * Identidad estructural persistente de una señal visible en la app conductora.
 * No depende de tarifa/ruta y permanece activa aunque el HUB cierre la tarjeta.
 */
@Entity(
    tableName = "source_signal_presence",
    primaryKeys = ["platform", "sourceSignalId"],
    indices = [Index(value = ["active"], name = "index_source_signal_presence_active")]
)
data class SourceSignalEntity(
    val platform: String,
    val sourceSignalId: String,
    val offerId: String = "",
    val active: Boolean = true,
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Historial inmutable de cambios de estado de un viaje.
 *
 * Cada transición (normal o corrección) agrega una fila. Nunca se actualiza ni
 * se borra una fila anterior: la trazabilidad es acumulativa.
 */
@Entity(
    tableName = "trip_state_events",
    indices = [
        Index(value = ["tripId", "changedAt"], name = "index_trip_state_events_trip")
    ]
)
data class TripStateEvent(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val tripId: Long = 0,
    val fromState: String = "",
    val toState: String = "",
    val changedAt: Long = System.currentTimeMillis(),
    /** HUD, CENTRO, OCR, MIGRACION, CORRECCION, COBRO, BACKFILL... */
    val source: String = "",
    /** DRIVER o SYSTEM. */
    val actor: String = "SYSTEM",
    /** Confirmación manual del conductor (no detección automática). */
    val isManual: Boolean = false,
    val note: String = ""
)

@Serializable
@Entity(
    tableName = "trip_incidents",
    indices = [
        Index(value = ["tripId"], name = "index_trip_incidents_tripId"),
        Index(value = ["createdAt"], name = "index_trip_incidents_createdAt")
    ]
)
data class TripIncident(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val tripId: Long = 0L,
    val platform: String = "UBER",
    val category: String = "TARIFA", // "TARIFA", "RUTA", "PASAJERO", "SEGURIDAD", "COBRO", "OTRO"
    val title: String = "",
    val description: String = "",
    val photoPathsRaw: String = "",
    val status: String = "ABIERTO", // "ABIERTO", "LISTO_PARA_REPORTAR", "RESUELTO"
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val exportedAt: Long = 0L
) {
    fun photoPaths(): List<String> =
        photoPathsRaw.split('\n').map { it.trim() }.filter { it.isNotBlank() }
}

@Serializable
data class DriverConfig(
    val countryCode: String = "AR", // "AR", "BR", "MX", "CO", "CL", "PE", "US", "UY", "EC", "BO", "PY", "DO", "CR", "PA", "CA"
    val currencyCode: String = "ARS",
    val currencySymbol: String = "$",
    val language: String = "es", // "es", "pt", "en"
    val fuelUnit: String = "L", // "L" or "gal"
    val distanceUnit: String = "km", // "km" or "mi"
    val fuelType: String = "NAFTA", // "NAFTA", "GNC", "ELECTRIC", "MIXED_GNC_NAFTA", "GASOLINA", "ETANOL", "BENCINA", "GASOLINE"
    val fuelPricePerLiter: Double = 1250.0, // Preloaded for Argentina Nafta
    val fuelConsumptionPer100Km: Double = 8.5, // Fuel Liters per 100km or Gallons
    val naftaPricePerLiter: Double = 1250.0,
    val naftaConsumptionPer100Km: Double = 8.5,
    val gncPricePerM3: Double = 790.0,
    val gncConsumptionPer100Km: Double = 10.0,
    val mixedGncPercent: Double = 85.0, // 85% GNC, 15% Nafta
    val electricPricePerKwh: Double = 120.0,
    val electricConsumptionPer100Km: Double = 16.0, // kWh per 100km
    val currentVehicleKm: Double = 120000.0, // Vehicle odometer in Km
    val maintenanceCostPerKm: Double = 45.0, // Tires, oil, wear & tear per km
    val platformCommissionPercent: Double = 0.0, // 0% by default because Uber/DiDi already show driver payout
    val taxPercent: Double = 0.0, // IIBB / monotributo / taxes share (default 0% unless user customizes)
    val targetHourlyRate: Double = 12000.0, // Minimum gross offer / hour
    val targetRatePerKm: Double = 950.0, // Minimum gross offer / km
    val recommendationCriteria: String = "BOTH", // "BOTH", "KM_ONLY", "HOURLY_ONLY"
    val maxTripDistanceKm: Double = 0.0, // 0 = Sin límite de km. Si > 0, viajes que superen este valor se marcan no convenientes (ideal viajes cortos)
    val isGnc: Boolean = false,
    val autoDismissSeconds: Int = 10,
    val compactOverlayMode: Boolean = false, // Modo compacto: reduce el tamaño del cartel flotante un 45% para mayor visibilidad del mapa
    val historyRetentionDays: Int = 0, // 0 = Sin límite / Conservar siempre. 7, 15, 30, 60, 90, 180, 365 días.
    val autoSaveTrips: Boolean = true, // true por defecto: todos los viajes detectados se guardan en el historial para estadísticas y aprendizaje
    val audioAlertEnabled: Boolean = true,
    val vibrationEnabled: Boolean = true,
    // Passenger & Safety Filters (Configurable by user)
    val filterPassengerRatingEnabled: Boolean = true,
    val minPassengerRating: Double = 4.75,
    val filterPassengerTripsEnabled: Boolean = true,
    val minPassengerTrips: Int = 10,
    val filterRestrictedZonesEnabled: Boolean = true,
    val restrictedZones: List<String> = emptyList(), // Blacklisted / dangerous / forbidden zones to avoid
    // Metas Financieras (Financial Goals)
    val financialGoalEnabled: Boolean = true,
    val goalPeriod: String = "DAILY", // "DAILY" or "WEEKLY"
    val dailyIncomeGoal: Double = 50000.0,
    val plannedDailyHours: Int = 7, // Horas netas planificadas; no modifica los mínimos brutos de oferta.
    val weeklyIncomeGoal: Double = 300000.0,
    val dailyTripsGoal: Int = 0,
    val weeklyTripsGoal: Int = 0,
    // Modo Trabajo con Bonos / Misiones por tiempo
    val bonusModeEnabled: Boolean = false,
    val maxBonusDurationMinutes: Int = 10,
    // 1. Auto-Aceptador Inteligente y Botón 1-Tap
    val autoAcceptEnabled: Boolean = false,
    val autoAcceptBonusOnly: Boolean = false,
    val autoAcceptDelaySeconds: Int = 2,
    // 2. Contador y Seguimiento de Misión / Bono en Vivo
    val bonusMissionTargetTrips: Int = 10,
    val bonusMissionReward: Double = 15000.0,
    val bonusCompletedTrips: Int = 0,
    val bonusTiers: List<BonusTier> = listOf(
        BonusTier(tierNumber = 1, extraTrips = 9, reward = 10000.0),
        BonusTier(tierNumber = 2, extraTrips = 3, reward = 4000.0),
        BonusTier(tierNumber = 3, extraTrips = 2, reward = 9000.0)
    ),
    // 3. Filtro Rumbo a Casa / Retorno Preferido
    val wayHomeFilterEnabled: Boolean = false,
    val homeDestinationKeywords: String = "",
    // 4. Modo Nocturno HUD de Alto Contraste para la Ventana Flotante
    val hudNightModeEnabled: Boolean = false,
    // 5. Botón de Seguridad / SOS de Emergencia Rápido
    val sosEmergencyPhone: String = "911",
    // 6. Alerta Sonora Instantánea (Chime / Beep diferenciado)
    val audioChimeEnabled: Boolean = true,
    // 7. Recordatorio Inteligente de Carga de Combustible / GNC
    val fuelReminderEnabled: Boolean = true,
    val fuelReminderIntervalKm: Double = 150.0, // Cada cuántos km recordar cargar
    val fuelReminderKmAccumulated: Double = 0.0, // Km acumulados desde la última carga
    val fuelReminderLastTimestamp: Long = 0L, // Fecha/hora de la última carga
    // 8. Detección y Alerta de Múltiples Paradas
    val alertMultipleStops: Boolean = true,
    val stopWaitPenaltyMinutes: Int = 5, // Minutos estimados de espera extra por parada
    // 9. Modo Burbuja Flotante Arrastrable
    val floatingBubbleMode: Boolean = false, // Si es true, inicia minimizado como burbuja compacta
    // 10. Gestor Multiapp Inteligente (Auto-Desconexión y Reconexión)
    val autoDisconnectOtherApps: Boolean = false, // Desconectar automáticamente otras apps al aceptar viaje
    val autoReconnectOnTripEnd: Boolean = true, // Volver a conectar todas las apps al finalizar viaje
    val isTripInProgress: Boolean = false,
    val activeTripPlatform: String = "",
    val activeTripFare: Double = 0.0,
    val activeTripStartTime: Long = 0L,
    val activeTripDestination: String = "",

    // 11. Widget Flotante de Viaje Activo (Active Trip HUD)
    val showActiveTripPill: Boolean = true,

    // 12. Detección Automática de Fin de Viaje por Pantalla
    val autoDetectTripEnd: Boolean = true,

    // 13. Navegador GPS Preferido (Waze / Google Maps)
    val preferredGpsApp: String = "MAPS", // "MAPS", "WAZE"
    val autoOpenGpsOnAccept: Boolean = false,

    // 14. Auto-Descarte de Ofertas No Rentables o Inseguras
    val autoDismissUnprofitable: Boolean = false,
    val autoDismissUnprofitableSeconds: Int = 3,

    // 17. Modo de cálculo de distancia para Uber (TOTAL incluye recogida; PARCIAL solo el tramo con pasajero)
    val uberDistanceCalculationMode: String = "TOTAL", // "TOTAL" o "PARCIAL"

    // 15. Resumen de Cierre de Caja al Apagar Escáner (Desactivado por defecto: el cierre se hace manual con botón)
    val showShiftSummaryOnStop: Boolean = false,

    // 16. Sistema de Licencia y Suscripción Paga
    val driverId: String = "",
    val driverEmail: String = "",
    val serverLicenseUrl: String = "https://conductorespro.marketai.app", // Base del backend MarketAI; endpoint móvil debajo de /api/v1/mobile.
    val mercadopagoCheckoutUrl: String = "", // URL real configurada por MarketAI; nunca usar un checkout ficticio.
    val lastServerCheckTimestamp: Long = 0L,
    val lastServerSyncMessage: String = "",
    val trialStartDate: Long = 0L,
    val subscriptionExpiryDate: Long = 0L,
    val isPermanentlyUnlocked: Boolean = false,
    // Campos heredados de una modalidad de transferencia anterior. Se conservan
    // únicamente para poder leer backups antiguos; no participan del checkout vigente.
    val paymentAlias: String = "",
    val paymentCbu: String = "",
    val paymentHolderName: String = "Conductores Pro",
    val paymentPriceDescription: String = "$5.000 ARS / mes",
    val supportWhatsappNumber: String = "+5491160155606"
) {
    fun getTrialRemainingDays(): Int {
        if (isPermanentlyUnlocked || subscriptionExpiryDate > System.currentTimeMillis()) return 0
        if (trialStartDate == 0L) return 7
        val elapsed = System.currentTimeMillis() - trialStartDate
        val sevenDays = 7L * 24L * 60L * 60L * 1000L
        val remaining = sevenDays - elapsed
        return if (remaining > 0) {
            (remaining / (24L * 60L * 60L * 1000L)).toInt() + 1
        } else {
            0
        }
    }

    fun isSubscriptionValid(): Boolean {
        if (isPermanentlyUnlocked) return true
        val now = System.currentTimeMillis()
        if (subscriptionExpiryDate > now) return true
        if (trialStartDate == 0L) return true
        val sevenDays = 7L * 24L * 60L * 60L * 1000L
        return now < (trialStartDate + sevenDays)
    }

    fun getSubscriptionStatusLabel(): String {
        val now = System.currentTimeMillis()
        if (isPermanentlyUnlocked) return "LICENCIA PERMANENTE VIP"
        if (subscriptionExpiryDate > now) {
            val remainingDays = ((subscriptionExpiryDate - now) / (24L * 60L * 60L * 1000L)).toInt() + 1
            return "SUSCRIPCIÓN ACTIVA ($remainingDays días restantes)"
        }
        val trialDays = getTrialRemainingDays()
        return if (trialDays > 0) {
            "PRUEBA GRATUITA ($trialDays días restantes)"
        } else {
            "SUSCRIPCIÓN VENCIDA"
        }
    }
    val currentGoalAmount: Double
        get() = if (goalPeriod.equals("WEEKLY", ignoreCase = true)) weeklyIncomeGoal else dailyIncomeGoal

    val totalBonusTargetTrips: Int
        get() = if (bonusTiers.isNotEmpty()) bonusTiers.sumOf { it.extraTrips } else bonusMissionTargetTrips

    val totalBonusTargetReward: Double
        get() = if (bonusTiers.isNotEmpty()) bonusTiers.sumOf { it.reward } else bonusMissionReward

    /**
     * Calculates the actual money earned so far based on completed tiers.
     * For example:
     * Tier 1: 9 trips -> $10,000
     * Tier 2: +3 trips (12 total) -> +$4,000
     * Tier 3: +2 trips (14 total) -> +$9,000
     * If 10 trips are completed, driver unlocked Tier 1 ($10,000 earned).
     */
    fun calculateEarnedBonus(trips: Int = bonusCompletedTrips): Double {
        if (bonusTiers.isEmpty()) {
            return if (trips >= bonusMissionTargetTrips) bonusMissionReward else 0.0
        }
        var accumulatedTrips = 0
        var totalEarned = 0.0
        for (tier in bonusTiers) {
            accumulatedTrips += tier.extraTrips
            if (trips >= accumulatedTrips) {
                totalEarned += tier.reward
            } else {
                break
            }
        }
        return totalEarned
    }

    /**
     * Returns progress for the current incomplete tier or null if all tiers are completed.
     */
    fun getCurrentTierProgress(trips: Int = bonusCompletedTrips): TierProgress {
        if (bonusTiers.isEmpty()) {
            val remaining = (bonusMissionTargetTrips - trips).coerceAtLeast(0)
            return TierProgress(
                currentTierIndex = 1,
                totalTiers = 1,
                tripsInCurrentTier = trips.coerceAtMost(bonusMissionTargetTrips),
                tripsNeededForCurrentTier = bonusMissionTargetTrips,
                tripsRemainingForNextReward = remaining,
                nextTierReward = bonusMissionReward,
                earnedSoFar = if (trips >= bonusMissionTargetTrips) bonusMissionReward else 0.0,
                isCompleted = trips >= bonusMissionTargetTrips
            )
        }
        var accumulatedTrips = 0
        var earnedSoFar = 0.0
        for (i in bonusTiers.indices) {
            val tier = bonusTiers[i]
            val tierStart = accumulatedTrips
            accumulatedTrips += tier.extraTrips
            if (trips < accumulatedTrips) {
                val doneInTier = (trips - tierStart).coerceAtLeast(0)
                val remaining = accumulatedTrips - trips
                return TierProgress(
                    currentTierIndex = i + 1,
                    totalTiers = bonusTiers.size,
                    tripsInCurrentTier = doneInTier,
                    tripsNeededForCurrentTier = tier.extraTrips,
                    tripsRemainingForNextReward = remaining,
                    nextTierReward = tier.reward,
                    earnedSoFar = earnedSoFar,
                    isCompleted = false
                )
            }
            earnedSoFar += tier.reward
        }
        return TierProgress(
            currentTierIndex = bonusTiers.size,
            totalTiers = bonusTiers.size,
            tripsInCurrentTier = bonusTiers.lastOrNull()?.extraTrips ?: 0,
            tripsNeededForCurrentTier = bonusTiers.lastOrNull()?.extraTrips ?: 0,
            tripsRemainingForNextReward = 0,
            nextTierReward = 0.0,
            earnedSoFar = earnedSoFar,
            isCompleted = true
        )
    }
}

@Serializable
data class BonusTier(
    val tierNumber: Int = 1,
    val extraTrips: Int = 5,
    val reward: Double = 5000.0
)

data class TierProgress(
    val currentTierIndex: Int,
    val totalTiers: Int,
    val tripsInCurrentTier: Int,
    val tripsNeededForCurrentTier: Int,
    val tripsRemainingForNextReward: Int,
    val nextTierReward: Double,
    val earnedSoFar: Double,
    val isCompleted: Boolean
)

@Serializable
@Entity(tableName = "maintenance_logs")
data class MaintenanceLog(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val title: String,
    val category: String = "General", // "Aceite y Filtros", "Neumáticos", "Frenos", "GNC", "Distribución", "General"
    val cost: Double = 0.0,
    val odometerKm: Double = 0.0,
    val nextDueKm: Double = 0.0,
    val intervalKm: Double = 10000.0,
    val notes: String = ""
)

@Serializable
@Entity(tableName = "documents")
data class DriverDocument(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val title: String, // "VTV", "Seguro", "Oblea GNC", "Registro / Licencia", "Patente"
    val expiryDateEpoch: Long = System.currentTimeMillis() + (365L * 24 * 3600 * 1000),
    val alertDaysBefore: Int = 15,
    val policyNumber: String = "",
    val cost: Double = 0.0,
    val notes: String = ""
)

@Serializable
@Entity(
    tableName = "daily_shifts",
    indices = [Index(value = ["dateEpochMillis"], name = "index_daily_shifts_dateEpochMillis")]
)
data class DailyShiftSummary(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val dateEpochMillis: Long = System.currentTimeMillis(),
    val dateFormatted: String = "",
    val uberEarnings: Double = 0.0,
    val uberKm: Double = 0.0,
    val uberTrips: Int = 0,
    val didiEarnings: Double = 0.0,
    val didiKm: Double = 0.0,
    val didiTrips: Int = 0,
    val cabifyEarnings: Double = 0.0,
    val cabifyKm: Double = 0.0,
    val cabifyTrips: Int = 0,
    val indriveEarnings: Double = 0.0,
    val indriveKm: Double = 0.0,
    val indriveTrips: Int = 0,
    val otherEarnings: Double = 0.0,
    val otherKm: Double = 0.0,
    val otherTrips: Int = 0,
    val totalEarnings: Double = 0.0,
    val totalKm: Double = 0.0,
    val totalTrips: Int = 0,
    val fuelExpense: Double = 0.0,
    val hoursWorked: Double = 0.0,
    val vehicleTotalKm: Double = 0.0, // Kilómetros totales recorridos por el vehículo en el día según odómetro
    val deadKm: Double = 0.0,          // Kilómetros muertos (rodados en vacío / sin viaje de app)
    val bonusEarnings: Double = 0.0,   // Dinero ganado exclusivamente por misiones / bonos de plataforma (DiDi / Uber / Cabify)
    val notes: String = ""
) {
    val netProfit: Double
        get() = (totalEarnings + bonusEarnings) - fuelExpense

    // Total de ingresos sumando viajes brutos + bonos conseguidos
    val grandTotalEarnings: Double
        get() = totalEarnings + bonusEarnings

    val aremoEarnings: Double
        get() = indriveEarnings

    val aremoKm: Double
        get() = indriveKm

    val aremoTrips: Int
        get() = indriveTrips

    val earningsPerKm: Double
        get() = if (totalKm > 0) totalEarnings / totalKm else 0.0

    val netProfitPerKm: Double
        get() = if (totalKm > 0) netProfit / totalKm else 0.0

    val earningsPerHour: Double
        get() = if (hoursWorked > 0) totalEarnings / hoursWorked else 0.0

    // Kilómetros totales efectivos que rodó el auto
    val effectiveVehicleKm: Double
        get() = when {
            vehicleTotalKm > 0.0 -> vehicleTotalKm
            deadKm > 0.0 -> totalKm + deadKm
            else -> totalKm
        }

    // Kilómetros muertos efectivos (en vacío sin pasajero)
    val effectiveDeadKm: Double
        get() = when {
            deadKm > 0.0 -> deadKm
            vehicleTotalKm > totalKm -> vehicleTotalKm - totalKm
            else -> 0.0
        }

    // Porcentaje de kilómetros muertos sobre el rodaje total del auto
    val deadKmPercentage: Double
        get() = if (effectiveVehicleKm > 0.0) (effectiveDeadKm / effectiveVehicleKm) * 100.0 else 0.0

    // Porcentaje de kilómetros productivos (con pasajero)
    val productiveKmPercentage: Double
        get() = if (effectiveVehicleKm > 0.0) (totalKm / effectiveVehicleKm) * 100.0 else 0.0

    // Rendimiento real por kilómetro total del vehículo ($/km auto)
    val earningsPerVehicleKm: Double
        get() = if (effectiveVehicleKm > 0.0) totalEarnings / effectiveVehicleKm else earningsPerKm

    // Ganancia neta real por kilómetro total del vehículo ($/km auto)
    val netProfitPerVehicleKm: Double
        get() = if (effectiveVehicleKm > 0.0) netProfit / effectiveVehicleKm else netProfitPerKm
}
