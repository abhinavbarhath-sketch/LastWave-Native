package com.lastwave.app.playback

import android.Manifest
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import androidx.core.content.ContextCompat
import java.util.concurrent.atomic.AtomicReference

data class BluetoothCodecInfo(
    val codecName: String,
    val sampleRateHz: Int = 0,
    val bitsPerSample: Int = 0,
    val bitrateLabel: String? = null,
) {
    /** True when Bluetooth dropped to low-bandwidth SBC or LDAC 330 kbps fallback. */
    val isLossyFallback: Boolean
        get() = codecName == "SBC" || bitrateLabel == "330 kbps"

    /** True when active Bluetooth transport uses lossy perceptually coded frames. */
    val isLossyTransport: Boolean
        get() = codecName in setOf("SBC", "AAC", "aptX", "aptX HD") ||
            bitrateLabel in setOf("330 kbps", "660 kbps", "Adaptive")

    fun formattedSummary(): String = buildString {
        append(codecName)
        if (sampleRateHz > 0) {
            val kHz = if (sampleRateHz % 1000 == 0) "${sampleRateHz / 1000} kHz" else "${sampleRateHz / 1000.0} kHz"
            append(" • ").append(kHz)
        }
        if (bitsPerSample > 0) {
            append(" • ").append(bitsPerSample).append("-bit")
        }
        if (!bitrateLabel.isNullOrBlank()) {
            append(" • ").append(bitrateLabel)
        }
    }
}

/**
 * Pure parser + safe platform reader for active Bluetooth A2DP codec telemetry.
 * Strictly guarded for minSdk 24 legacy builds and Android 12+ BLUETOOTH_CONNECT.
 */
object BluetoothCodecHelper {
    private val cachedA2dpProxy = AtomicReference<BluetoothA2dp?>(null)
    @Volatile
    private var proxyRequested = false

    fun decodeCodecConfig(
        codecType: Int,
        sampleRateMask: Int,
        bitsPerSampleMask: Int,
        codecSpecific1: Long = 0L,
        codecNameHint: String? = null,
    ): BluetoothCodecInfo {
        val name = when (codecType) {
            0 -> "SBC"
            1 -> "AAC"
            2 -> "aptX"
            3 -> "aptX HD"
            4 -> "LDAC"
            5 -> "LC3"
            else -> codecNameHint?.takeIf { it.isNotBlank() } ?: "Bluetooth Audio"
        }
        val rateHz = when {
            (sampleRateMask and 0x20) != 0 -> 192_000
            (sampleRateMask and 0x10) != 0 -> 176_400
            (sampleRateMask and 0x08) != 0 -> 96_000
            (sampleRateMask and 0x04) != 0 -> 88_200
            (sampleRateMask and 0x02) != 0 -> 48_000
            (sampleRateMask and 0x01) != 0 -> 44_100
            else -> 0
        }
        val bits = when {
            (bitsPerSampleMask and 0x04) != 0 -> 32
            (bitsPerSampleMask and 0x02) != 0 -> 24
            (bitsPerSampleMask and 0x01) != 0 -> 16
            else -> 0
        }
        val bitrate = when (codecType) {
            4 -> when (codecSpecific1) {
                1000L -> "990 kbps"
                1001L -> "660 kbps"
                1002L -> "330 kbps"
                1003L -> "Adaptive"
                else -> null
            }
            3 -> "576 kbps"
            2 -> "352 kbps"
            1 -> "256–320 kbps"
            0 -> "328 kbps"
            else -> null
        }
        return BluetoothCodecInfo(
            codecName = name,
            sampleRateHz = rateHz,
            bitsPerSample = bits,
            bitrateLabel = bitrate,
        )
    }

    fun isBluetoothOutputActive(context: Context): Boolean {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return outputs.any { dev ->
            dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    (dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                        dev.type == AudioDeviceInfo.TYPE_BLE_SPEAKER ||
                        dev.type == AudioDeviceInfo.TYPE_BLE_BROADCAST))
        }
    }

    fun readActiveCodec(context: Context): BluetoothCodecInfo? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        if (!isBluetoothOutputActive(context)) return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }

        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter: BluetoothAdapter = btManager?.adapter ?: return null
        if (!adapter.isEnabled) return null

        val proxy = cachedA2dpProxy.get()
        if (proxy == null && !proxyRequested) {
            proxyRequested = true
            runCatching {
                adapter.getProfileProxy(
                    context.applicationContext,
                    object : BluetoothProfile.ServiceListener {
                        override fun onServiceConnected(profile: Int, service: BluetoothProfile) {
                            if (profile == BluetoothProfile.A2DP && service is BluetoothA2dp) {
                                cachedA2dpProxy.set(service)
                            }
                        }

                        override fun onServiceDisconnected(profile: Int) {
                            if (profile == BluetoothProfile.A2DP) {
                                cachedA2dpProxy.set(null)
                                proxyRequested = false
                            }
                        }
                    },
                    BluetoothProfile.A2DP,
                )
            }
        }

        val a2dp = cachedA2dpProxy.get() ?: return null
        return runCatching {
            val activeDevices = a2dp.connectedDevices
            val targetDevice = activeDevices.firstOrNull() ?: return@runCatching null
            val getStatusMethod = a2dp.javaClass.getMethod("getCodecStatus", android.bluetooth.BluetoothDevice::class.java)
            val status = getStatusMethod.invoke(a2dp, targetDevice) ?: return@runCatching null
            val config = status.javaClass.getMethod("getCodecConfig").invoke(status) ?: return@runCatching null
            val codecType = config.javaClass.getMethod("getCodecType").invoke(config) as? Int ?: return@runCatching null
            val sampleRateMask = config.javaClass.getMethod("getSampleRate").invoke(config) as? Int ?: 0
            val bitsMask = config.javaClass.getMethod("getBitsPerSample").invoke(config) as? Int ?: 0
            val spec1 = config.javaClass.getMethod("getCodecSpecific1").invoke(config) as? Long ?: 0L
            val nameHint = runCatching {
                config.javaClass.getMethod("getCodecName").invoke(config) as? String
            }.getOrNull()
            decodeCodecConfig(codecType, sampleRateMask, bitsMask, spec1, nameHint)
        }.getOrNull()
    }
}
