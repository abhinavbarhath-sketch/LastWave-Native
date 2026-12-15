package com.lastwave.app.ui.living

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CallSplit
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MergeType
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.data.living.AquariumFish
import com.lastwave.app.data.living.CoverPaletteMath
import com.lastwave.app.data.living.CrystalCollectionEngine
import com.lastwave.app.data.living.GravityClusterEngine
import com.lastwave.app.data.living.GravityNode
import com.lastwave.app.data.living.JanitorAuditReport
import com.lastwave.app.data.living.PlaylistGraphNode
import com.lastwave.app.data.otherworldly.engine.TasteFeatures
import com.lastwave.app.data.otherworldly.engine.TrackStat
import com.lastwave.app.data.playlist.SavedPlaylist
import com.lastwave.app.ui.common.ArtworkImage
import com.lastwave.app.ui.common.ExpressiveModalSheet
import com.lastwave.app.ui.common.PlaylistCover
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

// ─────────────────────────────────────────────────────────────────────────────
// #15 Gravity Playlist Builder — Real Artwork Bubbles + Lasso Cluster Save
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GravityPlaylistBuilderScreen(
    onBack: () -> Unit,
    viewModel: LivingStudioViewModel = hiltViewModel(),
) {
    val taste by viewModel.taste.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val density = LocalDensity.current

    val nodes = remember(taste) {
        val snap = taste ?: return@remember mutableStateListOf<GravityNode>()
        val seeded = GravityClusterEngine.seedNodes(snap.stats, snap.features, limit = 24)
        mutableStateListOf<GravityNode>().apply { addAll(seeded) }
    }
    var tick by remember { mutableIntStateOf(0) }
    val lassoNorm = remember { mutableStateListOf<Pair<Float, Float>>() }
    var captured by remember { mutableStateOf<List<TrackStat>>(emptyList()) }
    var clusterName by remember { mutableStateOf("Gravity Mix") }
    var showSaveDialog by remember { mutableStateOf(false) }

    LaunchedEffect(nodes.size) {
        if (nodes.isEmpty()) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            delay(33L)
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1_000_000_000f).coerceIn(0.005f, 0.04f)
            last = now
            GravityClusterEngine.step(nodes, dt)
            tick++
        }
    }

    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Gravity Playlist Builder") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    if (captured.isNotEmpty()) {
                        TextButton(onClick = { showSaveDialog = true }) { Text("Save (${captured.size})") }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (status.isNotBlank()) {
                Text(status, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = primary, style = MaterialTheme.typography.labelLarge)
            }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Text(
                    "Similar artists & energy attract naturally. Draw a lasso circle around any artwork cluster to turn it into a playlist.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp),
                )
            }

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(12.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(
                        Brush.radialGradient(
                            listOf(primary.copy(alpha = 0.14f), MaterialTheme.colorScheme.surfaceContainerLowest),
                        ),
                    )
                    .pointerInput(nodes.size) {
                        detectDragGestures(
                            onDragStart = { start ->
                                lassoNorm.clear()
                                lassoNorm += (start.x / size.width) to (start.y / size.height)
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                lassoNorm += (change.position.x / size.width).coerceIn(0f, 1f) to
                                    (change.position.y / size.height).coerceIn(0f, 1f)
                            },
                            onDragEnd = {
                                val selected = GravityClusterEngine.selectInsideLasso(nodes, lassoNorm).map { it.track }
                                if (selected.isNotEmpty()) {
                                    captured = selected
                                    clusterName = "${selected.first().artist} Gravity Mix"
                                    showSaveDialog = true
                                } else {
                                    lassoNorm.clear()
                                }
                            },
                        )
                    },
            ) {
                @Suppress("UNUSED_EXPRESSION")
                tick
                val wPx = with(density) { maxWidth.toPx() }
                val hPx = with(density) { maxHeight.toPx() }

                // Dashed glowing lasso loop
                Canvas(Modifier.fillMaxSize()) {
                    if (lassoNorm.size > 2) {
                        val path = Path().apply {
                            moveTo(lassoNorm.first().first * size.width, lassoNorm.first().second * size.height)
                            for (i in 1 until lassoNorm.size) {
                                lineTo(lassoNorm[i].first * size.width, lassoNorm[i].second * size.height)
                            }
                            close()
                        }
                        drawPath(path, secondary.copy(alpha = 0.18f))
                        drawPath(
                            path,
                            primary,
                            style = Stroke(width = 4f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))),
                        )
                    }
                }

                // Artwork bubbles positioned by live physics
                nodes.forEach { n ->
                    val inLasso = captured.any { it.trackKey == n.track.trackKey }
                    val bubbleDp = (38f + n.intensity * 14f)
                    val bubblePx = with(density) { bubbleDp.dp.toPx() }
                    val cx = n.x * wPx
                    val cy = n.y * hPx
                    val rimCol = if (inLasso) primary else parseColorSafe(CoverPaletteMath.fallbackSeedHex(n.track.title, n.track.artist), secondary)
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.offset { IntOffset((cx - bubblePx / 2f).roundToInt(), (cy - bubblePx / 2f).roundToInt()) },
                    ) {
                        Surface(
                            shape = CircleShape,
                            shadowElevation = 6.dp,
                            modifier = Modifier
                                .size(bubbleDp.dp)
                                .border(2.dp, rimCol, CircleShape),
                        ) {
                            ArtworkImage(n.track.title, n.track.artist, null, Icons.Rounded.MusicNote, Modifier.fillMaxSize())
                        }
                        Surface(shape = CircleShape, color = Color.Black.copy(alpha = 0.56f)) {
                            Text(
                                n.track.title.take(12),
                                color = Color.White,
                                fontSize = 8.sp,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSaveDialog && captured.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false; lassoNorm.clear() },
            title = { Text("Save ${captured.size}-Track Cluster") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(captured.take(5).joinToString(", ") { it.title }, style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = clusterName,
                        onValueChange = { clusterName = it },
                        label = { Text("Playlist name") },
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.saveGravityCluster(clusterName, captured)
                    showSaveDialog = false
                    lassoNorm.clear()
                }) { Text("Create Playlist") }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false; lassoNorm.clear() }) { Text("Cancel") }
            },
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// #16 Playlist Constellation Graph — Artwork Nodes + Curved Shared Links
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistGraphScreen(
    onBack: () -> Unit,
    viewModel: LivingStudioViewModel = hiltViewModel(),
) {
    val graph by viewModel.graph.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val nodes = graph.first
    val edges = graph.second
    val density = LocalDensity.current

    var draggedId by remember { mutableStateOf<Long?>(null) }
    var dragOffsets by remember { mutableStateOf<Map<Long, Pair<Float, Float>>>(emptyMap()) }
    var selectedPair by remember { mutableStateOf<Pair<SavedPlaylist, SavedPlaylist>?>(null) }

    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Playlist Constellation Graph") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (status.isNotBlank()) {
                Text(status, color = primary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.labelLarge)
            }
            Text(
                "Drag two playlist sleeves together to merge overlapping tracks, or tap any link.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(12.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest),
            ) {
                val wPx = with(density) { maxWidth.toPx() }
                val hPx = with(density) { maxHeight.toPx() }

                fun posOf(n: PlaylistGraphNode): Offset {
                    val o = dragOffsets[n.playlist.id]
                    val xn = o?.first ?: n.xNorm
                    val yn = o?.second ?: n.yNorm
                    return Offset(xn * wPx, yn * hPx)
                }

                Canvas(Modifier.fillMaxSize()) {
                    for (edge in edges) {
                        val a = nodes.firstOrNull { it.playlist.id == edge.fromId } ?: continue
                        val b = nodes.firstOrNull { it.playlist.id == edge.toId } ?: continue
                        val pA = posOf(a)
                        val pB = posOf(b)
                        val mid = Offset((pA.x + pB.x) / 2f, (pA.y + pB.y) / 2f - 28f)
                        val curve = Path().apply {
                            moveTo(pA.x, pA.y)
                            quadraticTo(mid.x, mid.y, pB.x, pB.y)
                        }
                        drawPath(
                            curve,
                            color = tertiary.copy(alpha = 0.65f),
                            style = Stroke(width = (2f + edge.totalWeight.coerceAtMost(6)).dp.toPx() * 0.45f, cap = StrokeCap.Round),
                        )
                    }
                }

                nodes.forEach { n ->
                    val p = posOf(n)
                    val nodeDp = 62.dp
                    val nodePx = with(density) { nodeDp.toPx() }
                    val isDragging = draggedId == n.playlist.id
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .offset { IntOffset((p.x - nodePx / 2f).roundToInt(), (p.y - nodePx / 2f).roundToInt()) }
                            .pointerInput(n.playlist.id, nodes) {
                                detectDragGestures(
                                    onDragStart = { draggedId = n.playlist.id },
                                    onDrag = { change, delta ->
                                        change.consume()
                                        val cur = dragOffsets[n.playlist.id] ?: (n.xNorm to n.yNorm)
                                        val nx = (cur.first + delta.x / wPx).coerceIn(0.10f, 0.90f)
                                        val ny = (cur.second + delta.y / hPx).coerceIn(0.10f, 0.90f)
                                        dragOffsets = dragOffsets + (n.playlist.id to (nx to ny))
                                    },
                                    onDragEnd = {
                                        val curPos = posOf(n)
                                        val partner = nodes.firstOrNull { other ->
                                            other.playlist.id != n.playlist.id &&
                                                hypot(posOf(other).x - curPos.x, posOf(other).y - curPos.y) < nodePx * 1.15f
                                        }
                                        if (partner != null) selectedPair = n.playlist to partner.playlist
                                        draggedId = null
                                    },
                                )
                            },
                    ) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            shadowElevation = if (isDragging) 14.dp else 6.dp,
                            modifier = Modifier
                                .size(nodeDp)
                                .border(2.dp, if (isDragging) tertiary else primary.copy(alpha = 0.7f), RoundedCornerShape(16.dp)),
                        ) {
                            DynamicCoverMosaic(playlist = n.playlist, cornerRadius = 14.dp, modifier = Modifier.fillMaxSize())
                        }
                        Spacer(Modifier.height(3.dp))
                        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                            Text(
                                "${n.playlist.title.take(14)} (${n.playlist.tracks.size})",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    selectedPair?.let { (a, b) ->
        AlertDialog(
            onDismissRequest = { selectedPair = null },
            title = { Text("Bridge \"${a.title}\" & \"${b.title}\"") },
            text = { Text("Merge all unique songs into a single collection, or extract shared overlapping songs into their own playlist.") },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { viewModel.mergePlaylists(a, b); selectedPair = null }) {
                        Icon(Icons.Rounded.MergeType, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Merge")
                    }
                    OutlinedButton(onClick = { viewModel.splitShared(a, b); selectedPair = null }) {
                        Icon(Icons.Rounded.CallSplit, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Split Shared")
                    }
                }
            },
            dismissButton = { TextButton(onClick = { selectedPair = null }) { Text("Cancel") } },
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// #18 Crystal Collections — Prism-Clipped Playlist Artwork Gems + Gloss
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun CrystalCollectionsShelf(
    playlists: List<SavedPlaylist>,
    features: Map<String, TasteFeatures>,
    onOpenPlaylist: (Long) -> Unit,
    onPolishPlaylist: (SavedPlaylist) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier,
    ) {
        items(playlists, key = { it.id }) { pl ->
            val spec = remember(pl.id, pl.tracks.size, pl.title) {
                CrystalCollectionEngine.specFor(pl, features)
            }
            val crystalShape = remember(spec.vertices) {
                GenericShape { size, _ ->
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val scaleX = size.width * 0.44f
                    val scaleY = (size.height * 0.42f) / spec.elongation.coerceAtLeast(1f)
                    spec.vertices.forEachIndexed { idx, (vx, vy) ->
                        val px = cx + vx * scaleX
                        val py = cy + vy * scaleY
                        if (idx == 0) moveTo(px, py) else lineTo(px, py)
                    }
                    close()
                }
            }
            val gemColor = Color.hsl(spec.hueDeg, 0.78f, 0.56f)

            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth().clickable { onOpenPlaylist(pl.id) },
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(modifier = Modifier.size(116.dp), contentAlignment = Alignment.Center) {
                        // Soft gem aura behind faceted art
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Brush.radialGradient(listOf(gemColor.copy(alpha = 0.28f), Color.Transparent))),
                        )
                        // Real PlaylistCover artwork carved inside the faceted gem polygon!
                        Box(
                            modifier = Modifier
                                .fillMaxSize(0.92f)
                                .clip(crystalShape),
                        ) {
                            PlaylistCover(playlist = pl, modifier = Modifier.fillMaxSize(), cornerRadius = 0.dp)
                            Canvas(Modifier.fillMaxSize()) {
                                val cx = size.width / 2f
                                val cy = size.height / 2f
                                val sx = size.width * 0.44f
                                val sy = (size.height * 0.42f) / spec.elongation.coerceAtLeast(1f)
                                val poly = Path().apply {
                                    spec.vertices.forEachIndexed { i, (vx, vy) ->
                                        val px = cx + vx * sx
                                        val py = cy + vy * sy
                                        if (i == 0) moveTo(px, py) else lineTo(px, py)
                                    }
                                    close()
                                }
                                drawPath(
                                    poly,
                                    Brush.linearGradient(listOf(Color.White.copy(alpha = 0.28f), Color.Transparent, gemColor.copy(alpha = 0.28f))),
                                )
                                drawPath(poly, Color.White.copy(alpha = 0.48f), style = Stroke(2.2f))
                            }
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text(pl.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${pl.tracks.size} tracks · ${spec.moodLabel}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                        IconButton(onClick = { onPolishPlaylist(pl) }, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Polish Crystal", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// #19 The Janitor's Sweep — Animated Artwork Issue Cards + Repair List
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JanitorSweepSheet(
    report: JanitorAuditReport?,
    onSweep: () -> Unit,
    onDismiss: () -> Unit,
) {
    val anim = remember { Animatable(0f) }
    var sweeping by remember { mutableStateOf(false) }

    LaunchedEffect(sweeping) {
        if (sweeping) {
            anim.snapTo(0f)
            anim.animateTo(1f, tween(950))
            onSweep()
            sweeping = false
        }
    }

    val total = report?.totalIssues ?: 0
    ExpressiveModalSheet(
        title = "The Janitor's Sweep",
        subtitle = if (total == 0) "Your offline & playlist library is spotless" else "$total library issue(s) ready to clean & repair",
        icon = Icons.Rounded.CleaningServices,
        onDismiss = onDismiss,
        scrollable = true,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val dupDownloads = report?.duplicateDownloads.orEmpty()
            val brokenTags = report?.brokenTagDownloads.orEmpty()
            val orphans = report?.orphanDownloads.orEmpty()
            val playlistDups = report?.duplicatePlaylistTracks?.values?.sum() ?: 0

            // Issue breakdown pills
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.weight(1f)) {
                    Column(Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("${dupDownloads.size + playlistDups}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("Duplicates", style = MaterialTheme.typography.labelSmall)
                    }
                }
                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.weight(1f)) {
                    Column(Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("${brokenTags.size}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("Broken Tags", style = MaterialTheme.typography.labelSmall)
                    }
                }
                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.tertiaryContainer, modifier = Modifier.weight(1f)) {
                    Column(Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("${orphans.size}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("Orphans", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            val previewItems = (dupDownloads + brokenTags + orphans).take(4)
            if (previewItems.isNotEmpty()) {
                val progress = anim.value
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    previewItems.forEachIndexed { idx, track ->
                        val slidePx = (progress * 36f * (idx + 1)).roundToInt()
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .offset { IntOffset(slidePx, 0) },
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Surface(shape = RoundedCornerShape(10.dp), modifier = Modifier.size(38.dp)) {
                                    ArtworkImage(track.title, track.artist, track.artworkUrl, Icons.Rounded.MusicNote, Modifier.fillMaxSize())
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(track.title.ifBlank { "Untitled" }, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(track.artist.ifBlank { "Missing artist tag" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                }
                                Icon(
                                    if (sweeping && progress > 0.7f) Icons.Rounded.CheckCircle else Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { sweeping = true },
                    enabled = !sweeping && total > 0,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.CleaningServices, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (sweeping) "Sweeping…" else "Sweep & Heal ($total)")
                }
                OutlinedButton(onClick = onDismiss) { Text("Done") }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// #20 Download Aquarium — Floating Artwork Capsules Under Storage Waterline
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun DownloadAquariumView(
    viewModel: LivingStudioViewModel = hiltViewModel(),
    modifier: Modifier = Modifier,
) {
    val tank by viewModel.aquarium.collectAsStateWithLifecycle()
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    var pickedFish by remember { mutableStateOf<AquariumFish?>(null) }
    var phase by remember { mutableStateOf(0f) }
    val density = LocalDensity.current

    LaunchedEffect(tank) {
        var last = withFrameNanos { it }
        while (true) {
            delay(33L)
            val now = withFrameNanos { it }
            phase += ((now - last) / 1_000_000_000f).coerceIn(0.005f, 0.05f)
            last = now
        }
    }

    Column(modifier = modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val state = tank
        if (state == null || state.fish.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Download tracks to see them swim in your storage Aquarium.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return
        }

        val usedMb = (state.usedBytes / (1024f * 1024f)).roundToInt()
        Text(
            "Storage Tank: $usedMb MB / ${prefs.storageBudgetMb} MB · Tap any floating sleeve to play or inspect",
            style = MaterialTheme.typography.labelLarge,
        )

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(310.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF0A1B2E), Color(0xFF062C43), Color(0xFF031826)))),
        ) {
            val wPx = with(density) { maxWidth.toPx() }
            val hPx = with(density) { maxHeight.toPx() }
            val waterTop = hPx * (1f - state.waterlineFraction)

            Canvas(Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val wavePath = Path().apply {
                    moveTo(0f, waterTop)
                    var x = 0f
                    while (x <= w + 24f) {
                        val y = waterTop + sin(x * 0.02f + phase * 2f) * 7f
                        lineTo(x, y)
                        x += 24f
                    }
                    lineTo(w, h)
                    lineTo(0f, h)
                    close()
                }
                drawPath(
                    wavePath,
                    Brush.verticalGradient(
                        listOf(Color(0xFF22D3EE).copy(alpha = 0.28f), Color(0xFF0EA5E9).copy(alpha = 0.16f)),
                        startY = waterTop,
                        endY = h,
                    ),
                )
            }

            state.fish.take(18).forEachIndexed { idx, fish ->
                val xFrac = ((idx * 0.21f + phase * fish.speed * 0.045f) % 0.84f) + 0.04f
                val yNorm = fish.depthFraction.coerceIn(0.20f, 0.86f)
                val cx = xFrac * wPx
                val cy = waterTop + (hPx - waterTop - 52f) * yNorm + sin(phase * 1.4f + idx).toFloat() * 6f
                val orbDp = (36f + fish.sizeScale * 12f)
                val orbPx = with(density) { orbDp.dp.toPx() }
                val ringColor = if (!fish.healthy) Color(0xFFF87171) else when (fish.species.name.first()) {
                    'K' -> Color(0xFFFBBF24)
                    'D' -> Color(0xFF2DD4BF)
                    'T' -> Color(0xFF60A5FA)
                    else -> Color(0xFFFB923C)
                }

                Box(
                    modifier = Modifier
                        .offset { IntOffset((cx - orbPx / 2f).roundToInt(), cy.roundToInt().coerceIn(0, (hPx - orbPx).roundToInt())) }
                        .size(orbDp.dp)
                        .clip(CircleShape)
                        .border(2.dp, ringColor, CircleShape)
                        .clickable { pickedFish = fish },
                ) {
                    ArtworkImage(
                        fish.track.title,
                        fish.track.artist,
                        fish.track.artworkUrl,
                        Icons.Rounded.MusicNote,
                        Modifier.fillMaxSize(),
                    )
                }
            }
        }

        Column {
            Text("Storage Budget: ${prefs.storageBudgetMb} MB", style = MaterialTheme.typography.labelMedium)
            Slider(
                value = prefs.storageBudgetMb.toFloat(),
                onValueChange = { viewModel.setStorageBudgetMb(it.roundToInt()) },
                valueRange = 512f..16384f,
            )
        }

        pickedFish?.let { fish ->
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(shape = RoundedCornerShape(12.dp), modifier = Modifier.size(48.dp)) {
                        ArtworkImage(fish.track.title, fish.track.artist, fish.track.artworkUrl, Icons.Rounded.MusicNote, Modifier.fillMaxSize())
                    }
                    Column(Modifier.weight(1f)) {
                        Text(fish.track.title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${fish.species.label} · ${(fish.track.fileSizeBytes / 1024 / 1024)} MB · ${if (fish.healthy) "Healthy" else "Needs repair"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (fish.healthy) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                        )
                    }
                    Button(onClick = { viewModel.playDownload(fish.track) }) {
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Play")
                    }
                }
            }
        }
    }
}
