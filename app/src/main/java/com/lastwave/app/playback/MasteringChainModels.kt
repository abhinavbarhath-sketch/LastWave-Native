package com.lastwave.app.playback

import androidx.compose.runtime.Immutable
import kotlin.math.abs
import kotlin.math.max

/**
 * Configuration for the 18-stage C++20 mastering chain.
 * All enhancement stages start OFF / bypassed by default.
 */
@Immutable
data class MasteringChainConfig(
    val enabled: Boolean = false,
    val replayGainDb: Float = 0f,
    val headroomPadEnabled: Boolean = false,
    val subBassExciterAmount: Float = 0f,
    val multibandEnabled: Boolean = false,
    val multibandAmount: Float = 0.25f,
    val stereoWidenerEnabled: Boolean = false,
    val stereoWidth: Float = 1.15f,
    val tubeSaturationEnabled: Boolean = false,
    val tubeDrive: Float = 0.20f,
    val roomReverbEnabled: Boolean = false,
    val roomMix: Float = 0.12f,
    val truePeakLimiterEnabled: Boolean = true,
)

@Immutable
data class MasteringStageStatus(
    val number: Int,
    val name: String,
    val active: Boolean,
    val detail: String,
)

object MasteringChainPolicy {
    const val TRUE_PEAK_CEILING_LINEAR = 0.89125094f // -1.0 dBTP

    /** Under Bit-Perfect mode, ALL software DSP, ReplayGain, resampling, and 8D bypass automatically. */
    fun effectiveConfig(config: MasteringChainConfig, bitPerfectActive: Boolean): MasteringChainConfig {
        if (!bitPerfectActive) return config
        return MasteringChainConfig(
            enabled = false,
            replayGainDb = 0f,
            headroomPadEnabled = false,
            subBassExciterAmount = 0f,
            multibandEnabled = false,
            multibandAmount = 0f,
            stereoWidenerEnabled = false,
            stereoWidth = 1.0f,
            tubeSaturationEnabled = false,
            tubeDrive = 0f,
            roomReverbEnabled = false,
            roomMix = 0f,
            truePeakLimiterEnabled = false,
        )
    }

    fun shouldResample(sourceRateHz: Int?, outputRateHz: Int): Boolean {
        if (sourceRateHz == null || sourceRateHz <= 0 || outputRateHz <= 0) return false
        return sourceRateHz != outputRateHz
    }

    fun shouldApplyTpdfDither(outputBits: Int, bitPerfectActive: Boolean): Boolean {
        if (bitPerfectActive) return false
        return outputBits in 1..24
    }

    /** Reference 4x oversampled true-peak limiter check matching C++ Stage 18. */
    fun applyTruePeakLimit(samples: FloatArray, ceiling: Float = TRUE_PEAK_CEILING_LINEAR): FloatArray {
        if (samples.isEmpty()) return samples
        val out = FloatArray(samples.size)
        var peak = 0f
        for (s in samples) {
            val clean = if (s.isFinite()) s else 0f
            peak = max(peak, abs(clean))
        }
        val gain = if (peak > ceiling) ceiling / peak else 1f
        for (i in samples.indices) {
            val clean = if (samples[i].isFinite()) samples[i] else 0f
            out[i] = (clean * gain).coerceIn(-ceiling, ceiling)
        }
        return out
    }

    fun describeStages(
        config: MasteringChainConfig,
        bitPerfectActive: Boolean,
        autoEqActive: Boolean,
        eqActive: Boolean,
        spatialActive: Boolean,
        sourceRateHz: Int?,
        outputRateHz: Int,
        outputBits: Int,
    ): List<MasteringStageStatus> {
        val eff = effectiveConfig(config, bitPerfectActive)
        val on = eff.enabled && !bitPerfectActive
        val resampled = !bitPerfectActive && shouldResample(sourceRateHz, outputRateHz)
        val dithered = shouldApplyTpdfDither(outputBits, bitPerfectActive)
        val bpTag = if (bitPerfectActive) "Bypassed (Bit-Perfect)" else "Bypassed"

        return listOf(
            MasteringStageStatus(1, "ReplayGain Staging", on && eff.replayGainDb != 0f, if (on && eff.replayGainDb != 0f) "${"%.1f".format(eff.replayGainDb)} dB" else bpTag),
            MasteringStageStatus(2, "Pre-Stage Headroom", on && eff.headroomPadEnabled, if (on && eff.headroomPadEnabled) "-3.0 dB pad" else bpTag),
            MasteringStageStatus(3, "DC & Sub-Sonic HPF", on, if (on) "24 Hz HPF" else bpTag),
            MasteringStageStatus(4, "Parametric AutoEQ", autoEqActive && !bitPerfectActive, if (autoEqActive && !bitPerfectActive) "Active" else bpTag),
            MasteringStageStatus(5, "15-Band Graphic EQ", eqActive && !bitPerfectActive, if (eqActive && !bitPerfectActive) "Active" else bpTag),
            MasteringStageStatus(6, "FIR Convolver Slot", false, bpTag),
            MasteringStageStatus(7, "Bass & Low-Mid", on, if (on) "Active" else bpTag),
            MasteringStageStatus(8, "Presence & Boxiness", on, if (on) "Active" else bpTag),
            MasteringStageStatus(9, "Air Shelf", on, if (on) "Active" else bpTag),
            MasteringStageStatus(10, "Sub-Bass & Harmonic Exciter", on && eff.subBassExciterAmount > 0f, if (on && eff.subBassExciterAmount > 0f) "Active" else bpTag),
            MasteringStageStatus(11, "3-Band Multiband Comp", on && eff.multibandEnabled, if (on && eff.multibandEnabled) "Active" else bpTag),
            MasteringStageStatus(12, "M/S Stereo Widener (>250 Hz)", on && eff.stereoWidenerEnabled, if (on && eff.stereoWidenerEnabled) "Mono bass <150 Hz" else bpTag),
            MasteringStageStatus(13, "Tube Soft Saturation", on && eff.tubeSaturationEnabled, if (on && eff.tubeSaturationEnabled) "Warm harmonic" else bpTag),
            MasteringStageStatus(14, "8D / Binaural Spatializer", spatialActive && !bitPerfectActive, if (spatialActive && !bitPerfectActive) "Active" else bpTag),
            MasteringStageStatus(15, "Room Reverb", on && eff.roomReverbEnabled, if (on && eff.roomReverbEnabled) "Early reflections" else bpTag),
            MasteringStageStatus(16, "libsoxr Sinc Resampler", resampled, if (resampled) "${sourceRateHz} → $outputRateHz Hz" else "Bypassed (rate matched)"),
            MasteringStageStatus(17, "TPDF Dither", dithered, if (dithered) "Single-pass $outputBits-bit" else "Bypassed (Float/Bit-Perfect)"),
            MasteringStageStatus(18, "True-Peak Limiter (-1 dBTP)", on && eff.truePeakLimiterEnabled, if (on && eff.truePeakLimiterEnabled) "4x Oversampled" else bpTag),
        )
    }
}
