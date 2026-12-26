package com.example.domain

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.core.content.FileProvider
import com.example.data.model.DriverConfig
import com.example.data.model.TripRecord
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object TripReportExporter {
    private const val TAG = "TripReportExporter"

    private fun showToast(context: Context, message: String, duration: Int = Toast.LENGTH_SHORT) {
        val appContext = context.applicationContext
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(appContext, message, duration).show()
        }
    }

    /**
     * Exports a list of TripRecords to a standard UTF-8 CSV file with BOM
     * (for full Microsoft Excel and Google Sheets compatibility) and opens
     * the system share sheet so the user can send via WhatsApp, Drive, Gmail, etc.
     */
    fun exportTripsToCsv(context: Context, trips: List<TripRecord>, config: DriverConfig): Boolean {
        if (trips.isEmpty()) {
            val emptyMsg = when (config.language) {
                "en" -> "No trips available to export."
                "pt" -> "Não há viagens disponíveis para exportar."
                else -> "No hay viajes disponibles para exportar."
            }
            showToast(context, emptyMsg)
            return false
        }

        return try {
            val reportsDir = File(context.cacheDir, "reports").apply {
                if (!exists()) mkdirs()
            }

            val timestampStr = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val fileName = "reporte_viajes_$timestampStr.csv"
            val file = File(reportsDir, fileName)

            FileOutputStream(file).use { fos ->
                // UTF-8 BOM so Excel opens with proper accents and currency symbols
                fos.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))

                OutputStreamWriter(fos, StandardCharsets.UTF_8).use { writer ->
                    writer.write(generateCsvContent(trips, config))
                    writer.flush()
                }
            }

            // Generate content URI with FileProvider
            val authority = "${context.packageName}.fileprovider"
            val uri: Uri = FileProvider.getUriForFile(context, authority, file)

            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/csv"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Reporte de Viajes - Conductores Pro")
                val shareText = when (config.language) {
                    "en" -> "Attached is the export of ${trips.size} trips in CSV format."
                    "pt" -> "Segue anexo o relatório de ${trips.size} viagens em formato CSV."
                    else -> "Adjunto reporte de ${trips.size} viajes en formato CSV compatible con Excel."
                }
                putExtra(Intent.EXTRA_TEXT, shareText)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

            val chooser = Intent.createChooser(shareIntent, "Compartir Reporte de Viajes (CSV/Excel)").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Error exporting CSV: ${e.message}", e)
            val errorMsg = when (config.language) {
                "en" -> "Error exporting CSV: ${e.localizedMessage}"
                "pt" -> "Erro ao exportar CSV: ${e.localizedMessage}"
                else -> "Error al exportar reporte CSV: ${e.localizedMessage}"
            }
            showToast(context, errorMsg, Toast.LENGTH_LONG)
            false
        }
    }

    /**
     * Formats a list of TripRecords into standard CSV text content.
     */
    fun generateCsvContent(trips: List<TripRecord>, config: DriverConfig = DriverConfig()): String {
        val sb = StringBuilder()
        val headers = listOf(
            "ID",
            "Fecha",
            "Hora",
            "Plataforma",
            "Tarifa Bruta (${config.currencyCode})",
            "Ganancia Neta (${config.currencyCode})",
            "Distancia (km)",
            "Duracion (min)",
            "Costo Combustible",
            "Costo Desgaste",
            "Costo Total",
            "Ganancia por Hora",
            "Ganancia por Km",
            "Margen Rentabilidad (%)",
            "Evaluacion",
            "Aceptado",
            "Rating Pasajero",
            "Viajes Pasajero",
            "Alerta Seguridad",
            "Paradas",
            "Origen",
            "Destino"
        )
        sb.append(formatCsvRow(headers)).append("\r\n")

        val dateFormat = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())
        val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

        for (trip in trips) {
            val tripDate = Date(trip.timestamp)
            val decisionText = when (trip.decision) {
                "BONUS_ELIGIBLE" -> "Apto Bono"
                "BONUS_INELIGIBLE" -> "No Apto Bono"
                "HIGHLY_PROFITABLE" -> "Excelente"
                "PROFITABLE" -> "Rentable"
                "MARGINAL" -> "Marginal"
                else -> "No Rentable"
            }

            val row = listOf(
                trip.id.toString(),
                dateFormat.format(tripDate),
                timeFormat.format(tripDate),
                trip.platform,
                String.format(Locale.US, "%.2f", trip.grossFare),
                String.format(Locale.US, "%.2f", trip.netProfit),
                String.format(Locale.US, "%.2f", trip.distanceKm),
                String.format(Locale.US, "%.1f", trip.durationMinutes),
                String.format(Locale.US, "%.2f", trip.fuelCost),
                String.format(Locale.US, "%.2f", trip.maintenanceCost),
                String.format(Locale.US, "%.2f", trip.totalCost),
                String.format(Locale.US, "%.2f", trip.profitPerHour),
                String.format(Locale.US, "%.2f", trip.profitPerKm),
                String.format(Locale.US, "%.1f", trip.profitMarginPercent),
                decisionText,
                if (trip.wasAccepted) "Si" else "No",
                if (trip.passengerRating > 0) String.format(Locale.US, "%.2f", trip.passengerRating) else "N/A",
                if (trip.passengerTrips >= 0) trip.passengerTrips.toString() else "N/A",
                if (trip.isUnsafeZone || trip.passengerFilterAlert.isNotEmpty()) {
                    listOf(trip.unsafeZoneName, trip.passengerFilterAlert).filter { it.isNotBlank() }.joinToString(" - ")
                } else "Sin alertas",
                trip.stopsCount.toString(),
                trip.origin,
                trip.destination
            )
            sb.append(formatCsvRow(row)).append("\r\n")
        }

        return sb.toString()
    }

    private fun formatCsvRow(values: List<String>): String {
        return values.joinToString(",") { escapeCsvCell(it) }
    }

    private fun escapeCsvCell(value: String): String {
        val trimmed = value.trim()
        val needsQuotes = trimmed.contains(",") || trimmed.contains("\"") || trimmed.contains("\n") || trimmed.contains("\r")
        return if (needsQuotes) {
            "\"" + trimmed.replace("\"", "\"\"") + "\""
        } else {
            trimmed
        }
    }
}
