package com.lastwave.app.playback

import com.lastwave.app.data.local.ExtraUiConfig
import com.lastwave.app.data.local.PlayerActionSlot

enum class ActionSurface(val maxCustomActions: Int) {
    NOW_PLAYING(6),
    MEDIA_NOTIFICATION(5),
    LOCKSCREEN(6),
    ANDROID_AUTO(ExtraUiConfig.ANDROID_AUTO_MAX_CUSTOM_SLOTS),
}

/**
 * Maps the Unified 6-Button Action Slot Picker (Track B.5) onto each playback
 * surface, gracefully respecting surface limits (e.g. Android Auto max 4).
 */
object ActionSlotMapper {
    fun resolveSlots(
        config: ExtraUiConfig,
        surface: ActionSurface,
    ): List<PlayerActionSlot> {
        val base = if (config.actionSlotsEnabled) {
            config.actionSlots
        } else {
            ExtraUiConfig.DEFAULT_ACTION_SLOTS
        }
        return base.distinct().take(surface.maxCustomActions)
    }
}
