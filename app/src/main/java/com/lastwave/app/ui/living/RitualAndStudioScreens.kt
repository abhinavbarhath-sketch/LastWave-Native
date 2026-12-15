package com.lastwave.app.ui.living

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.ViewCarousel
import androidx.compose.material.icons.rounded.WineBar
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.data.living.CellarBottle
import com.lastwave.app.data.living.CellarTier
import com.lastwave.app.data.living.CoverFrameStyle
import com.lastwave.app.data.living.CoverPaletteMath
import com.lastwave.app.data.living.SeasonKind
import com.lastwave.app.data.living.VaultDoorEngine
import com.lastwave.app.data.living.VinylRitualEngine
import com.lastwave.app.data.otherworldly.StoredCapsule
import com.lastwave.app.data.otherworldly.engine.GeoMath
import com.lastwave.app.data.otherworldly.engine.TrackStat
import com.lastwave.app.playback.PlayableTrack
import com.lastwave.app.ui.common.ArtworkImage
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// ─────────────────────────────────────────────────────────────────────────────
// #21 Time-River Library — Horizontal river of years + era re-dating
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeRiverScreen(
    onBack: () -> Unit,
    viewModel: LivingStudioViewModel = hiltViewModel(),
) {
    val buckets by viewModel.timeRiver.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    var selectedIdx by remember { mutableIntStateOf(0) }
    var trackToReDate by remember { mutableStateOf<TrackStat?>(null) }

    val clampedIdx = selectedIdx.coerceIn(0, (buckets.size - 1).coerceAtLeast(0))
    val activeBucket = buckets.getOrNull(clampedIdx)
    val primary = MaterialTheme.colorScheme.primary

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Time-River Library") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (status.isNotBlank()) Text(status, color = primary)
            if (buckets.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Listen to tracks over time to form your Time-River.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                return@Column
            }

            // Morphing library outline river canvas
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            ) {
                val w = size.width
                val h = size.height
                val maxPlays = buckets.maxOf { it.totalPlays }.coerceAtLeast(1L).toFloat()
                val step = if (buckets.size > 1) w / (buckets.size - 1) else w
                val river = Path().apply {
                    moveTo(0f, h)
                    buckets.forEachIndexed { i, b ->
                        val x = if (buckets.size == 1) w / 2f else i * step
                        val y = h - (b.totalPlays / maxPlays) * (h * 0.72f) - h * 0.14f
                        lineTo(x, y)
                    }
                    lineTo(w, h)
                    close()
                }
                drawPath(river, Brush.verticalGradient(listOf(primary.copy(alpha = 0.45f), Color.Transparent)))
                val markerX = if (buckets.size == 1) w / 2f else clampedIdx * step
                drawLine(primary, Offset(markerX, 0f), Offset(markerX, h), 4f)
            }

            if (buckets.size > 1) {
                Slider(
                    value = clampedIdx.toFloat(),
                    onValueChange = { selectedIdx = it.toInt() },
                    valueRange = 0f..(buckets.size - 1).toFloat(),
                    steps = (buckets.size - 2).coerceAtLeast(0),
                )
            }

            if (activeBucket != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text("Year ${activeBucket.year}", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text("${activeBucket.tracks.size} tracks · ${activeBucket.totalPlays} plays", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Button(onClick = { viewModel.playStats(activeBucket.tracks, "Year ${activeBucket.year}") }) {
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Play Year")
                    }
                }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(activeBucket.tracks, key = { it.trackKey }) { t ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth().clickable { trackToReDate = t },
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Surface(shape = RoundedCornerShape(12.dp), modifier = Modifier.size(46.dp)) {
                                    ArtworkImage(t.title, t.artist, null, Icons.Rounded.MusicNote, Modifier.fillMaxSize())
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(t.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${t.artist} · ${t.playCount} plays", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Text("Re-date", style = MaterialTheme.typography.labelMedium, color = primary, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }

    trackToReDate?.let { target ->
        var yearDraft by remember { mutableStateOf((activeBucket?.year ?: 2024).toString()) }
        AlertDialog(
            onDismissRequest = { trackToReDate = null },
            title = { Text("Re-date \"${target.title}\"") },
            text = {
                OutlinedTextField(
                    value = yearDraft,
                    onValueChange = { yearDraft = it.filter(Char::isDigit).take(4) },
                    label = { Text("Target era year (e.g. 2018)") },
                    singleLine = true,
                )
            },
            confirmButton = {
                Button(onClick = {
                    val yr = yearDraft.toIntOrNull()?.coerceIn(1950, 2035)
                    if (yr != null) viewModel.reDateTrack(target.trackKey, yr)
                    trackToReDate = null
                }) { Text("Drop in Bucket") }
            },
            dismissButton = { TextButton(onClick = { trackToReDate = null }) { Text("Cancel") } },
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// #24 Vault Door Capsules — Mechanical dial + geofence unlock theatre
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultDoorCapsulesScreen(
    onBack: () -> Unit,
    viewModel: LivingStudioViewModel = hiltViewModel(),
) {
    val owPrefs by viewModel.otherworldlyPrefs.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val capsules = remember(owPrefs.capsulesJson) { viewModel.capsules() }
    var selected by remember(capsules) { mutableStateOf(capsules.firstOrNull()) }
    var dialHour by remember { mutableFloatStateOf(18f) } // sunset default
    var newLabel by remember { mutableStateOf("") }
    var doorSwung by remember { mutableStateOf(false) }

    val loc = remember { viewModel.lastKnownLocationOrNull() }
    val distMeters = remember(selected, loc) {
        val cap = selected ?: return@remember null
        if (loc == null || (cap.latitude == 0.0 && cap.longitude == 0.0)) null
        else GeoMath.distanceMeters(loc.latitude, loc.longitude, cap.latitude, cap.longitude).toFloat()
    }
    val vaultStatus = remember(selected, dialHour, distMeters) {
        val cap = selected
        VaultDoorEngine.evaluate(
            dialHour = dialHour.toInt(),
            targetStartHour = cap?.startHour ?: 18,
            targetEndHour = cap?.endHour ?: 22,
            distanceMeters = distMeters,
            radiusMeters = cap?.radiusMeters ?: 250f,
        )
    }
    val doorOpenAnim by animateFloatAsState(
        targetValue = if (doorSwung) 1f else 0f,
        animationSpec = tween(650),
        label = "vaultDoorSwing",
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Vault Door Capsules") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(bottom = 32.dp),
        ) {
            item {
                if (status.isNotBlank()) Text(status, color = MaterialTheme.colorScheme.primary)
                Text(
                    "Turn the sunset/hour dial to align the tumblers with your capsule's time window and place.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Mechanical Vault Door Canvas
            item {
                val primary = MaterialTheme.colorScheme.primary
                Box(
                    modifier = Modifier.fillMaxWidth().height(230.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(
                        modifier = Modifier
                            .size(210.dp)
                            .graphicsLayer {
                                rotationY = -doorOpenAnim * 72f
                                cameraDistance = 12f * density
                            },
                    ) {
                        val r = size.minDimension / 2f
                        val c = Offset(size.width / 2f, size.height / 2f)
                        drawCircle(Color(0xFF232730), radius = r, center = c)
                        drawCircle(
                            if (vaultStatus.canSwingOpen) primary else Color(0xFF6B7280),
                            radius = r - 6f,
                            center = c,
                            style = Stroke(8f),
                        )
                        // Retracting bolts
                        val boltRetract = vaultStatus.dialAlignment * 16f
                        for (b in 0 until 6) {
                            val ang = b * 60f * (PI / 180.0)
                            val bx = c.x + cos(ang).toFloat() * (r - 14f - boltRetract)
                            val by = c.y + sin(ang).toFloat() * (r - 14f - boltRetract)
                            drawCircle(Color(0xFFD4AF37), radius = 6f, center = Offset(bx, by))
                        }
                        // Rotating hour dial
                        rotate(degrees = (dialHour / 24f) * 360f, pivot = c) {
                            drawCircle(Color(0xFF151820), radius = r * 0.56f, center = c)
                            drawCircle(Color(0xFFD4AF37), radius = r * 0.56f, center = c, style = Stroke(3f))
                            drawLine(Color(0xFFFFD54F), c, Offset(c.x, c.y - r * 0.48f), strokeWidth = 5f, cap = StrokeCap.Round)
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Time Dial: ${dialHour.toInt()}:00 (Alignment ${(vaultStatus.dialAlignment * 100).toInt()}%)", fontWeight = FontWeight.SemiBold)
                    Slider(
                        value = dialHour,
                        onValueChange = { dialHour = it; doorSwung = false },
                        valueRange = 0f..23f,
                        steps = 22,
                    )
                    val cap = selected
                    if (cap != null) {
                        Text(
                            "Active capsule: ${cap.label} · Window ${if (cap.startHour >= 0) "${cap.startHour}:00–${cap.endHour}:00" else "Anytime"} · Track: ${cap.title}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Button(
                            onClick = {
                                doorSwung = true
                                viewModel.openVaultCapsule(cap)
                            },
                            enabled = vaultStatus.canSwingOpen,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(if (vaultStatus.canSwingOpen) Icons.Rounded.LockOpen else Icons.Rounded.Lock, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (vaultStatus.canSwingOpen) "Swing Vault Open & Play" else "Align Dial / Reach Place to Unlock")
                        }
                    } else {
                        Text("No capsules sealed yet — seal the current track below.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            if (capsules.isNotEmpty()) {
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(capsules, key = { it.id }) { cap ->
                            FilterChip(
                                selected = selected?.id == cap.id,
                                onClick = { selected = cap; doorSwung = false },
                                label = { Text(cap.label) },
                            )
                        }
                    }
                }
            }

            item {
                val current = playerState.current
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newLabel,
                        onValueChange = { newLabel = it },
                        label = { Text("Seal label (e.g. Bridge at Sunset)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(
                        onClick = {
                            if (current != null) {
                                viewModel.createVaultCapsule(newLabel, 17, 21, current)
                                newLabel = ""
                            }
                        },
                        enabled = current != null,
                    ) { Text("Seal Current") }
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// #26 Fermentation Cellar — Fresh -> Cellar -> Vintage wine-aging library
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FermentationCellarScreen(
    onBack: () -> Unit,
    viewModel: LivingStudioViewModel = hiltViewModel(),
) {
    val cellar by viewModel.cellar.collectAsStateWithLifecycle()
    var filterTier by remember { mutableStateOf<CellarTier?>(null) }

    val shown = remember(cellar, filterTier) {
        if (filterTier == null) cellar else cellar.filter { it.tier == filterTier }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Fermentation Cellar") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                "Tracks age across your cellar from real play counts & recency: Fresh → Cellar → Vintage Reserve.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(selected = filterTier == null, onClick = { filterTier = null }, label = { Text("All (${cellar.size})") })
                }
                items(CellarTier.entries) { tier ->
                    val count = cellar.count { it.tier == tier }
                    FilterChip(selected = filterTier == tier, onClick = { filterTier = tier }, label = { Text("${tier.label} ($count)") })
                }
            }

            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 28.dp)) {
                items(shown, key = { it.track.trackKey }) { bottle ->
                    BottleRow(bottle = bottle, onUncork = {
                        viewModel.playStats(listOf(bottle.track), "Cellar · ${bottle.tier.label}")
                    })
                }
            }
        }
    }
}

@Composable
private fun BottleRow(bottle: CellarBottle, onUncork: () -> Unit) {
    val accent = when (bottle.tier) {
        CellarTier.FRESH -> Color(0xFF81C784)
        CellarTier.CELLAR -> Color(0xFFFFB74D)
        CellarTier.VINTAGE -> Color(0xFFB71C1C)
    }
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onUncork),
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(shape = RoundedCornerShape(14.dp), modifier = Modifier.size(48.dp).border(2.dp, accent, RoundedCornerShape(14.dp))) {
                ArtworkImage(bottle.track.title, bottle.track.artist, null, Icons.Rounded.MusicNote, Modifier.fillMaxSize())
            }
            Column(Modifier.weight(1f)) {
                Text(bottle.track.title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${bottle.track.artist} · ${bottle.tier.label} · Vintage ${bottle.vintageYear} · ${bottle.track.playCount} plays",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text("Uncork", style = MaterialTheme.typography.labelLarge, color = accent, fontWeight = FontWeight.Bold)
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Artwork & Living Studio — Visual Preview, Sleeve Styles & Spatial Explorers
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LivingStudioScreen(
    onBack: () -> Unit,
    onOpenAlchemyLab: () -> Unit,
    onOpenCoverWall: () -> Unit,
    onOpenConstellation: () -> Unit,
    onOpenGravityBuilder: () -> Unit,
    onOpenPlaylistGraph: () -> Unit,
    onOpenTimeRiver: () -> Unit,
    onOpenVaultDoors: () -> Unit,
    onOpenCellar: () -> Unit,
    onOpenDownloads: () -> Unit,
    viewModel: LivingStudioViewModel = hiltViewModel(),
) {
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val taste by viewModel.taste.collectAsStateWithLifecycle()
    val janitorReport by viewModel.janitorReport.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    var showJanitor by remember { mutableStateOf(false) }

    val activeTrack = playerState.current ?: taste?.stats?.firstOrNull()?.let {
        PlayableTrack(title = it.title, artist = it.artist, album = it.album.takeIf(String::isNotBlank))
    } ?: PlayableTrack(title = "LastWave Artwork Showcase", artist = "Live Sleeve Preview")

    val frameStyle = CoverFrameStyle.fromId(prefs.coverFrameStyle)
    var palette by remember(activeTrack.title, activeTrack.artist) {
        mutableStateOf(CoverPaletteMath.buildFromSeed(CoverPaletteMath.fallbackSeedHex(activeTrack.title, activeTrack.artist)))
    }
    LaunchedEffect(activeTrack.artworkUrl, activeTrack.title, activeTrack.artist) {
        palette = viewModel.resolveCoverPalette(activeTrack.artworkUrl, activeTrack.title, activeTrack.artist)
    }
    val accentCol = parseColorSafe(palette.vibrantHex, MaterialTheme.colorScheme.primary)
    val specLabel = VinylRitualEngine.formatSpecLabel(
        codec = playerState.audioCodec,
        bitDepth = playerState.bitDepth,
        sampleRateKHz = playerState.samplingRateKHz,
        bitrateKbps = playerState.bitrateKbps,
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Appearance & Artwork Studio") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 32.dp),
        ) {
            if (status.isNotBlank()) {
                item {
                    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                        Text(status, modifier = Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
            }

            // Hero live artwork preview stage + 4 extracted swatches
            item {
                val bg = Brush.verticalGradient(
                    listOf(accentCol.copy(alpha = 0.25f), parseColorSafe(palette.deepHex).copy(alpha = 0.85f)),
                )
                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)),
                ) {
                    Column(
                        modifier = Modifier.background(bg).padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        ArtworkSleeveShowcase(
                            track = activeTrack,
                            frameStyle = frameStyle,
                            cornerDp = prefs.coverCornerDp.dp,
                            ambientColor = accentCol,
                            isPlaying = playerState.isPlaying,
                            progressFraction = 0.35f,
                            specLabel = specLabel,
                            bassEnergy = 0.45f,
                            vocalEnergy = 0.40f,
                            highEnergy = 0.35f,
                            bleedStrength = prefs.coverBleedStrength,
                            onTogglePlay = {},
                            modifier = Modifier.size(164.dp),
                        ) {
                            ArtworkImage(
                                name = activeTrack.title,
                                artist = activeTrack.artist,
                                embeddedUrl = activeTrack.artworkUrl,
                                fallbackIcon = Icons.Rounded.MusicNote,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(frameStyle.label, color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                            Text(frameStyle.subtitle, color = Color.White.copy(alpha = 0.72f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        CoverSwatchStrip(
                            palette = palette,
                            onApplySwatch = { swatchName, hex ->
                                viewModel.saveAndApplyAlchemy("${activeTrack.title.take(12)} · $swatchName", hex)
                            },
                        )
                    }
                }
            }

            // Sleeve Frame Style & Corners & Bleed
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Player Sleeve Frame", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(CoverFrameStyle.entries, key = { it.id }) { style ->
                            FilterChip(
                                selected = frameStyle == style,
                                onClick = { viewModel.setCoverFrameStyle(style) },
                                label = { Text(style.label) },
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(8 to "Sharp", 16 to "Classic", 22 to "Squircle", 32 to "Soft").forEach { (dp, name) ->
                            FilterChip(
                                selected = prefs.coverCornerDp == dp,
                                onClick = { viewModel.setCoverCornerDp(dp) },
                                label = { Text(name) },
                            )
                        }
                    }
                    Text("Ambient Cover Bleed (${(prefs.coverBleedStrength * 100).toInt()}%)", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = prefs.coverBleedStrength,
                        onValueChange = { viewModel.setCoverBleedStrength(it) },
                    )
                }
            }

            // Visual Artwork & Discovery Explorers gallery
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Artwork & Library Explorers", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        item { ExplorerCard("Cover-Wall Gallery", "Rainbow Hue & Moods", Color(0xFF6D28D9), Icons.Rounded.ViewCarousel, onOpenCoverWall) }
                        item { ExplorerCard("Constellation Sky", "Artist Star Map", Color(0xFF0F766E), Icons.Rounded.AutoAwesome, onOpenConstellation) }
                        item { ExplorerCard("Alchemy Lab", "Swatches & QR Share", Color(0xFFB45309), Icons.Rounded.Palette, onOpenAlchemyLab) }
                        item { ExplorerCard("Time-River", "Collection by Year", Color(0xFF1D4ED8), Icons.Rounded.AutoAwesome, onOpenTimeRiver) }
                        item { ExplorerCard("Cellar", "Fresh to Vintage", Color(0xFF991B1B), Icons.Rounded.WineBar, onOpenCellar) }
                    }
                }
            }

            // Smart Cleanup & Graph tools
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Smart Music Organization", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    StudioLaunch("Gravity Playlist Builder", "Lasso art clusters by mood & energy into playlists.", onOpenGravityBuilder)
                    StudioLaunch("Playlist Constellation Graph", "Merge overlaps or split shared links between playlists.", onOpenPlaylistGraph)
                    StudioLaunch("The Janitor's Sweep", "Heal duplicates, broken tags & orphan records cleanly.", { showJanitor = true })
                    StudioLaunch("Download Aquarium", "Inspect offline codecs & storage tank budget.", onOpenDownloads)
                    StudioLaunch("Vault Door Capsules", "Place & sunset-time locked music capsules.", onOpenVaultDoors)
                }
            }

            // Live Motion & Interface Physics
            item {
                Text("Live Interface Motion & Atmosphere", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            }
            item { StudioToggle("Acoustic Glass", "Liquid Glass blur & refraction pulse smoothly with live sound.", prefs.acousticGlass) { v -> viewModel.updatePrefs { it.copy(acousticGlass = v) } } }
            item { StudioToggle("Breathing Rhythm", "Subtle 0.1 Hz & kick-locked chrome pulse while playing.", prefs.breathingShell) { v -> viewModel.updatePrefs { it.copy(breathingShell = v) } } }
            item { StudioToggle("Gravity Cover Parallax", "Cards tilt softly and artwork shifts with phone motion.", prefs.gravityShelves) { v -> viewModel.updatePrefs { it.copy(gravityShelves = v) } } }
            item { StudioToggle("Singing Karaoke Type", "Live lyrics & player headlines breathe width and weight.", prefs.singingTypography) { v -> viewModel.updatePrefs { it.copy(singingTypography = v) } } }
            item { StudioToggle("Glitch-Cut & Automix Wipe", "RGB cover slice flash on skip & vinyl wipe on Automix blends.", prefs.glitchCutTransitions) { v -> viewModel.updatePrefs { it.copy(glitchCutTransitions = v) } } }
            item { StudioToggle("Living Solar Themes", "Palette shifts subtly from dawn paper to deep night glass.", prefs.livingThemes) { v -> viewModel.updatePrefs { it.copy(livingThemes = v) } } }
            item { StudioToggle("Particle Grammar", "Hearts burst on like, bubbles rise on download, sleeve rack slides.", prefs.particleGrammar) { v -> viewModel.updatePrefs { it.copy(particleGrammar = v) } } }
            item { StudioToggle("Pocket Universe Mini-Orb", "Stretchable floating orb mini-player with radial commands.", prefs.pocketUniverseMini) { v -> viewModel.updatePrefs { it.copy(pocketUniverseMini = v) } } }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Seasonal Glass Overlays", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item { FilterChip(selected = prefs.seasonalSkin == "off", onClick = { viewModel.updatePrefs { it.copy(seasonalSkin = "off") } }, label = { Text("Off") }) }
                        item { FilterChip(selected = prefs.seasonalSkin == "auto", onClick = { viewModel.updatePrefs { it.copy(seasonalSkin = "auto") } }, label = { Text("Auto") }) }
                        items(SeasonKind.entries) { s ->
                            FilterChip(selected = prefs.seasonalSkin == s.id, onClick = { viewModel.updatePrefs { it.copy(seasonalSkin = s.id) } }, label = { Text(s.label) })
                        }
                    }
                }
            }
        }
    }

    if (showJanitor) {
        JanitorSweepSheet(
            report = janitorReport,
            onSweep = { viewModel.runJanitorSweep() },
            onDismiss = { showJanitor = false },
        )
    }
}

@Composable
private fun ExplorerCard(
    title: String,
    subtitle: String,
    tint: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = tint.copy(alpha = 0.22f),
        modifier = Modifier
            .width(156.dp)
            .height(104.dp)
            .border(1.dp, tint.copy(alpha = 0.45f), RoundedCornerShape(20.dp)),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(22.dp))
            Column {
                Text(title, color = Color.White, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, color = Color.White.copy(alpha = 0.72f), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun StudioToggle(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth().clickable { onCheckedChange(!checked) },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

@Composable
private fun StudioLaunch(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Rounded.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("Open", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        }
    }
}
