package com.lastwave.app.ui.player.netherlyrics

import com.google.common.truth.Truth.assertThat
import com.lastwave.app.data.lyrics.LyricLine
import com.lastwave.app.ui.player.LyricsStyle
import com.lastwave.app.ui.player.LyricsStyleCategory
import org.junit.Test
import java.io.File

class NetherLyricsTest {

    @Test
    fun allLyricsStylesHaveUniqueIdsAndRoundTrip() {
        val ids = LyricsStyle.entries.map { it.id }
        assertThat(ids).containsNoDuplicates()
        for (style in LyricsStyle.entries) {
            assertThat(LyricsStyle.fromId(style.id)).isEqualTo(style)
        }
        // Preserve existing LastWave style IDs.
        assertThat(LyricsStyle.fromId("default")).isEqualTo(LyricsStyle.WAVE)
        assertThat(LyricsStyle.fromId("old")).isEqualTo(LyricsStyle.OLD)
        assertThat(LyricsStyle.fromId("flow")).isEqualTo(LyricsStyle.FLOW)
        assertThat(LyricsStyle.fromId("halo")).isEqualTo(LyricsStyle.HALO)
    }

    @Test
    fun portedCountsMatchNetherFlowCatalog() {
        assertThat(LyricsStyle.entries.count { it.category == LyricsStyleCategory.LASTWAVE }).isEqualTo(6)
        assertThat(LyricsStyle.entries.count { it.category == LyricsStyleCategory.NF_EASY }).isEqualTo(10)
        assertThat(LyricsStyle.entries.count { it.category == LyricsStyleCategory.NF_2D }).isEqualTo(4)
        assertThat(LyricsStyle.entries.count { it.category == LyricsStyleCategory.NF_3D }).isEqualTo(12)
        // Mixed + 52 core extreme looks
        assertThat(LyricsStyle.entries.count { it.category == LyricsStyleCategory.NF_EXTREME }).isEqualTo(53)
        // 7 theme looks
        assertThat(LyricsStyle.entries.count { it.category == LyricsStyleCategory.NF_THEME }).isEqualTo(7)
        assertThat(NetherExtremeLooks.ALL).hasSize(59)
    }

    @Test
    fun emojiWordTriggersAndInlineSplitterWork() {
        assertThat(NetherEmojiEngine.toCode("❤️")).isEqualTo("2764")
        assertThat(NetherEmojiEngine.toCode("🔥")).isEqualTo("1f525")
        val (inline, rest) = NetherEmojiEngine.splitEmoji("fire🔥🔥!")
        assertThat(inline).isEqualTo("1f525")
        assertThat(rest).isEqualTo("fire!")
        assertThat(NetherEmojiEngine.wordToCode("Fire!")).isEqualTo("1f525")
        assertThat(NetherEmojiEngine.wordToCode("DIL")).isEqualTo("2764")
        assertThat(NetherEmojiEngine.wordToCode("chaand")).isEqualTo("1f319")
        assertThat(NetherEmojiEngine.wordToCode("aag")).isEqualTo("1f525")
        assertThat(NetherEmojiEngine.wordToCode("anchor")).isEqualTo("2693")
        assertThat(NetherEmojiEngine.wordToCode("table")).isNull()
    }

    @Test
    fun everyTriggerEmojiCodeHasBundledWebpAsset() {
        val assetDir = listOf(
            File("src/main/assets/fluent_emoji"),
            File("app/src/main/assets/fluent_emoji"),
        ).firstOrNull { it.isDirectory }
        assertThat(assetDir).isNotNull()
        val missing = NetherEmojiWords.TABLE.filterValues { code ->
            !File(assetDir, "$code.webp").exists()
        }
        assertThat(missing).isEmpty()
    }

