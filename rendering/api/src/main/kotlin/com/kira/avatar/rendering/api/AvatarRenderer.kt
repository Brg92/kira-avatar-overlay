package com.kira.avatar.rendering.api

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.kira.avatar.core.model.AvatarInteraction
import com.kira.avatar.core.model.AvatarRenderState

/**
 * Technology-agnostic rendering contract for the Kira avatar.
 *
 * Implementations may render 2D photorealistic frame sequences (Phase 1) or a 3D model
 * (Phase 2) without requiring any changes to the domain behavioral engine or overlay window
 * management.
 */
interface AvatarRenderer {

    /**
     * Renders the avatar according to [renderState] and dispatches user gestures via [onInteraction].
     *
     * Implementations must anchor the visual representation at bottom-center so that Kira's paws
     * align consistently with the overlay window bounds.
     */
    @Composable
    fun Render(
        renderState: AvatarRenderState,
        onInteraction: (AvatarInteraction) -> Unit,
        modifier: Modifier = Modifier,
    )
}
