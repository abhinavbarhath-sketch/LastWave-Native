package com.lastwave.app.ui.quality

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lastwave.app.data.local.EqualizerPreferences
import com.lastwave.app.data.local.EqualizerPresets
import com.lastwave.app.data.local.EqualizerSettings
import com.lastwave.app.data.local.MiscSettings
import com.lastwave.app.data.local.SettingsPreferences
import com.lastwave.app.data.quality.DeviceKind
import com.lastwave.app.data.quality.ListeningGoal
import com.lastwave.app.data.quality.NetworkBudget
import com.lastwave.app.data.quality.QualityPrefs
import com.lastwave.app.data.quality.QualityStore
import com.lastwave.app.data.quality.SmartAudioTunerEngine
import com.lastwave.app.data.quality.SmartTunerPrefs
import com.lastwave.app.data.quality.SmartTunerStore
import com.lastwave.app.data.quality.SoundTarget
import com.lastwave.app.data.quality.TuningCategory
import com.lastwave.app.data.quality.TuningRecommendation
import com.lastwave.app.playback.AudioDeviceProfileManager
import com.lastwave.app.playback.MusicPlayer
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.launch

@EntryPoint
@InstallIn(SingletonComponent::class)
interface SmartTunerDependencies {
    fun settingsPreferences(): SettingsPreferences
    fun equalizerPreferences(): EqualizerPreferences
    fun audioDeviceProfileManager(): AudioDeviceProfileManager
    fun musicPlayer(): MusicPlayer
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun SmartTunerScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val deps = remember(context) {
        runCatching {
            EntryPointAccessors.fromApplication(
                context.applicationContext,
                SmartTunerDependencies::class.java,
            )
        }.getOrNull()
    }

    val qualityStore = remember(context) { QualityStore(context.applicationContext) }
    val tunerStore = remember(context) { SmartTunerStore(context.applicationContext) }

    val qualityPrefs by qualityStore.prefs.collectAsState(initial = QualityPrefs())
    val tunerPrefs by tunerStore.prefs.collectAsState(initial = SmartTunerPrefs())
    val misc by (deps?.settingsPreferences()?.settings?.collectAsState(initial = MiscSettings())
        ?: remember { mutableStateOf(MiscSettings()) })
    val eq by (deps?.equalizerPreferences()?.settings?.collectAsState(initial = EqualizerSettings())
        ?: remember { mutableStateOf(EqualizerSettings()) })
    val matchedDevice by (deps?.audioDeviceProfileManager()?.currentDevice?.collectAsState()
        ?: remember { mutableStateOf(null) })

    var rescanNonce by remember { mutableIntStateOf(0) }
    val detectedDevice = remember(matchedDevice, rescanNonce) {
        SmartAudioTunerEngine.inspectActiveDevice(context, matchedDevice)
    }

    val plan = remember(detectedDevice, tunerPrefs, misc, eq, qualityPrefs) {
        SmartAudioTunerEngine.buildPlan(detectedDevice, tunerPrefs, misc, eq, qualityPrefs)
    }

    var selectedIds by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(plan.recommendations) {
        selectedIds = plan.recommendations.filter { !it.isAlreadyOptimal }.map { it.id }.toSet()
    }

    var showManualTuning by remember { mutableStateOf(false) }

