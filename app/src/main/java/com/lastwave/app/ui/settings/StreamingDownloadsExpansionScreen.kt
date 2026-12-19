package com.lastwave.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lastwave.app.data.local.StreamingExpansionConfig
import com.lastwave.app.data.usage.DataCapStatus
import com.lastwave.app.data.usage.DataUsageSummary
import kotlin.math.roundToInt

/**
 * Settings screen for Track A: Streaming & Downloads Engine (Modules A1-A6),
 * including Data-Usage Ledger summary and dedicated "Reset Streaming & Downloads Defaults".
 */
@Composable
fun StreamingDownloadsExpansionScreen(
    config: StreamingExpansionConfig,
    usageSummary: DataUsageSummary,
    orphanReportText: String = "",
    onScanOrphans: () -> Unit,
    onDeleteOrphans: () -> Unit = {},
    onUpdate: ((StreamingExpansionConfig) -> StreamingExpansionConfig) -> Unit,
    onOpenDiagnostics: () -> Unit,
    onResetDefaults: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Streaming & Downloads Engine",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }

        // Data-Usage Ledger Card (Module A6)
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "Monthly Data-Usage Ledger",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Mobile: %.1f MB • Total: %.1f MB • Saved by cache: %.1f MB".format(
                            usageSummary.monthMobileMb,
                            usageSummary.monthTotalMb,
                            usageSummary.monthSavedMb,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (usageSummary.capStatus != DataCapStatus.OK) {
                        Text(
                            text = if (usageSummary.capStatus == DataCapStatus.HARD_CAP_REACHED) {
                                "Mobile data hard cap reached"
                            } else {
                                "Approaching mobile data warning threshold"
                            },
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }

        // A1: Adaptive Streaming & Quality Intelligence
        item { SectionHeader("Adaptive Streaming & Quality") }
        item {
            ToggleRow(
                title = "Network-Tier Quality Profiles",
                subtitle = "Separate rules for Wi-Fi, 5G, 4G, Hotspot & Roaming",
                checked = config.networkTierProfilesEnabled,
                onCheckedChange = { v -> onUpdate { it.copy(networkTierProfilesEnabled = v) } },
            )
        }
        item {
            ToggleRow(
                title = "Per-Route Quality Ceiling",
                subtitle = "Cap speaker/SBC Bluetooth; unlock Hi-Res on USB DAC",
                checked = config.routeQualityCeilingEnabled,
                onCheckedChange = { v -> onUpdate { it.copy(routeQualityCeilingEnabled = v) } },
            )
        }
        item {
            ToggleRow(
                title = "Lossless Source Waterfall",
                subtitle = "Fallback seamlessly across local, FLAC addons & YouTube Opus",
                checked = config.waterfallEnabled,
                onCheckedChange = { v -> onUpdate { it.copy(waterfallEnabled = v) } },
            )
        }
        item {
            ToggleRow(
                title = "Anti-Stall Dynamic Stepping",
                subtitle = "Step down smoothly on sustained starvation with hysteresis",
                checked = config.antiStallSteppingEnabled,
                onCheckedChange = { v -> onUpdate { it.copy(antiStallSteppingEnabled = v) } },
            )
        }

        // A2: Buffering & Pre-fetching
        item { SectionHeader("Buffering & Network Resilience") }
        item {
            SliderRow(
                title = "Next-N Tracks Pre-Fetch (${config.preloadNextNCount})",
                value = config.preloadNextNCount.toFloat(),
                range = 0f..5f,
                steps = 4,
                onValueChange = { v -> onUpdate { it.copy(preloadNextNCount = v.roundToInt()) } },
            )
        }
        item {
            ToggleRow(
                title = "Custom Media3 Buffer Windows",
                subtitle = "Tune min/max buffer & Wi-Fi full-track buffering",
                checked = config.customLoadControlEnabled,
                onCheckedChange = { v -> onUpdate { it.copy(customLoadControlEnabled = v) } },
            )
        }
        item {
            ToggleRow(
                title = "Signed URL Auto-Refresh",
                subtitle = "Refresh expired stream URLs on 403/410 without losing position",
                checked = config.signedUrlAutoRefreshEnabled,
                onCheckedChange = { v -> onUpdate { it.copy(signedUrlAutoRefreshEnabled = v) } },
            )
        }
        item {
            OutlinedButton(
                onClick = onOpenDiagnostics,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Open Live Network Diagnostics")
            }
        }

        // A3 & A4: Downloads & Smart Offline
        item { SectionHeader("Downloads & Smart Offline") }
        item {
            SliderRow(
                title = "Concurrent Downloads (${config.maxConcurrentDownloads})",
                value = config.maxConcurrentDownloads.toFloat(),
                range = 1f..6f,
                steps = 4,
                onValueChange = { v -> onUpdate { it.copy(maxConcurrentDownloads = v.roundToInt()) } },
            )
        }
        item {
            ToggleRow(
                title = "Resumable Byte-Range Downloads",
                subtitle = "Use If-Range / ETag validation with atomic temp swap",
                checked = config.resumableDownloadsEnabled,
                onCheckedChange = { v -> onUpdate { it.copy(resumableDownloadsEnabled = v) } },
            )
        }
        item {
            ToggleRow(
                title = "Wi-Fi Only Downloads",
                subtitle = "Pause queued transfers on metered cellular networks",
                checked = config.wifiOnlyDownloads,
                onCheckedChange = { v -> onUpdate { it.copy(wifiOnlyDownloads = v) } },
            )
        }
        item {
            ToggleRow(
                title = "Wi-Fi Lossy -> FLAC Auto-Upgrade",
                subtitle = "Upgrade offline lossy tracks on unmetered Wi-Fi + charging",
                checked = config.autoUpgradeLossyToFlacOnWifi,
                onCheckedChange = { v -> onUpdate { it.copy(autoUpgradeLossyToFlacOnWifi = v) } },
            )
        }
        item {
            ToggleRow(
                title = "Audio/Video Stream Decoupling",
                subtitle = "Switch to audio-only when backgrounded or on cellular",
                checked = config.decoupleVideoInBackgroundOrCellular,
                onCheckedChange = { v -> onUpdate { it.copy(decoupleVideoInBackgroundOrCellular = v) } },
            )
        }
        item {
            OutlinedButton(
                onClick = onScanOrphans,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Scan Orphan & Temp Files")
            }
            if (orphanReportText.isNotBlank()) {
                Text(
                    text = orphanReportText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(onClick = onDeleteOrphans, modifier = Modifier.fillMaxWidth()) {
                    Text("Delete Scanned Orphans")
                }
            }
        }

        item {
            HorizontalDivider()
            Spacer(Modifier.height(4.dp))
            Button(
                onClick = onResetDefaults,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Reset Streaming & Downloads Defaults")
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
internal fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 6.dp),
    )
}

@Composable
internal fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
internal fun SliderRow(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onValueChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(text = title, style = MaterialTheme.typography.bodyMedium)
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps,
        )
    }
}
