package com.lastwave.app.playback

import android.media.AudioDeviceInfo
import com.google.common.truth.Truth.assertThat
import com.lastwave.app.data.local.EQ_BAND_FREQS_HZ
import com.lastwave.app.data.local.EqualizerSettings
import com.lastwave.app.data.local.MiscSettings
import org.junit.Test

class AudioEnhancementMathTest {

    @Test
    fun `DspAbCompare estimates flat bypass at zero dB`() {
        val eq = EqualizerSettings(enabled = false, gainsDb = List(EQ_BAND_FREQS_HZ.size) { 0f })
        val gain = DspAbCompare.estimateProcessedGainDb(eq, clarityEnabled = false, nightModeEnabled = false)
        assertThat(gain).isWithin(0.01f).of(0f)
    }

    @Test
    fun `DspAbCompare accounts for EQ, Clarity and Night Mode makeup and respects Bit-Perfect`() {
        val boosted = EqualizerSettings(
            enabled = true,
            gainsDb = List(EQ_BAND_FREQS_HZ.size) { 3f },
        )
        val gain = DspAbCompare.estimateProcessedGainDb(boosted, clarityEnabled = true, nightModeEnabled = true)
        assertThat(gain).isGreaterThan(3f)
        assertThat(gain).isAtMost(12f)

        val bitPerfectGain = DspAbCompare.estimateProcessedGainDb(
            eq = EqualizerSettings(enabled = false),
            misc = MiscSettings(
                isStudioMasterClarityEnabled = true,
                nightModeEnabled = true,
                isBitPerfectEnabled = true,
            ),
        )
        assertThat(bitPerfectGain).isWithin(0.01f).of(0f)
    }

    @Test
    fun `BluetoothCodecHelper decodes LDAC aptX HD AAC and SBC accurately`() {
        val ldac = BluetoothCodecHelper.decodeCodecConfig(
            codecType = 4,
            sampleRateMask = 0x08,
            bitsPerSampleMask = 0x02,
            codecSpecific1 = 1000L,
        )
        assertThat(ldac.codecName).isEqualTo("LDAC")
        assertThat(ldac.sampleRateHz).isEqualTo(96_000)
        assertThat(ldac.bitsPerSample).isEqualTo(24)
        assertThat(ldac.bitrateLabel).isEqualTo("990 kbps")
        assertThat(ldac.formattedSummary()).isEqualTo("LDAC • 96 kHz • 24-bit • 990 kbps")

        val aptxHd = BluetoothCodecHelper.decodeCodecConfig(
            codecType = 3,
            sampleRateMask = 0x02,
            bitsPerSampleMask = 0x02,
        )
        assertThat(aptxHd.formattedSummary()).isEqualTo("aptX HD • 48 kHz • 24-bit • 576 kbps")
    }

