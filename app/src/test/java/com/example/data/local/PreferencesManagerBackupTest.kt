package com.example.data.local

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.DriverConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PreferencesManagerBackupTest {

    @Test
    fun `saveConfigVerified confirma persistencia antes de continuar una restauracion`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("driver_prefs", Context.MODE_PRIVATE)
            .edit().clear().commit()
        val manager = PreferencesManager(context)
        val expected = manager.getConfig().copy(
            countryCode = "AR",
            currencyCode = "ARS",
            currencySymbol = "$",
            language = "es"
        )

        assertTrue(manager.saveConfigVerified(expected))
        assertEquals(expected, manager.getConfig())
        assertEquals(expected, PreferencesManager(context).getConfig())
    }
}
