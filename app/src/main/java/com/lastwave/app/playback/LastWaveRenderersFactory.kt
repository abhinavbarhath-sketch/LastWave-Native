package com.lastwave.app.playback

import android.content.Context
import android.media.AudioAttributes as PlatformAudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.os.Build
import androidx.annotation.OptIn
import androidx.annotation.RequiresApi
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.lastwave.app.spatial.Spatial8dStage

/**
 * Media3 [DefaultRenderersFactory] configuring a Float32-capable [DefaultAudioSink]
 * with [LastWaveSpatialAudioProcessor] and Android 14+ (API 34+) USB DAC
 * `MIXER_BEHAVIOR_BIT_PERFECT` detection.
 */
@OptIn(UnstableApi::class)
open class LastWaveRenderersFactory(
    context: Context,
    private val spatialStage: Spatial8dStage,
    private val spatialProcessor: LastWaveSpatialAudioProcessor = LastWaveSpatialAudioProcessor(spatialStage),
) : DefaultRenderersFactory(context) {

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink = DefaultAudioSink.Builder(context)
        .setEnableFloatOutput(true)
        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
        .setAudioCapabilities(AudioCapabilities.getCapabilities(context))
        .setAudioProcessors(arrayOf(spatialProcessor))
        .build()

    companion object {
        data class UsbBitPerfectSupport(
            val supported: Boolean,
            val deviceName: String?,
            val sampleRateHz: Int,
            val encoding: Int,
        )

        /**
         * Detects whether an attached USB DAC supports Android 14+ (API 34+)
         * `AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT`.
         */
        fun detectAndroid14UsbBitPerfect(context: Context): UsbBitPerfectSupport {
            if (Build.VERSION.SDK_INT < 34) {
                return UsbBitPerfectSupport(false, null, 0, AudioFormat.ENCODING_INVALID)
            }
            return detectBitPerfectApi34(context)
        }

        @RequiresApi(34)
        private fun detectBitPerfectApi34(context: Context): UsbBitPerfectSupport {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                ?: return UsbBitPerfectSupport(false, null, 0, AudioFormat.ENCODING_INVALID)
            val attrs = PlatformAudioAttributes.Builder()
                .setUsage(PlatformAudioAttributes.USAGE_MEDIA)
                .setContentType(PlatformAudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            val usbDevices = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter {
                it.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                    it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_USB_ACCESSORY
            }
            for (device in usbDevices) {
                val mixerList = runCatching { am.getSupportedMixerAttributes(device) }.getOrNull().orEmpty()
                val bitPerfect = mixerList.firstOrNull {
                    it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT
                }
                if (bitPerfect != null) {
                    val fmt = bitPerfect.format
                    return UsbBitPerfectSupport(
                        supported = true,
                        deviceName = device.productName?.toString(),
                        sampleRateHz = fmt.sampleRate,
                        encoding = fmt.encoding,
                    )
                }
                val fallbackAttrs = runCatching { am.getPreferredMixerAttributes(attrs, device) }.getOrNull()
                if (fallbackAttrs?.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT) {
                    val fmt = fallbackAttrs.format
                    return UsbBitPerfectSupport(
                        supported = true,
                        deviceName = device.productName?.toString(),
                        sampleRateHz = fmt.sampleRate,
                        encoding = fmt.encoding,
                    )
                }
            }
            return UsbBitPerfectSupport(false, null, 0, AudioFormat.ENCODING_INVALID)
        }
    }
}
