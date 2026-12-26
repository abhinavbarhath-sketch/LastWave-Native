package com.lastwave.app.data.download

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.roundToInt

/**
 * Honest forensic verdict for a staged download.
 * Never claims mathematical certainty — reflects measured container, duration,
 * effective bit depth, and spectral evidence.
 */
enum class ForensicVerdict {
    VERIFIED_HIRES,
    VERIFIED_LOSSLESS,
    LIKELY_CD_UPSAMPLED,
    LIKELY_FAKE_LOSSY,
    CORRUPT_OR_TRUNCATED,
    TRACK_MISMATCH,
    LOSSY_FALLBACK,
    ENCRYPTED_MODULE_OFFLINE,
}

enum class DownloadQualityProfile {
    HIRES_LOSSLESS_24BIT,
    CD_LOSSLESS_16BIT,
    DATA_SAVER_LOSSY,
}

data class ForensicReport(
    val verdict: ForensicVerdict,
    val contentCeilingHz: Int?,
    val effectiveBits: Int?,
    val isPadded24Bit: Boolean = false,
    val lufs: Float? = null,
    val truePeakDbtp: Float? = null,
    val reason: String,
    val acoustiQScore: Int? = null,
) {
    val isRetryableFailure: Boolean
        get() = verdict == ForensicVerdict.LIKELY_FAKE_LOSSY ||
            verdict == ForensicVerdict.CORRUPT_OR_TRUNCATED ||
            verdict == ForensicVerdict.TRACK_MISMATCH
}

/**
 * Bounded source-priority waterfall for track downloads.
 * Deduplicates (providerId, trackId), rejects bad sources for the current job,
 * stops at [maxAttempts], and respects [allowLossyFallback] (default false).
 */
data class DownloadCandidate(
    val providerId: String,
    val trackId: String,
    val isLossless: Boolean,
    val priorityOrder: Int,
)

class DownloadWaterfallState(
    candidates: List<DownloadCandidate>,
    val allowLossyFallback: Boolean = false,
    val maxAttempts: Int = 4,
) {
    private val ordered: List<DownloadCandidate> = candidates
        .distinctBy { it.providerId to it.trackId }
        .sortedWith(compareBy<DownloadCandidate> { !it.isLossless }.thenBy { it.priorityOrder })
    private val rejected = linkedSetOf<Pair<String, String>>()
    private val attempted = linkedSetOf<Pair<String, String>>()
    var attempts: Int = 0
        private set

    fun nextCandidate(): DownloadCandidate? {
        if (attempts >= maxAttempts) return null
        val candidate = ordered.firstOrNull { c ->
            val key = c.providerId to c.trackId
            key !in rejected && key !in attempted && (c.isLossless || allowLossyFallback)
        } ?: return null
        attempted += (candidate.providerId to candidate.trackId)
        attempts++
        return candidate
    }

    fun reject(candidate: DownloadCandidate) {
        rejected += (candidate.providerId to candidate.trackId)
    }

    fun isRejected(candidate: DownloadCandidate): Boolean =
        (candidate.providerId to candidate.trackId) in rejected
}

object LosslessForensicVerifier {

    const val DURATION_MISMATCH_THRESHOLD_MS = 6_000L
    const val PADDED_24BIT_ZERO_RATIO = 0.999
    const val HIRES_ULTRASONIC_HZ = 22_500
    const val LOSSLESS_CEILING_MIN_HZ = 20_000
    const val FAKE_LOSSY_CEILING_MAX_HZ = 18_500

    /** True if header bytes match a known real audio container (FLAC, MP4/ALAC, Ogg). */
    fun hasValidAudioMagic(header: ByteArray): Boolean {
        if (header.size < 4) return false
        val isFlac = header[0] == 'f'.code.toByte() &&
            header[1] == 'L'.code.toByte() &&
            header[2] == 'a'.code.toByte() &&
            header[3] == 'C'.code.toByte()
        val isOgg = header[0] == 'O'.code.toByte() &&
            header[1] == 'g'.code.toByte() &&
            header[2] == 'g'.code.toByte() &&
            header[3] == 'S'.code.toByte()
        val isMp4 = header.size >= 8 &&
            header[4] == 'f'.code.toByte() &&
            header[5] == 't'.code.toByte() &&
            header[6] == 'y'.code.toByte() &&
            header[7] == 'p'.code.toByte()
        return isFlac || isOgg || isMp4
    }

