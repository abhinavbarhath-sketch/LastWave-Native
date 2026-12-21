package com.lastwave.app.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lastwave.app.playback.MasteringChainConfig

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MasteringDspSheet(
    config: MasteringChainConfig,
    bitPerfectActive: Boolean,
    onConfigChange: (MasteringChainConfig) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "18-Stage C++20 Mastering",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "32-bit float DSP chain with -1.0 dBTP true-peak safety",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                AssistChip(
                    onClick = {},
                    label = {
                        Text(
                            when {
                                bitPerfectActive -> "Bypassed for Bit-Perfect"
                                config.enabled -> "Active"
                                else -> "Bypassed"
                            },
                        )
                    },
                )
            }

            if (bitPerfectActive) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Text(
                        text = "Bit-Perfect USB / Direct mode is active. All software DSP, ReplayGain, resampling, and 8D spatialization are automatically bypassed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Enable Mastering Chain", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Off by default for bit-transparent playback",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = config.enabled && !bitPerfectActive,
                    enabled = !bitPerfectActive,
                    onCheckedChange = { onConfigChange(config.copy(enabled = it)) },
                )
            }

            val controlsEnabled = config.enabled && !bitPerfectActive

            HorizontalDivider()
            MasteringToggleRow(
                title = "Pre-Stage Headroom (-3 dB)",
                subtitle = "Prevents inter-stage clipping when stacking EQ & exciters",
                checked = config.headroomPadEnabled,
                enabled = controlsEnabled,
                onCheckedChange = { onConfigChange(config.copy(headroomPadEnabled = it)) },
            )
            MasteringToggleRow(
                title = "3-Band Multiband Soft Comp",
                subtitle = "Gentle low, mid, and high dynamic leveling",
                checked = config.multibandEnabled,
                enabled = controlsEnabled,
                onCheckedChange = { onConfigChange(config.copy(multibandEnabled = it)) },
            )
            MasteringToggleRow(
                title = "M/S Stereo Widener (>250 Hz)",
                subtitle = "Widens highs while keeping sub-bass mono below 150 Hz",
                checked = config.stereoWidenerEnabled,
                enabled = controlsEnabled,
                onCheckedChange = { onConfigChange(config.copy(stereoWidenerEnabled = it)) },
            )
            MasteringToggleRow(
                title = "Tube Soft Saturation",
                subtitle = "Adds subtle warm analog harmonic density",
                checked = config.tubeSaturationEnabled,
                enabled = controlsEnabled,
                onCheckedChange = { onConfigChange(config.copy(tubeSaturationEnabled = it)) },
            )
            MasteringToggleRow(
                title = "Room Reverb",
                subtitle = "Subtle early reflections for out-of-head realism",
                checked = config.roomReverbEnabled,
                enabled = controlsEnabled,
                onCheckedChange = { onConfigChange(config.copy(roomReverbEnabled = it)) },
            )
            MasteringToggleRow(
                title = "Oversampled True-Peak Limiter (-1.0 dBTP)",
                subtitle = "Guards against inter-sample DAC clipping",
                checked = config.truePeakLimiterEnabled,
                enabled = controlsEnabled,
                onCheckedChange = { onConfigChange(config.copy(truePeakLimiterEnabled = it)) },
            )

            Column {
                Text(
                    "Sub-Bass Harmonic Exciter (${(config.subBassExciterAmount * 100).toInt()}%)",
                    style = MaterialTheme.typography.labelMedium,
                )
                Slider(
                    value = config.subBassExciterAmount,
                    enabled = controlsEnabled,
                    onValueChange = { onConfigChange(config.copy(subBassExciterAmount = it)) },
                    valueRange = 0f..0.6f,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                OutlinedButton(
                    enabled = !bitPerfectActive,
                    onClick = { onConfigChange(config.copy(enabled = !config.enabled)) },
                ) {
                    Text(if (config.enabled) "A/B Bypass" else "A/B Engage")
                }
                TextButton(
                    onClick = { onConfigChange(MasteringChainConfig()) },
                ) {
                    Text("Reset to Default")
                }
            }
        }
    }
}

@Composable
private fun MasteringToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, enabled = enabled, onCheckedChange = onCheckedChange)
    }
}
