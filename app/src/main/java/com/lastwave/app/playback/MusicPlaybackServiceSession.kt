package com.lastwave.app.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.PowerManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState as PlatformPlaybackState
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.support.v4.media.MediaBrowserCompat
import android.support.v4.media.MediaDescriptionCompat
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.RatingCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.view.KeyEvent
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.OptIn
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import androidx.media.VolumeProviderCompat
import androidx.media.session.MediaButtonReceiver
import androidx.core.graphics.drawable.toBitmap
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.SessionCommand
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.lastwave.app.MainShellActivity
import com.lastwave.app.playback.auto.playAndroidAutoMediaId
import com.lastwave.app.playback.auto.playAndroidAutoSearch
import com.lastwave.app.playback.auto.publishAndroidAutoSystemState
import com.lastwave.app.R
import com.lastwave.app.data.local.ScrobblerPreferences
import com.lastwave.app.data.local.ScrobblerSettings
import com.lastwave.app.data.playlist.LIKED_SONGS_MODE
import com.lastwave.app.data.playlist.PlaylistRepository
import com.lastwave.app.data.playlist.SavedPlaylist
import com.lastwave.app.data.playlist.TrackLikeController
import com.lastwave.app.data.repository.ScrobbleRepository
import com.lastwave.app.data.repository.ThemeRepository
import com.lastwave.app.playback.resolve.MetadataLog

import com.lastwave.app.widget.ActiveMediaSessionHolder
import com.lastwave.app.widget.WidgetUpdater
import com.lastwave.app.widget.wave.WavePlaylistShortcut
import com.lastwave.app.widget.wave.WaveWidgetActions
import com.lastwave.app.widget.wave.WaveWidgetActionReceiver
import com.lastwave.app.widget.wave.WaveWidgetUpdater
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import kotlin.math.abs



internal enum class MediaKeyCommand {
    PLAY,
    PAUSE,
    TOGGLE,
    NEXT,
    PREVIOUS,
    FAST_FORWARD,
    REWIND,
}

internal const val MEDIA_SEEK_STEP_MS = 30_000L

internal fun extractMediaKeyEvent(intent: Intent?): KeyEvent? = intent?.let {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        it.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
    } else {
        @Suppress("DEPRECATION")
        it.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
    }
}

internal fun resolveMediaKeyCommand(event: KeyEvent?): MediaKeyCommand? =
    event?.let { resolveMediaKeyCommand(it.action, it.keyCode, it.repeatCount) }

/** Pure form so the transport mapping can be verified without a Robolectric device. */
internal fun resolveMediaKeyCommand(action: Int, keyCode: Int, repeatCount: Int): MediaKeyCommand? {
    if (action != KeyEvent.ACTION_DOWN || repeatCount != 0) return null
    return when (keyCode) {
        KeyEvent.KEYCODE_MEDIA_PLAY -> MediaKeyCommand.PLAY
        KeyEvent.KEYCODE_MEDIA_PAUSE,
        KeyEvent.KEYCODE_MEDIA_STOP,
        -> MediaKeyCommand.PAUSE
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
        KeyEvent.KEYCODE_HEADSETHOOK,
        -> MediaKeyCommand.TOGGLE
        KeyEvent.KEYCODE_MEDIA_NEXT -> MediaKeyCommand.NEXT
        KeyEvent.KEYCODE_MEDIA_PREVIOUS -> MediaKeyCommand.PREVIOUS
        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> MediaKeyCommand.FAST_FORWARD
        KeyEvent.KEYCODE_MEDIA_REWIND -> MediaKeyCommand.REWIND
        else -> null
    }
}

internal fun isHandledMediaKeyCode(keyCode: Int): Boolean = when (keyCode) {
    KeyEvent.KEYCODE_MEDIA_PLAY,
    KeyEvent.KEYCODE_MEDIA_PAUSE,
    KeyEvent.KEYCODE_MEDIA_STOP,
    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
    KeyEvent.KEYCODE_HEADSETHOOK,
    KeyEvent.KEYCODE_MEDIA_NEXT,
    KeyEvent.KEYCODE_MEDIA_PREVIOUS,
    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
    KeyEvent.KEYCODE_MEDIA_REWIND,
    -> true
    else -> false
}

