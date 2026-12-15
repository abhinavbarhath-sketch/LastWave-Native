package com.lastwave.app.data.living

import com.lastwave.app.data.otherworldly.engine.TrackStat
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

// ─────────────────────────────────────────────────────────────────────────────
// World A — Interfaces that are alive
// ─────────────────────────────────────────────────────────────────────────────

/**
 * #1 Breathing Shell: blends a calm 0.1 Hz physiological breath sinusoid with
 * live kick/rhythm energy while music is playing.
 */
object BreathingMath {
    const val BREATH_HZ = 0.1f

    fun pulse(timeSeconds: Float, rhythmLevel: Float, isPlaying: Boolean, beatLocked: Boolean = true): Float {
        val baseBreath = 0.5f - 0.5f * cos((2.0 * PI * BREATH_HZ * timeSeconds).toDouble()).toFloat()
        if (!isPlaying) return 0f
        val rhythm = rhythmLevel.coerceIn(0f, 1f)
        return if (beatLocked && rhythm > 0.02f) {
            (baseBreath * 0.45f + rhythm * 0.55f).coerceIn(0f, 1f)
        } else {
            baseBreath.coerceIn(0f, 1f)
        }
    }

    fun glassOpacityDelta(pulse: Float): Float = (pulse.coerceIn(0f, 1f) - 0.5f) * 0.08f
    fun spacingScale(pulse: Float): Float = 1f + (pulse.coerceIn(0f, 1f) - 0.5f) * 0.014f
    fun blurScale(pulse: Float): Float = 0.92f + pulse.coerceIn(0f, 1f) * 0.18f
}

/**
 * #2 Acoustic Glass: translates live sub/bass, vocal-mid, and high energy into
 * liquid-glass blur, refraction lens strength, and chromatic aberration.
 */
data class AcousticGlassParams(
    val blurScale: Float,
    val refractionMultiplier: Float,
    val scrimDelta: Float,
    val chromaticAberration: Boolean,
    val ripplePhase: Float,
)

object AcousticGlassMath {
    fun modulate(
        bass: Float,
        mid: Float,
        high: Float,
        isPlaying: Boolean,
        timeSeconds: Float = 0f,
    ): AcousticGlassParams {
        if (!isPlaying) {
            return AcousticGlassParams(
                blurScale = 1f,
                refractionMultiplier = 1f,
                scrimDelta = 0f,
                chromaticAberration = false,
                ripplePhase = 0f,
            )
        }
        val b = bass.coerceIn(0f, 1f)
        val m = mid.coerceIn(0f, 1f)
        val h = high.coerceIn(0f, 1f)
        val energy = (b * 0.5f + m * 0.35f + h * 0.15f).coerceIn(0f, 1f)
        // Quiet verse = frosted calm (higher blur, low lens); chorus hit = liquid ripple.
        val blurScale = (1.16f - energy * 0.34f).coerceIn(0.75f, 1.25f)
        val refraction = (0.75f + energy * 1.15f).coerceIn(0.75f, 1.9f)
        val scrimDelta = -energy * 0.08f
        val aberration = b > 0.52f || energy > 0.62f
        val ripple = (sin(timeSeconds * 3.5 + b * 2.5).toFloat() * 0.5f + 0.5f) * energy
        return AcousticGlassParams(
            blurScale = blurScale,
            refractionMultiplier = refraction,
            scrimDelta = scrimDelta,
            chromaticAberration = aberration,
            ripplePhase = ripple,
        )
    }
}

/**
 * #3 Gravity Shelves: clamps rotation sensor deltas into calm physical card
 * tilt angles and per-depth layer parallax offsets.
 */
data class GravityTiltTransform(
    val tiltXNorm: Float, // -1..1 (horizontal roll -> rotationY)
    val tiltYNorm: Float, // -1..1 (vertical pitch -> rotationX)
    val rotationXDeg: Float,
    val rotationYDeg: Float,
    val layerOffsetX: Float,
    val layerOffsetY: Float,
)

