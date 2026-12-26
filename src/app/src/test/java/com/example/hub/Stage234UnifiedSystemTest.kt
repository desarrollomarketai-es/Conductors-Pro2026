package com.example.hub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.example.domain.TripOfferAccessibilityService
import com.example.domain.AppFilterGuard
import com.example.domain.geo.ManualZoneCatalog
import com.example.domain.geo.SmartMapStyleProvider
import com.example.data.model.TripRecord
import com.example.hub.model.OfferState

class Stage234UnifiedSystemTest {

    @Test
    fun testCabifyPlatformPackageResolution() {
        val resolved = TripOfferAccessibilityService.resolvePlatformNameForPackage("com.cabify.driver")
        assertEquals("CABIFY", resolved)

        val resolvedDidi = TripOfferAccessibilityService.resolvePlatformNameForPackage("com.didi.global.driver")
        assertEquals("DIDI", resolvedDidi)

        val resolvedUber = TripOfferAccessibilityService.resolvePlatformNameForPackage("com.ubercab.driver")
        assertEquals("UBER", resolvedUber)
    }

    @Test
    fun testCabifyOfferGate() {
        val sampleText = "Nueva petición de trayecto Cabify · $4500 · 3.5 km"
        val isAuth = AppFilterGuard.hasAuthenticDriverOfferBrand(sampleText, "com.cabify.driver")
        assertTrue("Cabify offer must be authenticated successfully", isAuth)
    }

    @Test
    fun testManualZoneCatalogDefaults() {
        val zone = ManualZoneCatalog.defaultForCountry("AR")
        assertNotNull(zone)
        assertEquals("AR_CABA", zone.code)

        val found = ManualZoneCatalog.findByCode("AR_CORDOBA")
        assertNotNull(found)
        assertEquals("Córdoba Capital", found?.label)
    }

    @Test
    fun testSmartMapStyleProviderMarkersWithGpsFallback() {
        val trip = TripRecord(
            id = 101,
            platform = "Cabify",
            origin = "Av. Corrientes 1000",
            destination = "Obelisco",
            originLat = 0.0,
            originLng = 0.0,
            destinationLat = 0.0,
            destinationLng = 0.0,
            driverLat = -34.6037,
            driverLng = -58.3816,
            grossFare = 5000.0,
            state = OfferState.FINALIZADO.name
        )
        // Ensure extractMarkers ignores invalid (0,0) origin/destination without inventing coordinates,
        // while DemandMapScreen handles live driver puck separately.
        val markers = SmartMapStyleProvider.extractMarkers(listOf(trip))
        assertTrue("Markers list must be empty when origin/dest are 0.0 (no invented fake destination pins)", markers.isEmpty())
    }
}
