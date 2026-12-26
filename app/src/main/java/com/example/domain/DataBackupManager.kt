package com.example.domain

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.core.content.FileProvider
import com.example.data.model.DailyShiftSummary
import com.example.data.model.DriverConfig
import com.example.data.model.MaintenanceLog
import com.example.data.model.ProcessedOfferEntity
import com.example.data.model.TripIncident
import com.example.data.model.TripRecord
import com.example.data.model.TripRoutePoint
import com.example.data.model.TripStateEvent
import com.example.data.model.WorkSession
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class BackupReadException(val code: BackupErrorCode) : Exception(code.name)

/**
 * E1.6 — Copia de seguridad `.cpbackup`.
 *
 * Este objeto solo se ocupa del archivo y del selector del sistema. El formato,
 * la validación y el checksum viven en [BackupV2]; la restauración transaccional
 * vive en `TripRepository` / `AppViewModel`.
 */
object DataBackupManager {
    private const val TAG = "DataBackupManager"
    private const val SHARED_DIR = "backups"
    private const val PRE_RESTORE_DIR = "backups/automaticos"
    private const val PRE_RESTORE_PREFIX = "pre_restore_"

    fun createAndShareBackup(
        context: Context,
        config: DriverConfig,
        trips: List<TripRecord>,
        dailyShifts: List<DailyShiftSummary>,
        maintenanceLogs: List<MaintenanceLog>,
        includesTrips: Boolean,
        appVersionName: String,
        appVersionCode: Int,
        routePoints: List<TripRoutePoint> = emptyList(),
        workSessions: List<WorkSession> = emptyList(),
        tripStateEvents: List<TripStateEvent> = emptyList(),
        processedOffers: List<ProcessedOfferEntity> = emptyList(),
        tripIncidents: List<TripIncident> = emptyList()
    ): Boolean {
        return try {
            val raw = BackupV2.build(
                config = config,
                trips = trips,
                dailyShifts = dailyShifts,
                maintenanceLogs = maintenanceLogs,
                includesTrips = includesTrips,
                appVersionName = appVersionName,
                appVersionCode = appVersionCode,
                routePoints = routePoints,
                workSessions = workSessions,
                tripStateEvents = tripStateEvents,
                processedOffers = processedOffers,
                tripIncidents = tripIncidents
            )
            val file = writeSharedBackup(context, raw)
            share(context, file, config.language, includesTrips)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Error generating backup: ${e.message}", e)
            showToast(
                context,
                "Error al crear la copia de seguridad: ${e.localizedMessage ?: "archivo no disponible"}",
                Toast.LENGTH_LONG
            )
            false
        }
    }

    /**
     * Crea la copia previa automática (incluye siempre viajes). Si falla, la
     * restauración no debe continuar.
     */
    fun createPreRestoreBackup(
        context: Context,
        config: DriverConfig,
        trips: List<TripRecord>,
        dailyShifts: List<DailyShiftSummary>,
        maintenanceLogs: List<MaintenanceLog>,
        appVersionName: String,
        appVersionCode: Int,
        routePoints: List<TripRoutePoint> = emptyList(),
        workSessions: List<WorkSession> = emptyList(),
        tripStateEvents: List<TripStateEvent> = emptyList(),
        processedOffers: List<ProcessedOfferEntity> = emptyList(),
        tripIncidents: List<TripIncident> = emptyList()
    ): File {
        val raw = BackupV2.build(
            config = config,
            trips = trips,
            dailyShifts = dailyShifts,
            maintenanceLogs = maintenanceLogs,
            includesTrips = true,
            appVersionName = appVersionName,
            appVersionCode = appVersionCode,
            routePoints = routePoints,
            workSessions = workSessions,
            tripStateEvents = tripStateEvents,
            processedOffers = processedOffers,
            tripIncidents = tripIncidents
        )

        val dir = File(context.filesDir, PRE_RESTORE_DIR).apply { mkdirs() }
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val target = uniqueFile(dir, "${PRE_RESTORE_PREFIX}$timestamp", BackupV2.FILE_EXTENSION)
        writeAtomic(target, raw)
        prunePreRestoreBackups(dir, keep = target)
        return target
    }

    fun latestPreRestoreBackup(context: Context): File? {
        val dir = File(context.filesDir, PRE_RESTORE_DIR)
        return dir.listFiles { file ->
            file.isFile &&
                file.name.startsWith(PRE_RESTORE_PREFIX) &&
                file.name.endsWith(".${BackupV2.FILE_EXTENSION}")
        }?.maxByOrNull { it.lastModified() }
    }

