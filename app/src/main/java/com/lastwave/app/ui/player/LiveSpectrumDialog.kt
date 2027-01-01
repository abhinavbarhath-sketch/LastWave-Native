@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.lastwave.app.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lastwave.app.playback.edgelight.EdgeAudioSnapshot
import com.lastwave.app.playback.edgelight.NetherFlowAudioEngine
import com.lastwave.app.ui.common.ConnectedButtonGroup
import com.lastwave.app.ui.common.ConnectedButtonItem
import com.lastwave.app.ui.common.ExpressiveModalSheet
import com.lastwave.app.ui.common.GroupPosition
import com.lastwave.app.ui.common.groupShape
import com.lastwave.app.ui.common.ExpressiveMotion
import com.lastwave.app.ui.theme.LiquidSlider
import com.lastwave.app.ui.theme.ThemedSwitch
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Live picker sheet for the OG Now Playing spectrum.
 * Runs a single shared 118 BPM showcase frame loop so all four style cards
 * animate smoothly in real time using [drawLiveSpectrum] and the active theme palette.
 */
@Composable
internal fun LiveSpectrumDialog(
    settings: PlayerSpectrumSettings,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val primary = MaterialTheme.colorScheme.primary
    val isLight = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val secondary = remember(primary, isLight) {
        Color(NetherFlowAudioEngine.harmonizeSecondaryArgb(primary.toArgb(), isLightSurface = isLight))
    }

    val previewHearing = remember { NetherFlowAudioEngine.HearingState() }
    val previewSnapshot = remember { EdgeAudioSnapshot() }
    val previewBuffers = remember { SpectrumRenderBuffers() }
    var previewTick by remember { mutableLongStateOf(0L) }

    LaunchedEffect(settings.beatPulse, settings.peakHold) {
        var lastNanos = 0L
        while (true) {
            withFrameNanos { now ->
                val dt = if (lastNanos == 0L) 1f / 60f else ((now - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.08f)
                lastNanos = now
                NetherFlowAudioEngine.step(
                    state = previewHearing,
                    out = previewSnapshot,
                    dtSec = dt,
                    isPlaying = false,
                    reactiveBeatPulse = settings.beatPulse,
                    simulatePulse = true,
                )
                previewBuffers.update(previewSnapshot, dt, settings.peakHold)
                previewTick++
            }
        }
    }

    ExpressiveModalSheet(
        title = "Live Spectrum",
        subtitle = "Zero-permission 1024-pt FFT visualizer for the standard player",
        icon = Icons.Rounded.GraphicEq,
        onDismiss = onDismiss,
        scrollable = true,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Master toggle
            Surface(
                shape = groupShape(GroupPosition.SINGLE),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Show in Now Playing",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        )
                        Text(
                            "Off by default. Pauses automatically when the screen sleeps or CarpeLines spectrum is active.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    ThemedSwitch(
                        checked = settings.enabled,
                        onCheckedChange = { on ->
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { PlayerSpectrumPrefs.setEnabled(context, on) }
                        },
                    )
                }
            }

            // Live 2x2 style cards
            Text(
                "Style",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val styles = PlayerSpectrumStyle.entries
                for (row in styles.chunked(2)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        for (style in row) {
                            SpectrumStylePreviewCard(
                                style = style,
                                selected = settings.style == style,
                                buffers = previewBuffers,
                                kick = if (settings.beatPulse) previewSnapshot.kick else 0f,
                                intensity = settings.intensity,
                                peakHold = settings.peakHold,
                                glowEnabled = settings.glowEnabled,
                                primary = primary,
                                secondary = secondary,
                                isLight = isLight,
                                tick = previewTick,
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    scope.launch {
                                        PlayerSpectrumPrefs.setStyle(context, style)
                                        if (!settings.enabled) PlayerSpectrumPrefs.setEnabled(context, true)
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            // Placement
            Text(
                "Placement",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            val placements = PlayerSpectrumPlacement.entries
            ConnectedButtonGroup(
                items = placements.map { ConnectedButtonItem(label = it.label) },
                selectedIndex = placements.indexOf(settings.placement).coerceAtLeast(0),
                onSelect = { idx ->
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    scope.launch { PlayerSpectrumPrefs.setPlacement(context, placements[idx]) }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                settings.placement.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            // Intensity + toggles
            Surface(
                shape = groupShape(GroupPosition.TOP),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            "Intensity",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        )
                        Text(
                            "${(settings.intensity * 100f).roundToInt()}%",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    LiquidSlider(
                        value = settings.intensity,
                        valueRange = PlayerSpectrumPrefs.MIN_INTENSITY..PlayerSpectrumPrefs.MAX_INTENSITY,
                        onValueChange = { v -> scope.launch { PlayerSpectrumPrefs.setIntensity(context, v) } },
                    )
                }
            }

            SpectrumOptionToggleRow(
                title = "Peak hold caps",
                subtitle = "Gravity-falling crest markers on Mirror Capsules and Studio Bars",
                checked = settings.peakHold,
                position = GroupPosition.MIDDLE,
                onCheckedChange = { on -> scope.launch { PlayerSpectrumPrefs.setPeakHold(context, on) } },
            )
            SpectrumOptionToggleRow(
                title = "Beat pulse",
                subtitle = "Subtle kick-synced bloom and scale lift on drum hits",
                checked = settings.beatPulse,
                position = GroupPosition.MIDDLE,
                onCheckedChange = { on -> scope.launch { PlayerSpectrumPrefs.setBeatPulse(context, on) } },
            )
            SpectrumOptionToggleRow(
                title = "Soft glow",
                subtitle = "Translucent artwork-tinted halo behind active frequencies",
                checked = settings.glowEnabled,
                position = GroupPosition.BOTTOM,
                onCheckedChange = { on -> scope.launch { PlayerSpectrumPrefs.setGlowEnabled(context, on) } },
            )

            AnimatedVisibility(visible = settings.style == PlayerSpectrumStyle.HALO_RING && settings.placement != PlayerSpectrumPlacement.AROUND_ARTWORK) {
                Text(
                    "Tip: Switch Placement to \"Around Art\" to wrap Halo Crown tightly around your album cover.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun SpectrumStylePreviewCard(
    style: PlayerSpectrumStyle,
    selected: Boolean,
    buffers: SpectrumRenderBuffers,
    kick: Float,
    intensity: Float,
    peakHold: Boolean,
    glowEnabled: Boolean,
    primary: Color,
    secondary: Color,
    isLight: Boolean,
    tick: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val corner by animateDpAsState(
        targetValue = if (selected) 22.dp else 16.dp,
        animationSpec = ExpressiveMotion.spatialFast(),
        label = "spectrumCardCorner",
    )
    val shape = RoundedCornerShape(corner)
    val borderColor = if (selected) primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }

    Column(
        modifier = modifier
            .clip(shape)
            .background(containerColor)
            .border(width = if (selected) 2.dp else 1.dp, color = borderColor, shape = shape)
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(74.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLowest),
        ) {
            Canvas(Modifier.fillMaxSize()) {
                if (tick < 0L) return@Canvas
                drawLiveSpectrum(
                    style = style,
                    placement = PlayerSpectrumPlacement.BOTTOM,
                    buffers = buffers,
                    kick = kick,
                    intensity = intensity,
                    peakHold = peakHold,
                    glowEnabled = glowEnabled,
                    primaryColor = primary,
                    secondaryColor = secondary,
                    isLightSurface = isLight,
                    isPreview = true,
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                style.label,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
            Text(
                style.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
            )
        }
    }
}

@Composable
private fun SpectrumOptionToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    position: GroupPosition,
    onCheckedChange: (Boolean) -> Unit,
) {
    Surface(
        shape = groupShape(position),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            ThemedSwitch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}
