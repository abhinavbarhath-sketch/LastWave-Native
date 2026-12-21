package com.lastwave.app.data.download

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

enum class AcoustiQVerdictKind {
    GENUINE,
    SUSPICIOUS,
    FAKE,
    UNCLEAR,
    ERROR,
}

data class AcoustiQAnalysisResult(
    val cutoffKhz: Double,
    val slopeDropDb: Double,
    val purityScore: Int,
    val verdict: String,
    val status: AcoustiQVerdictKind,
    val isFake24: Boolean,
    val spectrumBands: List<Float>,
    val spectrogramMatrix: List<List<Float>>,
    val displayMaxKhz: Double,
)

/**
 * Pure-Kotlin port of Clash-Projects/acoustiq's `StftEngine` + 24-bit LSB padding check.
 *
 * 1. Hann-windowed 2048-sample Radix-2 FFT slices averaged in linear power (Welch PSD).
 * 2. Median reference band (1-5 kHz) energy; cutoff at `(midEnergy - 38 dB)` with
 *    3-consecutive-bin validation.
 * 3. Brick-wall slope penalty (cutoff .. cutoff + 1.5 kHz) and psychoacoustic subband
 *    hole penalty (15-21 kHz).
 * 4. Continuous purity score (10..99) with Hi-Res (>48 kHz) and zero-padded 24-bit guards.
 * 5. Adaptive 96x96 spectrogram matrix scaled from 15th percentile to peak dB.
 */
object AcoustiQForensics {

    const val FFT_SIZE = 2048
    private const val HALF_SIZE = FFT_SIZE / 2
    private const val MIN_POWER = 1e-12
    const val SPECTROGRAM_COLS = 96
    const val SPECTROGRAM_ROWS = 96

    fun unverifiedResult(message: String = "Audio stream decode error (File unreadable or corrupt)"): AcoustiQAnalysisResult =
        AcoustiQAnalysisResult(
            cutoffKhz = 0.0,
            slopeDropDb = 0.0,
            purityScore = 0,
            verdict = message,
            status = AcoustiQVerdictKind.UNCLEAR,
            isFake24 = false,
            spectrumBands = List(128) { 0.05f },
            spectrogramMatrix = emptyList(),
            displayMaxKhz = 24.0,
        )