    fun readFromUri(context: Context, uri: Uri): String {
        val stream = try {
            context.contentResolver.openInputStream(uri)
        } catch (_: Exception) {
            null
        } ?: throw BackupReadException(BackupErrorCode.UNREADABLE)

        return try {
            stream.use { readLimited(it) }
        } catch (e: BackupReadException) {
            throw e
        } catch (_: Exception) {
            throw BackupReadException(BackupErrorCode.UNREADABLE)
        }
    }

    fun readFile(file: File): String {
        return try {
            file.inputStream().use { readLimited(it) }
        } catch (e: BackupReadException) {
            throw e
        } catch (_: Exception) {
            throw BackupReadException(BackupErrorCode.UNREADABLE)
        }
    }

    // ---------------------------------------------------------------------
    // Internos
    // ---------------------------------------------------------------------

    private fun readLimited(stream: InputStream): String {
        val buffer = ByteArray(64 * 1024)
        val output = ByteArrayOutputStream()
        var total = 0L
        while (true) {
            val read = stream.read(buffer)
            if (read == -1) break
            total += read
            if (total > BackupV2.MAX_FILE_BYTES) {
                throw BackupReadException(BackupErrorCode.TOO_LARGE)
            }
            output.write(buffer, 0, read)
        }
        return output.toString(StandardCharsets.UTF_8.name())
    }

    private fun writeSharedBackup(context: Context, raw: String): File {
        val dir = File(context.cacheDir, SHARED_DIR).apply { mkdirs() }
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val target = uniqueFile(dir, "conductorespro_backup_$timestamp", BackupV2.FILE_EXTENSION)
        writeAtomic(target, raw)
        return target
    }

    private fun writeAtomic(target: File, raw: String) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        try {
            FileOutputStream(tmp).use { stream ->
                stream.write(raw.toByteArray(StandardCharsets.UTF_8))
                stream.flush()
                stream.fd.sync()
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        } catch (e: Exception) {
            tmp.delete()
            target.delete()
            throw e
        }
    }

    private fun uniqueFile(dir: File, baseName: String, extension: String): File {
        var candidate = File(dir, "$baseName.$extension")
        var index = 2
        while (candidate.exists()) {
            candidate = File(dir, "${baseName}_$index.$extension")
            index++
        }
        return candidate
    }

    private fun prunePreRestoreBackups(dir: File, keep: File) {
        dir.listFiles { file ->
            file.isFile &&
                file.name.startsWith(PRE_RESTORE_PREFIX) &&
                file.name.endsWith(".${BackupV2.FILE_EXTENSION}") &&
                file.name != keep.name
        }?.forEach { old ->
            if (!old.delete()) {
                Log.w(TAG, "No se pudo borrar copia previa antigua: ${old.name}")
            }
        }
    }

    private fun share(context: Context, file: File, language: String, includesTrips: Boolean) {
        val authority = "${context.packageName}.fileprovider"
        val uri: Uri = FileProvider.getUriForFile(context, authority, file)

        val subject = when (language) {
            "en" -> "Conductores Pro backup"
            "pt" -> "Backup do Conductores Pro"
            else -> "Copia de seguridad - Conductores Pro"
        }
        val text = when (language) {
            "en" -> if (includesTrips) {
                "Backup with settings, shifts, maintenance and trips. Keep this file safe."
            } else {
                "Backup with settings, shifts and maintenance (without trip history). Keep this file safe."
            }
            "pt" -> if (includesTrips) {
                "Backup com configurações, turnos, manutenção e viagens. Guarde este arquivo em local seguro."
            } else {
                "Backup com configurações, turnos e manutenção (sem histórico de viagens). Guarde este arquivo em local seguro."
            }
            else -> if (includesTrips) {
                "Copia con configuración, turnos, mantenimiento y viajes. Guardá este archivo en un lugar seguro."
            } else {
                "Copia con configuración, turnos y mantenimiento (sin historial de viajes). Guardá este archivo en un lugar seguro."
            }
        }

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        val chooserTitle = when (language) {
            "en" -> "Save or share backup"
            "pt" -> "Salvar ou compartilhar backup"
            else -> "Guardar o enviar copia de seguridad"
        }
        val chooser = Intent.createChooser(shareIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    private fun showToast(context: Context, message: String, duration: Int = Toast.LENGTH_SHORT) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(context.applicationContext, message, duration).show()
        }
    }
}
