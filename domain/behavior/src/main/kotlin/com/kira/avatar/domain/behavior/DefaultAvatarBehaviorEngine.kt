package com.kira.avatar.domain.behavior

import com.kira.avatar.core.common.Clock
import com.kira.avatar.core.common.SystemClock
import com.kira.avatar.core.model.AvatarInteraction
import com.kira.avatar.core.model.AvatarInteractionType
import com.kira.avatar.core.model.AvatarPhysicsState
import com.kira.avatar.core.model.AvatarPreferences
import com.kira.avatar.core.model.AvatarRenderState
import com.kira.avatar.core.model.BehaviorId
import com.kira.avatar.core.model.Direction
import com.kira.avatar.core.model.RenderEvent
import com.kira.avatar.core.model.ScreenBounds
import com.kira.avatar.core.model.VisibilityMode
import com.kira.avatar.domain.environment.EnvironmentContextProvider
import com.kira.avatar.domain.environment.EnvironmentSnapshot
import com.kira.avatar.domain.environment.TimeBand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.random.Random

/**
 * Fallback [EnvironmentContextProvider] emitting a default [EnvironmentSnapshot] for unit tests
 * or standalone usage where no platform context provider is supplied.
 */
class StaticEnvironmentContextProvider(
    initialSnapshot: EnvironmentSnapshot = EnvironmentSnapshot(),
) : EnvironmentContextProvider {
    private val _environmentFlow = MutableStateFlow(initialSnapshot)
    override val environmentFlow: StateFlow<EnvironmentSnapshot> = _environmentFlow.asStateFlow()

    fun update(snapshot: EnvironmentSnapshot) {
        _environmentFlow.value = snapshot
    }
}

/**
 * Strategy-driven [AvatarBehaviorEngine] implementation managing autonomous weighted behaviors,
 * one-shot animation chains, physics ticks, safety timeouts, screen boundary clamping, and
 * screen-off / edge-hidden loop suspension.
 */
