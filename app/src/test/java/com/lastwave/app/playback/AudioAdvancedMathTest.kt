package com.lastwave.app.playback

import com.google.common.truth.Truth.assertThat
import com.lastwave.app.data.autoeq.ParametricEqText
import com.lastwave.app.data.download.RepairHistoryEntry
import com.lastwave.app.data.download.RepairHistoryStore
import com.lastwave.app.data.local.EqualizerSettings
import com.lastwave.app.data.local.MiscSettings
import com.lastwave.app.playback.usb.UsbExclusivePrefs
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Test

class AudioAdvancedMathTest {

    @Test
    fun `AbxStatistics computes exact binomial p-values and advances trial state`() {
        assertThat(AbxStatistics.binomialRightTailPValue(0, 0)).isWithin(1e-9).of(1.0)
        // P(K >= 9 | n = 10, p = 0.5) = (10 + 1) / 1024 = 11 / 1024
        assertThat(AbxStatistics.binomialRightTailPValue(10, 9)).isWithin(1e-6).of(11.0 / 1024.0)
        // P(K >= 10 | n = 10, p = 0.5) = 1 / 1024
        assertThat(AbxStatistics.binomialRightTailPValue(10, 10)).isWithin(1e-6).of(1.0 / 1024.0)

        var state = AbxSessionState(currentXIsA = true)
        state = AbxStatistics.submitAnswer(state, guessedXIsA = true, random = Random(1234))
        assertThat(state.trialsCompleted).isEqualTo(1)
        assertThat(state.correctCount).isEqualTo(1)
        assertThat(state.accuracyPercent).isEqualTo(100)
        assertThat(state.activeSlot).isEqualTo(AbxSlot.A)

        state = AbxStatistics.submitAnswer(state, guessedXIsA = !state.currentXIsA, random = Random(5678))
        assertThat(state.trialsCompleted).isEqualTo(2)
        assertThat(state.correctCount).isEqualTo(1)
        assertThat(state.accuracyPercent).isEqualTo(50)
    }

    @Test
    fun `SpectralCutoffAnalyzer distinguishes true fullband PCM from 16 kHz brickwall transcodes`() {
        val sr = 44_100
        val n = 16_384

        // True fullband: 1.5k + 3k + 16.2k + 20.3k harmonics
        val fullband = FloatArray(n) { i ->
            val t = i.toDouble() / sr
            (0.30 * sin(2.0 * PI * 1500.0 * t) +
                0.25 * sin(2.0 * PI * 3000.0 * t) +
                0.15 * sin(2.0 * PI * 16200.0 * t) +
                0.10 * sin(2.0 * PI * 20300.0 * t)).toFloat()
        }
        val fullReport = SpectralCutoffAnalyzer.analyzeMonoPcm(fullband, sr)
        assertThat(fullReport).isNotNull()
        assertThat(fullReport!!.isLikelyUpsampledTranscode).isFalse()
        assertThat(fullReport.estimatedCutoffHz).isGreaterThan(16_000)

        // Transcode: brick-wall cutoff below 15 kHz
        val brickwall = FloatArray(n) { i ->
            val t = i.toDouble() / sr
            (0.35 * sin(2.0 * PI * 1500.0 * t) +
                0.30 * sin(2.0 * PI * 3000.0 * t) +
                0.20 * sin(2.0 * PI * 7500.0 * t)).toFloat()
        }
        val transcodeReport = SpectralCutoffAnalyzer.analyzeMonoPcm(brickwall, sr)
        assertThat(transcodeReport).isNotNull()
        assertThat(transcodeReport!!.isLikelyUpsampledTranscode).isTrue()
        assertThat(transcodeReport.estimatedCutoffHz).isEqualTo(16_000)

        // Quiet silence must not false-flag
        val silence = FloatArray(n) { 0.0001f }
        val silenceReport = SpectralCutoffAnalyzer.analyzeMonoPcm(silence, sr)
        assertThat(silenceReport?.isLikelyUpsampledTranscode).isFalse()
    }

    @Test
    fun `ParametricEqText parses Wavelet GraphicEq and comment-rich Squiglink APO lines`() {
        val wavelet = """
            # Wavelet AutoEQ export
            GraphicEq: 20 -3.0; 50 -1.5; 250 1.2; 1000 3.0; 4000 -2.1; 16000 2.4;
        """.trimIndent()
        val parsedWavelet = ParametricEqText.parse(wavelet)
        assertThat(parsedWavelet).isNotNull()
        assertThat(parsedWavelet!!.filters.size).isEqualTo(6)
        assertThat(parsedWavelet.preampDb).isLessThan(0.0)

        val squig = """
            Preamp: -5.4 dB # headroom
            # Sub-bass lift
            Filter 1: ON LSC Fc 105 Hz Gain 4.2 dB Q 0.71 # punch
            Filter 2: ON PK Fc 3200 Hz Gain -2.5 dB Q 2.10
        """.trimIndent()
        val parsedSquig = ParametricEqText.parse(squig)
        assertThat(parsedSquig).isNotNull()
        assertThat(parsedSquig!!.preampDb).isWithin(0.01).of(-5.4)
        assertThat(parsedSquig.filters).hasSize(2)
        assertThat(parsedSquig.filters[0].gainDb).isWithin(0.01).of(4.2)
    }

