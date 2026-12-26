package com.example.domain

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log

class TripNotificationListenerService : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        if (sbn == null) return

        try {
            val packageName = sbn.packageName?.lowercase() ?: ""
            if (!com.example.hub.detector.CaptureDispatcher.isSupportedDriverPackage(packageName)) return

            // 1. Ignore ongoing / persistent driver status notifications (e.g. "En línea", "Buscando viajes")
            if (sbn.isOngoing || (sbn.notification.flags and android.app.Notification.FLAG_ONGOING_EVENT != 0)) {
                return
            }

            val extras = sbn.notification?.extras ?: return
            val title = extras.getCharSequence("android.title")?.toString() ?: ""
            val text = extras.getCharSequence("android.text")?.toString() ?: ""
            val bigText = extras.getCharSequence("android.bigText")?.toString() ?: ""
            val subText = extras.getCharSequence("android.subText")?.toString() ?: ""
            val tickerText = sbn.notification?.tickerText?.toString() ?: ""

            val combinedText = "$title\n$text\n$bigText\n$subText\n$tickerText".trim()
            if (combinedText.length < 6) return

            val lower = combinedText.lowercase()

            // 2. Reject WhatsApp, Telegram, or chat signals in notifications
            if (AppFilterGuard.containsBlockedChatOrMediaSignals(combinedText)) {
                return
            }

            // 3. Reject non-offer notifications (status, earnings, promos, account, support, reviews)
            if (lower.contains("en línea") ||
                lower.contains("en linea") ||
                lower.contains("conectado") ||
                lower.contains("desconectado") ||
                lower.contains("buscando viajes") ||
                lower.contains("esperando solicitudes") ||
                lower.contains("ganancias") ||
                lower.contains("ingresos") ||
                lower.contains("resumen") ||
                lower.contains("saldo") ||
                lower.contains("billetera") ||
                lower.contains("carteira") ||
                lower.contains("ganhos") ||
                lower.contains("promoción") ||
                lower.contains("promocion") ||
                lower.contains("misión") ||
                lower.contains("mision") ||
                lower.contains("desafío") ||
                lower.contains("desafio") ||
                lower.contains("premio") ||
                lower.contains("gana hasta") ||
                lower.contains("invita") ||
                lower.contains("mensaje de") ||
                lower.contains("chat de") ||
                lower.contains("soporte") ||
                lower.contains("seguridad") ||
                lower.contains("verificación") ||
                lower.contains("documento") ||
                lower.contains("calificación") ||
                lower.contains("estrellas") ||
                lower.contains("facturación") ||
                lower.contains("balance cabify") ||
                lower.contains("recordatorio de reserva") ||
                lower.contains("recibo")
            ) {
                return
            }

            // 4. Require POSITIVE proof of an incoming ride offer alert notification
            val isAuthenticOfferAlert = lower.contains("nuevo viaje") ||
                    lower.contains("nueva solicitud") ||
                    lower.contains("viaje disponible") ||
                    lower.contains("solicitud de viaje") ||
                    lower.contains("petición de viaje") ||
                    lower.contains("nueva petición") ||
                    lower.contains("reserva asignada") ||
                    lower.contains("radar de viajes") ||
                    lower.contains("radar de viagens") ||
                    lower.contains("toca para aceptar") ||
                    lower.contains("toque para aceitar") ||
                    lower.contains("desliza para aceptar") ||
                    lower.contains("oferta de viaje") ||
                    lower.contains("viaje exclusivo") ||
                    lower.contains("aceptar por") ||
                    lower.contains("poné tu precio") ||
                    lower.contains("pone tu precio") ||
                    lower.contains("oferta del pasajero") ||
                    lower.contains("oferta do passageiro") ||
                    lower.contains("nueva reserva") ||
                    lower.contains("solicitação de corrida") ||
                    lower.contains("nova corrida") ||
                    lower.contains("corrida disponível")

            if (!isAuthenticOfferAlert) {
                return
            }

            val prefs = com.example.data.local.PreferencesManager.getInstance(applicationContext)
            if (!prefs.getScannerEnabled()) return
            val config = prefs.getConfig()
            if (!config.isSubscriptionValid()) return

            Log.d(TAG, "Authentic offer notification received from $packageName: $combinedText")

            val obs = com.example.hub.detector.CaptureDispatcher.dispatch(
                rawText = combinedText,
                sourcePackage = packageName,
                captureMethod = com.example.hub.model.CaptureMethod.NOTIFICATION
            )
            if (obs != null) {
                com.example.hub.engine.HubEngine.getInstance(applicationContext)
                    .processObservation(obs)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in onNotificationPosted: ${e.message}")
        }
    }

    companion object {
        private const val TAG = "TripNotificationListener"

        fun isNotificationAccessGranted(context: Context): Boolean {
            return try {
                val cn = ComponentName(context, TripNotificationListenerService::class.java)
                val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
                flat != null && flat.contains(cn.flattenToString())
            } catch (e: Exception) {
                false
            }
        }
    }
}
