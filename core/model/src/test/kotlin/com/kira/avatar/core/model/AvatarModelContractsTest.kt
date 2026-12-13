package com.kira.avatar.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class AvatarModelContractsTest {

    @Test
    fun behaviorId_rejectsBlankValue() {
        assertThrows(IllegalArgumentException::class.java) {
            BehaviorId("   ")
        }
    }

    @Test
    fun direction_oppositeReturnsInverse() {
        assertThat(Direction.LEFT.opposite()).isEqualTo(Direction.RIGHT)
        assertThat(Direction.RIGHT.opposite()).isEqualTo(Direction.LEFT)
    }

    @Test
    fun screenBounds_clampsCoordinatesInsideSafeRegion() {
        val bounds = ScreenBounds(minX = 0.1f, maxX = 0.9f, minY = 0.2f, maxY = 0.8f)

        assertThat(bounds.clampX(0.0f)).isEqualTo(0.1f)
        assertThat(bounds.clampX(0.5f)).isEqualTo(0.5f)
        assertThat(bounds.clampX(1.0f)).isEqualTo(0.9f)

        assertThat(bounds.clampY(0.0f)).isEqualTo(0.2f)
        assertThat(bounds.clampY(0.5f)).isEqualTo(0.5f)
        assertThat(bounds.clampY(1.0f)).isEqualTo(0.8f)
    }

    @Test
    fun avatarRenderState_rejectsOutOfRangeWidthFraction() {
        assertThrows(IllegalArgumentException::class.java) {
            AvatarRenderState(widthFraction = 0.05f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AvatarRenderState(widthFraction = 0.60f)
        }
        assertThat(AvatarRenderState(widthFraction = 0.50f).widthFraction).isEqualTo(0.50f)
    }

    @Test
    fun screenBounds_detectsLateralDismissEdgesCorrectly() {
        val bounds = ScreenBounds(edgeDismissThreshold = 0.06f)

        assertThat(bounds.detectDismissEdge(0.06f)).isEqualTo(Direction.LEFT)
        assertThat(bounds.detectDismissEdge(-0.10f)).isEqualTo(Direction.LEFT)
        assertThat(bounds.detectDismissEdge(0.50f)).isNull()
        assertThat(bounds.detectDismissEdge(0.94f)).isEqualTo(Direction.RIGHT)
        assertThat(bounds.detectDismissEdge(1.10f)).isEqualTo(Direction.RIGHT)
    }

    @Test
    fun walkSpeedMultiplier_rejectsOutOfRangeValues() {
        assertThrows(IllegalArgumentException::class.java) {
            AvatarPreferences(walkSpeedMultiplier = 0.4f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AvatarPreferences(walkSpeedMultiplier = 1.6f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AvatarPhysicsState(walkSpeedMultiplier = 0.4f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AvatarPhysicsState(walkSpeedMultiplier = 1.6f)
        }
    }

    @Test
    fun avatarRenderState_rejectsNonPositivePlaybackSpeedMultiplier() {
        assertThrows(IllegalArgumentException::class.java) {
            AvatarRenderState(playbackSpeedMultiplier = 0f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AvatarRenderState(playbackSpeedMultiplier = -1f)
        }
    }
}
