package com.kira.avatar.rendering.photoreal2d

import com.kira.avatar.core.model.BehaviorId
import com.kira.avatar.core.model.Direction
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Playback contract parsed from `assets/kira/manifest.json` (spec §3.2).
 */
@Serializable
data class AnimationManifest(
    val schemaVersion: Int,
    val character: String,
    val canvas: CanvasSize,
    val anchor: Anchor,
    val baseDirection: Direction,
    val defaultFps: Int = 12,
    val fileNamePattern: String,
    val actions: Map<String, ActionSpec>,
) {
    /** Returns the effective frame rate for [spec], falling back to [defaultFps]. */
    fun effectiveFps(spec: ActionSpec): Int = spec.fps ?: defaultFps

    /**
     * Direction the dog faces in the unmirrored frames of [spec]: its own `facing` when the clip was
     * shot facing the other way (e.g. `lie_down`/`sleep`), otherwise [baseDirection].
     */
    fun nativeFacing(spec: ActionSpec): Direction = spec.facing ?: baseDirection

    /** Resolves the asset file name for a 1-based [frameIndexOneBased] within [spec]. */
    fun frameFileName(spec: ActionSpec, frameIndexOneBased: Int): String {
        val formattedIndex = frameIndexOneBased.toString().padStart(3, '0')
        return fileNamePattern
            .replace("{action}", spec.folder)
            .replace("{index:03d}", formattedIndex)
    }

    /**
     * Resolves a domain [BehaviorId] to an action key present in [actions],
     * applying spec §3.1/§4 fallbacks (`edge_hide -> walk`, unknown -> `idle`).
     */
    fun resolveActionKey(behaviorId: BehaviorId): String = when {
        actions.containsKey(behaviorId.value) -> behaviorId.value
        behaviorId == BehaviorId.EDGE_HIDE && actions.containsKey(BehaviorId.WALK.value) ->
            BehaviorId.WALK.value
        else -> FALLBACK_ACTION
    }

    /**
     * Predicts the most likely follow-up action key to keep warm in the two-action cache.
     */
    fun predictNextAction(actionKey: String): String? {
        val explicitNext = actions[actionKey]?.next
        if (explicitNext != null && actions.containsKey(explicitNext)) {
            return explicitNext
        }
        return when (actionKey) {
            BehaviorId.IDLE.value -> BehaviorId.WALK.value.takeIf(actions::containsKey)
            BehaviorId.WALK.value -> BehaviorId.IDLE.value.takeIf(actions::containsKey)
            BehaviorId.SLEEP.value -> BehaviorId.GET_UP.value.takeIf(actions::containsKey)
            else -> null
        }
    }

    companion object {
        const val FALLBACK_ACTION = "idle"
    }
}

@Serializable
data class CanvasSize(
    val width: Int,
    val height: Int,
)

@Serializable
enum class Anchor {
    BOTTOM_CENTER,
}

@Serializable
data class ActionSpec(
    val folder: String,
    val frameCount: Int,
    val fps: Int? = null,
    val playback: Playback,
    val next: String? = null,
    val facing: Direction? = null,
)

@Serializable
enum class Playback {
    LOOP,
    ONCE,
}

/**
 * Parses and validates [AnimationManifest] against the spec §3.2 contract.
 */
object ManifestParser {

    private val json = Json {
        ignoreUnknownKeys = false
    }

    /**
     * Parses [manifestJson] and validates schema version, FPS, `next` references, and optionally
     * asset files via [listFolderFiles] (which returns the set of file names in a given folder).
     */
    fun parseAndValidate(
        manifestJson: String,
        listFolderFiles: ((folder: String) -> Set<String>)? = null,
    ): AnimationManifest {
        val manifest = json.decodeFromString(AnimationManifest.serializer(), manifestJson)
        validate(manifest, listFolderFiles)
        return manifest
    }

    fun validate(
        manifest: AnimationManifest,
        listFolderFiles: ((folder: String) -> Set<String>)? = null,
    ) {
        require(manifest.schemaVersion == 1) {
            "Unsupported manifest schemaVersion: ${manifest.schemaVersion}"
        }
        require(manifest.canvas.width > 0 && manifest.canvas.height > 0) {
            "Invalid canvas dimensions: ${manifest.canvas}"
        }
        require(manifest.defaultFps > 0) {
            "defaultFps must be positive, was ${manifest.defaultFps}"
        }
        require(
            manifest.fileNamePattern.contains("{action}") &&
                manifest.fileNamePattern.contains("{index:03d}"),
        ) {
            "fileNamePattern must contain '{action}' and '{index:03d}', was '${manifest.fileNamePattern}'."
        }
        require(manifest.actions.containsKey(AnimationManifest.FALLBACK_ACTION)) {
            "Manifest must define fallback action '${AnimationManifest.FALLBACK_ACTION}'."
        }

        manifest.actions.forEach { (actionKey, spec) ->
            require(spec.folder.isNotBlank()) {
                "Action '$actionKey' has a blank folder."
            }
            require(spec.frameCount > 0) {
                "Action '$actionKey' must have positive frameCount, was ${spec.frameCount}."
            }
            val effectiveFps = manifest.effectiveFps(spec)
            require(effectiveFps > 0) {
                "Action '$actionKey' must have positive fps, was $effectiveFps."
            }
            val next = spec.next
            if (next != null) {
                require(manifest.actions.containsKey(next)) {
                    "Action '$actionKey' references unknown next action '$next'."
                }
            }

            if (listFolderFiles != null) {
                val actualFiles = listFolderFiles(spec.folder)
                require(actualFiles.size == spec.frameCount) {
                    "Folder '${spec.folder}' has ${actualFiles.size} files, expected ${spec.frameCount}."
                }
                for (index in 1..spec.frameCount) {
                    val expectedFile = manifest.frameFileName(spec, index)
                    require(actualFiles.contains(expectedFile)) {
                        "Missing expected frame '$expectedFile' in folder '${spec.folder}'."
                    }
                }
            }
        }
    }
}
