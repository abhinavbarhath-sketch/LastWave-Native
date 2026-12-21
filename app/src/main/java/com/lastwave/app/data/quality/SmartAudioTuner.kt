package com.lastwave.app.data.quality

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.lastwave.app.data.autoeq.OutputDevice
import com.lastwave.app.data.local.EqualizerPreferences
import com.lastwave.app.data.local.EqualizerPresets
import com.lastwave.app.data.local.EqualizerSettings
import com.lastwave.app.data.local.HiResStart
import com.lastwave.app.data.local.MiscSettings
import com.lastwave.app.data.local.SettingsPreferences
import com.lastwave.app.playback.DeviceProfileMatcher
import com.lastwave.app.playback.MusicPlayer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class ListeningGoal(val label: String, val subtitle: String) {
    BIT_PERFECT("Bit-Perfect Purity", "Bypass coloration & match native sample rates"),
    BALANCED_HIFI("Balanced Hi-Fi", "Studio clarity, true-peak protection & natural staging"),
    BASS_WARMTH("Bass & Warmth", "Rich sub-bass weight, tube warmth & gentle tilt"),
    SPATIAL_8D("Spatial 8D", "Immersive binaural head-stage, crossfeed & depth"),
    BATTERY_SAVER("Battery & Data Saver", "Efficient codecs, low CPU DSP & lean preloading"),
}

enum class NetworkBudget(val label: String, val subtitle: String) {
    UNLIMITED_MAX("Max Quality", "Lossless & Hi-Res on Wi-Fi, 320k+ on cellular"),
    BALANCED("Balanced", "Lossless on Wi-Fi, 256k on cellular, smart preload"),
    DATA_SAVER("Data & Storage Saver", "128k–256k tiers, no deep preload, dedupe enabled"),
}

enum class SoundTarget(val label: String, val subtitle: String) {
    NEUTRAL_HARMAN("Neutral / Harman", "Accurate tonal balance across lows, mids & highs"),
    VOCAL_CLARITY("Vocal Clarity", "Forward presence & crisp intelligibility"),
    LATE_NIGHT_QUIET("Late-Night Quiet", "Dynamic leveling & equal-loudness at low volume"),
    WARM_ENGAGING("Warm & Engaging", "Relaxed treble with fuller low-end body"),
}

enum class DeviceKind(val label: String) {
    BLUETOOTH("Bluetooth"),
    USB_DAC("USB DAC"),
    WIRED("Wired Headphones"),
    SPEAKER("Phone Speaker"),
}

enum class TuningCategory(val label: String) {
    OUTPUT_AND_DAC("Output & DAC"),
    STREAMING_AND_DOWNLOAD("Streaming & Downloads"),
    DSP_AND_EQ("DSP, EQ & Spatial"),
    QUALITY_GUARDRAILS("Quality Lab Guardrails"),
}

data class DetectedDeviceCapability(
    val deviceKey: String,
    val deviceLabel: String,
    val deviceKind: DeviceKind,
    val maxSampleRateHz: Int,
    val supportsHiRes: Boolean,
    val supportsBitPerfectUsb: Boolean,
    val capabilityBadge: String,
    val summaryReason: String,
)

@Serializable
data class SmartTunerPrefs(
    val goal: ListeningGoal = ListeningGoal.BALANCED_HIFI,
    val networkBudget: NetworkBudget = NetworkBudget.BALANCED,
    val soundTarget: SoundTarget = SoundTarget.NEUTRAL_HARMAN,
)

internal val Context.smartTunerDataStore: DataStore<Preferences> by preferencesDataStore(name = "smart_tuner_prefs")

class SmartTunerStore(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val store get() = context.applicationContext.smartTunerDataStore
    private val key = stringPreferencesKey("smart_tuner_json")

    val prefs: Flow<SmartTunerPrefs> = store.data.catch { emit(emptyPreferences()) }.map { p ->
        p[key]?.let { runCatching { json.decodeFromString(SmartTunerPrefs.serializer(), it) }.getOrNull() }
            ?: SmartTunerPrefs()
    }

    suspend fun update(transform: (SmartTunerPrefs) -> SmartTunerPrefs) {
        val next = transform(prefs.first())
        store.edit { it[key] = json.encodeToString(SmartTunerPrefs.serializer(), next) }
    }
}