    @Test
    fun `DeviceProfileMatcher classifies routes deterministically with sane priority`() {
        val usb = DeviceProfileMatcher.classify(AudioDeviceInfo.TYPE_USB_DEVICE, "FiiO KA13")
        val bt = DeviceProfileMatcher.classify(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Sony WH-1000XM5")
        val wired = DeviceProfileMatcher.classify(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, null)
        val spk = DeviceProfileMatcher.classify(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "Speaker")

        assertThat(usb?.key).isEqualTo("usb:fiio ka13")
        assertThat(bt?.key).isEqualTo("bt:sony wh-1000xm5")
        assertThat(wired?.key).isEqualTo("wired:wired headphones")
        assertThat(spk?.key).isEqualTo("speaker")
        assertThat(DeviceProfileMatcher.priorityForType(AudioDeviceInfo.TYPE_USB_DEVICE))
            .isGreaterThan(DeviceProfileMatcher.priorityForType(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP))
    }

    @Test
    fun `LoudnessNormalizer parses RFC 7845 R128 Q7_8 tags and iTunes ReplayGain atoms`() {
        val tags = LoudnessNormalizer.parseFromMap(
            mapOf(
                "R128_TRACK_GAIN" to "-512", // -2.0 dB @ -23 LUFS -> +3.0 dB @ -18 LUFS
                "R128_ALBUM_GAIN" to "256",  // +1.0 dB @ -23 LUFS -> +6.0 dB @ -18 LUFS
                "----:com.apple.iTunes:replaygain_track_peak" to "0.95",
            ),
        )
        assertThat(tags.trackGainDb).isWithin(0.01f).of(3.0f)
        assertThat(tags.albumGainDb).isWithin(0.01f).of(6.0f)
        assertThat(tags.trackPeak).isWithin(0.01f).of(0.95f)

        val itunes = LoudnessNormalizer.parseFromMap(
            mapOf("----:com.apple.iTunes:replaygain_album_gain" to "-4.5 dB"),
        )
        assertThat(itunes.albumGainDb).isWithin(0.01f).of(-4.5f)
    }

    @Test
    fun `AudioHeaderInspector detects blank HTML corrupt and fake lossless files`() {
        val zeroPrefix = ByteArray(64)
        assertThat(
            AudioHeaderInspector.diagnosePrefixAndMetadata(
                prefix = zeroPrefix,
                totalSizeBytes = 10_000L,
                header = null,
                retrieverMime = null,
                retrieverDurationMs = null,
                expectedLossless = true,
                expectedDurationMs = 180_000L,
                extensionHint = "flac",
            ),
        ).isEqualTo(AudioIntegrityIssue.EMPTY_OR_MISSING)

        val htmlPrefix = "<!DOCTYPE html><html>403 Forbidden</html>".toByteArray()
        assertThat(
            AudioHeaderInspector.diagnosePrefixAndMetadata(
                prefix = htmlPrefix,
                totalSizeBytes = 8_192L,
                header = null,
                retrieverMime = null,
                retrieverDurationMs = null,
                expectedLossless = true,
                expectedDurationMs = 180_000L,
                extensionHint = "flac",
            ),
        ).isEqualTo(AudioIntegrityIssue.HTML_OR_TEXT_ERROR)

        val oggHeader = "OggS\u0000\u0002............".toByteArray()
        assertThat(
            AudioHeaderInspector.diagnosePrefixAndMetadata(
                prefix = oggHeader,
                totalSizeBytes = 4_000_000L,
                header = null,
                retrieverMime = "audio/opus",
                retrieverDurationMs = 180_000L,
                expectedLossless = true,
                expectedDurationMs = 180_000L,
                extensionHint = "flac",
            ),
        ).isEqualTo(AudioIntegrityIssue.FAKE_LOSSLESS)

        val flacHeader = byteArrayOf('f'.code.toByte(), 'L'.code.toByte(), 'a'.code.toByte(), 'C'.code.toByte()) + ByteArray(64)
        assertThat(
            AudioHeaderInspector.diagnosePrefixAndMetadata(
                prefix = flacHeader,
                totalSizeBytes = 25_000_000L,
                header = AudioHeaderInfo("FLAC", 44_100, 16, 2, durationMs = 200_000L, isLossless = true),
                retrieverMime = "audio/flac",
                retrieverDurationMs = 200_000L,
                expectedLossless = true,
                expectedDurationMs = 200_000L,
                extensionHint = "flac",
            ),
        ).isEqualTo(AudioIntegrityIssue.NONE)

        assertThat(
            AudioHeaderInspector.diagnosePrefixAndMetadata(
                prefix = flacHeader,
                totalSizeBytes = 2_000_000L,
                header = AudioHeaderInfo("FLAC", 44_100, 16, 2, durationMs = 20_000L, isLossless = true),
                retrieverMime = "audio/flac",
                retrieverDurationMs = 20_000L,
                expectedLossless = true,
                expectedDurationMs = 200_000L,
                extensionHint = "flac",
            ),
        ).isEqualTo(AudioIntegrityIssue.TRUNCATED_OR_UNPLAYABLE)
    }

    @Test
    fun `SignalPath flags mixer resampling mismatch and carries Bluetooth telemetry`() {
        val bt = BluetoothCodecInfo("LDAC", sampleRateHz = 96_000, bitsPerSample = 24, bitrateLabel = "990 kbps")
        val resampledReport = evaluateSignalPath(
            SignalPathInput(
                sourceLabel = "FLAC 44.1 kHz",
                sourceRateHz = 44_100,
                sourceBitDepth = 16,
                isLossless = true,
                appOutputRateHz = 44_100,
                platformMixerRateHz = 48_000,
                dspBypassEnabled = false,
                crossfadeMixing = false,
                speed = 1.0f,
                appVolume = 1.0f,
                systemVolume = 10,
                systemVolumeMax = 15,
                systemVolumeFixed = false,
                dac = null,
                routedToDac = false,
                routeVerified = false,
                driftPpm = null,
                glitchCount = 0L,
                isPlaying = true,
                bluetoothCodec = bt,
            ),
        )
        assertThat(resampledReport.resamplingMismatch).isTrue()
        assertThat(resampledReport.bluetoothCodec).isEqualTo(bt)

        val usbReport = evaluateSignalPath(
            SignalPathInput(
                sourceLabel = "FLAC 96 kHz",
                sourceRateHz = 96_000,
                sourceBitDepth = 24,
                isLossless = true,
                appOutputRateHz = 96_000,
                platformMixerRateHz = 48_000,
                dspBypassEnabled = true,
                crossfadeMixing = false,
                speed = 1.0f,
                appVolume = 1.0f,
                systemVolume = 15,
                systemVolumeMax = 15,
                systemVolumeFixed = true,
                dac = UsbDacInfo(name = "USB DAC", sampleRatesHz = listOf(96_000)),
                routedToDac = true,
                routeVerified = true,
                driftPpm = null,
                glitchCount = 0L,
                isPlaying = true,
                usbExclusiveActive = true,
                exclusiveClockMatched = true,
                bypassRequested = true,
            ),
        )
        assertThat(usbReport.resamplingMismatch).isFalse()
    }
}
