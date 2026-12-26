package com.lastwave.app.ui.projectm

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import androidx.media3.common.C
import androidx.media3.common.Format
import com.lastwave.app.data.lyrics.LyricLine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import nl.neerdael.projectm.core.ProjectMCore
import nl.neerdael.projectm.core.ProjectMJNI
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections

@Immutable
data class ProjectMStudioState(
    val enabledInPlayer: Boolean = false,
    val category: String = "all",
    val autoChange: Boolean = true,
    val beatCuts: Boolean = false,
    val presetDurationSec: Int = 30,
    val softCutDurationSec: Int = 4,
    val transitionMode: Int = ProjectMJNI.TRANSITION_AUTO,
    val frameDivisor: Int = 1, // 1 = full refresh rate, 2 = Energy Saver half-rate
    val currentPresetName: String = "",
    val currentFps: Float = 0f,
    val customPackPath: String? = null,
    val floatingLyricsRunning: Boolean = false,

    // Shared live song & lyrics snapshot for CarpeLines cards & FloatingLyricsOverlay
    val trackTitle: String = "",
    val trackArtist: String = "",
    val trackAlbum: String = "",
    val artworkUrl: String? = null,
    val isPlaying: Boolean = false,
    val activeLyricLine: String = "",
    val secondaryLyricLine: String = "",
    val lyricLines: List<LyricLine> = emptyList(),
    val albumPrimaryArgb: Int? = null,
    val albumContainerArgb: Int? = null,
)

/**
 * Shared coordinator between LastWave's PCM audio sink, [ProjectMCore] /
 * [ProjectMJNI] (LGPL-2.1), [ProjectMWallpaperService], and the ported
 * CarpeLines (GPL-3.0) floating overlay & 25-template lyrics card studio.
 */
object ProjectMBridge {
    private const val PREFS = "projectm_studio_prefs"
    private const val MAX_WAVEFORM_SAMPLES = 512

    private val _state = MutableStateFlow(ProjectMStudioState())
    val state: StateFlow<ProjectMStudioState> = _state.asStateFlow()

    private val activeSurfaces = Collections.synchronizedSet(HashSet<String>())

    @Volatile
    var isAudioTapActive: Boolean = false
        private set

    @Volatile
    private var coreInitialized = false

    @Volatile
    private var prefs: SharedPreferences? = null

    private val scratchPcm = ThreadLocal.withInitial { ByteArray(MAX_WAVEFORM_SAMPLES) }

    fun init(context: Context) {
        val app = context.applicationContext
        if (prefs == null) {
            val sp = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            prefs = sp
            _state.update {
                it.copy(
                    enabledInPlayer = sp.getBoolean("enabled_in_player", false),
                    category = sp.getString("category", "all") ?: "all",
                    autoChange = sp.getBoolean("auto_change", true),
                    beatCuts = sp.getBoolean("beat_cuts", false),
                    presetDurationSec = sp.getInt("preset_duration", 30).coerceIn(5, 180),
                    softCutDurationSec = sp.getInt("soft_cut", 4).coerceIn(1, 15),
                    transitionMode = sp.getInt("transition_mode", ProjectMJNI.TRANSITION_AUTO),
                    frameDivisor = sp.getInt("frame_divisor", 1).coerceIn(1, 2),
                    customPackPath = sp.getString("custom_pack", null),
                )
            }
        }
        ensureEngineInitialized(app)
    }

    fun ensureEngineInitialized(context: Context) {
        if (coreInitialized) return
        synchronized(this) {
            if (coreInitialized) return
            runCatching {
                ProjectMCore.init(context.applicationContext)
                applyNativeSettings(_state.value)
                coreInitialized = true
            }
        }
    }

    fun isGles3Supported(context: Context): Boolean = runCatching {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
        (am?.deviceConfigurationInfo?.reqGlEsVersion ?: 0) >= 0x30000
    }.getOrDefault(false)

