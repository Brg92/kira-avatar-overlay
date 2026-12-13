package com.kira.avatar.domain.behavior

import com.kira.avatar.core.model.AvatarInteraction
import com.kira.avatar.core.model.AvatarInteractionType
import com.kira.avatar.core.model.AvatarPhysicsState
import com.kira.avatar.core.model.AvatarRenderState
import com.kira.avatar.core.model.BehaviorCategory
import com.kira.avatar.core.model.BehaviorId
import com.kira.avatar.core.model.RenderEvent
import com.kira.avatar.core.model.ScreenBounds
import com.kira.avatar.domain.environment.EnvironmentSnapshot
import kotlinx.coroutines.flow.StateFlow

/**
 * Defines how an active [DogBehaviorStrategy] concludes.
 */
sealed interface CompletionPolicy {
    /** Ends after a random duration in [durationRangeMs] (loops: `idle`, `walk`, `sleep`). */
    data class Timed(val durationRangeMs: LongRange) : CompletionPolicy

    /**
     * Ends when the renderer reports [RenderEvent.AnimationFinished] (one-shots: `tap_reaction`,
     * `lie_down`, `get_up`, `roll_over`), guarded by [safetyTimeoutMs].
     */
    data class OnAnimationEnd(
        val safetyTimeoutMs: Long = DEFAULT_SAFETY_TIMEOUT_MS,
    ) : CompletionPolicy {
        init {
            require(safetyTimeoutMs > 0L) { "safetyTimeoutMs must be positive." }
        }

        companion object {
            const val DEFAULT_SAFETY_TIMEOUT_MS = 8_000L
        }
    }

    /** Ends only on external input (e.g. `dragged`, `edge_hide`). */
    data object UntilInterrupted : CompletionPolicy
}

/**
 * Strategy contract for an individual avatar behavior.
 *
 * New behaviors can be registered in the behavioral engine without modifying core state-machine
 * orchestration (Open/Closed Principle).
 */
interface DogBehaviorStrategy {
    /** Unique semantic identifier of this behavior. */
    val id: BehaviorId

    /** Category used for transition rules and weighting. */
    val category: BehaviorCategory

    /** Relative selection weight (`0` means never randomly selected, e.g. system/reaction/transition states). */
    val baseWeight: Int

    /** Policy governing when this behavior completes. */
    val completion: CompletionPolicy

    /** User interaction types allowed to interrupt this behavior while active. */
    val interruptibleBy: Set<AvatarInteractionType>

    /**
     * Returns `true` if this behavior is eligible to execute under the current [context].
     */
    fun canExecute(context: EnvironmentSnapshot): Boolean

    /**
     * Context-adjusted selection weight for autonomous behavior picking.
     * Defaults to [baseWeight] (coerced to non-negative).
     */
    fun effectiveWeight(context: EnvironmentSnapshot): Int = baseWeight.coerceAtLeast(0)

    /**
     * Behavior that follows when this one completes. `null` returns to weighted random selection.
     */
    fun nextBehavior(context: EnvironmentSnapshot): BehaviorId? = null

    /**
     * Advances the physics state by [deltaTimeMs] within [bounds] while this behavior is active.
     */
    fun onTick(
        deltaTimeMs: Long,
        currentState: AvatarPhysicsState,
        bounds: ScreenBounds,
    ): AvatarPhysicsState
}

/**
 * Combined UI state emitted by the domain engine to the overlay window controller.
 */
data class AvatarUiState(
    val physics: AvatarPhysicsState = AvatarPhysicsState(),
    val render: AvatarRenderState = AvatarRenderState(),
)

/**
 * Core contract for the behavioral engine driving Kira's autonomous actions and user reactions.
 */
interface AvatarBehaviorEngine {
    val uiState: StateFlow<AvatarUiState>

    /** Dispatches a user interaction captured on the overlay surface. */
    fun onInteraction(interaction: AvatarInteraction)

    /** Dispatches a lifecycle event emitted by the active [AvatarRenderer]. */
    fun onRenderEvent(event: RenderEvent)

    /** Updates usable screen bounds (e.g., on display rotation or insets change). */
    fun updateScreenBounds(bounds: ScreenBounds)

    /** Updates the configured proportional width fraction (`0.12f..0.30f`). */
    fun updateWidthFraction(widthFraction: Float)

    /** Updates the user-configured walk speed multiplier (`0.5f..1.5f`). */
    fun updateWalkSpeedMultiplier(multiplier: Float)

    /** Enables or disables contextual behavior adaptation (time-of-day, charging, IME). */
    fun setContextAwarenessEnabled(enabled: Boolean)

    /** Notifies the engine whether the overlay window is currently attached and active. */
    fun setOverlayActive(active: Boolean)
}
