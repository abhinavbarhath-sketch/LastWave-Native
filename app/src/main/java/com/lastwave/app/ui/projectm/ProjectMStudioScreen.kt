@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.lastwave.app.ui.projectm

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.playback.MusicPlayer
import com.lastwave.app.ui.carpelines.effects.BetterLyricsAmbientBackground
import com.lastwave.app.ui.carpelines.effects.BetterLyricsAmbientStyle
import com.lastwave.app.ui.carpelines.effects.BetterLyricsSpectrumOverlay
import com.lastwave.app.ui.carpelines.effects.CarpeLinesSpectrumEngine
import com.lastwave.app.ui.carpelines.effects.SPECTRUM_BAR_COUNTS
import com.lastwave.app.ui.carpelines.effects.SpectrumPlacement
import com.lastwave.app.ui.carpelines.effects.SpectrumStyle
import com.lastwave.app.ui.carpelines.effects.isAmbientShaderSupported
import com.lastwave.app.ui.carpelines.lyrics.ArtworkPalette
import com.lastwave.app.ui.carpelines.lyrics.CarpeLinesFxPrefs
import com.lastwave.app.ui.carpelines.lyrics.rememberCarpeLinesFxInPlayer
import com.lastwave.app.ui.carpelines.lyrics.rememberCarpeLinesKeepScreenOn
import com.lastwave.app.ui.carpelines.lyrics.rememberLyricsDisplaySettings
import com.lastwave.app.ui.carpelines.lyrics.resetLyricsDisplayPreferences
import com.lastwave.app.ui.common.GroupGap
import com.lastwave.app.ui.common.GroupPosition
import com.lastwave.app.ui.common.groupShape
import com.lastwave.app.ui.theme.LocalIsDarkTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.roundToInt

@HiltViewModel
class CarpeLinesFxViewModel @Inject constructor(
    val musicPlayer: MusicPlayer,
) : ViewModel()

/**
 * Native LastWave-styled studio for CarpeLines Ambient Shaders & Live FFT Spectrum (GPL-3.0).
 * Uses [MaterialTheme.colorScheme] tokens, [groupShape] / [GroupGap] lists, and
 * [LocalIsDarkTheme] so it blends seamlessly with both dark and light themes.
 */
