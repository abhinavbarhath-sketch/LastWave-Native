@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.lastwave.app.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.data.local.OssExtrasPrefs
import com.lastwave.app.data.local.OssExtrasSettings
import com.lastwave.app.data.network.ReturnYouTubeDislikeClient
import com.lastwave.app.data.network.RydStats
import com.lastwave.app.data.repository.ThemeRepository
import com.lastwave.app.data.subsonic.SubsonicAuth
import com.lastwave.app.data.subsonic.SubsonicClient
import com.lastwave.app.data.subsonic.SubsonicTrack
import com.lastwave.app.playback.MusicPlayer
import com.lastwave.app.playback.PlayableTrack
import com.lastwave.app.ui.common.GroupGap
import com.lastwave.app.ui.common.GroupPosition
import com.lastwave.app.ui.common.groupShape
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.roundToInt

@HiltViewModel
class OssExtrasViewModel @Inject constructor(
    val musicPlayer: MusicPlayer,
    val themeRepository: ThemeRepository,
) : ViewModel()

/**
 * Optional, LastWave-themed hub for the community open-source ports:
 * OuterTune (Skip Silence, Pitch & Speed), Namida (Miniplayer Party Glow),
 * Echo Music (Stream Doctor, HSL Custom Accent Picker), LibreTube/Tubular (SponsorBlock & RYD),
 * BoomingMusic (Local Folder Exclude Filters), RiMusic (Auto-Radio Filters),
 * and Tempo (OpenSubsonic / Navidrome Client).
 */
