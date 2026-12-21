package com.lastwave.app.playback

import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import java.util.concurrent.atomic.AtomicReference

/**
 * Thread-safe adaptive buffer profile holder for Media3's [DefaultLoadControl].
 * Tracks the live [ResilientBufferProfile] lock-free via [AtomicReference] and
 * constructs a properly tuned [DefaultLoadControl] on player creation/rebuild.
 */
@UnstableApi
internal class AdaptiveBufferLoadControl(
    initialProfile: ResilientBufferProfile = AdaptiveProfileSelector.bufferProfileFor(
        AdaptiveNetworkProfile.UNMETERED_FAST,
    ),
) {
    private val currentProfile = AtomicReference(initialProfile)

    fun updateProfile(profile: ResilientBufferProfile) {
        currentProfile.set(profile)
    }

    fun activeProfile(): ResilientBufferProfile = currentProfile.get()

    fun buildLoadControl(): DefaultLoadControl {
        val p = currentProfile.get()
        return DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                p.minBufferMs,
                p.maxBufferMs,
                p.bufferForPlaybackMs,
                p.bufferForPlaybackAfterRebufferMs,
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .setBackBuffer(15_000, true)
            .build()
    }
}
