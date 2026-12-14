package com.lastwave.app.data.otherworldly.engine

import java.util.Calendar
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Place-Locked Drops (5.2) + City Soundtrack (6.3): a song sealed to a
 * place/time. Pure geo + window checks; the location listener lives in the
 * controller. Haversine because capsules are metres across, not meridians.
 */
data class PlaceCapsule(
    val id: String,
    val label: String,
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Float = 150f,
    val startHour: Int = -1, // -1 = any hour
    val endHour: Int = -1,
    val trackKey: String = "",
    val title: String = "",
    val artist: String = "",
)

object GeoMath {
    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 2 * r * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    fun isInside(capsule: PlaceCapsule, latitude: Double, longitude: Double, nowMs: Long): Boolean {
        if (distanceMeters(latitude, longitude, capsule.latitude, capsule.longitude) > capsule.radiusMeters) return false
        if (capsule.startHour < 0 || capsule.endHour < 0) return true
        val hour = Calendar.getInstance().apply { timeInMillis = nowMs }.get(Calendar.HOUR_OF_DAY)
        return if (capsule.startHour <= capsule.endHour) hour in capsule.startHour until capsule.endHour
        else hour >= capsule.startHour || hour < capsule.endHour // window wraps midnight
    }
}

/**
 * Scene-Reading DJ (6.4), honest half: camera light + motion only. Crowd and
 * scene classification need a vision model (catalog-gated); mean luminance
 * and frame difference are real signals today and already separate a dark
 * café from a bright gym class.
 */
object SceneMath {

    data class Reading(
        val meanLuma: Float, // 0..1
        val motion: Float, // 0..1 frame-to-frame change
        val suggestedTempoBpm: Int,
        val suggestedEnergy: Float,
        val label: String,
    )

    fun read(currentLuma: FloatArray, previousLuma: FloatArray?): Reading {
        val mean = if (currentLuma.isEmpty()) 0.5f else currentLuma.average().toFloat().coerceIn(0f, 1f)
        val motion = if (previousLuma == null || previousLuma.size != currentLuma.size || currentLuma.isEmpty()) 0f
        else {
            var sum = 0.0
            for (i in currentLuma.indices) sum += kotlin.math.abs(currentLuma[i] - previousLuma[i])
            (sum / currentLuma.size).toFloat().coerceIn(0f, 1f)
        }
        // Bright + moving reads active; dark + still reads calm. Deliberately
        // crude: it steers tempo, it does not claim to know the room.
        val activity = (mean * 0.45f + motion * 3.2f).coerceIn(0f, 1f)
        val bpm = (72 + activity * 56).toInt().coerceIn(70, 130)
        val label = when {
            activity > 0.66f -> "Bright & moving — lift the tempo"
            activity > 0.38f -> "Gently active — steady groove"
            else -> "Dim & still — slow it down"
        }
        return Reading(mean, motion, bpm, activity, label)
    }

    /** Downsamples packed ARGB pixels to luma values 0..1 (stride-sampled). */
    fun lumaFromArgb(pixels: IntArray, stride: Int = 16): FloatArray {
        val step = stride.coerceAtLeast(1)
        val out = ArrayList<Float>(pixels.size / step + 1)
        var i = 0
        while (i < pixels.size) {
            val p = pixels[i]
            val r = (p shr 16) and 0xFF; val g = (p shr 8) and 0xFF; val b = p and 0xFF
            out += (0.2126f * r + 0.7152f * g + 0.0722f * b) / 255f
            i += step
        }
        return out.toFloatArray()
    }
}
