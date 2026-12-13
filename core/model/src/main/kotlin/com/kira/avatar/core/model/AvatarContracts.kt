package com.kira.avatar.core.model

/**
 * Strongly typed identifier for an avatar behavior or animation state.
 *
 * Behavior IDs are decoupled from specific rendering assets so that both 2D sprite sequences
 * and future 3D animation clips can resolve the same semantic action.
 */
@JvmInline
value class BehaviorId(val value: String) {
    init {
        require(value.isNotBlank()) { "BehaviorId must not be blank." }
    }

    companion object {
        val IDLE = BehaviorId("idle")
        val WALK = BehaviorId("walk")
        val TAP_REACTION = BehaviorId("tap_reaction")
        val ROLL_OVER = BehaviorId("roll_over")
        val LIE_DOWN = BehaviorId("lie_down")
        val SLEEP = BehaviorId("sleep")
        val GET_UP = BehaviorId("get_up")
        val DRAGGED = BehaviorId("dragged")
        val EDGE_HIDE = BehaviorId("edge_hide")
    }
}

/**
 * High-level semantic classification of an avatar behavior.
 */
enum class BehaviorCategory {
    IDLE,
    LOCOMOTION,
    REACTION,
    REST,
    TRANSITION,
    SYSTEM,
}

/**
 * Horizontal facing direction of the avatar on screen.
 */
enum class Direction {
    LEFT,
    RIGHT;

    /**
     * Returns the horizontally opposite direction.
     */
    fun opposite(): Direction = when (this) {
        LEFT -> RIGHT
        RIGHT -> LEFT
    }
}

/**
 * Current visibility mode of the overlay avatar.
 */
enum class VisibilityMode {
    /** Avatar is visible and interactive on screen. */
    VISIBLE,

    /** Avatar is tucked away past a lateral screen edge ("Do Not Disturb" mode). */
    HIDDEN_EDGE,
}
