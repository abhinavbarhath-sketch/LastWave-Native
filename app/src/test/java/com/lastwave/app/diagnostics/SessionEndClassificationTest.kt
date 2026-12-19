package com.lastwave.app.diagnostics

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SessionEndClassificationTest {

    @Test
    fun `idle in background is routine`() {
        assertThat(
            isRoutineIdleBackgroundEnd(
                "running pid=4242 at=1796215838044 playing=false trackLoaded=false uiVisible=false"
            )
        ).isTrue()
        assertThat(
            isRoutineIdleBackgroundEnd(
                "running pid=4242 at=1796215838044 playing=false trackLoaded=true uiVisible=false"
            )
        ).isTrue()
    }

    @Test
    fun `playing or on screen when killed is not routine`() {
        assertThat(
            isRoutineIdleBackgroundEnd(
                "running pid=4242 at=1796215838044 playing=true trackLoaded=true uiVisible=false"
            )
        ).isFalse()
        assertThat(
            isRoutineIdleBackgroundEnd(
                "running pid=4242 at=1796215838044 playing=false trackLoaded=false uiVisible=true"
            )
        ).isFalse()
    }

    @Test
    fun `markers without activity flags are not routine`() {
        assertThat(isRoutineIdleBackgroundEnd("running pid=4242 at=1796215838044")).isFalse()
        assertThat(isRoutineIdleBackgroundEnd("")).isFalse()
    }
}
