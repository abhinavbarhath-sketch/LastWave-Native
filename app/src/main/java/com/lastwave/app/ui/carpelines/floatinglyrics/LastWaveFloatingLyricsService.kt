package com.lastwave.app.ui.carpelines.floatinglyrics

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import androidx.core.app.NotificationCompat
import com.lastwave.app.MainShellActivity
import com.lastwave.app.R
import com.lastwave.app.data.lyrics.LyricLine
import com.lastwave.app.data.lyrics.LyricsRepository
import com.lastwave.app.data.lyrics.LyricsResult
import com.lastwave.app.playback.MusicPlayer
import com.lastwave.app.ui.carpelines.lyrics.LyricsOffsetStore
import com.lastwave.app.ui.projectm.ProjectMBridge
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Hosts CarpeLines' real [FloatingLyricsOverlay] (GPL-3.0) inside LastWave as an
 * Android 14+ `specialUse` foreground service. Fetches & tracks lyrics directly
 * from [MusicPlayer] + [LyricsRepository] so it stays live even when FullPlayer
 * is closed or another app is in the foreground.
 */
@AndroidEntryPoint
class LastWaveFloatingLyricsService : Service() {

    @Inject
    lateinit var musicPlayer: MusicPlayer

    @Inject
    lateinit var lyricsRepository: LyricsRepository

    private var overlay: FloatingLyricsOverlay? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var currentLines: List<LyricLine> = emptyList()

    @Volatile
    private var currentTrackOffsetMs: Int = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ProjectMBridge.init(this)
        if (!Settings.canDrawOverlays(this)) {
            ProjectMBridge.setFloatingLyricsRunning(false)
            stopSelf()
            return
        }
        startForegroundCompat()

        val window = FloatingLyricsOverlay(
            context = this,
            onOpenLyrics = {
                val intent = Intent(this, MainShellActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                runCatching { startActivity(intent) }
            },
            onPrevious = { runCatching { musicPlayer.previous() } },
            onPlayPause = { runCatching { musicPlayer.togglePlayPause() } },
            onNext = { runCatching { musicPlayer.next() } },
            onClose = { stopSelf() },
        )
        overlay = window
        window.show()
        ProjectMBridge.setFloatingLyricsRunning(true)

        // Track changes: resolve lyrics independently so overlay keeps working outside FullPlayer.
        serviceScope.launch {
            musicPlayer.state
                .distinctUntilChangedBy { "${it.current?.videoId}|${it.current?.title}|${it.current?.artist}" }
                .collectLatest { st ->
                    val track = st.current
                    if (track == null) {
                        currentLines = emptyList()
                        window.update("LastWave", "", false)
                        return@collectLatest
                    }
                    val key = LyricsOffsetStore.trackKey(track.title, track.artist)
                    currentTrackOffsetMs = runCatching {
                        LyricsOffsetStore.offset(this@LastWaveFloatingLyricsService, key).first()
                    }.getOrDefault(0)
                    window.update(track.title, track.artist, st.isPlaying)
                    val fetched = runCatching {
                        lyricsRepository.getLyrics(
                            title = track.title,
                            artist = track.artist,
                            album = track.album,
                            durationSeconds = track.durationMs?.let { (it / 1000L).toInt().coerceAtLeast(0) },
                            videoId = track.videoId,
                        )
                    }.getOrNull()
                    currentLines = (fetched as? LyricsResult.Success)?.lines.orEmpty()
                    ProjectMBridge.updateNowPlaying(
                        title = track.title,
                        artist = track.artist,
                        album = track.album.orEmpty(),
                        artworkUrl = track.artworkUrl,
                        isPlaying = st.isPlaying,
                    )
                }
        }

        // Progress ticks: update active line & playback state in real time.
        serviceScope.launch {
            musicPlayer.progressState.collectLatest { progress ->
                val track = musicPlayer.state.value.current ?: return@collectLatest
                val playing = musicPlayer.state.value.isPlaying
                val lines = currentLines
                if (lines.isEmpty()) {
                    val fallback = ProjectMBridge.state.value.activeLyricLine.ifBlank { track.title }
                    val sub = ProjectMBridge.state.value.secondaryLyricLine.ifBlank { track.artist }
                    window.update(fallback, sub, playing)
                } else {
                    val pos = progress.positionMs + currentTrackOffsetMs
                    val idx = lines.indexOfLast { it.timeMs <= pos }.coerceAtLeast(0)
                    val cur = lines.getOrNull(idx)?.text.orEmpty()
                    val next = lines.getOrNull(idx + 1)?.text.orEmpty()
                    window.update(cur.ifBlank { track.title }, next.ifBlank { track.artist }, playing)
                    ProjectMBridge.updateLyrics(lines, cur, next)
                }
            }
        }

        // Live album-art tint synced from FullPlayer / ProjectMBridge.
        serviceScope.launch {
            ProjectMBridge.state.collectLatest { st ->
                val primaryAccent = st.albumPrimaryArgb
                val containerBg = st.albumContainerArgb
                if (primaryAccent != null && containerBg != null) {
                    window.applyColors(
                        FloatingLyricsColors(
                            container = containerBg,
                            textPrimary = Color.WHITE,
                            textSecondary = Color.argb(190, 235, 235, 245),
                            accent = primaryAccent,
                        ),
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        overlay?.hide()
        overlay = null
        ProjectMBridge.setFloatingLyricsRunning(false)
        super.onDestroy()
    }

    private fun startForegroundCompat() {
        val channelId = "carpelines_floating_lyrics"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel(channelId, "Floating Lyrics", NotificationManager.IMPORTANCE_LOW),
            )
        }
        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Floating Lyrics")
            .setContentText("Showing synced lyrics above other apps")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        startForeground(NOTIFICATION_ID, notification)
    }

    companion object {
        private const val NOTIFICATION_ID = 44102

        fun start(context: Context): Boolean {
            if (!Settings.canDrawOverlays(context)) return false
            val intent = Intent(context, LastWaveFloatingLyricsService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
            return true
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, LastWaveFloatingLyricsService::class.java))
        }
    }
}
