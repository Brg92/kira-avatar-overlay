package com.kira.avatar.overlay.window

import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Build
import android.util.DisplayMetrics
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.kira.avatar.core.common.DispatcherProvider
import com.kira.avatar.core.common.NormalizedMath
import com.kira.avatar.core.model.AvatarInteraction
import com.kira.avatar.core.model.AvatarPhysicsState
import com.kira.avatar.core.model.ScreenBounds
import com.kira.avatar.core.model.VisibilityMode
import com.kira.avatar.domain.behavior.AvatarBehaviorEngine
import com.kira.avatar.domain.environment.ImeVisibilityObserver
import com.kira.avatar.overlay.service.OverlayLifecycleOwner
import com.kira.avatar.rendering.api.AvatarRenderer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages the `WindowManager` overlay window hosting a `ComposeView` and bridges
 * normalized domain state to screen-space coordinates with touch pass-through.
 */
@Singleton
class OverlayWindowController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val avatarRenderer: AvatarRenderer,
    private val behaviorEngine: AvatarBehaviorEngine,
    private val imeVisibilityObserver: ImeVisibilityObserver,
    private val dispatcherProvider: DispatcherProvider,
) {

    private val overlayContext: Context by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val displayManager = context.getSystemService(DisplayManager::class.java)
            val defaultDisplay = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
            if (defaultDisplay != null) {
                context.createDisplayContext(defaultDisplay)
                    .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
            } else {
                context
            }
        } else {
            context
        }
    }

    private val windowManager: WindowManager by lazy {
        overlayContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    }

    private var rootView: RawTouchTrackingLayout? = null
    private var lifecycleOwner: OverlayLifecycleOwner? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var observationScope: CoroutineScope? = null
    private var stateJob: Job? = null

    private var displayWidthPx: Int by mutableIntStateOf(0)
    private var displayHeightPx: Int by mutableIntStateOf(0)
    private var measuredSize: IntSize = IntSize.Zero

    private val configurationCallbacks = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) {
            refreshDisplayMetrics()
            applyWindowLayout(behaviorEngine.uiState.value.physics)
        }

        override fun onLowMemory() = Unit
    }

    fun attach() {
        if (rootView != null) return

        behaviorEngine.setOverlayActive(true)
        refreshDisplayMetrics()
        overlayContext.registerComponentCallbacks(configurationCallbacks)

        val owner = OverlayLifecycleOwner().also {
            it.onCreate()
            it.onStart()
            it.onResume()
        }
        lifecycleOwner = owner

        val initialPhysics = behaviorEngine.uiState.value.physics
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = NormalizedMath.toPixels(initialPhysics.normalizedX, displayWidthPx)
            y = NormalizedMath.toPixels(initialPhysics.normalizedY, displayHeightPx)
        }
        layoutParams = params

        val container = RawTouchTrackingLayout(overlayContext).apply {
            visibility = if (initialPhysics.visibilityMode == VisibilityMode.HIDDEN_EDGE) {
                View.GONE
            } else {
                View.VISIBLE
            }
            owner.attachTo(this)
            ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
                val imeVisible = insets.isVisible(WindowInsetsCompat.Type.ime())
                val imeBottomPx = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
                val heightFraction = if (imeVisible && displayHeightPx > 0) {
                    (imeBottomPx.toFloat() / displayHeightPx.toFloat()).coerceIn(0f, 0.85f)
                } else {
                    0f
                }
                imeVisibilityObserver.onImeVisibilityChanged(
                    isVisible = imeVisible,
                    heightFraction = heightFraction,
                )
                insets
            }
        }
        val composeContent = ComposeView(overlayContext).apply {
            setContent {
                val renderStateFlow = remember(behaviorEngine) {
                    behaviorEngine.uiState.map { it.render }.distinctUntilChanged()
                }
                val renderState by renderStateFlow.collectAsState(
                    initial = behaviorEngine.uiState.value.render,
                )
                val latestWidthPx by rememberUpdatedState(displayWidthPx)
                val latestHeightPx by rememberUpdatedState(displayHeightPx)

                val avatarWidthDp = with(LocalDensity.current) {
                    (latestWidthPx * renderState.widthFraction).coerceAtLeast(1f).toDp()
                }

                Box(
                    modifier = Modifier
                        .width(avatarWidthDp)
                        .onSizeChanged { size ->
                            if (size != measuredSize) {
                                measuredSize = size
                                applyWindowLayout(behaviorEngine.uiState.value.physics)
                            }
                        }
                        .pointerInput(Unit) {
                            // Deltas come from raw screen coordinates recorded by the root
                            // container: they do not depend on where the (moving) window is.
                            var lastScreenX = 0f
                            var lastScreenY = 0f
                            detectDragGestures(
                                onDragStart = {
                                    lastScreenX = container.lastRawX
                                    lastScreenY = container.lastRawY
                                    behaviorEngine.onInteraction(AvatarInteraction.DragStart)
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    val currentScreenX = container.lastRawX
                                    val currentScreenY = container.lastRawY
                                    val deltaXPx = currentScreenX - lastScreenX
                                    val deltaYPx = currentScreenY - lastScreenY
                                    lastScreenX = currentScreenX
                                    lastScreenY = currentScreenY

                                    behaviorEngine.onInteraction(
                                        AvatarInteraction.DragMove(
                                            deltaXNormalized = NormalizedMath.toNormalized(
                                                deltaXPx,
                                                latestWidthPx,
                                            ),
                                            deltaYNormalized = NormalizedMath.toNormalized(
                                                deltaYPx,
                                                latestHeightPx,
                                            ),
                                        ),
                                    )
                                },
                                onDragEnd = {
                                    val current = behaviorEngine.uiState.value.physics
                                    behaviorEngine.onInteraction(
                                        AvatarInteraction.DragEnd(
                                            releasedXNormalized = current.normalizedX,
                                            releasedYNormalized = current.normalizedY,
                                        ),
                                    )
                                },
                                onDragCancel = {
                                    val current = behaviorEngine.uiState.value.physics
                                    behaviorEngine.onInteraction(
                                        AvatarInteraction.DragEnd(
                                            releasedXNormalized = current.normalizedX,
                                            releasedYNormalized = current.normalizedY,
                                        ),
                                    )
                                },
                            )
                        },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    avatarRenderer.Render(
                        renderState = renderState,
                        onInteraction = behaviorEngine::onInteraction,
                        onRenderEvent = behaviorEngine::onRenderEvent,
                        modifier = Modifier,
                    )
                }
            }
        }
        container.addView(
            composeContent,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        rootView = container
        windowManager.addView(container, params)

        val scope = CoroutineScope(SupervisorJob() + dispatcherProvider.main)
        observationScope = scope
        var lastWidthFraction = behaviorEngine.uiState.value.render.widthFraction
        stateJob = scope.launch {
            behaviorEngine.uiState.collectLatest { uiState ->
                val widthFraction = uiState.render.widthFraction
                if (widthFraction != lastWidthFraction) {
                    lastWidthFraction = widthFraction
                    syncScreenBounds(widthFraction)
                }
                applyWindowLayout(uiState.physics)
            }
        }
    }

    fun detach() {
        behaviorEngine.setOverlayActive(false)
        stateJob?.cancel()
        stateJob = null
        observationScope?.cancel()
        observationScope = null

        val view = rootView
        if (view != null) {
            ViewCompat.setOnApplyWindowInsetsListener(view, null)
            runCatching { windowManager.removeViewImmediate(view) }
            rootView = null
        }
        imeVisibilityObserver.onImeVisibilityChanged(isVisible = false, heightFraction = 0f)

        lifecycleOwner?.apply {
            onPause()
            onStop()
            onDestroy()
        }
        lifecycleOwner = null
        layoutParams = null
        measuredSize = IntSize.Zero

        runCatching { overlayContext.unregisterComponentCallbacks(configurationCallbacks) }
    }

    private fun refreshDisplayMetrics() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            displayWidthPx = bounds.width()
            displayHeightPx = bounds.height()
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
            displayWidthPx = metrics.widthPixels
            displayHeightPx = metrics.heightPixels
        }

        syncScreenBounds(behaviorEngine.uiState.value.render.widthFraction)
    }

    private fun syncScreenBounds(widthFraction: Float) {
        val horizontalMargin =
            (widthFraction / 2f).coerceIn(MIN_HORIZONTAL_BOUND, MAX_HORIZONTAL_BOUND)
        behaviorEngine.updateScreenBounds(
            ScreenBounds(
                minX = horizontalMargin,
                maxX = 1f - horizontalMargin,
                minY = MIN_VERTICAL_BOUND,
                maxY = MAX_VERTICAL_BOUND,
                edgeDismissThreshold = EDGE_DISMISS_THRESHOLD,
            ),
        )
    }

    private fun applyWindowLayout(physics: AvatarPhysicsState) {
        val view = rootView ?: return
        val params = layoutParams ?: return
        if (displayWidthPx <= 0 || displayHeightPx <= 0) return

        val isHidden = physics.visibilityMode == VisibilityMode.HIDDEN_EDGE
        val desiredVisibility = if (isHidden) View.GONE else View.VISIBLE
        if (view.visibility != desiredVisibility) {
            view.visibility = desiredVisibility
        }
        if (isHidden) return

        val anchorX = NormalizedMath.toPixels(physics.normalizedX, displayWidthPx)
        val anchorY = NormalizedMath.toPixels(physics.normalizedY, displayHeightPx)
        val widthOffset = if (measuredSize.width > 0) measuredSize.width / 2 else 0
        val heightOffset = if (measuredSize.height > 0) measuredSize.height else 0

        val targetX = anchorX - widthOffset
        val targetY = anchorY - heightOffset

        if (params.x != targetX || params.y != targetY) {
            params.x = targetX
            params.y = targetY
            if (view.isAttachedToWindow) {
                windowManager.updateViewLayout(view, params)
            }
        }
    }

    private companion object {
        const val EDGE_DISMISS_THRESHOLD = 0.06f
        const val MIN_HORIZONTAL_BOUND = 0.08f
        const val MAX_HORIZONTAL_BOUND = 0.25f
        const val MIN_VERTICAL_BOUND = 0.15f
        const val MAX_VERTICAL_BOUND = 0.95f
    }
}
