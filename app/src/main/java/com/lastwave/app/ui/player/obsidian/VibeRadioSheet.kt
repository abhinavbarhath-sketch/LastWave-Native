package com.lastwave.app.ui.player.obsidian

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lastwave.app.playback.MusicPlayer
import com.lastwave.app.playback.MusicPlayerState

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun VibeRadioSheet(
    player: MusicPlayer,
    state: MusicPlayerState,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var isPro by remember { mutableStateOf(false) }
    var started by remember { mutableStateOf(false) }
    val profile = remember(state.current?.videoId, state.deckBlendTelemetry) {
        VibeRadioEngine.analyze(state)
    }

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
                        text = "Match This Vibe",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = ObsidianTokens.TextPrimary,
                    )
                    Text(
                        text = state.current?.title?.let { "Inspired by $it" } ?: "Queue songs with this same mood",
                        style = MaterialTheme.typography.bodySmall,
                        color = ObsidianTokens.TextMuted,
                    )
                }
                SimpleProSegmentedPill(isPro = isPro, onToggle = { isPro = it })
            }

            FeatureWelcomeTipBanner(
                featureKey = "vibe_radio",
                cards = listOf(
                    WelcomeTipCard(
                        title = "1. Plain-English vibe tags",
                        body = "See the mood and pace of the current song without DJ jargon.",
                    ),
                    WelcomeTipCard(
                        title = "2. One-tap Vibe Radio",
                        body = "Queues matching songs next while keeping your current track playing.",
                    ),
                    WelcomeTipCard(
                        title = "3. Pro harmonic view",
                        body = "Switch to Pro anytime to inspect Camelot key, BPM, and energy.",
                    ),
                ),
            )

            ObsidianGlassCard {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    profile.primaryTags.forEach { tag ->
                        Box(
                            modifier = Modifier
                                .clip(ObsidianTokens.PillShape)
                                .background(Color.White.copy(alpha = 0.08f))
                                .border(BorderStroke(1.dp, ObsidianTokens.SpecularEdgeBrush), ObsidianTokens.PillShape)
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = tag,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                color = ObsidianTokens.TextPrimary,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = profile.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = ObsidianTokens.TextMuted,
                )
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = {
                        val seed = state.current
                        if (seed != null) {
                            player.startVibeRadio(seed)
                            started = true
                        }
                    },
                    enabled = state.current != null,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ObsidianTokens.Emerald,
                        contentColor = Color.Black,
                    ),
                    shape = ObsidianTokens.PillShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                ) {
                    Text(
                        text = if (started) "Vibe Radio Queued" else "Start Vibe Radio",
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            if (isPro) {
                ObsidianGlassCard(elevated = true) {
                    Text(
                        text = "Harmonic & Tempo Telemetry",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ObsidianTokens.TextPrimary,
                    )
                    Spacer(Modifier.height(8.dp))
                    ProStatRow("Camelot Key", profile.proCamelotKey)
                    ProStatRow("Tempo", profile.proBpm)
                    ProStatRow("Energy", profile.proEnergy)
                }
            }
        }
    }
}
