@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.lastwave.app.ui.effects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lastwave.app.effects.dsp.CrossfeedPreset
import com.lastwave.app.effects.dsp.EffectsSettingsState

@Composable
fun SpatialDetailScreen(
    state: EffectsSettingsState,
    isLockedByBitPerfect: Boolean,
    onNavigateUp: () -> Unit,
    onOpenAudioSettings: () -> Unit,
    onCrossfeedChange: (Boolean, CrossfeedPreset) -> Unit,
    onOpenSpatialDome: (() -> Unit)? = null,
) {
    EffectsBitPerfectLockScaffold(
        title = "Headphones & Crossfeed",
        subtitle = "Crossfeed + 9D / 12D Spatial Studio",
        isLockedByBitPerfect = isLockedByBitPerfect,
        onNavigateUp = onNavigateUp,
        onOpenAudioSettings = onOpenAudioSettings
    ) { innerPadding, interactionEnabled ->
        val active = interactionEnabled && state.masterEnabled
        val cardCount = if (onOpenSpatialDome != null) 2 else 1

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp, bottom = innerPadding.calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(EffectsSegmentedGap)
        ) {
            // Headphone Optimization (Crossfeed)
            Surface(shape = effectsSegmentedShape(0, cardCount), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                Column {
                    EffectSectionHeader(
                        title = "Headphone Optimization",
                        subtitle = "Meier/Bauer binaural crossfeed reduces ear fatigue",
                        badge = if (state.isCrossfeedEnabled) state.crossfeedPreset.label else "Off",
                        checked = state.isCrossfeedEnabled,
                        interactionEnabled = active,
                        onCheckedChange = { onCrossfeedChange(it, state.crossfeedPreset) }
                    )
                    EffectCardBody {
                        BinauralCrossfeedVisualizer(enabled = active && state.isCrossfeedEnabled, preset = state.crossfeedPreset)
                        val presets = CrossfeedPreset.entries
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)
                        ) {
                            presets.forEachIndexed { idx, preset ->
                                ToggleButton(
                                    checked = state.crossfeedPreset == preset,
                                    onCheckedChange = { if (it) onCrossfeedChange(true, preset) },
                                    enabled = active && state.isCrossfeedEnabled,
                                    shapes = when (idx) {
                                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                        presets.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                                    },
                                    colors = ToggleButtonDefaults.toggleButtonColors(
                                        checkedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                        checkedContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    ),
                                    modifier = Modifier.weight(1f).height(42.dp)
                                ) {
                                    Text(preset.label, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold))
                                }
                            }
                        }
                    }
                }
            }

            // Consolidated link to the unified 9D / 12D Spatial Studio (replaces duplicate 3D/8D/Reverb cards)
            if (onOpenSpatialDome != null) {
                Surface(
                    shape = effectsSegmentedShape(1, cardCount),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    onClick = onOpenSpatialDome,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "9D / 12D Spatial Studio",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                "Interactive polar dome, room acoustics, IMU head-tracking & custom SOFA HRTF (replaces the old duplicate 3D/8D/Reverb controls).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = "Open Spatial Studio",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
