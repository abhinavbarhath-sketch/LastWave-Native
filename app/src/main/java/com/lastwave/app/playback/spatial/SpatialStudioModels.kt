package com.lastwave.app.playback.spatial

import android.content.Context
import android.net.Uri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.lastwave.app.playback.NativeAudioEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

enum class SpatialPresetId(val label: String) {
    OFF("Off"),
    NEARFIELD("Nearfield"),
    STUDIO_ROOM("Studio Room"),
    CONCERT_HALL("Concert Hall"),
    PENDULUM("Pendulum"),
    HORIZON_8D("Horizon 8D"),
    DOME_12D("Dome 12D"),
    ZENITH_ANCHOR("Zenith Anchor"),
}

enum class TrajectoryModeId(val nativeId: Int, val label: String) {
    OFF(0, "Off"),
    HORIZON(1, "Horizon"),
    FIGURE8(2, "Figure-8"),
    SPIRAL(3, "Spiral"),
    PENDULUM(4, "Pendulum"),
    HELIX_12D(5, "Helix 12D"),
    MANUAL(6, "Manual"),
    NEARFIELD(7, "Nearfield"),
}

enum class RoomPresetId(val nativeId: Int, val label: String) {
    NONE(0, "None"),
    NEARFIELD(1, "Nearfield"),
    STUDIO(2, "Studio"),
    CONCERT_HALL(3, "Concert Hall"),
    OPEN_DOME(4, "Open Dome"),
}

enum class BusModeId(val nativeId: Int, val label: String, val cpuHint: String) {
    DIRECT_BINAURAL(0, "Direct Binaural", "Low CPU"),
    FOA_BFORMAT(1, "FOA B-Format", "Balanced"),
    HOA_HIGH_DETAIL(2, "HOA High-Detail", "Higher CPU"),
}

enum class LockModeId(val nativeId: Int, val label: String) {
    HEAD_LOCKED(0, "Head-Locked"),
    WORLD_LOCKED(1, "World-Locked"),
}

enum class DriftModeId(val nativeId: Int, val label: String) {
    OFF(0, "Off"),
    GENTLE(1, "Gentle"),
    AUTO(2, "Auto"),
}

@Serializable
data class SpatialStudioConfig(
    val presetId: SpatialPresetId = SpatialPresetId.OFF,
    val enabled: Boolean = false,
    val trajectoryMode: TrajectoryModeId = TrajectoryModeId.OFF,
    val speedHz: Float = 0.12f,
    val elevationRangeDeg: Float = 45f,
    val manualThetaDeg: Float = 0f,
    val manualPhiDeg: Float = 15f,
    val virtualRadius: Float = 1.0f,
    val intensityClamp: Float = 0.85f,
    val anchoredCoreEnabled: Boolean = true,
    val centerAnchorMix: Float = 0.55f,
    val transientPinStrength: Float = 0.25f,
    val roomPreset: RoomPresetId = RoomPresetId.STUDIO,
    val earlyMix: Float = 0.25f,
    val lateDecay: Float = 0.35f,
    val airAbsorptionAmount: Float = 0.40f,
    val dopplerEnabled: Boolean = false,
    val headTrackingEnabled: Boolean = false,
    val lockMode: LockModeId = LockModeId.WORLD_LOCKED,
    val driftMode: DriftModeId = DriftModeId.GENTLE,
    val deadbandDeg: Float = 0.4f,
    val smoothingDamping: Float = 0.85f,
    val busMode: BusModeId = BusModeId.DIRECT_BINAURAL,
    val msWidth: Float = 1.0f,
    val haasDecorrelationMs: Float = 0.0f,
    val bassMonoHz: Int = 120,
    val autoPhaseGuard: Boolean = true,
    val activeSofaName: String = "Built-in Binaural",
    val reducedMotionUi: Boolean = false,
)

@Serializable
data class TrackSpatialOverride(
    val trackKey: String,
    val presetId: SpatialPresetId,
    val intensityClamp: Float,
    val roomPreset: RoomPresetId,
    val dopplerEnabled: Boolean,
    val anchoredCoreEnabled: Boolean,
)

@Serializable
data class SpatialStudioBundle(
    val config: SpatialStudioConfig = SpatialStudioConfig(),
    val trackOverrides: Map<String, TrackSpatialOverride> = emptyMap(),
)

