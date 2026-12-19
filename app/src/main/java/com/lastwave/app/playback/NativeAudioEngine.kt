/*
 * Copyright (C) 2026 LastWave Authors (https://github.com/Clash-Projects/LastWave-Native)
 *
 * SPDX-License-Identifier: GPL-3.0-only
 *
 * This file is part of LastWave.
 *
 * LastWave is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, version 3 of the License.
 *
 * LastWave is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with LastWave. If not, see <https://www.gnu.org/licenses/>.
 */

package com.lastwave.app.playback

import android.util.Log
import com.lastwave.app.data.local.EQ_MAX_GAIN_DB
import com.lastwave.app.data.local.EqualizerPreferences
import com.lastwave.app.data.local.SettingsPreferences
import java.io.Closeable
import java.nio.ByteBuffer
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private data class Spatial8dSettingsPush(
    val mode: Int,
    val azimuthDeg: Float,
    val speedHz: Float,
    val intensity: Float,
    val roomMix: Float,
    val backend: Int,
)

enum class NativePcmEncoding(internal val nativeValue: Int, internal val bytesPerSample: Int) {
    PCM_I16(0, 2),
    PCM_I24_PACKED(1, 3),
    PCM_I32(2, 4),
    PCM_FLOAT(3, 4),
}

/**
 * Process-wide owner of the C++17 DSP/Oboe engine. Normal app playback enters
 * through [NativeProcessingAudioSink] as decoded Float32 PCM. When Oboe cannot
 * open, the same native DSP feeds the platform AudioTrack compatibility path.
 */
