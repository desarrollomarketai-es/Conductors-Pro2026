package com.example.domain

import java.security.MessageDigest
import java.util.Locale

data class ManualCodeGrant(
    val days: Int,
    val permanent: Boolean
)

/**
 * Soporte exclusivo del variante `debug` para pruebas manuales y QA en dispositivo.
 * Este archivo NO se compila en builds `release`.
 */
internal object LicenseDebugSupport {
    private const val DEBUG_KEYGEN_SECRET = "CONDUCTORES_PRO_KEYGEN_2026_SECRET"
    private val VALID_DAY_PLANS = listOf(30, 60, 90, 180, 365, -1)

    const val isManualDebugValidationEnabled: Boolean = true

    fun generateDebugActivationCode(driverId: String, days: Int): String {
        val cleanId = driverId.trim().uppercase(Locale.ROOT).filter { it.isLetterOrDigit() }
        val prefix = if (days < 0) "CPVIP" else "CP$days"
        val payload = "$cleanId-$prefix-$DEBUG_KEYGEN_SECRET"
        val hash = sha256(payload).take(6).uppercase(Locale.ROOT)
        return "$prefix-$hash"
    }

    fun matchManualTestCode(cleanCode: String, driverId: String): ManualCodeGrant? {
        when (cleanCode) {
            "PRO-VIP-2026" -> return ManualCodeGrant(days = -1, permanent = true)
            "CONDUCTORES-TESTER" -> return ManualCodeGrant(days = 15, permanent = false)
            "PRO-30D-OK" -> return ManualCodeGrant(days = 30, permanent = false)
            "PRO-90D-OK" -> return ManualCodeGrant(days = 90, permanent = false)
            "PRO-365D-OK" -> return ManualCodeGrant(days = 365, permanent = false)
        }

        for (days in VALID_DAY_PLANS) {
            val expectedCode = generateDebugActivationCode(driverId, days)
            if (cleanCode.equals(expectedCode, ignoreCase = true)) {
                return if (days < 0) {
                    ManualCodeGrant(days = -1, permanent = true)
                } else {
                    ManualCodeGrant(days = days, permanent = false)
                }
            }
        }
        return null
    }

    private fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
