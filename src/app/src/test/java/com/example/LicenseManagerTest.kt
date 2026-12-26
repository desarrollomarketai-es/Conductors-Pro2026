package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.PreferencesManager
import com.example.data.model.DriverConfig
import com.example.domain.LicenseManager
import com.example.domain.SignedLicenseVerifier
import com.example.ui.components.sanitizeActivationCodeInput
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64
import java.util.Locale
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
class LicenseManagerTest {

    private lateinit var context: Context
    private lateinit var prefs: PreferencesManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("driver_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        prefs = PreferencesManager.getInstance(context)
        prefs.saveConfig(DriverConfig())
    }

    @Test
    fun `codigos manuales de prueba siguen funcionando en debug`() {
        prefs.saveConfig(DriverConfig(driverId = "CP-1234-AB", trialStartDate = 1_000L))

        val dynamicCode = LicenseManager.generateActivationCode("CP-1234-AB", 30)
        assertTrue(dynamicCode.startsWith("CP30-"))
        val (okDynamic, _) = LicenseManager.validateAndApplyCode(context, dynamicCode)
        assertTrue(okDynamic)
        assertTrue(prefs.getConfig().subscriptionExpiryDate > System.currentTimeMillis())

        val (okTester, _) = LicenseManager.validateAndApplyCode(context, "CONDUCTORES-TESTER")
        assertTrue(okTester)

        val (okVip, _) = LicenseManager.validateAndApplyCode(context, "PRO-VIP-2026")
        assertTrue(okVip)
        assertTrue(prefs.getConfig().isPermanentlyUnlocked)
    }

    @Test
    fun `codigo invalido no altera ni borra licencia activa existente`() {
        val futureExpiry = System.currentTimeMillis() + 20L * 86_400_000L
        prefs.saveConfig(
            DriverConfig(
                driverId = "CP-4455-XY",
                trialStartDate = 1_000L,
                subscriptionExpiryDate = futureExpiry,
                isPermanentlyUnlocked = true
            )
        )

        val (ok, _) = LicenseManager.validateAndApplyCode(context, "CODIGO-INCORRECTO")
        assertFalse(ok)
        val after = prefs.getConfig()
        assertTrue(after.isPermanentlyUnlocked)
        assertEquals(futureExpiry, after.subscriptionExpiryDate)
    }

    @Test
    fun `token offline firmado con ECDSA valida driverId integridad y expiracion`() {
        val keyPair = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(keyPair.public.encoded)
        val now = System.currentTimeMillis()
        val payloadJson = """{"v":1,"driverId":"CP-7788-ZZ","days":90,"permanent":false,"issuedAt":$now,"expiresAt":${now + 60_000L}}"""
        val payloadPart = Base64.getUrlEncoder().withoutPadding().encodeToString(payloadJson.toByteArray(Charsets.UTF_8))
        val sig = Signature.getInstance("SHA256withECDSA").apply {
            initSign(keyPair.private)
            update(payloadPart.toByteArray(Charsets.UTF_8))
        }.sign()
        val sigPart = Base64.getUrlEncoder().withoutPadding().encodeToString(sig)
        val token = "${SignedLicenseVerifier.OFFLINE_TOKEN_PREFIX}$payloadPart.$sigPart"

        val valid = SignedLicenseVerifier.parseAndVerifyOfflineToken(
            token = token,
            expectedDriverId = "CP-7788-ZZ",
            publicKeyBase64 = pubB64,
            nowMillis = now
        )
        assertNotNull(valid)
        assertEquals(90, valid?.days)

        // ID distinto -> rechazado
        assertNull(
            SignedLicenseVerifier.parseAndVerifyOfflineToken(
                token = token,
                expectedDriverId = "CP-9999-AA",
                publicKeyBase64 = pubB64,
                nowMillis = now
            )
        )

        // Token vencido -> rechazado
        assertNull(
            SignedLicenseVerifier.parseAndVerifyOfflineToken(
                token = token,
                expectedDriverId = "CP-7788-ZZ",
                publicKeyBase64 = pubB64,
                nowMillis = now + 120_000L
            )
        )

        // Aplicación end-to-end mediante validateAndApplyCode
        prefs.saveConfig(DriverConfig(driverId = "CP-7788-ZZ", trialStartDate = 1_000L))
        val (applied, _) = LicenseManager.validateAndApplyCode(context, token, publicKeyOverride = pubB64)
        assertTrue(applied)
        assertTrue(prefs.getConfig().subscriptionExpiryDate > now)
    }

