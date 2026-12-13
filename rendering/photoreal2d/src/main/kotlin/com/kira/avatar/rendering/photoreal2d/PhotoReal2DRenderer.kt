package com.kira.avatar.rendering.photoreal2d

import android.content.res.AssetManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.kira.avatar.core.common.DispatcherProvider
import com.kira.avatar.core.model.AvatarInteraction
import com.kira.avatar.core.model.AvatarRenderState
import com.kira.avatar.core.model.RenderEvent
import com.kira.avatar.core.model.VisibilityMode
import com.kira.avatar.rendering.api.AvatarRenderer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/**
 * Phase 1 implementation of [AvatarRenderer] playing manifest-driven `.webp` sequences
 * from `assets/kira/` with bottom-center anchoring, target-size decoding, and a two-action cache.
 */
@Singleton
class PhotoReal2DRenderer @Inject constructor(
    private val assetManager: AssetManager,
    private val frameDecoder: AndroidAssetFrameDecoder,
    private val dispatcherProvider: DispatcherProvider,
) : AvatarRenderer {

    @Volatile
    private var cachedManifest: AnimationManifest? = null
    private val frameCache = TwoActionFrameCache<ImageBitmap>()
    private val cleanupScope = CoroutineScope(SupervisorJob() + dispatcherProvider.default)

    @Composable
    override fun Render(
        renderState: AvatarRenderState,
        onInteraction: (AvatarInteraction) -> Unit,
        onRenderEvent: (RenderEvent) -> Unit,
        modifier: Modifier,
    ) {
        DisposableEffect(Unit) {
            onDispose {
                cleanupScope.launch {
                    frameCache.clear()
                }
            }
        }

        var manifest by remember { mutableStateOf(cachedManifest) }
        LaunchedEffect(Unit) {
            if (manifest == null) {
                val loaded = withContext(dispatcherProvider.io) {
                    cachedManifest ?: loadAndValidateManifest().also { cachedManifest = it }
                }
                manifest = loaded
            }
        }

        if (renderState.visibilityMode == VisibilityMode.HIDDEN_EDGE) {
            LaunchedEffect(Unit) {
                frameCache.clear()
            }
            return
        }

        val activeManifest = manifest ?: return

        val currentOnInteraction by rememberUpdatedState(onInteraction)
        val currentOnRenderEvent by rememberUpdatedState(onRenderEvent)
        val currentPlaybackSpeedMultiplier by rememberUpdatedState(renderState.playbackSpeedMultiplier)

        val resolvedActionKey = activeManifest.resolveActionKey(renderState.actionId)
        val actionSpec = activeManifest.actions.getValue(resolvedActionKey)
        val canvasAspectRatio =
            activeManifest.canvas.width.toFloat() / activeManifest.canvas.height.toFloat()

        var targetWidthPx by remember { mutableIntStateOf(0) }
        var lastLoadedWidthPx by remember { mutableIntStateOf(0) }
        var activeFrames by remember { mutableStateOf<List<ImageBitmap>>(emptyList()) }
        // Action the displayed frames belong to: until the new action's frames are loaded the
        // previous ones stay on screen, and they must keep their own orientation.
        var activeFramesActionKey by remember { mutableStateOf(resolvedActionKey) }
        var frameIndex by remember { mutableIntStateOf(0) }
        var lastPlayedInstance by remember { mutableStateOf<Pair<String, Long>?>(null) }
        var finishedInstance by remember { mutableStateOf<Pair<String, Long>?>(null) }

        val maxDecodeWidth = activeManifest.canvas.width
            .coerceAtMost(AndroidAssetFrameDecoder.MAX_DECODE_DIMENSION_PX)
            .coerceAtLeast(1)
        val maxDecodeHeight = activeManifest.canvas.height
            .coerceAtMost(AndroidAssetFrameDecoder.MAX_DECODE_DIMENSION_PX)
            .coerceAtLeast(1)
        val decodeWidthPx = targetWidthPx.coerceIn(1, maxDecodeWidth)
        val decodeHeightPx = if (targetWidthPx > 0) {
            (decodeWidthPx / canvasAspectRatio).roundToInt().coerceIn(1, maxDecodeHeight)
        } else {
            0
        }

        if (targetWidthPx > 0 && decodeHeightPx > 0) {
            val instanceKey = resolvedActionKey to renderState.actionInstance

            LaunchedEffect(
                resolvedActionKey,
                renderState.actionInstance,
                renderState.isAnimating,
                decodeWidthPx,
                decodeHeightPx,
            ) {
                if (activeFrames.isNotEmpty() && lastLoadedWidthPx != decodeWidthPx) {
                    delay(RESIZE_DEBOUNCE_MS)
                }

                val frames = frameCache.getOrLoad(
                    actionKey = resolvedActionKey,
                    targetWidthPx = decodeWidthPx,
                    targetHeightPx = decodeHeightPx,
                ) {
                    frameDecoder.loadActionFrames(
                        manifest = activeManifest,
                        actionKey = resolvedActionKey,
                        targetWidthPx = decodeWidthPx,
                        targetHeightPx = decodeHeightPx,
                    )
                }
                if (lastPlayedInstance != instanceKey) {
                    lastPlayedInstance = instanceKey
                    frameIndex = 0
                }
                lastLoadedWidthPx = decodeWidthPx
                activeFrames = frames
                activeFramesActionKey = resolvedActionKey
                if (frames.isEmpty()) return@LaunchedEffect

                val nextActionKey = activeManifest.predictNextAction(resolvedActionKey)
                frameCache.retainOnly(setOfNotNull(resolvedActionKey, nextActionKey))
                if (nextActionKey != null) {
                    launch(dispatcherProvider.io) {
                        runCatching {
                            frameCache.getOrLoad(
                                actionKey = nextActionKey,
                                targetWidthPx = decodeWidthPx,
                                targetHeightPx = decodeHeightPx,
                            ) {
                                frameDecoder.loadActionFrames(
                                    manifest = activeManifest,
                                    actionKey = nextActionKey,
                                    targetWidthPx = decodeWidthPx,
                                    targetHeightPx = decodeHeightPx,
                                )
                            }
                        }
                    }
                }

                if (!renderState.isAnimating) {
                    return@LaunchedEffect
                }

                val baseFrameDurationNs =
                    (1_000_000_000L / activeManifest.effectiveFps(actionSpec)).coerceAtLeast(1L)
                fun currentFrameDurationNs(): Long =
                    (baseFrameDurationNs / currentPlaybackSpeedMultiplier.coerceAtLeast(0.1f))
                        .toLong()
                        .coerceAtLeast(1L)

                if (actionSpec.playback == Playback.ONCE && finishedInstance == instanceKey) {
                    frameIndex = frames.lastIndex
                    return@LaunchedEffect
                }

                // Anchor frame timing to the Compose VSync clock (withFrameNanos) so animation
                // steps never beat against display refresh or drift on Handler.postDelayed.
                var nextFrameTimeNs = withFrameNanos { it } + currentFrameDurationNs()
                while (isActive) {
                    val frameTimeNs = withFrameNanos { it }
                    val step = advanceFrameOnVsync(
                        currentIndex = frameIndex,
                        frameCount = frames.size,
                        playback = actionSpec.playback,
                        frameTimeNs = frameTimeNs,
                        nextFrameTimeNs = nextFrameTimeNs,
                        frameDurationNs = currentFrameDurationNs(),
                    )
                    frameIndex = step.nextIndex
                    nextFrameTimeNs = step.nextFrameTimeNs
                    if (step.completedOnce) {
                        if (finishedInstance != instanceKey) {
                            finishedInstance = instanceKey
                            currentOnRenderEvent(
                                RenderEvent.AnimationFinished(
                                    actionId = renderState.actionId,
                                    actionInstance = renderState.actionInstance,
                                ),
                            )
                        }
                        break
                    }
                }
            }
        }

        Box(
            modifier = modifier
                .fillMaxWidth()
                .aspectRatio(canvasAspectRatio)
                .onSizeChanged { size ->
                    if (size.width > 0 && size.width != targetWidthPx) {
                        targetWidthPx = size.width
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { currentOnInteraction(AvatarInteraction.SingleTap) },
                        onDoubleTap = { currentOnInteraction(AvatarInteraction.DoubleTap) },
                    )
                },
            contentAlignment = Alignment.BottomCenter,
        ) {
            val displayedSpec = activeManifest.actions[activeFramesActionKey] ?: actionSpec
            val mirrorScaleX =
                if (renderState.facingDirection == activeManifest.nativeFacing(displayedSpec)) 1f else -1f
            if (activeFrames.isNotEmpty()) {
                // Reading frameIndex inside Canvas avoids Compose recomposition on every frame tick.
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { scaleX = mirrorScaleX },
                ) {
                    val safeIndex = frameIndex.coerceIn(0, activeFrames.lastIndex)
                    val frame = activeFrames[safeIndex]
                    val dstW = size.width.roundToInt().coerceAtLeast(1)
                    val dstH = size.height.roundToInt().coerceAtLeast(1)
                    drawImage(
                        image = frame,
                        dstOffset = IntOffset.Zero,
                        dstSize = IntSize(dstW, dstH),
                    )
                }
            }
        }
    }

    private fun loadAndValidateManifest(): AnimationManifest {
        val manifestText = assetManager.open(AndroidAssetFrameDecoder.MANIFEST_ASSET_PATH)
            .bufferedReader()
            .use { it.readText() }
        val folderVerifier: ((String) -> Set<String>)? = if (BuildConfig.DEBUG) {
            { folder ->
                assetManager.list("${AndroidAssetFrameDecoder.KIRA_ASSETS_ROOT}/$folder")
                    ?.toSet()
                    .orEmpty()
            }
        } else {
            null
        }
        return ManifestParser.parseAndValidate(
            manifestJson = manifestText,
            listFolderFiles = folderVerifier,
        )
    }

    private companion object {
        const val RESIZE_DEBOUNCE_MS = 80L
    }
}

