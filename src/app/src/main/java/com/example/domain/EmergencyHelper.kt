package com.example.domain

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.example.data.model.DriverConfig
import com.example.data.model.TripRecord
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * EmergencyHelper provides 1-tap SOS assistance directly from the floating overlay
 * and application screens. It dials emergency contacts, copies trip/location details
 * to the clipboard, and sounds an alert.
 */
object EmergencyHelper {

    fun triggerSosEmergency(context: Context, trip: TripRecord?, config: DriverConfig) {
        val appContext = context.applicationContext
        try {
            // 1. Play audible alert
            SoundChimeHelper.playSosAlertChime()

            // 2. Format emergency report and copy to clipboard
            val timeStr = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()).format(Date())
            val info = buildString {
                append("🚨 ALERTA DE SEGURIDAD CONDUCTOR 🚨\n")
                append("Fecha y Hora: $timeStr\n")
                if (trip != null) {
                    append("Plataforma: ${trip.platform}\n")
                    if (trip.origin.isNotBlank()) append("Origen: ${trip.origin}\n")
                    if (trip.destination.isNotBlank()) append("Destino: ${trip.destination}\n")
                    if (trip.isUnsafeZone) append("Zona de riesgo: ${trip.unsafeZoneName}\n")
                    if (trip.passengerRating > 0.0) append("Pasajero: ${trip.passengerRating}★\n")
                }
                append("Estado: ¡Solicito asistencia urgente!")
            }

            val clipboard = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText("SOS Info", info))

            // 3. Dial emergency phone (default 911 or user-configured number)
            val phone = if (config.sosEmergencyPhone.isNotBlank()) config.sosEmergencyPhone else "911"
            val dialIntent = Intent(Intent.ACTION_DIAL).apply {
                data = Uri.parse("tel:$phone")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            appContext.startActivity(dialIntent)

            Toast.makeText(
                appContext,
                "🚨 SOS Activado: Llamando al $phone y datos de viaje copiados al portapapeles",
                Toast.LENGTH_LONG
            ).show()
        } catch (e: Exception) {
            Toast.makeText(appContext, "Error al activar SOS: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }
}
