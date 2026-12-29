package com.lastwave.app.effects.dsp

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Single-process owner for SpatialFlow's exact Effects Suite state, persistence,
 * AutoEQ repository, and live per-sink [SpatialFlowEffectsChain] instances.
 *
 * Keeps all 5 SpatialFlow effect groups strictly faithful to SpatialFlow's math
 * and behavior (including 8D / Reverb mutual exclusion and Bit-Perfect bypass veto).
 */
@OptIn(UnstableApi::class)
object SpatialFlowEffectsController {

    private var repo: EffectsPreferencesRepository? = null
    private var autoEqRepo: AutoEqRepository? = null
    private val chains = CopyOnWriteArrayList<SpatialFlowEffectsChain>()

    private val _state = MutableStateFlow(EffectsSettingsState())
    val state: StateFlow<EffectsSettingsState> = _state.asStateFlow()

    private val _hasAnyActiveEffect = MutableStateFlow(false)
    val hasAnyActiveEffect: StateFlow<Boolean> = _hasAnyActiveEffect.asStateFlow()

    /** Hook invoked on the main/caller thread when playback speed/pitch changes. */
    @Volatile
    var onSpeedChanged: ((enabled: Boolean, speed: Float, pitchMatched: Boolean) -> Unit)? = null

    /** Hook invoked when any effect activates/deactivates so MusicPlayer can refresh DAC/Bit-Perfect routing. */
    @Volatile
    var onActiveStateChanged: ((active: Boolean) -> Unit)? = null

    fun ensureInitialized(context: Context) {
        val appCtx = context.applicationContext
        if (repo == null) {
            synchronized(this) {
                if (repo == null) {
                    val created = EffectsPreferencesRepository(appCtx)
                    repo = created
                    autoEqRepo = AutoEqRepository(appCtx)
                    val loaded = created.load()
                    _state.value = loaded
                    val active = computeActive(loaded)
                    _hasAnyActiveEffect.value = active
                    chains.forEach { it.applySettings(loaded) }
                }
            }
        }
    }

    fun autoEqRepository(context: Context): AutoEqRepository {
        ensureInitialized(context)
        return autoEqRepo!!
    }

    fun createChain(): SpatialFlowEffectsChain {
        val chain = SpatialFlowEffectsChain().apply {
            applySettings(_state.value)
        }
        chains.add(chain)
        return chain
    }

    fun releaseChain(chain: SpatialFlowEffectsChain) {
        chains.remove(chain)
        chain.reset()
    }

    /** Called by MusicPlayer on track change to reset ReplayGain/track gain. */
    fun setTrackGainDb(gainDb: Float) {
        chains.forEach { it.setTrackGainDb(gainDb) }
    }

    fun setBypassed(bypassed: Boolean) {
        chains.forEach { it.isDspBypassed = bypassed }
        if (bypassed) EffectsLiveMeters.resetMeters()
    }

    fun computeActive(s: EffectsSettingsState): Boolean {
        if (!s.masterEnabled) return false
        return s.isEqualizerEnabled ||
            s.isAutoEqEnabled ||
            s.isDeepBassEnabled ||
            s.isWarmEnabled ||
            s.isBrightEnabled ||
            s.isClearAudioEnabled ||
            s.isLoudnessEnabled ||
            s.isSpatialAudioEnabled ||
            s.isCrossfeedEnabled ||
            s.is8DEnabled ||
            s.isReverbEnabled ||
            s.isCompressorEnabled ||
            s.isSmartVolumeEnabled ||
            s.replayGainMode != ReplayGainMode.OFF ||
            s.isBalanceEnabled ||
            s.isSpeedEnabled
    }

    private fun mutate(immediatePersist: Boolean = false, transform: (EffectsSettingsState) -> EffectsSettingsState) {
        val prevActive = _hasAnyActiveEffect.value
        var nextState: EffectsSettingsState = _state.value
        _state.update { current ->
            transform(current).also { nextState = it }
        }
        val nextActive = computeActive(nextState)
        _hasAnyActiveEffect.value = nextActive
        chains.forEach { it.applySettings(nextState) }
        if (immediatePersist) {
            repo?.saveImmediate(nextState)
        } else {
            repo?.saveDebounced(nextState)
        }
        if (prevActive != nextActive) {
            onActiveStateChanged?.invoke(nextActive)
        }
    }

