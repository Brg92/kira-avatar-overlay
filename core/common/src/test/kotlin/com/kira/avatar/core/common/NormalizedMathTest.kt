package com.kira.avatar.core.common

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class NormalizedMathTest {

    @Test
    fun lerp_interpolatesAndClampsFraction() {
        assertThat(NormalizedMath.lerp(10f, 20f, 0.5f)).isEqualTo(15f)
        assertThat(NormalizedMath.lerp(10f, 20f, -1f)).isEqualTo(10f)
        assertThat(NormalizedMath.lerp(10f, 20f, 2f)).isEqualTo(20f)
    }

    @Test
    fun pixelConversion_handlesZeroOrNegativeTotalPixelsSafely() {
        assertThat(NormalizedMath.toNormalized(100f, 0)).isEqualTo(0f)
        assertThat(NormalizedMath.toPixels(0.5f, 0)).isEqualTo(0)
        assertThat(NormalizedMath.toNormalized(500f, 1000)).isEqualTo(0.5f)
        assertThat(NormalizedMath.toPixels(0.5f, 1000)).isEqualTo(500)
    }

    @Test
    fun systemClock_returnsNonNegativeMonotonicTime() {
        val clock = SystemClock()
        val first = clock.monotonicTimeMs()
        val second = clock.monotonicTimeMs()

        assertThat(first).isAtLeast(0L)
        assertThat(second).isAtLeast(first)
    }
}
