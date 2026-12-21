package com.lastwave.app.ui.spatial

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SurroundSound
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.lastwave.app.playback.MusicPlayer
import com.lastwave.app.ui.common.ExpressiveMotion
import com.lastwave.app.playback.spatial.BusModeId
import com.lastwave.app.playback.spatial.DriftModeId
import com.lastwave.app.playback.spatial.HeadTrackingController
import com.lastwave.app.playback.spatial.LockModeId
import com.lastwave.app.playback.spatial.RoomPresetId
import com.lastwave.app.playback.spatial.SofaProfileImporter
import com.lastwave.app.playback.spatial.SpatialPresetId
import com.lastwave.app.playback.spatial.SpatialPresets
import com.lastwave.app.playback.spatial.SpatialStudioBundle
import com.lastwave.app.playback.spatial.SpatialStudioConfig
import com.lastwave.app.playback.spatial.SpatialStudioStore
import com.lastwave.app.playback.spatial.SpatialTelemetrySnapshot
import com.lastwave.app.playback.spatial.TrackSpatialOverride
import com.lastwave.app.playback.spatial.TrajectoryModeId
import com.lastwave.app.playback.spatial.applySpatialConfig
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private val TnumStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontFeatureSettings = "tnum",
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SpatialStudioScreen(
    player: MusicPlayer,
    currentTrackKey: String?,
    currentTrackTitle: String?,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    val engine = remember(player) { player.nativeAudioEngine.get() }
    val store = remember(context) { SpatialStudioStore(context.applicationContext) }
    val bundleState by store.bundle.collectAsStateWithLifecycle(initialValue = null)
    val bundle = bundleState ?: SpatialStudioBundle()
    val headTracker = remember(context, engine) { HeadTrackingController(context, engine) }
    DisposableEffect(headTracker) {
        onDispose { headTracker.release() }
    }

    var localConfig by remember { mutableStateOf(SpatialStudioConfig()) }
    var hydrated by remember { mutableStateOf(false) }
    LaunchedEffect(bundleState) {
        val loaded = bundleState
        if (loaded != null && !hydrated) {
            localConfig = loaded.config
            player.spatialStudioEnabled = loaded.config.enabled &&
                loaded.config.trajectoryMode != TrajectoryModeId.OFF
            hydrated = true
            engine.applySpatialConfig(loaded.config)
            headTracker.setActive(loaded.config.headTrackingEnabled)
        }
    }
    val config = localConfig
    val latestConfig by rememberUpdatedState(config)

    LaunchedEffect(config.headTrackingEnabled) {
        headTracker.setActive(config.headTrackingEnabled)
    }

    // Lifecycle-aware 60ms telemetry poll (only while screen is RESUMED)
    var telemetry by remember { mutableStateOf(SpatialTelemetrySnapshot()) }
    val trail = remember { mutableStateListOf<Triple<Float, Float, Float>>() }
    LaunchedEffect(config.enabled, config.trajectoryMode, config.reducedMotionUi) {
        trail.clear()
    }

    LaunchedEffect(lifecycleOwner, engine, config.reducedMotionUi) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val buf = FloatArray(15)
            while (isActive) {
                if (engine.getSpatialTelemetry(buf)) {
                    val snap = SpatialTelemetrySnapshot.fromFloatArray(buf)
                    telemetry = snap
                    val cfg = latestConfig
                    if (cfg.enabled && !cfg.reducedMotionUi && cfg.trajectoryMode != TrajectoryModeId.MANUAL) {
                        trail.add(Triple(snap.thetaDeg, snap.phiDeg, snap.radius))
                        if (trail.size > 32) trail.removeAt(0)
                    } else if (trail.isNotEmpty()) {
                        trail.clear()
                    }
                }
                delay(60L)
            }
        }
    }

    var sofaFiles by remember { mutableStateOf(SofaProfileImporter.listProfiles(context)) }
    val sofaPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            val imported = SofaProfileImporter.importFromUri(context, uri, engine)
            if (imported != null) {
                sofaFiles = SofaProfileImporter.listProfiles(context)
                localConfig = localConfig.copy(activeSofaName = imported)
                scope.launch { store.updateConfig { it.copy(activeSofaName = imported) } }
            }
        }
    }

    var orbitCameraMode by remember { mutableStateOf(false) }
    var camYawDeg by remember { mutableFloatStateOf(24f) }
    var camPitchDeg by remember { mutableFloatStateOf(28f) }
    var selectedTab by remember { mutableIntStateOf(0) }
    val domeEntrance = remember { Animatable(0.92f) }
    LaunchedEffect(config.reducedMotionUi) {
        if (config.reducedMotionUi) domeEntrance.snapTo(1f)
        else domeEntrance.animateTo(1f, ExpressiveMotion.spatialSlow())
    }

    fun updateCfg(transform: (SpatialStudioConfig) -> SpatialStudioConfig) {
        val next = transform(localConfig)
        localConfig = next
        player.spatialStudioEnabled = next.enabled && next.trajectoryMode != TrajectoryModeId.OFF
        engine.applySpatialConfig(next)
        scope.launch { store.updateConfig(transform) }
    }

    fun resetToDefaults() {
        val defaults = SpatialStudioConfig()
        localConfig = defaults
        player.spatialStudioEnabled = false
        engine.applySpatialConfig(defaults)
        engine.unloadSofaDataset()
        headTracker.recenter()
        trail.clear()
        camYawDeg = 24f
        camPitchDeg = 28f
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        scope.launch { store.resetConfig() }
        Toast.makeText(context, "Spatial Studio reset to defaults", Toast.LENGTH_SHORT).show()
    }

    val isManualActive = config.enabled && config.trajectoryMode == TrajectoryModeId.MANUAL
    val displayThetaDeg = if (isManualActive) config.manualThetaDeg else telemetry.thetaDeg
    val displayPhiDeg = if (isManualActive) config.manualPhiDeg else telemetry.phiDeg
    val displayRadius = if (isManualActive) config.virtualRadius else telemetry.radius

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                title = {
                    Column {
                        Text(
                            "Spatial Studio",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = when {
                                telemetry.bypassedBitPerfect -> "BYPASSED (BIT-PERFECT)"
                                !config.enabled -> "Off • Stereo bypass"
                                else -> "${config.presetId.label} • ${telemetry.sampleRateHz / 1000} kHz"
                            },
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = when {
                                telemetry.bypassedBitPerfect -> MaterialTheme.colorScheme.tertiary
                                config.enabled -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = ::resetToDefaults) {
                        Icon(
                            Icons.Rounded.RestartAlt,
                            contentDescription = "Reset Spatial Studio to defaults",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = {
                            orbitCameraMode = !orbitCameraMode
                            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                        },
                    ) {
                        Icon(
                            if (orbitCameraMode) Icons.Rounded.SurroundSound else Icons.Rounded.TouchApp,
                            contentDescription = if (orbitCameraMode) "Orbit Camera Mode" else "Move Source Mode",
                            tint = if (orbitCameraMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            // Component 1: Interactive 3D Polar Dome Viewport
            item(key = "dome") {
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp)
                        .graphicsLayer {
                            scaleX = domeEntrance.value
                            scaleY = domeEntrance.value
                        }
                        .semantics {
                            contentDescription = "3D Polar Acoustic Dome showing azimuth ${displayThetaDeg.toInt()} degrees, elevation ${displayPhiDeg.toInt()} degrees"
                        },
                ) {
                    Box(Modifier.fillMaxSize()) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.04f),
                                            MaterialTheme.colorScheme.surfaceContainerLow,
                                        ),
                                    ),
                                ),
                        )
                        PolarDomeCanvas(
                            thetaDeg = displayThetaDeg,
                            phiDeg = displayPhiDeg,
                            radius = displayRadius,
                            headYawDeg = telemetry.headYawDeg,
                            headPitchDeg = telemetry.headPitchDeg,
                            camYawDeg = camYawDeg,
                            camPitchDeg = camPitchDeg,
                            roomPreset = config.roomPreset,
                            anchoredCore = config.anchoredCoreEnabled,
                            enabled = config.enabled,
                            intensity = config.intensityClamp,
                            trail = trail,
                            reducedMotion = config.reducedMotionUi,
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(orbitCameraMode) {
                                    detectDragGestures { change, drag ->
                                        change.consume()
                                        if (orbitCameraMode) {
                                            camYawDeg = (camYawDeg + drag.x * 0.45f) % 360f
                                            camPitchDeg = (camPitchDeg + drag.y * 0.35f).coerceIn(5f, 85f)
                                        } else {
                                            val cur = latestConfig
                                            val startTheta = if (cur.trajectoryMode == TrajectoryModeId.MANUAL) cur.manualThetaDeg else telemetry.thetaDeg
                                            val startPhi = if (cur.trajectoryMode == TrajectoryModeId.MANUAL) cur.manualPhiDeg else telemetry.phiDeg
                                            val nextTheta = ((startTheta + drag.x * 0.55f + 180f) % 360f + 360f) % 360f - 180f
                                            val nextPhi = (startPhi - drag.y * 0.4f).coerceIn(-40f, 90f)
                                            if (abs(nextTheta) < 2f || abs(abs(nextTheta) - 90f) < 2f || nextPhi > 87f) {
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                            updateCfg {
                                                it.copy(
                                                    enabled = true,
                                                    presetId = if (it.presetId == SpatialPresetId.OFF) SpatialPresetId.DOME_12D else it.presetId,
                                                    trajectoryMode = TrajectoryModeId.MANUAL,
                                                    manualThetaDeg = nextTheta,
                                                    manualPhiDeg = nextPhi,
                                                )
                                            }
                                        }
                                    }
                                },
                        )

                        // Top-left live spherical coordinates, floating over the dome
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            tonalElevation = 2.dp,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(12.dp),
                        ) {
                            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                Text(
                                    text = "θ ${"%+05.1f".format(displayThetaDeg)}°  φ ${"%+04.1f".format(displayPhiDeg)}°  r ${"%.2f".format(displayRadius)}",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFeatureSettings = "tnum",
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = if (config.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = when {
                                        !config.enabled -> "Spatial off — pick a preset or drag the dome"
                                        orbitCameraMode -> "Drag: Orbit Camera"
                                        else -> "Drag: Position Source"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                    }
                }
            }

            // Limiter/CPU caption: flat row under the dome, cannot collide with the coords chip
            item(key = "telemetry_caption") {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "GR -${"%.1f".format(telemetry.limiterGrDb)} dB",
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "CPU ${"%.1f".format(telemetry.cpuLoadPercent)}%",
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Component 2A: Always-Visible Quick Control Strip (flat section, no card)
            item(key = "quick_strip") {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            SpatialPresetId.entries.forEach { preset ->
                                FilterChip(
                                    selected = config.presetId == preset,
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                                        updateCfg { SpatialPresets.applyPreset(it, preset) }
                                    },
                                    label = { Text(preset.label) },
                                )
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Intensity", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
                            Spacer(Modifier.width(8.dp))
                            Slider(
                                value = config.intensityClamp,
                                onValueChange = { v -> updateCfg { it.copy(intensityClamp = v) } },
                                valueRange = 0f..1f,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                "${(config.intensityClamp * 100).toInt()}%",
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(
                                selected = config.lockMode == LockModeId.WORLD_LOCKED,
                                onClick = {
                                    val next = if (config.lockMode == LockModeId.WORLD_LOCKED) LockModeId.HEAD_LOCKED else LockModeId.WORLD_LOCKED
                                    updateCfg { it.copy(lockMode = next) }
                                },
                                label = { Text(config.lockMode.label) },
                            )
                            OutlinedButton(
                                onClick = {
                                    headTracker.recenter()
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Icon(Icons.Rounded.CenterFocusStrong, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Recenter")
                            }
                            Spacer(Modifier.weight(1f))
                            val corrColor = when {
                                telemetry.correlation < 0f -> MaterialTheme.colorScheme.error
                                telemetry.correlation < 0.25f -> MaterialTheme.colorScheme.tertiary
                                else -> MaterialTheme.colorScheme.primary
                            }
                            Text(
                                "Corr ${"%+.2f".format(telemetry.correlation)}",
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.SemiBold,
                                color = corrColor,
                            )
                        }
                    }
            }

            // Component 2B: 5-Tab Precision Studio Drawer
            item(key = "tabs") {
                val tabs = listOf("Trajectory", "Room", "Head-Track", "Ambisonics", "Safety")
                PrimaryScrollableTabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = MaterialTheme.colorScheme.background,
                    edgePadding = 4.dp,
                ) {
                    tabs.forEachIndexed { idx, title ->
                        Tab(
                            selected = selectedTab == idx,
                            onClick = { selectedTab = idx },
                            text = {
                                Text(
                                    title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            },
                        )
                    }
                }
            }

            item(key = "tab_content") {
                AnimatedContent(
                    targetState = selectedTab,
                    transitionSpec = {
                        if (config.reducedMotionUi) {
                            fadeIn(ExpressiveMotion.effectsDefault()) togetherWith fadeOut(ExpressiveMotion.effectsDefault())
                        } else {
                            (fadeIn(ExpressiveMotion.effectsDefault()) + slideInVertically(ExpressiveMotion.spatialSlow()) { it / 8 }) togetherWith
                                (fadeOut(ExpressiveMotion.effectsDefault()) + slideOutVertically(ExpressiveMotion.spatialSlow()) { -it / 8 })
                        }
                    },
                    label = "spatialTab",
                ) { tab ->
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        when (tab) {
                            0 -> TrajectoryTab(config, ::updateCfg)
                            1 -> RoomTab(config, ::updateCfg)
                            2 -> HeadTrackingTab(config, telemetry, headTracker.availabilityStatus(config.headTrackingEnabled).label, ::updateCfg) {
                                headTracker.recenter()
                            }
                            3 -> AmbisonicsTab(config, telemetry, sofaFiles, { sofaPicker.launch(arrayOf("*/*")) }, { name ->
                                if (SofaProfileImporter.activateProfile(context, name, engine)) {
                                    updateCfg { it.copy(activeSofaName = name) }
                                }
                            }, {
                                engine.unloadSofaDataset()
                                updateCfg { it.copy(activeSofaName = "Built-in Binaural") }
                            }, ::updateCfg)
                            else -> SafetyTab(
                                config = config,
                                telemetry = telemetry,
                                currentTrackKey = currentTrackKey,
                                currentTrackTitle = currentTrackTitle,
                                hasTrackOverride = currentTrackKey != null && currentTrackKey in bundle.trackOverrides,
                                onSaveTrackOverride = {
                                    if (currentTrackKey != null) {
                                        scope.launch {
                                            store.saveTrackOverride(
                                                TrackSpatialOverride(
                                                    trackKey = currentTrackKey,
                                                    presetId = config.presetId,
                                                    intensityClamp = config.intensityClamp,
                                                    roomPreset = config.roomPreset,
                                                    dopplerEnabled = config.dopplerEnabled,
                                                    anchoredCoreEnabled = config.anchoredCoreEnabled,
                                                ),
                                            )
                                        }
                                    }
                                },
                                onResetTrackOverride = {
                                    if (currentTrackKey != null) {
                                        scope.launch { store.clearTrackOverride(currentTrackKey) }
                                    }
                                },
                                updateCfg = ::updateCfg,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrajectoryTab(config: SpatialStudioConfig, updateCfg: ((SpatialStudioConfig) -> SpatialStudioConfig) -> Unit) {
    Text("Trajectory Mode", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        TrajectoryModeId.entries.forEach { mode ->
            FilterChip(
                selected = config.trajectoryMode == mode,
                onClick = {
                    updateCfg {
                        it.copy(
                            enabled = mode != TrajectoryModeId.OFF,
                            presetId = if (mode == TrajectoryModeId.OFF) SpatialPresetId.OFF else it.presetId,
                            trajectoryMode = mode,
                        )
                    }
                },
                label = { Text(mode.label, fontSize = 11.sp) },
            )
        }
    }
    LabeledSlider("Orbit Speed", "${"%.2f".format(config.speedHz)} Hz", config.speedHz, 0.01f..1.0f) { v ->
        updateCfg { it.copy(speedHz = v) }
    }
    LabeledSlider("Elevation Arc", "${config.elevationRangeDeg.toInt()}°", config.elevationRangeDeg, 0f..90f) { v ->
        updateCfg { it.copy(elevationRangeDeg = v) }
    }
    LabeledSlider("Virtual Radius (r)", "${"%.2f".format(config.virtualRadius)} m", config.virtualRadius, 0.2f..3.0f) { v ->
        updateCfg { it.copy(virtualRadius = v) }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Zenith Hold / Anchored Core", color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = config.anchoredCoreEnabled, onCheckedChange = { c -> updateCfg { it.copy(anchoredCoreEnabled = c) } })
    }
    if (config.anchoredCoreEnabled) {
        LabeledSlider("Center Anchor Mix", "${(config.centerAnchorMix * 100).toInt()}%", config.centerAnchorMix, 0f..1f) { v ->
            updateCfg { it.copy(centerAnchorMix = v) }
        }
    }
    LabeledSlider("Transient Pinning", "${(config.transientPinStrength * 100).toInt()}%", config.transientPinStrength, 0f..1f) { v ->
        updateCfg { it.copy(transientPinStrength = v) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoomTab(config: SpatialStudioConfig, updateCfg: ((SpatialStudioConfig) -> SpatialStudioConfig) -> Unit) {
    Text("Room Acoustic Size", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        RoomPresetId.entries.forEach { preset ->
            FilterChip(
                selected = config.roomPreset == preset,
                onClick = { updateCfg { it.copy(roomPreset = preset) } },
                label = { Text(preset.label, fontSize = 11.sp) },
            )
        }
    }
    // Early-Reflection Tap Timeline Graph
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.medium),
    ) {
        val taps = listOf(4.3f to 0.85f, 8.7f to 0.68f, 13.5f to 0.55f, 19.2f to 0.44f, 26.8f to 0.34f, 34.5f to 0.25f)
        val scale = when (config.roomPreset) {
            RoomPresetId.NONE -> 0f
            RoomPresetId.NEARFIELD -> 0.35f
            RoomPresetId.STUDIO -> 0.70f
            RoomPresetId.CONCERT_HALL -> 1.25f
            RoomPresetId.OPEN_DOME -> 1.65f
        }
        drawLine(primary, Offset(12f, size.height - 6f), Offset(12f, 8f), strokeWidth = 4f)
        taps.forEach { (ms, amp) ->
            val x = 12f + ((ms * scale) / 60f).coerceIn(0f, 1f) * (size.width - 24f)
            val y = size.height - 6f - amp * config.earlyMix * (size.height - 16f)
            drawLine(secondary, Offset(x, size.height - 6f), Offset(x, y), strokeWidth = 3f)
        }
    }
    LabeledSlider("Early Reflections Mix", "${(config.earlyMix * 100).toInt()}%", config.earlyMix, 0f..1f) { v ->
        updateCfg { it.copy(earlyMix = v) }
    }
    LabeledSlider("Late FDN Decay", "${(config.lateDecay * 100).toInt()}%", config.lateDecay, 0f..0.92f) { v ->
        updateCfg { it.copy(lateDecay = v) }
    }
    LabeledSlider("Air Absorption", "${(config.airAbsorptionAmount * 100).toInt()}%", config.airAbsorptionAmount, 0f..1f) { v ->
        updateCfg { it.copy(airAbsorptionAmount = v) }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Column(Modifier.weight(1f)) {
            Text("Doppler Micro-Pitch", color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)
            Text("Alters Pitch — Off by default for purest playback", color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.labelSmall)
        }
        Switch(checked = config.dopplerEnabled, onCheckedChange = { c -> updateCfg { it.copy(dopplerEnabled = c) } })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeadTrackingTab(
    config: SpatialStudioConfig,
    telemetry: SpatialTelemetrySnapshot,
    sensorStatus: String,
    updateCfg: ((SpatialStudioConfig) -> SpatialStudioConfig) -> Unit,
    onRecenter: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Column {
            Text("IMU Head-Tracking", color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)
            Text("Sensor: $sensorStatus", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
        }
        Switch(checked = config.headTrackingEnabled, onCheckedChange = { c -> updateCfg { it.copy(headTrackingEnabled = c) } })
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PoseTile("Yaw", telemetry.headYawDeg, Modifier.weight(1f))
        PoseTile("Pitch", telemetry.headPitchDeg, Modifier.weight(1f))
        PoseTile("Roll", telemetry.headRollDeg, Modifier.weight(1f))
    }
    Text("Drift Compensation", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        DriftModeId.entries.forEach { d ->
            FilterChip(
                selected = config.driftMode == d,
                onClick = { updateCfg { it.copy(driftMode = d) } },
                label = { Text(d.label, fontSize = 11.sp) },
            )
        }
    }
    LabeledSlider("Angular Deadband", "${"%.2f".format(config.deadbandDeg)}°", config.deadbandDeg, 0f..2.5f) { v ->
        updateCfg { it.copy(deadbandDeg = v) }
    }
    LabeledSlider("Smoothing Damping", "${(config.smoothingDamping * 100).toInt()}%", config.smoothingDamping, 0.1f..0.98f) { v ->
        updateCfg { it.copy(smoothingDamping = v) }
    }
    Button(
        onClick = onRecenter,
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text("Recenter Now", fontWeight = FontWeight.Bold)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AmbisonicsTab(
    config: SpatialStudioConfig,
    telemetry: SpatialTelemetrySnapshot,
    sofaFiles: List<java.io.File>,
    onImportSofa: () -> Unit,
    onSelectSofa: (String) -> Unit,
    onClearSofa: () -> Unit,
    updateCfg: ((SpatialStudioConfig) -> SpatialStudioConfig) -> Unit,
) {
    Text("Spatial Bus Mode", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BusModeId.entries.forEach { bus ->
            FilterChip(
                selected = config.busMode == bus,
                onClick = { updateCfg { it.copy(busMode = bus) } },
                label = { Text("${bus.label} (${bus.cpuHint})", fontSize = 11.sp) },
            )
        }
    }
    LabeledSlider("M/S Spatial Width", "${(config.msWidth * 100).toInt()}%", config.msWidth, 0f..1.8f) { v ->
        updateCfg { it.copy(msWidth = v) }
    }
    LabeledSlider("Haas Decorrelation", "${"%.1f".format(config.haasDecorrelationMs)} ms", config.haasDecorrelationMs, 0f..8.0f) { v ->
        updateCfg { it.copy(haasDecorrelationMs = v) }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Column(Modifier.weight(1f)) {
            Text("HRTF Dataset: ${config.activeSofaName}", color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)
            if (telemetry.pinnaFallbackActive) {
                Text("Pinna-Notch Fallback Active", color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.labelSmall)
            } else {
                Text("SOFA Grid Points: ${telemetry.sofaGridCount}", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
            }
        }
        OutlinedButton(onClick = onImportSofa) {
            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Import .sofa", fontSize = 11.sp)
        }
    }
    if (sofaFiles.isNotEmpty() || config.activeSofaName != "Built-in Binaural") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(
                selected = config.activeSofaName == "Built-in Binaural",
                onClick = onClearSofa,
                label = { Text("Built-in Binaural", fontSize = 11.sp) },
            )
            sofaFiles.forEach { file ->
                FilterChip(
                    selected = config.activeSofaName == file.name,
                    onClick = { onSelectSofa(file.name) },
                    label = { Text(file.name, fontSize = 11.sp) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SafetyTab(
    config: SpatialStudioConfig,
    telemetry: SpatialTelemetrySnapshot,
    currentTrackKey: String?,
    currentTrackTitle: String?,
    hasTrackOverride: Boolean,
    onSaveTrackOverride: () -> Unit,
    onResetTrackOverride: () -> Unit,
    updateCfg: ((SpatialStudioConfig) -> SpatialStudioConfig) -> Unit,
) {
    Text("Bass-Mono Crossover", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(0, 80, 120, 150).forEach { hz ->
            FilterChip(
                selected = config.bassMonoHz == hz,
                onClick = { updateCfg { it.copy(bassMonoHz = hz) } },
                label = { Text(if (hz == 0) "Off" else "$hz Hz", fontSize = 11.sp) },
            )
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Auto Phase Guard", color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = config.autoPhaseGuard, onCheckedChange = { c -> updateCfg { it.copy(autoPhaseGuard = c) } })
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Battery-Saver / Reduced-Motion UI", color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = config.reducedMotionUi, onCheckedChange = { c -> updateCfg { it.copy(reducedMotionUi = c) } })
    }
    Text("True-Peak Limiter (-1.0 dBTP Ceiling): -${"%.1f".format(telemetry.limiterGrDb)} dB GR", style = TnumStyle.copy(fontSize = 12.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    LinearProgressIndicator(
        progress = { (telemetry.limiterGrDb / 12f).coerceIn(0f, 1f) },
        modifier = Modifier.fillMaxWidth().height(6.dp),
    )
    if (currentTrackKey != null) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Text("Per-Track Profile: ${currentTrackTitle ?: "Current Track"}", color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onSaveTrackOverride, modifier = Modifier.weight(1f)) {
                Text("Save Override", fontSize = 12.sp)
            }
            if (hasTrackOverride) {
                OutlinedButton(onClick = onResetTrackOverride, modifier = Modifier.weight(1f)) {
                    Text("Reset Override", fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun PoseTile(label: String, deg: Float, modifier: Modifier = Modifier) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier,
    ) {
        Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("${"%+.1f".format(deg)}°", style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun LabeledSlider(label: String, valueText: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(valueText, style = TnumStyle.copy(fontSize = 12.sp), color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
        )
    }
}

@Composable
private fun PolarDomeCanvas(
    thetaDeg: Float,
    phiDeg: Float,
    radius: Float,
    headYawDeg: Float,
    headPitchDeg: Float,
    camYawDeg: Float,
    camPitchDeg: Float,
    roomPreset: RoomPresetId,
    anchoredCore: Boolean,
    enabled: Boolean,
    intensity: Float,
    trail: List<Triple<Float, Float, Float>>,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val hairline = MaterialTheme.colorScheme.outlineVariant
    val secondary = MaterialTheme.colorScheme.secondary
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val primary = MaterialTheme.colorScheme.primary
    val onPrimary = MaterialTheme.colorScheme.onPrimary
    Canvas(modifier = modifier) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.58f
        val scale = size.minDimension * 0.34f

        val cyRad = camYawDeg * (PI / 180.0)
        val cpRad = camPitchDeg * (PI / 180.0)

        fun project(azDeg: Float, elDeg: Float, rNorm: Float): Offset {
            val az = azDeg * (PI / 180.0)
            val el = elDeg * (PI / 180.0)
            val x = rNorm * cos(el) * sin(az)
            val y = rNorm * sin(el)
            val z = rNorm * cos(el) * cos(az)

            val rx = x * cos(cyRad) - z * sin(cyRad)
            val rz = x * sin(cyRad) + z * cos(cyRad)
            val ry = y * cos(cpRad) - rz * sin(cpRad)
            return Offset(cx + (rx * scale).toFloat(), cy - (ry * scale).toFloat())
        }

        // Horizon ring + room box
        val ringPath = Path()
        for (deg in 0..360 step 10) {
            val pt = project(deg.toFloat(), 0f, 1.0f)
            if (deg == 0) ringPath.moveTo(pt.x, pt.y) else ringPath.lineTo(pt.x, pt.y)
        }
        drawPath(ringPath, if (enabled) hairline else hairline.copy(alpha = 0.55f), style = Stroke(width = 1.5f))
        // Latitude rings give the dome its spherical depth
        for ((el, rN) in listOf(35f to 0.82f, 65f to 0.42f)) {
            val latPath = Path()
            for (deg in 0..360 step 10) {
                val pt = project(deg.toFloat(), el, rN)
                if (deg == 0) latPath.moveTo(pt.x, pt.y) else latPath.lineTo(pt.x, pt.y)
            }
            drawPath(latPath, hairline.copy(alpha = if (enabled) 0.35f else 0.18f), style = Stroke(width = 1.2f))
        }

        if (roomPreset != RoomPresetId.NONE) {
            val arcPath = Path()
            for (deg in -90..90 step 10) {
                val pt = project(0f, deg.toFloat(), 1.0f)
                if (deg == -90) arcPath.moveTo(pt.x, pt.y) else arcPath.lineTo(pt.x, pt.y)
            }
            drawPath(arcPath, secondary.copy(alpha = 0.28f), style = Stroke(width = 1.5f))
        }

        // Central head & gaze cone
        drawCircle(muted.copy(alpha = 0.35f), radius = 10f, center = Offset(cx, cy))
        val gaze = project(headYawDeg, headPitchDeg.coerceIn(-40f, 60f), 0.42f)
        drawLine(if (enabled) primary else muted.copy(alpha = 0.5f), Offset(cx, cy), gaze, strokeWidth = 2.5f)

        // Motion trail
        if (enabled && !reducedMotion && trail.size > 1) {
            for (i in 1 until trail.size) {
                val (t0, p0, r0) = trail[i - 1]
                val (t1, p1, r1) = trail[i]
                val alpha = i.toFloat() / trail.size.toFloat()
                drawLine(
                    color = primary.copy(alpha = alpha * 0.28f),
                    start = project(t0, p0, (r0 / 1.5f).coerceIn(0.3f, 1.3f)),
                    end = project(t1, p1, (r1 / 1.5f).coerceIn(0.3f, 1.3f)),
                    strokeWidth = 2.5f,
                )
            }
        }

        // Anchored Core ghost node
        if (enabled && anchoredCore) {
            val corePt = project(0f, 0f, 0.35f)
            drawCircle(secondary.copy(alpha = 0.7f), radius = 6f, center = corePt)
        }

        // Active virtual source + drop line to horizon (drawn directly from live coordinates so it stays locked to its trail)
        val rProj = (radius / 1.5f).coerceIn(0.3f, 1.35f)
        val srcPt = project(thetaDeg, phiDeg, rProj)
        val floorPt = project(thetaDeg, 0f, rProj)
        val srcColor = if (enabled) primary else muted
        drawLine(srcColor.copy(alpha = 0.35f), floorPt, srcPt, strokeWidth = 1.5f)
        if (enabled) {
            val glowBoost = 0.7f + 0.6f * intensity.coerceIn(0f, 1f)
            drawCircle(primary.copy(alpha = 0.16f), radius = 26f * glowBoost, center = srcPt)
            drawCircle(primary.copy(alpha = 0.30f), radius = 15f * glowBoost, center = srcPt)
        }
        drawCircle(srcColor, radius = if (enabled) 8f else 6f, center = srcPt)
        if (enabled) drawCircle(onPrimary, radius = 3.5f, center = srcPt)
    }
}