    // ─── Equalizer ──────────────────────────────────────────────────────────
    fun setEqualizerEnabled(enabled: Boolean) = mutate(true) { it.copy(isEqualizerEnabled = enabled) }
    fun setEqMode(mode: EqMode) = mutate(true) { it.copy(eqMode = mode) }
    fun setEqPreampDb(db: Float) = mutate { it.copy(eqPreampDb = db.coerceIn(-12f, 12f)) }
    fun setBand10(index: Int, db: Float) = mutate { s ->
        val list = s.bands10.toMutableList()
        if (index in list.indices) list[index] = db.coerceIn(-12f, 12f)
        s.copy(bands10 = list, activePresetId = "custom")
    }
    fun setBand20(index: Int, db: Float) = mutate { s ->
        val list = s.bands20.toMutableList()
        if (index in list.indices) list[index] = db.coerceIn(-12f, 12f)
        s.copy(bands20 = list, activePresetId = "custom")
    }
    fun setParametricBand(band: ParametricBand) = mutate { s ->
        val list = s.parametricBands.map { if (it.index == band.index) band else it }
        s.copy(parametricBands = list, activePresetId = "custom")
    }
    fun applyPreset(preset: EqPreset) = mutate(true) { s ->
        s.copy(
            eqMode = preset.mode,
            bands10 = preset.bands10,
            bands20 = preset.bands20,
            parametricBands = preset.parametricBands,
            eqPreampDb = preset.preampDb,
            activePresetId = preset.id,
        )
    }
    fun saveCustomPreset(name: String) = mutate(true) { s ->
        val clean = name.trim().ifEmpty { "Custom ${s.customPresets.size + 1}" }
        val preset = EqPreset(
            id = "custom_${System.currentTimeMillis()}",
            name = clean,
            mode = s.eqMode,
            bands10 = s.bands10,
            bands20 = s.bands20,
            parametricBands = s.parametricBands,
            preampDb = s.eqPreampDb,
            isCustom = true,
        )
        s.copy(customPresets = s.customPresets + preset, activePresetId = preset.id)
    }
    fun deleteCustomPreset(presetId: String) = mutate(true) { s ->
        s.copy(
            customPresets = s.customPresets.filterNot { it.id == presetId },
            activePresetId = if (s.activePresetId == presetId) "flat" else s.activePresetId,
        )
    }
    fun resetEqualizer() = mutate(true) { s ->
        s.copy(
            eqPreampDb = 0f,
            bands10 = EqualizerDefaults.ZERO_10,
            bands20 = EqualizerDefaults.ZERO_20,
            parametricBands = EqualizerDefaults.defaultParametricBands(),
            activePresetId = "flat",
        )
    }

    // ─── AutoEQ ─────────────────────────────────────────────────────────────
    fun setAutoEqEnabled(enabled: Boolean) = mutate(true) { it.copy(isAutoEqEnabled = enabled) }
    fun setAutoEqStrength(strength: Float) = mutate { it.copy(autoEqStrength = strength.coerceIn(0f, 1.5f)) }
    fun applyAutoEqProfile(profile: AutoEqProfile) = mutate(true) { s ->
        s.copy(
            isAutoEqEnabled = true,
            autoEqProfileId = profile.id,
            autoEqProfileName = listOf(profile.brand, profile.name).filter { it.isNotBlank() }.joinToString(" ").ifBlank { profile.name },
            autoEqBands = profile.bands,
            autoEqPreampDb = profile.preampDb,
        )
    }
    fun clearAutoEqProfile() = mutate(true) { s ->
        s.copy(
            isAutoEqEnabled = false,
            autoEqProfileId = null,
            autoEqProfileName = "",
            autoEqBands = emptyList(),
            autoEqPreampDb = 0f,
        )
    }
    fun importAutoEqUri(context: Context, uri: Uri): AutoEqProfile? {
        val profile = autoEqRepository(context).importFromUri(uri) ?: return null
        applyAutoEqProfile(profile)
        return profile
    }

    // ─── Sound Enhancers ────────────────────────────────────────────────────
    fun setDeepBass(enabled: Boolean, level: Float) = mutate(true) {
        it.copy(isDeepBassEnabled = enabled, deepBassLevel = level.coerceIn(0f, 1f))
    }
    fun setWarmAudio(enabled: Boolean, level: Float) = mutate(true) {
        it.copy(isWarmEnabled = enabled, warmLevel = level.coerceIn(0f, 1f))
    }
    fun setBrightAudio(enabled: Boolean, level: Float) = mutate(true) {
        it.copy(isBrightEnabled = enabled, brightLevel = level.coerceIn(0f, 1f))
    }
    fun setClearAudio(enabled: Boolean, level: Float) = mutate(true) {
        it.copy(isClearAudioEnabled = enabled, clearAudioLevel = level.coerceIn(0f, 1f))
    }
    fun setLoudnessEnabled(enabled: Boolean) = mutate(true) { it.copy(isLoudnessEnabled = enabled) }
    fun setLoudnessGain(gainDb: Float) = mutate { it.copy(loudnessGainDb = gainDb.coerceIn(0f, 12f)) }

