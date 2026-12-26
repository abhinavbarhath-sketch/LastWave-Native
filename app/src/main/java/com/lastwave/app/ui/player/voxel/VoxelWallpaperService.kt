package com.lastwave.app.ui.player.voxel

import android.app.KeyguardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import com.lastwave.app.playback.rhythm.FluidRhythmEngine
import kotlin.math.max

/**
 * Android Live Wallpaper service for Home & Lock Screen rendering of the active
 * VoxelWall scene. Honors [VoxelLockScreenMode] (`MIRROR`, `ENERGY_SAVER`, `PAUSE`),
 * system battery saver ([PowerManager.isPowerSaveMode]), and real-time audio bands.
 */
class VoxelWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = VoxelEngine()

    private inner class VoxelEngine : Engine() {
        private val handler = Handler(Looper.getMainLooper())
        private val renderer = VoxelSceneRenderer()
        private var visible = false
        private var elapsedSeconds = 0.0
        private var lastTickMs = 0L

        private val drawRunnable = object : Runnable {
            override fun run() {
                if (!visible) return
                val st = VoxelStudioStore.state.value
                val keyguardLocked = runCatching {
                    (getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)?.isKeyguardLocked == true
                }.getOrDefault(false)
                val powerSaver = st.autoBatterySaver && runCatching {
                    (getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true
                }.getOrDefault(false)

                if (keyguardLocked && st.lockScreenMode == VoxelLockScreenMode.PAUSE) {
                    handler.postDelayed(this, 400L)
                    return
                }

                val forceEco = powerSaver || (keyguardLocked && st.lockScreenMode == VoxelLockScreenMode.ENERGY_SAVER)
                val now = SystemClock.uptimeMillis()
                val dtSec = if (lastTickMs == 0L) 0.016f else ((now - lastTickMs) / 1000f).coerceIn(0.001f, 0.1f)
                lastTickMs = now

                if (st.isPlaying) {
                    FluidRhythmEngine.tick(dtSec, true)
                }
                elapsedSeconds += dtSec * if (st.isPlaying) 1.0 else 0.35

                val holder = surfaceHolder
                val canvas = runCatching { holder.lockCanvas() }.getOrNull()
                if (canvas != null) {
                    try {
                        val audio = VoxelAudioFrame(
                            bass = if (st.isPlaying) max(FluidRhythmEngine.bassEnergy, FluidRhythmEngine.currentRhythmValue * 0.85f) else 0.18f,
                            mid = if (st.isPlaying) max(FluidRhythmEngine.vocalEnergy, FluidRhythmEngine.currentRhythmValue * 0.65f) else 0.14f,
                            kick = if (st.isPlaying) FluidRhythmEngine.kickPulse else 0f,
                            energy = if (st.isPlaying) max(FluidRhythmEngine.overallEnergy, FluidRhythmEngine.currentRhythmValue) else 0.15f,
                        )
                        renderer.draw(
                            canvas = canvas,
                            width = canvas.width,
                            height = canvas.height,
                            scene = st.scene,
                            palette = st.effectivePalette(),
                            reactivity = st.reactivity,
                            audio = audio,
                            timeSeconds = elapsedSeconds,
                            forceEnergySaver = forceEco,
                        )
                    } finally {
                        runCatching { holder.unlockCanvasAndPost(canvas) }
                    }
                }

                val delayMs = if (st.reactivity.energySaver || forceEco) 50L else 16L
                handler.postDelayed(this, delayMs)
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder?) {
            super.onCreate(surfaceHolder)
            VoxelStudioStore.init(applicationContext)
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            FluidRhythmEngine.setSourceEnabled("voxel_wallpaper", visible)
            handler.removeCallbacks(drawRunnable)
            if (visible) {
                lastTickMs = 0L
                handler.post(drawRunnable)
            }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder?) {
            visible = false
            FluidRhythmEngine.setSourceEnabled("voxel_wallpaper", false)
            handler.removeCallbacks(drawRunnable)
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            visible = false
            FluidRhythmEngine.setSourceEnabled("voxel_wallpaper", false)
            handler.removeCallbacks(drawRunnable)
            super.onDestroy()
        }
    }
}
