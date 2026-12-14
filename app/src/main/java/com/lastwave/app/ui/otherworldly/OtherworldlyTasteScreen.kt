package com.lastwave.app.ui.otherworldly

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.data.local.db.listeningTrackKey
import com.lastwave.app.data.otherworldly.engine.TasteEngine
import com.lastwave.app.data.otherworldly.engine.TrackStat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OtherworldlyTasteScreen(
    onBack: () -> Unit,
    viewModel: OtherworldlyViewModel = hiltViewModel(),
) {
    val snapshot by viewModel.snapshot.collectAsStateWithLifecycle()
    val partner by viewModel.partner.collectAsStateWithLifecycle()
    val film by viewModel.film.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var yearsBack by remember { mutableStateOf(4f) }
    var personName by remember { mutableStateOf("") }
    var journeySeed by remember { mutableStateOf(42L) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val raw = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
            }.getOrNull()
            if (!raw.isNullOrBlank()) viewModel.importPartnerJson(raw)
        }
    }

    val snap = snapshot
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Taste worlds") },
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
                OwNote("All of these are built from your real listening history, on-device. Play some music first if a shelf looks empty.")
                if (snap == null || snap.stats.isEmpty()) {
                    OwNote("These worlds learn from your listening history. Play some music first, then come back — your taste graph builds from real plays, never guesses.")
                    return@item
                }
            }
            if (snap != null && snap.stats.isNotEmpty()) {
                item {
                    OwSection("Forever Mix — a journey that never repeats itself")
                    OwNote("Whole-library sequencing by your real listening intensity, artist spacing and recency. Same seed = same journey; new seed = new one.")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { viewModel.playForeverMix(journeySeed) }) { Text("Play journey") }
                        OutlinedButton(onClick = { journeySeed = System.currentTimeMillis() }) { Text("New journey") }
                    }
                }
                item {
                    OwSection("Taste Time Machine")
                    val yb = yearsBack.toInt()
                    Text(TasteEngine.eraLabel(snap.events, yb), style = MaterialTheme.typography.bodyLarge)
                    Slider(
                        value = yearsBack, onValueChange = { yearsBack = it }, valueRange = 0f..20f, steps = 20,
                        colors = com.lastwave.app.ui.settings.lastWaveSliderColors(),
                    )
                    OwNote("What you actually played in that era of your life — plus era-affinity discoveries from the same artists.")
                    OutlinedButton(onClick = { viewModel.playEra(yearsBack.toInt()) }) { Text("Play that era") }
                }
                item {
                    OwSection("Emotion Weather")
                    val forecast = TasteEngine.weatherForecast(snap.events, snap.features, System.currentTimeMillis())
                    if (forecast != null) {
                        Text(
                            "Tomorrow looks like: ${TasteEngine.weatherLabel(forecast)}",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                    val daily = TasteEngine.dailyEnergy(snap.events, snap.features)
                    val recent = daily.entries.sortedByDescending { it.key }.take(14).sortedBy { it.key }
                    Column(modifier = Modifier.padding(top = 6.dp)) {
                        recent.forEach { (day, score) ->
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date(day)), style = MaterialTheme.typography.bodySmall)
                                Text(TasteEngine.weatherLabel(score), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    OutlinedButton(onClick = { viewModel.playForecastMix() }, modifier = Modifier.padding(top = 8.dp)) { Text("Play forecast mix") }
                }
                item {
                    OwSection("Routine shelf")
                    OwNote("What you tend to play at this hour, learned on-device.")
                    OutlinedButton(onClick = { viewModel.playRoutineShelf() }) { Text("Play my routine shelf") }
                }
                item {
                    OwSection("Two-Taste Fusion")
                    OwNote("Share your taste export with a friend; import theirs here. The queue favours compromise tracks neither of you brought alone.")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { viewModel.exportTasteShare() }) { Text("Export mine") }
                        OutlinedButton(onClick = { importLauncher.launch("application/json") }) { Text("Import theirs") }
                    }
                    if (partner.isNotEmpty()) {
                        val fused = remember(snap, partner) { TasteEngine.fusionMine(snap.stats, partner, limit = 8) }
                        fused.forEach { t ->
                            val compat = viewModel.compatibility(t.trackKey)
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${t.title} — ${t.artist}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                Text("${(compat * 100).toInt()}% match", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Button(onClick = { viewModel.playFusion() }, modifier = Modifier.padding(top = 6.dp)) { Text("Play fusion") }
                    }
                }
                item {
                    OwSection("Taste Universe Atlas")
                    OwNote("Your library as a map: left = older plays, right = recent; height = listening intensity. Tap a star to radio from that coordinate.")
                    AtlasCanvas(stats = snap.stats, features = snap.features, onPick = { picked ->
                        val near = snap.stats.sortedBy { s ->
                            val dx = abs((snap.features[s.trackKey]?.intensity ?: 0f) - (snap.features[picked.trackKey]?.intensity ?: 0f))
                            val dt = abs(s.lastPlayedAtMs - picked.lastPlayedAtMs).toFloat() / 86_400_000f
                            dx + dt * 0.02f
                        }.take(20)
                        viewModel.controllerPlayStats(near, "Atlas radio")
                    })
                }
                item {
                    OwSection("People Graph")
                    OwNote("Tag songs with the people they belong to. Private, on-device, yours to curate.")
                    val current = playerState.current
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = personName,
                            onValueChange = { personName = it },
                            label = { Text("Person") },
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(
                            onClick = {
                                if (current != null && personName.isNotBlank()) {
                                    viewModel.addPersonTrack(personName.trim(), listeningTrackKey(current.title, current.artist))
                                    viewModel.setStatus("Saved under $personName.")
                                }
                            },
                            enabled = current != null && personName.isNotBlank(),
                        ) { Text("Add current") }
                    }
                    val people = remember(prefs.peopleJson) { viewModel.peopleMap() }
                    people.entries.sortedBy { it.key }.forEach { (name, keys) ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("$name · ${keys.size} songs", style = MaterialTheme.typography.bodyMedium)
                            OutlinedButton(onClick = { viewModel.playPerson(name) }) { Text("Play soundtrack") }
                        }
                    }
                }
                item {
                    OwSection("Life Soundtrack Film")
                    if (film.isEmpty()) {
                        OwNote("Not enough listening days yet for a film. Keep listening — your year cuts itself.")
                    } else {
                        film.forEach { ch ->
                            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                                Text(ch.title, style = MaterialTheme.typography.titleSmall)
                                Text(ch.narration, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        OutlinedButton(onClick = { viewModel.narrateFilm() }) { Text("Narrate the film") }
                    }
                }
            }
        }
    }
}

