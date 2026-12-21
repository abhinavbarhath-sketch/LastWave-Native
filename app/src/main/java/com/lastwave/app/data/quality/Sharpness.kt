package com.lastwave.app.data.quality

import java.security.MessageDigest
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Sharpest Lossless engines (pure, unit-tested like the rest of `data/quality`).
 *
 * "Sharp" here is measurable, never a sticker: effective (not container) bit
 * depth, dynamic range, a verified-source auction, a lossless lock policy, and
 * an integer-path integrity ledger. Callers supply measured PCM/stats; these
 * functions only judge numbers.
 */
object EffectiveBits {

    /**
     * Smallest step that explains every sampled float: for each candidate
     * depth (24 down to 8) all samples must be near-integer multiples of
     * 1/2^depth. A 16-bit master padded into a 24-bit container therefore
     * measures 16, however the file header claims otherwise. Returns null for
     * silence / too little signal. Caveat, stated in spec sheets: decoded
     * probes can sit below the true depth when a decoder dithers or downmixes,
     * so this is a floor the content demonstrably reaches, not a ceiling claim.
     */
    fun fromFloats(samples: FloatArray, maxSamples: Int = 262_144): Int? {
        if (samples.isEmpty()) return null
        val stride = (samples.size / maxSamples.coerceAtLeast(1)).coerceAtLeast(1)
        var anyNonZero = false
        for (bits in 24 downTo 8) {
            val scale = (1 shl bits).toDouble()
            var fits = true
            var i = 0
            while (i < samples.size) {
                val x = samples[i].toDouble()
                if (x != 0.0) {
                    anyNonZero = true
                    val scaled = x * scale
                    if (abs(scaled - scaled.roundToInt()) > 0.02) {
                        fits = false
                        break
                    }
                }
                i += stride
            }
            if (fits) return if (anyNonZero) bits else null
        }
        return null
    }

    /**
     * Exact form for integer PCM: effective depth = container depth minus the
     * common trailing-zero count. All-zero input returns null.
     */
    fun fromInts(samples: IntArray, containerBits: Int): Int? {
        if (samples.isEmpty() || containerBits <= 0) return null
        var minTrailing = containerBits
        var anyNonZero = false
        for (raw in samples) {
            if (raw == 0) continue
            anyNonZero = true
            val v = abs(raw.toLong())
            var tz = 0
            var t = v
            while (tz < containerBits && (t and 1L) == 0L) {
                tz++
                t = t shr 1
            }
            if (tz < minTrailing) minTrailing = tz
            if (minTrailing == 0) break
        }
        return if (anyNonZero) (containerBits - minTrailing).coerceIn(1, containerBits) else null
    }
}

data class DrResult(
    val peakDb: Double,
    val rmsDb: Double,
    /** Peak − RMS: how much life survived mastering. */
    val crestDb: Double,
    /** Short-term loudness spread (10th–95th percentile of block RMS), an LRA estimate. */
    val lraDb: Double,
    /** TT-style estimate: top-quintile block loudness minus bottom-quintile floor. */
    val drEstimateDb: Int,
)

/** Dynamic-range measurement over mono float PCM (block RMS distribution). */
object DynamicRange {

    fun analyze(samples: FloatArray, sampleRateHz: Int, blockSeconds: Int = 3): DrResult? {
        if (samples.size < 1024 || sampleRateHz <= 0) return null
        var peak = 0.0
        var sumSq = 0.0
        for (s in samples) {
            val a = abs(s.toDouble())
            if (a > peak) peak = a
            sumSq += s.toDouble() * s.toDouble()
        }
        if (peak <= 0.0) return null
        val overallRms = sqrt(sumSq / samples.size)
        val peakDb = 20 * log10(peak)
        val rmsDb = 20 * log10(overallRms.coerceAtLeast(1e-12))
        val blockFrames = (sampleRateHz * blockSeconds).coerceAtLeast(1024)
        val blocks = ArrayList<Double>()
        var start = 0
        while (start < samples.size) {
            val end = minOf(start + blockFrames, samples.size)
            if (end - start >= 1024) {
                var bSum = 0.0
                for (i in start until end) bSum += samples[i].toDouble() * samples[i].toDouble()
                val bRms = sqrt(bSum / (end - start))
                if (bRms > 1e-9) blocks += 20 * log10(bRms)
            }
            start = end
        }
        if (blocks.isEmpty()) return null
        val sorted = blocks.sorted()
        fun percentile(p: Double): Double {
            val idx = ((sorted.size - 1) * p).roundToInt().coerceIn(0, sorted.lastIndex)
            return sorted[idx]
        }
        val lra = percentile(0.95) - percentile(0.10)
        val quintile = maxOf(1, sorted.size / 5)
        val top = sorted.takeLast(quintile)
        val bottom = sorted.take(quintile)
        val dr = (top.average() - bottom.average()).roundToInt().coerceIn(0, 24)
        return DrResult(peakDb, rmsDb, peakDb - rmsDb, lra, dr)
    }
}

