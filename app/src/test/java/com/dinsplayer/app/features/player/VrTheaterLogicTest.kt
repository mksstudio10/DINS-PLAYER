package com.dinsplayer.app.features.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VrTheaterLogicTest {

    @Test
    fun resolvesCinemaTheaterForNon360VideoWhenAnyVrModeEnabled() {
        assertEquals(VrRenderSurface.NORMAL_2D, resolveVrRenderSurface(VrMode.NORMAL, is360Detected = false))
        assertEquals(VrRenderSurface.NORMAL_2D, resolveVrRenderSurface(VrMode.NORMAL, is360Detected = true))

        listOf(VrMode.TOUCH, VrMode.MOTION, VrMode.VR_SPLIT).forEach { mode ->
            assertEquals(VrRenderSurface.CINEMA_THEATER, resolveVrRenderSurface(mode, is360Detected = false))
            assertEquals(VrRenderSurface.SPHERICAL_360, resolveVrRenderSurface(mode, is360Detected = true))
        }
    }

    @Test
    fun clampsAspectRatioSafely() {
        assertEquals(16f / 9f, clampCinemaAspectRatio(0, 1080), 0.001f)
        assertEquals(16f / 9f, clampCinemaAspectRatio(1920, -1), 0.001f)
        assertEquals(16f / 9f, clampCinemaAspectRatio(1920, 1080), 0.001f)
        assertEquals(4f / 3f, clampCinemaAspectRatio(1440, 1080), 0.001f)
        assertEquals(0.56f, clampCinemaAspectRatio(400, 2000), 0.001f)
        assertEquals(2.5f, clampCinemaAspectRatio(4000, 1000), 0.001f)
    }

    @Test
    fun clampsCameraYawAndPitchWithinTheaterBounds() {
        assertEquals(-85f to -45f, clampCinemaCameraAngles(-120f, -90f))
        assertEquals(85f to 45f, clampCinemaCameraAngles(140f, 80f))
        assertEquals(15f to -10f, clampCinemaCameraAngles(15f, -10f))
    }

    @Test
    fun curvedScreenMeshGeneratesValidGeometryWithinHeightBounds() {
        val landscape = buildCurvedScreenMesh(aspectRatio = 16f / 9f, maxVerticalHeight = 2.65f)
        val portrait = buildCurvedScreenMesh(aspectRatio = 9f / 16f, maxVerticalHeight = 2.65f)

        assertTrue(landscape.widthMeters > landscape.heightMeters)
        assertTrue(portrait.heightMeters <= 2.651f)
        assertTrue(portrait.widthMeters < landscape.widthMeters)

        listOf(landscape, portrait).forEach { mesh ->
            val vertexCount = mesh.vertices.size / 3
            assertTrue(vertexCount > 0)
            assertEquals(vertexCount * 2, mesh.uvs.size)
            assertTrue(mesh.indices.isNotEmpty())
            mesh.vertices.forEach { coord -> assertTrue(coord.isFinite()) }
            mesh.uvs.forEach { uv -> assertTrue(uv in 0f..1f) }
            mesh.indices.forEach { idx -> assertTrue(idx.toInt() in 0 until vertexCount) }
        }
    }
}
