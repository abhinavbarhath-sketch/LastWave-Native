/*
 * Ported from NetherFlow by Volodya.rua - https://github.com/volodya-rua/NetherFlow
 * Source: pc/src/edges.rs (edges_rows)
 * GNU GPL v3 only, with additional terms (credit, name and logo): see NOTICE.
 */
@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.lastwave.app.ui.edgelight

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.playback.MusicPlayer
import com.lastwave.app.playback.edgelight.NetherFlowAudioEngine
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
 * Exact NetherFlow `edges_rows()` settings screen integrated into LastWave:
 *   - Beat on the screen edges (Off / On)
 *   - Edge look (Wave, Bars, Neon, Glow, Aurora, Spikes, Rim, Trace)
 *   - Edge size (Small, Medium, Large, Huge)
 *   - When Rim: Rim motion (Music / Still), Rim glow (Soft / Medium / Bright), Rim colours (Mood / Custom)
 *   - When Rim + Custom: Your rim colours (Primary / Secondary dots), Rim mix (50/50, 70/30, 85/15)
 */
@Composable
fun EdgeLightingStudioScreen(
    modifier: Modifier = Modifier,
    viewModel: EdgeLightingStudioViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isDark = LocalIsDarkTheme.current
    val settings = rememberEdgeLightingSettings()
    val playbackState by viewModel.musicPlayer.state.collectAsStateWithLifecycle()
    val artworkBusColor by EdgeLightingPaletteBus.primaryColor.collectAsStateWithLifecycle()

    val isPlaying = playbackState.isPlaying
    val moodPrimary = artworkBusColor ?: MaterialTheme.colorScheme.primary
    val moodSecondary = Color(NetherFlowAudioEngine.harmonizeSecondaryArgb(moodPrimary.toArgb(), isLightSurface = !isDark))

    val rimPrimary = if (settings.colorMode == EdgeColorMode.CUSTOM) settings.customPrimaryColor(moodPrimary) else moodPrimary
    val rimSecondary = if (settings.colorMode == EdgeColorMode.CUSTOM) settings.customSecondaryColor(moodSecondary) else moodSecondary

    var pickingPrimary by remember { mutableStateOf<Boolean?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Live preview frame running the exact NetherFlowLooks mesh.
        val previewShape = RoundedCornerShape(24.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(190.dp)
                .clip(previewShape)
                .background(if (isDark) Color(0xFF0A0A0E) else MaterialTheme.colorScheme.surfaceContainerLowest)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f), previewShape),
        ) {
            NetherFlowEdgeOverlay(
                settings = settings.copy(enabled = true),
                isPlaying = isPlaying,
                primaryColor = moodPrimary,
                sourceId = "netherflow_preview",
                simulatePulse = !isPlaying,
                overrideCornerRadius = 24.dp,
                useDeviceCutout = false,
                modifier = Modifier.fillMaxSize(),
            )
            Column(
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = settings.look.label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = if (isPlaying) {
                        playbackState.current?.title ?: "Synced to audio"
                    } else {
                        "Preview • ${settings.size.label}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Exact NetherFlow settings rows card.
        Surface(
            shape = groupShape(GroupPosition.SINGLE),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                NfSegRow(
                    label = "Beat on the screen edges",
                    note = "The music, heard as the beat ring hears it, running along all four sides.",
                    options = listOf("Off", "On"),
                    selected = if (settings.enabled) "On" else "Off",
                    onSelect = { v ->
                        scope.launch { EdgeLightingPrefs.update(context) { it.copy(enabled = v == "On") } }
                    },
                )

                AnimatedVisibility(visible = settings.enabled) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                        NfSegRow(
                            label = "Edge look",
                            note = "How the edges move with the beat.",
                            options = EdgeLightLook.entries.map { it.label },
                            selected = settings.look.label,
                            onSelect = { v ->
                                val next = EdgeLightLook.fromStorage(v)
                                scope.launch { EdgeLightingPrefs.update(context) { it.copy(look = next) } }
                            },
                        )

                        NfSegRow(
                            label = "Edge size",
                            note = "How far in from the sides it reaches.",
                            options = EdgeLightSize.entries.map { it.label },
                            selected = settings.size.label,
                            onSelect = { v ->
                                val next = EdgeLightSize.fromStorage(v)
                                scope.launch { EdgeLightingPrefs.update(context) { it.copy(size = next) } }
                            },
                        )

                        AnimatedVisibility(visible = settings.look == EdgeLightLook.RIM) {
                            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                                NfSegRow(
                                    label = "Rim motion",
                                    note = "Music: swells with the beat. Still: a steady glow.",
                                    options = listOf("Music", "Still"),
                                    selected = settings.rimMotion.label,
                                    onSelect = { v ->
                                        val next = RimMotion.fromStorage(v)
                                        scope.launch { EdgeLightingPrefs.update(context) { it.copy(rimMotion = next) } }
                                    },
                                )

                                NfSegRow(
                                    label = "Rim glow",
                                    note = "Soft: a faint line of light. Bright: a wash of colour.",
                                    options = listOf("Soft", "Medium", "Bright"),
                                    selected = settings.rimGlow.label,
                                    onSelect = { v ->
                                        val next = RimGlow.fromStorage(v)
                                        scope.launch { EdgeLightingPrefs.update(context) { it.copy(rimGlow = next) } }
                                    },
                                )

                                val isCustom = settings.colorMode == EdgeColorMode.CUSTOM
                                NfSegRow(
                                    label = "Rim colours",
                                    note = "Mood: the mood's two colours. Custom: two of your own.",
                                    options = listOf("Mood", "Custom"),
                                    selected = if (isCustom) "Custom" else "Mood",
                                    onSelect = { v ->
                                        scope.launch {
                                            EdgeLightingPrefs.update(context) { cur ->
                                                if (v == "Custom" && cur.colorMode != EdgeColorMode.CUSTOM) {
                                                    cur.copy(
                                                        colorMode = EdgeColorMode.CUSTOM,
                                                        customPrimaryHex = colorToHex(moodPrimary),
                                                        customSecondaryHex = colorToHex(moodSecondary),
                                                    )
                                                } else {
                                                    cur.copy(colorMode = if (v == "Custom") EdgeColorMode.CUSTOM else EdgeColorMode.ARTWORK)
                                                }
                                            }
                                        }
                                    },
                                )

                                AnimatedVisibility(visible = isCustom) {
                                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                text = "Your rim colours",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium,
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                RimColourDotButton(
                                                    label = "Primary",
                                                    color = rimPrimary,
                                                    onClick = { pickingPrimary = true },
                                                    modifier = Modifier.weight(1f),
                                                )
                                                RimColourDotButton(
                                                    label = "Secondary",
                                                    color = rimSecondary,
                                                    onClick = { pickingPrimary = false },
                                                    modifier = Modifier.weight(1f),
                                                )
                                            }
                                        }

                                        NfSegRow(
                                            label = "Rim mix",
                                            note = "How much of each colour the rim shows.",
                                            options = listOf("50/50", "70/30", "85/15"),
                                            selected = settings.rimMix.label,
                                            onSelect = { v ->
                                                val next = RimMix.entries.firstOrNull { it.label == v } ?: RimMix.BALANCED
                                                scope.launch { EdgeLightingPrefs.update(context) { it.copy(rimMix = next) } }
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                        NfSegRow(
                            label = "Where it shows",
                            note = "Player only or across the whole app.",
                            options = EdgeLightScope.entries.map { it.label },
                            selected = settings.scope.label,
                            onSelect = { v ->
                                val next = EdgeLightScope.entries.firstOrNull { it.label == v } ?: EdgeLightScope.PLAYER_ONLY
                                scope.launch { EdgeLightingPrefs.update(context) { it.copy(scope = next) } }
                            },
                        )
                    }
                }
            }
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

    pickingPrimary?.let { isPrimary ->
        val startColor = if (isPrimary) rimPrimary else rimSecondary
        RimColorPickerDialog(
            title = if (isPrimary) "Primary rim colour" else "Secondary rim colour",
            initial = startColor,
            onDismiss = { pickingPrimary = null },
            onConfirm = { picked ->
                val hex = colorToHex(picked)
                scope.launch {
                    EdgeLightingPrefs.update(context) { cur ->
                        if (isPrimary) cur.copy(customPrimaryHex = hex) else cur.copy(customSecondaryHex = hex)
                    }
                }
                pickingPrimary = null
            },
        )
    }
}

@Composable
private fun NfSegRow(
    label: String,
    note: String,
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (note.isNotEmpty()) {
            Text(
                text = note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(top = 4.dp),
        ) {
            options.forEach { option ->
                FilterChip(
                    selected = option == selected,
                    onClick = { onSelect(option) },
                    label = { Text(option) },
                )
            }
        }
    }
}

@Composable
private fun RimColourDotButton(
    label: String,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        onClick = onClick,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(color)
                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f), CircleShape),
            )
            Spacer(Modifier.width(8.dp))
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun RimColorPickerDialog(
    title: String,
    initial: Color,
    onDismiss: () -> Unit,
    onConfirm: (Color) -> Unit,
) {
    val hsv = remember(initial) {
        FloatArray(3).also { android.graphics.Color.colorToHSV(initial.toArgb(), it) }
    }
    var hue by remember { mutableFloatStateOf(hsv[0]) }
    var sat by remember { mutableFloatStateOf(hsv[1].coerceIn(0f, 1f)) }
    var value by remember { mutableFloatStateOf(hsv[2].coerceIn(0.1f, 1f)) }
    val preview = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value)))

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(preview),
                )
                Text("Hue ${hue.roundToInt()}°", style = MaterialTheme.typography.labelSmall)
                Slider(value = hue, onValueChange = { hue = it }, valueRange = 0f..360f)
                Text("Saturation ${(sat * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall)
                Slider(value = sat, onValueChange = { sat = it }, valueRange = 0f..1f)
                Text("Brightness ${(value * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall)
                Slider(value = value, onValueChange = { value = it }, valueRange = 0.1f..1f)
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(preview) }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

private fun colorToHex(c: Color): String = "#%02X%02X%02X".format(
    (c.red * 255).roundToInt().coerceIn(0, 255),
    (c.green * 255).roundToInt().coerceIn(0, 255),
    (c.blue * 255).roundToInt().coerceIn(0, 255),
)
