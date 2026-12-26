package com.lastwave.app.playback.rhythm

import android.os.SystemClock
import com.lastwave.app.playback.haptics.HapticPulseListener
import kotlin.math.exp
import kotlin.math.max

/**
 * Beat envelope for the beat-synced fluid background: follows the rhythm level
 * (bass and mid hits) from the sink's [com.lastwave.app.playback.haptics.MusicHapticsAnalyzer],
 * so the artwork swells with every hit and settles between them.
 * Discrete kick triggers missed hits and re-fired on 808 rolls.
 */
object FluidRhythmEngine : HapticPulseListener {

    // Lyra Player's rhythm.attack_ms / rhythm.release_ms: soft swell, slow settle.
    private const val ATTACK_MS = 35f
    private const val RELEASE_MS = 180f

    @Volatile
    var currentRhythmValue: Float = 0f
        private set

    // Multi-band envelopes consumed by VoxelWall scenes alongside currentRhythmValue.
    @Volatile
    var bassEnergy: Float = 0f
        private set

    @Volatile
    var vocalEnergy: Float = 0f
        private set

    @Volatile
    var kickPulse: Float = 0f
        private set

    @Volatile
    var overallEnergy: Float = 0f
        private set

    private val activeSources = java.util.Collections.synchronizedSet(HashSet<String>())

    @Volatile
    private var enabledBacking: Boolean = false

    var isEnabled: Boolean
        get() = enabledBacking
        set(value) {
            setSourceEnabled("default", value)
        }

    fun setSourceEnabled(source: String, on: Boolean) {
        synchronized(activeSources) {
            if (on) activeSources.add(source) else activeSources.remove(source)
            enabledBacking = activeSources.isNotEmpty()
        }
    }

    // Only the playing deck's sink may feed levels: the crossfade standby sent
    // zeros 8x a second that cut swells short mid-beat.
    @Volatile
    var liveSink: com.lastwave.app.playback.NativeProcessingAudioSink? = null

    // PCM is analysed when it enters the sink, a whole AudioTrack buffer (2.7 s
    // on a tablet) before it is heard. Levels wait here as (due uptime ms,
    // level) until they are audible.
    private val pendingLevels = ArrayDeque<Pair<Long, Float>>()
    private var target = 0f
    private var targetBass = 0f
    private var targetVocal = 0f
    private var targetKick = 0f

    override fun onHapticPulse(
        bassEnergy: Float,
        vocalEnergy: Float,
        isKick: Boolean,
        isSharpTransient: Boolean,
        leadTimeMs: Long,
    ) {
        targetBass = bassEnergy.coerceIn(0f, 1f)
        targetVocal = vocalEnergy.coerceIn(0f, 1f)
        if (isKick || isSharpTransient) {
            targetKick = if (isKick) 1f else max(targetKick, 0.7f)
        }
    }

    override fun onRhythmLevel(level: Float, leadTimeMs: Long) {
        synchronized(pendingLevels) { pendingLevels.addLast(SystemClock.uptimeMillis() + leadTimeMs to level) }
    }

    override fun onAnalysisFlushed() = synchronized(pendingLevels) {
        pendingLevels.clear()
        targetBass = 0f
        targetVocal = 0f
        targetKick = 0f
    }

    /** Advanced every animation frame by the UI. */
    fun tick(dtSeconds: Float, isPlaying: Boolean): Float {
        val dtMs = (dtSeconds * 1000f).coerceIn(1f, 100f)
        if (!isEnabled || !isPlaying) {
            onAnalysisFlushed()
            target = 0f
        } else {
            val now = SystemClock.uptimeMillis()
            synchronized(pendingLevels) {
                // Several 10 ms windows come due per frame: keep the loudest so no hit is skipped.
                var due = -1f
                while (pendingLevels.isNotEmpty() && pendingLevels.first().first <= now) {
                    due = max(due, pendingLevels.removeFirst().second)
                }
                if (due >= 0f) target = due
            }
        }
        val tau = if (target > currentRhythmValue) ATTACK_MS else RELEASE_MS
        val step = 1f - exp(-dtMs / tau)
        currentRhythmValue = (currentRhythmValue + (target - currentRhythmValue) * step)
            .coerceIn(0f, 1f)
        bassEnergy = (bassEnergy + (targetBass - bassEnergy) * step).coerceIn(0f, 1f)
        vocalEnergy = (vocalEnergy + (targetVocal - vocalEnergy) * step).coerceIn(0f, 1f)
        kickPulse = (kickPulse + (targetKick - kickPulse) * (1f - exp(-dtMs / 110f))).coerceIn(0f, 1f)
        targetKick *= exp(-dtMs / 95f)
        overallEnergy = max(currentRhythmValue, (bassEnergy * 0.65f + vocalEnergy * 0.35f)).coerceIn(0f, 1f)
        return currentRhythmValue
    }
}
