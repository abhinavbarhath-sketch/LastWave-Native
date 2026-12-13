package com.lastwave.app.data.mornye

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipInputStream

data class MornyeRegistryEntry(
    val id: String,
    val name: String,
    val displayName: String,
    val version: String,
    val description: String,
    val downloadUrl: String,
    val sha256: String,
    val category: String,
    val tags: List<String> = emptyList(),
)

data class MornyeSflxSettingSpec(
    val key: String,
    val label: String,
    val type: String,
    val defaultValue: String,
    val description: String,
)

data class MornyeSflxManifest(
    val name: String,
    val displayName: String,
    val version: String,
    val description: String,
    val types: List<String>,
    val requiredRuntimeFeatures: List<String>,
    val hasSignedSession: Boolean,
    val settings: List<MornyeSflxSettingSpec>,
) {
    val isDownloadProvider: Boolean
        get() = types.isEmpty() || types.any { it.equals("download_provider", ignoreCase = true) }

    /**
     * Plugins that require Mornye's api.zarz.moe signedSession cannot mint
     * sessions inside LastWave unless the user provides a `customEndpoint`
     * (e.g. hifi-api / qobuz-rest-api).
     */
    val needsCustomEndpointOrMornyeApp: Boolean
        get() = hasSignedSession || requiredRuntimeFeatures.any {
            it.startsWith("signedSession", ignoreCase = true) ||
                it.startsWith("sessionGrant", ignoreCase = true)
        }
}

data class InstalledMornyePlugin(
    val id: String,
    val displayName: String,
    val version: String,
    val description: String,
    val types: List<String>,
    val hasSignedSession: Boolean,
    val requiredFeatures: List<String>,
    val settingsSpecs: List<MornyeSflxSettingSpec>,
    val settingsValues: Map<String, String>,
    val enabled: Boolean,
    val priority: Int,
    val installedAtMs: Long,
) {
    val isDownloadProvider: Boolean
        get() = types.isEmpty() || types.any { it.equals("download_provider", ignoreCase = true) }

    val needsCustomEndpointOrMornyeApp: Boolean
        get() = hasSignedSession || requiredFeatures.any {
            it.startsWith("signedSession", ignoreCase = true) ||
                it.startsWith("sessionGrant", ignoreCase = true)
        }

    val hasCustomEndpointConfigured: Boolean
        get() = settingsValues["customEndpoint"].orEmpty().isNotBlank() ||
            settingsValues["apiBaseUrl"].orEmpty().trim().let {
                it.isNotBlank() && !it.contains("api.zarz.moe", ignoreCase = true)
            }
}

data class ExtractedSflxPackage(
    val manifest: MornyeSflxManifest,
    val indexJs: String,
)

/**
 * Pure parsing for Mornye `.sflx` packages (ZIP containing `manifest.json` +
 * `index.js`) and `registry.json` catalogs.
 */
object MornyeSflxParser {
    const val DEFAULT_REGISTRY_URL =
        "https://raw.githubusercontent.com/mornyeapp/Mornye-Extension/main/registry.json"

    fun parseRegistry(jsonText: String): List<MornyeRegistryEntry> {
        val root = runCatching { JSONObject(jsonText) }.getOrNull() ?: return emptyList()
        val array = root.optJSONArray("extensions") ?: return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optString("id").ifBlank { obj.optString("name") }.trim()
                val downloadUrl = obj.optString("download_url").trim()
                if (id.isBlank() || downloadUrl.isBlank()) continue
                val tags = obj.optJSONArray("tags")?.toStringList().orEmpty()
                add(
                    MornyeRegistryEntry(
                        id = id,
                        name = obj.optString("name").ifBlank { id }.trim(),
                        displayName = obj.optString("display_name").ifBlank { id }.trim(),
                        version = obj.optString("version").trim(),
                        description = obj.optString("description").trim(),
                        downloadUrl = downloadUrl,
                        sha256 = obj.optString("sha256").trim().lowercase(Locale.ROOT),
                        category = obj.optString("category").trim(),
                        tags = tags,
                    ),
                )
            }
        }
    }

    fun parseManifest(jsonText: String): MornyeSflxManifest? {
        val obj = runCatching { JSONObject(jsonText) }.getOrNull() ?: return null
        val name = obj.optString("name").ifBlank { obj.optString("id") }.trim()
        if (name.isBlank()) return null
        val types = obj.optJSONArray("type")?.toStringList().orEmpty()
        val features = obj.optJSONArray("requiredRuntimeFeatures")?.toStringList().orEmpty()
        val settingsArr = obj.optJSONArray("settings")
        val settings = buildList {
            if (settingsArr != null) {
                for (i in 0 until settingsArr.length()) {
                    val s = settingsArr.optJSONObject(i) ?: continue
                    val key = s.optString("key").trim()
                    if (key.isBlank()) continue
                    add(
                        MornyeSflxSettingSpec(
                            key = key,
                            label = s.optString("label").ifBlank { key }.trim(),
                            type = s.optString("type").ifBlank { "string" }.trim(),
                            defaultValue = s.opt("default")?.toString()?.takeUnless { it == "null" } ?: "",
                            description = s.optString("description").trim(),
                        ),
                    )
                }
            }
        }
        return MornyeSflxManifest(
            name = name,
            displayName = obj.optString("displayName").ifBlank { name }.trim(),
            version = obj.optString("version").trim(),
            description = obj.optString("description").trim(),
            types = types,
            requiredRuntimeFeatures = features,
            hasSignedSession = obj.optJSONObject("signedSession") != null,
            settings = settings,
        )
    }

    fun extractSflxArchive(bytes: ByteArray): ExtractedSflxPackage? {
        var manifestJson: String? = null
        var indexJs: String? = null
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val leaf = entry.name.substringAfterLast('/')
                    when (leaf) {
                        "manifest.json" -> manifestJson = zis.readBytes().toString(Charsets.UTF_8)
                        "index.js" -> indexJs = zis.readBytes().toString(Charsets.UTF_8)
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        val manifest = manifestJson?.let(::parseManifest) ?: return null
        val js = indexJs?.takeIf { it.isNotBlank() } ?: return null
        return ExtractedSflxPackage(manifest = manifest, indexJs = js)
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun JSONArray.toStringList(): List<String> = buildList {
        for (i in 0 until length()) {
            val v = optString(i).trim()
            if (v.isNotEmpty()) add(v)
        }
    }
}
