package com.lastwave.app.ui.living

import android.content.Intent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ViewInAr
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.data.living.ConstellationStar
import com.lastwave.app.data.living.CoverMoodFilter
import com.lastwave.app.data.living.CoverPaletteMath
import com.lastwave.app.data.living.CoverWallMath
import com.lastwave.app.data.living.ThemeAlchemyCodec
import com.lastwave.app.data.otherworldly.engine.TrackStat
import com.lastwave.app.ui.common.ArtworkImage
import kotlin.math.abs
import kotlin.math.roundToInt

// ─────────────────────────────────────────────────────────────────────────────
// #8 Track-to-Theme Alchemy Lab — Cover Palette Swatches + Live Preview + QR
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemeAlchemyLabScreen(
    onBack: () -> Unit,
    initialTitle: String = "",
    initialArtist: String = "",
    initialArtworkUrl: String = "",
    viewModel: LivingStudioViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val taste by viewModel.taste.collectAsStateWithLifecycle()
    val extractedHex by viewModel.extractedHex.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()

    val currentTrack = playerState.current
    val activeCoverUrl = initialArtworkUrl.ifBlank { currentTrack?.artworkUrl.orEmpty() }
    val activeCoverTitle = initialTitle.ifBlank { currentTrack?.title ?: "Current Mix" }
    val activeCoverArtist = initialArtist.ifBlank { currentTrack?.artist ?: "LastWave" }

    var presetName by remember(activeCoverTitle) { mutableStateOf(activeCoverTitle.take(22).ifBlank { "Alchemy" }) }
    var warmthShift by remember { mutableFloatStateOf(0f) }
    var importText by remember { mutableStateOf("") }
    var showQrSheet by remember { mutableStateOf(false) }

    LaunchedEffect(activeCoverUrl) {
        if (activeCoverUrl.isNotBlank() && extractedHex == null) {
            viewModel.extractFromArtwork(activeCoverUrl)
        }
    }

    val rawHex = extractedHex ?: CoverPaletteMath.fallbackSeedHex(activeCoverTitle, activeCoverArtist)
    val previewHex = remember(rawHex, warmthShift) {
        val target = if (warmthShift >= 0f) "#FF9E57" else "#4CC9F0"
        com.lastwave.app.data.living.LivingThemeEngine.blendHex(rawHex, target, abs(warmthShift).coerceIn(0f, 0.7f))
    }
    val palette = remember(previewHex) { CoverPaletteMath.buildFromSeed(previewHex) }
    val shareCode = remember(presetName, previewHex) { ThemeAlchemyCodec.encode(presetName, previewHex) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Theme Alchemy Lab") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    TextButton(onClick = { viewModel.previewAlchemyHex(null); onBack() }) { Text("Reset") }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (status.isNotBlank()) {
                item {
                    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                        Text(status, modifier = Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
            }

            // Live gradient crucible showing artwork + 4 extracted color swatches
            item {
                val glowBg = Brush.linearGradient(
                    listOf(
                        parseColorSafe(palette.vibrantHex).copy(alpha = 0.28f),
                        parseColorSafe(palette.deepHex).copy(alpha = 0.85f),
                    ),
                )
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(glowBg),
                ) {
                    Column(Modifier.background(glowBg).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                shadowElevation = 12.dp,
                                modifier = Modifier.size(92.dp),
                            ) {
                                ArtworkImage(
                                    name = activeCoverTitle,
                                    artist = activeCoverArtist,
                                    embeddedUrl = activeCoverUrl.takeIf { it.isNotBlank() },
                                    fallbackIcon = Icons.Rounded.MusicNote,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(activeCoverTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(activeCoverArtist, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.78f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("Seed: $previewHex", style = MaterialTheme.typography.labelMedium, color = parseColorSafe(palette.rimGlowHex))
                                Button(
                                    onClick = {
                                        if (activeCoverUrl.isNotBlank()) viewModel.extractFromArtwork(activeCoverUrl)
                                        else viewModel.previewAlchemyHex(CoverPaletteMath.fallbackSeedHex(activeCoverTitle, activeCoverArtist))
                                    },
                                ) {
                                    Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Extract Cover Colors")
                                }
                            }
                        }

                        CoverSwatchStrip(
                            palette = palette,
                            onApplySwatch = { _, swatchHex -> viewModel.previewAlchemyHex(swatchHex) },
                        )
                    }
                }
            }

            // Library covers strip
            item {
                val stats = taste?.stats.orEmpty().take(16)
                if (stats.isNotEmpty()) {
                    Text("Pick from your library covers", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(stats, key = { it.trackKey }) { stat ->
                            Column(
                                modifier = Modifier
                                    .width(88.dp)
                                    .clickable {
                                        presetName = stat.title.take(22)
                                        val hashHex = CoverPaletteMath.fallbackSeedHex(stat.title, stat.artist)
                                        viewModel.previewAlchemyHex(hashHex)
                                    },
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Surface(shape = RoundedCornerShape(14.dp), modifier = Modifier.size(84.dp)) {
                                    ArtworkImage(
                                        name = stat.title,
                                        artist = stat.artist,
                                        embeddedUrl = null,
                                        fallbackIcon = Icons.Rounded.MusicNote,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(stat.title, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            // Warmth tuning + Save + QR Share
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Cool ↔ Warm Shift", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = warmthShift,
                        onValueChange = {
                            warmthShift = it
                            viewModel.previewAlchemyHex(previewHex)
                        },
                        valueRange = -0.6f..0.6f,
                    )
                    OutlinedTextField(
                        value = presetName,
                        onValueChange = { presetName = it },
                        label = { Text("Theme name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { viewModel.saveAndApplyAlchemy(presetName, previewHex) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Save & Apply Theme")
                        }
                        OutlinedButton(onClick = { showQrSheet = true }) {
                            Icon(Icons.Rounded.QrCode2, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("QR / Code")
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Import Shared Theme Code", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = importText,
                            onValueChange = { importText = it },
                            placeholder = { Text("LWTHEME:#7C4DFF:Midnight") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(
                            onClick = {
                                val decoded = ThemeAlchemyCodec.decode(importText)
                                if (decoded != null) {
                                    presetName = decoded.name
                                    viewModel.saveAndApplyAlchemy(decoded.name, decoded.hex)
                                    importText = ""
                                } else {
                                    viewModel.setStatus("Expected format LWTHEME:#RRGGBB:Name")
                                }
                            },
                        ) { Text("Import") }
                    }
                }
            }
        }
    }

    if (showQrSheet) {
        val qrMatrix = remember(shareCode) { ThemeAlchemyCodec.matrix(shareCode) }
        AlertDialog(
            onDismissRequest = { showQrSheet = false },
            title = { Text("Share \"$presetName\"") },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Canvas(
                        modifier = Modifier
                            .size(180.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White)
                            .padding(12.dp),
                    ) {
                        val n = qrMatrix.size
                        val cell = size.width / n
                        for (y in 0 until n) {
                            for (x in 0 until n) {
                                if (qrMatrix[y][x]) {
                                    drawRect(Color.Black, topLeft = Offset(x * cell, y * cell), size = Size(cell, cell))
                                }
                            }
                        }
                    }
                    Text(shareCode, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            clipboard.setText(AnnotatedString(shareCode))
                            viewModel.setStatus("Copied theme code.")
                        }) {
                            Icon(Icons.Rounded.ContentCopy, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Copy")
                        }
                        Button(onClick = {
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, shareCode)
                            }
                            context.startActivity(Intent.createChooser(send, "Share LastWave Theme"))
                        }) {
                            Icon(Icons.Rounded.Share, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Share")
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showQrSheet = false }) { Text("Close") } },
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// #11 Cover-Wall Browser + Hue Spectrum Sort + Mood Filter + #14 AR Gate
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CoverWallScreen(
    onBack: () -> Unit,
    viewModel: LivingStudioViewModel = hiltViewModel(),
) {
    val taste by viewModel.taste.collectAsStateWithLifecycle()
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val gridState = rememberLazyGridState()
    var pulledTrack by remember { mutableStateOf<TrackStat?>(null) }
    var showArTableDialog by remember { mutableStateOf(false) }
    var moodFilter by remember { mutableStateOf(CoverMoodFilter.ALL) }
    val sortMode = prefs.coverWallSort

    val sortedAndFiltered = remember(taste, sortMode, moodFilter) {
        val raw = taste?.stats.orEmpty()
        val features = taste?.features.orEmpty()
        val filtered = raw.filter { s ->
            val seed = CoverPaletteMath.fallbackSeedHex(s.title, s.artist)
            val hue = CoverPaletteMath.hexToHsl(seed).first
            val intensity = features[s.trackKey]?.intensity ?: 0.5f
            CoverPaletteMath.matchesMood(hue, intensity, moodFilter)
        }
        when (sortMode) {
            "hue" -> filtered.sortedBy { s ->
                CoverPaletteMath.hexToHsl(CoverPaletteMath.fallbackSeedHex(s.title, s.artist)).first
            }
            "artist" -> filtered.sortedBy { it.artist.lowercase() }
            else -> filtered.sortedByDescending { it.playCount }
        }.take(96)
    }

    val scrollOffset by remember {
        derivedStateOf { gridState.firstVisibleItemScrollOffset + gridState.firstVisibleItemIndex * 180 }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Cover-Wall Gallery") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    TextButton(onClick = { showArTableDialog = true }) {
                        Icon(Icons.Rounded.ViewInAr, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("AR Table")
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (status.isNotBlank()) {
                Text(status, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
            // Sort & Color Mood filters right above the wall
            LazyRow(
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(listOf("hue" to "Rainbow Hue", "plays" to "Most Played", "artist" to "Artist A–Z"), key = { it.first }) { (id, label) ->
                    FilterChip(
                        selected = sortMode == id,
                        onClick = { viewModel.setCoverWallSort(id) },
                        label = { Text(label) },
                    )
                }
            }
            LazyRow(
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(CoverMoodFilter.entries, key = { it.id }) { m ->
                    FilterChip(
                        selected = moodFilter == m,
                        onClick = { moodFilter = m },
                        label = { Text(m.label) },
                    )
                }
            }

            if (sortedAndFiltered.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "No matching sleeves yet — play music or choose \"All\".",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    state = gridState,
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    itemsIndexed(sortedAndFiltered, key = { _, t -> t.trackKey }) { index, item ->
                        val col = index % 3
                        val colSpeed = CoverWallMath.parallaxSpeedForColumn(col)
                        val isPulled = pulledTrack?.trackKey == item.trackKey
                        val pullScale by animateFloatAsState(
                            targetValue = CoverWallMath.scaleForColumn(col, if (isPulled) 1f else 0f),
                            animationSpec = spring(dampingRatio = 0.72f, stiffness = 360f),
                            label = "coverPullScale",
                        )
                        val rimSeed = remember(item.trackKey) { CoverPaletteMath.fallbackSeedHex(item.title, item.artist) }
                        val parallaxOffset = ((scrollOffset % 600) - 300) * (colSpeed - 1f) * 0.25f

                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shadowElevation = 6.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .graphicsLayer {
                                    scaleX = pullScale
                                    scaleY = pullScale
                                    translationY = parallaxOffset * 0.10f
                                }
                                .gravityShelf(depth = (col % 3 + 1) * 0.40f)
                                .border(
                                    1.dp,
                                    parseColorSafe(rimSeed).copy(alpha = 0.42f),
                                    RoundedCornerShape(16.dp),
                                )
                                .clickable { pulledTrack = item },
                        ) {
                            Box(Modifier.fillMaxSize()) {
                                ArtworkImage(
                                    name = item.title,
                                    artist = item.artist,
                                    embeddedUrl = null,
                                    fallbackIcon = Icons.Rounded.MusicNote,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .align(Alignment.BottomCenter)
                                        .background(
                                            Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))),
                                        )
                                        .padding(horizontal = 6.dp, vertical = 5.dp),
                                ) {
                                    Text(
                                        item.title,
                                        color = Color.White,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pulledTrack?.let { picked ->
        val seedHex = remember(picked.trackKey) { CoverPaletteMath.fallbackSeedHex(picked.title, picked.artist) }
        val palette = remember(seedHex) { CoverPaletteMath.buildFromSeed(seedHex) }
        AlertDialog(
            onDismissRequest = { pulledTrack = null },
            title = { Text(picked.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(shape = RoundedCornerShape(20.dp), shadowElevation = 12.dp, modifier = Modifier.size(184.dp)) {
                        ArtworkImage(
                            name = picked.title,
                            artist = picked.artist,
                            embeddedUrl = null,
                            fallbackIcon = Icons.Rounded.MusicNote,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Text("${picked.artist} · ${picked.playCount} plays", style = MaterialTheme.typography.bodyMedium)
                    CoverSwatchStrip(
                        palette = palette,
                        onApplySwatch = { swatchLabel, hex ->
                            viewModel.saveAndApplyAlchemy("${picked.title.take(14)} · $swatchLabel", hex)
                        },
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        viewModel.addStatsToQueue(listOf(picked))
                        pulledTrack = null
                    }) {
                        Icon(Icons.AutoMirrored.Rounded.QueueMusic, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Queue")
                    }
                    Button(onClick = {
                        val idx = sortedAndFiltered.indexOfFirst { it.trackKey == picked.trackKey }.coerceAtLeast(0)
                        val ordered = sortedAndFiltered.drop(idx) + sortedAndFiltered.take(idx)
                        viewModel.playStats(ordered, "Cover Wall")
                        pulledTrack = null
                    }) {
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Play")
                    }
                }
            },
            dismissButton = { TextButton(onClick = { pulledTrack = null }) { Text("Close") } },
        )
    }

    if (showArTableDialog) {
        val arStatus = viewModel.arCoreStatus
        AlertDialog(
            onDismissRequest = { showArTableDialog = false },
            title = { Text("AR Sleeve Table (NEXT)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        arStatus.reason,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "Honest gate: AR plane anchoring requires ARCore runtime + camera permission. Tabletop pile preview (tap any sleeve to play):",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(148.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                        contentAlignment = Alignment.Center,
                    ) {
                        sortedAndFiltered.take(5).forEachIndexed { idx, s ->
                            Box(
                                modifier = Modifier
                                    .size(76.dp)
                                    .graphicsLayer {
                                        translationX = (idx - 2) * 36f
                                        translationY = (idx % 2) * 14f - 8f
                                        rotationZ = (idx - 2) * 9f
                                        rotationX = 34f
                                    }
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        viewModel.playStats(listOf(s), "AR Table Pile")
                                        showArTableDialog = false
                                    },
                            ) {
                                ArtworkImage(s.title, s.artist, null, Icons.Rounded.MusicNote, Modifier.fillMaxSize())
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showArTableDialog = false }) { Text("Close") } },
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// #12 Constellation Home — Artwork Star Nodes + Artist Labels + Constellation Arcs
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConstellationHomeScreen(
    onBack: () -> Unit,
    viewModel: LivingStudioViewModel = hiltViewModel(),
) {
    val sky by viewModel.sky.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val density = LocalDensity.current
    var pan by remember { mutableStateOf(Offset.Zero) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var selectedStar by remember { mutableStateOf<ConstellationStar?>(null) }

    val primary = MaterialTheme.colorScheme.primary
    val nowArtist = playerState.current?.artist?.trim()?.lowercase().orEmpty()
    val skyTint = remember(nowArtist, primary) {
        if (nowArtist.isNotBlank()) parseColorSafe(CoverPaletteMath.fallbackSeedHex(nowArtist, nowArtist), primary) else primary
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Constellation Sky") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    if (pan != Offset.Zero || zoom != 1f) {
                        TextButton(onClick = { pan = Offset.Zero; zoom = 1f }) { Text("Center") }
                    }
                },
            )
        },
    ) { padding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(
                    Brush.radialGradient(
                        listOf(
                            skyTint.copy(alpha = 0.22f),
                            Color(0xFF0A0F1F),
                            Color(0xFF04060D),
                        ),
                    ),
                )
                .pointerInput(sky) {
                    detectTransformGestures { _, panDelta, zoomDelta, _ ->
                        pan += panDelta
                        zoom = (zoom * zoomDelta).coerceIn(0.7f, 2.6f)
                    }
                }
                .pointerInput(sky) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        pan += dragAmount
                    }
                },
        ) {
            val wPx = with(density) { maxWidth.toPx() }
            val hPx = with(density) { maxHeight.toPx() }
            fun toScreen(xNorm: Float, yNorm: Float): Offset =
                Offset((xNorm - 0.5f) * wPx * zoom + wPx / 2f + pan.x, (yNorm - 0.5f) * hPx * zoom + hPx / 2f + pan.y)

            // Smooth constellation arcs & ambient micro-star dust behind artwork stars
            Canvas(modifier = Modifier.fillMaxSize()) {
                val starRnd = kotlin.random.Random(77)
                for (i in 0 until 75) {
                    val sx = starRnd.nextFloat() * size.width
                    val sy = starRnd.nextFloat() * size.height
                    drawCircle(Color.White.copy(alpha = 0.14f + starRnd.nextFloat() * 0.26f), radius = 1f + starRnd.nextFloat() * 1.4f, center = Offset(sx, sy))
                }
                for (link in sky.links) {
                    val a = sky.stars.getOrNull(link.fromIndex) ?: continue
                    val b = sky.stars.getOrNull(link.toIndex) ?: continue
                    val pA = toScreen(a.xNorm, a.yNorm)
                    val pB = toScreen(b.xNorm, b.yNorm)
                    val mid = Offset((pA.x + pB.x) / 2f, (pA.y + pB.y) / 2f - 26f)
                    val path = Path().apply {
                        moveTo(pA.x, pA.y)
                        quadraticTo(mid.x, mid.y, pB.x, pB.y)
                    }
                    drawPath(
                        path = path,
                        brush = Brush.linearGradient(listOf(skyTint.copy(alpha = 0.36f), primary.copy(alpha = 0.28f)), start = pA, end = pB),
                        style = Stroke(width = 2.2f, cap = StrokeCap.Round),
                    )
                }
            }

            // Real circular artwork thumbnails + crisp artist name tags for top 28 stars
            sky.stars.take(28).forEach { star ->
                val pos = toScreen(star.xNorm, star.yNorm)
                val isPlayingStar = nowArtist.isNotBlank() && star.id.contains(nowArtist)
                val isPicked = selectedStar?.id == star.id
                val sizeDp = (34f + star.magnitude * 26f) * (if (isPlayingStar || isPicked) 1.18f else 1f)
                val sizePx = with(density) { sizeDp.dp.toPx() }
                val starTint = if (isPlayingStar) Color(0xFFFFD54F) else parseColorSafe(CoverPaletteMath.fallbackSeedHex(star.artist, star.artist), primary)
                val repTrack = star.topTracks.firstOrNull()

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .offset { IntOffset((pos.x - sizePx / 2f).roundToInt(), (pos.y - sizePx / 2f).roundToInt()) }
                        .clickable { selectedStar = star },
                ) {
                    Surface(
                        shape = CircleShape,
                        shadowElevation = if (isPlayingStar || isPicked) 14.dp else 4.dp,
                        modifier = Modifier
                            .size(sizeDp.dp)
                            .border(
                                width = if (isPlayingStar || isPicked) 2.2.dp else 1.2.dp,
                                color = starTint,
                                shape = CircleShape,
                            ),
                    ) {
                        ArtworkImage(
                            name = repTrack?.title ?: star.artist,
                            artist = star.artist,
                            embeddedUrl = null,
                            fallbackIcon = Icons.Rounded.MusicNote,
                            modifier = Modifier.fillMaxSize().clip(CircleShape),
                        )
                    }
                    Spacer(Modifier.height(3.dp))
                    Surface(
                        shape = CircleShape,
                        color = if (isPicked) starTint else Color.Black.copy(alpha = 0.58f),
                    ) {
                        Text(
                            text = star.artist,
                            color = if (isPicked) Color.Black else Color.White.copy(alpha = 0.92f),
                            fontSize = 9.sp,
                            fontWeight = if (isPlayingStar || isPicked) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp),
                        )
                    }
                }
            }

            if (sky.stars.isEmpty()) {
                Text(
                    "Listen to tracks to populate your artist Constellation Sky.",
                    color = Color.White.copy(alpha = 0.78f),
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                )
            } else {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.52f),
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 10.dp),
                ) {
                    Text(
                        text = "Drag & pinch · Tap any artist star (${sky.stars.size} stars)",
                        color = Color.White.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    )
                }
            }

            selectedStar?.let { star ->
                val rep = star.topTracks.firstOrNull()
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                    tonalElevation = 8.dp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(14.dp),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Surface(shape = CircleShape, modifier = Modifier.size(52.dp)) {
                                ArtworkImage(
                                    name = rep?.title ?: star.artist,
                                    artist = star.artist,
                                    embeddedUrl = null,
                                    fallbackIcon = Icons.Rounded.MusicNote,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            Column(Modifier.weight(1f)) {
                                Text(star.artist, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text("${star.trackCount} tracks · Top: ${rep?.title ?: "Mix"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            TextButton(onClick = { selectedStar = null }) { Text("Close") }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    viewModel.playStats(star.topTracks, "Constellation · ${star.artist}")
                                    selectedStar = null
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Play Artist Mix")
                            }
                            OutlinedButton(
                                onClick = {
                                    viewModel.addStatsToQueue(star.topTracks.take(5))
                                    selectedStar = null
                                },
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.QueueMusic, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Queue Top 5")
                            }
                        }
                    }
                }
            }
        }
    }
}
