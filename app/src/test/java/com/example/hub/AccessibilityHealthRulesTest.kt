package com.example.hub

import com.example.hub.diagnostics.AccessibilityHealthMonitor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pruebas JVM de las reglas de supervisión de accesibilidad.
 *
 * Lo importante que fijan estas pruebas:
 * - "sin actividad" NO es "desconectado";
 * - "habilitado en Ajustes" NO es "conectado";
 * - un heartbeat perdido sí es una anomalía real;
 * - las ofertas detectadas por OCR no cuentan como eventos de accesibilidad.
 */
class AccessibilityHealthRulesTest {

    private val rules = AccessibilityHealthMonitor.Rules

    @Test
    fun `conectado con eventos recientes esta recibiendo eventos`() {
        val state = rules.resolveState(
            masterEnabled = true,
            componentListed = true,
            connected = true,
            everConnected = true,
            lastEventAgeMs = 5_000L
        )
        assertEquals(AccessibilityHealthMonitor.HealthState.RECIBIENDO_EVENTOS, state)
    }

    @Test
    fun `conectado sin eventos recientes NO se considera desconectado`() {
        val state = rules.resolveState(
            masterEnabled = true,
            componentListed = true,
            connected = true,
            everConnected = true,
            lastEventAgeMs = AccessibilityHealthMonitor.NO_ACTIVITY_WARN_MS + 1
        )
        assertEquals(AccessibilityHealthMonitor.HealthState.SIN_ACTIVIDAD_RECIENTE, state)
    }

    @Test
    fun `conectado sin ningun evento tampoco se considera desconectado`() {
        val state = rules.resolveState(
            masterEnabled = true,
            componentListed = true,
            connected = true,
            everConnected = true,
            lastEventAgeMs = null
        )
        assertEquals(AccessibilityHealthMonitor.HealthState.SIN_ACTIVIDAD_RECIENTE, state)
    }

    @Test
    fun `habilitado sin conexion previa queda como habilitado no conectado`() {
        val state = rules.resolveState(
            masterEnabled = true,
            componentListed = true,
            connected = false,
            everConnected = false,
            lastEventAgeMs = null
        )
        assertEquals(AccessibilityHealthMonitor.HealthState.HABILITADO_NO_CONECTADO, state)
    }

    @Test
    fun `una conexion perdida queda como desconectado`() {
        val state = rules.resolveState(
            masterEnabled = true,
            componentListed = true,
            connected = false,
            everConnected = true,
            lastEventAgeMs = 10_000L
        )
        assertEquals(AccessibilityHealthMonitor.HealthState.DESCONECTADO, state)
    }

    @Test
    fun `maestro apagado con componente listado sigue deshabilitado`() {
        val state = rules.resolveState(
            masterEnabled = false,
            componentListed = true,
            connected = false,
            everConnected = true,
            lastEventAgeMs = 10_000L
        )
        assertEquals(AccessibilityHealthMonitor.HealthState.DESHABILITADO, state)
    }

    @Test
    fun `componente no listado con maestro encendido sigue deshabilitado`() {
        val state = rules.resolveState(
            masterEnabled = true,
            componentListed = false,
            connected = false,
            everConnected = false,
            lastEventAgeMs = null
        )
        assertEquals(AccessibilityHealthMonitor.HealthState.DESHABILITADO, state)
    }

    @Test
    fun `conectado con heartbeat perdido es anomalia real`() {
        val anomaly = rules.resolveAnomaly(
            masterEnabled = true,
            componentListed = true,
            connected = true,
            everConnected = true,
            heartbeatAlive = false,
            hadHeartbeat = true,
            driverExpected = false,
            lastDriverEventAgeMs = 2_000L
        )
        assertEquals(AccessibilityHealthMonitor.HealthAnomaly.HEARTBEAT_MISSING, anomaly)
    }

    @Test
    fun `ofertas detectadas sin eventos de accesibilidad es anomalia real`() {
        val anomaly = rules.resolveAnomaly(
            masterEnabled = true,
            componentListed = true,
            connected = true,
            everConnected = true,
            heartbeatAlive = true,
            hadHeartbeat = true,
            driverExpected = true,
            lastDriverEventAgeMs = AccessibilityHealthMonitor.NO_ACTIVITY_WARN_MS + 1
        )
        assertEquals(
            AccessibilityHealthMonitor.HealthAnomaly.NO_EVENTS_WHILE_DRIVING,
            anomaly
        )
    }

    @Test
    fun `sin ofertas y sin eventos no es anomalia`() {
        val anomaly = rules.resolveAnomaly(
            masterEnabled = true,
            componentListed = true,
            connected = true,
            everConnected = true,
            heartbeatAlive = true,
            hadHeartbeat = true,
            driverExpected = false,
            lastDriverEventAgeMs = null
        )
        assertEquals(AccessibilityHealthMonitor.HealthAnomaly.NONE, anomaly)
    }

    @Test
    fun `habilitado no conectado es anomalia real`() {
        val snapshot = AccessibilityHealthMonitor.Snapshot(
            state = AccessibilityHealthMonitor.HealthState.HABILITADO_NO_CONECTADO,
            anomaly = AccessibilityHealthMonitor.HealthAnomaly.ENABLED_NOT_CONNECTED
        )
        assertTrue(snapshot.hasRealAnomaly)
        assertEquals("Habilitado, sin conexión", snapshot.stateLabel())
    }

    @Test
    fun `sin actividad reciente sin anomalia no es alarma`() {
        val snapshot = AccessibilityHealthMonitor.Snapshot(
            state = AccessibilityHealthMonitor.HealthState.SIN_ACTIVIDAD_RECIENTE,
            anomaly = AccessibilityHealthMonitor.HealthAnomaly.NONE
        )
        assertFalse(snapshot.hasRealAnomaly)
        assertEquals("Sin actividad reciente", snapshot.stateLabel())
    }

    @Test
    fun `deshabilitado no se presenta como caida`() {
        val snapshot = AccessibilityHealthMonitor.Snapshot(
            state = AccessibilityHealthMonitor.HealthState.DESHABILITADO,
            anomaly = AccessibilityHealthMonitor.HealthAnomaly.SETTING_OFF
        )
        assertFalse(snapshot.hasRealAnomaly)
        assertEquals("Desactivado", snapshot.stateLabel())
    }
}
