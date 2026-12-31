package com.example.domain

import com.example.data.model.TripRecord
import com.example.hub.model.OfferState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ActiveTripHudSelectionTest {
    @Test
    fun `aceptar otro viaje de la misma plataforma conserva el que sigue en curso`() {
        val current = TripRecord(id = 10L, platform = "Uber", state = OfferState.EN_CURSO.name)
        val chained = TripRecord(id = 11L, platform = "Uber", state = OfferState.ACTIVO.name)
        assertEquals(current.id, ActiveTripHudSelection.resolve(listOf(chained, current), chained)?.id)
    }

    @Test
    fun `si hay varios viajes en curso no adivina cual debe mostrar`() {
        val first = TripRecord(id = 20L, platform = "Uber", state = OfferState.EN_CURSO.name)
        val second = TripRecord(id = 21L, platform = "Uber", state = OfferState.EN_CURSO.name)
        val newlyAccepted = TripRecord(id = 22L, platform = "Uber", state = OfferState.ACTIVO.name)
        assertNull(ActiveTripHudSelection.resolve(listOf(first, second, newlyAccepted), newlyAccepted))
    }

    @Test
    fun `sin viaje en curso selecciona el recien aceptado si sigue activo`() {
        val other = TripRecord(id = 30L, platform = "DiDi", state = OfferState.ACTIVO.name)
        val newlyAccepted = TripRecord(id = 31L, platform = "DiDi", state = OfferState.ACTIVO.name)
        assertEquals(newlyAccepted.id, ActiveTripHudSelection.resolve(listOf(other, newlyAccepted), newlyAccepted)?.id)
    }

    @Test
    fun `sin viaje en curso y sin aceptado selecciona solo si hay un unico activo`() {
        val only = TripRecord(id = 40L, platform = "Cabify", state = OfferState.ACTIVO.name)
        assertEquals(only.id, ActiveTripHudSelection.resolve(listOf(only), null)?.id)

        val another = TripRecord(id = 41L, platform = "Cabify", state = OfferState.ACTIVO.name)
        assertNull(ActiveTripHudSelection.resolve(listOf(only, another), null))
    }
}
