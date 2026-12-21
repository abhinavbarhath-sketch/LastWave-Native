package com.lastwave.app.data.download

import com.google.common.truth.Truth.assertThat
import com.lastwave.app.data.local.db.DownloadedTrackEntity
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

class AcoustiQIntegrationTest {

    @Test
    fun `stft engine verifies full-band audio and builds 96x96 spectrogram`() {
        val sr = 44_100
        val rng = Random(42)
        val samples = FloatArray(sr * 2) { i ->
            val t = i.toDouble() / sr
            (0.25 * sin(2 * PI * 3000.0 * t) +
                0.15 * sin(2 * PI * 14000.0 * t) +
                0.12 * sin(2 * PI * 21200.0 * t) +
                0.02 * (rng.nextDouble() * 2.0 - 1.0)).toFloat()
        }
        val result = AcoustiQForensics.analyzePcm(samples, sr, statedBitDepth = 16, isFake24 = false)
        assertThat(result.status).isEqualTo(AcoustiQVerdictKind.GENUINE)
        assertThat(result.purityScore).isAtLeast(80)
        assertThat(result.spectrogramMatrix).hasSize(AcoustiQForensics.SPECTROGRAM_COLS)
        assertThat(result.spectrogramMatrix.first()).hasSize(AcoustiQForensics.SPECTROGRAM_ROWS)
        assertThat(result.spectrumBands).hasSize(128)
    }

    @Test
    fun `stft engine flags 16kHz shelf and zero-padded 24-bit as FAKE`() {
        val sr = 44_100
        val samples = FloatArray(sr * 2) { i ->
            val t = i.toDouble() / sr
            (0.35 * sin(2 * PI * 3000.0 * t) +
                0.25 * sin(2 * PI * 15000.0 * t)).toFloat()
        }
        val cut = AcoustiQForensics.analyzePcm(samples, sr, statedBitDepth = 16, isFake24 = false)
        assertThat(cut.status).isEqualTo(AcoustiQVerdictKind.FAKE)
        assertThat(cut.cutoffKhz).isWithin(1.5).of(15.5)

        val fake24 = AcoustiQForensics.analyzePcm(samples, sr, statedBitDepth = 24, isFake24 = true)
        assertThat(fake24.status).isEqualTo(AcoustiQVerdictKind.FAKE)
        assertThat(fake24.isFake24).isTrue()
        assertThat(fake24.verdict).contains("Zero-Padded 24-bit")
    }

    @Test
    fun `stft engine flags Hi-Res audio with cutoff below 22_5 kHz as FAKE`() {
        val sr = 96_000
        val samples = FloatArray(sr) { i ->
            val t = i.toDouble() / sr
            (0.30 * sin(2 * PI * 3000.0 * t) +
                0.20 * sin(2 * PI * 20000.0 * t)).toFloat()
        }
        val res = AcoustiQForensics.analyzePcm(samples, sr, statedBitDepth = 24, isFake24 = false)
        assertThat(res.status).isEqualTo(AcoustiQVerdictKind.FAKE)
        assertThat(res.purityScore).isAtMost(30)
    }

    @Test
    fun `lsb entropy detector catches zero-padded 24-bit and accepts uniform 24-bit`() {
        val padded = IntArray(256).also { it[0] = 1000 }
        assertThat(AcoustiQForensics.isLowByteEntropyPadded(24, padded, 1000)).isTrue()
        assertThat(AcoustiQForensics.isLowByteEntropyPadded(16, padded, 1000)).isFalse()

        val uniform = IntArray(256) { 10 }
        assertThat(AcoustiQForensics.isLowByteEntropyPadded(24, uniform, 2560)).isFalse()
    }

