package com.lastwave.app.ui.spatial

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.spatial.CIRCLE_INSTRUMENTS
import com.lastwave.app.spatial.Spatial8dConfig
import com.lastwave.app.spatial.SpatialRoomPreset
import com.lastwave.app.spatial.SpatialTrajectory
import com.lastwave.app.spatial.SpatialTrajectoryMode
import com.lastwave.app.ui.common.ExpressiveHeader
import com.lastwave.app.ui.common.GlassHeaderLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BinauralCircleScreen(
    onBack: () -> Unit,
    viewModel: BinauralCircleViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val spatial8d by viewModel.spatial8d.collectAsStateWithLifecycle()
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val headOrientation by viewModel.headOrientation.collectAsStateWithLifecycle()
    val headTrackingEnabled by viewModel.headTrackingEnabled.collectAsStateWithLifecycle()
    val presets by viewModel.presets.collectAsStateWithLifecycle()
    val hrtfProfileName by viewModel.hrtfProfileName.collectAsStateWithLifecycle()
    var activeTab by remember { mutableIntStateOf(0) } // 0 = Live 8D Music, 1 = Binaural Circle Demo

    var nowMs by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    var musicAzimuthDeg by remember { mutableFloatStateOf(viewModel.currentMusicAzimuthDeg()) }
    var musicElevationDeg by remember { mutableFloatStateOf(viewModel.currentMusicElevationDeg()) }
    var musicDistanceM by remember { mutableFloatStateOf(viewModel.currentMusicDistanceM()) }
    var trail by remember { mutableStateOf<List<SpatialTrajectory.Position>>(emptyList()) }
    var flingVelAz by remember { mutableFloatStateOf(0f) }
    var flingVelEl by remember { mutableFloatStateOf(0f) }
    var flingCommitted by remember { mutableStateOf(true) }

    LaunchedEffect(state.playing, spatial8d.enabled, activeTab) {
        while ((activeTab == 0 && spatial8d.enabled) || (activeTab == 1 && state.playing)) {
            nowMs = android.os.SystemClock.elapsedRealtime()
            musicAzimuthDeg = viewModel.currentMusicAzimuthDeg()
            musicElevationDeg = viewModel.currentMusicElevationDeg()
            musicDistanceM = viewModel.currentMusicDistanceM()
            if (activeTab == 0 && spatial8d.enabled) {
                trail = (trail + SpatialTrajectory.Position(musicAzimuthDeg, musicElevationDeg))
                    .takeLast(48)
                if (!flingCommitted && (abs(flingVelAz) > 1f || abs(flingVelEl) > 1f)) {
                    val newAz = SpatialTrajectory.normalizeAzimuthDeg(
                        (spatial8d.manualAzimuthDeg + flingVelAz * 0.033).toDouble(),
                    ).toFloat()
                    val newEl = SpatialTrajectory.clampElevationDeg(
                        spatial8d.elevationDeg + flingVelEl * 0.033f,
                    )
                    viewModel.previewSpatial8d {
                        it.copy(manualAzimuthDeg = newAz, elevationDeg = newEl)
                    }
                    musicAzimuthDeg = newAz
                    musicElevationDeg = newEl
                    flingVelAz *= 0.92f
                    flingVelEl *= 0.92f
                } else if (!flingCommitted) {
                    viewModel.updateSpatial { it }
                    flingCommitted = true
                }
            }
            delay(33)
        }
    }

    LaunchedEffect(headTrackingEnabled, activeTab) {
        if (headTrackingEnabled && activeTab == 0) viewModel.startHeadTrackingIfEnabled()
        else viewModel.stopHeadTracking()
    }
    DisposableEffect(Unit) {
        onDispose { viewModel.stopHeadTracking() }
    }

    GlassHeaderLayout(
        modifier = Modifier.fillMaxSize(),
        header = { headerModifier, headerBackdrop ->
            ExpressiveHeader(
                title = "8D & Binaural",
                onBack = onBack,
                backdrop = headerBackdrop,
                modifier = headerModifier,
            )
        },
    ) { topInset ->
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(top = topInset)
                .padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(8.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                FilterChip(
                    selected = activeTab == 0,
                    onClick = { activeTab = 0 },
                    label = { Text("8D Music") },
                    modifier = Modifier.weight(1f),
                )
                FilterChip(
                    selected = activeTab == 1,
                    onClick = { activeTab = 1 },
                    label = { Text("Binaural Demo") },
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(Modifier.height(16.dp))

            if (activeTab == 0) {
                val haptics = LocalHapticFeedback.current
                var showStems by remember { mutableStateOf(false) }
                SpatialSphereRadar(
                    azimuthDeg = if (spatial8d.enabled) musicAzimuthDeg else spatial8d.manualAzimuthDeg,
                    elevationDeg = if (spatial8d.enabled) musicElevationDeg else spatial8d.elevationDeg,
                    distanceM = if (spatial8d.enabled) musicDistanceM else spatial8d.distanceM,
                    headYawDeg = headOrientation.yawDeg,
                    headPitchDeg = headOrientation.pitchDeg,
                    trail = trail,
                    showStems = showStems,
                    enabled = spatial8d.enabled,
                    pureBlack = true,
                    onScrub = { dAz, dEl ->
                        flingVelAz = 0f
                        flingVelEl = 0f
                        flingCommitted = false
                        val baseAz = if (spatial8d.trajectoryMode == SpatialTrajectoryMode.MANUAL) {
                            spatial8d.manualAzimuthDeg
                        } else {
                            musicAzimuthDeg
                        }
                        val newAz = SpatialTrajectory.normalizeAzimuthDeg(
                            (baseAz + dAz).toDouble(),
                        ).toFloat()
                        val newEl = SpatialTrajectory.clampElevationDeg(spatial8d.elevationDeg + dEl)
                        viewModel.previewSpatial8d {
                            it.copy(
                                trajectoryMode = SpatialTrajectoryMode.MANUAL,
                                manualAzimuthDeg = newAz,
                                elevationDeg = newEl,
                            )
                        }
                    },
                    onRelease = { vAz, vEl ->
                        flingVelAz = vAz
                        flingVelEl = vEl
                        if (abs(vAz) < 5f && abs(vEl) < 5f) {
                            viewModel.updateSpatial { it }
                            flingCommitted = true
                        }
                    },
                )

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Multi-stem preview",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Switch(checked = showStems, onCheckedChange = { showStems = it })
                }
                if (showStems) {
                    Text(
                        STEM_NOTE,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Enable 8D on Music Playback",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "Real-time spatial orbit with anchored sub-bass, vocal lock and room depth on all tracks (bypassed on raw bit-perfect routes).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = spatial8d.enabled,
                        onCheckedChange = { enabled -> viewModel.updateSpatial8d(enabled = enabled) },
                    )
                }

                Spacer(Modifier.height(12.dp))
                var abBypass by remember { mutableStateOf(com.lastwave.app.playback.SpatialEngineBridge.globalBypassAb) }
                var autoEqProfile by remember { mutableIntStateOf(com.lastwave.app.playback.SpatialEngineBridge.globalAutoEqProfile) }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Volume-Matched A/B Bypass",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "Instant +/- 0.1 dB loudness-matched dry comparison",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = abBypass,
                        onCheckedChange = { checked ->
                            abBypass = checked
                            com.lastwave.app.playback.SpatialEngineBridge.globalBypassAb = checked
                            com.lastwave.app.playback.SpatialEngineBridge.activeBridge?.applyConfig(
                                config = spatial8d,
                                bypassAb = checked,
                            )
                        },
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Headphone AutoEQ Calibration",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                val eqLabels = listOf("Flat", "Harman OE", "Harman IE", "Diffuse HRTF")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    eqLabels.forEachIndexed { idx, label ->
                        FilterChip(
                            selected = autoEqProfile == idx,
                            onClick = {
                                autoEqProfile = idx
                                com.lastwave.app.playback.SpatialEngineBridge.globalAutoEqProfile = idx
                                com.lastwave.app.playback.SpatialEngineBridge.globalAutoEqEnabled = idx != 0
                                com.lastwave.app.playback.SpatialEngineBridge.activeBridge?.applyConfig(
                                    config = spatial8d,
                                    autoEqEnabled = idx != 0,
                                    autoEqProfile = idx,
                                )
                            },
                            label = { Text(label) },
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    "Trajectory",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    SpatialTrajectoryMode.entries.forEach { mode ->
                        FilterChip(
                            selected = spatial8d.trajectoryMode == mode,
                            onClick = {
                                viewModel.updateSpatial { it.copy(trajectoryMode = mode) }
                            },
                            label = { Text(mode.label) },
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                SpatialSliderRow(
                    label = "Orbit Speed",
                    valueText = String.format(Locale.US, "%.2f Hz · %.1fs / orbit", spatial8d.speedHz, 1f / spatial8d.speedHz.coerceAtLeast(0.02f)),
                    value = spatial8d.speedHz,
                    valueRange = 0.05f..1.0f,
                    onPreview = { v -> viewModel.previewSpatial8d { it.copy(speedHz = v) } },
                    onCommit = { v -> viewModel.updateSpatial { it.copy(speedHz = v) } },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("BPM sync", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = spatial8d.bpmSyncEnabled,
                        onCheckedChange = { on ->
                            viewModel.updateSpatial { it.copy(bpmSyncEnabled = on) }
                        },
                    )
                }
                if (spatial8d.bpmSyncEnabled) {
                    SpatialSliderRow(
                        label = "Tempo",
                        valueText = "${spatial8d.bpm.roundToInt()} BPM · orbit every ${spatial8d.beatsPerOrbit} beats",
                        value = spatial8d.bpm,
                        valueRange = 60f..180f,
                        onPreview = { v -> viewModel.previewSpatial8d { it.copy(bpm = v) } },
                        onCommit = { v -> viewModel.updateSpatial { it.copy(bpm = v) } },
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        listOf(1f, 2f, 4f, 8f).forEach { beats ->
                            FilterChip(
                                selected = spatial8d.beatsPerOrbit == beats,
                                onClick = { viewModel.updateSpatial { it.copy(beatsPerOrbit = beats) } },
                                label = { Text("${beats.toInt()} beats") },
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                if (spatial8d.trajectoryMode == SpatialTrajectoryMode.PENDULUM) {
                    SpatialSliderRow(
                        label = "Pendulum Arc",
                        valueText = "±${spatial8d.arcDeg.roundToInt()}°",
                        value = spatial8d.arcDeg,
                        valueRange = 30f..180f,
                        onPreview = { v -> viewModel.previewSpatial8d { it.copy(arcDeg = v) } },
                        onCommit = { v -> viewModel.updateSpatial { it.copy(arcDeg = v) } },
                    )
                }

                SpatialSliderRow(
                    label = "Spatial Depth",
                    valueText = "${(spatial8d.intensity * 100f).roundToInt()}%",
                    value = spatial8d.intensity,
                    valueRange = 0.15f..1.0f,
                    onPreview = { v -> viewModel.previewSpatial8d { it.copy(intensity = v) } },
                    onCommit = { v -> viewModel.updateSpatial { it.copy(intensity = v) } },
                )
                SpatialSliderRow(
                    label = "Radius (distance)",
                    valueText = String.format(Locale.US, "%.1f m", spatial8d.distanceM),
                    value = spatial8d.distanceM,
                    valueRange = 0.5f..10f,
                    onPreview = { v -> viewModel.previewSpatial8d { it.copy(distanceM = v) } },
                    onCommit = { v -> viewModel.updateSpatial { it.copy(distanceM = v) } },
                )
                SpatialSliderRow(
                    label = "Elevation",
                    valueText = "${spatial8d.elevationDeg.roundToInt()}°",
                    value = spatial8d.elevationDeg,
                    valueRange = -45f..90f,
                    onPreview = { v -> viewModel.previewSpatial8d { it.copy(elevationDeg = v) } },
                    onCommit = { v -> viewModel.updateSpatial { it.copy(elevationDeg = v) } },
                )
                SpatialSliderRow(
                    label = "Vocal Lock",
                    valueText = "${(spatial8d.vocalLock * 100f).roundToInt()}%",
                    value = spatial8d.vocalLock,
                    valueRange = 0f..1f,
                    onPreview = { v -> viewModel.previewSpatial8d { it.copy(vocalLock = v) } },
                    onCommit = { v -> viewModel.updateSpatial { it.copy(vocalLock = v) } },
                )

                Spacer(Modifier.height(8.dp))
                BassAnchorCard(
                    config = spatial8d,
                    onToggle = { on -> viewModel.updateSpatial { it.copy(bassAnchorEnabled = on) } },
                    onPreviewCutoff = { v -> viewModel.previewSpatial8d { it.copy(bassCutoffHz = v) } },
                    onCommitCutoff = { v -> viewModel.updateSpatial { it.copy(bassCutoffHz = v) } },
                )

                Spacer(Modifier.height(12.dp))
                Text(
                    "Room Acoustics",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    SpatialRoomPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = spatial8d.roomPreset == preset,
                            onClick = {
                                viewModel.updateSpatial { it.copy(roomPreset = preset) }
                            },
                            label = { Text(preset.label) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                SpatialSliderRow(
                    label = "Space / Wetness",
                    valueText = "${(spatial8d.roomMix * 100f).roundToInt()}%",
                    value = spatial8d.roomMix,
                    valueRange = 0f..1f,
                    onPreview = { v -> viewModel.previewSpatial8d { it.copy(roomMix = v) } },
                    onCommit = { v -> viewModel.updateSpatial { it.copy(roomMix = v) } },
                )
                SpatialSliderRow(
                    label = "Binaural Crossfeed",
                    valueText = "${(spatial8d.crossfeed * 100f).roundToInt()}%",
                    value = spatial8d.crossfeed,
                    valueRange = 0f..1f,
                    onPreview = { v -> viewModel.previewSpatial8d { it.copy(crossfeed = v) } },
                    onCommit = { v -> viewModel.updateSpatial { it.copy(crossfeed = v) } },
                )

                Spacer(Modifier.height(12.dp))
                Text(
                    "Head Tracking",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (headOrientation.available) {
                            String.format(
                                Locale.US,
                                "Yaw %.0f° · Pitch %.0f° · Roll %.0f°",
                                headOrientation.yawDeg,
                                headOrientation.pitchDeg,
                                headOrientation.rollDeg,
                            )
                        } else {
                            "Sensor unavailable — soundstage stays phone-fixed"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Switch(
                        checked = headTrackingEnabled,
                        onCheckedChange = { on -> viewModel.setHeadTrackingEnabled(on) },
                    )
                }
                Spacer(Modifier.height(6.dp))
                FilledTonalButton(
                    onClick = {
                        viewModel.recenterHead()
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    },
                    enabled = headTrackingEnabled && headOrientation.available,
                ) {
                    Text("Recenter")
                }

                Spacer(Modifier.height(12.dp))
                HrtfSection(
                    config = spatial8d,
                    profileName = hrtfProfileName,
                    telemetryProfileId = telemetry?.hrtfProfileId ?: 0,
                    onToggleBackend = { on ->
                        viewModel.updateSpatial { it.copy(hrtfBackendEnabled = on) }
                    },
                    onProfileName = { name -> viewModel.setHrtfProfileName(name) },
                    onClear = { viewModel.clearHrtf() },
                )

                Spacer(Modifier.height(12.dp))
                PresetsSection(
                    presets = presets,
                    onSave = { name -> viewModel.savePreset(name) },
                    onApply = { preset -> viewModel.applyPreset(preset) },
                    onDelete = { preset -> viewModel.deletePreset(preset) },
                    onReset = { viewModel.resetSpatial8d() },
                    onShare = { viewModel.sharePayload() },
                    onImport = { text -> viewModel.importSharePayload(text) },
                )

                Spacer(Modifier.height(12.dp))
                var showTelemetry by remember { mutableStateOf(false) }
                TextButton(
                    onClick = { showTelemetry = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    val t = telemetry
                    Text(
                        if (t == null) {
                            "Signal path · native unavailable (Kotlin fallback)"
                        } else {
                            String.format(
                                Locale.US,
                                "Signal path · %.0fkHz · CPU %.1f%% · GR -%.1f dB",
                                t.sampleRate / 1000f,
                                t.cpuPercent,
                                t.gainReductionDb,
                            )
                        },
                    )
                }
                if (showTelemetry) {
                    TelemetryDialog(
                        config = spatial8d,
                        telemetry = telemetry,
                        headOrientation = headOrientation,
                        onDismiss = { showTelemetry = false },
                    )
                }
            } else {
                DemoTab(
                    nowMs = nowMs,
                    playing = state.playing,
                    malletEnabled = state.malletEnabled,
                    malletAzimuthDeg = state.malletAzimuthDeg,
                    malletHitAtMs = state.malletHitAtMs,
                    activeInstrument = state.activeInstrument,
                    lastHitAtMs = state.lastHitAtMs,
                    onTogglePlay = viewModel::toggle,
                    onMalletChange = viewModel::setMalletEnabled,
                )
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun SpatialSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onPreview: (Float) -> Unit,
    onCommit: (Float) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(valueText, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
    }
    var local by remember(value) { mutableFloatStateOf(value) }
    Slider(
        value = local,
        onValueChange = { v ->
            local = v
            onPreview(v)
        },
        onValueChangeFinished = { onCommit(local) },
        valueRange = valueRange,
    )
}

@Composable
private fun BassAnchorCard(
    config: Spatial8dConfig,
    onToggle: (Boolean) -> Unit,
    onPreviewCutoff: (Float) -> Unit,
    onCommitCutoff: (Float) -> Unit,
) {
    val anchorColor = MaterialTheme.colorScheme.secondary
    val highColor = MaterialTheme.colorScheme.primary
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Bass Anchor",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "Sub-bass below the cutoff stays centred and mono — kick punch never orbits. Drag the line to retune.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = config.bassAnchorEnabled, onCheckedChange = onToggle)
        }
        Spacer(Modifier.height(8.dp))
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(72.dp)
                .pointerInput(config.bassAnchorEnabled) {
                    if (!config.bassAnchorEnabled) return@pointerInput
                    var lastCutoff = config.bassCutoffHz
                    detectHorizontalDragGestures(
                        onDragEnd = { onCommitCutoff(lastCutoff) },
                    ) { change, _ ->
                        change.consume()
                        val t = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                        val freq = exp(ln(40.0) + t.toDouble() * (ln(400.0) - ln(40.0))).toFloat()
                        lastCutoff = freq.coerceIn(60f, 200f)
                        onPreviewCutoff(lastCutoff)
                    }
                },
        ) {
            val fc = config.bassCutoffHz.toDouble()
            val minLog = ln(40.0)
            val maxLog = ln(400.0)
            fun xFor(freq: Double): Float =
                (((ln(freq) - minLog) / (maxLog - minLog)).toFloat().coerceIn(0f, 1f)) * size.width
            val steps = 64
            var prevLp: Offset? = null
            var prevHp: Offset? = null
            for (i in 0..steps) {
                val t = i.toFloat() / steps.toFloat()
                val freq = exp(minLog + t.toDouble() * (maxLog - minLog))
                val x = t * size.width
                val lpMag = 1.0 / (1.0 + (freq / fc).pow(4))
                val hpMag = 1.0 - lpMag
                val lpPos = Offset(x, size.height * 0.82f - (lpMag * size.height * 0.68f).toFloat())
                val hpPos = Offset(x, size.height * 0.82f - (hpMag * size.height * 0.68f).toFloat())
                prevLp?.let { drawLine(anchorColor.copy(alpha = 0.9f), it, lpPos, strokeWidth = 2.5.dp.toPx()) }
                prevHp?.let { drawLine(highColor.copy(alpha = 0.9f), it, hpPos, strokeWidth = 2.5.dp.toPx()) }
                prevLp = lpPos
                prevHp = hpPos
            }
            val lineX = xFor(fc)
            drawLine(
                color = anchorColor,
                start = Offset(lineX, size.height * 0.06f),
                end = Offset(lineX, size.height * 0.94f),
                strokeWidth = 2.dp.toPx(),
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                "40 Hz",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "${config.bassCutoffHz.roundToInt()} Hz",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                "400 Hz",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HrtfSection(
    config: Spatial8dConfig,
    profileName: String,
    telemetryProfileId: Int,
    onToggleBackend: (Boolean) -> Unit,
    onProfileName: (String) -> Unit,
    onClear: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showInfo by remember { mutableStateOf<String?>(null) }
    val pillText = when {
        telemetryProfileId == 2 && profileName.isNotEmpty() -> profileName
        telemetryProfileId == 1 -> "Built-in HRIR grid"
        telemetryProfileId == 2 -> "Custom HRIR grid"
        else -> "Analytical model"
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) { readSofaHeader(context, uri) }
            onProfileName(result.first)
            showInfo = result.second
        }
    }
    Column(Modifier.fillMaxWidth()) {
        Text(
            "HRTF Profile",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                pillText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Switch(checked = config.hrtfBackendEnabled, onCheckedChange = onToggleBackend)
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { launcher.launch(arrayOf("*/*")) }) {
                Text("Import .sofa")
            }
            TextButton(onClick = onClear) {
                Text("Clear")
            }
        }
        Text(
            ".sofa files are validated here; FIR rendering uses the built-in grid until a native SOFA parser build ships.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    showInfo?.let { message ->
        AlertDialog(
            onDismissRequest = { showInfo = null },
            title = { Text("HRTF import") },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { showInfo = null }) { Text("OK") }
            },
        )
    }
}

/** Reads the display name + HDF5 magic from a picked document (background-safe). */
private fun readSofaHeader(context: android.content.Context, uri: Uri): Pair<String, String> {
    var name = uri.lastPathSegment ?: "HRTF profile"
    try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) cursor.getString(idx)?.let { name = it }
            }
        }
    } catch (_: Exception) {
        // Fall back to the uri segment name.
    }
    val header = ByteArray(8)
    var read = 0
    try {
        context.contentResolver.openInputStream(uri)?.use { input ->
            read = input.read(header)
        }
    } catch (_: Exception) {
        read = 0
    }
    val isHdf5 = read >= 8 &&
        header[0] == 0x89.toByte() && header[1] == 'H'.code.toByte() &&
        header[2] == 'D'.code.toByte() && header[3] == 'F'.code.toByte()
    val message = if (isHdf5) {
        "$name looks like a SOFA (HDF5) file. It is saved as the active profile name; " +
            "FIR rendering currently uses the built-in HRIR grid because this build has no " +
            "native SOFA parser — the analytical/built-in render stays active, your music is unaffected."
    } else {
        "$name was not recognised as a SOFA file (missing HDF5 header). Nothing was changed."
    }
    return (if (isHdf5) name else "") to message
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PresetsSection(
    presets: List<com.lastwave.app.spatial.SpatialPreset>,
    onSave: (String) -> Unit,
    onApply: (com.lastwave.app.spatial.SpatialPreset) -> Unit,
    onDelete: (com.lastwave.app.spatial.SpatialPreset) -> Unit,
    onReset: () -> Unit,
    onShare: () -> String,
    onImport: (String) -> Boolean,
) {
    val context = LocalContext.current
    var showSave by remember { mutableStateOf(false) }
    var showImport by remember { mutableStateOf(false) }
    var saveName by remember { mutableStateOf("") }
    var importText by remember { mutableStateOf("") }
    var importError by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth()) {
        Text(
            "Presets",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
        if (presets.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                presets.forEach { preset ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(
                            selected = false,
                            onClick = { onApply(preset) },
                            label = { Text(preset.name) },
                        )
                        TextButton(onClick = { onDelete(preset) }) {
                            Text("✕")
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { saveName = ""; showSave = true }) {
                Text("Save current")
            }
            TextButton(onClick = onReset) { Text("Reset defaults") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(
                onClick = {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "LastWave 8D preset")
                        putExtra(Intent.EXTRA_TEXT, onShare())
                    }
                    context.startActivity(Intent.createChooser(intent, "Share 8D preset"))
                },
            ) {
                Text("Share JSON")
            }
            TextButton(onClick = { importText = ""; importError = false; showImport = true }) {
                Text("Import JSON")
            }
        }
    }

    if (showSave) {
        AlertDialog(
            onDismissRequest = { showSave = false },
            title = { Text("Save 8D preset") },
            text = {
                OutlinedTextField(
                    value = saveName,
                    onValueChange = { saveName = it },
                    label = { Text("Preset name") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSave(saveName)
                        showSave = false
                    },
                    enabled = saveName.isNotBlank(),
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showSave = false }) { Text("Cancel") }
            },
        )
    }
    if (showImport) {
        AlertDialog(
            onDismissRequest = { showImport = false },
            title = { Text("Import 8D preset") },
            text = {
                Column {
                    OutlinedTextField(
                        value = importText,
                        onValueChange = { importText = it; importError = false },
                        label = { Text("Preset JSON") },
                        minLines = 3,
                    )
                    if (importError) {
                        Text(
                            "Could not parse that preset JSON.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (onImport(importText)) showImport = false else importError = true
                    },
                ) { Text("Import") }
            },
            dismissButton = {
                TextButton(onClick = { showImport = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun TelemetryDialog(
    config: Spatial8dConfig,
    telemetry: com.lastwave.app.playback.SpatialTelemetry?,
    headOrientation: com.lastwave.app.playback.HeadOrientation,
    onDismiss: () -> Unit,
) {
    val profile = when (telemetry?.hrtfProfileId ?: 0) {
        1 -> "Built-in HRIR grid"
        2 -> "Custom HRIR grid"
        else -> "Analytical (Woodworth ITD/ILD)"
    }
    val lines = buildList {
        add("Signal chain")
        add("LR4 crossover (${config.bassCutoffHz.roundToInt()} Hz, anchor ${if (config.bassAnchorEnabled) "on" else "off"})")
        add("Mid/Side vocal lock ${(config.vocalLock * 100f).roundToInt()}% · ${config.trajectoryMode.label}")
        add("Elevation ${config.elevationDeg.roundToInt()}° · Distance ${"%.1f".format(Locale.US, config.distanceM)} m")
        add("Room ${config.roomPreset.label} · Space ${(config.roomMix * 100f).roundToInt()}% · Crossfeed ${(config.crossfeed * 100f).roundToInt()}%")
        add("Output ceiling -1.0 dBFS (spatial) + true-peak limiter downstream")
        add("")
        add("Live telemetry")
        if (telemetry == null) {
            add("Native engine unavailable — Kotlin fallback renderer")
        } else {
            add("Sample rate ${telemetry.sampleRate.roundToInt()} Hz / 32-bit float")
            add("Profile: $profile")
            add("DSP latency ${"%.2f".format(Locale.US, telemetry.latencyMs)} ms (${telemetry.latencySamples.roundToInt()} samples)")
            add("CPU ${"%.1f".format(Locale.US, telemetry.cpuPercent)}% of block")
            add("Limiter gain reduction -${"%.1f".format(Locale.US, telemetry.gainReductionDb)} dB")
        }
        add("Head yaw ${"%.0f".format(Locale.US, headOrientation.yawDeg)}° · pitch ${"%.0f".format(Locale.US, headOrientation.pitchDeg)}° · roll ${"%.0f".format(Locale.US, headOrientation.rollDeg)}°")
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("8D signal path") },
        text = {
            Column {
                lines.forEach { line ->
                    if (line.isEmpty()) Spacer(Modifier.height(8.dp))
                    else Text(line, style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@Composable
private fun DemoTab(
    nowMs: Long,
    playing: Boolean,
    malletEnabled: Boolean,
    malletAzimuthDeg: Double,
    malletHitAtMs: Long,
    activeInstrument: Int,
    lastHitAtMs: Long,
    onTogglePlay: () -> Unit,
    onMalletChange: (Boolean) -> Unit,
) {
    Box(
        modifier = Modifier.size(310.dp),
        contentAlignment = Alignment.Center,
    ) {
        val ringColor = MaterialTheme.colorScheme.primary
        val discColor = MaterialTheme.colorScheme.surfaceContainerLow
        val orbColor = MaterialTheme.colorScheme.tertiary
        val centerBg = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.14f)
        Canvas(Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val radius = min(size.width, size.height) / 2f * 0.84f
            drawCircle(color = discColor, radius = radius * 1.22f, center = Offset(cx, cy))
            for (i in 6 downTo 1) {
                drawCircle(
                    color = ringColor.copy(alpha = 0.05f),
                    radius = radius,
                    center = Offset(cx, cy),
                    style = Stroke(width = 6.dp.toPx() * i),
                )
            }
            drawCircle(
                color = ringColor.copy(alpha = 0.9f),
                radius = radius,
                center = Offset(cx, cy),
                style = Stroke(width = 2.5.dp.toPx()),
            )
            fun screenPos(azimuthDeg: Double, atRadius: Float = radius): Offset {
                val a = Math.toRadians(azimuthDeg) - PI / 2
                return Offset(cx + atRadius * cos(a.toFloat()), cy + atRadius * sin(a.toFloat()))
            }
            if (malletEnabled) {
                val startDeg = malletAzimuthDeg - 55.0
                drawArc(
                    color = ringColor.copy(alpha = 0.30f),
                    startAngle = (startDeg - 90.0).toFloat(),
                    sweepAngle = 55f,
                    useCenter = false,
                    topLeft = Offset(cx - radius, cy - radius),
                    size = Size(radius * 2, radius * 2),
                    style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round),
                )
                val malletAge = (nowMs - malletHitAtMs) / 1000f
                val malletPulse = if (playing) exp(-malletAge * 6f).coerceIn(0f, 1f) else 0f
                val malletPos = screenPos(malletAzimuthDeg)
                drawCircle(
                    color = orbColor.copy(alpha = 0.35f + 0.4f * malletPulse),
                    radius = (11f + 8f * malletPulse).dp.toPx(),
                    center = malletPos,
                )
                drawCircle(
                    color = orbColor,
                    radius = 5.5.dp.toPx(),
                    center = malletPos,
                )
            }
            CIRCLE_INSTRUMENTS.forEachIndexed { index, instrument ->
                val pos = screenPos(instrument.azimuthDeg)
                val age = (nowMs - lastHitAtMs) / 1000f
                val pulse = if (playing && activeInstrument == index) {
                    exp(-age * 5f).coerceIn(0f, 1f)
                } else {
                    0f
                }
                drawCircle(
                    color = ringColor.copy(alpha = 0.16f + 0.5f * pulse),
                    radius = (10f + 13f * pulse).dp.toPx(),
                    center = pos,
                )
                drawCircle(
                    color = ringColor,
                    radius = (4.5f + 2.5f * pulse).dp.toPx(),
                    center = pos,
                )
            }
            drawCircle(
                color = centerBg,
                radius = 27.dp.toPx(),
                center = Offset(cx, cy),
            )
        }
        Icon(
            imageVector = Icons.Rounded.Headphones,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(40.dp),
        )
        Text(
            text = "FRONT",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.TopCenter),
        )
        Text(
            text = "BACK",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }

    Spacer(Modifier.height(16.dp))
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        FilledTonalButton(onClick = onTogglePlay) {
            Icon(
                imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = if (playing) "Pause demo" else "Play demo",
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Orbiting mallet",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Switch(
                checked = malletEnabled,
                onCheckedChange = onMalletChange,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }

    Spacer(Modifier.height(16.dp))
    Text(
        text = "Put headphones on. Seven instruments play from around you — each light is where its sound sits. The bright dot is the mallet circling your head: follow it with your ears, eyes closed works best.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Spacer(Modifier.height(16.dp))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        CIRCLE_INSTRUMENTS.forEach { instrument ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(8.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape)
                )
                Text(
                    text = instrument.name,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
        }
    }
}