internal fun MusicPlaybackService.dispatchMediaKeyEvent(event: KeyEvent?): Boolean {
    if (event == null || !isHandledMediaKeyCode(event.keyCode)) return false
    when (resolveMediaKeyCommand(event)) {
        MediaKeyCommand.PLAY -> {
            if (musicPlayer.state.value.current == null) runCatching { musicPlayer.restoreSessionIfNeeded() }
            musicPlayer.resume()
        }
        MediaKeyCommand.PAUSE -> musicPlayer.pause()
        MediaKeyCommand.TOGGLE -> {
            if (musicPlayer.state.value.current == null) runCatching { musicPlayer.restoreSessionIfNeeded() }
            musicPlayer.togglePlayPause()
        }
        MediaKeyCommand.NEXT -> {
            if (musicPlayer.state.value.current == null) runCatching { musicPlayer.restoreSessionIfNeeded() }
            musicPlayer.next()
        }
        MediaKeyCommand.PREVIOUS -> {
            if (musicPlayer.state.value.current == null) runCatching { musicPlayer.restoreSessionIfNeeded() }
            musicPlayer.previous()
        }
        MediaKeyCommand.FAST_FORWARD -> {
            val state = musicPlayer.state.value
            musicPlayer.seekTo((state.positionMs + MEDIA_SEEK_STEP_MS).coerceAtMost(
                if (state.durationMs > 0L) state.durationMs else Long.MAX_VALUE,
            ))
        }
        MediaKeyCommand.REWIND -> {
            val state = musicPlayer.state.value
            musicPlayer.seekTo((state.positionMs - MEDIA_SEEK_STEP_MS).coerceAtLeast(0L))
        }
        null -> Unit
    }
    return true
}

internal fun MusicPlaybackService.handleWaveWidgetMediaButton(intent: Intent) {
        dispatchMediaKeyEvent(extractMediaKeyEvent(intent))
    }

internal val legacyPlaybackActions: Long =
    PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
        PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_SEEK_TO or
        PlaybackStateCompat.ACTION_SKIP_TO_NEXT or PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
        PlaybackStateCompat.ACTION_SKIP_TO_QUEUE_ITEM or PlaybackStateCompat.ACTION_STOP or
        PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID or PlaybackStateCompat.ACTION_PLAY_FROM_SEARCH or
        PlaybackStateCompat.ACTION_SET_SHUFFLE_MODE or PlaybackStateCompat.ACTION_SET_REPEAT_MODE or
        PlaybackStateCompat.ACTION_SET_RATING or PlaybackStateCompat.ACTION_FAST_FORWARD or
        PlaybackStateCompat.ACTION_REWIND

/**
 * Builds the compat session that the Media3 refactor deleted. Media3's
 * library session remains the Android Auto surface; this session is the one
 * classic Bluetooth/headset media buttons, older SystemUI media cards and
 * `MediaController` widgets reach, and it carries the media-button receiver
 * those paths need in the background.
 */
