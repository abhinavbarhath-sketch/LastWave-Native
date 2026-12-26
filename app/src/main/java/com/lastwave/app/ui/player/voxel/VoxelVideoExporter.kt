package com.lastwave.app.ui.player.voxel

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.lastwave.app.playback.rhythm.FluidRhythmEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin

/**
 * Exports a seamless loop OR real-time live audio-reactive recording of the
 * active VoxelWall scene to MP4 via [MediaCodec] (`video/avc`) + [MediaMuxer].
 * Honors [VoxelExportConfig] (duration, 720p/1080p, output folder, live capture).
 */
object VoxelVideoExporter {

    suspend fun exportLoop(
        context: Context,
        state: VoxelStudioState,
        onProgress: (Float) -> Unit = {},
    ): Result<Uri> = withContext(Dispatchers.Default) {
        val cfg = state.exportConfig
        val width = if (cfg.highRes1080p) 1080 else 720
        val height = if (cfg.highRes1080p) 1920 else 1280
        val fps = 30
        val durationSeconds = cfg.durationSeconds.coerceIn(3, 30)
        val folderName = cfg.folderName.replace(Regex("[^a-zA-Z0-9_-]"), "").ifEmpty { "LastWave" }
        val liveCapture = cfg.recordLive && state.isPlaying

        if (liveCapture) FluidRhythmEngine.setSourceEnabled("voxel_recorder", true)
        try {
            runCatching {
                val fileName = "voxelwall_${state.scene.id}_${System.currentTimeMillis()}.mp4"
                val tempFile = File(context.cacheDir, fileName)
                val totalFrames = (fps * durationSeconds).coerceAtLeast(1)
                val bitRate = if (cfg.highRes1080p) 8_000_000 else 4_000_000
                val frameDelayMs = 1000L / fps

                val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                    setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
                    setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                }

                val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
                val muxer = MediaMuxer(tempFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                val muxerState = MuxerState()

                try {
                    codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                    val inputSurface = codec.createInputSurface()
                    codec.start()

                    val renderer = VoxelSceneRenderer()
                    val palette = state.effectivePalette()
                    val bufferInfo = MediaCodec.BufferInfo()

                    for (frameIdx in 0 until totalFrames) {
                        val progress = frameIdx.toFloat() / totalFrames
                        val t = progress * durationSeconds.toDouble()
                        val audio = if (liveCapture) {
                            FluidRhythmEngine.tick(1f / fps, true)
                            VoxelAudioFrame(
                                bass = max(FluidRhythmEngine.bassEnergy, FluidRhythmEngine.currentRhythmValue * 0.85f),
                                mid = max(FluidRhythmEngine.vocalEnergy, FluidRhythmEngine.currentRhythmValue * 0.65f),
                                kick = FluidRhythmEngine.kickPulse,
                                energy = max(FluidRhythmEngine.overallEnergy, FluidRhythmEngine.currentRhythmValue),
                            )
                        } else {
                            val beat = abs(sin(t * PI * 2.0)).toFloat()
                            VoxelAudioFrame(
                                bass = 0.25f + beat * 0.72f,
                                mid = 0.22f + abs(sin(t * PI * 1.5 + 0.6)).toFloat() * 0.58f,
                                kick = if (beat > 0.85f) (beat - 0.85f) / 0.15f else 0f,
                                energy = 0.30f + beat * 0.55f,
                            )
                        }

                        val canvas = inputSurface.lockCanvas(null)
                        try {
                            renderer.draw(
                                canvas = canvas,
                                width = width,
                                height = height,
                                scene = state.scene,
                                palette = palette,
                                reactivity = state.reactivity,
                                audio = audio,
                                timeSeconds = t,
                            )
                        } finally {
                            inputSurface.unlockCanvasAndPost(canvas)
                        }

                        drainEncoder(codec, muxer, bufferInfo, endOfStream = false, muxerState)
                        onProgress((frameIdx + 1).toFloat() / totalFrames)
                        if (liveCapture) delay(frameDelayMs)
                    }

                    codec.signalEndOfInputStream()
                    drainEncoder(codec, muxer, bufferInfo, endOfStream = true, muxerState)
                    inputSurface.release()
                } finally {
                    runCatching { codec.stop() }
                    runCatching { codec.release() }
                    if (muxerState.started && muxerState.trackIndex >= 0) {
                        runCatching { muxer.stop() }
                    }
                    runCatching { muxer.release() }
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                        put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/$folderName")
                    }
                    val resolver = context.contentResolver
                    val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                        ?: error("Could not create MediaStore entry")
                    resolver.openOutputStream(uri)?.use { out ->
                        tempFile.inputStream().use { it.copyTo(out) }
                    } ?: error("Could not open MediaStore stream")
                    tempFile.delete()
                    uri
                } else {
                    Uri.fromFile(tempFile)
                }
            }
        } finally {
            if (liveCapture) FluidRhythmEngine.setSourceEnabled("voxel_recorder", false)
        }
    }

    private class MuxerState(
        var trackIndex: Int = -1,
        var started: Boolean = false,
    )

    private fun drainEncoder(
        codec: MediaCodec,
        muxer: MediaMuxer,
        bufferInfo: MediaCodec.BufferInfo,
        endOfStream: Boolean,
        state: MuxerState,
    ) {
        while (true) {
            val index = codec.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000L else 0L)
            when {
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) break
                }
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    state.trackIndex = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                    state.started = true
                }
                index >= 0 -> {
                    val encodedData = codec.getOutputBuffer(index)
                    if (encodedData != null && bufferInfo.size > 0 && state.started && state.trackIndex >= 0 &&
                        (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                    ) {
                        encodedData.position(bufferInfo.offset)
                        encodedData.limit(bufferInfo.offset + bufferInfo.size)
                        muxer.writeSampleData(state.trackIndex, encodedData, bufferInfo)
                    }
                    codec.releaseOutputBuffer(index, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
                else -> break
            }
        }
    }
}
