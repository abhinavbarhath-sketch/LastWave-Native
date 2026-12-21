package com.lastwave.app.ui.spatial

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lastwave.app.playback.NativeAudioEngine
import com.lastwave.app.playback.SpatialAudioConfig
import com.lastwave.app.playback.SpatialSafetyPolicy
import com.lastwave.app.playback.SpatialTelemetrySnapshot
import com.lastwave.app.playback.SpatialTrajectoryPreset
import com.lastwave.app.sofa.SofaImportResult
import com.lastwave.app.sofa.SofaImporter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BinauralSpatialSheet(
    config: SpatialAudioConfig,
    telemetry: SpatialTelemetrySnapshot,
    bitPerfectActive: Boolean,
    systemSpatialActive: Boolean,
    nativeEngine: NativeAudioEngine,
    onConfigChange: (SpatialAudioConfig) -> Unit,
    onRecenterHeadTracking: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var radarPaused by remember { mutableStateOf(false) }
    var sofaStatus by remember { mutableStateOf<String?>(null) }

    val sofaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            when (val res = SofaImporter.importSofaUri(context, uri, nativeEngine)) {
                is SofaImportResult.Success -> {
                    sofaStatus = "Loaded ${res.fileName}"
                    onConfigChange(config.copy(customSofaName = res.fileName))
                }
                is SofaImportResult.Error -> {
                    sofaStatus = res.message
                }
            }
        }
    }

    val effectivelyActive = SpatialSafetyPolicy.shouldEngageSpatial(
        config = config,
        bitPerfectActive = bitPerfectActive,
        systemSpatialActive = systemSpatialActive,
    )

    val statusText = when {
        bitPerfectActive -> "Bypassed for Bit-Perfect"
        config.enabled && systemSpatialActive && config.bypassOnSystemSpatial -> "Bypassed (System Spatial Active)"
        effectivelyActive -> "Active"
        else -> "Off"
    }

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
                        text = "8D & Binaural Spatial",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Head-tracked HRTF orbit & room externalization",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                AssistChip(onClick = {}, label = { Text(statusText) })
            }

            if (systemSpatialActive) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Text(
                        text = "Android System Spatial Audio is active. LastWave bypasses 8D automatically to prevent double-spatialization.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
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
                    Text("Enable 8D Spatializer", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Off by default; automatically bypassed in Bit-Perfect mode",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = config.enabled,
                    enabled = !bitPerfectActive,
                    onCheckedChange = { onConfigChange(config.copy(enabled = it)) },
                )
            }

            SpatialPolarRadar(
                telemetry = telemetry,
                enabled = effectivelyActive,
                radarPaused = radarPaused,
                onTogglePause = { radarPaused = !radarPaused },
            )

            Text("Trajectory Preset", style = MaterialTheme.typography.labelLarge)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SpatialTrajectoryPreset.entries.filter { it != SpatialTrajectoryPreset.OFF }.forEach { preset ->
                    FilterChip(
                        selected = config.trajectoryMode == preset.modeId,
                        onClick = { onConfigChange(config.copy(trajectoryMode = preset.modeId)) },
                        label = { Text(preset.title) },
                    )
                }
            }

            Column {
                Text(
                    "Orbit Speed (${"%.2f".format(config.speedHz)} Hz)",
                    style = MaterialTheme.typography.labelMedium,
                )
                Slider(
                    value = config.speedHz,
                    onValueChange = { onConfigChange(config.copy(speedHz = it)) },
                    valueRange = 0.03f..0.45f,
                )
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Head Tracking", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Locks virtual stage to room orientation with yaw smoothing",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = config.headTrackingEnabled,
                    enabled = !bitPerfectActive,
                    onCheckedChange = { onConfigChange(config.copy(headTrackingEnabled = it)) },
                )
            }

            if (config.headTrackingEnabled) {
                OutlinedButton(
                    onClick = onRecenterHeadTracking,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Recenter Head Orientation")
                }
            }

            HorizontalDivider()

            Text("Custom HRTF (.sofa)", style = MaterialTheme.typography.titleSmall)
            Text(
                text = config.customSofaName?.let { "Active profile: $it" }
                    ?: "Using built-in analytical binaural model",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            sofaStatus?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { sofaPicker.launch(arrayOf("*/*")) }) {
                    Text("Import .sofa")
                }
                if (config.customSofaName != null) {
                    OutlinedButton(
                        onClick = {
                            SofaImporter.clearSavedSofa(context, nativeEngine)
                            sofaStatus = "Reverted to built-in HRTF"
                            onConfigChange(config.copy(customSofaName = null))
                        },
                    ) {
                        Text("Clear")
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Phase Safety & Sub-Bass Anchor", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Keeps bass centered below ${config.bassMonoHz} Hz & guards against phase collapse",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = config.autoPhaseGuard,
                    onCheckedChange = { onConfigChange(config.copy(autoPhaseGuard = it)) },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(
                    onClick = {
                        onConfigChange(SpatialAudioConfig())
                        sofaStatus = null
                    },
                ) {
                    Text("Reset to Default")
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}
