package com.example.domain.analytics

import com.example.data.model.TripRecord
import java.util.Calendar
import java.util.Locale

/**
 * Separación obligatoria de importes.
 *
 * - [confirmed]: cobro real confirmado por el conductor.
 * - [estimatedCompleted]: viajes terminados sin cobro confirmado; se usa el
 *   bruto ofrecido como estimación, nunca como dinero real.
 * - [estimatedPending]: viajes aceptados/en curso que todavía no terminaron.
 *
 * Rechazos y pérdidas no aportan importes: si el monto es desconocido, no se
 * inventa dinero.
 */
data class EarningsSplit(
    val confirmed: Double = 0.0,
    val estimatedCompleted: Double = 0.0,
    val estimatedPending: Double = 0.0
) {
    /** Cobrado + estimado de viajes terminados (no incluye viajes en curso). */
    val realized: Double get() = confirmed + estimatedCompleted

    val totalEstimated: Double get() = estimatedCompleted + estimatedPending

    operator fun plus(other: EarningsSplit) = EarningsSplit(
        confirmed = confirmed + other.confirmed,
        estimatedCompleted = estimatedCompleted + other.estimatedCompleted,
        estimatedPending = estimatedPending + other.estimatedPending
    )
}

/** Actividad y economía de una plataforma dentro del período. */
data class PlatformStats(
    val group: PlatformGroup,
    val offers: Int = 0,
    val accepted: Int = 0,
    val rejected: Int = 0,
    val lost: Int = 0,
    val expired: Int = 0,
    val cancelled: Int = 0,
    val notAssigned: Int = 0,
    val inProgress: Int = 0,
    val assignedPending: Int = 0,
    val completed: Int = 0,
    /** Viajes finalizados que proceden de ofertas observadas (excluye manuales). */
    val completedOffers: Int = 0,
    val earnings: EarningsSplit = EarningsSplit(),
    val expenses: Double = 0.0,
    val netProfit: Double = 0.0,
    val completedKm: Double = 0.0,
    val completedMinutes: Double = 0.0
) {
    val acceptanceRate: Double
        get() = if (offers > 0) accepted * 100.0 / offers else 0.0

    val rejectionRate: Double
        get() = if (offers > 0) rejected * 100.0 / offers else 0.0

    val completionRate: Double
        get() = if (accepted > 0) completedOffers * 100.0 / accepted else 0.0

    /** Porcentaje del dinero realizado que está confirmado. */
    val confirmedShare: Double
        get() = if (earnings.realized > 0) earnings.confirmed * 100.0 / earnings.realized else 0.0
}

/** Resumen de un día natural dentro del período. */
data class DayStats(
    val dayStart: Long,
    val offers: Int = 0,
    val completed: Int = 0,
    val rejected: Int = 0,
    val notAssigned: Int = 0,
    val earnings: EarningsSplit = EarningsSplit(),
    val expenses: Double = 0.0,
    val netProfit: Double = 0.0,
    val completedKm: Double = 0.0,
    val completedMinutes: Double = 0.0
)

/**
 * Resultado completo del motor. Todas las tasas se calculan sobre las mismas
 * filas filtradas, así que Viajes, Estadísticas y Mapa pueden mostrar cifras
 * coherentes.
 */
data class StatsSummary(
    val offers: Int = 0,
    val accepted: Int = 0,
    val rejected: Int = 0,
    val lost: Int = 0,
    val expired: Int = 0,
    val cancelled: Int = 0,
    val notAssigned: Int = 0,
    val inProgress: Int = 0,
    val assignedPending: Int = 0,
    val completed: Int = 0,
    /** Finalizados procedentes de ofertas; base de la tasa de finalización. */
    val completedOffers: Int = 0,
    val earnings: EarningsSplit = EarningsSplit(),
    val expenses: Double = 0.0,
    val netProfit: Double = 0.0,
    val completedKm: Double = 0.0,
    val completedMinutes: Double = 0.0,
    /** Diferencias de tarifa pendientes de verificar/acreditar por la plataforma. */
    val platformCompensationExpected: Double = 0.0,
    val platformCompensationReceived: Double = 0.0,
    val platformCompensationPending: Double = 0.0,
    val platforms: List<PlatformStats> = emptyList(),
    val days: List<DayStats> = emptyList()
) {
    val acceptanceRate: Double get() = if (offers > 0) accepted * 100.0 / offers else 0.0
    val rejectionRate: Double get() = if (offers > 0) rejected * 100.0 / offers else 0.0
    val completionRate: Double get() = if (accepted > 0) completedOffers * 100.0 / accepted else 0.0
    val confirmedShare: Double
        get() = if (earnings.realized > 0) earnings.confirmed * 100.0 / earnings.realized else 0.0

    val earningsPerHour: Double
        get() = if (completedMinutes > 0) earnings.realized / (completedMinutes / 60.0) else 0.0

    val earningsPerKm: Double
        get() = if (completedKm > 0) earnings.realized / completedKm else 0.0

    /** Viajes realizados por hora trabajada (solo viajes completados). */
    val tripsPerHour: Double
        get() = if (completedMinutes > 0) completed / (completedMinutes / 60.0) else 0.0
}

