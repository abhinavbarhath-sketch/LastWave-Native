package com.lastwave.app.ui.player.obsidian

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToInt

data class HearingCheckSnapshot(
    val remainingSafeLabel: String,
    val shortPillLabel: String,
    val safeFraction: Float,
    val isSafe: Boolean,
    val estimatedSplDb: Int,
    val dailyDosePercent: Int,
    val deviceTypeLabel: String,
    val volumePercent: Int,
    val advice: String,
)

/**
 * Estimates real-time listening SPL and tracks WHO/NIOSH daily safe exposure
 * in SharedPreferences per calendar day.
 */
object HearingCheckEngine {
    private const val PREFS_NAME = "lastwave_hearing_check"
    private const val KEY_DAY = "dose_day"
    private const val KEY_DOSE_FRACTION = "dose_fraction"

    // NIOSH 85 dBA = 8 hours reference with 3 dB exchange rate.
    private const val REF_SPL_DB = 85.0
    private const val REF_HOURS = 8.0

    fun recordListeningTick(context: Context, elapsedMs: Long, isPlaying: Boolean): HearingCheckSnapshot {
        val snap = inspectCurrent(context)
        if (!isPlaying || elapsedMs <= 0L) return snap

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val today = todayKey()
        val savedDay = prefs.getString(KEY_DAY, null)
        val currentDose = if (savedDay == today) prefs.getFloat(KEY_DOSE_FRACTION, 0f) else 0f

        val allowedHours = allowedHoursForSpl(snap.estimatedSplDb.toDouble())
        val tickHours = elapsedMs.toDouble() / 3_600_000.0
        val addedDose = (tickHours / allowedHours).toFloat().coerceAtLeast(0f)
        val nextDose = (currentDose + addedDose).coerceIn(0f, 2.0f)

        prefs.edit()
            .putString(KEY_DAY, today)
            .putFloat(KEY_DOSE_FRACTION, nextDose)
            .apply()

        return buildSnapshot(
            volumePercent = snap.volumePercent,
            estimatedSplDb = snap.estimatedSplDb,
            deviceTypeLabel = snap.deviceTypeLabel,
            doseFraction = nextDose,
        )
    }

    fun inspectCurrent(context: Context): HearingCheckSnapshot {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val maxVol = am?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 15
        val curVol = am?.getStreamVolume(AudioManager.STREAM_MUSIC)?.coerceIn(0, maxVol) ?: (maxVol / 2)
        val volumeFrac = curVol.toFloat() / maxVol.toFloat()
        val volumePercent = (volumeFrac * 100f).roundToInt()

        val deviceLabel = detectOutputDeviceLabel(am)
        // Conservative SPL mapping: 52 dB at very low volume up to ~100 dB at 100% on headphones.
        val baseCeiling = when (deviceLabel) {
            "Speaker" -> 88.0
            "USB DAC" -> 98.0
            "Wired Headphones" -> 98.0
            else -> 95.0
        }
        val estimatedSpl = (52.0 + volumeFrac * (baseCeiling - 52.0)).roundToInt()

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val today = todayKey()
        val dose = if (prefs.getString(KEY_DAY, null) == today) {
            prefs.getFloat(KEY_DOSE_FRACTION, 0f)
        } else {
            0f
        }
        return buildSnapshot(volumePercent, estimatedSpl, deviceLabel, dose)
    }

    fun resetTodayDose(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_DAY, todayKey())
            .putFloat(KEY_DOSE_FRACTION, 0f)
            .apply()
    }

    private fun buildSnapshot(
        volumePercent: Int,
        estimatedSplDb: Int,
        deviceTypeLabel: String,
        doseFraction: Float,
    ): HearingCheckSnapshot {
        val remainingDose = (1f - doseFraction).coerceIn(0f, 1f)
        val allowedHoursAtCurrent = allowedHoursForSpl(estimatedSplDb.toDouble()).coerceAtMost(24.0)
        val remainingHours = (remainingDose * allowedHoursAtCurrent).coerceIn(0.0, 24.0)
        val totalMinutes = (remainingHours * 60.0).roundToInt()
        val hrs = totalMinutes / 60
        val mins = totalMinutes % 60

        val remainingLabel = when {
            totalMinutes <= 0 -> "Take a break"
            hrs > 0 && mins > 0 -> "${hrs}h ${mins}m left"
            hrs > 0 -> "${hrs}h left"
            else -> "${mins}m left"
        }
        val shortPill = when {
            totalMinutes <= 0 -> "Rest Ears"
            hrs > 0 -> "Ears Safe ${hrs}h"
            else -> "Ears Safe ${mins}m"
        }
        val isSafe = doseFraction < 0.75f && estimatedSplDb < 88
        val advice = when {
            totalMinutes <= 0 -> "Daily sound budget reached. Lower volume or rest your ears."
            estimatedSplDb >= 90 -> "Loud playback — turning down 1–2 notches extends safe time."
            doseFraction >= 0.70f -> "Getting close to today's limit. Keep volume gentle."
            else -> "Volume looks comfortable for long listening."
        }
        return HearingCheckSnapshot(
            remainingSafeLabel = remainingLabel,
            shortPillLabel = shortPill,
            safeFraction = remainingDose,
            isSafe = isSafe,
            estimatedSplDb = estimatedSplDb,
            dailyDosePercent = (doseFraction * 100f).roundToInt().coerceAtLeast(0),
            deviceTypeLabel = deviceTypeLabel,
            volumePercent = volumePercent,
            advice = advice,
        )
    }

    private fun allowedHoursForSpl(splDb: Double): Double {
        if (splDb <= 70.0) return 24.0
        val exponent = (REF_SPL_DB - splDb) / 3.0
        return (REF_HOURS * 2.0.pow(exponent)).coerceIn(0.05, 24.0)
    }

    private fun detectOutputDeviceLabel(am: AudioManager?): String {
        if (am == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return "Headphones"
        val devices = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return when {
            devices.any { it.type == AudioDeviceInfo.TYPE_USB_DEVICE || it.type == AudioDeviceInfo.TYPE_USB_HEADSET } -> "USB DAC"
            devices.any { it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET || it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES } -> "Wired Headphones"
            devices.any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET } -> "Bluetooth"
            else -> "Speaker"
        }
    }

    private fun todayKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
}