    fun analyzePcm(
        rawSamples: FloatArray,
        sampleRate: Int,
        statedBitDepth: Int = 16,
        isFake24: Boolean = false,
    ): AcoustiQAnalysisResult {
        if (rawSamples.size < FFT_SIZE || sampleRate <= 0) {
            return unverifiedResult()
        }

        val nyquistKhz = sampleRate / 2000.0
        val numSlices = rawSamples.size / FFT_SIZE

        val accumPower = DoubleArray(HALF_SIZE)
        val sliceDbList = ArrayList<DoubleArray>(numSlices)

        val window = hannWindow(FFT_SIZE)
        val sliceWork = DoubleArray(FFT_SIZE)

        for (s in 0 until numSlices) {
            val base = s * FFT_SIZE
            for (i in 0 until FFT_SIZE) {
                sliceWork[i] = rawSamples[base + i].toDouble() * window[i]
            }
            val powerSlice = computePowerSliceFromWindowed(sliceWork, sampleRate)
            val psdDbSlice = DoubleArray(HALF_SIZE)
            for (i in 0 until HALF_SIZE) {
                accumPower[i] += powerSlice[i]
                psdDbSlice[i] = 10.0 * log10(max(powerSlice[i], MIN_POWER))
            }
            sliceDbList += psdDbSlice
        }

        val welchPsdDb = DoubleArray(HALF_SIZE)
        val invSlices = if (numSlices > 0) 1.0 / numSlices else 1.0
        for (i in 0 until HALF_SIZE) {
            welchPsdDb[i] = 10.0 * log10(max(accumPower[i] * invSlices, MIN_POWER))
        }

        val binWidthKhz = nyquistKhz / HALF_SIZE

        // Reference band (1-5 kHz) median energy; fall back to peak only for sparse pure tones
        // where almost every bin sits at the -120 dB noise floor.
        val idx1k = (1.0 / binWidthKhz).roundToInt().coerceIn(0, HALF_SIZE - 1)
        val idx5k = (5.0 / binWidthKhz).roundToInt().coerceIn(0, HALF_SIZE - 1)
        val midBand = ArrayList<Double>(max(1, idx5k - idx1k + 1))
        for (i in idx1k..idx5k) midBand += welchPsdDb[i]
        midBand.sort()
        val medianMid = if (midBand.isNotEmpty()) midBand[midBand.size / 2] else -40.0
        val peakMid = if (midBand.isNotEmpty()) midBand.last() else -40.0
        val midEnergy = if (medianMid <= -100.0 && peakMid > -95.0) peakMid else medianMid

        // Cutoff detection at (midEnergy - 38 dB) with 3-consecutive-bin guard
        val thresholdDb = midEnergy - 38.0
        var cutoffIdx = HALF_SIZE - 1
        for (i in (HALF_SIZE - 3) downTo 2) {
            if (welchPsdDb[i] >= thresholdDb &&
                welchPsdDb[i - 1] >= thresholdDb &&
                welchPsdDb[i - 2] >= thresholdDb
            ) {
                cutoffIdx = i
                break
            }
        }

        val rawCutoffKhz = ((cutoffIdx * binWidthKhz) * 10.0).roundToInt() / 10.0
        val cutoffKhz = rawCutoffKhz.coerceIn(min(10.0, nyquistKhz), nyquistKhz)

        // Brickwall roll-off slope between cutoff and cutoff + 1.5 kHz
        val idxCutoff = (cutoffKhz / binWidthKhz).roundToInt().coerceIn(0, HALF_SIZE - 1)
        val idxAfter = ((cutoffKhz + 1.5) / binWidthKhz).roundToInt().coerceIn(0, HALF_SIZE - 1)
        val slopeDropDb = (((welchPsdDb[idxCutoff] - welchPsdDb[idxAfter]).coerceIn(0.0, 60.0)) * 10.0).roundToInt() / 10.0

        // Psychoacoustic spectral holes in 15-21 kHz
        val idx15k = (15.0 / binWidthKhz).roundToInt().coerceIn(0, HALF_SIZE - 1)
        val idx21k = (min(21.0, nyquistKhz) / binWidthKhz).roundToInt().coerceIn(0, HALF_SIZE - 1)
        var emptyBins = 0
        var totalHiBins = 0
        val holeThreshold = midEnergy - 48.0
        if (idx21k >= idx15k) {
            for (i in idx15k..idx21k) {
                totalHiBins++
                if (welchPsdDb[i] < holeThreshold) emptyBins++
            }
        }
        val emptySubbandsRatio = if (totalHiBins > 0) emptyBins.toDouble() / totalHiBins else 0.0

        val displayMaxKhz = max(
            cutoffKhz,
            if (cutoffKhz > 23.5 && nyquistKhz > 24.0) nyquistKhz else min(nyquistKhz, 24.0),
        )
        val maxDisplayBin = min(
            HALF_SIZE,
            max(1, ((displayMaxKhz / nyquistKhz) * HALF_SIZE).roundToInt()),
        )

        // 96x96 Spectrogram matrix + adaptive dynamic range scaling (15th percentile to max)
        val colStep = max(1, (numSlices - 1) / SPECTROGRAM_COLS)
        val binStep = max(1, maxDisplayBin / SPECTROGRAM_ROWS)
        val rawMatrix = ArrayList<DoubleArray>(SPECTROGRAM_COLS)
        val allDb = ArrayList<Double>(SPECTROGRAM_COLS * SPECTROGRAM_ROWS)

        for (s in 0 until numSlices) {
            if (s % colStep == 0 && rawMatrix.size < SPECTROGRAM_COLS) {
                val psdSlice = sliceDbList[s]
                val rowEnergies = DoubleArray(SPECTROGRAM_ROWS)
                for (r in 0 until SPECTROGRAM_ROWS) {
                    var sumDb = 0.0
                    val startB = r * binStep
                    var count = 0
                    var k = 0
                    while (k < binStep && (startB + k) < maxDisplayBin) {
                        sumDb += psdSlice[startB + k]
                        count++
                        k++
                    }
                    val avgDb = if (count > 0) sumDb / count else -120.0
                    rowEnergies[r] = avgDb
                    allDb += avgDb
                }
                rawMatrix += rowEnergies
            }
        }

        allDb.sort()
        val vmin = if (allDb.isNotEmpty()) allDb[floor(allDb.size * 0.15).toInt()] else -100.0
        val vmax = if (allDb.isNotEmpty()) allDb.last() else -20.0
        val dynamicRange = max(30.0, vmax - vmin)

        val spectrogramMatrix = ArrayList<List<Float>>(SPECTROGRAM_COLS)
        for (col in rawMatrix) {
            spectrogramMatrix += List(col.size) { idx ->
                ((col[idx] - vmin) / dynamicRange).toFloat().coerceIn(0.02f, 1.0f)
            }
        }
        while (spectrogramMatrix.size < SPECTROGRAM_COLS) {
            spectrogramMatrix += if (spectrogramMatrix.isNotEmpty()) {
                spectrogramMatrix.last().toList()
            } else {
                List(SPECTROGRAM_ROWS) { 0.04f }
            }
        }

        // Continuous dynamic forensic scoring (10..99)
        val baseScore = when {
            cutoffKhz >= 21.0 -> {
                val nyquistRange = max(1.0, nyquistKhz - 21.0)
                val progress = ((cutoffKhz - 21.0) / nyquistRange).coerceIn(0.0, 1.0)
                95.0 + 4.0 * progress
            }
            cutoffKhz >= 18.5 -> 78.0 + 17.0 * ((cutoffKhz - 18.5) / 2.5)
            cutoffKhz >= 16.0 -> 38.0 + 40.0 * ((cutoffKhz - 16.0) / 2.5)
            else -> 10.0 + 28.0 * min(1.0, max(0.0, (cutoffKhz - 10.0) / 6.0))
        }

        val penaltyBrickwall = min(18.0, max(0.0, (slopeDropDb - 14.0) * 0.75))
        val penaltyHoles = min(15.0, max(0.0, (emptySubbandsRatio - 0.05) * 60.0))
        val rawScore = baseScore - penaltyBrickwall - penaltyHoles

        var score: Int
        var verdict: String
        var status: AcoustiQVerdictKind

        if (sampleRate > 48_000) {
            val rateKhz = sampleRate / 1000
            when {
                cutoffKhz < 22.5 -> {
                    score = rawScore.coerceIn(10.0, 30.0).roundToInt()
                    verdict = "Upscaled Hi-Res ($rateKhz kHz · ${formatOneDecimal(cutoffKhz)} kHz cutoff)"
                    status = AcoustiQVerdictKind.FAKE
                }
                cutoffKhz < 24.0 -> {
                    score = rawScore.coerceIn(10.0, 55.0).roundToInt()
                    verdict = "Early Cutoff (${formatOneDecimal(cutoffKhz)} kHz shelf)"
                    status = AcoustiQVerdictKind.SUSPICIOUS
                }
                else -> {
                    score = rawScore.coerceIn(10.0, 99.0).roundToInt()
                    verdict = "Hi-Res Studio Master ($rateKhz kHz)"
                    status = AcoustiQVerdictKind.GENUINE
                }
            }
        } else {
            score = rawScore.coerceIn(10.0, 99.0).roundToInt()
            val cStr = formatOneDecimal(cutoffKhz)
            when {
                score >= 90 -> {
                    verdict = "Studio Master · Full Bandwidth ($cStr kHz)"
                    status = AcoustiQVerdictKind.GENUINE
                }
                score >= 80 -> {
                    verdict = "Lossless ($cStr kHz roll-off)"
                    status = AcoustiQVerdictKind.GENUINE
                }
                score >= 65 -> {
                    verdict = "Likely 320 kbps Upscale ($cStr kHz cutoff)"
                    status = AcoustiQVerdictKind.SUSPICIOUS
                }
                score >= 50 -> {
                    verdict = "Suspect Lossy Upscale ($cStr kHz cutoff)"
                    status = AcoustiQVerdictKind.SUSPICIOUS
                }
                score >= 30 -> {
                    verdict = "Lossy Transcode ($cStr kHz cutoff)"
                    status = AcoustiQVerdictKind.FAKE
                }
                else -> {
                    verdict = "Heavy Compression Upscale ($cStr kHz)"
                    status = AcoustiQVerdictKind.FAKE
                }
            }
        }

        if (isFake24) {
            score = (score * 0.75).roundToInt().coerceIn(10, 99)
            verdict = "Zero-Padded 24-bit · $verdict"
            status = AcoustiQVerdictKind.FAKE
        }

        // 128 normalized Welch spectrum bands
        val numBands = 128
        val bandStep = max(1, maxDisplayBin / numBands)
        val bands = List(numBands) { b ->
            var sum = 0.0
            val start = b * bandStep
            var count = 0
            var k = 0
            while (k < bandStep && (start + k) < maxDisplayBin) {
                sum += welchPsdDb[start + k]
                count++
                k++
            }
            val avgDb = if (count > 0) sum / count else -120.0
            ((avgDb - vmin) / dynamicRange).toFloat().coerceIn(0.04f, 1.0f)
        }

        return AcoustiQAnalysisResult(
            cutoffKhz = cutoffKhz,
            slopeDropDb = slopeDropDb,
            purityScore = score,
            verdict = verdict,
            status = status,
            isFake24 = isFake24,
            spectrumBands = bands,
            spectrogramMatrix = spectrogramMatrix,
            displayMaxKhz = displayMaxKhz,
        )
    }

