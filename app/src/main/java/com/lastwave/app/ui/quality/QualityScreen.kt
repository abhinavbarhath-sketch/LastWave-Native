package com.lastwave.app.ui.quality

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lastwave.app.data.download.TrackDownloadManager
import com.lastwave.app.data.download.qualityRankForTrack
import com.lastwave.app.data.local.SettingsPreferences
import com.lastwave.app.data.local.db.DownloadedTrackDao
import com.lastwave.app.data.local.db.DownloadedTrackEntity
import com.lastwave.app.data.quality.DownloadTruth
import com.lastwave.app.data.quality.QualityStore
import com.lastwave.app.data.quality.QualityTiers
import com.lastwave.app.data.quality.RadarCandidate
import com.lastwave.app.data.quality.RadarSnapshot
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import com.lastwave.app.ui.settings.lastWaveSwitchColors
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
private fun OwSection(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(top = 24.dp, bottom = 4.dp),
    )
}

@Composable
private fun OwIconBadge(icon: ImageVector) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(20.dp),
        )
    }
}

/** Whole-row toggle: icon (optional), plain title + why, app-colored switch. */
@Composable
private fun OwToggleRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(vertical = 10.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) OwIconBadge(icon)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = if (enabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f),
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = if (enabled) onCheckedChange else null,
            enabled = enabled,
            colors = lastWaveSwitchColors(),
        )
    }
}

@Composable
private fun OwNote(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 4.dp),
    )
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface QualityScreenDependencies {
    fun downloadedTrackDao(): DownloadedTrackDao
    fun trackDownloadManager(): TrackDownloadManager
    fun settingsPreferences(): SettingsPreferences
}