    // ─── Spatial & Headphones ───────────────────────────────────────────────
    fun setSpatialAudioEnabled(enabled: Boolean) = mutate(true) { it.copy(isSpatialAudioEnabled = enabled) }
    fun setCrossfeed(enabled: Boolean, preset: CrossfeedPreset) = mutate(true) {
        it.copy(isCrossfeedEnabled = enabled, crossfeedPreset = preset)
    }
    // Exact SpatialFlow mutual exclusion: 8D and Studio Reverb don't stack
    fun set8DEnabled(enabled: Boolean) = mutate(true) { s ->
        s.copy(is8DEnabled = enabled, isReverbEnabled = if (enabled) false else s.isReverbEnabled)
    }
    fun set8DSpeed(speedHz: Float) = mutate { it.copy(speed8D = speedHz.coerceIn(0.03f, 0.40f)) }
    fun set8DReverb(reverb: Float) = mutate { it.copy(reverb8D = reverb.coerceIn(0f, 0.40f)) }
    fun setReverbEnabled(enabled: Boolean) = mutate(true) { s ->
        s.copy(
            isReverbEnabled = enabled,
            is8DEnabled = if (enabled) false else s.is8DEnabled,
            reverbPreset = if (enabled && s.reverbPreset == 0) 1 else s.reverbPreset,
        )
    }
    fun setReverbPreset(preset: Int) = mutate(true) { it.copy(reverbPreset = preset.coerceIn(0, 5)) }
    fun setReverbIntensity(intensity: Float) = mutate { it.copy(reverbIntensity = intensity.coerceIn(0f, 1f)) }

    // ─── Dynamics & Volume ──────────────────────────────────────────────────
    fun setCompressor(
        enabled: Boolean,
        thresholdDb: Float,
        ratio: Float,
        attackMs: Float,
        releaseMs: Float,
        makeupDb: Float,
        kneeDb: Float,
    ) = mutate(true) {
        it.copy(
            isCompressorEnabled = enabled,
            compressorThresholdDb = thresholdDb.coerceIn(-40f, 0f),
            compressorRatio = ratio.coerceIn(1f, 20f),
            compressorAttackMs = attackMs.coerceIn(0.5f, 100f),
            compressorReleaseMs = releaseMs.coerceIn(20f, 1000f),
            compressorMakeupDb = makeupDb.coerceIn(0f, 12f),
            compressorKneeDb = kneeDb.coerceIn(0f, 24f),
        )
    }
    fun applyCompressorPreset(preset: CompressorPreset) = mutate(true) {
        it.copy(
            isCompressorEnabled = true,
            compressorThresholdDb = preset.thresholdDb,
            compressorRatio = preset.ratio,
            compressorAttackMs = preset.attackMs,
            compressorReleaseMs = preset.releaseMs,
            compressorMakeupDb = preset.makeupGainDb,
            compressorKneeDb = preset.kneeDb,
        )
    }
    fun setSmartVolume(enabled: Boolean, strength: SmartVolumeStrength) = mutate(true) {
        it.copy(isSmartVolumeEnabled = enabled, smartVolumeStrength = strength)
    }
    fun setReplayGain(mode: ReplayGainMode, preampDb: Float, untaggedPreampDb: Float, preventClipping: Boolean) = mutate(true) {
        it.copy(
            replayGainMode = mode,
            replayGainPreampDb = preampDb.coerceIn(-12f, 12f),
            replayGainUntaggedPreampDb = untaggedPreampDb.coerceIn(-12f, 6f),
            replayGainPreventClipping = preventClipping,
        )
    }

