package com.lastwave.app.ui.dsp

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lastwave.app.dsp.DspChainPreset
import com.lastwave.app.dsp.DspChainRepository
import com.lastwave.app.dsp.DspNodeId
import com.lastwave.app.playback.NativeAudioEngine
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class DspChainViewModel @Inject constructor(
    private val repo: DspChainRepository,
    private val nativeAudioEngine: NativeAudioEngine,
) : ViewModel() {

    val preset: StateFlow<DspChainPreset> = repo.preset
    val activeLayers = repo.activeLayers
    val liveprogSliders = repo.liveprogSliders
    val liveprogError = repo.liveprogError

    private val _jsonStatus = MutableStateFlow<String?>(null)
    val jsonStatus: StateFlow<String?> = _jsonStatus.asStateFlow()

    fun toggleNode(id: DspNodeId) = repo.toggleNode(id)
    fun moveNode(from: Int, to: Int) = repo.moveNode(from, to)
    fun undo() = repo.undo()
    fun redo() = repo.redo()
    fun canUndo(): Boolean = repo.canUndo()
    fun canRedo(): Boolean = repo.canRedo()

    fun updatePreset(transform: (DspChainPreset) -> DspChainPreset) = repo.updatePreset(transform)

    fun savePreset(name: String) {
        viewModelScope.launch {
            repo.saveCurrentPreset(name)
            _jsonStatus.value = "Saved '$name'"
        }
    }

    fun exportJson(): String = repo.exportJson()

    fun importJson(raw: String) {
        repo.importJson(raw)
            .onSuccess { _jsonStatus.value = "Imported '${it.name}'" }
            .onFailure { _jsonStatus.value = "Invalid JSON: ${it.message}" }
    }

    fun compileLiveprog(script: String) {
        viewModelScope.launch {
            repo.compileLiveprog(script)
        }
    }

    fun setLiveprogSlider(idx: Int, value: Float) = repo.setLiveprogSlider(idx, value)

    fun readGraphTelemetry(out: FloatArray): Boolean = nativeAudioEngine.getGraphTelemetry(out)
}
