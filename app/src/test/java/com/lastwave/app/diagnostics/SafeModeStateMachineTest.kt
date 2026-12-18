package com.lastwave.app.diagnostics

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SafeModeStateMachineTest {

    @Test
    fun `three cold-start crashes within window trigger safe mode`() {
        val machine = SafeModeStateMachine(crashThreshold = 3, crashWindowMs = 60_000L)
        var state = machine.onColdStart(SafeModeStateMachine.State(), nowMillis = 1_000L, hadUncleanExit = false)
        assertThat(state.safeModeActive).isFalse()

        state = machine.onColdStart(state, nowMillis = 10_000L, hadUncleanExit = true)
        assertThat(state.consecutiveCrashCount).isEqualTo(1)
        assertThat(state.safeModeActive).isFalse()

        state = machine.onColdStart(state, nowMillis = 20_000L, hadUncleanExit = true)
        assertThat(state.consecutiveCrashCount).isEqualTo(2)
        assertThat(state.safeModeActive).isFalse()

        state = machine.onColdStart(state, nowMillis = 30_000L, hadUncleanExit = true)
        assertThat(state.consecutiveCrashCount).isEqualTo(3)
        assertThat(state.safeModeActive).isTrue()
    }

    @Test
    fun `startup stable resets crash counter`() {
        val machine = SafeModeStateMachine()
        var state = machine.onColdStart(SafeModeStateMachine.State(), nowMillis = 1_000L, hadUncleanExit = false)
        state = machine.onColdStart(state, nowMillis = 5_000L, hadUncleanExit = true)
        state = machine.onStartupStable(state)
        assertThat(state.consecutiveCrashCount).isEqualTo(0)
        assertThat(state.safeModeActive).isFalse()
    }
}