object GravityTiltMath {
    fun transform(
        normX: Float,
        normY: Float,
        depth: Float = 1f,
        maxTiltDeg: Float = 5.5f,
        maxParallaxPx: Float = 14f,
    ): GravityTiltTransform {
        val cx = applyDeadband(normX.coerceIn(-1f, 1f), 0.03f)
        val cy = applyDeadband(normY.coerceIn(-1f, 1f), 0.03f)
        val d = depth.coerceIn(0.1f, 3f)
        val rotX = if (cy == 0f) 0f else -cy * maxTiltDeg * min(d, 1.4f)
        val rotY = if (cx == 0f) 0f else cx * maxTiltDeg * min(d, 1.4f)
        return GravityTiltTransform(
            tiltXNorm = cx,
            tiltYNorm = cy,
            rotationXDeg = rotX,
            rotationYDeg = rotY,
            layerOffsetX = cx * maxParallaxPx * d,
            layerOffsetY = cy * maxParallaxPx * d,
        )
    }

    private fun applyDeadband(v: Float, deadband: Float): Float =
        if (abs(v) < deadband) 0f else ((abs(v) - deadband) / (1f - deadband)) * if (v >= 0f) 1f else -1f
}

/**
 * #4 Singing Typography: maps vocal energy + active syllable progress to
 * Google Sans Flex variable axes (wght 1..1000, wdth 25..151, slnt -10..0).
 */
data class SingingFontAxes(
    val weight: Int,
    val width: Float,
    val slant: Float,
    val scaleBoost: Float,
)

object SingingTypeMath {
    fun axesFor(
        vocalEnergy: Float,
        syllableProgress: Float,
        isActive: Boolean,
        baseWeight: Int = 720,
    ): SingingFontAxes {
        if (!isActive) {
            return SingingFontAxes(
                weight = baseWeight.coerceIn(300, 900),
                width = 100f,
                slant = 0f,
                scaleBoost = 1f,
            )
        }
        val v = vocalEnergy.coerceIn(0f, 1f)
        val p = syllableProgress.coerceIn(0f, 1f)
        // Bell envelope across the active syllable peaks in the middle of the vowel.
        val envelope = sin(p * PI).toFloat().coerceIn(0f, 1f)
        val intensity = (v * 0.65f + envelope * 0.35f).coerceIn(0f, 1f)
        val targetWeight = (baseWeight + (intensity * 220f).roundToInt()).coerceIn(400, 1000)
        val targetWidth = (100f + intensity * 18f).coerceIn(95f, 125f)
        val targetSlant = (-intensity * 7.5f).coerceIn(-10f, 0f)
        return SingingFontAxes(
            weight = targetWeight,
            width = targetWidth,
            slant = targetSlant,
            scaleBoost = 1f + intensity * 0.045f,
        )
    }
}

/**
 * #5 Glitch-Cut Transitions: deterministic horizontal slice offsets for
 * RGB-split artwork glitches on skip/seek and vinyl wipe angle for Automix.
 */
data class GlitchSlice(
    val yFraction: Float,
    val heightFraction: Float,
    val offsetXFraction: Float,
    val rgbSplitPx: Float,
)

object GlitchCutMath {
    fun slices(seed: Int, progress: Float, sliceCount: Int = 7): List<GlitchSlice> {
        val p = progress.coerceIn(0f, 1f)
        if (p <= 0.01f || p >= 0.99f) return emptyList()
        // Sharp attack, fast decay envelope
        val energy = sin(p * PI).toFloat() * (1f - p * 0.45f)
        val rnd = kotlin.random.Random(seed + (p * 12f).toInt() * 31)
        return List(sliceCount.coerceIn(1, 14)) { idx ->
            val bandY = idx.toFloat() / sliceCount
            val h = (1f / sliceCount) * (0.55f + rnd.nextFloat() * 0.45f)
            val dir = if (rnd.nextBoolean()) 1f else -1f
            val shift = dir * (0.02f + rnd.nextFloat() * 0.09f) * energy
            GlitchSlice(
                yFraction = bandY,
                heightFraction = h,
                offsetXFraction = shift,
                rgbSplitPx = (4f + rnd.nextFloat() * 14f) * energy,
            )
        }
    }