@Singleton
class NativeAudioEngine @Inject constructor(
    settingsPreferences: SettingsPreferences,
    equalizerPreferences: EqualizerPreferences,
    applicationScope: CoroutineScope,
) : Closeable {
    private val handleLock = Any()
    // Reused state buffer for getSpatial8dAzimuthDeg(); only touched under
    // handleLock via withHandle, so no extra synchronization is needed.
    private val spatialStateBuffer = FloatArray(SPATIAL8D_STATE_FLOAT_COUNT)
    @Volatile
    private var nativeHandle = if (libraryLoaded) {
        try {
            nativeCreate()
        } catch (error: LinkageError) {
            Log.e(TAG, "Native audio engine is unavailable; using Android audio", error)
            0L
        }
    } else {
        0L
    }

    val isAvailable: Boolean
        get() = nativeHandle != 0L

    /** System audio-effects mode: while true the engine holds a flat feed
     *  and ignores pref-driven DSP pushes (they resume on restore). Set by
     *  the player, which re-pushes user prefs when the mode ends. */
    @Volatile var systemFlattened = false

    init {
        if (isAvailable) {
            applicationScope.launch(Dispatchers.Default) {
                settingsPreferences.settings
                    .map { it.isStudioMasterClarityEnabled }
                    .distinctUntilChanged()
                    .collect { if (!systemFlattened) setStudioMasterClarity(it) }
            }
            applicationScope.launch(Dispatchers.Default) {
                settingsPreferences.settings
                    .map { it.clarityPreset }
                    .distinctUntilChanged()
                    .collect { if (!systemFlattened) setClarityPreset(ClarityPresets.fromIndex(it)) }
            }
            applicationScope.launch(Dispatchers.Default) {
                settingsPreferences.settings
                    .map { it.clarityAtmosBypass }
                    .distinctUntilChanged()
                    .collect { if (!systemFlattened) setClarityAtmosBypass(it) }
            }
            applicationScope.launch(Dispatchers.Default) {
                equalizerPreferences.settings.collect { settings ->
                    if (!systemFlattened) setEqualizer(settings.enabled, settings.gainsDb.toFloatArray())
                }
            }
            applicationScope.launch(Dispatchers.Default) {
                settingsPreferences.settings
                    .map { it.crossfeedEnabled to it.crossfeedIntensity }
                    .distinctUntilChanged()
                    .collect { (on, intensity) -> if (!systemFlattened) setCrossfeed(on, intensity) }
            }
            applicationScope.launch(Dispatchers.Default) {
                settingsPreferences.settings
                    .map { it.stereoWidth }
                    .distinctUntilChanged()
                    .collect { if (!systemFlattened) setStereoWidth(it) }
            }
            applicationScope.launch(Dispatchers.Default) {
                settingsPreferences.settings
                    .map {
                        Spatial8dSettingsPush(
                            mode = it.spatial8dMode,
                            azimuthDeg = it.spatial8dAzimuthDeg,
                            speedHz = it.spatial8dSpeedHz,
                            intensity = it.spatial8dIntensity,
                            roomMix = it.spatial8dRoomMix,
                            backend = 0,
                        )
                    }
                    .distinctUntilChanged()
                    .collect { push ->
                        if (!systemFlattened) {
                            setSpatial8d(push.mode, push.azimuthDeg, push.speedHz, push.intensity, push.roomMix, push.backend)
                        }
                    }
            }
            applicationScope.launch(Dispatchers.Default) {
                settingsPreferences.settings
                    .map { it.channelBalanceDb }
                    .distinctUntilChanged()
                    .collect { if (!systemFlattened) setChannelBalance(it) }
            }
            applicationScope.launch(Dispatchers.Default) {
                settingsPreferences.settings
                    .map { it.nightModeEnabled }
                    .distinctUntilChanged()
                    .collect { if (!systemFlattened) setNightMode(it) }
            }
            applicationScope.launch(Dispatchers.Default) {
                settingsPreferences.settings
                    .map { it.crossfeedTopology }
                    .distinctUntilChanged()
                    .collect { if (!systemFlattened) setCrossfeedTopology(it) }
            }
            applicationScope.launch(Dispatchers.Default) {
                settingsPreferences.settings
                    .map { it.preampTrimDb }
                    .distinctUntilChanged()
                    .collect { if (!systemFlattened) setPreampTrimDb(it) }
            }
            applicationScope.launch(Dispatchers.Default) {
                settingsPreferences.settings
                    .map { it.toneTiltDb to it.toneSubBassDb }
                    .distinctUntilChanged()
                    .collect { (tilt, sub) -> if (!systemFlattened) setToneControls(tilt, sub) }
            }
            applicationScope.launch(Dispatchers.Default) {
                settingsPreferences.settings
                    .map { it.equalLoudnessEnabled to it.equalLoudnessAmount }
                    .distinctUntilChanged()
                    .collect { (on, amt) -> if (!systemFlattened) setEqualLoudness(on, amt) }
            }
            applicationScope.launch(Dispatchers.Default) {
                settingsPreferences.settings
                    .map { it.tubeWarmth }
                    .distinctUntilChanged()
                    .collect { if (!systemFlattened) setTubeWarmth(it) }
            }
            applicationScope.launch(Dispatchers.Default) {
                settingsPreferences.settings
                    .map { it.channelMode }
                    .distinctUntilChanged()
                    .collect { if (!systemFlattened) setChannelMode(it) }
            }
            applicationScope.launch(Dispatchers.Default) {
                settingsPreferences.settings
                    .map { it.polarityInvert }
                    .distinctUntilChanged()
                    .collect { if (!systemFlattened) setPolarityInvert(it) }
            }
            applicationScope.launch(Dispatchers.Default) {
                settingsPreferences.settings
                    .map { it.ditherMode }
                    .distinctUntilChanged()
                    .collect { setDitherMode(it) }
            }
            applicationScope.launch(Dispatchers.Default) {
                settingsPreferences.settings
                    .map { it.resamplerQuality to it.resamplerPhase }
                    .distinctUntilChanged()
                    .collect { (q, p) -> setResamplerConfig(q, p) }
            }
        }
    }

    /** Opens a stereo Float32 Oboe output stream. Zero asks Android for its native rate. */
    fun start(preferredOutputSampleRate: Int = 0): Boolean =
        withHandle(false) { nativeStart(it, preferredOutputSampleRate.coerceAtLeast(0)) }

    fun stop() {
        withHandle(Unit) { nativeStop(it) }
    }

    /** True while an Oboe stream is open; callers can reuse it without a reopen pop. */
    val isRunning: Boolean
        get() = withHandle(false, ::nativeIsRunning)

    /**
     * Drops queued output and resets fade/prebuffer state while keeping the
     * stream open. Seeks and track transitions reuse this instead of a full
     * stop/start cycle, which is audible as a click on several OEM stacks.
     */
    fun flushOutput() {
        withHandle(Unit) { nativeFlushOutput(it) }
    }

    internal fun setPlaying(playing: Boolean) {
        withHandle(Unit) { nativeSetPlaying(it, playing) }
    }

    internal fun setOutputVolume(volume: Float) {
        withHandle(Unit) { nativeSetOutputVolume(it, volume.coerceIn(0f, 1f)) }
    }

    /** Thread-safe; native DSP crossfades wet/dry over exactly 50 ms.
     *  Dropped while [systemFlattened] — external effects own the feed. */
    fun setStudioMasterClarity(enabled: Boolean) {
        if (systemFlattened) return
        withHandle(Unit) { nativeSetStudioMasterClarity(it, enabled) }
    }

    /** Thread-safe; completely bypasses all native DSP for bit-exact output. */
    fun setBitPerfect(enabled: Boolean) {
        withHandle(Unit) { nativeSetBitPerfect(it, enabled) }
    }

    /**
     * Read-back of the actual native bypass state (both DSP instances).
     * Lets callers separate bitPerfectRequested from bitPerfectActuallyActive:
     * false when the engine is unavailable or the flag never landed.
     */
    fun isBitPerfectActive(): Boolean =
        withHandle(false, ::nativeIsBitPerfect)

    /** Updates the native 15-band EQ; its gains are smoothed in C++.
     *  Dropped while [systemFlattened] — external effects own the feed. */
    fun setEqualizer(enabled: Boolean, gainsDb: FloatArray) {
        if (systemFlattened) return
        require(gainsDb.size == EQUALIZER_BAND_COUNT) { "Expected 15 equalizer bands" }
        val safeGains = FloatArray(gainsDb.size) { index ->
            val gain = gainsDb[index]
            if (gain.isFinite()) gain.coerceIn(-EQ_MAX_GAIN_DB, EQ_MAX_GAIN_DB) else 0f
        }
        withHandle(Unit) { nativeSetEqualizer(it, enabled, safeGains) }
    }

    /**
     * Clarity wet/dry mix in 0..1. Defaults to 1.0, which reproduces the
     * shipping curve sample-exactly; lower values blend toward dry.
     * Thread-safe; smoothed on the native 50 ms ramp.
     */
    fun setClarityWet(wet: Float) {
        if (systemFlattened) return
        withHandle(Unit) { nativeSetClarityWet(it, wet.coerceIn(0f, 1f)) }
    }

    /** Per-stage clarity trims in dB ([ClarityPresets.TRIM_COUNT] stages, +-12 dB). */
    fun setClarityTrims(trimsDb: FloatArray) {
        if (systemFlattened) return
        require(trimsDb.size == ClarityPresets.TRIM_COUNT) { "Expected 8 clarity trims" }
        val safeTrims = FloatArray(trimsDb.size) { index ->
            val trim = trimsDb[index]
            if (trim.isFinite()) trim.coerceIn(-CLARITY_TRIM_MAX_DB, CLARITY_TRIM_MAX_DB) else 0f
        }
        withHandle(Unit) { nativeSetClarityTrims(it, safeTrims) }
    }

    /** Applies a [ClarityPreset] by index; see [ClarityPresets] for the trim data. */
    fun setClarityPreset(preset: ClarityPreset) {
        if (systemFlattened) return
        withHandle(Unit) { nativeSetClarityPreset(it, preset.index) }
    }

    /**
     * Atmos-aware bypass: while true the native clarity chain fully bypasses
     * (multichannel-safe), independent of the on/off toggle.
     */
    fun setClarityAtmosBypass(bypass: Boolean) {
        if (systemFlattened) return
        withHandle(Unit) { nativeSetClarityAtmosBypass(it, bypass) }
    }

    /** Opt-in BS2B binaural headphone crossfeed. */
    fun setCrossfeed(enabled: Boolean, intensity: Float) {
        if (systemFlattened) return
        val safe = if (intensity.isFinite()) intensity.coerceIn(0f, 1f) else 0.5f
        withHandle(Unit) { nativeSetCrossfeed(it, enabled, safe) }
    }

    /** Mid/Side soundstage width (0.5..1.5, default 1.0). */
    fun setStereoWidth(width: Float) {
        if (systemFlattened) return
        val safe = if (width.isFinite()) width.coerceIn(0.5f, 1.5f) else 1.0f
        withHandle(Unit) { nativeSetStereoWidth(it, safe) }
    }

    /** Fine L/R channel balance (-6..+6 dB, attenuation-only). */
    fun setChannelBalance(balanceDb: Float) {
        if (systemFlattened) return
        val safe = if (balanceDb.isFinite()) balanceDb.coerceIn(-6f, 6f) else 0f
        withHandle(Unit) { nativeSetChannelBalance(it, safe) }
    }

    /** Gentle 2.5:1 Night Mode dynamic range compression + +3 dB makeup. */
    fun setNightMode(enabled: Boolean) {
        if (systemFlattened) return
        withHandle(Unit) { nativeSetNightMode(it, enabled) }
    }

    /** Crossfeed topology: 0 = BS2B Chu Moy, 1 = Jan Meier, 2 = Speaker ITD 300 us. */
    fun setCrossfeedTopology(topology: Int) {
        if (systemFlattened) return
        withHandle(Unit) { nativeSetCrossfeedTopology(it, topology.coerceIn(0, 2)) }
    }

    /**
     * Binaural 8D native spatializer: mode 0 = off, 1 = orbit, 2 = static
     * azimuth; backend 0 = analytical (1 = FIR/HRTF, engaged only with an
     * imported SOFA — see RFC §8). Runs inside the native DSP on processed
     * and converted routes; raw bit-perfect/USB-exclusive routes bypass it
     * structurally. Dropped while [systemFlattened].
     */
    fun setSpatial8d(mode: Int, azimuthDeg: Float, speedHz: Float, intensity: Float, roomMix: Float, backend: Int) {
        if (systemFlattened) return
        val safeAzimuth = if (azimuthDeg.isFinite()) azimuthDeg.coerceIn(-180f, 180f) else 0f
        val safeSpeed = if (speedHz.isFinite()) speedHz.coerceIn(0.02f, 0.80f) else 0.15f
        val safeIntensity = if (intensity.isFinite()) intensity.coerceIn(0f, 1f) else 0.80f
        val safeRoom = if (roomMix.isFinite()) roomMix.coerceIn(0f, 1f) else 0.35f
        withHandle(Unit) {
            nativeSetSpatial8d(it, mode.coerceIn(0, 2), safeAzimuth, safeSpeed, safeIntensity, safeRoom, backend.coerceIn(0, 1))
        }
    }

    /** Head-tracking yaw in degrees (world-locking offset); 0 = world-fixed at the phone. */
    fun setSpatial8dHeadYaw(yawDeg: Float) {
        val safe = if (yawDeg.isFinite()) yawDeg.coerceIn(-180f, 180f) else 0f
        withHandle(Unit) { nativeSetSpatial8dHeadYaw(it, safe) }
    }

    /** True while the current source is platform-owned spatial content (Atmos/JOC): force-bypasses 8D. */
    fun setSpatial8dSourceSpatial(spatial: Boolean) {
        if (systemFlattened) return
        withHandle(Unit) { nativeSetSpatial8dSourceSpatial(it, spatial) }
    }

    /** Reads [SPATIAL8D_STATE_FLOAT_COUNT] floats: azimuthDeg, backend, active, lastBlockCpuUs, wet. */
    fun getSpatial8dState(out: FloatArray): Boolean {
        if (out.size < SPATIAL8D_STATE_FLOAT_COUNT) return false
        return withHandle(false) { nativeGetSpatial8dState(it, out) }
    }

    /** Live native 8D azimuth in degrees for UI publish; 0 when unavailable. */
    fun getSpatial8dAzimuthDeg(): Float =
        if (getSpatial8dState(spatialStateBuffer)) spatialStateBuffer[0] else 0f

    /** Fine preamp trim (-12..+6 dB) before tone/EQ stages. */
    fun setPreampTrimDb(trimDb: Float) {
        if (systemFlattened) return
        val safe = if (trimDb.isFinite()) trimDb.coerceIn(-12f, 6f) else 0f
        withHandle(Unit) { nativeSetPreampTrimDb(it, safe) }
    }

    /** One-knob spectral tilt (-4..+4 dB) and sub-bass shelf (-6..+6 dB). */
    fun setToneControls(tiltDb: Float, subBassDb: Float) {
        if (systemFlattened) return
        val safeTilt = if (tiltDb.isFinite()) tiltDb.coerceIn(-4f, 4f) else 0f
        val safeSub = if (subBassDb.isFinite()) subBassDb.coerceIn(-6f, 6f) else 0f
        withHandle(Unit) { nativeSetToneControls(it, safeTilt, safeSub) }
    }

    /** ISO-226 Fletcher-Munson quiet-listening loudness contouring. */
    fun setEqualLoudness(enabled: Boolean, amount: Float) {
        if (systemFlattened) return
        val safeAmt = if (amount.isFinite()) amount.coerceIn(0f, 1f) else 0.5f
        withHandle(Unit) { nativeSetEqualLoudness(it, enabled, safeAmt) }
    }

    /** Subtle even-order harmonic tube warmth (0..1). */
    fun setTubeWarmth(amount: Float) {
        if (systemFlattened) return
        val safeAmt = if (amount.isFinite()) amount.coerceIn(0f, 1f) else 0f
        withHandle(Unit) { nativeSetTubeWarmth(it, safeAmt) }
    }

    /** Channel mode: 0 = Stereo, 1 = Mono, 2 = Left Only, 3 = Right Only, 4 = L/R Swap. */
    fun setChannelMode(mode: Int) {
        if (systemFlattened) return
        withHandle(Unit) { nativeSetChannelMode(it, mode.coerceIn(0, 4)) }
    }

    /** 180-degree absolute phase polarity invert. */
    fun setPolarityInvert(invert: Boolean) {
        if (systemFlattened) return
        withHandle(Unit) { nativeSetPolarityInvert(it, invert) }
    }

    /** Hardware check test-tone synthesizer: 0=Off, 1=L, 2=R, 3=In-Phase, 4=Out-of-Phase, 5=Log Sweep, 6=-60dBFS Floor. */
    fun setTestToneMode(mode: Int) {
        withHandle(Unit) { nativeSetTestToneMode(it, mode.coerceIn(0, 6)) }
    }

    /** Direct 16-bit PCM dither mode (0 = None, 1 = TPDF, 2 = Noise-Shaped). */
    fun setDitherMode(mode: Int) {
        com.lastwave.app.playback.eq.ParametricEqNative.setDitherMode(mode.coerceIn(0, 2))
    }

    /** libsoxr resampler quality (0=HQ, 1=VHQ) & phase (0=Linear, 1=Intermediate, 2=Minimum). */
    fun setResamplerConfig(quality: Int, phase: Int) {
        withHandle(Unit) { nativeSetResamplerConfig(it, quality.coerceIn(0, 1), phase.coerceIn(0, 2)) }
    }

    /** Loudness-matched A/B DSP bypass with clickless 20 ms crossfade. */
    fun setAbCompareBypass(bypass: Boolean, compensationDb: Float = 0f) {
        val safe = if (compensationDb.isFinite()) compensationDb.coerceIn(-12f, 12f) else 0f
        withHandle(Unit) { nativeSetAbCompareBypass(it, bypass, safe) }
    }

    /** Reads live RMS/Peak/Reduction + 8 spectrum bands ([TELEMETRY_FLOAT_COUNT] floats). */
    fun getAudioTelemetry(out: FloatArray): Boolean {
        if (out.size < TELEMETRY_FLOAT_COUNT) return false
        return withHandle(false) { nativeGetAudioTelemetry(it, out) }
    }

    /** Sample-accurate raised-cosine volume transition (15..250 ms). */
    fun setSmoothVolume(targetGain: Float, rampMs: Float = 30f) {
        val safeGain = if (targetGain.isFinite()) targetGain.coerceIn(0f, 4f) else 1f
        val safeMs = if (rampMs.isFinite()) rampMs.coerceIn(15f, 250f) else 30f
        withHandle(Unit) { nativeSetSmoothVolume(it, safeGain, safeMs) }
    }

    /** Publishes an immutable reorderable DSP graph snapshot lock-free. */
    fun setGraphSnapshot(nodeTypes: IntArray, enabled: BooleanArray, wetMixes: FloatArray) {
        val n = minOf(nodeTypes.size, enabled.size, wetMixes.size)
        if (n <= 0) return
        withHandle(Unit) { nativeSetGraphSnapshot(it, nodeTypes, enabled, wetMixes) }
    }

    /** Reads lock-free DSP graph telemetry ([GRAPH_TELEMETRY_FLOAT_COUNT] floats). */
    fun getGraphTelemetry(out: FloatArray): Boolean {
        if (out.size < GRAPH_TELEMETRY_FLOAT_COUNT) return false
        return withHandle(false) { nativeGetGraphTelemetry(it, out) }
    }

    fun loadConvolverIr(irData: FloatArray, channels: Int, autoGain: Boolean = true): Boolean =
        withHandle(false) { nativeLoadConvolverIr(it, irData, channels, autoGain) }

    fun setConvolverParams(enabled: Boolean, wetMix: Float, preGainDb: Float) =
        withHandle(Unit) { nativeSetConvolverParams(it, enabled, wetMix.coerceIn(0f, 1f), preGainDb.coerceIn(-24f, 12f)) }

    fun loadVdcText(vdcText: String): Boolean =
        withHandle(false) { nativeLoadVdcText(it, vdcText) }

    fun setVdcParams(enabled: Boolean, wetMix: Float) =
        withHandle(Unit) { nativeSetVdcParams(it, enabled, wetMix.coerceIn(0f, 1f)) }

    fun setLinearPhaseGeq(enabled: Boolean, gainsDb: FloatArray) =
        withHandle(Unit) { nativeSetLinearPhaseGeq(it, enabled, gainsDb) }

    fun setIso226Loudness(enabled: Boolean, refPhon: Float, currentPhon: Float, amount: Float) =
        withHandle(Unit) { nativeSetIso226Loudness(it, enabled, refPhon, currentPhon, amount) }

    fun setTruePeakLimiter(enabled: Boolean, ceilingDbfs: Float, releaseMs: Float, softClip: Boolean) =
        withHandle(Unit) { nativeSetTruePeakLimiter(it, enabled, ceilingDbfs, releaseMs, softClip) }

    fun setDynamicAgc(enabled: Boolean, targetDbfs: Float, maxGainDb: Float, gateDbfs: Float) =
        withHandle(Unit) { nativeSetDynamicAgc(it, enabled, targetDbfs, maxGainDb, gateDbfs) }

    fun setMultibandGlobal(enabled: Boolean, splitsHz: FloatArray) =
        withHandle(Unit) { nativeSetMultibandGlobal(it, enabled, splitsHz) }

    fun setMultibandBand(
        bandIdx: Int, threshDb: Float, ratio: Float, kneeDb: Float,
        atkMs: Float, relMs: Float, makeupDb: Float, bypass: Boolean, solo: Boolean, mute: Boolean,
    ) = withHandle(Unit) {
        nativeSetMultibandBand(it, bandIdx, threshDb, ratio, kneeDb, atkMs, relMs, makeupDb, bypass, solo, mute)
    }

    fun setFetComp(enabled: Boolean, driveDb: Float, ratio: Float, atkMs: Float, relMs: Float, wetMix: Float) =
        withHandle(Unit) { nativeSetFetComp(it, enabled, driveDb, ratio, atkMs, relMs, wetMix) }

    fun setTransientShaper(enabled: Boolean, attackAmount: Float, sustainAmount: Float) =
        withHandle(Unit) { nativeSetTransientShaper(it, enabled, attackAmount, sustainAmount) }

    fun setTubeTape(enabled: Boolean, mode: Int, driveDb: Float, warmth: Float, wetMix: Float, oversample: Int = 2) =
        withHandle(Unit) { nativeSetTubeTape(it, enabled, mode, driveDb, warmth, wetMix, oversample) }

    fun setSpectrumExciter(enabled: Boolean, intensity: Float, cutoffHz: Float, lossyOnly: Boolean, isLossless: Boolean) =
        withHandle(Unit) { nativeSetSpectrumExciter(it, enabled, intensity, cutoffHz, lossyOnly, isLossless) }

    fun setSubHarmonicBass(enabled: Boolean, subAmount: Float, dynBassDb: Float, crossoverHz: Float) =
        withHandle(Unit) { nativeSetSubHarmonicBass(it, enabled, subAmount, dynBassDb, crossoverHz) }

    fun setRoomReverb(enabled: Boolean, roomSize: Float, damping: Float, width: Float, preDelayMs: Float, wetMix: Float) =
        withHandle(Unit) { nativeSetRoomReverb(it, enabled, roomSize, damping, width, preDelayMs, wetMix) }

    fun setStereoEcho(enabled: Boolean, delayMs: Float, feedback: Float, damp: Float, wetMix: Float) =
        withHandle(Unit) { nativeSetStereoEcho(it, enabled, delayMs, feedback, damp, wetMix) }

    fun setVoiceAndPan(pan: Float, voiceEnabled: Boolean, voiceAmount: Float, voiceMode: Int) =
        withHandle(Unit) { nativeSetVoiceAndPan(it, pan, voiceEnabled, voiceAmount, voiceMode) }

    fun setDynamicEqGlobal(enabled: Boolean, deltaListen: Boolean) =
        withHandle(Unit) { nativeSetDynamicEqGlobal(it, enabled, deltaListen) }

    fun setDynamicEqBand(
        idx: Int, enabled: Boolean, freqHz: Float, q: Float,
        threshDb: Float, ratio: Float, maxGainDb: Float, atkMs: Float, relMs: Float,
    ) = withHandle(Unit) {
        nativeSetDynamicEqBand(it, idx, enabled, freqHz, q, threshDb, ratio, maxGainDb, atkMs, relMs)
    }

    fun compileLiveprog(script: String): String =
        withHandle("ERR:Engine unavailable") { nativeCompileLiveprog(it, script) }

    fun setLiveprogEnabled(enabled: Boolean) =
        withHandle(Unit) { nativeSetLiveprogEnabled(it, enabled) }

    fun setLiveprogSlider(idx: Int, value: Float) =
        withHandle(Unit) { nativeSetLiveprogSlider(it, idx, value) }

    internal fun configureMediaProcessor(
        inputSampleRate: Int,
        outputSampleRate: Int,
        channelCount: Int,
    ): Boolean {
        require(inputSampleRate > 0 && outputSampleRate > 0)
        require(channelCount in 1..2)
        return withHandle(false) {
            nativeConfigureMediaProcessor(it, inputSampleRate, outputSampleRate, channelCount)
        }
    }

    /** Processes decoded Media3 PCM into an interleaved direct Float32 buffer. */
    internal fun processMediaPcm(
        input: ByteBuffer,
        inputByteOffset: Int,
        output: ByteBuffer,
        outputByteOffset: Int,
        frameCount: Int,
        encoding: NativePcmEncoding,
        channelCount: Int,
    ): Int {
        require(input.isDirect && output.isDirect) { "Native PCM buffers must be direct" }
        return withHandle(-1) { handle ->
            nativeProcessMediaPcm(
                handle,
                input,
                inputByteOffset,
                output,
                outputByteOffset,
                frameCount,
                encoding.nativeValue,
                channelCount,
            )
        }
    }

    internal fun flushMediaProcessor(output: ByteBuffer, channelCount: Int): Int {
        require(output.isDirect)
        return withHandle(-1) {
            nativeFlushMediaProcessor(it, output, output.position(), channelCount)
        }
    }

    internal fun resetMediaProcessor() {
        withHandle(Unit) { nativeResetMediaProcessor(it) }
    }

    /**
     * Enqueues little-endian mono/stereo PCM from a direct [ByteBuffer]. Returns
     * input frames accepted. A short return means the producer must retry the
     * unconsumed frames after Oboe frees ring-buffer space.
     */
    fun writePcm(
        buffer: ByteBuffer,
        frameCount: Int,
        encoding: NativePcmEncoding,
        inputSampleRate: Int,
        inputChannelCount: Int,
    ): Int {
        require(buffer.isDirect) { "NativeAudioEngine requires a direct ByteBuffer" }
        require(inputChannelCount == 1 || inputChannelCount == 2) {
            "Only mono or stereo PCM is supported"
        }
        require(inputSampleRate > 0) { "inputSampleRate must be positive" }
        require(frameCount >= 0) { "frameCount must not be negative" }
        val requiredBytes = frameCount.toLong() * inputChannelCount * encoding.bytesPerSample
        require(requiredBytes <= buffer.remaining().toLong()) { "PCM buffer is too small" }
        if (frameCount == 0) return 0

        val accepted = withHandle(0) { handle ->
            nativeWritePcm(
                handle,
                buffer,
                buffer.position(),
                frameCount,
                encoding.nativeValue,
                inputSampleRate,
                inputChannelCount,
            )
        }
        if (accepted > 0) {
            buffer.position(buffer.position() + accepted * inputChannelCount * encoding.bytesPerSample)
        }
        return accepted
    }

    /** Enqueues Float32 PCM already processed at the active Oboe sample rate. */
    internal fun writeProcessedPcm(
        buffer: ByteBuffer,
        frameCount: Int,
        inputSampleRate: Int,
        inputChannelCount: Int,
    ): Int {
        require(buffer.isDirect) { "Processed PCM must use a direct ByteBuffer" }
        require(inputChannelCount in 1..2)
        require(inputSampleRate > 0)
        require(frameCount >= 0)
        val requiredBytes = frameCount.toLong() * inputChannelCount * Float.SIZE_BYTES
        require(requiredBytes <= buffer.remaining().toLong()) { "Processed PCM buffer is too small" }
        if (frameCount == 0) return 0

        val accepted = withHandle(0) { handle ->
            nativeWriteProcessedPcm(
                handle,
                buffer,
                buffer.position(),
                frameCount,
                inputSampleRate,
                inputChannelCount,
            )
        }
        if (accepted > 0) {
            buffer.position(
                buffer.position() + accepted * inputChannelCount * Float.SIZE_BYTES,
            )
        }
        return accepted
    }

    /** Drains libsoxr's delayed sinc tail at end-of-stream. */
    fun flushResampler() {
        withHandle(Unit) { nativeFlushResampler(it) }
    }

    val outputSampleRate: Int
        get() = withHandle(0, ::nativeOutputSampleRate)

    /** The rate requested when opening the current stream (0 = let Android choose). */
    val requestedSampleRate: Int
        get() = withHandle(0, ::nativeRequestedSampleRate)

    val bufferedFrames: Long
        get() = withHandle(0L, ::nativeBufferedFrames)

    val renderedFrames: Long
        get() = withHandle(0L, ::nativeRenderedFrames)

    val underrunCount: Long
        get() = withHandle(0L, ::nativeUnderrunCount)

    /** Streams opened since process start — cumulative across stop/start cycles. */
    val streamOpenCount: Long
        get() = withHandle(0L, ::nativeStreamOpenCount)

    /** Fatal stream errors that triggered an automatic in-place rebuild. */
    val streamRestartCount: Long
        get() = withHandle(0L, ::nativeStreamRestartCount)

    /** Times the device substituted a different rate than requested. */
    val rateAdaptationCount: Long
        get() = withHandle(0L, ::nativeRateAdaptationCount)

    override fun close() {
        synchronized(handleLock) {
            val handle = nativeHandle
            nativeHandle = 0L
            if (handle != 0L) {
                try {
                    nativeDestroy(handle)
                } catch (error: LinkageError) {
                    Log.e(TAG, "Could not release native audio engine", error)
                }
            }
        }
    }

    private inline fun <T> withHandle(fallback: T, block: (Long) -> T): T {
        return synchronized(handleLock) {
            val handle = nativeHandle
            if (handle == 0L) {
                fallback
            } else {
                try {
                    block(handle)
                } catch (error: LinkageError) {
                    // A stale/split APK can load the library yet still miss an
                    // individual JNI symbol. Disable native processing for the
                    // rest of this process instead of crashing playback/UI.
                    nativeHandle = 0L
                    Log.e(TAG, "Native audio call failed; falling back to Android audio", error)
                    fallback
                }
            }
        }
    }

    private external fun nativeCreate(): Long
    private external fun nativeDestroy(handle: Long)
    private external fun nativeStart(handle: Long, preferredOutputSampleRate: Int): Boolean
    private external fun nativeStop(handle: Long)
    private external fun nativeIsRunning(handle: Long): Boolean
    private external fun nativeFlushOutput(handle: Long)
    private external fun nativeSetPlaying(handle: Long, playing: Boolean)
    private external fun nativeSetOutputVolume(handle: Long, volume: Float)
    private external fun nativeSetStudioMasterClarity(handle: Long, enabled: Boolean)
    private external fun nativeSetBitPerfect(handle: Long, enabled: Boolean)
    private external fun nativeIsBitPerfect(handle: Long): Boolean
    private external fun nativeSetEqualizer(handle: Long, enabled: Boolean, gainsDb: FloatArray)
    private external fun nativeSetClarityWet(handle: Long, wet: Float)
    private external fun nativeSetClarityTrims(handle: Long, trimsDb: FloatArray)
    private external fun nativeSetClarityPreset(handle: Long, preset: Int)
    private external fun nativeSetClarityAtmosBypass(handle: Long, bypass: Boolean)
    private external fun nativeSetCrossfeed(handle: Long, enabled: Boolean, intensity: Float)
    private external fun nativeSetStereoWidth(handle: Long, width: Float)
    private external fun nativeSetChannelBalance(handle: Long, balanceDb: Float)
    private external fun nativeSetNightMode(handle: Long, enabled: Boolean)
    private external fun nativeSetCrossfeedTopology(handle: Long, topology: Int)
    private external fun nativeSetSpatial8d(handle: Long, mode: Int, azimuthDeg: Float, speedHz: Float, intensity: Float, roomMix: Float, backend: Int)
    private external fun nativeSetSpatial8dHeadYaw(handle: Long, yawDeg: Float)
    private external fun nativeSetSpatial8dSourceSpatial(handle: Long, spatial: Boolean)
    private external fun nativeGetSpatial8dState(handle: Long, outState: FloatArray): Boolean
    private external fun nativeSetPreampTrimDb(handle: Long, trimDb: Float)
    private external fun nativeSetToneControls(handle: Long, tiltDb: Float, subBassDb: Float)
    private external fun nativeSetEqualLoudness(handle: Long, enabled: Boolean, amount: Float)
    private external fun nativeSetTubeWarmth(handle: Long, amount: Float)
    private external fun nativeSetChannelMode(handle: Long, mode: Int)
    private external fun nativeSetPolarityInvert(handle: Long, invert: Boolean)
    private external fun nativeSetTestToneMode(handle: Long, mode: Int)
    private external fun nativeSetResamplerConfig(handle: Long, quality: Int, phase: Int)
    private external fun nativeSetAbCompareBypass(handle: Long, bypass: Boolean, compensationDb: Float)
    private external fun nativeGetAudioTelemetry(handle: Long, outTelemetry: FloatArray): Boolean
    private external fun nativeSetSmoothVolume(handle: Long, targetGain: Float, rampMs: Float)
    private external fun nativeSetGraphSnapshot(
        handle: Long,
        nodeTypes: IntArray,
        enabled: BooleanArray,
        wetMixes: FloatArray,
    )
    private external fun nativeGetGraphTelemetry(handle: Long, outTelemetry: FloatArray): Boolean
    private external fun nativeLoadConvolverIr(handle: Long, irData: FloatArray, channels: Int, autoGain: Boolean): Boolean
    private external fun nativeSetConvolverParams(handle: Long, enabled: Boolean, wetMix: Float, preGainDb: Float)
    private external fun nativeLoadVdcText(handle: Long, vdcText: String): Boolean
    private external fun nativeSetVdcParams(handle: Long, enabled: Boolean, wetMix: Float)
    private external fun nativeSetLinearPhaseGeq(handle: Long, enabled: Boolean, gainsDb: FloatArray)
    private external fun nativeSetIso226Loudness(handle: Long, enabled: Boolean, refPhon: Float, curPhon: Float, amount: Float)
    private external fun nativeSetTruePeakLimiter(handle: Long, enabled: Boolean, ceilingDbfs: Float, releaseMs: Float, softClip: Boolean)
    private external fun nativeSetDynamicAgc(handle: Long, enabled: Boolean, targetDbfs: Float, maxGainDb: Float, gateDbfs: Float)
    private external fun nativeSetMultibandGlobal(handle: Long, enabled: Boolean, splitsHz: FloatArray)
    private external fun nativeSetMultibandBand(
        handle: Long, bandIdx: Int, threshDb: Float, ratio: Float, kneeDb: Float,
        atkMs: Float, relMs: Float, makeupDb: Float, bypass: Boolean, solo: Boolean, mute: Boolean,
    )
    private external fun nativeSetFetComp(handle: Long, enabled: Boolean, driveDb: Float, ratio: Float, atkMs: Float, relMs: Float, wet: Float)
    private external fun nativeSetTransientShaper(handle: Long, enabled: Boolean, attackAmt: Float, sustainAmt: Float)
    private external fun nativeSetTubeTape(handle: Long, enabled: Boolean, mode: Int, driveDb: Float, warmth: Float, wet: Float, os: Int)
    private external fun nativeSetSpectrumExciter(handle: Long, enabled: Boolean, intensity: Float, cutoffHz: Float, lossyOnly: Boolean, isLossless: Boolean)
    private external fun nativeSetSubHarmonicBass(handle: Long, enabled: Boolean, subAmt: Float, dynBassDb: Float, xoverHz: Float)
    private external fun nativeSetRoomReverb(handle: Long, enabled: Boolean, size: Float, damp: Float, width: Float, preMs: Float, wet: Float)
    private external fun nativeSetStereoEcho(handle: Long, enabled: Boolean, delayMs: Float, fb: Float, damp: Float, wet: Float)
    private external fun nativeSetVoiceAndPan(handle: Long, pan: Float, voiceOn: Boolean, voiceAmt: Float, voiceMode: Int)
    private external fun nativeSetDynamicEqGlobal(handle: Long, enabled: Boolean, deltaListen: Boolean)
    private external fun nativeSetDynamicEqBand(
        handle: Long, idx: Int, enabled: Boolean, freqHz: Float, q: Float,
        threshDb: Float, ratio: Float, maxGainDb: Float, atkMs: Float, relMs: Float,
    )
    private external fun nativeCompileLiveprog(handle: Long, script: String): String
    private external fun nativeSetLiveprogEnabled(handle: Long, enabled: Boolean)
    private external fun nativeSetLiveprogSlider(handle: Long, idx: Int, value: Float)
    private external fun nativeConfigureMediaProcessor(
        handle: Long,
        inputSampleRate: Int,
        outputSampleRate: Int,
        channelCount: Int,
    ): Boolean
    private external fun nativeProcessMediaPcm(
        handle: Long,
        input: ByteBuffer,
        inputByteOffset: Int,
        output: ByteBuffer,
        outputByteOffset: Int,
        frameCount: Int,
        encoding: Int,
        channelCount: Int,
    ): Int
    private external fun nativeFlushMediaProcessor(
        handle: Long,
        output: ByteBuffer,
        outputByteOffset: Int,
        channelCount: Int,
    ): Int
    private external fun nativeResetMediaProcessor(handle: Long)
    private external fun nativeWritePcm(
        handle: Long,
        buffer: ByteBuffer,
        byteOffset: Int,
        frameCount: Int,
        encoding: Int,
        inputSampleRate: Int,
        inputChannelCount: Int,
    ): Int
    private external fun nativeWriteProcessedPcm(
        handle: Long,
        buffer: ByteBuffer,
        byteOffset: Int,
        frameCount: Int,
        inputSampleRate: Int,
        inputChannelCount: Int,
    ): Int
    private external fun nativeFlushResampler(handle: Long)
    private external fun nativeOutputSampleRate(handle: Long): Int
    private external fun nativeRequestedSampleRate(handle: Long): Int
    private external fun nativeBufferedFrames(handle: Long): Long
    private external fun nativeUnderrunCount(handle: Long): Long
    private external fun nativeRenderedFrames(handle: Long): Long
    private external fun nativeStreamOpenCount(handle: Long): Long
    private external fun nativeStreamRestartCount(handle: Long): Long
    private external fun nativeRateAdaptationCount(handle: Long): Long

    companion object {
        const val TAG = "NativeAudioEngine"
        const val EQUALIZER_BAND_COUNT = 15
        const val CLARITY_TRIM_MAX_DB = 12f
        const val SPECTRUM_BAND_COUNT = 16
        const val TELEMETRY_FLOAT_COUNT = 22
        const val GRAPH_TELEMETRY_FLOAT_COUNT = 8 + 22 * 2
        const val SPATIAL8D_STATE_FLOAT_COUNT = 5

        val libraryLoaded = try {
            System.loadLibrary("lastwave_audio")
            true
        } catch (error: LinkageError) {
            Log.e(TAG, "Could not load native audio library", error)
            false
        } catch (error: SecurityException) {
            Log.e(TAG, "Native audio loading was blocked", error)
            false
        }
    }
}
