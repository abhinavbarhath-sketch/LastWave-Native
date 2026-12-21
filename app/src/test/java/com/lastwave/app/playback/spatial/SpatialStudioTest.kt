package com.lastwave.app.playback.spatial

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.Json
import org.junit.Test

class SpatialStudioTest {

    @Test
    fun `presets configure expected trajectory and safety defaults`() {
        val base = SpatialStudioConfig()
        val off = SpatialPresets.applyPreset(base, SpatialPresetId.OFF)
        assertThat(off.enabled).isFalse()

        val dome = SpatialPresets.applyPreset(base, SpatialPresetId.DOME_12D)
        assertThat(dome.enabled).isTrue()
        assertThat(dome.trajectoryMode).isEqualTo(TrajectoryModeId.HELIX_12D)
        assertThat(dome.busMode).isEqualTo(BusModeId.HOA_HIGH_DETAIL)
        assertThat(dome.elevationRangeDeg).isEqualTo(65f)

        val zenith = SpatialPresets.applyPreset(base, SpatialPresetId.ZENITH_ANCHOR)
        assertThat(zenith.anchoredCoreEnabled).isTrue()
        assertThat(zenith.centerAnchorMix).isEqualTo(0.80f)
        assertThat(zenith.dopplerEnabled).isFalse()
    }

    @Test
    fun `telemetry snapshot decodes 15-float native array cleanly`() {
        val raw = floatArrayOf(
            -45.5f, 30.0f, 1.25f,
            12.0f, -5.0f, 2.0f, 0.3f,
            0.88f, 1.2f, 4.5f, 2.0f,
            1.0f, 0.0f, 128.0f, 96000.0f,
        )
        val snap = SpatialTelemetrySnapshot.fromFloatArray(raw)
        assertThat(snap.thetaDeg).isEqualTo(-45.5f)
        assertThat(snap.phiDeg).isEqualTo(30.0f)
        assertThat(snap.bypassedBitPerfect).isTrue()
        assertThat(snap.pinnaFallbackActive).isFalse()
        assertThat(snap.sofaGridCount).isEqualTo(128)
        assertThat(snap.sampleRateHz).isEqualTo(96_000)
    }

    @Test
    fun `spatial bundle round-trips per-track overrides via kotlinx serialization`() {
        val bundle = SpatialStudioBundle(
            config = SpatialPresets.applyPreset(SpatialStudioConfig(), SpatialPresetId.CONCERT_HALL),
            trackOverrides = mapOf(
                "track_1" to TrackSpatialOverride(
                    trackKey = "track_1",
                    presetId = SpatialPresetId.HORIZON_8D,
                    intensityClamp = 0.75f,
                    roomPreset = RoomPresetId.STUDIO,
                    dopplerEnabled = false,
                    anchoredCoreEnabled = true,
                ),
            ),
        )
        val json = Json { encodeDefaults = true }
        val decoded = json.decodeFromString(SpatialStudioBundle.serializer(), json.encodeToString(SpatialStudioBundle.serializer(), bundle))
        assertThat(decoded.config.presetId).isEqualTo(SpatialPresetId.CONCERT_HALL)
        assertThat(decoded.trackOverrides["track_1"]?.presetId).isEqualTo(SpatialPresetId.HORIZON_8D)
    }
}
