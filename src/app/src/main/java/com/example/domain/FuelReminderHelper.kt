package com.example.domain

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.local.PreferencesManager
import com.example.data.model.DriverConfig

object FuelReminderHelper {

    private const val CHANNEL_ID = "fuel_reminder_channel"
    private const val NOTIFICATION_ID = 4040

    /**
     * Updates accumulated kilometers when a trip is completed or accepted.
     * If the threshold is reached or exceeded, sends a fuel notification/alert.
     */
    fun onTripDistanceCompleted(context: Context, distanceKm: Double) {
        if (distanceKm <= 0.0) return
        val prefs = PreferencesManager.getInstance(context)
        val config = prefs.getConfig()
        if (!config.fuelReminderEnabled) return

        val newAccumulated = config.fuelReminderKmAccumulated + distanceKm
        val threshold = if (config.fuelReminderIntervalKm > 0) config.fuelReminderIntervalKm else 150.0

        val updatedConfig = config.copy(fuelReminderKmAccumulated = newAccumulated)
        prefs.saveConfig(updatedConfig)

        if (newAccumulated >= threshold) {
            triggerFuelAlert(context, updatedConfig)
        }
    }

    /**
     * Checks whether a fuel reminder is currently due.
     */
    fun isFuelReminderDue(config: DriverConfig): Boolean {
        if (!config.fuelReminderEnabled) return false
        val threshold = if (config.fuelReminderIntervalKm > 0) config.fuelReminderIntervalKm else 150.0
        return config.fuelReminderKmAccumulated >= threshold
    }

    /**
     * Resets the accumulated kilometers after the driver refuels.
     */
    fun resetFuelReminder(context: Context) {
        val prefs = PreferencesManager.getInstance(context)
        val config = prefs.getConfig()
        val updated = config.copy(
            fuelReminderKmAccumulated = 0.0,
            fuelReminderLastTimestamp = System.currentTimeMillis()
        )
        prefs.saveConfig(updated)
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(context.applicationContext, "⛽ Contador de combustible reiniciado a 0 km", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * Dispatches notification and audio alert to remind driver to refuel.
     */
    fun triggerFuelAlert(context: Context, config: DriverConfig) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        try {
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Recordatorios de Combustible / GNC",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Avisos para recargar combustible antes de quedar sin reserva"
                enableVibration(true)
            }
            notificationManager.createNotificationChannel(channel)

            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val fuelType = when (config.fuelType.uppercase()) {
                "GNC" -> "GNC"
                "ELECTRIC", "ELECTRICO" -> "Batería Eléctrica"
                else -> "Combustible"
            }
            val kmText = String.format(java.util.Locale.US, "%.0f", config.fuelReminderKmAccumulated)
            val title = "⛽ ¡Momento de Cargar $fuelType!"
            val text = "Has recorrido $kmText km desde tu última recarga. Pasa por una estación para no quedarte sin reserva."

            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(text)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()

            notificationManager.notify(NOTIFICATION_ID, notification)
        } catch (_: Exception) {}
    }
}
