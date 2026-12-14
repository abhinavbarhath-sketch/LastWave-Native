package com.lastwave.app.ui.otherworldly

import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.data.local.db.listeningTrackKey
import com.lastwave.app.data.otherworldly.engine.Physiology
import com.lastwave.app.ui.common.ExpressiveModalSheet
import java.util.Locale

/**
 * Otherworldly hub, redesigned for humans: one plain intro, what's on right
 * now, then four collapsible groups in everyday language. Every toggle maps
 * to the exact same preference field/viewModel call as before — presentation
 * only. The DJ text machinery lives in the "Talk to your DJ" sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OtherworldlyScreen(
    onBack: () -> Unit,
    onOpenTaste: () -> Unit,
    onOpenSenses: () -> Unit,
    onOpenJam: () -> Unit,
    onOpenLivingStudio: () -> Unit = {},
    viewModel: OtherworldlyViewModel = hiltViewModel(),
) {
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val heartRate by viewModel.heartRate.collectAsStateWithLifecycle()
    val zone by viewModel.zone.collectAsStateWithLifecycle()
    val levels by viewModel.deafLevels.collectAsStateWithLifecycle()
    val skinPattern by viewModel.skinPattern.collectAsStateWithLifecycle()
    val deafCaption by viewModel.deafCaption.collectAsStateWithLifecycle()
    val transparencyCaption by viewModel.transparencyCaption.collectAsStateWithLifecycle()
    val attBlocks by viewModel.attestationBlocks.collectAsStateWithLifecycle()
    val attHead by viewModel.attestationHead.collectAsStateWithLifecycle()
    val certJson by viewModel.certJson.collectAsStateWithLifecycle()
    val sayItFeedback by viewModel.sayItSummary.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()

    var storyDraft by remember { mutableStateOf("") }
    var sayItDraft by remember { mutableStateOf("") }
    var whisperDraft by remember { mutableStateOf("") }
    var showTalk by remember { mutableStateOf(false) }

    var feelOpen by remember { mutableStateOf(prefs.deafFirst || prefs.infrasound) }
    var adaptsOpen by remember { mutableStateOf(true) }
    var hearOpen by remember { mutableStateOf(prefs.transparency || prefs.hearingCompensation) }
    var fixOpen by remember { mutableStateOf(false) }

    val speechLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val texts = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
        val text = texts?.firstOrNull().orEmpty()
        if (text.isNotBlank()) viewModel.applySayIt(text)
    }
    fun launchSpeech() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toString())
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Say your mix…")
        }
        runCatching { speechLauncher.launch(intent) }
            .onFailure { viewModel.setStatus("Speech recognition is not available on this device — type instead.") }
    }

    val current = playerState.current
    val currentKey = current?.let { listeningTrackKey(it.title, it.artist) }.orEmpty()
    val activeCount = listOf(
        prefs.voiceHostDj, prefs.physiology, prefs.deafFirst, prefs.infrasound,
        prefs.transparency, prefs.roomReplayBuffer, prefs.cabinConcert, prefs.voiceRescue,
        prefs.hearingCompensation, prefs.precognitiveSkip, prefs.precognitiveCache,
        prefs.placeCapsules, prefs.citySoundtrack, prefs.breathFocus,
    ).count { it }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Otherworldly") },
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
                    "Extras that bend music around your body, hearing and room. " +
                        "Everything here is optional — turn on what you like and ignore the rest. " +
                        "Your normal playback never changes unless you ask.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
                if (activeCount > 0) {
                    Text(
                        "$activeCount ${if (activeCount == 1) "extra is" else "extras are"} on right now.",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                if (status.isNotBlank()) {
                    Text(status, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 6.dp))
                }
            }

            // Live deaf-first layer — the focal point whenever it is on.
            if (prefs.deafFirst || prefs.infrasound) {
                item {
                    OwSection("Live now — felt, not heard")
                    DeafVisualizer(
                        sub = levels.sub, bass = levels.bass, lowMid = levels.lowMid,
                        vocal = levels.vocal, high = levels.high,
                    )
                    val pattern = skinPattern
                    if (pattern != null && pattern.kind.name != "NONE") {
                        Text(
                            pattern.label,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    deafCaption?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    OwNote("Bass pulses on skin, vocal phrases as long strokes, sub-bass as deep thumps. Flashing captions describe each moment.")
                }
            }

            item {
                OwCollapsibleHeader(
                    title = "Feel it, don't just hear it",
                    summary = "Music designed to be felt on your skin and wrist.",
                    expanded = feelOpen,
                    onToggle = { feelOpen = !feelOpen },
                )
                if (feelOpen) {
                    OwToggleRow(
                        title = "Feel the beat",
                        subtitle = "Bass and rhythm as vibrations, vocal phrases as skin patterns. Designed deaf-first.",
                        icon = Icons.Rounded.Vibration,
                        checked = prefs.deafFirst,
                        onCheckedChange = { v -> viewModel.controllerUpdate { it.copy(deafFirst = v) } },
                    )
                    OwToggleRow(
                        title = "Deep bass you feel",
                        subtitle = "The sub-20 Hz you can't hear becomes deep thumps. The sound itself is untouched.",
                        icon = Icons.Rounded.Waves,
                        checked = prefs.infrasound,
                        onCheckedChange = { v -> viewModel.controllerUpdate { it.copy(infrasound = v) } },
                    )
                }
            }

            item {
                OwCollapsibleHeader(
                    title = "Music that adapts to you",
                    summary = "A DJ with memory, your heart rate, your routine.",
                    expanded = adaptsOpen,
                    onToggle = { adaptsOpen = !adaptsOpen },
                )
                if (adaptsOpen) {
                    OwToggleRow(
                        title = "Voice-Host DJ",
                        subtitle = "Narrates transitions like a radio host — and remembers your stories behind songs.",
                        icon = Icons.Rounded.Mic,
                        checked = prefs.voiceHostDj,
                        onCheckedChange = { v -> viewModel.controllerUpdate { it.copy(voiceHostDj = v) } },
                    )
                    OwActionRow(
                        title = "Talk to your DJ",
                        subtitle = "Tell it a story, describe a mix, or whisper commands.",
                        icon = Icons.Rounded.RecordVoiceOver,
                    ) { showTalk = true }
                    OwToggleRow(
                        title = "Follow your heart rate",
                        subtitle = "Watch heart-rate zones steer the energy — ramp for workouts, cool down after.",
                        icon = Icons.Rounded.Favorite,
                        checked = prefs.physiology,
                        onCheckedChange = { v -> viewModel.controllerUpdate { it.copy(physiology = v) } },
                    )
                    val hr = heartRate
                    if (hr == null) {
                        OwNote("No watch heart-rate yet. Open LastWave on the watch and allow Body Sensors — targets appear here live.")
                    } else {
                        Text(
                            "${hr.bpm} BPM · zone ${zone.name.lowercase().replace('_', ' ')} · HRV ${Physiology.coherenceBand(hr.hrvRmssdMs)}",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                    }
                    OwToggleRow(
                        title = "Breath-locked calm",
                        subtitle = "A gentle pulse at breathing rhythm while you work. An aid, not a medical claim.",
                        icon = Icons.Rounded.SelfImprovement,
                        checked = prefs.breathFocus,
                        onCheckedChange = { v -> viewModel.controllerUpdate { it.copy(breathFocus = v) } },
                    )
                    OwToggleRow(
                        title = "Ease into sleep",
                        subtitle = "Energy and volume ease down across your sleep window.",
                        icon = Icons.Rounded.Bedtime,
                        checked = prefs.sleepDescent,
                        onCheckedChange = { v -> viewModel.controllerUpdate { it.copy(sleepDescent = v) } },
                    )
                    OwToggleRow(
                        title = "Fade songs you skip",
                        subtitle = "Tracks you always abandon early get a gentle pre-fade, labelled honestly.",
                        icon = Icons.Rounded.FastForward,
                        checked = prefs.precognitiveSkip,
                        onCheckedChange = { v -> viewModel.controllerUpdate { it.copy(precognitiveSkip = v) } },
                    )
                    OwToggleRow(
                        title = "Queue tonight's music ahead",
                        subtitle = "Learns your hour-by-hour routine and pre-queues the next slot.",
                        icon = Icons.Rounded.Schedule,
                        checked = prefs.precognitiveCache,
                        onCheckedChange = { v -> viewModel.controllerUpdate { it.copy(precognitiveCache = v) } },
                    )
                }
            }

            item {
                OwCollapsibleHeader(
                    title = "Hear it your way",
                    summary = "Your ears, voices, and the world around you.",
                    expanded = hearOpen,
                    onToggle = { hearOpen = !hearOpen },
                )
                if (hearOpen) {
                    OwToggleRow(
                        title = "Pause for important sounds",
                        subtitle = "Sudden or voice sounds duck the music with a caption, then it resumes exactly. Runs while the app is open.",
                        icon = Icons.Rounded.Hearing,
                        checked = prefs.transparency,
                        onCheckedChange = { v -> viewModel.controllerUpdate { it.copy(transparency = v) } },
                    )
                    transparencyCaption?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    OwToggleRow(
                        title = "Clean up car noise",
                        subtitle = "Lessens live road noise in the car. Needs microphone permission.",
                        icon = Icons.Rounded.DirectionsCar,
                        checked = prefs.cabinConcert,
                        onCheckedChange = { v -> viewModel.controllerUpdate { it.copy(cabinConcert = v) } },
                    )
                    OwToggleRow(
                        title = "Hear as your ears hear",
                        subtitle = "Your 2-minute hearing-test curve, layered on your AutoEQ. Test in Senses & capture.",
                        icon = Icons.Rounded.Headphones,
                        checked = prefs.hearingCompensation,
                        onCheckedChange = { v -> viewModel.controllerUpdate { it.copy(hearingCompensation = v) } },
                    )
                    OwToggleRow(
                        title = "Clearer voices",
                        subtitle = "Presence lift for podcasts and speech, so words come forward.",
                        icon = Icons.Rounded.RecordVoiceOver,
                        checked = prefs.voiceRescue,
                        onCheckedChange = { v -> viewModel.controllerUpdate { it.copy(voiceRescue = v) } },
                    )
                }
            }

            item {
                OwCollapsibleHeader(
                    title = "Fix it & prove it",
                    summary = "Repair harsh recordings, and prove bit-perfect output.",
                    expanded = fixOpen,
                    onToggle = { fixOpen = !fixOpen },
                )
                if (fixOpen) {
                    Text("Bit-Perfect proof", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    OwNote(
                        "A hash chain over every block handed to output routing, live. The tap point is printed on the certificate itself — sceptics can recompute it.",
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { viewModel.startAttestation() }) { Text("Start proof") }
                        Button(onClick = { viewModel.stopAttestation("Live deck tap; unity-gain verdict from Signal Path") }) { Text("Mint certificate") }
                    }
                    if (attBlocks > 0) {
                        OwNote("Blocks hashed: $attBlocks · head ${attHead.take(16)}…")
                    }
                    if (certJson != null) {
                        OutlinedButton(onClick = { viewModel.shareCertificate() }) { Text("Share certificate") }
                    }
                    Text(
                        "Fix a harsh recording (labelled, bypassable):",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                        listOf("off" to "Off", "deharsh" to "De-harsh", "deess" to "De-ess", "restore" to "Restore").forEach { (id, label) ->
                            FilterChip(
                                selected = prefs.masterFixPreset == id,
                                onClick = { viewModel.controllerUpdate { p -> p.copy(masterFixPreset = id) } },
                                label = { Text(label) },
                            )
                        }
                    }
                }
            }

            item {
                OwSection("Explore")
                OwActionRow(
                    title = "Living Studio (Worlds A–E)",
                    subtitle = "Breathing Shell, Acoustic Glass, Alchemy Lab, Cover-Wall, Constellation Sky, Aquarium, Vaults & Cellar.",
                    icon = Icons.Rounded.GraphicEq,
                ) { onOpenLivingStudio() }
                OwActionRow(
                    title = "Mixes made for you",
                    subtitle = "Forever Mix, Time Machine, fusion with a friend, weather, your music story.",
                    icon = Icons.Rounded.GraphicEq,
                ) { onOpenTaste() }
                OwActionRow(
                    title = "Hearing test, places & capture",
                    subtitle = "2-minute hearing test, place capsules, recordings — and every feature, honestly labelled.",
                    icon = Icons.Rounded.Hearing,
                ) { onOpenSenses() }
                OwActionRow(
                    title = "Silent Disco Anywhere",
                    subtitle = "Jam party code — listen together, wherever you are.",
                    icon = Icons.Rounded.Group,
                ) { onOpenJam() }
            }
        }
    }

    if (showTalk) {
        ExpressiveModalSheet(
            title = "Talk to your DJ",
            subtitle = "Pick a persona, add the story behind this song, or describe the mix you want in one sentence.",
            icon = Icons.Rounded.Mic,
            onDismiss = { showTalk = false },
            scrollable = true,
        ) {
            Text("Persona", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                listOf("late_night" to "Late Night", "hype" to "Hype", "curator" to "Curator", "minimal" to "Minimal").forEach { (id, label) ->
                    FilterChip(
                        selected = prefs.djPersona == id,
                        onClick = { viewModel.controllerUpdate { p -> p.copy(djPersona = id) } },
                        label = { Text(label) },
                    )
                }
            }
            if (current != null) {
                Text(
                    "Now: ${current.title} — ${current.artist}",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 6.dp),
                )
                OutlinedTextField(
                    value = storyDraft,
                    onValueChange = { storyDraft = it },
                    label = { Text("Your story behind this song (the DJ remembers)") },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    minLines = 2,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    OutlinedButton(onClick = { viewModel.setStory(currentKey, storyDraft) }) { Text("Save story") }
                    Button(onClick = { viewModel.narrateNow() }) { Text("DJ, say it") }
                }
            }
            OwNote("Say-It DJ — describe the mix in a sentence:")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = sayItDraft,
                    onValueChange = { sayItDraft = it },
                    label = { Text("“Rain drive, vocals half, nothing sad…”") },
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(onClick = { launchSpeech() }) { Text("Speak") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                Button(
                    onClick = { if (sayItDraft.isNotBlank()) viewModel.setStatus(viewModel.applySayIt(sayItDraft)) },
                    enabled = sayItDraft.isNotBlank(),
                ) { Text("Apply mix") }
                OutlinedButton(onClick = { viewModel.clearSayItVocal() }) { Text("Clear voice lift") }
            }
            if (sayItFeedback.isNotBlank()) OwNote(sayItFeedback)
            OwNote("Whisper “next / softer” (quiet voice commands):")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = whisperDraft,
                    onValueChange = { whisperDraft = it },
                    label = { Text("next, softer, pause…") },
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(
                    onClick = {
                        if (whisperDraft.isNotBlank()) viewModel.setStatus(viewModel.handleWhisper(whisperDraft))
                    },
                    enabled = whisperDraft.isNotBlank(),
                ) { Text("Send") }
            }
        }
    }
}

@Composable
internal fun DeafVisualizer(sub: Float, bass: Float, lowMid: Float, vocal: Float, high: Float) {
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val surfaceVariant = MaterialTheme.colorScheme.surfaceVariant
    Box(modifier = Modifier.fillMaxWidth().height(110.dp)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val bands = listOf(sub, bass, lowMid, vocal, high)
            val bw = size.width / bands.size
            bands.forEachIndexed { i, level ->
                val h = size.height * level.coerceIn(0f, 1f)
                val x = i * bw + bw * 0.18f
                val w = bw * 0.64f
                drawRect(surfaceVariant, topLeft = Offset(x, 0f), size = Size(w, size.height))
                val color = if (i == 0) tertiary else primary
                drawRect(color, topLeft = Offset(x, size.height - h), size = Size(w, h))
            }
        }
    }
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        listOf("sub <20Hz", "bass", "warm", "voice", "sparkle").forEach {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