data class SpatialTelemetrySnapshot(
    val thetaDeg: Float = 0f,
    val phiDeg: Float = 0f,
    val radius: Float = 1f,
    val headYawDeg: Float = 0f,
    val headPitchDeg: Float = 0f,
    val headRollDeg: Float = 0f,
    val driftBiasDeg: Float = 0f,
    val correlation: Float = 1f,
    val limiterGrDb: Float = 0f,
    val cpuLoadPercent: Float = 0f,
    val xrunCount: Long = 0L,
    val bypassedBitPerfect: Boolean = false,
    val pinnaFallbackActive: Boolean = true,
    val sofaGridCount: Int = 0,
    val sampleRateHz: Int = 48_000,
) {
    companion object {
        fun fromFloatArray(buf: FloatArray): SpatialTelemetrySnapshot {
            if (buf.size < 15) return SpatialTelemetrySnapshot()
            return SpatialTelemetrySnapshot(
                thetaDeg = buf[0],
                phiDeg = buf[1],
                radius = buf[2],
                headYawDeg = buf[3],
                headPitchDeg = buf[4],
                headRollDeg = buf[5],
                driftBiasDeg = buf[6],
                correlation = buf[7],
                limiterGrDb = buf[8],
                cpuLoadPercent = buf[9],
                xrunCount = buf[10].toLong(),
                bypassedBitPerfect = buf[11] > 0.5f,
                pinnaFallbackActive = buf[12] > 0.5f,
                sofaGridCount = buf[13].toInt(),
                sampleRateHz = buf[14].toInt().coerceAtLeast(8_000),
            )
        }
    }
}

object SpatialPresets {
    fun applyPreset(base: SpatialStudioConfig, preset: SpatialPresetId): SpatialStudioConfig = when (preset) {
        SpatialPresetId.OFF -> base.copy(
            presetId = preset,
            enabled = false,
            trajectoryMode = TrajectoryModeId.OFF,
        )
        SpatialPresetId.NEARFIELD -> base.copy(
            presetId = preset,
            enabled = true,
            trajectoryMode = TrajectoryModeId.NEARFIELD,
            virtualRadius = 0.85f,
            intensityClamp = 0.65f,
            roomPreset = RoomPresetId.NEARFIELD,
            earlyMix = 0.14f,
            lateDecay = 0.15f,
            msWidth = 1.15f,
            haasDecorrelationMs = 1.2f,
            anchoredCoreEnabled = true,
            centerAnchorMix = 0.65f,
            dopplerEnabled = false,
        )
        SpatialPresetId.STUDIO_ROOM -> base.copy(
            presetId = preset,
            enabled = true,
            trajectoryMode = TrajectoryModeId.MANUAL,
            manualThetaDeg = 0f,
            manualPhiDeg = 8f,
            virtualRadius = 1.0f,
            intensityClamp = 0.80f,
            roomPreset = RoomPresetId.STUDIO,
            earlyMix = 0.22f,
            lateDecay = 0.25f,
            busMode = BusModeId.FOA_BFORMAT,
            lockMode = LockModeId.WORLD_LOCKED,
            msWidth = 1.10f,
            anchoredCoreEnabled = true,
            dopplerEnabled = false,
        )
        SpatialPresetId.CONCERT_HALL -> base.copy(
            presetId = preset,
            enabled = true,
            trajectoryMode = TrajectoryModeId.PENDULUM,
            speedHz = 0.06f,
            elevationRangeDeg = 30f,
            virtualRadius = 1.65f,
            intensityClamp = 0.85f,
            roomPreset = RoomPresetId.CONCERT_HALL,
            earlyMix = 0.36f,
            lateDecay = 0.62f,
            airAbsorptionAmount = 0.55f,
            busMode = BusModeId.FOA_BFORMAT,
            msWidth = 1.25f,
            anchoredCoreEnabled = true,
            dopplerEnabled = false,
        )
        SpatialPresetId.PENDULUM -> base.copy(
            presetId = preset,
            enabled = true,
            trajectoryMode = TrajectoryModeId.PENDULUM,
            speedHz = 0.14f,
            elevationRangeDeg = 25f,
            virtualRadius = 1.1f,
            intensityClamp = 0.85f,
            roomPreset = RoomPresetId.STUDIO,
            earlyMix = 0.24f,
            lateDecay = 0.30f,
            anchoredCoreEnabled = true,
            centerAnchorMix = 0.65f,
            dopplerEnabled = false,
        )
        SpatialPresetId.HORIZON_8D -> base.copy(
            presetId = preset,
            enabled = true,
            trajectoryMode = TrajectoryModeId.HORIZON,
            speedHz = 0.12f,
            elevationRangeDeg = 0f,
            virtualRadius = 1.15f,
            intensityClamp = 0.90f,
            roomPreset = RoomPresetId.STUDIO,
            earlyMix = 0.25f,
            lateDecay = 0.35f,
            anchoredCoreEnabled = false,
            bassMonoHz = 120,
            dopplerEnabled = false,
        )
        SpatialPresetId.DOME_12D -> base.copy(
            presetId = preset,
            enabled = true,
            trajectoryMode = TrajectoryModeId.HELIX_12D,
            speedHz = 0.14f,
            elevationRangeDeg = 65f,
            virtualRadius = 1.25f,
            intensityClamp = 0.92f,
            roomPreset = RoomPresetId.OPEN_DOME,
            earlyMix = 0.32f,
            lateDecay = 0.48f,
            airAbsorptionAmount = 0.50f,
            busMode = BusModeId.HOA_HIGH_DETAIL,
            msWidth = 1.30f,
            anchoredCoreEnabled = true,
            centerAnchorMix = 0.45f,
            transientPinStrength = 0.35f,
        )
        SpatialPresetId.ZENITH_ANCHOR -> base.copy(
            presetId = preset,
            enabled = true,
            trajectoryMode = TrajectoryModeId.SPIRAL,
            speedHz = 0.10f,
            elevationRangeDeg = 80f,
            virtualRadius = 1.15f,
            intensityClamp = 0.88f,
            roomPreset = RoomPresetId.OPEN_DOME,
            earlyMix = 0.28f,
            lateDecay = 0.42f,
            anchoredCoreEnabled = true,
            centerAnchorMix = 0.80f,
            msWidth = 1.35f,
            dopplerEnabled = false,
        )
    }
}

