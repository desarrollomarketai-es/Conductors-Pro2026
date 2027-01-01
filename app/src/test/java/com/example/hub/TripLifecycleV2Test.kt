package com.example.hub

import com.example.data.model.TripRecord
import com.example.data.repository.TripIntegrity
import com.example.domain.analytics.StatsEngine
import com.example.domain.analytics.TripFilter
import com.example.domain.analytics.countsAsCompletedTrip
import com.example.hub.engine.TripLifecycle
import com.example.hub.engine.TripStateManager
import com.example.hub.model.OfferState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pruebas JVM del ciclo de vida: los estados históricos RECHAZADA/EXPIRADA
 * se normalizan a NO_ASIGNADA y nunca generan ingresos.
 */
class TripLifecycleV2Test {

    @Test
    fun `modelo canonico tiene exactamente 8 estados y normaliza aliases heredados`() {
        assertEquals(
            setOf(
                "DETECTADA",
                "RECHAZADA",
                "EXPIRADA",
                "ACTIVO",
                "EN_CURSO",
                "FINALIZADO",
                "CANCELADA",
                "NO_ASIGNADA"
            ),
            OfferState.entries.map { it.name }.toSet()
        )

        assertEquals(OfferState.DETECTADA, OfferState.normalizeOrNull("MOSTRADA"))
        assertEquals(OfferState.DETECTADA, OfferState.normalizeOrNull("PENDIENTE_CONFIRMACION"))
        assertEquals(OfferState.NO_ASIGNADA, OfferState.normalizeOrNull("NO_TOMADA"))
        assertEquals(OfferState.NO_ASIGNADA, OfferState.normalizeOrNull("DESAPARECIDA"))
        assertEquals(OfferState.NO_ASIGNADA, OfferState.normalizeOrNull("PERDIDA"))
        assertEquals(OfferState.ACTIVO, OfferState.normalizeOrNull("ACEPTADA"))
        assertEquals(OfferState.ACTIVO, OfferState.normalizeOrNull("ASIGNADA"))
        assertEquals(OfferState.ACTIVO, OfferState.normalizeOrNull("ACTIVA"))
        assertEquals(OfferState.EN_CURSO, OfferState.normalizeOrNull("EN_VIAJE"))
        assertEquals(OfferState.FINALIZADO, OfferState.normalizeOrNull("FINALIZADA"))
        assertEquals(OfferState.NO_ASIGNADA, OfferState.normalizeOrNull("NO_ASIGNADO"))
        assertEquals(OfferState.NO_ASIGNADA, OfferState.normalizeOrNull("RECHAZADA"))
        assertEquals(OfferState.NO_ASIGNADA, OfferState.normalizeOrNull("EXPIRADA"))
    }

    @Test
    fun `estados historicos no asignados se consolidan y no suman ingresos`() {
        val now = 1_700_000_000_000L
        val negativeStates = listOf(
            OfferState.RECHAZADA,
            OfferState.EXPIRADA,
            OfferState.CANCELADA,
            OfferState.NO_ASIGNADA
        )
        assertEquals(4, negativeStates.toSet().size)

        val rows = negativeStates.mapIndexed { idx, state ->
            TripRecord(
                id = idx + 1L,
                timestamp = now + idx * 1000L,
                platform = "Uber",
                grossFare = 5000.0,
                distanceKm = 4.0,
                durationMinutes = 12.0,
                offerState = state.name,
                state = state.name,
                wasAccepted = state.countsAsAccepted()
            )
        }

        rows.forEachIndexed { idx, row ->
            val state = negativeStates[idx]
            assertTrue(state.isTerminal())
            assertFalse(state.isActive())
            assertFalse(state.isCompleted())
            assertFalse(row.countsAsCompletedTrip())
            assertFalse(TripLifecycle.isActive(row.state))
        }

        val stats = StatsEngine.compute(rows, TripFilter())
        assertEquals(4, stats.offers)
        assertEquals(0, stats.completed)
        assertEquals(0, stats.rejected)
        // Los tres alias históricos y NO_ASIGNADA se contabilizan juntos, sin ingresos.
        assertEquals(4, stats.lost)
        assertEquals(3, stats.notAssigned)
        assertEquals(0.0, stats.earnings.realized, 0.0)
        assertEquals(0.0, stats.earnings.estimatedPending, 0.0)
    }