/**
 * Motor de estadísticas puro (sin Android ni Room).
 *
 * Recibe los viajes ya filtrados por [TripFilter] y no reinterpreta importes:
 * un rechazo, expiración, cancelación o NO_ASIGNADA nunca suman dinero ni
 * gastos ni km/minutos completados, aunque tengan `grossFare`.
 * Deduplica filas repetidas por `id > 0` o referencia de oferta para impedir
 * doble conteo en viajes encadenados o cierres diarios.
 */
object StatsEngine {

    fun compute(
        trips: List<TripRecord>,
        filter: TripFilter = TripFilter()
    ): StatsSummary = computeFiltered(filterTrips(trips, filter))

    /** Igual que [compute] pero sin volver a filtrar ni ordenar. */
    fun computeFiltered(trips: List<TripRecord>): StatsSummary {
        if (trips.isEmpty()) return StatsSummary()

        val platformAcc = LinkedHashMap<PlatformGroup, PlatformStats>()
        val dayAcc = LinkedHashMap<Long, DayStats>()
        val seenIds = HashSet<Long>()
        val seenOfferRefs = HashSet<String>()

        var offers = 0
        var accepted = 0
        var rejected = 0
        var lost = 0
        var expired = 0
        var cancelled = 0
        var notAssigned = 0
        var inProgress = 0
        var assignedPending = 0
        var completed = 0
        var completedOffers = 0
        var earnings = EarningsSplit()
        var expenses = 0.0
        var netProfit = 0.0
        var completedKm = 0.0
        var completedMinutes = 0.0
        var compensationExpected = 0.0
        var compensationReceived = 0.0
        var compensationPending = 0.0

        for (trip in trips) {
            if (trip.id > 0L) {
                if (!seenIds.add(trip.id)) continue
            } else {
                val ref = trip.hubOfferId.ifBlank { trip.offerId }.trim()
                if (ref.isNotEmpty() && !seenOfferRefs.add(ref)) continue
            }

            val canonical = com.example.hub.model.OfferState.normalizeOrNull(trip.state)
            val group = PlatformGroup.from(trip.platform)
            val isCompleted = trip.countsAsCompletedTrip()
            // Un viaje nacido de una oferta detectada conserva su identidad aunque
            // el conductor lo acepte manualmente desde el HUB (isManual=true describe
            // la acción, no convierte la oferta escaneada en un viaje manual).
            // Los viajes manuales puros no tienen referencias de oferta.
            val isOffer = !trip.isManual ||
                trip.hubOfferId.isNotBlank() ||
                trip.offerId.isNotBlank()
            val isAccepted = isOffer && (trip.wasAccepted || canonical?.countsAsAccepted() == true)
            // Solo ACTIVO/EN_CURSO generan importe pendiente. Una cancelación o
            // NO_ASIGNADA posterior conserva la aceptación histórica, pero no ingresos.
            val isPendingAccepted = isOffer && (
                canonical == com.example.hub.model.OfferState.ACTIVO ||
                    canonical == com.example.hub.model.OfferState.EN_CURSO
                )
            // Rechazo, cierre y vencimiento se consolidan como NO_ASIGNADA.
            val isRejected = false
            val isExpired = false
            val isCancelled = isOffer && canonical == com.example.hub.model.OfferState.CANCELADA
            val isNotAssigned = isOffer && canonical == com.example.hub.model.OfferState.NO_ASIGNADA
            val isInProgress = isOffer && canonical == com.example.hub.model.OfferState.EN_CURSO
            val isAssignedPending = isOffer && canonical == com.example.hub.model.OfferState.ACTIVO
            val isLost = isCancelled || isNotAssigned
            val dayStart = startOfDay(trip.timestamp)

            val tripEarnings = when {
                isCompleted -> {
                    val collected = trip.actualCollectedFare
                    if (collected != null) {
                        EarningsSplit(confirmed = collected.coerceAtLeast(0.0) + trip.platformCompensationReceived.coerceAtLeast(0.0))
                    } else {
                        EarningsSplit(
                            estimatedCompleted = trip.grossFare.coerceAtLeast(0.0)
                        )
                    }
                }
                isPendingAccepted -> EarningsSplit(
                    estimatedPending = trip.grossFare.coerceAtLeast(0.0)
                )
                // Rechazadas, expiradas, canceladas y no asignadas: sin importe, siempre.
                else -> EarningsSplit()
            }
            val tripExpenses = if (isCompleted) trip.totalCost.coerceAtLeast(0.0) else 0.0
            val tripNetProfit = if (isCompleted) {
                val realized = tripEarnings.realized
                realized - tripExpenses
            } else 0.0

            if (isOffer) offers++
            if (isAccepted) accepted++
            if (isRejected) rejected++
            if (isExpired) expired++
            if (isCancelled) cancelled++
            if (isNotAssigned) notAssigned++
            if (isInProgress) inProgress++
            if (isAssignedPending) assignedPending++
            if (isLost) lost++
            if (isCompleted) {
                completed++
                if (isOffer) completedOffers++
                completedKm += trip.distanceKm.coerceAtLeast(0.0)
                completedMinutes += trip.durationMinutes.coerceAtLeast(0.0)
                expenses += tripExpenses
                netProfit += tripNetProfit
            }
            earnings += tripEarnings
            if (isCompleted && trip.actualCollectedFare != null) {
                compensationExpected += (trip.grossFare - trip.actualCollectedFare).coerceAtLeast(0.0)
                val received = trip.platformCompensationReceived.coerceAtLeast(0.0)
                compensationReceived += received
                if (trip.platformCompensationStatus != "NOT_PAID") {
                    compensationPending += ((trip.grossFare - trip.actualCollectedFare) - received).coerceAtLeast(0.0)
                }
            }

            val p = platformAcc[group] ?: PlatformStats(group)
            platformAcc[group] = p.copy(
                offers = p.offers + if (isOffer) 1 else 0,
                accepted = p.accepted + if (isAccepted) 1 else 0,
                rejected = p.rejected + if (isRejected) 1 else 0,
                lost = p.lost + if (isLost) 1 else 0,
                expired = p.expired + if (isExpired) 1 else 0,
                cancelled = p.cancelled + if (isCancelled) 1 else 0,
                notAssigned = p.notAssigned + if (isNotAssigned) 1 else 0,
                inProgress = p.inProgress + if (isInProgress) 1 else 0,
                assignedPending = p.assignedPending + if (isAssignedPending) 1 else 0,
                completed = p.completed + if (isCompleted) 1 else 0,
                completedOffers = p.completedOffers + if (isOffer && isCompleted) 1 else 0,
                earnings = p.earnings + tripEarnings,
                expenses = p.expenses + tripExpenses,
                netProfit = p.netProfit + tripNetProfit,
                completedKm = p.completedKm +
                    if (isCompleted) trip.distanceKm.coerceAtLeast(0.0) else 0.0,
                completedMinutes = p.completedMinutes +
                    if (isCompleted) trip.durationMinutes.coerceAtLeast(0.0) else 0.0
            )

            val d = dayAcc[dayStart] ?: DayStats(dayStart)
            dayAcc[dayStart] = d.copy(
                offers = d.offers + if (isOffer) 1 else 0,
                completed = d.completed + if (isCompleted) 1 else 0,
                rejected = d.rejected + if (isRejected) 1 else 0,
                notAssigned = d.notAssigned + if (isNotAssigned) 1 else 0,
                earnings = d.earnings + tripEarnings,
                expenses = d.expenses + tripExpenses,
                netProfit = d.netProfit + tripNetProfit,
                completedKm = d.completedKm +
                    if (isCompleted) trip.distanceKm.coerceAtLeast(0.0) else 0.0,
                completedMinutes = d.completedMinutes +
                    if (isCompleted) trip.durationMinutes.coerceAtLeast(0.0) else 0.0
            )
        }

        return StatsSummary(
            offers = offers,
            accepted = accepted,
            rejected = rejected,
            lost = lost,
            expired = expired,
            cancelled = cancelled,
            notAssigned = notAssigned,
            inProgress = inProgress,
            assignedPending = assignedPending,
            completed = completed,
            completedOffers = completedOffers,
            earnings = earnings,
            expenses = expenses,
            netProfit = netProfit,
            completedKm = completedKm,
            completedMinutes = completedMinutes,
            platformCompensationExpected = compensationExpected,
            platformCompensationReceived = compensationReceived,
            platformCompensationPending = compensationPending,
            platforms = platformAcc.values.sortedBy { it.group.ordinal },
            days = dayAcc.values.sortedBy { it.dayStart }
        )
    }

    /** Inicio del día local, compartido con la agrupación de la UI. */
    fun startOfDay(epochMillis: Long): Long = Calendar.getInstance().apply {
        timeInMillis = epochMillis
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}
