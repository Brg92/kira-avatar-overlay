package com.kira.avatar.rendering.photoreal2d

import kotlin.math.roundToInt

/**
 * Opaque-content bounding box of a decoded frame, in pixels (inclusive edges).
 */
data class ContentBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val centerX: Float get() = (left + right) / 2f
}

/**
 * Per-frame translation applied when baking a frame onto the canvas.
 */
data class FrameShift(val dx: Int, val dy: Int)

/**
 * Normalizes the placement of the dog across actions so that every clip shares the same anchor:
 * paws on the same ground line and body centered on the canvas (spec §3.2 `BOTTOM_CENTER`).
 *
 * Source clips were cut from different footage and drift inside the canvas (e.g. `get_up` ends
 * ~20% above the ground, `roll_over` sits right of center), which shows up as jumps whenever the
 * behavior engine switches action. Aligning at decode time keeps transitions seamless.
 *
 * - [Playback.LOOP] clips get a single constant shift so internal motion (breathing, gait) is kept.
 * - [Playback.ONCE] clips start and end centered (horizontal shift interpolated between the first
 *   and last frame) and keep their paws on the ground frame by frame (lightly smoothed).
 */
object FrameAlignment {

    /** Fraction of the canvas height left empty below the paws. */
    const val GROUND_MARGIN_FRACTION = 0.008f

    fun computeShifts(
        bounds: List<ContentBounds?>,
        canvasWidth: Int,
        canvasHeight: Int,
        playback: Playback,
    ): List<FrameShift> {
        if (bounds.isEmpty()) return emptyList()
        val known = bounds.filterNotNull()
        if (known.isEmpty()) return bounds.map { FrameShift(0, 0) }

        val targetCenterX = (canvasWidth - 1) / 2f
        val targetBottom = canvasHeight - 1 - (canvasHeight * GROUND_MARGIN_FRACTION).roundToInt()

        val rawShifts: List<Pair<Float, Float>> = when (playback) {
            Playback.LOOP -> {
                val meanCenter = known.map { it.centerX }.average().toFloat()
                val lowestBottom = known.maxOf { it.bottom }
                val dx = targetCenterX - meanCenter
                val dy = (targetBottom - lowestBottom).toFloat()
                bounds.map { dx to dy }
            }
            Playback.ONCE -> {
                val firstCenter = bounds.firstNotNullOf { it }.centerX
                val lastCenter = bounds.last { it != null }!!.centerX
                val startDx = targetCenterX - firstCenter
                val endDx = targetCenterX - lastCenter
                val perFrameDy = bounds.map { b -> b?.let { (targetBottom - it.bottom).toFloat() } }
                val filledDy = fillGaps(perFrameDy)
                val smoothedDy = smooth(filledDy)
                val lastIndex = (bounds.size - 1).coerceAtLeast(1)
                bounds.indices.map { i ->
                    val t = i.toFloat() / lastIndex
                    (startDx + (endDx - startDx) * t) to smoothedDy[i]
                }
            }
        }

        return bounds.mapIndexed { i, b ->
            val (dxF, dyF) = rawShifts[i]
            var dx = dxF.roundToInt()
            var dy = dyF.roundToInt()
            if (b != null) {
                // Never push visible content out of the canvas.
                dx = dx.coerceIn(-b.left, canvasWidth - 1 - b.right)
                dy = dy.coerceIn(-b.top, canvasHeight - 1 - b.bottom)
            }
            FrameShift(dx, dy)
        }
    }

    /**
     * Computes the bounding box of pixels whose alpha exceeds [alphaThreshold] in an ARGB array.
     */
    fun contentBounds(
        argb: IntArray,
        width: Int,
        height: Int,
        alphaThreshold: Int = DEFAULT_ALPHA_THRESHOLD,
    ): ContentBounds? {
        var left = width
        var top = height
        var right = -1
        var bottom = -1
        for (y in 0 until height) {
            val rowOffset = y * width
            for (x in 0 until width) {
                val alpha = argb[rowOffset + x] ushr 24
                if (alpha > alphaThreshold) {
                    if (x < left) left = x
                    if (x > right) right = x
                    if (y < top) top = y
                    if (y > bottom) bottom = y
                }
            }
        }
        return if (right < 0) null else ContentBounds(left, top, right, bottom)
    }

    private fun fillGaps(values: List<Float?>): List<Float> {
        val fallback = values.firstNotNullOfOrNull { it } ?: 0f
        var last = fallback
        return values.map { v -> (v ?: last).also { last = it } }
    }

    private fun smooth(values: List<Float>): List<Float> = values.indices.map { i ->
        val from = (i - 1).coerceAtLeast(0)
        val to = (i + 1).coerceAtMost(values.lastIndex)
        var sum = 0f
        for (j in from..to) sum += values[j]
        sum / (to - from + 1)
    }

    const val DEFAULT_ALPHA_THRESHOLD = 40
}
