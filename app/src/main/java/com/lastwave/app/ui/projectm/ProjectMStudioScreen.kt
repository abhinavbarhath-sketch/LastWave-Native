@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.lastwave.app.ui.projectm

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import kotlinx.coroutines.launch
import nl.neerdael.projectm.core.ProjectMJNI
import nl.neerdael.projectm.core.VisualizerRenderer
import nl.neerdael.projectm.core.VisualizerView
import kotlin.math.roundToInt

private enum class OssStudioTab(val label: String) {
    PROJECTM("ProjectM GPU"),
    CARPELINES_FX("CarpeLines FX"),
    CARPELINES_CARDS("Lyric Cards (25)"),
    FLOATING_LYRICS("Floating Lyrics"),
}

/**
 * Unified hub hosting the two faithful open-source ports:
 * 1. **johnneerdael/ProjectM-Android** (`libprojectM`, LGPL-2.1) — real OpenGL ES 3.0 MilkDrop engine
 * 2. **jayfunc/CarpeLines** (GPL-3.0) — 25 real LyricsCard templates + FloatingLyricsOverlay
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

    Column(modifier = modifier.fillMaxSize()) {
        PrimaryScrollableTabRow(selectedTabIndex = activeTab.ordinal, edgePadding = 12.dp, modifier = Modifier.fillMaxWidth()) {
            OssStudioTab.entries.forEach { tab ->
                Tab(
                    selected = activeTab == tab,
                    onClick = { activeTab = tab },
                    text = { Text(tab.label, maxLines = 1) },
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (activeTab) {
                OssStudioTab.PROJECTM -> ProjectMTabContent(state, onStatus = { statusMessage = it })
                OssStudioTab.CARPELINES_FX -> CarpeLinesFxTabContent(state, onStatus = { statusMessage = it })
                OssStudioTab.CARPELINES_CARDS -> CarpeLinesCardsTabContent(state, onStatus = { statusMessage = it })
                OssStudioTab.FLOATING_LYRICS -> FloatingLyricsTabContent(state, onStatus = { statusMessage = it })
            }
            statusMessage?.let { msg ->
                Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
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
    var customDirDraft by remember(state.customPackPath) { mutableStateOf(state.customPackPath.orEmpty()) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(260.dp)
            .clip(RoundedCornerShape(20.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp)),
    ) {
        ProjectMVisualizerSurface(
            frameDivisor = state.frameDivisor,
            sourceId = "projectm_studio",
            modifier = Modifier.fillMaxSize(),
        )
        Surface(
            color = Color.Black.copy(alpha = 0.58f),
            shape = RoundedCornerShape(999.dp),
            modifier = Modifier.align(Alignment.TopStart).padding(10.dp),
        ) {
            val fpsText = if (state.currentFps > 0f) " • ${state.currentFps.roundToInt()} FPS" else ""
            Text(
                text = (state.currentPresetName.ifBlank { "libprojectM ES 3.0" }) + fpsText,
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }

    SectionCard("Preset Controls (Real libprojectM)") {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { ProjectMBridge.previousPreset(false) }, modifier = Modifier.weight(1f)) { Text("‹ Prev") }
            Button(onClick = { ProjectMBridge.randomPreset(false) }, modifier = Modifier.weight(1f)) { Text("Shuffle") }
            OutlinedButton(onClick = { ProjectMBridge.nextPreset(false) }, modifier = Modifier.weight(1f)) { Text("Next ›") }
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
        ToggleRow("Use in Full Player backdrop", "Render live libprojectM MilkDrop shaders behind controls", state.enabledInPlayer, ProjectMBridge::setEnabledInPlayer)
        ToggleRow("Auto-change presets", "Blend to the next MilkDrop preset automatically", state.autoChange, ProjectMBridge::setAutoChange)
        ToggleRow("Beat cuts", "Hard-cut to a new preset on strong beats", state.beatCuts, ProjectMBridge::setBeatCuts)
        ToggleRow("Energy Saver (half FPS)", "Render every 2nd vsync for lower GPU & battery draw", state.frameDivisor > 1) { eco ->
            ProjectMBridge.setFrameDivisor(if (eco) 2 else 1)
        }
    }

    SectionCard("Engine Tuning & Wallpaper") {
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
        Text("Preset Duration: ${state.presetDurationSec}s", style = MaterialTheme.typography.bodySmall)
        Slider(
            value = state.presetDurationSec.toFloat(),
            onValueChange = { ProjectMBridge.setPresetDuration(it.roundToInt()) },
            valueRange = 5f..120f,
        )
        Text("Blend / Soft-Cut Duration: ${state.softCutDurationSec}s", style = MaterialTheme.typography.bodySmall)
        Slider(
            value = state.softCutDurationSec.toFloat(),
            onValueChange = { ProjectMBridge.setSoftCutDuration(it.roundToInt()) },
            valueRange = 1f..15f,
        )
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
        ) { Text("Set libprojectM Live Wallpaper") }
    }

    SectionCard("Custom .milk Preset Pack") {
        Text(
            "Bundled: 20 curated texture-free starter presets (ProjectM-Android). Point to a local folder with presets.idx + .milk files to load thousands more.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = customDirDraft,
            onValueChange = { customDirDraft = it },
            label = { Text("Folder path (optional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    ProjectMBridge.setCustomPackPath(customDirDraft)
                    ProjectMBridge.setCategory(if (customDirDraft.isBlank()) "all" else "custom")
                    onStatus(if (customDirDraft.isBlank()) "Using bundled starter presets" else "Indexing custom pack: $customDirDraft")
                },
                modifier = Modifier.weight(1f),
            ) { Text("Apply Pack") }
            OutlinedButton(
                onClick = {
                    customDirDraft = ""
                    ProjectMBridge.setCustomPackPath(null)
                    ProjectMBridge.setCategory("all")
                    onStatus("Cleared custom pack")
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
    val settings = rememberLyricsDisplaySettings()
    val fxInPlayer = rememberCarpeLinesFxInPlayer()
    val keepScreenOn = rememberCarpeLinesKeepScreenOn()
    val trackKey = remember(state.trackTitle, state.trackArtist) {
        LyricsOffsetStore.trackKey(state.trackTitle, state.trackArtist)
    }
    val offsetMs by remember(trackKey, context) {
        LyricsOffsetStore.offset(context, trackKey)
    }.collectAsStateWithLifecycle(initialValue = 0)
    val accent = remember(state.albumPrimaryArgb) {
        state.albumPrimaryArgb?.let { Color(it) } ?: Color(0xFF6C4FF5)
    }
    val shaderSupported = remember(context) { isAmbientShaderSupported(context) }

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
            .height(220.dp)
            .clip(RoundedCornerShape(20.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp)),
    ) {
        BetterLyricsAmbientBackground(
            style = settings.ambientStyle,
            albumArtModel = state.artworkUrl,
            colorScheme = MaterialTheme.colorScheme,
            isPlaying = state.isPlaying,
            modifier = Modifier.fillMaxSize(),
            palette = ArtworkPalette(dominant = accent, vibrant = accent, seed = accent, isLight = false),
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
        Text(
            text = state.activeLyricLine.ifBlank { "CarpeLines Ambient + Live FFT" },
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.Center).padding(horizontal = 16.dp),
        )
    }

    SectionCard("Ambient Backdrop (CarpeLines / BetterLyrics)") {
        ToggleRow("Use CarpeLines FX in Full Player", "Enable ambient shader & spectrum behind player controls", fxInPlayer) { on ->
            scope.launch { CarpeLinesFxPrefs.setFxInPlayer(context, on) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BetterLyricsAmbientStyle.entries.forEach { st ->
                val isShader = st == BetterLyricsAmbientStyle.RAINDROP || st == BetterLyricsAmbientStyle.SNOW
                val label = when {
                    isShader && !shaderSupported -> "${st.name} (API 33+)"
                    else -> st.name.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
                }
                FilterChip(
                    selected = settings.ambientStyle == st,
                    onClick = { scope.launch { CarpeLinesFxPrefs.setAmbientStyle(context, st) } },
                    label = { Text(label) },
                )
            }
        }
    }

    SectionCard("Live Audio Spectrum (Real PCM FFT)") {
        ToggleRow("Enable Spectrum Overlay", "Zero-permission Radix-2 FFT tapped from playback audio", settings.spectrumEnabled) { on ->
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
        Text("Sensitivity: ${(settings.spectrumSensitivity * 100).roundToInt()}%", style = MaterialTheme.typography.bodySmall)
        Slider(
            value = settings.spectrumSensitivity,
            onValueChange = { scope.launch { CarpeLinesFxPrefs.setSpectrumSensitivity(context, it) } },
            valueRange = 0.4f..2.5f,
        )
        Text("Opacity: ${(settings.spectrumOpacity * 100).roundToInt()}%", style = MaterialTheme.typography.bodySmall)
        Slider(
            value = settings.spectrumOpacity,
            onValueChange = { scope.launch { CarpeLinesFxPrefs.setSpectrumOpacity(context, it) } },
            valueRange = 0.2f..1f,
        )
        ToggleRow("Glow Halo", "Soft bloom around curve/bars", settings.spectrumGlowEnabled) { on ->
            scope.launch { CarpeLinesFxPrefs.setSpectrumGlow(context, on) }
        }
        ToggleRow("Bass Breathing", "Scale subtly with low-end energy", settings.spectrumBreathingEnabled) { on ->
            scope.launch { CarpeLinesFxPrefs.setSpectrumBreathing(context, on) }
        }
    }

    SectionCard("Immersive Lyrics & Per-Track Offset") {
        ToggleRow("Keep Screen On (Lyrics Tab)", "Prevent screen timeout while reading lyrics", keepScreenOn) { on ->
            scope.launch { CarpeLinesFxPrefs.setKeepScreenOn(context, on) }
        }
        ToggleRow("Auto-Hide Lyrics Chrome", "Hide player chrome after delay during playback", settings.immersiveLyricsEnabled) { on ->
            scope.launch { CarpeLinesFxPrefs.setImmersiveChromeAutoHide(context, on) }
        }
        Text(
            text = "Offset for ${state.trackTitle.ifBlank { "current track" }}: ${offsetMs} ms",
            style = MaterialTheme.typography.bodySmall,
        )
        Slider(
            value = offsetMs.toFloat(),
            onValueChange = { raw ->
                val snapped = ((raw / LyricsOffsetStore.STEP_MS).roundToInt() * LyricsOffsetStore.STEP_MS)
                scope.launch { LyricsOffsetStore.set(context, trackKey, snapped) }
            },
            valueRange = (-LyricsOffsetStore.MAX_OFFSET_MS).toFloat()..LyricsOffsetStore.MAX_OFFSET_MS.toFloat(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { scope.launch { LyricsOffsetStore.clear(context, trackKey); onStatus("Cleared track offset") } },
                modifier = Modifier.weight(1f),
            ) { Text("Reset Offset") }
            OutlinedButton(
                onClick = {
                    scope.launch {
                        resetLyricsDisplayPreferences(context)
                        CarpeLinesFxPrefs.setFxInPlayer(context, false)
                        CarpeLinesFxPrefs.setKeepScreenOn(context, false)
                        onStatus("Reset CarpeLines FX preferences")
                    }
                },
                modifier = Modifier.weight(1f),
            ) { Text("Reset All FX") }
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

    val previewLines = remember(state.lyricLines, state.activeLyricLine, state.secondaryLyricLine) {
        when {
            state.lyricLines.isNotEmpty() -> state.lyricLines.take(4).map { LyricsCardLine(it.text) }.filter { it.text.isNotBlank() }
            state.activeLyricLine.isNotBlank() -> listOfNotNull(
                LyricsCardLine(state.activeLyricLine),
                state.secondaryLyricLine.takeIf { it.isNotBlank() }?.let { LyricsCardLine(it) },
            )
            else -> listOf(
                LyricsCardLine("Floating in rhythm tonight"),
                LyricsCardLine("Colors drift with every beat"),
            )
        }
    }
    val accentColor = remember(state.albumPrimaryArgb) {
        state.albumPrimaryArgb?.let { Color(it) } ?: Color(0xFF6C4FF5)
    }
    val cardData = remember(state.trackTitle, state.trackArtist, accentColor, previewLines) {
        LyricsCardData(
            title = state.trackTitle.ifBlank { "Now Playing" },
            artist = state.trackArtist.ifBlank { "LastWave" },
            cover = null,
            accent = accentColor,
            lines = previewLines,
        )
    }

    // Native CarpeLines card captured at template size for Gallery Save & Share.
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(360.dp),
        contentAlignment = Alignment.Center,
    ) {
        ScaledLyricsCard(
            style = selectedStyle,
            data = cardData,
            config = LyricsCardConfig(font = selectedFont),
            fit = true,
            cardModifier = Modifier.drawWithContent {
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

    SectionCard("Template Gallery (CarpeLines • 25 Real Styles)") {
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
                    leadingIcon = { Box(Modifier.size(12.dp).clip(CircleShape).background(style.swatch).border(0.5.dp, Color.Gray, CircleShape)) },
                    label = { Text(stringResource(style.labelRes)) },
                )
            }
        }
    }

    SectionCard(stringResource(R.string.lyrics_card_font)) {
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
    SectionCard("CarpeLines Floating Lyrics Overlay (GPL-3.0)") {
        Text(
            "Renders CarpeLines' Material 3 floating overlay window with album-art tinting, drag persistence, lock-position badge, Previous / Play-Pause / Next controls, and tap-to-open player.",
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
                    onStatus("Grant 'Display over other apps', then tap again")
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
 * Reusable Compose wrapper around ProjectM-Android's real [VisualizerView] (`GLSurfaceView` ES 3.0).
 */
@Composable
fun ProjectMVisualizerSurface(
    frameDivisor: Int,
    sourceId: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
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

    DisposableEffect(sourceId) {
        ProjectMBridge.setSurfaceActive(sourceId, true)
        onDispose {
            ProjectMBridge.setSurfaceActive(sourceId, false)
            viewRef?.let { view ->
                view.queueEvent { renderer.release() }
                view.onPause()
            }
            viewRef = null
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            VisualizerView(ctx).apply {
                start(renderer)
                setFrameDivisor(frameDivisor)
                viewRef = this
            }
        },
        update = { view ->
            view.setFrameDivisor(frameDivisor)
        },
    )
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onCheckedChange(!checked) }.padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
