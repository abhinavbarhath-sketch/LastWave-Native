package com.lastwave.app.ui.dsp

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.dsp.DspNodeId
import com.lastwave.app.playback.NativeAudioEngine
import kotlinx.coroutines.delay
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DspChainScreen(
    onBack: () -> Unit,
    viewModel: DspChainViewModel = hiltViewModel(),
) {
    val preset by viewModel.preset.collectAsStateWithLifecycle()
    val activeLayers by viewModel.activeLayers.collectAsStateWithLifecycle()
    val liveprogSliders by viewModel.liveprogSliders.collectAsStateWithLifecycle()
    val liveprogError by viewModel.liveprogError.collectAsStateWithLifecycle()
    val jsonStatus by viewModel.jsonStatus.collectAsStateWithLifecycle()

    var telemetry by remember { mutableStateOf<FloatArray?>(null) }
    LaunchedEffect(Unit) {
        val buf = FloatArray(NativeAudioEngine.GRAPH_TELEMETRY_FLOAT_COUNT)
        while (true) {
            if (viewModel.readGraphTelemetry(buf)) telemetry = buf.copyOf()
            delay(300)
        }
    }

    var liveprogCode by remember {
        mutableStateOf(
            "@slider1:Drive=1.0,0.2,3.0,0.05\n@sample\nspl0 = tanh(spl0 * slider1);\nspl1 = tanh(spl1 * slider1);",
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("DSP Signal Graph") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::undo, enabled = viewModel.canUndo()) {
                        Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Undo")
                    }
                    IconButton(onClick = viewModel::redo, enabled = viewModel.canRedo()) {
                        Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = "Redo")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                telemetry?.let { gt ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(
                                text = if (gt[7] >= 0.5f) {
                                    "Bit-Perfect Active — Graph Bypassed"
                                } else {
                                    String.format(
                                        Locale.US,
                                        "Latency: %.2f ms (%d smp) • CPU: %.1f%% • GR: %.1f dB • NaN: %d",
                                        gt[1], gt[0].toInt(), gt[2], gt[5], gt[6].toInt(),
                                    )
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                    }
                }
            }

            if (activeLayers.isNotEmpty()) {
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Active Auto-DSP Layers", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            activeLayers.forEach { layer ->
                                Text("• ${layer.ruleName}: ${layer.reason}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }

            itemsIndexed(preset.nodes, key = { _, item -> item.id.name }) { index, node ->
                val cpuUs = telemetry?.getOrNull(8 + node.id.nativeId * 2) ?: 0f
                val latSmp = telemetry?.getOrNull(8 + node.id.nativeId * 2 + 1)?.toInt() ?: 0
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(node.id.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                text = String.format(Locale.US, "%.0f µs • %d smp", cpuUs, latSmp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { viewModel.moveNode(index, index - 1) }, enabled = index > 0) {
                            Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up")
                        }
                        IconButton(
                            onClick = { viewModel.moveNode(index, index + 1) },
                            enabled = index < preset.nodes.lastIndex,
                        ) {
                            Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move down")
                        }
                        Switch(
                            checked = node.enabled,
                            onCheckedChange = { viewModel.toggleNode(node.id) },
                        )
                    }
                }
            }

            item {
                Spacer(Modifier.height(8.dp))
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Liveprog (EEL2) Script", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        OutlinedTextField(
                            value = liveprogCode,
                            onValueChange = { liveprogCode = it },
                            modifier = Modifier.fillMaxWidth(),
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            minLines = 4,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { viewModel.compileLiveprog(liveprogCode) }) {
                                Text("Compile & Hot-Swap")
                            }
                            TextButton(onClick = { viewModel.savePreset("Custom Chain") }) {
                                Text("Save Preset")
                            }
                        }
                        liveprogError?.let { err ->
                            Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                        liveprogSliders.forEachIndexed { idx, s ->
                            Text("${s.name}: ${String.format(Locale.US, "%.2f", s.value)}", style = MaterialTheme.typography.labelMedium)
                            Slider(
                                value = s.value.coerceIn(s.min, s.max.coerceAtLeast(s.min + 0.01f)),
                                onValueChange = { v -> viewModel.setLiveprogSlider(idx, v) },
                                valueRange = s.min..s.max.coerceAtLeast(s.min + 0.01f),
                            )
                        }
                        jsonStatus?.let { msg ->
                            Text(msg, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
