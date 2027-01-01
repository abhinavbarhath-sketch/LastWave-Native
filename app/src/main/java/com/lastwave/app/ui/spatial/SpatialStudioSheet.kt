package com.lastwave.app.ui.spatial

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.playback.MusicPlayer
import com.lastwave.app.playback.spatial.BusModeId
import com.lastwave.app.playback.spatial.DriftModeId
import com.lastwave.app.playback.spatial.HeadTrackerStatus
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
import com.lastwave.app.ui.common.ConnectedButtonGroup
import com.lastwave.app.ui.common.ConnectedButtonItem
import com.lastwave.app.ui.common.ExpressiveHeader
import com.lastwave.app.ui.common.ExpressiveMotion
import com.lastwave.app.ui.common.GroupGap
import com.lastwave.app.ui.common.GroupPosition
import com.lastwave.app.ui.common.groupContainer
import com.lastwave.app.ui.common.groupPositionFor
import com.lastwave.app.ui.common.groupShape
import com.lastwave.app.ui.skin.SkinCornerShape
import com.lastwave.app.ui.theme.LiquidSlider
import com.lastwave.app.ui.theme.ThemedIcon as Icon
import com.lastwave.app.ui.theme.ThemedSwitch as Switch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

private val StudioTabItems = listOf(
    ConnectedButtonItem("Motion"),
    ConnectedButtonItem("Room"),
    ConnectedButtonItem("Head"),
    ConnectedButtonItem("Bus"),
    ConnectedButtonItem("Safety"),
)

private val PresetDescriptions = mapOf(
    SpatialPresetId.OFF to "Bit-exact, untouched",
    SpatialPresetId.NEARFIELD to "Intimate desk speakers",
    SpatialPresetId.STUDIO_ROOM to "Anchored mixing room",
    SpatialPresetId.CONCERT_HALL to "Wide gentle pendulum",
    SpatialPresetId.PENDULUM to "Calm side-to-side arc",
    SpatialPresetId.HORIZON_8D to "Classic 360° circle",
    SpatialPresetId.DOME_12D to "Full overhead helix",
    SpatialPresetId.ZENITH_ANCHOR to "Airy height + locked vocals",
)

private val TrajectoryDescriptions = mapOf(
    TrajectoryModeId.OFF to "No movement — sound stays straight in front of you.",
    TrajectoryModeId.HORIZON to "Classic 8D circle traveling evenly around ear level.",
    TrajectoryModeId.FIGURE8 to "Smooth infinity path crossing gently behind and ahead of you.",
    TrajectoryModeId.SPIRAL to "Gradually rises and falls overhead while circling the room.",
    TrajectoryModeId.PENDULUM to "Swings calmly left-to-right across the front soundstage.",
    TrajectoryModeId.HELIX_12D to "Full 3D overhead dome path combining azimuth spin and height lift.",
    TrajectoryModeId.MANUAL to "Fixed spot you place directly by dragging on the dome above.",
    TrajectoryModeId.NEARFIELD to "Compact speaker triangle slightly forward for natural stereo imaging.",
)

private val RoomDescriptions = mapOf(
    RoomPresetId.NONE to "Dry studio feed with zero virtual walls or echoes.",
    RoomPresetId.NEARFIELD to "Tight treated room — crisp vocal presence, minimal tail.",
    RoomPresetId.STUDIO to "Balanced control room with gentle early wall reflections.",
    RoomPresetId.CONCERT_HALL to "Large acoustic hall with lush reflections and long natural bloom.",
    RoomPresetId.OPEN_DOME to "Expansive airy canopy ideal for overhead 12D movement.",
)

private val BusDescriptions = mapOf(
    BusModeId.DIRECT_BINAURAL to "Fastest path: places the stereo field directly into HRTF ears with lowest CPU use.",
    BusModeId.FOA_BFORMAT to "First-Order Ambisonics: blends room reflections smoothly around a 4-channel soundfield.",
    BusModeId.HOA_HIGH_DETAIL to "Higher-Order Ambisonics: sharpest front/back and overhead 12D separation at higher CPU cost.",
)

