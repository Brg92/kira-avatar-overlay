package com.kira.avatar.rendering.photoreal2d

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class FrameAlignmentTest {

    private val size = 100
    private val ground = size - 1 - 1 // GROUND_MARGIN_FRACTION * 100 rounds to 1px

    @Test
    fun contentBounds_findsOpaqueBox_andIgnoresFaintAlpha() {
        val pixels = IntArray(size * size)
        pixels[10 * size + 20] = 0xFF000000.toInt()
        pixels[30 * size + 60] = 0xFF000000.toInt()
        pixels[90 * size + 90] = 0x10000000 // below threshold

        val bounds = FrameAlignment.contentBounds(pixels, size, size)

        assertThat(bounds).isEqualTo(ContentBounds(left = 20, top = 10, right = 60, bottom = 30))
    }

    @Test
    fun contentBounds_returnsNullForTransparentFrame() {
        assertThat(FrameAlignment.contentBounds(IntArray(size * size), size, size)).isNull()
    }

    @Test
    fun once_startsAndEndsCentered_andKeepsPawsOnGround() {
        // Clip drifting right and floating up, like `get_up` / `roll_over`.
        val bounds = listOf(
            ContentBounds(50, 40, 80, 99),
            ContentBounds(55, 30, 85, 90),
            ContentBounds(60, 20, 90, 80),
        )

        val shifts = FrameAlignment.computeShifts(bounds, size, size, Playback.ONCE)

        val firstCenter = bounds[0].centerX + shifts[0].dx
        val lastCenter = bounds[2].centerX + shifts[2].dx
        assertThat(firstCenter).isWithin(1f).of(49.5f)
        assertThat(lastCenter).isWithin(1f).of(49.5f)
        assertThat(bounds[2].bottom + shifts[2].dy).isAtLeast(ground - 6)
        bounds.zip(shifts).forEach { (b, s) ->
            assertThat(b.bottom + s.dy).isAtMost(size - 1)
            assertThat(b.left + s.dx).isAtLeast(0)
        }
    }

    @Test
    fun loop_appliesSingleConstantShift() {
        val bounds = listOf(
            ContentBounds(10, 50, 40, 90),
            ContentBounds(12, 48, 42, 92),
        )

        val shifts = FrameAlignment.computeShifts(bounds, size, size, Playback.LOOP)

        assertThat(shifts.distinct()).hasSize(1)
        assertThat(bounds[1].bottom + shifts[1].dy).isEqualTo(ground)
    }

    @Test
    fun shiftsNeverPushContentOutsideCanvas() {
        val bounds = listOf(ContentBounds(0, 0, 99, 99))

        val shifts = FrameAlignment.computeShifts(bounds, size, size, Playback.LOOP)

        assertThat(shifts.single()).isEqualTo(FrameShift(0, 0))
    }
}
