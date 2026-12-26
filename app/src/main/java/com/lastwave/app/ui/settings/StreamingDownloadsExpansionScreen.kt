package com.lastwave.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import com.lastwave.app.data.local.StreamingExpansionConfig
import com.lastwave.app.data.usage.DataCapStatus
import com.lastwave.app.data.usage.DataUsageSummary
import com.lastwave.app.ui.common.GroupGap
import com.lastwave.app.ui.common.GroupPosition
import com.lastwave.app.ui.common.groupShape
import kotlin.math.roundToInt

/**
 * Refined Settings screen for Streaming & Quality Engine (Modules A1–A6),
 * styled with LastWave's expressive grouped M3 surface hierarchy.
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
        contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Monthly Data-Usage Ledger (Module A6)
        item {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "Monthly Data Usage",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        UsageStatChip(
                            label = "Mobile",
                            value = "%.1f MB".format(usageSummary.monthMobileMb),
                            modifier = Modifier.weight(1f),
                        )
                        UsageStatChip(
                            label = "Total",
                            value = "%.1f MB".format(usageSummary.monthTotalMb),
                            modifier = Modifier.weight(1f),
                        )
                        UsageStatChip(
                            label = "Cache Saved",
                            value = "%.1f MB".format(usageSummary.monthSavedMb),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (usageSummary.capStatus != DataCapStatus.OK) {
                        Text(
                            text = if (usageSummary.capStatus == DataCapStatus.HARD_CAP_REACHED) {
                                "Mobile data hard cap reached"
                            } else {
                                "Approaching mobile data warning threshold"
                            },
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }

        // A1: Adaptive Streaming & Quality
        item {
            EngineSection("Adaptive Streaming & Quality") {
                EngineToggleRow(
                    title = "Network-Tier Profiles",
                    subtitle = "Separate rules for Wi-Fi, 5G, 4G, Hotspot & Roaming",
                    checked = config.networkTierProfilesEnabled,
                    onCheckedChange = { v -> onUpdate { it.copy(networkTierProfilesEnabled = v) } },
                )
                EngineDivider()
                EngineToggleRow(
                    title = "Per-Route Quality Ceiling",
                    subtitle = "Cap speaker & SBC Bluetooth; unlock Hi-Res on USB DAC",
                    checked = config.routeQualityCeilingEnabled,
                    onCheckedChange = { v -> onUpdate { it.copy(routeQualityCeilingEnabled = v) } },
                )
                EngineDivider()
                EngineToggleRow(
                    title = "Lossless Source Waterfall",
                    subtitle = "Fallback seamlessly across local, FLAC addons & Opus",
                    checked = config.waterfallEnabled,
                    onCheckedChange = { v -> onUpdate { it.copy(waterfallEnabled = v) } },
                )
                EngineDivider()
                EngineToggleRow(
                    title = "Anti-Stall Stepping",
                    subtitle = "Step down smoothly on slow links with hysteresis",
                    checked = config.antiStallSteppingEnabled,
                    onCheckedChange = { v -> onUpdate { it.copy(antiStallSteppingEnabled = v) } },
                )
            }
        }

        // A2: Buffering & Resilience
        item {
            EngineSection("Buffering & Resilience") {
                EngineSliderRow(
                    title = "Next-track pre-fetch",
                    valueText = "${config.preloadNextNCount} tracks",
                    value = config.preloadNextNCount.toFloat(),
                    range = 0f..5f,
                    steps = 4,
                    onValueChange = { v -> onUpdate { it.copy(preloadNextNCount = v.roundToInt()) } },
                )
                EngineDivider()
                EngineToggleRow(
                    title = "Custom Buffer Windows",
                    subtitle = "Tune min/max buffer & Wi-Fi full-track buffering",
                    checked = config.customLoadControlEnabled,
                    onCheckedChange = { v -> onUpdate { it.copy(customLoadControlEnabled = v) } },
                )
                EngineDivider()
                EngineToggleRow(
                    title = "Signed URL Auto-Refresh",
                    subtitle = "Refresh expired URLs on 403/410 without losing position",
                    checked = config.signedUrlAutoRefreshEnabled,
                    onCheckedChange = { v -> onUpdate { it.copy(signedUrlAutoRefreshEnabled = v) } },
                )
                EngineDivider()
                OutlinedButton(
                    onClick = onOpenDiagnostics,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Live Network Diagnostics")
                }
            }
        }

        // A3 & A4: Downloads & Smart Offline
        item {
            EngineSection("Downloads & Smart Offline") {
                EngineSliderRow(
                    title = "Concurrent downloads",
                    valueText = "${config.maxConcurrentDownloads}",
                    value = config.maxConcurrentDownloads.toFloat(),
                    range = 1f..6f,
                    steps = 4,
                    onValueChange = { v -> onUpdate { it.copy(maxConcurrentDownloads = v.roundToInt()) } },
                )
                EngineDivider()
                EngineToggleRow(
                    title = "Resumable Byte-Range",
                    subtitle = "If-Range / ETag validation with atomic swap",
                    checked = config.resumableDownloadsEnabled,
                    onCheckedChange = { v -> onUpdate { it.copy(resumableDownloadsEnabled = v) } },
                )
                EngineDivider()
                EngineToggleRow(
                    title = "Wi-Fi Only Downloads",
                    subtitle = "Pause queued transfers on metered cellular",
                    checked = config.wifiOnlyDownloads,
                    onCheckedChange = { v -> onUpdate { it.copy(wifiOnlyDownloads = v) } },
                )
                EngineDivider()
                EngineToggleRow(
                    title = "Wi-Fi Lossy → FLAC Upgrade",
                    subtitle = "Upgrade offline lossy tracks on Wi-Fi while charging",
                    checked = config.autoUpgradeLossyToFlacOnWifi,
                    onCheckedChange = { v -> onUpdate { it.copy(autoUpgradeLossyToFlacOnWifi = v) } },
                )
                EngineDivider()
                EngineToggleRow(
                    title = "Audio/Video Decoupling",
                    subtitle = "Switch to audio-only when backgrounded or on cellular",
                    checked = config.decoupleVideoInBackgroundOrCellular,
                    onCheckedChange = { v -> onUpdate { it.copy(decoupleVideoInBackgroundOrCellular = v) } },
                )
                EngineDivider()
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
            }
        }

        item {
            Spacer(Modifier.height(4.dp))
            TextButton(
                onClick = onResetDefaults,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Reset Streaming & Quality Defaults")
            }
        }
    }
}

@Composable
private fun UsageStatChip(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun EngineSection(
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
private fun EngineDivider() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
}

@Composable
private fun EngineToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
            )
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
private fun EngineSliderRow(
    title: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onValueChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(valueText, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps,
        )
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
    EngineToggleRow(title, subtitle, checked, onCheckedChange)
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
