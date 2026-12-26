@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.lastwave.app.ui.player.voxel

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.data.lyrics.SubtitleImportParser
import com.lastwave.app.data.lyrics.toLrc
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private enum class StudioTab(val label: String) {
    PREVIEW("Preview"),
    SCENES("Scenes"),
    LYRICS("Lyrics"),
    BYOW("BYOW & Sync"),
    SYSTEM("System"),
}

private val DEMO_LINES = listOf(
    "neon echoes across the skyline",
    "Floating in rhythm tonight",
    "colors drift with every beat",
    "starlight pulsing in the glass",
)

/**
 * Full VoxelWall + VoxelVerse Studio with 5 organized tabs:
 * Preview (with silent timeline scrubber), Scenes (14 worlds, Highlights pin/reorder,
 * per-scene reactivity), Lyrics (all 23 styles, pin & auto-rotate, typography,
 * 6 manual palettes), BYOW & Sync (6 import formats, JSON/LRC export, per-track
 * offset & word speed, lyrics network), and System (Live Wallpaper, Lock Screen mode,
 * Floating Lyrics Overlay, MP4 Live Recorder/Exporter).
 */
@Composable
fun VoxelStudioScreen(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { VoxelStudioStore.init(context) }

    val state by VoxelStudioStore.state.collectAsStateWithLifecycle()
    var activeTab by remember { mutableStateOf(StudioTab.PREVIEW) }
    var silentScrubProgress by remember { mutableFloatStateOf(0.42f) }
    var previewPlaying by remember { mutableStateOf(false) }
    var selectedCollection by remember { mutableStateOf<VoxelCollection?>(null) }
    var selectedCategory by remember { mutableStateOf<VoxelVerseCategory?>(null) }
    var exportProgress by remember { mutableFloatStateOf(0f) }
    var isExporting by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var pendingExportFormat by remember { mutableStateOf("json") }
    var folderDraft by remember(state.exportConfig.folderName) { mutableStateOf(state.exportConfig.folderName) }

    // Silent timeline playback so users can audition all 23 templates without music playing.
    LaunchedEffect(previewPlaying) {
        if (!previewPlaying) return@LaunchedEffect
        while (true) {
            delay(40L)
            silentScrubProgress = (silentScrubProgress + 0.015f) % 1f
        }
    }

    val subtitleImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val content = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
            val name = uri.lastPathSegment?.substringAfterLast('/') ?: "subtitles"
            val parsed = SubtitleImportParser.parse(content, name)
            VoxelStudioStore.setImportedLyrics(name, parsed)
            statusMessage = "Loaded ${parsed.size} lines from $name"
        }.onFailure {
            statusMessage = "Import failed: ${it.message ?: "unknown error"}"
        }
    }

    val subtitleExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*"),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val lines = state.importedLines
        if (lines.isEmpty()) {
            statusMessage = "Import lyrics first before exporting"
            return@rememberLauncherForActivityResult
        }
        runCatching {
            val payload = if (pendingExportFormat == "lrc") {
                lines.toLrc()
            } else {
                SubtitleImportParser.toVoxelVerseJson(lines, state.trackTitle, state.trackArtist)
            }
            context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(payload) }
            statusMessage = "Exported ${lines.size} lines as .${pendingExportFormat.uppercase()}"
        }.onFailure {
            statusMessage = "Export failed: ${it.message ?: "unknown error"}"
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Persistent live stage preview
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(22.dp))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(22.dp)),
        ) {
            VoxelWallBackdrop(
                state = state,
                isPlaying = state.isPlaying || previewPlaying,
                modifier = Modifier.fillMaxSize(),
            )
            val prevDemo = state.previousLyricLine.ifBlank { DEMO_LINES[0] }
            val currDemo = state.activeLyricLine.ifBlank { DEMO_LINES[1] }
            val nextDemo = state.nextLyricLine.ifBlank { DEMO_LINES[2] }
            VoxelVerseLyricCard(
                state = state,
                previousLine = prevDemo,
                activeLine = currDemo,
                nextLine = nextDemo,
                progressOverride = if (state.isPlaying) state.activeLineProgress else silentScrubProgress,
                modifier = Modifier.align(Alignment.Center),
            )
            Surface(
                color = Color.Black.copy(alpha = 0.56f),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp),
            ) {
                Text(
                    text = "${state.scene.displayName} • ${state.verseTemplate.displayName}",
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }

        ScrollableTabRow(
            selectedTabIndex = activeTab.ordinal,
            edgePadding = 12.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            StudioTab.entries.forEach { tab ->
                Tab(
                    selected = activeTab == tab,
                    onClick = { activeTab = tab },
                    text = { Text(tab.label) },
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
                StudioTab.PREVIEW -> {
                    SectionCard("Silent Timeline Audition") {
                        SliderRow("Word / Reveal Progress", silentScrubProgress, 0f..1f) {
                            silentScrubProgress = it
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { previewPlaying = !previewPlaying }, modifier = Modifier.weight(1f)) {
                                Text(if (previewPlaying) "Pause Preview" else "Play Preview")
                            }
                            OutlinedButton(onClick = { VoxelStudioStore.stepVerseTemplate(-1) }) { Text("‹ Style") }
                            OutlinedButton(onClick = { VoxelStudioStore.stepVerseTemplate(1) }) { Text("Style ›") }
                        }
                        ToggleRow(
                            title = "Use VoxelWall in Full Player",
                            subtitle = "Replace ambient player background with active scene",
                            checked = state.enabledInPlayer,
                            onCheckedChange = VoxelStudioStore::setEnabledInPlayer,
                        )
                    }
                    SectionCard("Quick Summary") {
                        Text(
                            text = "Scenes: ${VoxelScene.entries.size} (${VoxelCollection.entries.joinToString { it.label }}) • " +
                                "Styles: ${VoxelVerseTemplate.entries.size} • " +
                                "Pinned Highlights: ${state.pinnedSceneIds.size} • " +
                                "Color Mode: ${state.colorMode.label}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                StudioTab.SCENES -> {
                    // Highlights (pinned + reorderable)
                    if (state.pinnedSceneIds.isNotEmpty()) {
                        SectionCard("Pinned Highlights") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                state.pinnedSceneIds.forEachIndexed { idx, id ->
                                    val sc = VoxelScene.fromId(id)
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = if (state.scene == sc) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHighest
                                        },
                                        modifier = Modifier.clickable { VoxelStudioStore.selectScene(sc) },
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        ) {
                                            if (idx > 0) {
                                                Text("‹", modifier = Modifier.clickable { VoxelStudioStore.movePinnedScene(id, -1) }.padding(horizontal = 4.dp))
                                            }
                                            Text(sc.displayName, style = MaterialTheme.typography.labelMedium)
                                            if (idx < state.pinnedSceneIds.lastIndex) {
                                                Text("›", modifier = Modifier.clickable { VoxelStudioStore.movePinnedScene(id, 1) }.padding(horizontal = 4.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    SectionCard("Worlds & Collections (${VoxelScene.entries.size} Scenes)") {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = selectedCollection == null, onClick = { selectedCollection = null }, label = { Text("All") })
                            VoxelCollection.entries.forEach { col ->
                                FilterChip(selected = selectedCollection == col, onClick = { selectedCollection = col }, label = { Text(col.label) })
                            }
                        }
                        val shown = VoxelScene.entries.filter { selectedCollection == null || it.collection == selectedCollection }
                        shown.forEach { scene ->
                            val isPinned = state.pinnedSceneIds.contains(scene.id)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (state.scene == scene) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f) else Color.Transparent)
                                    .clickable { VoxelStudioStore.selectScene(scene) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(14.dp).clip(CircleShape).background(Color(scene.defaultPrimary)))
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("${scene.displayName} (${scene.collection.label})", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    Text(scene.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                TextButton(onClick = { VoxelStudioStore.togglePinScene(scene) }) {
                                    Text(if (isPinned) "★" else "☆")
                                }
                            }
                        }
                    }

                    SectionCard("Per-Scene Reactivity — ${state.scene.displayName}") {
                        SliderRow("Bass Gain", state.reactivity.bassGain, 0f..1.5f) { v ->
                            VoxelStudioStore.updateReactivity { it.copy(bassGain = v) }
                        }
                        SliderRow("Beat Punch", state.reactivity.beatPunch, 0f..1.5f) { v ->
                            VoxelStudioStore.updateReactivity { it.copy(beatPunch = v) }
                        }
                        SliderRow("Volume Scale", state.reactivity.volumeScale, 0f..1.5f) { v ->
                            VoxelStudioStore.updateReactivity { it.copy(volumeScale = v) }
                        }
                        SliderRow("Motion Speed", state.reactivity.speed, 0.25f..2.5f) { v ->
                            VoxelStudioStore.updateReactivity { it.copy(speed = v) }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ToggleRow(
                                title = "Scene Energy Saver",
                                subtitle = "20 FPS & lighter geometry for this scene",
                                checked = state.reactivity.energySaver,
                                onCheckedChange = { on -> VoxelStudioStore.updateReactivity { it.copy(energySaver = on) } },
                            )
                        }
                        OutlinedButton(onClick = VoxelStudioStore::resetActiveSceneReactivity, modifier = Modifier.fillMaxWidth()) {
                            Text("Reset ${state.scene.displayName} Reactivity")
                        }
                    }
                }

                StudioTab.LYRICS -> {
                    SectionCard("Template Gallery (${VoxelVerseTemplate.entries.size} Styles)") {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = selectedCategory == null, onClick = { selectedCategory = null }, label = { Text("All") })
                            VoxelVerseCategory.entries.forEach { cat ->
                                FilterChip(selected = selectedCategory == cat, onClick = { selectedCategory = cat }, label = { Text(cat.label) })
                            }
                        }
                        val shown = VoxelVerseTemplate.entries.filter { selectedCategory == null || it.category == selectedCategory }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            shown.forEach { tpl ->
                                val pinned = state.pinnedVerseStyleIds.contains(tpl.id)
                                FilterChip(
                                    selected = state.verseTemplate == tpl,
                                    onClick = { VoxelStudioStore.selectVerseTemplate(tpl) },
                                    label = { Text(if (pinned) "★ ${tpl.displayName}" else tpl.displayName) },
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = { VoxelStudioStore.togglePinVerseStyle(state.verseTemplate) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            val pinned = state.pinnedVerseStyleIds.contains(state.verseTemplate.id)
                            Text(if (pinned) "Unpin ${state.verseTemplate.displayName}" else "Pin ${state.verseTemplate.displayName} to Favorites")
                        }
                    }

                    SectionCard("Auto-Rotation") {
                        ToggleRow(
                            title = "Auto-Rotate Styles",
                            subtitle = "Automatically cycle lyric templates",
                            checked = state.autoRotateVerseStyles,
                            onCheckedChange = { on -> VoxelStudioStore.setAutoRotate(on) },
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            VoxelRotationScope.entries.forEach { sc ->
                                FilterChip(
                                    selected = state.rotationScope == sc,
                                    onClick = { VoxelStudioStore.setAutoRotate(state.autoRotateVerseStyles, scope = sc) },
                                    label = { Text(sc.label) },
                                )
                            }
                            VoxelRotationTrigger.entries.forEach { tr ->
                                FilterChip(
                                    selected = state.rotationTrigger == tr,
                                    onClick = { VoxelStudioStore.setAutoRotate(state.autoRotateVerseStyles, trigger = tr) },
                                    label = { Text(tr.label) },
                                )
                            }
                        }
                        if (state.rotationTrigger == VoxelRotationTrigger.INTERVAL) {
                            SliderRow("Interval (${state.rotateIntervalSeconds}s)", state.rotateIntervalSeconds / 120f, 0.04f..1f) { f ->
                                VoxelStudioStore.setAutoRotate(state.autoRotateVerseStyles, intervalSeconds = (f * 120).roundToInt().coerceIn(5, 120))
                            }
                        }
                    }

                    SectionCard("Typography & Layout") {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            VoxelFontFamily.entries.forEach { ff ->
                                FilterChip(
                                    selected = state.typography.fontFamily == ff,
                                    onClick = { VoxelStudioStore.updateTypography { it.copy(fontFamily = ff) } },
                                    label = { Text(ff.label) },
                                )
                            }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            VoxelHorizontalAlign.entries.forEach { al ->
                                FilterChip(
                                    selected = state.typography.horizontalAlign == al,
                                    onClick = { VoxelStudioStore.updateTypography { it.copy(horizontalAlign = al) } },
                                    label = { Text(al.label) },
                                )
                            }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(400 to "Regular", 500 to "Med", 600 to "Semi", 700 to "Bold", 800 to "Black").forEach { (w, lbl) ->
                                FilterChip(
                                    selected = state.typography.fontWeightLevel == w,
                                    onClick = { VoxelStudioStore.updateTypography { it.copy(fontWeightLevel = w) } },
                                    label = { Text(lbl) },
                                )
                            }
                        }
                        SliderRow("Font Size (${state.typography.fontSizeSp.roundToInt()} sp)", state.typography.fontSizeSp, 12f..34f) { v ->
                            VoxelStudioStore.updateTypography { it.copy(fontSizeSp = v) }
                        }
                        SliderRow("Horizontal Offset", state.typography.horizontalOffsetDp, -120f..120f) { v ->
                            VoxelStudioStore.updateTypography { it.copy(horizontalOffsetDp = v) }
                        }
                        SliderRow("Vertical Offset", state.typography.verticalOffsetDp, -140f..140f) { v ->
                            VoxelStudioStore.updateTypography { it.copy(verticalOffsetDp = v) }
                        }
                        SliderRow("Motion Intensity", state.typography.motionIntensity, 0f..1.5f) { v ->
                            VoxelStudioStore.updateTypography { it.copy(motionIntensity = v) }
                        }
                        SliderRow("Readability Scrim", state.typography.readabilityScrim, 0f..1f) { v ->
                            VoxelStudioStore.updateTypography { it.copy(readabilityScrim = v) }
                        }
                    }

                    SectionCard("Color Mode & 6 Saved Palettes") {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            VoxelColorMode.entries.forEach { m ->
                                FilterChip(
                                    selected = state.colorMode == m,
                                    onClick = { VoxelStudioStore.setColorMode(m) },
                                    label = { Text(m.label) },
                                )
                            }
                        }
                        ToggleRow(
                            title = "Share Colors with VoxelWall",
                            subtitle = "Keep lyric glow synced to active wallpaper scene",
                            checked = state.reactivity.shareColorsWithVerse,
                            onCheckedChange = { on -> VoxelStudioStore.updateReactivity { it.copy(shareColorsWithVerse = on) } },
                        )
                        ToggleRow(
                            title = "Album-Art Glow",
                            subtitle = "Tint scene & lyrics from playing album cover",
                            checked = state.reactivity.albumGlow,
                            onCheckedChange = { on -> VoxelStudioStore.updateReactivity { it.copy(albumGlow = on) } },
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            state.savedPalettes.forEach { pal ->
                                FilterChip(
                                    selected = state.colorMode == VoxelColorMode.MANUAL && state.selectedPaletteId == pal.id,
                                    onClick = { VoxelStudioStore.selectManualPalette(pal.id) },
                                    leadingIcon = { Box(Modifier.size(12.dp).clip(CircleShape).background(Color(pal.highlight))) },
                                    label = { Text(pal.name) },
                                )
                            }
                        }
                        if (state.colorMode == VoxelColorMode.MANUAL) {
                            val activePal = state.selectedManualPalette
                            val highlightSwatches = remember {
                                listOf(0xFF7C5CFF.toInt(), 0xFFFF5E62.toInt(), 0xFF34D399.toInt(), 0xFFF59E0B.toInt(), 0xFF38BDF8.toInt(), 0xFFF43F5E.toInt())
                            }
                            val supportSwatches = remember {
                                listOf(0xFF00D4FF.toInt(), 0xFFFF9966.toInt(), 0xFF0EA5E9.toInt(), 0xFFEA580C.toInt(), 0xFFA5B4FC.toInt(), 0xFFC084FC.toInt())
                            }
                            val bgSwatches = remember {
                                listOf(0xFF090714.toInt(), 0xFF160708.toInt(), 0xFF04100D.toInt(), 0xFF140C03.toInt(), 0xFF060E18.toInt(), 0xFF000000.toInt())
                            }
                            val textSwatches = remember {
                                listOf(0xFFFFFFFF.toInt(), 0xFFFFF7ED.toInt(), 0xFFECFDF5.toInt(), 0xFFF0F9FF.toInt(), 0xFFE2E8F0.toInt(), 0xFFFDE68A.toInt())
                            }
                            OutlinedTextField(
                                value = activePal.name,
                                onValueChange = { VoxelStudioStore.updateSavedPalette(activePal.copy(name = it.take(24))) },
                                label = { Text("Palette Name") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            SwatchRow("Highlight", highlightSwatches, activePal.highlight) { c ->
                                VoxelStudioStore.updateSavedPalette(activePal.copy(highlight = c))
                            }
                            SwatchRow("Supporting", supportSwatches, activePal.supporting) { c ->
                                VoxelStudioStore.updateSavedPalette(activePal.copy(supporting = c))
                            }
                            SwatchRow("Text", textSwatches, activePal.text) { c ->
                                VoxelStudioStore.updateSavedPalette(activePal.copy(text = c))
                            }
                            SwatchRow("Background", bgSwatches, activePal.background) { c ->
                                VoxelStudioStore.updateSavedPalette(activePal.copy(background = c))
                            }
                        }
                    }
                }

                StudioTab.BYOW -> {
                    SectionCard("Bring Your Own Words (6 Formats)") {
                        Text(
                            "Supports .LRC, .SRT, .TTML, .YRC (word-sync), .VTT, and VoxelVerse .JSON.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(
                            onClick = { subtitleImportLauncher.launch(arrayOf("*/*")) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Import Subtitle / Lyric File")
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    pendingExportFormat = "json"
                                    subtitleExportLauncher.launch("voxelverse_lyrics.json")
                                },
                                modifier = Modifier.weight(1f),
                            ) { Text("Export .JSON") }
                            OutlinedButton(
                                onClick = {
                                    pendingExportFormat = "lrc"
                                    subtitleExportLauncher.launch("voxelverse_lyrics.lrc")
                                },
                                modifier = Modifier.weight(1f),
                            ) { Text("Export .LRC") }
                        }
                        state.importedSubtitleLabel?.let { label ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("Active: $label (${state.importedSubtitleCount} lines)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                TextButton(onClick = VoxelStudioStore::clearImportedLyrics) { Text("Revert") }
                            }
                        }
                    }

                    SectionCard("Per-Track Sync & Word Speed") {
                        val timing = state.activeTrackTiming
                        Text(
                            text = if (state.trackTitle.isBlank()) "Default timing (no track active)" else "${state.trackTitle} — ${state.trackArtist}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        SliderRow("Timing Offset (${timing.offsetMs} ms)", timing.offsetMs.toFloat(), -5000f..5000f) { v ->
                            VoxelStudioStore.setTrackTiming(v.roundToInt().toLong(), timing.wordSpeed)
                        }
                        SliderRow("Word Speed (${"%.2f".format(timing.wordSpeed)}x)", timing.wordSpeed, 0.5f..2.0f) { v ->
                            VoxelStudioStore.setTrackTiming(timing.offsetMs, v)
                        }
                    }

                    SectionCard("Preferred Lyrics Network") {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            VoxelLyricsNetwork.entries.forEach { net ->
                                FilterChip(
                                    selected = state.lyricsNetwork == net,
                                    onClick = { VoxelStudioStore.setLyricsNetwork(net) },
                                    label = { Text(net.label) },
                                )
                            }
                        }
                    }
                }

                StudioTab.SYSTEM -> {
                    SectionCard("Live Wallpaper & Lock Screen") {
                        Button(
                            onClick = {
                                val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
                                    putExtra(
                                        WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                                        ComponentName(context, VoxelWallpaperService::class.java),
                                    )
                                }
                                runCatching { context.startActivity(intent) }
                                    .onFailure { statusMessage = "Live wallpaper picker unavailable on this device" }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Set VoxelWall Live Wallpaper")
                        }
                        Text("Lock Screen Mode", style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            VoxelLockScreenMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = state.lockScreenMode == mode,
                                    onClick = { VoxelStudioStore.setLockScreenMode(mode) },
                                    label = { Text(mode.label) },
                                )
                            }
                        }
                        ToggleRow(
                            title = "Auto Battery Saver Mode",
                            subtitle = "Automatically drop to 20 FPS when Android Battery Saver is on",
                            checked = state.autoBatterySaver,
                            onCheckedChange = VoxelStudioStore::setAutoBatterySaver,
                        )
                    }

                    SectionCard("VoxelVerse Floating Lyrics Overlay") {
                        OutlinedButton(
                            onClick = {
                                if (state.floatingOverlayEnabled) {
                                    VoxelVerseFloatingService.stop(context)
                                    statusMessage = "Floating lyrics stopped"
                                } else if (!Settings.canDrawOverlays(context)) {
                                    val intent = Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:${context.packageName}"),
                                    )
                                    context.startActivity(intent)
                                    statusMessage = "Grant overlay permission, then tap again"
                                } else {
                                    VoxelVerseFloatingService.start(context)
                                    statusMessage = "Floating lyrics started — tap overlay to switch styles or hide"
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(if (state.floatingOverlayEnabled) "Stop Floating Overlay" else "Start Floating Overlay")
                        }
                    }

                    SectionCard("Record / Export Wallpaper Video (MP4)") {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(5, 10, 15).forEach { sec ->
                                FilterChip(
                                    selected = state.exportConfig.durationSeconds == sec,
                                    onClick = { VoxelStudioStore.updateExportConfig { it.copy(durationSeconds = sec) } },
                                    label = { Text("${sec}s") },
                                )
                            }
                            FilterChip(
                                selected = !state.exportConfig.highRes1080p,
                                onClick = { VoxelStudioStore.updateExportConfig { it.copy(highRes1080p = false) } },
                                label = { Text("720p") },
                            )
                            FilterChip(
                                selected = state.exportConfig.highRes1080p,
                                onClick = { VoxelStudioStore.updateExportConfig { it.copy(highRes1080p = true) } },
                                label = { Text("1080p") },
                            )
                        }
                        ToggleRow(
                            title = "Live Audio Capture",
                            subtitle = "Record real playback reactivity (or seamless loop when paused)",
                            checked = state.exportConfig.recordLive,
                            onCheckedChange = { on -> VoxelStudioStore.updateExportConfig { it.copy(recordLive = on) } },
                        )
                        OutlinedTextField(
                            value = folderDraft,
                            onValueChange = {
                                folderDraft = it
                                VoxelStudioStore.updateExportConfig { cfg -> cfg.copy(folderName = it) }
                            },
                            label = { Text("Save Folder (Movies/<Folder>)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            onClick = {
                                if (isExporting) return@Button
                                isExporting = true
                                exportProgress = 0f
                                statusMessage = "Recording ${state.exportConfig.durationSeconds}s MP4…"
                                scope.launch {
                                    VoxelVideoExporter.exportLoop(
                                        context = context,
                                        state = state,
                                        onProgress = { exportProgress = it },
                                    ).onSuccess { uri ->
                                        statusMessage = "Saved MP4: $uri"
                                    }.onFailure { err ->
                                        statusMessage = "Export failed: ${err.message ?: "unknown error"}"
                                    }
                                    isExporting = false
                                }
                            },
                            enabled = !isExporting,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(if (isExporting) "Exporting ${(exportProgress * 100).roundToInt()}%…" else "Record & Save MP4")
                        }
                        if (isExporting) {
                            LinearProgressIndicator(progress = { exportProgress }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }

            statusMessage?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            Spacer(Modifier.height(18.dp))
        }
    }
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

@Composable
private fun SwatchRow(label: String, swatches: List<Int>, selected: Int, onPick: (Int) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(76.dp))
        swatches.forEach { argb ->
            val isSel = argb == selected
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(Color(argb))
                    .border(
                        width = if (isSel) 2.dp else 1.dp,
                        color = if (isSel) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.25f),
                        shape = CircleShape,
                    )
                    .clickable { onPick(argb) },
            )
        }
    }
}

@Composable
private fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onValueChange: (Float) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Text(
                if (range.endInclusive <= 2.5f && range.start >= 0f) "${(value * 100).roundToInt()}%" else "${value.roundToInt()}",
                style = MaterialTheme.typography.labelSmall,
            )
        }
        Slider(value = value, onValueChange = onValueChange, valueRange = range)
    }
}