    @Test
    fun `DspAbCompare incorporates preamp trim, sub-bass and equal loudness`() {
        val eq = EqualizerSettings(enabled = false)
        val processedGain = DspAbCompare.estimateProcessedGainDb(
            eq = eq,
            misc = MiscSettings(
                isStudioMasterClarityEnabled = false,
                preampTrimDb = -3.0f,
                toneSubBassDb = 4.0f,
                equalLoudnessEnabled = true,
                equalLoudnessAmount = 1.0f,
            ),
        )
        // -3.0 + 4.0*0.25 + 2.2 = +0.2 dB
        assertThat(processedGain).isWithin(0.05f).of(0.2f)
    }

    @Test
    fun `BluetoothCodecInfo flags SBC and low-bitrate fallback accurately`() {
        val sbc = BluetoothCodecHelper.decodeCodecConfig(0, 0x02, 0x01)
        assertThat(sbc.isLossyFallback).isTrue()
        assertThat(sbc.isLossyTransport).isTrue()

        val ldac330 = BluetoothCodecHelper.decodeCodecConfig(4, 0x08, 0x02, codecSpecific1 = 1002L)
        assertThat(ldac330.isLossyFallback).isTrue()
        assertThat(ldac330.isLossyTransport).isTrue()

        val ldac990 = BluetoothCodecHelper.decodeCodecConfig(4, 0x08, 0x02, codecSpecific1 = 1000L)
        assertThat(ldac990.isLossyFallback).isFalse()
        assertThat(ldac990.isLossyTransport).isFalse()
    }

    @Test
    fun `UsbExclusivePrefs, LoudnessCacheStore, RepairHistoryStore and AudioDeviceProfile serialize cleanly`() {
        val key = UsbExclusivePrefs.deviceKey(0x20B1, 0x3008)
        val encodedUsb = UsbExclusivePrefs.encodeOverrides(
            mapOf(key to UsbExclusivePrefs.UsbDeviceOverride("iFi ZEN DAC", bufferMs = 160, maxWireBits = 32, hardwareVolume = true)),
        )
        val decodedUsb = UsbExclusivePrefs.decodeOverrides(encodedUsb)
        assertThat(decodedUsb[key]?.bufferMs).isEqualTo(160)
        assertThat(decodedUsb[key]?.hardwareVolume).isTrue()

        val lufsEncoded = LoudnessCacheStore.encode(
            mapOf("artist_track|12345" to CachedLoudness(-11.4f, 0.96f, 1000L)),
        )
        val lufsDecoded = LoudnessCacheStore.decode(lufsEncoded)
        assertThat(lufsDecoded["artist_track|12345"]?.integratedLufs).isWithin(0.01f).of(-11.4f)

        val entries = (1..60).map { idx ->
            RepairHistoryEntry("Track $idx", "Artist", "FAKE_LOSSLESS", "Repaired", idx.toLong())
        }
        val cappedHistory = RepairHistoryStore.decode(RepairHistoryStore.encode(entries))
        assertThat(cappedHistory).hasSize(50)

        val legacyProfileJson = Json.encodeToString(AudioDeviceProfile(label = "Legacy Cans", eqEnabled = true))
        val decodedProfile = Json { ignoreUnknownKeys = true }.decodeFromString<AudioDeviceProfile>(legacyProfileJson)
        assertThat(decodedProfile.label).isEqualTo("Legacy Cans")
        assertThat(decodedProfile.polarityInvert).isFalse()
        assertThat(decodedProfile.channelMode).isEqualTo(0)
    }

    @Test
    fun `SignalPath carries Crest Factor, Underrun count and Lossy BT guard`() {
        val bt = BluetoothCodecInfo("AAC", 44_100, 16, "256–320 kbps")
        val report = evaluateSignalPath(
            SignalPathInput(
                sourceLabel = "FLAC 44.1 kHz",
                sourceRateHz = 44_100,
                sourceBitDepth = 16,
                isLossless = true,
                appOutputRateHz = 44_100,
                platformMixerRateHz = 44_100,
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
                crestFactorDb = 11.4f,
                underrunCount = 2L,
                lossyBtGuardActive = true,
            ),
        )
        assertThat(report.crestFactorDb).isWithin(0.01f).of(11.4f)
        assertThat(report.underrunCount).isEqualTo(2L)
        assertThat(report.lossyBtGuardActive).isTrue()
    }
}
