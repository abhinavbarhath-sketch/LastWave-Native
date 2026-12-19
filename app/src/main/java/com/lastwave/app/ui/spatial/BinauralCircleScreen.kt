package com.lastwave.app.ui.spatial

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.spatial.CIRCLE_INSTRUMENTS
import com.lastwave.app.ui.common.ExpressiveHeader
import com.lastwave.app.ui.common.GlassHeaderLayout
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BinauralCircleScreen(
    onBack: () -> Unit,
    viewModel: BinauralCircleViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val spatial8d by viewModel.spatial8d.collectAsStateWithLifecycle()
    var activeTab by remember { mutableIntStateOf(0) } // 0 = Live 8D Music, 1 = Binaural Circle Demo

    var nowMs by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    var musicAzimuthDeg by remember { mutableFloatStateOf(viewModel.currentMusicAzimuthDeg()) }
    LaunchedEffect(state.playing, spatial8d.enabled, activeTab) {
        while ((activeTab == 0 && spatial8d.enabled) || (activeTab == 1 && state.playing)) {
            nowMs = android.os.SystemClock.elapsedRealtime()
            musicAzimuthDeg = viewModel.currentMusicAzimuthDeg()
            delay(33)
        }
    }

    GlassHeaderLayout(
        modifier = Modifier.fillMaxSize(),
        header = { headerModifier, headerBackdrop ->
            ExpressiveHeader(
                title = "8D & Binaural",
                onBack = onBack,
                backdrop = headerBackdrop,
                modifier = headerModifier,
            )
        },
    ) { topInset ->
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(top = topInset)
                .padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(8.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                FilterChip(
                    selected = activeTab == 0,
                    onClick = { activeTab = 0 },
                    label = { Text("8D Music") },
                    modifier = Modifier.weight(1f),
                )
                FilterChip(
                    selected = activeTab == 1,
                    onClick = { activeTab = 1 },
                    label = { Text("Binaural Demo") },
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(Modifier.height(16.dp))

            Box(
                modifier = Modifier.size(310.dp),
                contentAlignment = Alignment.Center,
            ) {
                val ringColor = MaterialTheme.colorScheme.primary
                val discColor = MaterialTheme.colorScheme.surfaceContainerLow
                val orbColor = MaterialTheme.colorScheme.tertiary
                val centerBg = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.14f)
                Canvas(Modifier.fillMaxSize()) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val radius = min(size.width, size.height) / 2f * 0.84f
                    drawCircle(color = discColor, radius = radius * 1.22f, center = Offset(cx, cy))
                    for (i in 6 downTo 1) {
                        drawCircle(
                            color = ringColor.copy(alpha = 0.05f),
                            radius = radius,
                            center = Offset(cx, cy),
                            style = Stroke(width = 6.dp.toPx() * i),
                        )
                    }
                    drawCircle(
                        color = ringColor.copy(alpha = 0.9f),
                        radius = radius,
                        center = Offset(cx, cy),
                        style = Stroke(width = 2.5.dp.toPx()),
                    )
                    fun screenPos(azimuthDeg: Double, atRadius: Float = radius): Offset {
                        val a = Math.toRadians(azimuthDeg) - PI / 2
                        return Offset(cx + atRadius * cos(a.toFloat()), cy + atRadius * sin(a.toFloat()))
                    }

                    if (activeTab == 0) {
                        if (spatial8d.enabled) {
                            val startDeg = musicAzimuthDeg - 65.0
                            drawArc(
                                color = ringColor.copy(alpha = 0.35f),
                                startAngle = (startDeg - 90.0).toFloat(),
                                sweepAngle = 65f,
                                useCenter = false,
                                topLeft = Offset(cx - radius, cy - radius),
                                size = Size(radius * 2, radius * 2),
                                style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round),
                            )
                            val pos = screenPos(musicAzimuthDeg.toDouble())
                            drawCircle(
                                color = orbColor.copy(alpha = 0.35f),
                                radius = 15.dp.toPx(),
                                center = pos,
                            )
                            drawCircle(
                                color = orbColor,
                                radius = 7.dp.toPx(),
                                center = pos,
                            )
                        }
                    } else {
                        if (state.malletEnabled) {
                            val startDeg = state.malletAzimuthDeg - 55.0
                            drawArc(
                                color = ringColor.copy(alpha = 0.30f),
                                startAngle = (startDeg - 90.0).toFloat(),
                                sweepAngle = 55f,
                                useCenter = false,
                                topLeft = Offset(cx - radius, cy - radius),
                                size = Size(radius * 2, radius * 2),
                                style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round),
                            )
                            val malletAge = (nowMs - state.malletHitAtMs) / 1000f
                            val malletPulse = if (state.playing) exp(-malletAge * 6f).coerceIn(0f, 1f) else 0f
                            val malletPos = screenPos(state.malletAzimuthDeg)
                            drawCircle(
                                color = orbColor.copy(alpha = 0.35f + 0.4f * malletPulse),
                                radius = (11f + 8f * malletPulse).dp.toPx(),
                                center = malletPos,
                            )
                            drawCircle(
                                color = orbColor,
                                radius = 5.5.dp.toPx(),
                                center = malletPos,
                            )
                        }
                        CIRCLE_INSTRUMENTS.forEachIndexed { index, instrument ->
                            val pos = screenPos(instrument.azimuthDeg)
                            val age = (nowMs - state.lastHitAtMs) / 1000f
                            val pulse = if (state.playing && state.activeInstrument == index) {
                                exp(-age * 5f).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                            drawCircle(
                                color = ringColor.copy(alpha = 0.16f + 0.5f * pulse),
                                radius = (10f + 13f * pulse).dp.toPx(),
                                center = pos,
                            )
                            drawCircle(
                                color = ringColor,
                                radius = (4.5f + 2.5f * pulse).dp.toPx(),
                                center = pos,
                            )
                        }
                    }

                    drawCircle(
                        color = centerBg,
                        radius = 27.dp.toPx(),
                        center = Offset(cx, cy),
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.Headphones,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(40.dp),
                )
                Text(
                    text = "FRONT",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
                Text(
                    text = "BACK",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }

            Spacer(Modifier.height(16.dp))

            if (activeTab == 0) {
                var speedHz by remember(spatial8d.speedHz) { mutableFloatStateOf(spatial8d.speedHz) }
                var intensity by remember(spatial8d.intensity) { mutableFloatStateOf(spatial8d.intensity) }
                var roomMix by remember(spatial8d.roomMix) { mutableFloatStateOf(spatial8d.roomMix) }
                var azimuthDeg by remember(spatial8d.azimuthDeg) { mutableFloatStateOf(spatial8d.azimuthDeg) }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Enable 8D on Music Playback",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "Applies real-time ITD/ILD binaural orbit and hall depth to all playing tracks (bypassed on raw direct routes).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = spatial8d.enabled,
                        onCheckedChange = { enabled -> viewModel.updateSpatial8d(enabled = enabled) },
                    )
                }

                if (spatial8d.enabled) {
                Spacer(Modifier.height(12.dp))

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    FilterChip(
                        selected = spatial8d.effectiveMode == 1,
                        onClick = {
                            viewModel.updateSpatial8d(enabled = true, mode = 1, azimuthDeg = azimuthDeg)
                        },
                        label = { Text("Orbit") },
                    )
                    FilterChip(
                        selected = spatial8d.effectiveMode == 2,
                        onClick = {
                            viewModel.updateSpatial8d(enabled = true, mode = 2, azimuthDeg = azimuthDeg)
                        },
                        label = { Text("Static position") },
                    )
                }

                if (spatial8d.effectiveMode == 2) {
                    Spacer(Modifier.height(12.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        listOf(
                            "Front" to 0f,
                            "Left" to -90f,
                            "Right" to 90f,
                            "Back" to 180f,
                        ).forEach { (label, presetAzimuth) ->
                            FilterChip(
                                selected = abs(azimuthDeg - presetAzimuth) < 2f,
                                onClick = {
                                    azimuthDeg = presetAzimuth
                                    viewModel.updateSpatial8d(enabled = true, mode = 2, azimuthDeg = presetAzimuth)
                                },
                                label = { Text(label) },
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Azimuth", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "${azimuthDeg.roundToInt()}°",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Slider(
                        value = azimuthDeg,
                        onValueChange = { v ->
                            azimuthDeg = v
                            viewModel.previewSpatial8d { it.copy(azimuthDeg = v) }
                        },
                        onValueChangeFinished = {
                            viewModel.updateSpatial8d(enabled = true, mode = 2, azimuthDeg = azimuthDeg)
                        },
                        valueRange = -180f..180f,
                    )
                } else {
                Spacer(Modifier.height(12.dp))

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    listOf(
                        Triple("Gentle", 0.08f, 0.55f to 0.20f),
                        Triple("Classic 8D", 0.15f, 0.80f to 0.35f),
                        Triple("Hypnotic", 0.30f, 0.95f to 0.50f),
                    ).forEach { (label, pSpeed, pDepth) ->
                        val (pIntensity, pRoom) = pDepth
                        val selected = spatial8d.enabled &&
                            abs(speedHz - pSpeed) < 0.015f &&
                            abs(intensity - pIntensity) < 0.05f &&
                            abs(roomMix - pRoom) < 0.05f
                        FilterChip(
                            selected = selected,
                            onClick = {
                                speedHz = pSpeed
                                intensity = pIntensity
                                roomMix = pRoom
                                viewModel.updateSpatial8d(
                                    enabled = true,
                                    speedHz = pSpeed,
                                    intensity = pIntensity,
                                    roomMix = pRoom,
                                )
                            },
                            label = { Text(label) },
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Orbit Speed", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        String.format(Locale.US, "%.1fs / orbit", 1f / speedHz.coerceAtLeast(0.02f)),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Slider(
                    value = speedHz,
                    onValueChange = { v ->
                        speedHz = v
                        viewModel.previewSpatial8d { it.copy(speedHz = v) }
                    },
                    onValueChangeFinished = {
                        viewModel.updateSpatial8d(speedHz = speedHz, intensity = intensity, roomMix = roomMix)
                    },
                    valueRange = 0.05f..0.50f,
                )
                }

                Spacer(Modifier.height(12.dp))

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Spatial Depth", style = MaterialTheme.typography.bodyMedium)
                    Text("${(intensity * 100f).roundToInt()}%", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
                Slider(
                    value = intensity,
                    onValueChange = { v ->
                        intensity = v
                        viewModel.previewSpatial8d { it.copy(intensity = v) }
                    },
                    onValueChangeFinished = {
                        viewModel.updateSpatial8d(speedHz = speedHz, intensity = intensity, roomMix = roomMix)
                    },
                    valueRange = 0.15f..1.0f,
                )

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Hall Ambience", style = MaterialTheme.typography.bodyMedium)
                    Text("${(roomMix * 100f).roundToInt()}%", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
                Slider(
                    value = roomMix,
                    onValueChange = { v ->
                        roomMix = v
                        viewModel.previewSpatial8d { it.copy(roomMix = v) }
                    },
                    onValueChangeFinished = {
                        viewModel.updateSpatial8d(speedHz = speedHz, intensity = intensity, roomMix = roomMix)
                    },
                    valueRange = 0.0f..1.0f,
                )

                Spacer(Modifier.height(8.dp))
                TextButton(onClick = { viewModel.resetSpatial8d() }) {
                    Text("Reset 8D Settings to Default")
                }
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    FilledTonalButton(onClick = viewModel::toggle) {
                        Icon(
                            imageVector = if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = if (state.playing) "Pause demo" else "Play demo",
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Orbiting mallet",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Switch(
                            checked = state.malletEnabled,
                            onCheckedChange = viewModel::setMalletEnabled,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))
                Text(
                    text = "Put headphones on. Seven instruments play from around you — each light is where its sound sits. The bright dot is the mallet circling your head: follow it with your ears, eyes closed works best.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Spacer(Modifier.height(16.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    CIRCLE_INSTRUMENTS.forEach { instrument ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(8.dp)
                                    .background(MaterialTheme.colorScheme.primary, CircleShape)
                            )
                            Text(
                                text = instrument.name,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 6.dp),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}
