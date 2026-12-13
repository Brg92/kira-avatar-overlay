package com.kira.avatar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kira.avatar.core.model.AvatarPreferences
import com.kira.avatar.core.model.AvatarRenderState
import com.kira.avatar.data.AvatarPreferencesRepository
import com.kira.avatar.domain.behavior.AvatarBehaviorEngine
import com.kira.avatar.overlay.OverlayServiceController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * UI state for the main Kira configuration and onboarding screen.
 */
data class MainUiState(
    val hasOverlayPermission: Boolean = false,
    val hasNotificationPermission: Boolean = true,
    val isOverlayRunning: Boolean = false,
    val isHiddenAtEdge: Boolean = false,
    val widthFraction: Float = AvatarRenderState.DEFAULT_WIDTH_FRACTION,
    val walkSpeedMultiplier: Float = AvatarPreferences.DEFAULT_WALK_SPEED_MULTIPLIER,
    val contextAwarenessEnabled: Boolean = true,
)

@HiltViewModel
class MainViewModel @Inject constructor(
    private val overlayController: OverlayServiceController,
    private val behaviorEngine: AvatarBehaviorEngine,
    private val preferencesRepository: AvatarPreferencesRepository,
) : ViewModel() {

    private val overlayPermissionGranted = MutableStateFlow(false)
    private val notificationPermissionGranted = MutableStateFlow(true)
    private val pendingWidthPersistence = MutableSharedFlow<Float>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    private val pendingWalkSpeedPersistence = MutableSharedFlow<Float>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    init {
        @OptIn(FlowPreview::class)
        viewModelScope.launch {
            pendingWidthPersistence
                .debounce(SLIDER_PERSIST_DEBOUNCE_MS)
                .collectLatest { fraction ->
                    preferencesRepository.setWidthFraction(fraction)
                }
        }
        @OptIn(FlowPreview::class)
        viewModelScope.launch {
            pendingWalkSpeedPersistence
                .debounce(SLIDER_PERSIST_DEBOUNCE_MS)
                .collectLatest { multiplier ->
                    preferencesRepository.setWalkSpeedMultiplier(multiplier)
                }
        }
    }

    val uiState: StateFlow<MainUiState> = combine(
        combine(
            overlayPermissionGranted,
            notificationPermissionGranted,
            overlayController.isRunning,
            overlayController.isHiddenAtEdge,
        ) { hasOverlay, hasNotification, isRunning, isHidden ->
            listOf(hasOverlay, hasNotification, isRunning, isHidden)
        },
        behaviorEngine.uiState
            .map { it.render.widthFraction to it.physics.walkSpeedMultiplier }
            .distinctUntilChanged(),
        preferencesRepository.preferences.distinctUntilChanged(),
    ) { flags, (widthFraction, walkSpeedMultiplier), prefs ->
        MainUiState(
            hasOverlayPermission = flags[0],
            hasNotificationPermission = flags[1],
            isOverlayRunning = flags[2],
            isHiddenAtEdge = flags[3],
            widthFraction = widthFraction,
            walkSpeedMultiplier = walkSpeedMultiplier,
            contextAwarenessEnabled = prefs.contextAwarenessEnabled,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = MainUiState(
            widthFraction = behaviorEngine.uiState.value.render.widthFraction,
            walkSpeedMultiplier = behaviorEngine.uiState.value.physics.walkSpeedMultiplier,
        ),
    )

    fun refreshPermissions(
        canDrawOverlays: Boolean,
        canPostNotifications: Boolean,
    ) {
        overlayPermissionGranted.value = canDrawOverlays
        notificationPermissionGranted.value = canPostNotifications
    }

    fun startOverlay() {
        if (!overlayPermissionGranted.value) return
        overlayController.startOverlay()
    }

    fun stopOverlay() {
        overlayController.stopOverlay()
    }

    fun recallAvatar() {
        overlayController.recallAvatar()
    }

    fun hideAvatar() {
        overlayController.hideAvatar()
    }

    fun updateWidthFraction(widthFraction: Float) {
        behaviorEngine.updateWidthFraction(widthFraction)
        pendingWidthPersistence.tryEmit(behaviorEngine.uiState.value.render.widthFraction)
    }

    fun commitWidthFraction() {
        val current = behaviorEngine.uiState.value.render.widthFraction
        viewModelScope.launch {
            preferencesRepository.setWidthFraction(current)
        }
    }

    fun updateWalkSpeedMultiplier(multiplier: Float) {
        behaviorEngine.updateWalkSpeedMultiplier(multiplier)
        pendingWalkSpeedPersistence.tryEmit(behaviorEngine.uiState.value.physics.walkSpeedMultiplier)
    }

    fun commitWalkSpeedMultiplier() {
        val current = behaviorEngine.uiState.value.physics.walkSpeedMultiplier
        viewModelScope.launch {
            preferencesRepository.setWalkSpeedMultiplier(current)
        }
    }

    fun setContextAwarenessEnabled(enabled: Boolean) {
        behaviorEngine.setContextAwarenessEnabled(enabled)
        viewModelScope.launch {
            preferencesRepository.setContextAwarenessEnabled(enabled)
        }
    }

    private companion object {
        const val SLIDER_PERSIST_DEBOUNCE_MS = 250L
    }
}