data class TuningRecommendation(
    val id: String,
    val category: TuningCategory,
    val title: String,
    val reason: String,
    val currentValueLabel: String,
    val recommendedValueLabel: String,
    val isAlreadyOptimal: Boolean,
)

data class SmartTuningPlan(
    val device: DetectedDeviceCapability,
    val prefs: SmartTunerPrefs,
    val recommendations: List<TuningRecommendation>,
    // Target values computed for one-tap apply
    val targetBitPerfect: Boolean,
    val targetClarityEnabled: Boolean,
    val targetClarityPreset: Int,
    val targetResamplerQuality: Int,
    val targetResamplerPhase: Int,
    val targetAutoProfiles: Boolean,
    val targetPreferLossless: Boolean,
    val targetHiResStart: HiResStart,
    val targetWifiQuality: Int,
    val targetCellularQuality: Int,
    val targetDownloadQuality: Int,
    val targetEqEnabled: Boolean,
    val targetEqPresetName: String,
    val targetToneTiltDb: Float,
    val targetToneSubBassDb: Float,
    val targetTubeWarmth: Float,
    val targetCrossfeedEnabled: Boolean,
    val targetCrossfeedIntensity: Float,
    val targetStereoWidth: Float,
    val targetSpatial8dEnabled: Boolean,
    val targetNightMode: Boolean,
    val targetEqualLoudness: Boolean,
    val targetEqualLoudnessAmount: Float,
    val targetQualityPrefs: QualityPrefs,
) {
    val pendingCount: Int get() = recommendations.count { !it.isAlreadyOptimal }
}

object SmartAudioTunerEngine {

    fun inspectActiveDevice(context: Context, matchedDevice: OutputDevice?): DetectedDeviceCapability {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val outputs = runCatching { audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.toList() }
            .getOrNull().orEmpty()

        val bestDeviceInfo = outputs
            .mapNotNull { info -> DeviceProfileMatcher.classify(info.type, info.productName?.toString())?.let { it to info } }
            .minByOrNull { (_, info) -> DeviceProfileMatcher.priorityForType(info.type) }

        val device = bestDeviceInfo?.first ?: matchedDevice ?: OutputDevice("speaker", "Phone Speaker")
        val info = bestDeviceInfo?.second
        val rates = info?.sampleRates?.toList().orEmpty()
        val maxRate = rates.maxOrNull() ?: 48_000
        val supportsHiRes = maxRate >= 88_200

        val kind = when {
            device.key.startsWith("usb:") -> DeviceKind.USB_DAC
            device.key.startsWith("bt:") -> DeviceKind.BLUETOOTH
            device.key.startsWith("wired:") -> DeviceKind.WIRED
            else -> DeviceKind.SPEAKER
        }

        val supportsBitPerfectUsb = if (kind == DeviceKind.USB_DAC && Build.VERSION.SDK_INT >= 34 && info != null && audioManager != null) {
            runCatching {
                audioManager.getSupportedMixerAttributes(info).any {
                    it.mixerBehavior == android.media.AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT
                }
            }.getOrDefault(false)
        } else {
            kind == DeviceKind.USB_DAC
        }

        val badge = when (kind) {
            DeviceKind.USB_DAC -> if (supportsHiRes) "USB DAC • ${maxRate / 1000} kHz" else "USB DAC • 48 kHz"
            DeviceKind.BLUETOOTH -> if (supportsHiRes) "Bluetooth Hi-Res • ${maxRate / 1000} kHz" else "Bluetooth • ${maxRate / 1000} kHz"
            DeviceKind.WIRED -> if (supportsHiRes) "Wired Hi-Res • ${maxRate / 1000} kHz" else "Wired • 48 kHz"
            DeviceKind.SPEAKER -> "Internal Speaker"
        }

        val reason = when (kind) {
            DeviceKind.USB_DAC -> "External USB DAC supports direct sample-rate matching${if (supportsBitPerfectUsb) " and Bit-Perfect mixer output" else ""}."
            DeviceKind.BLUETOOTH -> "Bluetooth transport is bandwidth-capped; output-ceiling and true-peak protection prevent wireless clipping."
            DeviceKind.WIRED -> "Direct analog/wired path benefits from crossfeed, AutoEQ/tone shaping, and clean headroom."
            DeviceKind.SPEAKER -> "Small phone drivers benefit from vocal presence, dynamic night-leveling, and avoiding wasted hi-res bandwidth."
        }

        return DetectedDeviceCapability(
            deviceKey = device.key,
            deviceLabel = device.label,
            deviceKind = kind,
            maxSampleRateHz = maxRate,
            supportsHiRes = supportsHiRes,
            supportsBitPerfectUsb = supportsBitPerfectUsb,
            capabilityBadge = badge,
            summaryReason = reason,
        )
    }

