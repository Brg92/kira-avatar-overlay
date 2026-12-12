package com.kira.avatar.overlay.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.kira.avatar.core.common.DispatcherProvider
import com.kira.avatar.core.model.AvatarInteraction
import com.kira.avatar.core.model.VisibilityMode
import com.kira.avatar.domain.behavior.AvatarBehaviorEngine
import com.kira.avatar.overlay.R
import com.kira.avatar.overlay.window.OverlayWindowController
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Persistent foreground service (`specialUse`) hosting Kira's system overlay window.
 *
 * Uses `START_STICKY` for OS recovery and exposes quick notification actions to toggle
 * edge visibility or stop the overlay cleanly.
 */
@AndroidEntryPoint
class KiraOverlayService : Service() {

    @Inject
    lateinit var windowController: OverlayWindowController

    @Inject
    lateinit var behaviorEngine: AvatarBehaviorEngine

    @Inject
    lateinit var serviceController: OverlayServiceControllerImpl

    @Inject
    lateinit var dispatcherProvider: DispatcherProvider

    private var serviceScope: CoroutineScope? = null
    private var notificationSyncJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
        val initialHidden = behaviorEngine.uiState.value.render.visibilityMode == VisibilityMode.HIDDEN_EDGE
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(isHiddenAtEdge = initialHidden),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                0
            },
        )

        if (!Settings.canDrawOverlays(this)) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        serviceController.setRunning(true)
        windowController.attach()

        val scope = CoroutineScope(SupervisorJob() + dispatcherProvider.main)
        serviceScope = scope
        notificationSyncJob = scope.launch {
            behaviorEngine.uiState
                .map { it.render.visibilityMode == VisibilityMode.HIDDEN_EDGE }
                .distinctUntilChanged()
                .drop(1)
                .collect { isHidden ->
                    val manager = getSystemService(NotificationManager::class.java)
                    manager?.notify(NOTIFICATION_ID, buildNotification(isHiddenAtEdge = isHidden))
                }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        when (intent?.action) {
            ACTION_RECALL -> behaviorEngine.onInteraction(AvatarInteraction.Recall)
            ACTION_HIDE -> behaviorEngine.onInteraction(AvatarInteraction.HideAtEdge)
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        notificationSyncJob?.cancel()
        notificationSyncJob = null
        serviceScope?.cancel()
        serviceScope = null

        windowController.detach()
        serviceController.setRunning(false)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.kira_overlay_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.kira_overlay_channel_description)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(isHiddenAtEdge: Boolean): Notification {
        val toggleAction = if (isHiddenAtEdge) ACTION_RECALL else ACTION_HIDE
        val toggleTitle = getString(
            if (isHiddenAtEdge) R.string.kira_action_recall else R.string.kira_action_hide,
        )
        val toggleIntent = PendingIntent.getService(
            this,
            REQUEST_CODE_TOGGLE,
            Intent(this, KiraOverlayService::class.java).setAction(toggleAction),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopIntent = PendingIntent.getService(
            this,
            REQUEST_CODE_STOP,
            Intent(this, KiraOverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)?.let { intent ->
            PendingIntent.getActivity(
                this,
                REQUEST_CODE_OPEN_APP,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        val title = getString(
            if (isHiddenAtEdge) {
                R.string.kira_notification_title_hidden
            } else {
                R.string.kira_notification_title_visible
            },
        )
        val text = getString(
            if (isHiddenAtEdge) {
                R.string.kira_notification_text_hidden
            } else {
                R.string.kira_notification_text_visible
            },
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .apply {
                if (launchIntent != null) {
                    setContentIntent(launchIntent)
                }
            }
            .addAction(0, toggleTitle, toggleIntent)
            .addAction(0, getString(R.string.kira_action_stop), stopIntent)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "kira_overlay_channel"
        private const val NOTIFICATION_ID = 1001
        private const val REQUEST_CODE_TOGGLE = 101
        private const val REQUEST_CODE_STOP = 102
        private const val REQUEST_CODE_OPEN_APP = 103

        const val ACTION_RECALL = "com.kira.avatar.overlay.action.RECALL"
        const val ACTION_HIDE = "com.kira.avatar.overlay.action.HIDE"
        const val ACTION_STOP = "com.kira.avatar.overlay.action.STOP"
    }
}
