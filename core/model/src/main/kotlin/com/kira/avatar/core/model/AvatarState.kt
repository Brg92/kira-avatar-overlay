package com.kira.avatar.core.model

/**
 * Normalized screen boundaries (`0.0f..1.0f`) within which the avatar anchor is allowed to move.
 *
 * Coordinates represent the bottom-center anchor of the avatar relative to the usable screen area.
 */
data class ScreenBounds(
    val minX: Float = 0.08f,
    val maxX: Float = 0.92f,
    val minY: Float = 0.15f,
    val maxY: Float = 0.95f,
    val edgeDismissThreshold: Float = 0.06f,
) {
    init {
        require(minX in 0f..1f && maxX in 0f..1f && minX <= maxX) {
            "Invalid horizontal bounds: [$minX, $maxX]."
        }
        require(minY in 0f..1f && maxY in 0f..1f && minY <= maxY) {
            "Invalid vertical bounds: [$minY, $maxY]."
        }
        require(edgeDismissThreshold in 0f..0.25f) {
            "Invalid edgeDismissThreshold: $edgeDismissThreshold."
        }
    }

    /**
     * Clamps a normalized X coordinate to `[minX, maxX]`.
     */
    fun clampX(x: Float): Float = x.coerceIn(minX, maxX)

    /**
     * Clamps a normalized Y coordinate to `[minY, maxY]`.
     */
    fun clampY(y: Float): Float = y.coerceIn(minY, maxY)

    /**
     * Returns the lateral [Direction] if [normalizedX] crosses the outer edge-dismiss zone,
     * or `null` if the position remains within the active screen area.
     */
    fun detectDismissEdge(normalizedX: Float): Direction? = when {
        normalizedX <= edgeDismissThreshold -> Direction.LEFT
        normalizedX >= 1f - edgeDismissThreshold -> Direction.RIGHT
        else -> null
    }
}

/**
 * Domain physics and state-machine snapshot for the avatar.
 *
 * All positional coordinates are normalized (`0.0f..1.0f` while on screen; outside `0.0f..1.0f`
 * while sliding off-screen during edge dismissal) relative to the display dimensions,
 * keeping the domain layer independent of pixel density and screen resolution.
 */
data class AvatarPhysicsState(
    val normalizedX: Float = 0.5f,
    val normalizedY: Float = 0.85f,
    val velocityX: Float = 0f,
    val facingDirection: Direction = Direction.RIGHT,
    val widthFraction: Float = AvatarRenderState.DEFAULT_WIDTH_FRACTION,
    val walkSpeedMultiplier: Float = AvatarPreferences.DEFAULT_WALK_SPEED_MULTIPLIER,
    val activeBehavior: BehaviorId = BehaviorId.IDLE,
    val actionInstance: Long = 0L,
    val elapsedInBehaviorMs: Long = 0L,
    val targetDurationMs: Long = 3_000L,
    val visibilityMode: VisibilityMode = VisibilityMode.VISIBLE,
    val hiddenEdgeSide: Direction? = null,
    val isDragging: Boolean = false,
) {
    init {
        require(widthFraction in AvatarRenderState.MIN_WIDTH_FRACTION..AvatarRenderState.MAX_WIDTH_FRACTION) {
            "widthFraction ($widthFraction) must be in ${AvatarRenderState.MIN_WIDTH_FRACTION}..${AvatarRenderState.MAX_WIDTH_FRACTION}."
        }
        require(
            walkSpeedMultiplier in
                AvatarPreferences.MIN_WALK_SPEED_MULTIPLIER..AvatarPreferences.MAX_WALK_SPEED_MULTIPLIER,
        ) {
            "walkSpeedMultiplier ($walkSpeedMultiplier) must be in ${AvatarPreferences.MIN_WALK_SPEED_MULTIPLIER}..${AvatarPreferences.MAX_WALK_SPEED_MULTIPLIER}."
        }
        require(actionInstance >= 0L) { "actionInstance must be non-negative." }
        require(elapsedInBehaviorMs >= 0L) { "elapsedInBehaviorMs must be non-negative." }
        require(targetDurationMs >= 0L) { "targetDurationMs must be non-negative." }
    }
}

/**
 * Renderer-agnostic presentation state consumed by `AvatarRenderer`.
 */
data class AvatarRenderState(
    val actionId: BehaviorId = BehaviorId.IDLE,
    /** Incremented each time the engine (re)starts an action, so the same ONCE action can be replayed. */
    val actionInstance: Long = 0L,
    val facingDirection: Direction = Direction.RIGHT,
    val widthFraction: Float = DEFAULT_WIDTH_FRACTION,
    val playbackSpeedMultiplier: Float = AvatarPreferences.DEFAULT_WALK_SPEED_MULTIPLIER,
    val visibilityMode: VisibilityMode = VisibilityMode.VISIBLE,
    val isAnimating: Boolean = true,
    val isDragging: Boolean = false,
) {
    init {
        require(widthFraction in MIN_WIDTH_FRACTION..MAX_WIDTH_FRACTION) {
            "widthFraction ($widthFraction) must be in $MIN_WIDTH_FRACTION..$MAX_WIDTH_FRACTION."
        }
        require(playbackSpeedMultiplier > 0f && playbackSpeedMultiplier.isFinite()) {
            "playbackSpeedMultiplier ($playbackSpeedMultiplier) must be positive and finite."
        }
    }

    companion object {
        const val MIN_WIDTH_FRACTION = 0.12f
        const val DEFAULT_WIDTH_FRACTION = 0.18f
        const val MAX_WIDTH_FRACTION = 0.50f
    }
}
