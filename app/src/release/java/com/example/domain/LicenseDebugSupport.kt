package com.example.domain

data class ManualCodeGrant(
    val days: Int,
    val permanent: Boolean
)

/**
 * Variante `release`: no incluye secretos de generación ni códigos maestros locales.
 * Las activaciones comerciales deben validarse mediante respuesta firmada del backend.
 */
internal object LicenseDebugSupport {
    const val isManualDebugValidationEnabled: Boolean = false

    fun generateDebugActivationCode(driverId: String, days: Int): String = ""

    fun matchManualTestCode(cleanCode: String, driverId: String): ManualCodeGrant? = null
}
