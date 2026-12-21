package com.lastwave.app.ui.home

import com.lastwave.app.data.repository.HomeStats

internal fun homeListeningTimeSeconds(stats: HomeStats?, isLocalStatsMode: Boolean, elapsedSeconds: Int): Long {
    stats ?: return 0L
    // Last.fm gives play counts, not listening durations: never estimate the
    // lifetime total from scrobbles (fork rule). Local snapshots already
    // include recorded playback, so adding the session clock there would
    // double-count (upstream rule).
    val known = stats.knownListeningSeconds ?: 0L
    return if (isLocalStatsMode) known else known + elapsedSeconds.toLong()
}
