package com.example.hub

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.repository.TripRepository
import com.example.hub.detector.AgentObservation
import com.example.hub.detector.CaptureDispatcher
import com.example.hub.engine.HubEngine
import com.example.hub.model.CaptureMethod
import com.example.hub.model.HubPlatform
import com.example.hub.model.OfferState
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Simulación determinista sin apps de movilidad ni viajes reales. Genera una traza cronológica de cada fase.
 * Inyecta eventos de agente en HubEngine y comprueba persistencia/estados/cola.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HubFullLifecycleSimulationTest {
    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var engine: HubEngine
    private lateinit var repository: TripRepository
    private val timeline = mutableListOf<String>()

    @Before
    fun setUp() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        db = AppDatabase.getDatabase(context)
        engine = HubEngine.getInstance(context)
        repository = TripRepository.getInstance(db)
        db.tripDao().clearAllTrips()
        engine.refreshAfterHistoryChange()
        CaptureDispatcher.recordTripFinished(HubPlatform.UBER, 0L)
        await("base limpia") { repository.getAllTripsList().isEmpty() }
    }

    private suspend fun await(label: String, timeoutMs: Long = 10_000L, condition: suspend () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            delay(20L)
        }
        assertTrue("Timeout esperando $label", condition())
    }

    private fun offer(externalId: String, origin: String, destination: String, fare: Double, timestamp: Long) =
        AgentObservation.OfferObserved(
            platform = HubPlatform.UBER,
            timestamp = timestamp,
            grossFare = fare,
            distanceKm = 6.0,
            durationMinutes = 18.0,
            origin = origin,
            destination = destination,
            captureMethod = CaptureMethod.ACCESSIBILITY,
            externalOfferId = externalId,
            rawText = "SIM Uber $origin $destination $fare",
            sourceSignalId = "sim-uber-window:$externalId",
            sourceSnapshotId = "sim-uber-snapshot:$timestamp",
            sourceTreeComplete = true
        )

    @Test
    fun repeatedPresenceAcceptanceAndSecondTripQueueAreTraceable() = runBlocking {
        val now = System.currentTimeMillis()
        val firstObservation = offer("SIM-UBER-A", "Palermo", "Retiro", 5000.0, now)

        // A mesma oferta permanece visível: 30 capturas simuladas (equivalente a 15 s a 500 ms).
        val first = engine.processObservation(firstObservation)
        assertNotNull("A primeira detecção deve entrar", first)
        timeline += "T+0ms DETECT A id=${first!!.id}"
        var acceptedDetections = 1
        var suppressedDetections = 0
        repeat(29) { index ->
            val result = engine.processObservation(firstObservation.copy(timestamp = now + (index + 1) * 500L))
            if (result == null) suppressedDetections++ else acceptedDetections++
        }
        assertEquals("Una presencia persistente no debe crear nuevas ofertas", 1, acceptedDetections)
        assertEquals(29, suppressedDetections)
        timeline += "T+15000ms PRESENCIA A: admitidas=$acceptedDetections suprimidas=$suppressedDetections"

        // Aceptación explícita del primer viaje y confirmación en Room.
        val acceptedA = engine.acceptOffer(offerId = first.id)
        assertNotNull("Aceptar A debe devolver viaje", acceptedA)
        await("A ACTIVO") {
            db.tripDao().getTripByHubOfferId(first.id)?.state == OfferState.ACTIVO.name
        }
        val rowA = db.tripDao().getTripByHubOfferId(first.id)!!
        timeline += "ACEPTAR A row=${rowA.id} state=${rowA.state}"

        // La misma oferta sigue siendo detectada por el agente tras aceptar: no debe resucitar.
        repeat(10) { index ->
            assertNull(
                "La oferta A aceptada debe seguir bloqueada en repetición #$index",
                engine.processObservation(firstObservation.copy(timestamp = now + 20_000L + index))
            )
        }
        timeline += "REDETECCIÓN A POST-ACEPTACIÓN: 10/10 suprimidas"

        // Simular inicio real del primer viaje, sin abrir Uber.
        engine.startTripFromHub(rowA)
        await("A EN_CURSO") {
            db.tripDao().getTripById(rowA.id)?.state == OfferState.EN_CURSO.name
        }
        timeline += "INICIO A state=${db.tripDao().getTripById(rowA.id)!!.state}"

        // Mientras A sigue EN_CURSO, llega una oferta B distinta y se acepta.
        val secondObservation = offer("SIM-UBER-B", "Retiro", "Belgrano", 6200.0, now + 30_000L)
        val second = engine.processObservation(secondObservation)
        assertNotNull("La oferta B debe admitirse mientras A está en curso", second)
        timeline += "DETECT B id=${second!!.id}"
        val acceptedB = engine.acceptOffer(offerId = second.id)
        assertNotNull("Aceptar B debe ser posible mientras A sigue activo", acceptedB)
        await("B ACTIVO en cola") {
            db.tripDao().getTripByHubOfferId(second.id)?.state == OfferState.ACTIVO.name
        }
        val rowBAfterAccept = db.tripDao().getTripByHubOfferId(second.id)!!
        val rowAWhileBAccepted = db.tripDao().getTripById(rowA.id)!!
        assertEquals(OfferState.EN_CURSO.name, rowAWhileBAccepted.state)
        assertEquals(OfferState.ACTIVO.name, rowBAfterAccept.state)
        timeline += "ACEPTAR B row=${rowBAfterAccept.id} state=${rowBAfterAccept.state}; A permanece ${rowAWhileBAccepted.state}"

        // Cerrar A: B debe promoverse a EN_CURSO sin perder identidad ni quedar duplicado.
        val finalized = engine.finalizeTripFromHub(
            trip = rowAWhileBAccepted,
            collectedFare = 5200.0,
            note = "Simulación integral: cierre A"
        )
        assertTrue("Finalizar A debe ser exitoso", finalized.success)
        await("B promovido EN_CURSO") {
            db.tripDao().getTripById(rowBAfterAccept.id)?.state == OfferState.EN_CURSO.name
        }
        val finalA = db.tripDao().getTripById(rowA.id)!!
        val finalB = db.tripDao().getTripById(rowBAfterAccept.id)!!
        assertEquals(OfferState.FINALIZADO.name, finalA.state)
        assertEquals(OfferState.EN_CURSO.name, finalB.state)
        assertEquals(2, repository.getAllTripsList().count {
            it.hubOfferId == first.id || it.hubOfferId == second.id
        })
        timeline += "FINAL A=${finalA.state}; PROMOCIÓN B=${finalB.state}; registros=2"

        println("=== SIMULACIÓN HUB: PRESENCIA + ACEPTACIÓN + VIAJES ENCADENADOS ===")
        timeline.forEachIndexed { index, event -> println("${index + 1}. $event") }
        println("RESULTADO: PASS; detecciones repetidas suprimidas=$suppressedDetections; A finalizado; B promovido FIFO.")
    }
}
