package com.lastwave.app.ui.spatial

import androidx.lifecycle.ViewModel
import com.lastwave.app.playback.MusicPlayer
import com.lastwave.app.spatial.BinauralCircleEngine
import com.lastwave.app.spatial.Spatial8dConfig
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

@HiltViewModel
class BinauralCircleViewModel @Inject constructor(
    private val player: MusicPlayer,
) : ViewModel() {

    private val engine = BinauralCircleEngine()
    val state = engine.state
    val spatial8d: StateFlow<Spatial8dConfig> = player.spatial8dStage.config

    fun currentMusicAzimuthDeg(): Float = player.spatial8dStage.currentAzimuthDeg

    fun updateSpatial8d(
        enabled: Boolean = spatial8d.value.enabled,
        mode: Int = spatial8d.value.effectiveMode,
        azimuthDeg: Float = spatial8d.value.azimuthDeg,
        speedHz: Float = spatial8d.value.speedHz,
        intensity: Float = spatial8d.value.intensity,
        roomMix: Float = spatial8d.value.roomMix,
    ) = player.updateSpatial8d(
        enabled = enabled,
        mode = mode,
        azimuthDeg = azimuthDeg,
        speedHz = speedHz,
        intensity = intensity,
        roomMix = roomMix,
    )

    fun resetSpatial8d() = player.resetSpatial8dToDefault()

    fun previewSpatial8d(transform: (Spatial8dConfig) -> Spatial8dConfig) {
        player.spatial8dStage.update(transform)
    }

    fun toggle() = engine.setPlaying(!engine.state.value.playing)

    fun setMalletEnabled(enabled: Boolean) = engine.setMalletEnabled(enabled)

    override fun onCleared() {
        engine.release()
    }
}
