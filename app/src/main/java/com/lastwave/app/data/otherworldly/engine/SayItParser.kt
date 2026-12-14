package com.lastwave.app.data.otherworldly.engine

import java.util.Locale

/** Constraints Say-It DJ (2.4) extracts from one spoken sentence. */
data class SayItConstraints(
    val energyDirection: EnergyDirection = EnergyDirection.ANY,
    val energyLevel: Float? = null, // 0..1 when the user names one ("low energy", "full energy")
    val tempo: TempoClass = TempoClass.ANY, // FAST / SLOW named explicitly
    val excludedMoods: Set<String> = emptySet(),
    val vocalGainDb: Double? = null, // "vocals half" -> negative midrange overlay
    val instrumentalBias: Boolean = false,
    val rawText: String = "",
) {
    enum class EnergyDirection { ANY, CLIMBING, FALLING, STEADY }
    enum class TempoClass { ANY, FAST, SLOW }
}

/** Whisper Control (9.2) commands. Parsing only — acting lives in the controller. */
enum class WhisperCommand { NEXT, PREVIOUS, PAUSE, RESUME, VOLUME_UP, VOLUME_DOWN, NONE }

object SayItParser {

    private val SAD = listOf("sad", "depressing", "down", "cry", "gloomy", "melancholy", "blue", "heartbreak")
    private val HAPPY = listOf("happy", "cheerful", "upbeat", "joyful", "sunny")

    fun parse(raw: String): SayItConstraints {
        val text = raw.lowercase(Locale.ROOT)
        if (text.isBlank()) return SayItConstraints(rawText = raw)

        val direction = when {
            containsAny(text, "climbing", "rising", "building", "energy up", "pick up", "more energy") -> SayItConstraints.EnergyDirection.CLIMBING
            containsAny(text, "falling", "winding down", "wind down", "calming", "lower energy", "bring it down") -> SayItConstraints.EnergyDirection.FALLING
            containsAny(text, "steady", "stay", "keep the energy", "same energy") -> SayItConstraints.EnergyDirection.STEADY
            else -> SayItConstraints.EnergyDirection.ANY
        }
        val level = when {
            containsAny(text, "full energy", "maximum energy", "all out", "high energy") -> 0.92f
            containsAny(text, "low energy", "chill", "mellow", "gentle") -> 0.22f
            containsAny(text, "medium energy", "moderate") -> 0.55f
            else -> null
        }
        val tempo = when {
            containsAny(text, "fast", "quick", "racing", "speed up") -> SayItConstraints.TempoClass.FAST
            containsAny(text, "slow", "slower", "unhurried") -> SayItConstraints.TempoClass.SLOW
            else -> SayItConstraints.TempoClass.ANY
        }
        val excluded = mutableSetOf<String>()
        if (containsAny(text, "nothing sad", "no sad", "not sad", "cheerful only", "keep it happy")) excluded += "sad"
        if (containsAny(text, "nothing happy", "no happy", "not cheerful")) excluded += "happy"
        if (containsAny(text, "no lyrics", "instrumental only")) excluded += "lyrics"

        val vocal = when {
            containsAny(text, "vocals half", "vocals down", "voice down", "less vocal", "quieter vocals") -> -4.0
            containsAny(text, "vocals up", "voice up", "more vocal", "louder vocals", "front the voice") -> 3.0
            else -> null
        }
        return SayItConstraints(
            energyDirection = direction,
            energyLevel = level,
            tempo = tempo,
            excludedMoods = excluded,
            vocalGainDb = vocal,
            instrumentalBias = "instrumental" in text,
            rawText = raw,
        )
    }

    fun parseWhisper(raw: String): WhisperCommand {
        val text = raw.lowercase(Locale.ROOT).trim()
        if (text.isBlank()) return WhisperCommand.NONE
        return when {
            containsAny(text, "next", "skip", "following") -> WhisperCommand.NEXT
            containsAny(text, "previous", "back", "last song") -> WhisperCommand.PREVIOUS
            containsAny(text, "pause", "stop") -> WhisperCommand.PAUSE
            containsAny(text, "resume", "play", "continue") -> WhisperCommand.RESUME
            containsAny(text, "louder", "volume up", "turn up", "softer please no louder") -> WhisperCommand.VOLUME_UP
            containsAny(text, "softer", "quieter", "volume down", "turn down") -> WhisperCommand.VOLUME_DOWN
            else -> WhisperCommand.NONE
        }
    }

    private fun containsAny(text: String, vararg needles: String): Boolean = needles.any { it in text }
}
