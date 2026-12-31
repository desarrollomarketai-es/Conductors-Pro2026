package com.example.hub

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.model.DriverConfig
import com.example.data.model.TripRecord
import com.example.data.repository.TripRepository
import com.example.domain.UnifiedFloatingHubController
import com.example.hub.detector.AgentObservation
import com.example.hub.detector.CaptureDispatcher
import com.example.hub.engine.HubEngine
import com.example.hub.model.CaptureMethod
import com.example.hub.model.HubPlatform
import com.example.hub.model.OfferState
import com.example.ui.components.UnifiedFloatingHubView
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MultiAgentArchitectureAndHubTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repo: TripRepository
    private lateinit var hubEngine: HubEngine

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        UnifiedFloatingHubController.dismissAll(context)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        db = AppDatabase.getDatabase(context)
        repo = TripRepository.getInstance(db)
        hubEngine = HubEngine.getInstance(context)
        runBlocking {
            db.tripDao().clearAllTrips()
            hubEngine.refreshAfterHistoryChange()
            kotlinx.coroutines.delay(50)
        }
    }

    @After
    fun tearDown() {
        UnifiedFloatingHubController.dismissAll(context)
    }

    @Test
    fun testDispatcherRoutesAllSupportedAgentsEvenWithForegroundMismatchOrOcr() {
        val cabifyObs = CaptureDispatcher.dispatch(
            rawText = "Cabify Plus\n$ 6.400\n9 min · 4.2 km\nAv. Santa Fe 2400 -> Palermo\nAceptar",
            sourcePackage = "screen_capture_ocr",
            captureMethod = CaptureMethod.OCR
        ) as? AgentObservation.OfferObserved
        assertNotNull(cabifyObs)
        assertEquals(HubPlatform.CABIFY, cabifyObs!!.platform)
        assertEquals(6400.0, cabifyObs.grossFare, 0.01)

        val uberObs = CaptureDispatcher.dispatch(
            rawText = "UberX\n$ 4.800\n5 min (1.4 km)\n14 min (4.6 km)\nToca para aceptar",
            sourcePackage = "com.ubercab.driver",
            captureMethod = CaptureMethod.ACCESSIBILITY
        ) as? AgentObservation.OfferObserved
        assertNotNull("UberAgent debe reconocer su oferta", uberObs)
        assertEquals(HubPlatform.UBER, uberObs!!.platform)
        assertEquals(4800.0, uberObs.grossFare, 0.01)

        val crossDidiObs = CaptureDispatcher.dispatch(
            rawText = "DiDi Express\n$ 5.100\n4 min (1.1 km)\n11 min (3.8 km)\nAceptar por $5.100",
            sourcePackage = "screen_capture_ocr",
            captureMethod = CaptureMethod.ACCESSIBILITY
        ) as? AgentObservation.OfferObserved
        assertNotNull(crossDidiObs)
        assertEquals(HubPlatform.DIDI, crossDidiObs!!.platform)
        assertEquals(5100.0, crossDidiObs.grossFare, 0.01)

        assertFalse(CaptureDispatcher.isSupportedDriverPackage("sinet.startup.indriver"))
        assertFalse(CaptureDispatcher.isSupportedDriverPackage("com.aremo.driver"))
        assertNull(
            CaptureDispatcher.dispatch(
                rawText = "UberX $ 3.200 10 min",
                sourcePackage = "sinet.startup.indriver",
                captureMethod = CaptureMethod.ACCESSIBILITY
            )
        )
    }

    @Test
    fun testFalseCompletionGuardRejectsOffersAndPickupScreens() {
        val offerScreen = "UberX\n$ 4.800\n5 min (1.4 km)\n14 min (4.6 km)\nToca para aceptar"
        assertNull(CaptureDispatcher.detectCompletionScreen("com.ubercab.driver", offerScreen))

        // Caso real de viaje encadenado: Uber ofrece otro viaje mientras el
        // conductor todavía está realizando el anterior. La oferta nueva no es
        // una señal de finalización del viaje activo de la misma plataforma.
        val chainedOfferScreen = "Uber Driver\nNuevo viaje disponible\nUberX $ 5.200\nToca para aceptar"
        assertNull(CaptureDispatcher.detectCompletionScreen("com.ubercab.driver", chainedOfferScreen))

        val pickupScreen = "DiDi Express\nEn camino al punto de recogida\nAv. Rivadavia 4200"
        assertNull(CaptureDispatcher.detectCompletionScreen("com.didiglobal.driver", pickupScreen))

        val realRatingScreen = "Califica al usuario\nTotal a cobrar $ 4.800\nConfirmar cobro"
        val completion = CaptureDispatcher.detectCompletionScreen("com.ubercab.driver", realRatingScreen)
        assertNotNull(completion)
        assertEquals(HubPlatform.UBER, completion!!.platform)
    }

    @Test
    fun testConcurrentActiveTripsIsolationByPlatformInRoom() = runBlocking {
        val uberId = repo.saveDetectedOffer(
            TripRecord(
                platform = "Uber",
                grossFare = 4500.0,
                distanceKm = 4.0,
                durationMinutes = 12.0,
                origin = "Microcentro",
                destination = "Belgrano",
                hubOfferId = "uber-active-1"
            )
        )
        repo.transitionTrip(uberId, OfferState.EN_CURSO.name, allowCorrection = true)

        val didiId = repo.saveDetectedOffer(
            TripRecord(
                platform = "DiDi",
                grossFare = 3900.0,
                distanceKm = 3.2,
                durationMinutes = 10.0,
                origin = "Caballito",
                destination = "Almagro",
                hubOfferId = "didi-active-1"
            )
        )
        repo.transitionTrip(didiId, OfferState.EN_CURSO.name, allowCorrection = true)

        val finished = hubEngine.tripManager.finishActiveTrip(
            platform = HubPlatform.UBER,
            actualCollectedFare = 4500.0,
            note = "Cobro Uber detectado"
        )
        assertNotNull(finished)
        assertEquals(HubPlatform.UBER, finished!!.platform)

        val rowsAfter = repo.getAllTripsList()
        val uberRow = rowsAfter.first { it.hubOfferId == "uber-active-1" }
        val didiRow = rowsAfter.first { it.hubOfferId == "didi-active-1" }
        assertEquals(OfferState.FINALIZADO.name, uberRow.state)
        assertEquals(OfferState.EN_CURSO.name, didiRow.state)
    }

    @Test
    fun testHubEngineMultiOfferQueueAndRejectionIsolation() = runBlocking {
        val uberObs = AgentObservation.OfferObserved(
            platform = HubPlatform.UBER,
            grossFare = 4200.0,
            distanceKm = 3.5,
            durationMinutes = 11.0,
            origin = "Palermo",
            destination = "Recoleta",
            captureMethod = CaptureMethod.ACCESSIBILITY,
            externalOfferId = "uber-q-1",
            sourceSignalId = "uber-window-queue:slot-1",
            sourceSnapshotId = "uber-snapshot-1",
            sourceTreeComplete = true
        )
        val didiObs = AgentObservation.OfferObserved(
            platform = HubPlatform.DIDI,
            grossFare = 5800.0,
            distanceKm = 5.1,
            durationMinutes = 15.0,
            origin = "Villa Crespo",
            destination = "San Telmo",
            captureMethod = CaptureMethod.ACCESSIBILITY,
            externalOfferId = "didi-q-2",
            sourceSignalId = "didi-window-queue:slot-1",
            sourceSnapshotId = "didi-snapshot-1",
            sourceTreeComplete = true
        )

        val uberOffer = hubEngine.processObservation(uberObs)
        val didiOffer = hubEngine.processObservation(didiObs)
        assertNotNull(uberOffer)
        assertNotNull(didiOffer)
        assertEquals(2, hubEngine.pendingOffers.value.size)

        assertTrue(hubEngine.rejectOffer(uberOffer!!.id))
        assertEquals(1, hubEngine.pendingOffers.value.size)
        assertEquals(didiOffer!!.id, hubEngine.pendingOffers.value.first().id)

        val acceptedTrip = hubEngine.acceptOffer(offerId = didiOffer.id)
        assertNotNull(acceptedTrip)
        assertEquals(OfferState.ACTIVO, acceptedTrip!!.state)
        assertTrue(hubEngine.pendingOffers.value.isEmpty())
    }

    @Test
    fun testSamePlatformChainedOfferDoesNotReplaceActiveTripHud() {
        val activeTrip = TripRecord(
            id = 405L,
            platform = "Uber",
            grossFare = 6100.0,
            distanceKm = 6.2,
            durationMinutes = 18.0,
            origin = "Palermo",
            destination = "Villa Crespo",
            state = OfferState.EN_CURSO.name,
            offerState = OfferState.EN_CURSO.name,
            stateUpdatedAt = System.currentTimeMillis() - 125_000L,
            hubOfferId = "uber-current-trip"
        )
        val chainedOffer = TripRecord(
            id = 0L,
            platform = "Uber",
            grossFare = 4700.0,
            distanceKm = 4.1,
            durationMinutes = 13.0,
            origin = "Villa Crespo",
            destination = "Caballito",
            state = OfferState.DETECTADA.name,
            offerState = OfferState.DETECTADA.name,
            decision = "PROFITABLE",
            hubOfferId = "uber-chained-offer"
        )

        val snapshot = UnifiedFloatingHubController.applyStateSynchronouslyForTest(
            context = context,
            trips = listOf(activeTrip),
            incomingOffer = chainedOffer,
            offerSeconds = 15
        )

        assertEquals("uber-current-trip", snapshot.selectedActiveTrip?.hubOfferId)
        assertEquals("uber-chained-offer", snapshot.currentOffer?.hubOfferId)
        assertEquals(1, snapshot.pendingOffersCount)
    }

    @Test
    fun testPointBActiveTripHubRemainsVisibleWhenNewOfferArrives() {
        val activeTrip = TripRecord(
            id = 404L,
            platform = "DiDi",
            grossFare = 5200.0,
            distanceKm = 4.8,
            durationMinutes = 14.0,
            origin = "Av. Libertador 3500",
            destination = "Aeroparque",
            state = OfferState.EN_CURSO.name,
            offerState = OfferState.EN_CURSO.name,
            stateUpdatedAt = System.currentTimeMillis() - 125_000L,
            hubOfferId = "didi-en-curso"
        )
        val incomingOffer = TripRecord(
            id = 0L,
            platform = "Uber",
            grossFare = 4900.0,
            distanceKm = 3.9,
            durationMinutes = 11.0,
            origin = "Palermo",
            destination = "Belgrano",
            state = OfferState.DETECTADA.name,
            offerState = OfferState.DETECTADA.name,
            decision = "PROFITABLE",
            hubOfferId = "uber-new-offer"
        )

        val snapshot = UnifiedFloatingHubController.applyStateSynchronouslyForTest(
            context = context,
            trips = listOf(activeTrip),
            incomingOffer = incomingOffer,
            offerSeconds = 15
        )
        assertEquals(activeTrip.id, snapshot.selectedActiveTrip?.id)
        assertEquals(incomingOffer.hubOfferId, snapshot.currentOffer?.hubOfferId)
        assertEquals(1, snapshot.pendingOffersCount)

        val hubView = UnifiedFloatingHubView(
            context = context,
            onDragDelta = { _, _ -> },
            onDragFinished = {},
            onToggleMinimized = {},
            onAcceptOffer = {},
            onDismissOffer = {},
            onSelectActiveTrip = {},
            onFinalizeTrip = { _, _ -> },
            onNotAssignedTrip = {},
            onCancelTrip = {},
            onOpenGps = {},
            onOpenAppTrips = {}
        )
        try {
            hubView.renderState(
                offer = incomingOffer,
                offerSeconds = 15,
                activeTrips = listOf(activeTrip),
                selectedTrip = activeTrip,
                config = DriverConfig(),
                minimized = false,
                testPreview = false,
                pendingCount = 1
            )

            assertNotNull(hubView.findViewWithTag<View>(UnifiedFloatingHubView.TAG_COMBINED_STACK))
            assertNotNull(hubView.findViewWithTag<View>(UnifiedFloatingHubView.TAG_IN_PROGRESS_BUBBLE))
            assertNotNull(hubView.findViewWithTag<TextView>(UnifiedFloatingHubView.TAG_ACTIVE_TRIP_TIMER))
            assertNotNull(hubView.findViewWithTag<View>(UnifiedFloatingHubView.TAG_FINALIZE_TRIP_BTN))

            val offerCard = hubView.findViewWithTag<ViewGroup>(UnifiedFloatingHubView.TAG_OFFER_CARD)
            assertNotNull(offerCard)
            val acceptBtn = offerCard.findViewWithTag<TextView>(UnifiedFloatingHubView.TAG_ACCEPT_OFFER_BTN)
            val rejectBtn = offerCard.findViewWithTag<TextView>(UnifiedFloatingHubView.TAG_REJECT_OFFER_BTN)
            assertEquals("ACEPTAR", acceptBtn.text.toString())
            assertEquals("RECHAZAR / CERRAR", rejectBtn.text.toString())

            val assignedTrip = activeTrip.copy(
                state = OfferState.ACTIVO.name,
                offerState = OfferState.ACTIVO.name
            )
            hubView.renderState(
                offer = incomingOffer,
                offerSeconds = 15,
                activeTrips = listOf(assignedTrip),
                selectedTrip = assignedTrip,
                config = DriverConfig(),
                minimized = false,
                testPreview = false,
                pendingCount = 1
            )
            assertNotNull(hubView.findViewWithTag<View>(UnifiedFloatingHubView.TAG_IN_PROGRESS_BUBBLE))
            assertNotNull(hubView.findViewWithTag<View>(UnifiedFloatingHubView.TAG_FINALIZE_TRIP_BTN))
            assertNull(hubView.findViewWithTag<View>(UnifiedFloatingHubView.TAG_CANCEL_TRIP_BTN))
            assertNull(hubView.findViewWithTag<View>(UnifiedFloatingHubView.TAG_NOT_ASSIGNED_BTN))
            assertNull(hubView.findViewWithTag<View>("hub_start_trip_btn"))

            hubView.renderState(
                offer = incomingOffer,
                offerSeconds = 12,
                activeTrips = listOf(activeTrip),
                selectedTrip = activeTrip,
                config = DriverConfig(),
                minimized = true,
                testPreview = false,
                pendingCount = 1
            )
            // Un viaje activo no se minimiza ni se oculta por preferencias antiguas.
            assertNotNull(hubView.findViewWithTag<View>(UnifiedFloatingHubView.TAG_IN_PROGRESS_BUBBLE))
            assertNotNull(hubView.findViewWithTag<TextView>(UnifiedFloatingHubView.TAG_ACTIVE_TRIP_TIMER))
            assertNotNull(hubView.findViewWithTag<View>(UnifiedFloatingHubView.TAG_FINALIZE_TRIP_BTN))
            assertNotNull(hubView.findViewWithTag<TextView>(UnifiedFloatingHubView.TAG_OFFER_COUNTDOWN))
            assertNull(hubView.findViewWithTag<View>(UnifiedFloatingHubView.TAG_MINIMIZED_BUBBLE))
        } finally {
            hubView.destroyView()
        }
    }
}
