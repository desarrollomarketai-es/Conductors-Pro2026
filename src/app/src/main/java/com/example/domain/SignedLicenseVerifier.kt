package com.example.domain

import java.net.URI
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import org.json.JSONObject

data class SignedOfflineGrant(
    val driverId: String,
    val days: Int,
    val permanent: Boolean,
    val issuedAt: Long,
    val expiresAt: Long
)

/**
 * Contrato criptográfico para verificación futura de licencias firmadas por el
 * backend (sin llaves privadas ni secretos de generación en la app).
 *
 * Algoritmo estándar: ECDSA P-256 (`SHA256withECDSA`) con clave pública X.509 SPKI.
 */
object SignedLicenseVerifier {

    /**
     * Se completará únicamente cuando MarketAI despliegue la firma real en el backend.
     * Mientras esté vacía, la app no confía en respuestas sin firma en builds release.
     */
    const val BACKEND_PUBLIC_KEY_SPKI_BASE64: String = ""

    const val OFFLINE_TOKEN_PREFIX = "CP-SIG1."

    private const val KEY_ALGORITHM = "EC"
    private const val SIGNATURE_ALGORITHM = "SHA256withECDSA"

    fun isBackendKeyConfigured(
        publicKeyBase64: String = BACKEND_PUBLIC_KEY_SPKI_BASE64
    ): Boolean = publicKeyBase64.isNotBlank()

    /**
     * Valida que la URL de licencias use HTTPS y tenga un host válido sin credenciales embebidas.
     */
    fun isTrustedServerUrl(url: String, allowHttpInDebug: Boolean = false): Boolean {
        val trimmed = url.trim()
        if (trimmed.isBlank() || trimmed.any { it.isWhitespace() }) return false
        return try {
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase() ?: return false
            val allowedScheme = scheme == "https" || (allowHttpInDebug && scheme == "http")
            val host = uri.host
            allowedScheme && !host.isNullOrBlank() && uri.userInfo.isNullOrBlank()
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Formato canónico que el backend debe firmar con ECDSA P-256 (`SHA256withECDSA`):
     * `v1|<driverId>|<active>|<permanent>|<expiryDate>|<issuedAt>`
     */
    fun canonicalServerMessage(
        driverId: String,
        active: Boolean,
        permanent: Boolean,
        expiryDate: Long,
        issuedAt: Long
    ): String = "v1|${driverId.trim()}|$active|$permanent|$expiryDate|$issuedAt"

    fun verifyServerSignature(
        driverId: String,
        active: Boolean,
        permanent: Boolean,
        expiryDate: Long,
        issuedAt: Long,
        signatureBase64: String,
        publicKeyBase64: String = BACKEND_PUBLIC_KEY_SPKI_BASE64
    ): Boolean {
        if (driverId.isBlank() || issuedAt <= 0L || signatureBase64.isBlank()) return false
        val message = canonicalServerMessage(
            driverId = driverId,
            active = active,
            permanent = permanent,
            expiryDate = expiryDate,
            issuedAt = issuedAt
        )
        return verifyBytes(
            payload = message.toByteArray(Charsets.UTF_8),
            signatureBase64 = signatureBase64,
            publicKeyBase64 = publicKeyBase64
        )
    }

    /**
     * Valida tokens offline firmados por el servidor:
     * `CP-SIG1.<base64UrlPayload>.<base64UrlSignature>`
     *
     * El payload JSON debe incluir:
     * `{"v":1,"driverId":"CP-XXXX-YY","days":30,"permanent":false,"issuedAt":1700000000000,"expiresAt":1702592000000}`
     */
    fun parseAndVerifyOfflineToken(
        token: String,
        expectedDriverId: String,
        publicKeyBase64: String = BACKEND_PUBLIC_KEY_SPKI_BASE64,
        nowMillis: Long = System.currentTimeMillis()
    ): SignedOfflineGrant? {
        val trimmed = token.trim()
        if (!trimmed.startsWith(OFFLINE_TOKEN_PREFIX, ignoreCase = true)) return null
        if (!isBackendKeyConfigured(publicKeyBase64)) return null

        val parts = trimmed.split('.')
        if (parts.size != 3) return null
        val payloadPart = parts[1]
        val signaturePart = parts[2]
        if (payloadPart.isBlank() || signaturePart.isBlank()) return null

        val payloadBytes = decodeBase64Flexible(payloadPart) ?: return null
        if (!verifyBytes(payloadPart.toByteArray(Charsets.UTF_8), signaturePart, publicKeyBase64)) {
            return null
        }

        return try {
            val json = JSONObject(String(payloadBytes, Charsets.UTF_8))
            if (json.optInt("v", 0) != 1) return null
            val tokenDriverId = json.optString("driverId", "").trim()
            if (tokenDriverId.isBlank() || !tokenDriverId.equals(expectedDriverId.trim(), ignoreCase = true)) {
                return null
            }
            val permanent = json.optBoolean("permanent", false)
            val days = json.optInt("days", 0)
            if (!permanent && days <= 0) return null
            val issuedAt = json.optLong("issuedAt", 0L)
            val expiresAt = json.optLong("expiresAt", 0L)
            if (issuedAt <= 0L) return null
            if (expiresAt > 0L && nowMillis > expiresAt) return null

            SignedOfflineGrant(
                driverId = tokenDriverId,
                days = days,
                permanent = permanent,
                issuedAt = issuedAt,
                expiresAt = expiresAt
            )
        } catch (_: Exception) {
            null
        }
    }

    internal fun verifyBytes(
        payload: ByteArray,
        signatureBase64: String,
        publicKeyBase64: String
    ): Boolean {
        if (publicKeyBase64.isBlank() || signatureBase64.isBlank()) return false
        return try {
            val keyBytes = decodeBase64Flexible(publicKeyBase64) ?: return false
            val sigBytes = decodeBase64Flexible(signatureBase64) ?: return false
            val keySpec = X509EncodedKeySpec(keyBytes)
            val publicKey = KeyFactory.getInstance(KEY_ALGORITHM).generatePublic(keySpec)
            val verifier = Signature.getInstance(SIGNATURE_ALGORITHM)
            verifier.initVerify(publicKey)
            verifier.update(payload)
            verifier.verify(sigBytes)
        } catch (_: Exception) {
            false
        }
    }

    private fun decodeBase64Flexible(input: String): ByteArray? {
        val cleaned = input.trim()
        return runCatching { Base64.getUrlDecoder().decode(cleaned) }.getOrNull()
            ?: runCatching { Base64.getDecoder().decode(cleaned) }.getOrNull()
    }
}
