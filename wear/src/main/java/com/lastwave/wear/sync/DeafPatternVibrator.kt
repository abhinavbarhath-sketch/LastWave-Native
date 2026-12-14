package com.lastwave.wear.sync

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import com.lastwave.core.sync.WearBodyConfig
import com.lastwave.core.sync.WearableProtocol
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt

/**
 * DEAF-FIRST watch actuator (4.4): the phone sends tempo + phase, the watch
 * runs the beat pattern locally so Data Layer latency never lands a thump
 * late. Bass beats are double-pulses; with infrasound on, every fourth beat
 * becomes a longer deep pulse. Stops the moment the phone disables it.
 */
class DeafPatternVibrator(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }
    private val vibrator: Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }

    private val thread = HandlerThread("LastWave-DeafPatterns").apply { start() }
    private val handler = Handler(thread.looper)
    private val token = Any()

    @Volatile private var config: WearBodyConfig? = null
    @Volatile private var beatCount = 0

    private val listener = Wearable.getDataClient(context.applicationContext)
        .let { com.google.android.gms.wearable.DataClient.OnDataChangedListener { events: DataEventBuffer ->
            for (event in events) {
                if (event.type == DataEvent.TYPE_CHANGED && event.dataItem.uri.path == WearableProtocol.PATH_BODY_CONFIG) {
                    val raw = DataMapItem.fromDataItem(event.dataItem).dataMap.getString("json") ?: continue
                    val next = runCatching { json.decodeFromString<WearBodyConfig>(raw) }.getOrNull() ?: continue
                    applyConfig(next)
                }
            }
        } }

    fun start() {
        runCatching { Wearable.getDataClient(context.applicationContext).addListener(listener) }
    }

    private fun applyConfig(next: WearBodyConfig) {
        val wasEnabled = config?.deafFirstEnabled == true || config?.infrasoundEnabled == true
        config = next
        val nowEnabled = next.deafFirstEnabled || next.infrasoundEnabled
        handler.removeCallbacksAndMessages(token)
        if (!nowEnabled) {
            if (wasEnabled) runCatching { vibrator?.cancel() }
            return
        }
        scheduleNext(next, SystemClock.elapsedRealtime())
    }

    private fun scheduleNext(cfg: WearBodyConfig, fromUptime: Long) {
        val intervalMs = (60_000f / cfg.patternBpm.coerceIn(40f, 220f)).toLong().coerceAtLeast(200L)
        val fireAt = fromUptime + intervalMs
        handler.postAtTime({
            val live = config ?: return@postAtTime
            if (!live.deafFirstEnabled && !live.infrasoundEnabled) return@postAtTime
            beatCount++
            val deep = live.infrasoundEnabled && beatCount % 4 == 0
            firePulse(live, deep)
            scheduleNext(live, SystemClock.elapsedRealtime())
        }, token, fireAt)
    }

    private fun firePulse(cfg: WearBodyConfig, deep: Boolean) {
        val vib = vibrator ?: return
        val peak = (45 + (cfg.intensity.coerceIn(0f, 1f) * 200f)).roundToInt().coerceIn(45, 255)
        runCatching {
            if (vib.hasAmplitudeControl()) {
                val effect = if (deep) {
                    VibrationEffect.createWaveform(longArrayOf(30, 160), intArrayOf(peak, peak), -1)
                } else {
                    VibrationEffect.createWaveform(longArrayOf(28, 26), intArrayOf(peak, (peak * 0.4f).toInt().coerceAtLeast(1)), -1)
                }
                vib.vibrate(effect)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                vib.vibrate(VibrationEffect.createPredefined(if (deep) VibrationEffect.EFFECT_HEAVY_CLICK else VibrationEffect.EFFECT_CLICK))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(if (deep) 160L else 45L)
            }
        }
    }
}
