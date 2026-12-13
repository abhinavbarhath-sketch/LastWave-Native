package com.lastwave.app.data.mornye

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages installed Mornye `.sflx` plugins and the community extension
 * registry (`mornyeapp/Mornye-Extension`).
 */
@Singleton
class MornyeSflxRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val okHttpClient: OkHttpClient,
) {
    private val prefs by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val pluginsDir: File
        get() = File(context.filesDir, PLUGINS_DIR).apply { mkdirs() }

    private val _installedPlugins = MutableStateFlow<List<InstalledMornyePlugin>>(emptyList())
    val installedPlugins: StateFlow<List<InstalledMornyePlugin>> = _installedPlugins.asStateFlow()

    private val _registryEntries = MutableStateFlow<List<MornyeRegistryEntry>>(emptyList())
    val registryEntries: StateFlow<List<MornyeRegistryEntry>> = _registryEntries.asStateFlow()

    private val _registryLoading = MutableStateFlow(false)
    val registryLoading: StateFlow<Boolean> = _registryLoading.asStateFlow()

    private val _registryError = MutableStateFlow<String?>(null)
    val registryError: StateFlow<String?> = _registryError.asStateFlow()

    private val _customRegistries = MutableStateFlow<List<String>>(emptyList())
    val customRegistries: StateFlow<List<String>> = _customRegistries.asStateFlow()

    init {
        refreshInstalled()
        _customRegistries.value = loadCustomRegistries()
    }

    fun refreshInstalled() {
        _installedPlugins.value = loadInstalledFromDisk()
    }

    suspend fun refreshRegistry(registryUrl: String = MornyeSflxParser.DEFAULT_REGISTRY_URL): Result<List<MornyeRegistryEntry>> =
        withContext(Dispatchers.IO) {
            _registryLoading.value = true
            _registryError.value = null
            try {
                val urls = (listOf(registryUrl) + _customRegistries.value).distinct()
                val merged = linkedMapOf<String, MornyeRegistryEntry>()
                var lastError: String? = null
                for (url in urls) {
                    try {
                        val request = Request.Builder().url(url).get().build()
                        okHttpClient.newCall(request).execute().use { response ->
                            if (!response.isSuccessful) error("HTTP ${response.code}")
                            val body = response.body?.string().orEmpty()
                            MornyeSflxParser.parseRegistry(body).forEach { entry ->
                                merged.putIfAbsent(entry.id, entry)
                            }
                        }
                    } catch (e: Exception) {
                        lastError = e.message ?: e.javaClass.simpleName
                    }
                }
                val result = merged.values.toList()
                _registryEntries.value = result
                if (result.isEmpty() && lastError != null) {
                    _registryError.value = lastError
                    Result.failure(IllegalStateException(lastError))
                } else {
                    Result.success(result)
                }
            } catch (e: Exception) {
                val msg = e.message ?: e.javaClass.simpleName
                _registryError.value = msg
                Result.failure(e)
            } finally {
                _registryLoading.value = false
            }
        }

    /**
     * Installs either a direct `.sflx` archive URL or registers a custom
     * `registry.json` URL (auto-detected by `.json` suffix or JSON payload).
     */
    suspend fun addPluginOrRegistryUrl(rawUrl: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val url = rawUrl.trim()
            require(url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)) {
                "Enter an http:// or https:// URL"
            }
            val request = Request.Builder().url(url).get().build()
            val bytes = okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) error("HTTP ${response.code}")
                response.body?.bytes() ?: error("Empty response")
            }
            val trimmedText = runCatching { bytes.toString(Charsets.UTF_8).trimStart() }.getOrNull()
            if (url.endsWith(".json", ignoreCase = true) || trimmedText?.startsWith("{") == true) {
                val parsed = MornyeSflxParser.parseRegistry(trimmedText.orEmpty())
                require(parsed.isNotEmpty()) { "No extensions found in registry JSON" }
                val updated = (_customRegistries.value + url).distinct()
                saveCustomRegistries(updated)
                _customRegistries.value = updated
                refreshRegistry()
                "Added registry (${parsed.size} plugins)"
            } else {
                val installed = installFromBytes(bytes)
                "Installed ${installed.displayName} v${installed.version}"
            }
        }
    }

    fun removeCustomRegistry(url: String) {
        val updated = _customRegistries.value.filterNot { it == url }
        saveCustomRegistries(updated)
        _customRegistries.value = updated
    }

    suspend fun installFromRegistry(entry: MornyeRegistryEntry): Result<InstalledMornyePlugin> =
        withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder().url(entry.downloadUrl).get().build()
                val bytes = okHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) error("Download failed (HTTP ${response.code})")
                    response.body?.bytes() ?: error("Empty plugin archive")
                }
                if (entry.sha256.isNotBlank()) {
                    val actual = MornyeSflxParser.sha256Hex(bytes)
                    if (!actual.equals(entry.sha256, ignoreCase = true)) {
                        error("SHA-256 mismatch for ${entry.id}")
                    }
                }
                installFromBytes(bytes, preferredId = entry.id)
            }
        }

    suspend fun installFromUri(uri: Uri): Result<InstalledMornyePlugin> =
        withContext(Dispatchers.IO) {
            runCatching {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: error("Could not read selected .sflx file")
                installFromBytes(bytes)
            }
        }

    fun installFromBytes(bytes: ByteArray, preferredId: String? = null): InstalledMornyePlugin {
        val extracted = MornyeSflxParser.extractSflxArchive(bytes)
            ?: error("Invalid .sflx archive (missing manifest.json or index.js)")
        val pluginId = sanitizeId(preferredId?.takeIf { it.isNotBlank() } ?: extracted.manifest.name)
        val dir = File(pluginsDir, pluginId).apply { mkdirs() }
        val manifestJson = JSONObject().apply {
            put("name", extracted.manifest.name)
            put("displayName", extracted.manifest.displayName)
            put("version", extracted.manifest.version)
            put("description", extracted.manifest.description)
            put("type", JSONArray(extracted.manifest.types))
            put("requiredRuntimeFeatures", JSONArray(extracted.manifest.requiredRuntimeFeatures))
            if (extracted.manifest.hasSignedSession) put("signedSession", JSONObject())
            put(
                "settings",
                JSONArray().apply {
                    extracted.manifest.settings.forEach { s ->
                        put(
                            JSONObject().apply {
                                put("key", s.key)
                                put("label", s.label)
                                put("type", s.type)
                                put("default", s.defaultValue)
                                put("description", s.description)
                            },
                        )
                    }
                },
            )
        }
        File(dir, MANIFEST_FILE).writeText(manifestJson.toString(), Charsets.UTF_8)
        File(dir, INDEX_JS_FILE).writeText(extracted.indexJs, Charsets.UTF_8)

        val current = loadMetadataMap().toMutableMap()
        val existingMeta = current[pluginId]
        val nextPriority = existingMeta?.priority ?: ((current.values.maxOfOrNull { it.priority } ?: -1) + 1)
        val mergedSettings = buildMap {
            extracted.manifest.settings.forEach { spec ->
                if (spec.defaultValue.isNotEmpty()) put(spec.key, spec.defaultValue)
            }
            existingMeta?.settingsValues?.forEach { (k, v) -> put(k, v) }
        }
        current[pluginId] = PluginMeta(
            enabled = existingMeta?.enabled ?: true,
            priority = nextPriority,
            installedAtMs = System.currentTimeMillis(),
            settingsValues = mergedSettings,
        )
        saveMetadataMap(current)
        refreshInstalled()
        return _installedPlugins.value.first { it.id == pluginId }
    }

    fun setPluginEnabled(id: String, enabled: Boolean) {
        val current = loadMetadataMap().toMutableMap()
        val meta = current[id] ?: return
        current[id] = meta.copy(enabled = enabled)
        saveMetadataMap(current)
        refreshInstalled()
    }

    fun updatePluginSettings(id: String, values: Map<String, String>) {
        val current = loadMetadataMap().toMutableMap()
        val meta = current[id] ?: return
        current[id] = meta.copy(settingsValues = values)
        saveMetadataMap(current)
        refreshInstalled()
    }

    fun uninstall(id: String) {
        File(pluginsDir, sanitizeId(id)).deleteRecursively()
        val current = loadMetadataMap().toMutableMap()
        current.remove(id)
        saveMetadataMap(current)
        refreshInstalled()
    }

    fun readPluginCode(id: String): String? {
        val file = File(File(pluginsDir, sanitizeId(id)), INDEX_JS_FILE)
        return if (file.isFile) runCatching { file.readText(Charsets.UTF_8) }.getOrNull() else null
    }

    fun pluginSharedPreferences(id: String) =
        context.getSharedPreferences("mornye_plugin_storage_${sanitizeId(id)}", Context.MODE_PRIVATE)

    private fun loadInstalledFromDisk(): List<InstalledMornyePlugin> {
        val metaMap = loadMetadataMap()
        val dirs = pluginsDir.listFiles()?.filter { it.isDirectory }.orEmpty()
        return dirs.mapNotNull { dir ->
            val manifestFile = File(dir, MANIFEST_FILE)
            val jsFile = File(dir, INDEX_JS_FILE)
            if (!manifestFile.isFile || !jsFile.isFile) return@mapNotNull null
            val manifest = runCatching {
                MornyeSflxParser.parseManifest(manifestFile.readText(Charsets.UTF_8))
            }.getOrNull() ?: return@mapNotNull null
            val id = dir.name
            val meta = metaMap[id] ?: PluginMeta(
                enabled = true,
                priority = Int.MAX_VALUE,
                installedAtMs = manifestFile.lastModified(),
                settingsValues = manifest.settings.associate { it.key to it.defaultValue },
            )
            InstalledMornyePlugin(
                id = id,
                displayName = manifest.displayName,
                version = manifest.version,
                description = manifest.description,
                types = manifest.types,
                hasSignedSession = manifest.hasSignedSession,
                requiredFeatures = manifest.requiredRuntimeFeatures,
                settingsSpecs = manifest.settings,
                settingsValues = meta.settingsValues,
                enabled = meta.enabled,
                priority = meta.priority,
                installedAtMs = meta.installedAtMs,
            )
        }.sortedWith(compareBy<InstalledMornyePlugin> { it.priority }.thenBy { it.displayName.lowercase(Locale.ROOT) })
    }

    private data class PluginMeta(
        val enabled: Boolean,
        val priority: Int,
        val installedAtMs: Long,
        val settingsValues: Map<String, String>,
    )

    private fun loadMetadataMap(): Map<String, PluginMeta> {
        val raw = prefs.getString(KEY_METADATA, null) ?: return emptyMap()
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyMap()
        return buildMap {
            root.keys().forEach { id ->
                val obj = root.optJSONObject(id) ?: return@forEach
                val settingsObj = obj.optJSONObject("settings")
                val settings = buildMap {
                    settingsObj?.keys()?.forEach { k ->
                        put(k, settingsObj.optString(k))
                    }
                }
                put(
                    id,
                    PluginMeta(
                        enabled = obj.optBoolean("enabled", true),
                        priority = obj.optInt("priority", 0),
                        installedAtMs = obj.optLong("installedAtMs", 0L),
                        settingsValues = settings,
                    ),
                )
            }
        }
    }

    private fun saveMetadataMap(map: Map<String, PluginMeta>) {
        val root = JSONObject()
        map.forEach { (id, meta) ->
            root.put(
                id,
                JSONObject().apply {
                    put("enabled", meta.enabled)
                    put("priority", meta.priority)
                    put("installedAtMs", meta.installedAtMs)
                    put("settings", JSONObject(meta.settingsValues))
                },
            )
        }
        prefs.edit().putString(KEY_METADATA, root.toString()).apply()
    }

    private fun sanitizeId(raw: String): String =
        raw.trim().replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "plugin" }

    private fun loadCustomRegistries(): List<String> {
        val raw = prefs.getString(KEY_CUSTOM_REGISTRIES, null) ?: return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val u = arr.optString(i).trim()
                if (u.isNotEmpty()) add(u)
            }
        }
    }

    private fun saveCustomRegistries(urls: List<String>) {
        prefs.edit().putString(KEY_CUSTOM_REGISTRIES, JSONArray(urls).toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "mornye_plugins_prefs"
        private const val KEY_METADATA = "plugins_meta_json"
        private const val KEY_CUSTOM_REGISTRIES = "custom_registries_json"
        private const val PLUGINS_DIR = "mornye_plugins"
        private const val MANIFEST_FILE = "manifest.json"
        private const val INDEX_JS_FILE = "index.js"
    }
}
