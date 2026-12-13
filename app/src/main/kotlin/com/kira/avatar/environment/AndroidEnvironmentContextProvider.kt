package com.kira.avatar.environment

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.kira.avatar.domain.environment.EnvironmentContextProvider
import com.kira.avatar.domain.environment.EnvironmentSnapshot
import com.kira.avatar.domain.environment.ImeVisibilityObserver
import com.kira.avatar.domain.environment.TimeBand
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Calendar
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Android [EnvironmentContextProvider] tracking screen-on state, power-save mode,
 * charging status, and time-of-day band via system services and broadcast receivers.
 */
@Singleton
class AndroidEnvironmentContextProvider @Inject constructor(
    @ApplicationContext private val context: Context,
) : EnvironmentContextProvider, ImeVisibilityObserver {

    private val powerManager: PowerManager? = context.getSystemService(PowerManager::class.java)

    private val _environmentFlow = MutableStateFlow(readCurrentSnapshot())
    override val environmentFlow: StateFlow<EnvironmentSnapshot> = _environmentFlow.asStateFlow()

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            val current = _environmentFlow.value
            val updated = when (action) {
                Intent.ACTION_SCREEN_ON -> current.copy(
                    isScreenOn = true,
                    timeOfDay = currentTimeBand(),
                )
                Intent.ACTION_SCREEN_OFF -> current.copy(isScreenOn = false)
                PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> current.copy(
                    isPowerSaveMode = powerManager?.isPowerSaveMode == true,
                )
                Intent.ACTION_POWER_CONNECTED -> current.copy(isDeviceCharging = true)
                Intent.ACTION_POWER_DISCONNECTED -> current.copy(isDeviceCharging = false)
                Intent.ACTION_TIME_TICK,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED,
                -> current.copy(timeOfDay = currentTimeBand())
                else -> current
            }
            if (updated != current) {
                _environmentFlow.value = updated
            }
        }
    }

    init {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    override fun onImeVisibilityChanged(isVisible: Boolean, heightFraction: Float) {
        val current = _environmentFlow.value
        val clampedHeight = if (isVisible) heightFraction.coerceIn(0f, 0.85f) else 0f
        val updated = current.copy(
            isKeyboardVisible = isVisible,
            imeHeightFraction = clampedHeight,
        )
        if (updated != current) {
            _environmentFlow.value = updated
        }
    }

    private fun readCurrentSnapshot(): EnvironmentSnapshot {
        val isScreenOn = powerManager?.isInteractive ?: true
        val isPowerSave = powerManager?.isPowerSaveMode ?: false
        val batteryIntent = context.registerReceiver(
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
        )
        val plugged = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val isCharging = plugged != 0
        return EnvironmentSnapshot(
            isScreenOn = isScreenOn,
            isDeviceCharging = isCharging,
            isPowerSaveMode = isPowerSave,
            timeOfDay = currentTimeBand(),
        )
    }

    private fun currentTimeBand(): TimeBand {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return when (hour) {
            in 6..11 -> TimeBand.MORNING
            in 12..17 -> TimeBand.DAY
            in 18..21 -> TimeBand.EVENING
            else -> TimeBand.NIGHT
        }
    }
}