internal fun MusicPlaybackService.createLegacyMediaSession(): MediaSession.Token {
    legacySessionToken?.let { existing ->
        if (legacyMediaSession != null) return existing
    }
    val service = this
    val mediaButtonComponent = ComponentName(this, MediaButtonReceiver::class.java)
    val mediaButtonIntent = runCatching {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        PendingIntent.getBroadcast(
            this,
            0,
            Intent(Intent.ACTION_MEDIA_BUTTON).setComponent(mediaButtonComponent),
            flags,
        )
    }.getOrNull()
    val session = MediaSessionCompat(this, "LastWavePlayer", mediaButtonComponent, mediaButtonIntent).apply {
        setFlags(
            MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS or
                MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS,
        )
        setPlaybackToLocal(android.media.AudioManager.STREAM_MUSIC)
        setCallback(
            object : MediaSessionCompat.Callback() {
                override fun onMediaButtonEvent(mediaButtonEvent: Intent): Boolean {
                    if (service.dispatchMediaKeyEvent(extractMediaKeyEvent(mediaButtonEvent))) return true
                    return super.onMediaButtonEvent(mediaButtonEvent)
                }

                override fun onPlay() {
                    if (service.musicPlayer.state.value.current == null) {
                        runCatching { service.musicPlayer.restoreSessionIfNeeded() }
                    }
                    service.musicPlayer.resume()
                }

                override fun onPause() = service.musicPlayer.pause()

                override fun onSkipToNext() {
                    if (service.musicPlayer.state.value.current == null) {
                        runCatching { service.musicPlayer.restoreSessionIfNeeded() }
                    }
                    service.musicPlayer.next()
                }

                override fun onSkipToPrevious() {
                    if (service.musicPlayer.state.value.current == null) {
                        runCatching { service.musicPlayer.restoreSessionIfNeeded() }
                    }
                    service.musicPlayer.previous()
                }

                override fun onSeekTo(pos: Long) {
                    service.musicPlayer.seekTo(pos)
                    // Always republish: while playing, the service collector
                    // suppresses position-only emissions, so without this the
                    // platform session (and its SystemUI position) keeps the
                    // pre-seek base until pause/track-change.
                    service.systemStateSignature = ""
                    service.publishSystemState(service.musicPlayer.state.value)
                }

                override fun onFastForward() {
                    val state = service.musicPlayer.state.value
                    onSeekTo((state.positionMs + MEDIA_SEEK_STEP_MS).coerceAtMost(
                        if (state.durationMs > 0L) state.durationMs else Long.MAX_VALUE,
                    ))
                }

                override fun onRewind() {
                    onSeekTo((state().positionMs - MEDIA_SEEK_STEP_MS).coerceAtLeast(0L))
                }

                private fun state() = service.musicPlayer.state.value

                // Platform stop semantics: tear the session down but keep the
                // persisted queue restorable (matches the Media3 surface).
                // The notification Stop action still does the destructive clear.
                override fun onStop() = service.musicPlayer.stopAndClear(clearSession = false)

                override fun onSkipToQueueItem(id: Long) =
                    service.musicPlayer.seekToQueueItem(id.toInt())

                override fun onSetShuffleMode(shuffleMode: Int) {
                    service.musicPlayer.setShuffleEnabled(
                        shuffleMode != PlaybackStateCompat.SHUFFLE_MODE_NONE,
                    )
                }

                override fun onSetRepeatMode(repeatMode: Int) {
                    service.musicPlayer.setRepeatMode(
                        when (repeatMode) {
                            PlaybackStateCompat.REPEAT_MODE_ONE -> androidx.media3.common.Player.REPEAT_MODE_ONE
                            PlaybackStateCompat.REPEAT_MODE_ALL,
                            PlaybackStateCompat.REPEAT_MODE_GROUP,
                            -> androidx.media3.common.Player.REPEAT_MODE_ALL
                            else -> androidx.media3.common.Player.REPEAT_MODE_OFF
                        },
                    )
                }

                override fun onPlayFromMediaId(mediaId: String?, extras: Bundle?) {
                    if (mediaId == OriginOsMusicCard.EMPTY_LIST_MEDIA_ID) return
                    mediaId?.let {
                        if (it.startsWith("auto:")) service.playAndroidAutoMediaId(it)
                        else service.playCarMediaId(OriginOsMusicCard.queueMediaIdOf(it))
                    }
                }

                override fun onSetRating(rating: RatingCompat?) {
                    if (rating?.ratingStyle == RatingCompat.RATING_HEART) {
                        service.setCurrentTrackLiked(rating.hasHeart())
                    }
                }

                override fun onCustomAction(action: String?, extras: Bundle?) {
                    when (action) {
                        ACTION_LIKE -> service.toggleNotificationLike()
                        ACTION_REPEAT, ACTION_TOGGLE_REPEAT -> service.musicPlayer.cycleRepeatMode()
                        ACTION_SHUFFLE -> service.musicPlayer.toggleShuffle()
                        ACTION_LYRICS -> {
                            service.carLyricsToggled = true
                            service.carLyricsOn = !service.carLyricsOn
                            service.carPrefs.edit().putBoolean(KEY_CAR_LYRICS, service.carLyricsOn).apply()
                            service.publishSystemState(service.musicPlayer.state.value)
                        }
                        OriginOsMusicCard.ACTION_PLAY_MODE ->
                            service.setOriginOsLoopMode(extras?.getInt(OriginOsMusicCard.KEY_LOOP_MODE) ?: 0)
                    }
                }

                override fun onPlayFromSearch(query: String?, extras: Bundle?) {
                    // One voice path for car and phone alike: it handles blank
                    // queries and EXTRA_MEDIA_* focus extras that the old
                    // non-car branch dropped.
                    service.playAndroidAutoSearch(query.orEmpty(), extras)
                }
            },
            Handler(Looper.getMainLooper()),
        )
        setSessionActivity(service.openAppPendingIntent())
        setRatingType(RatingCompat.RATING_HEART)
        // Discovery while idle: publish an initial playable state so media
        // buttons and widget play buttons can wake the player before any
        // track is queued. The state collector replaces this immediately.
        setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(legacyPlaybackActions)
                .setState(PlaybackStateCompat.STATE_NONE, 0, 0f)
                .build(),
        )
        isActive = true
    }
    val token = session.sessionToken.token as? MediaSession.Token
        ?: error("Legacy media session token unavailable")
    legacyMediaSession = session
    legacySessionToken = token
    return token
}

