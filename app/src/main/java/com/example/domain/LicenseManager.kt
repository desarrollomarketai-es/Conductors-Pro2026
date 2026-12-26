package com.example.domain

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.example.BuildConfig
import com.example.data.local.PreferencesManager
import com.example.data.model.DriverConfig
import java.net.URLEncoder
import java.util.Locale
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

object LicenseManager {

    private fun showToast(context: Context, message: String) {
        val appContext = context.applicationContext
        if (Looper.myLooper() == Looper.getMainLooper()) {
            Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
        } else {
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * Initializes Driver ID and Trial Start Date if not already set.
     */
    fun initLicenseIfNeeded(context: Context, currentConfig: DriverConfig): DriverConfig {
        var needsSave = false
        var updated = currentConfig

        if (updated.driverId.isBlank()) {
            val randomNum = Random.nextInt(1000, 9999)
            val letters = "ABCDEFGHJKLMNPQRSTUVWXYZ"
            val letter1 = letters[Random.nextInt(letters.length)]
            val letter2 = letters[Random.nextInt(letters.length)]
            val newId = "CP-$randomNum-$letter1$letter2"
            updated = updated.copy(driverId = newId)
            needsSave = true
        }

        if (updated.trialStartDate == 0L) {
            updated = updated.copy(trialStartDate = System.currentTimeMillis())
            needsSave = true
        }

        if (needsSave) {
            PreferencesManager.getInstance(context).saveConfig(updated)
        }
        return updated
    }

    /**
     * Generates a manual activation code ONLY in debug builds for local testing.
     * Release builds contain no generation secret and return an empty string.
     */
    fun generateActivationCode(driverId: String, days: Int): String =
        LicenseDebugSupport.generateDebugActivationCode(driverId, days)

    /**
     * Validates and applies an activation code or signed offline license token.
     * Preserves any pre-existing valid subscription if the entered code fails.
     */
    fun validateAndApplyCode(
        context: Context,
        enteredCode: String,
        publicKeyOverride: String = SignedLicenseVerifier.BACKEND_PUBLIC_KEY_SPKI_BASE64
    ): Pair<Boolean, String> {
        val prefs = PreferencesManager.getInstance(context)
        val config = initLicenseIfNeeded(context, prefs.getConfig())
        val rawTrimmed = enteredCode.trim()
        val cleanCode = rawTrimmed.uppercase(Locale.ROOT)

        if (cleanCode.isBlank()) {
            return Pair(false, "Ingresa un código de activación.")
        }

        // 1. Token offline firmado con clave pública del backend (válido en debug y release).
        if (cleanCode.startsWith(SignedLicenseVerifier.OFFLINE_TOKEN_PREFIX)) {
            if (!SignedLicenseVerifier.isBackendKeyConfigured(publicKeyOverride)) {
                return Pair(
                    false,
                    "La verificación offline firmada requiere la clave pública comercial configurada."
                )
            }
            val signedGrant = SignedLicenseVerifier.parseAndVerifyOfflineToken(
                token = rawTrimmed,
                expectedDriverId = config.driverId,
                publicKeyBase64 = publicKeyOverride
            ) ?: return Pair(
                false,
                "Código firmado inválido o vencido para este ID de conductor (${config.driverId})."
            )

            return if (signedGrant.permanent) {
                val updated = config.copy(isPermanentlyUnlocked = true)
                prefs.saveConfig(updated)
                Pair(true, "🌟 ¡Licencia Permanente VIP activada con éxito!")
            } else {
                applyDays(prefs, config, signedGrant.days)
            }
        }

        // 2. Códigos manuales/tester heredados: solo compilados y activos en builds debug.
        LicenseDebugSupport.matchManualTestCode(cleanCode, config.driverId)?.let { grant ->
            return if (grant.permanent) {
                val updated = config.copy(isPermanentlyUnlocked = true)
                prefs.saveConfig(updated)
                Pair(true, "🌟 ¡Licencia Permanente VIP activada con éxito!")
            } else {
                applyDays(prefs, config, grant.days)
            }
        }

        return if (LicenseDebugSupport.isManualDebugValidationEnabled) {
            Pair(false, "Código inválido para este ID de conductor (${config.driverId}).")
        } else {
            Pair(false, "Código inválido o requiere verificación en línea para este ID (${config.driverId}).")
        }
    }

    private fun applyDays(prefs: PreferencesManager, config: DriverConfig, days: Int): Pair<Boolean, String> {
        val now = System.currentTimeMillis()
        val baseTime = if (config.subscriptionExpiryDate > now) config.subscriptionExpiryDate else now
        val addedMillis = days.toLong() * 24L * 60L * 60L * 1000L
        val newExpiry = baseTime + addedMillis

        val updated = config.copy(
            subscriptionExpiryDate = newExpiry,
            isPermanentlyUnlocked = config.isPermanentlyUnlocked
        )
        prefs.saveConfig(updated)
        return Pair(true, "✅ ¡Suscripción activada por $days días exitosamente!")
    }

    /**
     * Copies text to Android clipboard.
     */
    fun copyToClipboard(context: Context, label: String, text: String) {
        try {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            val clip = ClipData.newPlainText(label, text)
            clipboard?.setPrimaryClip(clip)
            showToast(context, "✔ $label copiado")
        } catch (e: Exception) {
            showToast(context, "Error al copiar: ${e.message}")
        }
    }

    /**
     * Checks subscription status against the backend server.
     *
     * Endurecimiento de seguridad:
     * - Exige HTTPS (salvo URLs de desarrollo en debug).
     * - Si el servidor responde un `driverId`, debe coincidir con el local.
     * - En builds release (o cuando la clave pública está configurada), exige firma ECDSA
     *   P-256 válida antes de conceder o extender privilegios; nunca borra una licencia local
     *   válida ante error o respuesta no verificable.
     */
    suspend fun checkServerLicense(
        context: Context,
        config: DriverConfig,
        emailOverride: String? = null,
        publicKeyOverride: String = SignedLicenseVerifier.BACKEND_PUBLIC_KEY_SPKI_BASE64,
        requireSignedResponse: Boolean = !BuildConfig.DEBUG
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val prefs = PreferencesManager.getInstance(context)
        val initialized = initLicenseIfNeeded(context, config)
        val email = (emailOverride ?: initialized.driverEmail).trim()

        val baseUrl = initialized.serverLicenseUrl.trim().removeSuffix("/")
        if (baseUrl.isBlank()) {
            return@withContext Pair(false, "URL del servidor no configurada.")
        }
        if (!SignedLicenseVerifier.isTrustedServerUrl(baseUrl, allowHttpInDebug = BuildConfig.DEBUG)) {
            return@withContext Pair(false, "La URL del servidor de licencias debe usar HTTPS válido.")
        }

        var conn: java.net.HttpURLConnection? = null
        try {
            val encodedDriverId = URLEncoder.encode(initialized.driverId, "UTF-8")
            val encodedEmail = URLEncoder.encode(email, "UTF-8")
            // Endpoint acordado para la integración MarketAI ↔ Conductores Pro.
            // También tolera una base antigua terminada en /api o /api/v1/mobile.
            val endpoint = when {
                baseUrl.endsWith("/api/v1/mobile", ignoreCase = true) -> "$baseUrl/check-license"
                baseUrl.endsWith("/api", ignoreCase = true) -> "$baseUrl/v1/mobile/check-license"
                else -> "$baseUrl/api/v1/mobile/check-license"
            }
            val queryUrl = "$endpoint?driverId=$encodedDriverId&email=$encodedEmail"

            val url = java.net.URL(queryUrl)
            conn = (url.openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "ConductoresPro-Android")
            }

            val responseCode = conn.responseCode
            if (responseCode in 200..299) {
                val responseText = conn.inputStream.bufferedReader().use { it.readText() }
                return@withContext processServerLicenseResponse(
                    prefs = prefs,
                    initialized = initialized,
                    email = email,
                    responseText = responseText,
                    publicKeyBase64 = publicKeyOverride,
                    requireSignedResponse = requireSignedResponse
                )
            } else {
                return@withContext Pair(
                    false,
                    "El servidor respondió con código $responseCode. Si transferiste, puedes enviar comprobante o usar código."
                )
            }
        } catch (e: Exception) {
            return@withContext Pair(
                false,
                "No se pudo conectar al servidor (${e.message}). Verifica tu conexión a internet."
            )
        } finally {
            conn?.disconnect()
        }
    }

    internal fun trustedCheckoutUrl(candidate: String): String? {
        val value = candidate.trim()
        if (value.isBlank()) return null
        return try {
            val uri = Uri.parse(value)
            val host = uri.host?.lowercase(Locale.ROOT) ?: return null
            val trustedHost = host == "marketai.app" || host.endsWith(".marketai.app") ||
                host == "mercadopago.com.ar" || host.endsWith(".mercadopago.com.ar") ||
                host == "mpago.la"
            value.takeIf { uri.scheme == "https" && trustedHost }
        } catch (_: Exception) {
            null
        }
    }

    internal fun processServerLicenseResponse(
        prefs: PreferencesManager,
        initialized: DriverConfig,
        email: String,
        responseText: String,
        publicKeyBase64: String = SignedLicenseVerifier.BACKEND_PUBLIC_KEY_SPKI_BASE64,
        requireSignedResponse: Boolean = !BuildConfig.DEBUG
    ): Pair<Boolean, String> {
        val json = try {
            JSONObject(responseText)
        } catch (_: Exception) {
            return Pair(false, "La respuesta del servidor no tiene un formato válido.")
        }

        val responseDriverId = json.optString("driverId", "").trim()
        if (responseDriverId.isNotBlank() &&
            !responseDriverId.equals(initialized.driverId, ignoreCase = true)
        ) {
            return Pair(false, "La respuesta del servidor no corresponde a este ID de conductor.")
        }

        val isActive = json.optBoolean("active", false)
        val isPermanent = json.optBoolean("permanent", false)
        val expiryMillis = json.optLong("expiryDate", 0L)
        val issuedAt = json.optLong("issuedAt", 0L)
        val signature = json.optString("signature", "").trim()
        val serverMsg = json.optString("message", "")
        val checkoutCandidate = json.optString("checkoutUrl", json.optString("checkout_url", ""))
        val trustedCheckout = trustedCheckoutUrl(checkoutCandidate)
            ?: initialized.mercadopagoCheckoutUrl

        val mustVerifySignature = requireSignedResponse ||
            SignedLicenseVerifier.isBackendKeyConfigured(publicKeyBase64) ||
            signature.isNotBlank()

        if (isActive && mustVerifySignature) {
            if (!SignedLicenseVerifier.isBackendKeyConfigured(publicKeyBase64)) {
                return Pair(
                    false,
                    "La verificación segura de licencias está pendiente de clave pública del servidor."
                )
            }
            val signedDriverId = responseDriverId.ifBlank { initialized.driverId }
            val verified = SignedLicenseVerifier.verifyServerSignature(
                driverId = signedDriverId,
                active = isActive,
                permanent = isPermanent,
                expiryDate = expiryMillis,
                issuedAt = issuedAt,
                signatureBase64 = signature,
                publicKeyBase64 = publicKeyBase64
            )
            if (!verified) {
                return Pair(
                    false,
                    "La firma de la licencia recibida no es válida. Se conservó tu estado local."
                )
            }
        }

        if (isActive) {
            val resolvedExpiry = when {
                expiryMillis > 0L -> maxOf(expiryMillis, initialized.subscriptionExpiryDate)
                initialized.subscriptionExpiryDate > System.currentTimeMillis() -> initialized.subscriptionExpiryDate
                else -> System.currentTimeMillis() + 30L * 24L * 60L * 60L * 1000L
            }
            val updated = initialized.copy(
                driverEmail = email,
                mercadopagoCheckoutUrl = trustedCheckout,
                isPermanentlyUnlocked = initialized.isPermanentlyUnlocked || isPermanent,
                subscriptionExpiryDate = resolvedExpiry,
                lastServerCheckTimestamp = System.currentTimeMillis(),
                lastServerSyncMessage = serverMsg.ifBlank { "Licencia confirmada por servidor" }
            )
            prefs.saveConfig(updated)
            val successMsg = if (updated.isPermanentlyUnlocked) {
                "🌟 ¡Licencia Permanente activa!"
            } else {
                "✅ ¡Suscripción verificada y activa!"
            }
            return Pair(true, "$successMsg\n$serverMsg".trim())
        } else {
            // Nunca sobrescribir ni eliminar una licencia activa local si el servidor dice inactivo.
            val updated = initialized.copy(
                driverEmail = email,
                mercadopagoCheckoutUrl = trustedCheckout,
                lastServerCheckTimestamp = System.currentTimeMillis(),
                lastServerSyncMessage = serverMsg.ifBlank { "Sin pago registrado" }
            )
            prefs.saveConfig(updated)
            val infoMsg = serverMsg.ifBlank {
                "No se encontró un abono activo para este usuario en Mercado Pago."
            }
            return Pair(false, infoMsg)
        }
    }

    /**
     * Opens the MarketAI subscription page or its Mercado Pago checkout URL,
     * prefilling driver identity. The URL must be explicitly configured by MarketAI.
     */
    fun openMercadoPagoCheckout(context: Context, config: DriverConfig, emailOverride: String? = null) {
        try {
            val email = (emailOverride ?: config.driverEmail).trim()
            val rawUrl = config.mercadopagoCheckoutUrl.trim()
            if (rawUrl.isBlank()) {
                showToast(context, "El enlace oficial de Mercado Pago todavía no fue configurado por MarketAI.")
                return
            }
            if (trustedCheckoutUrl(rawUrl) == null) {
                showToast(context, "El enlace de pago de Mercado Pago no es válido o no es seguro.")
                return
            }
            val separator = if (rawUrl.contains("?")) "&" else "?"
            val fullUrl = "$rawUrl${separator}external_reference=${URLEncoder.encode(config.driverId, "UTF-8")}&email=${URLEncoder.encode(email, "UTF-8")}"

            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(fullUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            showToast(context, "No se pudo abrir el navegador: ${e.message}")
        }
    }
}
