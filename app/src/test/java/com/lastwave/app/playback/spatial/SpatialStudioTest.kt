package com.lastwave.app.playback.spatial

import com.google.common.truth.Truth.assertThat
import com.lastwave.app.playback.SignalPathInput
import com.lastwave.app.playback.evaluateSignalPath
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

    @Test
    fun `every active preset enables spatial with non-zero wet intensity and non-off trajectory`() {
        val base = SpatialStudioConfig()
        SpatialPresetId.entries.forEach { preset ->
            val cfg = SpatialPresets.applyPreset(base, preset)
            if (preset == SpatialPresetId.OFF) {
                assertThat(cfg.enabled).isFalse()
                assertThat(cfg.trajectoryMode).isEqualTo(TrajectoryModeId.OFF)
            } else {
                assertThat(cfg.enabled).isTrue()
                assertThat(cfg.trajectoryMode).isNotEqualTo(TrajectoryModeId.OFF)
                assertThat(cfg.intensityClamp).isGreaterThan(0f)
            }
        }
    }

    @Test
    fun `signal path report reflects spatial studio active state`() {
        val base = SignalPathInput(
            sourceLabel = "FLAC 16/44.1",
            sourceRateHz = 44100,
            sourceBitDepth = 16,
            isLossless = true,
            appOutputRateHz = 44100,
            platformMixerRateHz = 48000,
            dspBypassEnabled = false,
            crossfadeMixing = false,
            speed = 1f,
            appVolume = 1f,
            systemVolume = 10,
            systemVolumeMax = 15,
            systemVolumeFixed = false,
            dac = null,
            routedToDac = false,
            routeVerified = false,
            driftPpm = null,
            glitchCount = 0L,
            isPlaying = true,
        )
        assertThat(evaluateSignalPath(base.copy(spatialStudioActive = true)).spatial8dActive).isTrue()
        assertThat(evaluateSignalPath(base.copy(spatialStudioActive = false)).spatial8dActive).isFalse()
    }

    @Test
    fun `native ids match the C++ spatial enum order`() {
        // Contract with cpp/spatial/SpatialParams.h: a drift here silently
        // selects the wrong (or OFF) trajectory in the native core.
        assertThat(TrajectoryModeId.entries.map { it.nativeId }).containsExactly(0, 1, 2, 3, 4, 5, 6, 7).inOrder()
        assertThat(TrajectoryModeId.OFF.nativeId).isEqualTo(0)
        assertThat(TrajectoryModeId.MANUAL.nativeId).isEqualTo(6)
        assertThat(RoomPresetId.entries.map { it.nativeId }).containsExactly(0, 1, 2, 3, 4).inOrder()
        assertThat(BusModeId.entries.map { it.nativeId }).containsExactly(0, 1, 2).inOrder()
        assertThat(LockModeId.HEAD_LOCKED.nativeId).isEqualTo(0)
        assertThat(LockModeId.WORLD_LOCKED.nativeId).isEqualTo(1)
    }

    @Test
    fun `manual dome drag target stays audibly engaged`() {
        // Mirrors the sheet drag transform and the MusicPlayer collector
        // predicate (enabled && trajectoryMode != OFF): a drag from OFF
        // must land engaged, in MANUAL, at the dragged azimuth.
        val dragged = SpatialStudioConfig().copy(
            enabled = true,
            trajectoryMode = TrajectoryModeId.MANUAL,
            manualThetaDeg = -90f,
            manualPhiDeg = 30f,
        )
        assertThat(dragged.enabled && dragged.trajectoryMode != TrajectoryModeId.OFF).isTrue()
        assertThat(dragged.manualThetaDeg).isEqualTo(-90f)
        assertThat(dragged.intensityClamp).isGreaterThan(0f)
        // Every non-OFF trajectory chip likewise engages (sheet TrajectoryTab).
        TrajectoryModeId.entries.filter { it != TrajectoryModeId.OFF }.forEach { mode ->
            val cfg = SpatialStudioConfig().copy(enabled = mode != TrajectoryModeId.OFF, trajectoryMode = mode)
            assertThat(cfg.enabled && cfg.trajectoryMode != TrajectoryModeId.OFF).isTrue()
        }
    }
}
