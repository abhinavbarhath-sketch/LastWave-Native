package com.lastwave.app.data.otherworldly.engine

/**
 * DEAF-FIRST Music Mode (4.4) + Infrasound Translator (8.5): music described
 * as something felt on skin, not heard. The mapping is a designed language:
 *
 * - sub-bass (<20 Hz, inaudible)  -> deep chest thump (infrasound)
 * - bass/kick (20-120 Hz)         -> strong double-pulse on wrist/phone
 * - vocal phrase band (300-3k)    -> long sweeping stroke, phrase-shaped
 * - transient sparkle (>6 kHz)    -> short sharp tick
 *
 * Levels arrive normalized 0..1 from the band analyser. This object only
 * decides WHAT pattern each moment means; actuators live in the controllers.
 */
data class BandLevels(
    val sub: Float = 0f, // <20 Hz
    val bass: Float = 0f, // 20-120 Hz
    val lowMid: Float = 0f, // 120-400 Hz
    val vocal: Float = 0f, // 400-3k Hz
    val high: Float = 0f, // >6 kHz
    val atMs: Long = 0L,
)

enum class SkinPatternKind { CHEST_THUMP, BASS_PULSE, PHRASE_SWEEP, SPARKLE_TICK, NONE }

data class SkinPattern(
    val kind: SkinPatternKind,
    val intensity: Float, // 0..1
    val durationMs: Int,
    val label: String, // what the moment IS, for the visual/caption layer
)

object DeafMapping {

    fun patternFor(levels: BandLevels, isKick: Boolean, isVocalAccent: Boolean): SkinPattern {
        // Infrasound always wins attention: it is felt, never heard, and the
        // audible path stays clean by design.
        if (levels.sub > 0.55f) {
            return SkinPattern(SkinPatternKind.CHEST_THUMP, levels.sub, 180, "Deep sub-bass thump")
        }
        if (isKick && levels.bass > 0.25f) {
            val sharp = levels.bass > 0.75f
            return SkinPattern(
                SkinPatternKind.BASS_PULSE, levels.bass,
                durationMs = if (sharp) 90 else 140,
                label = if (sharp) "Kick — strong beat" else "Beat",
            )
        }
        if (isVocalAccent && levels.vocal > 0.3f) {
            return SkinPattern(SkinPatternKind.PHRASE_SWEEP, levels.vocal, 260, "Vocal phrase")
        }
        if (levels.high > 0.6f) {
            return SkinPattern(SkinPatternKind.SPARKLE_TICK, levels.high, 45, "Bright transient")
        }
        if (levels.bass > 0.5f) {
            return SkinPattern(SkinPatternKind.BASS_PULSE, levels.bass * 0.7f, 120, "Bass swell")
        }
        return SkinPattern(SkinPatternKind.NONE, 0f, 0, "")
    }

    /**
     * Caption text for the deaf-first visual layer: describes the musical
     * moment in words, e.g. "beat drops", "vocal phrase, rising".
     */
    fun captionFor(levels: BandLevels, isKick: Boolean, isVocalAccent: Boolean): String? = when {
        levels.sub > 0.55f -> "sub-bass thump"
        isKick && levels.bass > 0.75f -> "beat drops"
        isVocalAccent && levels.vocal > 0.3f -> "vocal phrase"
        isKick -> "beat"
        levels.high > 0.6f -> "bright hit"
        levels.bass > 0.5f -> "bass swell"
        else -> null
    }

    /**
     * Synesthesia Engine (10.1) colour seed: dominant band picks the hue
     * family, level picks brightness. User associations (offsets stored by
     * the UI) rotate the hue so the mapping is learned, not imposed.
     */
    fun synesthesiaHue(levels: BandLevels, userHueOffsetDeg: Float): Float {
        val dominant = sequenceOf(
            180f to levels.sub, 210f to levels.bass, 260f to levels.lowMid,
            320f to levels.vocal, 45f to levels.high,
        ).maxByOrNull { it.second }?.first ?: 210f
        return (dominant + userHueOffsetDeg).let { ((it % 360f) + 360f) % 360f }
    }
}
