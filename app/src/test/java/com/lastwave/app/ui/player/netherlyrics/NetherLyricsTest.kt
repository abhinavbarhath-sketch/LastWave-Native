package com.lastwave.app.ui.player.netherlyrics

import com.google.common.truth.Truth.assertThat
import com.lastwave.app.data.lyrics.LyricLine
import com.lastwave.app.data.lyrics.LyricSyllable
import com.lastwave.app.ui.player.LyricsStyle
import com.lastwave.app.ui.player.LyricsStyleCategory
import com.lastwave.app.ui.player.toThemeSpec
import org.junit.Test
import java.io.File

class NetherLyricsTest {

    @Test
    fun allLyricsStylesHaveUniqueIdsAndRoundTrip() {
        val ids = LyricsStyle.entries.map { it.id }
        assertThat(ids).containsNoDuplicates()
        for (style in LyricsStyle.pickerEntries) {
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
        for (g in NfGroundsMode.entries) assertThat(NfGroundsMode.fromId(g.id)).isEqualTo(g)
        for (l in NfLinesAround.entries) assertThat(NfLinesAround.fromId(l.id)).isEqualTo(l)
        for (c in NfCapsMode.entries) assertThat(NfCapsMode.fromId(c.id)).isEqualTo(c)
        for (w in NfWordLift.entries) assertThat(NfWordLift.fromId(w.id)).isEqualTo(w)
        for (e in NfWordEntrance.entries) assertThat(NfWordEntrance.fromId(e.id)).isEqualTo(e)
        for (s in NfShaderBackdrop.entries) assertThat(NfShaderBackdrop.fromId(s.id)).isEqualTo(s)
        assertThat(NfLinesAround.BOTH.showPrev).isTrue()
        assertThat(NfLinesAround.BOTH.showNext).isTrue()
        assertThat(NfLinesAround.NEXT_ONLY.showPrev).isFalse()
        assertThat(NfLinesAround.PREV_ONLY.showNext).isFalse()
        assertThat(NfLinesAround.NONE.showPrev).isFalse()

        val defaults = NetherLyricsOptions()
        assertThat(defaults.colorMode).isEqualTo(NfColorMode.LASTWAVE)
        assertThat(defaults.groundsMode).isEqualTo(NfGroundsMode.APP_BG)
        assertThat(defaults.shaderBackdrop).isEqualTo(NfShaderBackdrop.OFF)
        assertThat(NfShaderBackdrop.fromId(null)).isEqualTo(NfShaderBackdrop.OFF)
        assertThat(defaults.emojiOnAllStyles).isTrue()
        assertThat(defaults.usesLastWaveTheme).isTrue()
        assertThat(defaults.showReadableCaption).isFalse()
        assertThat(defaults.showBackingVocals).isFalse()
        assertThat(defaults.showTranslationLine).isFalse()
        assertThat(defaults.scrimDarkening).isEqualTo(0f)
        assertThat(defaults.upcomingWordAlpha).isEqualTo(0.38f)
        assertThat(defaults.glowLevel).isEqualTo(0.62f)
        assertThat(defaults.kickIntensity).isEqualTo(1.0f)
        assertThat(defaults.copy(colorMode = NfColorMode.ORIGINAL).usesLastWaveTheme).isFalse()

        val agslShaders = listOf(
            NetherShaderBackdrop.AGSL_AURORA,
            NetherShaderBackdrop.AGSL_SOUL,
            NetherShaderBackdrop.AGSL_BEAMS,
            NetherShaderBackdrop.AGSL_BLACK_HOLE,
            NetherShaderBackdrop.AGSL_PRISM,
            NetherShaderBackdrop.AGSL_GALAXY,
        )
        for (src in agslShaders) {
            assertThat(src).contains("return half4(col * alpha, alpha);")
        }

        val disabled = setOf("strobe", "slam", "echo")
        val pool = NetherExtremeLooks.mixedPool(
            isLoud = true,
            mood = MixedMood.LOUD_ONLY,
            flashesEnabled = true,
            disabledLooks = disabled,
        )
        assertThat(pool.none { it.key in disabled }).isTrue()
        assertThat(NetherExtremeLooks.resolveGround(NetherExtremeLooks.byKey("acid")!!, NetherRand(1), NfGroundsMode.APP_BG))
            .isEqualTo(NfGround.CLEAR)
        assertThat(NetherExtremeLooks.resolveGround(NetherExtremeLooks.byKey("acid")!!, NetherRand(1), NfGroundsMode.LOOK_OWN))
            .isEqualTo(NfGround.LIME)
    }

    @Test
    fun trimmedWordSyncedSyllablesSplitIntoSeparateWordsWithEmojisAndBacking() {
        val line = LyricLine(
            timeMs = 1000L,
            durationMs = 3000L,
            text = "My dil withdrawals on fire",
            syllables = listOf(
                LyricSyllable(1000L, 300L, "My", isBackground = false, appendToPrevious = false),
                LyricSyllable(1300L, 400L, "dil", isBackground = false, appendToPrevious = false),
                LyricSyllable(1700L, 250L, "with", isBackground = false, appendToPrevious = false),
                LyricSyllable(1950L, 350L, "drawals", isBackground = false, appendToPrevious = true),
                LyricSyllable(2300L, 300L, "on", isBackground = false, appendToPrevious = false),
                LyricSyllable(2600L, 400L, "fire", isBackground = false, appendToPrevious = false),
                LyricSyllable(2500L, 400L, "oh", isBackground = true, appendToPrevious = false),
                LyricSyllable(2900L, 400L, "yeah", isBackground = true, appendToPrevious = false),
            ),
        )
        val staged = buildNetherLines(listOf(line), subLines = listOf("My heart aches on fire"))
        assertThat(staged).hasSize(1)
        val nf = staged[0]
        assertThat(nf.words.map { it.text }).containsExactly("My", "dil", "withdrawals", "on", "fire").inOrder()
        assertThat(nf.words[1].emojiCode).isEqualTo("2764")
        assertThat(nf.words[4].emojiCode).isEqualTo("1f525")
        assertThat(nf.backingWords.map { it.text }).containsExactly("oh", "yeah").inOrder()
        assertThat(nf.translation).isEqualTo("My heart aches on fire")
    }

    @Test
    fun pickerEntriesContainNoDuplicateNetherFlowKeysAndLegacyIdsResolve() {
        val picker = com.lastwave.app.ui.player.LyricsStyle.pickerEntries
        val nfKeys = picker.mapNotNull { it.nfKey.takeIf(String::isNotEmpty) }
        assertThat(nfKeys.size).isEqualTo(nfKeys.toSet().size)
        assertThat(picker.size).isEqualTo(com.lastwave.app.ui.player.LyricsStyle.entries.size - 4)
        assertThat(com.lastwave.app.ui.player.LyricsStyle.fromId("nf_ext_echo"))
            .isEqualTo(com.lastwave.app.ui.player.LyricsStyle.NF_ANIM_ECHO)
        assertThat(com.lastwave.app.ui.player.LyricsStyle.fromId("nf_ext_shatter"))
            .isEqualTo(com.lastwave.app.ui.player.LyricsStyle.NF_ANIM_SHATTER)
        assertThat(com.lastwave.app.ui.player.LyricsStyle.fromId("nf_ext_tunnel"))
            .isEqualTo(com.lastwave.app.ui.player.LyricsStyle.NF_ANIM_TUNNEL)
        assertThat(com.lastwave.app.ui.player.LyricsStyle.fromId("nf_ext_cube"))
            .isEqualTo(com.lastwave.app.ui.player.LyricsStyle.NF_ANIM_CUBE)
    }

    @Test
    fun emojiStemmingPopSpringWallPackingAndShatterShardsWork() {
        assertThat(NetherEmojiEngine.wordToCode("burning")).isEqualTo("1f525")
        assertThat(NetherEmojiEngine.wordToCode("burnin'")).isEqualTo("1f525")
        assertThat(NetherEmojiEngine.wordToCode("cried")).isEqualTo("1f62d")
        assertThat(NetherEmojiEngine.wordToCode("stars")).isEqualTo("2b50")
        assertThat(NetherEmojiEngine.wordToCode("dancing")).isEqualTo("1f483")
        assertThat(NetherEmojiEngine.wordToCode("dreams")).isEqualTo("1f4ab")
        assertThat(NetherEmojiEngine.wordToCode("lovers")).isEqualTo("2764")

        assertThat(NetherEmojiEngine.popSpring(0f)).isEqualTo(0f)
        val mid = (1..20).maxOf { NetherEmojiEngine.popSpring(it * 0.03f) }
        assertThat(mid).isGreaterThan(1.01f)
        assertThat(NetherEmojiEngine.popSpring(1.5f)).isEqualTo(1f)

        val rows = NetherAnimEasySpecial.packWallRows(listOf("we", "are", "unstoppable", "in", "fire"), wide = false)
        assertThat(rows).containsExactly(listOf(0, 1), listOf(2), listOf(3, 4)).inOrder()

        val s1 = NetherAnimShapes.buildWordShards(seed = 42, wordIdx = 0, aspect = 2.4f)
        val s2 = NetherAnimShapes.buildWordShards(seed = 42, wordIdx = 0, aspect = 2.4f)
        assertThat(s1.size).isGreaterThan(10)
        assertThat(s1.size).isEqualTo(s2.size)
        for (sh in s1) {
            assertThat(sh.polyX.size).isAtLeast(3)
            val norm = kotlin.math.hypot(sh.dirX, sh.dirY)
            assertThat(norm).isWithin(0.01f).of(1f)
        }
    }

    @Test
    fun scrollWrappingAndComfortDefaultsAreConsistent() {
        assertThat(LYRIC_PRECUE_LEAD_MS).isIn(35L..70L)
        val wrapped = NetherAnimEasySpecial.wrapScrollRows(
            wordWidths = floatArrayOf(80f, 110f, 95f, 120f, 90f),
            spaceWidth = 14f,
            maxWidth = 240f,
        )
        assertThat(wrapped).containsExactly(listOf(0, 1), listOf(2, 3), listOf(4)).inOrder()

        val wave = LyricsStyle.WAVE.toThemeSpec()
        val flow = LyricsStyle.FLOW.toThemeSpec()
        val halo = LyricsStyle.HALO.toThemeSpec()
        assertThat(wave.lineHeightMultiplier).isAtLeast(1.30f)
        assertThat(wave.blurFutureLines).isTrue()
        assertThat(wave.scrollAnchorFraction).isNotNull()
        assertThat(wave.scrollAnchorFraction!!).isWithin(0.04f).of(0.32f)
        assertThat(flow.inactiveScaleFalloff.last()).isAtLeast(0.76f)
        assertThat(halo.previousLineAlpha).isGreaterThan(0.15f)
    }
}
