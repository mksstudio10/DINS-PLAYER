package com.dinsplayer.app.features.player

import kotlin.math.cos
import kotlin.math.sin

internal enum class VrRenderSurface {
    NORMAL_2D,
    SPHERICAL_360,
    CINEMA_THEATER,
}

internal fun resolveVrRenderSurface(
    mode: VrMode,
    is360Detected: Boolean,
): VrRenderSurface = when {
    mode == VrMode.NORMAL -> VrRenderSurface.NORMAL_2D
    is360Detected -> VrRenderSurface.SPHERICAL_360
    else -> VrRenderSurface.CINEMA_THEATER
}

internal fun clampCinemaAspectRatio(width: Int, height: Int): Float {
    if (width <= 0 || height <= 0) return 16f / 9f
    return (width.toFloat() / height.toFloat()).coerceIn(0.56f, 2.5f)
}

internal fun clampCinemaCameraAngles(yawDeg: Float, pitchDeg: Float): Pair<Float, Float> =
    yawDeg.coerceIn(-85f, 85f) to pitchDeg.coerceIn(-45f, 45f)

internal data class CurvedScreenMesh(
    val vertices: FloatArray,
    val uvs: FloatArray,
    val indices: ShortArray,
    val widthMeters: Float,
    val heightMeters: Float,
)

/**
 * Builds a cylindrical curved theater screen mesh centered around the viewer in -Z direction.
 * Width and height preserve [aspectRatio] cleanly within [maxHorizontalArcDeg] and [maxVerticalHeight].
 */
internal fun buildCurvedScreenMesh(
    aspectRatio: Float,
    radius: Float = 4.2f,
    maxHorizontalArcDeg: Float = 72f,
    maxVerticalHeight: Float = 2.65f,
    centerY: Float = 0.16f,
    horizontalSegments: Int = 36,
    verticalSegments: Int = 12,
    padWidthFactor: Float = 1f,
    padHeightFactor: Float = 1f,
): CurvedScreenMesh {
    val safeAspect = if (aspectRatio.isFinite() && aspectRatio > 0f) {
        aspectRatio.coerceIn(0.56f, 2.5f)
    } else {
        16f / 9f
    }

    val baseArcWidth = radius * Math.toRadians(maxHorizontalArcDeg.toDouble()).toFloat()
    val baseHeight = baseArcWidth / safeAspect
    val scale = if (baseHeight > maxVerticalHeight) maxVerticalHeight / baseHeight else 1f
    val finalArcWidth = baseArcWidth * scale * padWidthFactor
    val finalHeight = (baseHeight * scale) * padHeightFactor

    val maxArcRad = Math.toRadians(125.0).toFloat()
    val arcRad = (finalArcWidth / radius).coerceIn(0.1f, maxArcRad)

    val cols = horizontalSegments.coerceAtLeast(1)
    val rows = verticalSegments.coerceAtLeast(1)
    val vertexCount = (cols + 1) * (rows + 1)
    val vertices = FloatArray(vertexCount * 3)
    val uvs = FloatArray(vertexCount * 2)

    var vIdx = 0
    var tIdx = 0
    for (iy in 0..rows) {
        val v = iy.toFloat() / rows
        val y = centerY + (v - 0.5f) * finalHeight
        for (ix in 0..cols) {
            val u = ix.toFloat() / cols
            val theta = (u - 0.5f) * arcRad
            val x = radius * sin(theta)
            val z = -radius * cos(theta)
            vertices[vIdx++] = x
            vertices[vIdx++] = y
            vertices[vIdx++] = z
            uvs[tIdx++] = u
            uvs[tIdx++] = v
        }
    }

    val indices = ShortArray(cols * rows * 6)
    var iIdx = 0
    val stride = cols + 1
    for (iy in 0 until rows) {
        for (ix in 0 until cols) {
            val a = (iy * stride + ix).toShort()
            val b = (a + 1).toShort()
            val c = (a + stride).toShort()
            val d = (c + 1).toShort()
            indices[iIdx++] = a
            indices[iIdx++] = c
            indices[iIdx++] = b
            indices[iIdx++] = b
            indices[iIdx++] = c
            indices[iIdx++] = d
        }
    }

    return CurvedScreenMesh(
        vertices = vertices,
        uvs = uvs,
        indices = indices,
        widthMeters = arcRad * radius,
        heightMeters = finalHeight,
    )
}
