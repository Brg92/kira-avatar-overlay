package com.kira.avatar.core.common

/**
 * Pure math and normalized-coordinate utilities shared across domain and overlay layers.
 */
object NormalizedMath {

    /**
     * Linearly interpolates between [start] and [end] by [fraction] clamped to `0.0f..1.0f`.
     */
    fun lerp(start: Float, end: Float, fraction: Float): Float {
        val t = fraction.coerceIn(0f, 1f)
        return start + (end - start) * t
    }

    /**
     * Converts a pixel coordinate into a normalized `0.0f..1.0f` coordinate.
     * Returns `0f` when [totalPixels] is non-positive.
     */
    fun toNormalized(pixels: Float, totalPixels: Int): Float {
        if (totalPixels <= 0) return 0f
        return pixels / totalPixels.toFloat()
    }

    /**
     * Converts a normalized `0.0f..1.0f` coordinate into pixel units.
     */
    fun toPixels(normalized: Float, totalPixels: Int): Int {
        if (totalPixels <= 0) return 0
        return (normalized * totalPixels).toInt()
    }
}