    fun setSurfaceActive(source: String, active: Boolean) {
        synchronized(activeSurfaces) {
            if (active) activeSurfaces.add(source) else activeSurfaces.remove(source)
            isAudioTapActive = activeSurfaces.isNotEmpty()
        }
    }

    fun isOtherSurfaceActive(exceptSource: String): Boolean = synchronized(activeSurfaces) {
        activeSurfaces.any { it != exceptSource }
    }

    /**
     * Read-only PCM tap invoked directly from [com.lastwave.app.playback.NativeProcessingAudioSink].
     * Converts mono downmixed samples into unsigned 8-bit PCM (128 = silence) as expected by
     * [ProjectMJNI.addWaveform]. Never modifies the caller's ByteBuffer.
     */
    fun feedPcm(buffer: ByteBuffer, format: Format?) {
        if (!isAudioTapActive || !coreInitialized || format == null || !buffer.hasRemaining()) return
        val channels = format.channelCount.coerceAtLeast(1)
        val enc = format.pcmEncoding
        val bytesPerSample = when (enc) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_FLOAT, C.ENCODING_PCM_32BIT -> 4
            C.ENCODING_PCM_24BIT -> 3
            C.ENCODING_PCM_8BIT -> 1
            else -> return
        }
        val bytesPerFrame = bytesPerSample * channels
        val dup = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val totalFrames = dup.remaining() / bytesPerFrame
        if (totalFrames <= 0) return

        val out = scratchPcm.get() ?: return
        val outLen = minOf(totalFrames, MAX_WAVEFORM_SAMPLES)
        val stride = maxOf(1, totalFrames / outLen)
        val startPos = dup.position()