    // ─── Playback & Balance ─────────────────────────────────────────────────
    fun setBalanceEnabled(enabled: Boolean) = mutate(true) { it.copy(isBalanceEnabled = enabled) }
    fun setBalance(pos: Float) = mutate { it.copy(balancePosition = pos.coerceIn(-50f, 50f)) }
    fun setSpeedEnabled(enabled: Boolean) {
        mutate(true) { it.copy(isSpeedEnabled = enabled) }
        val s = _state.value
        onSpeedChanged?.invoke(s.isSpeedEnabled, s.playbackSpeed, s.isPitchMatched)
    }
    fun setPlaybackSpeed(speed: Float) {
        mutate { it.copy(playbackSpeed = speed.coerceIn(0.5f, 2.0f)) }
        val s = _state.value
        onSpeedChanged?.invoke(s.isSpeedEnabled, s.playbackSpeed, s.isPitchMatched)
    }
    fun setPitchMatched(matched: Boolean) {
        mutate(true) { it.copy(isPitchMatched = matched) }
        val s = _state.value
        onSpeedChanged?.invoke(s.isSpeedEnabled, s.playbackSpeed, s.isPitchMatched)
    }
}

/**
 * Exact 4-processor chain matching SpatialFlow's CrossfadePlayerManager ordering:
 * 1. [SpatialFlowMasterDspProcessor] (64-bit EQ, AutoEQ, Enhancers, Crossfeed, Balance, Comp, Limiter)
 * 2. [ReverbAudioProcessor] (Schroeder 8 comb / 4 allpass)
 * 3. [EightDAudioProcessor] (2048-LUT constant-power orbit + Moorer ambience)
 * 4. [SpatialAudioProcessor] (M/S 2.1 widening + 15 ms ITD + 3.5 kHz head shadow)
 */
@OptIn(UnstableApi::class)
class SpatialFlowEffectsChain(publishMeters: Boolean = true) {
    val masterDsp = SpatialFlowMasterDspProcessor(publishMeters = publishMeters)
    val reverb = ReverbAudioProcessor()
    val eightD = EightDAudioProcessor()
    val spatial3D = SpatialAudioProcessor()

    private val processors = arrayOf(masterDsp, reverb, eightD, spatial3D)

    @Volatile
    var isDspBypassed: Boolean = false
        set(value) {
            field = value
            masterDsp.isDspBypassed = value
            if (value) {
                reverb.enabled = false
                eightD.enabled = false
                spatial3D.enabled = false
            } else {
                applySettings(lastSettings)
            }
        }

    @Volatile
    private var lastSettings: EffectsSettingsState = EffectsSettingsState()
    private var configuredRate = 0
    private var configuredChannels = 0
    private var configuredEncoding = C.ENCODING_INVALID

    fun applySettings(state: EffectsSettingsState) {
        lastSettings = state
        val active = state.masterEnabled && !isDspBypassed
        masterDsp.updateSettings(state)
        masterDsp.isDspBypassed = isDspBypassed
        reverb.enabled = active && state.isReverbEnabled
        reverb.intensity = state.reverbIntensity.coerceIn(0f, 1f)
        reverb.preset = state.reverbPreset
        eightD.enabled = active && state.is8DEnabled
        eightD.rotationSpeedHz = state.speed8D
        eightD.roomReverbIntensity = state.reverb8D
        spatial3D.enabled = active && state.isSpatialAudioEnabled
    }

    fun setTrackGainDb(gainDb: Float) {
        masterDsp.setTrackGainDb(gainDb)
    }

    fun hasActiveEffect(): Boolean = !isDspBypassed && SpatialFlowEffectsController.computeActive(lastSettings)

    /**
     * Runs [inputBuffer] through all 4 exact SpatialFlow processors when active.
     * Returns either the original buffer (if bypassed/unsupported) or the processed output buffer.
     */
    fun process(
        inputBuffer: ByteBuffer,
        sampleRate: Int,
        channelCount: Int,
        encoding: Int,
    ): ByteBuffer {
        if (!hasActiveEffect()) return inputBuffer
        if (!inputBuffer.hasRemaining()) return inputBuffer
        if (!PcmSampleCodec.isSupportedEncoding(encoding) || channelCount !in 1..2 || sampleRate <= 0) {
            return inputBuffer
        }
        if (configuredRate != sampleRate || configuredChannels != channelCount || configuredEncoding != encoding) {
            val fmt = AudioProcessor.AudioFormat(sampleRate, channelCount, encoding)
            configuredRate = sampleRate
            configuredChannels = channelCount
            configuredEncoding = encoding
            for (p in processors) {
                p.reset()
                p.configure(fmt)
                p.flush()
            }
        }
        var current = inputBuffer
        for (p in processors) {
            if (!current.hasRemaining()) break
            p.queueInput(current)
            current = p.getOutput()
        }
        return current
    }

    fun flush() {
        for (p in processors) p.flush()
    }

    fun reset() {
        configuredRate = 0
        configuredChannels = 0
        configuredEncoding = C.ENCODING_INVALID
        for (p in processors) p.reset()
    }
}
