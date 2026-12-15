package com.lastwave.app.ui.living

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.lastwave.app.data.living.ArchivistDestination
import com.lastwave.app.data.living.EnergyRibbonEngine
import com.lastwave.app.data.living.EnergyRibbonPoint
import com.lastwave.app.data.living.ParticleKind
import com.lastwave.app.data.living.PocketCommand
import com.lastwave.app.data.living.PocketUniverseMath
import com.lastwave.app.data.living.RadialArchivistEngine
import com.lastwave.app.data.otherworldly.engine.TasteFeatures
import com.lastwave.app.playback.PlayableTrack
import com.lastwave.app.playback.PlaybackChromeState
import com.lastwave.app.ui.common.ArtworkImage
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

// ─────────────────────────────────────────────────────────────────────────────
// #13 Pocket Universe Mini-Player — Physics orb + radial command ring
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun PocketUniverseMiniOrb(
    state: PlaybackChromeState,
    onExpand: () -> Unit,
    onTogglePlay: () -> Unit,
    onLike: () -> Unit,
    onCast: () -> Unit,
    onOpenQueue: () -> Unit,
    onCycleSleep: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val track = state.current ?: return
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val triggerBurst = LocalParticleBurstTrigger.current
    val activationPx = with(density) { 42.dp.toPx() }
    val ringRadiusPx = with(density) { 88.dp.toPx() }

    val dragX = remember { Animatable(0f) }
    val dragY = remember { Animatable(0f) }
    var stretching by remember { mutableStateOf(false) }
    var activeCmd by remember { mutableStateOf<PocketCommand?>(null) }

    val ringProgress by animateFloatAsState(
        targetValue = if (stretching) 1f else 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "pocketRing",
    )

    Box(
        modifier = modifier.size(220.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Blooming radial command ring
        if (ringProgress > 0.02f) {
            PocketCommand.entries.forEach { cmd ->
                val angleRad = when (cmd) {
                    PocketCommand.LIKE -> -PI / 2.0
                    PocketCommand.QUEUE -> 0.0
                    PocketCommand.SLEEP -> PI / 2.0
                    PocketCommand.CAST -> PI
                }
                val r = ringRadiusPx * ringProgress
                val ox = (cos(angleRad) * r).roundToInt()
                val oy = (sin(angleRad) * r).roundToInt()
                val selected = activeCmd == cmd
                Surface(
                    shape = CircleShape,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.94f),
                    contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .offset { IntOffset(ox, oy) }
                        .size(if (selected) 52.dp else 44.dp)
                        .graphicsLayer { alpha = ringProgress },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = when (cmd) {
                                PocketCommand.LIKE -> Icons.Rounded.Favorite
                                PocketCommand.CAST -> Icons.Rounded.Cast
                                PocketCommand.QUEUE -> Icons.AutoMirrored.Rounded.QueueMusic
                                PocketCommand.SLEEP -> Icons.Rounded.Bedtime
                            },
                            contentDescription = cmd.label,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }

        // Elastic tether line
        if (stretching && (dragX.value != 0f || dragY.value != 0f)) {
            val tetherColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            Canvas(Modifier.fillMaxSize()) {
                val c = Offset(size.width / 2f, size.height / 2f)
                drawLine(tetherColor, c, c + Offset(dragX.value, dragY.value), strokeWidth = 4f, cap = StrokeCap.Round)
            }
        }

        // Central physics orb
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            shadowElevation = 10.dp,
            modifier = Modifier
                .offset { IntOffset(dragX.value.roundToInt(), dragY.value.roundToInt()) }
                .size(68.dp)
                .pointerInput(track.title) {
                    detectDragGestures(
                        onDragStart = {
                            stretching = true
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        },
                        onDragEnd = {
                            val chosen = activeCmd
                            stretching = false
                            activeCmd = null
                            scope.launch {
                                dragX.animateTo(0f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium))
                            }
                            scope.launch {
                                dragY.animateTo(0f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium))
                            }
                            when (chosen) {
                                PocketCommand.LIKE -> {
                                    onLike()
                                    triggerBurst(ParticleKind.HEART_BURST, 0.5f, 0.85f)
                                }
                                PocketCommand.CAST -> onCast()
                                PocketCommand.QUEUE -> onOpenQueue()
                                PocketCommand.SLEEP -> onCycleSleep()
                                null -> Unit
                            }
                            if (chosen != null) haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                        },
                        onDragCancel = {
                            stretching = false
                            activeCmd = null
                            scope.launch { dragX.animateTo(0f) }
                            scope.launch { dragY.animateTo(0f) }
                        },
                        onDrag = { change, amount ->
                            change.consume()
                            val nx = (dragX.value + amount.x).coerceIn(-ringRadiusPx * 1.1f, ringRadiusPx * 1.1f)
                            val ny = (dragY.value + amount.y).coerceIn(-ringRadiusPx * 1.1f, ringRadiusPx * 1.1f)
                            scope.launch { dragX.snapTo(nx); dragY.snapTo(ny) }
                            val resolved = PocketUniverseMath.resolveCommand(nx, ny, activationPx)
                            if (resolved != activeCmd && resolved != null) {
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            }
                            activeCmd = resolved
                        },
                    )
                }
                .clickable(onClick = onExpand),
        ) {
            Box(contentAlignment = Alignment.Center) {
                ArtworkImage(
                    name = track.title,
                    artist = track.artist,
                    embeddedUrl = track.artworkUrl,
                    fallbackIcon = Icons.Rounded.MusicNote,
                    modifier = Modifier.fillMaxSize().clip(CircleShape),
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.36f)),
                    contentAlignment = Alignment.Center,
                ) {
                    IconButton(onClick = onTogglePlay) {
                        Icon(
                            if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = "Play or pause",
                            tint = Color.White,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// #17 Energy Ribbon Queue — Waveform intensity ribbon + dip smoothing
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun EnergyRibbonQueueCard(
    queue: List<PlayableTrack>,
    currentIndex: Int,
    features: Map<String, TasteFeatures>,
    onMoveItem: (fromIndex: Int, toIndex: Int) -> Unit,
    onSmoothAll: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    if (queue.size < 3) return
    val points = remember(queue, features) {
        EnergyRibbonEngine.analyze(queue.map { it.title to it.artist }, features)
    }
    val dipCount = points.count { it.isDip }
    val primary = MaterialTheme.colorScheme.primary
    val errorColor = MaterialTheme.colorScheme.error
    val surfaceVariant = MaterialTheme.colorScheme.surfaceVariant

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Energy Ribbon",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (dipCount > 0) "$dipCount energy dip(s) — tap Smooth to balance mix" else "Balanced energy flow across ${queue.size} tracks",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (dipCount > 0) errorColor else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (dipCount > 0) {
                    FilledTonalButton(
                        onClick = {
                            if (onSmoothAll != null) {
                                onSmoothAll()
                            } else {
                                val dipIdx = EnergyRibbonEngine.bestSmoothingInsertionIndex(points)
                                val donorIdx = points.indices
                                    .filter { it != dipIdx && it != currentIndex }
                                    .maxByOrNull { points[it].intensity }
                                if (donorIdx != null && donorIdx != dipIdx) {
                                    onMoveItem(donorIdx, dipIdx)
                                }
                            }
                        },
                    ) {
                        Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Smooth Mix")
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            Canvas(modifier = Modifier.fillMaxWidth().height(48.dp)) {
                val w = size.width
                val h = size.height
                val stepX = if (points.size > 1) w / (points.size - 1) else w
                val coords = points.mapIndexed { idx, pt ->
                    Offset(idx * stepX, h - (pt.intensity * (h * 0.75f) + h * 0.12f))
                }
                val ribbonPath = Path().apply {
                    moveTo(coords.first().x, coords.first().y)
                    for (i in 1 until coords.size) {
                        val prev = coords[i - 1]
                        val cur = coords[i]
                        val midX = (prev.x + cur.x) / 2f
                        cubicTo(midX, prev.y, midX, cur.y, cur.x, cur.y)
                    }
                }
                val fillPath = Path().apply {
                    addPath(ribbonPath)
                    lineTo(coords.last().x, h)
                    lineTo(coords.first().x, h)
                    close()
                }
                drawPath(
                    fillPath,
                    Brush.verticalGradient(listOf(primary.copy(alpha = 0.28f), Color.Transparent)),
                )
                drawPath(ribbonPath, primary, style = Stroke(width = 3.5f, cap = StrokeCap.Round))
                for (i in points.indices) {
                    val c = coords[i]
                    val pt = points[i]
                    val dotColor = when {
                        pt.isDip -> errorColor
                        i == currentIndex -> Color.White
                        else -> primary
                    }
                    drawCircle(dotColor, radius = if (pt.isDip || i == currentIndex) 6f else 3.5f, center = c)
                    if (pt.isDip) {
                        drawCircle(errorColor.copy(alpha = 0.28f), radius = 12f, center = c)
                    }
                }
                if (points.isEmpty()) {
                    drawLine(surfaceVariant, Offset(0f, h / 2f), Offset(w, h / 2f), 2f)
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// #22 Radial Archivist — 5-petal blooming filing wheel
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun RadialArchivistDialog(
    track: PlayableTrack,
    onFile: (ArchivistDestination, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val radiusPx = with(density) { 104.dp.toPx() }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    var hovered by remember { mutableStateOf<ArchivistDestination?>(null) }
    var customLabel by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Radial Archivist", fontWeight = FontWeight.Bold)
                Text(
                    "${track.title} — ${track.artist}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = customLabel,
                    onValueChange = { customLabel = it },
                    label = { Text("Destination name (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Box(
                    modifier = Modifier
                        .size(260.dp)
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragEnd = {
                                    val chosen = hovered
                                    dragOffset = Offset.Zero
                                    hovered = null
                                    if (chosen != null) {
                                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                                        onFile(chosen, customLabel.trim())
                                    }
                                },
                                onDragCancel = {
                                    dragOffset = Offset.Zero
                                    hovered = null
                                },
                                onDrag = { change, amount ->
                                    change.consume()
                                    dragOffset += amount
                                    val next = RadialArchivistEngine.sectorFor(dragOffset.x, dragOffset.y, 24f)
                                    if (next != hovered && next != null) {
                                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                    }
                                    hovered = next
                                },
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    val primary = MaterialTheme.colorScheme.primary
                    Canvas(Modifier.fillMaxSize()) {
                        val c = Offset(size.width / 2f, size.height / 2f)
                        drawCircle(primary.copy(alpha = 0.08f), radius = radiusPx + 18f, center = c)
                        if (hypot(dragOffset.x, dragOffset.y) > 8f) {
                            drawLine(primary.copy(alpha = 0.6f), c, c + dragOffset, strokeWidth = 5f, cap = StrokeCap.Round)
                        }
                    }

                    ArchivistDestination.entries.forEach { dest ->
                        val rad = dest.angleDeg * (PI / 180.0)
                        val ox = (cos(rad) * radiusPx).roundToInt()
                        val oy = (sin(rad) * radiusPx).roundToInt()
                        val selected = hovered == dest
                        Surface(
                            shape = CircleShape,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            tonalElevation = 4.dp,
                            modifier = Modifier
                                .offset { IntOffset(ox, oy) }
                                .size(64.dp)
                                .clickable {
                                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                                    onFile(dest, customLabel.trim())
                                },
                        ) {
                            Column(
                                modifier = Modifier.fillMaxSize().padding(4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    imageVector = when (dest) {
                                        ArchivistDestination.PERSON -> Icons.Rounded.Person
                                        ArchivistDestination.PLACE -> Icons.Rounded.Place
                                        ArchivistDestination.MOOD -> Icons.Rounded.Mood
                                        ArchivistDestination.PLAYLIST -> Icons.Rounded.PlaylistAdd
                                        ArchivistDestination.VAULT -> Icons.Rounded.Lock
                                    },
                                    contentDescription = dest.label,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(dest.label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                        }
                    }

                    // Center cover puck
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(58.dp),
                    ) {
                        ArtworkImage(
                            name = track.title,
                            artist = track.artist,
                            embeddedUrl = track.artworkUrl,
                            fallbackIcon = Icons.Rounded.MusicNote,
                            modifier = Modifier.fillMaxSize().clip(CircleShape),
                        )
                    }
                }
                Text(
                    text = "Flick from center toward a petal or tap any destination.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}
