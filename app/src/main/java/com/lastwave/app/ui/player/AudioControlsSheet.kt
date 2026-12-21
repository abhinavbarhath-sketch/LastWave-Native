@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.lastwave.app.ui.player

import com.lastwave.app.R
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import com.lastwave.app.ui.theme.M3ExpressiveShape

import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.CheckCircle
import com.lastwave.app.data.playlist.isLikedIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.combinedClickable
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.lastwave.app.ui.common.PredictiveBackScreen
import com.lastwave.app.playback.haptics.MusicHapticsEngineMode
import com.lastwave.app.playback.haptics.MusicHapticsIntensity
import com.lastwave.app.playback.haptics.MusicHapticsMode
import androidx.compose.material.icons.rounded.Info
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.graphics.lerp
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import kotlin.math.roundToInt
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import com.lastwave.app.ui.common.adaptiveContentWidth
import com.lastwave.app.ui.common.ExpressiveSegmentedGroup
import com.lastwave.app.ui.common.ExpressiveSegmentedOptionRow
import com.lastwave.app.ui.common.isTabletOrWideScreen
import com.lastwave.app.ui.theme.LocalMd3NavBar
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.VolumeMute
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.automirrored.rounded.ArrowForwardIos
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.zIndex
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import androidx.media3.common.Player
import com.lastwave.app.data.generate.GeneratedTrack
import com.lastwave.app.data.lyrics.LyricsRepository
import com.lastwave.app.data.lyrics.LyricsResult
import com.lastwave.app.data.lyrics.LyricsSyncType
import kotlinx.coroutines.flow.update
import com.lastwave.app.data.playlist.PlaylistRepository
import com.lastwave.app.data.playlist.SavedPlaylist
import com.lastwave.app.data.playlist.LIKED_SONGS_MODE
import com.lastwave.app.playback.MusicPlayer
import com.lastwave.app.playback.MusicPlayerState
import com.lastwave.app.playback.PlaybackChromeState
import com.lastwave.app.playback.formatSampleRateKHz
import com.lastwave.app.playback.withoutProgress
import com.lastwave.app.playback.isSpatialAudioCodec
import com.lastwave.app.playback.qualityBadgeLabel
import com.lastwave.app.playback.SignalPathReport
import com.lastwave.app.playback.PlaybackProgressState
import androidx.hilt.navigation.compose.hiltViewModel
import com.lastwave.app.data.artwork.ArtworkNormalizer
import com.lastwave.app.playback.PlayableTrack
import com.lastwave.app.playback.toGeneratedTrack
import com.lastwave.app.playback.resolve.MetadataLog
import com.lastwave.app.ui.common.ArtworkImage
import com.lastwave.app.ui.common.ArtworkViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import com.lastwave.app.ui.common.ExpressiveInlineLoadingIndicator
import com.lastwave.app.ui.common.ExpressiveMotion
import com.lastwave.app.ui.common.PlaylistCover
import com.lastwave.app.ui.common.TrackContextMenuSheet
import com.lastwave.app.ui.common.TrackMenuCapabilities
import com.lastwave.app.ui.common.TrackMenuTarget
import com.lastwave.app.ui.common.GroupGap
import com.lastwave.app.ui.common.groupPositionFor
import com.lastwave.app.ui.common.groupShape
import com.lastwave.app.ui.theme.LocalLiquidGlass
import com.lastwave.app.ui.theme.LocalIsDarkTheme
import com.lastwave.app.ui.theme.LiquidGlassSurface
import com.lastwave.app.ui.theme.liquidGlass
import com.lastwave.app.ui.theme.liquidGlassChrome
import com.lastwave.app.ui.theme.liquidGlassContainerColor
import com.lastwave.app.ui.theme.liquidGlassSource
import com.lastwave.app.ui.theme.isLiquidGlassBackdropSupported
import com.lastwave.app.ui.theme.LocalLiquidGlassBackdrop
import com.lastwave.app.ui.theme.LocalLiquidGlassOverlayBackdrop
import com.lastwave.app.ui.theme.LiquidGlassPreset
import com.lastwave.app.ui.theme.Backdrop
import com.lastwave.app.ui.theme.rememberLayerBackdrop
import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.scale
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.nio.IntBuffer
import kotlin.time.Duration.Companion.seconds
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.roundToInt