    fun automixWipeDegrees(blendProgress: Float): Float =
        (blendProgress.coerceIn(0f, 1f) * 360f)
}

// ─────────────────────────────────────────────────────────────────────────────
// World B — Generative appearance
// ─────────────────────────────────────────────────────────────────────────────

enum class EraWorldKind(val label: String, val subtitle: String) {
    EIGHTIES_NEON("80s Neon Grid", "Retro horizon & synthwave pulse"),
    RAIN_ON_GLASS("Rain on Glass", "Storm-streaked quiet melancholy"),
    KINETIC_SUN("Kinetic Sun", "High-energy solar corona"),
    NOCTURNE_AURORA("Nocturne Aurora", "Late-night drifting ribbons"),
    GOLDEN_ARCHIVE("Golden Archive", "Warm analog grain & vinyl horizon"),
}

data class EraWorldSpec(
    val kind: EraWorldKind,
    val seed: Int,
    val primaryHue: Float,
    val secondaryHue: Float,
    val intensity: Float,
)

object EraWorldEngine {
    fun classify(
        title: String,
        subtitle: String = "",
        mode: String = "",
        avgIntensity: Float = 0.5f,
        nightShare: Float = 0.25f,
        createdAtMillis: Long = 0L,
    ): EraWorldSpec {
        val haystack = "$title $subtitle $mode".lowercase(Locale.ROOT)
        val kind = when {
            Regex("\\b(80s|198\\d|synth|retro|vapor|disco|wave)\\b").containsMatchIn(haystack) ->
                EraWorldKind.EIGHTIES_NEON
            Regex("\\b(sad|rain|cry|heartbreak|blue|lonely|melanchol|storm|monsoon)\\b").containsMatchIn(haystack) ->
                EraWorldKind.RAIN_ON_GLASS
            Regex("\\b(workout|gym|run|cardio|hype|pump|beast|power|energy|party|rage)\\b").containsMatchIn(haystack) ||
                avgIntensity >= 0.72f ->
                EraWorldKind.KINETIC_SUN
            Regex("\\b(70s|60s|197\\d|196\\d|classic|vinyl|jazz|soul|acoustic|folk|vintage)\\b").containsMatchIn(haystack) ->
                EraWorldKind.GOLDEN_ARCHIVE
            Regex("\\b(night|midnight|chill|lofi|lo-fi|sleep|ambient|dream|late)\\b").containsMatchIn(haystack) ||
                nightShare >= 0.45f ->
                EraWorldKind.NOCTURNE_AURORA
            else -> {
                val buckets = EraWorldKind.entries
                val hash = (title.hashCode() xor createdAtMillis.toInt()) and 0x7fffffff
                buckets[hash % buckets.size]
            }
        }
        val (h1, h2) = when (kind) {
            EraWorldKind.EIGHTIES_NEON -> 312f to 188f
            EraWorldKind.RAIN_ON_GLASS -> 212f to 238f
            EraWorldKind.KINETIC_SUN -> 24f to 48f
            EraWorldKind.NOCTURNE_AURORA -> 164f to 268f
            EraWorldKind.GOLDEN_ARCHIVE -> 36f to 18f
        }
        return EraWorldSpec(
            kind = kind,
            seed = title.hashCode(),
            primaryHue = h1,
            secondaryHue = h2,
            intensity = avgIntensity.coerceIn(0.2f, 1f),
        )
    }
}

enum class LivingThemePhase(val label: String, val targetHex: String, val blendWeight: Float) {
    DAWN_PAPER("Dawn Paper", "#F2CFA0", 0.34f),
    NOON_VIVID("Noon Vivid", "#00BFA5", 0.22f),
    DUSK_AMBER("Dusk Amber", "#E88B5A", 0.36f),
    NIGHT_GLASS("Night Glass", "#4F7CAC", 0.38f),
    CANDLE_SLEEP("Candlelight Sleep", "#FFB057", 0.62f),
}

