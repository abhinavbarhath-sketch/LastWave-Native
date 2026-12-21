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
import kotlin.math.atan2
import kotlin.math.sqrt

/** Pure yaw-smoothing & recenter helper for head tracking. */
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

/** Live head orientation in degrees, relative to the recentered forward. */
data class HeadOrientation(
    val yawDeg: Float = 0f,
    val pitchDeg: Float = 0f,
    val rollDeg: Float = 0f,
    /** True once a sensor has delivered at least one sample. */
    val available: Boolean = false,
)

/**
 * 6-DoF head tracking from the device rotation-vector sensor (~100 Hz),
 * complementary-smoothed (slerp toward each sample with a ~25 ms time
 * constant, targeting < 20 ms motion-to-sound added latency) and pushed to
 * the native 8D renderer as world-locking yaw/pitch/roll.
 *
 * Orientation frames assume the phone in portrait against the listener's
 * chest/forehead axis convention of `SensorManager.getOrientation` (yaw
 * about z, pitch about x, roll about y). OEM headphone IMUs over OS
 * spatializer APIs are not exposed to apps in general, so the device IMU
 * is the portable source; absent a rotation-vector sensor the controller
 * reports unavailable and the renderer stays phone-fixed.
 */
@Singleton
class HeadTrackingController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val engine: NativeAudioEngine,
) : SensorEventListener {

    private val sensorManager =
        context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

    private val _orientation = MutableStateFlow(HeadOrientation())
    val orientation: StateFlow<HeadOrientation> = _orientation.asStateFlow()

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val _isTrackingActive = MutableStateFlow(false)
    val isTrackingActive: StateFlow<Boolean> = _isTrackingActive.asStateFlow()

    private val _systemSpatialAudioActive = MutableStateFlow(false)
    val systemSpatialAudioActive: StateFlow<Boolean> = _systemSpatialAudioActive.asStateFlow()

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
        start()
        return _isTrackingActive.value
    }

    fun stopTracking() {
        stop()
    }

    private var sensor: Sensor? = null
    private var running = false

    // Smoothed orientation quaternion (w, x, y, z) + recenter offset.
    private val smoothed = floatArrayOf(1f, 0f, 0f, 0f)
    private val offset = floatArrayOf(1f, 0f, 0f, 0f)
    private var hasSample = false
    private var lastEventNanos = 0L

    fun start() {
        if (running) return
        val manager = sensorManager ?: return
        sensor = manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: manager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: return
        val ok = manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_FASTEST)
        if (ok) {
            running = true
            lastEventNanos = 0L
            _isTrackingActive.value = true
        }
    }

    fun stop() {
        if (!running) return
        _isTrackingActive.value = false
        sensorManager?.unregisterListener(this)
        sensor = null
        running = false
        // Return the stage to phone-fixed rather than freezing the last pose.
        engine.setSpatial8dHeadTracking(0f, 0f, 0f)
        _orientation.value = HeadOrientation()
        hasSample = false
    }

    /** Captures the current smoothed pose as the new forward zero. */
    fun recenter() {
        if (!hasSample) return
        offset[0] = smoothed[0]; offset[1] = smoothed[1]
        offset[2] = smoothed[2]; offset[3] = smoothed[3]
        SpatialEngineBridge.writeActiveRecenterQuaternion(offset[0], offset[1], offset[2], offset[3])
        engine.triggerSpatialRecenter()
        publish()
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!running) return
        // Throttle to ~100 Hz: the complementary filter targets sensor-rate
        // input, and faster delivery buys nothing but CPU wakeups.
        val now = event.timestamp
        if (lastEventNanos != 0L && now - lastEventNanos < 10_000_000L) return
        val dtSec = if (lastEventNanos == 0L) 0.01f
            else ((now - lastEventNanos) / 1e9).toFloat().coerceIn(0.001f, 0.1f)
        lastEventNanos = now

        val q = rotationVectorToQuaternion(event.values) ?: return
        if (!hasSample) {
            smoothed[0] = q[0]; smoothed[1] = q[1]; smoothed[2] = q[2]; smoothed[3] = q[3]
            offset[0] = q[0]; offset[1] = q[1]; offset[2] = q[2]; offset[3] = q[3]
            hasSample = true
        } else {
            // Nlerp toward the sample; steps at 100 Hz are tiny so the
            // approximation is indistinguishable from slerp here.
            val alpha = (1.0 - kotlin.math.exp(-dtSec / 0.025)).toFloat().coerceIn(0.05f, 0.6f)
            var dot = smoothed[0] * q[0] + smoothed[1] * q[1] + smoothed[2] * q[2] + smoothed[3] * q[3]
            val sign = if (dot < 0f) -1f else 1f
            dot *= sign
            for (i in 0..3) {
                smoothed[i] += (q[i] * sign - smoothed[i]) * alpha
            }
            normalize(smoothed)
        }
        publish()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun publish() {
        val delta = multiply(conjugate(offset), smoothed)
        val r = quaternionToMatrix(delta)
        val yaw = Math.toDegrees(atan2(r[1].toDouble(), r[4].toDouble())).toFloat()
        val pitch = Math.toDegrees(kotlin.math.asin((-r[7]).coerceIn(-1f, 1f).toDouble())).toFloat()
        val roll = Math.toDegrees(atan2((-r[6]).toDouble(), r[8].toDouble())).toFloat()
        val orientation = HeadOrientation(
            yawDeg = if (yaw.isFinite()) yaw else 0f,
            pitchDeg = if (pitch.isFinite()) pitch.coerceIn(-90f, 90f) else 0f,
            rollDeg = if (roll.isFinite()) roll else 0f,
            available = true,
        )
        _orientation.value = orientation
        engine.setSpatial8dHeadTracking(orientation.yawDeg, orientation.pitchDeg, orientation.rollDeg)
        // Studio core expects recenter-relative orientation (its reference
        // starts at identity until the first recenter epoch), not absolute.
        engine.setSpatialHeadPose(delta[0], delta[1], delta[2], delta[3])
        SpatialEngineBridge.writeActiveQuaternion(smoothed[0], smoothed[1], smoothed[2], smoothed[3])
        SpatialEngineBridge.writeActiveRecenterQuaternion(offset[0], offset[1], offset[2], offset[3])
    }

    private fun rotationVectorToQuaternion(values: FloatArray): FloatArray? {
        if (values.size < 3) return null
        val x = values[0]; val y = values[1]; val z = values[2]
        val w = if (values.size >= 4) values[3]
            else sqrt(maxOf(0f, 1f - x * x - y * y - z * z))
        val q = floatArrayOf(w, x, y, z)
        return if (normalizeOrNull(q)) q else null
    }

    private fun normalizeOrNull(q: FloatArray): Boolean {
        val n = sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3])
        if (!n.isFinite() || n < 1e-6f) return false
        for (i in 0..3) q[i] /= n
        return true
    }

    private fun normalize(q: FloatArray) {
        normalizeOrNull(q)
    }

    private fun conjugate(q: FloatArray) = floatArrayOf(q[0], -q[1], -q[2], -q[3])

    private fun multiply(a: FloatArray, b: FloatArray): FloatArray {
        // Hamilton product a ⊗ b, quaternions stored (w, x, y, z).
        return floatArrayOf(
            a[0] * b[0] - a[1] * b[1] - a[2] * b[2] - a[3] * b[3],
            a[0] * b[1] + a[1] * b[0] + a[2] * b[3] - a[3] * b[2],
            a[0] * b[2] - a[1] * b[3] + a[2] * b[0] + a[3] * b[1],
            a[0] * b[3] + a[1] * b[2] - a[2] * b[1] + a[3] * b[0],
        )
    }

    private fun quaternionToMatrix(q: FloatArray): FloatArray {
        val w = q[0]; val x = q[1]; val y = q[2]; val z = q[3]
        return floatArrayOf(
            1f - 2f * (y * y + z * z), 2f * (x * y - z * w), 2f * (x * z + y * w),
            2f * (x * y + z * w), 1f - 2f * (x * x + z * z), 2f * (y * z - x * w),
            2f * (x * z - y * w), 2f * (y * z + x * w), 1f - 2f * (x * x + y * y),
        )
    }
}