class DefaultAvatarBehaviorEngine(
    private val scope: CoroutineScope,
    initialBounds: ScreenBounds = ScreenBounds(),
    private val clock: Clock = SystemClock(),
    private val environmentProvider: EnvironmentContextProvider = StaticEnvironmentContextProvider(),
    strategies: List<DogBehaviorStrategy> = defaultKiraBehaviorStrategies(),
    private val random: Random = Random.Default,
    private val tickIntervalMs: Long = DEFAULT_TICK_INTERVAL_MS,
    private val inactivityRestThresholdMs: Long = DEFAULT_INACTIVITY_REST_THRESHOLD_MS,
    initialOverlayActive: Boolean = false,
) : AvatarBehaviorEngine {

    private val strategyMap: Map<BehaviorId, DogBehaviorStrategy> = strategies.associateBy { it.id }
    private val stateLock = Any()

    private var screenBounds: ScreenBounds = initialBounds
    private var contextAwarenessEnabled: Boolean = true
    private val overlayActiveFlow = MutableStateFlow(initialOverlayActive)
    private var lastSuspendedState: Boolean = environmentProvider.environmentFlow.value.shouldSuspendLoop || !initialOverlayActive
    private var awakeInactivityMs: Long = 0L
    private var lastTickTimeMs: Long = clock.monotonicTimeMs()

    private val _uiState: MutableStateFlow<AvatarUiState>
    override val uiState: StateFlow<AvatarUiState>

    private var environmentJob: Job? = null
    private var tickJob: Job? = null

    init {
        val env = environmentProvider.environmentFlow.value
        val initialPhysics = createBehaviorPhysics(
            base = AvatarPhysicsState(
                normalizedX = initialBounds.clampX(0.5f),
                normalizedY = initialBounds.clampY(0.85f),
            ),
            behaviorId = BehaviorId.IDLE,
            incrementInstance = false,
        )
        val initialRender = AvatarRenderState().syncFrom(initialPhysics, env, initialOverlayActive)
        _uiState = MutableStateFlow(AvatarUiState(physics = initialPhysics, render = initialRender))
        uiState = _uiState.asStateFlow()

        startEnvironmentObservation()
        startTickLoop()
    }

    override fun onInteraction(interaction: AvatarInteraction) {
        when (interaction) {
            AvatarInteraction.SingleTap -> handleTap(AvatarInteractionType.SINGLE_TAP)
            AvatarInteraction.DoubleTap -> handleTap(AvatarInteractionType.DOUBLE_TAP)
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

    override fun onRenderEvent(event: RenderEvent) {
        when (event) {
            is RenderEvent.AnimationFinished -> handleAnimationFinished(
                actionId = event.actionId,
                actionInstance = event.actionInstance,
            )
        }
    }

    override fun updateScreenBounds(bounds: ScreenBounds) {
        synchronized(stateLock) {
            screenBounds = bounds
            val env = environmentProvider.environmentFlow.value
            val activeBounds = effectiveBounds(env)
            val state = _uiState.value
            val physics = state.physics
            if (physics.visibilityMode == VisibilityMode.HIDDEN_EDGE || physics.isDragging) {
                return
            }
            val clampedX = activeBounds.clampX(physics.normalizedX)
            val clampedY = activeBounds.clampY(physics.normalizedY)
            if (clampedX != physics.normalizedX || clampedY != physics.normalizedY) {
                val nextPhysics = physics.copy(
                    normalizedX = clampedX,
                    normalizedY = clampedY,
                )
                _uiState.value = state.copy(
                    physics = nextPhysics,
                    render = state.render.syncFrom(nextPhysics, env, overlayActiveFlow.value),
                )
            }
        }
    }

    override fun updateWidthFraction(widthFraction: Float) {
        val clamped = widthFraction.coerceIn(
            AvatarRenderState.MIN_WIDTH_FRACTION,
            AvatarRenderState.MAX_WIDTH_FRACTION,
        )
        synchronized(stateLock) {
            val state = _uiState.value
            if (state.physics.widthFraction != clamped || state.render.widthFraction != clamped) {
                val nextPhysics = state.physics.copy(widthFraction = clamped)
                val env = environmentProvider.environmentFlow.value
                _uiState.value = state.copy(
                    physics = nextPhysics,
                    render = state.render.syncFrom(nextPhysics, env, overlayActiveFlow.value),
                )
            }
        }
    }

    override fun updateWalkSpeedMultiplier(multiplier: Float) {
        val clamped = multiplier.coerceIn(
            AvatarPreferences.MIN_WALK_SPEED_MULTIPLIER,
            AvatarPreferences.MAX_WALK_SPEED_MULTIPLIER,
        )
        synchronized(stateLock) {
            val state = _uiState.value
            if (state.physics.walkSpeedMultiplier != clamped) {
                val nextPhysics = state.physics.copy(walkSpeedMultiplier = clamped)
                _uiState.value = state.copy(physics = nextPhysics)
            }
        }
    }

    override fun setContextAwarenessEnabled(enabled: Boolean) {
        synchronized(stateLock) {
            if (contextAwarenessEnabled == enabled) return
            contextAwarenessEnabled = enabled
            val env = environmentProvider.environmentFlow.value
            val state = _uiState.value
            val physics = state.physics
            if (physics.visibilityMode != VisibilityMode.HIDDEN_EDGE && !physics.isDragging) {
                val activeBounds = effectiveBounds(env)
                val clampedX = activeBounds.clampX(physics.normalizedX)
                val clampedY = activeBounds.clampY(physics.normalizedY)
                if (clampedX != physics.normalizedX || clampedY != physics.normalizedY) {
                    val nextPhysics = physics.copy(normalizedX = clampedX, normalizedY = clampedY)
                    _uiState.value = state.copy(
                        physics = nextPhysics,
                        render = state.render.syncFrom(nextPhysics, env, overlayActiveFlow.value),
                    )
                }
            }
        }
    }

    override fun setOverlayActive(active: Boolean) {
        synchronized(stateLock) {
            if (overlayActiveFlow.value == active) return
            overlayActiveFlow.value = active
            val env = environmentProvider.environmentFlow.value
            val isSuspendedNow = env.shouldSuspendLoop || !active
            if (lastSuspendedState && !isSuspendedNow) {
                lastTickTimeMs = clock.monotonicTimeMs()
            }
            lastSuspendedState = isSuspendedNow
            val state = _uiState.value
            val syncedRender = state.render.syncFrom(state.physics, env, active)
            if (syncedRender != state.render) {
                _uiState.value = state.copy(render = syncedRender)
            }
        }
    }

    private fun startEnvironmentObservation() {
        environmentJob = scope.launch {
            environmentProvider.environmentFlow.collect { snapshot ->
                synchronized(stateLock) {
                    val active = overlayActiveFlow.value
                    val isSuspendedNow = snapshot.shouldSuspendLoop || !active
                    if (lastSuspendedState && !isSuspendedNow) {
                        lastTickTimeMs = clock.monotonicTimeMs()
                    }
                    lastSuspendedState = isSuspendedNow
                    val state = _uiState.value
                    val syncedRender = state.render.syncFrom(state.physics, snapshot, active)
                    val physics = state.physics
                    val activeBounds = effectiveBounds(snapshot)
                    val clampedPhysics = if (
                        physics.visibilityMode != VisibilityMode.HIDDEN_EDGE &&
                        !physics.isDragging
                    ) {
                        val clampedX = activeBounds.clampX(physics.normalizedX)
                        val clampedY = activeBounds.clampY(physics.normalizedY)
                        if (clampedX != physics.normalizedX || clampedY != physics.normalizedY) {
                            physics.copy(normalizedX = clampedX, normalizedY = clampedY)
                        } else {
                            physics
                        }
                    } else {
                        physics
                    }
                    if (syncedRender != state.render || clampedPhysics != physics) {
                        _uiState.value = state.copy(
                            physics = clampedPhysics,
                            render = syncedRender,
                        )
                    }
                }
            }
        }
    }

    private fun startTickLoop() {
        tickJob = scope.launch {
            while (isActive) {
                val canRunNow = synchronized(stateLock) {
                    val env = environmentProvider.environmentFlow.value
                    overlayActiveFlow.value &&
                        !env.shouldSuspendLoop &&
                        _uiState.value.physics.visibilityMode == VisibilityMode.VISIBLE
                }
                if (!canRunNow) {
                    combine(
                        overlayActiveFlow,
                        environmentProvider.environmentFlow,
                        _uiState,
                    ) { active, env, state ->
                        active &&
                            !env.shouldSuspendLoop &&
                            state.physics.visibilityMode == VisibilityMode.VISIBLE
                    }.first { it }
                    synchronized(stateLock) {
                        lastTickTimeMs = clock.monotonicTimeMs()
                    }
                }

                delay(tickIntervalMs)
                val now = clock.monotonicTimeMs()
                stepTick(now)
            }
        }
    }

    private fun stepTick(nowMs: Long) {
        synchronized(stateLock) {
            val rawDelta = nowMs - lastTickTimeMs
            lastTickTimeMs = nowMs
            val deltaMs = rawDelta.coerceIn(0L, MAX_TICK_DELTA_MS)

            val env = environmentProvider.environmentFlow.value
            val active = overlayActiveFlow.value
            val state = _uiState.value
            val physics = state.physics
            if (!active ||
                env.shouldSuspendLoop ||
                physics.visibilityMode == VisibilityMode.HIDDEN_EDGE ||
                physics.isDragging
            ) {
                return
            }

            if (deltaMs <= 0L) return

            val strategy = strategyMap[physics.activeBehavior]
            val activeBounds = effectiveBounds(env)
            val tickedPhysics = strategy?.onTick(deltaMs, physics, activeBounds) ?: physics
            val nextElapsed = physics.elapsedInBehaviorMs + deltaMs

            if (physics.activeBehavior == BehaviorId.IDLE || physics.activeBehavior == BehaviorId.WALK) {
                awakeInactivityMs += deltaMs
            }

            val updatedPhysics = tickedPhysics.copy(elapsedInBehaviorMs = nextElapsed)
            val shouldComplete = when (strategy?.completion) {
                is CompletionPolicy.Timed -> nextElapsed >= updatedPhysics.targetDurationMs
                is CompletionPolicy.OnAnimationEnd -> nextElapsed >= updatedPhysics.targetDurationMs
                CompletionPolicy.UntilInterrupted, null -> false
            }

            val finalPhysics = if (shouldComplete) {
                transitionOnCompletion(updatedPhysics, strategy, env)
            } else {
                updatedPhysics
            }

            _uiState.value = state.copy(
                physics = finalPhysics,
                render = state.render.syncFrom(finalPhysics, env, active),
            )
        }
    }

    private fun handleTap(tapType: AvatarInteractionType) {
        synchronized(stateLock) {
            val env = environmentProvider.environmentFlow.value
            val active = overlayActiveFlow.value
            val state = _uiState.value
            val physics = state.physics
            if (!active ||
                env.shouldSuspendLoop ||
                physics.visibilityMode == VisibilityMode.HIDDEN_EDGE ||
                physics.isDragging
            ) {
                return
            }

            val activeStrategy = strategyMap[physics.activeBehavior]
            if (activeStrategy != null && tapType !in activeStrategy.interruptibleBy) {
                return
            }

            awakeInactivityMs = 0L

            val targetBehavior = when {
                physics.activeBehavior == BehaviorId.SLEEP -> BehaviorId.GET_UP
                tapType == AvatarInteractionType.DOUBLE_TAP -> BehaviorId.ROLL_OVER
                else -> BehaviorId.TAP_REACTION
            }

            val nextPhysics = createBehaviorPhysics(
                base = physics,
                behaviorId = targetBehavior,
                incrementInstance = true,
            )
            _uiState.value = state.copy(
                physics = nextPhysics,
                render = state.render.syncFrom(nextPhysics, env, active),
            )
        }
    }

    private fun handleAnimationFinished(actionId: BehaviorId, actionInstance: Long) {
        synchronized(stateLock) {
            val env = environmentProvider.environmentFlow.value
            val active = overlayActiveFlow.value
            val state = _uiState.value
            val physics = state.physics
            if (physics.visibilityMode == VisibilityMode.HIDDEN_EDGE || physics.isDragging) {
                return
            }
            if (physics.activeBehavior != actionId || physics.actionInstance != actionInstance) {
                return
            }
            val strategy = strategyMap[physics.activeBehavior] ?: return
            if (strategy.completion !is CompletionPolicy.OnAnimationEnd) {
                return
            }

            val nextPhysics = transitionOnCompletion(physics, strategy, env)
            _uiState.value = state.copy(
                physics = nextPhysics,
                render = state.render.syncFrom(nextPhysics, env, active),
            )
        }
    }

    private fun transitionOnCompletion(
        currentPhysics: AvatarPhysicsState,
        completedStrategy: DogBehaviorStrategy?,
        env: EnvironmentSnapshot,
    ): AvatarPhysicsState {
        if (completedStrategy?.id == BehaviorId.GET_UP) {
            awakeInactivityMs = 0L
        }

        val explicitNext = completedStrategy?.nextBehavior(env)
        val lieDownStrategy = strategyMap[BehaviorId.LIE_DOWN]
        val contextForWeights = effectiveContext(env)
        val restThresholdMs = effectiveInactivityRestThresholdMs(contextForWeights)
        val nextBehaviorId = when {
            explicitNext != null && strategyMap.containsKey(explicitNext) -> explicitNext
            awakeInactivityMs >= restThresholdMs &&
                lieDownStrategy != null &&
                lieDownStrategy.canExecute(contextForWeights) -> {
                awakeInactivityMs = 0L
                BehaviorId.LIE_DOWN
            }
            else -> selectWeightedBehavior(contextForWeights, currentPhysics.activeBehavior)
        }

        val nextFacing = if (nextBehaviorId == BehaviorId.WALK) {
            chooseWalkFacingDirection(currentPhysics)
        } else {
            currentPhysics.facingDirection
        }

        return createBehaviorPhysics(
            base = currentPhysics.copy(facingDirection = nextFacing),
            behaviorId = nextBehaviorId,
            incrementInstance = true,
        )
    }

    private fun chooseWalkFacingDirection(physics: AvatarPhysicsState): Direction = when {
        physics.normalizedX <= screenBounds.minX + WALK_EDGE_MARGIN -> Direction.RIGHT
        physics.normalizedX >= screenBounds.maxX - WALK_EDGE_MARGIN -> Direction.LEFT
        else -> if (random.nextBoolean()) Direction.RIGHT else Direction.LEFT
    }

    private fun effectiveContext(env: EnvironmentSnapshot): EnvironmentSnapshot =
        if (contextAwarenessEnabled) {
            env
        } else {
            EnvironmentSnapshot(
                isScreenOn = env.isScreenOn,
                isPowerSaveMode = env.isPowerSaveMode,
            )
        }

    private fun effectiveBounds(env: EnvironmentSnapshot): ScreenBounds {
        if (!contextAwarenessEnabled || !env.isKeyboardVisible) {
            return screenBounds
        }
        val imeSafeMaxY = if (env.imeHeightFraction > 0f) {
            (1f - env.imeHeightFraction - KEYBOARD_TOP_MARGIN).coerceIn(screenBounds.minY, screenBounds.maxY)
        } else {
            KEYBOARD_FALLBACK_MAX_Y.coerceIn(screenBounds.minY, screenBounds.maxY)
        }
        return if (imeSafeMaxY < screenBounds.maxY) {
            screenBounds.copy(maxY = imeSafeMaxY)
        } else {
            screenBounds
        }
    }

    private fun effectiveInactivityRestThresholdMs(context: EnvironmentSnapshot): Long {
        val timeMultiplier = when (context.timeOfDay) {
            TimeBand.MORNING, TimeBand.DAY -> 1.0
            TimeBand.EVENING -> 0.75
            TimeBand.NIGHT -> 0.5
        }
        val chargingMultiplier = if (context.isDeviceCharging) 0.8 else 1.0
        val minThreshold = inactivityRestThresholdMs.coerceAtMost(1_000L).coerceAtLeast(1L)
        return (inactivityRestThresholdMs * timeMultiplier * chargingMultiplier)
            .toLong()
            .coerceAtLeast(minThreshold)
    }

    private fun selectWeightedBehavior(
        context: EnvironmentSnapshot,
        currentBehavior: BehaviorId,
    ): BehaviorId {
        val weightedCandidates = strategyMap.values
            .filter { it.canExecute(context) }
            .map { strategy -> strategy to strategy.effectiveWeight(context) }
            .filter { (_, weight) -> weight > 0 }
        if (weightedCandidates.isEmpty()) {
            return BehaviorId.IDLE
        }
        val totalWeight = weightedCandidates.sumOf { (_, weight) -> weight }
        if (totalWeight <= 0) {
            return BehaviorId.IDLE
        }

        var roll = random.nextInt(totalWeight)
        for ((candidate, weight) in weightedCandidates) {
            if (roll < weight) {
                return candidate.id
            }
            roll -= weight
        }
        return weightedCandidates.lastOrNull()?.first?.id ?: currentBehavior
    }

    private fun handleDragStart() {
        synchronized(stateLock) {
            val env = environmentProvider.environmentFlow.value
            val active = overlayActiveFlow.value
            val state = _uiState.value
            val physics = state.physics
            if (!active ||
                !env.isScreenOn ||
                physics.visibilityMode == VisibilityMode.HIDDEN_EDGE ||
                physics.isDragging
            ) {
                return
            }
            val activeStrategy = strategyMap[physics.activeBehavior]
            if (activeStrategy != null && AvatarInteractionType.DRAG !in activeStrategy.interruptibleBy) {
                return
            }
            awakeInactivityMs = 0L
            val nextPhysics = createBehaviorPhysics(
                base = physics.copy(isDragging = true, velocityX = 0f),
                behaviorId = BehaviorId.DRAGGED,
                incrementInstance = true,
            )
            _uiState.value = state.copy(
                physics = nextPhysics,
                render = state.render.syncFrom(nextPhysics, env, active),
            )
        }
    }

    private fun handleDragMove(deltaX: Float, deltaY: Float) {
        synchronized(stateLock) {
            val state = _uiState.value
            val physics = state.physics
            if (!physics.isDragging) return

            val env = environmentProvider.environmentFlow.value
            val activeBounds = effectiveBounds(env)
            val nextX = (physics.normalizedX + deltaX).coerceIn(-0.35f, 1.35f)
            val nextY = activeBounds.clampY(physics.normalizedY + deltaY)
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
            _uiState.value = state.copy(
                physics = nextPhysics,
                render = state.render.syncFrom(nextPhysics, env, overlayActiveFlow.value),
            )
        }
    }

    private fun handleDragEnd(releasedX: Float, releasedY: Float) {
        synchronized(stateLock) {
            val state = _uiState.value
            val physics = state.physics
            if (!physics.isDragging) return

            val env = environmentProvider.environmentFlow.value
            val activeBounds = effectiveBounds(env)
            awakeInactivityMs = 0L
            val effectiveX = if (releasedX.isFinite()) releasedX else physics.normalizedX
            val effectiveY = if (releasedY.isFinite()) releasedY else physics.normalizedY
            val dismissEdge = activeBounds.detectDismissEdge(effectiveX)

            val nextPhysics = if (dismissEdge != null) {
                createBehaviorPhysics(
                    base = physics.copy(
                        normalizedX = hiddenXFor(dismissEdge),
                        normalizedY = activeBounds.clampY(effectiveY),
                        facingDirection = dismissEdge,
                        visibilityMode = VisibilityMode.HIDDEN_EDGE,
                        hiddenEdgeSide = dismissEdge,
                        isDragging = false,
                        velocityX = 0f,
                    ),
                    behaviorId = BehaviorId.EDGE_HIDE,
                    incrementInstance = true,
                )
            } else {
                createBehaviorPhysics(
                    base = physics.copy(
                        normalizedX = activeBounds.clampX(effectiveX),
                        normalizedY = activeBounds.clampY(effectiveY),
                        visibilityMode = VisibilityMode.VISIBLE,
                        hiddenEdgeSide = null,
                        isDragging = false,
                        velocityX = 0f,
                    ),
                    behaviorId = BehaviorId.IDLE,
                    incrementInstance = true,
                )
            }

            _uiState.value = state.copy(
                physics = nextPhysics,
                render = state.render.syncFrom(nextPhysics, env, overlayActiveFlow.value),
            )
        }
    }

    private fun handleHideAtEdge() {
        synchronized(stateLock) {
            val state = _uiState.value
            val physics = state.physics
            if (physics.visibilityMode == VisibilityMode.HIDDEN_EDGE) return

            val nearestEdge = if (physics.normalizedX <= 0.5f) Direction.LEFT else Direction.RIGHT
            val nextPhysics = createBehaviorPhysics(
                base = physics.copy(
                    normalizedX = hiddenXFor(nearestEdge),
                    facingDirection = nearestEdge,
                    visibilityMode = VisibilityMode.HIDDEN_EDGE,
                    hiddenEdgeSide = nearestEdge,
                    isDragging = false,
                    velocityX = 0f,
                ),
                behaviorId = BehaviorId.EDGE_HIDE,
                incrementInstance = true,
            )
            val env = environmentProvider.environmentFlow.value
            _uiState.value = state.copy(
                physics = nextPhysics,
                render = state.render.syncFrom(nextPhysics, env, overlayActiveFlow.value),
            )
        }
    }

    private fun handleRecall() {
        synchronized(stateLock) {
            val state = _uiState.value
            val physics = state.physics
            val edge = physics.hiddenEdgeSide
            val restoredX = when (edge) {
                Direction.LEFT -> (screenBounds.minX + RECALL_EDGE_OFFSET).coerceAtMost(screenBounds.maxX)
                Direction.RIGHT -> (screenBounds.maxX - RECALL_EDGE_OFFSET).coerceAtLeast(screenBounds.minX)
                null -> screenBounds.clampX(physics.normalizedX)
            }
            val restoredFacing = edge?.opposite() ?: physics.facingDirection
            awakeInactivityMs = 0L
            lastTickTimeMs = clock.monotonicTimeMs()

            val env = environmentProvider.environmentFlow.value
            val activeBounds = effectiveBounds(env)
            val nextPhysics = createBehaviorPhysics(
                base = physics.copy(
                    normalizedX = restoredX,
                    normalizedY = activeBounds.clampY(physics.normalizedY),
                    facingDirection = restoredFacing,
                    visibilityMode = VisibilityMode.VISIBLE,
                    hiddenEdgeSide = null,
                    isDragging = false,
                    velocityX = 0f,
                ),
                behaviorId = BehaviorId.IDLE,
                incrementInstance = true,
            )
            _uiState.value = state.copy(
                physics = nextPhysics,
                render = state.render.syncFrom(nextPhysics, env, overlayActiveFlow.value),
            )
        }
    }

    private fun createBehaviorPhysics(
        base: AvatarPhysicsState,
        behaviorId: BehaviorId,
        incrementInstance: Boolean,
    ): AvatarPhysicsState {
        val strategy = strategyMap[behaviorId]
        val targetDurationMs = when (val policy = strategy?.completion) {
            is CompletionPolicy.Timed -> sampleDuration(policy.durationRangeMs)
            is CompletionPolicy.OnAnimationEnd -> policy.safetyTimeoutMs
            CompletionPolicy.UntilInterrupted, null -> 0L
        }
        val nextInstance = if (incrementInstance) base.actionInstance + 1L else base.actionInstance
        return base.copy(
            activeBehavior = behaviorId,
            actionInstance = nextInstance,
            elapsedInBehaviorMs = 0L,
            targetDurationMs = targetDurationMs,
            velocityX = if (behaviorId == BehaviorId.WALK) base.velocityX else 0f,
        )
    }

    private fun sampleDuration(range: LongRange): Long {
        if (range.first >= range.last) return range.first.coerceAtLeast(0L)
        return random.nextLong(range.first, range.last + 1L).coerceAtLeast(0L)
    }

    private fun AvatarRenderState.syncFrom(
        physics: AvatarPhysicsState,
        env: EnvironmentSnapshot,
        isOverlayActive: Boolean,
    ): AvatarRenderState = copy(
        actionId = physics.activeBehavior,
        actionInstance = physics.actionInstance,
        facingDirection = physics.facingDirection,
        widthFraction = physics.widthFraction,
        visibilityMode = physics.visibilityMode,
        isAnimating = isOverlayActive &&
            physics.visibilityMode == VisibilityMode.VISIBLE &&
            !env.shouldSuspendLoop,
        isDragging = physics.isDragging,
    )

    private fun hiddenXFor(edge: Direction): Float = when (edge) {
        Direction.LEFT -> -0.25f
        Direction.RIGHT -> 1.25f
    }

    companion object {
        const val DEFAULT_TICK_INTERVAL_MS = 33L
        const val DEFAULT_INACTIVITY_REST_THRESHOLD_MS = 45_000L
        private const val MAX_TICK_DELTA_MS = 250L
        private const val FACING_DEADZONE = 0.001f
        private const val RECALL_EDGE_OFFSET = 0.04f
        private const val WALK_EDGE_MARGIN = 0.02f
        private const val KEYBOARD_TOP_MARGIN = 0.03f
        private const val KEYBOARD_FALLBACK_MAX_Y = 0.55f
    }
}