object LivingThemeEngine {
    fun phaseFor(hourOfDay: Int, sleepDescentActive: Boolean): LivingThemePhase {
        if (sleepDescentActive) return LivingThemePhase.CANDLE_SLEEP
        val h = ((hourOfDay % 24) + 24) % 24
        return when (h) {
            in 5..8 -> LivingThemePhase.DAWN_PAPER
            in 9..16 -> LivingThemePhase.NOON_VIVID
            in 17..20 -> LivingThemePhase.DUSK_AMBER
            else -> LivingThemePhase.NIGHT_GLASS
        }
    }

    /**
     * Blends [baseSeedHex] toward the time-of-day weather tint while preserving
     * recognizable user accent character.
     */
    fun blendSeedHex(baseSeedHex: String, hourOfDay: Int, sleepDescentActive: Boolean): String {
        val phase = phaseFor(hourOfDay, sleepDescentActive)
        return blendHex(baseSeedHex, phase.targetHex, phase.blendWeight)
    }

    fun blendHex(fromHex: String, toHex: String, fraction: Float): String {
        val f = fraction.coerceIn(0f, 1f)
        val a = parseRgb(fromHex) ?: return toHex
        val b = parseRgb(toHex) ?: return fromHex
        val r = (a[0] + (b[0] - a[0]) * f).roundToInt().coerceIn(0, 255)
        val g = (a[1] + (b[1] - a[1]) * f).roundToInt().coerceIn(0, 255)
        val bl = (a[2] + (b[2] - a[2]) * f).roundToInt().coerceIn(0, 255)
        return String.format(Locale.US, "#%02X%02X%02X", r, g, bl)
    }

    private fun parseRgb(hex: String): IntArray? {
        val clean = hex.trim().removePrefix("#")
        val rgbHex = when (clean.length) {
            6 -> clean
            8 -> clean.substring(2)
            else -> return null
        }
        val v = rgbHex.toIntOrNull(16) ?: return null
        return intArrayOf((v ushr 16) and 0xFF, (v ushr 8) and 0xFF, v and 0xFF)
    }
}

/**
 * #8 Track-to-Theme Alchemy Lab: portable share code + deterministic 21x21
 * finder-patterned QR-style matrix for sharing custom extracted themes.
 */
data class AlchemyThemeCode(val name: String, val hex: String)

object ThemeAlchemyCodec {
    private const val PREFIX = "LWTHEME:"

    fun encode(name: String, hex: String): String {
        val cleanHex = normalizeHex(hex) ?: "#7C4DFF"
        val cleanName = name.trim().replace(":", " ").take(32).ifBlank { "Alchemy" }
        return "$PREFIX$cleanHex:$cleanName"
    }

    fun decode(raw: String): AlchemyThemeCode? {
        val trimmed = raw.trim()
        if (!trimmed.startsWith(PREFIX, ignoreCase = true)) return null
        val body = trimmed.substring(PREFIX.length)
        val colon = body.indexOf(':')
        if (colon <= 0) return null
        val hex = normalizeHex(body.substring(0, colon)) ?: return null
        val name = body.substring(colon + 1).trim().ifBlank { "Imported Alchemy" }
        return AlchemyThemeCode(name = name, hex = hex)
    }

    fun normalizeHex(raw: String): String? {
        val clean = raw.trim().removePrefix("#").uppercase(Locale.US)
        if (clean.length != 6 || clean.any { it !in '0'..'9' && it !in 'A'..'F' }) return null
        return "#$clean"
    }

