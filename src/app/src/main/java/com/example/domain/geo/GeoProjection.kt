package com.example.domain.geo

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/** Punto geográfico simple, sin dependencias de Android. */
data class GeoPoint(val lat: Double, val lng: Double)

/** Resultado de proyectar un punto a píxeles del canvas. */
data class ProjectedPoint(val x: Float, val y: Float)

/**
 * Proyección equirectangular local para dibujar recorridos reales en un canvas
 * offline.
 *
 * - No inventa coordenadas: si no hay puntos válidos, el llamador simplemente
 *   no dibuja nada.
 * - Corrige la longitud por la latitud media para que las distancias no se
 *   vean estiradas.
 * - Mantiene la relación de aspecto y centra el conjunto dentro del canvas.
 */
class GeoProjection(
    points: List<GeoPoint>,
    private val width: Float,
    private val height: Float,
    padding: Float = 0f
) {
    private val pad: Float = padding.coerceIn(0f, min(width, height) / 2f - 1f)
    private val meanLatRad: Double
    private val minX: Double
    private val maxX: Double
    private val minY: Double
    private val maxY: Double
    private val scale: Double
    private val offsetX: Float
    private val offsetY: Float

    init {
        val valid = points.filter { isValidCoordinate(it.lat, it.lng) }
        val lats = valid.map { it.lat }
        val lngs = valid.map { it.lng }
        val mean = if (lats.isEmpty()) 0.0 else lats.average()
        meanLatRad = Math.toRadians(mean)
        val lngFactor = max(0.01, abs(cos(meanLatRad)))

        // x = longitud corregida; y = -latitud (norte arriba).
        val xs = lngs.map { it * lngFactor }
        val ys = lats.map { -it }
        minX = xs.minOrNull() ?: 0.0
        maxX = xs.maxOrNull() ?: 0.0
        minY = ys.minOrNull() ?: 0.0
        maxY = ys.maxOrNull() ?: 0.0

        val spanX = maxX - minX
        val spanY = maxY - minY
        val innerW = (width - 2 * pad).coerceAtLeast(1f).toDouble()
        val innerH = (height - 2 * pad).coerceAtLeast(1f).toDouble()

        scale = when {
            spanX <= 0.0 && spanY <= 0.0 -> 0.0
            spanX <= 0.0 -> innerH / spanY
            spanY <= 0.0 -> innerW / spanX
            else -> min(innerW / spanX, innerH / spanY)
        }

        val drawnW = (spanX * scale).toFloat()
        val drawnH = (spanY * scale).toFloat()
        offsetX = pad + ((width - 2 * pad) - drawnW) / 2f
        offsetY = pad + ((height - 2 * pad) - drawnH) / 2f
    }

    fun project(lat: Double, lng: Double): ProjectedPoint {
        if (scale == 0.0) {
            // Un solo punto (o todos iguales): se dibuja centrado.
            return ProjectedPoint(width / 2f, height / 2f)
        }
        val x = (lng * abs(cos(meanLatRad)) - minX) * scale
        val y = (-lat - minY) * scale
        return ProjectedPoint(
            x = (offsetX + x).toFloat().coerceIn(0f, width),
            y = (offsetY + y).toFloat().coerceIn(0f, height)
        )
    }

    companion object {
        /**
         * (0, 0) se trata como "sin dato": es el valor por defecto de la base y
         * nunca debe convertirse en una ubicación real frente a África.
         */
        fun isValidCoordinate(lat: Double, lng: Double): Boolean =
            lat in -90.0..90.0 && lng in -180.0..180.0 && !(lat == 0.0 && lng == 0.0)
    }
}
