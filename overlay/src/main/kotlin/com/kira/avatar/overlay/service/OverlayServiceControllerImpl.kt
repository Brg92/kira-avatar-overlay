package com.kira.avatar.overlay.service

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.kira.avatar.core.common.DispatcherProvider
import com.kira.avatar.core.model.AvatarInteraction
import com.kira.avatar.core.model.VisibilityMode
import com.kira.avatar.domain.behavior.AvatarBehaviorEngine
import com.kira.avatar.overlay.OverlayServiceController
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Production [OverlayServiceController] coordinating [KiraOverlayService] lifecycle
 * and edge-visibility interactions.
 */
@Singleton
class OverlayServiceControllerImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val behaviorEngine: AvatarBehaviorEngine,
    dispatcherProvider: DispatcherProvider,
) : OverlayServiceController {

    private val scope = CoroutineScope(SupervisorJob() + dispatcherProvider.default)

    private val _isRunning = MutableStateFlow(false)
    override val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    override val isHiddenAtEdge: StateFlow<Boolean> = behaviorEngine.uiState
        .map { it.render.visibilityMode == VisibilityMode.HIDDEN_EDGE }
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = false,
        )

    override fun startOverlay() {
        if (!Settings.canDrawOverlays(context)) return
        if (!_isRunning.value &&
            behaviorEngine.uiState.value.render.visibilityMode == VisibilityMode.HIDDEN_EDGE
        ) {
            behaviorEngine.onInteraction(AvatarInteraction.Recall)
        }
        val intent = Intent(context, KiraOverlayService::class.java)
        ContextCompat.startForegroundService(context, intent)
    }

    override fun stopOverlay() {
        val intent = Intent(context, KiraOverlayService::class.java)
        context.stopService(intent)
    }

    override fun recallAvatar() {
        behaviorEngine.onInteraction(AvatarInteraction.Recall)
    }

    override fun hideAvatar() {
        behaviorEngine.onInteraction(AvatarInteraction.HideAtEdge)
    }

    internal fun setRunning(running: Boolean) {
        _isRunning.value = running
    }
}