/** Same-master guard: duration within tolerance and no conflicting ISRC. */
object MasterGuard {
    const val DURATION_TOLERANCE_MS = 1_500L

    fun matches(
        expectedDurationMs: Long? = null,
        candidateDurationMs: Long? = null,
        expectedIsrc: String? = null,
        candidateIsrc: String? = null,
    ): Boolean {
        if (!expectedIsrc.isNullOrBlank() && !candidateIsrc.isNullOrBlank() &&
            !expectedIsrc.equals(candidateIsrc, ignoreCase = true)
        ) return false
        if (expectedDurationMs != null && candidateDurationMs != null &&
            expectedDurationMs > 0 && candidateDurationMs > 0 &&
            abs(expectedDurationMs - candidateDurationMs) > DURATION_TOLERANCE_MS
        ) return false
        return true
    }
}

data class AuctionCandidate(
    val sourceName: String,
    val tier: Int,
    val claimedBits: Int = 0,
    val claimedRateHz: Int = 0,
    /** Measured spectral cutoff; null = unmeasured. */
    val cutoffHz: Int? = null,
    /** Measured effective depth; null = unmeasured. */
    val effectiveBits: Int? = null,
    val durationMs: Long = 0,
    val expectedDurationMs: Long? = null,
    val masterMatch: Boolean = true,
    val isLosslessContainer: Boolean = true,
)

data class AuctionVerdict(
    val candidate: AuctionCandidate,
    val score: Int,
    val reasons: List<String>,
)

data class AuctionResult(
    /** Best first; the player takes [ranked].firstOrNull(). */
    val ranked: List<AuctionVerdict>,
    val summary: String,
) {
    val winner: AuctionCandidate? get() = ranked.firstOrNull()?.candidate
}

/**
 * Pre-play verification auction: every candidate is scored on *measured*
 * truth before anything is played, so a fake hi-res answer loses to a real
 * CD answer instead of winning by arriving first.
 */
object VerificationAuction {

    fun score(c: AuctionCandidate): AuctionVerdict {
        var score = QualityTiers.rank(c.tier).coerceAtLeast(0) * 4
        val reasons = ArrayList<String>()
        if (!c.isLosslessContainer) {
            score -= 60
            reasons += "lossy source in a lossless wrapper"
        }
        val honestCap = QualityTiers.maxTierForCutoff(c.cutoffHz)
        if (honestCap != null && QualityTiers.rank(c.tier) > QualityTiers.rank(honestCap)) {
            score -= 40
            reasons += "measures upsampled (~${SpectralTruth.formatKHz(c.cutoffHz ?: 0)})"
        } else if (c.cutoffHz != null && c.cutoffHz > 19_000) {
            score += 30
            reasons += "measured full-band"
        }
        val eff = c.effectiveBits
        if (eff != null && c.claimedBits > 0 && eff < c.claimedBits) {
            score -= 20
            reasons += "container ${c.claimedBits}-bit but ${eff}-bit content"
        } else if (eff != null && eff >= 24) {
            score += 15
            reasons += "true 24-bit content"
        }
        if (!c.masterMatch) {
            score -= 50
            reasons += "different master/edition than requested"
        } else if (c.expectedDurationMs != null && c.durationMs > 0 &&
            abs(c.durationMs - c.expectedDurationMs) > MasterGuard.DURATION_TOLERANCE_MS
        ) {
            score -= 30
            reasons += "duration differs from the requested recording"
        }
        if (reasons.isEmpty()) reasons += "matches its claimed tier"
        return AuctionVerdict(c, score, reasons)
    }

