package com.lastwave.app.data.quality

import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Decoded-PCM fingerprint (feature 11): a loudness-envelope signature of the
 * actual sound, so the same recording downloaded from YouTube and from an
 * addon collapses to one file even when every metadata tag differs.
 *
 * Each 250 ms window becomes one integer: RMS level in dB quantized to
 * 0.5 dB steps. Gain differences (a louder remaster/codec pass) shift all
 * windows by one constant, which [similarity] removes before comparing.
 */
object PcmFingerprint {

    const val WINDOW_MS = 250

    /** Sentinel for silent windows (kept, so silence-heavy intros still align). */
    const val SILENCE = -999

    fun fingerprint(samples: FloatArray, sampleRateHz: Int, windowMs: Int = WINDOW_MS): List<Int> {
        if (samples.isEmpty() || sampleRateHz <= 0) return emptyList()
        val windowSamples = (sampleRateHz * windowMs / 1000).coerceAtLeast(1)
        val windows = (samples.size + windowSamples - 1) / windowSamples
        val out = ArrayList<Int>(windows)
        for (w in 0 until windows) {
            val start = w * windowSamples
            val end = minOf(samples.size, start + windowSamples)
            var sumSq = 0.0
            for (i in start until end) {
                val v = samples[i].toDouble()
                sumSq += v * v
            }
            val rms = sqrt(sumSq / (end - start).coerceAtLeast(1))
            out += if (rms < 1e-5) SILENCE else (20.0 * log10(rms) * 2.0).let { Math.round(it).toInt() }
        }
        return out
    }

    /** Stable storage form: comma-joined quantized windows (short, TEXT-column friendly). */
    fun encode(fingerprint: List<Int>): String = fingerprint.joinToString(",")

    fun decode(encoded: String?): List<Int> {
        if (encoded.isNullOrBlank()) return emptyList()
        return encoded.split(',').mapNotNull { it.trim().toIntOrNull() }
    }

    /** SHA-256 of the encoded form — exact-duplicate fast path + stable identity. */
    fun fingerprintHex(samples: FloatArray, sampleRateHz: Int): String =
        sha256(encode(fingerprint(samples, sampleRateHz)))

    fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    /**
     * 0..1 similarity of two fingerprints. A constant level offset (different
     * gain/codec pass) is removed first; windows then compare with a
     * tolerance of [toleranceSteps] half-dB steps (~1 dB). Length mismatch
     * scales the score down so a 30 s clip never matches a full song.
     */
    fun similarity(a: List<Int>, b: List<Int>, toleranceSteps: Int = 2): Float {
        if (a.isEmpty() || b.isEmpty()) return 0f
        val n = minOf(a.size, b.size)
        if (n == 0) return 0f
        val diffs = IntArray(n) { i ->
            val x = a[i]; val y = b[i]
            if (x == SILENCE || y == SILENCE) 0 else x - y
        }
        val sorted = diffs.sorted()
        val offset = sorted[sorted.size / 2]
        var matches = 0
        for (i in 0 until n) {
            val x = a[i]; val y = b[i]
            val bothSilent = x == SILENCE && y == SILENCE
            val levelMatch = x != SILENCE && y != SILENCE && abs((x - y) - offset) <= toleranceSteps
            if (bothSilent || levelMatch) matches++
        }
        val lengthRatio = n.toFloat() / maxOf(a.size, b.size).toFloat()
        return (matches.toFloat() / n) * lengthRatio
    }

    /**
     * Same recording? Envelope match alone is not proof for short windows —
     * require both high similarity and comparable length.
     */
    fun isSameRecording(a: List<Int>, b: List<Int>): Boolean {
        if (a.isEmpty() || b.isEmpty()) return false
        val ratio = minOf(a.size, b.size).toFloat() / maxOf(a.size, b.size).toFloat()
        return ratio >= 0.85f && similarity(a, b) >= 0.88f
    }
}
