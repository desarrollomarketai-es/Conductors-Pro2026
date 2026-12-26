package com.example.hub.diagnostics

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Trazas de diagnóstico para el ciclo de vida de una oferta.
 *
 * No decide nada ni modifica estados: solo registra una línea por etapa para
 * poder correlacionar la oferta que muestra la plataforma, la que detecta
 * Accessibility, la que guarda Room y la que muestra el HUD.
 *
 * Cada línea incluye un `ref` (id de oferta) cuando ya existe. Antes de tener
 * id se usa el paquete y el hash del texto de pantalla para relacionar eventos.
 *
 * Se escribe en Logcat (tag [TAG]) y en `filesDir/hub_trace.log`, con rotación
 * simple para no crecer sin límite. No registra direcciones ni datos del
 * pasajero: solo ids, estados, conteos y etiquetas de botones recortadas.
 */
object HubTrace {
    const val TAG = "HUB_TRACE"

    private const val FILE_NAME = "hub_trace.log"
    private const val MAX_BYTES = 1_000_000L

    @Volatile
    private var appContext: Context? = null

    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val timeFormat = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    }

    fun init(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
        }
    }

    fun mark(stage: String, ref: String? = null, vararg fields: Pair<String, Any?>) {
        val now = System.currentTimeMillis()
        val line = buildString {
            append("ts=").append(now)
            append(" t=").append(timeFormat.get()?.format(Date(now)) ?: "")
            append(" stage=").append(stage)
            if (!ref.isNullOrBlank()) {
                append(" ref=").append(sanitize(ref))
            }
            for ((key, value) in fields) {
                if (value == null) continue
                append(' ').append(key).append('=').append(sanitize(value.toString()))
            }
        }

        // Logcat primero: es la fuente principal durante la prueba en teléfono.
        Log.i(TAG, line)

        val context = appContext ?: return
        io.launch {
            runCatching {
                val file = File(context.filesDir, FILE_NAME)
                if (file.length() > MAX_BYTES) {
                    val previous = File(context.filesDir, "$FILE_NAME.1")
                    if (previous.exists()) previous.delete()
                    file.renameTo(previous)
                }
                file.appendText(line + "\n")
            }
        }
    }

    fun filePath(context: Context): String =
        File(context.applicationContext.filesDir, FILE_NAME).absolutePath

    private fun sanitize(value: String): String =
        value.replace('\n', ' ').replace('\r', ' ').trim().take(140)
}
