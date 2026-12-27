package com.example.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.BackupErrorCode
import com.example.domain.BackupLoadResult
import com.example.domain.BackupPreview
import com.example.domain.BackupRestoreErrorCode
import com.example.domain.BackupRestoreResult
import com.example.domain.TripRestoreChoice
import com.example.ui.viewmodel.AppViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Sección reutilizable de backup/restore E1.6. Se muestra tanto en Ajustes
 * (principal) como en la sección de viajes, sin duplicar el flujo.
 */
@Composable
fun BackupRestoreSection(viewModel: AppViewModel, lang: String) {
    val context = LocalContext.current

    var showExportDialog by remember { mutableStateOf(false) }
    var showPreviewDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<BackupPreview?>(null) }
    var choice by remember { mutableStateOf(TripRestoreChoice.REPLACE) }
    var busy by remember { mutableStateOf(false) }
    var dialogError by remember { mutableStateOf<String?>(null) }
    var dialogResult by remember { mutableStateOf<String?>(null) }

    fun runExport(includeTrips: Boolean) {
        if (busy) return
        busy = true
        viewModel.createBackup(context, includeTrips) { ok ->
            busy = false
            if (!ok) {
                dialogError = t(
                    lang,
                    "No se pudo crear la copia de seguridad. Intentá de nuevo.",
                    "The backup could not be created. Please try again.",
                    "Não foi possível criar o backup. Tente novamente."
                )
            }
        }
    }

    fun applyPreview(loaded: BackupPreview) {
        preview = loaded
        choice = if (loaded.includesTrips) TripRestoreChoice.REPLACE else TripRestoreChoice.KEEP
        showPreviewDialog = true
    }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (busy) return@rememberLauncherForActivityResult
        busy = true
        viewModel.loadBackupForRestore(context, uri) { result ->
            busy = false
            when (result) {
                is BackupLoadResult.Preview -> applyPreview(result.preview)
                is BackupLoadResult.Failure -> dialogError = loadErrorMessage(result.code, lang)
            }
        }
    }

    fun doRestore() {
        val current = preview ?: return
        showPreviewDialog = false
        busy = true
        viewModel.restorePendingBackup(choiceFor(current, choice)) { result ->
            busy = false
            when (result) {
                is BackupRestoreResult.Success -> {
                    dialogResult = successMessage(result, lang)
                    preview = null
                }
                is BackupRestoreResult.Failure -> {
                    dialogError = restoreErrorMessage(result.code, lang) +
                        (result.preRestorePath?.let {
                            "\n\n" + t(
                                lang,
                                "La copia del estado anterior quedó guardada en el almacenamiento privado de la app. Podés recuperarla con «Recuperar estado anterior».",
                                "The previous state copy was saved in the app's private storage. You can recover it with \"Recover previous state\".",
                                "A cópia do estado anterior ficou salva no armazenamento privado do app. Você pode recuperá-la com «Recuperar estado anterior»."
                            )
                        } ?: "")
                }
            }
        }
    }

    fun requestRestore() {
        val current = preview ?: return
        if (!current.includesTrips && choice == TripRestoreChoice.DELETE) {
            showDeleteConfirm = true
        } else {
            doRestore()
        }
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFF0F172A),
        border = BorderStroke(1.dp, Color(0xFF10B981).copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Backup,
                    contentDescription = null,
                    tint = Color(0xFF10B981),
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = t(
                        lang,
                        "COPIA DE SEGURIDAD Y RESTAURACIÓN",
                        "BACKUP & RESTORE DATA",
                        "BACKUP E RESTAURAÇÃO DE DADOS"
                    ),
                    color = Color(0xFF10B981),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Text(
                text = t(
                    lang,
                    "Guardá tu configuración, turnos, mantenimiento y (si querés) tus viajes. Después podés restaurarlos en este u otro teléfono.",
                    "Save your settings, shifts, maintenance and (if you want) your trips. Restore them later on this or another phone.",
                    "Salve suas configurações, turnos, manutenção e (se quiser) suas viagens. Restaure depois neste ou em outro telefone."
                ),
                color = Color(0xFFCBD5E1),
                fontSize = 11.sp,
                lineHeight = 15.sp
            )

            Button(
                onClick = { showExportDialog = true },
                enabled = !busy,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Backup, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = t(
                        lang,
                        "Crear copia de seguridad",
                        "Create backup",
                        "Criar backup"
                    ),
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            OutlinedButton(
                onClick = { picker.launch(arrayOf("application/octet-stream", "application/json", "*/*")) },
                enabled = !busy,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, Color(0xFF38BDF8)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.UploadFile, contentDescription = null, tint = Color(0xFF38BDF8), modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = t(
                        lang,
                        "Restaurar desde un archivo",
                        "Restore from a file",
                        "Restaurar de um arquivo"
                    ),
                    color = Color(0xFF38BDF8),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            TextButton(
                onClick = {
                    if (busy) return@TextButton
                    busy = true
                    viewModel.loadPreRestoreBackup { result ->
                        busy = false
                        when (result) {
                            is BackupLoadResult.Preview -> applyPreview(result.preview)
                            is BackupLoadResult.Failure -> dialogError = loadErrorMessage(result.code, lang)
                        }
                    }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.History, contentDescription = null, tint = Color(0xFF94A3B8), modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = t(
                        lang,
                        "Recuperar estado anterior",
                        "Recover previous state",
                        "Recuperar estado anterior"
                    ),
                    color = Color(0xFF94A3B8),
                    fontSize = 11.5.sp
                )
            }

            if (busy) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = Color(0xFF38BDF8)
                    )
                    Text(
                        text = t(lang, "Procesando…", "Working…", "Processando…"),
                        color = Color(0xFF94A3B8),
                        fontSize = 11.sp
                    )
                }
            }
        }
    }

    if (showExportDialog) {
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            title = {
                Text(t(lang, "Crear copia de seguridad", "Create backup", "Criar backup"))
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = t(
                            lang,
                            "¿Deseás incluir el historial de viajes?",
                            "Do you want to include your trip history?",
                            "Deseja incluir o histórico de viagens?"
                        ),
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Text(
                        text = t(
                            lang,
                            "La configuración, las preferencias, los turnos y el mantenimiento se incluyen siempre.",
                            "Settings, preferences, shifts and maintenance are always included.",
                            "Configurações, preferências, turnos e manutenção são sempre incluídos."
                        ),
                        color = Color(0xFF64748B),
                        fontSize = 12.sp
                    )
                    Button(
                        onClick = {
                            showExportDialog = false
                            runExport(includeTrips = true)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669))
                    ) {
                        Text(
                            text = t(
                                lang,
                                "Sí, incluir todos los viajes",
                                "Yes, include all trips",
                                "Sim, incluir todas as viagens"
                            ),
                            fontSize = 12.sp
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            showExportDialog = false
                            runExport(includeTrips = false)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = t(
                                lang,
                                "No, solo configuración y registros básicos",
                                "No, only settings and basic records",
                                "Não, apenas configurações e registros básicos"
                            ),
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showExportDialog = false }) {
                    Text(t(lang, "Cancelar", "Cancel", "Cancelar"))
                }
            }
        )
    }

    preview?.let { current ->
        if (showPreviewDialog) {
            AlertDialog(
                onDismissRequest = { if (!busy) showPreviewDialog = false },
                title = {
                    Text(t(lang, "Contenido de la copia", "Backup contents", "Conteúdo do backup"))
                },
                text = {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        InfoLine(
                            label = t(lang, "Creada", "Created", "Criada"),
                            value = formatCreatedAt(current.createdAt)
                        )
                        if (current.appVersionName.isNotBlank()) {
                            InfoLine(
                                label = t(lang, "Versión de la app", "App version", "Versão do app"),
                                value = current.appVersionName
                            )
                        }
                        InfoLine(
                            label = t(lang, "Configuración y preferencias", "Settings & preferences", "Configurações e preferências"),
                            value = if (current.includesSettings) {
                                t(lang, "Incluidas", "Included", "Incluídas")
                            } else {
                                t(lang, "No incluidas", "Not included", "Não incluídas")
                            }
                        )
                        InfoLine(
                            label = t(lang, "Turnos (copia / actuales)", "Shifts (backup / current)", "Turnos (backup / atuais)"),
                            value = "${current.shiftCount} / ${current.currentShiftCount}"
                        )
                        InfoLine(
                            label = t(lang, "Mantenimiento (copia / actuales)", "Maintenance (backup / current)", "Manutenção (backup / atuais)"),
                            value = "${current.maintenanceCount} / ${current.currentMaintenanceCount}"
                        )
                        if (current.incidentCount > 0 || current.currentIncidentCount > 0) {
                            InfoLine(
                                label = t(lang, "Incidentes (copia / actuales)", "Incidents (backup / current)", "Incidentes (backup / atuais)"),
                                value = "${current.incidentCount} / ${current.currentIncidentCount}"
                            )
                        }
                        InfoLine(
                            label = t(lang, "Historial de viajes", "Trip history", "Histórico de viagens"),
                            value = if (current.includesTrips) {
                                t(
                                    lang,
                                    "Incluido (${current.tripCount}) · actuales: ${current.currentTripCount}",
                                    "Included (${current.tripCount}) · current: ${current.currentTripCount}",
                                    "Incluído (${current.tripCount}) · atuais: ${current.currentTripCount}"
                                )
                            } else {
                                t(
                                    lang,
                                    "No incluido · actuales: ${current.currentTripCount}",
                                    "Not included · current: ${current.currentTripCount}",
                                    "Não incluído · atuais: ${current.currentTripCount}"
                                )
                            }
                        )

                        if (current.isPreRestore) {
                            Text(
                                text = t(
                                    lang,
                                    "Se va a recuperar el estado anterior completo, incluidos los viajes.",
                                    "The full previous state will be restored, including trips.",
                                    "O estado anterior completo será restaurado, incluindo as viagens."
                                ),
                                color = Color(0xFFF59E0B),
                                fontSize = 12.sp
                            )
                        } else if (current.includesTrips) {
                            Text(
                                text = t(
                                    lang,
                                    "¿Qué hacemos con los viajes?",
                                    "What should we do with trips?",
                                    "O que fazemos com as viagens?"
                                ),
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                            SelectionButton(
                                selected = choice == TripRestoreChoice.REPLACE,
                                text = t(
                                    lang,
                                    "Reemplazar mis viajes actuales por los del backup (recomendado)",
                                    "Replace my current trips with the backup ones (recommended)",
                                    "Substituir minhas viagens atuais pelas do backup (recomendado)"
                                ),
                                onClick = { choice = TripRestoreChoice.REPLACE }
                            )
                            SelectionButton(
                                selected = choice == TripRestoreChoice.KEEP,
                                text = t(
                                    lang,
                                    "Conservar mis viajes actuales (no importar los del backup)",
                                    "Keep my current trips (do not import the backup ones)",
                                    "Manter minhas viagens atuais (não importar as do backup)"
                                ),
                                onClick = { choice = TripRestoreChoice.KEEP }
                            )
                            if (choice == TripRestoreChoice.KEEP) {
                                Text(
                                    text = t(
                                        lang,
                                        "Vas a conservar los viajes que ya tiene este teléfono. Los viajes del backup no se van a importar ni se van a mezclar.",
                                        "You will keep the trips already on this phone. Trips from the backup will not be imported or merged.",
                                        "Você vai manter as viagens que já estão neste telefone. As viagens do backup não serão importadas nem misturadas."
                                    ),
                                    color = Color(0xFFF59E0B),
                                    fontSize = 11.5.sp
                                )
                            }
                        } else {
                            Text(
                                text = t(
                                    lang,
                                    "¿Qué hacemos con los viajes actuales?",
                                    "What should we do with current trips?",
                                    "O que fazemos com as viagens atuais?"
                                ),
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                            SelectionButton(
                                selected = choice == TripRestoreChoice.KEEP,
                                text = t(
                                    lang,
                                    "Conservar mis viajes actuales (recomendado)",
                                    "Keep my current trips (recommended)",
                                    "Manter minhas viagens atuais (recomendado)"
                                ),
                                onClick = { choice = TripRestoreChoice.KEEP }
                            )
                            SelectionButton(
                                selected = choice == TripRestoreChoice.DELETE,
                                text = t(
                                    lang,
                                    "Borrar mis viajes actuales",
                                    "Delete my current trips",
                                    "Apagar minhas viagens atuais"
                                ),
                                onClick = { choice = TripRestoreChoice.DELETE }
                            )
                            if (choice == TripRestoreChoice.DELETE) {
                                Text(
                                    text = t(
                                        lang,
                                        "Atención: si borrás los viajes actuales, no se podrán recuperar desde este backup.",
                                        "Warning: if you delete current trips, they cannot be recovered from this backup.",
                                        "Atenção: se apagar as viagens atuais, elas não poderão ser recuperadas deste backup."
                                    ),
                                    color = Color(0xFFEF4444),
                                    fontSize = 11.5.sp
                                )
                            }
                        }

                        Text(
                            text = t(
                                lang,
                                "Se guardará automáticamente una copia del estado actual antes de restaurar.",
                                "A copy of the current state will be saved automatically before restoring.",
                                "Uma cópia do estado atual será salva automaticamente antes de restaurar."
                            ),
                            color = Color(0xFF64748B),
                            fontSize = 11.sp
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = { requestRestore() },
                        enabled = !busy,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B))
                    ) {
                        Text(t(lang, "Restaurar", "Restore", "Restaurar"), fontSize = 12.sp)
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { showPreviewDialog = false },
                        enabled = !busy
                    ) {
                        Text(t(lang, "Cancelar", "Cancel", "Cancelar"))
                    }
                }
            )
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = {
                Text(t(lang, "Borrar viajes actuales", "Delete current trips", "Apagar viagens atuais"))
            },
            text = {
                Text(
                    t(
                        lang,
                        "Esta copia no incluye viajes. Si elegís borrarlos, el historial actual de este teléfono se perderá y la copia previa automática será la única forma de recuperarlo.",
                        "This backup does not include trips. If you choose to delete them, the current history on this phone will be lost and the automatic previous copy will be the only way to recover it.",
                        "Este backup não inclui viagens. Se escolher apagá-las, o histórico atual deste telefone será perdido e a cópia anterior automática será a única forma de recuperá-lo."
                    ),
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        doRestore()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB91C1C))
                ) {
                    Text(t(lang, "Sí, borrar viajes", "Yes, delete trips", "Sim, apagar viagens"))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text(t(lang, "Cancelar", "Cancel", "Cancelar"))
                }
            }
        )
    }

    dialogError?.let { message ->
        AlertDialog(
            onDismissRequest = { dialogError = null },
            title = { Text(t(lang, "No se pudo continuar", "Could not continue", "Não foi possível continuar")) },
            text = { Text(message, fontSize = 13.sp) },
            confirmButton = {
                TextButton(onClick = { dialogError = null }) {
                    Text(t(lang, "Entendido", "OK", "Entendido"))
                }
            }
        )
    }

    dialogResult?.let { message ->
        AlertDialog(
            onDismissRequest = { dialogResult = null },
            title = { Text(t(lang, "Restauración completada", "Restore complete", "Restauração concluída")) },
            text = { Text(message, fontSize = 13.sp) },
            confirmButton = {
                TextButton(onClick = { dialogResult = null }) {
                    Text(t(lang, "Entendido", "OK", "Entendido"))
                }
            }
        )
    }
}