    /** Builds a 21x21 scannable visual matrix with three QR finder squares. */
    fun matrix(code: String, size: Int = 21): Array<BooleanArray> {
        val grid = Array(size) { BooleanArray(size) }
        fun stampFinder(ox: Int, oy: Int) {
            for (y in 0 until 7) {
                for (x in 0 until 7) {
                    val border = x == 0 || x == 6 || y == 0 || y == 6
                    val center = x in 2..4 && y in 2..4
                    if (oy + y in 0 until size && ox + x in 0 until size) {
                        grid[oy + y][ox + x] = border || center
                    }
                }
            }
        }
        stampFinder(0, 0)
        stampFinder(size - 7, 0)
        stampFinder(0, size - 7)
        val bytes = code.toByteArray(Charsets.UTF_8)
        var bitIdx = 0
        for (y in 0 until size) {
            for (x in 0 until size) {
                val inFinder = (x < 8 && y < 8) || (x >= size - 8 && y < 8) || (x < 8 && y >= size - 8)
                if (!inFinder) {
                    val b = if (bytes.isEmpty()) 0 else bytes[(bitIdx / 8) % bytes.size].toInt()
                    val bit = ((b ushr (bitIdx % 8)) xor (x * 3 + y * 5)) and 1
                    grid[y][x] = bit == 1
                    bitIdx++
                }
            }
        }
        return grid
    }
}

enum class SeasonKind(val id: String, val label: String, val subtitle: String) {
    WINTER_FROST("winter", "Winter Frost", "Frost crystals creeping across glass edges"),
    SPRING_BLOOM("spring", "Spring Bloom", "Soft drifting petals"),
    MONSOON_STREAKS("monsoon", "Monsoon Streaks", "Diagonal rain running down sheets"),
    AUTUMN_EMBER("autumn", "Autumn Ember", "Warm amber leaves in motion"),
    FESTIVAL_CONFETTI("festival", "December Festival", "Warm celebratory confetti grain"),
}

object SeasonalSkinEngine {
    /**
     * Resolves active season from preference id (`"off"`, `"auto"`, or explicit
     * SeasonKind id) and calendar date ([month1Based] 1..12, [dayOfMonth] 1..31).
     */
    fun resolve(preferenceId: String, month1Based: Int, dayOfMonth: Int): SeasonKind? {
        val pref = preferenceId.trim().lowercase(Locale.ROOT)
        if (pref == "off" || pref.isBlank()) return null
        if (pref != "auto") {
            return SeasonKind.entries.firstOrNull { it.id == pref }
        }
        return when (month1Based) {
            12 -> if (dayOfMonth >= 15) SeasonKind.FESTIVAL_CONFETTI else SeasonKind.WINTER_FROST
            1, 2 -> SeasonKind.WINTER_FROST
            3, 4, 5 -> SeasonKind.SPRING_BLOOM
            6, 7, 8, 9 -> SeasonKind.MONSOON_STREAKS
            10, 11 -> SeasonKind.AUTUMN_EMBER
            else -> SeasonKind.WINTER_FROST
        }
    }
}

enum class PlayerHardwareSkin(val id: String, val label: String, val subtitle: String) {
    NONE("off", "Modern Glass", "Clean native sleeve"),
    SEVENTIES_RECEIVER("receiver70s", "'70s Analog Receiver", "Brushed silver faceplate & dual warm VU meters"),
    NINETIES_BOOMBOX("boombox90s", "'90s Street Boombox", "Twin speaker grilles & segmented LED bars"),
    BRUSHED_WALKMAN("walkman", "Brushed Cassette Walkman", "Exposed spinning reels & mechanical deck"),
}

object PlayerHardwareEngine {
    fun resolve(
        preferenceId: String,
        sourceLabel: String,
        trackTitle: String,
        album: String?,
    ): PlayerHardwareSkin {
        val pref = preferenceId.trim().lowercase(Locale.ROOT)
        if (pref == "off") return PlayerHardwareSkin.NONE
        if (pref != "auto") {
            return PlayerHardwareSkin.entries.firstOrNull { it.id == pref } ?: PlayerHardwareSkin.NONE
        }
        val haystack = "$sourceLabel $trackTitle ${album.orEmpty()}".lowercase(Locale.ROOT)
        return when {
            Regex("\\b(70s|197\\d|60s|196\\d|analog|receiver|vinyl|jazz|soul)\\b").containsMatchIn(haystack) ->
                PlayerHardwareSkin.SEVENTIES_RECEIVER
            Regex("\\b(90s|199\\d|boombox|hip.?hop|rap|grunge|rave)\\b").containsMatchIn(haystack) ->
                PlayerHardwareSkin.NINETIES_BOOMBOX
            Regex("\\b(80s|198\\d|walkman|cassette|tape|synth|retro)\\b").containsMatchIn(haystack) ->
                PlayerHardwareSkin.BRUSHED_WALKMAN
            else -> PlayerHardwareSkin.NONE
        }
    }

