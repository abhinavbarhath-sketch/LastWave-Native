package com.lastwave.app.dsp

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Off-thread PCM WAV impulse-response decoder (PCM16 / PCM24 / PCM32 / Float32).
 * Caps IR duration at 10 seconds to prevent OOM.
 */
object IrWavDecoder {
    private const val MAX_FRAMES = 480_000 // 10 s @ 48 kHz

    data class DecodedIr(
        val interleaved: FloatArray,
        val channels: Int,
        val sampleRate: Int,
    )

    fun decodeWav(bytes: ByteArray): DecodedIr? {
        if (bytes.size < 44) return null
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (bb.getInt(0) != 0x46464952 || bb.getInt(8) != 0x45564157) return null // RIFF / WAVE

        var audioFormat = 0
        var channels = 0
        var sampleRate = 0
        var bitsPerSample = 0
        var dataOffset = -1
        var dataSize = 0

        var pos = 12
        while (pos + 8 <= bytes.size) {
            val chunkId = bb.getInt(pos)
            val chunkSize = bb.getInt(pos + 4).coerceAtLeast(0)
            val body = pos + 8
            if (body + chunkSize > bytes.size) break
            when (chunkId) {
                0x20746d66 -> { // "fmt "
                    if (chunkSize >= 16) {
                        audioFormat = bb.getShort(body).toInt() and 0xFFFF
                        channels = bb.getShort(body + 2).toInt() and 0xFFFF
                        sampleRate = bb.getInt(body + 4)
                        bitsPerSample = bb.getShort(body + 14).toInt() and 0xFFFF
                    }
                }
                0x61746164 -> { // "data"
                    dataOffset = body
                    dataSize = chunkSize
                    break
                }
            }
            pos = body + chunkSize + (chunkSize and 1)
        }

        if (dataOffset < 0 || channels !in listOf(1, 2, 4) || sampleRate <= 0) return null
        val bytesPerSample = bitsPerSample / 8
        if (bytesPerSample !in listOf(2, 3, 4)) return null

        val totalFrames = (dataSize / (bytesPerSample * channels)).coerceAtMost(MAX_FRAMES)
        if (totalFrames <= 0) return null

        val out = FloatArray(totalFrames * channels)
        var p = dataOffset
        for (i in out.indices) {
            out[i] = when {
                audioFormat == 3 && bitsPerSample == 32 -> bb.getFloat(p)
                bitsPerSample == 16 -> bb.getShort(p) / 32768f
                bitsPerSample == 24 -> {
                    val b0 = bytes[p].toInt() and 0xFF
                    val b1 = bytes[p + 1].toInt() and 0xFF
                    val b2 = bytes[p + 2].toInt()
                    ((b0 or (b1 shl 8) or (b2 shl 16)) / 8388608f)
                }
                bitsPerSample == 32 -> bb.getInt(p) / 2147483648f
                else -> 0f
            }
            p += bytesPerSample
        }
        return DecodedIr(out, channels, sampleRate)
    }
}
