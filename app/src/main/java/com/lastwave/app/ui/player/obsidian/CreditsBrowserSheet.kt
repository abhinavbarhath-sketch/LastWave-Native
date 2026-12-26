package com.lastwave.app.ui.player.obsidian

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.lastwave.app.playback.PlayableTrack

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun CreditsBrowserSheet(
    track: PlayableTrack?,
    onOpenArtist: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var isPro by remember { mutableStateOf(false) }
    var credits by remember(track?.videoId, track?.title, track?.artist) {
        mutableStateOf(CreditsResult(emptyList(), "Loading..."))
    }

    LaunchedEffect(track?.videoId, track?.title, track?.artist) {
        credits = CreditsBrowserEngine.loadCredits(track)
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
                        text = "Who Made This?",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = ObsidianTokens.TextPrimary,
                    )
                    Text(
                        text = track?.title ?: "Tap a person to explore their work",
                        style = MaterialTheme.typography.bodySmall,
                        color = ObsidianTokens.TextMuted,
                    )
                }
                SimpleProSegmentedPill(isPro = isPro, onToggle = { isPro = it })
            }

            FeatureWelcomeTipBanner(
                featureKey = "credits_browser",
                cards = listOf(
                    WelcomeTipCard(
                        title = "1. See the people behind the song",
                        body = "Artists, featured guests, producers, and release details in one clean place.",
                    ),
                    WelcomeTipCard(
                        title = "2. Tap any artist chip",
                        body = "Jump straight to an artist's page to hear more of their music.",
                    ),
                    WelcomeTipCard(
                        title = "3. Pro metadata",
                        body = "Toggle Pro to inspect source, track ID, and release metadata.",
                    ),
                ),
            )

            ObsidianGlassCard {
                if (credits.chips.isEmpty()) {
                    Text(
                        text = "No credits available for this track yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ObsidianTokens.TextMuted,
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        credits.chips.forEach { chip ->
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clip(ObsidianTokens.PillShape)
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .border(
                                        BorderStroke(1.dp, ObsidianTokens.SpecularEdgeBrush),
                                        ObsidianTokens.PillShape,
                                    )
                                    .then(
                                        if (chip.searchable) {
                                            Modifier.clickable {
                                                onDismiss()
                                                onOpenArtist(chip.name)
                                            }
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "${chip.name} · ${chip.role}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = ObsidianTokens.TextPrimary,
                                )
                            }
                        }
                    }
                }
            }

            if (isPro) {
                ObsidianGlassCard(elevated = true) {
                    Text(
                        text = "Metadata Details",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ObsidianTokens.TextPrimary,
                    )
                    Spacer(Modifier.height(8.dp))
                    ProStatRow("Source", credits.sourceLabel)
                    ProStatRow("Track ID", track?.videoId ?: "Local / Unknown")
                    ProStatRow("Album", track?.album ?: "Single / Unknown")
                }
            }
        }
    }
}
