package com.lastwave.app.playback

import androidx.compose.runtime.Immutable

enum class SpatialTrajectoryPreset(
    val modeId: Int,
    val title: String,
    val subtitle: String,
) {
    OFF(0, "Off", "Bypass orbit motion"),
    CIRCULAR(1, "Circular 8D", "Smooth 360° horizon orbit"),
    FIGURE_8(2, "Figure-8", "Cross-stage figure-8 sweep"),
    CONCERT_STAGE(4, "Concert Stage", "Gentle front-stage sway"),
    ELEVATION_DOME(5, "3D Dome", "Orbit with vertical elevation arc");

    companion object {
        fun fromModeId(id: Int): SpatialTrajectoryPreset =
            entries.firstOrNull { it.modeId == id } ?: CIRCULAR
    }
}

@Immutable
data class SpatialAudioConfig(
    val enabled: Boolean = false,
    val trajectoryMode: Int = SpatialTrajectoryPreset.CIRCULAR.modeId,
    val speedHz: Float = 0.12f,
    val elevationRangeDeg: Float = 35f,
    val roomPreset: Int = 2, // STUDIO
    val headTrackingEnabled: Boolean = false,
    val bassMonoHz: Int = 120,
    val autoPhaseGuard: Boolean = true,
    val bypassOnSystemSpatial: Boolean = true,
    val customSofaName: String? = null,
)

@Immutable
data class SpatialTelemetrySnapshot(
    val thetaDeg: Float = 0f,
    val phiDeg: Float = 0f,
    val radius: Float = 1f,
    val headYawDeg: Float = 0f,
    val headPitchDeg: Float = 0f,
    val headRollDeg: Float = 0f,
    val correlation: Float = 1f,
    val sofaGridCount: Int = 0,
    val pinnaFallbackActive: Boolean = true,
)

/**
 * Pure safety policy preventing double-spatialization and Bit-Perfect contamination.
 */
object SpatialSafetyPolicy {
    fun shouldEngageSpatial(
        config: SpatialAudioConfig,
        bitPerfectActive: Boolean,
        systemSpatialActive: Boolean,
    ): Boolean {
        if (!config.enabled) return false
        if (bitPerfectActive) return false
        if (config.bypassOnSystemSpatial && systemSpatialActive) return false
        return true
    }

    fun clampBassMonoHz(hz: Int): Int = when {
        hz <= 0 -> 0
        hz < 100 -> 80
        hz < 135 -> 120
        else -> 150
    }
}