    /** True when raw header bytes look like an HTML/JSON error payload disguised as audio. */
    fun looksLikeTextErrorPayload(header: ByteArray): Boolean {
        if (header.isEmpty()) return true
        val prefix = header.copyOfRange(0, minOf(header.size, 64))
            .decodeToString()
            .trimStart()
            .lowercase()
        return prefix.startsWith("<!doctype") ||
            prefix.startsWith("<html") ||
            prefix.startsWith("{") ||
            prefix.startsWith("error")
    }

    /**
     * Checks 24-bit integer PCM samples (signed, right-aligned in Int) for zero-padded
     * 16-bit shells (>99.9% of non-silent samples have bottom 8 bits equal to zero).
     */
    fun isZeroPadded24Bit(pcm24Samples: IntArray): Boolean {
        var nonSilent = 0
        var zeroLowByte = 0
        for (s in pcm24Samples) {
            if (s == 0) continue
            nonSilent++
            if ((s and 0xFF) == 0) zeroLowByte++
        }
        if (nonSilent < 64) return false
        return zeroLowByte.toDouble() / nonSilent.toDouble() >= PADDED_24BIT_ZERO_RATIO
    }

    /** Estimates sample peak in dBTP (conservative lower bound without oversampling). */
    fun computePeakDbtp(samples: FloatArray): Float? {
        if (samples.isEmpty()) return null
        var maxAbs = 0f
        for (s in samples) {
            val a = abs(s)
            if (a > maxAbs) maxAbs = a
        }
        return if (maxAbs <= 1e-6f) -120f else (20.0 * log10(maxAbs.toDouble())).toFloat()
    }

