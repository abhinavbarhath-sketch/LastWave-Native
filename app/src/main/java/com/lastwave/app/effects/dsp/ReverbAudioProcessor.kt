package com.lastwave.app.effects.dsp

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Verbatim port of SpatialFlow's native-depth Schroeder ReverbAudioProcessor
 * (extracted from AudioPlaybackService.kt:5971-6251).
 * 8 stereo parallel comb filters + 4 stereo series allpass filters, atomic FilterBank swap,
 * 5 presets: 1=Room, 2=Hall, 3=Stadium, 4=Plate, 5=Spring.
 */
private data class FilterBank(
    var leftCombs: Array<CombFilter> = emptyArray(),
    var rightCombs: Array<CombFilter> = emptyArray(),
    var leftAllpasses: Array<AllpassFilter> = emptyArray(),
    var rightAllpasses: Array<AllpassFilter> = emptyArray()
) {
    fun clearBuffers() {
        leftCombs.forEach { it.clear() }
        rightCombs.forEach { it.clear() }
        leftAllpasses.forEach { it.clear() }
        rightAllpasses.forEach { it.clear() }
    }
}

@UnstableApi
class ReverbAudioProcessor : BaseAudioProcessor() {
    @Volatile var enabled = false
    @Volatile var intensity = 0f
    @Volatile var preset = 0 // 0=None, 1=Room, 2=Hall, 3=Stadium, 4=Plate, 5=Spring

    private var activeSampleRate = 44100
    private var activePreset = -1
    
    @Volatile
    private var filterSwitch = false
    private var filterSetA: FilterBank? = null
    private var filterSetB: FilterBank? = null

    private val baseCombSizes = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617)
    private val baseAllpassSizes = intArrayOf(556, 441, 341, 225)
    private val stereoSpread = 23

    fun clearBuffers() {
        filterSetA?.clearBuffers()
        filterSetB?.clearBuffers()
    }

    private fun updateEngineParameters(sampleRate: Int) {
        if (sampleRate == activeSampleRate && preset == activePreset && (filterSetA != null || filterSetB != null)) {
            return
        }
        activeSampleRate = sampleRate
        activePreset = preset

        val rateScale = (sampleRate.toFloat() / 44100f).coerceIn(0.5f, 2.2f)

        val (sizeScale, feedback, damp) = when (preset) {
            1 -> Triple(0.5f, 0.72f, 0.45f)   // Room: small size, high damp
            2 -> Triple(1.0f, 0.84f, 0.25f)   // Hall: medium size, balanced damp
            3 -> Triple(2.0f, 0.92f, 0.15f)   // Stadium: massive size, low damp
            4 -> Triple(0.85f, 0.80f, 0.08f)  // Plate: bright, very low damp
            5 -> Triple(0.75f, 0.85f, 0.35f)  // Spring: fluttery, warm
            else -> Triple(1.0f, 0.5f, 0.2f)
        }

        val newFilters = FilterBank()

        newFilters.leftCombs = Array(baseCombSizes.size) { i ->
            val size = (baseCombSizes[i] * rateScale * sizeScale).toInt().coerceIn(10, 8192)
            CombFilter(size, feedback, damp)
        }
        newFilters.rightCombs = Array(baseCombSizes.size) { i ->
            val size = ((baseCombSizes[i] + stereoSpread) * rateScale * sizeScale).toInt().coerceIn(10, 8192)
            CombFilter(size, feedback, damp)
        }

        newFilters.leftAllpasses = Array(baseAllpassSizes.size) { i ->
            val size = (baseAllpassSizes[i] * rateScale * sizeScale).toInt().coerceIn(5, 4096)
            AllpassFilter(size, 0.5f)
        }
        newFilters.rightAllpasses = Array(baseAllpassSizes.size) { i ->
            val size = ((baseAllpassSizes[i] + stereoSpread) * rateScale * sizeScale).toInt().coerceIn(5, 4096)
            AllpassFilter(size, 0.5f)
        }
        
        // Atomic swap
        if (filterSwitch) {
            filterSetA = newFilters
        } else {
            filterSetB = newFilters
        }
        filterSwitch = !filterSwitch
    }

    override fun onConfigure(inputAudioFormat: androidx.media3.common.audio.AudioProcessor.AudioFormat): androidx.media3.common.audio.AudioProcessor.AudioFormat {
        // Always accept & preserve native 16/24/32-bit or Float32 encoding (stereo output for 1..2 ch)
        // so toggling Reverb mid-track on 24-bit FLAC never corrupts bytes or mismatches format.
        if (!com.lastwave.app.effects.dsp.PcmSampleCodec.isSupportedEncoding(inputAudioFormat.encoding) ||
            inputAudioFormat.channelCount !in 1..2
        ) {
            return androidx.media3.common.audio.AudioProcessor.AudioFormat.NOT_SET
        }
        return androidx.media3.common.audio.AudioProcessor.AudioFormat(
            inputAudioFormat.sampleRate,
            2,
            inputAudioFormat.encoding
        )
    }

    @Deprecated("Deprecated in Java")
    override fun onFlush() {
        clearBuffers()
    }

    override fun onReset() {
        filterSetA = null
        filterSetB = null
    }

    private val reusablePair = SamplePair()

    private fun processSample(left: Float, right: Float): SamplePair {
        val activeFilters = if (filterSwitch) filterSetB else filterSetA
        
        if (activeFilters == null || activeFilters.leftCombs.isEmpty()) {
            reusablePair.left = left
            reusablePair.right = right
            return reusablePair
        }
        
        var combOutL = 0f
        var combOutR = 0f
        for (i in activeFilters.leftCombs.indices) {
            combOutL += activeFilters.leftCombs[i].process(left)
            combOutR += activeFilters.rightCombs[i].process(right)
        }

        // Attenuate parallel comb filter sum (1/8) to keep level safe and avoid clipping
        combOutL *= 0.125f
        combOutR *= 0.125f

        var apfOutL = combOutL
        var apfOutR = combOutR
        for (i in activeFilters.leftAllpasses.indices) {
            apfOutL = activeFilters.leftAllpasses[i].process(apfOutL)
            apfOutR = activeFilters.rightAllpasses[i].process(apfOutR)
        }

        // Mix original (dry) and reverberated (wet) signal based on intensity
        val wet = intensity * 0.25f
        val dry = 1.0f - (intensity * 0.15f)
        
        reusablePair.left = softClip(left * dry + apfOutL * wet)
        reusablePair.right = softClip(right * dry + apfOutR * wet)

        return reusablePair
    }

    private fun softClip(x: Float): Float {
        return when {
            x > 0.7f -> {
                val diff = x - 0.7f
                0.7f + 0.3f * (diff / (0.3f + diff))
            }
            x < -0.7f -> {
                val diff = -x - 0.7f
                -0.7f - 0.3f * (diff / (0.3f + diff))
            }
            else -> x
        }
    }

    private val reverbDither = com.lastwave.app.effects.dsp.TpdfDither(seed = 0x7E4B_2119)

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return

        val inEnc = inputAudioFormat.encoding
        val inCh = inputAudioFormat.channelCount
        val isStereo = inCh == 2
        val bytesPerSample = com.lastwave.app.effects.dsp.PcmSampleCodec.bytesPerSample(inEnc)
        val inputFrameSize = bytesPerSample * inCh
        if (inputFrameSize <= 0) return
        val frameCount = inputBuffer.remaining() / inputFrameSize
        if (frameCount <= 0) return
        val outBuffer = replaceOutputBuffer(frameCount * 2 * bytesPerSample)
        inputBuffer.order(java.nio.ByteOrder.nativeOrder())
        outBuffer.order(java.nio.ByteOrder.nativeOrder())

        if (!enabled || intensity <= 0.01f || preset == 0) {
            if (isStereo) {
                outBuffer.put(inputBuffer)
            } else {
                for (i in 0 until frameCount) {
                    val s = com.lastwave.app.effects.dsp.PcmSampleCodec.readFloat(inputBuffer, inEnc)
                    com.lastwave.app.effects.dsp.PcmSampleCodec.writeFloat(outBuffer, inEnc, s)
                    com.lastwave.app.effects.dsp.PcmSampleCodec.writeFloat(outBuffer, inEnc, s)
                }
            }
            outBuffer.flip()
            return
        }

        updateEngineParameters(inputAudioFormat.sampleRate)
        val applyDither = inEnc == C.ENCODING_PCM_16BIT

        for (i in 0 until frameCount) {
            val leftIn = com.lastwave.app.effects.dsp.PcmSampleCodec.readFloat(inputBuffer, inEnc)
            val rightIn = if (isStereo) com.lastwave.app.effects.dsp.PcmSampleCodec.readFloat(inputBuffer, inEnc) else leftIn
            val outPair = processSample(leftIn, rightIn)
            if (applyDither) {
                com.lastwave.app.effects.dsp.PcmSampleCodec.writeFloat(outBuffer, inEnc, outPair.left, reverbDither.nextLsb().toFloat())
                com.lastwave.app.effects.dsp.PcmSampleCodec.writeFloat(outBuffer, inEnc, outPair.right, reverbDither.nextLsb().toFloat())
            } else {
                com.lastwave.app.effects.dsp.PcmSampleCodec.writeFloat(outBuffer, inEnc, outPair.left)
                com.lastwave.app.effects.dsp.PcmSampleCodec.writeFloat(outBuffer, inEnc, outPair.right)
            }
        }
        outBuffer.flip()
    }
}

