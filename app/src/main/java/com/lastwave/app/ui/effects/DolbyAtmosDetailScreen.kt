@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.lastwave.app.ui.effects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.effects.dolby.DolbyAtmosCapability
import com.lastwave.app.effects.dolby.DolbyAtmosManager
import java.util.Locale

@Composable
fun DolbyAtmosDetailScreen(
    isLockedByBitPerfect: Boolean,
    onNavigateUp: () -> Unit,
    onOpenAudioSettings: () -> Unit,
) {
    val context = LocalContext.current
    LaunchedEffect(context) {
        DolbyAtmosManager.init(context)
        DolbyAtmosManager.refreshCapabilities()
    }

    val diag by DolbyAtmosManager.liveDiagnostics.collectAsStateWithLifecycle()
    val enabled by DolbyAtmosManager.isAtmosEnabledByUser.collectAsStateWithLifecycle()
    val headroom by DolbyAtmosManager.headroomMultiplier.collectAsStateWithLifecycle()
    val active by DolbyAtmosManager.isAtmosActive.collectAsStateWithLifecycle()

    EffectsBitPerfectLockScaffold(
        title = "Dolby Atmos",
        subtitle = "Hardware Decoders, Spatializer & Headroom",
        isLockedByBitPerfect = isLockedByBitPerfect,
        onNavigateUp = onNavigateUp,
        onOpenAudioSettings = onOpenAudioSettings,
    ) { innerPadding, interactionEnabled ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp, bottom = innerPadding.calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(EffectsSegmentedGap),
        ) {
            // Segment 0: Master Toggle & Live Status
            Surface(
                shape = effectsSegmentedShape(0, 3),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column {
                    EffectSectionHeader(
                        title = "Dolby Atmos Playback",
                        subtitle = "Real-time MediaCodecList & Android 12L+ Spatializer routing",
                        badge = when {
                            active -> "Active"
                            !enabled -> "Off"
                            diag.capability == DolbyAtmosCapability.FULLY_SUPPORTED -> "Ready"
                            diag.capability == DolbyAtmosCapability.SPATIALIZER_SUPPORTED -> "Spatializer"
                            diag.capability == DolbyAtmosCapability.DECODER_SUPPORTED -> "Decoder Only"
                            else -> "Unsupported"
                        },
                        checked = enabled,
                        interactionEnabled = interactionEnabled,
                        onCheckedChange = DolbyAtmosManager::setAtmosEnabled,
                    )
                    EffectCardBody {
                        DiagRow("Active Output Route", diag.displayRouteSummary)
                        DiagRow("Playback Mode", diag.currentMode.name.replace('_', ' '))
                        DiagRow(
                            "Digital Headroom",
                            if (headroom < 0.99f) String.format(Locale.US, "%.2fx (-2.16 dBFS)", headroom) else "1.00x (Unity)",
                        )
                    }
                }
            }

            // Segment 1: Hardware / Framework Diagnostics
            Surface(
                shape = effectsSegmentedShape(1, 3),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                EffectCardBody {
                    Text(
                        text = "Framework Diagnostics",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    DiagRow("E-AC-3 JOC (Atmos) Decoder", if (diag.hasEac3JocDecoder) "Present" else "Missing")
                    DiagRow("E-AC-3 Decoder", if (diag.hasEac3Decoder) "Present" else "Missing")
                    DiagRow("AC-4 Decoder", if (diag.hasAc4Decoder) "Present" else "Missing")
                    DiagRow("Android Spatializer Available", if (diag.isSpatializerAvailable) "Yes" else "No")
                    DiagRow("Android Spatializer Enabled", if (diag.isSpatializerEnabled) "Yes" else "No")
                    DiagRow("OS Dolby Atmos Active", if (diag.isOsDolbyActive) "Yes" else "No")
                    DiagRow("Route Can Spatialize", if (diag.canCurrentRouteSpatialize) "Yes" else "No")
                }
            }

            // Segment 2: Re-scan button
            Surface(
                shape = effectsSegmentedShape(2, 3),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                EffectCardBody {
                    Text(
                        text = "Headroom Guard",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Applies 0.78x (-2.16 dBFS) headroom strictly to multichannel Dolby Atmos streams so OS Dolby DRC/EQ never clips 16-bit PCM. Stereo and USB Bit-Perfect keep 1.00x unity gain.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = { DolbyAtmosManager.refreshCapabilities() },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Re-scan Device & Route")
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
