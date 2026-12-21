package com.lastwave.wear.sync

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.lastwave.core.sync.WearHeartRate
import com.lastwave.core.sync.WearableProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.sqrt

/**
 * Publishes watch heart-rate to the phone (Otherworldly 2.2/4.1/4.2).
 * TYPE_HEART_BEAT RR intervals, when the watch exposes them, become a real
 * RMSSD; watches with BPM-only sensors publish hrv=null and the phone says
 * "no HRV signal" instead of inventing one. Needs BODY_SENSORS — requested
 * from the watch activity; without it this stays silent by design.
 */
class HeartRatePublisher(private val context: Context) : SensorEventListener {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val prefs = context.getSharedPreferences("otherworldly_body", Context.MODE_PRIVATE)

    private var lastPublishMs = 0L
    private var lastBpm = 0
    private val rrIntervals = ArrayDeque<Float>()
    private var started = false

    fun start() {
        if (started || activeInstance != null) return
        if (ContextCompatCheck.hasBodySensors(context) == false) return
        activeInstance = this
        val hr = sensorManager?.getDefaultSensor(Sensor.TYPE_HEART_RATE) ?: return
        sensorManager.registerListener(this, hr, SensorManager.SENSOR_DELAY_NORMAL)
        sensorManager.getDefaultSensor(Sensor.TYPE_HEART_BEAT)?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
        started = true
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_HEART_RATE -> {
                val bpm = event.values.firstOrNull()?.toInt() ?: 0
                if (bpm in 30..220) lastBpm = bpm
            }
            Sensor.TYPE_HEART_BEAT -> {
                val rr = event.values.firstOrNull() ?: 0f
                if (rr in 250f..2000f) {
                    rrIntervals.addLast(rr)
                    while (rrIntervals.size > 20) rrIntervals.removeFirst()
                }
            }
        }
        val now = SystemClock.elapsedRealtime()
        if (now - lastPublishMs < PUBLISH_INTERVAL_MS || lastBpm <= 0) return
        lastPublishMs = now
        publish()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun publish() {
        val resting = prefs.getInt("resting_bpm", 0).let { stored ->
            val updated = if (stored == 0 || lastBpm < stored) lastBpm else stored
            prefs.edit().putInt("resting_bpm", updated).apply()
            updated
        }
        val payload = WearHeartRate(
            bpm = lastBpm,
            hrvRmssdMs = rmssd(),
            restingBpm = resting,
            timestamp = System.currentTimeMillis(),
        )
        scope.launch {
            runCatching {
                val request = PutDataMapRequest.create(WearableProtocol.PATH_HEART_RATE).apply {
                    dataMap.putString("json", json.encodeToString(payload))
                    dataMap.putLong("ts", System.currentTimeMillis())
                }.asPutDataRequest().setUrgent()
                Wearable.getDataClient(context.applicationContext).putDataItem(request).await()
            }
        }
    }

    private fun rmssd(): Float? {
        if (rrIntervals.size < 3) return null
        var sum = 0.0
        for (i in 1 until rrIntervals.size) {
            val d = (rrIntervals[i] - rrIntervals[i - 1]).toDouble()
            sum += d * d
        }
        return sqrt(sum / (rrIntervals.size - 1)).toFloat()
    }

    private object ContextCompatCheck {
        fun hasBodySensors(context: Context): Boolean =
            context.checkSelfPermission(Manifest.permission.BODY_SENSORS) == PackageManager.PERMISSION_GRANTED
    }

    companion object {
        private const val PUBLISH_INTERVAL_MS = 4_000L

        @Volatile private var activeInstance: HeartRatePublisher? = null
    }
}