private class CombFilter(val size: Int, feedbackCoeff: Float, dampingCoeff: Float) {
    private val buffer = FloatArray(size)
    private var index = 0
    private var lastOutput = 0f
    
    // Clamp feedback to prevent instability
    private val feedback = feedbackCoeff.coerceIn(0.0f, 0.95f)
    private val damp = dampingCoeff.coerceIn(0.0f, 0.99f)
    
    // Subnormal number prevention (flush-to-zero)
    private val minAmp = 1e-10f

    fun process(input: Float): Float {
        val output = buffer[index]
        
        // Apply damping filter with state clamping
        lastOutput = lastOutput * (1.0f - damp) + output * damp
        lastOutput = if (kotlin.math.abs(lastOutput) < minAmp) 0f else lastOutput
        
        // Feedback loop with amplitude ceiling to prevent explosion
        val feedbackSample = (lastOutput * feedback).coerceIn(-1.0f, 1.0f)
        
        buffer[index] = (input + feedbackSample).coerceIn(-1.5f, 1.5f)
        
        index++
        if (index >= size) {
            index = 0
        }
        return output
    }
    
    fun clear() {
        buffer.fill(0f)
        lastOutput = 0f
        index = 0
    }
}

private class AllpassFilter(val size: Int, val feedback: Float) {
    private val buffer = FloatArray(size)
    private var index = 0
    private val minAmp = 1e-10f

    fun process(input: Float): Float {
        val bufOut = buffer[index]
        
        val output = -input + bufOut
        
        buffer[index] = (input + (bufOut * feedback)).coerceIn(-1.5f, 1.5f)
        
        index++
        if (index >= size) {
            index = 0
        }
        
        return if (kotlin.math.abs(output) < minAmp) 0f else output
    }
    
    fun clear() {
        buffer.fill(0f)
        index = 0
    }
}

private class SamplePair {
    var left = 0f
    var right = 0f
}
