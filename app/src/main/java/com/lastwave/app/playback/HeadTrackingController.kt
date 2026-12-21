package com.lastwave.app.playback

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioManager
import android.media.Spatializer
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/**
 * Pure yaw-smoothing & recenter helper for head tracking.
 */
internal object HeadTrackingMath {
    fun smoothYawDeg(currentYaw: Float, targetYaw: Float, damping: Float): Float {
        val alpha = (1f - damping.coerceIn(0f, 0.96f)).coerceIn(0.04f, 1f)
        var delta = targetYaw - currentYaw
        while (delta > 180f) delta -= 360f
        while (delta < -180f) delta += 360f
        val next = currentYaw + delta * alpha
        return if (abs(next) < 0.05f) 0f else next
    }
}

/**
 * Integrates Android rotation sensors and Android 13+ [Spatializer] detection.
 * Feeds quaternions lock-free into [NativeAudioEngine] and exposes system
 * spatial audio state so we never double-spatialize.
 */
@Singleton
class HeadTrackingController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val nativeAudioEngine: NativeAudioEngine,
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val _isTrackingActive = MutableStateFlow(false)
    val isTrackingActive: StateFlow<Boolean> = _isTrackingActive.asStateFlow()

    private val _systemSpatialAudioActive = MutableStateFlow(false)
    val systemSpatialAudioActive: StateFlow<Boolean> = _systemSpatialAudioActive.asStateFlow()

    private val quat = FloatArray(4)

    fun refreshSystemSpatialStatus(): Boolean {
        val active = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                val sp = audioManager?.spatializer
                sp != null &&
                    sp.immersiveAudioLevel != Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_NONE &&
                    sp.isEnabled &&
                    sp.isAvailable
            }.getOrDefault(false)
        } else {
            false
        }
        _systemSpatialAudioActive.value = active
        return active
    }

    fun isSensorAvailable(): Boolean {
        val sm = sensorManager ?: return false
        return sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) != null ||
            sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) != null
    }

    fun startTracking(): Boolean {
        if (_isTrackingActive.value) return true
        val sm = sensorManager ?: return false
        val sensor = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: return false
        val registered = runCatching {
            sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
        }.getOrDefault(false)
        _isTrackingActive.value = registered
        return registered
    }

    fun stopTracking() {
        if (!_isTrackingActive.value) return
        runCatching { sensorManager?.unregisterListener(this) }
        _isTrackingActive.value = false
    }

    fun recenter() {
        nativeAudioEngine.triggerSpatialRecenter()
    }

    override fun onSensorChanged(event: SensorEvent?) {
        val values = event?.values ?: return
        if (values.size < 3) return
        SensorManager.getQuaternionFromVector(quat, values)
        nativeAudioEngine.setSpatialHeadPose(quat[0], quat[1], quat[2], quat[3])
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
