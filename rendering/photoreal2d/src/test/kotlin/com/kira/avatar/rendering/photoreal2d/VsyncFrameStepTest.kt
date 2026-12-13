package com.kira.avatar.rendering.photoreal2d

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class VsyncFrameStepTest {

    @Test
    fun holdsFrameBeforeNextFrameTime() {
        val result = advanceFrameOnVsync(
            currentIndex = 3,
            frameCount = 13,
            playback = Playback.LOOP,
            frameTimeNs = 10_000_000L,
            nextFrameTimeNs = 20_000_000L,
            frameDurationNs = 41_666_666L,
        )

        assertThat(result).isEqualTo(
            FrameStepResult(
                nextIndex = 3,
                nextFrameTimeNs = 20_000_000L,
                completedOnce = false,
            ),
        )
    }

    @Test
    fun loopWrapsCleanlyAndPreservesCadenceWithoutDrift() {
        val durationNs = 41_666_666L
        val nextTimeNs = 100_000_000L

        val wrapped = advanceFrameOnVsync(
            currentIndex = 12,
            frameCount = 13,
            playback = Playback.LOOP,
            frameTimeNs = nextTimeNs + 5_000_000L,
            nextFrameTimeNs = nextTimeNs,
            frameDurationNs = durationNs,
        )
        assertThat(wrapped.nextIndex).isEqualTo(0)
        assertThat(wrapped.nextFrameTimeNs).isEqualTo(nextTimeNs + durationNs)
        assertThat(wrapped.completedOnce).isFalse()

        // Missed one frame slot: advances by 2 and keeps exact grid alignment.
        val caughtUp = advanceFrameOnVsync(
            currentIndex = 1,
            frameCount = 13,
            playback = Playback.LOOP,
            frameTimeNs = nextTimeNs + durationNs + 1_000_000L,
            nextFrameTimeNs = nextTimeNs,
            frameDurationNs = durationNs,
        )
        assertThat(caughtUp.nextIndex).isEqualTo(3)
        assertThat(caughtUp.nextFrameTimeNs).isEqualTo(nextTimeNs + 2 * durationNs)
    }

    @Test
    fun onceCompletesAfterLastFrameDuration() {
        val durationNs = 83_333_333L
        val nextTimeNs = 100_000_000L

        val toLast = advanceFrameOnVsync(
            currentIndex = 8,
            frameCount = 10,
            playback = Playback.ONCE,
            frameTimeNs = nextTimeNs,
            nextFrameTimeNs = nextTimeNs,
            frameDurationNs = durationNs,
        )
        assertThat(toLast.nextIndex).isEqualTo(9)
        assertThat(toLast.completedOnce).isFalse()

        val finished = advanceFrameOnVsync(
            currentIndex = toLast.nextIndex,
            frameCount = 10,
            playback = Playback.ONCE,
            frameTimeNs = toLast.nextFrameTimeNs,
            nextFrameTimeNs = toLast.nextFrameTimeNs,
            frameDurationNs = durationNs,
        )
        assertThat(finished.nextIndex).isEqualTo(9)
        assertThat(finished.completedOnce).isTrue()
    }
}
