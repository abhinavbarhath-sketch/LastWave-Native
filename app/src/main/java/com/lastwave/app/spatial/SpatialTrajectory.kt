package com.lastwave.app.spatial

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin

/** Trajectory modes; [nativeMode] matches `Spatial8DParams.mode` in C++. */
enum class SpatialTrajectoryMode(val nativeMode: Int, val label: String) {
    CIRCLE(1, "Circle"),
    FIGURE_8(3, "Figure-8"),
    PENDULUM(4, "Pendulum"),
    MANUAL(2, "Manual");

    companion object {
        fun fromNativeMode(mode: Int): SpatialTrajectoryMode =
            entries.firstOrNull { it.nativeMode == mode } ?: CIRCLE
    }
}

/** Room character presets; [nativePreset] matches `Spatial8DParams.roomPreset`. */
enum class SpatialRoomPreset(val nativePreset: Int, val label: String) {
    STUDIO(0, "Studio"),
    HALL(1, "Hall"),
    OPEN_AIR(2, "Open Air");

    companion object {
        fun fromNativePreset(preset: Int): SpatialRoomPreset =
            entries.firstOrNull { it.nativePreset == preset } ?: STUDIO
    }
}

/**
 * Pure trajectory/coordinate math shared by the Kotlin fallback processor
 * and the UI sphere. Mirrors `Spatial8DNode::trajectoryAt`/`coeffsFor` in
 * C++ so fallback and native renders agree; keep formulas in sync.
 */
object SpatialTrajectory {
    data class Position(val azimuthDeg: Float, val elevationDeg: Float)

    const val MIN_ELEVATION_DEG = -45f
    const val MAX_ELEVATION_DEG = 90f
    const val MIN_DISTANCE_M = 0.5f
    const val MAX_DISTANCE_M = 10f
    const val REFERENCE_DISTANCE_M = 1.5f

    fun clampElevationDeg(deg: Float): Float =
        if (deg.isFinite()) deg.coerceIn(MIN_ELEVATION_DEG, MAX_ELEVATION_DEG) else 0f

    fun clampDistanceM(m: Float): Float =
        if (m.isFinite()) m.coerceIn(MIN_DISTANCE_M, MAX_DISTANCE_M) else REFERENCE_DISTANCE_M

    /** Normalize degrees to [-180, 180). */
    fun normalizeAzimuthDeg(deg: Double): Double {
        var a = deg % 360.0
        if (a > 180.0) a -= 360.0
        if (a < -180.0) a += 360.0
        return a
    }

    fun positionAt(
        mode: SpatialTrajectoryMode,
        phaseRad: Double,
        baseElevationDeg: Float,
        arcDeg: Float,
        manualAzimuthDeg: Float,
    ): Position {
        val elBase = clampElevationDeg(baseElevationDeg)
        return when (mode) {
            SpatialTrajectoryMode.CIRCLE -> Position(
                azimuthDeg = normalizeAzimuthDeg(phaseRad * 180.0 / PI).toFloat(),
                elevationDeg = elBase,
            )
            SpatialTrajectoryMode.FIGURE_8 -> Position(
                azimuthDeg = (150.0 * sin(phaseRad)).toFloat(),
                elevationDeg = clampElevationDeg(
                    elBase + (35.0 * sin(2.0 * phaseRad)).toFloat(),
                ),
            )
            SpatialTrajectoryMode.PENDULUM -> Position(
                azimuthDeg = (arcDeg.coerceIn(10f, 180f) * sin(phaseRad)).toFloat(),
                elevationDeg = elBase,
            )
            SpatialTrajectoryMode.MANUAL -> Position(
                azimuthDeg = normalizeAzimuthDeg(manualAzimuthDeg.toDouble()).toFloat(),
                elevationDeg = elBase,
            )
        }
    }

    /** Effective orbit speed: free-running, or one orbit per [beatsPerOrbit] beats. */
    fun effectiveSpeedHz(speedHz: Float, bpmSync: Boolean, bpm: Float, beatsPerOrbit: Float): Float {
        if (bpmSync && bpm.isFinite() && bpm > 0f) {
            val beats = if (beatsPerOrbit.isFinite()) beatsPerOrbit.coerceAtLeast(0.25f) else 4f
            return ((bpm / 60f) / beats).coerceIn(0.05f, 1.0f)
        }
        return if (speedHz.isFinite()) speedHz.coerceIn(0.02f, 1.0f) else 0.15f
    }

    /** Inverse-distance gain about the 1.5 m reference (matches native clamp). */
    fun distanceGain(distanceM: Float): Float =
        (REFERENCE_DISTANCE_M / clampDistanceM(distanceM)).coerceIn(0.15f, 1.5f)

    /** Air-absorption cutoff: 12 kHz near (0.5 m) to 4 kHz far (10 m), log-interpolated. */
    fun airCutoffHz(distanceM: Float): Double {
        val t = ((clampDistanceM(distanceM) - MIN_DISTANCE_M) / (MAX_DISTANCE_M - MIN_DISTANCE_M)).toDouble()
        return exp(ln(12000.0) + t * (ln(4000.0) - ln(12000.0)))
    }

    /** Horizontal projection factor for elevation (ITD/ILD shrink overhead). */
    fun elevationCos(elevationDeg: Float): Double =
        kotlin.math.cos(Math.toRadians(clampElevationDeg(elevationDeg).toDouble())).coerceAtLeast(0.0)

    /** Spherical (azimuth/elevation/distance) to Cartesian unit direction x=front,y=left,z=up scaled by r. */
    fun toCartesian(position: Position, distanceM: Float): Triple<Double, Double, Double> {
        val az = Math.toRadians(position.azimuthDeg.toDouble())
        val el = Math.toRadians(clampElevationDeg(position.elevationDeg).toDouble())
        val r = clampDistanceM(distanceM).toDouble()
        val horizontal = r * kotlin.math.cos(el)
        return Triple(horizontal * kotlin.math.cos(az), horizontal * sin(az), r * sin(el))
    }
}
