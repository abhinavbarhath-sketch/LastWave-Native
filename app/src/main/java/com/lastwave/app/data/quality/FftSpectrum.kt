package com.lastwave.app.data.quality

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin

/**
 * Pure radix-2 FFT band magnitudes for the measurement lab: Hann-windowed
 * window → log-spaced dB bands (20 Hz–20 kHz). No Android types, so the math
 * is unit-testable and the UI only draws the result.
 */
object FftSpectrum {

    const val BAND_COUNT = 48
    const val MIN_HZ = 20.0
    const val MAX_HZ = 20_000.0

    /** Band centre frequencies, log-spaced. */
    val bandCentersHz: DoubleArray = DoubleArray(BAND_COUNT) { i ->
        MIN_HZ * (MAX_HZ / MIN_HZ).pow(i.toDouble() / (BAND_COUNT - 1))
    }

    /**
     * @param fftSize power of two; samples are zero-padded/truncated to it.
     * @return [BAND_COUNT] dBFS magnitudes (max bin in each band), silence floor -120.
     */
    fun magnitudesDb(samples: FloatArray, sampleRateHz: Int, fftSize: Int = 8192): FloatArray {
        require(fftSize in 256..65536 && (fftSize and (fftSize - 1)) == 0) { "fftSize must be a power of two" }
        if (samples.isEmpty() || sampleRateHz <= 0) return FloatArray(BAND_COUNT) { -120f }
        val re = DoubleArray(fftSize)
        val im = DoubleArray(fftSize)
        val n = minOf(samples.size, fftSize)
        for (i in 0 until n) {
            val w = 0.5 * (1 - cos(2 * PI * i / (n - 1).coerceAtLeast(1)))
            re[i] = samples[i].toDouble() * w
        }
        fft(re, im)
        val mags = DoubleArray(fftSize / 2) { bin ->
            val m = kotlin.math.sqrt(re[bin] * re[bin] + im[bin] * im[bin]) * 2.0 / n
            20 * log10(m.coerceAtLeast(1e-9))
        }
        val out = FloatArray(BAND_COUNT) { -120f }
        for (bin in 1 until mags.size) {
            val hz = bin.toDouble() * sampleRateHz / fftSize
            if (hz < MIN_HZ || hz > MAX_HZ) continue
            val band = ((kotlin.math.ln(hz / MIN_HZ) / kotlin.math.ln(MAX_HZ / MIN_HZ)) * (BAND_COUNT - 1))
                .toInt().coerceIn(0, BAND_COUNT - 1)
            if (mags[bin].toFloat() > out[band]) out[band] = mags[bin].toFloat()
        }
        return out
    }

    /** bin index of the strongest band, for peak readouts/tests; -1 when silent. */
    fun peakBand(samples: FloatArray, sampleRateHz: Int, fftSize: Int = 8192): Int =
        magnitudesDb(samples, sampleRateHz, fftSize).withIndex().maxByOrNull { it.value }?.index ?: -1

    private fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2 * PI / len
            val wr = cos(ang)
            val wi = sin(ang)
            for (i in 0 until n step len) {
                var cwr = 1.0
                var cwi = 0.0
                for (k in 0 until len / 2) {
                    val ur = re[i + k]
                    val ui = im[i + k]
                    val vr = re[i + k + len / 2] * cwr - im[i + k + len / 2] * cwi
                    val vi = re[i + k + len / 2] * cwi + im[i + k + len / 2] * cwr
                    re[i + k] = ur + vr
                    im[i + k] = ui + vi
                    re[i + k + len / 2] = ur - vr
                    im[i + k + len / 2] = ui - vi
                    val nwr = cwr * wr - cwi * wi
                    cwi = cwr * wi + cwi * wr
                    cwr = nwr
                }
            }
            len = len shl 1
        }
    }
}
