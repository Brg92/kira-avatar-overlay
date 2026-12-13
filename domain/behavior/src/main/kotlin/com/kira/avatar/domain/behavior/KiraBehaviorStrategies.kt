package com.kira.avatar.domain.behavior

import com.kira.avatar.core.model.AvatarInteractionType
import com.kira.avatar.core.model.AvatarPhysicsState
import com.kira.avatar.core.model.BehaviorCategory
import com.kira.avatar.core.model.BehaviorId
import com.kira.avatar.core.model.Direction
import com.kira.avatar.core.model.ScreenBounds
import com.kira.avatar.domain.environment.EnvironmentSnapshot
import com.kira.avatar.domain.environment.TimeBand

private val ALL_USER_INTERACTIONS: Set<AvatarInteractionType> = setOf(
    AvatarInteractionType.SINGLE_TAP,
    AvatarInteractionType.DOUBLE_TAP,
    AvatarInteractionType.DRAG,
)

private val DRAG_ONLY: Set<AvatarInteractionType> = setOf(AvatarInteractionType.DRAG)

private fun stationaryClamped(
    currentState: AvatarPhysicsState,
    bounds: ScreenBounds,
): AvatarPhysicsState = currentState.copy(
    normalizedX = bounds.clampX(currentState.normalizedX),
    normalizedY = bounds.clampY(currentState.normalizedY),
    velocityX = 0f,
)

/**
 * Standing side-profile idle behavior.
 */
class IdleBehaviorStrategy(
    override val baseWeight: Int = DEFAULT_WEIGHT,
    durationRangeMs: LongRange = 3_000L..6_000L,
) : DogBehaviorStrategy {
    override val id: BehaviorId = BehaviorId.IDLE
    override val category: BehaviorCategory = BehaviorCategory.IDLE
    override val completion: CompletionPolicy = CompletionPolicy.Timed(durationRangeMs)
    override val interruptibleBy: Set<AvatarInteractionType> = ALL_USER_INTERACTIONS

    override fun canExecute(context: EnvironmentSnapshot): Boolean = true

    override fun effectiveWeight(context: EnvironmentSnapshot): Int {
        if (baseWeight <= 0) return 0
        val timeAdjusted = when (context.timeOfDay) {
            TimeBand.MORNING -> (baseWeight * 0.78f).toInt()
            TimeBand.DAY -> baseWeight
            TimeBand.EVENING -> (baseWeight * 1.33f).toInt()
            TimeBand.NIGHT -> (baseWeight * 1.78f).toInt()
        }
        val chargingBonus = if (context.isDeviceCharging) 15 else 0
        val keyboardBonus = if (context.isKeyboardVisible) 20 else 0
        return (timeAdjusted + chargingBonus + keyboardBonus).coerceAtLeast(1)
    }

    override fun onTick(
        deltaTimeMs: Long,
        currentState: AvatarPhysicsState,
        bounds: ScreenBounds,
    ): AvatarPhysicsState = stationaryClamped(currentState, bounds)

    companion object {
        const val DEFAULT_WEIGHT = 45
    }
}

/**
 * Horizontal locomotion within allowed screen bounds, reversing direction at lateral margins.
 *
 * By default, ground speed scales proportionally with [AvatarPhysicsState.widthFraction]
 * (`0.6 × sprite width / s`, spec §4) so paws do not slide when the user resizes Kira.
 */
