package com.example.domain

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity

object NotificationHelper {

    const val CHANNEL_MAINTENANCE = "channel_maintenance_alerts"
    const val CHANNEL_DOCUMENTS = "channel_documents_expiry"
    const val CHANNEL_SYNC = "channel_sync_backup"

    fun createNotificationChannels(context: Context) {
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return

        val maintChannel = NotificationChannel(
            CHANNEL_MAINTENANCE,
            "Alertas de Mantenimiento Vehicular",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Notificaciones sobre cambio de aceite, frenos, neumáticos y servicios preventivos."
            enableVibration(true)
        }

        val docsChannel = NotificationChannel(
            CHANNEL_DOCUMENTS,
            "Vencimiento de Documentos del Conductor",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Recordatorios de renovación de licencia, seguro obligatorio y verificación técnica."
            enableVibration(true)
        }

        val syncChannel = NotificationChannel(
            CHANNEL_SYNC,
            "Sincronización y Respaldo en la Nube",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Estado de respaldo automático y sincronización entre dispositivos."
        }

        notificationManager.createNotificationChannels(listOf(maintChannel, docsChannel, syncChannel))
    }

    fun sendNotification(
        context: Context,
        notificationId: Int,
        channelId: String,
        title: String,
        content: String
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        try {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                notificationId,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

            val builder = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(content)
                .setStyle(NotificationCompat.BigTextStyle().bigText(content))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)

            val manager = NotificationManagerCompat.from(context)
            manager.notify(notificationId, builder.build())
        } catch (_: Throwable) {
            // Safe catch for security permission or vendor OEM limitations
        }
    }
}
