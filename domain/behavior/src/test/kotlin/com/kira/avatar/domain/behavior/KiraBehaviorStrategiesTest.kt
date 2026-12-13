package com.kira.avatar.domain.behavior

import com.google.common.truth.Truth.assertThat
import com.kira.avatar.core.model.AvatarInteractionType
import com.kira.avatar.core.model.AvatarPhysicsState
import com.kira.avatar.core.model.BehaviorId
import com.kira.avatar.core.model.Direction
import com.kira.avatar.core.model.ScreenBounds
import com.kira.avatar.domain.environment.EnvironmentSnapshot
import com.kira.avatar.domain.environment.TimeBand
import org.junit.Test

class KiraBehaviorStrategiesTest {

    @Test
    fun walkStrategy_bouncesAtLeftAndRightBounds() {
        val walk = WalkBehaviorStrategy(speedNormalizedPerSec = 0.20f)
        val bounds = ScreenBounds(minX = 0.10f, maxX = 0.90f, minY = 0.20f, maxY = 0.90f)

        // Hit right boundary -> clamp to maxX and flip to LEFT.
        val nearRight = AvatarPhysicsState(
            normalizedX = 0.88f,
            normalizedY = 0.95f,
            facingDirection = Direction.RIGHT,
            activeBehavior = BehaviorId.WALK,
        )
        val bouncedLeft = walk.onTick(deltaTimeMs = 500L, currentState = nearRight, bounds = bounds)
        assertThat(bouncedLeft.normalizedX).isWithin(0.0001f).of(0.90f)
        assertThat(bouncedLeft.normalizedY).isWithin(0.0001f).of(0.90f)
        assertThat(bouncedLeft.facingDirection).isEqualTo(Direction.LEFT)

        // Hit left boundary -> clamp to minX and flip to RIGHT.
        val nearLeft = AvatarPhysicsState(
            normalizedX = 0.12f,
            normalizedY = 0.10f,
            facingDirection = Direction.LEFT,
            activeBehavior = BehaviorId.WALK,
        )
        val bouncedRight = walk.onTick(deltaTimeMs = 500L, currentState = nearLeft, bounds = bounds)
        assertThat(bouncedRight.normalizedX).isWithin(0.0001f).of(0.10f)
        assertThat(bouncedRight.normalizedY).isWithin(0.0001f).of(0.20f)
        assertThat(bouncedRight.facingDirection).isEqualTo(Direction.RIGHT)
    }

    @Test
    fun defaultStrategies_respectSpecWeightsAndNextChains() {
        val strategies = defaultKiraBehaviorStrategies().associateBy { it.id }
        val env = EnvironmentSnapshot()

        // Only idle and walk have positive random selection weights.
        val weighted = strategies.values.filter { it.baseWeight > 0 }.map { it.id }.toSet()
        assertThat(weighted).containsExactly(BehaviorId.IDLE, BehaviorId.WALK)

        // One-shot chains match spec §4.1.
        assertThat(strategies.getValue(BehaviorId.TAP_REACTION).nextBehavior(env)).isEqualTo(BehaviorId.IDLE)
        assertThat(strategies.getValue(BehaviorId.ROLL_OVER).nextBehavior(env)).isEqualTo(BehaviorId.GET_UP)
        assertThat(strategies.getValue(BehaviorId.LIE_DOWN).nextBehavior(env)).isEqualTo(BehaviorId.SLEEP)
        assertThat(strategies.getValue(BehaviorId.SLEEP).nextBehavior(env)).isEqualTo(BehaviorId.GET_UP)
        assertThat(strategies.getValue(BehaviorId.GET_UP).nextBehavior(env)).isEqualTo(BehaviorId.IDLE)

        // One-shots are interruptible only by Drag.
        listOf(
            BehaviorId.TAP_REACTION,
            BehaviorId.ROLL_OVER,
            BehaviorId.LIE_DOWN,
            BehaviorId.GET_UP,
        ).forEach { id ->
            assertThat(strategies.getValue(id).interruptibleBy)
                .containsExactly(AvatarInteractionType.DRAG)
        }
    }

    @Test
    fun walkStrategy_scalesSpeedProportionallyWithWidthFraction() {
        val walk = WalkBehaviorStrategy()
        val bounds = ScreenBounds(minX = 0.08f, maxX = 0.92f)

        val smallState = AvatarPhysicsState(
            normalizedX = 0.50f,
            facingDirection = Direction.RIGHT,
            widthFraction = 0.12f,
            activeBehavior = BehaviorId.WALK,
        )
        val largeState = smallState.copy(widthFraction = 0.30f)

        val smallNext = walk.onTick(deltaTimeMs = 1_000L, currentState = smallState, bounds = bounds)
        val largeNext = walk.onTick(deltaTimeMs = 1_000L, currentState = largeState, bounds = bounds)

        // 0.6 * 0.12 = 0.072; 0.6 * 0.30 = 0.180
        assertThat(smallNext.normalizedX - smallState.normalizedX).isWithin(0.0001f).of(0.072f)
        assertThat(largeNext.normalizedX - largeState.normalizedX).isWithin(0.0001f).of(0.180f)
    }

    @Test
    fun contextualWeights_favorIdleAtNightAndCharging_andFavorWalkInMorning() {
        val idle = IdleBehaviorStrategy()
        val walk = WalkBehaviorStrategy()

        val morning = EnvironmentSnapshot(timeOfDay = TimeBand.MORNING)
        val day = EnvironmentSnapshot(timeOfDay = TimeBand.DAY)
        val nightCharging = EnvironmentSnapshot(timeOfDay = TimeBand.NIGHT, isDeviceCharging = true)

        assertThat(walk.effectiveWeight(morning)).isGreaterThan(idle.effectiveWeight(morning))
        assertThat(idle.effectiveWeight(nightCharging)).isGreaterThan(idle.effectiveWeight(day))
        assertThat(walk.effectiveWeight(nightCharging)).isLessThan(walk.effectiveWeight(day))
        assertThat(idle.effectiveWeight(nightCharging)).isGreaterThan(walk.effectiveWeight(nightCharging))
    }

    @Test
    fun walkStrategy_appliesWalkSpeedMultiplier() {
        val walk = WalkBehaviorStrategy()
        val bounds = ScreenBounds(minX = 0.08f, maxX = 0.92f)
        val baseState = AvatarPhysicsState(
            normalizedX = 0.50f,
            facingDirection = Direction.RIGHT,
            widthFraction = 0.20f,
            walkSpeedMultiplier = 1.0f,
            activeBehavior = BehaviorId.WALK,
        )
        val fastState = baseState.copy(walkSpeedMultiplier = 1.5f)
        val slowState = baseState.copy(walkSpeedMultiplier = 0.5f)

        val baseDelta = walk.onTick(1_000L, baseState, bounds).normalizedX - baseState.normalizedX
        val fastDelta = walk.onTick(1_000L, fastState, bounds).normalizedX - fastState.normalizedX
        val slowDelta = walk.onTick(1_000L, slowState, bounds).normalizedX - slowState.normalizedX

        assertThat(baseDelta).isWithin(0.0001f).of(0.12f)
        assertThat(fastDelta).isWithin(0.0001f).of(0.18f)
        assertThat(slowDelta).isWithin(0.0001f).of(0.06f)
    }
}
