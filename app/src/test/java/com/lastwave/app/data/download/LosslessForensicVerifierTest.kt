package com.lastwave.app.data.download

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class LosslessForensicVerifierTest {

    private val flacHeader = byteArrayOf('f'.code.toByte(), 'L'.code.toByte(), 'a'.code.toByte(), 'C'.code.toByte(), 0, 0, 0, 34)

    /** Builds deterministic multi-tone PCM spanning from [lowHz] up to [maxHz]. */
    private fun multiTonePcm(
        sampleRateHz: Int,
        numSamples: Int,
        maxHz: Double,
    ): FloatArray {
        val freqs = listOf(1000.0, 2500.0, 4000.0, 8000.0, 12000.0, 15000.0, 17500.0, 19500.0, 21000.0, 21800.0, 24000.0, 28000.0)
            .filter { it <= maxHz && it < sampleRateHz / 2.0 }
        val scale = if (freqs.isEmpty()) 0f else 0.7f / freqs.size.toFloat()
        return FloatArray(numSamples) { n ->
            var sum = 0.0
            for (f in freqs) {
                sum += sin(2.0 * PI * f * n / sampleRateHz)
            }
            (sum * scale).toFloat()
        }
    }

    @Test
    fun `html error bytes disguised as flac return CORRUPT_OR_TRUNCATED`() {
        val html = "<!DOCTYPE html><html><body>403 Forbidden</body></html>".toByteArray()
        val report = LosslessForensicVerifier.verify(
            headerBytes = html,
            pcmSamples = FloatArray(0),
            sampleRateHz = 44_100,
            statedBitDepth = 16,
            actualDurationMs = 180_000L,
            expectedDurationMs = 180_000L,
        )
        assertThat(report.verdict).isEqualTo(ForensicVerdict.CORRUPT_OR_TRUNCATED)
        assertThat(report.isRetryableFailure).isTrue()
    }

    @Test
    fun `duration mismatch over 6s returns TRACK_MISMATCH`() {
        val report = LosslessForensicVerifier.verify(
            headerBytes = flacHeader,
            pcmSamples = FloatArray(4096),
            sampleRateHz = 44_100,
            statedBitDepth = 16,
            actualDurationMs = 200_000L,
            expectedDurationMs = 180_000L,
        )
        assertThat(report.verdict).isEqualTo(ForensicVerdict.TRACK_MISMATCH)
        assertThat(report.isRetryableFailure).isTrue()
    }

    @Test
    fun `encrypted module offline skips spectral verification`() {
        val report = LosslessForensicVerifier.verify(
            headerBytes = ByteArray(0),
            pcmSamples = FloatArray(0),
            sampleRateHz = 0,
            statedBitDepth = 0,
            actualDurationMs = 0L,
            expectedDurationMs = null,
            isEncryptedModuleOffline = true,
        )
        assertThat(report.verdict).isEqualTo(ForensicVerdict.ENCRYPTED_MODULE_OFFLINE)
        assertThat(report.isRetryableFailure).isFalse()
    }

    @Test
    fun `zero padded 16bit inside 24bit 96kHz returns LIKELY_CD_UPSAMPLED`() {
        val pcmFloat = multiTonePcm(sampleRateHz = 96_000, numSamples = 16_384, maxHz = 21_500.0)
        // Simulate 16-bit samples shifted left by 8 bits (bottom 8 bits all zero).
        val padded24 = IntArray(4096) { i -> ((pcmFloat[i] * 32_000f).toInt()) shl 8 }

        val report = LosslessForensicVerifier.verify(
            headerBytes = flacHeader,
            pcmSamples = pcmFloat,
            sampleRateHz = 96_000,
            statedBitDepth = 24,
            actualDurationMs = 180_000L,
            expectedDurationMs = 180_000L,
            pcm24IntSamples = padded24,
        )
        assertThat(report.verdict).isEqualTo(ForensicVerdict.LIKELY_CD_UPSAMPLED)
        assertThat(report.isPadded24Bit).isTrue()
        assertThat(report.effectiveBits).isEqualTo(16)
    }

    @Test
    fun `low passed 16kHz signal returns LIKELY_FAKE_LOSSY`() {
        val pcm = multiTonePcm(sampleRateHz = 44_100, numSamples = 16_384, maxHz = 15_500.0)
        val report = LosslessForensicVerifier.verify(
            headerBytes = flacHeader,
            pcmSamples = pcm,
            sampleRateHz = 44_100,
            statedBitDepth = 16,
            actualDurationMs = 180_000L,
            expectedDurationMs = 180_000L,
        )
        assertThat(report.verdict).isEqualTo(ForensicVerdict.LIKELY_FAKE_LOSSY)
        assertThat(report.isRetryableFailure).isTrue()
    }

    @Test
    fun `full band 44k1 signal to 21k8Hz returns VERIFIED_LOSSLESS`() {
        val pcm = multiTonePcm(sampleRateHz = 44_100, numSamples = 16_384, maxHz = 21_800.0)
        val report = LosslessForensicVerifier.verify(
            headerBytes = flacHeader,
            pcmSamples = pcm,
            sampleRateHz = 44_100,
            statedBitDepth = 16,
            actualDurationMs = 180_000L,
            expectedDurationMs = 180_000L,
        )
        assertThat(report.verdict).isEqualTo(ForensicVerdict.VERIFIED_LOSSLESS)
    }

    @Test
    fun `download waterfall rejects bad sources, caps at maxAttempts, and respects lossy fallback`() {
        val candidates = listOf(
            DownloadCandidate("lossy1", "t1", isLossless = false, priorityOrder = 0),
            DownloadCandidate("p1", "t1", isLossless = true, priorityOrder = 1),
            DownloadCandidate("p1", "t1", isLossless = true, priorityOrder = 2), // duplicate
            DownloadCandidate("p2", "t1", isLossless = true, priorityOrder = 3),
            DownloadCandidate("p3", "t1", isLossless = true, priorityOrder = 4),
            DownloadCandidate("p4", "t1", isLossless = true, priorityOrder = 5),
            DownloadCandidate("p5", "t1", isLossless = true, priorityOrder = 6),
        )

        val strict = DownloadWaterfallState(candidates, allowLossyFallback = false, maxAttempts = 4)
        val first = strict.nextCandidate()!!
        assertThat(first.providerId).isEqualTo("p1")
        strict.reject(first)
        assertThat(strict.isRejected(first)).isTrue()
        assertThat(strict.nextCandidate()!!.providerId).isEqualTo("p2")
        assertThat(strict.nextCandidate()!!.providerId).isEqualTo("p3")
        assertThat(strict.nextCandidate()!!.providerId).isEqualTo("p4")
        assertThat(strict.nextCandidate()).isNull() // capped at 4

        val onlyLossy = listOf(DownloadCandidate("lossy1", "t1", isLossless = false, priorityOrder = 0))
        assertThat(DownloadWaterfallState(onlyLossy, allowLossyFallback = false).nextCandidate()).isNull()
        assertThat(DownloadWaterfallState(onlyLossy, allowLossyFallback = true).nextCandidate()?.providerId).isEqualTo("lossy1")
    }
}
