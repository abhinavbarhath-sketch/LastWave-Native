package com.lastwave.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lastwave.app.data.download.RepairHistoryEntry
import java.text.DateFormat
import java.util.Date

@Composable
internal fun DownloadsIntegrityDialog(
    totalTracks: Int,
    lufsCachedCount: Int,
    history: List<RepairHistoryEntry>,
    loudnessScanProgress: Pair<Int, Int>?,
    spectralScanRunning: Boolean,
    onRunHeaderRepairScan: () -> Unit,
    onRunSpectralFakeLosslessScan: () -> Unit,
    onRunLoudnessScan: () -> Unit,
    onOpenAcoustiQ: () -> Unit,
    onClearHistory: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Library Integrity & LUFS", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "$totalTracks offline tracks • $lufsCachedCount LUFS analyzed",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "${history.size} logged integrity/repair event(s)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        loudnessScanProgress?.let { (done, total) ->
                            val frac = if (total > 0) done.toFloat() / total.toFloat() else 0f
                            LinearProgressIndicator(
                                progress = { frac.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                            )
                            Text(
                                text = "Measuring BS.1770 LUFS: $done / $total",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        if (spectralScanRunning) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                            Text(
                                text = "Probing lossless tracks for brick-wall transcodes…",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalButton(
                        onClick = onRunHeaderRepairScan,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Quick Repair Blank / Corrupt Files")
                    }
                    OutlinedButton(
                        onClick = onRunSpectralFakeLosslessScan,
                        enabled = !spectralScanRunning,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Deep Spectral Fake-Lossless Scan")
                    }
                    FilledTonalButton(
                        onClick = {
                            onDismiss()
                            onOpenAcoustiQ()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("AcoustiQ Audit Import & Repair")
                    }
                    OutlinedButton(
                        onClick = onRunLoudnessScan,
                        enabled = loudnessScanProgress == null,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Pre-Scan Offline LUFS & True Peak")
                    }
                }

                if (history.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Recent Integrity Events",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        TextButton(onClick = onClearHistory) { Text("Clear Log") }
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 180.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(history) { item ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.padding(10.dp)) {
                                    Text(
                                        text = "${item.artist} - ${item.title}",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${item.issue}: ${item.action}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(item.timestampMs)),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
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
