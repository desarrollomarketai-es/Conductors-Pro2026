package com.example.hub

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.LocationManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.PreferencesManager
import com.example.data.model.TripRecord
import com.example.data.repository.TripRepository
import com.example.domain.TripLocationTrackingService
import com.example.domain.geo.CoordinatorAction
import com.example.domain.geo.TripLocationCoordinator
import com.example.domain.geo.TripLocationStatus
import com.example.domain.geo.TripLocationTrackingState
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StageBLocationTrackingTest {

    private lateinit var context: Application
    private lateinit var db: AppDatabase
    private lateinit var repo: TripRepository
    private lateinit var prefs: PreferencesManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("driver_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        prefs = PreferencesManager.getInstance(context)
        prefs.setGpsRecordingEnabled(false)
        prefs.setGpsTrackingPaused(false)
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = TripRepository(db)
        TripLocationTrackingState.reset(TripLocationStatus.STOPPED)
    }

    @After
    fun tearDown() {
        db.close()
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            AppDatabase.getDatabase(context).clearAllTables()
        }
        TripLocationTrackingState.reset(TripLocationStatus.STOPPED)
    }

    @Test
    fun defaultConsentIsOff_andNeverStartsWithoutConsent() = runBlocking {
        val freshPrefs = PreferencesManager(context)
        assertFalse("GPS debe arrancar desactivado por defecto", freshPrefs.getGpsRecordingEnabled())
        assertFalse("La pausa debe arrancar en false", freshPrefs.isGpsTrackingPaused())

        val coordinator = TripLocationCoordinator(repo)
        val activeTrip = TripRecord(id = 1L, platform = "Uber", state = "EN_CURSO", offerState = "EN_CURSO")
        val decision = coordinator.evaluate(
            allTrips = listOf(activeTrip),
            consentEnabled = false,
            paused = false,
            hasPermission = true,
            hasProvider = true
        )
        assertEquals(CoordinatorAction.STOP_SERVICE, decision.action)
        assertEquals(TripLocationStatus.STOPPED, decision.status)
    }

    @Test
    fun validateFix_rejectsInvalidZeroNanInfinityAndExcessiveAccuracy() {
        val now = 1_700_000_000_000L
        assertFalse(TripLocationCoordinator.validateFix(0.0, 0.0, 5f, now))
        assertFalse(TripLocationCoordinator.validateFix(Double.NaN, -58.38, 5f, now))
        assertFalse(TripLocationCoordinator.validateFix(-34.60, Double.POSITIVE_INFINITY, 5f, now))
        assertFalse(TripLocationCoordinator.validateFix(91.0, -58.38, 5f, now))
        assertFalse(TripLocationCoordinator.validateFix(-34.60, -181.0, 5f, now))
        assertFalse(TripLocationCoordinator.validateFix(-34.60, -58.38, -1f, now))
        assertFalse(TripLocationCoordinator.validateFix(-34.60, -58.38, 400f, now))
        assertFalse(TripLocationCoordinator.validateFix(-34.60, -58.38, 5f, 0L))

        assertTrue(TripLocationCoordinator.validateFix(-34.6037, -58.3816, 8f, now))
        assertTrue(TripLocationCoordinator.validateFix(-34.6037, -58.3816, 0f, now))
        assertTrue(TripLocationCoordinator.validateFix(-34.6037, -58.3816, 250f, now))

        // Una ubicación almacenada antes del viaje o con reloj futuro no debe
        // contaminar el primer tramo GPS cuando Android reinicia el proveedor.
        val current = now + 300_000L
        assertFalse(
            TripLocationCoordinator.validateFix(
                -34.6037, -58.3816, 8f, now, nowMillis = current
            )
        )
        assertFalse(
            TripLocationCoordinator.validateFix(
                -34.6037, -58.3816, 8f,
                current + TripLocationCoordinator.MAX_FUTURE_FIX_SKEW_MS + 1L,
                nowMillis = current
            )
        )
        assertTrue(
            TripLocationCoordinator.validateFix(
                -34.6037, -58.3816, 8f, current - 30_000L, nowMillis = current
            )
        )
    }

    @Test
    fun coordinator_rejectsCachedLocationOlderThanTwoMinutes_butKeepsFreshFix() = runBlocking {
        val now = System.currentTimeMillis()
        val tripId = db.tripDao().insertTrip(
            TripRecord(
                timestamp = now,
                platform = "Uber",
                state = "EN_CURSO",
                offerState = "EN_CURSO",
                wasAccepted = true,
                offerId = "b-stale-location"
            )
        )
        val coordinator = TripLocationCoordinator(repo)
        assertEquals(
            CoordinatorAction.START_RECORDING,
            coordinator.evaluate(repo.getAllTripsList(), true, false, true, true).action
        )

        assertFalse(
            coordinator.recordFix(
                tripId, -34.6037, -58.3816, 8f,
                now - 180_000L, true, false, nowMillis = now
            )
        )
        assertTrue(
            coordinator.recordFix(
                tripId, -34.6038, -58.3817, 8f,
                now - 10_000L, true, false, nowMillis = now
            )
        )
        assertEquals(1, repo.routePointsForTrip(tripId).size)
    }

    @Test
    fun coordinator_bindsPointsToActiveTrip_switchesCleanlyWithoutMixingRoutes_andBackfillsRealCoords() = runBlocking {
        val now = 1_700_000_000_000L
        val uberId = db.tripDao().insertTrip(
            TripRecord(
                timestamp = now,
                platform = "Uber",
                grossFare = 5000.0,
                origin = "Obelisco",
                destination = "Palermo",
                state = "EN_CURSO",
                offerState = "EN_CURSO",
                wasAccepted = true,
                offerId = "b-uber-1"
            )
        )
        val didiId = db.tripDao().insertTrip(
            TripRecord(
                timestamp = now + 10_000L,
                platform = "DiDi",
                grossFare = 4200.0,
                origin = "Belgrano",
                destination = "Núñez",
                state = "ACTIVO",
                offerState = "ACTIVO",
                wasAccepted = true,
                assignedAt = now + 10_000L,
                offerId = "b-didi-1"
            )
        )

        val coordinator = TripLocationCoordinator(repo)
        val initialDecision = coordinator.evaluate(
            allTrips = repo.getAllTripsList(),
            consentEnabled = true,
            paused = false,
            hasPermission = true,
            hasProvider = true
        )
        assertEquals(CoordinatorAction.START_RECORDING, initialDecision.action)
        assertEquals(uberId, initialDecision.activeTrip?.id)

        // Guarda 2 puntos reales + 1 inválido (0,0) para Uber
        assertTrue(coordinator.recordFix(uberId, -34.6037, -58.3816, 7f, now + 1_000L, true, false, "gps"))
        assertFalse(coordinator.recordFix(uberId, 0.0, 0.0, 7f, now + 2_000L, true, false, "gps"))
        // Punto dirigido al viaje equivocado (DiDi) mientras Uber está activo -> debe rechazarse
        assertFalse(coordinator.recordFix(didiId, -34.5600, -58.4500, 7f, now + 3_000L, true, false, "gps"))
        assertTrue(coordinator.recordFix(uberId, -34.5889, -58.4306, 6f, now + 4_000L, true, false, "gps"))

        // Finaliza Uber. DiDi sigue solamente ACEPTADO (ACTIVO): todavía no
        // debe grabar GPS hasta que la app externa confirme su inicio real.
        repo.transitionTrip(uberId, "FINALIZADO", isManual = false, note = "Fin Uber")
        val waitingDecision = coordinator.evaluate(
            allTrips = repo.getAllTripsList(),
            consentEnabled = true,
            paused = false,
            hasPermission = true,
            hasProvider = true
        )
        assertEquals(CoordinatorAction.WAIT_FOR_TRIP_START_KEEP_NOTIFICATION, waitingDecision.action)
        assertEquals(TripLocationStatus.WAITING_TRIP, waitingDecision.status)
        assertEquals(uberId, waitingDecision.previousTripIdToFinalize)
        assertEquals(0, repo.routePointsForTrip(didiId).size)

        // La app externa confirma pasivamente el inicio de DiDi: recién ahora
        // comienza una ruta independiente para ese viaje.
        repo.transitionTrip(didiId, "EN_CURSO", isManual = false, note = "Inicio DiDi")
        val switchDecision = coordinator.evaluate(
            allTrips = repo.getAllTripsList(),
            consentEnabled = true,
            paused = false,
            hasPermission = true,
            hasProvider = true
        )
        assertEquals(CoordinatorAction.START_RECORDING, switchDecision.action)
        assertEquals(0L, switchDecision.previousTripIdToFinalize)
        assertEquals(didiId, switchDecision.activeTrip?.id)

        // Verifica que Uber conservó sus 2 puntos y completó origen/destino reales
        val uberPoints = repo.routePointsForTrip(uberId)
        assertEquals(2, uberPoints.size)
        val uberFinal = db.tripDao().getTripById(uberId)!!
        assertTrue(uberFinal.routeRecorded)
        assertEquals(-34.6037, uberFinal.originLat, 0.0001)
        assertEquals(-58.3816, uberFinal.originLng, 0.0001)
        assertEquals(-34.5889, uberFinal.destinationLat, 0.0001)
        assertEquals(-58.4306, uberFinal.destinationLng, 0.0001)

        // Guarda 1 punto real para DiDi y verifica que no se mezcló con Uber
        assertTrue(coordinator.recordFix(didiId, -34.5610, -58.4560, 9f, now + 20_000L, true, false, "network"))
        assertFalse(coordinator.recordFix(uberId, -34.5999, -58.4111, 6f, now + 21_000L, true, false, "gps"))

        val didiPoints = repo.routePointsForTrip(didiId)
        assertEquals(1, didiPoints.size)
        assertEquals("NETWORK", didiPoints.first().source)
        assertEquals(2, repo.routePointsForTrip(uberId).size)

        // Con 1 solo punto real en DiDi, completa origen pero NO inventa destino
        val didiRow = db.tripDao().getTripById(didiId)!!
        assertEquals(-34.5610, didiRow.originLat, 0.0001)
        assertEquals(0.0, didiRow.destinationLat, 0.0001)
    }

    @Test
    fun coordinator_doesNotGuessWhenRoomContainsMultipleInProgressTrips() = runBlocking {
        val now = 1_700_000_000_000L
        db.tripDao().insertTrip(
            TripRecord(timestamp = now, platform = "Uber", state = "EN_CURSO", offerState = "EN_CURSO", wasAccepted = true, offerId = "amb-uber")
        )
        db.tripDao().insertTrip(
            TripRecord(timestamp = now + 1_000L, platform = "Uber", state = "EN_CURSO", offerState = "EN_CURSO", wasAccepted = true, offerId = "amb-uber-2")
        )

        val coordinator = TripLocationCoordinator(repo)
        val decision = coordinator.evaluate(repo.getAllTripsList(), true, false, true, true)

        assertEquals(CoordinatorAction.AMBIGUOUS_ACTIVE_TRIPS_KEEP_NOTIFICATION, decision.action)
        assertEquals(TripLocationStatus.WAITING_TRIP, decision.status)
        assertEquals(0L, coordinator.currentTripId)
        assertEquals(0L, decision.previousTripIdToFinalize)
        assertTrue(decision.message.orEmpty().contains("más de un viaje"))
    }

    @Test
    fun coordinatorKeepsAlreadyRecordingTripWhenAnotherInProgressRowAppears() = runBlocking {
        val now = 1_700_000_000_000L
        val originalId = db.tripDao().insertTrip(
            TripRecord(timestamp = now, platform = "Uber", state = "EN_CURSO", offerState = "EN_CURSO", wasAccepted = true, offerId = "keep-uber")
        )
        val coordinator = TripLocationCoordinator(repo)
        val initial = coordinator.evaluate(repo.getAllTripsList(), true, false, true, true)
        assertEquals(originalId, initial.activeTrip?.id)

        db.tripDao().insertTrip(
            TripRecord(timestamp = now + 1_000L, platform = "Uber", state = "EN_CURSO", offerState = "EN_CURSO", wasAccepted = true, offerId = "unexpected-second")
        )
        val ambiguous = coordinator.evaluate(repo.getAllTripsList(), true, false, true, true)

        assertEquals(CoordinatorAction.START_RECORDING, ambiguous.action)
        assertEquals(originalId, ambiguous.activeTrip?.id)
        assertEquals(originalId, coordinator.currentTripId)
        assertEquals(0L, ambiguous.previousTripIdToFinalize)
    }

    @Test
    fun coordinator_doesNotRecordAcceptedTripUntilItActuallyStarts() = runBlocking {
        val now = 1_700_000_000_000L
        val acceptedId = db.tripDao().insertTrip(
            TripRecord(
                timestamp = now,
                platform = "DiDi",
                state = "ACTIVO",
                offerState = "ACTIVO",
                wasAccepted = true,
                assignedAt = now,
                offerId = "b-waiting-didi"
            )
        )
        val coordinator = TripLocationCoordinator(repo)
        val waiting = coordinator.evaluate(repo.getAllTripsList(), true, false, true, true)

        assertEquals(CoordinatorAction.WAIT_FOR_TRIP_START_KEEP_NOTIFICATION, waiting.action)
        assertEquals(TripLocationStatus.WAITING_TRIP, waiting.status)
        assertEquals(0L, coordinator.currentTripId)
        assertFalse(coordinator.recordFix(acceptedId, -34.6037, -58.3816, 5f, now + 1_000L, true, false))
        assertTrue(repo.routePointsForTrip(acceptedId).isEmpty())

        repo.transitionTrip(acceptedId, "EN_CURSO", isManual = false, note = "Inicio detectado")
        val started = coordinator.evaluate(repo.getAllTripsList(), true, false, true, true)
        assertEquals(CoordinatorAction.START_RECORDING, started.action)
        assertEquals(acceptedId, started.activeTrip?.id)
        assertTrue(coordinator.recordFix(acceptedId, -34.6037, -58.3816, 5f, now + 2_000L, true, false))
        assertEquals(1, repo.routePointsForTrip(acceptedId).size)
    }

    @Test
    fun coordinator_neverOverwritesExistingValidOriginOrDestination() = runBlocking {
        val now = 1_700_000_000_000L
        val tripId = db.tripDao().insertTrip(
            TripRecord(
                timestamp = now,
                platform = "Cabify",
                originLat = -34.6000,
                originLng = -58.4000,
                destinationLat = -34.6200,
                destinationLng = -58.3700,
                state = "EN_CURSO",
                offerState = "EN_CURSO",
                wasAccepted = true,
                offerId = "b-cab-1"
            )
        )
        val coordinator = TripLocationCoordinator(repo)
        coordinator.evaluate(repo.getAllTripsList(), true, false, true, true)
        assertTrue(coordinator.recordFix(tripId, -34.5500, -58.4500, 5f, now + 1_000L, true, false))
        assertTrue(coordinator.recordFix(tripId, -34.5400, -58.4600, 5f, now + 2_000L, true, false))
        coordinator.finalizeCurrentTripMissingCoords()

        val after = db.tripDao().getTripById(tripId)!!
        assertEquals(-34.6000, after.originLat, 0.0001)
        assertEquals(-58.4000, after.originLng, 0.0001)
        assertEquals(-34.6200, after.destinationLat, 0.0001)
        assertEquals(-58.3700, after.destinationLng, 0.0001)
        assertEquals(2, repo.routePointsForTrip(tripId).size)
    }

    @Test
    fun coordinator_skipsDuplicateConsecutiveFix_andRespectsPause() = runBlocking {
        val now = 1_700_000_000_000L
        val tripId = db.tripDao().insertTrip(
            TripRecord(
                timestamp = now,
                platform = "Uber",
                state = "EN_CURSO",
                offerState = "EN_CURSO",
                wasAccepted = true,
                offerId = "b-dup-1"
            )
        )
        val coordinator = TripLocationCoordinator(repo)
        coordinator.evaluate(repo.getAllTripsList(), true, false, true, true)

        assertTrue(coordinator.recordFix(tripId, -34.6037, -58.3816, 6f, now + 1_000L, true, false))
        assertFalse(coordinator.recordFix(tripId, -34.6037, -58.3816, 6f, now + 1_000L, true, false))
        assertFalse(coordinator.recordFix(tripId, -34.6040, -58.3820, 6f, now + 2_000L, true, true))
        assertEquals(1, repo.routePointsForTrip(tripId).size)

        val pauseDecision = coordinator.evaluate(repo.getAllTripsList(), true, true, true, true)
        assertEquals(CoordinatorAction.PAUSE_KEEP_NOTIFICATION, pauseDecision.action)
        assertEquals(TripLocationStatus.PAUSED, pauseDecision.status)
    }

    @Test
    fun coordinator_discardsOutOfOrderGpsCallbacks_withoutCorruptingRouteChronology() = runBlocking {
        val now = 1_700_000_000_000L
        val tripId = db.tripDao().insertTrip(
            TripRecord(
                timestamp = now,
                platform = "Uber",
                state = "EN_CURSO",
                offerState = "EN_CURSO",
                wasAccepted = true,
                offerId = "b-out-of-order-gps"
            )
        )
        val coordinator = TripLocationCoordinator(repo)
        coordinator.evaluate(repo.getAllTripsList(), true, false, true, true)

        assertTrue(coordinator.recordFix(tripId, -34.6037, -58.3816, 6f, now + 10_000L, true, false))
        // Un callback atrasado no debe insertarse detrás del punto más nuevo.
        assertFalse(coordinator.recordFix(tripId, -34.6040, -58.3820, 6f, now + 5_000L, true, false))
        assertTrue(coordinator.recordFix(tripId, -34.6050, -58.3830, 6f, now + 15_000L, true, false))

        val points = repo.routePointsForTrip(tripId)
        assertEquals(2, points.size)
        assertTrue(points.zipWithNext().all { (a, b) -> a.recordedAt < b.recordedAt })
    }

    @Test
    fun coordinator_recoversLastPersistedFixAfterProcessRestart_withoutDuplicatingIt() = runBlocking {
        val now = 1_700_000_000_000L
        val tripId = db.tripDao().insertTrip(
            TripRecord(
                timestamp = now,
                platform = "Uber",
                state = "EN_CURSO",
                offerState = "EN_CURSO",
                wasAccepted = true,
                offerId = "b-restart-gps"
            )
        )
        val firstProcess = TripLocationCoordinator(repo)
        assertEquals(
            CoordinatorAction.START_RECORDING,
            firstProcess.evaluate(repo.getAllTripsList(), true, false, true, true).action
        )
        assertTrue(firstProcess.recordFix(tripId, -34.6037, -58.3816, 6f, now + 1_000L, true, false))

        // Simula muerte/recreación del proceso: el segundo coordinador debe
        // recuperar el último punto desde Room antes de aceptar nuevas lecturas.
        val restartedProcess = TripLocationCoordinator(repo)
        assertEquals(
            CoordinatorAction.START_RECORDING,
            restartedProcess.evaluate(repo.getAllTripsList(), true, false, true, true).action
        )
        assertFalse(restartedProcess.recordFix(tripId, -34.6037, -58.3816, 6f, now + 1_000L, true, false))
        assertTrue(restartedProcess.recordFix(tripId, -34.6040, -58.3820, 6f, now + 6_000L, true, false))
        assertEquals(2, repo.routePointsForTrip(tripId).size)
    }

    @Test
    fun coordinator_stopsWhenNoActiveTripsRemain() = runBlocking {
        val now = 1_700_000_000_000L
        val tripId = db.tripDao().insertTrip(
            TripRecord(
                timestamp = now,
                platform = "Uber",
                state = "EN_CURSO",
                offerState = "EN_CURSO",
                wasAccepted = true,
                offerId = "b-auto-stop-1"
            )
        )
        val coordinator = TripLocationCoordinator(repo)
        coordinator.evaluate(repo.getAllTripsList(), true, false, true, true)
        assertTrue(coordinator.recordFix(tripId, -34.6037, -58.3816, 6f, now + 1_000L, true, false))

        repo.transitionTrip(tripId, "FINALIZADO", isManual = false, note = "Fin")
        val stopDecision = coordinator.evaluate(repo.getAllTripsList(), true, false, true, true)
        assertEquals(CoordinatorAction.STOP_SERVICE, stopDecision.action)
        assertEquals(TripLocationStatus.WAITING_TRIP, stopDecision.status)
        assertEquals(tripId, stopDecision.previousTripIdToFinalize)
        assertEquals(0L, coordinator.currentTripId)
    }

    @Test
    fun service_stopsImmediatelyWhenConsentOffOrPermissionMissing() {
        val controller = Robolectric.buildService(TripLocationTrackingService::class.java).create()
        val service = controller.get()

        // Sin consentimiento (ni siquiera con permiso denegado debe reportar PERMISSION_MISSING)
        shadowOf(context).denyPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        val resultNoConsent = service.onStartCommand(
            Intent(context, TripLocationTrackingService::class.java).setAction(TripLocationTrackingService.ACTION_START_OR_SYNC),
            0,
            1
        )
        assertEquals(android.app.Service.START_NOT_STICKY, resultNoConsent)
        assertTrue(shadowOf(service).isStoppedBySelf)
        assertEquals(TripLocationStatus.STOPPED, TripLocationTrackingState.state.value.status)

        // Con consentimiento pero sin permiso de ubicación
        prefs.setGpsRecordingEnabled(true)
        val controller2 = Robolectric.buildService(TripLocationTrackingService::class.java).create()
        val service2 = controller2.get()
        val resultNoPerm = service2.onStartCommand(
            Intent(context, TripLocationTrackingService::class.java).setAction(TripLocationTrackingService.ACTION_START_OR_SYNC),
            0,
            2
        )
        assertEquals(android.app.Service.START_NOT_STICKY, resultNoPerm)
        assertTrue(shadowOf(service2).isStoppedBySelf)
        assertEquals(TripLocationStatus.PERMISSION_MISSING, TripLocationTrackingState.state.value.status)

        controller.destroy()
        controller2.destroy()
    }

    @Test
    fun service_pauseResumeStopActions_andStickyRestartSafety() {
        // Sin permiso y sin consentimiento: sticky restart (intent == null) se detiene sin crashear
        val stickyController = Robolectric.buildService(TripLocationTrackingService::class.java).create()
        val stickyService = stickyController.get()
        val stickyResult = stickyService.onStartCommand(null, 0, 1)
        assertEquals(android.app.Service.START_NOT_STICKY, stickyResult)
        assertTrue(shadowOf(stickyService).isStoppedBySelf)
        stickyController.destroy()

        // Con consentimiento + permiso + proveedor habilitado + viaje activo real en la BD del servicio
        prefs.setGpsRecordingEnabled(true)
        shadowOf(context).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        shadowOf(lm).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            val serviceDb = AppDatabase.getDatabase(context)
            serviceDb.clearAllTables()
            serviceDb.tripDao().insertTrip(
                TripRecord(
                    timestamp = 1_700_000_000_000L,
                    platform = "Uber",
                    grossFare = 4500.0,
                    origin = "Centro",
                    destination = "Palermo",
                    state = "EN_CURSO",
                    offerState = "EN_CURSO",
                    wasAccepted = true,
                    offerId = "stageb-pause-resume-1"
                )
            )
        }

        val controller = Robolectric.buildService(TripLocationTrackingService::class.java).create()
        val service = controller.get()

        // ACTION_PAUSE marca pausa persistida y muestra acción Reanudar
        val pauseRes = service.onStartCommand(
            Intent(context, TripLocationTrackingService::class.java).setAction(TripLocationTrackingService.ACTION_PAUSE),
            0,
            2
        )
        assertEquals(android.app.Service.START_STICKY, pauseRes)
        assertTrue(prefs.isGpsTrackingPaused())
        val pausedNotification = shadowOf(service).lastForegroundNotification
        assertNotNull(pausedNotification)
        assertTrue(pausedNotification.actions.map { it.title.toString() }.contains("Reanudar"))

        // ACTION_RESUME limpia pausa y actualiza notificación con Pausar / Detener
        val resumeRes = service.onStartCommand(
            Intent(context, TripLocationTrackingService::class.java).setAction(TripLocationTrackingService.ACTION_RESUME),
            0,
            3
        )
        assertEquals(android.app.Service.START_STICKY, resumeRes)
        assertFalse(prefs.isGpsTrackingPaused())

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        assertNotNull(nm.getNotificationChannel(TripLocationTrackingService.CHANNEL_ID))
        val fgNotification = shadowOf(service).lastForegroundNotification
        assertNotNull(fgNotification)
        assertEquals(2, fgNotification.actions.size)
        val actionTitles = fgNotification.actions.map { it.title.toString() }
        assertTrue("Debe mostrar Pausar tras ACTION_RESUME", actionTitles.contains("Pausar"))
        assertTrue("Debe mostrar Detener", actionTitles.contains("Detener"))

        // ACTION_STOP apaga consentimiento y detiene el servicio
        val stopRes = service.onStartCommand(
            Intent(context, TripLocationTrackingService::class.java).setAction(TripLocationTrackingService.ACTION_STOP),
            0,
            4
        )
        assertEquals(android.app.Service.START_NOT_STICKY, stopRes)
        assertFalse(prefs.getGpsRecordingEnabled())
        assertFalse(prefs.isGpsTrackingPaused())

        controller.destroy()
    }

    @Test
    fun manifest_declaresLocationFgsAndNeverBackgroundLocation() {
        val mergedManifest = java.io.File("build/intermediates/merged_manifests/debug/processDebugManifest/AndroidManifest.xml")
        val sourceManifest = java.io.File("src/main/AndroidManifest.xml")
        val manifestFile = if (mergedManifest.exists()) mergedManifest else sourceManifest
        assertTrue("No se encontró AndroidManifest.xml (${manifestFile.absolutePath})", manifestFile.exists())

        val doc = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(manifestFile)
        val permNodes = doc.getElementsByTagName("uses-permission")
        val permissions = (0 until permNodes.length).mapNotNull {
            permNodes.item(it).attributes?.getNamedItem("android:name")?.nodeValue
        }.toSet()

        assertTrue(
            "Debe declarar FOREGROUND_SERVICE_LOCATION para Android 14+",
            permissions.contains("android.permission.FOREGROUND_SERVICE_LOCATION")
        )
        assertTrue(
            "Debe declarar FOREGROUND_SERVICE",
            permissions.contains("android.permission.FOREGROUND_SERVICE")
        )
        assertTrue(
            "Debe declarar ACCESS_FINE_LOCATION",
            permissions.contains("android.permission.ACCESS_FINE_LOCATION")
        )
        assertFalse(
            "NO debe solicitar ACCESS_BACKGROUND_LOCATION",
            permissions.contains("android.permission.ACCESS_BACKGROUND_LOCATION")
        )

        val serviceNodes = doc.getElementsByTagName("service")
        val locationService = (0 until serviceNodes.length)
            .map { serviceNodes.item(it) }
            .firstOrNull { node ->
                val name = node.attributes?.getNamedItem("android:name")?.nodeValue.orEmpty()
                name == "com.example.domain.TripLocationTrackingService" || name == ".domain.TripLocationTrackingService"
            }
        assertNotNull("TripLocationTrackingService debe estar declarado en AndroidManifest.xml", locationService)
        val exported = locationService!!.attributes?.getNamedItem("android:exported")?.nodeValue
        val fgsType = locationService.attributes?.getNamedItem("android:foregroundServiceType")?.nodeValue
        assertEquals("false", exported)
        assertEquals("location", fgsType)
    }
}