    fun buildPlan(
        device: DetectedDeviceCapability,
        tunerPrefs: SmartTunerPrefs,
        misc: MiscSettings,
        eq: EqualizerSettings,
        qualityPrefs: QualityPrefs,
    ): SmartTuningPlan {
        val goal = tunerPrefs.goal
        val budget = tunerPrefs.networkBudget
        val target = tunerPrefs.soundTarget

        // 1. Output & DAC
        val wantBitPerfect = goal == ListeningGoal.BIT_PERFECT &&
            (device.deviceKind == DeviceKind.USB_DAC || device.deviceKind == DeviceKind.WIRED)
        val wantClarity = !wantBitPerfect && goal != ListeningGoal.BATTERY_SAVER
        val wantClarityPreset = when (goal) {
            ListeningGoal.BASS_WARMTH -> 1
            ListeningGoal.SPATIAL_8D -> 2
            else -> 0
        }
        val wantResamplerQuality = if (goal == ListeningGoal.BATTERY_SAVER) 0 else 1
        val wantResamplerPhase = if (goal == ListeningGoal.BIT_PERFECT) 1 else 0
        val wantAutoProfiles = true

        // 2. Streaming & Downloads
        val wantPreferLossless = budget != NetworkBudget.DATA_SAVER &&
            (device.deviceKind != DeviceKind.SPEAKER || budget == NetworkBudget.UNLIMITED_MAX)
        val wantHiResStart = when {
            budget == NetworkBudget.DATA_SAVER -> HiResStart.FAST
            goal == ListeningGoal.BIT_PERFECT || budget == NetworkBudget.UNLIMITED_MAX -> HiResStart.DIRECT
            else -> HiResStart.DIRECT
        }
        val wantWifiQuality = when {
            budget == NetworkBudget.DATA_SAVER -> 6 // 320 kbps
            device.supportsHiRes && budget == NetworkBudget.UNLIMITED_MAX -> 28 // Hi-Res
            wantPreferLossless -> 27 // Lossless
            else -> 6
        }
        val wantCellularQuality = when (budget) {
            NetworkBudget.UNLIMITED_MAX -> if (device.deviceKind == DeviceKind.USB_DAC || device.deviceKind == DeviceKind.WIRED) 27 else 6
            NetworkBudget.BALANCED -> 5 // 256 kbps
            NetworkBudget.DATA_SAVER -> 4 // 128 kbps
        }
        val wantDownloadQuality = when (budget) {
            NetworkBudget.UNLIMITED_MAX -> if (device.supportsHiRes) 28 else 27
            NetworkBudget.BALANCED -> 27
            NetworkBudget.DATA_SAVER -> 6
        }

        // 3. DSP, EQ & Spatial
        val wantEqEnabled = !wantBitPerfect && goal != ListeningGoal.BATTERY_SAVER &&
            (target != SoundTarget.NEUTRAL_HARMAN || goal == ListeningGoal.BASS_WARMTH)
        val wantEqPreset = when {
            !wantEqEnabled -> EqualizerPresets.FLAT.name
            target == SoundTarget.VOCAL_CLARITY -> "Vocal Clarity"
            goal == ListeningGoal.BASS_WARMTH -> "Deep Bass Clean"
            target == SoundTarget.WARM_ENGAGING -> "Acoustic"
            target == SoundTarget.LATE_NIGHT_QUIET -> "Vocal Clarity"
            else -> EqualizerPresets.STUDIO_MASTER.name
        }
        val wantToneTiltDb = when {
            wantBitPerfect -> 0f
            target == SoundTarget.WARM_ENGAGING || goal == ListeningGoal.BASS_WARMTH -> -1.2f
            target == SoundTarget.VOCAL_CLARITY -> 1.0f
            else -> 0f
        }
        val wantToneSubBassDb = when {
            wantBitPerfect -> 0f
            goal == ListeningGoal.BASS_WARMTH -> 3.0f
            device.deviceKind == DeviceKind.SPEAKER -> 1.5f
            target == SoundTarget.WARM_ENGAGING -> 1.5f
            else -> 0f
        }
        val wantTubeWarmth = when {
            wantBitPerfect -> 0f
            goal == ListeningGoal.BASS_WARMTH || target == SoundTarget.WARM_ENGAGING -> 0.25f
            else -> 0f
        }
        val wantCrossfeedEnabled = !wantBitPerfect &&
            (device.deviceKind == DeviceKind.WIRED || device.deviceKind == DeviceKind.USB_DAC || device.deviceKind == DeviceKind.BLUETOOTH) &&
            (goal == ListeningGoal.SPATIAL_8D || goal == ListeningGoal.BALANCED_HIFI)
        val wantCrossfeedIntensity = if (goal == ListeningGoal.SPATIAL_8D) 0.55f else 0.30f
        val wantStereoWidth = when {
            wantBitPerfect -> 1.0f
            goal == ListeningGoal.SPATIAL_8D -> 1.25f
            device.deviceKind == DeviceKind.SPEAKER -> 1.15f
            else -> 1.0f
        }
        val wantSpatial8d = !wantBitPerfect && goal == ListeningGoal.SPATIAL_8D
        val wantNightMode = !wantBitPerfect && target == SoundTarget.LATE_NIGHT_QUIET
        val wantEqualLoudness = !wantBitPerfect && (target == SoundTarget.LATE_NIGHT_QUIET || target == SoundTarget.WARM_ENGAGING)
        val wantEqualLoudnessAmount = if (target == SoundTarget.LATE_NIGHT_QUIET) 0.65f else 0.35f

        // 4. Quality Lab Guardrails
        val wantQualityPrefs = qualityPrefs.copy(
            spectralTruthStreaming = true,
            codecTruthBadges = true,
            antiFraud320 = true,
            outputCeiling = device.deviceKind == DeviceKind.BLUETOOTH || device.deviceKind == DeviceKind.SPEAKER,
            sampleRateMatch = device.deviceKind == DeviceKind.USB_DAC || device.deviceKind == DeviceKind.WIRED || goal == ListeningGoal.BIT_PERFECT,
            truePeakLimiter = !wantBitPerfect,
            hedgedRacing = budget != NetworkBudget.DATA_SAVER,
            deepPreload = budget == NetworkBudget.UNLIMITED_MAX && goal != ListeningGoal.BATTERY_SAVER,
            adaptiveRanges = true,
            partManifest = true,
            autoParallelism = true,
            fingerprintDedupe = true,
            autoHealDownloads = budget != NetworkBudget.DATA_SAVER,
            upgradeRadar = budget != NetworkBudget.DATA_SAVER,
            playlistPolicy = true,
            losslessLock = goal == ListeningGoal.BIT_PERFECT && budget == NetworkBudget.UNLIMITED_MAX,
            verificationAuction = budget != NetworkBudget.DATA_SAVER,
        )

        val recs = buildList {
            add(
                TuningRecommendation(
                    id = "bit_perfect",
                    category = TuningCategory.OUTPUT_AND_DAC,
                    title = "Bit-Perfect Direct Output",
                    reason = if (wantBitPerfect) "Your ${device.deviceLabel} supports direct PCM without DSP coloration."
                    else "Keep DSP active for ${goal.label} & ${target.label} shaping.",
                    currentValueLabel = if (misc.isBitPerfectEnabled) "On" else "Off",
                    recommendedValueLabel = if (wantBitPerfect) "On" else "Off",
                    isAlreadyOptimal = misc.isBitPerfectEnabled == wantBitPerfect,
                )
            )
            add(
                TuningRecommendation(
                    id = "clarity",
                    category = TuningCategory.OUTPUT_AND_DAC,
                    title = "Studio Master Clarity",
                    reason = if (wantClarity) "Enhances micro-detail & transient definition for ${device.deviceLabel}."
                    else "Disabled to preserve Bit-Perfect / battery efficiency.",
                    currentValueLabel = if (misc.isStudioMasterClarityEnabled) "On" else "Off",
                    recommendedValueLabel = if (wantClarity) "On" else "Off",
                    isAlreadyOptimal = misc.isStudioMasterClarityEnabled == wantClarity && (!wantClarity || misc.clarityPreset == wantClarityPreset),
                )
            )
            add(
                TuningRecommendation(
                    id = "resampler",
                    category = TuningCategory.OUTPUT_AND_DAC,
                    title = "Native Resampler Quality",
                    reason = if (wantResamplerQuality == 1) "Highest-precision SoXR resampling minimizes aliasing on ${device.deviceLabel}."
                    else "Fast linear resampling saves CPU & battery.",
                    currentValueLabel = resamplerLabel(misc.resamplerQuality),
                    recommendedValueLabel = resamplerLabel(wantResamplerQuality),
                    isAlreadyOptimal = misc.resamplerQuality == wantResamplerQuality && misc.resamplerPhase == wantResamplerPhase,
                )
            )
            add(
                TuningRecommendation(
                    id = "auto_profiles",
                    category = TuningCategory.OUTPUT_AND_DAC,
                    title = "Per-Device Auto Profiles",
                    reason = "Remembers custom EQ & spatial tuning separately for ${device.deviceLabel}.",
                    currentValueLabel = if (misc.autoPerDeviceAudioProfiles) "On" else "Off",
                    recommendedValueLabel = "On",
                    isAlreadyOptimal = misc.autoPerDeviceAudioProfiles == wantAutoProfiles,
                )
            )
            add(
                TuningRecommendation(
                    id = "wifi_quality",
                    category = TuningCategory.STREAMING_AND_DOWNLOAD,
                    title = "Wi-Fi Streaming Quality",
                    reason = "Matched to ${device.capabilityBadge} and ${budget.label}.",
                    currentValueLabel = tierLabel(misc.wifiStreamingQuality),
                    recommendedValueLabel = tierLabel(wantWifiQuality),
                    isAlreadyOptimal = misc.wifiStreamingQuality == wantWifiQuality && misc.preferLosslessStreaming == wantPreferLossless,
                )
            )
            add(
                TuningRecommendation(
                    id = "cellular_quality",
                    category = TuningCategory.STREAMING_AND_DOWNLOAD,
                    title = "Cellular Streaming Quality",
                    reason = "Balances mobile reliability with ${budget.label} data usage.",
                    currentValueLabel = tierLabel(misc.cellularStreamingQuality),
                    recommendedValueLabel = tierLabel(wantCellularQuality),
                    isAlreadyOptimal = misc.cellularStreamingQuality == wantCellularQuality,
                )
            )
            add(
                TuningRecommendation(
                    id = "download_quality",
                    category = TuningCategory.STREAMING_AND_DOWNLOAD,
                    title = "Offline Download Quality",
                    reason = "Optimizes offline library fidelity for ${budget.label}.",
                    currentValueLabel = tierLabel(misc.downloadQuality),
                    recommendedValueLabel = tierLabel(wantDownloadQuality),
                    isAlreadyOptimal = misc.downloadQuality == wantDownloadQuality,
                )
            )
            add(
                TuningRecommendation(
                    id = "eq_preset",
                    category = TuningCategory.DSP_AND_EQ,
                    title = "Equalizer & Sound Target",
                    reason = "Tunes frequency curve for ${target.label} on ${device.deviceLabel}.",
                    currentValueLabel = if (eq.enabled) eq.presetName else "Off",
                    recommendedValueLabel = if (wantEqEnabled) wantEqPreset else "Off",
                    isAlreadyOptimal = eq.enabled == wantEqEnabled && (!wantEqEnabled || eq.presetName == wantEqPreset),
                )
            )
            add(
                TuningRecommendation(
                    id = "tone_warmth",
                    category = TuningCategory.DSP_AND_EQ,
                    title = "Tone Tilt, Sub-Bass & Warmth",
                    reason = "Shapes low-end weight (${wantToneSubBassDb} dB) & warmth for ${goal.label}.",
                    currentValueLabel = "${misc.toneSubBassDb} dB sub • ${misc.toneTiltDb} dB tilt",
                    recommendedValueLabel = "$wantToneSubBassDb dB sub • $wantToneTiltDb dB tilt",
                    isAlreadyOptimal = kotlin.math.abs(misc.toneTiltDb - wantToneTiltDb) < 0.05f &&
                        kotlin.math.abs(misc.toneSubBassDb - wantToneSubBassDb) < 0.05f &&
                        kotlin.math.abs(misc.tubeWarmth - wantTubeWarmth) < 0.05f,
                )
            )
            add(
                TuningRecommendation(
                    id = "crossfeed_width",
                    category = TuningCategory.DSP_AND_EQ,
                    title = "Crossfeed & Stereo Width",
                    reason = if (wantCrossfeedEnabled) "Reduces headphone fatigue with natural speaker-like imaging."
                    else "Keeps stereo channels unmodified.",
                    currentValueLabel = "${if (misc.crossfeedEnabled) "Crossfeed On" else "Off"} • ${"%.2f".format(misc.stereoWidth)}x",
                    recommendedValueLabel = "${if (wantCrossfeedEnabled) "Crossfeed On" else "Off"} • ${"%.2f".format(wantStereoWidth)}x",
                    isAlreadyOptimal = misc.crossfeedEnabled == wantCrossfeedEnabled &&
                        kotlin.math.abs(misc.stereoWidth - wantStereoWidth) < 0.05f,
                )
            )
            add(
                TuningRecommendation(
                    id = "spatial_8d",
                    category = TuningCategory.DSP_AND_EQ,
                    title = "8D Binaural Spatializer",
                    reason = if (wantSpatial8d) "Enables HRTF binaural spatialization for ${goal.label}."
                    else "Disabled for focused ${goal.label} listening.",
                    currentValueLabel = if (misc.spatial8dEnabled) "On" else "Off",
                    recommendedValueLabel = if (wantSpatial8d) "On" else "Off",
                    isAlreadyOptimal = misc.spatial8dEnabled == wantSpatial8d,
                )
            )
            add(
                TuningRecommendation(
                    id = "night_loudness",
                    category = TuningCategory.DSP_AND_EQ,
                    title = "Night Mode & Equal-Loudness",
                    reason = if (wantNightMode) "Smooths loud peaks and boosts bass/treble at quiet late-night levels."
                    else "Full dynamic range preserved.",
                    currentValueLabel = if (misc.nightModeEnabled || misc.equalLoudnessEnabled) "Active" else "Off",
                    recommendedValueLabel = if (wantNightMode) "Night + Loudness" else if (wantEqualLoudness) "Equal-Loudness" else "Off",
                    isAlreadyOptimal = misc.nightModeEnabled == wantNightMode && misc.equalLoudnessEnabled == wantEqualLoudness,
                )
            )
            add(
                TuningRecommendation(
                    id = "output_ceiling",
                    category = TuningCategory.QUALITY_GUARDRAILS,
                    title = "Bluetooth / Output Ceiling",
                    reason = if (wantQualityPrefs.outputCeiling) "Prevents streaming bitrate above what ${device.deviceLabel} can carry."
                    else "Allows full unthrottled tier to ${device.deviceLabel}.",
                    currentValueLabel = if (qualityPrefs.outputCeiling) "On" else "Off",
                    recommendedValueLabel = if (wantQualityPrefs.outputCeiling) "On" else "Off",
                    isAlreadyOptimal = qualityPrefs.outputCeiling == wantQualityPrefs.outputCeiling,
                )
            )
            add(
                TuningRecommendation(
                    id = "sample_rate_match",
                    category = TuningCategory.QUALITY_GUARDRAILS,
                    title = "Sample-Rate Match & True-Peak Limiter",
                    reason = "Matches output sample rate where supported and prevents inter-sample clipping.",
                    currentValueLabel = "Match=${if (qualityPrefs.sampleRateMatch) "On" else "Off"} • TP=${if (qualityPrefs.truePeakLimiter) "On" else "Off"}",
                    recommendedValueLabel = "Match=${if (wantQualityPrefs.sampleRateMatch) "On" else "Off"} • TP=${if (wantQualityPrefs.truePeakLimiter) "On" else "Off"}",
                    isAlreadyOptimal = qualityPrefs.sampleRateMatch == wantQualityPrefs.sampleRateMatch &&
                        qualityPrefs.truePeakLimiter == wantQualityPrefs.truePeakLimiter,
                )
            )
            add(
                TuningRecommendation(
                    id = "deep_preload",
                    category = TuningCategory.QUALITY_GUARDRAILS,
                    title = "Queue Preload & Source Verification",
                    reason = "Configures Spectral Truth, Anti-Fraud 320, and Deep Preload for ${budget.label}.",
                    currentValueLabel = "Preload=${if (qualityPrefs.deepPreload) "Deep" else "Next"} • Lock=${if (qualityPrefs.losslessLock) "On" else "Off"}",
                    recommendedValueLabel = "Preload=${if (wantQualityPrefs.deepPreload) "Deep" else "Next"} • Lock=${if (wantQualityPrefs.losslessLock) "On" else "Off"}",
                    isAlreadyOptimal = qualityPrefs.deepPreload == wantQualityPrefs.deepPreload &&
                        qualityPrefs.losslessLock == wantQualityPrefs.losslessLock &&
                        qualityPrefs.verificationAuction == wantQualityPrefs.verificationAuction,
                )
            )
        }

        return SmartTuningPlan(
            device = device,
            prefs = tunerPrefs,
            recommendations = recs,
            targetBitPerfect = wantBitPerfect,
            targetClarityEnabled = wantClarity,
            targetClarityPreset = wantClarityPreset,
            targetResamplerQuality = wantResamplerQuality,
            targetResamplerPhase = wantResamplerPhase,
            targetAutoProfiles = wantAutoProfiles,
            targetPreferLossless = wantPreferLossless,
            targetHiResStart = wantHiResStart,
            targetWifiQuality = wantWifiQuality,
            targetCellularQuality = wantCellularQuality,
            targetDownloadQuality = wantDownloadQuality,
            targetEqEnabled = wantEqEnabled,
            targetEqPresetName = wantEqPreset,
            targetToneTiltDb = wantToneTiltDb,
            targetToneSubBassDb = wantToneSubBassDb,
            targetTubeWarmth = wantTubeWarmth,
            targetCrossfeedEnabled = wantCrossfeedEnabled,
            targetCrossfeedIntensity = wantCrossfeedIntensity,
            targetStereoWidth = wantStereoWidth,
            targetSpatial8dEnabled = wantSpatial8d,
            targetNightMode = wantNightMode,
            targetEqualLoudness = wantEqualLoudness,
            targetEqualLoudnessAmount = wantEqualLoudnessAmount,
            targetQualityPrefs = wantQualityPrefs,
        )
    }

