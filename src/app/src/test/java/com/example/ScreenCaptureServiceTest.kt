package com.example

import android.app.Activity
import android.app.Application
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.view.Surface
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.PreferencesManager
import com.example.domain.ScreenCaptureService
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
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ScreenCaptureServiceTest {

    private lateinit var context: Application
    private lateinit var db: AppDatabase
    private lateinit var prefs: PreferencesManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("driver_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        prefs = PreferencesManager.getInstance(context)
        prefs.setScannerEnabled(false)
        db = AppDatabase.getDatabase(context)
        runBlocking(Dispatchers.IO) { db.clearAllTables() }
    }

    @After
    fun tearDown() {
        prefs.setScannerEnabled(false)
        runBlocking(Dispatchers.IO) { db.clearAllTables() }
    }

    @Test
    fun onCreate_neverSetsIsRunningTrueBeforeInitialization() {
        val controller = Robolectric.buildService(ScreenCaptureService::class.java).create()
        assertFalse(
            "onCreate no debe marcar isRunning=true antes de iniciar MediaProjection",
            ScreenCaptureService.isRunning.value
        )
        controller.destroy()
        assertFalse(ScreenCaptureService.isRunning.value)
    }

    @Test
    fun missingConsentOrNullIntent_returnsStartNotSticky_stopsSelf_andOpensNoWorkSession() = runBlocking {
        prefs.setScannerEnabled(true)

        // 1. Reinicio del sistema con intent == null
        val c1 = Robolectric.buildService(ScreenCaptureService::class.java).create()
        val s1 = c1.get()
        val resNull = s1.onStartCommand(null, 0, 1)
        assertEquals(Service.START_NOT_STICKY, resNull)
        assertTrue(shadowOf(s1).isStoppedBySelf)
        assertFalse(ScreenCaptureService.isRunning.value)
        c1.destroy()

        // 2. resultCode != RESULT_OK
        val c2 = Robolectric.buildService(ScreenCaptureService::class.java).create()
        val s2 = c2.get()
        val canceledIntent = Intent(context, ScreenCaptureService::class.java).apply {
            putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, Intent())
        }
        val resCanceled = s2.onStartCommand(canceledIntent, 0, 2)
        assertEquals(Service.START_NOT_STICKY, resCanceled)
        assertTrue(shadowOf(s2).isStoppedBySelf)
        assertFalse(ScreenCaptureService.isRunning.value)
        c2.destroy()

        // 3. resultData == null
        val c3 = Robolectric.buildService(ScreenCaptureService::class.java).create()
        val s3 = c3.get()
        val missingDataIntent = Intent(context, ScreenCaptureService::class.java).apply {
            putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, Activity.RESULT_OK)
        }
        val resNoData = s3.onStartCommand(missingDataIntent, 0, 3)
        assertEquals(Service.START_NOT_STICKY, resNoData)
        assertTrue(shadowOf(s3).isStoppedBySelf)
        assertFalse(ScreenCaptureService.isRunning.value)
        c3.destroy()

        assertTrue(db.workSessionDao().getAllList().isEmpty())
    }

    @Test
    fun startForegroundExceptions_areHandledSafely_andNeverLeaveFalseRunningState() = runBlocking {
        prefs.setScannerEnabled(true)

        val validIntent = Intent(context, ScreenCaptureService::class.java).apply {
            putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, Activity.RESULT_OK)
            putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, Intent())
        }

        // SecurityException en startForeground (Android 14+ sin elegibilidad MediaProjection)
        val cSec = Robolectric.buildService(FailingForegroundSecurityService::class.java).create()
        val sSec = cSec.get()
        val resSec = sSec.onStartCommand(validIntent, 0, 1)
        assertEquals(Service.START_NOT_STICKY, resSec)
        assertTrue(shadowOf(sSec).isStoppedBySelf)
        assertFalse(ScreenCaptureService.isRunning.value)
        assertFalse(prefs.scannerEnabledFlow.value)
        assertNotNull(ScreenCaptureService.lastError.value)
        cSec.destroy()

        // ForegroundServiceStartNotAllowedException en startForeground
        prefs.setScannerEnabled(true)
        val cBg = Robolectric.buildService(FailingForegroundNotAllowedService::class.java).create()
        val sBg = cBg.get()
        val resBg = sBg.onStartCommand(validIntent, 0, 2)
        assertEquals(Service.START_NOT_STICKY, resBg)
        assertTrue(shadowOf(sBg).isStoppedBySelf)
        assertFalse(ScreenCaptureService.isRunning.value)
        assertFalse(prefs.scannerEnabledFlow.value)
        assertNotNull(ScreenCaptureService.lastError.value)
        cBg.destroy()

        assertTrue(db.workSessionDao().getAllList().isEmpty())
    }

    @Test
    fun mediaProjectionFailures_nullOrSecurityOrNullVirtualDisplay_cleanUpCompletely() = runBlocking {
        val validIntent = Intent(context, ScreenCaptureService::class.java).apply {
            putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, Activity.RESULT_OK)
            putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, Intent())
        }

        // 1. getMediaProjection devuelve null
        prefs.setScannerEnabled(true)
        val cNull = Robolectric.buildService(NullProjectionService::class.java).create()
        val sNull = cNull.get()
        val resNull = sNull.onStartCommand(validIntent, 0, 1)
        assertEquals(Service.START_NOT_STICKY, resNull)
        assertTrue(shadowOf(sNull).isStoppedBySelf)
        assertFalse(ScreenCaptureService.isRunning.value)
        assertFalse(prefs.scannerEnabledFlow.value)
        cNull.destroy()

        // 2. openProjectionSession lanza SecurityException
        prefs.setScannerEnabled(true)
        val cSec = Robolectric.buildService(SecurityExceptionProjectionService::class.java).create()
        val sSec = cSec.get()
        val resSec = sSec.onStartCommand(validIntent, 0, 2)
        assertEquals(Service.START_NOT_STICKY, resSec)
        assertTrue(shadowOf(sSec).isStoppedBySelf)
        assertFalse(ScreenCaptureService.isRunning.value)
        assertFalse(prefs.scannerEnabledFlow.value)
        cSec.destroy()

        // 3. createVirtualDisplay devuelve null -> debe liberar la sesión MediaProjection
        prefs.setScannerEnabled(true)
        FakeVirtualDisplayNullProjectionService.closeCalledCount = 0
        val cVd = Robolectric.buildService(FakeVirtualDisplayNullProjectionService::class.java).create()
        val sVd = cVd.get()
        val resVd = sVd.onStartCommand(validIntent, 0, 3)
        assertEquals(Service.START_NOT_STICKY, resVd)
        assertTrue(shadowOf(sVd).isStoppedBySelf)
        assertFalse(ScreenCaptureService.isRunning.value)
        assertFalse(prefs.scannerEnabledFlow.value)
        assertEquals(1, FakeVirtualDisplayNullProjectionService.closeCalledCount)
        cVd.destroy()

        assertTrue(db.workSessionDao().getAllList().isEmpty())
    }

    @Test
    fun successfulStart_thenProjectionOnStopAndActionStop_cleansUpAndNeverReentersStop() {
        prefs.setScannerEnabled(true)
        val validIntent = Intent(context, ScreenCaptureService::class.java).apply {
            putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, Activity.RESULT_OK)
            putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, Intent())
        }

        FakeSuccessProjectionService.resetCounters()
        val controller = Robolectric.buildService(FakeSuccessProjectionService::class.java).create()
        val service = controller.get()
        val res = service.onStartCommand(validIntent, 0, 1)

        assertEquals(Service.START_NOT_STICKY, res)
        assertTrue(ScreenCaptureService.isRunning.value)
        assertNull(ScreenCaptureService.lastError.value)
        assertFalse(shadowOf(service).isStoppedBySelf)

        // Simula revocación externa por sistema/usuario (MediaProjection.Callback.onStop)
        FakeSuccessProjectionService.triggerSystemStop()

        assertFalse(ScreenCaptureService.isRunning.value)
        assertFalse(prefs.scannerEnabledFlow.value)
        assertTrue(shadowOf(service).isStoppedBySelf)
        assertEquals(1, FakeSuccessProjectionService.displayReleasedCount)
        assertEquals(1, FakeSuccessProjectionService.sessionClosedCount)
        assertEquals(listOf(true), FakeSuccessProjectionService.closedFromSystemFlags)

        // Destruir servicio después de stop es idempotente
        controller.destroy()
        assertFalse(ScreenCaptureService.isRunning.value)
        assertEquals(1, FakeSuccessProjectionService.displayReleasedCount)
        assertEquals(1, FakeSuccessProjectionService.sessionClosedCount)
    }

    @Test
    fun actionStop_andStaticStopWhenNotRunning_neverThrows() {
        val validIntent = Intent(context, ScreenCaptureService::class.java).apply {
            putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, Activity.RESULT_OK)
            putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, Intent())
        }

        FakeSuccessProjectionService.resetCounters()
        val controller = Robolectric.buildService(FakeSuccessProjectionService::class.java).create()
        val service = controller.get()
        service.onStartCommand(validIntent, 0, 1)
        assertTrue(ScreenCaptureService.isRunning.value)

        val stopRes = service.onStartCommand(
            Intent(context, ScreenCaptureService::class.java).setAction(ScreenCaptureService.ACTION_STOP),
            0,
            2
        )
        assertEquals(Service.START_NOT_STICKY, stopRes)
        assertFalse(ScreenCaptureService.isRunning.value)
        assertTrue(shadowOf(service).isStoppedBySelf)
        assertEquals(1, FakeSuccessProjectionService.displayReleasedCount)
        assertEquals(listOf(false), FakeSuccessProjectionService.closedFromSystemFlags)
        controller.destroy()

        // Llamar stop(context) con servicio detenido no debe lanzar excepción
        ScreenCaptureService.stop(context)
        assertFalse(ScreenCaptureService.isRunning.value)
    }

    @Test
    fun manifest_declaresMediaProjectionFgsNotExported() {
        val sourceManifest = java.io.File("src/main/AndroidManifest.xml")
        assertTrue(sourceManifest.exists())
        val doc = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(sourceManifest)
        val services = doc.getElementsByTagName("service")
        val captureNode = (0 until services.length)
            .map { services.item(it) }
            .firstOrNull {
                val name = it.attributes?.getNamedItem("android:name")?.nodeValue.orEmpty()
                name == "com.example.domain.ScreenCaptureService" || name == ".domain.ScreenCaptureService"
            }
        assertNotNull(captureNode)
        assertEquals("false", captureNode!!.attributes?.getNamedItem("android:exported")?.nodeValue)
        assertEquals(
            "mediaProjection",
            captureNode.attributes?.getNamedItem("android:foregroundServiceType")?.nodeValue
        )
    }

    class FailingForegroundSecurityService : ScreenCaptureService() {
        override fun startForegroundCompat(notification: Notification, fgsType: Int) {
            throw SecurityException("Sin permiso mediaProjection en Android 14+")
        }
    }

    class FailingForegroundNotAllowedService : ScreenCaptureService() {
        override fun startForegroundCompat(notification: Notification, fgsType: Int) {
            throw ForegroundServiceStartNotAllowedException("Bloqueado desde segundo plano")
        }
    }

    class NullProjectionService : ScreenCaptureService() {
        override fun startForegroundCompat(notification: Notification, fgsType: Int) = Unit
        override fun openProjectionSession(
            projectionManager: MediaProjectionManager,
            resultCode: Int,
            resultData: Intent,
            onSystemStop: () -> Unit
        ): ProjectionSessionHandle? = null
    }

    class SecurityExceptionProjectionService : ScreenCaptureService() {
        override fun startForegroundCompat(notification: Notification, fgsType: Int) = Unit
        override fun openProjectionSession(
            projectionManager: MediaProjectionManager,
            resultCode: Int,
            resultData: Intent,
            onSystemStop: () -> Unit
        ): ProjectionSessionHandle? {
            throw SecurityException("Token de MediaProjection expirado o reutilizado")
        }
    }

    class FakeVirtualDisplayNullProjectionService : ScreenCaptureService() {
        override fun startForegroundCompat(notification: Notification, fgsType: Int) = Unit
        override fun openProjectionSession(
            projectionManager: MediaProjectionManager,
            resultCode: Int,
            resultData: Intent,
            onSystemStop: () -> Unit
        ): ProjectionSessionHandle = object : ProjectionSessionHandle {
            override fun createVirtualDisplay(
                width: Int,
                height: Int,
                densityDpi: Int,
                surface: Surface?
            ): VirtualDisplayHandle? = null

            override fun close(fromSystemStop: Boolean) {
                closeCalledCount++
            }
        }

        companion object {
            var closeCalledCount = 0
        }
    }

    class FakeSuccessProjectionService : ScreenCaptureService() {
        override fun startForegroundCompat(notification: Notification, fgsType: Int) = Unit
        override fun openProjectionSession(
            projectionManager: MediaProjectionManager,
            resultCode: Int,
            resultData: Intent,
            onSystemStop: () -> Unit
        ): ProjectionSessionHandle {
            activeStopCallback = onSystemStop
            return object : ProjectionSessionHandle {
                override fun createVirtualDisplay(
                    width: Int,
                    height: Int,
                    densityDpi: Int,
                    surface: Surface?
                ): VirtualDisplayHandle = object : VirtualDisplayHandle {
                    override fun release() {
                        displayReleasedCount++
                    }
                }

                override fun close(fromSystemStop: Boolean) {
                    sessionClosedCount++
                    closedFromSystemFlags.add(fromSystemStop)
                }
            }
        }

        companion object {
            private var activeStopCallback: (() -> Unit)? = null
            var displayReleasedCount = 0
            var sessionClosedCount = 0
            val closedFromSystemFlags = mutableListOf<Boolean>()

            fun resetCounters() {
                activeStopCallback = null
                displayReleasedCount = 0
                sessionClosedCount = 0
                closedFromSystemFlags.clear()
            }

            fun triggerSystemStop() {
                activeStopCallback?.invoke()
            }
        }
    }
}
