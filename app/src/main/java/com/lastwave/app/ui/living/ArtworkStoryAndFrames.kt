package com.lastwave.app.ui.living

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.ViewCarousel
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.data.living.CoverFrameStyle
import com.lastwave.app.data.living.CoverPalette
import com.lastwave.app.data.living.CoverPaletteMath
import com.lastwave.app.data.living.PlayerHardwareSkin
import com.lastwave.app.data.living.VinylRitualEngine
import com.lastwave.app.data.playlist.SavedPlaylist
import com.lastwave.app.playback.MusicPlayerState
import com.lastwave.app.playback.PlayableTrack
import com.lastwave.app.ui.common.ArtworkImage
import com.lastwave.app.ui.common.ExpressiveModalSheet

internal fun parseColorSafe(hex: String, fallback: Color = Color(0xFF7C4DFF)): Color {
    val clean = hex.trim().removePrefix("#")
    val parsed = clean.toLongOrNull(16) ?: return fallback
    val argb = if (clean.length <= 6) (0xFF000000L or parsed) else parsed
    return Color(argb.toInt())
}

// ─────────────────────────────────────────────────────────────────────────────
// Unified Sleeve Showcase — 8 Gallery-Grade Artwork Presentation Frames
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun ArtworkSleeveShowcase(
    track: PlayableTrack,
    frameStyle: CoverFrameStyle,
    cornerDp: Dp,
    ambientColor: Color,
    isPlaying: Boolean,
    progressFraction: Float,
    specLabel: String,
    bassEnergy: Float,
    vocalEnergy: Float,
    highEnergy: Float,
    bleedStrength: Float,
    onTogglePlay: () -> Unit,
    modifier: Modifier = Modifier,
    artworkContent: @Composable () -> Unit,
) {
    val pulseScale by animateFloatAsState(
        targetValue = if (isPlaying) 1f + bassEnergy * 0.045f * bleedStrength else 1f,
        animationSpec = tween(180),
        label = "sleeveRimPulse",
    )

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        when (frameStyle) {
            CoverFrameStyle.CLEAN_GLASS -> {
                Surface(
                    shape = RoundedCornerShape(cornerDp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.88f),
                    shadowElevation = if (isPlaying) 24.dp else 10.dp,
                    modifier = Modifier
                        .fillMaxSize()
                        .border(
                            width = 1.dp,
                            brush = Brush.linearGradient(
                                listOf(
                                    Color.White.copy(alpha = 0.30f + bassEnergy * 0.16f),
                                    ambientColor.copy(alpha = 0.55f),
                                    Color.White.copy(alpha = 0.12f),
                                ),
                            ),
                            shape = RoundedCornerShape(cornerDp),
                        ),
                ) {
                    artworkContent()
                }
            }

            CoverFrameStyle.VINYL_PEEK -> {
                VinylRitualArtwork(
                    track = track,
                    isPlaying = isPlaying,
                    progressFraction = progressFraction,
                    specLabel = specLabel,
                    bassEnergy = bassEnergy,
                    onTogglePlay = onTogglePlay,
                    cornerDp = cornerDp,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            CoverFrameStyle.JEWEL_CASE -> {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFF141820),
                    shadowElevation = 22.dp,
                    modifier = Modifier
                        .fillMaxSize()
                        .border(1.2.dp, Color.White.copy(alpha = 0.34f), RoundedCornerShape(10.dp)),
                ) {
                    Box(Modifier.fillMaxSize()) {
                        Row(Modifier.fillMaxSize()) {
                            // Clear ribbed acrylic left spine
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .width(18.dp)
                                    .background(
                                        Brush.horizontalGradient(
                                            listOf(
                                                Color.White.copy(alpha = 0.24f),
                                                Color.White.copy(alpha = 0.08f),
                                                Color.Black.copy(alpha = 0.45f),
                                            ),
                                        ),
                                    ),
                            ) {
                                Canvas(Modifier.fillMaxSize()) {
                                    var y = 6f
                                    while (y < size.height - 6f) {
                                        drawLine(
                                            Color.White.copy(alpha = 0.22f),
                                            Offset(3f, y),
                                            Offset(size.width - 3f, y),
                                            strokeWidth = 1.2f,
                                        )
                                        y += 7f
                                    }
                                }
                            }
                            Box(Modifier.weight(1f).fillMaxHeight()) {
                                artworkContent()
                            }
                        }
                        // Diagonal specular acrylic highlight
                        Canvas(Modifier.fillMaxSize()) {
                            drawRect(
                                brush = Brush.linearGradient(
                                    0.0f to Color.White.copy(alpha = 0.20f),
                                    0.28f to Color.White.copy(alpha = 0.04f),
                                    0.55f to Color.Transparent,
                                    1.0f to Color.White.copy(alpha = 0.06f),
                                    start = Offset.Zero,
                                    end = Offset(size.width, size.height),
                                ),
                            )
                        }
                    }
                }
            }

            CoverFrameStyle.POLAROID_GALLERY -> {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFFF6F2EA),
                    shadowElevation = 22.dp,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .clip(RoundedCornerShape(6.dp)),
                        ) {
                            artworkContent()
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = track.title,
                                    color = Color(0xFF1A1917),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = track.artist,
                                    color = Color(0xFF5A5650),
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = specLabel.substringBefore(" ·"),
                                color = ambientColor,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                        }
                    }
                }
            }

            CoverFrameStyle.AMBIENT_RIM -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { scaleX = pulseScale; scaleY = pulseScale },
                    ) {
                        val r = minOf(size.width, size.height) * 0.52f
                        drawCircle(
                            brush = Brush.radialGradient(
                                listOf(ambientColor.copy(alpha = 0.48f * bleedStrength), Color.Transparent),
                                center = center,
                                radius = r * 1.15f,
                            ),
                            radius = r * 1.15f,
                        )
                        drawCircle(
                            color = ambientColor.copy(alpha = 0.65f),
                            radius = r * 0.99f,
                            style = Stroke(width = 2.5f + bassEnergy * 3f),
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(cornerDp),
                        shadowElevation = 24.dp,
                        modifier = Modifier
                            .fillMaxSize(0.93f)
                            .border(1.5.dp, ambientColor.copy(alpha = 0.72f), RoundedCornerShape(cornerDp)),
                    ) {
                        artworkContent()
                    }
                }
            }

            CoverFrameStyle.SEVENTIES_RECEIVER,
            CoverFrameStyle.NINETIES_BOOMBOX,
            CoverFrameStyle.BRUSHED_WALKMAN -> {
                val skin = when (frameStyle) {
                    CoverFrameStyle.SEVENTIES_RECEIVER -> PlayerHardwareSkin.SEVENTIES_RECEIVER
                    CoverFrameStyle.NINETIES_BOOMBOX -> PlayerHardwareSkin.NINETIES_BOOMBOX
                    else -> PlayerHardwareSkin.BRUSHED_WALKMAN
                }
                PlayerHardwareChassis(
                    skin = skin,
                    track = track,
                    isPlaying = isPlaying,
                    bassEnergy = bassEnergy,
                    vocalEnergy = vocalEnergy,
                    highEnergy = highEnergy,
                    cornerDp = cornerDp,
                    modifier = Modifier.fillMaxSize(),
                    content = artworkContent,
                )
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 4-Tone Cover Swatch Strip — 1-Tap Live App Accent Extraction
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun CoverSwatchStrip(
    palette: CoverPalette,
    onApplySwatch: (String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val swatches = listOf(
        "Vibrant" to palette.vibrantHex,
        "Rim Glow" to palette.rimGlowHex,
        "Muted" to palette.mutedHex,
        "Deep Night" to palette.deepHex,
    )
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        swatches.forEach { (label, hex) ->
            val col by animateColorAsState(parseColorSafe(hex), tween(300), label = "swatch_$label")
            Surface(
                onClick = { onApplySwatch(label, hex) },
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.weight(1f),
            ) {
                Column(
                    modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(col)
                            .border(1.5.dp, Color.White.copy(alpha = 0.45f), CircleShape),
                    )
                    Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Artwork Story & Appearance Inspector Sheet (Player & Track Context Menu)
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtworkStorySheet(
    track: PlayableTrack,
    playerState: MusicPlayerState,
    ambientColor: Color,
    onDismiss: () -> Unit,
    onOpenAlchemyLab: (String, String, String) -> Unit = { _, _, _ -> },
    onOpenArtist: (String) -> Unit = {},
    viewModel: LivingStudioViewModel = hiltViewModel(),
) {
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val taste by viewModel.taste.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val ambientHex = remember(ambientColor) { String.format("#%06X", 0xFFFFFF and ambientColor.toArgb()) }
    var palette by remember(track.title, track.artist, ambientHex) {
        mutableStateOf(CoverPaletteMath.buildFromSeed(ambientHex))
    }
    LaunchedEffect(track.artworkUrl, track.title, track.artist) {
        palette = viewModel.resolveCoverPalette(track.artworkUrl, track.title, track.artist)
    }

    val trackStat = remember(taste, track.title, track.artist) {
        taste?.stats?.firstOrNull {
            it.title.equals(track.title, ignoreCase = true) && it.artist.equals(track.artist, ignoreCase = true)
        }
    }
    val specLabel = remember(playerState.audioCodec, playerState.bitDepth, playerState.samplingRateKHz, playerState.bitrateKbps) {
        VinylRitualEngine.formatSpecLabel(
            codec = playerState.audioCodec,
            bitDepth = playerState.bitDepth,
            sampleRateKHz = playerState.samplingRateKHz,
            bitrateKbps = playerState.bitrateKbps,
        )
    }

    ExpressiveModalSheet(
        title = "Artwork & Sleeve Studio",
        subtitle = "${track.artist} · $specLabel",
        icon = Icons.Rounded.Palette,
        onDismiss = onDismiss,
        scrollable = true,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (status.isNotBlank()) {
                Text(status, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            }

            // Cover hero with extracted radial glow
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                parseColorSafe(palette.vibrantHex).copy(alpha = 0.28f),
                                parseColorSafe(palette.deepHex).copy(alpha = 0.85f),
                            ),
                        ),
                    )
                    .padding(16.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(prefs.coverCornerDp.dp),
                        shadowElevation = 16.dp,
                        modifier = Modifier.size(104.dp),
                    ) {
                        ArtworkImage(
                            name = track.title,
                            artist = track.artist,
                            embeddedUrl = track.artworkUrl,
                            fallbackIcon = Icons.Rounded.MusicNote,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(track.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(track.artist, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.82f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (!track.album.isNullOrBlank()) {
                            Text(track.album.orEmpty(), style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.65f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Surface(shape = CircleShape, color = Color.White.copy(alpha = 0.16f)) {
                                Text(specLabel, fontSize = 10.sp, color = Color.White, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                            }
                            if (trackStat != null) {
                                Surface(shape = CircleShape, color = Color.White.copy(alpha = 0.16f)) {
                                    Text("${trackStat.playCount} plays", fontSize = 10.sp, color = Color.White, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                                }
                            }
                        }
                    }
                }
            }

            Text("Tap a cover swatch to theme the whole app", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            CoverSwatchStrip(
                palette = palette,
                onApplySwatch = { swatchLabel, hex ->
                    viewModel.saveAndApplyAlchemy("${track.title.take(14)} · $swatchLabel", hex)
                },
            )

            Text("Sleeve Frame Style", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(CoverFrameStyle.entries, key = { it.id }) { style ->
                    FilterChip(
                        selected = CoverFrameStyle.fromId(prefs.coverFrameStyle) == style,
                        onClick = { viewModel.setCoverFrameStyle(style) },
                        label = { Text(style.label) },
                    )
                }
            }

            Text("Sleeve Corner Style", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(8 to "Sharp", 16 to "Classic", 22 to "Squircle", 32 to "Soft").forEach { (dp, name) ->
                    FilterChip(
                        selected = prefs.coverCornerDp == dp,
                        onClick = { viewModel.setCoverCornerDp(dp) },
                        label = { Text(name) },
                    )
                }
            }

            Column {
                Text("Ambient Cover Bleed (${(prefs.coverBleedStrength * 100).toInt()}%)", style = MaterialTheme.typography.labelMedium)
                Slider(
                    value = prefs.coverBleedStrength,
                    onValueChange = { viewModel.setCoverBleedStrength(it) },
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        onDismiss()
                        onOpenAlchemyLab(track.title, track.artist, track.artworkUrl.orEmpty())
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.Palette, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Alchemy Lab")
                }
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onOpenArtist(track.artist)
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.Person, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Artist")
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 2x2 Cover Mosaic — For Playlists & Smart Collections
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun DynamicCoverMosaic(
    playlist: SavedPlaylist,
    cornerRadius: Dp = 14.dp,
    modifier: Modifier = Modifier,
) {
    val distinctTracks = remember(playlist.tracks) {
        playlist.tracks.distinctBy { "${it.name.lowercase()}|${it.artist.lowercase()}" }.take(4)
    }
    Surface(
        shape = RoundedCornerShape(cornerRadius),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier,
    ) {
        if (distinctTracks.size < 4) {
            val first = distinctTracks.firstOrNull()
            ArtworkImage(
                name = first?.name ?: playlist.title,
                artist = first?.artist ?: playlist.subtitle,
                embeddedUrl = playlist.customCoverUri ?: playlist.remoteArtworkUrl ?: first?.artworkUrl,
                fallbackIcon = Icons.Rounded.MusicNote,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    distinctTracks.subList(0, 2).forEach { t ->
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            ArtworkImage(t.name, t.artist, t.artworkUrl, Icons.Rounded.MusicNote, Modifier.fillMaxSize())
                        }
                    }
                }
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    distinctTracks.subList(2, 4).forEach { t ->
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            ArtworkImage(t.name, t.artist, t.artworkUrl, Icons.Rounded.MusicNote, Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
    }
}
