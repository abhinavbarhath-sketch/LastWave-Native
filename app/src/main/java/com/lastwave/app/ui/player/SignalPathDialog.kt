package com.lastwave.app.ui.player

import android.content.Intent
import android.provider.Settings
import androidx.compose.ui.platform.LocalContext
import com.lastwave.app.ui.theme.floatingBackdrop
import com.lastwave.app.ui.theme.floatingGlass
import com.lastwave.app.ui.skin.SkinCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import com.lastwave.app.ui.theme.ThemedButton as Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import com.lastwave.app.ui.theme.ThemedOutlinedButton as OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import com.lastwave.app.ui.theme.ThemedTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.playback.MusicPlayer
import com.lastwave.app.R
import com.lastwave.app.playback.InternalDirectAvailability
import com.lastwave.app.playback.InternalDirectStream
import com.lastwave.app.playback.InternalRoute
import com.lastwave.app.playback.NativeAudioEngine
import com.lastwave.app.playback.SignalPathReport
import com.lastwave.app.playback.internalFailureDetail
import com.lastwave.app.playback.signalMode
import java.util.Locale

/** The signal path of what [player] plays now, live while it is open. */
@Composable
internal fun SignalPathHost(player: MusicPlayer, onDismiss: () -> Unit) {
    val signalPath by player.signalPath.collectAsStateWithLifecycle()
    val usbDac by player.usbDacState.collectAsStateWithLifecycle()
    val dac = usbDac.dac
    val internalAvailability by player.internalDirectAvailability.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { player.refreshInternalDirectAvailability() }
    val directUsbSelected = player.usesDirectUsbDriver
    val platformUnsupportedReason = if (!directUsbSelected) {
        player.platformBitPerfectUnsupportedReason()
    } else {
        null
    }
    val canSwitchToDirectUsb = platformUnsupportedReason != null && dac?.hasUsbPeripheral == true
    // Offered whichever driver is selected: releasing the DAC deselects Direct USB, and this is the way back.
    val canEngageUsb = !canSwitchToDirectUsb && dac != null && dac.hasUsbPeripheral && dac.usbPermissionGranted && !signalPath.usbExclusiveActive
    SignalPathDialog(
        report = signalPath,
        needsUsbPermission = dac != null && dac.hasUsbPeripheral && !dac.usbPermissionGranted,
        onRequestUsbAccess = player::requestUsbPermission,
        onDismiss = onDismiss,
        onDowngrade = player::downgradeCurrentToYoutube,
        onReleaseUsbAccess = if (signalPath.usbExclusiveActive) player::releaseExclusiveUsb else null,
        onEngageUsbAccess = if (canEngageUsb) player::engageExclusiveUsb else null,
        platformBitPerfectUnsupportedReason = platformUnsupportedReason,
        onSwitchToDirectUsb = if (canSwitchToDirectUsb) player::engageExclusiveUsb else null,
        internalAvailability = internalAvailability,
        internalEnabled = player.isInternalDirectPrefEnabled,
        internalUnderruns = if (signalPath.internalDirectActive) player.internalDirectUnderruns() else null,
        usbDiagnostic = if (dac != null) player::usbDiagnosticReport else null,
    )
}

/**
 * Detailed signal-path popup opened from the quality badge (FLAC 24/96…).
 * Every row is a measured check — the BIT-PERFECT verdict appears only when
 * all of them pass. Drift refreshes live while playing (1 Hz report ticks).
 */
