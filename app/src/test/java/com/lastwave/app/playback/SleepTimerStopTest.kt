package com.lastwave.app.playback

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SleepTimerStopTest {

    @Test
    fun `null deadline keeps playing with no countdown`() {
        val result = SleepTimer.evaluate(deadlineMs = null, elapsedRealtimeMs = 1_000L)
        assertThat(result.remainingMs).isNull()
        assertThat(result.shouldStop).isFalse()
    }

    @Test
    fun `active deadline reports exact remaining milliseconds`() {
        val deadline = SleepTimer.deadlineForMinutes(minutes = 15, elapsedRealtimeMs = 10_000L)
        assertThat(deadline).isEqualTo(910_000L)

        val tick = SleepTimer.evaluate(deadlineMs = deadline, elapsedRealtimeMs = 310_000L)
        assertThat(tick.remainingMs).isEqualTo(600_000L)
        assertThat(tick.shouldStop).isFalse()
    }

    @Test
    fun `zero or negative minutes disables deadline`() {
        assertThat(SleepTimer.deadlineForMinutes(minutes = 0, elapsedRealtimeMs = 5_000L)).isNull()
        assertThat(SleepTimer.deadlineForMinutes(minutes = -5, elapsedRealtimeMs = 5_000L)).isNull()
    }

    @Test
    fun `reaching or passing deadline stops playback and clears countdown`() {
        val exactExpiry = SleepTimer.evaluate(deadlineMs = 60_000L, elapsedRealtimeMs = 60_000L)
        assertThat(exactExpiry.remainingMs).isNull()
        assertThat(exactExpiry.shouldStop).isTrue()

        val pastExpiry = SleepTimer.evaluate(deadlineMs = 60_000L, elapsedRealtimeMs = 60_500L)
        assertThat(pastExpiry.remainingMs).isNull()
        assertThat(pastExpiry.shouldStop).isTrue()
    }
}