internal val Context.spatialStudioDataStore: DataStore<Preferences> by preferencesDataStore(name = "spatial_studio_prefs")

class SpatialStudioStore(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val key = stringPreferencesKey("spatial_studio_bundle_json")
    private val store get() = context.applicationContext.spatialStudioDataStore

    private fun decodeBundle(raw: String?): SpatialStudioBundle =
        raw?.let {
            runCatching { json.decodeFromString(SpatialStudioBundle.serializer(), it) }.getOrNull()
        } ?: SpatialStudioBundle()

    val bundle: Flow<SpatialStudioBundle> = store.data
        .catch { emit(emptyPreferences()) }
        .map { prefs -> decodeBundle(prefs[key]) }

    suspend fun updateConfig(transform: (SpatialStudioConfig) -> SpatialStudioConfig) {
        store.edit { prefs ->
            val current = decodeBundle(prefs[key])
            val next = current.copy(config = transform(current.config))
            prefs[key] = json.encodeToString(SpatialStudioBundle.serializer(), next)
        }
    }

    suspend fun resetConfig() {
        store.edit { prefs ->
            val current = decodeBundle(prefs[key])
            val next = current.copy(config = SpatialStudioConfig())
            prefs[key] = json.encodeToString(SpatialStudioBundle.serializer(), next)
        }
    }

    suspend fun saveTrackOverride(override: TrackSpatialOverride) {
        store.edit { prefs ->
            val current = decodeBundle(prefs[key])
            val next = current.copy(trackOverrides = current.trackOverrides + (override.trackKey to override))
            prefs[key] = json.encodeToString(SpatialStudioBundle.serializer(), next)
        }
    }

    suspend fun clearTrackOverride(trackKey: String) {
        store.edit { prefs ->
            val current = decodeBundle(prefs[key])
            val next = current.copy(trackOverrides = current.trackOverrides - trackKey)
            prefs[key] = json.encodeToString(SpatialStudioBundle.serializer(), next)
        }
    }
}

object SofaProfileImporter {
    private fun sofaDir(context: Context): File = File(context.filesDir, "sofa").apply { mkdirs() }

    fun listProfiles(context: Context): List<File> =
        sofaDir(context).listFiles { f -> f.isFile && f.extension.equals("sofa", ignoreCase = true) }
            ?.sortedBy { it.name.lowercase() }
            .orEmpty()

    fun importFromUri(context: Context, uri: Uri, engine: NativeAudioEngine): String? {
        val rawName = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "custom_${System.currentTimeMillis()}.sofa"
        val cleanName = if (rawName.endsWith(".sofa", ignoreCase = true)) rawName else "$rawName.sofa"
        val bytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        }.getOrNull() ?: return null
        if (!engine.loadSofaDataset(bytes)) return null
        val dest = File(sofaDir(context), cleanName)
        runCatching { dest.writeBytes(bytes) }
        return cleanName
    }

    fun activateProfile(context: Context, fileName: String, engine: NativeAudioEngine): Boolean {
        val file = File(sofaDir(context), fileName)
        if (!file.exists()) return false
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return false
        return engine.loadSofaDataset(bytes)
    }
}

fun NativeAudioEngine.applySpatialConfig(config: SpatialStudioConfig) {
    setSpatialStudioParams(
        enabled = config.enabled,
        trajectoryMode = config.trajectoryMode.nativeId,
        speedHz = config.speedHz,
        elevationRangeDeg = config.elevationRangeDeg,
        manualThetaDeg = config.manualThetaDeg,
        manualPhiDeg = config.manualPhiDeg,
        virtualRadius = config.virtualRadius,
        intensityClamp = config.intensityClamp,
        anchoredCoreEnabled = config.anchoredCoreEnabled,
        centerAnchorMix = config.centerAnchorMix,
        transientPinStrength = config.transientPinStrength,
        roomPreset = config.roomPreset.nativeId,
        earlyMix = config.earlyMix,
        lateDecay = config.lateDecay,
        airAbsorptionAmount = config.airAbsorptionAmount,
        dopplerEnabled = config.dopplerEnabled,
        headTrackingEnabled = config.headTrackingEnabled,
        lockMode = config.lockMode.nativeId,
        driftMode = config.driftMode.nativeId,
        deadbandDeg = config.deadbandDeg,
        smoothingDamping = config.smoothingDamping,
        busMode = config.busMode.nativeId,
        msWidth = config.msWidth,
        haasDecorrelationMs = config.haasDecorrelationMs,
        bassMonoHz = config.bassMonoHz,
        autoPhaseGuard = config.autoPhaseGuard,
    )
}
