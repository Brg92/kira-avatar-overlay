package com.kira.avatar.rendering.photoreal2d

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.kira.avatar.core.model.AvatarInteraction
import com.kira.avatar.core.model.AvatarRenderState
import com.kira.avatar.core.model.Direction
import com.kira.avatar.core.model.VisibilityMode
import com.kira.avatar.rendering.api.AvatarRenderer
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Phase 1 implementation of [AvatarRenderer] using 12 fps WebP sequences from `assets/kira/`.
 *
 * Until the digitized `.webp` frames are placed into `app/src/main/assets/kira/`, this renderer
 * displays a lightweight bottom-center anchored placeholder so overlay positioning, gestures,
 * and state transitions can be verified end-to-end.
 */
@Singleton
class PhotoReal2DRenderer @Inject constructor() : AvatarRenderer {

    @Composable
    override fun Render(
        renderState: AvatarRenderState,
        onInteraction: (AvatarInteraction) -> Unit,
        modifier: Modifier,
    ) {
        if (renderState.visibilityMode == VisibilityMode.HIDDEN_EDGE) {
            return
        }

        val mirrorScaleX = if (renderState.facingDirection == NATIVE_SPRITE_DIRECTION) 1f else -1f

        Box(
            modifier = modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { onInteraction(AvatarInteraction.SingleTap) },
                        onDoubleTap = { onInteraction(AvatarInteraction.DoubleTap) },
                    )
                }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { onInteraction(AvatarInteraction.DragStart) },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            onInteraction(
                                AvatarInteraction.DragMove(
                                    deltaXNormalized = dragAmount.x,
                                    deltaYNormalized = dragAmount.y,
                                ),
                            )
                        },
                        onDragEnd = {
                            onInteraction(
                                AvatarInteraction.DragEnd(
                                    releasedXNormalized = 0f,
                                    releasedYNormalized = 0f,
                                ),
                            )
                        },
                    )
                },
            contentAlignment = Alignment.BottomCenter,
        ) {
            // Placeholder visual representation (replaced by WebP frame playback in Milestone 3).
            Box(
                modifier = Modifier
                    .graphicsLayer { scaleX = mirrorScaleX }
                    .background(
                        color = Color(0xCC2B2D42),
                        shape = RoundedCornerShape(16.dp),
                    )
                    .border(
                        width = 2.dp,
                        color = Color(0xFFFFB703),
                        shape = RoundedCornerShape(16.dp),
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "Kira",
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = renderState.actionId.value,
                        color = Color(0xFFFFB703),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
    }

    companion object {
        /**
         * Native horizontal orientation of the source `.webp` locomotion frames.
         * Change to [Direction.LEFT] if the digitized assets face left by default.
         */
        val NATIVE_SPRITE_DIRECTION: Direction = Direction.RIGHT
        const val TARGET_FPS: Int = 12
    }
}