    /**
     * Exact port of AcoustiQ's `MediaCodecPcmDecoder.isLowByteEntropyPadded`:
     * detects 16-bit audio zero-padded into a 24-bit container by measuring LSB byte entropy.
     */
    fun isLowByteEntropyPadded(
        statedBitDepth: Int,
        lsbCounts: IntArray,
        totalObserved: Int,
    ): Boolean {
        if (statedBitDepth < 24 || totalObserved <= 200) return false
        var entropy = 0.0
        for (count in lsbCounts) {
            if (count > 0) {
                val p = count.toDouble() / totalObserved.toDouble()
                entropy -= p * log2(p)
            }
        }
        val zeroRatio = lsbCounts[0].toDouble() / totalObserved.toDouble()
        return zeroRatio > 0.95 || entropy < 1.0
    }

    private fun computePowerSliceFromWindowed(windowedReal: DoubleArray, sampleRate: Int): DoubleArray {
        val real = windowedReal.copyOf()
        val imag = DoubleArray(FFT_SIZE)
        cooleyTukeyFft(real, imag, FFT_SIZE)
        val scale = FFT_SIZE.toDouble() * sampleRate.toDouble()
        return DoubleArray(HALF_SIZE) { i ->
            (real[i] * real[i] + imag[i] * imag[i]) / scale
        }
    }

