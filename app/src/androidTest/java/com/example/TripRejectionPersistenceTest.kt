package com.example

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.data.local.AppDatabase
import com.example.data.model.TripRecord
import com.example.data.repository.TripRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Prueba instrumentada de la persistencia transaccional del resultado NO_ASIGNADO.
 *
 * Requiere un dispositivo/emulador: se compila en JVM pero no se ejecuta en la
 * suite JVM. Queda preparada para la validación real en teléfono.
 */
@RunWith(AndroidJUnit4::class)
class TripRejectionPersistenceTest {

    @Test
    fun rejectedOfferIsPersistedAsNotAssignedAndProcessedOfferMatches() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = TripRepository(db)
            val detected = TripRecord(
                timestamp = 1_000L,
                platform = "Uber",
                grossFare = 4500.0,
                distanceKm = 4.5,
                durationMinutes = 12.0,
                origin = "Palermo",
                destination = "Retiro",
                offerId = "offer-1",
                hubOfferId = "offer-1",
                offerState = "MOSTRADA",
                captureMethod = "ACCESSIBILITY",
                state = "MOSTRADA"
            )

            val id = repo.saveDetectedOffer(detected)
            assertTrue(id > 0L)
            assertTrue(repo.markOfferRejected("offer-1"))

            val row = db.tripDao().getTripByOfferId("offer-1")
            assertNotNull(row)
            assertEquals(id, row!!.id)
            assertEquals("NO_ASIGNADA", row.state)
            assertEquals("NO_ASIGNADA", row.offerState)
            assertEquals(4500.0, row.grossFare, 0.0)

            val processedState = db.openHelper.readableDatabase.query(
                "SELECT state FROM processed_offers WHERE offerId = ?",
                arrayOf("offer-1")
            ).use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
            assertEquals("NO_ASIGNADA", processedState)

            // Un viaje aceptado no puede pasar a NO_ASIGNADO por un evento tardío.
            val accepted = detected.copy(
                id = 0L,
                offerId = "offer-2",
                hubOfferId = "offer-2",
                wasAccepted = true,
                offerState = "EN_VIAJE",
                state = "EN_VIAJE"
            )
            val acceptedId = repo.saveDetectedOffer(accepted)
            assertTrue(acceptedId > 0L)
            assertFalse(repo.markOfferRejected("offer-2"))
            assertEquals("EN_VIAJE", db.tripDao().getTripByOfferId("offer-2")!!.state)
        } finally {
            db.close()
        }
    }
}
