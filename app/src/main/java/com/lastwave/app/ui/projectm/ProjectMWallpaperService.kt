package com.lastwave.app.ui.projectm

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.os.Handler
import android.os.HandlerThread
import android.service.wallpaper.WallpaperService
import android.util.Log
import android.view.SurfaceHolder
import nl.neerdael.projectm.core.ProjectMJNI

/**
 * Real OpenGL ES 3.0 Live Wallpaper running libprojectM (johnneerdael/ProjectM-Android, LGPL-2.1)
 * on its own dedicated GL thread. Fed straight from LastWave's live PCM stream via [ProjectMBridge].
 */
class ProjectMWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = ProjectMEngine()

    private inner class ProjectMEngine : Engine() {
        private var glThread: HandlerThread? = null
        private var glHandler: Handler? = null
        private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
        private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
        private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
        private var visible = false
        private var glReady = false
        private var surfaceW = 0
        private var surfaceH = 0

        private val frameRunnable = object : Runnable {
            override fun run() {
                if (!visible || !glReady || eglSurface == EGL14.EGL_NO_SURFACE) return
                runCatching {
                    ProjectMJNI.onDrawFrame()
                    EGL14.eglSwapBuffers(eglDisplay, eglSurface)
                }
                val delayMs = if (ProjectMBridge.state.value.frameDivisor > 1) 33L else 16L
                glHandler?.postDelayed(this, delayMs)
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder?) {
            super.onCreate(surfaceHolder)
            ProjectMBridge.init(applicationContext)
            val thread = HandlerThread("ProjectMWallpaperGL").apply { start() }
            glThread = thread
            glHandler = Handler(thread.looper)
        }

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            ProjectMBridge.setSurfaceActive("projectm_wallpaper", true)
            glHandler?.post {
                initEgl(holder)
                if (glReady) {
                    ProjectMJNI.onSurfaceCreated()
                }
            }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            surfaceW = width
            surfaceH = height
            glHandler?.post {
                if (glReady && width > 0 && height > 0) {
                    ProjectMJNI.onSurfaceChanged(width, height)
                    if (visible) {
                        glHandler?.removeCallbacks(frameRunnable)
                        glHandler?.post(frameRunnable)
                    }
                }
            }
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            ProjectMBridge.setSurfaceActive("projectm_wallpaper", visible)
            glHandler?.removeCallbacks(frameRunnable)
            if (visible) {
                glHandler?.post(frameRunnable)
            }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            visible = false
            ProjectMBridge.setSurfaceActive("projectm_wallpaper", false)
            glHandler?.removeCallbacks(frameRunnable)
            val latch = java.util.concurrent.CountDownLatch(1)
            glHandler?.post {
                releaseEgl()
                latch.countDown()
            }
            runCatching { latch.await(800, java.util.concurrent.TimeUnit.MILLISECONDS) }
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            visible = false
            ProjectMBridge.setSurfaceActive("projectm_wallpaper", false)
            glHandler?.removeCallbacksAndMessages(null)
            glThread?.quitSafely()
            glThread = null
            glHandler = null
            super.onDestroy()
        }

        private fun initEgl(holder: SurfaceHolder) {
            releaseEgl()
            val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (display == EGL14.EGL_NO_DISPLAY) return
            val version = IntArray(2)
            if (!EGL14.eglInitialize(display, version, 0, version, 1)) return

            val configAttribs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, 0x00000040, // EGL_OPENGL_ES3_BIT_KHR
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 0,
                EGL14.EGL_DEPTH_SIZE, 0,
                EGL14.EGL_STENCIL_SIZE, 0,
                EGL14.EGL_NONE,
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            if (!EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, numConfigs, 0) || numConfigs[0] == 0) {
                Log.w("ProjectMWallpaper", "No ES 3.0 EGLConfig available")
                return
            }
            val cfg = configs[0] ?: return
            val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
            val context = EGL14.eglCreateContext(display, cfg, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
            if (context == EGL14.EGL_NO_CONTEXT) return

            val surface = EGL14.eglCreateWindowSurface(display, cfg, holder.surface, intArrayOf(EGL14.EGL_NONE), 0)
            if (surface == EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroyContext(display, context)
                return
            }
            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) {
                EGL14.eglDestroySurface(display, surface)
                EGL14.eglDestroyContext(display, context)
                return
            }
            eglDisplay = display
            eglContext = context
            eglSurface = surface
            glReady = true
            if (surfaceW > 0 && surfaceH > 0) {
                ProjectMJNI.onSurfaceChanged(surfaceW, surfaceH)
            }
        }

        private fun releaseEgl() {
            if (glReady) {
                runCatching { ProjectMJNI.release() }
                glReady = false
            }
            if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, eglSurface)
                if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext)
                EGL14.eglTerminate(eglDisplay)
            }
            eglSurface = EGL14.EGL_NO_SURFACE
            eglContext = EGL14.EGL_NO_CONTEXT
            eglDisplay = EGL14.EGL_NO_DISPLAY
        }
    }
}
