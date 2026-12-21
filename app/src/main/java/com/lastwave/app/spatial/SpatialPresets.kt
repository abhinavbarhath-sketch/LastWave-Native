package com.lastwave.app.spatial

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Serializable mirror of [Spatial8dConfig] for named presets and JSON
 * share/import. All DSP, trajectory, room and bass-anchor parameters ride
 * along; `enabled` is deliberately excluded (a preset describes a sound,
 * not whether 8D is on).
 */
@Serializable
data class SpatialPresetParams(
    val speedHz: Float = 0.15f,
    val intensity: Float = 0.80f,
    val roomMix: Float = 0.20f,
    val trajectoryMode: Int = SpatialTrajectoryMode.CIRCLE.nativeMode,
    val elevationDeg: Float = 0f,
    val distanceM: Float = SpatialTrajectory.REFERENCE_DISTANCE_M,
    val vocalLock: Float = 0.30f,
    val bassAnchorEnabled: Boolean = true,
    val bassCutoffHz: Float = 120f,
    val roomPreset: Int = SpatialRoomPreset.STUDIO.nativePreset,
    val crossfeed: Float = 0f,
    val bpm: Float = 120f,
    val bpmSyncEnabled: Boolean = false,
    val beatsPerOrbit: Float = 4f,
    val arcDeg: Float = 90f,
    val manualAzimuthDeg: Float = 0f,
    val hrtfBackendEnabled: Boolean = false,
) {
    fun toConfig(enabled: Boolean): Spatial8dConfig = Spatial8dConfig(
        enabled = enabled,
        speedHz = speedHz,
        intensity = intensity,
        roomMix = roomMix,
        trajectoryMode = SpatialTrajectoryMode.fromNativeMode(trajectoryMode),
        elevationDeg = elevationDeg,
        distanceM = distanceM,
        vocalLock = vocalLock,
        bassAnchorEnabled = bassAnchorEnabled,
        bassCutoffHz = bassCutoffHz,
        roomPreset = SpatialRoomPreset.fromNativePreset(roomPreset),
        crossfeed = crossfeed,
        bpm = bpm,
        bpmSyncEnabled = bpmSyncEnabled,
        beatsPerOrbit = beatsPerOrbit,
        arcDeg = arcDeg,
        manualAzimuthDeg = manualAzimuthDeg,
        hrtfBackendEnabled = hrtfBackendEnabled,
    )

    companion object {
        fun fromConfig(config: Spatial8dConfig): SpatialPresetParams = SpatialPresetParams(
            speedHz = config.speedHz,
            intensity = config.intensity,
            roomMix = config.roomMix,
            trajectoryMode = config.trajectoryMode.nativeMode,
            elevationDeg = config.elevationDeg,
            distanceM = config.distanceM,
            vocalLock = config.vocalLock,
            bassAnchorEnabled = config.bassAnchorEnabled,
            bassCutoffHz = config.bassCutoffHz,
            roomPreset = config.roomPreset.nativePreset,
            crossfeed = config.crossfeed,
            bpm = config.bpm,
            bpmSyncEnabled = config.bpmSyncEnabled,
            beatsPerOrbit = config.beatsPerOrbit,
            arcDeg = config.arcDeg,
            manualAzimuthDeg = config.manualAzimuthDeg,
            hrtfBackendEnabled = config.hrtfBackendEnabled,
        )
    }
}

@Serializable
data class SpatialPreset(
    val name: String,
    val params: SpatialPresetParams,
)

/** Named-preset library + share payload (de)serialization. */
object SpatialPresets {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encodeLibrary(presets: List<SpatialPreset>): String =
        json.encodeToString(presets)

    fun decodeLibrary(text: String): List<SpatialPreset> =
        runCatching { json.decodeFromString<List<SpatialPreset>>(text) }.getOrDefault(emptyList())

    fun encodeShare(preset: SpatialPreset): String =
        json.encodeToString(preset)

    fun decodeShare(text: String): SpatialPreset? =
        runCatching { json.decodeFromString<SpatialPreset>(text) }.getOrNull()
}