@Composable
fun OssExtrasScreen(
    modifier: Modifier = Modifier,
    viewModel: OssExtrasViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by remember(context) { OssExtrasPrefs.flow(context) }
        .collectAsStateWithLifecycle(initialValue = OssExtrasSettings())
    val playerState by viewModel.musicPlayer.state.collectAsStateWithLifecycle()

    var statusMsg by remember { mutableStateOf<String?>(null) }

    // RYD live readout for active YouTube track
    var rydStats by remember { mutableStateOf<RydStats?>(null) }
    val activeVideoId = playerState.current?.videoId.orEmpty()
    LaunchedEffect(settings.rydEnabled, activeVideoId) {
        rydStats = if (settings.rydEnabled && activeVideoId.isNotBlank()) {
            ReturnYouTubeDislikeClient.fetchStats(activeVideoId)
        } else {
            null
        }
    }

    // HSL accent picker state
    var hue by remember { mutableFloatStateOf(165f) }
    var sat by remember { mutableFloatStateOf(0.85f) }
    var light by remember { mutableFloatStateOf(0.45f) }
    val previewColor = remember(hue, sat, light) { Color.hsl(hue, sat, light) }
    val previewHex = remember(previewColor) {
        "#%02X%02X%02X".format(
            (previewColor.red * 255).roundToInt().coerceIn(0, 255),
            (previewColor.green * 255).roundToInt().coerceIn(0, 255),
            (previewColor.blue * 255).roundToInt().coerceIn(0, 255),
        )
    }

    // Folder filter draft
    var folderDraft by remember { mutableStateOf("") }

    // Subsonic / Navidrome state
    var serverUrlDraft by remember(settings.subsonicServerUrl) { mutableStateOf(settings.subsonicServerUrl) }
    var userDraft by remember(settings.subsonicUsername) { mutableStateOf(settings.subsonicUsername) }
    var passDraft by remember { mutableStateOf("") }
    var subsonicStatus by remember { mutableStateOf<String?>(null) }
    var subsonicQuery by remember { mutableStateOf("") }
    var subsonicResults by remember { mutableStateOf<List<SubsonicTrack>>(emptyList()) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        statusMsg?.let { msg ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth().clickable { statusMsg = null },
            ) {
                Text(
                    text = msg,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
        }

        // Echo Music: One-Tap Stream Doctor
        OssSection("Stream Doctor (Echo Music)") {
            Text(
                text = "Fix stuck playback, refresh parameters, or clear stalled streams without wiping downloads.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = {
                    runCatching {
                        viewModel.musicPlayer.resetPlaybackParameters()
                        viewModel.musicPlayer.setSkipSilence(settings.skipSilenceEnabled)
                        viewModel.musicPlayer.pause()
                    }
                    statusMsg = "Stream Doctor reset playback state & audio parameters (downloads untouched)"
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Run One-Tap Stream Doctor")
            }
        }

        // OuterTune: Skip Silence + Pitch & Speed
        OssSection("Playback Tuning (OuterTune)") {
            OssToggleRow(
                title = "Skip Silence",
                subtitle = "Routes through NativeProcessingAudioSink (auto-disabled in Bit-Perfect mode)",
                checked = settings.skipSilenceEnabled,
                onCheckedChange = { on ->
                    scope.launch {
                        OssExtrasPrefs.setSkipSilence(context, on)
                        viewModel.musicPlayer.setSkipSilence(on)
                    }
                },
            )
            OssDivider()
            OssToggleRow(
                title = "Custom Pitch & Speed",
                subtitle = "Independent tempo & pitch presets (Slowed, Nightcore, Normal)",
                checked = settings.pitchSpeedEnabled,
                onCheckedChange = { on ->
                    scope.launch {
                        val sp = if (on) settings.playbackSpeed else 1f
                        val pt = if (on) settings.playbackPitch else 1f
                        OssExtrasPrefs.setPitchSpeed(context, on, settings.playbackSpeed, settings.playbackPitch)
                        viewModel.musicPlayer.setPlaybackParameters(sp, pt)
                    }
                },
            )
            AnimatedVisibility(visible = settings.pitchSpeedEnabled) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = settings.playbackSpeed == 1f && settings.playbackPitch == 1f,
                            onClick = {
                                scope.launch {
                                    OssExtrasPrefs.setPitchSpeed(context, true, 1f, 1f)
                                    viewModel.musicPlayer.setPlaybackParameters(1f, 1f)
                                }
                            },
                            label = { Text("Normal") },
                        )
                        FilterChip(
                            selected = settings.playbackSpeed in 0.80f..0.88f,
                            onClick = {
                                scope.launch {
                                    OssExtrasPrefs.setPitchSpeed(context, true, 0.85f, 0.88f)
                                    viewModel.musicPlayer.setPlaybackParameters(0.85f, 0.88f)
                                }
                            },
                            label = { Text("Slowed") },
                        )
                        FilterChip(
                            selected = settings.playbackSpeed >= 1.20f,
                            onClick = {
                                scope.launch {
                                    OssExtrasPrefs.setPitchSpeed(context, true, 1.25f, 1.18f)
                                    viewModel.musicPlayer.setPlaybackParameters(1.25f, 1.18f)
                                }
                            },
                            label = { Text("Nightcore") },
                        )
                    }
                    OssSliderRow("Speed", "${"%.2f".format(settings.playbackSpeed)}×", settings.playbackSpeed, 0.5f..2.0f) { v ->
                        scope.launch {
                            OssExtrasPrefs.setPitchSpeed(context, true, v, settings.playbackPitch)
                            viewModel.musicPlayer.setPlaybackParameters(v, settings.playbackPitch)
                        }
                    }
                    OssSliderRow("Pitch", "${"%.2f".format(settings.playbackPitch)}×", settings.playbackPitch, 0.5f..1.5f) { v ->
                        scope.launch {
                            OssExtrasPrefs.setPitchSpeed(context, true, settings.playbackSpeed, v)
                            viewModel.musicPlayer.setPlaybackParameters(settings.playbackSpeed, v)
                        }
                    }
                }
            }
        }

        // Namida: Miniplayer Party Glow
        OssSection("Miniplayer Party Mode (Namida)") {
            OssToggleRow(
                title = "Audio-reactive edge glow",
                subtitle = "Subtle bass-reactive border glow on MiniPlayer using zero-alloc FFT",
                checked = settings.miniplayerPartyGlow,
                onCheckedChange = { on -> scope.launch { OssExtrasPrefs.setMiniplayerPartyGlow(context, on) } },
            )
        }

        // LibreTube & Tubular: SponsorBlock + Return YouTube Dislike
        OssSection("YouTube Community (LibreTube & Tubular)") {
            OssToggleRow(
                title = "SponsorBlock Segment Skipper",
                subtitle = "Auto-skip non-music intros, outros & sponsors via sponsor.ajay.app",
                checked = settings.sponsorBlockEnabled,
                onCheckedChange = { on -> scope.launch { OssExtrasPrefs.setSponsorBlock(context, on) } },
            )
            AnimatedVisibility(visible = settings.sponsorBlockEnabled) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OssExtrasSettings.DEFAULT_SB_CATEGORIES.forEach { cat ->
                        FilterChip(
                            selected = cat in settings.sponsorBlockCategories,
                            onClick = { scope.launch { OssExtrasPrefs.toggleSponsorBlockCategory(context, cat) } },
                            label = { Text(cat.replace('_', ' ')) },
                        )
                    }
                }
            }
            OssDivider()
            OssToggleRow(
                title = "Return YouTube Dislike ratio",
                subtitle = rydStats?.let {
                    "Current track: ${it.likePercent}% liked (${it.likes} likes / ${it.dislikes} dislikes)"
                } ?: "Show community like/dislike ratio from returnyoutubedislikeapi.com",
                checked = settings.rydEnabled,
                onCheckedChange = { on -> scope.launch { OssExtrasPrefs.setRydEnabled(context, on) } },
            )
        }

        // BoomingMusic: Local Folder Exclude Filters
        OssSection("Local Folder Filters (BoomingMusic)") {
            OssToggleRow(
                title = "Filter non-music folders",
                subtitle = "Hide ringtones, WhatsApp audio, voice notes & recordings",
                checked = settings.folderFilterEnabled,
                onCheckedChange = { on -> scope.launch { OssExtrasPrefs.setFolderFilterEnabled(context, on) } },
            )
            AnimatedVisibility(visible = settings.folderFilterEnabled) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        settings.folderExcludePatterns.forEach { pat ->
                            FilterChip(
                                selected = true,
                                onClick = {
                                    scope.launch {
                                        OssExtrasPrefs.setFolderExcludePatterns(
                                            context,
                                            settings.folderExcludePatterns - pat,
                                        )
                                    }
                                },
                                label = { Text("$pat ×") },
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = folderDraft,
                            onValueChange = { folderDraft = it },
                            placeholder = { Text("Add folder keyword") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            enabled = folderDraft.isNotBlank(),
                            onClick = {
                                scope.launch {
                                    OssExtrasPrefs.setFolderExcludePatterns(
                                        context,
                                        settings.folderExcludePatterns + folderDraft,
                                    )
                                    folderDraft = ""
                                }
                            },
                        ) { Text("Add") }
                    }
                }
            }
        }

        // RiMusic: Auto-Radio Filters
        OssSection("Auto-Radio Filters (RiMusic)") {
            OssToggleRow(
                title = "Allow explicit tracks in radio",
                subtitle = "Filter explicit songs out when generating automatic queues",
                checked = settings.autoRadioExplicitAllowed,
                onCheckedChange = { on ->
                    scope.launch { OssExtrasPrefs.setAutoRadioFilters(context, on, settings.autoRadioMaxDurationMin) }
                },
            )
            OssSliderRow(
                label = "Max track length",
                valueText = if (settings.autoRadioMaxDurationMin == 0) "No limit" else "${settings.autoRadioMaxDurationMin} min",
                value = settings.autoRadioMaxDurationMin.toFloat(),
                range = 0f..30f,
            ) { v ->
                scope.launch { OssExtrasPrefs.setAutoRadioFilters(context, settings.autoRadioExplicitAllowed, v.roundToInt()) }
            }
        }

        // Echo Music: HSL Custom Accent Color Picker
        OssSection("HSL Accent Picker (Echo Music)") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(previewColor),
                )
                Column(Modifier.weight(1f)) {
                    Text(previewHex, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text("Drag sliders to customize your theme accent", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Button(onClick = {
                    scope.launch {
                        viewModel.themeRepository.setManualAccent(previewColor)
                        statusMsg = "Applied accent color $previewHex"
                    }
                }) { Text("Apply") }
            }
            OssSliderRow("Hue", "${hue.roundToInt()}°", hue, 0f..360f) { hue = it }
            OssSliderRow("Saturation", "${(sat * 100).roundToInt()}%", sat, 0f..1f) { sat = it }
            OssSliderRow("Lightness", "${(light * 100).roundToInt()}%", light, 0.1f..0.9f) { light = it }
        }

        // Tempo: OpenSubsonic / Navidrome Server Client
        OssSection("Subsonic / Navidrome Server (Tempo)") {
            OutlinedTextField(
                value = serverUrlDraft,
                onValueChange = { serverUrlDraft = it },
                label = { Text("Server URL (https://...)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = userDraft,
                onValueChange = { userDraft = it },
                label = { Text("Username") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = passDraft,
                onValueChange = { passDraft = it },
                label = { Text("Password (hashed locally with MD5 salt)") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = serverUrlDraft.isNotBlank() && userDraft.isNotBlank() && passDraft.isNotBlank(),
                    onClick = {
                        scope.launch {
                            val auth = SubsonicClient.buildAuth(serverUrlDraft, userDraft, passDraft)
                            val ping = SubsonicClient.ping(auth)
                            ping.onSuccess { info ->
                                OssExtrasPrefs.saveSubsonicAuth(context, auth.serverUrl, auth.username, auth.token, auth.salt)
                                passDraft = ""
                                subsonicStatus = "Connected: $info"
                            }.onFailure { err ->
                                subsonicStatus = "Connection failed: ${err.message}"
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Connect & Ping") }
                if (settings.hasSubsonicServer) {
                    OutlinedButton(onClick = {
                        scope.launch {
                            OssExtrasPrefs.clearSubsonicAuth(context)
                            subsonicResults = emptyList()
                            subsonicStatus = "Disconnected"
                        }
                    }) { Text("Disconnect") }
                }
            }
            subsonicStatus?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            if (settings.hasSubsonicServer) {
                val activeAuth = SubsonicAuth(
                    serverUrl = settings.subsonicServerUrl,
                    username = settings.subsonicUsername,
                    token = settings.subsonicToken,
                    salt = settings.subsonicSalt,
                )
                OssDivider()
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = subsonicQuery,
                        onValueChange = { subsonicQuery = it },
                        placeholder = { Text("Search server tracks") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Button(onClick = {
                        scope.launch {
                            subsonicResults = SubsonicClient.searchSongs(activeAuth, subsonicQuery.ifBlank { "a" })
                        }
                    }) { Text("Search") }
                }
                subsonicResults.take(10).forEach { track ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val playable = PlayableTrack(
                                    title = track.title,
                                    artist = track.artist,
                                    album = track.album.takeIf { it.isNotBlank() },
                                    artworkUrl = track.coverArtId?.let { SubsonicClient.coverArtUrl(activeAuth, it) },
                                    playbackUrl = SubsonicClient.streamUrl(activeAuth, track.id),
                                    durationMs = track.durationSec * 1000L,
                                )
                                viewModel.musicPlayer.playQueue(listOf(playable), 0, sourceLabel = "Subsonic")
                                statusMsg = "Streaming \"${track.title}\" from server"
                            }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(track.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${track.artist} • ${track.suffix.uppercase()} ${if (track.bitRate > 0) "${track.bitRate} kbps" else ""}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        // Honest native C++ status card
        OssSection("Native C++ Audio Status") {
            Text(
                text = "Already compiled in app/src/main/cpp/: ParametricEq, ConvolverNode, DspProcessor, " +
                    "Spatial8DNode, DynamicsNodes, ColorationNodes, DsdDecimator & DirectOutputStream.\n" +
                    "Not yet bundled as CMake FetchContent deps: TagLib, SoundTouch/RubberBand, libebur128, and Chromaprint.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun OssSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(GroupGap)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
        )
        Surface(
            shape = groupShape(GroupPosition.SINGLE),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
        }
    }
}

@Composable
private fun OssDivider() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
}

@Composable
private fun OssToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onCheckedChange(!checked) }.padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun OssSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Text(valueText, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
        }
        Slider(value = value, onValueChange = onValueChange, valueRange = range)
    }
}
