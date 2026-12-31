package com.example.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class HubOfferQueuePolicyTest {
    @Test
    fun `sin alcanzar el cupo no expulsa ninguna oferta`() {
        assertEquals(-1, HubOfferQueuePolicy.evictionIndex(listOf(false, false), 3))
    }

    @Test
    fun `al alcanzar cupo expulsa la oferta real mas antigua`() {
        assertEquals(0, HubOfferQueuePolicy.evictionIndex(listOf(false, false, false), 3))
    }

    @Test
    fun `las vistas previas no cuentan ni se expulsan en lugar de ofertas reales`() {
        assertEquals(1, HubOfferQueuePolicy.evictionIndex(listOf(true, false, true, false, false), 3))
    }

    @Test
    fun `si solo hay vistas previas no hay expulsion`() {
        assertEquals(-1, HubOfferQueuePolicy.evictionIndex(listOf(true, true), 3))
    }
}
