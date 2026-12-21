package com.lastwave.app.ui.ui

import androidx.compose.ui.graphics.Color
import com.google.common.truth.Truth.assertThat
import com.lastwave.app.ui.player.LyricsStyle
import com.lastwave.app.ui.player.VideoBackgroundPolicy
import com.lastwave.app.ui.player.VisualizerStyle
import com.lastwave.app.ui.theme.Md3SchemeBuilder
import org.junit.Test

class Group4AppearanceTweaksTest {

    @Test
    fun `neutral OLED theme uses pure black background and high-contrast text`() {
        val base = Md3SchemeBuilder.buildDarkScheme("#3366FF", amoled = false)
        val oled = Md3SchemeBuilder.applyNeutralOledTheme(base)
        assertThat(oled.background).isEqualTo(Color.Black)
        assertThat(oled.surface).isEqualTo(Color.Black)
        assertThat(oled.surfaceContainerLowest).isEqualTo(Color.Black)
        // Neutral grey elevation (R == G == B, zero color tint)
        assertThat(oled.surfaceContainer.red).isEqualTo(oled.surfaceContainer.green)
        assertThat(oled.surfaceContainer.green).isEqualTo(oled.surfaceContainer.blue)
        assertThat(oled.onBackground.red).isGreaterThan(0.9f)
    }

    @Test
    fun `video background policy falls back to static artwork on low RAM or battery saver`() {
        assertThat(
            VideoBackgroundPolicy.shouldPlayVideo(
                optInEnabled = true,
                isLowRamDevice = false,
                isBatterySaver = false,
                isForeground = true,
            ),
        ).isTrue()
        assertThat(
            VideoBackgroundPolicy.shouldPlayVideo(
                optInEnabled = true,
                isLowRamDevice = true,
                isBatterySaver = false,
                isForeground = true,
            ),
        ).isFalse()
        assertThat(
            VideoBackgroundPolicy.shouldPlayVideo(
                optInEnabled = true,
                isLowRamDevice = false,
                isBatterySaver = true,
                isForeground = true,
            ),
        ).isFalse()
    }

    @Test
    fun `extra lyrics physics and visualizer styles default safely`() {
        assertThat(LyricsStyle.fromId(null)).isEqualTo(LyricsStyle.WAVE)
        assertThat(LyricsStyle.fromId("spring_elastic")).isEqualTo(LyricsStyle.SPRING_ELASTIC)
        assertThat(LyricsStyle.fromId("silk_glide")).isEqualTo(LyricsStyle.SILK_GLIDE)
        assertThat(VisualizerStyle.fromId(null)).isEqualTo(VisualizerStyle.OFF)
    }
}