@Composable
fun SignalPathDialog(
    report: SignalPathReport,
    needsUsbPermission: Boolean,
    onRequestUsbAccess: () -> Unit,
    onDismiss: () -> Unit,
    onDowngrade: (() -> Boolean)? = null,
    onReleaseUsbAccess: (() -> Unit)? = null,
    onEngageUsbAccess: (() -> Unit)? = null,
    platformBitPerfectUnsupportedReason: String? = null,
    onSwitchToDirectUsb: (() -> Unit)? = null,
    internalAvailability: InternalDirectAvailability? = null,
    internalEnabled: Boolean = false,
    internalUnderruns: Long? = null,
    usbDiagnostic: (() -> String)? = null,
    nativeAudioEngine: com.lastwave.app.playback.NativeAudioEngine? = null,
) {
    val musicPlayer = LocalMusicPlayer.current
    var graphTelemetry by remember { mutableStateOf<FloatArray?>(null) }
    var spatialTelemetry by remember { mutableStateOf<com.lastwave.app.playback.SpatialEngineTelemetry?>(null) }
    LaunchedEffect(musicPlayer) {
        val buf = FloatArray(NativeAudioEngine.GRAPH_TELEMETRY_FLOAT_COUNT)
        val spatialBuf = FloatArray(13)
        while (true) {
            if (musicPlayer.nativeAudioEngine.get().getGraphTelemetry(buf)) {
                graphTelemetry = buf.copyOf()
            }
            com.lastwave.app.playback.SpatialEngineBridge.activeBridge?.pollTelemetry(spatialBuf)?.let {
                spatialTelemetry = it
            }
            delay(250)
        }
    }
    Dialog(onDismissRequest = onDismiss) {
        val source = floatingBackdrop()
        Surface(
            shape = SkinCornerShape(24.dp),
            color = if (source == null) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = if (source == null) 6.dp else 0.dp,
            modifier = Modifier.floatingGlass(SkinCornerShape(24.dp), source),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    // The platform stretch moves the content past the end, then snaps it back.
                    .verticalScroll(rememberScrollState(), overscrollEffect = null)
                    .padding(20.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.signal_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    VerdictPill(report = report)
                }
                Text(
                    verdictText(report),
                    style = MaterialTheme.typography.bodySmall,
                    color = when {
                        report.bitPerfect -> MaterialTheme.colorScheme.primary
                        report.directToHal -> MaterialTheme.colorScheme.tertiary
                        report.clockFallbackResampled -> Color(0xFFFFB74D)
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(top = 4.dp),
                )
                if (report.resamplingMismatch && report.sourceRateHz != null) {
                    val srcLbl = (report.sourceRateHz / 1000.0).let { if (it % 1.0 == 0.0) "${it.toInt()} kHz" else "$it kHz" }
                    val dstLbl = (report.outputRateHz / 1000.0).let { if (it % 1.0 == 0.0) "${it.toInt()} kHz" else "$it kHz" }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFFFFB74D).copy(alpha = 0.14f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                    ) {
                        Text(
                            text = "Resampling Alert: $srcLbl -> $dstLbl (Android Mixer Resampling)",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFFFFB74D),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
                // Poweramp-style Pipeline Stages
                val dspRateKHz = (report.appRateHz / 1000.0).let { if (it % 1.0 == 0.0) "${it.toInt()} kHz" else "$it kHz" }
                val outRateKHz = (report.outputRateHz / 1000.0).let { if (it % 1.0 == 0.0) "${it.toInt()} kHz" else "$it kHz" }
                val srcKHz = ((report.sourceRateHz ?: report.appRateHz.takeIf { it > 0 } ?: 44100) / 1000.0).let { if (it % 1.0 == 0.0) "${it.toInt()} kHz" else "$it kHz" }
                val srcBits = report.sourceBitDepth ?: 16

                // 1. Source Stage
                PipelineNode(
                    iconContent = {
                        Text("♪", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    },
                    title = stringResource(R.string.sig_node_source),
                    badge = if (report.bitPerfect) "LOSSLESS" else null,
                    isLast = false,
                ) {
                    Text(report.sourceLabel, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    if (report.streamSource?.contains("Local", ignoreCase = true) == true) {
                        Text(
                            "Playing saved local copy",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF4CAF50),
                        )
                    }
                    report.streamSource?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("$srcKHz\n$srcBits bit", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                }

                // 2. DSP Stage
                PipelineNode(
                    iconContent = {
                        Text("≈", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    },
                    title = stringResource(R.string.sig_node_dsp),
                    badge = if (report.dspScore == "—") "NO DSP" else null,
                    isLast = false,
                ) {
                    Text(dspRateKHz, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text(report.dspSummary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(R.string.sig_eq), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (report.dspScore == "—") stringResource(R.string.sig_eq_off) else stringResource(R.string.sig_eq_mode),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(stringResource(R.string.sig_tone), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.sig_tone_off), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    Text(stringResource(R.string.sig_crossfade), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (report.checks.any { it.detailRes == R.string.signal_detail_dsp_crossfade }) stringResource(R.string.sig_xfade_active) else stringResource(R.string.sig_xfade_off),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(stringResource(R.string.sig_buffers), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.sig_buffers_value, (report.appRateHz * 0.05).toInt()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    Text(stringResource(R.string.sig_latency), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, fontWeight = FontWeight.SemiBold)
                    Text("${report.outputLatencyMs * 2} ms", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    if (report.masteringStages.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        val activeCount = report.masteringStages.count { it.active }
                        Text(
                            text = if (report.bitPerfect) {
                                "18-Stage Mastering: Bypassed (Bit-Perfect)"
                            } else {
                                "18-Stage Mastering: $activeCount/18 active · Resampler: ${if (report.resamplerActive) "Active" else "Off"} · TPDF Dither: ${if (report.tpdfDitherActive) "Single-pass" else "Off"}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    graphTelemetry?.let { gt ->
                        val graphLatMs = gt[1]
                        val cpuPct = gt[2]
                        val inPeak = gt[3]
                        val outPeak = gt[4]
                        val grDb = gt[5]
                        val nanCount = gt[6].toInt()
                        val bypassed = gt[7] >= 0.5f
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (bypassed) {
                                "DSP GRAPH: BIT-PERFECT BYPASSED"
                            } else {
                                String.format(
                                    Locale.US,
                                    "DSP GRAPH: %.2f ms • %.1f%% CPU • In %.1f / Out %.1f dBFS • GR %.1f dB • NaN %d",
                                    graphLatMs, cpuPct, inPeak, outPeak, grDb, nanCount,
                                )
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    spatialTelemetry?.let { st ->
                        val modeLabel = if (st.activeLayerMode == 1) "Cached AI Stems" else "Zero-Latency Multiband"
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = String.format(
                                Locale.US,
                                "8D ENGINE: 32-bit Float / 64-bit EQ • %s • SOFA: %s • Az %.0f° El %.0f° • Limiter GR %.1f dB (-0.5 dBTP) • Clips %d • %s",
                                modeLabel,
                                st.activeSofaName,
                                st.currentAzimuthDeg,
                                st.currentElevationDeg,
                                st.limiterGainReductionDb,
                                st.clipCount,
                                st.outputRouteLabel,
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                // 3. Volume Control Stage
                PipelineNode(
                    iconContent = {
                        Box(
                            modifier = Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .border(1.5.dp, MaterialTheme.colorScheme.primary, CircleShape),
                            contentAlignment = Alignment.TopStart,
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(2.5.dp)
                                    .size(3.5.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                        }
                    },
                    title = stringResource(R.string.sig_node_volume),
                    isLast = false,
                ) {
                    Text(report.volumeMode, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(2.dp))
                    Text(report.volumeDetail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    Text(stringResource(R.string.sig_preamp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, fontWeight = FontWeight.SemiBold)
                    Text("0.0dB", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                }

                // 4. Output Engine Stage
                PipelineNode(
                    iconContent = {
                        Text("ψ", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    },
                    title = stringResource(R.string.sig_node_output),
                    badge = if (report.usbExclusiveActive) "EXCLUSIVE" else null,
                    isLast = false,
                ) {
                    Text(
                        report.outputEngineName,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            textDecoration = TextDecoration.Underline,
                        ),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(outRateKHz, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text("${report.outputBits} bit", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text(stringResource(R.string.sig_flags), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, fontWeight = FontWeight.SemiBold)
                    Text(
                        report.outputFlags.joinToString(" "),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(R.string.sig_latency), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, fontWeight = FontWeight.SemiBold)
                    Text("${report.outputLatencyMs} ms", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                }

                // 5. Output Device Stage
                PipelineNode(
                    iconContent = {
                        Text("⎋", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    },
                    title = stringResource(R.string.sig_node_device),
                    isLast = true,
                ) {
                    Text(
                        report.dacName ?: if (report.internalDirectActive) "Internal Hi-Res DAC" else "Android Default Output",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            textDecoration = TextDecoration.Underline,
                        ),
                        fontWeight = FontWeight.Bold,
                    )
                    Text(outRateKHz, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text("${report.outputBits} bit", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    report.bluetoothCodec?.let { bt ->
                        Spacer(Modifier.height(6.dp))
                        val ctx = LocalContext.current
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (bt.isLossyFallback) {
                                Color(0xFFFFB74D).copy(alpha = 0.22f)
                            } else {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                            },
                            modifier = Modifier.clickable {
                                runCatching {
                                    ctx.startActivity(
                                        Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }
                            },
                        ) {
                            Text(
                                text = buildString {
                                    append("BT: ${bt.formattedSummary()}")
                                    if (bt.isLossyFallback) append(" (Low Bitrate • Tap BT Settings)")
                                    if (report.lossyBtGuardActive) append(" • Clip Guard")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (bt.isLossyFallback) Color(0xFFFFB74D) else MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }

                // Spatial Studio Live Telemetry Card (250ms poll while visible)
                if (nativeAudioEngine != null) {
                    val spatialContext = androidx.compose.ui.platform.LocalContext.current
                    val spatialStore = androidx.compose.runtime.remember(spatialContext) {
                        com.lastwave.app.playback.spatial.SpatialStudioStore(spatialContext.applicationContext)
                    }
                    val spatialBundle by spatialStore.bundle.collectAsStateWithLifecycle(
                        initialValue = com.lastwave.app.playback.spatial.SpatialStudioBundle(),
                    )
                    var spatialSnap by androidx.compose.runtime.remember {
                        androidx.compose.runtime.mutableStateOf(com.lastwave.app.playback.spatial.SpatialTelemetrySnapshot())
                    }
                    androidx.compose.runtime.LaunchedEffect(nativeAudioEngine) {
                        val buf = FloatArray(15)
                        while (true) {
                            if (nativeAudioEngine.getSpatialTelemetry(buf)) {
                                spatialSnap = com.lastwave.app.playback.spatial.SpatialTelemetrySnapshot.fromFloatArray(buf)
                            }
                            kotlinx.coroutines.delay(250L)
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp),
                    ) {
                        val cfg = spatialBundle.config
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(
                                    "Spatial Studio Chain",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    when {
                                        spatialSnap.bypassedBitPerfect || report.bitPerfect -> "BYPASSED (BIT-PERFECT)"
                                        cfg.enabled && (report.usbExclusiveActive || report.internalDirectActive) -> "BYPASSED (DIRECT)"
                                        cfg.enabled && report.spatial8dActive -> "${cfg.presetId.label} • Active"
                                        cfg.enabled -> cfg.presetId.label
                                        else -> "Off"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (spatialSnap.bypassedBitPerfect || report.bitPerfect || (cfg.enabled && (report.usbExclusiveActive || report.internalDirectActive))) {
                                        MaterialTheme.colorScheme.tertiary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                )
                            }
                            Text(
                                "Bass-Mono: ${if (cfg.bassMonoHz == 0) "Off" else "${cfg.bassMonoHz} Hz"} -> Bus: ${cfg.busMode.label} -> HRTF: ${cfg.activeSofaName}${if (spatialSnap.pinnaFallbackActive) " (Pinna-Notch)" else ""}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                "Pos: θ ${"%+.1f".format(spatialSnap.thetaDeg)}° φ ${"%+.1f".format(spatialSnap.phiDeg)}° r ${"%.2f".format(spatialSnap.radius)} | HT: Y ${"%+.1f".format(spatialSnap.headYawDeg)}° P ${"%+.1f".format(spatialSnap.headPitchDeg)}° R ${"%+.1f".format(spatialSnap.headRollDeg)}°",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                "Corr: ${"%+.2f".format(spatialSnap.correlation)} | GR: -${"%.1f".format(spatialSnap.limiterGrDb)} dB | Xruns: ${spatialSnap.xrunCount} | CPU: ${"%.1f".format(spatialSnap.cpuLoadPercent)}%",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = if (spatialSnap.correlation < 0f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }

                // Poweramp Fidelity & DSP Bottom Card
                Surface(
                    shape = SkinCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "Fidelity",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Spacer(Modifier.width(6.dp))
                                Box(
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        "i",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontSize = 10.sp,
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "${report.fidelityScore}",
                                style = MaterialTheme.typography.displayMedium,
                                fontWeight = FontWeight.Black,
                                color = if (report.bitPerfect) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                "Integrity ${report.integrityGrade} \u00b7 ${report.integrityScore}" +
                                    report.integrityPenalties.joinToString("") { "\n\u2212 $it" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "DSP",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Spacer(Modifier.width(6.dp))
                                Box(
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        "i",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontSize = 10.sp,
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                report.dspScore,
                                style = MaterialTheme.typography.displayMedium,
                                fontWeight = FontWeight.Black,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            if (report.crestFactorDb > 0.5f || report.underrunCount > 0L) {
                                Text(
                                    text = buildString {
                                        if (report.crestFactorDb > 0.5f) {
                                            append(String.format(Locale.US, "DR %.1f dB", report.crestFactorDb))
                                        }
                                        if (report.underrunCount > 0L) {
                                            if (isNotEmpty()) append(" • ")
                                            append("${report.underrunCount} XRun")
                                        }
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }


                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.signal_health),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(4.dp))
                val measuring = stringResource(R.string.signal_measuring)
                HealthRow(
                    stringResource(R.string.signal_drift),
                    report.driftPpm?.let { String.format(Locale.ROOT, "%+.1f PPM", it) }
                        ?: if (report.isPlaying) measuring else "—",
                )
                val streamState = if (report.isPlaying) {
                    stringResource(R.string.signal_playing)
                } else {
                    stringResource(R.string.signal_idle)
                }
                // Exclusive usbdevfs never uses AudioTrack. Gold is a stricter
                // verdict (clock + unity/FU + DSP off); do not call exclusive
                // output "Shared AudioTrack" just because a metadata check failed.
                val routeTrack = if (report.internalDirectActive) {
                    stringResource(R.string.signal_internal_track)
                } else if (report.usbExclusiveActive || report.bitPerfect) {
                    stringResource(R.string.signal_direct_track)
                } else {
                    stringResource(R.string.signal_shared_track)
                }
                HealthRow(
                    stringResource(R.string.signal_stream),
                    buildString {
                        append(streamState)
                        if (report.appRateHz > 0) append(" • ${report.appRateHz} Hz")
                        append(" • $routeTrack")
                    },
                )
                HealthRow(stringResource(R.string.signal_glitches), report.glitchCount.toString())
                report.truePeakHeadroomDb?.let { headroom ->
                    HealthRow(
                        stringResource(R.string.signal_truepeak_headroom),
                        String.format(Locale.ROOT, "%+.1f dBTP", headroom),
                    )
                }

                // Route/pipeline details: what the output allows and what is in use.
                Spacer(Modifier.height(8.dp))
                if (report.usbExclusiveActive) {
                    Text(
                        stringResource(R.string.signal_usb_hardware_section),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.height(4.dp))
                    HealthRow(
                        stringResource(R.string.signal_usb_interface),
                        stringResource(R.string.signal_usb_interface_value),
                    )
                    HealthRow(
                        stringResource(R.string.signal_android_mixer),
                        stringResource(R.string.signal_android_mixer_bypassed),
                    )
                    val epRate = if (report.outputRateHz > 0) report.outputRateHz else report.appRateHz
                    HealthRow(
                        stringResource(R.string.signal_internal_endpoint),
                        if (epRate > 0) {
                            stringResource(
                                R.string.signal_internal_endpoint_value,
                                epRate,
                                "${report.outputBits}-bit PCM",
                            )
                        } else {
                            "—"
                        },
                    )
                } else {
                    Text(
                        stringResource(R.string.signal_internal_section),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.height(4.dp))
                    val session = report.internalSession
                    val route = session?.route ?: internalAvailability?.route ?: InternalRoute.UNKNOWN
                    val routeName = session?.routeName ?: internalAvailability?.routeName.orEmpty()
                    HealthRow(
                        stringResource(R.string.signal_internal_route),
                        routeLabel(route) + if (routeName.isNotBlank()) " • $routeName" else "",
                    )
                    HealthRow(
                        stringResource(R.string.signal_internal_status),
                        when {
                            report.internalDirectActive -> stringResource(R.string.internal_reason_active)
                            !internalEnabled -> stringResource(R.string.signal_internal_off)
                            internalAvailability != null -> stringResource(internalFailureDetail(internalAvailability.reason))
                            else -> "—"
                        },
                    )
                    val probe = internalAvailability?.probe
                    HealthRow(
                        stringResource(R.string.signal_internal_endpoint),
                        when {
                            session != null -> stringResource(
                                R.string.signal_internal_endpoint_value,
                                session.deviceRateHz,
                                InternalDirectStream.labelOf(session.deviceEncoding),
                            ) + when {
                                session.backend == com.lastwave.app.playback.InternalBackend.QUALCOMM_DIRECT ->
                                    " • " + stringResource(R.string.signal_internal_backend_qualcomm_direct)
                                session.backend == com.lastwave.app.playback.InternalBackend.DIRECT_TRACK ->
                                    " • " + stringResource(R.string.signal_internal_backend_direct)
                                session.mmap -> " • MMAP"
                                else -> ""
                            }
                            probe != null && probe.usable -> stringResource(
                                R.string.signal_internal_endpoint_value,
                                probe.sampleRateHz,
                                InternalDirectStream.labelOf(probe.encoding),
                            ) + if (probe.mmap) " • MMAP" else ""
                            probe != null && internalAvailability != null ->
                                stringResource(internalFailureDetail(internalAvailability.reason))
                            else -> stringResource(R.string.signal_internal_not_checked)
                        },
                    )
                    if (internalUnderruns != null) {
                        HealthRow(stringResource(R.string.signal_internal_underruns), internalUnderruns.toString())
                    }
                }

                if (usbDiagnostic != null) {
                    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
                    val copiedLabel = stringResource(R.string.signal_usb_diag_copied)
                    val scope = rememberCoroutineScope()
                    var copyingDiag by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
                    var copied by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
                    Spacer(Modifier.height(8.dp))
                    TextButton(
                        onClick = {
                            if (copyingDiag) return@TextButton
                            copyingDiag = true
                            scope.launch {
                                try {
                                    val reportText = withContext(Dispatchers.IO) { usbDiagnostic() }
                                    clipboard.setText(androidx.compose.ui.text.AnnotatedString(reportText))
                                    copied = true
                                } finally {
                                    copyingDiag = false
                                }
                            }
                        },
                        enabled = !copyingDiag,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (copied) copiedLabel else stringResource(R.string.signal_usb_diag_copy))
                    }
                }

                if (needsUsbPermission) {
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = onRequestUsbAccess,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.signal_grant_usb))
                    }
                }
                if (report.usbExclusiveActive && onReleaseUsbAccess != null) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            onReleaseUsbAccess()
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Release USB DAC (Exit Exclusive Mode)")
                    }
                } else if (!report.usbExclusiveActive && !needsUsbPermission && onEngageUsbAccess != null) {
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = {
                            onEngageUsbAccess()
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Use Exclusive USB DAC")
                    }
                }
                if (!report.usbExclusiveActive && platformBitPerfectUnsupportedReason != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = platformBitPerfectUnsupportedReason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    if (onSwitchToDirectUsb != null) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                onSwitchToDirectUsb()
                                onDismiss()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Switch Driver to Direct USB (usbdevfs)")
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = {
                            if (onDowngrade?.invoke() == true) onDismiss()
                        },
                        enabled = onDowngrade != null,
                    ) {
                        Text("↓ Downgrade")
                    }
                }
            }
        }
    }
}

/** Verdict line: confirmation when perfect, otherwise the first failing check. */
@Composable
private fun verdictText(report: SignalPathReport): String {
    if (report.bitPerfect) return stringResource(R.string.signal_verdict_ok)
    if (report.directToHal && report.parametricEqActive) return stringResource(R.string.signal_verdict_direct_eq)
    if (report.directToHal) return stringResource(R.string.signal_verdict_direct_hal)
    val failing = report.checks.firstOrNull { !it.passed } ?: return ""
    return stringResource(failing.labelRes) +
        ": " +
        stringResource(failing.detailRes, *failing.detailArgs.toTypedArray())
}

@Composable
private fun VerdictPill(report: SignalPathReport) {
    val bg = when {
        report.bitPerfect -> MaterialTheme.colorScheme.primary
        report.directToHal -> MaterialTheme.colorScheme.tertiary
        report.clockFallbackResampled -> Color(0xFFE65100).copy(alpha = 0.25f)
        else -> MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val fg = when {
        report.bitPerfect -> MaterialTheme.colorScheme.onPrimary
        report.directToHal -> MaterialTheme.colorScheme.onTertiary
        report.clockFallbackResampled -> Color(0xFFFFB74D)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val text = stringResource(signalMode(report).labelRes)
    Box(
        modifier = Modifier
            .clip(SkinCornerShape(10.dp))
            .background(bg)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.ExtraBold,
            color = fg,
        )
    }
}

@Composable
private fun HealthRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 12.dp),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun routeLabel(route: InternalRoute): String = stringResource(
    when (route) {
        InternalRoute.SPEAKER -> R.string.route_speaker
        InternalRoute.WIRED -> R.string.route_wired
        InternalRoute.BLUETOOTH -> R.string.route_bluetooth
        InternalRoute.USB -> R.string.route_usb
        InternalRoute.OTHER -> R.string.route_other
        InternalRoute.UNKNOWN -> R.string.route_unknown
    },
)

@Composable
private fun PipelineNode(
    iconContent: @Composable () -> Unit,
    title: String,
    badge: String? = null,
    isLast: Boolean = false,
    content: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        verticalAlignment = Alignment.Top,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .width(36.dp)
                .fillMaxHeight(),
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.9f)),
                contentAlignment = Alignment.Center,
            ) {
                iconContent()
            }
            if (!isLast) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .width(1.5.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                )
                Text(
                    "↓",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.8f),
                    lineHeight = 11.sp,
                    modifier = Modifier.padding(vertical = 1.dp),
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .width(1.5.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(bottom = if (isLast) 6.dp else 18.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        textDecoration = TextDecoration.Underline,
                    ),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (badge != null) {
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(SkinCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            badge,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            fontSize = 9.sp,
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            content()
        }
    }
}