    @Test
    fun `interfaz conserva token CP-SIG1 sin forzar mayusculas y detecta corrupcion por uppercase`() {
        val keyPair = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(keyPair.public.encoded)
        val now = System.currentTimeMillis()
        val driverId = "CP-8899-UI"
        val payloadJson = """{"v":1,"driverId":"$driverId","days":30,"permanent":false,"issuedAt":$now,"expiresAt":${now + 60_000L}}"""
        val payloadPart = Base64.getUrlEncoder().withoutPadding().encodeToString(payloadJson.toByteArray(Charsets.UTF_8))
        val sig = Signature.getInstance("SHA256withECDSA").apply {
            initSign(keyPair.private)
            update(payloadPart.toByteArray(Charsets.UTF_8))
        }.sign()
        val sigPart = Base64.getUrlEncoder().withoutPadding().encodeToString(sig)
        val token = "${SignedLicenseVerifier.OFFLINE_TOKEN_PREFIX}$payloadPart.$sigPart"

        // El Base64URL real contiene minúsculas y mayúsculas: forzar mayúsculas corrompe el token.
        assertTrue(payloadPart.any { it.isLowerCase() } && payloadPart.any { it.isUpperCase() })
        val corruptedByUppercase = token.uppercase(Locale.ROOT)
        assertNull(
            SignedLicenseVerifier.parseAndVerifyOfflineToken(
                token = corruptedByUppercase,
                expectedDriverId = driverId,
                publicKeyBase64 = pubB64,
                nowMillis = now
            )
        )

        prefs.saveConfig(DriverConfig(driverId = driverId, trialStartDate = 1_000L))
        val (rejectedUpper, _) = LicenseManager.validateAndApplyCode(
            context = context,
            enteredCode = corruptedByUppercase,
            publicKeyOverride = pubB64
        )
        assertFalse(rejectedUpper)
        assertEquals(0L, prefs.getConfig().subscriptionExpiryDate)

        // Flujo real de interfaz: sanitizeActivationCodeInput conserva exactamente el token.
        val uiInput = sanitizeActivationCodeInput("  $token\n")
        assertEquals("  $token", uiInput)
        val (acceptedFromUi, _) = LicenseManager.validateAndApplyCode(
            context = context,
            enteredCode = uiInput,
            publicKeyOverride = pubB64
        )
        assertTrue(acceptedFromUi)
        assertTrue(prefs.getConfig().subscriptionExpiryDate > now)

        // Códigos manuales antiguos ingresados en minúsculas en UI siguen funcionando al normalizarse en validación.
        val dynamicLower = sanitizeActivationCodeInput(
            LicenseManager.generateActivationCode(driverId, 90).lowercase(Locale.ROOT)
        )
        val (okDynamicLower, _) = LicenseManager.validateAndApplyCode(context, dynamicLower)
        assertTrue(okDynamicLower)

        val (okTesterLower, _) = LicenseManager.validateAndApplyCode(
            context,
            sanitizeActivationCodeInput("conductores-tester")
        )
        assertTrue(okTesterLower)

        val (okVipLower, _) = LicenseManager.validateAndApplyCode(
            context,
            sanitizeActivationCodeInput("pro-vip-2026")
        )
        assertTrue(okVipLower)
        assertTrue(prefs.getConfig().isPermanentlyUnlocked)
    }