    @Test
    fun `csv parser reads exact AcoustiQ audit columns including quoted commas and BOM`() {
        val csv = "\uFEFFTitle,Artist,Album,Format,Sample Rate Hz,Bit Depth,True Depth,Score %,Verdict,Cutoff kHz,Scan Mode,Audio MD5,Path\r\n" +
            "\"Song, \"\"One\"\"\",\"Artist A\",\"Album X\",\"FLAC\",44100,16,16,28,\"FAKE\",15.8,\"Quick Scan\",\"0123456789abcdef0123456789abcdef\",\"/storage/emulated/0/Music/one.flac\"\r\n" +
            "\"Song Two\",\"Artist B\",\"Album Y\",\"FLAC\",44100,16,16,61,\"SUSPICIOUS\",18.2,\"Full Scan\",\"\",\"/storage/emulated/0/Music/two.flac\"\r\n" +
            "\"Song Three\",\"Artist C\",\"Album Z\",\"FLAC\",96000,24,24,96,\"GENUINE\",,\"Full Scan\",\"fedcba9876543210fedcba9876543210\",\"/storage/emulated/0/Music/three.flac\"\r\n"

        val parsed = AcoustiQCsvParser.parse(csv)
        assertThat(parsed).hasSize(3)
        assertThat(parsed[0].title).isEqualTo("Song, \"One\"")
        assertThat(parsed[0].verdictKind).isEqualTo(AcoustiQVerdictKind.FAKE)
        assertThat(parsed[0].cutoffKhz).isWithin(0.01f).of(15.8f)
        assertThat(parsed[0].audioMd5).isEqualTo("0123456789abcdef0123456789abcdef")
        assertThat(parsed[1].verdictKind).isEqualTo(AcoustiQVerdictKind.SUSPICIOUS)
        assertThat(parsed[2].verdictKind).isEqualTo(AcoustiQVerdictKind.GENUINE)
        assertThat(parsed[2].cutoffKhz).isNull()
    }

    @Test
    fun `matcher prioritizes path then MD5 then normalized metadata and defaults to FAKE only`() {
        val byPath = DownloadedTrackEntity(id = 1, trackKey = "k1", title = "A", artist = "X", filePath = "/music/a.flac", isLossless = true)
        val byMd5 = DownloadedTrackEntity(id = 2, trackKey = "k2", title = "B", artist = "Y", filePath = "/music/b_renamed.flac", isLossless = true)
        val byMeta = DownloadedTrackEntity(id = 3, trackKey = "k3", title = "My Song (Remastered)", artist = "Band feat. Guest", filePath = "/music/c.flac", isLossless = true)
        val checks = mapOf(
            "k2" to StoredFlacCheck(verdict = "VERIFIED_LOSSLESS", audioMd5 = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"),
        )
        val entries = listOf(
            AcoustiQAuditEntry(title = "Wrong", artist = "Wrong", filePath = "/music/a.flac", verdictKind = AcoustiQVerdictKind.FAKE),
            AcoustiQAuditEntry(title = "Other", artist = "Other", filePath = "/other/b.flac", audioMd5 = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", verdictKind = AcoustiQVerdictKind.SUSPICIOUS),
            AcoustiQAuditEntry(title = "My Song", artist = "Band", filePath = "/other/c.flac", verdictKind = AcoustiQVerdictKind.FAKE),
            AcoustiQAuditEntry(title = "External", artist = "Local", filePath = "/sdcard/ext.flac", verdictKind = AcoustiQVerdictKind.FAKE),
        )

        val matched = AcoustiQMatcher.matchEntries(entries, listOf(byPath, byMd5, byMeta), checks)
        assertThat(matched[0].matchMethod).isEqualTo(AcoustiQMatchMethod.PATH)
        assertThat(matched[0].matchedTrack).isEqualTo(byPath)
        assertThat(matched[1].matchMethod).isEqualTo(AcoustiQMatchMethod.MD5)
        assertThat(matched[1].matchedTrack).isEqualTo(byMd5)
        assertThat(matched[2].matchMethod).isEqualTo(AcoustiQMatchMethod.METADATA)
        assertThat(matched[2].matchedTrack).isEqualTo(byMeta)
        assertThat(matched[3].matchedTrack).isNull()

        val defaultSelected = AcoustiQMatcher.defaultSelectedKeys(matched, includeSuspicious = false)
        assertThat(defaultSelected).hasSize(3)
        assertThat(defaultSelected).doesNotContain(entries[1].stableKey)

        val withSuspect = AcoustiQMatcher.defaultSelectedKeys(matched, includeSuspicious = true)
        assertThat(withSuspect).hasSize(4)
    }
}
