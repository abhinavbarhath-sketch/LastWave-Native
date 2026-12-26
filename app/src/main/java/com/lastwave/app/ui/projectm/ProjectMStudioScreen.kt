@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.lastwave.app.ui.projectm

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.lastwave.app.R
import com.lastwave.app.ui.carpelines.card.LyricsCardConfig
import com.lastwave.app.ui.carpelines.card.LyricsCardData
import com.lastwave.app.ui.carpelines.card.LyricsCardExporter
import com.lastwave.app.ui.carpelines.card.LyricsCardFont
import com.lastwave.app.ui.carpelines.card.LyricsCardGroup
import com.lastwave.app.ui.carpelines.card.LyricsCardLine
import com.lastwave.app.ui.carpelines.card.LyricsCardStyle
import com.lastwave.app.ui.carpelines.card.LyricsCardStyleStore
import com.lastwave.app.ui.carpelines.card.ScaledLyricsCard
import com.lastwave.app.ui.carpelines.effects.BetterLyricsAmbientBackground
import com.lastwave.app.ui.carpelines.effects.BetterLyricsAmbientStyle
import com.lastwave.app.ui.carpelines.effects.BetterLyricsSpectrumOverlay
import com.lastwave.app.ui.carpelines.effects.CarpeLinesSpectrumEngine
import com.lastwave.app.ui.carpelines.effects.SPECTRUM_BAR_COUNTS
import com.lastwave.app.ui.carpelines.effects.SpectrumPlacement
import com.lastwave.app.ui.carpelines.effects.SpectrumStyle
import com.lastwave.app.ui.carpelines.effects.isAmbientShaderSupported
import com.lastwave.app.ui.carpelines.floatinglyrics.LastWaveFloatingLyricsService
import com.lastwave.app.ui.carpelines.lyrics.ArtworkPalette
import com.lastwave.app.ui.carpelines.lyrics.CarpeLinesFxPrefs
import com.lastwave.app.ui.carpelines.lyrics.LyricsOffsetStore
import com.lastwave.app.ui.carpelines.lyrics.rememberCarpeLinesFxInPlayer
import com.lastwave.app.ui.carpelines.lyrics.rememberCarpeLinesKeepScreenOn
import com.lastwave.app.ui.carpelines.lyrics.rememberLyricsDisplaySettings
import com.lastwave.app.ui.carpelines.lyrics.resetLyricsDisplayPreferences
import com.lastwave.app.ui.common.GroupGap
import com.lastwave.app.ui.common.GroupPosition
import com.lastwave.app.ui.common.groupShape
import com.lastwave.app.ui.theme.LocalIsDarkTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.neerdael.projectm.core.ProjectMJNI
import nl.neerdael.projectm.core.VisualizerRenderer
import nl.neerdael.projectm.core.VisualizerView
import kotlin.math.roundToInt

private enum class OssStudioTab(val label: String) {
    PROJECTM("ProjectM"),
    CARPELINES_FX("Ambient & FFT"),
    CARPELINES_CARDS("Lyric Cards"),
    FLOATING_LYRICS("Floating"),
}

/**
 * Native LastWave-styled studio for the two ported open-source engines:
 * - **johnneerdael/ProjectM-Android** (`libprojectM` ES 3.0, LGPL-2.1)
 * - **jayfunc/CarpeLines** (`LyricsCard*`, `BetterLyrics*`, `FloatingLyricsOverlay`, GPL-3.0)
 *
 * Uses [MaterialTheme.colorScheme] tokens, [groupShape] / [GroupGap] lists, and
 * [LocalIsDarkTheme] throughout per DESIGN.md.
 */
