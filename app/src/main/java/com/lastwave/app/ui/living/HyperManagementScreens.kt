package com.lastwave.app.ui.living

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.rounded.MergeType
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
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
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.data.living.AquariumFish
import com.lastwave.app.data.living.AquariumSpecies
import com.lastwave.app.data.living.CrystalCollectionEngine
import com.lastwave.app.data.living.GravityClusterEngine
import com.lastwave.app.data.living.GravityNode
import com.lastwave.app.data.living.JanitorAuditReport
import com.lastwave.app.data.living.PlaylistGraphNode
import com.lastwave.app.data.otherworldly.engine.TasteFeatures
import com.lastwave.app.data.playlist.SavedPlaylist
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

// ─────────────────────────────────────────────────────────────────────────────
// #15 Gravity Playlist Builder — Physics clustering + lasso circle to create
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GravityPlaylistBuilderScreen(
    onBack: () -> Unit,
    viewModel: LivingStudioViewModel = hiltViewModel(),
) {
    val taste by viewModel.taste.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val nodes = remember { mutableStateListOf<GravityNode>() }
    val lassoPoints = remember { mutableStateListOf<Offset>() }
    var canvasSize by remember { mutableStateOf(Size.Zero) }
    var capturedNodes by remember { mutableStateOf<List<GravityNode>>(emptyList()) }
    var clusterName by remember { mutableStateOf("Gravity Mix") }
    var tick by remember { mutableIntStateOf(0) }

    LaunchedEffect(taste) {
        val snap = taste ?: return@LaunchedEffect
        nodes.clear()
        nodes.addAll(GravityClusterEngine.seedNodes(snap.stats, snap.features, limit = 36))
    }

    LaunchedEffect(nodes.size) {
        if (nodes.isEmpty()) return@LaunchedEffect
        while (true) {
            delay(33L)
            GravityClusterEngine.step(nodes, 0.033f)
            tick++
        }
    }

    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.tertiary

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Gravity Playlist Builder") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    IconButton(onClick = {
                        taste?.let {
                            nodes.clear()
                            nodes.addAll(GravityClusterEngine.seedNodes(it.stats, it.features, limit = 36))
                        }
                    }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Reseed")
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (status.isNotBlank()) {
                Text(status, color = primary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
            Text(
                "Similar tracks drift together by artist & listening intensity. Draw a circle around any cluster to turn it into a playlist.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(12.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(nodes.size) {
                            detectDragGestures(
                                onDragStart = { start ->
                                    lassoPoints.clear()
                                    lassoPoints.add(start)
                                },
                                onDragEnd = {
                                    val w = canvasSize.width.coerceAtLeast(1f)
                                    val h = canvasSize.height.coerceAtLeast(1f)
                                    val poly = lassoPoints.map { (it.x / w) to (it.y / h) }
                                    val selected = GravityClusterEngine.selectInsideLasso(nodes, poly)
                                    lassoPoints.clear()
                                    if (selected.isNotEmpty()) {
                                        clusterName = selected.first().track.artist.take(18).ifBlank { "Gravity Cluster" } + " Cluster"
                                        capturedNodes = selected
                                    }
                                },
                                onDragCancel = { lassoPoints.clear() },
                                onDrag = { change, _ ->
                                    change.consume()
                                    lassoPoints.add(change.position)
                                },
                            )
                        },
                ) {
                    @Suppress("UNUSED_EXPRESSION")
                    tick
                    canvasSize = size
                    val w = size.width
                    val h = size.height
                    for (node in nodes) {
                        val center = Offset(node.x * w, node.y * h)
                        val r = 10f + node.intensity * 14f
                        val c = if (node.intensity > 0.6f) primary else secondary
                        drawCircle(c.copy(alpha = 0.24f), radius = r * 1.55f, center = center)
                        drawCircle(c.copy(alpha = 0.90f), radius = r, center = center)
                    }
                    if (lassoPoints.size >= 2) {
                        val path = Path().apply {
                            moveTo(lassoPoints.first().x, lassoPoints.first().y)
                            for (i in 1 until lassoPoints.size) lineTo(lassoPoints[i].x, lassoPoints[i].y)
                        }
                        drawPath(path, Color.White.copy(alpha = 0.85f), style = Stroke(4f, cap = StrokeCap.Round))
                    }
                }
            }
        }
    }

    if (capturedNodes.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { capturedNodes = emptyList() },
            title = { Text("Cluster Captured (${capturedNodes.size} tracks)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = clusterName,
                        onValueChange = { clusterName = it },
                        label = { Text("Playlist name") },
                        singleLine = true,
                    )
                    capturedNodes.take(5).forEach {
                        Text("• ${it.track.title} — ${it.track.artist}", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val tracks = capturedNodes.map { it.track }
                    capturedNodes = emptyList()
                    viewModel.saveGravityCluster(clusterName, tracks)
                }) { Text("Create Playlist") }
            },
            dismissButton = { TextButton(onClick = { capturedNodes = emptyList() }) { Text("Cancel") } },
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// #16 Playlist Constellation Graph — Drag together to merge, tap bridge to split
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistGraphScreen(
    onBack: () -> Unit,
    viewModel: LivingStudioViewModel = hiltViewModel(),
) {
    val graphPair by viewModel.graph.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val nodes = remember { mutableStateListOf<PlaylistGraphNode>() }
    val edges = graphPair.second
    var dragNodeIndex by remember { mutableIntStateOf(-1) }
    var mergePair by remember { mutableStateOf<Pair<SavedPlaylist, SavedPlaylist>?>(null) }
    var splitPair by remember { mutableStateOf<Pair<SavedPlaylist, SavedPlaylist>?>(null) }
    var canvasSize by remember { mutableStateOf(Size.Zero) }
    var redrawTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(graphPair) {
        nodes.clear()
        nodes.addAll(graphPair.first.map { it.copy() })
        redrawTick++
    }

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
                Text(status, color = primary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
            Text(
                "Drag two playlist nodes together to merge overlaps, or tap any light-link chip below to split shared tracks.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(12.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xFF0A0D16)),
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(nodes.size) {
                            detectDragGestures(
                                onDragStart = { start ->
                                    val w = canvasSize.width.coerceAtLeast(1f)
                                    val h = canvasSize.height.coerceAtLeast(1f)
                                    dragNodeIndex = nodes.indexOfFirst { n ->
                                        hypot(n.xNorm * w - start.x, n.yNorm * h - start.y) < 56f
                                    }
                                },
                                onDragEnd = {
                                    val idx = dragNodeIndex
                                    dragNodeIndex = -1
                                    if (idx in nodes.indices) {
                                        val dragged = nodes[idx]
                                        val target = nodes.firstOrNull { other ->
                                            other.playlist.id != dragged.playlist.id &&
                                                hypot(other.xNorm - dragged.xNorm, other.yNorm - dragged.yNorm) < 0.09f
                                        }
                                        if (target != null) {
                                            mergePair = dragged.playlist to target.playlist
                                        }
                                    }
                                },
                                onDragCancel = { dragNodeIndex = -1 },
                                onDrag = { change, amount ->
                                    change.consume()
                                    val idx = dragNodeIndex
                                    if (idx in nodes.indices) {
                                        val w = canvasSize.width.coerceAtLeast(1f)
                                        val h = canvasSize.height.coerceAtLeast(1f)
                                        nodes[idx].xNorm = (nodes[idx].xNorm + amount.x / w).coerceIn(0.08f, 0.92f)
                                        nodes[idx].yNorm = (nodes[idx].yNorm + amount.y / h).coerceIn(0.08f, 0.92f)
                                        redrawTick++
                                    }
                                },
                            )
                        },
                ) {
                    @Suppress("UNUSED_EXPRESSION")
                    redrawTick
                    canvasSize = size
                    val w = size.width
                    val h = size.height
                    val byId = nodes.associateBy { it.playlist.id }
                    for (e in edges) {
                        val a = byId[e.fromId] ?: continue
                        val b = byId[e.toId] ?: continue
                        drawLine(
                            color = tertiary.copy(alpha = (0.25f + e.totalWeight * 0.08f).coerceAtMost(0.9f)),
                            start = Offset(a.xNorm * w, a.yNorm * h),
                            end = Offset(b.xNorm * w, b.yNorm * h),
                            strokeWidth = (2f + e.totalWeight * 0.6f).coerceAtMost(8f),
                            cap = StrokeCap.Round,
                        )
                    }
                    for (n in nodes) {
                        val c = Offset(n.xNorm * w, n.yNorm * h)
                        val r = (18f + n.playlist.tracks.size * 0.45f).coerceIn(18f, 42f)
                        drawCircle(primary.copy(alpha = 0.25f), radius = r * 1.45f, center = c)
                        drawCircle(primary, radius = r, center = c)
                    }
                }
            }

            if (edges.isNotEmpty()) {
                val byId = nodes.associateBy { it.playlist.id }
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Shared Bridges (tap to split overlap)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    edges.take(4).forEach { e ->
                        val a = byId[e.fromId]?.playlist
                        val b = byId[e.toId]?.playlist
                        if (a != null && b != null) {
                            OutlinedButton(
                                onClick = { splitPair = a to b },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("${a.title} ↔ ${b.title} (${e.sharedCount} shared, ${e.relatedStrength} related)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }

    mergePair?.let { (a, b) ->
        AlertDialog(
            onDismissRequest = { mergePair = null },
            title = { Text("Merge Playlists?") },
            text = { Text("Combine \"${a.title}\" (${a.tracks.size}) and \"${b.title}\" (${b.tracks.size}) without duplicates?") },
            confirmButton = {
                Button(onClick = {
                    viewModel.mergePlaylists(a, b)
                    mergePair = null
                }) {
                    Icon(Icons.Rounded.MergeType, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Merge")
                }
            },
            dismissButton = { TextButton(onClick = { mergePair = null }) { Text("Cancel") } },
        )
    }

    splitPair?.let { (a, b) ->
        AlertDialog(
            onDismissRequest = { splitPair = null },
            title = { Text("Split Shared Tracks?") },
            text = { Text("Extract overlapping songs between \"${a.title}\" and \"${b.title}\" into a new playlist?") },
            confirmButton = {
                Button(onClick = {
                    viewModel.splitShared(a, b)
                    splitPair = null
                }) { Text("Split Overlap") }
            },
            dismissButton = { TextButton(onClick = { splitPair = null }) { Text("Cancel") } },
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// #18 Crystal Collections — Faceted gem shelf view for playlists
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
            val gemColor = remember(spec.hueDeg) {
                Color.hsl(spec.hueDeg.coerceIn(0f, 360f), 0.72f, 0.56f)
            }
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.8f),
                modifier = Modifier
                    .fillMaxWidth()
                    .gravityShelf(depth = 0.7f)
                    .clickable { onOpenPlaylist(pl.id) },
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.fillMaxWidth()) {
                        Canvas(Modifier.size(92.dp).align(Alignment.Center)) {
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            val scale = minOf(size.width, size.height) * 0.34f
                            val path = Path()
                            spec.vertices.forEachIndexed { idx, (vx, vy) ->
                                val px = cx + vx * scale
                                val py = cy + vy * scale
                                if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
                            }
                            path.close()
                            drawPath(
                                path,
                                Brush.linearGradient(listOf(gemColor.copy(alpha = 0.92f), gemColor.copy(alpha = 0.38f))),
                            )
                            drawPath(path, Color.White.copy(alpha = 0.5f), style = Stroke(2.2f))
                            // Inner facet lines
                            spec.vertices.forEach { (vx, vy) ->
                                drawLine(
                                    Color.White.copy(alpha = 0.25f),
                                    Offset(cx, cy),
                                    Offset(cx + vx * scale, cy + vy * scale),
                                    1.2f,
                                )
                            }
                        }
                        IconButton(
                            onClick = { onPolishPlaylist(pl) },
                            modifier = Modifier.align(Alignment.TopEnd).size(32.dp),
                        ) {
                            Icon(Icons.Rounded.AutoFixHigh, contentDescription = "Polish", modifier = Modifier.size(16.dp))
                        }
                    }
                    Text(pl.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${pl.tracks.size} tracks · ${spec.facetCount} facets · ${spec.moodLabel}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// #19 The Janitor's Sweep — Animated visible cleanup ritual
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
            anim.animateTo(1f, tween(1150))
            onSweep()
            sweeping = false
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("The Janitor's Sweep", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            val total = report?.totalIssues ?: 0
            Text(
                if (total == 0) "Your library is spotless — 0 duplicates, broken tags, or orphan records."
                else "Found ${report?.duplicateDownloads?.size ?: 0} duplicate download(s), ${report?.duplicatePlaylistTracks?.values?.sum() ?: 0} playlist duplicate(s), ${report?.brokenTagDownloads?.size ?: 0} broken tag(s), and ${report?.orphanDownloads?.size ?: 0} orphan record(s).",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // Animated ritual stage
            val primary = MaterialTheme.colorScheme.primary
            val error = MaterialTheme.colorScheme.error
            val tertiary = MaterialTheme.colorScheme.tertiary
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            ) {
                val w = size.width
                val h = size.height
                val p = anim.value
                // Trash vortex (bottom-left)
                val vortex = Offset(w * 0.16f, h * 0.78f)
                drawCircle(error.copy(alpha = 0.25f), radius = 28f + p * 10f, center = vortex)
                // Orphan corner dock (bottom-right)
                val dock = Offset(w * 0.84f, h * 0.78f)
                drawCircle(tertiary.copy(alpha = 0.25f), radius = 26f, center = dock)

                // Duplicates flying to trash vortex
                val dupCount = (report?.duplicateDownloads?.size ?: 0) + (report?.duplicatePlaylistTracks?.size ?: 0)
                for (i in 0 until dupCount.coerceIn(1, 6)) {
                    val sx = w * (0.25f + i * 0.10f)
                    val sy = h * 0.24f
                    val px = sx + (vortex.x - sx) * p
                    val py = sy + (vortex.y - sy) * p - sin(p * PI).toFloat() * 34f
                    drawCircle(error, radius = 9f * (1f - p * 0.45f), center = Offset(px, py))
                }
                // Broken tags healing with sparkles (center)
                val tagCount = report?.brokenTagDownloads?.size ?: 0
                for (i in 0 until tagCount.coerceIn(1, 5)) {
                    val cx = w * (0.35f + i * 0.08f)
                    val cy = h * 0.48f
                    drawCircle(primary.copy(alpha = 1f - p * 0.3f), radius = 8f + sin(p * PI).toFloat() * 10f, center = Offset(cx, cy))
                }
                // Orphans gathering in corner
                val orpCount = report?.orphanDownloads?.size ?: 0
                for (i in 0 until orpCount.coerceIn(1, 4)) {
                    val sx = w * (0.65f - i * 0.09f)
                    val sy = h * 0.28f
                    val px = sx + (dock.x - sx) * p
                    val py = sy + (dock.y - sy) * p
                    drawCircle(tertiary, radius = 8f, center = Offset(px, py))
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
                    Text(if (sweeping) "Sweeping…" else "Sweep & Heal")
                }
                OutlinedButton(onClick = onDismiss) { Text("Done") }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// #20 Download Aquarium — Living tank view for offline library
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun DownloadAquariumView(
    viewModel: LivingStudioViewModel = hiltViewModel(),
    modifier: Modifier = Modifier,
) {
    val tank by viewModel.aquarium.collectAsStateWithLifecycle()
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    var selectedFish by remember { mutableStateOf<AquariumFish?>(null) }
    var time by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) {
        var last = withFrameNanos { it }
        while (true) {
            delay(33L)
            val now = withFrameNanos { it }
            time += ((now - last) / 1_000_000_000f).coerceIn(0.001f, 0.06f)
            last = now
        }
    }

    val state = tank
    Column(modifier = modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (state == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Loading tank…")
            }
            return@Column
        }
        val usedMb = state.usedBytes / (1024 * 1024)
        val budgetMb = state.budgetBytes / (1024 * 1024)
        Text(
            "Storage Tank: ${usedMb} MB / ${budgetMb} MB (${state.fish.size} fish)",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )
        Slider(
            value = prefs.storageBudgetMb.toFloat(),
            onValueChange = { viewModel.setStorageBudgetMb(it.toInt()) },
            valueRange = 512f..16384f,
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF0A1D2E), Color(0xFF062C43), Color(0xFF031724)))),
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val waterTop = h * (1f - state.waterlineFraction)
                // Water body
                drawRect(
                    Brush.verticalGradient(
                        listOf(Color(0xFF1976D2).copy(alpha = 0.34f), Color(0xFF006064).copy(alpha = 0.65f)),
                        startY = waterTop,
                        endY = h,
                    ),
                    topLeft = Offset(0f, waterTop),
                    size = Size(w, h - waterTop),
                )
                // Waterline ripple
                drawLine(Color(0xFF80DEEA).copy(alpha = 0.72f), Offset(0f, waterTop), Offset(w, waterTop), 3f)

                state.fish.forEachIndexed { idx, fish ->
                    val swimSpan = (w - 80f).coerceAtLeast(100f)
                    val phase = (time * fish.speed * 42f + idx * 79f) % (swimSpan * 2f)
                    val goingRight = phase < swimSpan
                    val fx = 40f + if (goingRight) phase else (swimSpan * 2f - phase)
                    val fy = (waterTop + (h - waterTop) * fish.depthFraction + sin(time * 2.2f + idx) * 8f)
                        .coerceIn(waterTop + 18f, h - 18f)
                    val bodyLen = 22f * fish.sizeScale
                    val bodyH = 11f * fish.sizeScale
                    val fishColor = when {
                        !fish.healthy -> Color(0xFFEF5350)
                        fish.species == AquariumSpecies.KOI_FLAC -> Color(0xFFFFB74D)
                        fish.species == AquariumSpecies.DART_OPUS -> Color(0xFF64FFDA)
                        fish.species == AquariumSpecies.TETRA_M4A -> Color(0xFF90CAF9)
                        else -> Color(0xFFFF8A65)
                    }
                    drawOval(
                        color = fishColor,
                        topLeft = Offset(fx - bodyLen / 2f, fy - bodyH / 2f),
                        size = Size(bodyLen, bodyH),
                    )
                    // Tail fin
                    val dir = if (goingRight) -1f else 1f
                    val tailPath = Path().apply {
                        moveTo(fx + dir * bodyLen * 0.45f, fy)
                        lineTo(fx + dir * (bodyLen * 0.8f), fy - bodyH * 0.55f)
                        lineTo(fx + dir * (bodyLen * 0.8f), fy + bodyH * 0.55f)
                        close()
                    }
                    drawPath(tailPath, fishColor.copy(alpha = 0.85f))
                }
            }
        }

        // Accessible tappable fish roster right below tank
        androidx.compose.foundation.lazy.LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(bottom = 10.dp),
        ) {
            items(state.fish.size) { idx ->
                val f = state.fish[idx]
                FilterChip(
                    selected = selectedFish?.track?.id == f.track.id,
                    onClick = { selectedFish = f },
                    label = { Text("${f.track.title} · ${f.track.formatBadge}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
        }
    }

    selectedFish?.let { fish ->
        AlertDialog(
            onDismissRequest = { selectedFish = null },
            title = { Text(fish.track.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${fish.track.artist} · ${fish.species.label}")
                    Text("Size: ${fish.track.fileSizeBytes / 1024} KB · Format: ${fish.track.formatBadge}")
                    Text(if (fish.healthy) "File integrity: Healthy" else "Warning: Missing or zero-byte file", color = if (fish.healthy) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.playDownload(fish.track)
                    selectedFish = null
                }) {
                    Icon(Icons.Rounded.PlayArrow, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Play")
                }
            },
            dismissButton = { TextButton(onClick = { selectedFish = null }) { Text("Close") } },
        )
    }
}
