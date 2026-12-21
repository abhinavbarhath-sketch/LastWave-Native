package com.lastwave.app.playback.spatial

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.lastwave.app.playback.NativeAudioEngine

enum class HeadTrackerStatus(val label: String) {
    IDLE("Idle"),
    ACTIVE("Active"),
    UNAVAILABLE("Unavailable"),
}

class HeadTrackingController(
    context: Context,
    private val nativeAudioEngine: NativeAudioEngine,
) : SensorEventListener {

    private val sensorManager = context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val rotationSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    private var registered = false
    private val quatBuf = FloatArray(4)

    fun availabilityStatus(enabled: Boolean): HeadTrackerStatus = when {
        rotationSensor == null -> HeadTrackerStatus.UNAVAILABLE
        enabled && registered -> HeadTrackerStatus.ACTIVE
        else -> HeadTrackerStatus.IDLE
    }

    fun setActive(enabled: Boolean): HeadTrackerStatus {
        val sensor = rotationSensor ?: return HeadTrackerStatus.UNAVAILABLE
        val sm = sensorManager ?: return HeadTrackerStatus.UNAVAILABLE
        if (enabled && !registered) {
            registered = sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
        } else if (!enabled && registered) {
            sm.unregisterListener(this)
            registered = false
        }
        return availabilityStatus(enabled)
    }

    fun recenter() {
        nativeAudioEngine.triggerSpatialRecenter()
    }

    fun release() {
        if (registered) {
            runCatching { sensorManager?.unregisterListener(this) }
            registered = false
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        val values = event?.values ?: return
        if (values.size < 3) return
        SensorManager.getQuaternionFromVector(quatBuf, values)
        nativeAudioEngine.setSpatialHeadPose(quatBuf[0], quatBuf[1], quatBuf[2], quatBuf[3])
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
