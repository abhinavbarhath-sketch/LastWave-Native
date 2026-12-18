package com.lastwave.app.dsp

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

class DspChainModelsTest {

    @Test
    fun jsonPresetRoundTripClampsOutOfRangeValues() {
        val raw = DspChainPreset(
            name = "Test",
            echoFeedback = 5.0f, // should clamp to 0.92f
            tubeDriveDb = 99.0f, // should clamp to 24.0f
        )
        val encoded = DspPresetSerializer.encode(raw)
        val decoded = DspPresetSerializer.decode(encoded).getOrThrow()

        assertThat(decoded.name).isEqualTo("Test")
        assertThat(decoded.echoFeedback).isEqualTo(0.92f)
        assertThat(decoded.tubeDriveDb).isEqualTo(24.0f)
    }

    @Test
    fun autoDspLayerEngineStacksMatchingRulesWithReasons() {
        val base = DspChainPreset()
        val ctx = TrackMetadataContext(
            tags = setOf("1960s", "podcast"),
            codec = "opus",
            bitrateKbps = 128,
            isLossless = false,
        )
        val (layered, reasons) = AutoDspLayerEngine.evaluate(base, ctx)

        assertThat(reasons).hasSize(3)
        assertThat(layered.nodes.first { it.id == DspNodeId.CROSSFEED }.enabled).isTrue()
        assertThat(layered.nodes.first { it.id == DspNodeId.SPECTRUM_EXCITER }.enabled).isTrue()
        assertThat(layered.nodes.first { it.id == DspNodeId.VOICE_ISOLATION }.enabled).isTrue()
    }

    @Test
    fun matchEqCorrectionIsBoundedWithin12Db() {
        val n = 4096
        val ref = FloatArray(n) { i -> (0.8 * sin(2 * PI * 1000.0 * i / 48000.0)).toFloat() }
        val tgt = FloatArray(n) { i -> (0.05 * sin(2 * PI * 1000.0 * i / 48000.0)).toFloat() }
        val corr = MatchEqAnalyzer.computeCorrectionDb(ref, tgt, 48000)

        assertThat(corr.size).isEqualTo(15)
        for (db in corr) {
            assertThat(db).isAtLeast(-12f)
            assertThat(db).isAtMost(12f)
        }
    }

    @Test
    fun wavDecoderParsesPcm16MonoIr() {
        val bb = ByteBuffer.allocate(44 + 4).order(ByteOrder.LITTLE_ENDIAN)
        bb.putInt(0x46464952) // RIFF
        bb.putInt(40)
        bb.putInt(0x45564157) // WAVE
        bb.putInt(0x20746d66) // fmt 
        bb.putInt(16)
        bb.putShort(1) // PCM
        bb.putShort(1) // mono
        bb.putInt(48000)
        bb.putInt(96000)
        bb.putShort(2)
        bb.putShort(16)
        bb.putInt(0x61746164) // data
        bb.putInt(4)
        bb.putShort(16384)
        bb.putShort(-16384)

        val decoded = IrWavDecoder.decodeWav(bb.array())
        assertThat(decoded).isNotNull()
        assertThat(decoded!!.channels).isEqualTo(1)
        assertThat(decoded.sampleRate).isEqualTo(48000)
        assertThat(decoded.interleaved[0]).isWithin(0.001f).of(0.5f)
        assertThat(decoded.interleaved[1]).isWithin(0.001f).of(-0.5f)
    }
}
