package com.example

import com.example.domain.BackupWorkSession
import com.example.domain.analytics.SessionRestore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionRestoreTest {

    @Test
    fun closedSessionKeepsItsDuration() {
        val restored = SessionRestore.toWorkSession(
            BackupWorkSession(startAt = 1_000L, endAt = 61_000L, platform = "Uber")
        )
        assertEquals(1_000L, restored.startAt)
        assertEquals(61_000L, restored.endAt)
        assertFalse(restored.isOpen)
        assertFalse(restored.autoClosed)
        assertEquals("Uber", restored.platform)
    }

    @Test
    fun openSessionIsClosedWithoutInventingTime() {
        val restored = SessionRestore.toWorkSession(
            BackupWorkSession(startAt = 5_000L, endAt = 0L)
        )
        assertEquals(5_000L, restored.startAt)
        assertEquals(5_000L, restored.endAt)
        assertFalse(restored.isOpen)
        assertTrue(restored.autoClosed)
    }
}
