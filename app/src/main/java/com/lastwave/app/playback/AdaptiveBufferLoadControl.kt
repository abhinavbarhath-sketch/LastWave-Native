package com.lastwave.app.playback

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.Allocator
import androidx.media3.exoplayer.upstream.DefaultAllocator
import java.util.concurrent.atomic.AtomicReference

/**
 * Resilient adaptive [LoadControl] that delegates allocation & target-byte
 * bookkeeping to Media3's [DefaultLoadControl] while dynamically adjusting
 * playback/rebuffer/min-buffer thresholds based on the live [ResilientBufferProfile].
 *
 * All reads are lock-free ([AtomicReference]) so Media3's playback thread never
 * blocks on network or UI work.
 */
@UnstableApi
internal class AdaptiveBufferLoadControl(
    initialProfile: ResilientBufferProfile = AdaptiveProfileSelector.bufferProfileFor(
        AdaptiveNetworkProfile.UNMETERED_FAST,
    ),
) : LoadControl {

    private val allocator = DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE)
    private val delegate = DefaultLoadControl.Builder()
        .setAllocator(allocator)
        .setBufferDurationsMs(
            initialProfile.minBufferMs,
            initialProfile.maxBufferMs,
            initialProfile.bufferForPlaybackMs,
            initialProfile.bufferForPlaybackAfterRebufferMs,
        )
        .setPrioritizeTimeOverSizeThresholds(true)
        .setBackBuffer(15_000, true)
        .build()

    private val currentProfile = AtomicReference(initialProfile)

    fun updateProfile(profile: ResilientBufferProfile) {
        currentProfile.set(profile)
    }

    fun activeProfile(): ResilientBufferProfile = currentProfile.get()

    override fun onPrepared() = delegate.onPrepared()

    override fun onTracksSelected(
        renderers: Array<out Renderer>,
        trackGroups: TrackGroupArray,
        trackSelections: Array<out ExoTrackSelection>,
    ) = delegate.onTracksSelected(renderers, trackGroups, trackSelections)

    override fun onStopped() = delegate.onStopped()

    override fun onReleased() = delegate.onReleased()

    override fun getAllocator(): Allocator = delegate.allocator

    override fun getBackBufferDurationUs(): Long = delegate.backBufferDurationUs

    override fun retainBackBufferFromKeyframe(): Boolean = delegate.retainBackBufferFromKeyframe()

    override fun shouldContinueLoading(
        playbackPositionUs: Long,
        bufferedDurationUs: Long,
        playbackSpeed: Float,
    ): Boolean {
        val profile = currentProfile.get()
        val bufferedMs = bufferedDurationUs / 1_000L
        val normalizedSpeed = playbackSpeed.coerceAtLeast(1.0f)
        val minEffectiveMs = (profile.minBufferMs * normalizedSpeed).toLong()
        val maxEffectiveMs = (profile.maxBufferMs * normalizedSpeed).toLong()
        return when {
            bufferedMs < minEffectiveMs -> true
            bufferedMs >= maxEffectiveMs -> false
            else -> delegate.shouldContinueLoading(playbackPositionUs, bufferedDurationUs, playbackSpeed)
        }
    }

    override fun shouldStartPlayback(
        bufferedDurationUs: Long,
        playbackSpeed: Float,
        rebuffering: Boolean,
        targetLiveOffsetUs: Long,
    ): Boolean {
        val profile = currentProfile.get()
        val requiredMs = if (rebuffering) {
            profile.bufferForPlaybackAfterRebufferMs
        } else {
            profile.bufferForPlaybackMs
        }
        val bufferedMs = bufferedDurationUs / 1_000L
        if (bufferedMs >= requiredMs) return true
        return delegate.shouldStartPlayback(
            bufferedDurationUs,
            playbackSpeed,
            rebuffering,
            targetLiveOffsetUs,
        )
    }
}
