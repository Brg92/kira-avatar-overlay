package com.kira.avatar.rendering.realistic3d

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.kira.avatar.core.model.AvatarInteraction
import com.kira.avatar.core.model.AvatarRenderState
import com.kira.avatar.core.model.RenderEvent
import com.kira.avatar.rendering.api.AvatarRenderer

/**
 * Phase 2 stub for a realistic 3D [AvatarRenderer] implementation (e.g., Filament / SceneView).
 *
 * Kept intentionally unimplemented in Phase 1 to validate that the rendering contract remains
 * interchangeable without modifying domain or overlay layers.
 */
class Realistic3DRenderer : AvatarRenderer {

    @Composable
    override fun Render(
        renderState: AvatarRenderState,
        onInteraction: (AvatarInteraction) -> Unit,
        onRenderEvent: (RenderEvent) -> Unit,
        modifier: Modifier,
    ) {
        error("Realistic3DRenderer is reserved for Phase 2.")
    }
}
