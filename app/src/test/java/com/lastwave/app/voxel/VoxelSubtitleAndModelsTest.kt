package com.lastwave.app.voxel

import com.lastwave.app.data.lyrics.LyricLine
import com.lastwave.app.data.lyrics.LyricSyllable
import com.lastwave.app.data.lyrics.SubtitleImportParser
import com.lastwave.app.ui.player.LyricsStyle
import com.lastwave.app.ui.player.voxel.VoxelCollection
import com.lastwave.app.ui.player.voxel.VoxelColorMode
import com.lastwave.app.ui.player.voxel.VoxelReactivity
import com.lastwave.app.ui.player.voxel.VoxelSavedPalette
import com.lastwave.app.ui.player.voxel.VoxelScene
import com.lastwave.app.ui.player.voxel.VoxelStudioState
import com.lastwave.app.ui.player.voxel.VoxelStudioStore
import com.lastwave.app.ui.player.voxel.VoxelVerseTemplate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class VoxelSubtitleAndModelsTest {

    @Test
    fun catalogCountsMatchFullFeatureParity() {
        assertEquals(14, VoxelScene.entries.size)
        assertEquals(6, VoxelScene.entries.count { it.collection == VoxelCollection.CORE })
        assertEquals(5, VoxelScene.entries.count { it.collection == VoxelCollection.AFTERGLOW })
        assertEquals(3, VoxelScene.entries.count { it.collection == VoxelCollection.ATMOSPHERE })
        assertEquals(23, VoxelVerseTemplate.entries.size)
        assertEquals(6, VoxelSavedPalette.defaults().size)
        assertEquals(29, LyricsStyle.entries.size) // 6 native + 23 VoxelVerse
    }

    @Test
    fun parseSrtExtractsTimestampsAndStripsTags() {
        val srt = """
            1
            00:00:01,500 --> 00:00:04,000
            <i>Hello</i> world

            2
            00:00:05,000 --> 00:00:08,250
            Second line
        """.trimIndent()
        val lines = SubtitleImportParser.parse(srt, "song.srt")
        assertEquals(2, lines.size)
        assertEquals(1500L, lines[0].timeMs)
        assertEquals(2500L, lines[0].durationMs)
        assertEquals("Hello world", lines[0].text)
        assertEquals(5000L, lines[1].timeMs)
    }

    @Test
    fun parseVttHandlesOptionalHours() {
        val vtt = """
            WEBVTT

            00:10.500 --> 00:14.000
            Floating verse
        """.trimIndent()
        val lines = SubtitleImportParser.parse(vtt, "song.vtt")
        assertEquals(1, lines.size)
        assertEquals(10_500L, lines[0].timeMs)
        assertEquals(3_500L, lines[0].durationMs)
        assertEquals("Floating verse", lines[0].text)
    }

    @Test
    fun parseYrcPreservesWordTimings() {
        val yrc = "[1000,2000](1000,500,0)Hello (1500,500,0)world"
        val lines = SubtitleImportParser.parse(yrc, "track.yrc")
        assertEquals(1, lines.size)
        assertEquals(1000L, lines[0].timeMs)
        assertEquals(2000L, lines[0].durationMs)
        assertEquals("Hello world", lines[0].text)
        assertEquals(2, lines[0].syllables.size)
        assertEquals(1500L, lines[0].syllables[1].timeMs)
    }

    @Test
    fun voxelVerseJsonRoundTripsWordSyncedLyrics() {
        val original = listOf(
            LyricLine(
                timeMs = 2000L,
                durationMs = 3000L,
                text = "Shine bright",
                syllables = listOf(
                    LyricSyllable(timeMs = 2000L, durationMs = 1200L, text = "Shine"),
                    LyricSyllable(timeMs = 3200L, durationMs = 1800L, text = "bright"),
                ),
            ),
        )
        val json = SubtitleImportParser.toVoxelVerseJson(original, title = "Sky", artist = "LW")
        val parsed = SubtitleImportParser.parse(json, "sky.json")
        assertEquals(1, parsed.size)
        assertEquals("Shine bright", parsed[0].text)
        assertEquals(2, parsed[0].syllables.size)
        assertEquals(3200L, parsed[0].syllables[1].timeMs)
    }

    @Test
    fun studioStatePersistenceRoundTripsPerSceneAndPalettes() {
        val initial = VoxelStudioState(
            enabledInPlayer = true,
            scene = VoxelScene.REDLINE_BURNOUT,
            sceneReactivityMap = mapOf(
                VoxelScene.REDLINE_BURNOUT.id to VoxelReactivity(bassGain = 1.25f, speed = 1.6f),
            ),
            colorMode = VoxelColorMode.MANUAL,
            selectedPaletteId = 3,
            pinnedSceneIds = listOf(VoxelScene.AURORA_DRIFT.id, VoxelScene.SNOW_GLOBE.id),
        )
        val encoded = VoxelStudioStore.encodePersistedState(initial)
        val decoded = VoxelStudioStore.decodePersistedState(encoded)
        assertTrue(decoded.enabledInPlayer)
        assertEquals(VoxelScene.REDLINE_BURNOUT, decoded.scene)
        assertEquals(1.25f, decoded.reactivity.bassGain, 0.001f)
        assertEquals(VoxelColorMode.MANUAL, decoded.colorMode)
        assertEquals(3, decoded.selectedPaletteId)
        assertEquals(listOf(VoxelScene.AURORA_DRIFT.id, VoxelScene.SNOW_GLOBE.id), decoded.pinnedSceneIds)
    }
}
