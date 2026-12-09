package com.lastwave.app.ui.player

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LyricsAutoFollowPolicyTest {

    @Test
    fun gracePeriodAdaptsToPlaybackStateAndCountsDownCleanly() {
        assertThat(lyricsBrowseGraceMs(isPlaying = true)).isEqualTo(600L)
        assertThat(lyricsBrowseGraceMs(isPlaying = false)).isEqualTo(5000L)
        assertThat(remainingBrowseGraceMs(isPlaying = true, scrollEndedAtMs = 0L, nowMs = 1000L)).isEqualTo(0L)
        assertThat(remainingBrowseGraceMs(isPlaying = true, scrollEndedAtMs = 1000L, nowMs = 1250L)).isEqualTo(350L)
        assertThat(remainingBrowseGraceMs(isPlaying = true, scrollEndedAtMs = 1000L, nowMs = 1600L)).isEqualTo(0L)
        assertThat(remainingBrowseGraceMs(isPlaying = false, scrollEndedAtMs = 1000L, nowMs = 3000L)).isEqualTo(3000L)
    }

    @Test
    fun manualDragAndFlingRecoverOnceAfterFinish() {
        val state = LyricsBrowseState()

        state.onScrollState(dragged = true, scrolling = true, programmaticScroll = false, nowMs = 100L)
        assertThat(state.browsing).isTrue()
        assertThat(state.scrollEndedAtMs).isEqualTo(0L)

        // Finger released, inertial fling still running.
        state.onScrollState(dragged = false, scrolling = true, programmaticScroll = false, nowMs = 250L)
        assertThat(state.browsing).isTrue()
        assertThat(state.scrollEndedAtMs).isEqualTo(0L)

        // Fling settled.
        state.onScrollState(dragged = false, scrolling = false, programmaticScroll = false, nowMs = 400L)
        assertThat(state.browsing).isFalse()
        assertThat(state.scrollEndedAtMs).isEqualTo(400L)
        assertThat(state.consumeRecoveryNeeded(state.scrollEndedAtMs, state.seekGeneration)).isTrue()
        assertThat(state.consumeRecoveryNeeded(state.scrollEndedAtMs, state.seekGeneration)).isFalse()
    }

    @Test
    fun programmaticScrollDoesNotTriggerBrowseLock() {
        val state = LyricsBrowseState()

        state.onScrollState(dragged = false, scrolling = true, programmaticScroll = true, nowMs = 500L)
        assertThat(state.browsing).isFalse()
        assertThat(state.scrollEndedAtMs).isEqualTo(0L)

        state.onScrollState(dragged = false, scrolling = false, programmaticScroll = false, nowMs = 600L)
        assertThat(state.browsing).isFalse()
        assertThat(state.scrollEndedAtMs).isEqualTo(0L)
        assertThat(state.consumeRecoveryNeeded(state.scrollEndedAtMs, state.seekGeneration)).isFalse()
    }

    @Test
    fun userTapSeekCancelsBrowseGraceAndTriggersImmediateRecovery() {
        val state = LyricsBrowseState()

        state.onScrollState(dragged = true, scrolling = true, programmaticScroll = false, nowMs = 100L)
        state.onUserSeek()

        assertThat(state.browsing).isFalse()
        assertThat(state.scrollEndedAtMs).isEqualTo(0L)
        assertThat(state.seekGeneration).isEqualTo(1)
        assertThat(state.consumeRecoveryNeeded(state.scrollEndedAtMs, state.seekGeneration)).isTrue()
        assertThat(state.consumeRecoveryNeeded(state.scrollEndedAtMs, state.seekGeneration)).isFalse()
    }

    @Test
    fun resetClearsPendingBrowseAndSeekRecovery() {
        val state = LyricsBrowseState()
        state.onScrollState(dragged = true, scrolling = true, programmaticScroll = false, nowMs = 100L)
        state.onScrollState(dragged = false, scrolling = false, programmaticScroll = false, nowMs = 200L)
        state.onUserSeek()

        state.reset()

        assertThat(state.browsing).isFalse()
        assertThat(state.scrollEndedAtMs).isEqualTo(0L)
        assertThat(state.seekGeneration).isEqualTo(0)
        assertThat(state.consumeRecoveryNeeded(state.scrollEndedAtMs, state.seekGeneration)).isFalse()
    }
}
