package com.lastwave.app.data.otherworldly.engine

import kotlin.math.abs

/**
 * Offline repair DSP for Vinyl Resurrection (8.3) and Concert Memory
 * Enhancer (10.4): click suppression, a gentle noise gate, and silence-aware
 * splitting. Deliberately conservative sample math — it restores recordings
 * the user made, and never pretends to be studio source separation.
 */
object DspRepair {

    /**
     * Decrackle: a click is a sample whose jump from both neighbours dwarfs
     * the local signal. Replace those samples by neighbour interpolation.
     */
    fun decrackle(samples: FloatArray, thresholdRatio: Float = 6f): FloatArray {
        val out = samples.copyOf()
        for (i in 1 until out.lastIndex) {
            val prev = out[i - 1]; val next = samples[i + 1]
            val local = abs(prev) + abs(next) + 1e-4f
            val jump = abs(samples[i] - prev)
            if (jump > local * thresholdRatio && jump > 0.08f) {
                out[i] = (prev + next) * 0.5f
            }
        }
        return out
    }

    /** One-pole DC blocker — rumble and handling thumps out, music kept. */
    fun dcBlock(samples: FloatArray, alpha: Float = 0.995f): FloatArray {
        val out = FloatArray(samples.size)
        var prevIn = 0f; var prevOut = 0f
        for (i in samples.indices) {
            val x = samples[i]
            val y = alpha * (prevOut + x - prevIn)
            out[i] = y
            prevIn = x; prevOut = y
        }
        return out
    }

    /** Soft downward expander: releases reading as quiet get quieter, not clipped. */
    fun noiseGate(samples: FloatArray, threshold: Float = 0.02f, ratio: Float = 0.35f): FloatArray {
        val out = FloatArray(samples.size)
        var gain = 1f
        for (i in samples.indices) {
            val level = abs(samples[i])
            val target = if (level >= threshold) 1f else (level / threshold * (1f - ratio) + ratio)
            gain += (target - gain) * 0.02f
            out[i] = samples[i] * gain
        }
        return out
    }

    /**
     * Voice emphasis for What-Did-They-Say Replay (1.5) room-audio playback:
     * DC block plus a one-pole presence lift. Crude, honest, no ML claim.
     */
    fun voiceEmphasis(samples: FloatArray): FloatArray {
        val blocked = dcBlock(samples)
        val out = FloatArray(blocked.size)
        var lp = 0f
        for (i in blocked.indices) {
            val x = blocked[i]
            lp += 0.22f * (x - lp)
            out[i] = (x + (x - lp) * 0.9f).coerceIn(-1f, 1f)
        }
        return out
    }

    /** Split points (seconds) where silence longer than the minimum occurs. */
    fun silenceSplits(
        samples: FloatArray,
        sampleRate: Int,
        minSilenceSec: Float = 1.2f,
        threshold: Float = 0.015f,
        minTrackSec: Float = 8f,
    ): List<Float> {
        if (sampleRate <= 0 || samples.isEmpty()) return emptyList()
        val window = (sampleRate * 0.05).toInt().coerceAtLeast(1) // 50 ms windows
        val splits = ArrayList<Float>()
        var silentRunStart = -1f
        var lastSplitSec = 0f
        var w = 0
        while (w < samples.size) {
            val end = minOf(samples.size, w + window)
            var peak = 0f
            for (i in w until end) peak = maxOf(peak, abs(samples[i]))
            val atSec = w.toFloat() / sampleRate
            if (peak < threshold) {
                if (silentRunStart < 0f) silentRunStart = atSec
                val runLen = atSec - silentRunStart
                if (runLen >= minSilenceSec && atSec - lastSplitSec >= minTrackSec) {
                    splits += silentRunStart
                    lastSplitSec = silentRunStart
                    silentRunStart = -1f
                }
            } else {
                silentRunStart = -1f
            }
            w = end
        }
        return splits
    }
}
