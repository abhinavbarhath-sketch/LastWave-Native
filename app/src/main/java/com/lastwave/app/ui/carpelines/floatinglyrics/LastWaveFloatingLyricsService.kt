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
import com.lastwave.app.playback.MusicPlayer
import com.lastwave.app.ui.projectm.ProjectMBridge
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Hosts CarpeLines' real [FloatingLyricsOverlay] (GPL-3.0) inside LastWave as an
 * Android 14+ `specialUse` foreground service connected straight to [MusicPlayer]
 * and [ProjectMBridge].
 */
@AndroidEntryPoint
class LastWaveFloatingLyricsService : Service() {

    @Inject
    lateinit var musicPlayer: MusicPlayer

    private var overlay: FloatingLyricsOverlay? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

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

        serviceScope.launch {
            ProjectMBridge.state.collectLatest { st ->
                val line = st.activeLyricLine.ifBlank { st.trackTitle.ifBlank { "LastWave" } }
                val secondary = st.secondaryLyricLine.ifBlank { st.trackArtist }
                window.update(line, secondary, st.isPlaying)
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
