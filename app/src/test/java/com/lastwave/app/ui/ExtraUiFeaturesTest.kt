package com.lastwave.app.ui

import com.google.common.truth.Truth.assertThat
import com.lastwave.app.data.local.ExtraUiConfig
import com.lastwave.app.data.local.PlayerActionSlot
import com.lastwave.app.data.local.WidgetLayoutPreset
import com.lastwave.app.playback.ActionSlotMapper
import com.lastwave.app.playback.ActionSurface
import com.lastwave.app.ui.common.trackRowContentAlpha
import com.lastwave.app.ui.feed.FavoritePlaylistsOrderer
import com.lastwave.app.ui.feed.PinnedPlaylistItem
import com.lastwave.app.widget.WidgetStudioStyle
import org.junit.Test

class ExtraUiFeaturesTest {

    @Test
    fun `favoritePlaylistsOrderer places pinned ids first in configured order`() {
        val all = listOf(
            PinnedPlaylistItem("p1", "Chill", "", null),
            PinnedPlaylistItem("p2", "Workout", "", null),
            PinnedPlaylistItem("p3", "Focus", "", null),
        )
        val ordered = FavoritePlaylistsOrderer.orderPinnedFirst(all, listOf("p3", "p1"))
        assertThat(ordered.map { it.id }).containsExactly("p3", "p1", "p2").inOrder()
    }

    @Test
    fun `widgetStudioStyle clipboard json round-trips and clamps invalid values`() {
        val style = WidgetStudioStyle(
            opacity = 0.85f,
            cornerRadiusDp = 28,
            layoutPreset = WidgetLayoutPreset.COVER_SCREEN,
        )
        val json = style.toClipboardJson()
        val parsed = WidgetStudioStyle.fromClipboardJson(json)
        assertThat(parsed).isEqualTo(style)

        val clamped = WidgetStudioStyle.fromClipboardJson("""{"opacity":5.0,"cornerRadiusDp":100}""")
        assertThat(clamped?.opacity).isEqualTo(1.0f)
        assertThat(clamped?.cornerRadiusDp).isEqualTo(36)
    }

    @Test
    fun `actionSlotMapper enforces Android Auto 4-slot cap and Now Playing 6-slot cap`() {
        val cfg = ExtraUiConfig(
            actionSlotsEnabled = true,
            actionSlots = listOf(
                PlayerActionSlot.LIKE,
                PlayerActionSlot.RATING,
                PlayerActionSlot.LYRICS,
                PlayerActionSlot.QUEUE,
                PlayerActionSlot.ADD_TO_PLAYLIST,
                PlayerActionSlot.EQ,
            ),
        )
        assertThat(ActionSlotMapper.resolveSlots(cfg, ActionSurface.NOW_PLAYING)).hasSize(6)
        assertThat(ActionSlotMapper.resolveSlots(cfg, ActionSurface.ANDROID_AUTO)).hasSize(4)
    }

    @Test
    fun `trackRowContentAlpha dims played and unavailable tracks when enabled`() {
        val cfg = ExtraUiConfig(dimPlayedQueueItems = true, dimUnavailableTracks = true)
        assertThat(trackRowContentAlpha(cfg, isPlayedQueueItem = false, isUnavailable = false)).isEqualTo(1f)
        assertThat(trackRowContentAlpha(cfg, isPlayedQueueItem = true, isUnavailable = false)).isLessThan(1f)
        assertThat(trackRowContentAlpha(cfg, isPlayedQueueItem = false, isUnavailable = true)).isLessThan(0.5f)
    }
}
