package com.lastwave.app.dsp

import com.lastwave.app.data.local.db.DspChainPresetDao
import com.lastwave.app.data.local.db.DspChainPresetEntity
import com.lastwave.app.playback.NativeAudioEngine
import dagger.Lazy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class LiveprogSliderUi(
    val name: String,
    val value: Float,
    val min: Float,
    val max: Float,
    val step: Float,
)

@Singleton
class DspChainRepository @Inject constructor(
    private val nativeAudioEngine: Lazy<NativeAudioEngine>,
    private val presetDao: DspChainPresetDao,
) {
    private val _preset = MutableStateFlow(DspChainPreset())
    val preset: StateFlow<DspChainPreset> = _preset.asStateFlow()

    private val _activeLayers = MutableStateFlow<List<ActiveLayerReason>>(emptyList())
    val activeLayers: StateFlow<List<ActiveLayerReason>> = _activeLayers.asStateFlow()

    private val _liveprogSliders = MutableStateFlow<List<LiveprogSliderUi>>(emptyList())
    val liveprogSliders: StateFlow<List<LiveprogSliderUi>> = _liveprogSliders.asStateFlow()

    private val _liveprogError = MutableStateFlow<String?>(null)
    val liveprogError: StateFlow<String?> = _liveprogError.asStateFlow()

    private val undoStack = ArrayDeque<DspChainPreset>(20)
    private val redoStack = ArrayDeque<DspChainPreset>(20)

    fun observeSavedPresets(): Flow<List<DspChainPresetEntity>> = presetDao.observeAll()

    fun canUndo(): Boolean = undoStack.isNotEmpty()
    fun canRedo(): Boolean = redoStack.isNotEmpty()

    fun updatePreset(transform: (DspChainPreset) -> DspChainPreset) {
        val current = _preset.value
        val next = transform(current).clamped()
        if (next == current) return
        if (undoStack.size >= 20) undoStack.removeFirst()
        undoStack.addLast(current)
        redoStack.clear()
        _preset.value = next
        applyToEngine(next)
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        val prev = undoStack.removeLast()
        redoStack.addLast(_preset.value)
        _preset.value = prev
        applyToEngine(prev)
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        val next = redoStack.removeLast()
        undoStack.addLast(_preset.value)
        _preset.value = next
        applyToEngine(next)
    }

    fun moveNode(fromIndex: Int, toIndex: Int) {
        updatePreset { p ->
            val list = p.nodes.toMutableList()
            if (fromIndex !in list.indices || toIndex !in list.indices) return@updatePreset p
            val item = list.removeAt(fromIndex)
            list.add(toIndex, item)
            p.copy(nodes = list)
        }
    }

    fun toggleNode(id: DspNodeId) {
        updatePreset { p ->
            p.copy(nodes = p.nodes.map { if (it.id == id) it.copy(enabled = !it.enabled) else it })
        }
    }

    fun applyTrackContext(ctx: TrackMetadataContext) {
        val (layered, reasons) = AutoDspLayerEngine.evaluate(_preset.value, ctx)
        _activeLayers.value = reasons
        applyToEngine(layered, isLossless = ctx.isLossless)
    }

    suspend fun onOutputRouteChanged(fingerprint: OutputRouteFingerprint, isBuiltInSpeaker: Boolean) {
        val entity = withContext(Dispatchers.IO) {
            presetDao.findByFingerprint(fingerprint.key())
        }
        if (entity != null) {
            if (entity.isHardBypass) {
                val bypassed = _preset.value.copy(
                    nodes = _preset.value.nodes.map { it.copy(enabled = false) },
                )
                _preset.value = bypassed
                applyToEngine(bypassed)
                return
            }
            DspPresetSerializer.decode(entity.jsonPayload).getOrNull()?.let { decoded ->
                _preset.value = decoded
                applyToEngine(decoded)
                return
            }
        }
        if (isBuiltInSpeaker) {
            val spk = DspChainPreset.speakerOptimizationPreset()
            _preset.value = spk
            applyToEngine(spk)
        }
    }

    suspend fun saveCurrentPreset(
        name: String,
        fingerprint: OutputRouteFingerprint? = null,
        isSpeakerOpt: Boolean = false,
        isHardBypass: Boolean = false,
    ) = withContext(Dispatchers.IO) {
        val p = _preset.value.copy(name = name)
        presetDao.upsert(
            DspChainPresetEntity(
                id = UUID.randomUUID().toString(),
                name = name,
                jsonPayload = DspPresetSerializer.encode(p),
                outputFingerprint = fingerprint?.key(),
                isSpeakerOpt = isSpeakerOpt,
                isHardBypass = isHardBypass,
                updatedAtMillis = System.currentTimeMillis(),
            ),
        )
    }

    fun exportJson(): String = DspPresetSerializer.encode(_preset.value)

    fun importJson(raw: String): Result<DspChainPreset> =
        DspPresetSerializer.decode(raw).onSuccess { decoded ->
            updatePreset { decoded }
        }

    suspend fun loadConvolverWav(bytes: ByteArray, autoGain: Boolean = true): Boolean =
        withContext(Dispatchers.IO) {
            val decoded = IrWavDecoder.decodeWav(bytes) ?: return@withContext false
            nativeAudioEngine.get().loadConvolverIr(decoded.interleaved, decoded.channels, autoGain)
        }

    suspend fun loadVdcProfile(text: String): Boolean =
        withContext(Dispatchers.IO) {
            nativeAudioEngine.get().loadVdcText(text)
        }

    suspend fun compileLiveprog(script: String): Boolean =
        withContext(Dispatchers.Default) {
            val res = nativeAudioEngine.get().compileLiveprog(script)
            if (res.startsWith("OK:")) {
                val body = res.removePrefix("OK:")
                val parsed = if (body.isBlank()) {
                    emptyList()
                } else {
                    body.split(';').mapNotNull { entry ->
                        val parts = entry.split(',')
                        if (parts.size < 5) null else LiveprogSliderUi(
                            name = parts[0],
                            value = parts[1].toFloatOrNull() ?: 0f,
                            min = parts[2].toFloatOrNull() ?: 0f,
                            max = parts[3].toFloatOrNull() ?: 1f,
                            step = parts[4].toFloatOrNull() ?: 0.01f,
                        )
                    }
                }
                _liveprogSliders.value = parsed
                _liveprogError.value = null
                true
            } else {
                _liveprogError.value = res.removePrefix("ERR:")
                false
            }
        }

    fun setLiveprogSlider(idx: Int, value: Float) {
        _liveprogSliders.value = _liveprogSliders.value.mapIndexed { i, s ->
            if (i == idx) s.copy(value = value) else s
        }
        nativeAudioEngine.get().setLiveprogSlider(idx, value)
    }

    private fun applyToEngine(p: DspChainPreset, isLossless: Boolean = false) {
        val eng = nativeAudioEngine.get()
        val nodeTypes = IntArray(p.nodes.size) { p.nodes[it].id.nativeId }
        val enabled = BooleanArray(p.nodes.size) { p.nodes[it].enabled }
        val wetMixes = FloatArray(p.nodes.size) { p.nodes[it].wetMix }
        eng.setGraphSnapshot(nodeTypes, enabled, wetMixes)

        fun node(id: DspNodeId) = p.nodes.firstOrNull { it.id == id }
        val lim = node(DspNodeId.LIMITER)
        eng.setTruePeakLimiter(lim?.enabled == true, p.limiterCeilingDbfs, p.limiterReleaseMs, p.limiterSoftClip)

        val iso = node(DspNodeId.EQUAL_LOUDNESS)
        eng.setIso226Loudness(iso?.enabled == true, p.iso226RefPhon, p.iso226CurPhon, p.iso226Amount)

        val tube = node(DspNodeId.TUBE_TAPE)
        eng.setTubeTape(tube?.enabled == true, p.tubeMode, p.tubeDriveDb, p.tubeWarmth, tube?.wetMix ?: 0.5f)

        val exc = node(DspNodeId.SPECTRUM_EXCITER)
        eng.setSpectrumExciter(exc?.enabled == true, p.exciterIntensity, p.exciterCutoffHz, p.exciterLossyOnly, isLossless)

        val sub = node(DspNodeId.SUB_BASS)
        eng.setSubHarmonicBass(sub?.enabled == true, p.subBassAmount, p.dynBassDb, 90f)

        val rev = node(DspNodeId.REVERB)
        eng.setRoomReverb(rev?.enabled == true, p.reverbSize, p.reverbDamp, p.reverbWidth, 15f, rev?.wetMix ?: 0.25f)

        val echo = node(DspNodeId.ECHO_DELAY)
        eng.setStereoEcho(echo?.enabled == true, p.echoDelayMs, p.echoFeedback, 0.4f, echo?.wetMix ?: 0.2f)

        val voice = node(DspNodeId.VOICE_ISOLATION)
        eng.setVoiceAndPan(p.pan, voice?.enabled == true, p.voiceIsolationAmount, p.voiceIsolationMode)

        val binaural = node(DspNodeId.BINAURAL_UPMIX)
        eng.setSpatial8d(
            mode = if (binaural?.enabled == true) p.spatialMode.coerceIn(1, 2) else 0,
            azimuthDeg = p.spatialAzimuthDeg,
            speedHz = p.spatialSpeedHz,
            intensity = binaural?.wetMix ?: 0.80f,
            roomMix = p.spatialRoomMix,
            backend = 0,
        )

        val conv = node(DspNodeId.CONVOLVER)
        eng.setConvolverParams(conv?.enabled == true, conv?.wetMix ?: 1f, 0f)

        val vdc = node(DspNodeId.VIPER_DDC)
        eng.setVdcParams(vdc?.enabled == true, vdc?.wetMix ?: 1f)

        val lp = node(DspNodeId.LIVEPROG)
        eng.setLiveprogEnabled(lp?.enabled == true)
    }
}
