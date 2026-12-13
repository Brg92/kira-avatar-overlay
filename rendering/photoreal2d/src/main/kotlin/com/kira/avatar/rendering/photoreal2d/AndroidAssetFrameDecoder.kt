package com.kira.avatar.rendering.photoreal2d

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.kira.avatar.core.common.DispatcherProvider
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Decodes static `.webp` frames from `assets/kira/` at the target on-screen pixel dimensions
 * on [DispatcherProvider.io] to stay well within the renderer's ~25 MB memory budget (spec §3.5).
 */
@Singleton
class AndroidAssetFrameDecoder @Inject constructor(
    private val assetManager: AssetManager,
    private val dispatcherProvider: DispatcherProvider,
) {

    suspend fun loadActionFrames(
        manifest: AnimationManifest,
        actionKey: String,
        targetWidthPx: Int,
        targetHeightPx: Int,
    ): List<ImageBitmap> = withContext(dispatcherProvider.io) {
        val spec = manifest.actions[actionKey]
            ?: manifest.actions.getValue(AnimationManifest.FALLBACK_ACTION)
        val maxWidth = manifest.canvas.width.coerceAtMost(MAX_DECODE_DIMENSION_PX).coerceAtLeast(1)
        val maxHeight = manifest.canvas.height.coerceAtMost(MAX_DECODE_DIMENSION_PX).coerceAtLeast(1)
        val safeWidth = targetWidthPx.coerceIn(1, maxWidth)
        val safeHeight = targetHeightPx.coerceIn(1, maxHeight)

        buildList(spec.frameCount) {
            for (index in 1..spec.frameCount) {
                ensureActive()
                val assetPath = "$KIRA_ASSETS_ROOT/${spec.folder}/${manifest.frameFileName(spec, index)}"
                val bitmap = decodeScaledBitmap(assetPath, safeWidth, safeHeight)
                add(bitmap.asImageBitmap())
            }
        }
    }

    private fun decodeScaledBitmap(
        assetPath: String,
        targetWidthPx: Int,
        targetHeightPx: Int,
    ): Bitmap {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(assetManager, assetPath)
            return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val clampedWidth = targetWidthPx.coerceAtMost(info.size.width).coerceAtLeast(1)
                val clampedHeight = targetHeightPx.coerceAtMost(info.size.height).coerceAtLeast(1)
                decoder.setTargetSize(clampedWidth, clampedHeight)
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }

        val boundsOptions = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        assetManager.open(assetPath).use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOptions)
        }

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(
                srcWidth = boundsOptions.outWidth,
                srcHeight = boundsOptions.outHeight,
                reqWidth = targetWidthPx,
                reqHeight = targetHeightPx,
            )
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val sampled = assetManager.open(assetPath).use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOptions)
        } ?: throw IOException("Failed to decode bitmap at $assetPath")

        if (sampled.width <= targetWidthPx && sampled.height <= targetHeightPx) {
            return sampled
        }
        val scaled = Bitmap.createScaledBitmap(sampled, targetWidthPx, targetHeightPx, true)
        if (scaled !== sampled) {
            sampled.recycle()
        }
        return scaled
    }

    private fun calculateInSampleSize(
        srcWidth: Int,
        srcHeight: Int,
        reqWidth: Int,
        reqHeight: Int,
    ): Int {
        var inSampleSize = 1
        if (srcHeight > reqHeight || srcWidth > reqWidth) {
            val halfHeight = srcHeight / 2
            val halfWidth = srcWidth / 2
            while ((halfHeight / inSampleSize) >= reqHeight &&
                (halfWidth / inSampleSize) >= reqWidth
            ) {
                inSampleSize *= 2
            }
        }
        return inSampleSize
    }

    companion object {
        const val KIRA_ASSETS_ROOT = "kira"
        const val MANIFEST_ASSET_PATH = "$KIRA_ASSETS_ROOT/manifest.json"
        /**
         * Caps decoded frame dimensions so even the largest two-action pair
         * (`lie_down` 61 + `sleep` 24 = 85 ARGB_8888 frames) stays under the ~25 MB budget (spec §3.5).
         */
        const val MAX_DECODE_DIMENSION_PX = 270
    }
}
