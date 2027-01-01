@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.lastwave.app.ui.effects

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.playback.oneplus.OneplusBudsClient
import com.lastwave.app.playback.oneplus.OneplusBudsState
import com.lastwave.app.playback.oneplus.OneplusConnection
import com.lastwave.app.playback.oneplus.OneplusNoiseKind
import com.lastwave.app.playback.oneplus.ancStrengthOptions
import com.lastwave.app.playback.oneplus.kindForIndex
import com.lastwave.app.playback.oneplus.kinds

/** Product ids PairFree users have actually run against real buds; everything else is catalog-derived. */
private val HardwareTestedProductIds = setOf("065414", "064414", "066814", "068010")

/**
 * OnePlus / OPPO buds control (HeyMelody protocol over RFCOMM): battery, noise mode, the
 * buds' own EQ presets and game mode. Self-contained: it finds the bonded buds by name,
 * opens the channel while this screen is shown, and closes it on exit.
 */
@Composable
fun OneplusBudsScreen(
    onNavigateUp: () -> Unit,
    onOpenAudioSettings: () -> Unit,
) {
    val context = LocalContext.current
    var permissionGranted by remember { mutableStateOf(OneplusBudsClient.hasConnectPermission(context)) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var attempt by remember { mutableIntStateOf(0) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> permissionGranted = granted }

    val bonded = remember(permissionGranted, refreshKey) {
        if (permissionGranted) {
            runCatching { OneplusBudsClient.supportedBonded(context) }.getOrNull()
        } else {
            null
        }
    }

    val client = remember(bonded?.first, attempt) {
        bonded?.let { (device, model) -> OneplusBudsClient(device, model) }
    }
    DisposableEffect(client) {
        client?.start()
        onDispose { client?.close() }
    }
    val fallbackState = remember { kotlinx.coroutines.flow.MutableStateFlow(OneplusBudsState()) }
    val state by (client?.state ?: fallbackState).collectAsStateWithLifecycle()

    // Buds-side settings sit outside the phone DSP chain, so the bit-perfect lock does not apply here.
    EffectsBitPerfectLockScaffold(
        title = "OnePlus Buds",
        subtitle = state.model?.name ?: "OPPO Enco",
        isLockedByBitPerfect = false,
        onNavigateUp = onNavigateUp,
        onOpenAudioSettings = onOpenAudioSettings,
    ) { innerPadding, _ ->
        val model = state.model
        val connected = state.connection == OneplusConnection.CONNECTED
        val currentKind = model?.kindForIndex(state.noiseIndex)
        val strengths = if (currentKind == OneplusNoiseKind.ANC) {
            model?.ancStrengthOptions().orEmpty()
        } else {
            emptyList()
        }
        val sectionCount = 1 + // status
            (if (bonded != null) 1 else 0) + // battery
            (if (!model?.noise.isNullOrEmpty()) 1 else 0) +
            (if (!model?.presets.isNullOrEmpty()) 1 else 0) +
            (if (model?.gameMode == true) 1 else 0) +
            1 // note
        var section = 0

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .padding(bottom = innerPadding.calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(EffectsSegmentedGap),
        ) {
            // Status / permission / pairing
            Surface(shape = effectsSegmentedShape(section++, sectionCount), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = when {
                            !permissionGranted -> "Bluetooth permission needed"
                            bonded == null -> "No supported buds paired"
                            state.connection == OneplusConnection.CONNECTING -> "Connecting…"
                            state.connection == OneplusConnection.FAILED -> "Couldn't connect"
                            else -> model?.name ?: "Connected"
                        },
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    )
                    when {
                        !permissionGranted -> {
                            Text(
                                "LastWave needs nearby-devices access to talk to your OnePlus/OPPO buds. It never scans — only your paired buds are used.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                Button(onClick = {
                                    permissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                                }) { Text("Allow nearby devices") }
                            }
                        }
                        bonded == null -> {
                            Text(
                                "Pair your OnePlus Buds, Nord Buds or OPPO Enco buds in Android Bluetooth settings first, then check again.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = {
                                    context.startActivity(
                                        Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }) { Text("Open Bluetooth settings") }
                                TextButton(onClick = { refreshKey++ }) { Text("Check again") }
                            }
                        }
                        state.connection == OneplusConnection.CONNECTING -> {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text("Talking to ${model?.name} over its control channel…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        state.connection == OneplusConnection.FAILED -> {
                            Text(
                                state.errorMessage ?: "Connection failed",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                            Text(
                                "Make sure the buds are on and nearby, and close HeyMelody or the vendor app — only one app can hold the connection at a time.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Button(onClick = { attempt++ }) { Text("Retry") }
                        }
                        else -> {
                            val tested = state.productId in HardwareTestedProductIds
                            Text(
                                buildString {
                                    append(model?.brand ?: "OnePlus/OPPO")
                                    state.productId?.let { append(" · product $it") }
                                    append(
                                        if (tested) " · tested on real buds in PairFree"
                                        else " · catalog support, not yet tested on this model"
                                    )
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (bonded != null) {
                Surface(shape = effectsSegmentedShape(section++, sectionCount), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Battery", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                        ) {
                            BatteryCell("Left", state.batteryLeft?.percent, state.batteryLeft?.charging == true)
                            BatteryCell("Right", state.batteryRight?.percent, state.batteryRight?.charging == true)
                            BatteryCell("Case", state.batteryCase?.percent, state.batteryCase?.charging == true)
                        }
                    }
                }
            }

            if (!model?.noise.isNullOrEmpty()) {
                Surface(shape = effectsSegmentedShape(section++, sectionCount), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Noise control", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            for (kind in model!!.kinds()) {
                                FilterChip(
                                    selected = currentKind == kind,
                                    enabled = connected,
                                    onClick = { client?.setNoiseKind(kind) },
                                    label = { Text(kind.label()) },
                                )
                            }
                        }
                        if (strengths.isNotEmpty()) {
                            Text("Strength", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                for ((index, type) in strengths) {
                                    FilterChip(
                                        selected = state.noiseIndex == index,
                                        enabled = connected,
                                        onClick = { client?.setNoiseIndex(index) },
                                        label = { Text(type.replaceFirstChar { it.uppercase() }) },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (!model?.presets.isNullOrEmpty()) {
                Surface(shape = effectsSegmentedShape(section++, sectionCount), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Buds equalizer", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                        Text(
                            "Presets stored on the buds themselves, separate from LastWave's EQ above.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            for (preset in model!!.presets) {
                                FilterChip(
                                    selected = state.presetIndex == preset.index,
                                    enabled = connected,
                                    onClick = { client?.setPreset(preset.index) },
                                    label = { Text(preset.name) },
                                )
                            }
                        }
                    }
                }
            }

            if (model?.gameMode == true) {
                Surface(shape = effectsSegmentedShape(section++, sectionCount), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Game mode", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                            Text(
                                "Low-latency mode on the buds, as reported by the buds themselves.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        ExpressiveSwitch(
                            checked = state.gameMode == true,
                            onCheckedChange = { on -> client?.setGameMode(on) },
                            enabled = connected && state.gameMode != null,
                        )
                    }
                }
            }

            Surface(shape = effectsSegmentedShape(section, sectionCount), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Audio already plays over normal Bluetooth (LDAC where the buds offer it). This screen only opens the buds' own control channel while it's shown — close HeyMelody first if it holds the buds, and expect a short delay while the buds answer each setting.",
                    modifier = Modifier.padding(20.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun BatteryCell(label: String, percent: Int?, charging: Boolean) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(modifier = Modifier.size(68.dp), contentAlignment = Alignment.Center) {
            if (percent != null) {
                CircularProgressIndicator(
                    progress = { percent / 100f },
                    modifier = Modifier.fillMaxSize(),
                    strokeWidth = 6.dp,
                    color = if (percent <= 20) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
            } else {
                CircularProgressIndicator(
                    progress = { 0f },
                    modifier = Modifier.fillMaxSize(),
                    strokeWidth = 6.dp,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
            }
            Text(
                text = percent?.let { "$it%" } ?: "--",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            if (charging) {
                Icon(Icons.Rounded.Bolt, contentDescription = "Charging", modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
            }
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun OneplusNoiseKind.label(): String = when (this) {
    OneplusNoiseKind.OFF -> "Off"
    OneplusNoiseKind.ANC -> "ANC"
    OneplusNoiseKind.AUTO -> "Auto"
    OneplusNoiseKind.TRANSPARENCY -> "Transparency"
}