    /**
     * Evaluates a staged download using container magic, duration match, optional 24-bit
     * zero-padding ratio, and Welch PSD spectral analysis via [AcoustiQForensics].
     */
    fun verify(
        headerBytes: ByteArray,
        pcmSamples: FloatArray,
        sampleRateHz: Int,
        statedBitDepth: Int,
        actualDurationMs: Long,
        expectedDurationMs: Long?,
        isEncryptedModuleOffline: Boolean = false,
        isLossyFallback: Boolean = false,
        pcm24IntSamples: IntArray? = null,
    ): ForensicReport {
        if (isEncryptedModuleOffline) {
            return ForensicReport(
                verdict = ForensicVerdict.ENCRYPTED_MODULE_OFFLINE,
                contentCeilingHz = null,
                effectiveBits = null,
                reason = "DRM/encrypted offline media; PCM spectral analysis skipped",
            )
        }
        if (looksLikeTextErrorPayload(headerBytes) || !hasValidAudioMagic(headerBytes)) {
            return ForensicReport(
                verdict = ForensicVerdict.CORRUPT_OR_TRUNCATED,
                contentCeilingHz = null,
                effectiveBits = null,
                reason = "Invalid or truncated audio container header",
            )
        }
        if (expectedDurationMs != null && expectedDurationMs > 0L && actualDurationMs > 0L) {
            val delta = abs(actualDurationMs - expectedDurationMs)
            if (delta > DURATION_MISMATCH_THRESHOLD_MS) {
                return ForensicReport(
                    verdict = ForensicVerdict.TRACK_MISMATCH,
                    contentCeilingHz = null,
                    effectiveBits = null,
                    reason = "Duration mismatch: actual ${actualDurationMs}ms vs expected ${expectedDurationMs}ms",
                )
            }
        }
        if (isLossyFallback) {
            return ForensicReport(
                verdict = ForensicVerdict.LOSSY_FALLBACK,
                contentCeilingHz = null,
                effectiveBits = null,
                truePeakDbtp = computePeakDbtp(pcmSamples),
                reason = "Non-lossless fallback enabled by user",
            )
        }
        if (pcmSamples.size < AcoustiQForensics.FFT_SIZE || sampleRateHz <= 0) {
            return ForensicReport(
                verdict = ForensicVerdict.CORRUPT_OR_TRUNCATED,
                contentCeilingHz = null,
                effectiveBits = null,
                reason = "Insufficient decoded PCM frames for verification",
            )
        }

        val padded24 = statedBitDepth >= 24 && pcm24IntSamples != null && isZeroPadded24Bit(pcm24IntSamples)
        val analysis = AcoustiQForensics.analyzePcm(
            rawSamples = pcmSamples,
            sampleRate = sampleRateHz,
            statedBitDepth = statedBitDepth,
            isFake24 = padded24,
        )
        val ceilingHz = (analysis.cutoffKhz * 1000.0).roundToInt()
        val effectiveBits = when {
            padded24 -> 16
            statedBitDepth >= 24 -> 24
            else -> statedBitDepth.coerceAtLeast(16)
        }
        val peakDbtp = computePeakDbtp(pcmSamples)

        return when {
            ceilingHz <= FAKE_LOSSY_CEILING_MAX_HZ && analysis.slopeDropDb >= 10.0 -> ForensicReport(
                verdict = ForensicVerdict.LIKELY_FAKE_LOSSY,
                contentCeilingHz = ceilingHz,
                effectiveBits = effectiveBits,
                isPadded24Bit = padded24,
                truePeakDbtp = peakDbtp,
                acoustiQScore = analysis.purityScore,
                reason = "Sharp spectral shelf at ~${ceilingHz} Hz (likely lossy transcode)",
            )
            padded24 || (sampleRateHz >= 88_200 && ceilingHz <= HIRES_ULTRASONIC_HZ) -> ForensicReport(
                verdict = ForensicVerdict.LIKELY_CD_UPSAMPLED,
                contentCeilingHz = ceilingHz,
                effectiveBits = if (padded24) 16 else effectiveBits,
                isPadded24Bit = padded24,
                truePeakDbtp = peakDbtp,
                acoustiQScore = analysis.purityScore,
                reason = if (padded24) {
                    "Zero-padded 16-bit audio inside a 24-bit container"
                } else {
                    "CD-band ceiling (~${ceilingHz} Hz) inside a ${sampleRateHz} Hz Hi-Res container"
                },
            )
            sampleRateHz >= 88_200 && statedBitDepth >= 24 && ceilingHz > HIRES_ULTRASONIC_HZ -> ForensicReport(
                verdict = ForensicVerdict.VERIFIED_HIRES,
                contentCeilingHz = ceilingHz,
                effectiveBits = effectiveBits,
                truePeakDbtp = peakDbtp,
                acoustiQScore = analysis.purityScore,
                reason = "Coherent ultrasonic energy above 22.5 kHz in 24-bit/${sampleRateHz} Hz file",
            )
            ceilingHz >= LOSSLESS_CEILING_MIN_HZ -> ForensicReport(
                verdict = ForensicVerdict.VERIFIED_LOSSLESS,
                contentCeilingHz = ceilingHz,
                effectiveBits = effectiveBits,
                truePeakDbtp = peakDbtp,
                acoustiQScore = analysis.purityScore,
                reason = "Full-band lossless energy extending to ~${ceilingHz} Hz",
            )
            else -> ForensicReport(
                verdict = ForensicVerdict.LIKELY_FAKE_LOSSY,
                contentCeilingHz = ceilingHz,
                effectiveBits = effectiveBits,
                isPadded24Bit = padded24,
                truePeakDbtp = peakDbtp,
                acoustiQScore = analysis.purityScore,
                reason = "Band-limited ceiling at ~${ceilingHz} Hz",
            )
        }
    }
}
