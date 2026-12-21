package com.lastwave.app.data.download

import com.google.common.truth.Truth.assertThat
import com.lastwave.app.data.local.DOWNLOAD_QUALITY_BEST_AVAILABLE
import com.lastwave.app.data.local.DOWNLOAD_QUALITY_SELECT_AT_DOWNLOAD_TIME
import com.lastwave.app.data.lossless.LosslessMusicApi
import org.junit.Test
import java.io.ByteArrayInputStream
import kotlin.math.PI
import kotlin.math.sin

class DownloadQualityAndFlacCheckTest {

    @Test
    fun `best available selects max hi-res and flags best-available fallback`() {
        val (tier, isBest) = TrackDownloadManager.resolveRequestedDownloadQuality(
            qualityOverride = null,
            configuredQuality = DOWNLOAD_QUALITY_BEST_AVAILABLE,
        )
        assertThat(tier).isEqualTo(LosslessMusicApi.QUALITY_MAX_HI_RES)
        assertThat(isBest).isTrue()

        val attemptOrder = LosslessMusicApi.getQualityAttemptOrder(tier)
        assertThat(attemptOrder).containsExactly(
            LosslessMusicApi.QUALITY_MAX_HI_RES,
            LosslessMusicApi.QUALITY_HI_RES_96,
            LosslessMusicApi.QUALITY_CD_LOSSLESS,
            LosslessMusicApi.QUALITY_MP3_320,
        ).inOrder()
    }

    @Test
    fun `explicit per-track override takes precedence over select-at-download-time`() {
        val (tier, isBest) = TrackDownloadManager.resolveRequestedDownloadQuality(
            qualityOverride = LosslessMusicApi.QUALITY_CD_LOSSLESS,
            configuredQuality = DOWNLOAD_QUALITY_SELECT_AT_DOWNLOAD_TIME,
        )
        assertThat(tier).isEqualTo(LosslessMusicApi.QUALITY_CD_LOSSLESS)
        assertThat(isBest).isFalse()
    }

    @Test
    fun `parseFlacStreamInfo extracts sample rate, channels, bits per sample and MD5`() {
        // Minimal valid fLaC + STREAMINFO (34 bytes) for 44100 Hz, 2ch, 16-bit
        val bytes = ByteArray(4 + 4 + 34)
        bytes[0] = 'f'.code.toByte()
        bytes[1] = 'L'.code.toByte()
        bytes[2] = 'a'.code.toByte()
        bytes[3] = 'C'.code.toByte()
        bytes[4] = 0x80.toByte() // last metadata block = true, type = 0 (STREAMINFO)
        bytes[5] = 0x00; bytes[6] = 0x00; bytes[7] = 34
        // STREAMINFO starts at index 8; bytes 18..21 encode sampleRate (20 bits), ch-1 (3 bits), bps-1 (5 bits)
        // 44100 = 0x0AC44 -> b10=0x0A, b11=0xC4, b12 top nibble=0x4
        // 2ch -> ch-1 = 1 -> bits 3..1 = 001 -> 0x02; 16-bit -> bps-1 = 15 = 0x0F -> bit0=0, b13 top nibble=0xF
        bytes[18] = 0x0A.toByte()
        bytes[19] = 0xC4.toByte()
        bytes[20] = 0x42.toByte()
        bytes[21] = 0xF0.toByte()
        bytes[26] = 0xAB.toByte() // non-zero MD5 byte

        val parsed = FlacQualityChecker.parseFlacStreamInfo(ByteArrayInputStream(bytes))
        assertThat(parsed).isNotNull()
        assertThat(parsed!!.sampleRateHz).isEqualTo(44_100)
        assertThat(parsed.channels).isEqualTo(2)
        assertThat(parsed.bitsPerSample).isEqualTo(16)
        assertThat(parsed.hasNonZeroMd5).isTrue()
    }

    @Test
    fun `spectral analyzer verifies full-band 44_1kHz audio as lossless`() {
        val sr = 44_100
        val n = sr * 2
        val samples = FloatArray(n) { i ->
            val t = i.toDouble() / sr
            (0.35 * sin(2 * PI * 3000.0 * t) +
                0.20 * sin(2 * PI * 14000.0 * t) +
                0.15 * sin(2 * PI * 21000.0 * t)).toFloat()
        }
        val (verdict, cutoff) = FlacQualityChecker.analyzePcmSamples(samples, sr)
        assertThat(verdict).isEqualTo(FlacVerdict.VERIFIED_LOSSLESS)
        assertThat(cutoff).isNull()
    }

    @Test
    fun `spectral analyzer flags sharp 16kHz cutoff as suspected fake lossless`() {
        val sr = 44_100
        val n = sr * 2
        val samples = FloatArray(n) { i ->
            val t = i.toDouble() / sr
            // Strong energy below 16 kHz (3 kHz + 15 kHz) and zero energy above 16 kHz
            (0.35 * sin(2 * PI * 3000.0 * t) +
                0.25 * sin(2 * PI * 15000.0 * t)).toFloat()
        }
        val (verdict, cutoff) = FlacQualityChecker.analyzePcmSamples(samples, sr)
        assertThat(verdict).isEqualTo(FlacVerdict.SUSPECTED_FAKE_LOSSLESS)
        assertThat(cutoff).isNotNull()
        assertThat(cutoff!!).isWithin(1.5f).of(16.0f)
    }

    @Test
    fun `spectral analyzer flags sharp 20kHz cutoff as suspected fake lossless`() {
        val sr = 44_100
        val n = sr * 2
        val samples = FloatArray(n) { i ->
            val t = i.toDouble() / sr
            (0.35 * sin(2 * PI * 3000.0 * t) +
                0.25 * sin(2 * PI * 19000.0 * t)).toFloat()
        }
        val (verdict, cutoff) = FlacQualityChecker.analyzePcmSamples(samples, sr)
        assertThat(verdict).isEqualTo(FlacVerdict.SUSPECTED_FAKE_LOSSLESS)
        assertThat(cutoff).isNotNull()
        assertThat(cutoff!!).isWithin(1.5f).of(20.0f)
    }

    @Test
    fun `redownload loop guard detects identical hash or identical cutoff`() {
        val report = FlacQualityReport(
            trackKey = "k",
            verdict = FlacVerdict.SUSPECTED_FAKE_LOSSLESS,
            cutoffKhz = 16.0f,
            sampleRateHz = 44_100,
            bitsPerSample = 16,
            hasValidStreamInfo = true,
            hasMd5 = true,
            fileSha256 = "abc123",
        )
        assertThat(
            RedownloadLoopGuard.isSameSourceFileAfterRedownload("abc123", 16.0f, report),
        ).isTrue()
        assertThat(
            RedownloadLoopGuard.isSameSourceFileAfterRedownload("different_hash", 16.0f, report),
        ).isFalse()
    }
}