@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AudioControlsSheet(
    player: MusicPlayer,
    state: MusicPlayerState,
    onDismiss: () -> Unit,
    onOpenEqualizer: () -> Unit = {},
    onOpenAutoEq: () -> Unit = {},
    onOpenBlindTest: () -> Unit = {},
    onOpenVibeRadio: () -> Unit = {},
    onOpenCredits: () -> Unit = {},
    onOpenHearingCheck: () -> Unit = {},
    onOpenLocalWifiSync: () -> Unit = {},
) {
    val textContext = LocalContext.current

    val autoEqViewModel: com.lastwave.app.ui.settings.autoeq.AutoEqViewModel = hiltViewModel()
    val autoEqEnabled by autoEqViewModel.enabled.collectAsStateWithLifecycle()
    val equalizerEnabled by remember(player) { player.isEqualizerEnabled }
        .collectAsStateWithLifecycle(initialValue = false)
    val misc by remember(player) { player.settingsPreferences.settings }
        .collectAsStateWithLifecycle(initialValue = com.lastwave.app.data.local.MiscSettings())
    val eqSettings by remember(player) { player.equalizerPreferences.settings }
        .collectAsStateWithLifecycle(initialValue = com.lastwave.app.data.local.EqualizerSettings())
    val currentDevice by remember(player) { player.audioDeviceProfileManager.get().currentDevice }
        .collectAsStateWithLifecycle()
    val savedProfiles by remember(player) { player.audioDeviceProfileManager.get().savedProfiles }
        .collectAsStateWithLifecycle()
    val sheetScope = rememberCoroutineScope()
    var abBypass by remember { mutableStateOf(false) }
    var showAbxDialog by remember { mutableStateOf(false) }
    var auditionPlan by remember { mutableStateOf<com.lastwave.app.data.quality.AuditionPlan?>(null) }
    var auditionUp by remember { mutableStateOf(false) }
    var auditionVerdict by remember { mutableStateOf("") }
    var showProfilesDialog by remember { mutableStateOf(false) }
    var showSmartTunerDialog by remember { mutableStateOf(false) }
    var testToneMode by remember { mutableIntStateOf(0) }
    var dspPanelTab by remember { mutableStateOf(0) }
    var spectrumBands by remember { mutableStateOf(FloatArray(com.lastwave.app.playback.NativeAudioEngine.SPECTRUM_BAND_COUNT)) }
    var vuLeft by remember { mutableFloatStateOf(0f) }
    var vuRight by remember { mutableFloatStateOf(0f) }
    var peakHold by remember { mutableFloatStateOf(0f) }
    var limiterReductionDb by remember { mutableFloatStateOf(0f) }
    var crestFactorDb by remember { mutableFloatStateOf(0f) }

    DisposableEffect(player) {
        onDispose {
            runCatching { player.nativeAudioEngine.get().setAbCompareBypass(false, 0f) }
            runCatching { player.nativeAudioEngine.get().setTestToneMode(0) }
            runCatching { if (auditionUp) player.stopQualityAudition() }
        }
    }
    LaunchedEffect(player) {
        val buf = FloatArray(com.lastwave.app.playback.NativeAudioEngine.TELEMETRY_FLOAT_COUNT)
        while (isActive) {
            if (runCatching { player.nativeAudioEngine.get().getAudioTelemetry(buf) }.getOrDefault(false)) {
                vuLeft = buf[0].coerceIn(0f, 1.5f)
                vuRight = buf[1].coerceIn(0f, 1.5f)
                peakHold = maxOf(buf[2], buf[3]).coerceIn(0f, 1.5f)
                limiterReductionDb = buf[4].coerceIn(0f, 24f)
                crestFactorDb = buf[5].coerceIn(0f, 36f)
                spectrumBands = FloatArray(com.lastwave.app.playback.NativeAudioEngine.SPECTRUM_BAND_COUNT) { idx ->
                    buf[6 + idx].coerceIn(0f, 1.5f)
                }
            }
            delay(33L)
        }
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val haptics = LocalHapticFeedback.current
    var isLocked by remember { mutableStateOf(true) }
    var currentSpeed by remember(state.speed) { mutableFloatStateOf(state.speed) }
    var currentPitch by remember(state.pitch) { mutableFloatStateOf(state.pitch) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        dragHandle = {
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                modifier = Modifier
                    .padding(top = 12.dp, bottom = 8.dp)
                    .size(width = 36.dp, height = 4.dp),
            ) {}
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 1. Header Row: Clean, premium title without fake jargon or green dots
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column {
                        Text(
                            text = textContext.getString(R.string.set_cat_audio),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = textContext.getString(R.string.player_audio_sub),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = textContext.getString(R.string.common_close),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            // 2. In-App Volume Card: Independent playback volume
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = if (state.appVolume <= 0.001f) Icons.Rounded.VolumeMute else Icons.Rounded.VolumeUp,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = textContext.getString(R.string.player_in_app_volume),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        ) {
                            Text(
                                text = if (state.appVolume <= 0.001f) textContext.getString(R.string.lyshare_color_muted) else "${(state.appVolume * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                    VolumeSlider(
                        volume = state.appVolume,
                        onVolumeChange = player::setAppVolume,
                        isTranslucent = false,
                        primaryColor = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            // 3. Slowed & Pitch Section Card
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = textContext.getString(R.string.player_speed_and_pitch),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = if (isLocked) textContext.getString(R.string.player_tempo_and_pitch_linked) else textContext.getString(R.string.player_pitch_sub),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FilterChip(
                                selected = isLocked,
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    isLocked = !isLocked
                                    if (isLocked) {
                                        currentPitch = currentSpeed
                                        player.setPlaybackParameters(currentSpeed, currentSpeed)
                                    }
                                },
                                label = {
                                    Text(
                                        if (isLocked) textContext.getString(R.string.player_linked) else textContext.getString(R.string.player_free),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (isLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp),
                                    )
                                },
                                border = null,
                                shape = RoundedCornerShape(16.dp),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                            )
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                    .clickable {
                                        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                                        currentSpeed = 1.0f
                                        currentPitch = 1.0f
                                        player.setPlaybackParameters(1.0f, 1.0f)
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.RestartAlt,
                                    contentDescription = textContext.getString(R.string.player_reset_speed_and_pitch),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }

                    // Speed Slider
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = textContext.getString(R.string.player_playback_speed),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                            ) {
                                Text(
                                    text = "${String.format(java.util.Locale.US, "%.2f", currentSpeed)}x",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                        Slider(
                            value = currentSpeed,
                            onValueChange = { value ->
                                val rounded = ((value * 100).roundToInt() / 100f).coerceIn(0.50f, 1.50f)
                                currentSpeed = rounded
                                if (isLocked) {
                                    currentPitch = rounded
                                    player.setPlaybackParameters(rounded, rounded)
                                } else {
                                    player.setPlaybackParameters(rounded, currentPitch)
                                }
                            },
                            valueRange = 0.50f..1.50f,
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    // Pitch Slider
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = textContext.getString(R.string.player_pitch),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                            ) {
                                Text(
                                    text = "${String.format(java.util.Locale.US, "%.2f", currentPitch)}x",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                        Slider(
                            value = currentPitch,
                            onValueChange = { value ->
                                val rounded = ((value * 100).roundToInt() / 100f).coerceIn(0.50f, 1.50f)
                                currentPitch = rounded
                                if (isLocked) {
                                    currentSpeed = rounded
                                    player.setPlaybackParameters(rounded, rounded)
                                } else {
                                    player.setPlaybackParameters(currentSpeed, rounded)
                                }
                            },
                            valueRange = 0.50f..1.50f,
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.secondary,
                                activeTrackColor = MaterialTheme.colorScheme.secondary,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            com.lastwave.app.ui.common.ConnectedButtonGroup(
                items = listOf(
                    com.lastwave.app.ui.common.ConnectedButtonItem(textContext.getString(R.string.settings_equalizer), Icons.Rounded.GraphicEq),
                    com.lastwave.app.ui.common.ConnectedButtonItem("Auto EQ", Icons.Rounded.Headphones),
                ),
                selectedIndices = buildSet {
                    if (equalizerEnabled) add(0)
                    if (autoEqEnabled) add(1)
                },
                onSelect = { selected ->
                    onDismiss()
                    if (selected == 0) onOpenEqualizer() else onOpenAutoEq()
                },
                modifier = Modifier.heightIn(min = 48.dp),
            )

            var showSpatialStudio by remember { mutableStateOf(false) }
            val spatialStore = remember(textContext) {
                com.lastwave.app.playback.spatial.SpatialStudioStore(textContext.applicationContext)
            }
            val spatialBundle by spatialStore.bundle.collectAsStateWithLifecycle(
                initialValue = com.lastwave.app.playback.spatial.SpatialStudioBundle(),
            )
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                onClick = { showSpatialStudio = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "Spatial Studio (9D / 12D Dome)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = if (spatialBundle.config.enabled) {
                                "${spatialBundle.config.presetId.label} • ${spatialBundle.config.busMode.label}"
                            } else {
                                "Tap to open 3D Polar Dome, Room & Head-Tracking"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = if (spatialBundle.config.enabled) "Active" else "Off",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (spatialBundle.config.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            if (showSpatialStudio) {
                androidx.compose.ui.window.Dialog(
                    onDismissRequest = { showSpatialStudio = false },
                    properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
                ) {
                    com.lastwave.app.ui.spatial.SpatialStudioScreen(
                        player = player,
                        currentTrackKey = state.current?.videoId ?: state.current?.internalTrackId ?: state.current?.title,
                        currentTrackTitle = state.current?.title,
                        onBack = { showSpatialStudio = false },
                    )
                }
            }

            var showMasteringSheet by remember { mutableStateOf(false) }
            var masteringConfig by remember { mutableStateOf(com.lastwave.app.playback.MasteringChainConfig()) }
            val bitPerfectActive = player.bitPerfectEnabled || player.isUsbExclusiveActive
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                onClick = { showMasteringSheet = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "18-Stage Mastering DSP",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = when {
                                bitPerfectActive -> "Bypassed for Bit-Perfect output"
                                masteringConfig.enabled -> "32-bit float chain active (-1.0 dBTP)"
                                else -> "Tap to configure Dynamics, Tube & True-Peak"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = when {
                            bitPerfectActive -> "Bit-Perfect"
                            masteringConfig.enabled -> "Active"
                            else -> "Off"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = if (masteringConfig.enabled && !bitPerfectActive) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            if (showMasteringSheet) {
                MasteringDspSheet(
                    config = masteringConfig,
                    bitPerfectActive = bitPerfectActive,
                    onConfigChange = { next ->
                        masteringConfig = next
                        player.setMasteringConfig(next)
                    },
                    onDismiss = { showMasteringSheet = false },
                )
            }

            // Quick Smart Audio & Quality Tuner card
            val tunerStore = remember(textContext) { com.lastwave.app.data.quality.SmartTunerStore(textContext.applicationContext) }
            val qualityStore = remember(textContext) { com.lastwave.app.data.quality.QualityStore(textContext.applicationContext) }
            val tunerPrefs by tunerStore.prefs.collectAsStateWithLifecycle(initialValue = com.lastwave.app.data.quality.SmartTunerPrefs())
            val qualityPrefs by qualityStore.prefs.collectAsStateWithLifecycle(initialValue = com.lastwave.app.data.quality.QualityPrefs())
            val detectedDevice = remember(currentDevice) {
                com.lastwave.app.data.quality.SmartAudioTunerEngine.inspectActiveDevice(textContext, currentDevice)
            }
            val quickPlan = remember(detectedDevice, tunerPrefs, misc, eqSettings, qualityPrefs) {
                com.lastwave.app.data.quality.SmartAudioTunerEngine.buildPlan(
                    detectedDevice, tunerPrefs, misc, eqSettings, qualityPrefs,
                )
            }
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showSmartTunerDialog = true },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "Smart Audio & Quality Tuner",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = if (quickPlan.pendingCount > 0)
                                "${detectedDevice.deviceLabel} • ${quickPlan.pendingCount} suggestions ready"
                            else
                                "${detectedDevice.deviceLabel} • Tuned for ${tunerPrefs.goal.label}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (quickPlan.pendingCount > 0) {
                        androidx.compose.material3.FilledTonalButton(
                            onClick = {
                                sheetScope.launch {
                                    val ids = quickPlan.recommendations.filter { !it.isAlreadyOptimal }.map { it.id }.toSet()
                                    com.lastwave.app.data.quality.SmartAudioTunerEngine.applyPlan(
                                        selectedIds = ids,
                                        plan = quickPlan,
                                        settingsPreferences = player.settingsPreferences,
                                        equalizerPreferences = player.equalizerPreferences,
                                        qualityStore = qualityStore,
                                        musicPlayer = player,
                                    )
                                }
                            },
                        ) {
                            Text("Tune All")
                        }
                    } else {
                        Text(
                            text = "Open",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
            if (showSmartTunerDialog) {
                androidx.compose.ui.window.Dialog(
                    onDismissRequest = { showSmartTunerDialog = false },
                    properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
                ) {
                    com.lastwave.app.ui.quality.SmartTunerScreen(
                        onBack = { showSmartTunerDialog = false },
                    )
                }
            }

            // Peak Audio Experience: Live Spectrum / True-Peak Limiter Telemetry, Spatial & Mastering DSP
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp)
                        .animateContentSize(),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "Spatial, Balance & Mastering",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (state.isPlayingLocalCopy) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = Color(0xFF4CAF50).copy(alpha = 0.16f),
                                    modifier = Modifier.padding(top = 2.dp),
                                ) {
                                    Text(
                                        text = "Saved Copy Playing",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFF4CAF50),
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                            }
                            val devText = currentDevice?.label?.takeIf { it.isNotBlank() }
                            if (devText != null) {
                                Text(
                                    text = if (misc.autoPerDeviceAudioProfiles) "$devText • Auto Profile (${savedProfiles.size})" else devText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.clickable { showProfilesDialog = true },
                                )
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            FilterChip(
                                selected = abBypass,
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                                    val next = !abBypass
                                    abBypass = next
                                    val comp = if (next) {
                                        com.lastwave.app.playback.DspAbCompare.estimateProcessedGainDb(eqSettings, misc)
                                    } else {
                                        0f
                                    }
                                    runCatching { player.nativeAudioEngine.get().setAbCompareBypass(next, comp) }
                                },
                                label = {
                                    Text(
                                        text = if (abBypass) "A: Dry" else "A/B",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                ),
                            )
                            TextButton(
                                onClick = { showAbxDialog = true },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text("ABX", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                            }
                            TextButton(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                                    val plan = runCatching { player.auditionPlan() }.getOrNull()
                                    if (plan != null) {
                                        auditionPlan = plan
                                        auditionVerdict = ""
                                    } else {
                                        auditionPlan = null
                                        auditionVerdict = "Already at the highest quality tier — nothing to compare."
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text("Quality A/B", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                            }
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                    .clickable {
                                        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                                        sheetScope.launch {
                                            player.nativeAudioEngine.get().apply {
                                                setCrossfeed(false, 0.5f)
                                                setCrossfeedTopology(0)
                                                setStereoWidth(1.0f)
                                                setChannelBalance(0f)
                                                setNightMode(false)
                                                setPreampTrimDb(0f)
                                                setToneControls(0f, 0f)
                                                setEqualLoudness(false, 0.5f)
                                                setTubeWarmth(0f)
                                                setChannelMode(0)
                                                setPolarityInvert(false)
                                            }
                                            player.settingsPreferences.apply {
                                                setCrossfeed(false, 0.5f)
                                                setCrossfeedTopology(0)
                                                setStereoWidth(1.0f)
                                                setChannelBalanceDb(0f)
                                                setNightModeEnabled(false)
                                                setPreampTrimDb(0f)
                                                setToneControls(0f, 0f)
                                                setEqualLoudness(false, 0.5f)
                                                setTubeWarmth(0f)
                                                setChannelMode(0)
                                                setPolarityInvert(false)
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.RestartAlt,
                                    contentDescription = "Reset Spatial DSP",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }

                    // Quality audition (feature 17): hear the same passage at
                    // the current tier vs one tier up, then decide with data.
                    auditionPlan?.let { plan ->
                        Column(
                            Modifier.padding(top = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                plan.suggestion,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                                        if (auditionUp) {
                                            runCatching { player.stopQualityAudition() }
                                            auditionUp = false
                                        } else if (runCatching { player.startQualityAudition() }.getOrDefault(false)) {
                                            auditionUp = true
                                        } else {
                                            auditionVerdict = "The quality switch didn't start — try Fast start in Settings, then audition again."
                                        }
                                    },
                                ) {
                                    Text(if (auditionUp) "Back to my quality" else "Hear one tier up")
                                }
                                if (auditionUp) {
                                    TextButton(onClick = {
                                        auditionVerdict = com.lastwave.app.data.quality.Audition.verdict(true, plan)
                                    }) { Text("I heard it") }
                                    TextButton(onClick = {
                                        auditionVerdict = com.lastwave.app.data.quality.Audition.verdict(false, plan)
                                    }) { Text("No difference") }
                                }
                            }
                            if (auditionVerdict.isNotBlank()) {
                                Text(auditionVerdict, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    if (auditionPlan == null && auditionVerdict.isNotBlank()) {
                        Text(
                            auditionVerdict,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }

                    // Live 16-Band Spectrum & True-Peak Limiter Telemetry
                    val barPrimary = MaterialTheme.colorScheme.primary
                    val barTrack = MaterialTheme.colorScheme.surfaceContainerHighest
                    val limitWarn = MaterialTheme.colorScheme.error
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                        ) {
                            val count = spectrumBands.size.coerceAtLeast(1)
                            val gap = 3.dp.toPx()
                            val barW = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2f)
                            for (idx in 0 until count) {
                                val x = idx * (barW + gap)
                                drawRoundRect(
                                    color = barTrack,
                                    topLeft = Offset(x, 0f),
                                    size = Size(barW, size.height),
                                    cornerRadius = CornerRadius(4f, 4f),
                                )
                                val mag = spectrumBands[idx].coerceIn(0f, 1f)
                                val h = (size.height * mag).coerceAtLeast(3f)
                                drawRoundRect(
                                    color = barPrimary.copy(alpha = 0.55f + 0.45f * mag),
                                    topLeft = Offset(x, size.height - h),
                                    size = Size(barW, h),
                                    cornerRadius = CornerRadius(4f, 4f),
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = String.format(
                                    java.util.Locale.US,
                                    "L %.0f%% R %.0f%% • DR %.1fdB",
                                    (vuLeft * 100f).coerceIn(0f, 100f),
                                    (vuRight * 100f).coerceIn(0f, 100f),
                                    crestFactorDb,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = if (limiterReductionDb > 0.1f) {
                                    String.format(java.util.Locale.US, "Lim: -%.1f dB", limiterReductionDb)
                                } else {
                                    String.format(java.util.Locale.US, "Pk %.0f%% • OK", (peakHold * 100f).coerceIn(0f, 100f))
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (limiterReductionDb > 0.25f) limitWarn else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    com.lastwave.app.ui.common.ConnectedButtonGroup(
                        items = listOf(
                            com.lastwave.app.ui.common.ConnectedButtonItem("Spatial & Routing"),
                            com.lastwave.app.ui.common.ConnectedButtonItem("Tone & Mastering"),
                        ),
                        selectedIndex = dspPanelTab,
                        onSelect = { dspPanelTab = it },
                    )

                    if (dspPanelTab == 0) {
                    // Binaural Crossfeed Toggle + Topology + Intensity
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Binaural Crossfeed", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                "Natural speaker-like headphone imaging",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = misc.crossfeedEnabled,
                            onCheckedChange = { enabled ->
                                sheetScope.launch {
                                    player.nativeAudioEngine.get().setCrossfeed(enabled, misc.crossfeedIntensity)
                                    player.settingsPreferences.setCrossfeed(enabled, misc.crossfeedIntensity)
                                }
                            },
                        )
                    }
                    AnimatedVisibility(visible = misc.crossfeedEnabled) {
                        var cfIntensity by remember(misc.crossfeedIntensity) { mutableFloatStateOf(misc.crossfeedIntensity) }
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                listOf(0 to "BS2B 700Hz", 1 to "Jan Meier", 2 to "Speaker ITD").forEach { (id, lbl) ->
                                    FilterChip(
                                        selected = misc.crossfeedTopology == id,
                                        onClick = {
                                            sheetScope.launch {
                                                player.nativeAudioEngine.get().setCrossfeedTopology(id)
                                                player.settingsPreferences.setCrossfeedTopology(id)
                                            }
                                        },
                                        label = { Text(lbl, style = MaterialTheme.typography.labelSmall) },
                                    )
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Crossfeed Feed", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("${(cfIntensity * 100f).roundToInt()}%", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            }
                            Slider(
                                value = cfIntensity,
                                onValueChange = { v ->
                                    cfIntensity = v
                                    player.nativeAudioEngine.get().setCrossfeed(true, v)
                                },
                                onValueChangeFinished = {
                                    sheetScope.launch { player.settingsPreferences.setCrossfeed(true, cfIntensity) }
                                },
                                valueRange = 0.15f..1.0f,
                            )
                        }
                    }

                    // 8D Sound Experience (real-time 360° head-orbiting audio)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("8D Sound Experience", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                if (misc.isBitPerfectEnabled) "Bypassed while Bit-Perfect is active" else "360° head-orbiting binaural audio",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = misc.spatial8dEnabled,
                            onCheckedChange = { enabled ->
                                player.updateSpatial8d(enabled = enabled)
                            },
                        )
                    }
                    AnimatedVisibility(visible = misc.spatial8dEnabled) {
                        var speedHz by remember(misc.spatial8dSpeedHz) { mutableFloatStateOf(misc.spatial8dSpeedHz) }
                        var intensity by remember(misc.spatial8dIntensity) { mutableFloatStateOf(misc.spatial8dIntensity) }
                        var roomMix by remember(misc.spatial8dRoomMix) { mutableFloatStateOf(misc.spatial8dRoomMix) }
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                listOf(
                                    Triple("Gentle", 0.08f, 0.55f to 0.20f),
                                    Triple("Classic 8D", 0.15f, 0.80f to 0.35f),
                                    Triple("Hypnotic", 0.30f, 0.95f to 0.50f),
                                ).forEach { (label, pSpeed, pDepth) ->
                                    val (pIntensity, pRoom) = pDepth
                                    val selected = abs(speedHz - pSpeed) < 0.015f &&
                                        abs(intensity - pIntensity) < 0.05f &&
                                        abs(roomMix - pRoom) < 0.05f
                                    FilterChip(
                                        selected = selected,
                                        onClick = {
                                            speedHz = pSpeed
                                            intensity = pIntensity
                                            roomMix = pRoom
                                            player.updateSpatial8d(
                                                enabled = true,
                                                speedHz = pSpeed,
                                                intensity = pIntensity,
                                                roomMix = pRoom,
                                            )
                                        },
                                        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                                    )
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Orbit Speed", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                val orbitSec = (1f / speedHz.coerceAtLeast(0.02f))
                                Text(
                                    String.format(java.util.Locale.US, "%.1fs / orbit", orbitSec),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            Slider(
                                value = speedHz,
                                onValueChange = { v ->
                                    speedHz = v
                                    player.spatial8dStage.update { it.copy(enabled = true, speedHz = v) }
                                },
                                onValueChangeFinished = {
                                    player.updateSpatial8d(enabled = true, speedHz = speedHz, intensity = intensity, roomMix = roomMix)
                                },
                                valueRange = 0.05f..0.50f,
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Spatial Depth", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("${(intensity * 100f).roundToInt()}%", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            }
                            Slider(
                                value = intensity,
                                onValueChange = { v ->
                                    intensity = v
                                    player.spatial8dStage.update { it.copy(enabled = true, intensity = v) }
                                },
                                onValueChangeFinished = {
                                    player.updateSpatial8d(enabled = true, speedHz = speedHz, intensity = intensity, roomMix = roomMix)
                                },
                                valueRange = 0.15f..1.0f,
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Hall Ambience", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("${(roomMix * 100f).roundToInt()}%", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            }
                            Slider(
                                value = roomMix,
                                onValueChange = { v ->
                                    roomMix = v
                                    player.spatial8dStage.update { it.copy(enabled = true, roomMix = v) }
                                },
                                onValueChangeFinished = {
                                    player.updateSpatial8d(enabled = true, speedHz = speedHz, intensity = intensity, roomMix = roomMix)
                                },
                                valueRange = 0.0f..1.0f,
                            )
                        }
                    }

                    // Soundstage Width (Mid/Side)
                    var localWidth by remember(misc.stereoWidth) { mutableFloatStateOf(misc.stereoWidth) }
                    Column {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Soundstage Width", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                String.format(java.util.Locale.US, "%.2fx", localWidth),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Slider(
                            value = localWidth,
                            onValueChange = { v ->
                                val snapped = if (abs(v - 1.0f) < 0.03f) 1.0f else ((v * 20).roundToInt() / 20f)
                                localWidth = snapped
                                player.nativeAudioEngine.get().setStereoWidth(snapped)
                            },
                            onValueChangeFinished = {
                                sheetScope.launch { player.settingsPreferences.setStereoWidth(localWidth) }
                            },
                            valueRange = 0.50f..1.50f,
                        )
                    }

                    // L/R Channel Balance
                    var localBalance by remember(misc.channelBalanceDb) { mutableFloatStateOf(misc.channelBalanceDb) }
                    Column {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Channel Balance (L/R)", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            val balLabel = when {
                                abs(localBalance) < 0.05f -> "Center"
                                localBalance < 0f -> String.format(java.util.Locale.US, "L %.1f dB", abs(localBalance))
                                else -> String.format(java.util.Locale.US, "R %.1f dB", localBalance)
                            }
                            Text(balLabel, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        }
                        Slider(
                            value = localBalance,
                            onValueChange = { v ->
                                val snapped = if (abs(v) < 0.2f) 0f else ((v * 10).roundToInt() / 10f)
                                localBalance = snapped
                                player.nativeAudioEngine.get().setChannelBalance(snapped)
                            },
                            onValueChangeFinished = {
                                sheetScope.launch { player.settingsPreferences.setChannelBalanceDb(localBalance) }
                            },
                            valueRange = -6f..6f,
                        )
                    }

                    // Channel Routing & Absolute Polarity Ø
                    Text("Channel Routing & Phase", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        listOf(0 to "Stereo", 1 to "Mono", 2 to "Left", 3 to "Right", 4 to "Swap L/R").forEach { (id, lbl) ->
                            FilterChip(
                                selected = misc.channelMode == id,
                                onClick = {
                                    sheetScope.launch {
                                        player.nativeAudioEngine.get().setChannelMode(id)
                                        player.settingsPreferences.setChannelMode(id)
                                    }
                                },
                                label = { Text(lbl, style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Absolute Polarity (180° Ø)", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text("Flip phase polarity across both channels", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = misc.polarityInvert,
                            onCheckedChange = { inv ->
                                sheetScope.launch {
                                    player.nativeAudioEngine.get().setPolarityInvert(inv)
                                    player.settingsPreferences.setPolarityInvert(inv)
                                }
                            },
                        )
                    }
                    Text("Hardware Check Test Tones (-18 dBFS)", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        listOf(
                            0 to "Off",
                            1 to "L 440Hz",
                            2 to "R 440Hz",
                            3 to "In-Phase",
                            4 to "Out-of-Phase",
                            5 to "Sweep",
                            6 to "-60dBFS",
                        ).forEach { (id, lbl) ->
                            FilterChip(
                                selected = testToneMode == id,
                                onClick = {
                                    testToneMode = id
                                    runCatching { player.nativeAudioEngine.get().setTestToneMode(id) }
                                },
                                label = { Text(lbl, style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }
                    } else {
                    // Tone & Mastering Controls
                    var localPreamp by remember(misc.preampTrimDb) { mutableFloatStateOf(misc.preampTrimDb) }
                    Column {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Fine Pre-Amp Trim", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(String.format(java.util.Locale.US, "%+.2f dB", localPreamp), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        }
                        Slider(
                            value = localPreamp,
                            onValueChange = { v ->
                                val q = ((v * 4f).roundToInt() / 4f).coerceIn(-12f, 6f)
                                localPreamp = q
                                player.nativeAudioEngine.get().setPreampTrimDb(q)
                            },
                            onValueChangeFinished = {
                                sheetScope.launch { player.settingsPreferences.setPreampTrimDb(localPreamp) }
                            },
                            valueRange = -12f..6f,
                        )
                    }

                    var localTilt by remember(misc.toneTiltDb) { mutableFloatStateOf(misc.toneTiltDb) }
                    Column {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Spectral Tilt", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(String.format(java.util.Locale.US, "%+.1f dB", localTilt), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        }
                        Slider(
                            value = localTilt,
                            onValueChange = { v ->
                                val q = ((v * 10f).roundToInt() / 10f).coerceIn(-4f, 4f)
                                localTilt = q
                                player.nativeAudioEngine.get().setToneControls(q, misc.toneSubBassDb)
                            },
                            onValueChangeFinished = {
                                sheetScope.launch { player.settingsPreferences.setToneControls(localTilt, misc.toneSubBassDb) }
                            },
                            valueRange = -4f..4f,
                        )
                    }

                    var localSubBass by remember(misc.toneSubBassDb) { mutableFloatStateOf(misc.toneSubBassDb) }
                    Column {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Sub-Bass Shelf (55 Hz)", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(String.format(java.util.Locale.US, "%+.1f dB", localSubBass), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        }
                        Slider(
                            value = localSubBass,
                            onValueChange = { v ->
                                val q = ((v * 10f).roundToInt() / 10f).coerceIn(-6f, 6f)
                                localSubBass = q
                                player.nativeAudioEngine.get().setToneControls(misc.toneTiltDb, q)
                            },
                            onValueChangeFinished = {
                                sheetScope.launch { player.settingsPreferences.setToneControls(misc.toneTiltDb, localSubBass) }
                            },
                            valueRange = -6f..6f,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("ISO-226 Equal-Loudness", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text("Fletcher-Munson bass & air weight for low listening volume", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = misc.equalLoudnessEnabled,
                            onCheckedChange = { on ->
                                sheetScope.launch {
                                    player.nativeAudioEngine.get().setEqualLoudness(on, misc.equalLoudnessAmount)
                                    player.settingsPreferences.setEqualLoudness(on, misc.equalLoudnessAmount)
                                }
                            },
                        )
                    }
                    AnimatedVisibility(visible = misc.equalLoudnessEnabled) {
                        var isoAmt by remember(misc.equalLoudnessAmount) { mutableFloatStateOf(misc.equalLoudnessAmount) }
                        Slider(
                            value = isoAmt,
                            onValueChange = { v ->
                                isoAmt = v
                                player.nativeAudioEngine.get().setEqualLoudness(true, v)
                            },
                            onValueChangeFinished = {
                                sheetScope.launch { player.settingsPreferences.setEqualLoudness(true, isoAmt) }
                            },
                            valueRange = 0.1f..1.0f,
                        )
                    }

                    var localWarmth by remember(misc.tubeWarmth) { mutableFloatStateOf(misc.tubeWarmth) }
                    Column {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Analog Tube Warmth", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text("${(localWarmth * 100f).roundToInt()}%", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        }
                        Slider(
                            value = localWarmth,
                            onValueChange = { v ->
                                localWarmth = v
                                player.nativeAudioEngine.get().setTubeWarmth(v)
                            },
                            onValueChangeFinished = {
                                sheetScope.launch { player.settingsPreferences.setTubeWarmth(localWarmth) }
                            },
                            valueRange = 0f..1f,
                        )
                    }

                    // Night Mode Dynamic Range Control
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Night Mode DRC", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                "Softens loud peaks & lifts quiet detail for low-volume listening",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = misc.nightModeEnabled,
                            onCheckedChange = { enabled ->
                                sheetScope.launch {
                                    player.nativeAudioEngine.get().setNightMode(enabled)
                                    player.settingsPreferences.setNightModeEnabled(enabled)
                                }
                            },
                        )
                    }
                    }

                    if (showAbxDialog) {
                        AbxTestDialog(
                            onSwitchBypass = { bypass ->
                                abBypass = bypass
                                val comp = if (bypass) {
                                    com.lastwave.app.playback.DspAbCompare.estimateProcessedGainDb(eqSettings, misc)
                                } else {
                                    0f
                                }
                                runCatching { player.nativeAudioEngine.get().setAbCompareBypass(bypass, comp) }
                            },
                            onDismiss = {
                                abBypass = false
                                runCatching { player.nativeAudioEngine.get().setAbCompareBypass(false, 0f) }
                                showAbxDialog = false
                            },
                        )
                    }
                    if (showProfilesDialog) {
                        com.lastwave.app.ui.settings.AudioDeviceProfilesDialog(
                            profiles = savedProfiles,
                            activeDeviceKey = currentDevice?.key,
                            onApply = { key -> sheetScope.launch { player.audioDeviceProfileManager.get().applyProfileNow(key) } },
                            onRename = { key, lbl -> sheetScope.launch { player.audioDeviceProfileManager.get().renameProfile(key, lbl) } },
                            onDuplicate = { key, lbl -> sheetScope.launch { player.audioDeviceProfileManager.get().duplicateProfile(key, lbl) } },
                            onDelete = { key -> sheetScope.launch { player.audioDeviceProfileManager.get().deleteProfile(key) } },
                            onDismiss = { showProfilesDialog = false },
                        )
                    }
                }
            }

            val hapticsConfig by player.hapticsController.config.collectAsStateWithLifecycle()
            val isUsbActive = player.isUsbExclusiveActive
            val isHardwareAvailable = player.hapticsController.isHardwareHapticGeneratorAvailable()
            if (hapticsConfig.enabled) {
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp)
                        .animateContentSize(),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = QualityGlyphs.MusicHaptics,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = textContext.getString(R.string.common_music_haptics),
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = if (isUsbActive && hapticsConfig.enabled) textContext.getString(R.string.haptics_usb_paused_label)
                                    else if (hapticsConfig.enabled) textContext.getString(R.string.set_clarity_row, (hapticsConfig.mode.label).toString(), (hapticsConfig.intensity.label).toString())
                                    else textContext.getString(R.string.haptics_sub),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isUsbActive && hapticsConfig.enabled) MaterialTheme.colorScheme.error
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Switch(
                            checked = hapticsConfig.enabled,
                            onCheckedChange = { enabled ->
                                val next = hapticsConfig.copy(enabled = enabled)
                                player.updateMusicHapticsConfig(next)
                                if (enabled) {
                                    player.hapticsController.triggerPreviewPulse()
                                }
                            },
                            thumbContent = if (hapticsConfig.enabled) {
                                { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(SwitchDefaults.IconSize)) }
                            } else null,
                            modifier = Modifier.semantics { contentDescription = textContext.getString(R.string.common_music_haptics) },
                        )
                    }

                    if (hapticsConfig.enabled) {
                        if (isUsbActive) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f),
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(Icons.Rounded.Info, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Text(
                                        text = textContext.getString(R.string.haptics_usb_paused),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = textContext.getString(R.string.player_focus_mode),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            val modes = MusicHapticsMode.entries
                            ExpressiveSegmentedGroup(modifier = Modifier.selectableGroup()) {
                                modes.forEachIndexed { index, mode ->
                                    val isSelected = hapticsConfig.mode == mode
                                    val modeTitle = when (mode) {
                                        MusicHapticsMode.WHOLE_SONG -> textContext.getString(R.string.player_whole_song)
                                        MusicHapticsMode.BASS_AND_BEATS -> textContext.getString(R.string.set_haptics_mode_bass_and_beats)
                                        MusicHapticsMode.VOCALS_ONLY -> textContext.getString(R.string.player_vocals_only)
                                    }
                                    val modeSubtitle = when (mode) {
                                        MusicHapticsMode.WHOLE_SONG -> textContext.getString(R.string.haptics_full_range_sub)
                                        MusicHapticsMode.BASS_AND_BEATS -> textContext.getString(R.string.haptics_bass_sub)
                                        MusicHapticsMode.VOCALS_ONLY -> textContext.getString(R.string.haptics_vocals_sub)
                                    }
                                    val modeIcon = when (mode) {
                                        MusicHapticsMode.WHOLE_SONG -> Icons.Rounded.Audiotrack
                                        MusicHapticsMode.BASS_AND_BEATS -> Icons.Rounded.GraphicEq
                                        MusicHapticsMode.VOCALS_ONLY -> Icons.Rounded.Mic
                                    }
                                    ExpressiveSegmentedOptionRow(
                                        selected = isSelected,
                                        position = groupPositionFor(index, modes.size),
                                        title = modeTitle,
                                        subtitle = if (isSelected) modeSubtitle else null,
                                        icon = modeIcon,
                                        onClick = {
                                            player.updateMusicHapticsConfig(hapticsConfig.copy(mode = mode))
                                        },
                                    )
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = textContext.getString(R.string.player_intensity),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min).selectableGroup(),
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                MusicHapticsIntensity.entries.forEachIndexed { index, intensity ->
                                    val isSelected = hapticsConfig.intensity == intensity
                                    val shape = when (index) {
                                        0 -> M3ExpressiveShape.GroupLeft
                                        MusicHapticsIntensity.entries.lastIndex -> M3ExpressiveShape.GroupRight
                                        else -> M3ExpressiveShape.GroupMiddle
                                    }
                                    Surface(
                                        shape = shape,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                                        contentColor = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .heightIn(min = 48.dp)
                                            .clip(shape)
                                            .selectable(
                                                selected = isSelected,
                                                role = Role.RadioButton,
                                                onClick = {
                                                    player.updateMusicHapticsConfig(hapticsConfig.copy(intensity = intensity))
                                                    player.hapticsController.triggerPreviewPulse(intensity)
                                                },
                                            ),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                                        ) {
                                            if (isSelected) {
                                                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                            }
                                            Text(
                                                text = intensity.label,
                                                style = MaterialTheme.typography.labelLarge,
                                                modifier = Modifier.weight(1f, fill = false),
                                            )
                                        }
                                    }
                                }
                            }
                            Text(
                                text = when (hapticsConfig.intensity) {
                                    MusicHapticsIntensity.LIGHT -> textContext.getString(R.string.haptics_light_pulses)
                                    MusicHapticsIntensity.MEDIUM -> textContext.getString(R.string.haptics_balanced_sub)
                                    MusicHapticsIntensity.STRONG -> textContext.getString(R.string.haptics_strong_pulses)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        var engineMenuExpanded by remember { mutableStateOf(false) }
                        Box {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(MaterialTheme.shapes.large)
                                    .clickable { engineMenuExpanded = true }
                                    .heightIn(min = 48.dp)
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.Tune,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 12.dp).size(24.dp),
                                )
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(textContext.getString(R.string.player_engine_routing), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = when (hapticsConfig.engineMode) {
                                            MusicHapticsEngineMode.AUTO -> if (isHardwareAvailable) textContext.getString(R.string.haptics_native_filters) else textContext.getString(R.string.player_precision_dsp_active)
                                            MusicHapticsEngineMode.DSP_PRECISION -> textContext.getString(R.string.player_precision_dsp_active)
                                            MusicHapticsEngineMode.HARDWARE_NATIVE -> if (isHardwareAvailable) textContext.getString(R.string.player_android_native_haptics) else textContext.getString(R.string.haptics_dsp_fallback)
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        hapticsConfig.engineMode.displayLabel(),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Icon(Icons.Rounded.ExpandMore, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                            DropdownMenu(expanded = engineMenuExpanded, onDismissRequest = { engineMenuExpanded = false }) {
                                MusicHapticsEngineMode.entries.forEach { engine ->
                                    DropdownMenuItem(
                                        text = { Text(engine.displayLabel()) },
                                        enabled = engine != MusicHapticsEngineMode.HARDWARE_NATIVE || isHardwareAvailable,
                                        trailingIcon = if (engine == hapticsConfig.engineMode) {
                                            { Icon(Icons.Rounded.Check, contentDescription = null) }
                                        } else null,
                                        onClick = {
                                            player.updateMusicHapticsConfig(hapticsConfig.copy(engineMode = engine))
                                            engineMenuExpanded = false
                                        },
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Rounded.BatterySaver,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 12.dp).size(24.dp),
                            )
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    textContext.getString(R.string.player_pause_on_battery_saver),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    textContext.getString(R.string.haptics_battery_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = hapticsConfig.pauseOnBatterySaver,
                                onCheckedChange = { pause ->
                                    player.updateMusicHapticsConfig(hapticsConfig.copy(pauseOnBatterySaver = pause))
                                },
                                thumbContent = if (hapticsConfig.pauseOnBatterySaver) {
                                    { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(SwitchDefaults.IconSize)) }
                                } else null,
                                modifier = Modifier.semantics { contentDescription = textContext.getString(R.string.player_pause_on_battery_saver) },
                            )
                        }
                    }
                }
            }

            // Beginner-Friendly Obsidian Glass Tools
            com.lastwave.app.ui.player.obsidian.ObsidianGlassCard {
                Text(
                    text = "Listening Tools",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = com.lastwave.app.ui.player.obsidian.ObsidianTokens.TextPrimary,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Simple everyday audio tools",
                    style = MaterialTheme.typography.bodySmall,
                    color = com.lastwave.app.ui.player.obsidian.ObsidianTokens.TextMuted,
                )
                Spacer(Modifier.height(10.dp))
                ObsidianToolRow("Hear the Difference", "Blind A/B test at matched volume") {
                    onDismiss(); onOpenBlindTest()
                }
                ObsidianToolRow("Match This Vibe", "Queue songs with a similar feel") {
                    onDismiss(); onOpenVibeRadio()
                }
                ObsidianToolRow("Who Made This?", "See artists, producers, and credits") {
                    onDismiss(); onOpenCredits()
                }
                ObsidianToolRow("Safe Ears Check", "Daily hearing comfort & time left") {
                    onDismiss(); onOpenHearingCheck()
                }
                ObsidianToolRow("Listen Together", "Sync wired headphones nearby over Wi-Fi") {
                    onDismiss(); onOpenLocalWifiSync()
                }
            }
        }
        }
    }
}

@Composable
private fun ObsidianToolRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = Color.White.copy(alpha = 0.05f),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .defaultMinSize(minHeight = 52.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = com.lastwave.app.ui.player.obsidian.ObsidianTokens.TextPrimary,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = com.lastwave.app.ui.player.obsidian.ObsidianTokens.TextMuted,
                maxLines = 1,
            )
        }
    }
}

private fun MusicHapticsEngineMode.displayLabel(): String = when (this) {
    MusicHapticsEngineMode.AUTO -> "Auto"
    MusicHapticsEngineMode.DSP_PRECISION -> "DSP"
    MusicHapticsEngineMode.HARDWARE_NATIVE -> "Hardware"
}
