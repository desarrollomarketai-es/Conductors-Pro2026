package com.example.hub

import android.content.Context
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.model.DriverConfig
import com.example.data.model.TripRecord
import com.example.data.repository.TripRepository
import com.example.hub.detector.CaptureDispatcher
import com.example.hub.engine.HubEngine
import com.example.hub.engine.TripLifecycle
import com.example.hub.model.HubPlatform
import com.example.hub.model.OfferState
import com.example.ui.components.UnifiedFloatingHubView
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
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
class ChainedTripsFifoAndBubbleTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repo: TripRepository
    private lateinit var hubEngine: HubEngine

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = AppDatabase.getDatabase(context)
        repo = TripRepository.getInstance(db)
        hubEngine = HubEngine.getInstance(context)
        runBlocking {
            db.tripDao().clearAllTrips()
            hubEngine.refreshAfterHistoryChange()
            delay(40)
        }
        CaptureDispatcher.recordTripFinished(HubPlatform.UBER, 0L)
        CaptureDispatcher.recordTripFinished(HubPlatform.DIDI, 0L)
        CaptureDispatcher.recordTripFinished(HubPlatform.CABIFY, 0L)
    }

    @Test
    fun hubConfirmationWaitsForRoomAndPromotesNextQueuedTripInFifoOrder() = runBlocking {
        val now = System.currentTimeMillis()
        val currentId = repo.saveDetectedOffer(
            TripRecord(
                platform = "Uber",
                grossFare = 4000.0,
                origin = "Palermo",
                destination = "Retiro",
                hubOfferId = "hub-confirm-current",
                timestamp = now
            )
        )
        assertTrue(repo.transitionTrip(currentId, OfferState.ACTIVO.name, isManual = true).isSuccess)
        assertTrue(repo.transitionTrip(currentId, OfferState.EN_CURSO.name, allowCorrection = true).isSuccess)

        val queuedId = repo.saveDetectedOffer(
            TripRecord(
                platform = "Uber",
                grossFare = 5500.0,
                origin = "Retiro",
                destination = "Belgrano",
                hubOfferId = "hub-confirm-next",
                timestamp = now + 1
            )
        )
        assertTrue(repo.transitionTrip(queuedId, OfferState.ACTIVO.name, isManual = true).isSuccess)

        val current = db.tripDao().getTripById(currentId)!!
        val result = hubEngine.finalizeTripFromHub(current, 4300.0)

        assertTrue(result.success)
        assertFalse(result.partial)
        val finalized = db.tripDao().getTripById(currentId)!!
        assertEquals(OfferState.FINALIZADO.name, finalized.state)
        assertEquals(4300.0, finalized.actualCollectedFare!!, 0.01)

        // La promoción ocurre únicamente después del commit del cierre actual.
        assertEquals(OfferState.EN_CURSO.name, db.tripDao().getTripById(queuedId)?.state)
    }

    @Test
    fun finishingUberDoesNotPromoteQueueWhileAnyPlatformTripIsInProgress() = runBlocking {
        val now = System.currentTimeMillis()
        val uberCurrentId = repo.saveDetectedOffer(
            TripRecord(
                platform = "Uber",
                grossFare = 4000.0,
                origin = "Palermo",
                destination = "Retiro",
                hubOfferId = "cross-platform-uber-current",
                timestamp = now
            )
        )
        assertTrue(repo.transitionTrip(uberCurrentId, OfferState.ACTIVO.name, isManual = true).isSuccess)
        assertTrue(repo.transitionTrip(uberCurrentId, OfferState.EN_CURSO.name, allowCorrection = true).isSuccess)

        val uberQueuedId = repo.saveDetectedOffer(
            TripRecord(
                platform = "Uber",
                grossFare = 5500.0,
                origin = "Retiro",
                destination = "Belgrano",
                hubOfferId = "cross-platform-uber-queued",
                timestamp = now + 1L
            )
        )
        assertTrue(repo.transitionTrip(uberQueuedId, OfferState.ACTIVO.name, isManual = true).isSuccess)

        val didiInProgressId = repo.saveDetectedOffer(
            TripRecord(
                platform = "DiDi",
                grossFare = 6200.0,
                origin = "Centro",
                destination = "Aeropuerto",
                hubOfferId = "cross-platform-didi-current",
                timestamp = now + 2L
            )
        )
        assertTrue(repo.transitionTrip(didiInProgressId, OfferState.ACTIVO.name, isManual = true).isSuccess)
        assertTrue(repo.transitionTrip(didiInProgressId, OfferState.EN_CURSO.name, allowCorrection = true).isSuccess)

        val result = hubEngine.finalizeTripFromHub(
            db.tripDao().getTripById(uberCurrentId)!!,
            4300.0
        )

        assertTrue(result.success)
        assertFalse(result.partial)
        assertEquals(OfferState.FINALIZADO.name, db.tripDao().getTripById(uberCurrentId)?.state)
        // Un viaje EN_CURSO de cualquier plataforma bloquea la promoción global.
        // La cola Uber permanece ACTIVO hasta que finalice el viaje DiDi.
        assertEquals(
            OfferState.ACTIVO.name,
            db.tripDao().getTripById(uberQueuedId)?.state
        )
        assertEquals(
            OfferState.EN_CURSO.name,
            db.tripDao().getTripById(didiInProgressId)?.state
        )
    }

    @Test
    fun repeatedLateRejectsCannotOverwriteAcceptedOfferOrRemoveNextPendingOffer() = runBlocking {
        val now = System.currentTimeMillis()
        val acceptedId = repo.saveDetectedOffer(
            TripRecord(
                platform = "Uber",
                grossFare = 5000.0,
                origin = "Palermo",
                destination = "Retiro",
                offerId = "duplicate-window-accepted",
                hubOfferId = "duplicate-window-accepted",
                timestamp = now
            )
        )
        val nextId = repo.saveDetectedOffer(
            TripRecord(
                platform = "Uber",
                grossFare = 6200.0,
                origin = "Retiro",
                destination = "Belgrano",
                offerId = "duplicate-window-next",
                hubOfferId = "duplicate-window-next",
                timestamp = now + 1L
            )
        )

        assertTrue(
            repo.transitionTrip(
                tripId = acceptedId,
                toState = OfferState.ACTIVO.name,
                source = TripLifecycle.SOURCE_HUD,
                actor = TripLifecycle.ACTOR_DRIVER,
                isManual = true,
                note = "Aceptada desde HUB"
            ).isSuccess
        )

        // Simula las ventanas duplicadas que entregan callbacks RECHAZAR tardíos.
        repeat(10) {
            assertFalse(
                repo.markOfferRejectedByIdOrRow(
                    offerId = "duplicate-window-accepted",
                    tripId = acceptedId
                )
            )
        }

        val accepted = db.tripDao().getTripById(acceptedId)!!
        val next = db.tripDao().getTripById(nextId)!!
        assertEquals(OfferState.ACTIVO.name, accepted.state)
        assertTrue(accepted.wasAccepted)
        assertEquals(OfferState.DETECTADA.name, next.state)
        assertFalse(next.wasAccepted)
        assertEquals(2, repo.getAllTripsList().count {
            it.hubOfferId == "duplicate-window-accepted" || it.hubOfferId == "duplicate-window-next"
        })
    }

    @Test
    fun hubConfirmationAcceptsPassengerPaymentBelowOfferAndTracksCompensation() = runBlocking {
        val now = System.currentTimeMillis()
        val currentId = repo.saveDetectedOffer(
            TripRecord(
                platform = "Cabify",
                grossFare = 4200.0,
                origin = "Centro",
                destination = "Palermo",
                hubOfferId = "hub-confirm-discounted-fare",
                timestamp = now
            )
        )
        assertTrue(repo.transitionTrip(currentId, OfferState.ACTIVO.name, isManual = true).isSuccess)
        assertTrue(repo.transitionTrip(currentId, OfferState.EN_CURSO.name, allowCorrection = true).isSuccess)

        val current = db.tripDao().getTripById(currentId)!!
        val result = hubEngine.finalizeTripFromHub(current, 4100.0)

        assertTrue("El cobro inferior al bruto no debe bloquear la finalización", result.success)
        val finalized = db.tripDao().getTripById(currentId)!!
        assertEquals(OfferState.FINALIZADO.name, finalized.state)
        assertEquals(4100.0, finalized.actualCollectedFare!!, 0.0)
        assertEquals(-100.0, finalized.fareDifference!!, 0.0)
        assertEquals(0.0, finalized.platformCompensationReceived, 0.0)
        assertEquals("PENDING", finalized.platformCompensationStatus)
    }

    @Test
    fun deterministicFifoQueuePersistsInRoomAndPromotesWithoutAutoStarting() = runBlocking {
        val baseTime = 1_700_000_000_000L
        val idA = repo.saveDetectedOffer(
            TripRecord(
                platform = "Uber",
                grossFare = 4000.0,
                origin = "Palermo",
                destination = "Retiro",
                hubOfferId = "fifo-a",
                timestamp = baseTime
            )
        )
        repo.transitionTrip(idA, OfferState.ACTIVO.name, isManual = true)
        repo.transitionTrip(idA, OfferState.EN_CURSO.name, allowCorrection = true)

        val idB = repo.saveDetectedOffer(
            TripRecord(
                platform = "Uber",
                grossFare = 5500.0,
                origin = "Retiro",
                destination = "Belgrano",
                hubOfferId = "fifo-b",
                timestamp = baseTime + 1_000L
            )
        )
        val rowB = db.tripDao().getTripById(idB)!!
        db.tripDao().insertTrip(rowB.copy(state = OfferState.ACTIVO.name, offerState = OfferState.ACTIVO.name, wasAccepted = true, assignedAt = baseTime + 2_000L))

        val idC = repo.saveDetectedOffer(
            TripRecord(
                platform = "Uber",
                grossFare = 6200.0,
                origin = "Belgrano",
                destination = "Nunez",
                hubOfferId = "fifo-c",
                timestamp = baseTime + 1_500L
            )
        )
        val rowC = db.tripDao().getTripById(idC)!!
        // Same assignedAt as B -> tie-break deterministically by id ascending (idB < idC)
        db.tripDao().insertTrip(rowC.copy(state = OfferState.ACTIVO.name, offerState = OfferState.ACTIVO.name, wasAccepted = true, assignedAt = baseTime + 2_000L))

        val activeBeforeFinish = TripLifecycle.activeTrips(repo.getActiveTripRows())
        assertEquals(listOf(idA, idB, idC), activeBeforeFinish.map { it.id })
        assertEquals(OfferState.EN_CURSO.name, activeBeforeFinish.first().state)

        // Finalize A via repository (simulating completion detection / HUD confirmation)
        val finishedResult = repo.finalizeLatestActiveTrip(
            actualCollectedFare = 4300.0,
            note = "Finalizado A",
            platform = "Uber"
        )
        assertNotNull(finishedResult)
        assertTrue(finishedResult!!.isSuccess)
        assertEquals(idA, finishedResult.getOrNull()?.trip?.id)

        // Reconstruct queue from Room: B is prioritized first, still ACTIVO (NOT auto-started!)
        val activeAfterFinish = TripLifecycle.activeTrips(repo.getActiveTripRows())
        assertEquals(listOf(idB, idC), activeAfterFinish.map { it.id })
        assertEquals(OfferState.ACTIVO.name, activeAfterFinish.first().state)
    }

    @Test
    fun completionTargetIgnoresSamePlatformQueuedTripAndUsesExactInProgressIdentity() {
        val current = TripRecord(
            id = 101L,
            platform = "Uber",
            state = OfferState.EN_CURSO.name,
            offerId = "uber-current-offer",
            hubOfferId = "uber-current-hub"
        )
        val queued = TripRecord(
            id = 102L,
            platform = "Uber",
            state = OfferState.ACTIVO.name,
            offerId = "uber-next-offer",
            hubOfferId = "uber-next-hub"
        )

        val target = TripLifecycle.singleInProgressTripForPlatform(
            listOf(queued, current),
            "Uber"
        )
        assertNotNull(target)
        assertEquals(current.id, target?.id)
        assertEquals(current.hubOfferId, target?.hubOfferId)

        // Dos viajes EN_CURSO no permiten adivinar cuál corresponde a la pantalla.
        val otherInProgress = current.copy(id = 103L, offerId = "uber-other")
        assertNull(
            TripLifecycle.singleInProgressTripForPlatform(
                listOf(current, otherInProgress, queued),
                "Uber"
            )
        )
        // Un viaje ACTIVO en espera nunca es objetivo de una pantalla de fin.
        assertNull(TripLifecycle.singleInProgressTripForPlatform(listOf(queued), "Uber"))
    }

    @Test
    fun genericCompletionNeverFinalizesAnAcceptedQueuedTrip() = runBlocking {
        val now = System.currentTimeMillis()
        val queuedId = repo.saveDetectedOffer(
            TripRecord(
                platform = "Uber",
                grossFare = 5100.0,
                origin = "Centro",
                destination = "Aeropuerto",
                hubOfferId = "queued-only-uber",
                timestamp = now
            )
        )
        repo.transitionTrip(queuedId, OfferState.ACTIVO.name, isManual = true)

        // Una pantalla/acción genérica de fin no puede convertir ACTIVO en FINALIZADO.
        // Este camino de repositorio solo puede cerrar con un importe cobrado
        // explícitamente confirmado por el conductor.
        val result = repo.finalizeLatestActiveTrip(
            actualCollectedFare = 4000.0,
            platform = "Uber"
        )
        assertNull(result)
        assertEquals(OfferState.ACTIVO.name, db.tripDao().getTripById(queuedId)?.state)
    }

    @Test
    fun genericCompletionFinalizesOnlyTheInProgressTripAndKeepsSamePlatformQueue() = runBlocking {
        val now = System.currentTimeMillis()
        val inProgressId = repo.saveDetectedOffer(
            TripRecord(platform = "Uber", grossFare = 4000.0, hubOfferId = "current-uber", timestamp = now)
        )
        repo.transitionTrip(inProgressId, OfferState.ACTIVO.name, isManual = true)
        repo.transitionTrip(inProgressId, OfferState.EN_CURSO.name, allowCorrection = true)

        val queuedId = repo.saveDetectedOffer(
            TripRecord(platform = "Uber", grossFare = 6000.0, hubOfferId = "next-uber", timestamp = now + 1)
        )
        repo.transitionTrip(queuedId, OfferState.ACTIVO.name, isManual = true)

        // Simula que el conductor ya confirmó el cobro por el importe ofrecido.
        // Sin importe confirmado, finalizeLatestActiveTrip debe devolver null.
        val result = repo.finalizeLatestActiveTrip(
            actualCollectedFare = 4000.0,
            platform = "Uber"
        )
        assertNotNull(result)
        assertEquals(inProgressId, result?.getOrNull()?.trip?.id)
        assertEquals(OfferState.FINALIZADO.name, db.tripDao().getTripById(inProgressId)?.state)
        assertEquals(OfferState.ACTIVO.name, db.tripDao().getTripById(queuedId)?.state)
    }

    @Test
    fun staleSignalsAreRejectedAndLongWaitingTripStartsWithFreshPostFinishEvidence() = runBlocking {
        val fiveHoursAgo = System.currentTimeMillis() - (5 * 60 * 60 * 1000L)
        val idA = repo.saveDetectedOffer(
            TripRecord(
                platform = "Uber",
                grossFare = 3800.0,
                hubOfferId = "stale-a",
                timestamp = fiveHoursAgo
            )
        )
        repo.transitionTrip(idA, OfferState.EN_CURSO.name, allowCorrection = true)

        val idB = repo.saveDetectedOffer(
            TripRecord(
                platform = "Uber",
                grossFare = 5100.0,
                hubOfferId = "stale-b",
                timestamp = fiveHoursAgo + 5_000L
            )
        )
        repo.transitionTrip(idB, OfferState.ACTIVO.name, allowCorrection = true)

        val navText = "Uber Driver\nEn camino al punto de recogida\nContactar al pasajero"
        val tNow = System.currentTimeMillis()

        // While A is EN_CURSO on Uber, navigation signal MUST NOT start B
        assertFalse(hubEngine.markFirstAssignedTripInProgress(HubPlatform.UBER, "screen:en camino", tNow))
        assertEquals(OfferState.ACTIVO.name, db.tripDao().getTripById(idB)!!.state)

        // Finish A and record finish timestamp
        repo.transitionTrip(idA, OfferState.FINALIZADO.name, collectedFare = 3800.0, allowCorrection = true)
        val finishTs = tNow + 10_000L
        CaptureDispatcher.recordTripFinished(HubPlatform.UBER, finishTs)

        // 1) Signal captured BEFORE finishTs MUST be rejected
        assertFalse(CaptureDispatcher.isSignalSubsequentToFinish(HubPlatform.UBER, finishTs - 1L))
        assertNull(
            CaptureDispatcher.detectInProgressScreen(
                sourcePackage = "com.ubercab.driver",
                screenText = navText,
                signalTimestamp = finishTs - 500L
            )
        )
        assertFalse(hubEngine.markFirstAssignedTripInProgress(HubPlatform.UBER, "screen:before", finishTs - 1L))
        assertEquals(OfferState.ACTIVO.name, db.tripDao().getTripById(idB)!!.state)

        // 2) Signal captured EXACTLY AT finishTs MUST also be rejected (strict > required, never >=)
        assertFalse(CaptureDispatcher.isSignalSubsequentToFinish(HubPlatform.UBER, finishTs))
        assertNull(
            CaptureDispatcher.detectInProgressScreen(
                sourcePackage = "com.ubercab.driver",
                screenText = navText,
                signalTimestamp = finishTs
            )
        )
        assertFalse(hubEngine.markFirstAssignedTripInProgress(HubPlatform.UBER, "screen:equal", finishTs))
        assertEquals(OfferState.ACTIVO.name, db.tripDao().getTripById(idB)!!.state)

        // 3) Delayed AccessibilityEvent captured before finishTs but processed after finishTs MUST still be rejected
        val delayedEventCapturedAt = com.example.domain.TripOfferAccessibilityService.resolveEventCaptureTimestamp(
            eventTimeUptimeMs = 10_000L,
            nowUptimeMs = 10_400L,
            nowWallMs = finishTs + 200L // processing happens 200ms after close, but capture was 200ms before close
        )
        assertEquals(finishTs - 200L, delayedEventCapturedAt)
        assertFalse(CaptureDispatcher.isSignalSubsequentToFinish(HubPlatform.UBER, delayedEventCapturedAt))
        assertNull(
            CaptureDispatcher.detectInProgressScreen(
                sourcePackage = "com.ubercab.driver",
                screenText = navText,
                signalTimestamp = delayedEventCapturedAt
            )
        )
        assertFalse(hubEngine.markFirstAssignedTripInProgress(HubPlatform.UBER, "screen:delayed", delayedEventCapturedAt))
        assertEquals(OfferState.ACTIVO.name, db.tripDao().getTripById(idB)!!.state)

        // 4) Fresh signal captured STRICTLY AFTER finishTs starts B even though B was created 5 hours ago
        assertTrue(CaptureDispatcher.isSignalSubsequentToFinish(HubPlatform.UBER, finishTs + 1L))
        val freshObs = CaptureDispatcher.detectInProgressScreen(
            sourcePackage = "com.ubercab.driver",
            screenText = navText,
            signalTimestamp = finishTs + 1L
        )
        assertNotNull(freshObs)
        assertTrue(hubEngine.markFirstAssignedTripInProgress(HubPlatform.UBER, freshObs!!.evidence, finishTs + 1L))
        assertEquals(OfferState.EN_CURSO.name, db.tripDao().getTripById(idB)!!.state)
        val promotedSnapshot = TripLifecycle.activeTrips(repo.getActiveTripRows())
        assertEquals(idB, TripLifecycle.selectActiveTrip(promotedSnapshot)?.id)
    }

    @Test
    fun invalidFutureAndDeepSleepEventTimestampsAreRejectedByMonotonicCoherence() = runBlocking {
        val baseWall = 1_700_000_000_000L
        val idA = repo.saveDetectedOffer(
            TripRecord(
                platform = "Uber",
                grossFare = 4100.0,
                hubOfferId = "sleep-a",
                timestamp = baseWall - 120_000L
            )
        )
        repo.transitionTrip(idA, OfferState.EN_CURSO.name, allowCorrection = true)

        val idB = repo.saveDetectedOffer(
            TripRecord(
                platform = "Uber",
                grossFare = 5400.0,
                hubOfferId = "sleep-b",
                timestamp = baseWall - 60_000L
            )
        )
        repo.transitionTrip(idB, OfferState.ACTIVO.name, allowCorrection = true)

        // Finalize A at wall=baseWall, monotonic uptime=50_000ms
        repo.transitionTrip(idA, OfferState.FINALIZADO.name, collectedFare = 4100.0, allowCorrection = true)
        val finishWallMs = baseWall
        val finishUptimeMs = 50_000L
        CaptureDispatcher.recordTripFinished(
            platform = HubPlatform.UBER,
            timestamp = finishWallMs,
            uptimeTimestamp = finishUptimeMs
        )
        assertEquals(finishWallMs, CaptureDispatcher.getLastFinishedTimestamp(HubPlatform.UBER))
        assertEquals(finishUptimeMs, CaptureDispatcher.getLastFinishedUptime(HubPlatform.UBER))

        val navText = "Uber Driver\nEn camino al punto de recogida\nContactar al pasajero"

        // Case 1: eventTime == 0 -> returns 0L (never current processing time) and is rejected
        val zeroResolved = com.example.domain.TripOfferAccessibilityService.resolveEventCaptureTimestamp(
            eventTimeUptimeMs = 0L,
            nowUptimeMs = 60_000L,
            nowWallMs = finishWallMs + 30_000L
        )
        assertEquals(0L, zeroResolved)
        assertFalse(CaptureDispatcher.isSignalSubsequentToFinish(HubPlatform.UBER, zeroResolved, 0L))
        assertNull(CaptureDispatcher.detectInProgressScreen("com.ubercab.driver", navText, zeroResolved, 0L))
        assertFalse(hubEngine.markFirstAssignedTripInProgress(HubPlatform.UBER, "screen:zero", zeroResolved, 0L))
        assertEquals(OfferState.ACTIVO.name, db.tripDao().getTripById(idB)!!.state)

        // Case 2: eventTime < 0 (negative) -> returns 0L and is rejected (also if uptime <= 0 directly)
        val negativeResolved = com.example.domain.TripOfferAccessibilityService.resolveEventCaptureTimestamp(
            eventTimeUptimeMs = -250L,
            nowUptimeMs = 60_000L,
            nowWallMs = finishWallMs + 30_000L
        )
        assertEquals(0L, negativeResolved)
        assertFalse(CaptureDispatcher.isSignalSubsequentToFinish(HubPlatform.UBER, finishWallMs + 5_000L, -250L))
        assertNull(CaptureDispatcher.detectInProgressScreen("com.ubercab.driver", navText, negativeResolved, -250L))
        assertFalse(hubEngine.markFirstAssignedTripInProgress(HubPlatform.UBER, "screen:negative", negativeResolved, -250L))
        assertEquals(OfferState.ACTIVO.name, db.tripDao().getTripById(idB)!!.state)

        // Case 3: eventTime > nowUptimeMs (future uptime) -> returns 0L and is rejected
        val futureResolved = com.example.domain.TripOfferAccessibilityService.resolveEventCaptureTimestamp(
            eventTimeUptimeMs = 75_000L,
            nowUptimeMs = 60_000L,
            nowWallMs = finishWallMs + 30_000L
        )
        assertEquals(0L, futureResolved)
        assertFalse(CaptureDispatcher.isSignalSubsequentToFinish(HubPlatform.UBER, futureResolved, 75_000L))
        assertNull(CaptureDispatcher.detectInProgressScreen("com.ubercab.driver", navText, futureResolved, 75_000L))
        assertFalse(hubEngine.markFirstAssignedTripInProgress(HubPlatform.UBER, "screen:future", futureResolved, 75_000L))
        assertEquals(OfferState.ACTIVO.name, db.tripDao().getTripById(idB)!!.state)

        // Case 4: Monotonic eventTime strictly BEFORE close (49_900 < 50_000)
        assertFalse(CaptureDispatcher.isSignalSubsequentToFinish(HubPlatform.UBER, finishWallMs - 100L, 49_900L))
        assertNull(CaptureDispatcher.detectInProgressScreen("com.ubercab.driver", navText, finishWallMs - 100L, 49_900L))

        // Case 5: Monotonic eventTime EQUAL to close (50_000 == 50_000), even if wallTs > finishWallMs
        assertFalse(CaptureDispatcher.isSignalSubsequentToFinish(HubPlatform.UBER, finishWallMs + 100L, 50_000L))
        assertNull(CaptureDispatcher.detectInProgressScreen("com.ubercab.driver", navText, finishWallMs + 100L, 50_000L))

        // Case 6: Deep sleep coherence:
        // Event captured BEFORE close (uptime=49_900 <= 50_000). Device enters deep sleep for 10 min:
        // wall clock jumps +600_000ms while uptime pauses and resumes at 50_500ms.
        // Projected wall clock looks post-close (finishWallMs + 599_400 > finishWallMs),
        // yet monotonic clock comparison rejects it because 49_900 <= 50_000!
        val postSleepNowUptime = 50_500L
        val postSleepNowWall = finishWallMs + 600_000L
        val preCloseUptime = 49_900L
        val projectedWall = com.example.domain.TripOfferAccessibilityService.resolveEventCaptureTimestamp(
            eventTimeUptimeMs = preCloseUptime,
            nowUptimeMs = postSleepNowUptime,
            nowWallMs = postSleepNowWall
        )
        assertTrue(projectedWall > finishWallMs)
        assertFalse(CaptureDispatcher.isSignalSubsequentToFinish(HubPlatform.UBER, projectedWall, preCloseUptime))
        assertNull(CaptureDispatcher.detectInProgressScreen("com.ubercab.driver", navText, projectedWall, preCloseUptime))
        assertFalse(hubEngine.markFirstAssignedTripInProgress(HubPlatform.UBER, "screen:deep_sleep_stale", projectedWall, preCloseUptime))
        assertEquals(OfferState.ACTIVO.name, db.tripDao().getTripById(idB)!!.state)

        // Case 7: Fresh event captured STRICTLY AFTER close on both clocks (uptime=50_001 > 50_000) -> starts B
        val freshUptime = 50_001L
        val freshProjectedWall = com.example.domain.TripOfferAccessibilityService.resolveEventCaptureTimestamp(
            eventTimeUptimeMs = freshUptime,
            nowUptimeMs = 50_500L,
            nowWallMs = postSleepNowWall
        )
        assertTrue(freshProjectedWall > finishWallMs)
        val validObs = CaptureDispatcher.detectInProgressScreen(
            sourcePackage = "com.ubercab.driver",
            screenText = navText,
            signalTimestamp = freshProjectedWall,
            signalUptimeMs = freshUptime
        )
        assertNotNull(validObs)
        assertTrue(
            hubEngine.markFirstAssignedTripInProgress(
                platform = HubPlatform.UBER,
                evidence = validObs!!.evidence,
                signalTimestamp = freshProjectedWall,
                signalUptimeMs = freshUptime
            )
        )
        assertEquals(OfferState.EN_CURSO.name, db.tripDao().getTripById(idB)!!.state)
    }

    @Test
    fun inProgressBubbleOpensEditableFinishModalAndPreservesFareCorrection() {
        val activeEnCurso = TripRecord(
            id = 77L,
            platform = "DiDi",
            grossFare = 4500.0,
            origin = "Centro",
            destination = "Aeropuerto",
            state = OfferState.EN_CURSO.name,
            offerState = OfferState.EN_CURSO.name,
            stateUpdatedAt = System.currentTimeMillis() - 60_000L
        )

        var finalizedTrip: TripRecord? = null
        var finalizedFare: Double? = null
        var overlayVisibleEvents = mutableListOf<Boolean>()

        val hubView = UnifiedFloatingHubView(
            context = context,
            onDragDelta = { _, _ -> },
            onDragFinished = {},
            onToggleMinimized = {},
            onAcceptOffer = {},
            onDismissOffer = {},
            onSelectActiveTrip = {},
            onFinalizeTrip = { trip, fare ->
                finalizedTrip = trip
                finalizedFare = fare
            },
            onNotAssignedTrip = {},
            onCancelTrip = {},
            onOpenGps = {},
            onOpenAppTrips = {},
            onFinishOverlayVisibilityChanged = { visible -> overlayVisibleEvents.add(visible) }
        )

        try {
            hubView.renderState(
                offer = null,
                offerSeconds = 0,
                activeTrips = listOf(activeEnCurso),
                selectedTrip = activeEnCurso,
                config = DriverConfig(),
                minimized = false,
                testPreview = false
            )

            // Bubble shows with FINALIZAR button
            val bubble = hubView.findViewWithTag<View>(UnifiedFloatingHubView.TAG_IN_PROGRESS_BUBBLE)
            assertNotNull(bubble)
            val finalizeBtn = hubView.findViewWithTag<TextView>(UnifiedFloatingHubView.TAG_FINALIZE_TRIP_BTN)
            assertNotNull(finalizeBtn)
            assertEquals("FINALIZAR VIAJE", finalizeBtn.text.toString())

            // Tap FINALIZAR -> opens FinishTripOverlay modal with preloaded fare
            finalizeBtn.performClick()
            val finishOverlay = hubView.findViewWithTag<View>(UnifiedFloatingHubView.TAG_FINISH_OVERLAY)
            assertNotNull(finishOverlay)
            assertTrue(overlayVisibleEvents.last())

            val fareInput = hubView.findViewWithTag<EditText>(UnifiedFloatingHubView.TAG_FINISH_DIALOG_FARE_INPUT)
            assertNotNull(fareInput)
            assertEquals("4500", fareInput.text.toString())

            // Tap VOLVER -> returns to bubble without finalizing
            hubView.findViewWithTag<View>(UnifiedFloatingHubView.TAG_FINISH_DIALOG_CANCEL_BTN).performClick()
            assertNull(finalizedTrip)
            assertNotNull(hubView.findViewWithTag<View>(UnifiedFloatingHubView.TAG_IN_PROGRESS_BUBBLE))
            assertFalse(overlayVisibleEvents.last())

            // Tap FINALIZAR again, edit collected fare to 5250, confirm
            hubView.findViewWithTag<View>(UnifiedFloatingHubView.TAG_FINALIZE_TRIP_BTN).performClick()
            val inputAgain = hubView.findViewWithTag<EditText>(UnifiedFloatingHubView.TAG_FINISH_DIALOG_FARE_INPUT)
            inputAgain.setText("5250")
            hubView.findViewWithTag<View>(UnifiedFloatingHubView.TAG_FINISH_DIALOG_CONFIRM_BTN).performClick()

            assertEquals(77L, finalizedTrip?.id)
            assertEquals(5250.0, finalizedFare ?: -1.0, 0.01)
            assertFalse(overlayVisibleEvents.last())
        } finally {
            hubView.destroyView()
        }
    }

    @Test
    fun notAssignedActionExcludesTripFromCompletedStatsAndRevenue() = runBlocking {
        val id = repo.saveDetectedOffer(
            TripRecord(
                platform = "Cabify",
                grossFare = 7000.0,
                distanceKm = 8.5,
                hubOfferId = "not-assigned-1"
            )
        )
        repo.transitionTrip(id, OfferState.ACTIVO.name, isManual = true)
        val res = repo.transitionTrip(id, OfferState.NO_ASIGNADA.name, isManual = true, allowCorrection = true)
        assertTrue(res.isSuccess)

        val all = repo.getAllTripsList()
        val completed = all.filter { TripLifecycle.countsAsCompleted(it.state) }
        val active = TripLifecycle.activeTrips(all)
        val totalRevenue = completed.sumOf { it.actualCollectedFare ?: it.grossFare }

        assertTrue(completed.isEmpty())
        assertTrue(active.isEmpty())
        assertEquals(0.0, totalRevenue, 0.001)
    }
}
