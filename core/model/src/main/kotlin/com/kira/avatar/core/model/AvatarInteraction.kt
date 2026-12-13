package com.kira.avatar.core.model

/**
 * Coarse interaction categories used by behavior strategies to declare interruption rules.
 */
enum class AvatarInteractionType {
    SINGLE_TAP,
    DOUBLE_TAP,
    DRAG,
}

/**
 * Events emitted by an [AvatarRenderer] back to the behavioral engine.
 *
 * This is the only feedback channel from rendering to domain and carries no pixel or frame data.
 */
sealed interface RenderEvent {
    /** Emitted once when a non-looping animation reaches its last frame. */
    data class AnimationFinished(
        val actionId: BehaviorId,
        val actionInstance: Long,
    ) : RenderEvent
}

/**
 * User interactions captured by the overlay surface and dispatched to the behavioral engine.
 */
sealed interface AvatarInteraction {
    /** Single tap directly on the avatar bounding box. */
    data object SingleTap : AvatarInteraction

    /** Rapid double tap directly on the avatar bounding box. */
    data object DoubleTap : AvatarInteraction

    /** User initiated a drag gesture on the avatar. */
    data object DragStart : AvatarInteraction

    /**
     * Incremental drag movement expressed in normalized screen deltas (`-1.0f..1.0f`).
     */
    data class DragMove(
        val deltaXNormalized: Float,
        val deltaYNormalized: Float,
    ) : AvatarInteraction

    /**
     * User released the drag gesture at the given normalized screen position.
     */
    data class DragEnd(
        val releasedXNormalized: Float,
        val releasedYNormalized: Float,
        val velocityXNormalized: Float = 0f,
    ) : AvatarInteraction

    /** User requested to recall Kira from off-edge hidden state. */
    data object Recall : AvatarInteraction

    /** User requested to hide Kira at the nearest lateral edge (e.g., via notification toggle). */
    data object HideAtEdge : AvatarInteraction
}

/**
 * Persisted user preferences for the avatar overlay.
 */
data class AvatarPreferences(
    val widthFraction: Float = AvatarRenderState.DEFAULT_WIDTH_FRACTION,
    val isOverlayEnabled: Boolean = false,
    val walkSpeedMultiplier: Float = DEFAULT_WALK_SPEED_MULTIPLIER,
    val contextAwarenessEnabled: Boolean = true,
) {
    init {
        require(walkSpeedMultiplier in MIN_WALK_SPEED_MULTIPLIER..MAX_WALK_SPEED_MULTIPLIER) {
            "walkSpeedMultiplier ($walkSpeedMultiplier) must be in $MIN_WALK_SPEED_MULTIPLIER..$MAX_WALK_SPEED_MULTIPLIER."
        }
    }

    companion object {
        const val MIN_WALK_SPEED_MULTIPLIER = 0.5f
        const val DEFAULT_WALK_SPEED_MULTIPLIER = 1.0f
        const val MAX_WALK_SPEED_MULTIPLIER = 1.5f
    }
}