private fun choiceFor(preview: BackupPreview, choice: TripRestoreChoice): TripRestoreChoice =
    if (preview.isPreRestore) TripRestoreChoice.REPLACE else choice

@Composable
private fun SelectionButton(selected: Boolean, text: String, onClick: () -> Unit) {
    if (selected) {
        Button(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B))
        ) {
            Text(
                text = text,
                color = Color.White,
                fontSize = 11.5.sp,
                textAlign = TextAlign.Center
            )
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth(),
            border = BorderStroke(1.dp, Color(0xFF334155))
        ) {
            Text(
                text = text,
                color = Color(0xFFCBD5E1),
                fontSize = 11.5.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = Color(0xFF94A3B8),
            fontSize = 12.sp,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

private fun t(lang: String, es: String, en: String, pt: String): String = when (lang) {
    "en" -> en
    "pt" -> pt
    else -> es
}

private fun formatCreatedAt(raw: String): String {
    if (raw.isBlank()) return "—"
    return try {
        DateTimeFormatter
            .ofPattern("dd/MM/yyyy HH:mm")
            .withZone(ZoneId.systemDefault())
            .format(Instant.parse(raw))
    } catch (_: Exception) {
        raw
    }
}

private fun loadErrorMessage(code: BackupErrorCode, lang: String): String = when (code) {
    BackupErrorCode.TOO_LARGE -> t(
        lang,
        "El archivo es demasiado grande para ser una copia válida.",
        "The file is too large to be a valid backup.",
        "O arquivo é grande demais para ser um backup válido."
    )
    BackupErrorCode.UNREADABLE -> t(
        lang,
        "No se pudo leer el archivo.",
        "The file could not be read.",
        "Não foi possível ler o arquivo."
    )
    BackupErrorCode.INVALID_JSON -> t(
        lang,
        "El archivo está dañado o incompleto.",
        "The file is damaged or incomplete.",
        "O arquivo está danificado ou incompleto."
    )
    BackupErrorCode.WRONG_FORMAT -> t(
        lang,
        "Este archivo no es una copia de Conductores Pro.",
        "This file is not a Conductores Pro backup.",
        "Este arquivo não é um backup do Conductores Pro."
    )
    BackupErrorCode.UNSUPPORTED_VERSION -> t(
        lang,
        "Esta copia fue creada por una versión más nueva de la app. Actualizá la app e intentá de nuevo.",
        "This backup was created by a newer app version. Update the app and try again.",
        "Este backup foi criado por uma versão mais nova do app. Atualize o app e tente novamente."
    )
    BackupErrorCode.INTEGRITY -> t(
        lang,
        "La copia está dañada o fue modificada.",
        "The backup is damaged or was modified.",
        "O backup está danificado ou foi modificado."
    )
    BackupErrorCode.COUNT_MISMATCH -> t(
        lang,
        "La copia está incompleta o no es válida.",
        "The backup is incomplete or invalid.",
        "O backup está incompleto ou inválido."
    )
    BackupErrorCode.TRIPS_FLAG_MISMATCH -> t(
        lang,
        "La copia está incompleta o no es válida.",
        "The backup is incomplete or invalid.",
        "O backup está incompleto ou inválido."
    )
    BackupErrorCode.INVALID_DATA -> t(
        lang,
        "La copia contiene datos inválidos.",
        "The backup contains invalid data.",
        "O backup contém dados inválidos."
    )
    BackupErrorCode.NOT_FOUND -> t(
        lang,
        "No hay una copia previa disponible en este teléfono.",
        "There is no previous copy available on this phone.",
        "Não há uma cópia anterior disponível neste telefone."
    )
}

private fun restoreErrorMessage(code: BackupRestoreErrorCode, lang: String): String = when (code) {
    BackupRestoreErrorCode.NOTHING_PENDING -> t(
        lang,
        "No hay ninguna copia seleccionada para restaurar.",
        "There is no backup selected to restore.",
        "Não há nenhum backup selecionado para restaurar."
    )
    BackupRestoreErrorCode.PRE_RESTORE_FAILED -> t(
        lang,
        "No se pudo crear la copia de seguridad previa. No se restauró nada.",
        "The previous safety copy could not be created. Nothing was restored.",
        "Não foi possível criar a cópia de segurança anterior. Nada foi restaurado."
    )
    BackupRestoreErrorCode.RESTORE_FAILED -> t(
        lang,
        "Ocurrió un error durante la restauración. La base de datos quedó como estaba.",
        "An error occurred during the restore. The database was left unchanged.",
        "Ocorreu um erro durante a restauração. O banco de dados ficou como estava."
    )
    BackupRestoreErrorCode.ACTIVE_TRIPS_PRESENT -> t(
        lang,
        "No se puede reemplazar el historial mientras haya viajes aceptados o en curso. Finalizalos primero o elegí conservar los viajes actuales.",
        "The history cannot be replaced while accepted or in-progress trips exist. Finish them first or choose to keep current trips.",
        "O histórico não pode ser substituído enquanto houver viagens aceitas ou em andamento. Finalize-as primeiro ou escolha manter as viagens atuais."
    )
    BackupRestoreErrorCode.CONFIG_APPLY_FAILED -> t(
        lang,
        "Los datos se restauraron, pero no se pudieron aplicar las preferencias.",
        "Data was restored, but the preferences could not be applied.",
        "Os dados foram restaurados, mas as preferências não puderam ser aplicadas."
    )
}

private fun successMessage(result: BackupRestoreResult.Success, lang: String): String {
    val header = t(lang, "✅ Restauración completa", "✅ Restore complete", "✅ Restauração concluída")
    val tripsLine = if (result.keptTrips) {
        t(
            lang,
            "Viajes actuales conservados: ${result.tripCount}",
            "Current trips kept: ${result.tripCount}",
            "Viagens atuais mantidas: ${result.tripCount}"
        )
    } else {
        t(
            lang,
            "Viajes: ${result.tripCount}",
            "Trips: ${result.tripCount}",
            "Viagens: ${result.tripCount}"
        )
    }
    val lines = buildString {
        append(header)
        append("\n\n")
        append(tripsLine)
        append("\n")
        append(t(lang, "Turnos: ${result.shiftCount}", "Shifts: ${result.shiftCount}", "Turnos: ${result.shiftCount}"))
        append("\n")
        append(
            t(
                lang,
                "Mantenimiento: ${result.maintenanceCount}",
                "Maintenance: ${result.maintenanceCount}",
                "Manutenção: ${result.maintenanceCount}"
            )
        )
        if (result.incidentCount > 0) {
            append("\n")
            append(
                t(
                    lang,
                    "Incidentes: ${result.incidentCount}",
                    "Incidents: ${result.incidentCount}",
                    "Incidentes: ${result.incidentCount}"
                )
            )
        }
        result.preRestorePath?.let {
            append("\n\n")
            append(
                t(
                    lang,
                    "La copia del estado anterior quedó guardada en el almacenamiento privado de la app. Podés recuperarla con «Recuperar estado anterior».",
                    "The previous state copy was saved in the app's private storage. You can recover it with \"Recover previous state\".",
                    "A cópia do estado anterior ficou salva no armazenamento privado do app. Você pode recuperá-la com «Recuperar estado anterior»."
                )
            )
        }
    }
    return lines
}
