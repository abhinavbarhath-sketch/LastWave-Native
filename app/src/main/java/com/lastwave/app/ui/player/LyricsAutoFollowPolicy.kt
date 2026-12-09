package com.lastwave.app.ui.player

import android.os.SystemClock
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow

internal const val LYRICS_BROWSE_GRACE_PLAYING_MS = 600L
internal const val LYRICS_BROWSE_GRACE_PAUSED_MS = 5000L

internal fun lyricsBrowseGraceMs(isPlaying: Boolean): Long =
    if (isPlaying) LYRICS_BROWSE_GRACE_PLAYING_MS else LYRICS_BROWSE_GRACE_PAUSED_MS

internal fun remainingBrowseGraceMs(
    isPlaying: Boolean,
    scrollEndedAtMs: Long,
    nowMs: Long,
): Long {
    if (scrollEndedAtMs <= 0L) return 0L
    val elapsed = (nowMs - scrollEndedAtMs).coerceAtLeast(0L)
    return (lyricsBrowseGraceMs(isPlaying) - elapsed).coerceAtLeast(0L)
}

/**
 * Coordinates manual lyrics browsing, grace-period expiry, and tap-seek
 * recovery without putting `layoutInfo` into a cancelling `snapshotFlow`.
 */
internal class LyricsBrowseState {
    var browsing: Boolean = false
        private set
    var scrollEndedAtMs: Long = 0L
        private set
    var seekGeneration: Int = 0
        private set
    var handledSeekGeneration: Int = 0
        private set
    var handledScrollEndedAtMs: Long = 0L
        private set

    fun onScrollState(
        dragged: Boolean,
        scrolling: Boolean,
        programmaticScroll: Boolean,
        nowMs: Long,
    ) {
        if (dragged || (scrolling && !programmaticScroll)) {
            browsing = true
            scrollEndedAtMs = 0L
        } else if (!dragged && !scrolling && browsing) {
            browsing = false
            scrollEndedAtMs = nowMs.coerceAtLeast(1L)
        }
    }

    fun onUserSeek() {
        browsing = false
        scrollEndedAtMs = 0L
        seekGeneration++
    }

    fun reset() {
        browsing = false
        scrollEndedAtMs = 0L
        seekGeneration = 0
        handledSeekGeneration = 0
        handledScrollEndedAtMs = 0L
    }

    fun consumeRecoveryNeeded(
        scrollEndedAtMsSnapshot: Long,
        seekGenSnapshot: Int,
    ): Boolean {
        val seekPending = seekGenSnapshot != handledSeekGeneration
        val browsePending = scrollEndedAtMsSnapshot > 0L &&
            scrollEndedAtMsSnapshot != handledScrollEndedAtMs
        handledSeekGeneration = seekGenSnapshot
        if (scrollEndedAtMsSnapshot > 0L) {
            handledScrollEndedAtMs = scrollEndedAtMsSnapshot
        }
        return seekPending || browsePending
    }
}

internal class LyricsAutoFollowHandle {
    private val state = LyricsBrowseState()

    var browsing by mutableStateOf(false)
        private set
    var scrollEndedAtMs by mutableLongStateOf(0L)
        private set
    var seekGeneration by mutableIntStateOf(0)
        private set

    private var programmaticScrollDepth = 0

    private fun syncFromState() {
        browsing = state.browsing
        scrollEndedAtMs = state.scrollEndedAtMs
        seekGeneration = state.seekGeneration
    }

    fun onScrollState(dragged: Boolean, scrolling: Boolean, nowMs: Long) {
        state.onScrollState(
            dragged = dragged,
            scrolling = scrolling,
            programmaticScroll = programmaticScrollDepth > 0,
            nowMs = nowMs,
        )
        syncFromState()
    }

    fun onUserSeek() {
        state.onUserSeek()
        syncFromState()
    }

    fun reset() {
        state.reset()
        syncFromState()
    }

    fun consumeRecoveryNeeded(scrollEndedAtMsSnapshot: Long, seekGenSnapshot: Int): Boolean =
        state.consumeRecoveryNeeded(scrollEndedAtMsSnapshot, seekGenSnapshot)

    suspend fun <T> withProgrammaticScroll(block: suspend () -> T): T {
        programmaticScrollDepth++
        return try {
            block()
        } finally {
            programmaticScrollDepth = maxOf(0, programmaticScrollDepth - 1)
        }
    }
}

@Composable
internal fun rememberLyricsAutoFollowHandle(
    listState: LazyListState,
    stage: LyricsStage,
    isDragged: State<Boolean>,
): LyricsAutoFollowHandle {
    val handle = remember(listState) { LyricsAutoFollowHandle() }
    LaunchedEffect(handle, stage) {
        handle.reset()
    }
    LaunchedEffect(handle, listState) {
        snapshotFlow { isDragged.value to listState.isScrollInProgress }
            .collect { (dragged, scrolling) ->
                handle.onScrollState(
                    dragged = dragged,
                    scrolling = scrolling,
                    nowMs = SystemClock.uptimeMillis(),
                )
            }
    }
    return handle
}