    fun run(candidates: List<AuctionCandidate>): AuctionResult {
        val ranked = candidates.map(::score).sortedWith(
            compareByDescending<AuctionVerdict> { it.score }
                .thenByDescending { QualityTiers.rank(it.candidate.tier) }
                .thenBy { it.candidate.sourceName },
        )
        val winner = ranked.firstOrNull()
        val summary = if (winner == null) {
            "No source answered."
        } else {
            val rejected = ranked.drop(1)
            buildString {
                append("Picked ${winner.candidate.sourceName} (score ${winner.score})")
                if (rejected.isNotEmpty()) {
                    append("; rejected ")
                    append(rejected.joinToString(", ") { v ->
                        "${v.candidate.sourceName}: ${v.reasons.first()}"
                    })
                }
                append(".")
            }
        }
        return AuctionResult(ranked, summary)
    }
}

enum class LockAction { PLAY, HOLD_AND_RERESOLVE, PLAY_AMBER }

/**
 * Lossless Lock policy: when on, a queue never silently falls back below CD
 * quality. The resolver holds and retries other sources first; only after
 * retries are exhausted does it play, flagged amber so the substitution is
 * visible instead of silent.
 */
object LosslessLock {
    fun decide(
        lockOn: Boolean,
        requestedTier: Int,
        resolvedTier: Int,
        retriesExhausted: Boolean = false,
    ): LockAction {
        if (!lockOn) return LockAction.PLAY
        val floor = QualityTiers.CD_LOSSLESS
        val meetsFloor = QualityTiers.rank(resolvedTier) >= QualityTiers.rank(floor)
        val wanted = QualityTiers.rank(requestedTier) >= QualityTiers.rank(floor)
        if (!wanted || meetsFloor) return LockAction.PLAY
        return if (retriesExhausted) LockAction.PLAY_AMBER else LockAction.HOLD_AND_RERESOLVE
    }
}

data class IntegrityInput(
    val resampled: Boolean = false,
    val clockFallbackResampled: Boolean = false,
    val appVolumeScaled: Boolean = false,
    val systemVolumeScaled: Boolean = false,
    val dspActive: Boolean = false,
    /** Deepest limiter gain reduction seen this session, as a positive dB amount. */
    val limiterMaxGrDb: Float = 0f,
    val underruns: Long = 0,
    val lossyFallback: Boolean = false,
    val checksFailed: Int = 0,
)

data class IntegrityResult(val score: Int, val grade: String, val penalties: List<String>)

/**
 * Integer-path ledger scoring: 100 minus named penalties. Every point taken
 * is listed, so the score is an audit trail, not a vibe.
 */
object IntegrityLedger {
    fun evaluate(i: IntegrityInput): IntegrityResult {
        var score = 100
        val penalties = ArrayList<String>()
        fun hit(points: Int, label: String) {
            score -= points
            penalties += "$label (-$points)"
        }
        if (i.lossyFallback) hit(30, "lossy fallback played")
        if (i.resampled) hit(25, "sample-rate conversion")
        if (i.clockFallbackResampled) hit(25, "DAC clock fallback resample")
        if (i.systemVolumeScaled) hit(10, "digital system-volume scaling")
        if (i.dspActive) hit(10, "DSP processing the signal")
        if (i.limiterMaxGrDb > 3f) hit(10, "limiter gain reduction > 3 dB")
        else if (i.limiterMaxGrDb > 0.5f) hit(5, "limiter gain reduction")
        if (i.appVolumeScaled) hit(5, "software volume scaling")
        if (i.underruns > 0) hit(minOf(15L, i.underruns * 3).toInt(), "engine underruns x${i.underruns}")
        if (i.checksFailed > 0) hit(i.checksFailed * 5, "failed signal-path checks x${i.checksFailed}")
        val clamped = score.coerceIn(0, 100)
        val grade = when {
            clamped >= 95 -> "A"
            clamped >= 88 -> "B"
            clamped >= 75 -> "C"
            clamped >= 60 -> "D"
            else -> "F"
        }
        return IntegrityResult(clamped, grade, penalties)
    }
}

