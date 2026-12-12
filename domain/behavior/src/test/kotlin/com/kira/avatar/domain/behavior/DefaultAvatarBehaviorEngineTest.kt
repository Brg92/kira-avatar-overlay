package com.kira.avatar.domain.behavior

import com.google.common.truth.Truth.assertThat
import com.kira.avatar.core.model.AvatarInteraction
import com.kira.avatar.core.model.AvatarRenderState
import com.kira.avatar.core.model.BehaviorId
import com.kira.avatar.core.model.Direction
import com.kira.avatar.core.model.ScreenBounds
import com.kira.avatar.core.model.VisibilityMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultAvatarBehaviorEngineTest {

    @Test
    fun singleTap_triggersTapReactionAndReturnsToIdle() = runTest {
        val engine = DefaultAvatarBehaviorEngine(scope = backgroundScope)

        engine.onInteraction(AvatarInteraction.SingleTap)
        assertThat(engine.uiState.value.render.actionId).isEqualTo(BehaviorId.TAP_REACTION)

        advanceTimeBy(DefaultAvatarBehaviorEngine.TAP_REACTION_DURATION_MS)
        runCurrent()

        assertThat(engine.uiState.value.render.actionId).isEqualTo(BehaviorId.IDLE)
    }

    @Test
    fun dragMove_updatesNormalizedCoordinatesAndFacingDirection() = runTest {
        val engine = DefaultAvatarBehaviorEngine(scope = backgroundScope)

        engine.onInteraction(AvatarInteraction.DragStart)
        assertThat(engine.uiState.value.render.isDragging).isTrue()
        assertThat(engine.uiState.value.render.actionId).isEqualTo(BehaviorId.DRAGGED)

        engine.onInteraction(AvatarInteraction.DragMove(deltaXNormalized = -0.15f, deltaYNormalized = 0.05f))
        val state = engine.uiState.value
        assertThat(state.physics.normalizedX).isWithin(0.0001f).of(0.35f)
        assertThat(state.physics.normalizedY).isWithin(0.0001f).of(0.90f)
        assertThat(state.render.facingDirection).isEqualTo(Direction.LEFT)
    }

    @Test
    fun dragEnd_pastLeftEdgeDismissesAndRecallRestoresVisibility() = runTest {
        val bounds = ScreenBounds(minX = 0.08f, maxX = 0.92f, edgeDismissThreshold = 0.06f)
        val engine = DefaultAvatarBehaviorEngine(scope = backgroundScope, initialBounds = bounds)

        engine.onInteraction(AvatarInteraction.DragStart)
        engine.onInteraction(
            AvatarInteraction.DragEnd(
                releasedXNormalized = 0.03f,
                releasedYNormalized = 0.50f,
            ),
        )

        val hiddenState = engine.uiState.value
        assertThat(hiddenState.physics.visibilityMode).isEqualTo(VisibilityMode.HIDDEN_EDGE)
        assertThat(hiddenState.physics.hiddenEdgeSide).isEqualTo(Direction.LEFT)
        assertThat(hiddenState.render.visibilityMode).isEqualTo(VisibilityMode.HIDDEN_EDGE)
        assertThat(hiddenState.render.isAnimating).isFalse()

        engine.onInteraction(AvatarInteraction.Recall)

        val recalledState = engine.uiState.value
        assertThat(recalledState.physics.visibilityMode).isEqualTo(VisibilityMode.VISIBLE)
        assertThat(recalledState.physics.hiddenEdgeSide).isNull()
        assertThat(recalledState.physics.normalizedX).isAtLeast(bounds.minX)
        assertThat(recalledState.render.facingDirection).isEqualTo(Direction.RIGHT)
        assertThat(recalledState.render.actionId).isEqualTo(BehaviorId.IDLE)
    }

    @Test
    fun updateWidthFraction_clampsToAllowedRange() = runTest {
        val engine = DefaultAvatarBehaviorEngine(scope = backgroundScope)

        engine.updateWidthFraction(0.05f)
        assertThat(engine.uiState.value.render.widthFraction)
            .isEqualTo(AvatarRenderState.MIN_WIDTH_FRACTION)

        engine.updateWidthFraction(0.80f)
        assertThat(engine.uiState.value.render.widthFraction)
            .isEqualTo(AvatarRenderState.MAX_WIDTH_FRACTION)
    }
}
