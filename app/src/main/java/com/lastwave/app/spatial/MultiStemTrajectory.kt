package com.lastwave.app.spatial

import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.sin

/**
 * Four independent orbiting nodes (Vocals, Drums, Bass, Melody/Instruments),
 * each with its own trajectory mode, speed, radius, and elevation.
 *
 * When multi-stem input is available these render as color-coded dots on
 * distinct rings in the 3D orbit radar. The spherical math mirrors
 * [SpatialTrajectory] so the UI stays in sync with the DSP render.
 */
object MultiStemTrajectory {

    /** One node of the multi-stem orbit. */
    data class Stem(
        val mode: SpatialTrajectoryMode = SpatialTrajectoryMode.CIRCLE,
        val speedHz: Float = 0.15f,
        val elevationDeg: Float = 0f,
        val distanceM: Float = SpatialTrajectory.REFERENCE_DISTANCE_M,
        /** Mid orbit factor 0..1 (0 = vocals locked front, 1 = full orbit). */
        val vocalLock: Float = 0.30f,
        /** Pendulum half-arc in degrees (10..180). */
        val arcDeg: Float = 90f,
        /** Manual azimuth override in degrees (ignored unless mode == MANUAL). */
        val manualAzimuthDeg: Float = 0f,
    )

    /** Color per stem, matching the DESIGN.md palette (Amber = 0xFFFFBF00). */
    val stemColors: Map<String, Color> = mapOf(
        "Vocals" to Color.Cyan,
        "Drums" to Color(0xFFFFBF00),
        "Bass" to Color(0xFF9575CD),
        "Melody" to Color.Green,
    )

    /** Azimuth offset per stem name, in degrees from the mix source. */
    val stemOffsetsDeg: Map<String, Float> = mapOf(
        "Vocals" to 0f,
        "Drums" to 90f,
        "Bass" to 180f,
        "Melody" to 270f,
    )

    /** Compute the [SpatialTrajectory.Position] for one stem at [phaseRad]. */
    fun positionAt(stem: Stem, phaseRad: Double): SpatialTrajectory.Position {
        val elBase = SpatialTrajectory.clampElevationDeg(stem.elevationDeg)
        return when (stem.mode) {
            SpatialTrajectoryMode.CIRCLE -> SpatialTrajectory.Position(
                azimuthDeg = (normalizeAzimuthDeg(phaseRad * 180.0 / PI) + stem.manualAzimuthDeg).toFloat(),
                elevationDeg = elBase,
            )
            SpatialTrajectoryMode.FIGURE_8 -> SpatialTrajectory.Position(
                azimuthDeg = (150.0 * sin(phaseRad)).toFloat(),
                elevationDeg = SpatialTrajectory.clampElevationDeg(
                    elBase + (35.0 * sin(2.0 * phaseRad)).toFloat(),
                ),
            )
            SpatialTrajectoryMode.PENDULUM -> SpatialTrajectory.Position(
                azimuthDeg = (stem.arcDeg.coerceIn(10f, 180f) * sin(phaseRad)).toFloat(),
                elevationDeg = elBase,
            )
            SpatialTrajectoryMode.MANUAL -> SpatialTrajectory.Position(
                azimuthDeg = normalizeAzimuthDeg(stem.manualAzimuthDeg.toDouble()).toFloat(),
                elevationDeg = elBase,
            )
        }
    }

    /** Advance [phaseRad] by [frameCount] frames at [sampleRate]. */
    fun advancePhase(
        stem: Stem,
        phaseRad: Double,
        sampleRate: Int,
        frameCount: Int,
        bpmSync: Boolean = false,
        bpm: Float = 120f,
        beatsPerOrbit: Float = 4f,
    ): Double {
        val effSpeed = SpatialTrajectory.effectiveSpeedHz(
            stem.speedHz, bpmSync, bpm, beatsPerOrbit,
        ).toDouble()
        return phaseRad + 2.0 * PI * effSpeed * frameCount / sampleRate
    }

    /**
     * Cartesian direction (unit sphere scaled by distance) for [stem] after
     * subtracting the live head orientation, for UI rendering.
     */
    fun project(
        stem: Stem,
        azimuthDeg: Double,
        elevationDeg: Double,
        distanceM: Double,
        headYawRad: Double,
        headPitchRad: Double,
    ): Triple<Double, Double, Double> {
        val azDeg = azimuthDeg - headYawRad * 180.0 / PI
        val elDeg = elevationDeg - headPitchRad * 180.0 / PI
        val pos = SpatialTrajectory.Position(
            azimuthDeg = normalizeAzimuthDeg(azDeg).toFloat(),
            elevationDeg = SpatialTrajectory.clampElevationDeg(elDeg.toFloat()),
        )
        return SpatialTrajectory.toCartesian(pos, distanceM.toFloat())
    }

    /** Normalize degrees to [-180, 180). */
    fun normalizeAzimuthDeg(deg: Double): Double {
        var a = deg % 360.0
        if (a > 180.0) a -= 360.0
        if (a < -180.0) a += 360.0
        return a
    }
}
