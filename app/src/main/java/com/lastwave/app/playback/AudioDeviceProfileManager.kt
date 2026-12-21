package com.lastwave.app.playback

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.lastwave.app.data.autoeq.OutputDevice
import com.lastwave.app.data.local.EqualizerPreferences
import com.lastwave.app.data.local.EqualizerPresets
import com.lastwave.app.data.local.SettingsPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class AudioDeviceProfile(
    val label: String = "",
    val eqEnabled: Boolean = false,
    val eqPresetName: String = EqualizerPresets.FLAT.name,
    val eqGainsDb: List<Float> = EqualizerPresets.FLAT.gainsDb,
    val clarityEnabled: Boolean = true,
    val clarityPreset: Int = 0,
    val crossfeedEnabled: Boolean = false,
    val crossfeedIntensity: Float = 0.5f,
    val stereoWidth: Float = 1.0f,
    val channelBalanceDb: Float = 0.0f,
    val nightModeEnabled: Boolean = false,
    val crossfeedTopology: Int = 0,
    val preampTrimDb: Float = 0.0f,
    val toneTiltDb: Float = 0.0f,
    val toneSubBassDb: Float = 0.0f,
    val equalLoudnessEnabled: Boolean = false,
    val equalLoudnessAmount: Float = 0.5f,
    val tubeWarmth: Float = 0.0f,
    val channelMode: Int = 0,
    val polarityInvert: Boolean = false,
)

/**
 * Pure classification logic for mapping Android [AudioDeviceInfo] metadata to a
 * stable per-device profile key, testable on pure JVM without Robolectric.
 */
object DeviceProfileMatcher {
    fun classify(type: Int, productName: String?): OutputDevice? {
        val cleanName = productName?.trim()?.replace(Regex("""\s+"""), " ")
            ?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
        return when (type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_BLE_BROADCAST,
            AudioDeviceInfo.TYPE_HEARING_AID -> {
                val label = cleanName ?: "Bluetooth Audio"
                OutputDevice("bt:${label.lowercase()}", label)
            }
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_ACCESSORY -> {
                val label = cleanName ?: "USB DAC"
                OutputDevice("usb:${label.lowercase()}", label)
            }
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_LINE_ANALOG,
            AudioDeviceInfo.TYPE_LINE_DIGITAL,
            AudioDeviceInfo.TYPE_AUX_LINE -> {
                val label = cleanName?.takeUnless { it.equals(Build.MODEL, ignoreCase = true) }
                    ?: "Wired Headphones"
                OutputDevice("wired:${label.lowercase()}", label)
            }
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE -> {
                OutputDevice("speaker", "Phone Speaker")
            }
            else -> null
        }
    }

    fun priorityForType(type: Int): Int = when (type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_BLE_SPEAKER,
        AudioDeviceInfo.TYPE_BLE_BROADCAST -> 0
        AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_USB_ACCESSORY -> 1
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_LINE_ANALOG,
        AudioDeviceInfo.TYPE_LINE_DIGITAL,
        AudioDeviceInfo.TYPE_AUX_LINE -> 2
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE -> 3
        else -> 10
    }
}

internal val Context.deviceProfileDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "audio_device_profiles_prefs",
)

/**
 * Automatically saves and restores EQ + Spatial/Mastering DSP settings whenever
 * the user switches between speakers, wired headphones, Bluetooth headsets, or USB DACs.
 */