    /** Converts linear 0..1 audio level into analog VU meter needle fraction 0..1. */
    fun vuNeedleFraction(level: Float): Float =
        (kotlin.math.sqrt(level.coerceIn(0f, 1f))).coerceIn(0f, 1f)
}

// ─────────────────────────────────────────────────────────────────────────────
// World C — Spatial & dimensional
// ─────────────────────────────────────────────────────────────────────────────

object CoverWallMath {
    /** Depth layer (0 = near, 1 = mid, 2 = far) parallax multiplier & scale. */
    fun parallaxSpeedForColumn(column: Int): Float = when (((column % 3) + 3) % 3) {
        0 -> 1.15f
        1 -> 0.96f
        else -> 0.80f
    }

    fun scaleForColumn(column: Int, pullProgress: Float = 0f): Float {
        val base = when (((column % 3) + 3) % 3) {
            0 -> 1.03f
            1 -> 0.98f
            else -> 0.93f
        }
        return base + pullProgress.coerceIn(0f, 1f) * 0.22f
    }
}

data class ConstellationStar(
    val id: String,
    val artist: String,
    val xNorm: Float,
    val yNorm: Float,
    val magnitude: Float, // 0..1 from playCount
    val warmth: Float, // 0..1 from intensity
    val trackCount: Int,
    val topTracks: List<TrackStat>,
)

data class ConstellationLink(
    val fromIndex: Int,
    val toIndex: Int,
    val playlistTitle: String,
)

data class TasteSky(
    val stars: List<ConstellationStar>,
    val links: List<ConstellationLink>,
)

object ConstellationEngine {
    fun buildSky(
        stats: List<TrackStat>,
        intensities: Map<String, Float>,
        playlistArtistGroups: List<Pair<String, List<String>>> = emptyList(),
        maxStars: Int = 42,
    ): TasteSky {
        if (stats.isEmpty()) return TasteSky(emptyList(), emptyList())
        val byArtist = stats.groupBy { it.artist.trim().ifBlank { "Unknown Artist" } }
            .entries
            .sortedByDescending { (_, list) -> list.sumOf { it.playCount } }
            .take(maxStars)
        val maxPlays = byArtist.maxOfOrNull { (_, list) -> list.sumOf { it.playCount } }?.coerceAtLeast(1L) ?: 1L
        val stars = byArtist.mapIndexed { idx, (artist, tracks) ->
            val plays = tracks.sumOf { it.playCount }
            val mag = (plays.toFloat() / maxPlays.toFloat()).coerceIn(0.15f, 1f)
            val avgInt = tracks.mapNotNull { intensities[it.trackKey] }.average().takeIf { !it.isNaN() }?.toFloat() ?: 0.5f
            val h = artist.lowercase(Locale.ROOT).hashCode() and 0x7fffffff
            // Golden-angle spiral + deterministic jitter keeps sky organic and collision-light.
            val angle = idx * 2.3999632f + (h % 100) * 0.003f
            val radius = 0.08f + 0.39f * kotlin.math.sqrt((idx + 1f) / max(1, byArtist.size).toFloat())
            val x = (0.5f + cos(angle) * radius).coerceIn(0.07f, 0.93f)
            val y = (0.5f + sin(angle) * radius).coerceIn(0.08f, 0.92f)
            ConstellationStar(
                id = artist.lowercase(Locale.ROOT),
                artist = artist,
                xNorm = x,
                yNorm = y,
                magnitude = mag,
                warmth = avgInt,
                trackCount = tracks.size,
                topTracks = tracks.sortedByDescending { it.playCount }.take(12),
            )
        }
        val starIndexByArtist = stars.withIndex().associate { it.value.id to it.index }
        val links = mutableListOf<ConstellationLink>()
        for ((plTitle, artists) in playlistArtistGroups) {
            val indices = artists.mapNotNull { starIndexByArtist[it.trim().lowercase(Locale.ROOT)] }.distinct()
            for (i in 0 until indices.size - 1) {
                links += ConstellationLink(indices[i], indices[i + 1], plTitle)
            }
        }
        return TasteSky(stars = stars, links = links)
    }
}