class WalkBehaviorStrategy(
    override val baseWeight: Int = DEFAULT_WEIGHT,
    durationRangeMs: LongRange = 2_500L..5_500L,
    private val speedInSpriteWidthsPerSec: Float = DEFAULT_SPEED_IN_SPRITE_WIDTHS_PER_SEC,
    private val speedNormalizedPerSec: Float? = null,
) : DogBehaviorStrategy {
    override val id: BehaviorId = BehaviorId.WALK
    override val category: BehaviorCategory = BehaviorCategory.LOCOMOTION
    override val completion: CompletionPolicy = CompletionPolicy.Timed(durationRangeMs)
    override val interruptibleBy: Set<AvatarInteractionType> = ALL_USER_INTERACTIONS

    override fun canExecute(context: EnvironmentSnapshot): Boolean = !context.shouldSuspendLoop

    override fun effectiveWeight(context: EnvironmentSnapshot): Int {
        if (baseWeight <= 0) return 0
        val timeAdjusted = when (context.timeOfDay) {
            TimeBand.MORNING -> (baseWeight * 1.18f).toInt()
            TimeBand.DAY -> baseWeight
            TimeBand.EVENING -> (baseWeight * 0.73f).toInt()
            TimeBand.NIGHT -> (baseWeight * 0.36f).toInt()
        }
        val chargingPenalty = if (context.isDeviceCharging) 15 else 0
        val keyboardPenalty = if (context.isKeyboardVisible) 25 else 0
        return (timeAdjusted - chargingPenalty - keyboardPenalty).coerceAtLeast(5)
    }

    override fun onTick(
        deltaTimeMs: Long,
        currentState: AvatarPhysicsState,
        bounds: ScreenBounds,
    ): AvatarPhysicsState {
        val clampedY = bounds.clampY(currentState.normalizedY)
        if (deltaTimeMs <= 0L) {
            return currentState.copy(
                normalizedX = bounds.clampX(currentState.normalizedX),
                normalizedY = clampedY,
            )
        }

        val effectiveSpeedPerSec = speedNormalizedPerSec
            ?: (speedInSpriteWidthsPerSec * currentState.widthFraction * currentState.walkSpeedMultiplier)
        val dtSec = deltaTimeMs / 1_000f
        val directionSign = if (currentState.facingDirection == Direction.RIGHT) 1f else -1f
        val rawNextX = currentState.normalizedX + directionSign * effectiveSpeedPerSec * dtSec

        return when {
            rawNextX <= bounds.minX -> currentState.copy(
                normalizedX = bounds.minX,
                normalizedY = clampedY,
                facingDirection = Direction.RIGHT,
                velocityX = effectiveSpeedPerSec,
            )

            rawNextX >= bounds.maxX -> currentState.copy(
                normalizedX = bounds.maxX,
                normalizedY = clampedY,
                facingDirection = Direction.LEFT,
                velocityX = -effectiveSpeedPerSec,
            )

            else -> currentState.copy(
                normalizedX = rawNextX,
                normalizedY = clampedY,
                velocityX = directionSign * effectiveSpeedPerSec,
            )
        }
    }

    companion object {
        const val DEFAULT_WEIGHT = 55
        const val DEFAULT_SPEED_IN_SPRITE_WIDTHS_PER_SEC = 0.6f
    }
}

/**
 * One-shot happy tail-wag reaction triggered by a single tap while awake.
 */
class TapReactionBehaviorStrategy : DogBehaviorStrategy {
    override val id: BehaviorId = BehaviorId.TAP_REACTION
    override val category: BehaviorCategory = BehaviorCategory.REACTION
    override val baseWeight: Int = 0
    override val completion: CompletionPolicy = CompletionPolicy.OnAnimationEnd(safetyTimeoutMs = 8_000L)
    override val interruptibleBy: Set<AvatarInteractionType> = DRAG_ONLY

    override fun canExecute(context: EnvironmentSnapshot): Boolean = true

    override fun nextBehavior(context: EnvironmentSnapshot): BehaviorId = BehaviorId.IDLE

    override fun onTick(
        deltaTimeMs: Long,
        currentState: AvatarPhysicsState,
        bounds: ScreenBounds,
    ): AvatarPhysicsState = stationaryClamped(currentState, bounds)
}

/**
 * One-shot roll-over trick triggered by a double tap while awake; chains into `get_up`.
 */
class RollOverBehaviorStrategy : DogBehaviorStrategy {
    override val id: BehaviorId = BehaviorId.ROLL_OVER
    override val category: BehaviorCategory = BehaviorCategory.REACTION
    override val baseWeight: Int = 0
    override val completion: CompletionPolicy = CompletionPolicy.OnAnimationEnd(safetyTimeoutMs = 8_000L)
    override val interruptibleBy: Set<AvatarInteractionType> = DRAG_ONLY

    override fun canExecute(context: EnvironmentSnapshot): Boolean = true

    override fun nextBehavior(context: EnvironmentSnapshot): BehaviorId = BehaviorId.GET_UP

    override fun onTick(
        deltaTimeMs: Long,
        currentState: AvatarPhysicsState,
        bounds: ScreenBounds,
    ): AvatarPhysicsState = stationaryClamped(currentState, bounds)
}

/**
 * One-shot transition into rest; chains into `sleep`.
 */
class LieDownBehaviorStrategy : DogBehaviorStrategy {
    override val id: BehaviorId = BehaviorId.LIE_DOWN
    override val category: BehaviorCategory = BehaviorCategory.REST
    override val baseWeight: Int = 0
    override val completion: CompletionPolicy = CompletionPolicy.OnAnimationEnd(safetyTimeoutMs = 15_000L)
    override val interruptibleBy: Set<AvatarInteractionType> = DRAG_ONLY