@Composable
private fun AtlasCanvas(
    stats: List<TrackStat>,
    features: Map<String, com.lastwave.app.data.otherworldly.engine.TasteFeatures>,
    onPick: (TrackStat) -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val surfaceVariant = MaterialTheme.colorScheme.surfaceVariant
    var sizePx by remember { mutableStateOf(IntSize.Zero) }
    val points = remember(stats, features, sizePx) {
        if (sizePx.width == 0 || stats.isEmpty()) emptyList()
        else {
            val minT = stats.minOf { it.lastPlayedAtMs }.coerceAtLeast(1L)
            val maxT = stats.maxOf { it.lastPlayedAtMs }.coerceAtLeast(minT + 1)
            stats.map { s ->
                val x = ((s.lastPlayedAtMs - minT).toFloat() / (maxT - minT).toFloat()) * sizePx.width
                val y = sizePx.height - (features[s.trackKey]?.intensity ?: 0.5f) * sizePx.height
                Triple(s, x, y)
            }
        }
    }
    Canvas(
        modifier = Modifier.fillMaxWidth().height(220.dp)
            .onSizeChanged { sizePx = it }
            .pointerInput(points) {
                detectTapGestures { tap ->
                    val nearest = points.minByOrNull { (abs(it.second - tap.x) + abs(it.third - tap.y)) }
                    nearest?.let { onPick(it.first) }
                }
            },
    ) {
        drawRect(surfaceVariant)
        points.forEach { (_, x, y) ->
            drawCircle(primary, radius = 5f, center = Offset(x, y))
        }
    }
}
