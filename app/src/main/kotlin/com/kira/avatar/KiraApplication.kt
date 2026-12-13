package com.kira.avatar

import android.app.Application
import com.kira.avatar.data.AvatarPreferencesRepository
import com.kira.avatar.di.ApplicationScope
import com.kira.avatar.domain.behavior.AvatarBehaviorEngine
import com.kira.avatar.overlay.OverlayServiceController
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Application entry point initializing Hilt dependency injection graph and restoring
 * persisted avatar preferences across both UI launches and background service restarts.
 */
@HiltAndroidApp
class KiraApplication : Application() {

    @Inject
    @ApplicationScope
    lateinit var applicationScope: CoroutineScope

    @Inject
    lateinit var preferencesRepository: AvatarPreferencesRepository

    @Inject
    lateinit var behaviorEngine: AvatarBehaviorEngine

    @Inject
    lateinit var overlayServiceController: OverlayServiceController

    override fun onCreate() {
        super.onCreate()
        applicationScope.launch {
            val initialPrefs = preferencesRepository.preferences.first()
            behaviorEngine.updateWidthFraction(initialPrefs.widthFraction)
            behaviorEngine.updateWalkSpeedMultiplier(initialPrefs.walkSpeedMultiplier)
            behaviorEngine.setContextAwarenessEnabled(initialPrefs.contextAwarenessEnabled)
        }
        applicationScope.launch {
            overlayServiceController.isRunning
                .dropWhile { !it }
                .collect { isRunning ->
                    preferencesRepository.setOverlayEnabled(isRunning)
                }
        }
    }
}
