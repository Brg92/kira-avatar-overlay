package com.kira.avatar.rendering.photoreal2d

import android.content.res.AssetManager
import androidx.compose.foundation.Image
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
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
                var nextFrameTimeNs = System.nanoTime() + currentFrameDurationNs()
                when (actionSpec.playback) {
                    Playback.LOOP -> {
                        while (isActive) {
                            val remainingNs = nextFrameTimeNs - System.nanoTime()
                            if (remainingNs > 0L) {
                                delay((remainingNs / 1_000_000L).coerceAtLeast(1L))
                            }
                            nextFrameTimeNs += currentFrameDurationNs()
                            frameIndex = (frameIndex + 1) % frames.size
                        }
                    }
                    Playback.ONCE -> {
                        if (finishedInstance == instanceKey) {
                            frameIndex = frames.lastIndex
                            return@LaunchedEffect
                        }
                        while (isActive && frameIndex < frames.lastIndex) {
                            val remainingNs = nextFrameTimeNs - System.nanoTime()
                            if (remainingNs > 0L) {
                                delay((remainingNs / 1_000_000L).coerceAtLeast(1L))
                            }
                            nextFrameTimeNs += currentFrameDurationNs()
                            frameIndex++
                        }
                        val remainingNs = nextFrameTimeNs - System.nanoTime()
                        if (remainingNs > 0L) {
                            delay((remainingNs / 1_000_000L).coerceAtLeast(1L))
                        }
                        if (isActive && finishedInstance != instanceKey) {
                            finishedInstance = instanceKey
                            currentOnRenderEvent(
                                RenderEvent.AnimationFinished(
                                    actionId = renderState.actionId,
                                    actionInstance = renderState.actionInstance,
                                ),
                            )
                        }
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
            val currentFrame = activeFrames.getOrNull(
                frameIndex.coerceIn(0, (activeFrames.size - 1).coerceAtLeast(0)),
            )
            if (currentFrame != null) {
                Image(
                    bitmap = currentFrame,
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { scaleX = mirrorScaleX },
                    contentScale = ContentScale.Fit,
                )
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
