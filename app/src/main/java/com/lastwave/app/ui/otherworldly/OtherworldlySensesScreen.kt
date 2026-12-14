package com.lastwave.app.ui.otherworldly

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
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
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.lastwave.app.data.local.db.listeningTrackKey
import com.lastwave.app.data.otherworldly.OtherworldlyCatalog
import com.lastwave.app.data.otherworldly.engine.DeafMapping
import com.lastwave.app.data.otherworldly.engine.HearingCurve
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OtherworldlySensesScreen(
    onBack: () -> Unit,
    viewModel: OtherworldlyViewModel = hiltViewModel(),
) {
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val hearing by viewModel.hearing.collectAsStateWithLifecycle()
    val cabinGains by viewModel.cabinGains.collectAsStateWithLifecycle()
    val transparencyCaption by viewModel.transparencyCaption.collectAsStateWithLifecycle()
    val steps by viewModel.stepsPerMinute.collectAsStateWithLifecycle()
    val levels by viewModel.deafLevels.collectAsStateWithLifecycle()
    val humContour by viewModel.humContour.collectAsStateWithLifecycle()
    val vinyl by viewModel.vinyl.collectAsStateWithLifecycle()
    val scene by viewModel.scene.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var sweepEar by remember { mutableStateOf("L") }
    var sweepFreqIndex by remember { mutableStateOf(0) }
    var sweepLevelIndex by remember { mutableStateOf(0) }
    var capsuleLabel by remember { mutableStateOf("") }
    var posterUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var photoDateLabel by remember { mutableStateOf("") }
    var breathPhase by remember { mutableStateOf(0f) }
    var loopLabel by remember { mutableStateOf("") }

    LaunchedEffect(prefs.breathFocus) {
        if (prefs.breathFocus) {
            while (true) {
                breathPhase = viewModel.breathPhaseNow()
                delay(80L)
            }
        }
    }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        viewModel.setStatus(if (granted) "Microphone allowed." else "Microphone denied — mic features stay off.")
    }
    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        viewModel.setStatus(if (granted) "Location allowed." else "Location denied — place features stay off.")
    }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap: Bitmap? ->
        if (bitmap != null) {
            val w = bitmap.width; val h = bitmap.height
            val pixels = IntArray(w * h)
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
            viewModel.analyzeScenePixels(pixels)
        }
    }
    val posterLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        posterUri = uri
        if (uri != null) {
            val dateMs = runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val exif = ExifInterface(input)
                    val raw = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                        ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
                    val parsed = raw?.let { SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).parse(it) }
                    parsed?.time
                }
            }.getOrNull()
            if (dateMs != null) {
                photoDateLabel = SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(java.util.Date(dateMs))
                viewModel.playPhotoEra(dateMs)
            } else {
                photoDateLabel = "No date in this photo (EXIF missing) — era resurrection needs one."
            }
        }
    }
    val concertLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) viewModel.enhanceConcertFromUri(uri)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Senses & capture") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 32.dp),
        ) {
            item {
                if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 6.dp))
                OwNote("Everything here is optional, and sensors are only used while the app is open. New here? Start with the hearing test.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { micPermission.launch(android.Manifest.permission.RECORD_AUDIO) }) { Text("Mic permission") }
                    OutlinedButton(onClick = { locationPermission.launch(android.Manifest.permission.ACCESS_FINE_LOCATION) }) { Text("Location permission") }
                }
            }

            item {
                OwSection("Hearing test (about 2 minutes)")
                OwNote("Play each tone, tap Heard at the quietest tone you can catch. Your compensation curve layers onto AutoEQ — capped, never shouted.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = sweepEar == "L", onClick = { sweepEar = "L" }, label = { Text("Left ear") })
                    FilterChip(selected = sweepEar == "R", onClick = { sweepEar = "R" }, label = { Text("Right ear") })
                }
                val freq = HearingCurve.SWEEP_FREQUENCIES.getOrElse(sweepFreqIndex) { 0.0 }
                if (sweepFreqIndex < HearingCurve.SWEEP_FREQUENCIES.size) {
                    Text(
                        "Tone ${sweepFreqIndex + 1}/${HearingCurve.SWEEP_FREQUENCIES.size}: ${freq.toInt()} Hz at level ${HearingCurve.SWEEP_LEVELS_DB[sweepLevelIndex].toInt()}",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                        OutlinedButton(onClick = { viewModel.playSweepTone(freq) }) { Text("Play tone") }
                        Button(onClick = {
                            viewModel.setThreshold(sweepEar, freq, HearingCurve.SWEEP_LEVELS_DB[sweepLevelIndex])
                            sweepFreqIndex++; sweepLevelIndex = 0
                        }) { Text("Heard") }
                        OutlinedButton(onClick = {
                            val next = HearingCurve.nextLevel(sweepLevelIndex, heard = false)
                            if (next == null || next == sweepLevelIndex) {
                                viewModel.setThreshold(sweepEar, freq, null)
                                sweepFreqIndex++; sweepLevelIndex = 0
                            } else sweepLevelIndex = next
                        }) { Text("Not heard") }
                    }
                } else {
                    Text("Sweep complete for the ${if (sweepEar == "L") "left" else "right"} ear.", style = MaterialTheme.typography.bodyLarge)
                    OutlinedButton(onClick = { sweepFreqIndex = 0; sweepLevelIndex = 0 }) { Text("Restart sweep") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    OutlinedButton(onClick = { viewModel.measureSeal("L") }) { Text("Seal check L") }
                    OutlinedButton(onClick = { viewModel.measureSeal("R") }) { Text("Seal check R") }
                }
                val thL = hearing.leftDbByFreq.entries.joinToString { "${it.key.toDoubleOrNull()?.toInt() ?: it.key}Hz:${it.value?.toInt() ?: "—"}" }
                OwNote("Left thresholds: ${thL.ifBlank { "untested" }} · Seal L ${if (hearing.sealLeft < 0) "untested" else "${(hearing.sealLeft * 100).toInt()}%"} · Seal R ${if (hearing.sealRight < 0) "untested" else "${(hearing.sealRight * 100).toInt()}%"} (relative response)")
            }

            item {
                OwSection("Transparency & room replay")
                OwToggleRow(
                    title = "Keep last 30 s of room audio (memory only)",
                    subtitle = "One watch/phone tap replays it voice-emphasised. Never stored, wiped when off.",
                    checked = prefs.roomReplayBuffer,
                    onCheckedChange = { v -> viewModel.controllerUpdate { it.copy(roomReplayBuffer = v) } },
                )
                transparencyCaption?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                OutlinedButton(onClick = { viewModel.playReplay() }, enabled = prefs.roomReplayBuffer) { Text("Replay last 30 s") }
                OwSection("Cabin Concert — live inverse-EQ")
                if (cabinGains.isEmpty()) {
                    OwNote("Enable Cabin Concert and start driving with the mic near the cabin — gains appear here within seconds.")
                } else {
                    cabinGains.forEach { b ->
                        Text("${b.frequencyHz.toInt()} Hz: ${if (b.gainDb >= 0) "+" else ""}${"%.1f".format(b.gainDb)} dB", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            item {
                OwSection("Place-Locked Drops & City Soundtrack")
                OwToggleRow(
                    title = "Place capsules",
                    subtitle = "A song sealed to a place: it plays when you arrive. Needs location.",
                    checked = prefs.placeCapsules,
                    onCheckedChange = { v -> viewModel.controllerUpdate { it.copy(placeCapsules = v) } },
                )
                OwToggleRow(
                    title = "City Soundtrack",
                    subtitle = "Stride + location scoring while you walk/run.",
                    checked = prefs.citySoundtrack,
                    onCheckedChange = { v -> viewModel.controllerUpdate { it.copy(citySoundtrack = v) } },
                )
                Text("Stride: ${steps.toInt()} steps/min", style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = capsuleLabel,
                    onValueChange = { capsuleLabel = it },
                    label = { Text("Capsule place name (e.g. the bridge)") },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                val current = playerState.current
                OutlinedButton(
                    onClick = {
                        if (current != null) {
                            val capsule = viewModel.currentCapsule(
                                capsuleLabel, current.title, current.artist,
                                listeningTrackKey(current.title, current.artist),
                            )
                            if (capsule != null) viewModel.addCapsule(capsule)
                            else viewModel.setStatus("No location fix yet — allow location and step outside, then retry.")
                        }
                    },
                    enabled = current != null,
                    modifier = Modifier.padding(top = 8.dp),
                ) { Text("Seal current song to here") }
                viewModel.capsules().forEach { c ->
                    val dist = viewModel.capsuleDistanceMeters(c)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            "“${c.title}” @ ${c.label}${dist?.let { " · ${it.toInt()} m away" } ?: ""}",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(onClick = { viewModel.removeCapsule(c.id) }) { Text("Remove") }
                    }
                }
            }

            item {
                OwSection("Scene-Reading DJ & Alive Posters")
                OwNote("Camera reads light + motion only (no faces, nothing uploaded) and steers tempo.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { runCatching { cameraLauncher.launch(null) } }) { Text("Read this room") }
                    OutlinedButton(onClick = { viewModel.enqueueForScene() }, enabled = scene != null) { Text("Queue for this room") }
                }
                scene?.let { r ->
                    Text("Light ${(r.meanLuma * 100).toInt()}% · motion ${(r.motion * 100).toInt()}% · ~${r.suggestedTempoBpm} BPM — ${r.label}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
                }
                OutlinedButton(onClick = { posterLauncher.launch("image/*") }, modifier = Modifier.padding(top = 10.dp)) { Text("Open a poster / photo") }
                if (photoDateLabel.isNotBlank()) OwNote(photoDateLabel)
                posterUri?.let { uri ->
                    AsyncImage(
                        model = uri,
                        contentDescription = "Poster artwork",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().height(220.dp).padding(top = 8.dp),
                    )
                    OwNote("Alive poster: your artwork, animated by the music's energy. True AR anchoring needs ARCore (see catalog).")
                }
            }

            item {
                OwSection("Capture studio")
                Text("Vinyl Resurrection — guided needle-drop capture + decrackle + track splits", style = MaterialTheme.typography.bodyLarge)
                OutlinedButton(onClick = { viewModel.captureVinyl(45f) }) { Text("Record 45 s") }
                vinyl?.let { v ->
                    Text("${v.formatLabel} · splits: ${v.splitsSec.map { "%.1fs".format(it) }.joinToString().ifBlank { "none found" }}", style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = { viewModel.shareFile(v.file, "audio/wav") }) { Text("Share recording") }
                }
                Text("Pocket Loop Station — capture your take, loop it back", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        viewModel.captureLoop()
                        scope.launch { delay(9000L); loopLabel = "Take: ${viewModel.loopSeconds().toInt()}s" }
                    }) { Text("Record 8 s take") }
                    OutlinedButton(onClick = { viewModel.playLoop() }) { Text("Play loop") }
                    OutlinedButton(onClick = { viewModel.stopLoop() }) { Text("Stop") }
                }
                if (loopLabel.isNotBlank()) OwNote(loopLabel)
                Text("Concert Memory Enhancer — rebuild your WAV concert recordings", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 12.dp))
                OutlinedButton(onClick = { concertLauncher.launch("audio/*") }) { Text("Pick a WAV recording") }
                OwNote("De-rumbles and gates crowd wash from your own recording. Any-song stem rebuild waits for the 3.1 model.")
            }

            item {
                OwSection("Hum-to-Reality — contour capture")
                OwNote("Hum the melody you can't name. The contour is captured honestly; identifying the song needs a melody database (catalog-gated).")
                OutlinedButton(onClick = { viewModel.captureHum() }) { Text("Hum for 6 s") }
                if (humContour.isNotEmpty()) {
                    HumCanvas(contour = humContour)
                    val steps = humContour.filter { it > 0f }.zipWithNext { a, b -> b - a }
                    OwNote("Voiced frames: ${humContour.count { it > 0f }} · pitch range ${humContour.filter { it > 0f }.minOrNull()?.toInt() ?: 0}–${humContour.filter { it > 0f }.maxOrNull()?.toInt() ?: 0} Hz")
                }
            }

            if (prefs.breathFocus) {
                item {
                    OwSection("Breath pacer — 0.1 Hz")
                    BreathCanvas(phase = breathPhase)
                    OwNote("Breathe in as it grows, out as it falls. ~6 breaths/min for HRV coherence work.")
                }
            }

            item {
                OwSection("Personal Synesthesia Engine")
                OwNote("Music → your colours. Slide to rotate your hue family; the canvas follows live harmony bands.")
                val offset = prefs.synesthesiaHueOffset
                Slider(
                    value = offset,
                    onValueChange = { v -> viewModel.controllerUpdate { it.copy(synesthesiaHueOffset = v) } },
                    valueRange = 0f..360f,
                    colors = com.lastwave.app.ui.settings.lastWaveSliderColors(),
                )
                SynesthesiaCanvas(levels = levels, hueOffset = offset)
            }

            item {
                OwSection("The full catalog — honest statuses")
                OtherworldlyCatalog.byWorld().forEach { (world, features) ->
                    Text(world, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                    features.forEach { f ->
                        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OwStatusChip(f.status)
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${f.id} ${f.title}", style = MaterialTheme.typography.bodyMedium)
                                Text(f.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HumCanvas(contour: List<Float>) {
    val primary = MaterialTheme.colorScheme.primary
    Canvas(modifier = Modifier.fillMaxWidth().height(120.dp).padding(top = 8.dp)) {
        val voiced = contour.mapIndexedNotNull { i, f -> if (f > 0f) i to f else null }
        if (voiced.isEmpty()) return@Canvas
        val minF = voiced.minOf { it.second }; val maxF = voiced.maxOf { it.second }.coerceAtLeast(minF + 1f)
        val path = Path()
        voiced.forEachIndexed { idx, (i, f) ->
            val x = size.width * i / contour.lastIndex.coerceAtLeast(1)
            val y = size.height - (f - minF) / (maxF - minF) * size.height
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, primary, style = Stroke(width = 3f))
    }
}

@Composable
private fun BreathCanvas(phase: Float) {
    val primary = MaterialTheme.colorScheme.primary
    Canvas(modifier = Modifier.fillMaxWidth().height(160.dp)) {
        val r = size.minDimension * (0.22f + phase * 0.2f)
        drawCircle(primary, radius = r, center = Offset(size.width / 2, size.height / 2))
    }
}

@Composable
private fun SynesthesiaCanvas(levels: com.lastwave.app.data.otherworldly.engine.BandLevels, hueOffset: Float) {
    val hue = DeafMapping.synesthesiaHue(levels, hueOffset)
    val color = Color.hsv(hue, 0.55f + levels.vocal * 0.4f, 0.45f + levels.bass * 0.5f)
    Canvas(modifier = Modifier.fillMaxWidth().height(150.dp)) {
        val cx = size.width / 2; val cy = size.height / 2
        val base = size.minDimension * 0.18f
        // Harmony shape: vocal-dominant moments bloom wide, bass moments sit deep.
        val rx = base * (1f + levels.vocal * 1.6f)
        val ry = base * (1f + levels.bass * 1.2f)
        drawOval(color, topLeft = Offset(cx - rx, cy - ry), size = androidx.compose.ui.geometry.Size(rx * 2, ry * 2))
        drawCircle(Color.White.copy(alpha = 0.25f + levels.high * 0.6f), radius = base * 0.35f, center = Offset(cx, cy))
    }
}