@Composable
fun ProjectMStudioScreen(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { ProjectMBridge.init(context) }

    val state by ProjectMBridge.state.collectAsStateWithLifecycle()
    var activeTab by remember { mutableStateOf(OssStudioTab.PROJECTM) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        PrimaryScrollableTabRow(
            selectedTabIndex = activeTab.ordinal,
            edgePadding = 16.dp,
            containerColor = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.primary,
            modifier = Modifier.fillMaxWidth(),
        ) {
            OssStudioTab.entries.forEach { tab ->
                Tab(
                    selected = activeTab == tab,
                    onClick = { activeTab = tab },
                    text = { Text(tab.label, maxLines = 1, style = MaterialTheme.typography.labelLarge) },
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (activeTab) {
                OssStudioTab.PROJECTM -> ProjectMTabContent(state, onStatus = { statusMessage = it })
                OssStudioTab.CARPELINES_FX -> CarpeLinesFxTabContent(state, onStatus = { statusMessage = it })
                OssStudioTab.CARPELINES_CARDS -> CarpeLinesCardsTabContent(state, onStatus = { statusMessage = it })
                OssStudioTab.FLOATING_LYRICS -> FloatingLyricsTabContent(state, onStatus = { statusMessage = it })
            }
            statusMessage?.let { msg ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ProjectMTabContent(
    state: ProjectMStudioState,
    onStatus: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val gles3Supported = remember(context) { ProjectMBridge.isGles3Supported(context) }
    var customDirDraft by remember(state.customPackPath) { mutableStateOf(state.customPackPath.orEmpty()) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(248.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        if (!gles3Supported) {
            Text(
                text = "OpenGL ES 3.0 is required for libprojectM",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
            )
        } else if (ProjectMBridge.isOtherSurfaceActive("projectm_studio")) {
            Text(
                text = "libprojectM is already active on another surface (Player or Wallpaper).",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
            )
        } else {
            ProjectMVisualizerSurface(
                frameDivisor = state.frameDivisor,
                sourceId = "projectm_studio",
                modifier = Modifier.fillMaxSize(),
            )
        }

        Surface(
            color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.6f),
            shape = RoundedCornerShape(999.dp),
            modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
        ) {
            val fpsText = if (state.currentFps > 0f) " · ${state.currentFps.roundToInt()} FPS" else ""
            Text(
                text = (state.currentPresetName.ifBlank { "libprojectM" }) + fpsText,
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }

    GroupedSection("Presets") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(onClick = { ProjectMBridge.previousPreset(false) }, modifier = Modifier.weight(1f)) { Text("Prev") }
            Button(onClick = { ProjectMBridge.randomPreset(false) }, modifier = Modifier.weight(1f)) { Text("Shuffle") }
            OutlinedButton(onClick = { ProjectMBridge.nextPreset(false) }, modifier = Modifier.weight(1f)) { Text("Next") }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("all" to "All", "chill" to "Chill", "normal" to "Normal", "intense" to "Intense").forEach { (id, label) ->
                FilterChip(
                    selected = state.category == id,
                    onClick = { ProjectMBridge.setCategory(id) },
                    label = { Text(label) },
                )
            }
        }
    }

    GroupedSection("Playback & Engine") {
        StudioToggleRow("Use in Full Player", "Replace player backdrop with libprojectM", state.enabledInPlayer) { on ->
            ProjectMBridge.setEnabledInPlayer(on)
            if (on) scope.launch { CarpeLinesFxPrefs.setFxInPlayer(context, false) }
        }
        StudioToggleRow("Auto-change presets", "Blend automatically to the next preset", state.autoChange, ProjectMBridge::setAutoChange)
        StudioToggleRow("Beat cuts", "Hard-cut on strong beats", state.beatCuts, ProjectMBridge::setBeatCuts)
        StudioToggleRow("Half frame rate", "Render every 2nd vsync to save battery", state.frameDivisor > 1) { eco ->
            ProjectMBridge.setFrameDivisor(if (eco) 2 else 1)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                ProjectMJNI.TRANSITION_AUTO to "Auto Blend",
                ProjectMJNI.TRANSITION_LIGHTWEIGHT to "Lightweight",
                ProjectMJNI.TRANSITION_CLASSIC to "Classic",
            ).forEach { (mode, label) ->
                FilterChip(
                    selected = state.transitionMode == mode,
                    onClick = { ProjectMBridge.setTransitionMode(mode) },
                    label = { Text(label) },
                )
            }
        }
        StudioSliderRow("Preset duration", "${state.presetDurationSec}s", state.presetDurationSec.toFloat(), 5f..120f) {
            ProjectMBridge.setPresetDuration(it.roundToInt())
        }
        StudioSliderRow("Blend duration", "${state.softCutDurationSec}s", state.softCutDurationSec.toFloat(), 1f..15f) {
            ProjectMBridge.setSoftCutDuration(it.roundToInt())
        }
        Button(
            onClick = {
                val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
                    putExtra(
                        WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                        ComponentName(context, ProjectMWallpaperService::class.java),
                    )
                }
                runCatching { context.startActivity(intent) }
                    .onFailure { onStatus("Live wallpaper picker unavailable on this device") }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Set as Live Wallpaper") }
    }

    GroupedSection("Custom Preset Pack") {
        Text(
            "20 texture-free MilkDrop presets bundled. Point to a folder with presets.idx and .milk files to load more.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = customDirDraft,
            onValueChange = { customDirDraft = it },
            label = { Text("Folder path") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    ProjectMBridge.setCustomPackPath(customDirDraft)
                    ProjectMBridge.setCategory(if (customDirDraft.isBlank()) "all" else "custom")
                    onStatus(if (customDirDraft.isBlank()) "Using bundled starter presets" else "Indexing custom pack")
                },
                modifier = Modifier.weight(1f),
            ) { Text("Apply") }
            OutlinedButton(
                onClick = {
                    customDirDraft = ""
                    ProjectMBridge.setCustomPackPath(null)
                    ProjectMBridge.setCategory("all")
                    onStatus("Reset to bundled starter presets")
                },
            ) { Text("Reset") }
        }
    }
}

@Composable
private fun CarpeLinesFxTabContent(
    state: ProjectMStudioState,
    onStatus: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isDark = LocalIsDarkTheme.current
    val settings = rememberLyricsDisplaySettings()
    val fxInPlayer = rememberCarpeLinesFxInPlayer()
    val keepScreenOn = rememberCarpeLinesKeepScreenOn()
    val trackKey = remember(state.trackTitle, state.trackArtist) {
        LyricsOffsetStore.trackKey(state.trackTitle, state.trackArtist)
    }
    val offsetMs by remember(trackKey, context) {
        LyricsOffsetStore.offset(context, trackKey)
    }.collectAsStateWithLifecycle(initialValue = 0)
    val accent = state.albumPrimaryArgb?.let { Color(it) } ?: MaterialTheme.colorScheme.primary
    val shaderSupported = isAmbientShaderSupported

    LaunchedEffect(settings.spectrumSensitivity) {
        CarpeLinesSpectrumEngine.sensitivity = settings.spectrumSensitivity
    }
    DisposableEffect(settings.spectrumEnabled) {
        CarpeLinesSpectrumEngine.setSourceActive("carpelines_fx_preview", settings.spectrumEnabled)
        onDispose { CarpeLinesSpectrumEngine.setSourceActive("carpelines_fx_preview", false) }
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
            albumArtModel = state.artworkUrl,
            colorScheme = MaterialTheme.colorScheme,
            isPlaying = state.isPlaying,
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
                text = state.activeLyricLine.ifBlank { state.trackTitle.ifBlank { "Ambient Preview" } },
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            if (settings.spectrumEnabled && !state.isPlaying) {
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
            scope.launch {
                CarpeLinesFxPrefs.setFxInPlayer(context, on)
                if (on) ProjectMBridge.setEnabledInPlayer(false)
            }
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

    GroupedSection("Lyrics & Timing") {
        StudioToggleRow("Keep screen on", "Stay awake while reading lyrics", keepScreenOn) { on ->
            scope.launch { CarpeLinesFxPrefs.setKeepScreenOn(context, on) }
        }
        StudioToggleRow("Auto-hide chrome", "Hide player chrome after delay during playback", settings.immersiveLyricsEnabled) { on ->
            scope.launch { CarpeLinesFxPrefs.setImmersiveChromeAutoHide(context, on) }
        }
        StudioSliderRow(
            label = "Track offset",
            valueText = "$offsetMs ms",
            value = offsetMs.toFloat(),
            range = (-LyricsOffsetStore.MAX_OFFSET_MS).toFloat()..LyricsOffsetStore.MAX_OFFSET_MS.toFloat(),
        ) { raw ->
            val snapped = (raw / LyricsOffsetStore.STEP_MS).roundToInt() * LyricsOffsetStore.STEP_MS
            scope.launch { LyricsOffsetStore.set(context, trackKey, snapped) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { scope.launch { LyricsOffsetStore.clear(context, trackKey); onStatus("Cleared track offset") } },
                modifier = Modifier.weight(1f),
            ) { Text("Reset offset") }
            OutlinedButton(
                onClick = {
                    scope.launch {
                        resetLyricsDisplayPreferences(context)
                        CarpeLinesFxPrefs.setFxInPlayer(context, false)
                        CarpeLinesFxPrefs.setKeepScreenOn(context, false)
                        onStatus("Reset Ambient & FFT preferences")
                    }
                },
                modifier = Modifier.weight(1f),
            ) { Text("Reset all") }
        }
    }
}

@Composable
private fun CarpeLinesCardsTabContent(
    state: ProjectMStudioState,
    onStatus: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val graphicsLayer = rememberGraphicsLayer()

    var selectedStyle by remember { mutableStateOf(LyricsCardStyleStore.style(context)) }
    var selectedGroup by remember { mutableStateOf<LyricsCardGroup?>(null) }
    var selectedFont by remember { mutableStateOf(LyricsCardStyleStore.font(context, selectedStyle)) }
    var coverBitmap by remember { mutableStateOf<Bitmap?>(null) }

    // Load real software Bitmap so all 25 cards display artwork and PNG export succeeds.
    LaunchedEffect(state.artworkUrl) {
        val url = state.artworkUrl?.takeIf { it.isNotBlank() }
        if (url == null) {
            coverBitmap = null
            return@LaunchedEffect
        }
        coverBitmap = withContext(Dispatchers.IO) {
            runCatching {
                val request = ImageRequest.Builder(context)
                    .data(url)
                    .allowHardware(false)
                    .size(512)
                    .build()
                val result = context.imageLoader.execute(request)
                ((result as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap
            }.getOrNull()
        }
    }

    val previewLines = remember(state.lyricLines, state.activeLyricLine, state.secondaryLyricLine) {
        when {
            state.lyricLines.isNotEmpty() -> state.lyricLines.take(4).map { LyricsCardLine(it.text) }.filter { it.text.isNotBlank() }
            state.activeLyricLine.isNotBlank() -> listOfNotNull(
                LyricsCardLine(state.activeLyricLine),
                state.secondaryLyricLine.takeIf { it.isNotBlank() }?.let { LyricsCardLine(it) },
            )
            else -> listOf(
                LyricsCardLine("Play a track to pull live lyrics"),
                LyricsCardLine("Choose any template below to share"),
            )
        }
    }
    val accentColor = state.albumPrimaryArgb?.let { Color(it) } ?: MaterialTheme.colorScheme.primary
    val cardData = remember(state.trackTitle, state.trackArtist, coverBitmap, accentColor, previewLines) {
        LyricsCardData(
            title = state.trackTitle.ifBlank { "Now Playing" },
            artist = state.trackArtist.ifBlank { "LastWave" },
            cover = coverBitmap,
            accent = accentColor,
            lines = previewLines,
        )
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(360.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(12.dp),
        contentAlignment = Alignment.Center,
    ) {
        ScaledLyricsCard(
            style = selectedStyle,
            data = cardData,
            config = LyricsCardConfig(font = selectedFont),
            fit = true,
            modifier = Modifier.drawWithContent {
                graphicsLayer.record { this@drawWithContent.drawContent() }
                drawLayer(graphicsLayer)
            },
        )
    }

    val shareTitle = stringResource(R.string.lyrics_card_share_chooser)
    val savedMsg = stringResource(R.string.lyrics_card_saved)
    val saveFailMsg = stringResource(R.string.lyrics_card_save_failed)
    val shareFailMsg = stringResource(R.string.lyrics_card_share_failed)

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = {
                scope.launch {
                    val ok = LyricsCardExporter.save(context, graphicsLayer)
                    onStatus(if (ok) savedMsg else saveFailMsg)
                }
            },
            modifier = Modifier.weight(1f),
        ) { Text(stringResource(R.string.lyrics_card_save)) }
        OutlinedButton(
            onClick = {
                scope.launch {
                    val ok = LyricsCardExporter.share(context, graphicsLayer, shareTitle)
                    if (!ok) onStatus(shareFailMsg)
                }
            },
            modifier = Modifier.weight(1f),
        ) { Text(stringResource(R.string.lyrics_card_share)) }
    }

    GroupedSection("Templates (25)") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = selectedGroup == null, onClick = { selectedGroup = null }, label = { Text("All") })
            LyricsCardGroup.entries.forEach { g ->
                FilterChip(selected = selectedGroup == g, onClick = { selectedGroup = g }, label = { Text(stringResource(g.labelRes)) })
            }
        }
        val shown = LyricsCardStyle.entries.filter { selectedGroup == null || it.group == selectedGroup }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            shown.forEach { style ->
                FilterChip(
                    selected = selectedStyle == style,
                    onClick = {
                        selectedStyle = style
                        selectedFont = LyricsCardStyleStore.font(context, style)
                        LyricsCardStyleStore.saveStyle(context, style)
                    },
                    leadingIcon = {
                        Box(
                            Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(style.swatch)
                                .border(0.5.dp, MaterialTheme.colorScheme.outline, CircleShape),
                        )
                    },
                    label = { Text(stringResource(style.labelRes)) },
                )
            }
        }
    }

    GroupedSection(stringResource(R.string.lyrics_card_font)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LyricsCardFont.entries.forEach { font ->
                FilterChip(
                    selected = selectedFont == font,
                    onClick = {
                        selectedFont = font
                        LyricsCardStyleStore.saveFont(context, selectedStyle, font)
                    },
                    label = { Text(stringResource(font.labelRes)) },
                )
            }
        }
    }
}

@Composable
private fun FloatingLyricsTabContent(
    state: ProjectMStudioState,
    onStatus: (String) -> Unit,
) {
    val context = LocalContext.current
    GroupedSection("Desktop & Overlay Lyrics") {
        Text(
            "Displays live synced lyrics over other apps with album-art tinting, drag persistence, lock-position badge, and Previous / Play-Pause / Next controls. Updates independently even when the player is closed.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            onClick = {
                if (state.floatingLyricsRunning) {
                    LastWaveFloatingLyricsService.stop(context)
                    onStatus("Floating lyrics stopped")
                } else if (!Settings.canDrawOverlays(context)) {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}"),
                    )
                    context.startActivity(intent)
                    onStatus("Grant Display over other apps, then tap again")
                } else {
                    LastWaveFloatingLyricsService.start(context)
                    onStatus("Floating lyrics started")
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (state.floatingLyricsRunning) "Stop Floating Lyrics" else "Start Floating Lyrics")
        }
    }
}

/**
 * Lifecycle-aware Compose host for ProjectM-Android's [VisualizerView] (`GLSurfaceView` ES 3.0).
 */
@Composable
fun ProjectMVisualizerSurface(
    frameDivisor: Int,
    sourceId: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(Unit) { ProjectMBridge.init(context) }

    val renderer = remember {
        VisualizerRenderer(
            object : VisualizerRenderer.StatsListener {
                override fun onFpsSample(fps: Float) {
                    ProjectMBridge.publishTelemetry(fps = fps)
                }

                override fun onPresetChanged() {
                    val name = runCatching { ProjectMJNI.getCurrentPresetName() }.getOrNull().orEmpty()
                    ProjectMBridge.publishTelemetry(presetName = name)
                }
            },
        )
    }
    var viewRef by remember { mutableStateOf<VisualizerView?>(null) }

    DisposableEffect(lifecycleOwner, sourceId) {
        ProjectMBridge.setSurfaceActive(sourceId, true)
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewRef?.onResume()
                Lifecycle.Event.ON_PAUSE -> viewRef?.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            ProjectMBridge.setSurfaceActive(sourceId, false)
            viewRef?.onPause()
            viewRef = null
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            VisualizerView(ctx).apply {
                start(renderer)
                setFrameDivisor(frameDivisor)
                onResume()
                viewRef = this
            }
        },
        update = { view ->
            view.setFrameDivisor(frameDivisor)
        },
    )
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
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
            Text(valueText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(value = value, onValueChange = onValueChange, valueRange = range)
    }
}
