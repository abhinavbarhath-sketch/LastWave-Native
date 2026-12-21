package com.lastwave.app.ui.player.obsidian

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HearingCheckSheet(
    isPlaying: Boolean,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var isPro by remember { mutableStateOf(false) }
    var snapshot by remember { mutableStateOf(HearingCheckEngine.inspectCurrent(context)) }

    LaunchedEffect(isPlaying) {
        while (true) {
            delay(2_000L)
            snapshot = HearingCheckEngine.recordListeningTick(context, 2_000L, isPlaying)
        }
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
                        text = "Safe Ears Check",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = ObsidianTokens.TextPrimary,
                    )
                    Text(
                        text = "Daily hearing comfort at your current volume",
                        style = MaterialTheme.typography.bodySmall,
                        color = ObsidianTokens.TextMuted,
                    )
                }
                SimpleProSegmentedPill(isPro = isPro, onToggle = { isPro = it })
            }

            FeatureWelcomeTipBanner(
                featureKey = "safe_ears_check",
                cards = listOf(
                    WelcomeTipCard(
                        title = "1. Live volume awareness",
                        body = "Checks your current media volume and output device to estimate ear comfort.",
                    ),
                    WelcomeTipCard(
                        title = "2. Emerald-to-amber meter",
                        body = "Shows how much safe listening time you have left today at this level.",
                    ),
                    WelcomeTipCard(
                        title = "3. Simple or Pro",
                        body = "Stay in Simple for plain time left, or tap Pro for dB SPL and daily dose %.",
                    ),
                ),
            )

            ObsidianGlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Text(
                        text = snapshot.remainingSafeLabel,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = ObsidianTokens.TextPrimary,
                    )
                    Text(
                        text = snapshot.deviceTypeLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = ObsidianTokens.TextMuted,
                    )
                }

                Spacer(Modifier.height(14.dp))

                // Emerald-to-amber progress bar
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(14.dp)
                        .clip(ObsidianTokens.PillShape)
                        .background(Color.White.copy(alpha = 0.10f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(snapshot.safeFraction.coerceIn(0.04f, 1f))
                            .fillMaxHeight()
                            .clip(ObsidianTokens.PillShape)
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(
                                        ObsidianTokens.Emerald,
                                        if (snapshot.isSafe) ObsidianTokens.Emerald else ObsidianTokens.Amber,
                                    ),
                                ),
                            ),
                    )
                }

                Spacer(Modifier.height(12.dp))
                Text(
                    text = snapshot.advice,
                    style = MaterialTheme.typography.bodySmall,
                    color = ObsidianTokens.TextMuted,
                )
            }

            if (isPro) {
                ObsidianGlassCard(elevated = true) {
                    Text(
                        text = "Technical Details",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ObsidianTokens.TextPrimary,
                    )
                    Spacer(Modifier.height(10.dp))
                    ProStatRow("Estimated SPL", "${snapshot.estimatedSplDb} dB")
                    ProStatRow("Daily NIOSH Dose", "${snapshot.dailyDosePercent}%")
                    ProStatRow("Media Volume", "${snapshot.volumePercent}%")
                    ProStatRow("Output Path", snapshot.deviceTypeLabel)
                    Spacer(Modifier.height(8.dp))
                    TextButton(
                        onClick = {
                            HearingCheckEngine.resetTodayDose(context)
                            snapshot = HearingCheckEngine.inspectCurrent(context)
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = ObsidianTokens.Amber),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text("Reset today's dose counter")
                    }
                }
            }
        }
    }
}

@Composable
internal fun ProStatRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = ObsidianTokens.TextMuted,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = ObsidianTokens.TextPrimary,
        )
    }
}
