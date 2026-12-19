package com.lastwave.app.diagnostics

import android.content.Context
import android.content.SharedPreferences

/**
 * Pure state-machine logic for Safe-Mode cold-start crash loop protection.
 * If 3 consecutive cold starts fail to reach [markStable] within [crashWindowMs],
 * [safeModeActive] flips to true so custom visual overlays/widgets/list-backgrounds
 * are bypassed on the next launch.
 */
internal class SafeModeStateMachine(
    private val crashThreshold: Int = 3,
    private val crashWindowMs: Long = 60_000L,
) {
    data class State(
        val consecutiveCrashCount: Int = 0,
        val lastStartAtMillis: Long = 0L,
        val safeModeActive: Boolean = false,
        val stableStreak: Int = 0,
    )

    fun onColdStart(current: State, nowMillis: Long, hadUncleanExit: Boolean): State {
        if (!hadUncleanExit) {
            return current.copy(lastStartAtMillis = nowMillis)
        }
        val withinWindow = current.lastStartAtMillis > 0L &&
            (nowMillis - current.lastStartAtMillis) <= crashWindowMs
        val nextCount = if (withinWindow) current.consecutiveCrashCount + 1 else 1
        val triggered = current.safeModeActive || nextCount >= crashThreshold
        return State(
            consecutiveCrashCount = nextCount,
            lastStartAtMillis = nowMillis,
            safeModeActive = triggered,
            // A fresh crash invalidates any clean-start streak.
            stableStreak = 0,
        )
    }

    /**
     * A triggered guard must not strand the user's overlays forever. Three
     * consecutive clean starts clear safe mode; the user can also clear it
     * explicitly from the reachable Extra UI settings page.
     */
    fun onStartupStable(current: State): State {
        val streak = current.stableStreak + 1
        return current.copy(
            consecutiveCrashCount = 0,
            stableStreak = streak,
            safeModeActive = current.safeModeActive && streak < STABLE_STREAK_TO_CLEAR,
        )
    }

    fun onResetSafeMode(): State = State()

    companion object {
        const val STABLE_STREAK_TO_CLEAR = 3
    }
}

object SafeModeGuard {
    private const val PREFS_NAME = "lastwave_safe_mode"
    private const val KEY_CRASH_COUNT = "crash_count"
    private const val KEY_LAST_START_MS = "last_start_ms"
    private const val KEY_IN_FLIGHT = "startup_in_flight"
    private const val KEY_SAFE_MODE = "safe_mode_active"
    private const val KEY_STABLE_STREAK = "stable_streak"

    private val machine = SafeModeStateMachine()

    @Volatile
    var isSafeModeActive: Boolean = false
        private set

    fun onAppAttach(context: Context, nowMillis: Long = System.currentTimeMillis()) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val hadUncleanExit = prefs.getBoolean(KEY_IN_FLIGHT, false)
        val current = SafeModeStateMachine.State(
            consecutiveCrashCount = prefs.getInt(KEY_CRASH_COUNT, 0),
            lastStartAtMillis = prefs.getLong(KEY_LAST_START_MS, 0L),
            safeModeActive = prefs.getBoolean(KEY_SAFE_MODE, false),
            stableStreak = prefs.getInt(KEY_STABLE_STREAK, 0),
        )
        val next = machine.onColdStart(current, nowMillis, hadUncleanExit)
        isSafeModeActive = next.safeModeActive
        prefs.edit()
            .putInt(KEY_CRASH_COUNT, next.consecutiveCrashCount)
            .putLong(KEY_LAST_START_MS, next.lastStartAtMillis)
            .putBoolean(KEY_SAFE_MODE, next.safeModeActive)
            .putInt(KEY_STABLE_STREAK, next.stableStreak)
            .putBoolean(KEY_IN_FLIGHT, true)
            .commit()
    }

    fun markStartupStable(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        // LastWaveApplication marks stability from several delayed blocks per
        // launch; only the first mark (in-flight true -> false) may advance
        // the clean-start streak, or one launch would clear safe mode alone.
        if (!prefs.getBoolean(KEY_IN_FLIGHT, false)) return
        val current = SafeModeStateMachine.State(
            consecutiveCrashCount = prefs.getInt(KEY_CRASH_COUNT, 0),
            lastStartAtMillis = prefs.getLong(KEY_LAST_START_MS, 0L),
            safeModeActive = prefs.getBoolean(KEY_SAFE_MODE, false),
            stableStreak = prefs.getInt(KEY_STABLE_STREAK, 0),
        )
        val next = machine.onStartupStable(current)
        isSafeModeActive = next.safeModeActive
        prefs.edit()
            .putInt(KEY_CRASH_COUNT, next.consecutiveCrashCount)
            .putInt(KEY_STABLE_STREAK, next.stableStreak)
            .putBoolean(KEY_SAFE_MODE, next.safeModeActive)
            .putBoolean(KEY_IN_FLIGHT, false)
            .apply()
    }

    fun clearSafeMode(context: Context) {
        isSafeModeActive = false
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putInt(KEY_CRASH_COUNT, 0)
            .putInt(KEY_STABLE_STREAK, 0)
            .putBoolean(KEY_IN_FLIGHT, false)
            .putBoolean(KEY_SAFE_MODE, false)
            .apply()
    }
}
