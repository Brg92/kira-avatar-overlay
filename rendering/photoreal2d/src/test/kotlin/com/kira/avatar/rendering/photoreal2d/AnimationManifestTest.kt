package com.kira.avatar.rendering.photoreal2d

import com.google.common.truth.Truth.assertThat
import com.kira.avatar.core.model.BehaviorId
import com.kira.avatar.core.model.Direction
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File

class AnimationManifestTest {

    private val validManifestJson = """
        {
          "schemaVersion": 1,
          "character": "kira",
          "canvas": { "width": 380, "height": 380 },
          "anchor": "BOTTOM_CENTER",
          "baseDirection": "RIGHT",
          "defaultFps": 12,
          "fileNamePattern": "kira_{action}_{index:03d}.webp",
          "actions": {
            "idle":         { "folder": "idle",         "frameCount": 3, "fps": 12, "playback": "LOOP" },
            "walk":         { "folder": "walk",         "frameCount": 2, "fps": 24, "playback": "LOOP" },
            "tap_reaction": { "folder": "tap_reaction", "frameCount": 2, "fps": 12, "playback": "ONCE", "next": "idle" },
            "roll_over":    { "folder": "roll_over",    "frameCount": 2, "fps": 12, "playback": "ONCE", "next": "get_up" },
            "lie_down":     { "folder": "lie_down",     "frameCount": 2, "fps": 12, "playback": "ONCE", "next": "sleep" },
            "sleep":        { "folder": "sleep",        "frameCount": 2, "fps": 12, "playback": "LOOP" },
            "get_up":       { "folder": "get_up",       "frameCount": 2, "fps": 12, "playback": "ONCE", "next": "idle" }
          }
        }
    """.trimIndent()

    @Test
    fun parseAndValidate_acceptsValidManifestAndResolvesBehaviorFallbacks() {
        val manifest = ManifestParser.parseAndValidate(
            manifestJson = validManifestJson,
            listFolderFiles = { folder ->
                val count = when (folder) {
                    "idle" -> 3
                    else -> 2
                }
                (1..count).map { idx ->
                    "kira_${folder}_${idx.toString().padStart(3, '0')}.webp"
                }.toSet()
            },
        )

        assertThat(manifest.baseDirection).isEqualTo(Direction.RIGHT)
        assertThat(manifest.effectiveFps(manifest.actions.getValue("walk"))).isEqualTo(24)
        assertThat(manifest.effectiveFps(manifest.actions.getValue("idle"))).isEqualTo(12)

        assertThat(manifest.resolveActionKey(BehaviorId.ROLL_OVER)).isEqualTo("roll_over")
        assertThat(manifest.resolveActionKey(BehaviorId.DRAGGED)).isEqualTo("idle")
        assertThat(manifest.resolveActionKey(BehaviorId.EDGE_HIDE)).isEqualTo("walk")
        assertThat(manifest.resolveActionKey(BehaviorId("unknown_action"))).isEqualTo("idle")

        assertThat(manifest.predictNextAction("roll_over")).isEqualTo("get_up")
        assertThat(manifest.predictNextAction("lie_down")).isEqualTo("sleep")
        assertThat(manifest.predictNextAction("sleep")).isEqualTo("get_up")
        assertThat(manifest.predictNextAction("idle")).isEqualTo("walk")
    }

    @Test
    fun parseAndValidate_rejectsDanglingNextReference() {
        val brokenJson = validManifestJson.replace("\"next\": \"get_up\"", "\"next\": \"missing_action\"")
        assertThrows(IllegalArgumentException::class.java) {
            ManifestParser.parseAndValidate(brokenJson)
        }
    }

    @Test
    fun parseAndValidate_rejectsMismatchedFolderFrameCount() {
        assertThrows(IllegalArgumentException::class.java) {
            ManifestParser.parseAndValidate(
                manifestJson = validManifestJson,
                listFolderFiles = { folder -> setOf("kira_${folder}_001.webp") },
            )
        }
    }

    @Test
    fun parseAndValidate_rejectsInvalidFileNamePattern() {
        val brokenJson = validManifestJson.replace("kira_{action}_{index:03d}.webp", "kira.webp")
        assertThrows(IllegalArgumentException::class.java) {
            ManifestParser.parseAndValidate(brokenJson)
        }
    }

    @Test
    fun realAssetsManifest_matchesBundledWebPFiles() {
        val assetsDir = listOf(
            File("app/src/main/assets/kira"),
            File("../../app/src/main/assets/kira"),
        ).firstOrNull { it.isDirectory }
        checkNotNull(assetsDir) { "Could not locate app/src/main/assets/kira from ${File(".").absolutePath}" }

        val manifestFile = File(assetsDir, "manifest.json")
        val manifest = ManifestParser.parseAndValidate(
            manifestJson = manifestFile.readText(),
            listFolderFiles = { folder ->
                File(assetsDir, folder).list()?.toSet().orEmpty()
            },
        )

        assertThat(manifest.actions.keys).containsExactly(
            "idle",
            "walk",
            "tap_reaction",
            "roll_over",
            "lie_down",
            "sleep",
            "get_up",
        )
    }
}
