package com.lastwave.app.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerSpectrumPrefsTest {

    @Test
    fun defaultsAreOptInAndSafe() {
        val defaults = PlayerSpectrumSettings()
        assertFalse(defaults.enabled)
        assertEquals(PlayerSpectrumStyle.FLUID_RIBBON, defaults.style)
        assertEquals(PlayerSpectrumPlacement.BOTTOM, defaults.placement)
        assertTrue(defaults.peakHold)
        assertTrue(defaults.beatPulse)
        assertTrue(defaults.glowEnabled)
        assertTrue(defaults.intensity in PlayerSpectrumPrefs.MIN_INTENSITY..PlayerSpectrumPrefs.MAX_INTENSITY)
    }

    @Test
    fun styleAndPlacementRoundTripAndFallback() {
        for (style in PlayerSpectrumStyle.entries) {
            assertEquals(style, PlayerSpectrumStyle.fromStorage(style.id))
            assertEquals(style, PlayerSpectrumStyle.fromStorage(style.name))
        }
        assertEquals(PlayerSpectrumStyle.FLUID_RIBBON, PlayerSpectrumStyle.fromStorage("unknown"))
        assertEquals(PlayerSpectrumStyle.FLUID_RIBBON, PlayerSpectrumStyle.fromStorage(null))

        for (placement in PlayerSpectrumPlacement.entries) {
            assertEquals(placement, PlayerSpectrumPlacement.fromStorage(placement.id))
            assertEquals(placement, PlayerSpectrumPlacement.fromStorage(placement.name))
        }
        assertEquals(PlayerSpectrumPlacement.BOTTOM, PlayerSpectrumPlacement.fromStorage("bogus"))
        assertEquals(PlayerSpectrumPlacement.BOTTOM, PlayerSpectrumPlacement.fromStorage(null))
    }

    @Test
    fun intensityClampsBoundsAndNonFinite() {
        assertEquals(PlayerSpectrumPrefs.MIN_INTENSITY, PlayerSpectrumPrefs.clampIntensity(-1f), 0.0001f)
        assertEquals(PlayerSpectrumPrefs.MAX_INTENSITY, PlayerSpectrumPrefs.clampIntensity(5f), 0.0001f)
        assertEquals(0.62f, PlayerSpectrumPrefs.clampIntensity(0.62f), 0.0001f)
        assertEquals(0.82f, PlayerSpectrumPrefs.clampIntensity(Float.NaN), 0.0001f)
        assertEquals(0.82f, PlayerSpectrumPrefs.clampIntensity(Float.POSITIVE_INFINITY), 0.0001f)
    }
}
