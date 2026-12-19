package com.lastwave.app.dsp

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Node IDs matching `lastwave::audio::DspNodeType` in `DspGraph.h`. */
@Serializable
enum class DspNodeId(val nativeId: Int, val label: String) {
    SMOOTH_GAIN(0, "Smooth Volume"),
    PREAMP(1, "Preamp Trim"),
    VIPER_DDC(2, "ViPER-DDC (.vdc)"),
    PARAMETRIC_EQ(3, "Parametric EQ (L/R)"),
    DYNAMIC_EQ(4, "Dynamic EQ"),
    EQUAL_LOUDNESS(5, "ISO 226:2023 Loudness"),
    CONVOLVER(6, "FFT Convolver"),
    TUBE_TAPE(7, "6N1J Tube / Tape"),
    SUB_BASS(8, "Sub-Harmonic & Dyn Bass"),
    SPECTRUM_EXCITER(9, "Spectrum Exciter"),
    MULTIBAND_COMP(10, "5-Band LR4 Compressor"),
    FET_COMP(11, "FET Compressor"),
    COMPANDER_TRANSIENT(12, "Transient Shaper"),
    CROSSFEED(13, "BS2B / Anti-Fatigue Crossfeed"),
    REVERB(14, "Room Reverb"),
    ECHO_DELAY(15, "Stereo Echo / Delay"),
    BINAURAL_UPMIX(16, "8D / Binaural Upmix"),
    VOICE_ISOLATION(17, "Voice Isolation"),
    PAN_BALANCE(18, "Stereo Pan / Balance"),
    DYNAMIC_AGC(19, "Dynamic AGC"),
    LIMITER(20, "True-Peak Limiter"),
    LIVEPROG(21, "Liveprog (EEL2)"),
}

@Serializable
data class DspNodeEntry(
    val id: DspNodeId,
    val enabled: Boolean = false,
    val wetMix: Float = 1.0f,
)

@Serializable
data class DspChainPreset(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val name: String = "Default",
    val nodes: List<DspNodeEntry> = defaultNodes(),
    val crossfeedTopology: Int = 0,
    val crossfeedIntensity: Float = 0.5f,
    val iso226RefPhon: Float = 80f,
    val iso226CurPhon: Float = 65f,
    val iso226Amount: Float = 0.5f,
    val limiterCeilingDbfs: Float = -0.3f,
    val limiterReleaseMs: Float = 60f,
    val limiterSoftClip: Boolean = false,
    val tubeMode: Int = 0,
    val tubeDriveDb: Float = 6f,
    val tubeWarmth: Float = 0.5f,
    val exciterIntensity: Float = 0.35f,
    val exciterCutoffHz: Float = 8000f,
    val exciterLossyOnly: Boolean = true,
    val subBassAmount: Float = 0.3f,
    val dynBassDb: Float = 3f,
    val reverbSize: Float = 0.5f,
    val reverbDamp: Float = 0.4f,
    val reverbWidth: Float = 1.0f,
    val echoDelayMs: Float = 280f,
    val echoFeedback: Float = 0.35f,
    val pan: Float = 0f,
    val voiceIsolationAmount: Float = 0.5f,
    val voiceIsolationMode: Int = 0,
    /** Binaural 8D: 0 = off, 1 = orbit, 2 = static azimuth (node 16 gates it). */
    val spatialMode: Int = 0,
    val spatialAzimuthDeg: Float = 0f,
    val spatialSpeedHz: Float = 0.15f,
    val spatialRoomMix: Float = 0.35f,
) {
    fun clamped(): DspChainPreset = copy(
        schemaVersion = CURRENT_SCHEMA_VERSION,
        nodes = nodes.distinctBy { it.id }.map { it.copy(wetMix = it.wetMix.coerceIn(0f, 1f)) },
        crossfeedTopology = crossfeedTopology.coerceIn(0, 3),
        crossfeedIntensity = crossfeedIntensity.coerceIn(0f, 1f),
        iso226RefPhon = iso226RefPhon.coerceIn(50f, 95f),
        iso226CurPhon = iso226CurPhon.coerceIn(20f, 95f),
        iso226Amount = iso226Amount.coerceIn(0f, 1f),
        limiterCeilingDbfs = limiterCeilingDbfs.coerceIn(-6f, -0.05f),
        limiterReleaseMs = limiterReleaseMs.coerceIn(10f, 500f),
        tubeMode = tubeMode.coerceIn(0, 1),
        tubeDriveDb = tubeDriveDb.coerceIn(0f, 24f),
        tubeWarmth = tubeWarmth.coerceIn(0f, 1f),
        exciterIntensity = exciterIntensity.coerceIn(0f, 1f),
        exciterCutoffHz = exciterCutoffHz.coerceIn(6000f, 14000f),
        subBassAmount = subBassAmount.coerceIn(0f, 1f),
        dynBassDb = dynBassDb.coerceIn(0f, 12f),
        reverbSize = reverbSize.coerceIn(0.1f, 0.95f),
        reverbDamp = reverbDamp.coerceIn(0f, 0.9f),
        reverbWidth = reverbWidth.coerceIn(0f, 1f),
        echoDelayMs = echoDelayMs.coerceIn(10f, 950f),
        echoFeedback = echoFeedback.coerceIn(0f, 0.92f),
        pan = pan.coerceIn(-1f, 1f),
        voiceIsolationAmount = voiceIsolationAmount.coerceIn(0f, 1f),
        voiceIsolationMode = voiceIsolationMode.coerceIn(0, 1),
        spatialMode = spatialMode.coerceIn(0, 2),
        spatialAzimuthDeg = spatialAzimuthDeg.coerceIn(-180f, 180f),
        spatialSpeedHz = spatialSpeedHz.coerceIn(0.02f, 0.80f),
        spatialRoomMix = spatialRoomMix.coerceIn(0f, 1f),
    )

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1

        fun defaultNodes(): List<DspNodeEntry> = DspNodeId.entries.map { id ->
            DspNodeEntry(
                id = id,
                enabled = id == DspNodeId.SMOOTH_GAIN || id == DspNodeId.LIMITER,
                wetMix = 1.0f,
            )
        }

        fun speakerOptimizationPreset(): DspChainPreset = DspChainPreset(
            name = "Built-In Speaker Optimization",
            nodes = defaultNodes().map { entry ->
                when (entry.id) {
                    DspNodeId.EQUAL_LOUDNESS, DspNodeId.DYNAMIC_AGC, DspNodeId.LIMITER ->
                        entry.copy(enabled = true)
                    else -> entry.copy(enabled = false)
                }
            },
            limiterCeilingDbfs = -0.5f,
        )
    }
}

