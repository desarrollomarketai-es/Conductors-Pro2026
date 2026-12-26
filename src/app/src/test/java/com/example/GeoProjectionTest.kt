package com.example

import com.example.domain.geo.GeoPoint
import com.example.domain.geo.GeoProjection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoProjectionTest {

    @Test
    fun invalidCoordinatesAreRejected() {
        assertFalse(GeoProjection.isValidCoordinate(0.0, 0.0))
        assertFalse(GeoProjection.isValidCoordinate(91.0, 10.0))
        assertFalse(GeoProjection.isValidCoordinate(-91.0, 10.0))
        assertFalse(GeoProjection.isValidCoordinate(10.0, 181.0))
        assertFalse(GeoProjection.isValidCoordinate(10.0, -181.0))
        assertTrue(GeoProjection.isValidCoordinate(-34.6, -58.4))
        assertTrue(GeoProjection.isValidCoordinate(0.0, 10.0))
    }

    @Test
    fun northIsUpAndEastIsRight() {
        val projection = GeoProjection(
            points = listOf(
                GeoPoint(-34.70, -58.50),
                GeoPoint(-34.50, -58.30)
            ),
            width = 200f,
            height = 200f,
            padding = 10f
        )

        val southWest = projection.project(-34.70, -58.50)
        val northEast = projection.project(-34.50, -58.30)

        assertTrue(northEast.x > southWest.x)
        assertTrue(northEast.y < southWest.y)
    }

    @Test
    fun allPointsStayInsideCanvas() {
        val points = listOf(
            GeoPoint(-34.70, -58.50),
            GeoPoint(-34.50, -58.30),
            GeoPoint(-34.60, -58.40)
        )
        val projection = GeoProjection(points, width = 320f, height = 150f, padding = 8f)

        points.forEach { point ->
            val projected = projection.project(point.lat, point.lng)
            assertTrue(projected.x in 0f..320f)
            assertTrue(projected.y in 0f..150f)
        }
    }

    @Test
    fun aspectRatioIsPreserved() {
        // 1 grado de latitud y 2 de longitud: el ancho dibujado debe ser mayor
        // que el alto, sin estirarse para llenar todo el canvas.
        val points = listOf(
            GeoPoint(-35.0, -59.0),
            GeoPoint(-34.0, -57.0)
        )
        val projection = GeoProjection(points, width = 400f, height = 400f, padding = 0f)
        val a = projection.project(points[0].lat, points[0].lng)
        val b = projection.project(points[1].lat, points[1].lng)

        val drawnWidth = kotlin.math.abs(b.x - a.x)
        val drawnHeight = kotlin.math.abs(b.y - a.y)
        assertTrue(drawnWidth > drawnHeight)
        // Con cos(34.5°) ≈ 0.82 el ancho no debe superar demasiado al doble.
        assertTrue(drawnWidth < drawnHeight * 2.1f)
    }

    @Test
    fun singlePointIsCentered() {
        val projection = GeoProjection(
            points = listOf(GeoPoint(-34.60, -58.40)),
            width = 200f,
            height = 100f
        )
        val point = projection.project(-34.60, -58.40)
        assertEquals(100f, point.x, 0.001f)
        assertEquals(50f, point.y, 0.001f)
    }

    @Test
    fun emptyInputDoesNotCrash() {
        val projection = GeoProjection(emptyList(), width = 200f, height = 100f)
        val point = projection.project(-34.60, -58.40)
        assertEquals(100f, point.x, 0.001f)
        assertEquals(50f, point.y, 0.001f)
    }
}
