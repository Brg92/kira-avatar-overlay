package com.kira.avatar.domain.behavior

import com.google.common.truth.Truth.assertThat
import com.kira.avatar.core.common.Clock
import com.kira.avatar.core.model.AvatarInteraction
import com.kira.avatar.core.model.AvatarRenderState
import com.kira.avatar.core.model.BehaviorId
import com.kira.avatar.core.model.Direction
import com.kira.avatar.core.model.RenderEvent
import com.kira.avatar.core.model.ScreenBounds
import com.kira.avatar.core.model.VisibilityMode
import com.kira.avatar.domain.environment.EnvironmentSnapshot
import com.kira.avatar.domain.environment.TimeBand
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.random.Random

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultAvatarBehaviorEngineTest {

    private fun TestScope.schedulerClock(): Clock = object : Clock {
        override fun monotonicTimeMs(): Long = testScheduler.currentTime
        override fun currentTimeMillis(): Long = testScheduler.currentTime
    }

    private fun TestScope.createEngine(
        initialBounds: ScreenBounds = ScreenBounds(),
        environmentProvider: StaticEnvironmentContextProvider = StaticEnvironmentContextProvider(),
        strategies: List<DogBehaviorStrategy> = defaultKiraBehaviorStrategies(),
        random: Random = Random(42),
        tickIntervalMs: Long = 50L,
        inactivityRestThresholdMs: Long = 45_000L,
        initialOverlayActive: Boolean = true,
    ): DefaultAvatarBehaviorEngine = DefaultAvatarBehaviorEngine(
        scope = backgroundScope,
        initialBounds = initialBounds,
        clock = schedulerClock(),
        environmentProvider = environmentProvider,
        strategies = strategies,
        random = random,
        tickIntervalMs = tickIntervalMs,
        inactivityRestThresholdMs = inactivityRestThresholdMs,
        initialOverlayActive = initialOverlayActive,
    )

    @Test
    fun singleTap_triggersTapReactionAndReturnsToIdleOnAnimationFinished() = runTest {
        val engine = createEngine()

        engine.onInteraction(AvatarInteraction.SingleTap)
        val reactionState = engine.uiState.value.render
        assertThat(reactionState.actionId).isEqualTo(BehaviorId.TAP_REACTION)
        assertThat(reactionState.actionInstance).isGreaterThan(0L)

        engine.onRenderEvent(
            RenderEvent.AnimationFinished(
                actionId = BehaviorId.TAP_REACTION,
                actionInstance = reactionState.actionInstance,
            ),
        )

        assertThat(engine.uiState.value.render.actionId).isEqualTo(BehaviorId.IDLE)
    }

    @Test
    fun singleTap_fallsBackToIdleOnSafetyTimeoutIfAnimationFinishedMissing() = runTest {
        val engine = createEngine(tickIntervalMs = 100L)

        engine.onInteraction(AvatarInteraction.SingleTap)
        assertThat(engine.uiState.value.render.actionId).isEqualTo(BehaviorId.TAP_REACTION)

        advanceTimeBy(CompletionPolicy.OnAnimationEnd.DEFAULT_SAFETY_TIMEOUT_MS + 100L)
        runCurrent()

        assertThat(engine.uiState.value.render.actionId).isEqualTo(BehaviorId.IDLE)
    }

    @Test
    fun doubleTap_triggersRollOver_chainsToGetUp_andReturnsToIdle() = runTest {
        val engine = createEngine()

        engine.onInteraction(AvatarInteraction.DoubleTap)
        val rollState = engine.uiState.value.render
        assertThat(rollState.actionId).isEqualTo(BehaviorId.ROLL_OVER)

        // Further taps during roll_over must be ignored.
        engine.onInteraction(AvatarInteraction.SingleTap)
        assertThat(engine.uiState.value.render.actionId).isEqualTo(BehaviorId.ROLL_OVER)

        engine.onRenderEvent(
            RenderEvent.AnimationFinished(
                actionId = BehaviorId.ROLL_OVER,
                actionInstance = rollState.actionInstance,
            ),
        )
        val getUpState = engine.uiState.value.render
        assertThat(getUpState.actionId).isEqualTo(BehaviorId.GET_UP)

        // Taps during get_up must also be ignored.
        engine.onInteraction(AvatarInteraction.DoubleTap)
        assertThat(engine.uiState.value.render.actionId).isEqualTo(BehaviorId.GET_UP)

        engine.onRenderEvent(
            RenderEvent.AnimationFinished(
                actionId = BehaviorId.GET_UP,
                actionInstance = getUpState.actionInstance,
            ),
        )
        assertThat(engine.uiState.value.render.actionId).isEqualTo(BehaviorId.IDLE)
    }

    @Test
    fun staleAnimationFinished_withOldInstanceIsIgnored() = runTest {
        val engine = createEngine()

        engine.onInteraction(AvatarInteraction.SingleTap)
        val firstInstance = engine.uiState.value.render.actionInstance

        // Interrupt with drag, release to idle, then tap again for a new actionInstance.
        engine.onInteraction(AvatarInteraction.DragStart)
        engine.onInteraction(AvatarInteraction.DragEnd(0.5f, 0.85f))
        engine.onInteraction(AvatarInteraction.SingleTap)
        val secondInstance = engine.uiState.value.render.actionInstance
        assertThat(secondInstance).isGreaterThan(firstInstance)

        // Stale event from firstInstance must not end the new tap_reaction.
        engine.onRenderEvent(
            RenderEvent.AnimationFinished(
                actionId = BehaviorId.TAP_REACTION,
                actionInstance = firstInstance,
            ),
        )
        assertThat(engine.uiState.value.render.actionId).isEqualTo(BehaviorId.TAP_REACTION)
    }

    @Test
    fun inactivity_triggersLieDown_sleep_getUp_idleChain_andTapDuringSleepWakesViaGetUp() = runTest {
        val strategies = listOf(
            IdleBehaviorStrategy(baseWeight = 100, durationRangeMs = 1_000L..1_000L),
            WalkBehaviorStrategy(baseWeight = 0),
            TapReactionBehaviorStrategy(),
            RollOverBehaviorStrategy(),
            LieDownBehaviorStrategy(),
            SleepBehaviorStrategy(durationRangeMs = 5_000L..5_000L),
            GetUpBehaviorStrategy(),
            DraggedBehaviorStrategy(),
            EdgeHideBehaviorStrategy(),
        )
        val engine = createEngine(
            strategies = strategies,
            tickIntervalMs = 100L,
            inactivityRestThresholdMs = 2_000L,
        )

        advanceTimeBy(2_100L)
        runCurrent()
        assertThat(engine.uiState.value.render.actionId).isEqualTo(BehaviorId.LIE_DOWN)

        // Taps during lie_down are ignored.
        engine.onInteraction(AvatarInteraction.SingleTap)
        assertThat(engine.uiState.value.render.actionId).isEqualTo(BehaviorId.LIE_DOWN)

        // Complete lie_down -> sleep.
        engine.onRenderEvent(
            RenderEvent.AnimationFinished(
                actionId = BehaviorId.LIE_DOWN,
                actionInstance = engine.uiState.value.render.actionInstance,
            ),
        )
        assertThat(engine.uiState.value.render.actionId).isEqualTo(BehaviorId.SLEEP)

        // Any tap during sleep triggers get_up (not tap_reaction / roll_over).
        engine.onInteraction(AvatarInteraction.SingleTap)
        assertThat(engine.uiState.value.render.actionId).isEqualTo(BehaviorId.GET_UP)

        engine.onRenderEvent(
            RenderEvent.AnimationFinished(
                actionId = BehaviorId.GET_UP,
                actionInstance = engine.uiState.value.render.actionInstance,
            ),
        )
        assertThat(engine.uiState.value.render.actionId).isEqualTo(BehaviorId.IDLE)
    }

    @Test
    fun autonomousSelector_transitionsToWalkAndMovesWithinBounds() = runTest {
        val strategies = listOf(
            IdleBehaviorStrategy(baseWeight = 0, durationRangeMs = 500L..500L),
            WalkBehaviorStrategy(baseWeight = 100, durationRangeMs = 2_000L..2_000L),
            TapReactionBehaviorStrategy(),
            RollOverBehaviorStrategy(),
            LieDownBehaviorStrategy(),
            SleepBehaviorStrategy(),
            GetUpBehaviorStrategy(),
            DraggedBehaviorStrategy(),
            EdgeHideBehaviorStrategy(),
        )
        val bounds = ScreenBounds(minX = 0.10f, maxX = 0.90f)
        val engine = createEngine(
            initialBounds = bounds,
            strategies = strategies,
            tickIntervalMs = 50L,
            inactivityRestThresholdMs = 60_000L,
        )

        val startX = engine.uiState.value.physics.normalizedX
        // Wait for initial 3s default idle targetDurationMs to finish? No, IdleBehaviorStrategy has 500ms.
        advanceTimeBy(1_500L)
        runCurrent()

        val state = engine.uiState.value
        assertThat(state.render.actionId).isEqualTo(BehaviorId.WALK)
        assertThat(state.physics.normalizedX).isNotEqualTo(startX)
        assertThat(state.physics.normalizedX).isAtLeast(bounds.minX)
        assertThat(state.physics.normalizedX).isAtMost(bounds.maxX)
    }

    @Test
    fun screenOff_suspendsAnimationAndResumesCleanly() = runTest {
        val envProvider = StaticEnvironmentContextProvider(EnvironmentSnapshot(isScreenOn = true))
        val strategies = listOf(
            IdleBehaviorStrategy(baseWeight = 0, durationRangeMs = 200L..200L),
            WalkBehaviorStrategy(baseWeight = 100, durationRangeMs = 10_000L..10_000L),
            DraggedBehaviorStrategy(),
            EdgeHideBehaviorStrategy(),
        )
        val engine = createEngine(
            environmentProvider = envProvider,
            strategies = strategies,
            tickIntervalMs = 50L,
        )

        advanceTimeBy(300L)
        runCurrent()
        assertThat(engine.uiState.value.render.actionId).isEqualTo(BehaviorId.WALK)
        assertThat(engine.uiState.value.render.isAnimating).isTrue()

        // Turn screen off: loop must suspend and position must freeze.
        envProvider.update(EnvironmentSnapshot(isScreenOn = false))
        runCurrent()
        assertThat(engine.uiState.value.render.isAnimating).isFalse()
        val frozenX = engine.uiState.value.physics.normalizedX

        advanceTimeBy(5_000L)
        runCurrent()
        assertThat(engine.uiState.value.physics.normalizedX).isWithin(0.0001f).of(frozenX)

        // Turn screen back on: animation resumes without jumping by 5s of movement.
        envProvider.update(EnvironmentSnapshot(isScreenOn = true))
        runCurrent()
        assertThat(engine.uiState.value.render.isAnimating).isTrue()

        advanceTimeBy(100L)
        runCurrent()
        val resumedDelta = kotlin.math.abs(engine.uiState.value.physics.normalizedX - frozenX)
        assertThat(resumedDelta).isLessThan(0.05f)
    }

    @Test
    fun dragMove_updatesNormalizedCoordinatesAndFacingDirection() = runTest {
        val engine = createEngine()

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
        val engine = createEngine(initialBounds = bounds)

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
        val engine = createEngine()

        engine.updateWidthFraction(0.05f)
        assertThat(engine.uiState.value.render.widthFraction)
            .isEqualTo(AvatarRenderState.MIN_WIDTH_FRACTION)

        engine.updateWidthFraction(0.80f)
        assertThat(engine.uiState.value.render.widthFraction)
            .isEqualTo(AvatarRenderState.MAX_WIDTH_FRACTION)
    }

    @Test
    fun dragStart_cancelsPendingTapReaction() = runTest {
        val engine = createEngine()

        engine.onInteraction(AvatarInteraction.SingleTap)
        assertThat(engine.uiState.value.render.actionId).isEqualTo(BehaviorId.TAP_REACTION)

        engine.onInteraction(AvatarInteraction.DragStart)
        advanceTimeBy(CompletionPolicy.OnAnimationEnd.DEFAULT_SAFETY_TIMEOUT_MS + 500L)
        runCurrent()

        val state = engine.uiState.value
        assertThat(state.physics.isDragging).isTrue()
        assertThat(state.render.actionId).isEqualTo(BehaviorId.DRAGGED)
    }

    @Test
    fun hideAtEdge_tucksToNearestEdgeAndIgnoresLateDragEnd() = runTest {
        val engine = createEngine()

        engine.onInteraction(AvatarInteraction.DragStart)
        engine.onInteraction(AvatarInteraction.DragMove(deltaXNormalized = 0.20f, deltaYNormalized = 0f))
        engine.onInteraction(AvatarInteraction.HideAtEdge)

        val hiddenRight = engine.uiState.value
        assertThat(hiddenRight.physics.visibilityMode).isEqualTo(VisibilityMode.HIDDEN_EDGE)
        assertThat(hiddenRight.physics.hiddenEdgeSide).isEqualTo(Direction.RIGHT)
        assertThat(hiddenRight.physics.isDragging).isFalse()

        engine.onInteraction(
            AvatarInteraction.DragEnd(
                releasedXNormalized = 0.70f,
                releasedYNormalized = 0.85f,
            ),
        )
        assertThat(engine.uiState.value.physics.visibilityMode).isEqualTo(VisibilityMode.HIDDEN_EDGE)

        engine.onInteraction(AvatarInteraction.DragStart)
        assertThat(engine.uiState.value.physics.isDragging).isFalse()
        assertThat(engine.uiState.value.physics.visibilityMode).isEqualTo(VisibilityMode.HIDDEN_EDGE)
    }

    @Test
    fun updateScreenBounds_clampsVisibleAvatar_butPreservesHiddenAndDragging() = runTest {
        val initialBounds = ScreenBounds(minX = 0.08f, maxX = 0.92f)
        val tighterBounds = ScreenBounds(minX = 0.20f, maxX = 0.80f)
        val engine = createEngine(initialBounds = initialBounds)

        engine.onInteraction(AvatarInteraction.DragStart)
        engine.onInteraction(AvatarInteraction.DragEnd(releasedXNormalized = 0.10f, releasedYNormalized = 0.85f))
        assertThat(engine.uiState.value.physics.normalizedX).isWithin(0.0001f).of(0.10f)

        engine.updateScreenBounds(tighterBounds)
        assertThat(engine.uiState.value.physics.normalizedX).isWithin(0.0001f).of(0.20f)

        engine.onInteraction(AvatarInteraction.DragStart)
        engine.onInteraction(AvatarInteraction.DragMove(deltaXNormalized = -0.10f, deltaYNormalized = 0f))
        engine.updateScreenBounds(ScreenBounds(minX = 0.25f, maxX = 0.75f))
        assertThat(engine.uiState.value.physics.normalizedX).isWithin(0.0001f).of(0.10f)
    }

    @Test
    fun doubleTap_duringSleep_wakesViaGetUpInsteadOfRollOver() = runTest {
        val strategies = listOf(
            IdleBehaviorStrategy(baseWeight = 100, durationRangeMs = 500L..500L),
            WalkBehaviorStrategy(baseWeight = 0),
            TapReactionBehaviorStrategy(),
            RollOverBehaviorStrategy(),
            LieDownBehaviorStrategy(),
            SleepBehaviorStrategy(durationRangeMs = 10_000L..10_000L),
            GetUpBehaviorStrategy(),
            DraggedBehaviorStrategy(),
            EdgeHideBehaviorStrategy(),
        )
        val engine = createEngine(
            strategies = strategies,
            tickIntervalMs = 50L,
            inactivityRestThresholdMs = 500L,
        )

        advanceTimeBy(600L)
        runCurrent()
        assertThat(engine.uiState.value.render.actionId).isEqualTo(BehaviorId.LIE_DOWN)

        engine.onRenderEvent(
            RenderEvent.AnimationFinished(
                actionId = BehaviorId.LIE_DOWN,
                actionInstance = engine.uiState.value.render.actionInstance,
            ),
        )
        assertThat(engine.uiState.value.render.actionId).isEqualTo(BehaviorId.SLEEP)

        engine.onInteraction(AvatarInteraction.DoubleTap)
        assertThat(engine.uiState.value.render.actionId).isEqualTo(BehaviorId.GET_UP)
    }

    @Test
    fun sleep_completesByTimeout_andChainsToGetUpThenIdle_resettingInactivity() = runTest {
        val strategies = listOf(
            IdleBehaviorStrategy(baseWeight = 100, durationRangeMs = 500L..500L),
            WalkBehaviorStrategy(baseWeight = 0),
            TapReactionBehaviorStrategy(),
            RollOverBehaviorStrategy(),
            LieDownBehaviorStrategy(),
            SleepBehaviorStrategy(durationRangeMs = 1_000L..1_000L),
            GetUpBehaviorStrategy(),
            DraggedBehaviorStrategy(),
            EdgeHideBehaviorStrategy(),
        )
        val engine = createEngine(
            strategies = strategies,
            tickIntervalMs = 50L,
            inactivityRestThresholdMs = 500L,
        )

        advanceTimeBy(600L)
        runCurrent()
        assertThat(engine.uiState.value.render.actionId).isEqualTo(BehaviorId.LIE_DOWN)

        engine.onRenderEvent(
            RenderEvent.AnimationFinished(
                actionId = BehaviorId.LIE_DOWN,
                actionInstance = engine.uiState.value.render.actionInstance,
            ),
        )
        assertThat(engine.uiState.value.render.actionId).isEqualTo(BehaviorId.SLEEP)

        advanceTimeBy(1_100L)
        runCurrent()
        assertThat(engine.uiState.value.render.actionId).isEqualTo(BehaviorId.GET_UP)

        engine.onRenderEvent(
            RenderEvent.AnimationFinished(
                actionId = BehaviorId.GET_UP,
                actionInstance = engine.uiState.value.render.actionInstance,
            ),
        )
        assertThat(engine.uiState.value.render.actionId).isEqualTo(BehaviorId.IDLE)
    }

    @Test
    fun powerSaveOrScreenOff_ignoresTapAndPreventsOneShotDeadlock() = runTest {
        val envProvider = StaticEnvironmentContextProvider(
            EnvironmentSnapshot(isScreenOn = true, isPowerSaveMode = true),
        )
        val engine = createEngine(environmentProvider = envProvider)

        assertThat(engine.uiState.value.render.isAnimating).isFalse()

        engine.onInteraction(AvatarInteraction.SingleTap)
        assertThat(engine.uiState.value.render.actionId).isEqualTo(BehaviorId.IDLE)

        engine.onInteraction(AvatarInteraction.DoubleTap)
        assertThat(engine.uiState.value.render.actionId).isEqualTo(BehaviorId.IDLE)
    }

    @Test
    fun overlayInactive_suspendsTickLoopUntilActivated() = runTest {
        val strategies = listOf(
            IdleBehaviorStrategy(baseWeight = 0, durationRangeMs = 200L..200L),
            WalkBehaviorStrategy(baseWeight = 100, durationRangeMs = 5_000L..5_000L),
            DraggedBehaviorStrategy(),
            EdgeHideBehaviorStrategy(),
        )
        val engine = createEngine(
            strategies = strategies,
            tickIntervalMs = 50L,
            initialOverlayActive = false,
        )

        val startX = engine.uiState.value.physics.normalizedX
        assertThat(engine.uiState.value.render.isAnimating).isFalse()

        // Ticks must not advance while overlay is inactive.
        advanceTimeBy(5_000L)
        runCurrent()
        assertThat(engine.uiState.value.render.actionId).isEqualTo(BehaviorId.IDLE)
        assertThat(engine.uiState.value.physics.normalizedX).isWithin(0.0001f).of(startX)

        // Activating the overlay starts animation and autonomous behavior transitions.
        engine.setOverlayActive(true)
        runCurrent()
        assertThat(engine.uiState.value.render.isAnimating).isTrue()

        advanceTimeBy(1_000L)
        runCurrent()
        assertThat(engine.uiState.value.render.actionId).isEqualTo(BehaviorId.WALK)
        assertThat(engine.uiState.value.physics.normalizedX).isNotEqualTo(startX)
    }

    @Test
    fun contextualRestThreshold_triggersLieDownEarlierAtNight() = runTest {
        val envProvider = StaticEnvironmentContextProvider(
            EnvironmentSnapshot(timeOfDay = TimeBand.NIGHT),
        )
        val strategies = listOf(
            IdleBehaviorStrategy(baseWeight = 100, durationRangeMs = 3_000L..3_000L),
            WalkBehaviorStrategy(baseWeight = 0, durationRangeMs = 3_000L..3_000L),
            LieDownBehaviorStrategy(),
            SleepBehaviorStrategy(),
            GetUpBehaviorStrategy(),
            DraggedBehaviorStrategy(),
            EdgeHideBehaviorStrategy(),
        )
        val engine = createEngine(
            environmentProvider = envProvider,
            strategies = strategies,
            tickIntervalMs = 100L,
            inactivityRestThresholdMs = 5_000L, // Night halves this to 2_500ms -> triggers at 3_000ms idle completion.
        )

        advanceTimeBy(3_100L)
        runCurrent()
        assertThat(engine.uiState.value.render.actionId).isEqualTo(BehaviorId.LIE_DOWN)
    }

    @Test
    fun keyboardVisible_clampsVerticalPositionAboveIme_andRespectsContextToggle() = runTest {
        val envProvider = StaticEnvironmentContextProvider(EnvironmentSnapshot())
        val engine = createEngine(
            initialBounds = ScreenBounds(minX = 0.10f, maxX = 0.90f, minY = 0.15f, maxY = 0.95f),
            environmentProvider = envProvider,
            tickIntervalMs = 50L,
        )

        assertThat(engine.uiState.value.physics.normalizedY).isWithin(0.0001f).of(0.85f)

        // Keyboard opens covering bottom 40% -> safe maxY = 1 - 0.40 - 0.03 = 0.57.
        envProvider.update(
            EnvironmentSnapshot(
                isKeyboardVisible = true,
                imeHeightFraction = 0.40f,
            ),
        )
        runCurrent()
        assertThat(engine.uiState.value.physics.normalizedY).isWithin(0.0001f).of(0.57f)

        // Closing the keyboard restores the pre-IME vertical position.
        envProvider.update(EnvironmentSnapshot(isKeyboardVisible = false, imeHeightFraction = 0f))
        runCurrent()
        assertThat(engine.uiState.value.physics.normalizedY).isWithin(0.0001f).of(0.85f)

        // Re-open keyboard, then disable context awareness -> restores full bounds for subsequent drags.
        envProvider.update(
            EnvironmentSnapshot(
                isKeyboardVisible = true,
                imeHeightFraction = 0.40f,
            ),
        )
        runCurrent()
        assertThat(engine.uiState.value.physics.normalizedY).isWithin(0.0001f).of(0.57f)

        engine.setContextAwarenessEnabled(false)
        assertThat(engine.uiState.value.physics.normalizedY).isWithin(0.0001f).of(0.85f)
        engine.onInteraction(AvatarInteraction.DragStart)
        engine.onInteraction(AvatarInteraction.DragMove(deltaXNormalized = 0f, deltaYNormalized = 0.02f))
        engine.onInteraction(
            AvatarInteraction.DragEnd(
                releasedXNormalized = engine.uiState.value.physics.normalizedX,
                releasedYNormalized = engine.uiState.value.physics.normalizedY,
            ),
        )
        assertThat(engine.uiState.value.physics.normalizedY).isWithin(0.0001f).of(0.87f)
    }

    @Test
    fun updateWalkSpeedMultiplier_clampsToAllowedRange_andSyncsRenderPlaybackDuringWalk() = runTest {
        val strategies = listOf(
            IdleBehaviorStrategy(baseWeight = 0, durationRangeMs = 50L..50L),
            WalkBehaviorStrategy(baseWeight = 100, durationRangeMs = 5_000L..5_000L),
            DraggedBehaviorStrategy(),
            EdgeHideBehaviorStrategy(),
        )
        val engine = createEngine(strategies = strategies, tickIntervalMs = 50L)

        engine.updateWalkSpeedMultiplier(0.1f)
        assertThat(engine.uiState.value.physics.walkSpeedMultiplier).isWithin(0.0001f).of(0.5f)
        assertThat(engine.uiState.value.render.playbackSpeedMultiplier).isWithin(0.0001f).of(1.0f)

        engine.updateWalkSpeedMultiplier(3.0f)
        assertThat(engine.uiState.value.physics.walkSpeedMultiplier).isWithin(0.0001f).of(1.5f)

        advanceTimeBy(100L)
        runCurrent()
        assertThat(engine.uiState.value.render.actionId).isEqualTo(BehaviorId.WALK)
        assertThat(engine.uiState.value.render.playbackSpeedMultiplier).isWithin(0.0001f).of(1.5f)
    }

    @Test
    fun contextAwarenessDisabled_ignoresNightRestThresholdReduction() = runTest {
        val envProvider = StaticEnvironmentContextProvider(
            EnvironmentSnapshot(timeOfDay = TimeBand.NIGHT),
        )
        val strategies = listOf(
            IdleBehaviorStrategy(baseWeight = 100, durationRangeMs = 3_000L..3_000L),
            WalkBehaviorStrategy(baseWeight = 0, durationRangeMs = 3_000L..3_000L),
            LieDownBehaviorStrategy(),
            SleepBehaviorStrategy(),
            GetUpBehaviorStrategy(),
            DraggedBehaviorStrategy(),
            EdgeHideBehaviorStrategy(),
        )
        val engine = createEngine(
            environmentProvider = envProvider,
            strategies = strategies,
            tickIntervalMs = 100L,
            inactivityRestThresholdMs = 5_000L,
        )
        engine.setContextAwarenessEnabled(false)

        advanceTimeBy(3_100L)
        runCurrent()
        assertThat(engine.uiState.value.render.actionId).isEqualTo(BehaviorId.IDLE)
    }
}
