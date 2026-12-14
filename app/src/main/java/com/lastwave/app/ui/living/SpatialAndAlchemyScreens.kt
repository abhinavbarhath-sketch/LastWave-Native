package com.lastwave.app.ui.living

import android.content.Intent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.data.living.ConstellationStar
import com.lastwave.app.data.living.CoverWallMath
import com.lastwave.app.data.living.LivingThemeEngine
import com.lastwave.app.data.living.ThemeAlchemyCodec
import com.lastwave.app.data.otherworldly.engine.TrackStat
import com.lastwave.app.playback.PlayableTrack
import com.lastwave.app.ui.common.ArtworkImage
import com.lastwave.app.ui.common.ExpressiveHeader
import kotlin.math.hypot
import kotlin.math.roundToInt

// ─────────────────────────────────────────────────────────────────────────────
// #8 Track-to-Theme Alchemy Lab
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

    var presetName by remember(initialTitle) {
        mutableStateOf(initialTitle.ifBlank { playerState.current?.title ?: "Alchemy Mix" }.take(24))
    }
    var warmthShift by remember { mutableFloatStateOf(0f) }
    var importText by remember { mutableStateOf("") }
    var showQrSheet by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose { viewModel.previewAlchemyHex(null) }
    }

    val baseHex = extractedHex ?: "#7C4DFF"
    val previewHex = remember(baseHex, warmthShift) {
        if (warmthShift > 0.01f) LivingThemeEngine.blendHex(baseHex, "#FF8A3D", warmthShift)
        else if (warmthShift < -0.01f) LivingThemeEngine.blendHex(baseHex, "#29B6F6", -warmthShift)
        else baseHex
    }
    val shareCode = remember(presetName, previewHex) { ThemeAlchemyCodec.encode(presetName, previewHex) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Theme Alchemy Lab") },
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
                if (status.isNotBlank()) {
                    Text(status, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                }
                Text(
                    "Drop any cover into the crucible to extract its palette as a live theme across the whole app.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Crucible drop target
            item {
                val activeCoverTitle = initialTitle.ifBlank { playerState.current?.title ?: "Tap a cover below" }
                val activeCoverArtist = initialArtist.ifBlank { playerState.current?.artist ?: "" }
                val activeCoverUrl = initialArtworkUrl.ifBlank { playerState.current?.artworkUrl.orEmpty() }
                val previewColor = remember(previewHex) {
                    Color(runCatching { android.graphics.Color.parseColor(previewHex) }.getOrDefault(0xFF7C4DFF.toInt()))
                }
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = previewColor.copy(alpha = 0.18f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(2.dp, previewColor, RoundedCornerShape(24.dp))
                        .clickable {
                            if (activeCoverUrl.isNotBlank()) viewModel.extractFromArtwork(activeCoverUrl)
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Box(Modifier.size(82.dp).clip(RoundedCornerShape(16.dp))) {
                            ArtworkImage(
                                name = activeCoverTitle,
                                artist = activeCoverArtist,
                                embeddedUrl = activeCoverUrl.takeIf { it.isNotBlank() },
                                fallbackIcon = Icons.Rounded.MusicNote,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Crucible Seed: $previewHex", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(activeCoverTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Button(
                                onClick = {
                                    if (activeCoverUrl.isNotBlank()) {
                                        viewModel.extractFromArtwork(activeCoverUrl)
                                    } else {
                                        viewModel.setStatus("Play or pick a cover with artwork first.")
                                    }
                                },
                            ) {
                                Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Transmute Cover")
                            }
                        }
                    }
                }
            }

            // Recent / library covers to pick from
            item {
                val stats = taste?.stats.orEmpty().take(12)
                if (stats.isNotEmpty()) {
                    Text("Pick from your library", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(stats, key = { it.trackKey }) { stat ->
                            Column(
                                modifier = Modifier
                                    .width(88.dp)
                                    .clickable {
                                        presetName = stat.title.take(22)
                                        // Deterministic fallback seed if remote artwork isn't cached yet
                                        val hashHex = "#%06X".format((stat.trackKey.hashCode() and 0xFFFFFF))
                                        viewModel.previewAlchemyHex(hashHex)
                                    },
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(Modifier.size(84.dp).clip(RoundedCornerShape(14.dp))) {
                                    ArtworkImage(
                                        name = stat.title,
                                        artist = stat.artist,
                                        embeddedUrl = null,
                                        fallbackIcon = Icons.Rounded.MusicNote,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                Text(stat.title, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            // Warmth / Temperature tuning + Save + QR Share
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
                            Text("Save & Apply")
                        }
                        OutlinedButton(onClick = { showQrSheet = true }) {
                            Icon(Icons.Rounded.QrCode2, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("QR / Code")
                        }
                    }
                }
            }

            // Import shared code
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Import Theme Code", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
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
                                    viewModel.setStatus("Invalid theme code (expected LWTHEME:#RRGGBB:Name).")
                                }
                            },
                        ) { Text("Import") }
                    }
                }
            }
        }
    }

    if (showQrSheet) {
        val matrix = remember(shareCode) { ThemeAlchemyCodec.matrix(shareCode) }
        AlertDialog(
            onDismissRequest = { showQrSheet = false },
            title = { Text("Share \"$presetName\"") },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(shape = RoundedCornerShape(16.dp), color = Color.White, modifier = Modifier.size(180.dp).padding(8.dp)) {
                        Canvas(Modifier.fillMaxSize().padding(10.dp)) {
                            val cell = size.minDimension / matrix.size
                            for (y in matrix.indices) {
                                for (x in matrix[y].indices) {
                                    if (matrix[y][x]) {
                                        drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell, cell))
                                    }
                                }
                            }
                        }
                    }
                    Text(shareCode, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            clipboard.setText(AnnotatedString(shareCode))
                            viewModel.setStatus("Copied $shareCode")
                        }) {
                            Icon(Icons.Rounded.ContentCopy, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Copy")
                        }
                        OutlinedButton(onClick = {
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, "LastWave Theme Alchemy: $shareCode")
                            }
                            context.startActivity(Intent.createChooser(intent, "Share theme"))
                        }) {
                            Icon(Icons.Rounded.Share, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Share")
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showQrSheet = false }) { Text("Done") } },
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// #11 Cover-Wall Browser + #14 AR Sleeve Table (NEXT honest gate)
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CoverWallScreen(
    onBack: () -> Unit,
    viewModel: LivingStudioViewModel = hiltViewModel(),
) {
    val taste by viewModel.taste.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val gridState = rememberLazyGridState()
    val stats = taste?.stats.orEmpty()
    var pulledTrack by remember { mutableStateOf<TrackStat?>(null) }
    var showArTableDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Cover-Wall Browser") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    IconButton(onClick = { showArTableDialog = true }) {
                        Icon(Icons.Rounded.ViewInAr, contentDescription = "AR Sleeve Table")
                    }
                },
            )
        },
    ) { padding ->
        if (stats.isEmpty() && playlists.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("Play music or create playlists to populate your sleeve wall.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                state = gridState,
                contentPadding = PaddingValues(14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize().padding(padding),
            ) {
                itemsIndexed(stats, key = { _, item -> item.trackKey }) { idx, item ->
                    val col = idx % 3
                    val parallaxScale = CoverWallMath.scaleForColumn(col)
                    val parallaxOffset = (gridState.firstVisibleItemScrollOffset * (CoverWallMath.parallaxSpeedForColumn(col) - 1f))
                    val pulled = pulledTrack?.trackKey == item.trackKey
                    val popScale by animateFloatAsState(
                        targetValue = if (pulled) 1.12f else parallaxScale,
                        animationSpec = spring(),
                        label = "sleevePull",
                    )
                    Column(
                        modifier = Modifier
                            .graphicsLayer {
                                scaleX = popScale
                                scaleY = popScale
                                translationY = parallaxOffset * 0.12f
                            }
                            .gravityShelf(depth = (col % 3 + 1) * 0.45f)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { pulledTrack = item },
                    ) {
                        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(14.dp))) {
                            ArtworkImage(
                                name = item.title,
                                artist = item.artist,
                                embeddedUrl = null,
                                fallbackIcon = Icons.Rounded.MusicNote,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(item.title, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }

    pulledTrack?.let { picked ->
        AlertDialog(
            onDismissRequest = { pulledTrack = null },
            title = { Text(picked.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(180.dp).clip(RoundedCornerShape(20.dp))) {
                        ArtworkImage(
                            name = picked.title,
                            artist = picked.artist,
                            embeddedUrl = null,
                            fallbackIcon = Icons.Rounded.MusicNote,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Text("${picked.artist} · ${picked.playCount} plays", style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val idx = stats.indexOfFirst { it.trackKey == picked.trackKey }.coerceAtLeast(0)
                    val ordered = stats.drop(idx) + stats.take(idx)
                    viewModel.playStats(ordered, "Cover Wall")
                    pulledTrack = null
                }) {
                    Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Play Sleeve")
                }
            },
            dismissButton = { TextButton(onClick = { pulledTrack = null }) { Text("Put Back") } },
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
                        "Honest gate: real-world AR plane anchoring requires ARCore Session runtime. Below is the spatial tabletop pile layout ready for ARCore anchor binding:",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                        contentAlignment = Alignment.Center,
                    ) {
                        stats.take(5).forEachIndexed { idx, s ->
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .graphicsLayer {
                                        translationX = (idx - 2) * 34f
                                        translationY = (idx % 2) * 14f - 8f
                                        rotationZ = (idx - 2) * 9f
                                        rotationX = 36f
                                    }
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        viewModel.playStats(listOf(s), "AR Table Pile")
                                        showArTableDialog = false
                                    },
                            ) {
                                ArtworkImage(
                                    name = s.title,
                                    artist = s.artist,
                                    embeddedUrl = null,
                                    fallbackIcon = Icons.Rounded.MusicNote,
                                    modifier = Modifier.fillMaxSize(),
                                )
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
// #12 Constellation Home — Interactive Taste Sky
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConstellationHomeScreen(
    onBack: () -> Unit,
    viewModel: LivingStudioViewModel = hiltViewModel(),
) {
    val sky by viewModel.sky.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    var pan by remember { mutableStateOf(Offset.Zero) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var selectedStar by remember { mutableStateOf<ConstellationStar?>(null) }

    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Constellation Home") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Brush.verticalGradient(listOf(Color(0xFF04060F), Color(0xFF0B1024), Color(0xFF05060D))))
                .pointerInput(sky) {
                    detectTransformGestures { _, panDelta, zoomDelta, _ ->
                        pan += panDelta
                        zoom = (zoom * zoomDelta).coerceIn(0.7f, 2.8f)
                    }
                },
        ) {
            val nowArtist = playerState.current?.artist?.trim()?.lowercase().orEmpty()
            var canvasSize by remember { mutableStateOf(Size.Zero) }

            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(sky, pan, zoom) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            pan += dragAmount
                        }
                    },
            ) {
                canvasSize = size
                val w = size.width
                val h = size.height
                fun toScreen(xNorm: Float, yNorm: Float): Offset =
                    Offset((xNorm - 0.5f) * w * zoom + w / 2f + pan.x, (yNorm - 0.5f) * h * zoom + h / 2f + pan.y)

                for (link in sky.links) {
                    val a = sky.stars.getOrNull(link.fromIndex) ?: continue
                    val b = sky.stars.getOrNull(link.toIndex) ?: continue
                    drawLine(
                        color = primary.copy(alpha = 0.25f),
                        start = toScreen(a.xNorm, a.yNorm),
                        end = toScreen(b.xNorm, b.yNorm),
                        strokeWidth = 2f,
                        cap = StrokeCap.Round,
                    )
                }

                for (star in sky.stars) {
                    val pos = toScreen(star.xNorm, star.yNorm)
                    val isPlayingStar = nowArtist.isNotBlank() && star.id.contains(nowArtist)
                    val r = (6f + star.magnitude * 14f) * if (isPlayingStar) 1.35f else 1f
                    val starColor = if (isPlayingStar) Color(0xFFFFE082) else Color.hsl(
                        hue = (210f - star.warmth * 170f).coerceIn(0f, 360f),
                        saturation = 0.75f,
                        lightness = 0.72f,
                    )
                    if (isPlayingStar || star.magnitude > 0.55f) {
                        drawCircle(starColor.copy(alpha = 0.22f), radius = r * 2.2f, center = pos)
                    }
                    drawCircle(starColor, radius = r, center = pos)
                }
            }

            // Star chips for accessible tapping & labels
            LazyRow(
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp),
                contentPadding = PaddingValues(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(sky.stars.take(15), key = { it.id }) { star ->
                    FilterChip(
                        selected = selectedStar?.id == star.id,
                        onClick = { selectedStar = star },
                        label = { Text("${star.artist} (${star.trackCount})") },
                    )
                }
            }

            Text(
                text = "Drag to fly · Pinch to zoom · ${sky.stars.size} artist stars",
                color = Color.White.copy(alpha = 0.72f),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp),
            )
        }
    }

    selectedStar?.let { star ->
        AlertDialog(
            onDismissRequest = { selectedStar = null },
            title = { Text(star.artist) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${star.trackCount} songs in your taste sky", style = MaterialTheme.typography.bodySmall)
                    star.topTracks.take(5).forEach { t ->
                        Text("• ${t.title} (${t.playCount} plays)", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.playStats(star.topTracks, "${star.artist} Constellation")
                    selectedStar = null
                }) { Text("Play Constellation") }
            },
            dismissButton = { TextButton(onClick = { selectedStar = null }) { Text("Close") } },
        )
    }
}