        var written = 0
        var frame = 0
        while (written < outLen && frame < totalFrames) {
            val frameOffset = startPos + frame * bytesPerFrame
            var sum = 0f
            for (ch in 0 until channels) {
                val pos = frameOffset + ch * bytesPerSample
                val sample = when (enc) {
                    C.ENCODING_PCM_FLOAT -> dup.getFloat(pos)
                    C.ENCODING_PCM_16BIT -> dup.getShort(pos) / 32768f
                    C.ENCODING_PCM_32BIT -> dup.getInt(pos) / 2147483648f
                    C.ENCODING_PCM_24BIT -> {
                        val b0 = dup.get(pos).toInt() and 0xFF
                        val b1 = dup.get(pos + 1).toInt() and 0xFF
                        val b2 = dup.get(pos + 2).toInt()
                        val v = (b2 shl 16) or (b1 shl 8) or b0
                        v / 8388608f
                    }
                    C.ENCODING_PCM_8BIT -> ((dup.get(pos).toInt() and 0xFF) - 128) / 128f
                    else -> 0f
                }
                sum += sample
            }
            val mono = (sum / channels).coerceIn(-1f, 1f)
            out[written] = (128f + mono * 127f).toInt().coerceIn(0, 255).toByte()
            written++
            frame += stride
        }
        if (written > 0) {
            runCatching { ProjectMJNI.addWaveform(out, written) }
        }
    }

    private fun applyNativeSettings(st: ProjectMStudioState) {
        runCatching {
            ProjectMJNI.setMusicCategory(st.category)
            ProjectMJNI.setAutoChange(st.autoChange)
            ProjectMJNI.setBeatCuts(st.beatCuts)
            ProjectMJNI.setPresetDuration(st.presetDurationSec)
            ProjectMJNI.setSoftCutDuration(st.softCutDurationSec)
            ProjectMJNI.setTransitionMode(st.transitionMode, st.frameDivisor > 1)
            if (!st.customPackPath.isNullOrBlank()) {
                ProjectMJNI.setCustomPresetPack(st.customPackPath)
            }
        }
    }

    private fun persist(block: SharedPreferences.Editor.() -> Unit) {
        prefs?.edit()?.apply { block(); apply() }
    }

    fun setEnabledInPlayer(enabled: Boolean) {
        _state.update { it.copy(enabledInPlayer = enabled) }
        persist { putBoolean("enabled_in_player", enabled) }
    }

    fun setCategory(category: String) {
        _state.update { it.copy(category = category) }
        persist { putString("category", category) }
        runCatching { ProjectMJNI.setMusicCategory(category) }
    }

    fun setAutoChange(enabled: Boolean) {
        _state.update { it.copy(autoChange = enabled) }
        persist { putBoolean("auto_change", enabled) }
        runCatching { ProjectMJNI.setAutoChange(enabled) }
    }

    fun setBeatCuts(enabled: Boolean) {
        _state.update { it.copy(beatCuts = enabled) }
        persist { putBoolean("beat_cuts", enabled) }
        runCatching { ProjectMJNI.setBeatCuts(enabled) }
    }

    fun setPresetDuration(seconds: Int) {
        val safe = seconds.coerceIn(5, 180)
        _state.update { it.copy(presetDurationSec = safe) }
        persist { putInt("preset_duration", safe) }
        runCatching { ProjectMJNI.setPresetDuration(safe) }
    }

    fun setSoftCutDuration(seconds: Int) {
        val safe = seconds.coerceIn(1, 15)
        _state.update { it.copy(softCutDurationSec = safe) }
        persist { putInt("soft_cut", safe) }
        runCatching { ProjectMJNI.setSoftCutDuration(safe) }
    }

    fun setTransitionMode(mode: Int) {
        _state.update { it.copy(transitionMode = mode) }
        persist { putInt("transition_mode", mode) }
        runCatching { ProjectMJNI.setTransitionMode(mode, _state.value.frameDivisor > 1) }
    }

    fun setFrameDivisor(divisor: Int) {
        val safe = divisor.coerceIn(1, 2)
        _state.update { it.copy(frameDivisor = safe) }
        persist { putInt("frame_divisor", safe) }
        runCatching { ProjectMJNI.setTransitionMode(_state.value.transitionMode, safe > 1) }
    }

    fun setCustomPackPath(path: String?) {
        val normalized = path?.trim()?.takeIf { it.isNotEmpty() }
        _state.update { it.copy(customPackPath = normalized) }
        persist { putString("custom_pack", normalized) }
        runCatching { ProjectMJNI.setCustomPresetPack(normalized.orEmpty()) }
    }

    fun nextPreset(hardCut: Boolean = false) = runCatching { ProjectMJNI.nextPreset(hardCut) }
    fun previousPreset(hardCut: Boolean = false) = runCatching { ProjectMJNI.previousPreset(hardCut) }
    fun randomPreset(hardCut: Boolean = false) = runCatching { ProjectMJNI.randomPreset(hardCut) }

    fun publishTelemetry(fps: Float? = null, presetName: String? = null) {
        _state.update {
            it.copy(
                currentFps = fps ?: it.currentFps,
                currentPresetName = presetName ?: it.currentPresetName,
            )
        }
    }

    fun setFloatingLyricsRunning(running: Boolean) {
        _state.update { it.copy(floatingLyricsRunning = running) }
    }

    fun updateNowPlaying(
        title: String,
        artist: String,
        album: String,
        artworkUrl: String?,
        isPlaying: Boolean,
        albumPrimaryArgb: Int? = _state.value.albumPrimaryArgb,
        albumContainerArgb: Int? = _state.value.albumContainerArgb,
    ) {
        _state.update {
            it.copy(
                trackTitle = title,
                trackArtist = artist,
                trackAlbum = album,
                artworkUrl = artworkUrl,
                isPlaying = isPlaying,
                albumPrimaryArgb = albumPrimaryArgb,
                albumContainerArgb = albumContainerArgb,
            )
        }
    }

    fun updateLyrics(lines: List<LyricLine>, activeLine: String, secondaryLine: String) {
        _state.update {
            it.copy(
                lyricLines = lines,
                activeLyricLine = activeLine,
                secondaryLyricLine = secondaryLine,
            )
        }
    }
}
