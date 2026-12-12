package com.kira.avatar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kira.avatar.core.model.AvatarRenderState
import com.kira.avatar.data.AvatarPreferencesRepository
import com.kira.avatar.domain.behavior.AvatarBehaviorEngine
import com.kira.avatar.overlay.OverlayServiceController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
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
)

@HiltViewModel
class MainViewModel @Inject constructor(
    private val overlayController: OverlayServiceController,
    private val behaviorEngine: AvatarBehaviorEngine,
    private val preferencesRepository: AvatarPreferencesRepository,
) : ViewModel() {

    private val overlayPermissionGranted = MutableStateFlow(false)
    private val notificationPermissionGranted = MutableStateFlow(true)

    val uiState: StateFlow<MainUiState> = combine(
        overlayPermissionGranted,
        notificationPermissionGranted,
        overlayController.isRunning,
        overlayController.isHiddenAtEdge,
        preferencesRepository.preferences,
    ) { hasOverlay, hasNotification, isRunning, isHidden, prefs ->
        behaviorEngine.updateWidthFraction(prefs.widthFraction)
        MainUiState(
            hasOverlayPermission = hasOverlay,
            hasNotificationPermission = hasNotification,
            isOverlayRunning = isRunning,
            isHiddenAtEdge = isHidden,
            widthFraction = prefs.widthFraction,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = MainUiState(),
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
        viewModelScope.launch {
            preferencesRepository.setOverlayEnabled(true)
        }
        overlayController.startOverlay()
    }

    fun stopOverlay() {
        viewModelScope.launch {
            preferencesRepository.setOverlayEnabled(false)
        }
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
        viewModelScope.launch {
            preferencesRepository.setWidthFraction(widthFraction)
        }
    }
}
