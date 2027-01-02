package com.example.hub

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.model.TripRecord
import com.example.data.repository.TripRepository
import com.example.domain.analytics.StatsEngine
import com.example.hub.detector.AgentObservation
import com.example.hub.detector.CaptureDispatcher
import com.example.hub.engine.HubEngine
import com.example.hub.engine.TripLifecycle
import com.example.hub.model.AssignmentPhase
import com.example.hub.model.CaptureMethod
import com.example.hub.model.HubPlatform
import com.example.hub.model.OfferState
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale
import java.util.Random

/**
 * Prueba integral determinista de 500 operaciones intercaladas entre Uber, DiDi y Cabify.
 *
 * Verifica:
 * - Demanda baja (1–100), media (101–250) y alta (251–500).
 * - Deduplicación real (incluidos duplicados exactos y externalOfferId).
 * - Actualización de oferta (`OfferUpdated`) sin duplicar viajes.
 * - Rechazos bloqueados tras rechazar y persistentes tras reinicio simulado.
 * - Viajes encadenados: aceptar B no finaliza ni reemplaza A.
 * - Distinción semántica entre ACCEPTED_IN_HUB, EXTERNALLY_ASSIGNED e IN_PROGRESS.
 * - 6 casos explícitos de NO_ASIGNADA con grossFare > 0 en Room e ingreso = 0.0 en StatsEngine.
 * - Trazabilidad individual de las 500 operaciones y verificación determinista en Room.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MasterStressSimulationTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repo: TripRepository
    private lateinit var hubEngine: HubEngine

    enum class SimAction {
        COMPLETE, REJECT, EXPIRE, NOT_ASSIGNED, CANCEL
    }

    data class OpTrace(
        val index: Int,
        val stage: String,
        val platform: HubPlatform,
        val externalId: String,
        val offerId: String,
        val action: SimAction,
        val expectedState: OfferState,
        val collectedFare: Double?,
        val expectedGrossFare: Double
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = AppDatabase.getDatabase(context)
        repo = TripRepository.getInstance(db)
        hubEngine = HubEngine.getInstance(context)
        runBlocking {
            db.tripDao().clearAllTrips()
            hubEngine.refreshAfterHistoryChange()
            awaitCondition { repo.getAllTripsList().isEmpty() }
        }
        CaptureDispatcher.recordTripFinished(HubPlatform.UBER, 0L)
        CaptureDispatcher.recordTripFinished(HubPlatform.DIDI, 0L)
        CaptureDispatcher.recordTripFinished(HubPlatform.CABIFY, 0L)
    }

    @After
    fun tearDown() {
        com.example.domain.UnifiedFloatingHubController.dismissAll(context)
    }

    private suspend fun awaitCondition(label: String = "condición", timeoutMs: Long = 10_000L, predicate: suspend () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return
            delay(20L)
        }
        assertTrue("Condición determinista ($label) no alcanzada en ${timeoutMs}ms", predicate())
    }

    @Test
    fun testMasterStressSimulation500TraceableOperations() = runBlocking {
        val rng = Random(20261221L)
        val platforms = listOf(HubPlatform.UBER, HubPlatform.DIDI, HubPlatform.CABIFY)
        val methods = listOf(CaptureMethod.ACCESSIBILITY, CaptureMethod.OCR, CaptureMethod.NOTIFICATION)
        val traces = mutableListOf<OpTrace>()
        val notAssignedIndices = setOf(260, 300, 340, 380, 420, 460)
        val cancelIndices = setOf(120, 220, 320, 400, 480)
        var duplicateSuppressedCount = 0
        var updatedOfferCount = 0
        var restartRecoveryVerified = false
        var chainedIsolationVerified = false

        val baseTime = System.currentTimeMillis() - 30_000L
        var expectedConfirmedRevenue = 0.0

        for (i in 1..500) {
            val platform = platforms[(i - 1) % platforms.size]
            val stage = when {
                i <= 100 -> "BAJA"
                i <= 250 -> "MEDIA"
                else -> "ALTA"
            }
            val method = methods[i % methods.size]
            val fare = kotlin.math.round((3000.0 + rng.nextDouble() * 7000.0) * 100.0) / 100.0
            val distKm = kotlin.math.round((2.5 + rng.nextDouble() * 11.5) * 10.0) / 10.0
            val mins = (8 + rng.nextInt(28)).toDouble()
            val extId = "sim-${platform.name.lowercase(Locale.ROOT)}-$i"

            val action = when {
                i in notAssignedIndices -> SimAction.NOT_ASSIGNED
                i in cancelIndices -> SimAction.CANCEL
                i % 5 == 0 -> SimAction.REJECT
                i % 23 == 0 -> SimAction.EXPIRE
                else -> SimAction.COMPLETE
            }

            val obs = AgentObservation.OfferObserved(
                platform = platform,
                timestamp = baseTime + i * 1_000L,
                grossFare = fare,
                distanceKm = distKm,
                durationMinutes = mins,
                origin = if (i % 4 == 0) "San Miguel" else "Av. Presidente Perón $i, San Miguel, Buenos Aires",
                destination = when (i % 3) {
                    0 -> null
                    1 -> "Palermo"
                    else -> "Av. Santa Fe $i, CABA, Buenos Aires"
                },

                captureMethod = method,
                externalOfferId = extId,
                rawText = "${platform.displayName} $fare $distKm km ${mins.toInt()} min | escenario-direcciones=${i % 12}",

                sourceSignalId = "sim-source:${platform.name}:$extId",
                sourceSnapshotId = "sim-snapshot:${platform.name}:$i",
                sourceTreeComplete = true
            )

            val shown = hubEngine.processObservation(obs)
            assertNotNull("Operación #$i ($platform) debe ingresar al HUB", shown)
            val offer = shown!!

            // Prueba de deduplicación real por externalOfferId en 20 operaciones
            if (i % 20 == 0) {
                val dup = hubEngine.processObservation(obs.copy(timestamp = obs.timestamp + 50L))
                assertNull("Duplicado de operación #$i debe suprimirse", dup)
                duplicateSuppressedCount++
            }

            // Prueba de OfferUpdated que refresca metadatos sin cambiar la identidad canónica (tarifa/ruta).
            var effectiveFare = fare
            if (i % 50 == 1 && action == SimAction.COMPLETE) {
                effectiveFare = fare
                val updated = hubEngine.processObservation(
                    AgentObservation.OfferUpdated(
                        platform = platform,
                        offerRef = offer.id,
                        externalOfferId = extId,
                        grossFare = effectiveFare,
                        rawText = "${platform.displayName} actualizada (metadatos) $effectiveFare"
                    )
                )
                assertNotNull("OfferUpdated debe actualizar oferta pendiente #$i", updated)
                assertEquals(effectiveFare, updated!!.grossFare, 0.01)
                updatedOfferCount++
            }

            val expectedState: OfferState
            var collectedFare: Double? = null

            when (action) {
                SimAction.COMPLETE -> {
                    val accepted = hubEngine.acceptOffer(offerId = offer.id)
                    assertNotNull("Accept #$i debe crear HubTrip", accepted)
                    awaitCondition {
                        val row = db.tripDao().getTripByHubOfferId(offer.id)
                        row != null && OfferState.normalize(row.state, OfferState.DETECTADA) == OfferState.ACTIVO
                    }
                    val rowAfterAccept = db.tripDao().getTripByHubOfferId(offer.id)!!
                    assertEquals(
                        "Aceptar en HUB debe distinguirse como ACCEPTED_IN_HUB antes de confirmación externa",
                        AssignmentPhase.ACCEPTED_IN_HUB,
                        TripLifecycle.resolveAssignmentPhase(rowAfterAccept)
                    )

                    // Asignación externa confirmada
                    hubEngine.processObservation(
                        AgentObservation.TripAssigned(
                            platform = platform,
                            offerRef = offer.id,
                            tripId = rowAfterAccept.id,
                            evidence = "native_assign_$i"
                        )
                    )
                    awaitCondition {
                        val row = db.tripDao().getTripById(rowAfterAccept.id)
                        row != null && TripLifecycle.resolveAssignmentPhase(row) == AssignmentPhase.EXTERNALLY_ASSIGNED
                    }

                    // Paso a EN_CURSO verificando aislamiento de viaje encadenado en i == 1
                    hubEngine.startTripFromHub(rowAfterAccept)
                    awaitCondition {
                        val row = db.tripDao().getTripById(rowAfterAccept.id)
                        row != null && OfferState.normalize(row.state, OfferState.ACTIVO) == OfferState.EN_CURSO
                    }

                    // Verificar una vez que aceptar una oferta B mientras A está EN_CURSO no finaliza A
                    if (!chainedIsolationVerified && i == 1) {
                        val otherPlatform = HubPlatform.DIDI
                        val chainedObs = AgentObservation.OfferObserved(
                            platform = otherPlatform,
                            timestamp = obs.timestamp + 200L,
                            grossFare = 6400.0,
                            distanceKm = 5.0,
                            durationMinutes = 14.0,
                            origin = "Chained Origin",
                            destination = "Chained Dest",
                            captureMethod = CaptureMethod.ACCESSIBILITY,
                            externalOfferId = "chained-check-probe",
                            sourceSignalId = "sim-source:DIDI:chained-check-probe",
                            sourceSnapshotId = "sim-snapshot:DIDI:chained-check-probe",
                            sourceTreeComplete = true
                        )
                        val probeOffer = hubEngine.processObservation(chainedObs)
                        assertNotNull(probeOffer)
                        assertTrue(hubEngine.rejectOffer(probeOffer!!.id))
                        val rowA = db.tripDao().getTripById(rowAfterAccept.id)!!
                        assertEquals(OfferState.EN_CURSO.name, rowA.state)
                        chainedIsolationVerified = true
                    }

                    collectedFare = kotlin.math.round((effectiveFare * (if (i % 7 == 0) 0.80 else 1.04)) * 100.0) / 100.0
                    expectedConfirmedRevenue += collectedFare
                    hubEngine.finalizeTripFromHub(
                        trip = rowAfterAccept,
                        collectedFare = collectedFare,
                        note = "Finalizado sim #$i"
                    )
                    expectedState = OfferState.FINALIZADO
                }
                SimAction.REJECT -> {
                    assertTrue("Reject #$i debe tener éxito", hubEngine.rejectOffer(offer.id))
                    // Reingreso inmediato tras rechazo debe quedar bloqueado
                    val blocked = hubEngine.processObservation(obs.copy(timestamp = obs.timestamp + 300L))
                    assertNull("Oferta rechazada #$i no debe reabrirse", blocked)
                    expectedState = OfferState.NO_ASIGNADA
                }
                SimAction.EXPIRE -> {
                    awaitCondition { db.tripDao().getTripByHubOfferId(offer.id) != null }
                    val row = db.tripDao().getTripByHubOfferId(offer.id)!!
                    hubEngine.expireOfferFromHub(row)
                    expectedState = OfferState.NO_ASIGNADA
                }
                SimAction.CANCEL -> {
                    val accepted = hubEngine.acceptOffer(offerId = offer.id)
                    assertNotNull(accepted)
                    awaitCondition {
                        val row = db.tripDao().getTripByHubOfferId(offer.id)
                        row != null && OfferState.normalize(row.state, OfferState.DETECTADA) == OfferState.ACTIVO
                    }
                    val row = db.tripDao().getTripByHubOfferId(offer.id)!!
                    hubEngine.cancelTripFromHub(row, "Cancelado sim #$i")
                    expectedState = OfferState.CANCELADA
                }
                SimAction.NOT_ASSIGNED -> {
                    val accepted = hubEngine.acceptOffer(offerId = offer.id)
                    assertNotNull(accepted)
                    awaitCondition {
                        val row = db.tripDao().getTripByHubOfferId(offer.id)
                        row != null && OfferState.normalize(row.state, OfferState.DETECTADA) == OfferState.ACTIVO
                    }
                    val row = db.tripDao().getTripByHubOfferId(offer.id)!!
                    hubEngine.notAssignedTripFromHub(row, "No asignado sim #$i")
                    expectedState = OfferState.NO_ASIGNADA
                }
            }

            awaitCondition("op #$i ($action) -> ${expectedState.name}, actual=${db.tripDao().getTripByHubOfferId(offer.id)?.state}") {
                val row = db.tripDao().getTripByHubOfferId(offer.id)
                row != null && OfferState.normalize(row.state, OfferState.DETECTADA) == expectedState
            }

            // Simulación de reinicio y recuperación de semilla tras rechazo #25
            if (!restartRecoveryVerified && action == SimAction.REJECT && i >= 25) {
                hubEngine.deduplicator.clear()
                val seedNow = System.currentTimeMillis()
                val hubDb = com.example.hub.data.HubDatabase.getInstance(context)
                hubEngine.deduplicator.seed(hubDb.getRecentOfferSeeds(seedNow - 86_400_000L, 1_000), now = seedNow)
                val reenteredAfterRestart = hubEngine.processObservation(obs.copy(timestamp = obs.timestamp + 400L))
                assertNull("Oferta rechazada #$i debe seguir bloqueada tras reinicio", reenteredAfterRestart)
                restartRecoveryVerified = true
            }

            traces.add(
                OpTrace(
                    index = i,
                    stage = stage,
                    platform = platform,
                    externalId = extId,
                    offerId = offer.id,
                    action = action,
                    expectedState = expectedState,
                    collectedFare = collectedFare,
                    expectedGrossFare = effectiveFare
                )
            )
        }

        // Esperar persistencia final y verificar todos los registros en Room (excluyendo la sonda de rechazo chained-check-probe)
        val allRows = repo.getAllTripsList().filterNot {
            it.origin == "Chained Origin" && it.destination == "Chained Dest"
        }
        assertEquals("Exactamente 500 operaciones deben estar persistidas en Room", 500, allRows.size)
        assertEquals("Deben existir exactamente 500 trazas", 500, traces.size)
        assertEquals(
            "Los tres agentes operativos deben participar en la simulación",
            setOf(HubPlatform.UBER, HubPlatform.DIDI, HubPlatform.CABIFY),
            traces.map { it.platform }.toSet()
        )
        assertEquals(
            "La carga debe repartirse entre los tres agentes sin excluir ninguno",
            listOf(166, 167, 167),
            traces.groupingBy { it.platform }.eachCount().values.sorted()
        )
        assertEquals(25, duplicateSuppressedCount)
        assertTrue("Debe haberse validado OfferUpdated", updatedOfferCount > 0)
        assertTrue("Debe haberse validado recuperación tras reinicio", restartRecoveryVerified)
        assertTrue("Debe haberse validado aislamiento de viajes encadenados", chainedIsolationVerified)

        val expectedByState = traces.groupingBy { it.expectedState }.eachCount()
        val actualByState = allRows.groupingBy { OfferState.normalize(it.state, OfferState.DETECTADA) }.eachCount()

        val completedRows = allRows.filter { OfferState.normalize(it.state, OfferState.DETECTADA) == OfferState.FINALIZADO }
        val cancelledRows = allRows.filter { OfferState.normalize(it.state, OfferState.DETECTADA) == OfferState.CANCELADA }
        val notAssignedRows = allRows.filter { OfferState.normalize(it.state, OfferState.DETECTADA) == OfferState.NO_ASIGNADA }

        assertEquals(expectedByState[OfferState.FINALIZADO] ?: 0, completedRows.size)
        assertEquals(expectedByState[OfferState.CANCELADA] ?: 0, cancelledRows.size)
        assertEquals(expectedByState[OfferState.NO_ASIGNADA] ?: 0, notAssignedRows.size)
        assertEquals(500, completedRows.size + cancelledRows.size + notAssignedRows.size)
        assertEquals(expectedByState, actualByState)

        // Validar que NO_ASIGNADA conserva grossFare > 0 en Room pero aporta 0.0 en StatsEngine
        assertTrue("Las 4 filas NO_ASIGNADA deben conservar grossFare > 0 para auditoría", notAssignedRows.all { it.grossFare > 0.0 })
        val notAssignedStats = StatsEngine.compute(notAssignedRows)
        assertEquals(0, notAssignedStats.completed)
        assertEquals(notAssignedRows.size, notAssignedStats.notAssigned)
        assertEquals(0.0, notAssignedStats.earnings.confirmed, 0.0)
        assertEquals(0.0, notAssignedStats.earnings.estimatedCompleted, 0.0)
        assertEquals(0.0, notAssignedStats.earnings.estimatedPending, 0.0)
        assertEquals(0.0, notAssignedStats.earnings.realized, 0.0)

        // Validar totales globales y por plataforma en StatsEngine (incluyendo protección anti-duplicados)
        val fullStats = StatsEngine.compute(allRows)
        assertEquals(500, fullStats.offers)
        assertEquals(completedRows.size, fullStats.completed)
        assertEquals(0, fullStats.rejected)
        assertEquals(0, fullStats.expired)
        assertEquals(cancelledRows.size, fullStats.cancelled)
        assertEquals(notAssignedRows.size, fullStats.notAssigned)
        assertEquals(expectedConfirmedRevenue, fullStats.earnings.confirmed, 0.05)
        assertEquals(500, fullStats.platforms.sumOf { it.offers })
        assertEquals(fullStats.earnings.confirmed, fullStats.platforms.sumOf { it.earnings.confirmed }, 0.05)

        // Si se pasa la lista duplicada a StatsEngine, los totales NO deben duplicarse
        val dedupStats = StatsEngine.compute(allRows + allRows)
        assertEquals(fullStats.offers, dedupStats.offers)
        assertEquals(fullStats.completed, dedupStats.completed)
        assertEquals(fullStats.earnings.confirmed, dedupStats.earnings.confirmed, 0.001)

        println("=== TRAZABILIDAD Y RESULTADOS REALES — 500 OPERACIONES ===")
        println("Operaciones persistidas: ${allRows.size}")
        println("Finalizados: ${completedRows.size}")
        println("Cancelados: ${cancelledRows.size}")
        println("Aceptados NO_ASIGNADA: ${notAssignedRows.size} (ingreso en StatsEngine = ${notAssignedStats.earnings.realized})")
        println("Duplicados suprimidos: $duplicateSuppressedCount | OfferUpdated: $updatedOfferCount")
        println("Ingresos confirmados (solo FINALIZADO): ${String.format(Locale.US, "%.2f", fullStats.earnings.confirmed)}")
        fullStats.platforms.forEach { p ->
            println("  Plataforma ${p.group.name}: ofertas=${p.offers}, finalizados=${p.completed}, cancelados=${p.cancelled}, no_asignada=${p.notAssigned}, cobrado=${String.format(Locale.US, "%.2f", p.earnings.confirmed)}")
        }
        traces.groupBy { it.stage }.forEach { (stage, ops) ->
            val counts = ops.groupingBy { it.expectedState }.eachCount()
            println("  Demanda $stage (${ops.size} ops): $counts")
        }
        val discountedRows = completedRows.filter { (it.fareDifference ?: 0.0) < 0.0 }
        assertTrue("Debe haber viajes con pago inferior al bruto", discountedRows.isNotEmpty())
        assertTrue("La compensación no se acredita automáticamente", discountedRows.all {
            it.platformCompensationStatus == "PENDING" && it.platformCompensationReceived == 0.0
        })
        val incompleteOrigins = allRows.count { it.origin == "San Miguel" }
        val incompleteDestinations = allRows.count { it.destination == null || it.destination == "Palermo" }
        assertTrue("Debe cubrir orígenes resumidos", incompleteOrigins > 0)
        assertTrue("Debe cubrir destinos ocultos o solo barrio", incompleteDestinations > 0)
        println("Viajes con compensación pendiente: ${discountedRows.size}")
        println("Orígenes resumidos: $incompleteOrigins | destinos incompletos: $incompleteDestinations")
        println("Trazas individuales NO_ASIGNADA:")
        traces.filter { it.expectedState == OfferState.NO_ASIGNADA }.forEach { t ->
            val row = allRows.first { it.hubOfferId == t.offerId }
            println("  #${t.index} [${t.stage}] ${t.platform.name} ext=${t.externalId} rowId=${row.id} state=${row.state} grossFare=${row.grossFare} actualCollected=${row.actualCollectedFare}")
        }
        println("Trazas individuales CANCELADA:")
        traces.filter { it.expectedState == OfferState.CANCELADA }.forEach { t ->
            val row = allRows.first { it.hubOfferId == t.offerId }
            println("  #${t.index} [${t.stage}] ${t.platform.name} ext=${t.externalId} rowId=${row.id} state=${row.state} grossFare=${row.grossFare}")
        }
        println("Primeras 5 trazas (muestra) y últimas 5:")
        (traces.take(5) + traces.takeLast(5)).forEach { t ->
            val row = allRows.first { it.hubOfferId == t.offerId }
            println("  #${t.index} [${t.stage}] ${t.platform.name} ext=${t.externalId} rowId=${row.id} action=${t.action} state=${row.state} source=${row.stateSource} gross=${row.grossFare} collected=${row.actualCollectedFare}")
        }
    }
}
