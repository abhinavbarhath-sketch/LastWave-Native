package com.lastwave.app.playback.otherworldly

import com.lastwave.app.data.otherworldly.engine.BandLevels
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Collections
import java.util.WeakHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns the DEAF-FIRST band analysers (one per player sink, like music
 * haptics). The sink only feeds the live deck's analyser, so a muted
 * crossfade standby can never fire skin patterns for audio nobody hears.
 * Also estimates beat BPM from kick intervals for the watch pattern loop.
 */
@Singleton
class DeafBandController @Inject constructor() : BandListener {

    private val allTaps: MutableSet<BandAnalyzer> =
        Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<BandAnalyzer, Boolean>()))

    @Volatile private var activeTaps: List<BandAnalyzer> = emptyList()

    private val activeSources = Collections.synchronizedSet(HashSet<String>())

    /** Read by the sink on every buffer to gate the live tap. */
    @Volatile var isEnabled: Boolean = false
        private set

    private val _levels = MutableStateFlow(BandLevels())
    val levels: StateFlow<BandLevels> = _levels.asStateFlow()

    private val _kick = MutableStateFlow(false)
    val kick: StateFlow<Boolean> = _kick.asStateFlow()

    private val _vocalAccent = MutableStateFlow(false)
    val vocalAccent: StateFlow<Boolean> = _vocalAccent.asStateFlow()

    /** Estimated tempo from recent kick spacing; 0 until measured. */
    @Volatile var estimatedBpm: Float = 0f
        private set

    private var lastKickAtMs = 0L
    private val kickIntervalsMs = ArrayDeque<Long>()

    fun createAnalyzer(): BandAnalyzer = BandAnalyzer(this).also { allTaps.add(it) }

    /** Called by the sink for its live deck so only that tap analyses. */
    fun markLiveTap(tap: BandAnalyzer?) {
        activeTaps = listOfNotNull(tap)
        applyEnabled()
    }

    /** Multi-owner source gate so Otherworldly and Living UI never overwrite each other. */
    fun setSourceEnabled(source: String, on: Boolean) {
        synchronized(activeSources) {
            if (on) activeSources.add(source) else activeSources.remove(source)
            isEnabled = activeSources.isNotEmpty()
        }
        applyEnabled()
    }

    fun setEnabled(on: Boolean) = setSourceEnabled("default", on)

    private fun applyEnabled() {
        val live = activeTaps
        synchronized(allTaps) {
            allTaps.forEach { tap -> tap.isAnalysisActive = isEnabled && live.contains(tap) }
        }
        if (!isEnabled) {
            _levels.value = BandLevels()
            _kick.value = false
            _vocalAccent.value = false
            estimatedBpm = 0f
            kickIntervalsMs.clear()
            lastKickAtMs = 0L
        }
    }

    override fun onBands(levels: BandLevels, isKick: Boolean, isVocalAccent: Boolean) {
        _levels.value = levels
        _kick.value = isKick
        _vocalAccent.value = isVocalAccent
        if (isKick) {
            val now = System.currentTimeMillis()
            if (lastKickAtMs > 0L) {
                val interval = now - lastKickAtMs
                if (interval in 250L..2_000L) {
                    kickIntervalsMs.addLast(interval)
                    while (kickIntervalsMs.size > 8) kickIntervalsMs.removeFirst()
                    val avg = kickIntervalsMs.average()
                    if (avg > 0) estimatedBpm = (60_000.0 / avg).toFloat().coerceIn(40f..220f)
                }
            }
            lastKickAtMs = now
        }
    }

    override fun onBandsFlushed() {
        _kick.value = false
        _vocalAccent.value = false
    }
}
