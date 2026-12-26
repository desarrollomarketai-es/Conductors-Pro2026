package com.example.domain

import com.example.data.model.DriverConfig
import com.example.data.model.ProfitDecision
import com.example.data.model.TripRecord
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

object ProfitCalculator {

    fun calculate(
        grossFare: Double,
        distanceKm: Double,
        durationMinutes: Double,
        dynamicBonus: Double = 0.0,
        config: DriverConfig,
        platform: String = "UBER",
        origin: String = "",
        destination: String = "",
        rawText: String = "",
        passengerRating: Double? = null,
        passengerTrips: Int? = null,
        passengerVerified: Boolean = false,
        stopsCount: Int = 0,
        // Desglose Uber: recogida + viaje
        pickupDistKm: Double = 0.0,
        pickupMins: Double = 0.0,
        tripDistKm: Double = 0.0,
        tripMins: Double = 0.0,
        uberDistanceMode: String = "TOTAL"
    ): TripRecord {
        // Para cálculo de rentabilidad: si modo PARCIAL está activo y hay desglose de tramo con pasajero, usar tripDistKm
        val isPartialApplicable = uberDistanceMode == "PARCIAL" && tripDistKm > 0.0
        val effectiveDist = if (isPartialApplicable) {
            tripDistKm
        } else distanceKm
        val effectiveMins = if (isPartialApplicable && tripMins > 0.0) {
            tripMins
        } else durationMinutes

        val safeKm = max(0.05, effectiveDist)
        val safeMins = max(1.0, effectiveMins)

        // 1. App Commission: 0% because Uber/DiDi/Cabify/aRemo display the net fare offered directly to the driver
        val platformCommission = 0.0

        // 2. Fuel / GNC / Electric cost calculation
        val fuelCost = when (config.fuelType.uppercase()) {
            "GNC" -> {
                val gncUnitsPerKm = config.gncConsumptionPer100Km / 100.0
                safeKm * gncUnitsPerKm * config.gncPricePerM3
            }
            "ELECTRIC", "ELECTRICO" -> {
                val kwhPerKm = config.electricConsumptionPer100Km / 100.0
                safeKm * kwhPerKm * config.electricPricePerKwh
            }
            "MIXED_GNC_NAFTA", "HIBRIDO", "MIXTO" -> {
                val gncRatio = (config.mixedGncPercent / 100.0).coerceIn(0.0, 1.0)
                val naftaRatio = 1.0 - gncRatio
                val gncKm = safeKm * gncRatio
                val naftaKm = safeKm * naftaRatio
                val gncCost = gncKm * (config.gncConsumptionPer100Km / 100.0) * config.gncPricePerM3
                val naftaCost = naftaKm * (config.naftaConsumptionPer100Km / 100.0) * config.naftaPricePerLiter
                gncCost + naftaCost
            }
            else -> { // "NAFTA" / default
                val naftaUnitsPerKm = config.naftaConsumptionPer100Km / 100.0
                safeKm * naftaUnitsPerKm * config.naftaPricePerLiter
            }
        }

        // 3. Maintenance, tires, wear & tear cost
        val maintenanceCost = safeKm * config.maintenanceCostPerKm

        // 4. Taxes / Monotributo / IIBB (if configured by user)
        val taxCost = if (config.taxPercent > 0.0) grossFare * (config.taxPercent / 100.0) else 0.0

        // 5. Total Vehicle Operating Cost
        val totalCost = fuelCost + maintenanceCost + taxCost

        // 6. Net Profit (Real money in driver's pocket)
        val netProfit = grossFare - totalCost

        // 7. Rates offered by the app (what the platform pays) - Used for profitability evaluation
        val additionalWaitMins = if (config.alertMultipleStops && stopsCount > 0) {
            stopsCount * config.stopWaitPenaltyMinutes.toDouble()
        } else 0.0
        val effectiveTripMins = safeMins + additionalWaitMins
        val hours = effectiveTripMins / 60.0
        // Accounting metrics: net result after vehicle costs. These are retained for
        // trip history and end-of-day accounting, not for deciding whether to accept.
        val profitPerHour = if (hours > 0) netProfit / hours else 0.0
        val profitPerKm = if (safeKm > 0) netProfit / safeKm else 0.0

        // Offer metrics: compare the amount actually offered by the platform against
        // the driver's configured minimum gross rate per km/hour. Operating costs
        // are calculated separately and reconciled at end of day.
        val offeredPerHour = if (hours > 0) grossFare / hours else 0.0
        val offeredPerKm = if (safeKm > 0) grossFare / safeKm else 0.0

        // 9. Margin %
        val profitMarginPercent = if (grossFare > 0) (netProfit / grossFare) * 100.0 else 0.0

        // 10. Intelligent Safety, Passenger & Zone Filter Evaluation
        val filterAlerts = mutableListOf<String>()
        var isUnsafe = false
        var unsafeZoneName = ""

        // A) Configurable Zone Filter (only checked if user enabled filterRestrictedZonesEnabled)
        if (config.filterRestrictedZonesEnabled && config.restrictedZones.isNotEmpty()) {
            val combinedText = "$origin $destination $rawText".lowercase()
            for (zone in config.restrictedZones) {
                val zTrim = zone.trim().lowercase()
                if (zTrim.length >= 3 && combinedText.contains(zTrim)) {
                    isUnsafe = true
                    unsafeZoneName = zone.trim()
                    filterAlerts.add("Zona a evitar: $unsafeZoneName")
                    break
                }
            }
        }

        // B) Filtro de calificación: dato ausente = desconocido, nunca aprobado.
        if (config.filterPassengerRatingEnabled) {
            if (passengerRating == null || passengerRating <= 0.0 || passengerRating.isNaN()) {
                filterAlerts.add("No se pudo verificar la calificación del pasajero (mín. ${String.format(Locale.US, "%.2f", config.minPassengerRating)}★)")
            } else if (passengerRating < config.minPassengerRating) {
                filterAlerts.add("Calificación baja: ${String.format(Locale.US, "%.2f", passengerRating)}★ (Mín: ${String.format(Locale.US, "%.2f", config.minPassengerRating)}★)")
            }
        }

        // C) Filtro de cantidad de viajes: una cuenta sin datos tampoco se considera segura.
        if (config.filterPassengerTripsEnabled) {
            if (passengerTrips == null || passengerTrips < 0) {
                filterAlerts.add("No se pudo verificar la cantidad de viajes del pasajero (mín. ${config.minPassengerTrips})")
            } else if (passengerTrips < config.minPassengerTrips) {
                if (passengerTrips == 0) {
                    filterAlerts.add("Cuenta nueva sin viajes (Mín: ${config.minPassengerTrips})")
                } else {
                    filterAlerts.add("Pocos viajes: $passengerTrips (Mín: ${config.minPassengerTrips})")
                }
            }
        }

        // Way Home evaluation (Filtro Rumbo a Casa)
        var isWayHome = false
        if (config.wayHomeFilterEnabled && config.homeDestinationKeywords.isNotBlank() && destination.isNotBlank()) {
            val keywords = config.homeDestinationKeywords.split(",", ";", "\n")
                .map { it.trim().lowercase(Locale.ROOT) }
                .filter { it.isNotBlank() }
            val destNorm = destination.lowercase(Locale.ROOT)
            isWayHome = keywords.any { kw -> destNorm.contains(kw) }
        }

        // Recommendation compares the platform's gross offer rates with the driver's
        // configured gross minimums. Vehicle costs must not affect offer acceptance.
        val kmRatio = if (config.targetRatePerKm > 0) offeredPerKm / config.targetRatePerKm else 1.0
        val hourlyRatio = if (config.targetHourlyRate > 0) offeredPerHour / config.targetHourlyRate else 1.0

        val effectiveScore = when (config.recommendationCriteria.uppercase()) {
            "KM_ONLY" -> kmRatio
            "HOURLY_ONLY" -> hourlyRatio
            else -> {
                // BOTH: Requiere buen balance o el promedio ponderado pero penaliza si alguno es muy bajo
                if (kmRatio < 0.85 || hourlyRatio < 0.85) {
                    kotlin.math.min(kmRatio, hourlyRatio)
                } else {
                    max(kmRatio, hourlyRatio) * 0.7 + (kmRatio + hourlyRatio) * 0.15
                }
            }
        }

        // Si el conductor tiene configurado un límite máximo de distancia (ej. sólo viajes cortos)
        val exceedsMaxDistance = config.maxTripDistanceKm > 0.0 && safeKm > config.maxTripDistanceKm

        val baseDecision = if (config.bonusModeEnabled) {
            val maxMins = if (config.maxBonusDurationMinutes > 0) config.maxBonusDurationMinutes else 15
            if (effectiveTripMins <= maxMins) {
                ProfitDecision.BONUS_ELIGIBLE
            } else {
                ProfitDecision.BONUS_INELIGIBLE
            }
        } else if (config.recommendationCriteria.equals("SHORT_TRIPS", ignoreCase = true)) {
            val maxShortKm = if (config.maxTripDistanceKm > 0.0) config.maxTripDistanceKm else 5.0
            val totalShortKm = if (pickupDistKm > 0.0 && tripDistKm > 0.0) pickupDistKm + tripDistKm else safeKm
            if (grossFare > 0.0 && totalShortKm <= maxShortKm) {
                ProfitDecision.PROFITABLE
            } else {
                ProfitDecision.UNPROFITABLE
            }
        } else if (exceedsMaxDistance) {
            ProfitDecision.UNPROFITABLE
        } else {
            when {
                grossFare <= 0.0 || effectiveScore < 0.6 -> {
                    // If heading towards home and has positive fare, can be upgraded to marginal
                    if (isWayHome && grossFare > 0.0) ProfitDecision.MARGINAL else ProfitDecision.UNPROFITABLE
                }
                effectiveScore < 1.0 -> {
                    if (isWayHome) ProfitDecision.PROFITABLE else ProfitDecision.MARGINAL
                }
                effectiveScore >= 1.25 -> {
                    ProfitDecision.HIGHLY_PROFITABLE
                }
                else -> {
                    ProfitDecision.PROFITABLE
                }
            }
        }

        val finalDecision = when {
            isUnsafe -> "UNSAFE_ZONE"
            filterAlerts.isNotEmpty() -> "REJECT_PASSENGER"
            else -> baseDecision.name
        }

        return TripRecord(
            timestamp = System.currentTimeMillis(),
            platform = platform.uppercase(),
            grossFare = roundTwoDecimals(grossFare),
            distanceKm = roundThreeDecimals(safeKm),
            durationMinutes = roundOneDecimal(safeMins),
            dynamicBonus = roundTwoDecimals(dynamicBonus),
            origin = origin,
            destination = destination,
            fuelCost = roundTwoDecimals(fuelCost),
            maintenanceCost = roundTwoDecimals(maintenanceCost),
            platformCommission = roundTwoDecimals(platformCommission),
            taxCost = roundTwoDecimals(taxCost),
            totalCost = roundTwoDecimals(totalCost),
            netProfit = roundTwoDecimals(netProfit),
            profitPerHour = roundTwoDecimals(profitPerHour),
            profitPerKm = roundTwoDecimals(profitPerKm),
            profitMarginPercent = roundTwoDecimals(profitMarginPercent),
            decision = finalDecision,
            wasAccepted = false,
            rawTextSnippet = rawText.take(200),
            isUnsafeZone = isUnsafe,
            unsafeZoneName = unsafeZoneName,
            passengerRating = passengerRating ?: 0.0,
            passengerTrips = passengerTrips ?: -1,
            passengerVerified = passengerVerified,
            passengerFilterAlert = filterAlerts.joinToString(" • "),
            isWayHome = isWayHome,
            stopsCount = stopsCount,
            pickupDistKm = roundThreeDecimals(pickupDistKm),
            pickupMins = roundOneDecimal(pickupMins),
            tripDistKm = roundThreeDecimals(tripDistKm),
            tripMins = roundOneDecimal(tripMins)
        )
    }

    private fun roundOneDecimal(value: Double): Double {
        return kotlin.math.round(value * 10.0) / 10.0
    }

    private fun roundTwoDecimals(value: Double): Double {
        return (value * 100.0).roundToInt() / 100.0
    }

    private fun roundThreeDecimals(value: Double): Double {
        return kotlin.math.round(value * 1000.0) / 1000.0
    }
}
