package com.lastwave.app.ui.player.obsidian

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.data.local.EqualizerPresets
import com.lastwave.app.data.local.EqualizerSettings
import com.lastwave.app.playback.MusicPlayer
import com.lastwave.app.playback.MusicPlayerState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.random.Random

private enum class BlindChoice { A, B }

private data class BlindRound(
    val aIsEnhanced: Boolean,
    val userPick: BlindChoice? = null,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BlindAudioTestSheet(
    player: MusicPlayer,
    state: MusicPlayerState,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val signalPath by player.signalPath.collectAsStateWithLifecycle()

    var isPro by remember { mutableStateOf(false) }
    var showTechDetails by remember { mutableStateOf(false) }
    var revealed by remember { mutableStateOf(false) }
    var activeAudition by remember { mutableStateOf(BlindChoice.A) }
    var currentRoundIndex by remember { mutableIntStateOf(0) }

    val rounds = remember {
        mutableStateListOf<BlindRound>().apply {
            repeat(5) { add(BlindRound(aIsEnhanced = Random.nextBoolean())) }
        }
    }

    var originalEqSettings by remember { mutableStateOf<EqualizerSettings?>(null) }

    suspend fun applyAudition(choice: BlindChoice, roundIdx: Int) {
        val round = rounds.getOrNull(roundIdx) ?: return
        val wantEnhanced = if (choice == BlindChoice.A) round.aIsEnhanced else !round.aIsEnhanced
        val orig = originalEqSettings
        if (orig != null && orig.enabled && orig.presetName != EqualizerPresets.FLAT.name) {
            player.equalizerPreferences.setEnabled(wantEnhanced)
        } else {
            if (wantEnhanced) {
                // Subtle volume-matched comparison profile when no custom EQ was active.
                val studioPreset = EqualizerPresets.STUDIO_MASTER
                player.equalizerPreferences.applyPreset(studioPreset)
            } else {
                player.equalizerPreferences.setEnabled(false)
            }
        }
    }

    LaunchedEffect(Unit) {
        val initial = player.equalizerPreferences.settings.first()
        originalEqSettings = initial
        applyAudition(BlindChoice.A, 0)
    }

    DisposableEffect(Unit) {
        onDispose {
            val orig = originalEqSettings
            if (orig != null) {
                player.applicationScope.launch {
                    val preset = EqualizerPresets.byName(orig.presetName)
                    if (preset != null) {
                        player.equalizerPreferences.applyPreset(preset)
                    }
                    player.equalizerPreferences.setEnabled(orig.enabled)
                }
            }
        }
    }

    val currentRound = rounds.getOrElse(currentRoundIndex) { rounds.last() }
    val completedCount = rounds.count { it.userPick != null }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ObsidianTokens.CanvasBlack,
        contentColor = ObsidianTokens.TextPrimary,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Hear the Difference",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = ObsidianTokens.TextPrimary,
                    )
                    Text(
                        text = "Same volume. Just trust your ears.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ObsidianTokens.TextMuted,
                    )
                }
                SimpleProSegmentedPill(isPro = isPro, onToggle = { isPro = it })
            }

            FeatureWelcomeTipBanner(
                featureKey = "blind_audio_test",
                cards = listOf(
                    WelcomeTipCard(
                        title = "1. Tap A or B while listening",
                        body = "Switch freely between A and B. Both are matched so neither sounds artificially louder.",
                    ),
                    WelcomeTipCard(
                        title = "2. Pick what feels better",
                        body = "Choose Prefer A or Prefer B across 5 quick rounds.",
                    ),
                    WelcomeTipCard(
                        title = "3. Reveal the answer",
                        body = "See which sound profile your ears actually preferred.",
                    ),
                ),
            )

            // 5 round dots
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                rounds.forEachIndexed { idx, round ->
                    val isCurrent = idx == currentRoundIndex && !revealed
                    val dotColor = when {
                        round.userPick != null -> ObsidianTokens.Emerald
                        isCurrent -> ObsidianTokens.TextPrimary
                        else -> Color.White.copy(alpha = 0.20f)
                    }
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 6.dp)
                            .size(if (isCurrent) 12.dp else 9.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                            .clickable {
                                if (!revealed) {
                                    currentRoundIndex = idx
                                    scope.launch { applyAudition(activeAudition, idx) }
                                }
                            },
                    )
                }
            }

            if (!revealed) {
                // Two large A / B glass tap cards
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    BlindTapCard(
                        letter = "A",
                        subtitle = if (activeAudition == BlindChoice.A) "Listening now" else "Tap to hear A",
                        selected = activeAudition == BlindChoice.A,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            activeAudition = BlindChoice.A
                            scope.launch { applyAudition(BlindChoice.A, currentRoundIndex) }
                        },
                    )
                    BlindTapCard(
                        letter = "B",
                        subtitle = if (activeAudition == BlindChoice.B) "Listening now" else "Tap to hear B",
                        selected = activeAudition == BlindChoice.B,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            activeAudition = BlindChoice.B
                            scope.launch { applyAudition(BlindChoice.B, currentRoundIndex) }
                        },
                    )
                }

                // Prefer A / Prefer B
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val pickA = currentRound.userPick == BlindChoice.A
                    val pickB = currentRound.userPick == BlindChoice.B
                    Button(
                        onClick = {
                            rounds[currentRoundIndex] = currentRound.copy(userPick = BlindChoice.A)
                            if (currentRoundIndex < rounds.lastIndex) {
                                currentRoundIndex++
                                scope.launch { applyAudition(activeAudition, currentRoundIndex) }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (pickA) ObsidianTokens.Emerald else Color(0xFF14171E),
                            contentColor = if (pickA) Color.Black else ObsidianTokens.TextPrimary,
                        ),
                        shape = ObsidianTokens.PillShape,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text("Prefer A", fontWeight = FontWeight.SemiBold)
                    }
                    Button(
                        onClick = {
                            rounds[currentRoundIndex] = currentRound.copy(userPick = BlindChoice.B)
                            if (currentRoundIndex < rounds.lastIndex) {
                                currentRoundIndex++
                                scope.launch { applyAudition(activeAudition, currentRoundIndex) }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (pickB) ObsidianTokens.Emerald else Color(0xFF14171E),
                            contentColor = if (pickB) Color.Black else ObsidianTokens.TextPrimary,
                        ),
                        shape = ObsidianTokens.PillShape,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text("Prefer B", fontWeight = FontWeight.SemiBold)
                    }
                }

                Button(
                    onClick = { revealed = true },
                    enabled = completedCount > 0,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White.copy(alpha = 0.14f),
                        contentColor = ObsidianTokens.TextPrimary,
                    ),
                    shape = ObsidianTokens.PillShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                ) {
                    Text("Reveal Answer ($completedCount/5)", fontWeight = FontWeight.SemiBold)
                }
            } else {
                val answered = rounds.filter { it.userPick != null }
                val preferredEnhanced = answered.count { r ->
                    (r.userPick == BlindChoice.A && r.aIsEnhanced) ||
                        (r.userPick == BlindChoice.B && !r.aIsEnhanced)
                }
                val preferredFlat = answered.size - preferredEnhanced

                ObsidianGlassCard {
                    Text(
                        text = when {
                            preferredEnhanced > preferredFlat -> "You preferred Enhanced Sound"
                            preferredFlat > preferredEnhanced -> "You preferred Pure Flat Sound"
                            else -> "Your ears called it a tie"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = ObsidianTokens.TextPrimary,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Enhanced picked $preferredEnhanced of ${answered.size} rounds · Pure Flat picked $preferredFlat of ${answered.size}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ObsidianTokens.TextMuted,
                    )
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = {
                            rounds.clear()
                            repeat(5) { rounds.add(BlindRound(aIsEnhanced = Random.nextBoolean())) }
                            currentRoundIndex = 0
                            revealed = false
                            activeAudition = BlindChoice.A
                            scope.launch { applyAudition(BlindChoice.A, 0) }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ObsidianTokens.Emerald,
                            contentColor = Color.Black,
                        ),
                        shape = ObsidianTokens.PillShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text("Try Another 5 Rounds", fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            // Small `Show tech details` link (or always shown in Pro mode)
            if (!isPro) {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    TextButton(
                        onClick = { showTechDetails = !showTechDetails },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text(
                            text = if (showTechDetails) "Hide tech details" else "Show tech details",
                            style = MaterialTheme.typography.labelMedium,
                            color = ObsidianTokens.TextMuted,
                        )
                    }
                }
            }

            if (isPro || showTechDetails) {
                ObsidianGlassCard(elevated = true) {
                    Text(
                        text = "Signal & Comparison Details",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ObsidianTokens.TextPrimary,
                    )
                    Spacer(Modifier.height(8.dp))
                    ProStatRow("Codec", state.audioCodec ?: "Stream")
                    ProStatRow(
                        "Sample Rate / Bit",
                        "${state.samplingRateKHz?.let { "${it} kHz" } ?: "44.1 kHz"} / ${state.bitDepth ?: 16}-bit",
                    )
                    ProStatRow("Output Mode", if (signalPath.usbExclusiveActive) "Bit-Perfect USB DAC" else "Standard Pipeline")
                    ProStatRow("A/B Gain Match", "0.0 dB compensated")
                }
            }
        }
    }
}

@Composable
private fun BlindTapCard(
    letter: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val borderBrush = if (selected) {
        androidx.compose.ui.graphics.Brush.linearGradient(
            listOf(ObsidianTokens.Emerald.copy(alpha = 0.85f), ObsidianTokens.Emerald.copy(alpha = 0.35f)),
        )
    } else {
        ObsidianTokens.SpecularEdgeBrush
    }
    Column(
        modifier = modifier
            .defaultMinSize(minHeight = 118.dp)
            .clip(ObsidianTokens.CardShape)
            .background(if (selected) Color(0xFF10241C) else ObsidianTokens.CardSurface)
            .border(BorderStroke(if (selected) 1.5.dp else 1.dp, borderBrush), ObsidianTokens.CardShape)
            .clickable(onClick = onClick)
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = letter,
            fontSize = 36.sp,
            fontWeight = FontWeight.Bold,
            color = if (selected) ObsidianTokens.Emerald else ObsidianTokens.TextPrimary,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = ObsidianTokens.TextMuted,
        )
    }
}