internal fun MusicPlaybackService.publishLegacyMediaSession(
    session: MediaSessionCompat,
    state: MusicPlayerState,
    isLiked: Boolean,
    inCar: Boolean,
    carSubtitle: String?,
) {
    val track = state.current
    // Shared mapper with the Auto surface: the old inline mapping had no
    // STATE_ERROR, so an errored track showed as paused with no message on
    // every legacy/SystemUI/Bluetooth surface.
    val playbackState = com.lastwave.app.playback.auto.AndroidAutoPlayback.stateOf(state)
    val playbackError = com.lastwave.app.playback.auto.AndroidAutoPlayback.error(state.error)
    val artUri = artworkUrl ?: track?.artworkUrl.orEmpty()
    session.setMetadata(
        MediaMetadataCompat.Builder()
            .putString(
                MediaMetadataCompat.METADATA_KEY_MEDIA_ID,
                track?.let { OriginOsMusicCard.mediaIdOf(state.currentIndex, it) }
                    ?: state.currentIndex.toString(),
            )
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, track?.title.orEmpty())
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, track?.artist.orEmpty())
            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, track?.album.orEmpty())
            .apply {
                if (artUri.isNotBlank()) {
                    putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON_URI, artUri)
                    putString(MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI, artUri)
                    putString(MediaMetadataCompat.METADATA_KEY_ART_URI, artUri)
                }
            }
            .apply {
                if (track != null && ColorOsLyrics.isSupportedDevice()) {
                    putString(ColorOsLyrics.KEY, colorLyrics.payload(track, packageName))
                }
            }
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, state.durationMs.coerceAtLeast(0L))
            .putRating(MediaMetadataCompat.METADATA_KEY_RATING, RatingCompat.newHeartRating(isLiked))
            .putLong(OriginOsMusicCard.KEY_SUPPORT_EVENT, OriginOsMusicCard.SUPPORTED_EVENTS)
            .putLong(
                OriginOsMusicCard.KEY_LOOP_MODE,
                OriginOsMusicCard.loopModeOf(state.shuffleEnabled, state.repeatMode).toLong(),
            )
            .apply {
                if (carSubtitle != null) {
                    putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_TITLE, track?.title.orEmpty())
                    putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_SUBTITLE, carSubtitle)
                }
            }
            .apply {
                val rawArt = artworkBitmap?.takeIf { !it.isRecycled }
                val limit = sessionArtworkLimitPx
                val art = if (rawArt != null && (rawArt.width > limit || rawArt.height > limit)) {
                    val scale = limit.toFloat() / maxOf(rawArt.width, rawArt.height)
                    sessionArtScaled?.takeIf { sessionArtSource === rawArt && !it.isRecycled } ?: run {
                        Bitmap.createScaledBitmap(
                            rawArt,
                            (rawArt.width * scale).toInt().coerceAtLeast(1),
                            (rawArt.height * scale).toInt().coerceAtLeast(1),
                            true,
                        ).also {
                            sessionArtSource = rawArt
                            sessionArtScaled = it
                        }
                    }
                } else rawArt
                if (art != null) {
                    putBitmap(MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON, art)
                    putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, art)
                }
            }
            .build(),
    )
    session.setPlaybackState(
        PlaybackStateCompat.Builder()
            .setActions(legacyPlaybackActions)
            .apply {
                if (track != null) {
                    for (ca in NotificationRepeatAction.buildCustomLayout(isLiked, state.repeatMode)) {
                        addCustomAction(ca.action, ca.name, ca.iconRes)
                    }
                }
                if (inCar) {
                    addCustomAction(
                        PlaybackStateCompat.CustomAction.Builder(
                            ACTION_LYRICS,
                            if (carLyricsOn) "Lyrics on" else "Lyrics off",
                            if (carLyricsOn) R.drawable.ic_auto_lyrics else R.drawable.ic_auto_lyrics_off,
                        ).build(),
                    )
                }
            }
            .apply {
                playbackError?.let { setErrorMessage(it.code, it.message) }
            }
            .setActiveQueueItemId(
                state.currentIndex.toLong().takeIf { state.currentIndex in state.queue.indices }
                    ?: MediaSessionCompat.QueueItem.UNKNOWN_ID.toLong(),
            )
            .setBufferedPosition(state.bufferedPositionMs.coerceAtLeast(0L))
            .setState(
                playbackState,
                state.positionMs.coerceAtLeast(0L),
                if (state.isPlaying && playbackError == null) state.speed.coerceAtLeast(0f) else 0f,
            )
            .build(),
    )
    session.setShuffleMode(
        if (state.shuffleEnabled) PlaybackStateCompat.SHUFFLE_MODE_ALL
        else PlaybackStateCompat.SHUFFLE_MODE_NONE,
    )
    session.setRepeatMode(
        when (state.repeatMode) {
            androidx.media3.common.Player.REPEAT_MODE_ONE -> PlaybackStateCompat.REPEAT_MODE_ONE
            androidx.media3.common.Player.REPEAT_MODE_ALL -> PlaybackStateCompat.REPEAT_MODE_ALL
            else -> PlaybackStateCompat.REPEAT_MODE_NONE
        },
    )
    publishLegacySessionQueue(session, state)
}