/**
 * Sound Quality settings (features 1–18): what each protection does, in
 * everyday language. Every switch writes the one [QualityStore] the player
 * and download engine read live via QualityRuntime.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QualityScreen(
    onBack: () -> Unit,
    onOpenSmartTuner: () -> Unit = {},
) {
    val context = LocalContext.current
    val store = remember(context) { QualityStore(context.applicationContext) }
    val prefs by store.prefs.collectAsState(initial = com.lastwave.app.data.quality.QualityPrefs())
    val scope = rememberCoroutineScope()
    fun update(transform: (com.lastwave.app.data.quality.QualityPrefs) -> com.lastwave.app.data.quality.QualityPrefs) {
        scope.launch { store.update(transform) }
    }

    val deps = remember(context) {
        runCatching {
            EntryPointAccessors.fromApplication(
                context.applicationContext, QualityScreenDependencies::class.java,
            )
        }.getOrNull()
    }
    var radarRows by remember { mutableStateOf<List<DownloadedTrackEntity>>(emptyList()) }
    var radar by remember { mutableStateOf<List<RadarCandidate>>(emptyList()) }
    LaunchedEffect(deps) {
        val d = deps ?: return@LaunchedEffect
        val rows = runCatching { d.downloadedTrackDao().getAllList() }.getOrDefault(emptyList())
        radarRows = rows
        val target = runCatching { d.settingsPreferences().settings.first() }.getOrNull()
            ?.downloadQuality?.takeIf { it in setOf(-1, 4, 5, 6, 7, 27, 28) }
            ?: QualityTiers.MAX_HI_RES
        radar = DownloadTruth.radarCandidates(
            rows.map { row ->
                RadarSnapshot(
                    trackKey = row.trackKey,
                    title = row.title,
                    artist = row.artist,
                    durationMs = row.durationMs,
                    currentFileSizeBytes = row.fileSizeBytes,
                    currentTier = tierIdForDownloadRank(
                        qualityRankForTrack(row.formatBadge, row.isLossless, row.bitrateKbps, row.filePath)
                    ),
                    cutoffHz = row.spectralCutoffHz,
                )
            },
            targetTier = target,
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Sound quality") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 32.dp),
        ) {
            item {
                Text(
                    "What you hear is what you get: LastWave measures the real quality of every stream and download, " +
                        "steps fake hi-res down, and never spends data on quality your output can't carry.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }

            item {
                androidx.compose.material3.Card(
                    onClick = onOpenSmartTuner,
                    colors = androidx.compose.material3.CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Smart Audio & Quality Tuner",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Text(
                                "Detect your output device, get personalized suggestions & tune all settings",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                            )
                        }
                        Text(
                            "Open",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(start = 12.dp),
                        )
                    }
                }
            }

            item {
                OwSection("Honest quality")
                OwToggleRow(
                    title = "Catch fake hi-res streams",
                    subtitle = "Measures the first seconds of a “hi-res” stream. If it's really a smaller recording stretched up, playback steps down, the badge says “Upsampled source”, and most of the data is saved.",
                    icon = Icons.Rounded.GraphicEq,
                    checked = prefs.spectralTruthStreaming,
                    onCheckedChange = { v -> update { it.copy(spectralTruthStreaming = v) } },
                )
                OwToggleRow(
                    title = "Show the real codec",
                    subtitle = "Badges show the measured codec and bitrate — “Opus · 160 kbps” — not the tier name you asked for.",
                    icon = Icons.Rounded.Info,
                    checked = prefs.codecTruthBadges,
                    onCheckedChange = { v -> update { it.copy(codecTruthBadges = v) } },
                )
                OwToggleRow(
                    title = "Reject fake “320s”",
                    subtitle = "A rendition labelled 320 kbps that really measures under 240 is skipped, and the next source is tried.",
                    icon = Icons.Rounded.Shield,
                    checked = prefs.antiFraud320,
                    onCheckedChange = { v -> update { it.copy(antiFraud320 = v) } },
                )
            }

            item {
                OwSection("Sharpest lossless")
                OwToggleRow(
                    title = "Verify sources, play the sharpest",
                    subtitle = "When several sources answer, each is scored on what it really is — measured depth, bandwidth and the same master — and the best plays, not just the fastest. Rejected fakes are logged in diagnostics.",
                    icon = Icons.Rounded.VerifiedUser,
                    checked = prefs.verificationAuction,
                    onCheckedChange = { v -> update { it.copy(verificationAuction = v) } },
                )
                OwToggleRow(
                    title = "Lossless Lock",
                    subtitle = "Never silently drop below CD quality: if no lossless source answers, playback holds and says so in diagnostics instead of quietly playing a lossy copy.",
                    icon = Icons.Rounded.Lock,
                    checked = prefs.losslessLock,
                    onCheckedChange = { v -> update { it.copy(losslessLock = v) } },
                )
                OwNote(
                    "Every stream is also measured for real bit depth (a 24-bit file holding 16-bit audio is labelled padded), " +
                        "and Signal Path now shows an Integrity grade: 100 minus named penalties for resampling, volume scaling, DSP and underruns.",
                )
            }

            item {
                OwSection("Right quality for your output")
                OwToggleRow(
                    title = "Match your headphones & Bluetooth",
                    subtitle = "Over SBC Bluetooth you get high quality instead of hi-res that would only be squeezed down anyway. USB and wired unlock everything instantly.",
                    icon = Icons.Rounded.Headphones,
                    checked = prefs.outputCeiling,
                    onCheckedChange = { v -> update { it.copy(outputCeiling = v) } },
                )
                OwToggleRow(
                    title = "Match your device's sample rate",
                    subtitle = "When a song exists at 44.1 and 48 kHz, the one your output already uses avoids an extra resample.",
                    icon = Icons.Rounded.Tune,
                    checked = prefs.sampleRateMatch,
                    onCheckedChange = { v -> update { it.copy(sampleRateMatch = v) } },
                )
                OwToggleRow(
                    title = "No clipping from loudness",
                    subtitle = "Loudness boosts are capped against the real (between-sample) peak. The remaining headroom shows in Signal Path.",
                    icon = Icons.Rounded.VolumeUp,
                    checked = prefs.truePeakLimiter,
                    onCheckedChange = { v -> update { it.copy(truePeakLimiter = v) } },
                )
            }

            item {
                OwSection("Save data & battery")
                OwToggleRow(
                    title = "Prepare more of the queue",
                    subtitle = "On Wi-Fi while charging, the next 2–3 songs are readied at full quality so skips never stall. Never on mobile data — and replacing a low-quality preload is automatic. In the player, open the audio sheet and tap Quality A/B to hear the same passage at your quality vs one tier up before you decide.",
                    icon = Icons.Rounded.QueueMusic,
                    checked = prefs.deepPreload,
                    onCheckedChange = { v -> update { it.copy(deepPreload = v) } },
                )
                OwToggleRow(
                    title = "Try mirrors at once",
                    subtitle = "When several sources can play a song, ask them together and keep the first answer. Dead sources are remembered and skipped sooner.",
                    icon = Icons.Rounded.Bolt,
                    checked = prefs.hedgedRacing,
                    onCheckedChange = { v -> update { it.copy(hedgedRacing = v) } },
                )
                OwToggleRow(
                    title = "Bigger chunks from fast sources",
                    subtitle = "YouTube needs small 512 KB chunks; other sources use larger ones sized to your measured link — fewer stalls, fewer radio wakeups.",
                    icon = Icons.Rounded.Speed,
                    checked = prefs.adaptiveRanges,
                    onCheckedChange = { v -> update { it.copy(adaptiveRanges = v) } },
                )
            }

            item {
                OwSection("Downloads that heal themselves")
                OwToggleRow(
                    title = "Check every part",
                    subtitle = "Each part of a download gets a fingerprint hash. If a transfer is interrupted, only the broken parts are fetched again — the rest is kept.",
                    icon = Icons.Rounded.VerifiedUser,
                    checked = prefs.partManifest,
                    onCheckedChange = { v -> update { it.copy(partManifest = v) } },
                )
                OwToggleRow(
                    title = "Smart download speed",
                    subtitle = "Parallel parts scale with your connection and file size, and ease off when the phone is hot or saving battery — instead of failing.",
                    icon = Icons.Rounded.Layers,
                    checked = prefs.autoParallelism,
                    onCheckedChange = { v -> update { it.copy(autoParallelism = v) } },
                )
                OwToggleRow(
                    title = "One copy per recording",
                    subtitle = "Downloads are recognised by how they sound, not just their tags — the same song from two sources becomes one file, keeping the better quality.",
                    icon = Icons.Rounded.Fingerprint,
                    checked = prefs.fingerprintDedupe,
                    onCheckedChange = { v -> update { it.copy(fingerprintDedupe = v) } },
                )
                OwToggleRow(
                    title = "Fill in missing tags & lyrics",
                    subtitle = "Once a day on Wi-Fi, downloads missing lyrics, artwork or tags are quietly completed. Nothing is uploaded.",
                    icon = Icons.Rounded.AutoFixHigh,
                    checked = prefs.autoHealDownloads,
                    onCheckedChange = { v -> update { it.copy(autoHealDownloads = v) } },
                )
                OwToggleRow(
                    title = "Queue better versions",
                    subtitle = "When a higher-quality version of something you downloaded appears, it queues on Wi-Fi with the size shown below — never silently, never on mobile data.",
                    icon = Icons.Rounded.ArrowUpward,
                    checked = prefs.upgradeRadar,
                    onCheckedChange = { v -> update { it.copy(upgradeRadar = v) } },
                )
                OwToggleRow(
                    title = "Per-playlist quality",
                    subtitle = "Gym playlists capped at 320, audiophile ones hi-res only. Set it in any playlist: menu (⋮) → “Quality for this playlist”. Applies to playing and downloading alike.",
                    icon = Icons.Rounded.QueueMusic,
                    checked = prefs.playlistPolicy,
                    onCheckedChange = { v -> update { it.copy(playlistPolicy = v) } },
                )
            }

            item {
                OwSection("Upgrade radar")
                if (radar.isEmpty()) {
                    OwNote("Nothing waiting. When a better version of a downloaded song appears, it will show up here with its size — queue it yourself, or let the daily Wi-Fi pass do it.")
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        radar.take(10).forEach { candidate ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                    Text(
                                        "${candidate.title} — ${candidate.artist}",
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Text(
                                        "Now ${QualityTiers.plainLabel(candidate.currentTier)} → ${QualityTiers.plainLabel(candidate.targetTier)}" +
                                            (candidate.estimatedDeltaBytes?.let { delta ->
                                                if (delta > 0) " · about +${delta / 1_000_000} MB"
                                                else if (delta < 0) " · about ${delta / 1_000_000} MB"
                                                else ""
                                            } ?: ""),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Button(
                                    onClick = {
                                        scope.launch {
                                            val entities = radarRows.filter { it.trackKey == candidate.trackKey }
                                            deps?.trackDownloadManager()
                                                ?.upgradeDownloads(entities, candidate.targetTier, nonLosslessOnly = false)
                                            radar = radar.filter { it.trackKey != candidate.trackKey }
                                        }
                                    },
                                ) { Text("Queue") }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun tierIdForDownloadRank(rank: Int): Int = when (rank) {
    1 -> QualityTiers.DATA_SAVER
    2 -> QualityTiers.YOUTUBE
    4 -> QualityTiers.CD_LOSSLESS
    5 -> QualityTiers.HI_RES_96
    6 -> QualityTiers.MAX_HI_RES
    7 -> QualityTiers.DOLBY_ATMOS
    else -> QualityTiers.MP3_320
}
