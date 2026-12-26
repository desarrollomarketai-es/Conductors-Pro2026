package com.example.domain.analytics

import com.example.data.model.WorkSession
import com.example.domain.BackupWorkSession

/**
 * Normaliza sesiones restauradas desde un backup.
 *
 * Una sesión abierta exportada no debe seguir abierta después de restaurar:
 * la app no está escaneando en ese momento y, si se dejara abierta, el panel
 * contaría horas de escaneo inexistentes. Se cierra con duración cero y
 * `autoClosed = true`, sin inventar tiempo.
 */
object SessionRestore {

    fun toWorkSession(session: BackupWorkSession): WorkSession {
        val closedAt = if (session.endAt > 0L) session.endAt else session.startAt
        return WorkSession(
            id = 0L,
            startAt = session.startAt,
            endAt = closedAt,
            platform = session.platform,
            source = session.source,
            autoClosed = if (session.endAt > 0L) session.autoClosed else true
        )
    }
}
