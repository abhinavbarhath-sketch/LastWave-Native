package com.lastwave.app.ui.player.obsidian

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.playback.MusicPlayer

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LocalWifiSyncSheet(
    player: MusicPlayer,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var isPro by remember { mutableStateOf(false) }
    val syncState by LocalWifiSyncEngine.state.collectAsStateWithLifecycle()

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
                        text = "Listen Together",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = ObsidianTokens.TextPrimary,
                    )
                    Text(
                        text = "Sync wired headphones nearby over Wi-Fi",
                        style = MaterialTheme.typography.bodySmall,
                        color = ObsidianTokens.TextMuted,
                    )
                }
                SimpleProSegmentedPill(isPro = isPro, onToggle = { isPro = it })
            }

            FeatureWelcomeTipBanner(
                featureKey = "local_wifi_sync",
                cards = listOf(
                    WelcomeTipCard(
                        title = "1. No internet needed",
                        body = "Works over your local Wi-Fi network to keep nearby wired headphones in sync.",
                    ),
                    WelcomeTipCard(
                        title = "2. One phone hosts, others join",
                        body = "Tap Start on the host phone, or Scan Nearby on a friend's phone.",
                    ),
                    WelcomeTipCard(
                        title = "3. Pro timing stats",
                        body = "Switch to Pro to see local IP, port, RTT, and clock drift in ms.",
                    ),
                ),
            )

            ObsidianGlassCard {
                Text(
                    text = syncState.statusText,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = ObsidianTokens.TextPrimary,
                )
                Spacer(Modifier.height(12.dp))

                if (syncState.role == LocalSyncRole.NONE) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = { LocalWifiSyncEngine.startHosting(context, player) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ObsidianTokens.Emerald,
                                contentColor = Color.Black,
                            ),
                            shape = ObsidianTokens.PillShape,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp),
                        ) {
                            Text("Start", fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedButton(
                            onClick = { LocalWifiSyncEngine.startDiscovery(context) },
                            shape = ObsidianTokens.PillShape,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp),
                        ) {
                            Text("Join Nearby", color = ObsidianTokens.TextPrimary)
                        }
                    }
                } else {
                    Button(
                        onClick = { LocalWifiSyncEngine.stop() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.White.copy(alpha = 0.14f),
                            contentColor = ObsidianTokens.TextPrimary,
                        ),
                        shape = ObsidianTokens.PillShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text("Stop Wi-Fi Sync", fontWeight = FontWeight.SemiBold)
                    }
                }

                if (syncState.peers.isNotEmpty() && syncState.role == LocalSyncRole.NONE) {
                    Spacer(Modifier.height(12.dp))
                    syncState.peers.forEach { peer ->
                        OutlinedButton(
                            onClick = { LocalWifiSyncEngine.connectToPeer(peer, player) },
                            shape = ObsidianTokens.PillShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .defaultMinSize(minHeight = 48.dp),
                        ) {
                            Text("Connect to ${peer.serviceName}", color = ObsidianTokens.Emerald)
                        }
                    }
                }
            }

            if (isPro) {
                ObsidianGlassCard(elevated = true) {
                    Text(
                        text = "Network & Clock Sync",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ObsidianTokens.TextPrimary,
                    )
                    Spacer(Modifier.height(8.dp))
                    ProStatRow("Role", syncState.role.name)
                    ProStatRow("Local Address", "${syncState.localIp}:${syncState.port}")
                    ProStatRow("Connected Peers", "${syncState.connectedCount}")
                    ProStatRow("Round-Trip (RTT)", "${syncState.rttMs} ms")
                    ProStatRow("Clock Drift", "${syncState.clockDriftMs} ms")
                }
            }
        }
    }
}
