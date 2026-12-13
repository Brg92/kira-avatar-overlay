package com.kira.avatar.rendering.api

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.kira.avatar.core.model.AvatarInteraction
import com.kira.avatar.core.model.AvatarRenderState
import com.kira.avatar.core.model.RenderEvent

/**
 * Technology-agnostic rendering contract for the Kira avatar.
 *
 * Implementations may render 2D photorealistic frame sequences (Phase 1) or a 3D model
 * (Phase 2) without requiring any changes to the domain behavioral engine or overlay window
 * management.
 */
interface AvatarRenderer {

    /**
     * Renders the avatar according to [renderState], dispatches local tap interactions via
     * [onInteraction], and emits renderer lifecycle events (such as [RenderEvent.AnimationFinished])
     * via [onRenderEvent].
     *
     * Screen-space drag tracking and pixel-to-normalized coordinate conversion are handled by the
     * overlay window container via [modifier] so movement physics remain completely agnostic to 2D
     * or 3D rendering technology. Implementations must anchor the visual representation at
     * bottom-center so that Kira's paws align consistently with the overlay window bounds.
     */
    @Composable
    fun Render(
        renderState: AvatarRenderState,
        onInteraction: (AvatarInteraction) -> Unit,
        onRenderEvent: (RenderEvent) -> Unit,
        modifier: Modifier,
    )
}

/**
 * Convenience overload invoking [AvatarRenderer.Render] with the default [Modifier].
 *
 * Defined as a top-level static overload rather than an interface default parameter to avoid
 * AGP 8.7 ABI-jar stripping of `ComposeDefaultImpls` across modules (b/165812010).
 */
@Composable
fun AvatarRenderer.Render(
    renderState: AvatarRenderState,
    onInteraction: (AvatarInteraction) -> Unit,
    onRenderEvent: (RenderEvent) -> Unit = {},
) {
    Render(
        renderState = renderState,
        onInteraction = onInteraction,
        onRenderEvent = onRenderEvent,
        modifier = Modifier,
    )
}
