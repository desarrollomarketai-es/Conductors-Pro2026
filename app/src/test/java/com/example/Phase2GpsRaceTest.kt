package com.example

import android.Manifest
import android.app.Application
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.PreferencesManager
import com.example.data.model.TripRecord
import com.example.data.repository.TripRepository
import com.example.domain.TripLocationTrackingService
import com.example.domain.geo.RouteRecorder
import com.example.domain.geo.TripLocationSnapshot
import com.example.domain.geo.TripLocationStatus
import com.example.domain.geo.TripLocationTrackingState
import com.example.ui.viewmodel.AppViewModel
import kotlinx.coroutines.Dispatchers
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
import org.robolectric.android.controller.ServiceController
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase2GpsRaceTest {

    private lateinit var context: Application
    private lateinit var db: AppDatabase
    private lateinit var prefs: PreferencesManager
    private lateinit var viewModelStore: ViewModelStore
    private var gpsServiceController: ServiceController<TripLocationTrackingService>? = null

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        viewModelStore = ViewModelStore()
        context.getSharedPreferences("driver_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        TripLocationTrackingService.stop(context)
        prefs = PreferencesManager.getInstance(context)
        prefs.setGpsRecordingEnabled(false)
        prefs.setGpsTrackingPaused(false)
        db = AppDatabase.getDatabase(context)
        runBlocking(Dispatchers.IO) { db.clearAllTables() }
        TripLocationTrackingState.reset(TripLocationStatus.STOPPED)
        drainApplicationServiceQueues()
    }

    @After
    fun tearDown() {
        // Cada test crea ViewModels con collectors Eagerly; cancelarlos evita que
        // una instancia anterior siga sincronizando el servicio en el test siguiente.
        viewModelStore.clear()
        gpsServiceController?.let { controller -> runCatching { controller.destroy() } }
        gpsServiceController = null
        TripLocationTrackingService.stop(context)
        prefs.setGpsRecordingEnabled(false)
        prefs.setGpsTrackingPaused(false)
        runBlocking(Dispatchers.IO) { db.clearAllTables() }
        TripLocationTrackingState.reset(TripLocationStatus.STOPPED)
        drainApplicationServiceQueues()
    }

    private fun createViewModel(): AppViewModel {
        return AppViewModel(context).also { viewModel ->
            viewModelStore.put("Phase2GpsRaceTest", viewModel)
        }
    }

    private fun drainApplicationServiceQueues() {
        val shadowApp = shadowOf(context)
        while (shadowApp.nextStartedService != null) {
            // drain
        }
        while (shadowApp.nextStoppedService != null) {
            // drain
        }
    }

    private fun waitUntil(timeoutMs: Long = 5_000L, predicate: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (predicate()) return true
            Thread.sleep(25L)
        }
        shadowOf(Looper.getMainLooper()).idle()
        return predicate()
    }

    @Test
    fun resumeBeforeRoomEmits_doesNotClearPauseOrStopService_andSyncsAfterActiveTripLoads() {
        val now = 1_700_000_000_000L
        val activeId = runBlocking(Dispatchers.IO) {
            db.tripDao().insertTrip(
                TripRecord(
                    timestamp = now,
                    platform = "Uber",
                    grossFare = 5400.0,
                    origin = "Palermo",
                    destination = "Retiro",
                    state = "EN_CURSO",
                    offerState = "EN_CURSO",
                    wasAccepted = true,
                    offerId = "race-uber-1"
                )
            )
        }

        shadowOf(context).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        prefs.setGpsRecordingEnabled(true)
        prefs.setGpsTrackingPaused(true)
        TripLocationTrackingState.update(
            TripLocationSnapshot(
                status = TripLocationStatus.PAUSED,
                activeTripId = activeId,
                activePlatform = "Uber"
            )
        )
        drainApplicationServiceQueues()

        val viewModel = createViewModel()
        // Simula MainActivity.onStart() antes de que Room emita la primera lista real.
        viewModel.resumeRouteRecordingIfNeeded()

        assertTrue(
            "Una lista aún no cargada NO debe limpiar la pausa GPS del conductor",
            prefs.isGpsTrackingPaused()
        )
        assertEquals(
            "Una lista aún no cargada NO debe cambiar el estado a WAITING_TRIP",
            TripLocationStatus.PAUSED,
            TripLocationTrackingState.state.value.status
        )
        assertNull(
            "Una lista aún no cargada NO debe detener TripLocationTrackingService",
            shadowOf(context).nextStoppedService
        )

        waitUntil {
            viewModel.trips.value.isNotEmpty() && shadowOf(context).peekNextStartedService() != null
        }

        val startedIntent = shadowOf(context).nextStartedService
        assertNotNull("Debe sincronizar el servicio cuando Room emite el viaje activo", startedIntent)
        assertEquals(TripLocationTrackingService::class.java.name, startedIntent.component?.className)
        assertEquals(TripLocationTrackingService.ACTION_START_OR_SYNC, startedIntent.action)
        assertTrue(
            "Sincronizar con viaje activo debe conservar la pausa previa del conductor",
            prefs.isGpsTrackingPaused()
        )
        assertNull(shadowOf(context).nextStoppedService)
    }

    @Test
    fun lateRoomEmissionWithZeroActiveTrips_transitionsCleanlyToWaitingTrip() {
        // Room debe emitir primero un viaje aceptado real para que el servicio
        // quede observando; luego la finalización del registro simula la emisión
        // tardía de cero viajes activos.
        val acceptedTripId = runBlocking(Dispatchers.IO) {
            db.tripDao().insertTrip(
                TripRecord(
                    timestamp = 1_700_000_000_000L,
                    platform = "DiDi",
                    grossFare = 4200.0,
                    origin = "Palermo",
                    destination = "Belgrano",
                    state = "ACTIVO",
                    offerState = "ACTIVO",
                    wasAccepted = true,
                    assignedAt = 1_700_000_000_000L,
                    offerId = "late-room-zero-active"
                )
            )
        }

        shadowOf(context).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        prefs.setGpsRecordingEnabled(true)
        prefs.setGpsTrackingPaused(true)
        TripLocationTrackingState.update(
            TripLocationSnapshot(
                status = TripLocationStatus.PAUSED,
                activeTripId = acceptedTripId,
                activePlatform = "DiDi"
            )
        )
        drainApplicationServiceQueues()

        val viewModel = createViewModel()
        viewModel.resumeRouteRecordingIfNeeded()

        assertTrue(
            "El servicio debe iniciar cuando Room emite el viaje aceptado",
            waitUntil {
                viewModel.trips.value.any { it.id == acceptedTripId } &&
                    shadowOf(context).peekNextStartedService() != null
            }
        )
        val startedIntent = shadowOf(context).nextStartedService
        assertNotNull(startedIntent)
        assertEquals(TripLocationTrackingService.ACTION_START_OR_SYNC, startedIntent.action)

        // Robolectric solo registra el Intent en ShadowApplication: no ejecuta
        // automáticamente el ciclo de vida del Service. Arrancarlo explícitamente
        // hace que el test observe de verdad Room -> Coordinator -> estado GPS.
        gpsServiceController = org.robolectric.Robolectric
            .buildService(TripLocationTrackingService::class.java, startedIntent)
            .create()
            .startCommand(0, 1)

        assertTrue(
            "Mientras exista el viaje aceptado, la pausa del conductor debe conservarse",
            waitUntil {
                TripLocationTrackingState.state.value.status == TripLocationStatus.PAUSED &&
                    prefs.isGpsTrackingPaused()
            }
        )

        runBlocking(Dispatchers.IO) {
            val repository = TripRepository.getInstance(db)
            val started = repository.transitionTrip(
                tripId = acceptedTripId,
                toState = "EN_CURSO",
                isManual = false,
                note = "Inicio de viaje de prueba"
            )
            assertTrue("El viaje aceptado debe pasar a EN_CURSO antes de finalizar", started.isSuccess)
            assertEquals(
                "La transición a EN_CURSO debe quedar persistida en la misma base que observa GPS",
                "EN_CURSO",
                db.tripDao().getTripById(acceptedTripId)?.state
            )

            val finalized = repository.transitionTrip(
                tripId = acceptedTripId,
                toState = "FINALIZADO",
                isManual = false,
                note = "Fin de viaje de prueba",
                collectedFare = 4200.0
            )
            assertTrue("El viaje EN_CURSO debe poder finalizarse", finalized.isSuccess)
            assertEquals(
                "La finalización confirmada debe quedar persistida antes de esperar la emisión Room",
                "FINALIZADO",
                db.tripDao().getTripById(acceptedTripId)?.state
            )
        }

        assertTrue(
            "Room no completó la transición a WAITING_TRIP. " +
                "snapshot=${TripLocationTrackingState.state.value}, " +
                "gpsPaused=${prefs.isGpsTrackingPaused()}, " +
                "trips=${viewModel.trips.value}",
            waitUntil {
                TripLocationTrackingState.state.value.status == TripLocationStatus.WAITING_TRIP &&
                    !prefs.isGpsTrackingPaused()
            }
        )

        assertEquals(TripLocationStatus.WAITING_TRIP, TripLocationTrackingState.state.value.status)
        assertFalse(
            "Cuando Room confirma 0 viajes activos, debe resetear la pausa",
            prefs.isGpsTrackingPaused()
        )
        assertTrue(
            "La preferencia de consentimiento debe seguir activa para el próximo viaje",
            prefs.getGpsRecordingEnabled()
        )
    }

    @Test
    fun setGpsRecordingEnabled_beforeAndAfterRoomLoad_neverEmitsFalseStop_andStopsWhenDisabled() {
        val now = 1_700_000_000_000L
        runBlocking(Dispatchers.IO) {
            db.tripDao().insertTrip(
                TripRecord(
                    timestamp = now,
                    platform = "DiDi",
                    grossFare = 3900.0,
                    state = "EN_CURSO",
                    offerState = "EN_CURSO",
                    wasAccepted = true,
                    offerId = "race-didi-1"
                )
            )
        }
        shadowOf(context).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        prefs.setGpsRecordingEnabled(false)
        drainApplicationServiceQueues()

        val viewModel = createViewModel()
        viewModel.setGpsRecordingEnabled(true)
        // Mientras Room aún no emitió, no debe caer en WAITING_TRIP ni llamar stopService.
        assertFalse(TripLocationTrackingState.state.value.status == TripLocationStatus.WAITING_TRIP)

        waitUntil {
            viewModel.trips.value.isNotEmpty() && shadowOf(context).peekNextStartedService() != null
        }

        val startedIntent = shadowOf(context).nextStartedService
        assertNotNull(startedIntent)
        assertEquals(TripLocationTrackingService.ACTION_START_OR_SYNC, startedIntent.action)
        drainApplicationServiceQueues()

        viewModel.setGpsRecordingEnabled(false)
        assertFalse(prefs.getGpsRecordingEnabled())
        assertEquals(TripLocationStatus.STOPPED, TripLocationTrackingState.state.value.status)
        val stoppedIntent = shadowOf(context).nextStoppedService
        assertNotNull(stoppedIntent)
        assertEquals(TripLocationTrackingService::class.java.name, stoppedIntent.component?.className)
    }

    @Test
    fun platformSwitchBetweenActiveTrips_resyncsServiceWithoutLosingConsent() {
        val now = 1_700_000_000_000L
        val uberId = runBlocking(Dispatchers.IO) {
            val id = db.tripDao().insertTrip(
                TripRecord(
                    timestamp = now,
                    platform = "Uber",
                    grossFare = 4500.0,
                    state = "EN_CURSO",
                    offerState = "EN_CURSO",
                    wasAccepted = true,
                    offerId = "switch-uber-1"
                )
            )
            db.tripDao().insertTrip(
                TripRecord(
                    timestamp = now + 5_000L,
                    platform = "DiDi",
                    grossFare = 4100.0,
                    state = "ACTIVO",
                    offerState = "ACTIVO",
                    wasAccepted = true,
                    assignedAt = now + 5_000L,
                    offerId = "switch-didi-1"
                )
            )
            id
        }

        shadowOf(context).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        prefs.setGpsRecordingEnabled(true)
        drainApplicationServiceQueues()

        createViewModel()
        waitUntil { shadowOf(context).peekNextStartedService() != null }
        val firstStart = shadowOf(context).nextStartedService
        assertEquals(TripLocationTrackingService.ACTION_START_OR_SYNC, firstStart.action)
        drainApplicationServiceQueues()

        // Finaliza Uber -> DiDi queda como viaje activo principal y dispara una nueva sincronización.
        runBlocking(Dispatchers.IO) {
            TripRepository.getInstance(db).transitionTrip(
                tripId = uberId,
                toState = "FINALIZADO",
                isManual = false,
                note = "Fin Uber"
            )
        }

        waitUntil { shadowOf(context).peekNextStartedService() != null }
        val resyncIntent = shadowOf(context).nextStartedService
        assertNotNull(resyncIntent)
        assertEquals(TripLocationTrackingService.ACTION_START_OR_SYNC, resyncIntent.action)
        assertTrue(prefs.getGpsRecordingEnabled())
    }

    @Test
    fun routeRecorder_neverRegistersDuplicateListeners_andIgnoresCallbacksAfterStop() {
        shadowOf(context).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val shadowLm = shadowOf(lm)
        shadowLm.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        shadowLm.setProviderEnabled(LocationManager.NETWORK_PROVIDER, false)

        val recorder = RouteRecorder(context)
        val received = CopyOnWriteArrayList<Double>()

        assertTrue(recorder.startWithProvider { lat, _, _, _, _ -> received.add(lat) })
        assertEquals(1, shadowLm.locationUpdateListeners.size)

        // Segundo start consecutivo debe reemplazar el listener anterior sin duplicar.
        assertTrue(recorder.startWithProvider { lat, _, _, _, _ -> received.add(lat * 10) })
        assertEquals(1, shadowLm.locationUpdateListeners.size)

        val activeListener = shadowLm.locationUpdateListeners.first()
        activeListener.onLocationChanged(Location(LocationManager.GPS_PROVIDER).apply {
            latitude = -34.60
            longitude = -58.38
            accuracy = 5f
            time = 1_700_000_001_000L
        })
        assertEquals(listOf(-346.0), received.toList())

        recorder.stop()
        assertEquals(0, shadowLm.locationUpdateListeners.size)

        // Si Android entrega un callback rezagado del listener anterior tras stop(), debe ignorarse.
        activeListener.onLocationChanged(Location(LocationManager.GPS_PROVIDER).apply {
            latitude = -34.70
            longitude = -58.40
            accuracy = 5f
            time = 1_700_000_002_000L
        })
        assertEquals(listOf(-346.0), received.toList())
    }
}