    @Test
    fun `procedencia de aceptacion distingue deteccion nativa de accion manual del conductor`() {
        assertEquals(TripLifecycle.SOURCE_UBER_NATIVE, TripLifecycle.nativeSourceFor("Uber"))
        assertEquals(TripLifecycle.SOURCE_DIDI_NATIVE, TripLifecycle.nativeSourceFor("DiDi"))
        assertEquals(TripLifecycle.SOURCE_CABIFY_NATIVE, TripLifecycle.nativeSourceFor("Cabify"))
        assertEquals(TripLifecycle.SOURCE_INDRIVE_NATIVE, TripLifecycle.nativeSourceFor("InDrive"))

        val base = TripRecord(
            id = 10L,
            platform = "Uber",
            grossFare = 4500.0,
            distanceKm = 4.0,
            durationMinutes = 12.0,
            state = "DETECTADA",
            offerState = "DETECTADA"
        )

        val nativeAccepted = TripIntegrity.accepted(
            base,
            now = 2_000L,
            source = TripLifecycle.nativeSourceFor("Uber")
        )
        assertEquals("ACTIVO", nativeAccepted.state)
        assertEquals(TripLifecycle.SOURCE_UBER_NATIVE, nativeAccepted.stateSource)
        assertTrue(nativeAccepted.wasAccepted)

        val hudAccepted = TripLifecycle.apply(
            trip = base,
            toState = OfferState.ACTIVO,
            now = 3_000L,
            source = TripLifecycle.SOURCE_HUD,
            actor = TripLifecycle.ACTOR_DRIVER,
            isManual = true
        )
        assertEquals("ACTIVO", hudAccepted.state)
        assertEquals(TripLifecycle.SOURCE_HUD, hudAccepted.stateSource)

        val nativeEvent = TripLifecycle.event(
            tripId = 10L,
            fromState = "DETECTADA",
            toState = "ACTIVO",
            now = 2_000L,
            source = TripLifecycle.SOURCE_UBER_NATIVE,
            actor = TripLifecycle.ACTOR_SYSTEM,
            isManual = false
        )
        assertNotNull(nativeEvent)
        assertEquals(TripLifecycle.ACTOR_SYSTEM, nativeEvent.actor)
        assertFalse(nativeEvent.isManual)
    }

    @Test
    fun `solo FINALIZADO cuenta como viaje realizado y ACTIVO o EN_CURSO quedan pendientes`() {
        val now = 1_700_000_000_000L
        val active = TripRecord(
            id = 1L,
            timestamp = now,
            platform = "Uber",
            grossFare = 4000.0,
            distanceKm = 4.0,
            durationMinutes = 10.0,
            state = OfferState.ACTIVO.name,
            offerState = OfferState.ACTIVO.name,
            wasAccepted = true
        )
        val inProgress = TripRecord(
            id = 2L,
            timestamp = now + 1000L,
            platform = "DiDi",
            grossFare = 6000.0,
            distanceKm = 5.0,
            durationMinutes = 15.0,
            state = OfferState.EN_CURSO.name,
            offerState = OfferState.EN_CURSO.name,
            wasAccepted = true
        )
        val finished = TripRecord(
            id = 3L,
            timestamp = now + 2000L,
            platform = "Cabify",
            grossFare = 5000.0,
            actualCollectedFare = 5200.0,
            distanceKm = 4.632,
            durationMinutes = 14.0,
            state = OfferState.FINALIZADO.name,
            offerState = OfferState.FINALIZADO.name,
            wasAccepted = true
        )

        val summary = StatsEngine.compute(listOf(active, inProgress, finished))
        assertEquals(3, summary.offers)
        assertEquals(3, summary.accepted)
        assertEquals(1, summary.completed)
        assertEquals(5200.0, summary.earnings.confirmed, 0.01)
        assertEquals(5200.0, summary.earnings.realized, 0.01)
        assertEquals(10000.0, summary.earnings.estimatedPending, 0.01)
        assertEquals(4.632, summary.completedKm, 0.0005)
        assertTrue(TripStateManager.countsAsCompleted(OfferState.FINALIZADO))
        assertFalse(TripStateManager.countsAsCompleted(OfferState.EN_CURSO))
    }
}
