package com.lastwave.app.spatial

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * The Kotlin 8D renderer was retired in M2 (native Spatial8DNode does the
 * processing; see docs/BINAURAL_8D_ENGINE_RFC.md). These tests cover what
 * remains in Kotlin: the shared config stage and the azimuth publish the UI
 * animates from.
 */
class Spatial8dStageTest {

    @Test
    fun defaultConfigIsOff() {
        val stage = Spatial8dStage()
        assertThat(stage.config.value.enabled).isFalse()
        assertThat(stage.config.value.speedHz).isEqualTo(0.15f)
        assertThat(stage.config.value.intensity).isEqualTo(0.80f)
        assertThat(stage.config.value.roomMix).isEqualTo(0.35f)
        assertThat(stage.currentAzimuthDeg).isEqualTo(0f)
    }

    @Test
    fun setConfigAndUpdateRoundTrip() {
        val stage = Spatial8dStage()
        stage.setConfig(Spatial8dConfig(enabled = true, speedHz = 0.30f, intensity = 0.95f, roomMix = 0.50f))
        assertThat(stage.config.value.enabled).isTrue()
        assertThat(stage.config.value.speedHz).isEqualTo(0.30f)

        stage.update { it.copy(enabled = false) }
        assertThat(stage.config.value.enabled).isFalse()
        assertThat(stage.config.value.speedHz).isEqualTo(0.30f)
    }

    @Test
    fun effectiveModeResolvesLegacyAndStatic() {
        // Legacy shape: enabled with no recorded mode resolves to orbit.
        assertThat(Spatial8dConfig(enabled = true).effectiveMode).isEqualTo(1)
        assertThat(Spatial8dConfig(enabled = false).effectiveMode).isEqualTo(0)
        assertThat(Spatial8dConfig(enabled = false, mode = 2).effectiveMode).isEqualTo(0)
        assertThat(Spatial8dConfig(enabled = true, mode = 2, azimuthDeg = 90f).effectiveMode).isEqualTo(2)
        assertThat(Spatial8dConfig(enabled = true, mode = 1).effectiveMode).isEqualTo(1)
    }

    @Test
    fun publishAzimuthUpdatesUiState() {
        val stage = Spatial8dStage()
        stage.publishAzimuth(90f)
        assertThat(stage.currentAzimuthDeg).isEqualTo(90f)
        stage.publishAzimuth(-179.5f)
        assertThat(stage.currentAzimuthDeg).isEqualTo(-179.5f)
    }
}
