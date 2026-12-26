package com.example.domain

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.data.model.DriverConfig
import com.example.data.model.TripIncident
import com.example.data.model.TripRecord
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Prepara y comparte reportes locales de incidentes/reclamos junto a sus fotografías.
 * Nunca envía reclamos automáticamente a las plataformas.
 */
object IncidentReportExporter {

    fun formatReportText(
        incident: TripIncident,
        linkedTrip: TripRecord? = null,
        config: DriverConfig = DriverConfig()
    ): String {
        val dateFormat = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
        val sb = StringBuilder()
        sb.appendLine("REPORTE DE INCIDENTE / RECLAMO — CONDUCTORES PRO")
        sb.appendLine("================================================")
        sb.appendLine("ID Incidente: #${incident.id}")
        sb.appendLine("Fecha de registro: ${dateFormat.format(Date(incident.createdAt))}")
        sb.appendLine("Plataforma: ${incident.platform}")
        sb.appendLine("Categoría: ${incident.category}")
        sb.appendLine("Estado: ${incident.status}")
        sb.appendLine("Título: ${incident.title.ifBlank { "Sin título" }}")
        sb.appendLine()
        if (linkedTrip != null) {
            val fare = linkedTrip.actualCollectedFare ?: linkedTrip.grossFare
            sb.appendLine("--- VIAJE ASOCIADO ---")
            sb.appendLine("Viaje ID: #${linkedTrip.id} (${linkedTrip.state})")
            sb.appendLine("Fecha viaje: ${dateFormat.format(Date(linkedTrip.timestamp))}")
            sb.appendLine("Importe: ${CurrencyFormatter.format(fare, config)}")
            if (linkedTrip.distanceKm > 0.0) {
                sb.appendLine("Distancia: ${String.format(Locale.US, "%.1f", linkedTrip.distanceKm)} km")
            }
            if (linkedTrip.origin.isNotBlank()) sb.appendLine("Origen: ${linkedTrip.origin}")
            if (linkedTrip.destination.isNotBlank()) sb.appendLine("Destino: ${linkedTrip.destination}")
            if (linkedTrip.offerId.isNotBlank()) sb.appendLine("Referencia oferta: ${linkedTrip.offerId}")
            sb.appendLine()
        }
        sb.appendLine("--- OBSERVACIONES DEL CONDUCTOR ---")
        sb.appendLine(incident.description.ifBlank { "Sin observaciones adicionales." })
        sb.appendLine()
        val photos = incident.photoPaths()
        sb.appendLine("Evidencias adjuntas: ${photos.size} archivo(s)")
        photos.forEachIndexed { idx, path ->
            sb.appendLine("  ${idx + 1}. ${File(path).name}")
        }
        sb.appendLine()
        sb.appendLine("Nota: Este archivo fue generado localmente para respaldar tu reclamo manual en la app oficial.")
        return sb.toString()
    }

    fun shareIncidentReport(
        context: Context,
        incident: TripIncident,
        linkedTrip: TripRecord? = null,
        config: DriverConfig = DriverConfig()
    ): Boolean {
        return try {
            val dir = File(context.cacheDir, "incidents").apply { mkdirs() }
            val reportFile = File(dir, "incidente_${incident.id.coerceAtLeast(1L)}.txt")
            val text = formatReportText(incident, linkedTrip, config)
            reportFile.writeText(text, Charsets.UTF_8)

            val authority = "${context.packageName}.fileprovider"
            val reportUri = FileProvider.getUriForFile(context, authority, reportFile)
            val uris = ArrayList<Uri>()
            uris.add(reportUri)

            incident.photoPaths().forEach { path ->
                val f = File(path)
                if (f.exists() && f.isFile) {
                    runCatching { FileProvider.getUriForFile(context, authority, f) }
                        .getOrNull()
                        ?.let { uris.add(it) }
                }
            }

            val shareIntent = if (uris.size > 1) {
                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = "*/*"
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                    putExtra(Intent.EXTRA_SUBJECT, "Reporte de incidente: ${incident.title.ifBlank { incident.platform }}")
                    putExtra(Intent.EXTRA_TEXT, text)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            } else {
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_STREAM, reportUri)
                    putExtra(Intent.EXTRA_SUBJECT, "Reporte de incidente: ${incident.title.ifBlank { incident.platform }}")
                    putExtra(Intent.EXTRA_TEXT, text)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }

            val chooser = Intent.createChooser(shareIntent, "Compartir reporte de incidente").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        } catch (_: Exception) {
            false
        }
    }
}
