package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.data.local.AppDatabase
import com.example.data.model.TripRecord
import com.example.data.repository.TripRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Verifica en un dispositivo real que:
 * - muchas ofertas nuevas no desplazan ni modifican el viaje activo;
 * - el viaje activo se recupera desde disco (simula reinicio);
 * - finalizarlo una sola vez no duplica filas;
 * - sin cobro confirmado, el importe cobrado queda nulo.
 */
@RunWith(AndroidJUnit4::class)
class ActiveTripPersistenceTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repo: TripRepository
    private val dbName = "active-trip-persist-test.db"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(dbName)
        db = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .build()
        repo = TripRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun activeTripSurvivesOffersAndRestartAndFinalizesOnce() = runBlocking {
        val now = System.currentTimeMillis()

        val activeId = repo.saveDetectedOffer(
            TripRecord(
                timestamp = now,
                platform = "UBER",
                grossFare = 4500.0,
                offerId = "active-trip",
                hubOfferId = "active-trip",
                offerState = "ACEPTADA",
                state = "ACEPTADA",
                wasAccepted = true,
                stateUpdatedAt = now
            )
        )

        // 40 ofertas posteriores: no deben tocar ni ocultar el viaje activo.
        repeat(40) { index ->
            repo.saveDetectedOffer(
                TripRecord(
                    timestamp = now + 1_000L + index * 10L,
                    platform = if (index % 2 == 0) "DIDI" else "CABIFY",
                    grossFare = 2_000.0 + index,
                    offerId = "offer-$index",
                    hubOfferId = "offer-$index",
                    offerState = "MOSTRADA",
                    state = "MOSTRADA",
                    wasAccepted = false,
                    stateUpdatedAt = now + 1_000L + index * 10L
                )
            )
        }

        val before = repo.getAllTripsList()
        assertEquals(41, before.size)
        assertEquals(activeId, before.first { TripLifecycleSelectors.isActive(it.state) }.id)

        // Simula reinicio: se cierra y se vuelve a abrir la misma base.
        db.close()
        db = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .build()
        repo = TripRepository(db)

        val reopened = repo.getAllTripsList()
        assertEquals(41, reopened.size)
        val active = db.tripDao().getLatestActiveTripRow()
        assertNotNull(active)
        assertEquals(activeId, active!!.id)
        assertEquals("ACEPTADA", active.state)

        val firstFinish = repo.finalizeLatestActiveTrip()
        assertNotNull(firstFinish)
        assertTrue(firstFinish!!.isSuccess)

        val after = repo.getAllTripsList()
        assertEquals(41, after.size) // no se duplica
        val finished = after.first { it.id == activeId }
        assertEquals("FINALIZADA", finished.state)
        assertNull(finished.actualCollectedFare)
        assertEquals(4500.0, finished.grossFare, 0.0)
        assertEquals(40, after.count { it.state == "MOSTRADA" })

        // Un segundo cierre automático ya no tiene viaje activo.
        assertNull(repo.finalizeLatestActiveTrip())
    }

    private object TripLifecycleSelectors {
        fun isActive(state: String) = state in setOf("ACEPTADA", "ASIGNADA", "EN_VIAJE")
    }
}
