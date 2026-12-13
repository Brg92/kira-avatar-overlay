package com.kira.avatar.domain.environment

import kotlinx.coroutines.flow.StateFlow

/**
 * Coarse time-of-day band for contextual behavior weighting.
 */
enum class TimeBand {
    MORNING,
    DAY,
    EVENING,
    NIGHT,
}

/**
 * High-level category of the foreground app (prepared for Phase 2 context-awareness).
 */
enum class AppCategory {
    UNKNOWN,
    LAUNCHER,
    MESSAGING,
    SOCIAL,
    MEDIA,
    PRODUCTIVITY,
    GAME,
}

/**
 * Immutable snapshot of device and environment signals observed by the behavioral engine.
 *
 * Phase 1 populates screen-on, charging, power-save, and time-of-day signals.
 * Phase 2 extends this model with foreground app category, soft keyboard (IME) visibility,
 * and active notification count without breaking existing consumers.
 */
data class EnvironmentSnapshot(
    val isScreenOn: Boolean = true,
    val isDeviceCharging: Boolean = false,
    val isPowerSaveMode: Boolean = false,
    val timeOfDay: TimeBand = TimeBand.DAY,
    val foregroundAppCategory: AppCategory = AppCategory.UNKNOWN,
    val isKeyboardVisible: Boolean = false,
    val imeHeightFraction: Float = 0f,
    val activeNotificationsCount: Int = 0,
) {
    /**
     * Returns `true` when animation and behavior loops should be suspended to conserve battery.
     */
    val shouldSuspendLoop: Boolean
        get() = !isScreenOn || isPowerSaveMode
}

/**
 * Reactive source of [EnvironmentSnapshot] updates.
 */
interface EnvironmentContextProvider {
    val environmentFlow: StateFlow<EnvironmentSnapshot>
}

/**
 * Optional sink allowing platform layers (such as the overlay window) to report
 * soft-keyboard (IME) visibility and normalized height into the environment snapshot.
 */
interface ImeVisibilityObserver {
    fun onImeVisibilityChanged(isVisible: Boolean, heightFraction: Float = 0f)
}
