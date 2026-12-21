package com.lastwave.app.playback

import com.lastwave.app.data.local.EqualizerSettings
import com.lastwave.app.data.local.MiscSettings

/**
 * Pure loudness-matching math for clickless A/B comparison between the
 * processed DSP chain (A) and bypassed raw audio (B).
 *
 * Without compensation, any EQ boost or Night Mode makeup gain sounds louder
 * and tricks the ear into preferring louder ("louder = better" bias).
 */
object DspAbCompare {
    /**
     * Estimates the perceptual loudness boost in dB introduced by [eq],
     * Studio Master Clarity, and Night Mode so bypassing to dry signal can
     * compensate with an equal dB shift.
     */
    fun estimateProcessedGainDb(
        eq: EqualizerSettings,
        clarityEnabled: Boolean,
        nightModeEnabled: Boolean,
        preampTrimDb: Float = 0f,
        toneSubBassDb: Float = 0f,
        equalLoudnessAmount: Float = 0f,
    ): Float {
        var totalDb = preampTrimDb
        if (eq.enabled && eq.gainsDb.isNotEmpty()) {
            // Weight midrange & vocal presence bands slightly higher (BS.1770 curve proxy)
            // and account for static headroom reduction when positive peak exceeds ~1 dB.
            var weightedSum = 0f
            var weightTotal = 0f
            var peakBoost = 0f
            eq.gainsDb.forEachIndexed { idx, rawGain ->
                val g = if (rawGain.isFinite()) rawGain.coerceIn(-12f, 12f) else 0f
                if (g > peakBoost) peakBoost = g
                val weight = when {
                    idx in 4..11 -> 1.3f // 250 Hz – 4 kHz carries most perceived loudness
                    idx in 2..3 || idx in 12..13 -> 1.0f
                    else -> 0.6f
                }
                weightedSum += g * weight
                weightTotal += weight
            }
            val avgEq = if (weightTotal > 0f) weightedSum / weightTotal else 0f
            // C++ DspProcessor subtracts max(0, maxBoost - 1.5) dB static preamp
            val staticPreamp = -(peakBoost - 1.5f).coerceAtLeast(0f)
            totalDb += (avgEq + staticPreamp)
        }
        if (clarityEnabled) {
            // Clarity adds ~ +1.0 dB perceived loudness from presence/air/makeup
            totalDb += 1.0f
        }
        if (nightModeEnabled) {
            totalDb += 3.0f
        }
        totalDb += toneSubBassDb * 0.25f
        totalDb += equalLoudnessAmount.coerceIn(0f, 1f) * 2.2f
        return totalDb.coerceIn(-12f, 12f)
    }

    fun estimateProcessedGainDb(eq: EqualizerSettings, misc: MiscSettings): Float {
        val active = !misc.isBitPerfectEnabled
        return estimateProcessedGainDb(
            eq = eq,
            clarityEnabled = misc.isStudioMasterClarityEnabled && active,
            nightModeEnabled = misc.nightModeEnabled && active,
            preampTrimDb = if (active) misc.preampTrimDb else 0f,
            toneSubBassDb = if (active) misc.toneSubBassDb else 0f,
            equalLoudnessAmount = if (active && misc.equalLoudnessEnabled) misc.equalLoudnessAmount else 0f,
        )
    }
}