/** Sharpness ranking for upgrade radar / library filters: measured truth beats tier labels. */
object SharpnessRank {
    fun score(
        tier: Int,
        cutoffHz: Int? = null,
        effectiveBits: Int? = null,
        claimedBits: Int = 0,
        drDb: Int? = null,
    ): Int {
        var s = QualityTiers.rank(tier).coerceAtLeast(0) * 3
        s += minOf(cutoffHz ?: 0, 24_000) / 1_000 * 2
        s += (effectiveBits ?: claimedBits) * 10
        if (effectiveBits != null && claimedBits > 0 && effectiveBits < claimedBits) s -= 20
        s += (drDb ?: 0).coerceIn(0, 20)
        return s
    }

    /** True when a recording is demonstrably full-band with honest depth. */
    fun isSharp(cutoffHz: Int?, effectiveBits: Int?, claimedBits: Int): Boolean {
        if (cutoffHz != null && cutoffHz <= 16_000) return false
        if (effectiveBits != null && claimedBits > 0 && effectiveBits < claimedBits) return false
        return true
    }
}

data class TrackSpecFields(
    val codec: String? = null,
    val claimedBits: Int = 0,
    val claimedRateHz: Int = 0,
    val effectiveBits: Int? = null,
    val cutoffHz: Int? = null,
    val bitrateKbps: Int? = null,
    val drDb: Int? = null,
    val integratedLufs: Float? = null,
    val truePeakDb: Float? = null,
    val durationMs: Long = 0,
    val replayGainPresent: Boolean? = null,
)

/** MediaInfo-grade spec sheet: measured values first, claims labelled as claims. */
object SpecSheet {
    fun lines(f: TrackSpecFields): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        f.codec?.takeIf { it.isNotBlank() }?.let { out += "Codec" to it }
        if (f.claimedBits > 0 && f.claimedRateHz > 0) {
            out += "Container" to "${f.claimedBits}-bit / ${formatRate(f.claimedRateHz)}"
        }
        val eff = f.effectiveBits
        if (eff != null) {
            val padded = f.claimedBits > 0 && eff < f.claimedBits
            out += "Effective depth" to if (padded) "$eff-bit (padded — container claims ${f.claimedBits})" else "$eff-bit measured"
        }
        f.cutoffHz?.let { out += "Measured bandwidth" to "~${SpectralTruth.formatKHz(it)} ceiling" }
        f.bitrateKbps?.let { out += "Bitrate" to "$it kbps measured" }
        f.drDb?.let { out += "Dynamic range" to "DR$it" }
        f.integratedLufs?.let { out += "Integrated loudness" to String.format(Locale.ROOT, "%.1f LUFS", it) }
        f.truePeakDb?.let { out += "True peak" to String.format(Locale.ROOT, "%.1f dBTP", it) }
        if (f.durationMs > 0) out += "Duration" to formatDuration(f.durationMs)
        f.replayGainPresent?.let { out += "ReplayGain tags" to if (it) "present" else "absent" }
        return out
    }

    fun formatRate(hz: Int): String = when {
        hz % 1000 == 0 -> "${hz / 1000} kHz"
        else -> String.format(Locale.ROOT, "%.1f kHz", hz / 1000.0)
    }

    fun formatDuration(ms: Long): String {
        val totalSec = ms / 1000
        val m = totalSec / 60
        val s = totalSec % 60
        return "$m:%02d".format(s, m).let { parts -> if (m >= 60) "${m / 60}:${parts}" else parts }
    }
}

/** AccurateRip-style integrity log: one `path=sha256` line per file. */
object FfpLog {
    fun build(entries: List<Pair<String, String>>): String = buildString {
        append("LastWave integrity log\n")
        for ((path, hash) in entries.sortedBy { it.first }) {
            append(path).append("=").append(hash.lowercase()).append("\n")
        }
    }

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
}

/** Level-match helper for blind ABX: gain that brings B to A's measured RMS. */
object LevelMatch {
    fun gainDbToMatch(rmsA: Double, rmsB: Double, maxAbsDb: Double = 12.0): Double {
        if (rmsA <= 0 || rmsB <= 0) return 0.0
        return (20 * log10(rmsA / rmsB)).coerceIn(-maxAbsDb, maxAbsDb)
    }
}