    suspend fun applyPlan(
        selectedIds: Set<String>,
        plan: SmartTuningPlan,
        settingsPreferences: SettingsPreferences,
        equalizerPreferences: EqualizerPreferences,
        qualityStore: QualityStore,
        musicPlayer: MusicPlayer?,
    ) {
        if ("bit_perfect" in selectedIds) {
            settingsPreferences.setBitPerfectEnabled(plan.targetBitPerfect)
            runCatching { musicPlayer?.nativeAudioEngine?.get()?.setBitPerfect(plan.targetBitPerfect) }
        }
        if ("clarity" in selectedIds) {
            settingsPreferences.setStudioMasterClarity(plan.targetClarityEnabled)
            settingsPreferences.setClarityPreset(plan.targetClarityPreset)
            runCatching { musicPlayer?.nativeAudioEngine?.get()?.setStudioMasterClarity(plan.targetClarityEnabled) }
        }
        if ("resampler" in selectedIds) {
            settingsPreferences.setResamplerConfig(plan.targetResamplerQuality, plan.targetResamplerPhase)
        }
        if ("auto_profiles" in selectedIds) {
            settingsPreferences.setAutoPerDeviceAudioProfiles(plan.targetAutoProfiles)
        }
        if ("wifi_quality" in selectedIds) {
            settingsPreferences.setPreferLosslessStreaming(plan.targetPreferLossless)
            settingsPreferences.setHiResStart(plan.targetHiResStart)
            settingsPreferences.setWifiStreamingQuality(plan.targetWifiQuality)
        }
        if ("cellular_quality" in selectedIds) {
            settingsPreferences.setCellularStreamingQuality(plan.targetCellularQuality)
        }
        if ("download_quality" in selectedIds) {
            settingsPreferences.setDownloadQuality(plan.targetDownloadQuality)
        }
        if ("eq_preset" in selectedIds) {
            equalizerPreferences.setEnabled(plan.targetEqEnabled)
            val preset = EqualizerPresets.ALL.firstOrNull { it.name == plan.targetEqPresetName }
                ?: EqualizerPresets.FLAT
            equalizerPreferences.applyPreset(preset)
        }
        if ("tone_warmth" in selectedIds) {
            settingsPreferences.setToneControls(plan.targetToneTiltDb, plan.targetToneSubBassDb)
            settingsPreferences.setTubeWarmth(plan.targetTubeWarmth)
        }
        if ("crossfeed_width" in selectedIds) {
            settingsPreferences.setCrossfeed(plan.targetCrossfeedEnabled, plan.targetCrossfeedIntensity)
            settingsPreferences.setStereoWidth(plan.targetStereoWidth)
        }
        if ("spatial_8d" in selectedIds) {
            runCatching { musicPlayer?.updateSpatial8d(enabled = plan.targetSpatial8dEnabled) }
        }
        if ("night_loudness" in selectedIds) {
            settingsPreferences.setNightModeEnabled(plan.targetNightMode)
            settingsPreferences.setEqualLoudness(plan.targetEqualLoudness, plan.targetEqualLoudnessAmount)
        }
        if ("output_ceiling" in selectedIds || "sample_rate_match" in selectedIds || "deep_preload" in selectedIds) {
            qualityStore.update { current ->
                var next = current
                if ("output_ceiling" in selectedIds) {
                    next = next.copy(outputCeiling = plan.targetQualityPrefs.outputCeiling)
                }
                if ("sample_rate_match" in selectedIds) {
                    next = next.copy(
                        sampleRateMatch = plan.targetQualityPrefs.sampleRateMatch,
                        truePeakLimiter = plan.targetQualityPrefs.truePeakLimiter,
                    )
                }
                if ("deep_preload" in selectedIds) {
                    next = next.copy(
                        deepPreload = plan.targetQualityPrefs.deepPreload,
                        losslessLock = plan.targetQualityPrefs.losslessLock,
                        verificationAuction = plan.targetQualityPrefs.verificationAuction,
                        spectralTruthStreaming = plan.targetQualityPrefs.spectralTruthStreaming,
                        antiFraud320 = plan.targetQualityPrefs.antiFraud320,
                    )
                }
                next
            }
        }
    }

    fun tierLabel(tier: Int): String = when (tier) {
        28 -> "Hi-Res FLAC"
        27 -> "Lossless FLAC"
        6 -> "320 kbps"
        5 -> "256 kbps"
        4 -> "128 kbps"
        -1 -> "Auto"
        else -> "Tier $tier"
    }

    private fun resamplerLabel(quality: Int): String = if (quality >= 1) "Ultra (SoXR)" else "Fast"
}
