package com.lastwave.app.sofa

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.lastwave.app.playback.NativeAudioEngine
import java.io.File

sealed interface SofaImportResult {
    data class Success(val fileName: String, val sizeBytes: Int, val savedPath: String) : SofaImportResult
    data class Error(val message: String) : SofaImportResult
}

/**
 * Safe Android document importer & validator for custom `.sofa` HRTF files.
 * Checks HDF5 magic bytes, enforces a 32 MB memory cap, and validates the
 * dataset against libmysofa before persisting a local copy.
 */
object SofaImporter {
    const val MAX_SOFA_BYTES = 32 * 1024 * 1024
    private val HDF5_MAGIC = byteArrayOf(
        0x89.toByte(),
        'H'.code.toByte(),
        'D'.code.toByte(),
        'F'.code.toByte(),
        '\r'.code.toByte(),
        '\n'.code.toByte(),
        0x1A.toByte(),
        '\n'.code.toByte(),
    )

    fun hasValidSofaHeader(bytes: ByteArray): Boolean {
        if (bytes.size < HDF5_MAGIC.size) return false
        for (i in HDF5_MAGIC.indices) {
            if (bytes[i] != HDF5_MAGIC[i]) return false
        }
        return true
    }

    fun validateSofaBytes(bytes: ByteArray, fileName: String?): String? = when {
        bytes.isEmpty() -> "The selected file is empty."
        bytes.size > MAX_SOFA_BYTES -> "This .sofa file is larger than 32 MB and cannot be loaded safely."
        fileName != null && !fileName.endsWith(".sofa", ignoreCase = true) && !hasValidSofaHeader(bytes) ->
            "Please select a valid .sofa HRTF file."
        !hasValidSofaHeader(bytes) ->
            "This file is not a valid SOFA/HDF5 HRTF dataset. Built-in spatial model will remain active."
        else -> null
    }

    fun importSofaUri(
        context: Context,
        uri: Uri,
        nativeEngine: NativeAudioEngine,
    ): SofaImportResult {
        val displayName = resolveDisplayName(context, uri) ?: "custom_hrtf.sofa"
        val bytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val buffer = stream.readBytes()
                buffer
            }
        }.getOrNull() ?: return SofaImportResult.Error("Could not read the selected file.")

        validateSofaBytes(bytes, displayName)?.let { reason ->
            return SofaImportResult.Error(reason)
        }

        val loaded = runCatching { nativeEngine.loadSofaDataset(bytes) }.getOrDefault(false)
        if (!loaded) {
            return SofaImportResult.Error(
                "Could not parse \"$displayName\" as a compatible HRTF profile. Falling back to built-in spatialization.",
            )
        }

        val dir = File(context.filesDir, "hrtf").apply { mkdirs() }
        val target = File(dir, "active_profile.sofa")
        runCatching { target.writeBytes(bytes) }
        return SofaImportResult.Success(
            fileName = displayName,
            sizeBytes = bytes.size,
            savedPath = target.absolutePath,
        )
    }

    fun restoreSavedSofa(context: Context, nativeEngine: NativeAudioEngine): Boolean {
        val target = File(context.filesDir, "hrtf/active_profile.sofa")
        if (!target.exists() || !target.isFile) return false
        val bytes = runCatching { target.readBytes() }.getOrNull() ?: return false
        if (validateSofaBytes(bytes, target.name) != null) return false
        return runCatching { nativeEngine.loadSofaDataset(bytes) }.getOrDefault(false)
    }

    fun clearSavedSofa(context: Context, nativeEngine: NativeAudioEngine) {
        runCatching { nativeEngine.unloadSofaDataset() }
        runCatching { File(context.filesDir, "hrtf/active_profile.sofa").delete() }
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}