object DspPresetSerializer {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    fun encode(preset: DspChainPreset): String = json.encodeToString(preset.clamped())

    fun decode(raw: String): Result<DspChainPreset> = runCatching {
        json.decodeFromString<DspChainPreset>(raw).clamped()
    }
}

/** Route fingerprint derived from Android `AudioDeviceInfo` for per-output auto-switching. */
@Serializable
data class OutputRouteFingerprint(
    val deviceType: Int,
    val productName: String,
    val usbVendorId: Int = 0,
    val usbProductId: Int = 0,
) {
    fun key(): String = "$deviceType:${productName.trim().lowercase()}:$usbVendorId:$usbProductId"
}

@Serializable
data class TrackMetadataContext(
    val tags: Set<String> = emptySet(),
    val codec: String = "",
    val bitrateKbps: Int = 0,
    val sampleRateHz: Int = 48000,
    val isLossless: Boolean = false,
)

@Serializable
data class AutoDspRule(
    val id: String,
    val name: String,
    val priority: Int,
    val matchTag: String? = null,
    val maxBitrateKbps: Int? = null,
    val enableNode: DspNodeId,
    val wetMixOverride: Float? = null,
    val reasonTemplate: String,
)

data class ActiveLayerReason(
    val ruleId: String,
    val ruleName: String,
    val nodeId: DspNodeId,
    val reason: String,
)

/**
 * Deterministic Tag-Based Auto-DSP Layering engine.
 * Non-destructively stacks matching DSP overrides on top of the active profile
 * and reports why each layer is active.
 */
object AutoDspLayerEngine {
    val defaultRules: List<AutoDspRule> = listOf(
        AutoDspRule(
            id = "rule_1960s_crossfeed",
            name = "1960s Hard-Pan Relief",
            priority = 10,
            matchTag = "1960s",
            enableNode = DspNodeId.CROSSFEED,
            wetMixOverride = 0.85f,
            reasonTemplate = "Track tagged '1960s' -> Anti-Fatigue Crossfeed layered",
        ),
        AutoDspRule(
            id = "rule_lossy_exciter",
            name = "Lossy Air Restore",
            priority = 20,
            maxBitrateKbps = 192,
            enableNode = DspNodeId.SPECTRUM_EXCITER,
            wetMixOverride = 0.40f,
            reasonTemplate = "Lossy stream < 192 kbps -> Spectrum Exciter layered",
        ),
        AutoDspRule(
            id = "rule_podcast_voice",
            name = "Podcast Vocal Clarity",
            priority = 30,
            matchTag = "podcast",
            enableNode = DspNodeId.VOICE_ISOLATION,
            wetMixOverride = 0.65f,
            reasonTemplate = "Track tagged 'podcast' -> Voice Isolation layered",
        ),
    )

    fun evaluate(
        base: DspChainPreset,
        ctx: TrackMetadataContext,
        rules: List<AutoDspRule> = defaultRules,
    ): Pair<DspChainPreset, List<ActiveLayerReason>> {
        val sorted = rules.sortedBy { it.priority }
        val reasons = mutableListOf<ActiveLayerReason>()
        val nodeMap = base.nodes.associateBy { it.id }.toMutableMap()

        for (rule in sorted) {
            val tagMatches = rule.matchTag == null ||
                ctx.tags.any { it.equals(rule.matchTag, ignoreCase = true) }
            val bitrateMatches = rule.maxBitrateKbps == null ||
                (!ctx.isLossless && ctx.bitrateKbps in 1 until rule.maxBitrateKbps)
            if (tagMatches && bitrateMatches) {
                val existing = nodeMap[rule.enableNode] ?: DspNodeEntry(rule.enableNode)
                nodeMap[rule.enableNode] = existing.copy(
                    enabled = true,
                    wetMix = rule.wetMixOverride ?: existing.wetMix,
                )
                reasons += ActiveLayerReason(rule.id, rule.name, rule.enableNode, rule.reasonTemplate)
            }
        }
        val mergedNodes = base.nodes.map { nodeMap[it.id] ?: it }
        return base.copy(nodes = mergedNodes) to reasons
    }
}
