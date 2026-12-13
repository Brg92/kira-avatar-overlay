package com.kira.avatar.domain.behavior

import com.kira.avatar.core.model.AvatarInteraction
import com.kira.avatar.core.model.AvatarPhysicsState
import com.kira.avatar.core.model.AvatarRenderState
import com.kira.avatar.core.model.BehaviorId
import com.kira.avatar.core.model.Direction
import com.kira.avatar.core.model.ScreenBounds
import com.kira.avatar.core.model.VisibilityMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Interactive [AvatarBehaviorEngine] implementation handling user gestures (`SingleTap`,
 * `DoubleTap`, `Drag*`), lateral edge dismissal, and recall transitions.
 *
 * Milestone 2 extends this engine with autonomous weighted behavior scheduling and physics ticks.
 */
class DefaultAvatarBehaviorEngine(
    private val scope: CoroutineScope,
    initialBounds: ScreenBounds = ScreenBounds(),
) : AvatarBehaviorEngine {

    private val _uiState = MutableStateFlow(AvatarUiState())
    override val uiState: StateFlow<AvatarUiState> = _uiState.asStateFlow()

    private var screenBounds: ScreenBounds = initialBounds
    private var reactionResetJob: Job? = null

    override fun onInteraction(interaction: AvatarInteraction) {
        when (interaction) {
            AvatarInteraction.SingleTap,
            AvatarInteraction.DoubleTap,
            -> handleTap()

            AvatarInteraction.DragStart -> handleDragStart()

            is AvatarInteraction.DragMove -> handleDragMove(
                deltaX = interaction.deltaXNormalized,
                deltaY = interaction.deltaYNormalized,
            )

            is AvatarInteraction.DragEnd -> handleDragEnd(
                releasedX = interaction.releasedXNormalized,
                releasedY = interaction.releasedYNormalized,
            )

            AvatarInteraction.Recall -> handleRecall()

            AvatarInteraction.HideAtEdge -> handleHideAtEdge()
        }
    }

    override fun updateScreenBounds(bounds: ScreenBounds) {
        screenBounds = bounds
        _uiState.update { state ->
            val physics = state.physics
            if (physics.visibilityMode == VisibilityMode.HIDDEN_EDGE || physics.isDragging) {
                state
            } else {
                val clampedX = bounds.clampX(physics.normalizedX)
                val clampedY = bounds.clampY(physics.normalizedY)
                if (clampedX == physics.normalizedX && clampedY == physics.normalizedY) {
                    state
                } else {
                    state.copy(
                        physics = physics.copy(
                            normalizedX = clampedX,
                            normalizedY = clampedY,
                        ),
                    )
                }
            }
        }
    }

    override fun updateWidthFraction(widthFraction: Float) {
        val clamped = widthFraction.coerceIn(
            AvatarRenderState.MIN_WIDTH_FRACTION,
            AvatarRenderState.MAX_WIDTH_FRACTION,
        )
        _uiState.update { state ->
            if (state.render.widthFraction == clamped) {
                state
            } else {
                state.copy(render = state.render.copy(widthFraction = clamped))
            }
        }
    }

    private fun handleTap() {
        val current = _uiState.value.physics
        if (current.visibilityMode == VisibilityMode.HIDDEN_EDGE || current.isDragging) {
            return
        }

        reactionResetJob?.cancel()
        _uiState.update { state ->
            val nextPhysics = state.physics.copy(
                activeBehavior = BehaviorId.TAP_REACTION,
                elapsedInBehaviorMs = 0L,
                targetDurationMs = TAP_REACTION_DURATION_MS,
            )
            state.copy(
                physics = nextPhysics,
                render = state.render.syncFrom(nextPhysics),
            )
        }

        reactionResetJob = scope.launch {
            delay(TAP_REACTION_DURATION_MS)
            _uiState.update { state ->
                val physics = state.physics
                if (physics.activeBehavior != BehaviorId.TAP_REACTION || physics.isDragging) {
                    state
                } else {
                    val nextPhysics = physics.copy(
                        activeBehavior = BehaviorId.IDLE,
                        elapsedInBehaviorMs = 0L,
                        targetDurationMs = DEFAULT_IDLE_DURATION_MS,
                    )
                    state.copy(
                        physics = nextPhysics,
                        render = state.render.syncFrom(nextPhysics),
                    )
                }
            }
        }
    }

    private fun handleDragStart() {
        _uiState.update { state ->
            val physics = state.physics
            if (physics.visibilityMode == VisibilityMode.HIDDEN_EDGE) {
                return@update state
            }
            reactionResetJob?.cancel()
            val nextPhysics = physics.copy(
                activeBehavior = BehaviorId.DRAGGED,
                isDragging = true,
                velocityX = 0f,
            )
            state.copy(
                physics = nextPhysics,
                render = state.render.syncFrom(nextPhysics),
            )
        }
    }

    private fun handleDragMove(deltaX: Float, deltaY: Float) {
        _uiState.update { state ->
            val physics = state.physics
            if (!physics.isDragging) return@update state

            val nextX = (physics.normalizedX + deltaX).coerceIn(-0.35f, 1.35f)
            val nextY = screenBounds.clampY(physics.normalizedY + deltaY)
            val nextFacing = when {
                abs(deltaX) < FACING_DEADZONE -> physics.facingDirection
                deltaX < 0f -> Direction.LEFT
                else -> Direction.RIGHT
            }

            val nextPhysics = physics.copy(
                normalizedX = nextX,
                normalizedY = nextY,
                facingDirection = nextFacing,
            )
            state.copy(
                physics = nextPhysics,
                render = state.render.syncFrom(nextPhysics),
            )
        }
    }

    private fun handleDragEnd(releasedX: Float, releasedY: Float) {
        _uiState.update { state ->
            val physics = state.physics
            if (!physics.isDragging) return@update state
            val effectiveX = if (releasedX.isFinite()) releasedX else physics.normalizedX
            val effectiveY = if (releasedY.isFinite()) releasedY else physics.normalizedY
            val dismissEdge = screenBounds.detectDismissEdge(effectiveX)

            val nextPhysics = if (dismissEdge != null) {
                physics.copy(
                    normalizedX = hiddenXFor(dismissEdge),
                    normalizedY = screenBounds.clampY(effectiveY),
                    facingDirection = dismissEdge,
                    activeBehavior = BehaviorId.EDGE_HIDE,
                    visibilityMode = VisibilityMode.HIDDEN_EDGE,
                    hiddenEdgeSide = dismissEdge,
                    isDragging = false,
                )
            } else {
                physics.copy(
                    normalizedX = screenBounds.clampX(effectiveX),
                    normalizedY = screenBounds.clampY(effectiveY),
                    activeBehavior = BehaviorId.IDLE,
                    visibilityMode = VisibilityMode.VISIBLE,
                    hiddenEdgeSide = null,
                    isDragging = false,
                )
            }

            state.copy(
                physics = nextPhysics,
                render = state.render.syncFrom(nextPhysics),
            )
        }
    }

    private fun handleHideAtEdge() {
        reactionResetJob?.cancel()
        _uiState.update { state ->
            val physics = state.physics
            if (physics.visibilityMode == VisibilityMode.HIDDEN_EDGE) return@update state

            val nearestEdge = if (physics.normalizedX <= 0.5f) Direction.LEFT else Direction.RIGHT
            val nextPhysics = physics.copy(
                normalizedX = hiddenXFor(nearestEdge),
                facingDirection = nearestEdge,
                activeBehavior = BehaviorId.EDGE_HIDE,
                visibilityMode = VisibilityMode.HIDDEN_EDGE,
                hiddenEdgeSide = nearestEdge,
                isDragging = false,
            )
            state.copy(
                physics = nextPhysics,
                render = state.render.syncFrom(nextPhysics),
            )
        }
    }

    private fun handleRecall() {
        reactionResetJob?.cancel()
        _uiState.update { state ->
            val physics = state.physics
            val edge = physics.hiddenEdgeSide
            val restoredX = when (edge) {
                Direction.LEFT -> (screenBounds.minX + RECALL_EDGE_OFFSET).coerceAtMost(screenBounds.maxX)
                Direction.RIGHT -> (screenBounds.maxX - RECALL_EDGE_OFFSET).coerceAtLeast(screenBounds.minX)
                null -> screenBounds.clampX(physics.normalizedX)
            }
            val restoredFacing = edge?.opposite() ?: physics.facingDirection

            val nextPhysics = physics.copy(
                normalizedX = restoredX,
                normalizedY = screenBounds.clampY(physics.normalizedY),
                facingDirection = restoredFacing,
                activeBehavior = BehaviorId.IDLE,
                visibilityMode = VisibilityMode.VISIBLE,
                hiddenEdgeSide = null,
                isDragging = false,
            )
            state.copy(
                physics = nextPhysics,
                render = state.render.syncFrom(nextPhysics),
            )
        }
    }

    private fun AvatarRenderState.syncFrom(physics: AvatarPhysicsState): AvatarRenderState = copy(
        actionId = physics.activeBehavior,
        facingDirection = physics.facingDirection,
        visibilityMode = physics.visibilityMode,
        isAnimating = physics.visibilityMode == VisibilityMode.VISIBLE,
        isDragging = physics.isDragging,
    )

    private fun hiddenXFor(edge: Direction): Float = when (edge) {
        Direction.LEFT -> -0.25f
        Direction.RIGHT -> 1.25f
    }

    companion object {
        const val TAP_REACTION_DURATION_MS = 1_500L
        const val DEFAULT_IDLE_DURATION_MS = 3_000L
        private const val FACING_DEADZONE = 0.001f
        private const val RECALL_EDGE_OFFSET = 0.04f
    }
}