@Composable
fun ProjectMStudioScreen(
    modifier: Modifier = Modifier,
    viewModel: CarpeLinesFxViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isDark = LocalIsDarkTheme.current
    val playbackState by viewModel.musicPlayer.state.collectAsStateWithLifecycle()
    val track = playbackState.current
    val isPlaying = playbackState.isPlaying
    val settings = rememberLyricsDisplaySettings()
    val fxInPlayer = rememberCarpeLinesFxInPlayer()
    val keepScreenOn = rememberCarpeLinesKeepScreenOn()
    val accent = MaterialTheme.colorScheme.primary
    val shaderSupported = isAmbientShaderSupported
    var statusMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(settings.spectrumSensitivity) {
        CarpeLinesSpectrumEngine.sensitivity = settings.spectrumSensitivity
    }
    DisposableEffect(settings.spectrumEnabled) {
        CarpeLinesSpectrumEngine.setSourceActive("carpelines_fx_preview", settings.spectrumEnabled)
        onDispose { CarpeLinesSpectrumEngine.setSourceActive("carpelines_fx_preview", false) }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        statusMessage?.let { msg ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth().clickable { statusMessage = null },
            ) {
                Text(
                    text = msg,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(216.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            BetterLyricsAmbientBackground(
                style = settings.ambientStyle,
                albumArtModel = track?.artworkUrl,
                colorScheme = MaterialTheme.colorScheme,
                isPlaying = isPlaying,
                modifier = Modifier.fillMaxSize(),
                palette = ArtworkPalette(dominant = accent, vibrant = accent, seed = accent, isLight = !isDark),
            )
            if (settings.spectrumEnabled) {
                BetterLyricsSpectrumOverlay(
                    frameFlow = CarpeLinesSpectrumEngine.frame,
                    style = settings.spectrumStyle,
                    placement = settings.spectrumPlacement,
                    barCount = settings.spectrumBarCount,
                    opacity = settings.spectrumOpacity,
                    glowEnabled = settings.spectrumGlowEnabled,
                    breathingEnabled = settings.spectrumBreathingEnabled,
                    color = accent,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Column(
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = track?.title?.ifBlank { "Ambient Preview" } ?: "Ambient Preview",
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                )
                if (settings.spectrumEnabled && !isPlaying) {
                    Text(
                        text = "Play music to drive the live FFT spectrum",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        GroupedSection("Ambient Backdrop") {
            StudioToggleRow("Use in Full Player", "Enable ambient shader & spectrum behind controls", fxInPlayer) { on ->
                scope.launch { CarpeLinesFxPrefs.setFxInPlayer(context, on) }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BetterLyricsAmbientStyle.entries.forEach { st ->
                    val needsApi33 = (st == BetterLyricsAmbientStyle.RAINDROP || st == BetterLyricsAmbientStyle.SNOW) && !shaderSupported
                    val label = st.name.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() } +
                        if (needsApi33) " (API 33+)" else ""
                    FilterChip(
                        selected = settings.ambientStyle == st,
                        onClick = { scope.launch { CarpeLinesFxPrefs.setAmbientStyle(context, st) } },
                        label = { Text(label) },
                    )
                }
            }
        }

        GroupedSection("Audio Spectrum") {
            StudioToggleRow("Live spectrum overlay", "Real 256-pt FFT tapped from playback PCM", settings.spectrumEnabled) { on ->
                scope.launch { CarpeLinesFxPrefs.setSpectrumEnabled(context, on) }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SpectrumStyle.entries.forEach { st ->
                    FilterChip(
                        selected = settings.spectrumStyle == st,
                        onClick = { scope.launch { CarpeLinesFxPrefs.setSpectrumStyle(context, st) } },
                        label = { Text(st.name.lowercase().replaceFirstChar { it.uppercase() }) },
                    )
                }
                listOf(SpectrumPlacement.BOTTOM, SpectrumPlacement.TOP).forEach { pl ->
                    FilterChip(
                        selected = settings.spectrumPlacement == pl,
                        onClick = { scope.launch { CarpeLinesFxPrefs.setSpectrumPlacement(context, pl) } },
                        label = { Text(pl.name.lowercase().replaceFirstChar { it.uppercase() }) },
                    )
                }
                SPECTRUM_BAR_COUNTS.forEach { count ->
                    FilterChip(
                        selected = settings.spectrumBarCount == count,
                        onClick = { scope.launch { CarpeLinesFxPrefs.setSpectrumBarCount(context, count) } },
                        label = { Text("$count bars") },
                    )
                }
            }
            StudioSliderRow("Sensitivity", "${(settings.spectrumSensitivity * 100).roundToInt()}%", settings.spectrumSensitivity, 0.4f..2.5f) {
                scope.launch { CarpeLinesFxPrefs.setSpectrumSensitivity(context, it) }
            }
            StudioSliderRow("Opacity", "${(settings.spectrumOpacity * 100).roundToInt()}%", settings.spectrumOpacity, 0.2f..1f) {
                scope.launch { CarpeLinesFxPrefs.setSpectrumOpacity(context, it) }
            }
            StudioToggleRow("Glow halo", "Soft bloom around spectrum curve or bars", settings.spectrumGlowEnabled) { on ->
                scope.launch { CarpeLinesFxPrefs.setSpectrumGlow(context, on) }
            }
            StudioToggleRow("Bass breathing", "Scale subtly with low-end energy", settings.spectrumBreathingEnabled) { on ->
                scope.launch { CarpeLinesFxPrefs.setSpectrumBreathing(context, on) }
            }
        }

        GroupedSection("Lyrics Display") {
            StudioToggleRow("Keep screen on", "Stay awake while reading lyrics", keepScreenOn) { on ->
                scope.launch { CarpeLinesFxPrefs.setKeepScreenOn(context, on) }
            }
            StudioToggleRow("Auto-hide chrome", "Hide player chrome after delay during playback", settings.immersiveLyricsEnabled) { on ->
                scope.launch { CarpeLinesFxPrefs.setImmersiveChromeAutoHide(context, on) }
            }
            OutlinedButton(
                onClick = {
                    scope.launch {
                        resetLyricsDisplayPreferences(context)
                        CarpeLinesFxPrefs.setFxInPlayer(context, false)
                        CarpeLinesFxPrefs.setKeepScreenOn(context, false)
                        statusMessage = "Reset CarpeLines FX preferences"
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Reset all FX preferences") }
        }
    }
}

@Composable
private fun GroupedSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(GroupGap)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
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
private fun StudioToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun StudioSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
            Text(valueText, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary)
        }
        Slider(value = value, onValueChange = onValueChange, valueRange = range)
    }
}
