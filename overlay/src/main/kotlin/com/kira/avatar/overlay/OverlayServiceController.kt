package com.kira.avatar.overlay

import kotlinx.coroutines.flow.StateFlow

/**
 * High-level lifecycle and visibility controller for the system overlay service.
 *
 * Implemented in Milestone 1 by the `ForegroundService` and `OverlayWindowController`.
 */
interface OverlayServiceController {
    val isRunning: StateFlow<Boolean>
    val isHiddenAtEdge: StateFlow<Boolean>

    fun startOverlay()
    fun stopOverlay()
    fun recallAvatar()
    fun hideAvatar()
}