    fun applyRecommendationIds(ids: Set<String>, label: String) {
        val d = deps ?: return
        if (ids.isEmpty()) return
        scope.launch {
            SmartAudioTunerEngine.applyPlan(
                selectedIds = ids,
                plan = plan,
                settingsPreferences = d.settingsPreferences(),
                equalizerPreferences = d.equalizerPreferences(),
                qualityStore = qualityStore,
                musicPlayer = d.musicPlayer(),
            )
            snackbarHostState.showSnackbar(label)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Smart Audio & Quality Tuner") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { rescanNonce++ }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Re-scan output device")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 1. Detected Output Device Card
            item(key = "device_card") {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            val icon = when (detectedDevice.deviceKind) {
                                DeviceKind.BLUETOOTH -> Icons.Rounded.BluetoothAudio
                                DeviceKind.USB_DAC -> Icons.Rounded.Usb
                                DeviceKind.WIRED -> Icons.Rounded.Headphones
                                DeviceKind.SPEAKER -> Icons.Rounded.Speaker
                            }
                            Icon(
                                icon,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(28.dp),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    detectedDevice.deviceLabel,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                                Text(
                                    detectedDevice.capabilityBadge,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                )
                            }
                        }
                        Text(
                            detectedDevice.summaryReason,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.9f),
                        )
                    }
                }
            }

            // 2. User Preferences
            item(key = "preferences_card") {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            "Your Listening Preferences",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )

                        Text("Listening Goal", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            ListeningGoal.entries.forEach { goal ->
                                FilterChip(
                                    selected = tunerPrefs.goal == goal,
                                    onClick = { scope.launch { tunerStore.update { it.copy(goal = goal) } } },
                                    label = { Text(goal.label) },
                                )
                            }
                        }
                        Text(
                            tunerPrefs.goal.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        HorizontalDivider()

                        Text("Network & Storage Budget", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            NetworkBudget.entries.forEach { budget ->
                                FilterChip(
                                    selected = tunerPrefs.networkBudget == budget,
                                    onClick = { scope.launch { tunerStore.update { it.copy(networkBudget = budget) } } },
                                    label = { Text(budget.label) },
                                )
                            }
                        }
                        Text(
                            tunerPrefs.networkBudget.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        HorizontalDivider()

                        Text("Sound & Ear Target", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            SoundTarget.entries.forEach { target ->
                                FilterChip(
                                    selected = tunerPrefs.soundTarget == target,
                                    onClick = { scope.launch { tunerStore.update { it.copy(soundTarget = target) } } },
                                    label = { Text(target.label) },
                                )
                            }
                        }
                        Text(
                            tunerPrefs.soundTarget.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // 3. Apply All / Summary Banner
            item(key = "apply_banner") {
                val pending = plan.pendingCount
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = if (pending > 0) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                if (pending > 0) Icons.Rounded.AutoAwesome else Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = if (pending > 0) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (pending > 0) "$pending settings can be tuned" else "All settings are tuned!",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    if (pending > 0) "Tailored for ${detectedDevice.deviceLabel} • ${tunerPrefs.goal.label}"
                                    else "Your device, audio DSP, and quality guardrails match your profile.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (pending > 0) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        val allPending = plan.recommendations.filter { !it.isAlreadyOptimal }.map { it.id }.toSet()
                                        applyRecommendationIds(allPending, "Applied all $pending recommended settings")
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("Apply All ($pending)")
                                }
                                if (selectedIds.isNotEmpty() && selectedIds.size != pending) {
                                    FilledTonalButton(
                                        onClick = {
                                            applyRecommendationIds(selectedIds, "Applied ${selectedIds.size} selected settings")
                                        },
                                    ) {
                                        Text("Selected (${selectedIds.size})")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 4. Categorized Suggestions
            TuningCategory.entries.forEach { category ->
                val catRecs = plan.recommendations.filter { it.category == category }
                if (catRecs.isNotEmpty()) {
                    item(key = "cat_${category.name}") {
                        Text(
                            category.label,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
                        )
                    }
                    items(catRecs, key = { it.id }) { rec ->
                        RecommendationCard(
                            rec = rec,
                            checked = rec.id in selectedIds,
                            onCheckedChange = { checked ->
                                selectedIds = if (checked) selectedIds + rec.id else selectedIds - rec.id
                            },
                            onApplyOne = {
                                applyRecommendationIds(setOf(rec.id), "Applied ${rec.title}")
                            },
                        )
                    }
                }
            }

            // 5. Direct Manual Tuning for All Settings
            item(key = "manual_toggle") {
                OutlinedButton(
                    onClick = { showManualTuning = !showManualTuning },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (showManualTuning) "Hide Direct All-Settings Tuner" else "Fine-Tune All Audio & Quality Settings")
                }
            }

            if (showManualTuning && deps != null) {
                item(key = "manual_panel") {
                    DirectAllSettingsPanel(
                        misc = misc,
                        eq = eq,
                        qualityPrefs = qualityPrefs,
                        settingsPreferences = deps.settingsPreferences(),
                        equalizerPreferences = deps.equalizerPreferences(),
                        qualityStore = qualityStore,
                        musicPlayer = deps.musicPlayer(),
                    )
                }
            }
        }
    }
}

@Composable
private fun RecommendationCard(
    rec: TuningRecommendation,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onApplyOne: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (rec.isAlreadyOptimal) MaterialTheme.colorScheme.surfaceContainerLow
            else MaterialTheme.colorScheme.surfaceContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!rec.isAlreadyOptimal) {
                Checkbox(checked = checked, onCheckedChange = onCheckedChange)
            } else {
                Icon(
                    Icons.Rounded.CheckCircle,
                    contentDescription = "Optimal",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 10.dp).size(22.dp),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(rec.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    rec.reason,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    if (rec.isAlreadyOptimal) "Current: ${rec.currentValueLabel} (Optimal)"
                    else "${rec.currentValueLabel}  →  ${rec.recommendedValueLabel}",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (rec.isAlreadyOptimal) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                    fontWeight = FontWeight.Medium,
                )
            }
            if (!rec.isAlreadyOptimal) {
                TextButton(onClick = onApplyOne) {
                    Text("Apply")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DirectAllSettingsPanel(
    misc: MiscSettings,
    eq: EqualizerSettings,
    qualityPrefs: QualityPrefs,
    settingsPreferences: SettingsPreferences,
    equalizerPreferences: EqualizerPreferences,
    qualityStore: QualityStore,
    musicPlayer: MusicPlayer,
) {
    val scope = rememberCoroutineScope()
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Direct All-Settings Controls", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

            // Output & DSP toggles
            ManualSwitchRow("Bit-Perfect Direct Output", misc.isBitPerfectEnabled) { enabled ->
                scope.launch {
                    settingsPreferences.setBitPerfectEnabled(enabled)
                    runCatching { musicPlayer.nativeAudioEngine.get().setBitPerfect(enabled) }
                }
            }
            ManualSwitchRow("Studio Master Clarity", misc.isStudioMasterClarityEnabled) { enabled ->
                scope.launch {
                    settingsPreferences.setStudioMasterClarity(enabled)
                    runCatching { musicPlayer.nativeAudioEngine.get().setStudioMasterClarity(enabled) }
                }
            }
            ManualSwitchRow("Ultra SoXR Resampler", misc.resamplerQuality >= 1) { ultra ->
                scope.launch { settingsPreferences.setResamplerConfig(if (ultra) 1 else 0, misc.resamplerPhase) }
            }
            ManualSwitchRow("Per-Device Auto Profiles", misc.autoPerDeviceAudioProfiles) { enabled ->
                scope.launch { settingsPreferences.setAutoPerDeviceAudioProfiles(enabled) }
            }
            ManualSwitchRow("Equalizer Enabled", eq.enabled) { enabled ->
                scope.launch { equalizerPreferences.setEnabled(enabled) }
            }
            if (eq.enabled) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    EqualizerPresets.ALL.take(6).forEach { preset ->
                        FilterChip(
                            selected = eq.presetName == preset.name,
                            onClick = { scope.launch { equalizerPreferences.applyPreset(preset) } },
                            label = { Text(preset.name) },
                        )
                    }
                }
            }
            ManualSwitchRow("8D Binaural Spatializer", misc.spatial8dEnabled) { enabled ->
                musicPlayer.updateSpatial8d(enabled = enabled)
            }
            ManualSwitchRow("Headphone Crossfeed", misc.crossfeedEnabled) { enabled ->
                scope.launch { settingsPreferences.setCrossfeed(enabled, misc.crossfeedIntensity) }
            }
            ManualSwitchRow("Night Mode", misc.nightModeEnabled) { enabled ->
                scope.launch { settingsPreferences.setNightModeEnabled(enabled) }
            }
            ManualSwitchRow("Equal-Loudness Contour", misc.equalLoudnessEnabled) { enabled ->
                scope.launch { settingsPreferences.setEqualLoudness(enabled, misc.equalLoudnessAmount) }
            }

            // Sliders
            Text("Sub-Bass Weight: ${"%.1f".format(misc.toneSubBassDb)} dB", style = MaterialTheme.typography.labelMedium)
            Slider(
                value = misc.toneSubBassDb,
                onValueChange = { v -> scope.launch { settingsPreferences.setToneControls(misc.toneTiltDb, v) } },
                valueRange = -6f..6f,
            )
            Text("Tone Tilt: ${"%.1f".format(misc.toneTiltDb)} dB", style = MaterialTheme.typography.labelMedium)
            Slider(
                value = misc.toneTiltDb,
                onValueChange = { v -> scope.launch { settingsPreferences.setToneControls(v, misc.toneSubBassDb) } },
                valueRange = -4f..4f,
            )
            Text("Stereo Width: ${"%.2f".format(misc.stereoWidth)}x", style = MaterialTheme.typography.labelMedium)
            Slider(
                value = misc.stereoWidth,
                onValueChange = { v -> scope.launch { settingsPreferences.setStereoWidth(v) } },
                valueRange = 0.5f..1.5f,
            )
            Text("Tube Warmth: ${(misc.tubeWarmth * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
            Slider(
                value = misc.tubeWarmth,
                onValueChange = { v -> scope.launch { settingsPreferences.setTubeWarmth(v) } },
                valueRange = 0f..1f,
            )

            HorizontalDivider()
            Text("Streaming & Quality Guardrails", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)

            ManualSwitchRow("Prefer Lossless Streaming", misc.preferLosslessStreaming) { enabled ->
                scope.launch { settingsPreferences.setPreferLosslessStreaming(enabled) }
            }
            ManualSwitchRow("Output Ceiling (BT/Speaker)", qualityPrefs.outputCeiling) { enabled ->
                scope.launch { qualityStore.update { it.copy(outputCeiling = enabled) } }
            }
            ManualSwitchRow("Sample-Rate Match", qualityPrefs.sampleRateMatch) { enabled ->
                scope.launch { qualityStore.update { it.copy(sampleRateMatch = enabled) } }
            }
            ManualSwitchRow("True-Peak Limiter", qualityPrefs.truePeakLimiter) { enabled ->
                scope.launch { qualityStore.update { it.copy(truePeakLimiter = enabled) } }
            }
            ManualSwitchRow("Spectral Truth Streaming", qualityPrefs.spectralTruthStreaming) { enabled ->
                scope.launch { qualityStore.update { it.copy(spectralTruthStreaming = enabled) } }
            }
            ManualSwitchRow("Anti-Fraud 320 Protection", qualityPrefs.antiFraud320) { enabled ->
                scope.launch { qualityStore.update { it.copy(antiFraud320 = enabled) } }
            }
            ManualSwitchRow("Deep Queue Preload (Wi-Fi)", qualityPrefs.deepPreload) { enabled ->
                scope.launch { qualityStore.update { it.copy(deepPreload = enabled) } }
            }
            ManualSwitchRow("Lossless Lock", qualityPrefs.losslessLock) { enabled ->
                scope.launch { qualityStore.update { it.copy(losslessLock = enabled) } }
            }
        }
    }
}

@Composable
private fun ManualSwitchRow(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
