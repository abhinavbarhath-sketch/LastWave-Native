package com.lastwave.app.sofa

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.Locale

/**
 * Background-thread HRIR/.sofa importer.
 *
 * Parses a text .sofa-style file containing per-direction azimuth, elevation
 * and FIR taps and produces an HRTF grid suitable for the native spatial
 * node's `loadHrtfGrid()` (via JNI). All work happens off the audio thread;
 * the parsed [ImportResult] is published on [importResult] and the native
 * side swaps the grid atomically so the audio thread cross-fades click-free.
 *
 * Expected line format (metadata is optional except counts):
 * ```
 * <dir_count>N</dir_count>
 * <tap_count>T</tap_count>
 * <sample_rate>48000</sample_rate>
 * <profile_name>Name</profile_name>
 * <dir index="0">
 * <azimuth>0.0</azimuth>
 * <elevation>0.0</elevation>
 * <fir_l>
 * 0.01
 * ...
 * </fir_l>
 * <fir_r>
 * ...
 * </fir_r>
 * </dir>
 * ```
 * Real binary SOFA files are HDF5; the UI header check rejects those before
 * this parser runs, and the built-in grid remains active for them.
 */
object SofaImporter {

    /** Result of a successful .sofa import. */
    data class ImportResult(
        val profileName: String,
        val azDegrees: FloatArray,
        val elDegrees: FloatArray,
        /** Left-ear FIR data: [dir * taps + tap]. */
        val firL: FloatArray,
        /** Right-ear FIR data, same layout as firL. */
        val firR: FloatArray,
        val dirCount: Int,
        val tapCount: Int,
        val sampleRate: Int,
    )

    private val _importResult = MutableStateFlow<ImportResult?>(null)
    val importResult: StateFlow<ImportResult?> = _importResult.asStateFlow()

    private val _loadingProfile = MutableStateFlow<String?>(null)
    val loadingProfile: StateFlow<String?> = _loadingProfile.asStateFlow()

    /**
     * Attempt to parse a .sofa file from [path] on a background thread.
     * On success publishes [ImportResult] on [importResult]; on failure
     * publishes null and leaves the file name in [loadingProfile] for the UI.
     */
    fun importSofaFile(path: String) {
        _loadingProfile.value = File(path).name
        Thread {
            try {
                val file = File(path).apply {
                    if (!exists()) throw IllegalArgumentException("File not found: $path")
                }
                val header = ByteArray(4)
                file.inputStream().use { it.read(header) }
                // Standard binary AES69 SOFA files use HDF5 magic (\x89HDF); hot-swap via libmysofa.
                val isHdf5 = header[0] == 0x89.toByte() &&
                    header[1] == 'H'.code.toByte() &&
                    header[2] == 'D'.code.toByte() &&
                    header[3] == 'F'.code.toByte()
                if (isHdf5) {
                    val bytes = file.readBytes()
                    com.lastwave.app.playback.SpatialEngineBridge.loadSofaBytesOnActive(file.name, bytes)
                    _loadingProfile.value = null
                    return@Thread
                }
                _importResult.value = parseSofaFile(file)
                _loadingProfile.value = null
            } catch (e: Exception) {
                _importResult.value = null
                e.printStackTrace()
            }
        }.start()
    }

    private fun String.tagValue(): String =
        substringAfter('>').substringBefore('<').trim()

    /** Core line-based parsing; throws IllegalArgumentException on bad input. */
    private fun parseSofaFile(file: File): ImportResult {
        val lines = file.readLines()

        var dirCount = 0
        var tapCount = 0
        var sampleRate = 48000
        var profileName = "Custom HRIR"

        for (raw in lines) {
            val t = raw.trim()
            val lower = t.lowercase(Locale.ROOT)
            when {
                lower.startsWith("<dir_count>") ->
                    dirCount = t.tagValue().toIntOrNull()?.coerceAtLeast(1) ?: 0
                lower.startsWith("<tap_count>") ->
                    tapCount = t.tagValue().toIntOrNull()?.coerceIn(1, 512) ?: 0
                lower.startsWith("<sample_rate>") ->
                    sampleRate = t.tagValue().toIntOrNull()?.coerceAtLeast(8000) ?: sampleRate
                lower.startsWith("<profile_name>") ->
                    profileName = t.tagValue().ifBlank { profileName }
            }
        }

        if (dirCount < 1 || tapCount < 1) {
            throw IllegalArgumentException("Invalid .sofa: dir_count=$dirCount, tap_count=$tapCount")
        }

        val azDegs = FloatArray(dirCount)
        val elDegs = FloatArray(dirCount)
        val firLData = FloatArray(dirCount * tapCount)
        val firRData = FloatArray(dirCount * tapCount)

        var currentDir = -1
        var firSide = 'L'
        var inFir = false
        var firPos = 0
        val firBufL = FloatArray(tapCount)
        val firBufR = FloatArray(tapCount)

        for (raw in lines) {
            val t = raw.trim()
            val lower = t.lowercase(Locale.ROOT)

            if (lower.startsWith("<dir")) {
                val idxText = t.substringAfter("index=\"", "")
                    .substringBefore('"')
                    .ifBlank { t.substringAfter("index='", "").substringBefore('\'') }
                currentDir = idxText.toIntOrNull()
                    ?.coerceIn(0, dirCount - 1)
                    ?: (currentDir + 1).coerceAtMost(dirCount - 1)
                firBufL.fill(0f)
                firBufR.fill(0f)
                continue
            }

            if (currentDir < 0) continue

            when {
                lower.startsWith("<azimuth>") ->
                    azDegs[currentDir] = t.tagValue().toFloatOrNull() ?: 0f
                lower.startsWith("<elevation>") ->
                    elDegs[currentDir] = t.tagValue().toFloatOrNull() ?: 0f
                lower.startsWith("<fir_l>") -> {
                    firSide = 'L'; inFir = true; firPos = 0; firBufL.fill(0f)
                }
                lower.startsWith("<fir_r>") -> {
                    firSide = 'R'; inFir = true; firPos = 0; firBufR.fill(0f)
                }
                lower.startsWith("</fir_l>") -> {
                    inFir = false
                    firBufL.copyInto(firLData, currentDir * tapCount)
                }
                lower.startsWith("</fir_r>") -> {
                    inFir = false
                    firBufR.copyInto(firRData, currentDir * tapCount)
                }
                inFir && t.isNotBlank() && !lower.startsWith("<") -> {
                    val sample = t.toFloatOrNull()?.coerceIn(-1f, 1f) ?: continue
                    if (firPos >= tapCount) continue
                    if (firSide == 'L') firBufL[firPos] = sample else firBufR[firPos] = sample
                    firPos++
                }
            }
        }

        for (i in azDegs.indices) {
            if (!azDegs[i].isFinite() || !elDegs[i].isFinite()) {
                throw IllegalArgumentException("Non-finite azimuth/elevation for dir $i")
            }
        }

        return ImportResult(
            profileName = profileName,
            azDegrees = azDegs,
            elDegrees = elDegs,
            firL = firLData,
            firR = firRData,
            dirCount = dirCount,
            tapCount = tapCount,
            sampleRate = sampleRate,
        )
    }
}
