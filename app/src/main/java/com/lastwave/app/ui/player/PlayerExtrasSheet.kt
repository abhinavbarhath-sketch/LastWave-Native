@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package com.lastwave.app.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.data.waveform.WaveformPinStore
import com.lastwave.app.playback.MultiQueueStore
import com.lastwave.app.playback.MusicPlayer
import com.lastwave.app.playback.SleepTimerPolicy
import com.lastwave.app.ui.common.GroupGap
import com.lastwave.app.ui.common.GroupPosition
import com.lastwave.app.ui.common.groupShape
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val TRACK_TIMER_OPTIONS = listOf(1, 2, 3, 5, 10)

private fun formatShortMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    return "%d:%02d".format(totalSec / 60L, totalSec % 60L)
}

/**
 * Clean hub sheet wiring Phases A, B, and D into the player:
 * - Walkman-inspired Cassette Screensaver (10-min auto-dim)
 * - SoundCloud-inspired interactive Waveform Timeline & pinned timestamp notes
 * - Musicolet-inspired A-B loop, Track-Count sleep timer, and up to 20 saved queues
 */
@Composable
fun PlayerExtrasSheet(
    player: MusicPlayer,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by player.state.collectAsStateWithLifecycle()
    val progress by player.progressState.collectAsStateWithLifecycle()
    val track = state.current
    val durationMs = state.durationMs.coerceAtLeast(track?.durationMs ?: 0L)
    val trackKey = remember(track?.videoId, track?.title, track?.artist) {
        WaveformPinStore.trackKey(track?.videoId, track?.title.orEmpty(), track?.artist.orEmpty())
    }

    val allPins by WaveformPinStore.pins.collectAsStateWithLifecycle()
    val trackPins = allPins[trackKey].orEmpty()
    val savedQueues by MultiQueueStore.slots.collectAsStateWithLifecycle()

    var queueDraftName by remember { mutableStateOf("") }
    var showCassette by remember { mutableStateOf(false) }
    var abRepeat by remember { mutableStateOf(LyricAbRepeatState()) }
    var remainingTracksTimer by remember { mutableStateOf<Int?>(null) }
    var lastObservedTrackKey by remember { mutableStateOf(trackKey) }
    var statusText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(context) {
        WaveformPinStore.ensureLoaded(context)
        MultiQueueStore.ensureLoaded(context)
    }

    // Track-count sleep timer progression while this sheet is active.
    LaunchedEffect(trackKey) {
        if (lastObservedTrackKey.isNotBlank() && lastObservedTrackKey != trackKey) {
            val res = SleepTimerPolicy.onTrackFinished(remainingTracksTimer)
            remainingTracksTimer = res.remainingTracks
            if (res.shouldStop) {
                player.pause()
                statusText = "Sleep timer paused playback"
            }
        }
        lastObservedTrackKey = trackKey
    }

    // Enforce A-B loop while playing.
    LaunchedEffect(abRepeat, progress.positionMs, state.isPlaying, trackKey) {
        if (!state.isPlaying) return@LaunchedEffect
        val target = abRepeat.seekTargetIfPastEnd(trackKey, progress.positionMs)
        if (target != null) {
            player.seekTo(target)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = "Player Extras",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )

            statusText?.let { msg ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth().clickable { statusText = null },
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }

            // Phase D: Walkman Cassette Screensaver
            ExtrasSection("Cassette Tape Mode") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = "Animated Cassette Screensaver",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = "Spinning dual reels, shifting tape packs, auto-dims after 10 min",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Button(onClick = { showCassette = true }) {
                        Icon(Icons.Rounded.Album, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(" Open")
                    }
                }
            }

            // Phase B: SoundCloud Waveform Timeline & Pins
            ExtrasSection("Waveform & Timestamp Pins") {
                WaveformTimelineWithPins(
                    durationMs = durationMs,
                    positionMs = progress.positionMs,
                    pins = trackPins,
                    onSeek = { ms -> player.seekTo(ms) },
                    onAddPin = { ms, note ->
                        scope.launch {
                            WaveformPinStore.addPin(context, trackKey, ms, note)
                            statusText = "Pinned note at ${formatShortMs(ms)}"
                        }
                    },
                    onRemovePin = { id ->
                        scope.launch { WaveformPinStore.removePin(context, trackKey, id) }
                    },
                )
            }

            // Phase A1: A-B Repeat
            ExtrasSection("A-B Loop Repeat") {
                val activeForTrack = abRepeat.trackKey == trackKey
                Text(
                    text = when {
                        activeForTrack && abRepeat.isActive ->
                            "Looping ${formatShortMs(abRepeat.startMs ?: 0L)} → ${formatShortMs(abRepeat.endMs ?: 0L)}"
                        activeForTrack && abRepeat.startMs != null ->
                            "Point A set at ${formatShortMs(abRepeat.startMs ?: 0L)} — tap Set B"
                        else -> "Loop any chorus, solo, or lyric line"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { abRepeat = abRepeat.withStart(trackKey, progress.positionMs) },
                        modifier = Modifier.weight(1f),
                    ) { Text("Set A") }
                    OutlinedButton(
                        onClick = { abRepeat = abRepeat.withEnd(trackKey, progress.positionMs) },
                        modifier = Modifier.weight(1f),
                    ) { Text("Set B") }
                    TextButton(onClick = { abRepeat = LyricAbRepeatState() }) {
                        Text("Clear")
                    }
                }
            }

            // Phase A2: Track-Count Sleep Timer
            ExtrasSection("Track-Count Sleep Timer") {
                Text(
                    text = remainingTracksTimer?.let { "Stops after $it more track${if (it == 1) "" else "s"}" }
                        ?: "Stop playback after a set number of finished songs",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = remainingTracksTimer == null,
                        onClick = { remainingTracksTimer = null },
                        label = { Text("Off") },
                    )
                    TRACK_TIMER_OPTIONS.forEach { count ->
                        FilterChip(
                            selected = remainingTracksTimer == count,
                            onClick = {
                                remainingTracksTimer = count
                                statusText = "Sleep timer set for $count track${if (count == 1) "" else "s"}"
                            },
                            label = { Text("$count") },
                        )
                    }
                }
            }

            // Phase A3: Multi-Queue (up to 20 saved queues)
            ExtrasSection("Saved Queues (${savedQueues.size}/${MultiQueueStore.MAX_QUEUES})") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = queueDraftName,
                        onValueChange = { queueDraftName = it },
                        placeholder = { Text("Queue name (optional)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        enabled = state.queue.isNotEmpty() && savedQueues.size < MultiQueueStore.MAX_QUEUES,
                        onClick = {
                            scope.launch {
                                val saved = MultiQueueStore.saveCurrentQueue(
                                    context = context,
                                    name = queueDraftName,
                                    tracks = state.queue,
                                    currentIndex = state.currentIndex.coerceAtLeast(0),
                                    positionMs = progress.positionMs,
                                )
                                if (saved != null) {
                                    queueDraftName = ""
                                    statusText = "Saved queue \"${saved.name}\" (${saved.tracks.size} tracks)"
                                }
                            }
                        },
                    ) {
                        Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(" Save")
                    }
                }

                if (savedQueues.isEmpty()) {
                    Text(
                        text = "Save your current queue to switch between up to 20 independent listening sessions.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    savedQueues.forEachIndexed { idx, slot ->
                        if (idx > 0) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch {
                                        player.playQueue(
                                            tracks = slot.tracks,
                                            startIndex = slot.currentIndex,
                                            sourceLabel = slot.name,
                                        )
                                        if (slot.positionMs > 0L) {
                                            delay(350L)
                                            player.seekTo(slot.positionMs)
                                        }
                                        statusText = "Switched to \"${slot.name}\""
                                    }
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Rounded.QueueMusic,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(end = 10.dp),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = slot.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${slot.tracks.size} tracks • ${formatShortMs(slot.positionMs)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(
                                onClick = {
                                    scope.launch {
                                        player.playQueue(slot.tracks, slot.currentIndex, slot.name)
                                        if (slot.positionMs > 0L) {
                                            delay(350L)
                                            player.seekTo(slot.positionMs)
                                        }
                                    }
                                },
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = "Resume queue")
                            }
                            IconButton(
                                onClick = { scope.launch { MultiQueueStore.deleteQueue(context, slot.id) } },
                            ) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Delete queue")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCassette) {
        Dialog(
            onDismissRequest = { showCassette = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            val frac = if (durationMs > 0L) progress.positionMs.toFloat() / durationMs.toFloat() else 0f
            CassetteScreensaver(
                title = track?.title.orEmpty(),
                artist = track?.artist.orEmpty(),
                progressFraction = frac,
                isPlaying = state.isPlaying,
                onPrevious = { player.previous() },
                onPlayPause = { player.togglePlayPause() },
                onNext = { player.next() },
                onDismiss = { showCassette = false },
            )
        }
    }
}

@Composable
private fun ExtrasSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(GroupGap)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
        )
        Surface(
            shape = groupShape(GroupPosition.SINGLE),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content,
            )
        }
    }
}