internal data class FrameStepResult(
    val nextIndex: Int,
    val nextFrameTimeNs: Long,
    val completedOnce: Boolean,
)

/**
 * Advances the animation frame index on a VSync tick without cumulative drift.
 */
internal fun advanceFrameOnVsync(
    currentIndex: Int,
    frameCount: Int,
    playback: Playback,
    frameTimeNs: Long,
    nextFrameTimeNs: Long,
    frameDurationNs: Long,
): FrameStepResult {
    if (frameCount <= 0) {
        return FrameStepResult(nextIndex = 0, nextFrameTimeNs = nextFrameTimeNs, completedOnce = false)
    }
    if (frameTimeNs < nextFrameTimeNs) {
        return FrameStepResult(
            nextIndex = currentIndex.coerceIn(0, frameCount - 1),
            nextFrameTimeNs = nextFrameTimeNs,
            completedOnce = false,
        )
    }
    val safeDuration = frameDurationNs.coerceAtLeast(1L)
    val steps = ((frameTimeNs - nextFrameTimeNs) / safeDuration + 1L).toInt().coerceAtLeast(1)
    val updatedNextTimeNs = nextFrameTimeNs + steps.toLong() * safeDuration
    return when (playback) {
        Playback.LOOP -> FrameStepResult(
            nextIndex = (currentIndex + steps) % frameCount,
            nextFrameTimeNs = updatedNextTimeNs,
            completedOnce = false,
        )
        Playback.ONCE -> {
            val candidate = currentIndex + steps
            if (candidate >= frameCount) {
                FrameStepResult(
                    nextIndex = frameCount - 1,
                    nextFrameTimeNs = updatedNextTimeNs,
                    completedOnce = true,
                )
            } else {
                FrameStepResult(
                    nextIndex = candidate,
                    nextFrameTimeNs = updatedNextTimeNs,
                    completedOnce = false,
                )
            }
        }
    }
}
