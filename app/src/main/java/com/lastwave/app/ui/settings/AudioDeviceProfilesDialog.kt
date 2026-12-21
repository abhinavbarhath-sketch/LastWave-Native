package com.lastwave.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lastwave.app.playback.AudioDeviceProfile

@Composable
internal fun AudioDeviceProfilesDialog(
    profiles: Map<String, AudioDeviceProfile>,
    activeDeviceKey: String?,
    onApply: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onDuplicate: (String, String) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var renameTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var renameInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Per-Device Audio Profiles", fontWeight = FontWeight.Bold) },
        text = {
            if (profiles.isEmpty()) {
                Text(
                    text = "Connect headphones, Bluetooth headsets, or a USB DAC to automatically build and save dedicated DSP & EQ profiles.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(profiles.entries.toList(), key = { it.key }) { (key, profile) ->
                        val isActive = key == activeDeviceKey
                        val summary = buildString {
                            append(if (profile.eqEnabled) "EQ: ${profile.eqPresetName}" else "EQ Off")
                            if (profile.clarityEnabled) append(" • Clarity")
                            if (profile.crossfeedEnabled) append(" • Crossfeed")
                            if (profile.nightModeEnabled) append(" • Night")
                            if (profile.equalLoudnessEnabled) append(" • ISO-226")
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isActive) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            },
                            modifier = Modifier.fillMaxWidth().clickable { onApply(key) },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = profile.label.ifBlank { key } + if (isActive) " (Active)" else "",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = summary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        renameTarget = key to profile.label
                                        renameInput = profile.label
                                    },
                                ) {
                                    Icon(Icons.Rounded.Edit, contentDescription = "Rename profile")
                                }
                                IconButton(
                                    onClick = { onDuplicate(key, "${profile.label} Copy") },
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = "Duplicate profile")
                                }
                                IconButton(onClick = { onDelete(key) }) {
                                    Icon(
                                        Icons.Rounded.Delete,
                                        contentDescription = "Delete profile",
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    )

    renameTarget?.let { (key, _) ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename Profile") },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    singleLine = true,
                    label = { Text("Device Label") },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRename(key, renameInput)
                        renameTarget = null
                    },
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
internal fun ResamplerConfigDialog(
    currentQuality: Int,
    currentPhase: Int,
    onApply: (quality: Int, phase: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var quality by remember(currentQuality) { mutableIntStateOf(currentQuality.coerceIn(0, 1)) }
    var phase by remember(currentPhase) { mutableIntStateOf(currentPhase.coerceIn(0, 2)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("libsoxr Resampler Tuning", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Precision Tier", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                listOf(
                    0 to "HQ (Fast, transparent 20-bit+ precision)",
                    1 to "VHQ (Studio mastering 28-bit precision)",
                ).forEach { (idx, label) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { quality = idx },
                    ) {
                        RadioButton(selected = quality == idx, onClick = { quality = idx })
                        Text(label, style = MaterialTheme.typography.bodySmall)
                    }
                }
                Spacer(Modifier.heightIn(min = 4.dp))
                Text("Filter Phase Response", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                listOf(
                    0 to "Linear Phase (Flat phase response)",
                    1 to "Intermediate Phase (Balanced transient & phase)",
                    2 to "Minimum Phase (Zero pre-ringing on transients)",
                ).forEach { (idx, label) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { phase = idx },
                    ) {
                        RadioButton(selected = phase == idx, onClick = { phase = idx })
                        Text(label, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onApply(quality, phase)
                    onDismiss()
                },
            ) { Text("Apply") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
internal fun DitherModeDialog(
    currentMode: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("16-Bit Direct PCM Dither", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    Triple(0, "Off (Truncation)", "No dither added on 16-bit Parametric EQ routes."),
                    Triple(1, "TPDF (Default)", "Triangular dither eliminates harmonic quantization distortion."),
                    Triple(2, "Noise-Shaped", "Shifts quantization energy cleanly toward less audible high frequencies."),
                ).forEach { (idx, title, sub) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable {
                            onSelect(idx)
                            onDismiss()
                        }.padding(vertical = 4.dp),
                    ) {
                        RadioButton(
                            selected = currentMode == idx,
                            onClick = {
                                onSelect(idx)
                                onDismiss()
                            },
                        )
                        Column {
                            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}