enum class PocketCommand(val label: String) {
    LIKE("Like"),
    CAST("Cast"),
    QUEUE("Queue"),
    SLEEP("Sleep"),
}

object PocketUniverseMath {
    fun resolveCommand(dx: Float, dy: Float, activationRadiusPx: Float): PocketCommand? {
        val dist = hypot(dx, dy)
        if (dist < activationRadiusPx) return null
        val angleDeg = ((Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())) + 360.0) % 360.0).toFloat()
        // 4 quadrants: Up (225..315) = Like, Right (315..45) = Queue, Down (45..135) = Sleep, Left (135..225) = Cast
        return when {
            angleDeg in 225f..315f -> PocketCommand.LIKE
            angleDeg >= 315f || angleDeg < 45f -> PocketCommand.QUEUE
            angleDeg in 45f..135f -> PocketCommand.SLEEP
            else -> PocketCommand.CAST
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Artwork & Appearance Features — Frame Styles, 4-Tone Palettes & Mood Filters
// ─────────────────────────────────────────────────────────────────────────────

enum class CoverFrameStyle(val id: String, val label: String, val subtitle: String) {
    CLEAN_GLASS("clean_glass", "Liquid Glass", "Crisp unobstructed cover with subtle reactive rim sheen"),
    VINYL_PEEK("vinyl_peek", "Vinyl Peek", "Rotating grooved vinyl disc sliding behind your cover art"),
    JEWEL_CASE("jewel_case", "Jewel Case", "Translucent acrylic CD hinge & diagonal specular reflection"),
    POLAROID_GALLERY("polaroid_gallery", "Gallery Print", "Archival matte print frame with title, artist & audio spec"),
    AMBIENT_RIM("ambient_rim", "Neon Halo", "Luminous multi-ring reactive cover aura"),
    SEVENTIES_RECEIVER("receiver70s", "'70s Analog Deck", "Brushed silver faceplate & dual VU meters framing art"),
    NINETIES_BOOMBOX("boombox90s", "'90s Boombox", "Twin speaker grilles & segmented LED spectrum meters"),
    BRUSHED_WALKMAN("walkman", "Cassette Walkman", "Exposed tape transport window alongside album cover"),
    ;

    companion object {
        fun fromId(id: String?): CoverFrameStyle =
            entries.firstOrNull { it.id == id?.trim()?.lowercase(Locale.ROOT) } ?: CLEAN_GLASS
    }
}

enum class CoverMoodFilter(val id: String, val label: String) {
    ALL("all", "All"),
    NEON("neon", "Neon & Synth"),
    NOCTURNE("nocturne", "Nocturne"),
    GOLDEN("golden", "Warm Gold"),
    MONSOON("monsoon", "Cool Blue"),
    ENERGETIC("energetic", "High Energy"),
}

data class CoverPalette(
    val vibrantHex: String,
    val deepHex: String,
    val mutedHex: String,
    val rimGlowHex: String,
    val hueDeg: Float,
)

object CoverPaletteMath {
    /**
     * Generates a cohesive 4-tone swatch palette (`vibrant`, `deep`, `muted`, `rimGlow`)
     * from a primary seed hex (either from real Bitmap `Palette` extraction or a
     * deterministic seed derived from track identity).
     */
    fun buildFromSeed(seedHex: String): CoverPalette {
        val (h, s, l) = hexToHsl(seedHex)
        val vibH = h
        val vibS = max(s, 0.72f).coerceIn(0.45f, 0.96f)
        val vibL = l.coerceIn(0.46f, 0.62f)
        val deepH = (h + 14f) % 360f
        val mutedH = (h + 332f) % 360f
        val rimH = (h + 36f) % 360f
        return CoverPalette(
            vibrantHex = hslToHex(vibH, vibS, vibL),
            deepHex = hslToHex(deepH, (vibS * 0.65f).coerceIn(0.25f, 0.75f), 0.16f),
            mutedHex = hslToHex(mutedH, (vibS * 0.45f).coerceIn(0.20f, 0.55f), 0.44f),
            rimGlowHex = hslToHex(rimH, min(0.98f, vibS + 0.12f), 0.70f),
            hueDeg = h,
        )
    }

    /** Deterministic rich palette seed for any track/album before bitmap decode completes. */
    fun fallbackSeedHex(title: String, artist: String): String {
        val hash = ((title.lowercase(Locale.ROOT).hashCode() * 31) xor artist.lowercase(Locale.ROOT).hashCode()) and 0x7fffffff
        val hue = (hash % 360).toFloat()
        val sat = 0.66f + ((hash ushr 9) % 24) / 100f
        val lit = 0.50f + ((hash ushr 15) % 12) / 100f
        return hslToHex(hue, sat, lit)
    }

    fun matchesMood(hueDeg: Float, intensity: Float, filter: CoverMoodFilter): Boolean = when (filter) {
        CoverMoodFilter.ALL -> true
        CoverMoodFilter.NEON -> hueDeg in 265f..355f || hueDeg in 175f..210f
        CoverMoodFilter.NOCTURNE -> hueDeg in 205f..275f || intensity < 0.42f
        CoverMoodFilter.GOLDEN -> hueDeg in 18f..62f
        CoverMoodFilter.MONSOON -> hueDeg in 165f..235f
        CoverMoodFilter.ENERGETIC -> intensity >= 0.65f || hueDeg in 0f..35f
    }

    fun hexToHsl(hex: String): Triple<Float, Float, Float> {
        val clean = hex.trim().removePrefix("#")
        val rgb = when (clean.length) {
            6 -> clean
            8 -> clean.substring(2)
            else -> "7C4DFF"
        }.toIntOrNull(16) ?: 0x7C4DFF
        val r = ((rgb ushr 16) and 0xFF) / 255f
        val g = ((rgb ushr 8) and 0xFF) / 255f
        val b = (rgb and 0xFF) / 255f
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val l = (maxC + minC) / 2f
        val d = maxC - minC
        if (d < 1e-4f) return Triple(0f, 0f, l)
        val s = if (l > 0.5f) d / (2f - maxC - minC) else d / (maxC + minC)
        val hRaw = when (maxC) {
            r -> ((g - b) / d) + (if (g < b) 6f else 0f)
            g -> ((b - r) / d) + 2f
            else -> ((r - g) / d) + 4f
        }
        val h = ((hRaw * 60f) % 360f + 360f) % 360f
        return Triple(h, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
    }

    fun hslToHex(hueDeg: Float, sat: Float, lit: Float): String {
        val h = ((hueDeg % 360f) + 360f) % 360f
        val s = sat.coerceIn(0f, 1f)
        val l = lit.coerceIn(0f, 1f)
        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs(((h / 60f) % 2f) - 1f))
        val m = l - c / 2f
        val (rp, gp, bp) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val r = ((rp + m) * 255f).roundToInt().coerceIn(0, 255)
        val g = ((gp + m) * 255f).roundToInt().coerceIn(0, 255)
        val b = ((bp + m) * 255f).roundToInt().coerceIn(0, 255)
        return String.format(Locale.US, "#%02X%02X%02X", r, g, b)
    }
}
