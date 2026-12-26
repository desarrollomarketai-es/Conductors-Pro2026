package com.example.domain

import android.content.Context
import com.example.data.model.DriverConfig
import com.example.data.model.DriverDocument
import com.example.data.model.MaintenanceLog
import java.util.Locale

data class VehicleAlertItem(
    val id: String,
    val title: String,
    val detail: String,
    val isUrgent: Boolean,
    val channelId: String
)

/**
 * Evalúa vencimientos reales de documentos, próximos servicios por odómetro y
 * umbral de combustible, despachando notificaciones locales sin repetir spam en el mismo día.
 */
object VehicleAlertHelper {

    private const val PREFS_NAME = "vehicle_alert_cooldowns"
    private const val COOLDOWN_MS = 24L * 60L * 60L * 1000L

    fun evaluateAlerts(
        config: DriverConfig,
        logs: List<MaintenanceLog>,
        documents: List<DriverDocument>,
        nowMillis: Long = System.currentTimeMillis()
    ): List<VehicleAlertItem> {
        val alerts = mutableListOf<VehicleAlertItem>()

        if (FuelReminderHelper.isFuelReminderDue(config)) {
            val kmStr = String.format(Locale.US, "%.0f", config.fuelReminderKmAccumulated)
            alerts.add(
                VehicleAlertItem(
                    id = "fuel_due",
                    title = "Recarga de combustible pendiente",
                    detail = "Acumulaste $kmStr km desde la última carga.",
                    isUrgent = true,
                    channelId = NotificationHelper.CHANNEL_MAINTENANCE
                )
            )
        }

        val currentKm = config.currentVehicleKm
        if (currentKm > 0.0) {
            logs.filter { it.nextDueKm > 0.0 }.forEach { log ->
                val remainingKm = log.nextDueKm - currentKm
                when {
                    remainingKm <= 0.0 -> alerts.add(
                        VehicleAlertItem(
                            id = "maint_${log.id}_overdue",
                            title = "Service vencido: ${log.title}",
                            detail = "Superado por ${String.format(Locale.US, "%.0f", -remainingKm)} km (tocaba a los ${String.format(Locale.US, "%.0f", log.nextDueKm)} km).",
                            isUrgent = true,
                            channelId = NotificationHelper.CHANNEL_MAINTENANCE
                        )
                    )
                    remainingKm <= 500.0 -> alerts.add(
                        VehicleAlertItem(
                            id = "maint_${log.id}_soon",
                            title = "Service próximo: ${log.title}",
                            detail = "Faltan ${String.format(Locale.US, "%.0f", remainingKm)} km para el próximo cambio.",
                            isUrgent = false,
                            channelId = NotificationHelper.CHANNEL_MAINTENANCE
                        )
                    )
                }
            }
        }

        documents.forEach { doc ->
            val diffMs = doc.expiryDateEpoch - nowMillis
            val daysRemaining = (diffMs / (24L * 60L * 60L * 1000L)).toInt()
            val warnDays = doc.alertDaysBefore.coerceAtLeast(1)
            when {
                diffMs <= 0L -> alerts.add(
                    VehicleAlertItem(
                        id = "doc_${doc.id}_expired",
                        title = "Documento vencido: ${doc.title}",
                        detail = "Venció hace ${(-daysRemaining).coerceAtLeast(0)} días. Renová para circular sin multas.",
                        isUrgent = true,
                        channelId = NotificationHelper.CHANNEL_DOCUMENTS
                    )
                )
                daysRemaining <= warnDays -> alerts.add(
                    VehicleAlertItem(
                        id = "doc_${doc.id}_soon",
                        title = "Vencimiento cercano: ${doc.title}",
                        detail = "Vence en $daysRemaining días.",
                        isUrgent = daysRemaining <= 3,
                        channelId = NotificationHelper.CHANNEL_DOCUMENTS
                    )
                )
            }
        }

        return alerts.sortedByDescending { it.isUrgent }
    }

    fun dispatchPendingNotifications(
        context: Context,
        alerts: List<VehicleAlertItem>,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        if (alerts.isEmpty()) return
        NotificationHelper.createNotificationChannels(context)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        alerts.filter { it.id != "fuel_due" }.forEach { alert ->
            val lastNotified = prefs.getLong(alert.id, 0L)
            if (nowMillis - lastNotified >= COOLDOWN_MS) {
                NotificationHelper.sendNotification(
                    context = context,
                    notificationId = alert.id.hashCode(),
                    channelId = alert.channelId,
                    title = alert.title,
                    content = alert.detail
                )
                prefs.edit().putLong(alert.id, nowMillis).apply()
            }
        }
    }
}