internal fun MusicPlaybackService.publishLegacySessionQueue(
    session: MediaSessionCompat,
    state: MusicPlayerState,
) {
    // Include the window position: after >50 advances in a long queue the
    // published window must slide, or setActiveQueueItemId points outside it.
    val signature = buildString {
        append(state.currentIndex).append('|')
        append(state.queue.joinToString(separator = "|") {
            "${it.videoId.orEmpty()}:${it.title}:${it.artist}"
        })
    }
    if (signature == sessionQueueSignature) return
    sessionQueueSignature = signature
    val start = (state.currentIndex - MAX_CAR_QUEUE_BEFORE_CURRENT).coerceAtLeast(0)
    val end = (start + MAX_CAR_QUEUE_ITEMS).coerceAtMost(state.queue.size)
    val queue = (start until end).map { index ->
        val track = state.queue[index]
        MediaSessionCompat.QueueItem(
            MediaDescriptionCompat.Builder()
                .setMediaId("queue:$index")
                .setTitle(track.title)
                .setSubtitle(track.artist)
                .setDescription(track.album)
                .build(),
            index.toLong(),
        )
    }
    runCatching {
        session.setQueue(queue)
        session.setQueueTitle(state.sourceLabel)
    }.onFailure { error ->
        android.util.Log.w("MusicPlaybackService", "Media session queue publish failed", error)
    }
}

internal fun MusicPlaybackService.updateLegacyMediaSessionVolumeRouting(
    isCasting: Boolean,
    appVolume: Float,
) {
    val session = legacyMediaSession ?: return
    if (isCasting) {
        val maxVolume = 100
        val current = (appVolume * maxVolume).toInt().coerceIn(0, maxVolume)
        val existing = castVolumeProvider
        if (existing != null) {
            existing.currentVolume = current
        } else {
            val provider = object : VolumeProviderCompat(
                VolumeProviderCompat.VOLUME_CONTROL_ABSOLUTE,
                maxVolume,
                current,
            ) {
                override fun onSetVolumeTo(volume: Int) {
                    musicPlayer.setAppVolume(volume.toFloat() / maxVolume)
                }

                override fun onAdjustVolume(direction: Int) {
                    val step = when (direction) {
                        android.media.AudioManager.ADJUST_RAISE -> 0.05f
                        android.media.AudioManager.ADJUST_LOWER -> -0.05f
                        else -> 0f
                    }
                    if (step != 0f) {
                        musicPlayer.setAppVolume(
                            (musicPlayer.state.value.appVolume + step).coerceIn(0f, 1f),
                        )
                    }
                }
            }
            castVolumeProvider = provider
            session.setPlaybackToRemote(provider)
        }
    } else if (castVolumeProvider != null) {
        castVolumeProvider = null
        session.setPlaybackToLocal(android.media.AudioManager.STREAM_MUSIC)
    }
}

internal fun MusicPlaybackService.cleanTrackMetadata(title: String, artist: String): CleanTrackMetadata {
        if (title == cleanedSourceTitle && artist == cleanedSourceArtist) return cleanedMetadata
        val (cleanTitle, cleanArtist) = com.lastwave.app.util.cleanScrobbleMetadata(title, artist)
        cleanedSourceTitle = title
        cleanedSourceArtist = artist
        return CleanTrackMetadata(
            cleanTitle.ifBlank { title },
            cleanArtist.ifBlank { artist },
        ).also { cleanedMetadata = it }
    }

internal fun MusicPlaybackService.detectTransition(state: MusicPlayerState) {
        val track = state.current ?: return
        val isEpisode = track.mediaType != com.lastwave.app.playback.MediaType.SONG ||
            !track.showId.isNullOrBlank() ||
            track.artist.equals("Podcast", ignoreCase = true)
        val (cleanTitle, cleanArtist) = cleanTrackMetadata(track.title, track.artist)
        val key = if (isEpisode) "podcast:${track.videoId.orEmpty()}" else "${cleanArtist.lowercase()}|${cleanTitle.lowercase()}"
        if (key == detectedKey) {
            if (state.isPlaying && key != nowPlayingAnnouncedKey) {
                announceNowPlaying(state)
            }
            return
        }

        // If previous track reached threshold before transition but wasn't submitted yet, submit now
        val prev = pendingPreviousTrack
        if (prev != null && !submissionAttempted && accumulatedMs >= QUALIFIED_LISTEN_MS) {
            val (prevTitle, prevArtist) = cleanTrackMetadata(prev.title, prev.artist)
            val prevStartedAt = pendingPreviousStartedAt
            scope.launch(Dispatchers.IO) {
                runCatching {
                    scrobbleRepository.scrobble(
                        artist = prevArtist,
                        track = prevTitle,
                        album = prev.album,
                        timestampSec = prevStartedAt,
                        durationMs = prev.durationMs ?: 0L,
                    )
                }.onFailure { error ->
                    android.util.Log.e("MusicPlaybackService", "Deferred scrobble failed", error)
                }
            }
        }

        detectedKey = key
        pendingPreviousTrack = if (isEpisode) null else track
        pendingPreviousStartedAt = System.currentTimeMillis() / 1000
        nowPlayingAnnouncedKey = ""
        scrobbleRepository.resetNowPlaying()
        accumulatedMs = 0
        lastPositionMs = 0
        retryCount = 0
        startedAtEpochSec = System.currentTimeMillis() / 1000
        submissionAttempted = false

        if (state.isPlaying) {
            announceNowPlaying(state)
        }
    }

