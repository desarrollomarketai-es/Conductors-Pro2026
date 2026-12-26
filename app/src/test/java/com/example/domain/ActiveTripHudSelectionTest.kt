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
}