    @Test
    fun shotChunkingRespectsMaxWordsAndPunctuation() {
        val ranges = NetherShotLayout.chunks(listOf("we", "burn", "bright,", "tonight", "under", "stars"), maxWords = 3)
        // "we burn bright," breaks on comma (15 chars); "tonight under" = 13 chars, adding "stars" = 19 > 15 char budget.
        assertThat(ranges).hasSize(3)
        assertThat(ranges[0]).isEqualTo(0..2)
        assertThat(ranges[1]).isEqualTo(3..4)
        assertThat(ranges[2]).isEqualTo(5..5)
    }

    @Test
    fun wcagFlashLimiterEnforcesHalfSecondCooldown() {
        val limiter = NetherFlashLimiter()
        assertThat(limiter.allow(1L, 1000.0, flashesEnabled = true)).isTrue()
        // Same key caches decision
        assertThat(limiter.allow(1L, 1050.0, flashesEnabled = true)).isTrue()
        // Different key within 500ms denied
        assertThat(limiter.allow(2L, 1200.0, flashesEnabled = true)).isFalse()
        // After 500ms allowed again
        assertThat(limiter.allow(3L, 1500.0, flashesEnabled = true)).isTrue()
        // Disabled always denied
        assertThat(limiter.allow(4L, 5000.0, flashesEnabled = false)).isFalse()
    }

    @Test
    fun mixedPoolRespectsFlashesAndMoodFilters() {
        val noFlashLoud = NetherExtremeLooks.mixedPool(isLoud = true, mood = MixedMood.LOUD_ONLY, flashesEnabled = false)
        assertThat(noFlashLoud.none { it.isFlashing }).isTrue()
        val calmOnly = NetherExtremeLooks.mixedPool(isLoud = false, mood = MixedMood.CALM_ONLY, flashesEnabled = true)
        assertThat(calmOnly.all { it.pool == NfPool.CALM }).isTrue()
    }

    @Test
    fun buildNetherLinesSynthesizesWordTimingsForLineSyncedLyrics() {
        val lines = listOf(
            LyricLine(timeMs = 1000L, durationMs = 3000L, text = "My dil is on fire tonight"),
            LyricLine(timeMs = 4500L, durationMs = 3500L, text = "Dancing in the moonlight"),
        )
        val staged = buildNetherLines(lines)
        assertThat(staged).hasSize(2)
        assertThat(staged[0].words.first { it.text.lowercase() == "dil" }.emojiCode).isEqualTo("2764")
        assertThat(staged[0].words.first { it.text.lowercase() == "fire" }.emojiCode).isEqualTo("1f525")
        assertThat(staged[1].words.first { it.text.lowercase() == "moonlight" }.emojiCode).isEqualTo("1f319")
        assertThat(findActiveNfLineIndex(staged, 2000L)).isEqualTo(0)
        assertThat(findActiveNfLineIndex(staged, 5000L)).isEqualTo(1)
    }

    @Test
    fun readabilityOptionsEnumsRoundTripAndHaveSensibleDefaults() {
        for (m in NfColorMode.entries) assertThat(NfColorMode.fromId(m.id)).isEqualTo(m)
        for (l in NfLinesAround.entries) assertThat(NfLinesAround.fromId(l.id)).isEqualTo(l)
        for (c in NfCapsMode.entries) assertThat(NfCapsMode.fromId(c.id)).isEqualTo(c)
        assertThat(NfLinesAround.BOTH.showPrev).isTrue()
        assertThat(NfLinesAround.BOTH.showNext).isTrue()
        assertThat(NfLinesAround.NEXT_ONLY.showPrev).isFalse()
        assertThat(NfLinesAround.PREV_ONLY.showNext).isFalse()
        assertThat(NfLinesAround.NONE.showPrev).isFalse()

        val defaults = NetherLyricsOptions()
        assertThat(defaults.colorMode).isEqualTo(NfColorMode.LASTWAVE)
        assertThat(defaults.usesLastWaveTheme).isTrue()
        assertThat(defaults.showReadableCaption).isTrue()
        assertThat(defaults.scrimDarkening).isEqualTo(0.36f)
        assertThat(defaults.copy(colorMode = NfColorMode.ORIGINAL).usesLastWaveTheme).isFalse()
    }
}
