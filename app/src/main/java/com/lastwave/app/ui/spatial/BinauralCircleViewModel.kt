package com.lastwave.app.ui.spatial

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lastwave.app.playback.HeadOrientation
import com.lastwave.app.playback.HeadTrackingController
import com.lastwave.app.playback.MusicPlayer
import com.lastwave.app.playback.SpatialTelemetry
import com.lastwave.app.spatial.BinauralCircleEngine
import com.lastwave.app.spatial.Spatial8dConfig
import com.lastwave.app.spatial.SpatialPreset
import com.lastwave.app.spatial.SpatialPresetParams
import com.lastwave.app.spatial.SpatialPresets
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class BinauralCircleViewModel @Inject constructor(
    private val player: MusicPlayer,
    private val headTracking: HeadTrackingController,
) : ViewModel() {

    private val engine = BinauralCircleEngine()
    val state = engine.state
    val spatial8d: StateFlow<Spatial8dConfig> = player.spatial8dStage.config
    val headOrientation: StateFlow<HeadOrientation> = headTracking.orientation

    private val _headTrackingEnabled = MutableStateFlow(player.latestPlaybackSettings.spatialHeadTrackingEnabled)
    val headTrackingEnabled: StateFlow<Boolean> = _headTrackingEnabled.asStateFlow()

    private val _presets = MutableStateFlow(
        SpatialPresets.decodeLibrary(player.latestPlaybackSettings.spatial8dPresetsJson),
    )
    val presets: StateFlow<List<SpatialPreset>> = _presets.asStateFlow()

    private val _telemetry = MutableStateFlow<SpatialTelemetry?>(null)
    val telemetry: StateFlow<SpatialTelemetry?> = _telemetry.asStateFlow()

    private val _hrtfProfileName = MutableStateFlow(player.latestPlaybackSettings.spatialHrtfProfileName)
    val hrtfProfileName: StateFlow<String> = _hrtfProfileName.asStateFlow()

    init {
        // Telemetry strip polling while this screen owns the stage.
        viewModelScope.launch {
            while (true) {
                _telemetry.value = player.spatialTelemetry()
                delay(100)
            }
        }
    }

    fun currentMusicAzimuthDeg(): Float = player.spatial8dStage.currentAzimuthDeg
    fun currentMusicElevationDeg(): Float = player.spatial8dStage.currentElevationDeg
    fun currentMusicDistanceM(): Float = player.spatial8dStage.currentDistanceM

    fun updateSpatial8d(
        enabled: Boolean = spatial8d.value.enabled,
        speedHz: Float = spatial8d.value.speedHz,
        intensity: Float = spatial8d.value.intensity,
        roomMix: Float = spatial8d.value.roomMix,
    ) = player.updateSpatial8d(
        enabled = enabled,
        speedHz = speedHz,
        intensity = intensity,
        roomMix = roomMix,
    )

    fun applyConfig(config: Spatial8dConfig) {
        player.spatial8dStage.setConfig(config)
        player.updateSpatial8d(
            enabled = config.enabled,
            speedHz = config.speedHz,
            intensity = config.intensity,
            roomMix = config.roomMix,
            trajectoryMode = config.trajectoryMode,
            elevationDeg = config.elevationDeg,
            distanceM = config.distanceM,
            vocalLock = config.vocalLock,
            bassAnchorEnabled = config.bassAnchorEnabled,
            bassCutoffHz = config.bassCutoffHz,
            roomPreset = config.roomPreset,
            crossfeed = config.crossfeed,
            bpm = config.bpm,
            bpmSyncEnabled = config.bpmSyncEnabled,
            beatsPerOrbit = config.beatsPerOrbit,
            arcDeg = config.arcDeg,
            manualAzimuthDeg = config.manualAzimuthDeg,
            hrtfBackendEnabled = config.hrtfBackendEnabled,
        )
    }

    fun previewSpatial8d(transform: (Spatial8dConfig) -> Spatial8dConfig) {
        player.spatial8dStage.update(transform)
    }

    /** Applies a full config transform and persists it (sliders commit here). */
    fun updateSpatial(transform: (Spatial8dConfig) -> Spatial8dConfig) {
        applyConfig(transform(spatial8d.value))
    }

    fun clearHrtf() {
        player.clearSpatialHrtf()
        applyConfig(spatial8d.value.copy(hrtfBackendEnabled = false))
        setHrtfProfileName("")
    }

    fun setHeadTrackingEnabled(enabled: Boolean) {
        _headTrackingEnabled.value = enabled
        player.setSpatialHeadTrackingEnabled(enabled)
        if (enabled) headTracking.start() else headTracking.stop()
    }

    /** Starts the sensor while the screen is visible (paired with [stopHeadTracking]). */
    fun startHeadTrackingIfEnabled() {
        if (_headTrackingEnabled.value) headTracking.start()
    }

    fun stopHeadTracking() {
        headTracking.stop()
    }

    fun recenterHead() = headTracking.recenter()

    fun savePreset(name: String) {
        val trimmed = name.trim().take(48)
        if (trimmed.isEmpty()) return
        val preset = SpatialPreset(trimmed, SpatialPresetParams.fromConfig(spatial8d.value))
        val updated = (_presets.value.filter { it.name != trimmed } + preset)
            .sortedBy { it.name.lowercase() }
        _presets.value = updated
        player.setSpatialPresetsJson(SpatialPresets.encodeLibrary(updated))
    }

    fun deletePreset(preset: SpatialPreset) {
        val updated = _presets.value.filter { it.name != preset.name }
        _presets.value = updated
        player.setSpatialPresetsJson(SpatialPresets.encodeLibrary(updated))
    }

    fun applyPreset(preset: SpatialPreset) {
        applyConfig(preset.params.toConfig(enabled = spatial8d.value.enabled))
    }

    fun resetSpatial8d() {
        applyConfig(Spatial8dConfig(enabled = spatial8d.value.enabled))
    }

    /** Share payload for the current config (JSON text for clipboard/intent). */
    fun sharePayload(): String =
        SpatialPresets.encodeShare(
            SpatialPreset("My 8D preset", SpatialPresetParams.fromConfig(spatial8d.value)),
        )

    fun importSharePayload(text: String): Boolean {
        val preset = SpatialPresets.decodeShare(text.trim()) ?: return false
        applyPreset(preset)
        return true
    }

    fun setHrtfProfileName(name: String) {
        _hrtfProfileName.value = name
        player.setSpatialHrtfProfileName(name)
    }

    fun toggle() = engine.setPlaying(!engine.state.value.playing)

    fun setMalletEnabled(enabled: Boolean) = engine.setMalletEnabled(enabled)

    override fun onCleared() {
        engine.release()
        headTracking.stop()
    }
}
