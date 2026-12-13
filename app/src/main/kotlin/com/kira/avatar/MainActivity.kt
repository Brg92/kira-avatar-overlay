package com.kira.avatar

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kira.avatar.core.model.AvatarPreferences
import com.kira.avatar.core.model.AvatarRenderState
import dagger.hilt.android.AndroidEntryPoint
import kotlin.math.roundToInt

/**
 * Main configuration and permission onboarding activity for the Kira avatar overlay.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        refreshPermissionState()

        setContent {
            MaterialTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                val notificationPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission(),
                ) {
                    refreshPermissionState()
                }

                KiraControlScreen(
                    uiState = uiState,
                    onRequestOverlayPermission = ::openOverlayPermissionSettings,
                    onRequestNotificationPermission = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationPermissionLauncher.launch(
                                Manifest.permission.POST_NOTIFICATIONS,
                            )
                        }
                    },
                    onStartOverlay = viewModel::startOverlay,
                    onStopOverlay = viewModel::stopOverlay,
                    onRecallAvatar = viewModel::recallAvatar,
                    onHideAvatar = viewModel::hideAvatar,
                    onWidthFractionChange = viewModel::updateWidthFraction,
                    onWidthFractionChangeFinished = viewModel::commitWidthFraction,
                    onWalkSpeedChange = viewModel::updateWalkSpeedMultiplier,
                    onWalkSpeedChangeFinished = viewModel::commitWalkSpeedMultiplier,
                    onContextAwarenessChange = viewModel::setContextAwarenessEnabled,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionState()
    }

    private fun refreshPermissionState() {
        val canDrawOverlays = Settings.canDrawOverlays(this)
        val canPostNotifications = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        viewModel.refreshPermissions(
            canDrawOverlays = canDrawOverlays,
            canPostNotifications = canPostNotifications,
        )
    }

    private fun openOverlayPermissionSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName"),
        )
        startActivity(intent)
    }
}

@Composable
private fun KiraControlScreen(
    uiState: MainUiState,
    onRequestOverlayPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onStartOverlay: () -> Unit,
    onStopOverlay: () -> Unit,
    onRecallAvatar: () -> Unit,
    onHideAvatar: () -> Unit,
    onWidthFractionChange: (Float) -> Unit,
    onWidthFractionChangeFinished: () -> Unit,
    onWalkSpeedChange: (Float) -> Unit,
    onWalkSpeedChangeFinished: () -> Unit,
    onContextAwarenessChange: (Boolean) -> Unit,
) {
    Scaffold { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = stringResource(R.string.main_title),
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(
                text = stringResource(R.string.main_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            PermissionsCard(
                uiState = uiState,
                onRequestOverlayPermission = onRequestOverlayPermission,
                onRequestNotificationPermission = onRequestNotificationPermission,
            )

            OverlayControlsCard(
                uiState = uiState,
                onStartOverlay = onStartOverlay,
                onStopOverlay = onStopOverlay,
                onRecallAvatar = onRecallAvatar,
                onHideAvatar = onHideAvatar,
                onWidthFractionChange = onWidthFractionChange,
                onWidthFractionChangeFinished = onWidthFractionChangeFinished,
            )

            BehaviorSettingsCard(
                uiState = uiState,
                onWalkSpeedChange = onWalkSpeedChange,
                onWalkSpeedChangeFinished = onWalkSpeedChangeFinished,
                onContextAwarenessChange = onContextAwarenessChange,
            )
        }
    }
}

@Composable
private fun PermissionsCard(
    uiState: MainUiState,
    onRequestOverlayPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.permissions_section_title),
                style = MaterialTheme.typography.titleMedium,
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.overlay_permission_title),
                    style = MaterialTheme.typography.labelLarge,
                )
                Text(
                    text = stringResource(
                        if (uiState.hasOverlayPermission) {
                            R.string.overlay_permission_granted
                        } else {
                            R.string.overlay_permission_missing
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!uiState.hasOverlayPermission) {
                    Button(onClick = onRequestOverlayPermission) {
                        Text(text = stringResource(R.string.grant_overlay_permission))
                    }
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.notification_permission_title),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Text(
                        text = stringResource(
                            if (uiState.hasNotificationPermission) {
                                R.string.notification_permission_granted
                            } else {
                                R.string.notification_permission_missing
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!uiState.hasNotificationPermission) {
                        OutlinedButton(onClick = onRequestNotificationPermission) {
                            Text(text = stringResource(R.string.grant_notification_permission))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OverlayControlsCard(
    uiState: MainUiState,
    onStartOverlay: () -> Unit,
    onStopOverlay: () -> Unit,
    onRecallAvatar: () -> Unit,
    onHideAvatar: () -> Unit,
    onWidthFractionChange: (Float) -> Unit,
    onWidthFractionChangeFinished: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.controls_section_title),
                style = MaterialTheme.typography.titleMedium,
            )

            val statusText = when {
                !uiState.isOverlayRunning -> stringResource(R.string.status_stopped)
                uiState.isHiddenAtEdge -> stringResource(R.string.status_running_hidden)
                else -> stringResource(R.string.status_running_visible)
            }
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (uiState.isOverlayRunning) {
                    OutlinedButton(
                        onClick = onStopOverlay,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(text = stringResource(R.string.action_stop_overlay))
                    }
                    FilledTonalButton(
                        onClick = if (uiState.isHiddenAtEdge) onRecallAvatar else onHideAvatar,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = stringResource(
                                if (uiState.isHiddenAtEdge) {
                                    R.string.action_recall_kira
                                } else {
                                    R.string.action_hide_kira
                                },
                            ),
                        )
                    }
                } else {
                    Button(
                        onClick = onStartOverlay,
                        enabled = uiState.hasOverlayPermission,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(text = stringResource(R.string.action_start_overlay))
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            val percentage = (uiState.widthFraction * 100f).roundToInt()
            Text(
                text = stringResource(R.string.size_slider_label, percentage),
                style = MaterialTheme.typography.labelLarge,
            )
            Slider(
                value = uiState.widthFraction,
                onValueChange = onWidthFractionChange,
                onValueChangeFinished = onWidthFractionChangeFinished,
                valueRange = AvatarRenderState.MIN_WIDTH_FRACTION..AvatarRenderState.MAX_WIDTH_FRACTION,
            )
        }
    }
}

@Composable
private fun BehaviorSettingsCard(
    uiState: MainUiState,
    onWalkSpeedChange: (Float) -> Unit,
    onWalkSpeedChangeFinished: () -> Unit,
    onContextAwarenessChange: (Boolean) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.behavior_section_title),
                style = MaterialTheme.typography.titleMedium,
            )

            val speedPercent = (uiState.walkSpeedMultiplier * 100f).roundToInt()
            Text(
                text = stringResource(R.string.walk_speed_slider_label, speedPercent),
                style = MaterialTheme.typography.labelLarge,
            )
            Slider(
                value = uiState.walkSpeedMultiplier,
                onValueChange = onWalkSpeedChange,
                onValueChangeFinished = onWalkSpeedChangeFinished,
                valueRange =
                    AvatarPreferences.MIN_WALK_SPEED_MULTIPLIER..AvatarPreferences.MAX_WALK_SPEED_MULTIPLIER,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.context_awareness_title),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Text(
                        text = stringResource(R.string.context_awareness_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = uiState.contextAwarenessEnabled,
                    onCheckedChange = onContextAwarenessChange,
                )
            }
        }
    }
}
