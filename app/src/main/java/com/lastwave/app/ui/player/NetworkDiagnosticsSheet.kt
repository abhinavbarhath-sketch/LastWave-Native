package com.lastwave.app.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lastwave.app.playback.NetworkDiagnosticsSnapshot

/**
 * Live read-only Per-Track Network Diagnostics Mini-Panel (Module A2.11).
 * Shows EMA throughput, buffer ahead, cache-hit vs. network byte ratio,
 * host latency, active waterfall source, and recent HTTP retries.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NetworkDiagnosticsSheet(
    snapshot: NetworkDiagnosticsSnapshot,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Network & Stream Diagnostics",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            if (snapshot.trackTitle.isNotBlank()) {
                Text(
                    text = snapshot.trackTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            HorizontalDivider()

            DiagRow("Throughput (EMA)", "${snapshot.throughputEmaKbps} kbps")
            DiagRow("Buffer Ahead", "${snapshot.bufferAheadMs / 1000.0} s")
            DiagRow(
                "Cache Hit Ratio",
                "${snapshot.cacheHitRatioPercent}% (${snapshot.cacheHitBytes / 1024} KB cached / ${snapshot.networkBytes / 1024} KB net)",
            )
            DiagRow("Host Latency", "${snapshot.hostLatencyMs} ms")
            DiagRow("Active Source", snapshot.activeSource.name)
            if (snapshot.fellBackFrom != null) {
                DiagRow("Fallback From", snapshot.fellBackFrom.name)
            }
            DiagRow("Output Route", snapshot.activeRoute.name)
            DiagRow("Network Tier", snapshot.networkTier.name)
            DiagRow("Recent Retries", snapshot.recentRetryCount.toString())

            if (!snapshot.lastError.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Last notice: ${snapshot.lastError}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun DiagRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
        )
    }
}
