package com.lastwave.app.ui.otherworldly

import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.ChevronRight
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.data.local.db.listeningTrackKey
import com.lastwave.app.data.otherworldly.OtherworldlyCatalog
import com.lastwave.app.data.otherworldly.engine.Physiology
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OtherworldlyScreen(
    onBack: () -> Unit,
    onOpenTaste: () -> Unit,
    onOpenSenses: () -> Unit,
    onOpenJam: () -> Unit,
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
    val readyCount = OtherworldlyCatalog.features.count {
        it.status == com.lastwave.app.data.otherworldly.FeatureStatus.READY ||
            it.status == com.lastwave.app.data.otherworldly.FeatureStatus.NEEDS_PHONE_SENSOR ||
            it.status == com.lastwave.app.data.otherworldly.FeatureStatus.NEEDS_WEAR_SENSOR
    }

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
                OwNote(
                    "44 features from the Otherworldly roadmap, built on the existing DSP, Automix, Jam and Wear systems. " +
                        "$readyCount ship in this build; the rest name exactly what hardware or model they still need — listed in Senses & Capture.",
                )
                if (status.isNotBlank()) {
                    Text(status, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 6.dp))
                }
            }

            // DEAF-FIRST live layer — the focal point when enabled.
            if (prefs.deafFirst || prefs.infrasound) {
                item {
                    OwSection("DEAF-FIRST — live")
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
                OwSection("Living DJ")
                OwToggleRow(
                    title = "Voice-Host DJ with Memory",
                    subtitle = "Narrates transitions in a radio persona; remembers your stories behind songs.",
                    checked = prefs.voiceHostDj,
                    onCheckedChange = { v -> viewModel.controllerUpdate { it.copy(voiceHostDj = v) } },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                        modifier = Modifier.padding(top = 10.dp),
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

            item {
                OwSection("Body-synced")
                OwToggleRow(
                    title = "Physiology Sequencer",
                    subtitle = "Wear heart-rate zones steer the set — ramp for workouts, cool down after.",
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
                    )
                }
                OwToggleRow(
                    title = "DEAF-FIRST Music Mode",
                    subtitle = "Designed deaf-first: felt bass, beat on wrist, phrases as skin patterns.",
                    checked = prefs.deafFirst,
                    onCheckedChange = { v -> viewModel.controllerUpdate { it.copy(deafFirst = v) } },
                )
                OwToggleRow(
                    title = "Infrasound Translator",
                    subtitle = "Sub-20 Hz you can't hear, routed to deep haptic thumps. Audible path untouched.",
                    checked = prefs.infrasound,
                    onCheckedChange = { v -> viewModel.controllerUpdate { it.copy(infrasound = v) } },
                )
                OwToggleRow(
                    title = "Breath-Locked Focus",
                    subtitle = "Canvas pulses at 0.1 Hz resonance while you work. An aid, not a medical claim.",
                    checked = prefs.breathFocus,
                    onCheckedChange = { v -> viewModel.controllerUpdate { it.copy(breathFocus = v) } },
                )
                OwToggleRow(
                    title = "Sleep Descent",
                    subtitle = "Energy and volume ease down across your sleep window.",
                    checked = prefs.sleepDescent,
                    onCheckedChange = { v -> viewModel.controllerUpdate { it.copy(sleepDescent = v) } },
                )
            }

            item {
                OwSection("Audiophile sorcery")
                Text("Bit-Perfect Attestation", style = MaterialTheme.typography.bodyLarge)
                OwNote(
                    "Hash chain over every PCM block handed to output routing, live. Tap point is printed on the certificate itself — sceptics can recompute it.",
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
                OwNote("Master-Fix (labelled EQ repair, bypassable):")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("off" to "Off", "deharsh" to "De-harsh", "deess" to "De-ess", "restore" to "Restore").forEach { (id, label) ->
                        FilterChip(
                            selected = prefs.masterFixPreset == id,
                            onClick = { viewModel.controllerUpdate { p -> p.copy(masterFixPreset = id) } },
                            label = { Text(label) },
                        )
                    }
                }
                OwToggleRow(
                    title = "Voice Rescue",
                    subtitle = "Presence-lift EQ for podcasts & speech. Stem ducking waits for a separation model.",
                    checked = prefs.voiceRescue,
                    onCheckedChange = { v -> viewModel.controllerUpdate { it.copy(voiceRescue = v) } },
                )
            }

            item {
                OwSection("Sensory superpowers")
                OwToggleRow(
                    title = "Transparency Intelligence",
                    subtitle = "Sudden/voice sounds duck the music with a caption; resumes exactly. Runs while the app is open.",
                    checked = prefs.transparency,
                    onCheckedChange = { v -> viewModel.controllerUpdate { it.copy(transparency = v) } },
                )
                transparencyCaption?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                OwToggleRow(
                    title = "Cabin Concert",
                    subtitle = "Live road-noise inverse-EQ for the car. Needs microphone permission.",
                    checked = prefs.cabinConcert,
                    onCheckedChange = { v -> viewModel.controllerUpdate { it.copy(cabinConcert = v) } },
                )
                OwToggleRow(
                    title = "Hearing compensation",
                    subtitle = "Your sweep-fitted curve, layered on your AutoEQ. Test in Senses & Capture.",
                    checked = prefs.hearingCompensation,
                    onCheckedChange = { v -> viewModel.controllerUpdate { it.copy(hearingCompensation = v) } },
                )
            }

            item {
                OwSection("Future control")
                OwToggleRow(
                    title = "Pre-Cognitive Skip",
                    subtitle = "Tracks you always abandon early get a gentle pre-fade. Behavioural, labelled honestly.",
                    checked = prefs.precognitiveSkip,
                    onCheckedChange = { v -> viewModel.controllerUpdate { it.copy(precognitiveSkip = v) } },
                )
                OwToggleRow(
                    title = "Precognitive Cache (routine shelf)",
                    subtitle = "Learns your hour-by-hour routine and pre-queues tonight's slot.",
                    checked = prefs.precognitiveCache,
                    onCheckedChange = { v -> viewModel.controllerUpdate { it.copy(precognitiveCache = v) } },
                )
            }

            item {
                OwSection("More worlds")
                NavRow("Taste worlds — Forever Mix, Time Machine, Fusion, Weather, Atlas, People, Film") { onOpenTaste() }
                NavRow("Senses & capture — hearing, places, city, scene, vinyl, hum, loop, catalog") { onOpenSenses() }
                NavRow("Silent Disco Anywhere — Jam party code") { onOpenJam() }
            }
        }
    }
}

@Composable
private fun NavRow(label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
            val labels = listOf("sub", "bass", "warm", "voice", "sparkle")
            val bw = size.width / bands.size
            bands.forEachIndexed { i, level ->
                val h = size.height * level.coerceIn(0f, 1f)
                val x = i * bw + bw * 0.18f
                val w = bw * 0.64f
                drawRect(surfaceVariant, topLeft = Offset(x, 0f), size = Size(w, size.height))
                val color = if (i == 0) tertiary else primary
                drawRect(color, topLeft = Offset(x, size.height - h), size = Size(w, h))
                labels[i].let { }
            }
        }
    }
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        listOf("sub <20Hz", "bass", "warm", "voice", "sparkle").forEach {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
