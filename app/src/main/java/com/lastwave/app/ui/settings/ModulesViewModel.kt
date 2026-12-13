package com.lastwave.app.ui.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lastwave.app.data.local.SettingsPreferences
import com.lastwave.app.data.plugin.InstalledProviderModule
import com.lastwave.app.data.plugin.ModuleInstallResult
import com.lastwave.app.data.plugin.ModuleManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import com.lastwave.app.data.lossless.LosslessMusicApi
import com.lastwave.app.data.lossless.NativeSecrets
import com.lastwave.app.data.mornye.InstalledMornyePlugin
import com.lastwave.app.data.mornye.MornyeBridge
import com.lastwave.app.data.mornye.MornyeRegistryEntry
import com.lastwave.app.data.mornye.MornyeSflxRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Mornye app presence snapshot for the Provider Modules screen. */
data class MornyeStatus(
    val installed: Boolean = false,
    val versionName: String? = null,
    val autoDownload: Boolean = false,
)

/**
 * Settings -> Provider Modules: install (.lwp), enable/disable, remove.
 * Resolution itself runs in the player; this screen only manages packages.
 */
@HiltViewModel
class ModulesViewModel @Inject constructor(
    private val moduleManager: ModuleManager,
    private val settingsPreferences: SettingsPreferences,
    private val nativeSecrets: NativeSecrets,
    private val losslessMusicApi: LosslessMusicApi,
    private val mornyeBridge: MornyeBridge,
    private val mornyeSflxRepository: MornyeSflxRepository,
) : ViewModel() {

    private val refreshTick = MutableStateFlow(0)

    val modules: StateFlow<List<InstalledProviderModule>> = refreshTick
        .flatMapLatest { flow { emit(moduleManager.list()) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    val preferModules: StateFlow<Boolean> = settingsPreferences.settings
        .map { it.preferProviderModules }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val addonUrl: StateFlow<String?> = settingsPreferences.addonUrl
    val addonName: StateFlow<String?> = settingsPreferences.addonName
    val addonEnabled: StateFlow<Boolean> = settingsPreferences.addonEnabled
    val httpAddons: StateFlow<List<com.lastwave.app.data.local.HttpAddonConfig>> = settingsPreferences.httpAddons
    val jioSaavnEnabled: StateFlow<Boolean> = settingsPreferences.jioSaavnEnabled

    private val _addonHealth = MutableStateFlow<com.lastwave.app.data.addon.AddonHealth?>(null)
    val addonHealth: StateFlow<com.lastwave.app.data.addon.AddonHealth?> = _addonHealth.asStateFlow()

    private val _addonHealthMap = MutableStateFlow<Map<String, com.lastwave.app.data.addon.AddonHealth>>(emptyMap())
    val addonHealthMap: StateFlow<Map<String, com.lastwave.app.data.addon.AddonHealth>> = _addonHealthMap.asStateFlow()
    private var addonStatusRefreshJob: Job? = null

    fun setPreferModules(enabled: Boolean) {
        viewModelScope.launch {
            runCatching { settingsPreferences.setPreferProviderModules(enabled) }
        }
    }

    fun setJioSaavnEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsPreferences.setJioSaavnEnabled(enabled) }
    }

    val mornyeEnabled: StateFlow<Boolean> = settingsPreferences.mornyeEnabled
    val mornyeFolder: StateFlow<String> = settingsPreferences.mornyeFolder
    val mornyeTidalEndpoint: StateFlow<String> = settingsPreferences.mornyeTidalEndpoint
    val mornyeQobuzEndpoint: StateFlow<String> = settingsPreferences.mornyeQobuzEndpoint
    val mornyeQobuzApiKey: StateFlow<String> = settingsPreferences.mornyeQobuzApiKey

    private val _mornyeStatus = MutableStateFlow(MornyeStatus())
    val mornyeStatus: StateFlow<MornyeStatus> = _mornyeStatus.asStateFlow()

    init {
        refreshMornyeStatus()
    }

    /** Re-checks Mornye presence; called on init and whenever the screen resumes. */
    fun refreshMornyeStatus() {
        viewModelScope.launch {
            _mornyeStatus.value = withContext(Dispatchers.IO) {
                MornyeStatus(
                    installed = mornyeBridge.isInstalled(),
                    versionName = mornyeBridge.installedVersion(),
                    autoDownload = mornyeBridge.supportsAutoDownload(),
                )
            }
        }
    }

    fun setMornyeEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsPreferences.setMornyeEnabled(enabled) }
    }

    fun setMornyeFolder(folder: String) {
        viewModelScope.launch { settingsPreferences.setMornyeFolder(folder) }
    }

    fun setMornyeEndpoints(tidal: String, qobuz: String, qobuzApiKey: String) {
        viewModelScope.launch { settingsPreferences.setMornyeEndpoints(tidal, qobuz, qobuzApiKey) }
    }

    fun openMornye() = mornyeBridge.openMornyeApp()

    fun installMornye() = mornyeBridge.openInstallPage()

    val mornyePlugins: StateFlow<List<InstalledMornyePlugin>> = mornyeSflxRepository.installedPlugins
    val mornyeRegistry: StateFlow<List<MornyeRegistryEntry>> = mornyeSflxRepository.registryEntries
    val mornyeCustomRegistries: StateFlow<List<String>> = mornyeSflxRepository.customRegistries
    val mornyeRegistryLoading: StateFlow<Boolean> = mornyeSflxRepository.registryLoading
    val mornyeRegistryError: StateFlow<String?> = mornyeSflxRepository.registryError

    fun addMornyePluginOrRegistryUrl(rawUrl: String) {
        viewModelScope.launch {
            _busy.value = true
            try {
                mornyeSflxRepository.addPluginOrRegistryUrl(rawUrl)
                    .onSuccess { _notice.value = it }
                    .onFailure { _notice.value = it.message ?: "Failed to add URL" }
            } finally {
                _busy.value = false
            }
        }
    }

    fun removeMornyeRegistry(url: String) {
        mornyeSflxRepository.removeCustomRegistry(url)
        refreshMornyeRegistry()
    }

    fun refreshMornyeRegistry() {
        viewModelScope.launch {
            mornyeSflxRepository.refreshRegistry()
        }
    }

    fun installMornyePlugin(entry: MornyeRegistryEntry) {
        viewModelScope.launch {
            _busy.value = true
            try {
                mornyeSflxRepository.installFromRegistry(entry)
                    .onSuccess { _notice.value = "Installed ${it.displayName} v${it.version}" }
                    .onFailure { _notice.value = it.message ?: "Failed to install ${entry.displayName}" }
            } finally {
                _busy.value = false
            }
        }
    }

    fun installMornyePluginFromUri(uri: Uri) {
        viewModelScope.launch {
            _busy.value = true
            try {
                mornyeSflxRepository.installFromUri(uri)
                    .onSuccess { _notice.value = "Installed ${it.displayName} v${it.version}" }
                    .onFailure { _notice.value = it.message ?: "Failed to install .sflx plugin" }
            } finally {
                _busy.value = false
            }
        }
    }

    fun setMornyePluginEnabled(id: String, enabled: Boolean) {
        mornyeSflxRepository.setPluginEnabled(id, enabled)
    }

    fun updateMornyePluginSettings(id: String, values: Map<String, String>) {
        mornyeSflxRepository.updatePluginSettings(id, values)
    }

    fun uninstallMornyePlugin(id: String) {
        mornyeSflxRepository.uninstall(id)
    }

    fun setAddonEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsPreferences.setAddonEnabled(enabled)
        }
    }

    fun toggleAddon(id: String, enabled: Boolean) {
        viewModelScope.launch {
            settingsPreferences.toggleHttpAddon(id, enabled)
            losslessMusicApi.invalidateCredentialsCache()
        }
    }

    fun saveAddon(rawUrl: String) {
        saveAddon(null, rawUrl)
    }

    fun saveAddon(id: String?, rawUrl: String) {
        val trimmed = com.lastwave.app.data.addon.AddonClient.normalizeBase(rawUrl)
        if (trimmed.isBlank()) {
            _notice.value = "Addon URL cannot be empty"
            return
        }
        viewModelScope.launch {
            _busy.value = true
            try {
                losslessMusicApi.invalidateCredentialsCache()
                val client = com.lastwave.app.data.addon.AddonClient(trimmed, nativeSecrets = nativeSecrets)
                val health = client.health()
                val manifestRes = client.manifest()
                val manifestName = manifestRes.getOrNull()?.displayName ?: "HTTP Addon"

                val current = httpAddons.value
                val targetId = if (id.isNullOrBlank()) {
                    // Adding never replaces another addon; re-adding the same
                    // URL refreshes that entry instead of duplicating it.
                    val existing = current.firstOrNull {
                        com.lastwave.app.data.addon.AddonClient.normalizeBase(it.url) == trimmed
                    }
                    if (existing != null) {
                        settingsPreferences.updateHttpAddon(existing.id, trimmed, manifestName)
                        existing.id
                    } else {
                        val added = settingsPreferences.addHttpAddon(trimmed, manifestName)
                        added.id
                    }
                } else {
                    settingsPreferences.updateHttpAddon(id, trimmed, manifestName)
                    id
                }

                _addonHealth.value = health
                _addonHealthMap.value = _addonHealthMap.value + (targetId to health)

                when (health) {
                    is com.lastwave.app.data.addon.AddonHealth.Ok -> _notice.value = "Connected: $manifestName"
                    is com.lastwave.app.data.addon.AddonHealth.Unreachable -> _notice.value = "Saved, but connection failed: ${health.reason}"
                    is com.lastwave.app.data.addon.AddonHealth.Rejected -> _notice.value = "Rejected: ${health.reason}"
                }
            } catch (e: Exception) {
                _notice.value = "Error connecting: ${e.message}"
            } finally {
                _busy.value = false
            }
        }
    }

    val addonRace: StateFlow<Boolean> = settingsPreferences.addonRace

    fun setAddonRace(enabled: Boolean) {
        viewModelScope.launch { settingsPreferences.setAddonRace(enabled) }
    }

    fun moveAddon(id: String, offset: Int) {
        viewModelScope.launch { settingsPreferences.moveHttpAddon(id, offset) }
    }

    fun removeAddon(id: String) {
        viewModelScope.launch {
            settingsPreferences.removeHttpAddon(id)
            _addonHealthMap.value = _addonHealthMap.value - id
            losslessMusicApi.invalidateCredentialsCache()
            _notice.value = "Addon removed"
        }
    }

    fun removeAddon() {
        val first = httpAddons.value.firstOrNull()
        if (first != null) {
            removeAddon(first.id)
        } else {
            viewModelScope.launch {
                settingsPreferences.setAddonUrl(null)
                settingsPreferences.setAddonName(null)
                settingsPreferences.setAddonEnabled(false)
                _addonHealth.value = null
                losslessMusicApi.invalidateCredentialsCache()
                _notice.value = "Addon removed"
            }
        }
    }

    fun testAddon(id: String) {
        val addon = httpAddons.value.firstOrNull { it.id == id } ?: return
        if (addon.url.isBlank()) return
        viewModelScope.launch {
            _busy.value = true
            try {
                val health = com.lastwave.app.data.addon.AddonClient(addon.url, nativeSecrets = nativeSecrets).health()
                _addonHealthMap.value = _addonHealthMap.value + (id to health)
                _addonHealth.value = health
                _notice.value = when (health) {
                    is com.lastwave.app.data.addon.AddonHealth.Ok -> "${addon.name}: ${health.info ?: "Active and reachable"}"
                    is com.lastwave.app.data.addon.AddonHealth.Unreachable -> "${addon.name}: Unreachable (${health.reason})"
                    is com.lastwave.app.data.addon.AddonHealth.Rejected -> "${addon.name}: Rejected (${health.reason})"
                }
            } finally {
                _busy.value = false
            }
        }
    }

    /** Refresh addon health after returning to Provider Modules. */
    fun refreshAddonStatuses() {
        if (addonStatusRefreshJob?.isActive == true) return
        addonStatusRefreshJob = viewModelScope.launch {
            val enabledAddons = httpAddons.value.filter { it.enabled && it.url.isNotBlank() }
            val enabledIds = enabledAddons.mapTo(mutableSetOf()) { it.id }
            _addonHealthMap.value = _addonHealthMap.value.filterKeys { it in enabledIds }
            for (addon in enabledAddons) {
                val health = runCatching {
                    com.lastwave.app.data.addon.AddonClient(addon.url, nativeSecrets = nativeSecrets).health()
                }.getOrNull() ?: continue
                _addonHealthMap.value = _addonHealthMap.value + (addon.id to health)
            }
        }
    }

    fun testAddon() {
        val first = httpAddons.value.firstOrNull()
        if (first != null) {
            testAddon(first.id)
        } else {
            val current = addonUrl.value
            if (current.isNullOrBlank()) return
            viewModelScope.launch {
                _busy.value = true
                try {
                    val health = com.lastwave.app.data.addon.AddonClient(current, nativeSecrets = nativeSecrets).health()
                    _addonHealth.value = health
                    _notice.value = when (health) {
                        is com.lastwave.app.data.addon.AddonHealth.Ok -> "Addon is active and reachable"
                        is com.lastwave.app.data.addon.AddonHealth.Unreachable -> "Addon unreachable: ${health.reason}"
                        is com.lastwave.app.data.addon.AddonHealth.Rejected -> "Addon rejected: ${health.reason}"
                    }
                } finally {
                    _busy.value = false
                }
            }
        }
    }

    fun install(uri: Uri) {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            _notice.value = null
            try {
                when (val result = moduleManager.install(uri)) {
                    is ModuleInstallResult.Installed ->
                        _notice.value = "Installed ${result.module.manifest.name}"
                    is ModuleInstallResult.Rejected ->
                        _notice.value = result.reason
                }
            } finally {
                _busy.value = false
                refreshTick.value += 1
            }
        }
    }

    fun setEnabled(id: String, enabled: Boolean) {
        viewModelScope.launch {
            runCatching { moduleManager.setEnabled(id, enabled) }
            refreshTick.value += 1
        }
    }

    fun remove(id: String) {
        viewModelScope.launch {
            val ok = runCatching { moduleManager.remove(id) }.getOrDefault(false)
            _notice.value = if (ok) "Module removed" else "Remove failed"
            refreshTick.value += 1
        }
    }

    fun clearNotice() {
        _notice.value = null
    }
}
