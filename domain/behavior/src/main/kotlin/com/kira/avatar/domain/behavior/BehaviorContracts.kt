package com.kira.avatar.domain.behavior

import com.kira.avatar.core.model.AvatarInteraction
import com.kira.avatar.core.model.AvatarPhysicsState
import com.kira.avatar.core.model.AvatarRenderState
import com.kira.avatar.core.model.BehaviorCategory
import com.kira.avatar.core.model.BehaviorId
import com.kira.avatar.core.model.ScreenBounds
import com.kira.avatar.domain.environment.EnvironmentSnapshot
import kotlinx.coroutines.flow.StateFlow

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

    /** Relative selection weight (`0` means never randomly selected, e.g. system/reaction states). */
    val baseWeight: Int

    /** Allowed execution duration range in milliseconds. */
    val durationRangeMs: LongRange

    /**
     * Returns `true` if this behavior is eligible to execute under the current [context].
     */
    fun canExecute(context: EnvironmentSnapshot): Boolean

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

    /** Updates usable screen bounds (e.g., on display rotation or insets change). */
    fun updateScreenBounds(bounds: ScreenBounds)

    /** Updates the configured proportional width fraction (`0.12f..0.30f`). */
    fun updateWidthFraction(widthFraction: Float)
}
