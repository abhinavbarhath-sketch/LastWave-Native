package com.lastwave.app.ui.settings

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.lastwave.app.data.download.AcoustiQMatchedItem
import com.lastwave.app.data.download.AcoustiQMatcher
import com.lastwave.app.data.download.AcoustiQVerdictKind
import com.lastwave.app.data.download.FlacQualityReport
import com.lastwave.app.data.download.FlacVerdict
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

private enum class AcoustiQFilter(val label: String) {
    FAKE("Fake"),
    REPAIRABLE("Fake + Suspect"),
    ALL("All"),
}

// Perceptually uniform Inferno LUT matching AcoustiQ's SpectrogramCanvas data colormap.
private val InfernoLut: IntArray by lazy {
    val stops = arrayOf(
        intArrayOf(10, 10, 16),
        intArrayOf(45, 14, 92),
        intArrayOf(135, 32, 108),
        intArrayOf(216, 75, 56),
        intArrayOf(248, 158, 32),
        intArrayOf(252, 244, 168),
    )
    IntArray(256) { idx ->
        val t = (idx / 255f) * (stops.size - 1)
        val i = t.toInt().coerceAtMost(stops.size - 2)
        val f = t - i
        val r = (stops[i][0] + (stops[i + 1][0] - stops[i][0]) * f).roundToInt().coerceIn(0, 255)
        val g = (stops[i][1] + (stops[i + 1][1] - stops[i][1]) * f).roundToInt().coerceIn(0, 255)
        val b = (stops[i][2] + (stops[i + 1][2] - stops[i][2]) * f).roundToInt().coerceIn(0, 255)
        (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}

@Composable
internal fun AcoustiQIntegrationDialog(
    acoustiQInstalled: Boolean,
    reportLabel: String?,
    availableReports: List<File>,
    items: List<AcoustiQMatchedItem>,
    isScanning: Boolean,
    onOpenAcoustiQ: () -> Unit,
    onPickCsv: () -> Unit,
    onLoadReportFile: (File) -> Unit,
    onRunLibraryScan: (includeSuspicious: Boolean) -> Unit,
    onInspectMatchedTrack: (AcoustiQMatchedItem) -> Unit,
    onRepairSelected: (List<AcoustiQMatchedItem>) -> Unit,
    onDismiss: () -> Unit,
) {
    var includeSuspicious by remember { mutableStateOf(false) }
    var activeFilter by remember { mutableStateOf(AcoustiQFilter.FAKE) }
    var selectedKeys by remember(items) {
        mutableStateOf(AcoustiQMatcher.defaultSelectedKeys(items, includeSuspicious = includeSuspicious))
    }

    val filtered = remember(items, activeFilter) {
        items.filter { item ->
            when (activeFilter) {
                AcoustiQFilter.FAKE -> item.entry.isDefaultRepairTarget
                AcoustiQFilter.REPAIRABLE -> item.entry.isRepairable
                AcoustiQFilter.ALL -> true
            }
        }
    }
    val fakeCount = remember(items) { items.count { it.entry.isDefaultRepairTarget } }
    val suspectCount = remember(items) { items.count { it.entry.isSuspicious } }
    val selectedItems = remember(items, selectedKeys) {
        items.filter { it.entry.stableKey in selectedKeys }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("AcoustiQ Audit & Repair", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // Companion app status & actions
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (acoustiQInstalled) "AcoustiQ installed" else "AcoustiQ companion",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = if (acoustiQInstalled) {
                                    "Export CSV in Audit, then import here"
                                } else {
                                    "Built-in STFT engine ready • Clash-Projects/acoustiq"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        FilledTonalButton(onClick = onOpenAcoustiQ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (acoustiQInstalled) "Open" else "Get")
                        }
                    }
                }

                // Import / Scan triggers
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onPickCsv,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.FileOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Import CSV", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { onRunLibraryScan(includeSuspicious) },
                        enabled = !isScanning,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.GraphicEq, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("STFT Scan", maxLines = 1)
                    }
                }

                if (isScanning) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(
                            text = "Analyzing lossless tracks with AcoustiQ STFT engine…",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                if (items.isEmpty() && availableReports.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Found in Downloads/AcoustiQ",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        availableReports.take(3).forEach { file ->
                            Surface(
                                onClick = { onLoadReportFile(file) },
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = file.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = "Load",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }
                }

                if (items.isNotEmpty()) {
                    if (!reportLabel.isNullOrBlank()) {
                        Text(
                            text = "$reportLabel • $fakeCount fake, $suspectCount suspect, ${items.size} total",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Include suspicious in repair",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Switch(
                            checked = includeSuspicious,
                            onCheckedChange = { checked ->
                                includeSuspicious = checked
                                selectedKeys = AcoustiQMatcher.defaultSelectedKeys(items, includeSuspicious = checked)
                                if (checked && activeFilter == AcoustiQFilter.FAKE) {
                                    activeFilter = AcoustiQFilter.REPAIRABLE
                                }
                            },
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AcoustiQFilter.entries.forEach { filter ->
                            FilterChip(
                                selected = activeFilter == filter,
                                onClick = { activeFilter = filter },
                                label = { Text(filter.label, maxLines = 1) },
                            )
                        }
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (filtered.isEmpty()) {
                            item {
                                Text(
                                    text = "No tracks match this filter.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 12.dp),
                                )
                            }
                        } else {
                            items(filtered, key = { it.entry.stableKey }) { item ->
                                val key = item.entry.stableKey
                                val checked = key in selectedKeys
                                AcoustiQAuditRow(
                                    item = item,
                                    checked = checked,
                                    onToggle = {
                                        selectedKeys = if (checked) selectedKeys - key else selectedKeys + key
                                    },
                                    onInspect = { onInspectMatchedTrack(item) },
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (selectedItems.isNotEmpty()) {
                FilledTonalButton(onClick = { onRepairSelected(selectedItems) }) {
                    Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Repair (${selectedItems.size})")
                }
            } else {
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        },
        dismissButton = {
            if (selectedItems.isNotEmpty()) {
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        },
    )
}

@Composable
private fun AcoustiQAuditRow(
    item: AcoustiQMatchedItem,
    checked: Boolean,
    onToggle: () -> Unit,
    onInspect: () -> Unit,
) {
    val entry = item.entry
    val badgeBg = when (entry.verdictKind) {
        AcoustiQVerdictKind.GENUINE -> MaterialTheme.colorScheme.primaryContainer
        AcoustiQVerdictKind.SUSPICIOUS -> MaterialTheme.colorScheme.tertiaryContainer
        AcoustiQVerdictKind.FAKE, AcoustiQVerdictKind.ERROR -> MaterialTheme.colorScheme.errorContainer
        AcoustiQVerdictKind.UNCLEAR -> MaterialTheme.colorScheme.surfaceVariant
    }
    val badgeFg = when (entry.verdictKind) {
        AcoustiQVerdictKind.GENUINE -> MaterialTheme.colorScheme.onPrimaryContainer
        AcoustiQVerdictKind.SUSPICIOUS -> MaterialTheme.colorScheme.onTertiaryContainer
        AcoustiQVerdictKind.FAKE, AcoustiQVerdictKind.ERROR -> MaterialTheme.colorScheme.onErrorContainer
        AcoustiQVerdictKind.UNCLEAR -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val matchLabel = if (item.matchedTrack != null && item.matchMethod != null) {
        "Matched: ${item.matchMethod.label}"
    } else {
        "Local only → Fresh lossless"
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = checked,
                onCheckedChange = { onToggle() },
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (entry.artist.isNotBlank()) {
                    Text(
                        text = entry.artist,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(shape = RoundedCornerShape(6.dp), color = badgeBg) {
                        val scorePart = if (entry.purityScore > 0) " ${entry.purityScore}%" else ""
                        val cutoffPart = entry.cutoffKhz?.let { String.format(Locale.US, " · %.1fk", it) }.orEmpty()
                        Text(
                            text = "${entry.verdictKind.name}$scorePart$cutoffPart",
                            style = MaterialTheme.typography.labelSmall,
                            color = badgeFg,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    Text(
                        text = matchLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (item.matchedTrack != null || entry.filePath.isNotBlank()) {
                IconButton(onClick = onInspect) {
                    Icon(
                        Icons.Rounded.GraphicEq,
                        contentDescription = "View spectrogram",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@Composable
internal fun AcoustiQSpectrogramDialog(
    title: String,
    artist: String,
    report: FlacQualityReport?,
    isLoading: Boolean,
    onRepair: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (artist.isNotBlank()) {
                    Text(
                        text = artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (isLoading || report == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (isLoading) {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(0.7f))
                                Text("Computing 96×96 Welch PSD spectrogram…", style = MaterialTheme.typography.labelSmall)
                            } else {
                                Text("Could not decode spectrogram for this file.", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                } else {
                    val verdictBg = when (report.verdict) {
                        FlacVerdict.VERIFIED_LOSSLESS -> MaterialTheme.colorScheme.primaryContainer
                        FlacVerdict.SUSPECTED_FAKE_LOSSLESS -> MaterialTheme.colorScheme.errorContainer
                        FlacVerdict.INCONCLUSIVE -> MaterialTheme.colorScheme.surfaceVariant
                    }
                    val verdictFg = when (report.verdict) {
                        FlacVerdict.VERIFIED_LOSSLESS -> MaterialTheme.colorScheme.onPrimaryContainer
                        FlacVerdict.SUSPECTED_FAKE_LOSSLESS -> MaterialTheme.colorScheme.onErrorContainer
                        FlacVerdict.INCONCLUSIVE -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Surface(shape = RoundedCornerShape(10.dp), color = verdictBg, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = report.badgeLabel(),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = verdictFg,
                            )
                            report.verdictDetail?.let { detail ->
                                Text(
                                    text = detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = verdictFg.copy(alpha = 0.85f),
                                )
                            }
                        }
                    }

                    if (report.spectrogramMatrix.isNotEmpty()) {
                        SpectrogramPlot(
                            matrix = report.spectrogramMatrix,
                            cutoffKhz = report.cutoffKhz?.toDouble(),
                            displayMaxKhz = report.displayMaxKhz,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp)
                                .clip(RoundedCornerShape(12.dp)),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("0 kHz", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            report.cutoffKhz?.let {
                                Text(
                                    text = String.format(Locale.US, "Cutoff %.1f kHz", it),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            Text(
                                text = String.format(Locale.US, "%.1f kHz", report.displayMaxKhz),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        SpectrogramStatRow("Sample Rate", if (report.sampleRateHz > 0) "${report.sampleRateHz} Hz" else "N/A")
                        SpectrogramStatRow("Bit Depth", if (report.bitsPerSample > 0) "${report.bitsPerSample}-bit" + if (report.isFake24) " (zero-padded)" else "" else "N/A")
                        report.slopeDropDb?.let {
                            SpectrogramStatRow("Rolloff Slope", String.format(Locale.US, "%.1f dB / 1.5 kHz", it))
                        }
                        SpectrogramStatRow(
                            "Audio MD5",
                            report.audioMd5?.let { if (it.length > 18) "${it.take(8)}…${it.takeLast(8)}" else it } ?: "Not stored",
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (report?.verdict == FlacVerdict.SUSPECTED_FAKE_LOSSLESS && onRepair != null) {
                FilledTonalButton(onClick = onRepair) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Repair Lossless")
                }
            } else {
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        },
        dismissButton = {
            if (report?.verdict == FlacVerdict.SUSPECTED_FAKE_LOSSLESS && onRepair != null) {
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        },
    )
}

@Composable
private fun SpectrogramStatRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun SpectrogramPlot(
    matrix: List<List<Float>>,
    cutoffKhz: Double?,
    displayMaxKhz: Double,
    modifier: Modifier = Modifier,
) {
    val imageBitmap = remember(matrix) {
        val cols = matrix.size
        val rows = matrix.firstOrNull()?.size ?: 0
        if (cols == 0 || rows == 0) return@remember null
        val pixels = IntArray(cols * rows)
        for (x in 0 until cols) {
            val col = matrix[x]
            for (y in 0 until rows) {
                val value = col.getOrElse(rows - 1 - y) { 0f }.coerceIn(0f, 1f)
                val lutIdx = (value * 255f).roundToInt().coerceIn(0, 255)
                pixels[y * cols + x] = InfernoLut[lutIdx]
            }
        }
        Bitmap.createBitmap(pixels, cols, rows, Bitmap.Config.ARGB_8888).asImageBitmap()
    }
    val lineColor = Color.White.copy(alpha = 0.8f)

    Canvas(modifier = modifier.background(Color(0xFF0A0A10))) {
        val bmp = imageBitmap ?: return@Canvas
        drawImage(
            image = bmp,
            dstOffset = IntOffset.Zero,
            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
            filterQuality = FilterQuality.Low,
        )
        if (cutoffKhz != null && displayMaxKhz > 0.0) {
            val frac = (cutoffKhz / displayMaxKhz).toFloat().coerceIn(0f, 1f)
            val y = size.height * (1f - frac)
            drawLine(
                color = lineColor,
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 2f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f)),
            )
        }
    }
}
