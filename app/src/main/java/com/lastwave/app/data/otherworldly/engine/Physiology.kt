package com.lastwave.app.data.otherworldly.engine

/**
 * Physiology Sequencer (2.2) + Heartbeat-Locked Playback (4.1) + Breath-Locked
 * Focus (4.2) + Sleep-Cycle Theatre (4.3) math. Pure: callers feed heart-rate
 * samples from the watch and get tempo/energy targets back. Targets steer
 * track *selection* (tempo-bending audio would change pitch — never done).
 */
object Physiology {

    enum class HeartZone { REST, WARM_UP, FAT_BURN, CARDIO, PEAK }

    fun zoneFor(bpm: Int, restingBpm: Int): HeartZone {
        if (bpm <= 0) return HeartZone.REST
        val lift = bpm - restingBpm.coerceIn(40, 90)
        return when {
            lift < 15 -> HeartZone.REST
            lift < 35 -> HeartZone.WARM_UP
            lift < 60 -> HeartZone.FAT_BURN
            lift < 85 -> HeartZone.CARDIO
            else -> HeartZone.PEAK
        }
    }

    /** Energy target (0..1, taste-proxy space) each zone steers selection toward. */
    fun targetEnergy(zone: HeartZone): Float = when (zone) {
        HeartZone.REST -> 0.25f
        HeartZone.WARM_UP -> 0.45f
        HeartZone.FAT_BURN -> 0.65f
        HeartZone.CARDIO -> 0.85f
        HeartZone.PEAK -> 0.97f
    }

    /** Workout shape across a session: ramp up, hold, cool down. */
    fun workoutTargetEnergy(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        return when {
            p < 0.2f -> 0.35f + p / 0.2f * 0.4f // 0.35 -> 0.75 ramp
            p < 0.8f -> 0.78f + (p - 0.2f) / 0.6f * 0.19f // hold high
            else -> 0.97f - (p - 0.8f) / 0.2f * 0.62f // cool-down to 0.35
        }
    }

    /** Sleep descent: energy and volume fall across the night window. */
    fun sleepDescent(progress: Float): Pair<Float, Float> {
        val p = progress.coerceIn(0f, 1f)
        val energy = 0.55f * (1f - p) + 0.08f
        val volume = (1f - p * 0.8f).coerceIn(0.1f, 1f)
        return energy to volume
    }

    /**
     * Breath pacing toward 0.1 Hz resonance (~6 breaths/min): phase 0..1 of a
     * 10 s cycle, 4 s in / 6 s out. Returns inhale amount 0..1 for canvas and
     * haptic pacing. Entrainment aid, not a medical claim.
     */
    fun breathPhase(nowMs: Long, cycleMs: Long = 10_000L): Float {
        val t = (nowMs % cycleMs).toFloat() / cycleMs
        return if (t < 0.4f) t / 0.4f else 1f - (t - 0.4f) / 0.6f
    }

    /** HRV coherence band from RMSSD: LOW / SETTLING / COHERENT. */
    fun coherenceBand(rmssdMs: Float?): String = when {
        rmssdMs == null -> "No HRV signal"
        rmssdMs < 20f -> "Low coherence"
        rmssdMs < 50f -> "Settling"
        else -> "Coherent — deep focus range"
    }

    /**
     * Sustained-zone detector: a new zone must hold for [holdMs] before the
     * sequencer acts, so a single spike never retunes the set.
     */
    class ZoneStabilizer(private val holdMs: Long = 30_000L) {
        private var candidate: HeartZone? = null
        private var candidateSince = 0L
        private var stable: HeartZone = HeartZone.REST

        fun update(zone: HeartZone, nowMs: Long): HeartZone {
            if (zone == stable) { candidate = null; return stable }
            if (candidate != zone) { candidate = zone; candidateSince = nowMs; return stable }
            if (nowMs - candidateSince >= holdMs) { stable = zone; candidate = null }
            return stable
        }

        fun reset() { candidate = null; stable = HeartZone.REST }
    }
}