    /** In-place iterative Radix-2 Cooley-Tukey FFT shared across forensic analyzers. */
    internal fun cooleyTukeyFft(real: DoubleArray, imag: DoubleArray, n: Int) {
        var j = 0
        for (i in 0 until n - 1) {
            if (i < j) {
                val tr = real[i]; real[i] = real[j]; real[j] = tr
                val ti = imag[i]; imag[i] = imag[j]; imag[j] = ti
            }
            var k = n / 2
            while (k <= j) {
                j -= k
                k /= 2
            }
            j += k
        }
        var len = 2
        while (len <= n) {
            val ang = -2.0 * PI / len
            val wLenReal = cos(ang)
            val wLenImag = sin(ang)
            var i = 0
            while (i < n) {
                var wReal = 1.0
                var wImag = 0.0
                val halfLen = len / 2
                for (k in 0 until halfLen) {
                    val u = i + k
                    val v = u + halfLen
                    val vr = real[v] * wReal - imag[v] * wImag
                    val vi = real[v] * wImag + imag[v] * wReal
                    real[v] = real[u] - vr
                    imag[v] = imag[u] - vi
                    real[u] += vr
                    imag[u] += vi
                    val nextWReal = wReal * wLenReal - wImag * wLenImag
                    wImag = wReal * wLenImag + wImag * wLenReal
                    wReal = nextWReal
                }
                i += len
            }
            len = len shl 1
        }
    }

    private fun hannWindow(size: Int): DoubleArray = DoubleArray(size) { i ->
        0.5 * (1.0 - cos((2.0 * PI * i) / (size - 1)))
    }

    private fun formatOneDecimal(value: Double): String {
        val tenths = (value * 10.0).roundToInt()
        val whole = tenths / 10
        val frac = abs(tenths % 10)
        return "$whole.$frac"
    }
}