    override fun canExecute(context: EnvironmentSnapshot): Boolean = true

    override fun nextBehavior(context: EnvironmentSnapshot): BehaviorId = BehaviorId.SLEEP

    override fun onTick(
        deltaTimeMs: Long,
        currentState: AvatarPhysicsState,
        bounds: ScreenBounds,
    ): AvatarPhysicsState = stationaryClamped(currentState, bounds)
}

/**
 * Extended rest loop entered only via `lie_down`; wakes up via `get_up` on timeout or tap.
 */
class SleepBehaviorStrategy(
    durationRangeMs: LongRange = 12_000L..25_000L,
) : DogBehaviorStrategy {
    override val id: BehaviorId = BehaviorId.SLEEP
    override val category: BehaviorCategory = BehaviorCategory.REST
    override val baseWeight: Int = 0
    override val completion: CompletionPolicy = CompletionPolicy.Timed(durationRangeMs)
    override val interruptibleBy: Set<AvatarInteractionType> = ALL_USER_INTERACTIONS

    override fun canExecute(context: EnvironmentSnapshot): Boolean = true

    override fun nextBehavior(context: EnvironmentSnapshot): BehaviorId = BehaviorId.GET_UP

    override fun onTick(
        deltaTimeMs: Long,
        currentState: AvatarPhysicsState,
        bounds: ScreenBounds,
    ): AvatarPhysicsState = stationaryClamped(currentState, bounds)
}

/**
 * One-shot transition from lying to standing; chains into `idle`.
 */
class GetUpBehaviorStrategy : DogBehaviorStrategy {
    override val id: BehaviorId = BehaviorId.GET_UP
    override val category: BehaviorCategory = BehaviorCategory.TRANSITION
    override val baseWeight: Int = 0
    override val completion: CompletionPolicy = CompletionPolicy.OnAnimationEnd(safetyTimeoutMs = 8_000L)
    override val interruptibleBy: Set<AvatarInteractionType> = DRAG_ONLY

    override fun canExecute(context: EnvironmentSnapshot): Boolean = true

    override fun nextBehavior(context: EnvironmentSnapshot): BehaviorId = BehaviorId.IDLE

    override fun onTick(
        deltaTimeMs: Long,
        currentState: AvatarPhysicsState,
        bounds: ScreenBounds,
    ): AvatarPhysicsState = stationaryClamped(currentState, bounds)
}

/**
 * Active state while the user drags Kira across the screen.
 */
class DraggedBehaviorStrategy : DogBehaviorStrategy {
    override val id: BehaviorId = BehaviorId.DRAGGED
    override val category: BehaviorCategory = BehaviorCategory.REACTION
    override val baseWeight: Int = 0
    override val completion: CompletionPolicy = CompletionPolicy.UntilInterrupted
    override val interruptibleBy: Set<AvatarInteractionType> = DRAG_ONLY

    override fun canExecute(context: EnvironmentSnapshot): Boolean = true

    override fun onTick(
        deltaTimeMs: Long,
        currentState: AvatarPhysicsState,
        bounds: ScreenBounds,
    ): AvatarPhysicsState = currentState
}

/**
 * System state when Kira is hidden past a lateral screen edge ("Do Not Disturb").
 */
class EdgeHideBehaviorStrategy : DogBehaviorStrategy {
    override val id: BehaviorId = BehaviorId.EDGE_HIDE
    override val category: BehaviorCategory = BehaviorCategory.SYSTEM
    override val baseWeight: Int = 0
    override val completion: CompletionPolicy = CompletionPolicy.UntilInterrupted
    override val interruptibleBy: Set<AvatarInteractionType> = emptySet()

    override fun canExecute(context: EnvironmentSnapshot): Boolean = true

    override fun onTick(
        deltaTimeMs: Long,
        currentState: AvatarPhysicsState,
        bounds: ScreenBounds,
    ): AvatarPhysicsState = currentState
}

/**
 * Returns the default MVP set of Kira behavior strategies.
 */
fun defaultKiraBehaviorStrategies(): List<DogBehaviorStrategy> = listOf(
    IdleBehaviorStrategy(),
    WalkBehaviorStrategy(),
    TapReactionBehaviorStrategy(),
    RollOverBehaviorStrategy(),
    LieDownBehaviorStrategy(),
    SleepBehaviorStrategy(),
    GetUpBehaviorStrategy(),
    DraggedBehaviorStrategy(),
    EdgeHideBehaviorStrategy(),
)