@Singleton
class AudioDeviceProfileManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsPreferences: SettingsPreferences,
    private val equalizerPreferences: EqualizerPreferences,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val mapSerializer = MapSerializer(String.serializer(), AudioDeviceProfile.serializer())
    private val store get() = context.applicationContext.deviceProfileDataStore
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val mutex = Mutex()

    @Volatile
    private var activeAppliedKey: String? = null

    @Volatile
    private var applyingProfile = false

    private val _currentDevice = MutableStateFlow<OutputDevice?>(null)
    val currentDevice: StateFlow<OutputDevice?> = _currentDevice.asStateFlow()

    val savedProfiles: StateFlow<Map<String, AudioDeviceProfile>> = store.data
        .catch { emit(emptyPreferences()) }
        .map { prefs ->
            prefs[KEY_PROFILES]?.let { raw ->
                runCatching { json.decodeFromString(mapSerializer, raw) }.getOrNull()
            } ?: emptyMap()
        }
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    init {
        refreshCurrentDevice()
        runCatching {
            audioManager?.registerAudioDeviceCallback(
                object : AudioDeviceCallback() {
                    override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = refreshCurrentDevice()
                    override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = refreshCurrentDevice()
                },
                Handler(Looper.getMainLooper()),
            )
        }

        // Persist user edits for the active device profile when auto-profiles are enabled.
        scope.launch {
            @Suppress("OPT_IN_USAGE")
            combine(settingsPreferences.settings, equalizerPreferences.settings, _currentDevice) { misc, eq, dev ->
                Triple(misc, eq, dev)
            }
                .debounce(400)
                .distinctUntilChanged()
                .collect { (misc, eq, dev) ->
                    if (!misc.autoPerDeviceAudioProfiles || applyingProfile || dev == null) return@collect
                    if (activeAppliedKey != dev.key) return@collect
                    saveProfile(dev.key, buildSnapshot(dev.label, eq, misc))
                }
        }
    }

    private fun buildSnapshot(
        label: String,
        eq: com.lastwave.app.data.local.EqualizerSettings,
        misc: com.lastwave.app.data.local.MiscSettings,
    ) = AudioDeviceProfile(
        label = label,
        eqEnabled = eq.enabled,
        eqPresetName = eq.presetName,
        eqGainsDb = eq.gainsDb,
        clarityEnabled = misc.isStudioMasterClarityEnabled,
        clarityPreset = misc.clarityPreset,
        crossfeedEnabled = misc.crossfeedEnabled,
        crossfeedIntensity = misc.crossfeedIntensity,
        stereoWidth = misc.stereoWidth,
        channelBalanceDb = misc.channelBalanceDb,
        nightModeEnabled = misc.nightModeEnabled,
        crossfeedTopology = misc.crossfeedTopology,
        preampTrimDb = misc.preampTrimDb,
        toneTiltDb = misc.toneTiltDb,
        toneSubBassDb = misc.toneSubBassDb,
        equalLoudnessEnabled = misc.equalLoudnessEnabled,
        equalLoudnessAmount = misc.equalLoudnessAmount,
        tubeWarmth = misc.tubeWarmth,
        channelMode = misc.channelMode,
        polarityInvert = misc.polarityInvert,
    )

    private suspend fun applyProfileSettings(targetProfile: AudioDeviceProfile) {
        applyingProfile = true
        // Add a small delay / mutex guard to ensure dataStore persistence writes complete
        // before clearing applyingProfile, preventing race conditions where the debounce collector
        // overwrites the freshly applied profile with stale settings.
        try {
            equalizerPreferences.applySnapshot(
                enabled = targetProfile.eqEnabled,
                presetName = targetProfile.eqPresetName,
                gainsDb = targetProfile.eqGainsDb,
            )
            settingsPreferences.setStudioMasterClarity(targetProfile.clarityEnabled)
            settingsPreferences.setClarityPreset(targetProfile.clarityPreset)
            settingsPreferences.setCrossfeed(targetProfile.crossfeedEnabled, targetProfile.crossfeedIntensity)
            settingsPreferences.setCrossfeedTopology(targetProfile.crossfeedTopology)
            settingsPreferences.setStereoWidth(targetProfile.stereoWidth)
            settingsPreferences.setChannelBalanceDb(targetProfile.channelBalanceDb)
            settingsPreferences.setNightModeEnabled(targetProfile.nightModeEnabled)
            settingsPreferences.setPreampTrimDb(targetProfile.preampTrimDb)
            settingsPreferences.setToneControls(targetProfile.toneTiltDb, targetProfile.toneSubBassDb)
            settingsPreferences.setEqualLoudness(targetProfile.equalLoudnessEnabled, targetProfile.equalLoudnessAmount)
            settingsPreferences.setTubeWarmth(targetProfile.tubeWarmth)
            settingsPreferences.setChannelMode(targetProfile.channelMode)
            settingsPreferences.setPolarityInvert(targetProfile.polarityInvert)
            kotlinx.coroutines.delay(600)
        } finally {
            applyingProfile = false
        }
    }

    fun refreshCurrentDevice() {
        val picked = audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            ?.sortedBy { DeviceProfileMatcher.priorityForType(it.type) }
            ?.firstNotNullOfOrNull { info ->
                DeviceProfileMatcher.classify(info.type, info.productName?.toString())
            }
        _currentDevice.value = picked
        if (picked == null) return
        scope.launch {
            switchToDevice(picked)
        }
    }

    private suspend fun switchToDevice(device: OutputDevice) = mutex.withLock {
        val misc = runCatching { settingsPreferences.settings.first() }.getOrNull() ?: return
        if (!misc.autoPerDeviceAudioProfiles) {
            activeAppliedKey = device.key
            return
        }
        val prevKey = activeAppliedKey
        if (prevKey == device.key) return

        val eq = runCatching { equalizerPreferences.settings.first() }.getOrNull()
        if (prevKey != null && eq != null) {
            val prevLabel = savedProfiles.value[prevKey]?.label?.takeIf { it.isNotBlank() } ?: prevKey
            saveProfile(prevKey, buildSnapshot(prevLabel, eq, misc))
        }

        val targetProfile = savedProfiles.value[device.key]
        if (targetProfile != null) {
            applyProfileSettings(targetProfile)
        } else if (eq != null) {
            // Seed this newly seen device with the current settings so edits stick to it.
            saveProfile(device.key, buildSnapshot(device.label, eq, misc))
        }
        activeAppliedKey = device.key
    }

    suspend fun renameProfile(key: String, newLabel: String) = mutex.withLock {
        val clean = newLabel.trim().takeIf { it.isNotEmpty() } ?: return@withLock
        store.edit { prefs ->
            val current = decodeProfiles(prefs[KEY_PROFILES])
            val existing = current[key] ?: return@edit
            current[key] = existing.copy(label = clean)
            prefs[KEY_PROFILES] = json.encodeToString(mapSerializer, current)
        }
    }

    suspend fun deleteProfile(key: String) = mutex.withLock {
        store.edit { prefs ->
            val current = decodeProfiles(prefs[KEY_PROFILES])
            if (current.remove(key) != null) {
                prefs[KEY_PROFILES] = json.encodeToString(mapSerializer, current)
            }
        }
        if (activeAppliedKey == key) activeAppliedKey = null
    }

    suspend fun duplicateProfile(fromKey: String, newLabel: String) = mutex.withLock {
        val clean = newLabel.trim().takeIf { it.isNotEmpty() } ?: return@withLock
        store.edit { prefs ->
            val current = decodeProfiles(prefs[KEY_PROFILES])
            val source = current[fromKey] ?: return@edit
            val targetKey = "custom:${clean.lowercase().replace(Regex("""\s+"""), "_")}"
            current[targetKey] = source.copy(label = clean)
            prefs[KEY_PROFILES] = json.encodeToString(mapSerializer, current)
        }
    }

    suspend fun applyProfileNow(key: String): Boolean = mutex.withLock {
        val profile = savedProfiles.value[key] ?: return@withLock false
        applyProfileSettings(profile)
        true
    }

    fun exportProfilesJson(): String = json.encodeToString(mapSerializer, savedProfiles.value)

    suspend fun importProfilesJson(raw: String, merge: Boolean = true): Int = mutex.withLock {
        val parsed = decodeProfilesOrNull(raw) ?: return@withLock 0
        if (parsed.isEmpty()) return@withLock 0
        store.edit { prefs ->
            val next = if (merge) decodeProfiles(prefs[KEY_PROFILES]) else mutableMapOf()
            next.putAll(parsed)
            prefs[KEY_PROFILES] = json.encodeToString(mapSerializer, next)
        }
        parsed.size
    }

    internal fun decodeProfilesOrNull(raw: String?): Map<String, AudioDeviceProfile>? =
        raw?.takeIf { it.isNotBlank() }?.let {
            runCatching { json.decodeFromString(mapSerializer, it) }.getOrNull()
        }

    private fun decodeProfiles(raw: String?): MutableMap<String, AudioDeviceProfile> =
        decodeProfilesOrNull(raw)?.toMutableMap() ?: mutableMapOf()

    private suspend fun saveProfile(key: String, profile: AudioDeviceProfile) {
        runCatching {
            store.edit { prefs ->
                val current = decodeProfiles(prefs[KEY_PROFILES])
                if (current[key] != profile) {
                    current[key] = profile
                    prefs[KEY_PROFILES] = json.encodeToString(mapSerializer, current)
                }
            }
        }
    }

    private companion object {
        val KEY_PROFILES = stringPreferencesKey("device_audio_profiles_json")
    }
}