internal fun MusicPlaybackService.announceNowPlaying(state: MusicPlayerState) {
        val track = state.current ?: return
        if (track.mediaType != com.lastwave.app.playback.MediaType.SONG ||
            !track.showId.isNullOrBlank() ||
            track.artist.equals("Podcast", ignoreCase = true)
        ) return
        if (!state.isPlaying || !settings.submitNowPlaying) return
        // One announcement in flight at a time: during a rate-limit cooldown
        // each write can wait seconds on the shared write mutex — without this
        // guard the 1s detector loop would stack duplicate announcements that
        // all fire once the cooldown clears.
        if (nowPlayingInFlight) return
        val (cleanTitle, cleanArtist) = cleanTrackMetadata(track.title, track.artist)
        val key = "${cleanArtist.lowercase()}|${cleanTitle.lowercase()}"
        nowPlayingAnnouncedKey = key
        nowPlayingInFlight = true
        scope.launch(Dispatchers.IO) {
            try {
                val result = scrobbleRepository.updateNowPlaying(cleanArtist, cleanTitle, track.album)
                when {
                    result is ScrobbleRepository.Result.Success -> Unit
                    result is ScrobbleRepository.Result.Failed && result.retryable -> {
                        // Transient (rate limit / network): clear the announced key so
                        // the 1s detector loop re-attempts once the rate shield
                        // clears, instead of leaving Now Playing silently dead for
                        // the rest of the track.
                        if (nowPlayingAnnouncedKey == key) nowPlayingAnnouncedKey = ""
                    }
                    else -> Unit
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // A throw here used to escape via try/finally with no catch
                // and (before the scope handler existed) kill the process.

                android.util.Log.e("MusicPlaybackService", "updateNowPlaying failed", e)
            } finally {
                nowPlayingInFlight = false
            }
        }
    }

internal fun MusicPlaybackService.startDetector() {
        detectorJob?.cancel()
        detectorJob = scope.launch {
            var wasPlaying = false
            while (true) {
                delay(1_000)
                val state = musicPlayer.state.value
                val track = state.current

                // Nothing to count while paused or idle: wait for playback
                // instead of waking (and running the metadata regexes) every second.
                if (track == null || !state.isPlaying) {
                    wasPlaying = false
                    musicPlayer.state.first { it.isPlaying && it.current != null }
                    continue
                }

                if (track.mediaType != com.lastwave.app.playback.MediaType.SONG ||
                    !track.showId.isNullOrBlank() ||
                    track.artist.equals("Podcast", ignoreCase = true)
                ) {
                    // Podcast episodes are never scrobbled. The detector still
                    // has to keep its position bookkeeping in sync so the
                    // timer below does not count stale seconds. The scrobble
                    // latch stays untouched: the next song must be able to
                    // scrobble normally.
                    wasPlaying = true
                    lastPositionMs = state.positionMs
                    accumulatedMs = 0L
                    continue
                }

                val (cleanTitle, cleanArtist) = cleanTrackMetadata(track.title, track.artist)
                val key = "${cleanArtist.lowercase()}|${cleanTitle.lowercase()}"

                // Announce Now Playing when transitioning to playing or if not yet announced
                if (!wasPlaying || key != nowPlayingAnnouncedKey) {
                    announceNowPlaying(state)
                }
                wasPlaying = true

                // Check for track replay / restart
                if (state.positionMs in 1..4_000 && lastPositionMs > 20_000L && accumulatedMs > 15_000L) {
                    accumulatedMs = 0L
                    startedAtEpochSec = System.currentTimeMillis() / 1000
                    submissionAttempted = false
                    retryCount = 0
                    nowPlayingAnnouncedKey = ""
                    scrobbleRepository.resetNowPlaying()
                    announceNowPlaying(state)
                }
                accumulatedMs += listeningProgressIncrement(lastPositionMs, state.positionMs)
                lastPositionMs = state.positionMs

                if (submissionAttempted) continue

                if (accumulatedMs < QUALIFIED_LISTEN_MS) continue

                submissionAttempted = true
                val submittedStartedAt = startedAtEpochSec
                scope.launch(Dispatchers.IO) {
                    runCatching {
                        when (val result = scrobbleRepository.scrobble(
                            artist = cleanArtist,
                            track = cleanTitle,
                            album = track.album,
                            timestampSec = submittedStartedAt,
                            durationMs = state.durationMs.takeIf { it > 0L } ?: track.durationMs ?: 0L,
                        )) {
                            ScrobbleRepository.Result.Success -> {
                                val current = musicPlayer.state.value
                                if (settings.submitNowPlaying && current.isPlaying &&
                                    current.current == track && startedAtEpochSec == submittedStartedAt
                                ) {
                                    scrobbleRepository.updateNowPlaying(cleanArtist, cleanTitle, track.album)
                                }
                            }
                            ScrobbleRepository.Result.NoSessionKey -> Unit
                            is ScrobbleRepository.Result.Failed -> {
                                if (result.retryable && retryCount < 3 && startedAtEpochSec == submittedStartedAt) {
                                    retryCount++
                                    submissionAttempted = false
                                }
                            }
                        }
                    }.onFailure { error ->
                        android.util.Log.e("MusicPlaybackService", "Scrobble submission crashed", error)
                    }
                }
            }
        }
    }

@OptIn(UnstableApi::class)
internal fun MusicPlaybackService.publishSystemState(state: MusicPlayerState) {
        val track = state.current
        prepareColorOsLyrics(state)
        // Transport-control target is cheap and must stay fresh every emission.
        val active = ActiveMediaSessionHolder.controller
        val otherAppIsPlaying = active?.packageName != packageName &&
            active?.playbackState?.state == PlatformPlaybackState.STATE_PLAYING
        if (track != null && (state.isPlaying || active == null || !otherAppIsPlaying)) {
            ActiveMediaSessionHolder.controller = ownController
        }

        // Legacy stock-Android broadcasts KWGT/Tasker/Zooper-style widgets
        // still listen for. Sent even when the OEM media stack is broken
        // (session == null) so the fallback path keeps working.
        broadcastLegacyState(state)
        // Either session may be missing on a broken OEM stack; publish to
        // whichever survived instead of letting one null gate the other.
        val media3Session = mediaLibrarySession
        val isLiked = track != null && trackLikeController.isLiked(track)
        val inCar = isCarMode()
        if (inCar && carLyricsOn && track != null) loadCarLyrics(track, state.durationMs)
        val carSubtitle = if (inCar && track != null) {
            carSubtitle(
                artist = track.artist,
                badge = qualityBadgeLabel(state),
                lyric = if (carLyricsOn) lyricLineAt(carLyricsLines, state.positionMs) else null,
            )
        } else null
        val signature = buildString {
            append(track?.title).append('|')
            append(track?.artist).append('|')
            append(track?.album).append('|')
            append(state.durationMs).append('|')
            append(state.isPlaying).append('|')
            append(state.isBuffering).append('|')
            append(musicPlayer.isPlaybackFocusSuppressed).append('|')
            append(state.shuffleEnabled).append('|')
            append(state.repeatMode).append('|')
            append(state.isCasting).append('|')
            append(state.appVolume).append('|')
            append(artworkUrl).append('|')
            append(artworkBitmap != null).append('|')
            append(isLiked).append('|')
            append(inCar).append('|')
            append(carLyricsOn).append('|')
            append(carSubtitle).append('|')
            append(state.queue.hashCode()).append('|')
            append(state.currentIndex).append('|')
            append(state.speed).append('|')
            append(state.pitch).append('|')
            append(state.error)
            if (!state.isPlaying) append("|pos=").append(state.positionMs)
        }
        if (signature == systemStateSignature) return
        systemStateSignature = signature

        runCatching {
            updateLegacyMediaSessionVolumeRouting(state.isCasting, state.appVolume)
            legacyMediaSession?.let { legacySession ->
                publishLegacyMediaSession(legacySession, state, isLiked, inCar, carSubtitle)
            }
            if (media3Session != null) {
                sessionPlayer?.publish()
                val buttons = buildList {
                    if (track != null) {
                        for (ca in NotificationRepeatAction.buildCustomLayout(isLiked, state.repeatMode)) {
                            add(
                                CommandButton.Builder(CommandButton.ICON_UNDEFINED)
                                    .setSessionCommand(SessionCommand(ca.action, Bundle.EMPTY))
                                    .setDisplayName(ca.name)
                                    .setIconResId(ca.iconRes)
                                    .build(),
                            )
                        }
                    }
                    if (inCar) {
                        add(
                            CommandButton.Builder(CommandButton.ICON_UNDEFINED)
                                .setSessionCommand(SessionCommand(ACTION_LYRICS, Bundle.EMPTY))
                                .setDisplayName(if (carLyricsOn) "Lyrics on" else "Lyrics off")
                                .setIconResId(if (carLyricsOn) R.drawable.ic_auto_lyrics else R.drawable.ic_auto_lyrics_off)
                                .build(),
                        )
                    }
                }
                media3Session.setCustomLayout(buttons)
            }
        }.onFailure { error ->
            android.util.Log.w("MusicPlaybackService", "Media session publish failed", error)
        }
    }

internal suspend fun MusicPlaybackService.loadWavePlaylistShortcuts(): List<WavePlaylistShortcut> =
        withContext(Dispatchers.IO) {
            val playlists = try {
                playlistRepository.getAll()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                android.util.Log.w("MusicPlaybackService", "Wave playlist shortcuts unavailable", error)
                emptyList()
            }
            playlists
                .asSequence()
                .filter { playlist ->
                    playlist.mode != LIKED_SONGS_MODE &&
                        playlist.title.isNotBlank() &&
                        (playlist.tracks.isNotEmpty() || (playlist.remoteTrackCount ?: 0) > 0)
                }
                .sortedWith(
                    compareByDescending<SavedPlaylist> { it.isPinned }
                        .thenByDescending { it.createdAtMillis },
                )
                .take(MAX_WAVE_USER_PLAYLISTS)
                .map { playlist ->
                    WavePlaylistShortcut(
                        id = WaveWidgetActions.PLAYLIST_USER_PREFIX + playlist.id,
                        title = playlist.title.trim(),
                    )
                }
                .toList()
        }

    /**
     * The service's main collector deliberately drops ordinary playing-position
     * ticks. Watch the unfiltered stream only for a real discontinuity so a
     * seek can reset the Wave widget's extrapolation anchor without restoring
     * the high-frequency widget work that collector avoids.
     */
internal fun MusicPlaybackService.detectWaveSeek(state: MusicPlayerState) {
        val nowMs = SystemClock.elapsedRealtime()
        val previous = lastWaveObservedState
        if (
            previous != null &&
            previous.current == state.current &&
            previous.current != null &&
            previous.isPlaying &&
            state.isPlaying
        ) {
            val elapsedMs = (nowMs - lastWaveObservedAtMs).coerceAtLeast(0L)
            val expectedAdvanceMs = (elapsedMs * previous.speed.coerceAtLeast(0f)).toLong()
            val actualAdvanceMs = state.positionMs - previous.positionMs
            if (abs(actualAdvanceMs - expectedAdvanceMs) >= WAVE_SEEK_DISCONTINUITY_MS) {
                // Republish on every device, not just ColorOS: seeking while
                // playing never reaches publishSystemState through the main
                // collector (position-only suppression), leaving the platform
                // session's position base stale by the seek delta.
                systemStateSignature = ""
                publishSystemState(state)
                publishWaveWidget(state, force = true)
            }
        }
        lastWaveObservedState = state
        lastWaveObservedAtMs = nowMs
    }

internal fun MusicPlaybackService.publishWaveWidget(state: MusicPlayerState, force: Boolean = false) {
        val track = state.current
        val isLiked = track?.let(trackLikeController::isLiked) == true
        val shortcuts = wavePlaylistShortcuts
        val resolvedArtworkUri = artworkUrl ?: track?.artworkUrl
        val bitmap = artworkBitmap
        val signature = buildString {
            append(track).append('|')
            append(state.queue.hashCode()).append('|')
            append(state.currentIndex).append('|')
            append(state.isPlaying).append('|')
            append(state.positionMs).append('|')
            append(state.durationMs).append('|')
            append(state.shuffleEnabled).append('|')
            append(state.repeatMode).append('|')
            append(isLiked).append('|')
            append(resolvedArtworkUri).append('|')
            append(bitmap?.let { System.identityHashCode(it) } ?: 0).append('|')
            append(shortcuts.hashCode())
        }
        if (!force && signature == waveWidgetSignature) return
        waveWidgetSignature = signature
        scope.launch {
            WaveWidgetUpdater.publish(
                context = this@publishWaveWidget,
                playerState = state,
                isLiked = isLiked,
                artworkUri = resolvedArtworkUri,
                bitmap = bitmap,
                playlists = shortcuts,
            )
        }
    }