    @Test
    fun `respuesta de servidor valida firma ECDSA rechaza manipulacion y conserva licencia local`() {
        assertFalse(SignedLicenseVerifier.isTrustedServerUrl("http://conductorespro.marketai.app/api", allowHttpInDebug = false))
        assertTrue(SignedLicenseVerifier.isTrustedServerUrl("https://conductorespro.marketai.app/api", allowHttpInDebug = false))
        assertFalse(SignedLicenseVerifier.isTrustedServerUrl("https://user@conductorespro.marketai.app/api", allowHttpInDebug = false))

        val keyPair = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(keyPair.public.encoded)
        val now = System.currentTimeMillis()
        val expiry = now + 45L * 86_400_000L
        val driverId = "CP-1122-MN"
        val canonical = SignedLicenseVerifier.canonicalServerMessage(
            driverId = driverId,
            active = true,
            permanent = false,
            expiryDate = expiry,
            issuedAt = now
        )
        val sig = Signature.getInstance("SHA256withECDSA").apply {
            initSign(keyPair.private)
            update(canonical.toByteArray(Charsets.UTF_8))
        }.sign()
        val sigB64 = Base64.getEncoder().encodeToString(sig)

        val localActiveBefore = DriverConfig(
            driverId = driverId,
            trialStartDate = 1_000L,
            subscriptionExpiryDate = now + 10L * 86_400_000L,
            isPermanentlyUnlocked = false
        )
        prefs.saveConfig(localActiveBefore)

        // 1. Respuesta sin firma cuando requireSignedResponse = true -> rechazada, licencia local intacta
        val unsignedJson = """{"driverId":"$driverId","active":true,"permanent":true,"expiryDate":$expiry,"issuedAt":$now}"""
        val (okUnsigned, _) = LicenseManager.processServerLicenseResponse(
            prefs = prefs,
            initialized = localActiveBefore,
            email = "test@example.com",
            responseText = unsignedJson,
            publicKeyBase64 = pubB64,
            requireSignedResponse = true
        )
        assertFalse(okUnsigned)
        assertFalse(prefs.getConfig().isPermanentlyUnlocked)
        assertEquals(localActiveBefore.subscriptionExpiryDate, prefs.getConfig().subscriptionExpiryDate)

        // 2. Respuesta con otro driverId -> rechazada
        val wrongDriverJson = """{"driverId":"CP-0000-XX","active":true,"permanent":false,"expiryDate":$expiry,"issuedAt":$now,"signature":"$sigB64"}"""
        val (okWrongDriver, _) = LicenseManager.processServerLicenseResponse(
            prefs = prefs,
            initialized = localActiveBefore,
            email = "test@example.com",
            responseText = wrongDriverJson,
            publicKeyBase64 = pubB64,
            requireSignedResponse = true
        )
        assertFalse(okWrongDriver)

        // 3. Respuesta firmada auténtica -> aceptada
        val signedJson = """{"driverId":"$driverId","active":true,"permanent":false,"expiryDate":$expiry,"issuedAt":$now,"signature":"$sigB64","message":"OK"}"""
        val (okSigned, _) = LicenseManager.processServerLicenseResponse(
            prefs = prefs,
            initialized = localActiveBefore,
            email = "test@example.com",
            responseText = signedJson,
            publicKeyBase64 = pubB64,
            requireSignedResponse = true
        )
        assertTrue(okSigned)
        assertEquals(expiry, prefs.getConfig().subscriptionExpiryDate)

        // 4. Respuesta active=false no borra licencia local vigente
        val (okInactive, _) = LicenseManager.processServerLicenseResponse(
            prefs = prefs,
            initialized = prefs.getConfig(),
            email = "test@example.com",
            responseText = """{"driverId":"$driverId","active":false}""",
            publicKeyBase64 = pubB64,
            requireSignedResponse = true
        )
        assertFalse(okInactive)
        assertEquals(expiry, prefs.getConfig().subscriptionExpiryDate)
    }
}
