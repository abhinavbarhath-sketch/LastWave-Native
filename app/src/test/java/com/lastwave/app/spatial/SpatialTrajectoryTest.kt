package com.lastwave.app.spatial

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import kotlin.math.PI

class SpatialTrajectoryTest {

    @Test
    fun circleWrapsThrough360() {
        val quarter = SpatialTrajectory.positionAt(SpatialTrajectoryMode.CIRCLE, PI / 2, 10f, 90f, 0f)
        assertThat(quarter.azimuthDeg).isWithin(0.01f).of(90f)
        assertThat(quarter.elevationDeg).isEqualTo(10f)
        val threeQuarter = SpatialTrajectory.positionAt(SpatialTrajectoryMode.CIRCLE, 3 * PI / 2, 10f, 90f, 0f)
        assertThat(threeQuarter.azimuthDeg).isWithin(0.01f).of(-90f)
    }

    @Test
    fun figureEightWeavesFrontAndRear() {
        val atFront = SpatialTrajectory.positionAt(SpatialTrajectoryMode.FIGURE_8, PI / 2, 0f, 90f, 0f)
        assertThat(atFront.azimuthDeg).isWithin(0.1f).of(150f)
        val atRear = SpatialTrajectory.positionAt(SpatialTrajectoryMode.FIGURE_8, 3 * PI / 2, 0f, 90f, 0f)
        assertThat(atRear.azimuthDeg).isWithin(0.1f).of(-150f)
        val mid = SpatialTrajectory.positionAt(SpatialTrajectoryMode.FIGURE_8, PI / 4, 0f, 90f, 0f)
        assertThat(mid.elevationDeg).isWithin(0.1f).of(35f)
    }

    @Test
    fun pendulumClampsToArc() {
        val peak = SpatialTrajectory.positionAt(SpatialTrajectoryMode.PENDULUM, PI / 2, 20f, 90f, 0f)
        assertThat(peak.azimuthDeg).isWithin(0.1f).of(90f)
        assertThat(peak.elevationDeg).isEqualTo(20f)
        val trough = SpatialTrajectory.positionAt(SpatialTrajectoryMode.PENDULUM, 3 * PI / 2, 20f, 90f, 0f)
        assertThat(trough.azimuthDeg).isWithin(0.1f).of(-90f)
    }

    @Test
    fun manualUsesGivenAzimuthAndClampedElevation() {
        val pos = SpatialTrajectory.positionAt(SpatialTrajectoryMode.MANUAL, 1.0, 120f, 90f, 270f)
        assertThat(pos.azimuthDeg).isWithin(0.01f).of(-90f)
        assertThat(pos.elevationDeg).isEqualTo(90f)
    }

    @Test
    fun bpmSyncDerivesOrbitSpeed() {
        // 120 BPM, one orbit per 4 beats = 0.5 Hz.
        assertThat(SpatialTrajectory.effectiveSpeedHz(0.15f, bpmSync = true, bpm = 120f, beatsPerOrbit = 4f))
            .isWithin(0.001f).of(0.5f)
        // Free-running passes through (clamped).
        assertThat(SpatialTrajectory.effectiveSpeedHz(0.2f, bpmSync = false, bpm = 120f, beatsPerOrbit = 4f))
            .isWithin(0.001f).of(0.2f)
        assertThat(SpatialTrajectory.effectiveSpeedHz(2f, bpmSync = false, bpm = 120f, beatsPerOrbit = 4f))
            .isWithin(0.001f).of(1.0f)
    }

    @Test
    fun distanceGainAndAirCutoffAreMonotonic() {
        assertThat(SpatialTrajectory.distanceGain(0.5f)).isWithin(0.01f).of(1.5f)
        assertThat(SpatialTrajectory.distanceGain(1.5f)).isWithin(0.01f).of(1.0f)
        assertThat(SpatialTrajectory.distanceGain(10f)).isWithin(0.01f).of(0.15f)
        assertThat(SpatialTrajectory.airCutoffHz(0.5f)).isWithin(1.0).of(12000.0)
        assertThat(SpatialTrajectory.airCutoffHz(10f)).isWithin(1.0).of(4000.0)
        assertThat(SpatialTrajectory.airCutoffHz(5f)).isLessThan(12000.0)
        assertThat(SpatialTrajectory.airCutoffHz(5f)).isGreaterThan(4000.0)
    }

    @Test
    fun presetsRoundTripThroughJson() {
        val config = Spatial8dConfig(
            enabled = true,
            speedHz = 0.22f,
            intensity = 0.7f,
            roomMix = 0.25f,
            trajectoryMode = SpatialTrajectoryMode.FIGURE_8,
            elevationDeg = 25f,
            distanceM = 3.5f,
            vocalLock = 0.4f,
            bassAnchorEnabled = false,
            bassCutoffHz = 150f,
            roomPreset = SpatialRoomPreset.HALL,
            crossfeed = 0.3f,
            bpm = 128f,
            bpmSyncEnabled = true,
            beatsPerOrbit = 2f,
            arcDeg = 120f,
            manualAzimuthDeg = -45f,
            hrtfBackendEnabled = true,
        )
        val preset = com.lastwave.app.spatial.SpatialPreset(
            "Test",
            com.lastwave.app.spatial.SpatialPresetParams.fromConfig(config),
        )
        val decoded = SpatialPresets.decodeShare(SpatialPresets.encodeShare(preset))
        assertThat(decoded).isNotNull()
        assertThat(decoded!!.name).isEqualTo("Test")
        val restored = decoded.params.toConfig(enabled = true)
        assertThat(restored).isEqualTo(config)

        val library = SpatialPresets.decodeLibrary(SpatialPresets.encodeLibrary(listOf(preset)))
        assertThat(library).containsExactly(preset)
        assertThat(SpatialPresets.decodeLibrary("not json")).isEmpty()
        assertThat(SpatialPresets.decodeShare("{}")).isNull()
    }
}
