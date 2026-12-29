/*
 * Based on NetherFlow by Volodya.rua - https://github.com/volodya-rua/NetherFlow
 * GNU GPL v3 only, with additional terms (credit, name and logo): see NOTICE.
 */
@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.lastwave.app.ui.edgelight

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.lastwave.app.playback.MusicPlayer
import com.lastwave.app.playback.edgelight.NetherFlowAudioEngine
import com.lastwave.app.ui.common.GroupGap
import com.lastwave.app.ui.common.GroupPosition
import com.lastwave.app.ui.common.groupShape
import com.lastwave.app.ui.settings.startActivitySafely
import com.lastwave.app.ui.theme.LocalIsDarkTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.roundToInt

@HiltViewModel
class EdgeLightingStudioViewModel @Inject constructor(
    val musicPlayer: MusicPlayer,
) : ViewModel()

/**
 * Show-ready studio for NetherFlow song-synced corner & edge ambient lighting.
 * Styled strictly with LastWave's Material 3 / ExpressiveGroup tokens (`DESIGN.md`).
 */
@Composable
fun EdgeLightingStudioScreen(
    modifier: Modifier = Modifier,
    viewModel: EdgeLightingStudioViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isDark = LocalIsDarkTheme.current
    val density = LocalDensity.current
    val settings = rememberEdgeLightingSettings()
    val playbackState by viewModel.musicPlayer.state.collectAsStateWithLifecycle()
    val artworkBusColor by EdgeLightingPaletteBus.primaryColor.collectAsStateWithLifecycle()
    val deviceCorners = rememberDeviceCornerRadii()

    val track = playbackState.current
    val isPlaying = playbackState.isPlaying
    var testPulse by remember { mutableStateOf(true) }

    val primaryColor = when (settings.colorMode) {
        EdgeColorMode.ARTWORK -> artworkBusColor ?: MaterialTheme.colorScheme.primary
        EdgeColorMode.THEME -> MaterialTheme.colorScheme.primary
        EdgeColorMode.CUSTOM -> settings.customPrimaryColor(MaterialTheme.colorScheme.primary)
    }
    val secondaryColor = when (settings.colorMode) {
        EdgeColorMode.CUSTOM -> settings.customSecondaryColor(MaterialTheme.colorScheme.tertiary)
        else -> Color(NetherFlowAudioEngine.harmonizeSecondaryArgb(primaryColor.toArgb(), isLightSurface = !isDark))
    }

    val detectedCornerDp = deviceCorners?.let {
        with(density) { it.averagePx.toDp() }.value.roundToInt()
    }

    // Custom HSL pickers (only mounted when CUSTOM color mode is active).
    var hueA by remember { mutableFloatStateOf(262f) }
    var satA by remember { mutableFloatStateOf(0.85f) }
    var lightA by remember { mutableFloatStateOf(0.62f) }
    var hueB by remember { mutableFloatStateOf(188f) }
    var satB by remember { mutableFloatStateOf(0.92f) }
    var lightB by remember { mutableFloatStateOf(0.54f) }

    fun toHex(c: Color): String = "#%02X%02X%02X".format(
        (c.red * 255).roundToInt().coerceIn(0, 255),
        (c.green * 255).roundToInt().coerceIn(0, 255),
        (c.blue * 255).roundToInt().coerceIn(0, 255),
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // 1. Live Interactive Phone-Corner Preview Stage
        val previewShape = RoundedCornerShape(32.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(256.dp)
                .clip(previewShape)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            MaterialTheme.colorScheme.surfaceContainerLowest,
                            MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    ),
                ),
        ) {
            if (!track?.artworkUrl.isNullOrBlank()) {
                AsyncImage(
                    model = track?.artworkUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alpha = 0.24f,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            // Live NetherFlow overlay rendered right inside the preview frame!
            NetherFlowEdgeOverlay(
                settings = settings.copy(enabled = true),
                isPlaying = isPlaying,
                primaryColor = primaryColor,
                sourceId = "edge_studio_preview",
                simulatePulse = testPulse && !isPlaying,
                overrideCornerRadius = 32.dp,
                useDeviceCutout = false,
                modifier = Modifier.fillMaxSize(),
            )

            // Status pill
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                modifier = Modifier.align(Alignment.TopStart).padding(16.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (settings.enabled) primaryColor else MaterialTheme.colorScheme.outline),
                    )
                    Text(
                        text = buildString {
                            append(settings.look.label)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && settings.look == EdgeLightLook.RIM) {
                                append(" • AGSL")
                            }
                            append(if (settings.enabled) " • Live" else " • Preview")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            // Audition beat pulse / play toggle pill
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                onClick = {
                    if (isPlaying || track != null) viewModel.musicPlayer.togglePlayPause() else testPulse = !testPulse
                },
                modifier = Modifier.align(Alignment.TopEnd).padding(16.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = when {
                            isPlaying -> Icons.Rounded.Pause
                            track != null -> Icons.Rounded.PlayArrow
                            else -> Icons.Rounded.GraphicEq
                        },
                        contentDescription = if (isPlaying) "Pause preview" else "Test pulse",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = when {
                            isPlaying -> "Playing"
                            track != null -> "Play"
                            testPulse -> "Pulsing"
                            else -> "Demo"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }

            // Focal track summary
            Column(
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = track?.title?.ifBlank { "Edge Lighting" } ?: "Corner Edge Lighting",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = if (!track?.artist.isNullOrBlank()) {
                        track?.artist.orEmpty()
                    } else {
                        "${settings.look.tagline} • ${if (isPlaying) "Synced to PCM" else "Demo beat active"}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(primaryColor))
                    Box(Modifier.size(10.dp).clip(CircleShape).background(secondaryColor))
                    Text(
                        text = settings.colorMode.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // 2. Master Toggle & Scope
        EdgeSection("Activation") {
            EdgeToggleRow(
                title = "Enable Edge Lighting",
                subtitle = "Song-synced light around rounded corners & edges",
                checked = settings.enabled,
                onCheckedChange = { on -> scope.launch { EdgeLightingPrefs.update(context) { it.copy(enabled = on) } } },
            )
            EdgeDivider()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                EdgeLightScope.entries.forEach { sc ->
                    FilterChip(
                        selected = settings.scope == sc,
                        onClick = { scope.launch { EdgeLightingPrefs.update(context) { it.copy(scope = sc) } } },
                        label = { Text(sc.label) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // 3. One-Tap Show-Ready Presets
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Quick Presets",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 4.dp),
            )
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 2.dp),
            ) {
                items(SHOW_READY_EDGE_PRESETS, key = { it.id }) { preset ->
                    val selected = settings.enabled &&
                        settings.look == preset.look &&
                        settings.size == preset.size &&
                        settings.colorMode == preset.colorMode
                    FilterChip(
                        selected = selected,
                        onClick = { scope.launch { EdgeLightingPrefs.applyPreset(context, preset) } },
                        label = { Text(preset.label) },
                    )
                }
            }
        }

        // 4. All 8 NetherFlow Looks Grid (4 rows x 2 columns)
        EdgeSection("Lighting Style") {
            EdgeLightLook.entries.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    pair.forEach { look ->
                        val selected = settings.look == look
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerHigh,
                            onClick = {
                                scope.launch { EdgeLightingPrefs.update(context) { it.copy(look = look) } }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .then(
                                    if (selected) Modifier.border(
                                        width = 1.5.dp,
                                        color = MaterialTheme.colorScheme.primary,
                                        shape = RoundedCornerShape(16.dp),
                                    ) else Modifier,
                                ),
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                EdgeLookGlyph(
                                    look = look,
                                    primary = primaryColor,
                                    secondary = secondaryColor,
                                    modifier = Modifier.size(34.dp),
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = look.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                        else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                    )
                                    Text(
                                        text = look.tagline,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 5. Sizing, Intensity & Color Palette
        EdgeSection("Shape & Color") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EdgeLightSize.entries.forEach { sz ->
                    FilterChip(
                        selected = settings.size == sz,
                        onClick = { scope.launch { EdgeLightingPrefs.update(context) { it.copy(size = sz) } } },
                        label = { Text(sz.label) },
                    )
                }
            }
            EdgeSliderRow(
                label = "Intensity",
                valueText = "${(settings.intensity * 100).roundToInt()}%",
                value = settings.intensity,
                range = 0.25f..1.0f,
            ) { v ->
                scope.launch { EdgeLightingPrefs.update(context) { it.copy(intensity = v) } }
            }
            EdgeDivider()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EdgeColorMode.entries.forEach { cm ->
                    FilterChip(
                        selected = settings.colorMode == cm,
                        onClick = { scope.launch { EdgeLightingPrefs.update(context) { it.copy(colorMode = cm) } } },
                        label = { Text(cm.label) },
                    )
                }
            }
            AnimatedVisibility(visible = settings.colorMode == EdgeColorMode.CUSTOM) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EdgeSliderRow("Primary hue", "${hueA.roundToInt()}°", hueA, 0f..360f) { h ->
                        hueA = h
                        val hex = toHex(Color.hsl(h, satA, lightA))
                        scope.launch { EdgeLightingPrefs.update(context) { it.copy(customPrimaryHex = hex) } }
                    }
                    EdgeSliderRow("Primary brightness", "${(lightA * 100).roundToInt()}%", lightA, 0.2f..0.85f) { l ->
                        lightA = l
                        val hex = toHex(Color.hsl(hueA, satA, l))
                        scope.launch { EdgeLightingPrefs.update(context) { it.copy(customPrimaryHex = hex) } }
                    }
                    EdgeSliderRow("Secondary hue", "${hueB.roundToInt()}°", hueB, 0f..360f) { h ->
                        hueB = h
                        val hex = toHex(Color.hsl(h, satB, lightB))
                        scope.launch { EdgeLightingPrefs.update(context) { it.copy(customSecondaryHex = hex) } }
                    }
                    EdgeSliderRow("Secondary brightness", "${(lightB * 100).roundToInt()}%", lightB, 0.2f..0.85f) { l ->
                        lightB = l
                        val hex = toHex(Color.hsl(hueB, satB, l))
                        scope.launch { EdgeLightingPrefs.update(context) { it.copy(customSecondaryHex = hex) } }
                    }
                }
            }
        }

        // 6. Contextual controls for Rim or Trace
        AnimatedVisibility(visible = settings.look == EdgeLightLook.RIM) {
            EdgeSection("Rim Tuning") {
                Text("Motion", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RimMotion.entries.forEach { m ->
                        FilterChip(
                            selected = settings.rimMotion == m,
                            onClick = { scope.launch { EdgeLightingPrefs.update(context) { it.copy(rimMotion = m) } } },
                            label = { Text(m.label) },
                        )
                    }
                }
                Text("Glow", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RimGlow.entries.forEach { g ->
                        FilterChip(
                            selected = settings.rimGlow == g,
                            onClick = { scope.launch { EdgeLightingPrefs.update(context) { it.copy(rimGlow = g) } } },
                            label = { Text(g.label) },
                        )
                    }
                }
                Text("Color Mix", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RimMix.entries.forEach { mx ->
                        FilterChip(
                            selected = settings.rimMix == mx,
                            onClick = { scope.launch { EdgeLightingPrefs.update(context) { it.copy(rimMix = mx) } } },
                            label = { Text(mx.label) },
                        )
                    }
                }
            }
        }

        AnimatedVisibility(visible = settings.look == EdgeLightLook.TRACE) {
            EdgeSection("Trace Tuning") {
                EdgeToggleRow(
                    title = "Camera cutout glint",
                    subtitle = "Bloom subtly over your notch or punch-hole as the comet crosses the top edge",
                    checked = settings.cutoutGlint,
                    onCheckedChange = { on -> scope.launch { EdgeLightingPrefs.update(context) { it.copy(cutoutGlint = on) } } },
                )
            }
        }

        // 7. Polish & Ergonomics
        EdgeSection("Display & Sync") {
            EdgeToggleRow(
                title = "Match device corners",
                subtitle = detectedCornerDp?.let { "Hardware OLED radius detected (~$it dp)" }
                    ?: "Automatically hug rounded screen corners (API 31+)",
                checked = settings.matchDeviceCorners,
                onCheckedChange = { on -> scope.launch { EdgeLightingPrefs.update(context) { it.copy(matchDeviceCorners = on) } } },
            )
            EdgeDivider()
            EdgeToggleRow(
                title = "Beat pulse response",
                subtitle = "Swell and brighten on kick & transient hits (latency-aligned to AudioTrack)",
                checked = settings.reactiveBeatPulse,
                onCheckedChange = { on -> scope.launch { EdgeLightingPrefs.update(context) { it.copy(reactiveBeatPulse = on) } } },
            )
            EdgeDivider()
            EdgeToggleRow(
                title = "Softer during lyrics",
                subtitle = "Gently lowers wash opacity on the Lyrics tab for crisp legibility",
                checked = settings.softerInLyrics,
                onCheckedChange = { on -> scope.launch { EdgeLightingPrefs.update(context) { it.copy(softerInLyrics = on) } } },
            )
        }

        TextButton(
            onClick = { scope.launch { EdgeLightingPrefs.reset(context) } },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Reset edge lighting defaults")
        }

        // Required GPL-3.0 Section 7 attribution
        Text(
            text = "Based on NetherFlow by Volodya.rua (GPL-3.0) — github.com/volodya-rua/NetherFlow",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    startActivitySafely(
                        context,
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/volodya-rua/NetherFlow")),
                    )
                }
                .padding(vertical = 8.dp),
        )
    }
}

@Composable
private fun EdgeSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(GroupGap)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
        )
        Surface(
            shape = groupShape(GroupPosition.SINGLE),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
        }
    }
}

@Composable
private fun EdgeDivider() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
}

@Composable
private fun EdgeToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onCheckedChange(!checked) }.padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun EdgeSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Text(valueText, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
        }
        Slider(value = value, onValueChange = onValueChange, valueRange = range)
    }
}
