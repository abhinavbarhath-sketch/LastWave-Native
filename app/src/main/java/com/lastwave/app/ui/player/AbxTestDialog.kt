package com.lastwave.app.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lastwave.app.playback.AbxSessionState
import com.lastwave.app.playback.AbxSlot
import com.lastwave.app.playback.AbxStatistics
import java.util.Locale
import kotlin.random.Random

/**
 * Interactive Blind A/B/X comparison modal dialog.
 *
 * Slot A = Processed DSP chain (`bypass = false`).
 * Slot B = Loudness-matched dry bypass (`bypass = true`).
 * Slot X = Randomized unknown target matching either A or B for the current trial.
 */
@Composable
internal fun AbxTestDialog(
    onSwitchBypass: (bypass: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var session by remember {
        mutableStateOf(AbxSessionState(currentXIsA = Random.nextBoolean()))
    }

    DisposableEffect(Unit) {
        onSwitchBypass(false)
        onDispose { onSwitchBypass(false) }
    }

    fun selectSlot(slot: AbxSlot) {
        session = session.copy(activeSlot = slot)
        val bypass = when (slot) {
            AbxSlot.A -> false
            AbxSlot.B -> true
            AbxSlot.X -> !session.currentXIsA
        }
        onSwitchBypass(bypass)
    }

    fun vote(guessXIsA: Boolean) {
        session = AbxStatistics.submitAnswer(session, guessXIsA)
        onSwitchBypass(false)
    }

    AlertDialog(
        onDismissRequest = {
            onSwitchBypass(false)
            onDismiss()
        },
        title = {
            Text(
                text = "Blind A/B/X Test",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    text = "A is Active DSP, B is Loudness-Matched Bypass. Audition X and decide whether X is A or B.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Trial ${session.trialsCompleted + 1}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "${session.correctCount}/${session.trialsCompleted} (${session.accuracyPercent}%)",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        val pValText = if (session.trialsCompleted == 0) {
                            "p-value: — (complete 8+ trials for statistical significance)"
                        } else {
                            val sig = if (session.pValue < 0.05) " • Audible Difference (p < 0.05)" else ""
                            String.format(Locale.US, "p = %.4f%s", session.pValue, sig)
                        }
                        Text(
                            text = pValText,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (session.trialsCompleted > 0 && session.pValue < 0.05) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }

                // Audition Buttons: A / B / X
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AbxSlot.entries.forEach { slot ->
                        val active = session.activeSlot == slot
                        if (active) {
                            Button(
                                onClick = { selectSlot(slot) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Listen ${slot.name}")
                            }
                        } else {
                            OutlinedButton(
                                onClick = { selectSlot(slot) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(slot.name)
                            }
                        }
                    }
                }

                // Vote Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    FilledTonalButton(
                        onClick = { vote(true) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("X is A (DSP)")
                    }
                    FilledTonalButton(
                        onClick = { vote(false) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("X is B (Dry)")
                    }
                }

                if (session.revealed) {
                    Text(
                        text = "Current hidden X = ${if (session.currentXIsA) "A (Active DSP)" else "B (Bypass)"}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }

                Spacer(Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { session = session.copy(revealed = !session.revealed) }) {
                        Text(if (session.revealed) "Hide X" else "Peek X")
                    }
                    TextButton(
                        onClick = {
                            session = AbxSessionState(currentXIsA = Random.nextBoolean())
                            onSwitchBypass(false)
                        },
                    ) {
                        Text("Reset Session")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSwitchBypass(false)
                    onDismiss()
                },
            ) {
                Text("Close")
            }
        },
    )
}