private val DriftDescriptions = mapOf(
    DriftModeId.OFF to "Uses raw sensor heading — best if you recenter manually.",
    DriftModeId.GENTLE to "Slowly corrects tiny sensor drift when you sit still for a few seconds.",
    DriftModeId.AUTO to "Actively tracks resting posture so the front stage stays centered on long sessions.",
)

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
    val store = remember(context) { SpatialStudioStore(context.applicationContext) }
    val bundle by store.bundle.collectAsStateWithLifecycle(initialValue = SpatialStudioBundle())
    val config = bundle.config
    val engine = remember(player) { player.nativeAudioEngine.get() }
    val headTracker = remember(context, engine) { HeadTrackingController(context, engine) }

    var selectedTab by remember { mutableIntStateOf(0) }
    var telemetry by remember { mutableStateOf(SpatialTelemetrySnapshot()) }
    var trackerStatus by remember { mutableStateOf(headTracker.availabilityStatus(config.headTrackingEnabled)) }
    var installedSofas by remember { mutableStateOf(SofaProfileImporter.listProfiles(context)) }
    var showGuide by remember { mutableStateOf(false) }
    val recenterPulse = remember { Animatable(0f) }

    val sofaPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val imported = withContext(Dispatchers.IO) { SofaProfileImporter.importFromUri(context, uri, engine) }
            if (imported != null) {
                installedSofas = withContext(Dispatchers.IO) { SofaProfileImporter.listProfiles(context) }
                store.updateConfig { it.copy(activeSofaName = imported) }
                Toast.makeText(context, "Loaded HRTF profile: $imported", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "Could not load .sofa file — using built-in binaural", Toast.LENGTH_LONG).show()
            }
        }
    }

    LaunchedEffect(config.headTrackingEnabled) {
        trackerStatus = headTracker.setActive(config.headTrackingEnabled)
    }

    DisposableEffect(headTracker) {
        onDispose { headTracker.release() }
    }

    LaunchedEffect(engine) {
        val buf = FloatArray(15)
        while (true) {
            if (engine.getSpatialTelemetry(buf)) {
                telemetry = SpatialTelemetrySnapshot.fromFloatArray(buf)
            }
            delay(120L)
        }
    }

    fun updateCfg(transform: (SpatialStudioConfig) -> SpatialStudioConfig) {
        val next = transform(config)
        engine.applySpatialConfig(next)
        scope.launch { store.updateConfig { transform(it) } }
    }

    fun resetAll() {
        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        val defaults = SpatialStudioConfig()
        engine.unloadSofaDataset()
        engine.applySpatialConfig(defaults)
        scope.launch { store.resetConfig() }
        Toast.makeText(context, "Spatial Studio reset to defaults", Toast.LENGTH_SHORT).show()
    }

    fun triggerRecenter() {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        headTracker.recenter()
        scope.launch {
            recenterPulse.snapTo(0f)
            recenterPulse.animateTo(1f, animationSpec = tween(550, easing = FastOutSlowInEasing))
            recenterPulse.snapTo(0f)
        }
        Toast.makeText(context, "Facing direction recentered", Toast.LENGTH_SHORT).show()
    }

    val usbBypass = player.isUsbExclusiveActive
    val sysEffectsBypass = player.systemEffectsEffective
    val statusText = when {
        !config.enabled || config.trajectoryMode == TrajectoryModeId.OFF -> "Off · Signal untouched"
        usbBypass -> "Bypassed · USB Exclusive active"
        sysEffectsBypass -> "Paused · System Audio Effects own output"
        else -> "${config.presetId.label} · Active"
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            ExpressiveHeader(
                title = "Spatial Studio",
                subtitle = statusText,
                onBack = onBack,
                actions = {
                    IconButton(onClick = { showGuide = !showGuide }) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = "How Spatial Studio works",
                            tint = if (showGuide) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = ::resetAll) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = "Reset Spatial Studio",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = innerPadding.calculateTopPadding() + 8.dp, bottom = innerPadding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Optional expandable plain-English intro card
            AnimatedVisibility(
                visible = showGuide,
                enter = expandVertically(ExpressiveMotion.spatialDefault()) + fadeIn(ExpressiveMotion.effectsDefault()),
                exit = shrinkVertically(ExpressiveMotion.spatialFast()) + fadeOut(ExpressiveMotion.effectsFast()),
            ) {
                Surface(
                    shape = SkinCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "How 9D & 12D Spatial Audio works",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Text(
                            "Spatial Studio runs inside LastWave's C++ audio engine using ear-timing (ITD), ear-level (ILD), pinna/SOFA HRTF filtering, and virtual room reflections. Use headphones for full effect. While active, Bit-Perfect and Internal Direct pause automatically so the effect can process your music; turning it Off restores them immediately.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }

            // Honest routing warning banner when another mode owns the audio path
            AnimatedVisibility(visible = config.enabled && (usbBypass || sysEffectsBypass)) {
                Surface(
                    shape = SkinCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = if (usbBypass) {
                                "USB Exclusive DAC output is active, so raw audio bypasses Spatial Studio. Turn off USB Exclusive to hear it."
                            } else {
                                "System Audio Effects mode is active and owns the audio feed. Turn it off in Settings to hear Spatial Studio."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                }
            }

            // Hero: Interactive Polar Dome + Power toggle + live telemetry HUD
            Surface(
                shape = SkinCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = if (config.enabled) config.presetId.label else "Spatial Engine Off",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (config.enabled && !usbBypass && !sysEffectsBypass) {
                                    "Drag on the dome to place sound anywhere around you"
                                } else {
                                    "Pick a preset or toggle on to open the 3D soundstage"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = config.enabled,
                            onCheckedChange = { on ->
                                haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                                updateCfg {
                                    if (on && it.trajectoryMode == TrajectoryModeId.OFF) {
                                        SpatialPresets.applyPreset(it, SpatialPresetId.DOME_12D)
                                    } else {
                                        it.copy(enabled = on)
                                    }
                                }
                            },
                        )
                    }

                    PolarDomeHeroCanvas(
                        config = config,
                        telemetry = telemetry,
                        processingActive = config.enabled && !usbBypass && !sysEffectsBypass,
                        onManualPlace = { az, el ->
                            updateCfg {
                                it.copy(
                                    enabled = true,
                                    trajectoryMode = TrajectoryModeId.MANUAL,
                                    manualThetaDeg = az,
                                    manualPhiDeg = el,
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(216.dp),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TelemetryReadout("Az", "${"%+.0f".format(Locale.US, telemetry.thetaDeg)}°")
                        TelemetryReadout("El", "${"%+.0f".format(Locale.US, telemetry.phiDeg)}°")
                        TelemetryReadout("Dist", "${"%.1f".format(Locale.US, telemetry.radius)}m")
                        TelemetryReadout(
                            "Corr",
                            "${"%+.2f".format(Locale.US, telemetry.correlation)}",
                            highlightError = telemetry.correlation < 0f,
                        )
                        TelemetryReadout("GR", "-${"%.1f".format(Locale.US, telemetry.limiterGrDb)}dB")
                    }
                }
            }

            // Preset strip with plain-English "best for" subtitles
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "Presets",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SpatialPresetId.entries.forEach { preset ->
                        val selected = config.presetId == preset && (preset == SpatialPresetId.OFF || config.enabled)
                        PresetPillCard(
                            title = preset.label,
                            subtitle = PresetDescriptions[preset].orEmpty(),
                            selected = selected,
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                                updateCfg { SpatialPresets.applyPreset(it, preset) }
                            },
                        )
                    }
                }
            }

            // Native connected tab switcher
            ConnectedButtonGroup(
                items = StudioTabItems,
                selectedIndex = selectedTab,
                onSelect = { selectedTab = it },
            )

            // Tab body with spring-driven AnimatedContent
            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = {
                    (fadeIn(ExpressiveMotion.effectsDefault())) togetherWith
                        (fadeOut(ExpressiveMotion.effectsFast()))
                },
                label = "spatial_studio_tab",
            ) { tab ->
                when (tab) {
                    0 -> MotionTabContent(config, ::updateCfg)
                    1 -> RoomTabContent(config, ::updateCfg)
                    2 -> HeadTrackingTabContent(
                        config = config,
                        telemetry = telemetry,
                        trackerStatus = trackerStatus,
                        recenterPulse = recenterPulse.value,
                        onUpdate = ::updateCfg,
                        onRecenter = ::triggerRecenter,
                    )
                    3 -> BusAndSofaTabContent(
                        config = config,
                        telemetry = telemetry,
                        installedSofas = installedSofas,
                        onUpdate = ::updateCfg,
                        onImportSofa = { sofaPicker.launch(arrayOf("*/*")) },
                        onSelectBuiltIn = {
                            engine.unloadSofaDataset()
                            updateCfg { it.copy(activeSofaName = "Built-in Binaural") }
                            Toast.makeText(context, "Switched to Built-in Binaural HRTF", Toast.LENGTH_SHORT).show()
                        },
                        onSelectSofa = { fileName ->
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) { SofaProfileImporter.activateProfile(context, fileName, engine) }
                                if (ok) {
                                    updateCfg { it.copy(activeSofaName = fileName) }
                                    Toast.makeText(context, "Activated $fileName", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, "Failed to load $fileName", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                    )
                    else -> SafetyTabContent(
                        config = config,
                        telemetry = telemetry,
                        currentTrackKey = currentTrackKey,
                        currentTrackTitle = currentTrackTitle,
                        hasOverride = currentTrackKey != null && bundle.trackOverrides.containsKey(currentTrackKey),
                        onUpdate = ::updateCfg,
                        onSaveOverride = {
                            val key = currentTrackKey ?: return@SafetyTabContent
                            scope.launch {
                                store.saveTrackOverride(
                                    TrackSpatialOverride(
                                        trackKey = key,
                                        presetId = config.presetId,
                                        intensityClamp = config.intensityClamp,
                                        roomPreset = config.roomPreset,
                                        dopplerEnabled = config.dopplerEnabled,
                                        anchoredCoreEnabled = config.anchoredCoreEnabled,
                                    ),
                                )
                                Toast.makeText(context, "Saved profile for this track", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onClearOverride = {
                            val key = currentTrackKey ?: return@SafetyTabContent
                            scope.launch {
                                store.clearTrackOverride(key)
                                Toast.makeText(context, "Cleared track profile", Toast.LENGTH_SHORT).show()
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun TelemetryReadout(label: String, value: String, highlightError: Boolean = false) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.SemiBold,
            color = if (highlightError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun PresetPillCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val bg by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        animationSpec = ExpressiveMotion.effectsDefault(),
        label = "preset_bg",
    )
    val fg by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        animationSpec = ExpressiveMotion.effectsDefault(),
        label = "preset_fg",
    )
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.02f else 1f,
        animationSpec = ExpressiveMotion.spatialFast(),
        label = "preset_scale",
    )
    Surface(
        shape = SkinCornerShape(18.dp),
        color = bg,
        onClick = onClick,
        modifier = Modifier
            .heightIn(min = 56.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = fg,
                maxLines = 1,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = fg.copy(alpha = 0.78f),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun PolarDomeHeroCanvas(
    config: SpatialStudioConfig,
    telemetry: SpatialTelemetrySnapshot,
    processingActive: Boolean,
    onManualPlace: (Float, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ringColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    val gridAccent = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
    val bgTop = MaterialTheme.colorScheme.surfaceContainer
    val bgBot = MaterialTheme.colorScheme.surface
    val headFill = MaterialTheme.colorScheme.surfaceContainerHighest
    val headMark = MaterialTheme.colorScheme.onSurface
    val puckColor = if (processingActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    val puckCore = if (processingActive) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    val trailColor = MaterialTheme.colorScheme.primary
    val textColor = MaterialTheme.colorScheme.onSurfaceVariant

    // Smooth preview phase when active and reduced motion is off.
    val animateOrbit = processingActive && !config.reducedMotionUi && config.trajectoryMode != TrajectoryModeId.MANUAL && config.trajectoryMode != TrajectoryModeId.OFF
    val inf = rememberInfiniteTransition(label = "dome_orbit")
    val previewPhase by inf.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = (1000f / config.speedHz.coerceIn(0.04f, 0.8f)).toInt().coerceIn(1800, 18000), easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "dome_phase",
    )

    val displayAz = remember { Animatable(0f) }
    val displayEl = remember { Animatable(0f) }
    val targetAz = when {
        !processingActive -> 0f
        config.trajectoryMode == TrajectoryModeId.MANUAL -> config.manualThetaDeg
        telemetry.thetaDeg != 0f || telemetry.phiDeg != 0f -> telemetry.thetaDeg
        animateOrbit -> when (config.trajectoryMode) {
            TrajectoryModeId.HORIZON, TrajectoryModeId.HELIX_12D, TrajectoryModeId.SPIRAL -> Math.toDegrees(previewPhase.toDouble()).toFloat() - 180f
            TrajectoryModeId.PENDULUM -> sin(previewPhase) * 75f
            TrajectoryModeId.FIGURE8 -> sin(previewPhase) * 110f
            else -> 0f
        }
        else -> config.manualThetaDeg
    }
    val targetEl = when {
        !processingActive -> 0f
        config.trajectoryMode == TrajectoryModeId.MANUAL -> config.manualPhiDeg
        telemetry.thetaDeg != 0f || telemetry.phiDeg != 0f -> telemetry.phiDeg
        animateOrbit -> when (config.trajectoryMode) {
            TrajectoryModeId.HELIX_12D -> (0.5f + 0.5f * sin(previewPhase * 0.7f)) * config.elevationRangeDeg
            TrajectoryModeId.SPIRAL -> (0.5f + 0.5f * cos(previewPhase)) * config.elevationRangeDeg
            TrajectoryModeId.PENDULUM -> abs(sin(previewPhase)) * config.elevationRangeDeg * 0.6f
            TrajectoryModeId.FIGURE8 -> sin(previewPhase * 2f) * config.elevationRangeDeg * 0.4f
            else -> 0f
        }
        else -> config.manualPhiDeg
    }

    LaunchedEffect(targetAz, targetEl, config.reducedMotionUi) {
        if (config.reducedMotionUi) {
            displayAz.snapTo(targetAz)
            displayEl.snapTo(targetEl)
        } else {
            launch { displayAz.animateTo(targetAz, animationSpec = tween(140, easing = FastOutSlowInEasing)) }
            launch { displayEl.animateTo(targetEl, animationSpec = tween(140, easing = FastOutSlowInEasing)) }
        }
    }

    fun pointerToDome(offset: Offset, size: Size) {
        val nx = ((offset.x / size.width.coerceAtLeast(1f)) - 0.5f) * 2f
        val ny = ((offset.y / size.height.coerceAtLeast(1f)) - 0.5f) * 2f
        val az = (nx * 165f).coerceIn(-180f, 180f)
        val el = ((-ny * 95f) + 22f).coerceIn(-30f, 90f)
        onManualPlace(az, el)
    }

    var boxSize by remember { mutableStateOf(Size.Zero) }
    Box(
        modifier = modifier
            .clip(SkinCornerShape(18.dp))
            .background(Brush.verticalGradient(listOf(bgTop, bgBot)))
            .pointerInput(Unit) {
                detectTapGestures { pos -> pointerToDome(pos, Size(size.width.toFloat(), size.height.toFloat())) }
            }
            .pointerInput(Unit) {
                detectDragGestures { change, _ ->
                    change.consume()
                    pointerToDome(change.position, boxSize)
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            boxSize = size
            val cx = size.width / 2f
            val cy = size.height * 0.62f
            val rx = size.width * 0.40f
            val ry = size.height * 0.24f
            val domeHeight = size.height * 0.48f

            // Horizon ellipse grid
            listOf(1f, 0.72f, 0.44f).forEach { scale ->
                drawOval(
                    color = ringColor,
                    topLeft = Offset(cx - rx * scale, cy - ry * scale),
                    size = Size(rx * 2f * scale, ry * 2f * scale),
                    style = Stroke(width = 1.4.dp.toPx()),
                )
            }
            // Overhead meridian dome arch
            drawArc(
                color = if (processingActive) gridAccent else ringColor,
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(cx - rx, cy - domeHeight),
                size = Size(rx * 2f, domeHeight * 2f),
                style = Stroke(width = 1.6.dp.toPx()),
            )
            // Center vertical zenith axis
            drawLine(
                color = ringColor,
                start = Offset(cx, cy - domeHeight),
                end = Offset(cx, cy + ry),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)),
            )

            // Projected source path helper
            fun project(azDeg: Float, elDeg: Float, rNorm: Float): Offset {
                val rad = Math.toRadians(azDeg.toDouble())
                val shrink = (1f - (elDeg.coerceIn(-30f, 90f) / 190f)).coerceIn(0.45f, 1.05f)
                val x = cx + (sin(rad) * rx * rNorm * shrink).toFloat()
                val y = cy + (cos(rad) * ry * rNorm * 0.75f).toFloat() - (elDeg / 90f) * domeHeight
                return Offset(x, y)
            }

            // Faint trajectory preview ribbon
            if (processingActive && config.trajectoryMode != TrajectoryModeId.MANUAL) {
                val path = Path()
                val steps = 40
                for (i in 0..steps) {
                    val u = i.toFloat() / steps
                    val a = u * (2.0 * PI).toFloat()
                    val (azP, elP) = when (config.trajectoryMode) {
                        TrajectoryModeId.HORIZON -> (a * 57.2958f - 180f) to 0f
                        TrajectoryModeId.PENDULUM -> (sin(a) * 75f) to (abs(sin(a)) * config.elevationRangeDeg * 0.6f)
                        TrajectoryModeId.FIGURE8 -> (sin(a) * 115f) to (sin(a * 2f) * config.elevationRangeDeg * 0.4f)
                        TrajectoryModeId.SPIRAL -> (a * 57.2958f - 180f) to (u * config.elevationRangeDeg)
                        TrajectoryModeId.HELIX_12D -> (a * 57.2958f - 180f) to ((0.5f + 0.5f * sin(a * 2f)) * config.elevationRangeDeg)
                        TrajectoryModeId.NEARFIELD -> (sin(a) * 35f) to 6f
                        else -> 0f to 0f
                    }
                    val pt = project(azP, elP, (config.virtualRadius / 1.8f).coerceIn(0.5f, 1f))
                    if (i == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
                }
                drawPath(
                    path = path,
                    color = trailColor.copy(alpha = 0.25f),
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
                )
            }

            // Listener head oriented by live IMU yaw
            rotate(degrees = -telemetry.headYawDeg, pivot = Offset(cx, cy)) {
                drawCircle(color = headFill, radius = 12.dp.toPx(), center = Offset(cx, cy))
                drawCircle(color = headMark.copy(alpha = 0.35f), radius = 12.dp.toPx(), center = Offset(cx, cy), style = Stroke(1.5.dp.toPx()))
                drawCircle(color = headMark, radius = 2.8.dp.toPx(), center = Offset(cx, cy - 8.dp.toPx()))
            }

            // Active source puck + elevation drop line
            val rNorm = (config.virtualRadius / 1.8f).coerceIn(0.45f, 1.0f)
            val puck = project(displayAz.value, displayEl.value, rNorm)
            val floorPt = project(displayAz.value, 0f, rNorm)
            drawLine(
                color = puckColor.copy(alpha = 0.4f),
                start = puck,
                end = floorPt,
                strokeWidth = 1.4.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f)),
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(puckColor.copy(alpha = if (processingActive) 0.55f else 0.18f), Color.Transparent),
                    center = puck,
                    radius = 28.dp.toPx(),
                ),
                radius = 28.dp.toPx(),
                center = puck,
            )
            drawCircle(color = puckColor, radius = 8.dp.toPx(), center = puck)
            drawCircle(color = puckCore, radius = 3.5.dp.toPx(), center = puck)
        }
        // Subtle orientation labels
        Text("OVERHEAD · 90°", style = MaterialTheme.typography.labelSmall, color = textColor, modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp))
        Text("L", style = MaterialTheme.typography.labelSmall, color = textColor, modifier = Modifier.align(Alignment.CenterStart).padding(start = 10.dp))
        Text("R", style = MaterialTheme.typography.labelSmall, color = textColor, modifier = Modifier.align(Alignment.CenterEnd).padding(end = 10.dp))
        Text("FRONT", style = MaterialTheme.typography.labelSmall, color = textColor.copy(alpha = 0.7f), modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp))
    }
}

@Composable
private fun MotionTabContent(config: SpatialStudioConfig, onUpdate: ((SpatialStudioConfig) -> SpatialStudioConfig) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(GroupGap)) {
        SegmentedCard(GroupPosition.TOP) {
            Text("Movement Pattern", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                TrajectoryDescriptions[config.trajectoryMode].orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TrajectoryModeId.entries.forEach { mode ->
                    ModeChip(
                        label = mode.label,
                        selected = config.trajectoryMode == mode,
                        onClick = { onUpdate { it.copy(enabled = mode != TrajectoryModeId.OFF, trajectoryMode = mode) } },
                    )
                }
            }
        }
        SegmentedCard(GroupPosition.MIDDLE) {
            val secPerOrbit = if (config.speedHz > 0.001f) "${"%.1f".format(Locale.US, 1f / config.speedHz)}s / loop" else "Paused"
            StudioSliderRow(
                title = "Orbit Speed",
                valueLabel = "${"%.2f".format(Locale.US, config.speedHz)} Hz · $secPerOrbit",
                description = "How fast sound travels around your head. Lower speeds (0.06–0.14 Hz) feel wide and relaxing.",
                value = config.speedHz,
                range = 0.01f..1.0f,
                onChange = { v -> onUpdate { it.copy(speedHz = v) } },
            )
        }
        SegmentedCard(GroupPosition.MIDDLE) {
            StudioSliderRow(
                title = "Elevation Arc (12D Height)",
                valueLabel = "${config.elevationRangeDeg.toInt()}°",
                description = "How high sound rises overhead. Keep at 0° for classic flat 8D circling, or raise to 60–90° for full 12D dome immersion.",
                value = config.elevationRangeDeg,
                range = 0f..90f,
                onChange = { v -> onUpdate { it.copy(elevationRangeDeg = v) } },
            )
        }
        SegmentedCard(GroupPosition.MIDDLE) {
            StudioSliderRow(
                title = "Virtual Radius (Distance)",
                valueLabel = "${"%.2f".format(Locale.US, config.virtualRadius)} m",
                description = "Places the virtual sound source closer for intimacy or farther out for an open stage.",
                value = config.virtualRadius,
                range = 0.2f..3.0f,
                onChange = { v -> onUpdate { it.copy(virtualRadius = v) } },
            )
        }
        SegmentedCard(GroupPosition.BOTTOM) {
            StudioToggleRow(
                title = "Center Anchor Core",
                subtitle = "Pins lead vocals and kick drums steady in front while instruments float around you — prevents ear fatigue.",
                checked = config.anchoredCoreEnabled,
                onCheckedChange = { on -> onUpdate { it.copy(anchoredCoreEnabled = on) } },
            )
            AnimatedVisibility(visible = config.anchoredCoreEnabled) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    StudioSliderRow(
                        title = "Center Anchor Mix",
                        valueLabel = "${(config.centerAnchorMix * 100).toInt()}%",
                        description = "Higher values keep more of the center image grounded straight ahead.",
                        value = config.centerAnchorMix,
                        range = 0f..1f,
                        onChange = { v -> onUpdate { it.copy(centerAnchorMix = v) } },
                    )
                    StudioSliderRow(
                        title = "Transient Pinning",
                        valueLabel = "${(config.transientPinStrength * 100).toInt()}%",
                        description = "Locks crisp drum hits momentarily to front-center for tighter rhythmic punch.",
                        value = config.transientPinStrength,
                        range = 0f..1f,
                        onChange = { v -> onUpdate { it.copy(transientPinStrength = v) } },
                    )
                }
            }
        }
    }
}

@Composable
private fun RoomTabContent(config: SpatialStudioConfig, onUpdate: ((SpatialStudioConfig) -> SpatialStudioConfig) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(GroupGap)) {
        SegmentedCard(GroupPosition.TOP) {
            Text("Impulse Response Preview", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            RoomImpulseCanvas(
                config = config,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(92.dp),
            )
            Text(
                "Tall spike = direct music. Vertical bars = first echoes off virtual walls. Smooth tail = late hall decay.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        SegmentedCard(GroupPosition.MIDDLE) {
            Text("Acoustic Room Size", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                RoomDescriptions[config.roomPreset].orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                RoomPresetId.entries.forEach { preset ->
                    ModeChip(
                        label = preset.label,
                        selected = config.roomPreset == preset,
                        onClick = { onUpdate { it.copy(roomPreset = preset) } },
                    )
                }
            }
        }
        SegmentedCard(GroupPosition.MIDDLE) {
            StudioSliderRow(
                title = "Early Reflections",
                valueLabel = "${(config.earlyMix * 100).toInt()}%",
                description = "First bounces off nearby walls — gives immediate sense of space without blurring details.",
                value = config.earlyMix,
                range = 0f..1f,
                onChange = { v -> onUpdate { it.copy(earlyMix = v) } },
            )
        }
        SegmentedCard(GroupPosition.MIDDLE) {
            StudioSliderRow(
                title = "Late FDN Decay",
                valueLabel = "${(config.lateDecay * 100).toInt()}%",
                description = "How long the ambient tail lingers after each note or snare hit.",
                value = config.lateDecay,
                range = 0f..0.92f,
                onChange = { v -> onUpdate { it.copy(lateDecay = v) } },
            )
        }
        SegmentedCard(GroupPosition.MIDDLE) {
            StudioSliderRow(
                title = "Air Absorption",
                valueLabel = "${(config.airAbsorptionAmount * 100).toInt()}%",
                description = "Gently softens high frequencies at distance, just like sound traveling through real air.",
                value = config.airAbsorptionAmount,
                range = 0f..1f,
                onChange = { v -> onUpdate { it.copy(airAbsorptionAmount = v) } },
            )
        }
        SegmentedCard(GroupPosition.BOTTOM) {
            StudioToggleRow(
                title = "Doppler Micro-Pitch",
                subtitle = "Adds subtle pitch shift as sound sweeps past you. Alters original pitch — keep Off for purest fidelity.",
                checked = config.dopplerEnabled,
                onCheckedChange = { on -> onUpdate { it.copy(dopplerEnabled = on) } },
            )
        }
    }
}

@Composable
private fun RoomImpulseCanvas(config: SpatialStudioConfig, modifier: Modifier = Modifier) {
    val bg = MaterialTheme.colorScheme.surfaceContainer
    val direct = MaterialTheme.colorScheme.onSurface
    val accent = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)
    Canvas(modifier = modifier.clip(SkinCornerShape(14.dp)).background(bg)) {
        val h = size.height
        val w = size.width
        val baseY = h * 0.84f
        drawLine(muted, Offset(12.dp.toPx(), baseY), Offset(w - 12.dp.toPx(), baseY), strokeWidth = 1.dp.toPx())
        // Direct signal spike
        drawRoundRect(
            color = direct,
            topLeft = Offset(w * 0.07f, h * 0.14f),
            size = Size(4.dp.toPx(), baseY - h * 0.14f),
            cornerRadius = CornerRadius(2.dp.toPx()),
        )
        // Early reflection taps scaled by preset width & earlyMix
        val spread = when (config.roomPreset) {
            RoomPresetId.NONE -> 0f
            RoomPresetId.NEARFIELD -> 0.16f
            RoomPresetId.STUDIO -> 0.26f
            RoomPresetId.CONCERT_HALL -> 0.36f
            RoomPresetId.OPEN_DOME -> 0.42f
        }
        if (spread > 0f) {
            val tapHeights = listOf(0.86f, 0.72f, 0.58f, 0.44f, 0.34f, 0.24f)
            tapHeights.forEachIndexed { idx, th ->
                val x = w * (0.12f + spread * (idx / tapHeights.lastIndex.toFloat()))
                val barH = (baseY - h * 0.18f) * th * config.earlyMix.coerceAtLeast(0.05f)
                drawRoundRect(
                    color = accent.copy(alpha = 0.9f - idx * 0.08f),
                    topLeft = Offset(x, baseY - barH),
                    size = Size(3.dp.toPx(), barH),
                    cornerRadius = CornerRadius(2.dp.toPx()),
                )
            }
            // Late decay tail envelope shaped by lateDecay & airAbsorptionAmount
            val startX = w * (0.14f + spread)
            val tailPath = Path().apply {
                moveTo(startX, baseY)
                val segs = 28
                for (i in 0..segs) {
                    val t = i.toFloat() / segs
                    val x = startX + (w - 16.dp.toPx() - startX) * t
                    val rate = (4.5f - config.lateDecay * 3.1f).coerceAtLeast(0.8f) + config.airAbsorptionAmount * 0.6f
                    val amp = exp(-t * rate) * (0.12f + config.lateDecay * 0.62f) * (baseY - h * 0.16f)
                    lineTo(x, baseY - amp)
                }
                lineTo(w - 16.dp.toPx(), baseY)
                close()
            }
            drawPath(tailPath, brush = Brush.horizontalGradient(listOf(accent.copy(alpha = 0.36f), accent.copy(alpha = 0.04f))))
            val strokePath = Path().apply {
                val segs = 28
                for (i in 0..segs) {
                    val t = i.toFloat() / segs
                    val x = startX + (w - 16.dp.toPx() - startX) * t
                    val rate = (4.5f - config.lateDecay * 3.1f).coerceAtLeast(0.8f) + config.airAbsorptionAmount * 0.6f
                    val amp = exp(-t * rate) * (0.12f + config.lateDecay * 0.62f) * (baseY - h * 0.16f)
                    if (i == 0) moveTo(x, baseY - amp) else lineTo(x, baseY - amp)
                }
            }
            drawPath(strokePath, color = accent, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
        }
    }
}

@Composable
private fun HeadTrackingTabContent(
    config: SpatialStudioConfig,
    telemetry: SpatialTelemetrySnapshot,
    trackerStatus: HeadTrackerStatus,
    recenterPulse: Float,
    onUpdate: ((SpatialStudioConfig) -> SpatialStudioConfig) -> Unit,
    onRecenter: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(GroupGap)) {
        SegmentedCard(GroupPosition.TOP) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text("Live Head Compass", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text("Sensor: ${trackerStatus.label}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                FilledTonalButton(onClick = onRecenter, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Rounded.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Recenter")
                }
            }
            HeadCompassCanvas(
                yawDeg = telemetry.headYawDeg,
                pitchDeg = telemetry.headPitchDeg,
                rollDeg = telemetry.headRollDeg,
                deadbandDeg = config.deadbandDeg,
                pulse = recenterPulse,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                TelemetryReadout("Yaw", "${"%+.1f".format(Locale.US, telemetry.headYawDeg)}°")
                TelemetryReadout("Pitch", "${"%+.1f".format(Locale.US, telemetry.headPitchDeg)}°")
                TelemetryReadout("Roll", "${"%+.1f".format(Locale.US, telemetry.headRollDeg)}°")
            }
        }
        SegmentedCard(GroupPosition.MIDDLE) {
            StudioToggleRow(
                title = "IMU Head-Tracking",
                subtitle = "Uses your phone's motion sensor to rotate the soundstage as you turn (ideal with phone mounted or on-desk).",
                checked = config.headTrackingEnabled,
                onCheckedChange = { on -> onUpdate { it.copy(headTrackingEnabled = on) } },
            )
        }
        SegmentedCard(GroupPosition.MIDDLE) {
            Text("Stage Lock Mode", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                if (config.lockMode == LockModeId.WORLD_LOCKED) {
                    "World-Locked anchors music to the room in front of you — turning left puts the stage to your right."
                } else {
                    "Head-Locked keeps the stage moving along with your head so left/right stay constant while walking."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ConnectedButtonGroup(
                items = LockModeId.entries.map { ConnectedButtonItem(it.label) },
                selectedIndex = LockModeId.entries.indexOf(config.lockMode),
                onSelect = { idx -> onUpdate { it.copy(lockMode = LockModeId.entries[idx]) } },
            )
        }
        SegmentedCard(GroupPosition.MIDDLE) {
            Text("Drift Compensation", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                DriftDescriptions[config.driftMode].orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ConnectedButtonGroup(
                items = DriftModeId.entries.map { ConnectedButtonItem(it.label) },
                selectedIndex = DriftModeId.entries.indexOf(config.driftMode),
                onSelect = { idx -> onUpdate { it.copy(driftMode = DriftModeId.entries[idx]) } },
            )
        }
        SegmentedCard(GroupPosition.BOTTOM) {
            StudioSliderRow(
                title = "Angular Deadband",
                valueLabel = "${"%.2f".format(Locale.US, config.deadbandDeg)}°",
                description = "Ignores tiny jitter below this angle so the stage feels rock-solid when your head is still.",
                value = config.deadbandDeg,
                range = 0f..2.5f,
                onChange = { v -> onUpdate { it.copy(deadbandDeg = v) } },
            )
            Spacer(Modifier.height(8.dp))
            StudioSliderRow(
                title = "Smoothing Damping",
                valueLabel = "${(config.smoothingDamping * 100).toInt()}%",
                description = "Balances instant head response against silky-smooth gliding motion.",
                value = config.smoothingDamping,
                range = 0.1f..0.98f,
                onChange = { v -> onUpdate { it.copy(smoothingDamping = v) } },
            )
        }
    }
}

@Composable
private fun HeadCompassCanvas(
    yawDeg: Float,
    pitchDeg: Float,
    rollDeg: Float,
    deadbandDeg: Float,
    pulse: Float,
    modifier: Modifier = Modifier,
) {
    val bg = MaterialTheme.colorScheme.surfaceContainer
    val ring = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)
    val accent = MaterialTheme.colorScheme.primary
    val accentSoft = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
    val fg = MaterialTheme.colorScheme.onSurface
    Canvas(modifier = modifier.clip(SkinCornerShape(14.dp)).background(bg)) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val r = (minOf(size.width, size.height) * 0.36f)
        // Recenter ripple
        if (pulse > 0f && pulse < 1f) {
            drawCircle(
                color = accent.copy(alpha = (1f - pulse) * 0.6f),
                radius = r * (0.4f + pulse * 0.9f),
                center = Offset(cx, cy),
                style = Stroke(width = 3.dp.toPx()),
            )
        }
        drawCircle(color = ring, radius = r, center = Offset(cx, cy), style = Stroke(2.dp.toPx()))
        // Deadband sector around front (top)
        val sweep = (deadbandDeg * 8f).coerceIn(4f, 40f)
        drawArc(
            color = accentSoft,
            startAngle = -90f - sweep / 2f,
            sweepAngle = sweep,
            useCenter = true,
            topLeft = Offset(cx - r, cy - r),
            size = Size(r * 2f, r * 2f),
        )
        // Yaw pointer
        rotate(degrees = yawDeg, pivot = Offset(cx, cy)) {
            val pointer = Path().apply {
                moveTo(cx, cy - r * 0.85f)
                lineTo(cx + 8.dp.toPx(), cy + 10.dp.toPx())
                lineTo(cx - 8.dp.toPx(), cy + 10.dp.toPx())
                close()
            }
            drawPath(pointer, color = accent)
        }
        drawCircle(color = fg, radius = 3.5.dp.toPx(), center = Offset(cx, cy))
        // Subtle pitch indicator tick on right edge
        val pY = cy - (pitchDeg.coerceIn(-45f, 45f) / 45f) * (r * 0.7f)
        drawCircle(color = accent.copy(alpha = 0.7f), radius = 4.dp.toPx(), center = Offset(size.width - 22.dp.toPx(), pY))
        // Subtle roll indicator tick on bottom edge
        val rX = cx + (rollDeg.coerceIn(-45f, 45f) / 45f) * (r * 0.9f)
        drawCircle(color = accent.copy(alpha = 0.7f), radius = 4.dp.toPx(), center = Offset(rX, size.height - 12.dp.toPx()))
    }
}

@Composable
private fun BusAndSofaTabContent(
    config: SpatialStudioConfig,
    telemetry: SpatialTelemetrySnapshot,
    installedSofas: List<java.io.File>,
    onUpdate: ((SpatialStudioConfig) -> SpatialStudioConfig) -> Unit,
    onImportSofa: () -> Unit,
    onSelectBuiltIn: () -> Unit,
    onSelectSofa: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(GroupGap)) {
        SegmentedCard(GroupPosition.TOP) {
            Text("Live Audio Pipeline", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                PipelineNodeChip("Bass-Mono", if (config.bassMonoHz == 0) "Off" else "${config.bassMonoHz}Hz", config.bassMonoHz > 0, Modifier.weight(1f))
                Text("→", color = MaterialTheme.colorScheme.onSurfaceVariant)
                PipelineNodeChip("Bus", config.busMode.label.substringBefore(' '), config.enabled, Modifier.weight(1f))
                Text("→", color = MaterialTheme.colorScheme.onSurfaceVariant)
                PipelineNodeChip("HRTF", if (telemetry.sofaGridCount > 0) "SOFA" else "Built-in", config.enabled, Modifier.weight(1f))
                Text("→", color = MaterialTheme.colorScheme.onSurfaceVariant)
                PipelineNodeChip("Limiter", "-1 dBTP", true, Modifier.weight(1f))
            }
            Spacer(Modifier.height(6.dp))
            CorrelationMeter(telemetry.correlation, telemetry.limiterGrDb)
        }
        SegmentedCard(GroupPosition.MIDDLE) {
            Text("Spatial Bus Engine", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                BusDescriptions[config.busMode].orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ConnectedButtonGroup(
                items = BusModeId.entries.map { ConnectedButtonItem(it.label.substringBefore(' ')) },
                selectedIndex = BusModeId.entries.indexOf(config.busMode),
                onSelect = { idx -> onUpdate { it.copy(busMode = BusModeId.entries[idx]) } },
            )
        }
        SegmentedCard(GroupPosition.MIDDLE) {
            StudioSliderRow(
                title = "Mid / Side Stereo Width",
                valueLabel = "${(config.msWidth * 100).toInt()}%",
                description = "Controls how wide instruments spread away from the center vocals without changing bass mono punch.",
                value = config.msWidth,
                range = 0f..1.8f,
                onChange = { v -> onUpdate { it.copy(msWidth = v) } },
            )
            Spacer(Modifier.height(8.dp))
            StudioSliderRow(
                title = "Haas Decorrelation",
                valueLabel = "${"%.1f".format(Locale.US, config.haasDecorrelationMs)} ms",
                description = "Adds a tiny micro-delay between left and right sides for speaker-like width. Keep below 3 ms for natural phase.",
                value = config.haasDecorrelationMs,
                range = 0f..8f,
                onChange = { v -> onUpdate { it.copy(haasDecorrelationMs = v) } },
            )
        }
        SegmentedCard(GroupPosition.BOTTOM) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("HRTF Ear Profile (.sofa)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        "${config.activeSofaName}${if (telemetry.pinnaFallbackActive) " · Pinna-notch fallback" else " · ${telemetry.sofaGridCount} points"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(onClick = onImportSofa, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Import")
                }
            }
            Text(
                "A SOFA file maps how your ears and head shape sound from every direction. Importing a personalized profile sharpens front-back and overhead realism.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ModeChip(
                    label = "Built-in Binaural",
                    selected = config.activeSofaName == "Built-in Binaural",
                    onClick = onSelectBuiltIn,
                )
                installedSofas.forEach { file ->
                    ModeChip(
                        label = file.name,
                        selected = config.activeSofaName == file.name,
                        onClick = { onSelectSofa(file.name) },
                    )
                }
            }
        }
    }
}

@Composable
private fun PipelineNodeChip(title: String, value: String, active: Boolean, modifier: Modifier = Modifier) {
    Surface(
        shape = SkinCornerShape(12.dp),
        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(title, style = MaterialTheme.typography.labelSmall, color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Text(value, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
private fun CorrelationMeter(correlation: Float, limiterGrDb: Float) {
    val norm = ((correlation.coerceIn(-1f, 1f) + 1f) * 0.5f)
    val track = MaterialTheme.colorScheme.surfaceContainer
    val barColor = if (correlation < 0f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Stereo Phase Correlation", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                "${"%+.2f".format(Locale.US, correlation)} · Limiter -${"%.1f".format(Locale.US, limiterGrDb)} dB",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = barColor,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Canvas(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(track)) {
            drawLine(color = barColor.copy(alpha = 0.25f), start = Offset(size.width / 2f, 0f), end = Offset(size.width / 2f, size.height), strokeWidth = 2.dp.toPx())
            val markerX = size.width * norm
            drawCircle(color = barColor, radius = 4.dp.toPx(), center = Offset(markerX, size.height / 2f))
        }
        Text(
            if (correlation < 0f) "Out-of-phase warning — reduce Haas or Width if vocals sound hollow." else "Healthy stereo coherence — safe for both headphones and mono speakers.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SafetyTabContent(
    config: SpatialStudioConfig,
    telemetry: SpatialTelemetrySnapshot,
    currentTrackKey: String?,
    currentTrackTitle: String?,
    hasOverride: Boolean,
    onUpdate: ((SpatialStudioConfig) -> SpatialStudioConfig) -> Unit,
    onSaveOverride: () -> Unit,
    onClearOverride: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(GroupGap)) {
        SegmentedCard(GroupPosition.TOP) {
            Text("Engine Health", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TelemetryReadout("Rate", "${telemetry.sampleRateHz / 1000} kHz")
                TelemetryReadout("CPU", "${"%.1f".format(Locale.US, telemetry.cpuLoadPercent)}%")
                TelemetryReadout("Xruns", "${telemetry.xrunCount}", highlightError = telemetry.xrunCount > 0L)
                TelemetryReadout("Limiter", "-${"%.1f".format(Locale.US, telemetry.limiterGrDb)} dB")
            }
        }
        SegmentedCard(GroupPosition.MIDDLE) {
            Text("Bass-Mono Anchor", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                "Keeps deep sub-bass centered below this crossover so kick drums stay punchy and stereo phase stays rock solid.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val freqs = listOf(0, 80, 120, 150)
            ConnectedButtonGroup(
                items = freqs.map { ConnectedButtonItem(if (it == 0) "Off" else "$it Hz") },
                selectedIndex = freqs.indexOf(config.bassMonoHz).coerceAtLeast(0),
                onSelect = { idx -> onUpdate { it.copy(bassMonoHz = freqs[idx]) } },
            )
        }
        SegmentedCard(GroupPosition.MIDDLE) {
            StudioToggleRow(
                title = "Auto Phase Guard",
                subtitle = "Automatically prevents hollow cancellation when folding wide stereo mixes into mono or small speakers.",
                checked = config.autoPhaseGuard,
                onCheckedChange = { on -> onUpdate { it.copy(autoPhaseGuard = on) } },
            )
        }
        SegmentedCard(GroupPosition.MIDDLE) {
            StudioSliderRow(
                title = "Intensity Clamp (Headroom Safety)",
                valueLabel = "${(config.intensityClamp * 100).toInt()}%",
                description = "Caps the maximum spatial wetness to keep loud tracks clean and fatigue-free.",
                value = config.intensityClamp,
                range = 0.25f..1.0f,
                onChange = { v -> onUpdate { it.copy(intensityClamp = v) } },
            )
        }
        SegmentedCard(GroupPosition.MIDDLE) {
            StudioToggleRow(
                title = "Reduced Motion UI",
                subtitle = "Stops continuous dome orbit animations to save battery or reduce visual motion.",
                checked = config.reducedMotionUi,
                onCheckedChange = { on -> onUpdate { it.copy(reducedMotionUi = on) } },
            )
        }
        SegmentedCard(GroupPosition.BOTTOM) {
            Text("Per-Track Spatial Profile", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                currentTrackTitle?.let { "Remember this preset & safety setup specifically for \"$it\"." }
                    ?: "Play a song to save a custom spatial profile for it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onSaveOverride,
                    enabled = currentTrackKey != null,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Save for Track")
                }
                if (hasOverride) {
                    OutlinedButton(
                        onClick = onClearOverride,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("Clear")
                    }
                }
            }
        }
    }
}

@Composable
private fun SegmentedCard(
    position: GroupPosition,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = groupShape(position),
        color = groupContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .animateContentSize(animationSpec = ExpressiveMotion.spatialDefault()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            content()
        }
    }
}

@Composable
private fun ModeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val bg by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
        animationSpec = ExpressiveMotion.effectsFast(),
        label = "chip_bg",
    )
    val fg by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        animationSpec = ExpressiveMotion.effectsFast(),
        label = "chip_fg",
    )
    Surface(
        shape = SkinCornerShape(14.dp),
        color = bg,
        onClick = onClick,
        modifier = Modifier.heightIn(min = 44.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun StudioSliderRow(
    title: String,
    valueLabel: String,
    description: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            Text(valueLabel, style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.primary)
        }
        Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LiquidSlider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun StudioToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null, onDragCommit = onCheckedChange)
    }
}
