package com.kira.avatar

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kira.avatar.core.model.AvatarRenderState
import com.kira.avatar.rendering.api.AvatarRenderer
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Main configuration and permission onboarding activity for the Kira avatar overlay.
 *
 * Milestone 0 hosts a minimal verification screen confirming Hilt injection of [AvatarRenderer].
 * Full permission onboarding and overlay controls are added in Milestone 1.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var avatarRenderer: AvatarRenderer

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme {
                KiraSetupPlaceholderScreen(avatarRenderer = avatarRenderer)
            }
        }
    }
}

@Composable
private fun KiraSetupPlaceholderScreen(avatarRenderer: AvatarRenderer) {
    Scaffold { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "Kira Avatar Overlay",
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(
                text = "Milestone 0 core contracts & DI graph active.",
                style = MaterialTheme.typography.bodyMedium,
            )
            avatarRenderer.Render(
                renderState = AvatarRenderState(),
                onInteraction = {},
                modifier = Modifier,
            )
        }
    }
}
