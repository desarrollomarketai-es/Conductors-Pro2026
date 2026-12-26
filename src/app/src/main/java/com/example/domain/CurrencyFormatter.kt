package com.example.domain

import com.example.data.model.DriverConfig
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

object CurrencyFormatter {
    fun format(amount: Double, config: DriverConfig): String {
        return format(amount, config.currencySymbol, config.currencyCode, config.language)
    }

    fun format(
        amount: Double,
        currencySymbol: String = "$",
        currencyCode: String = "ARS",
        language: String = "es"
    ): String {
        val preset = CountryCatalog.countries.firstOrNull { it.currencyCode.equals(currencyCode, ignoreCase = true) }
        val usesDecimals = preset?.usesDecimals ?: (amount < 500.0 && amount % 1.0 != 0.0)

        val locale = when (language.lowercase()) {
            "pt" -> Locale("pt", "BR")
            "en" -> Locale.US
            else -> Locale("es", "AR")
        }

        val symbols = DecimalFormatSymbols(locale)
        val pattern = if (usesDecimals) {
            "#,##0.00"
        } else {
            "#,##0"
        }

        val df = DecimalFormat(pattern, symbols)
        val formattedNumber = df.format(amount)

        val symbol = currencySymbol.ifBlank { "$" }
        return when {
            symbol.endsWith("$") || symbol == "R$" || symbol == "C$" || symbol == "RD$" || symbol == "\$U" -> "$symbol $formattedNumber"
            symbol == "S/" || symbol == "Bs" || symbol == "Gs" || symbol == "₡" -> "$symbol $formattedNumber"
            else -> "$symbol$formattedNumber"
        }
    }

    fun formatKm(km: Double, language: String = "es"): String {
        return formatDistance(km, "km", language)
    }

    fun formatDistance(distance: Double, config: DriverConfig): String {
        return formatDistance(distance, config.distanceUnit, config.language)
    }

    fun formatDistance(distance: Double, distanceUnit: String = "km", language: String = "es"): String {
        val locale = when (language.lowercase()) {
            "pt" -> Locale("pt", "BR")
            "en" -> Locale.US
            else -> Locale("es", "AR")
        }
        val symbols = DecimalFormatSymbols(locale)
        val df = DecimalFormat("#,##0.#", symbols)
        val unitLabel = if (distanceUnit.equals("mi", ignoreCase = true)) "mi" else "km"
        return "${df.format(distance)} $unitLabel"
    }

    fun formatRatePerDistance(rate: Double, config: DriverConfig): String {
        val formattedCurrency = format(rate, config)
        val unitLabel = if (config.distanceUnit.equals("mi", ignoreCase = true)) "mi" else "km"
        return "$formattedCurrency/$unitLabel"
    }

    fun formatFuelPrice(price: Double, config: DriverConfig): String {
        val formattedCurrency = format(price, config)
        return "$formattedCurrency/${config.fuelUnit}"
    }

    fun formatOdometer(distance: Double, config: DriverConfig): String {
        return "${formatOdometer(distance, config.language)} ${config.distanceUnit.uppercase()}"
    }

    fun formatOdometer(km: Double, language: String = "es"): String {
        val locale = when (language.lowercase()) {
            "pt" -> Locale("pt", "BR")
            "en" -> Locale.US
            else -> Locale("es", "AR")
        }
        val symbols = DecimalFormatSymbols(locale)
        val df = DecimalFormat("#,##0", symbols)
        return df.format(km)
    }
}
