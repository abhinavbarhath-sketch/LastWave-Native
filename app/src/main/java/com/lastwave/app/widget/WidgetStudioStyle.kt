package com.lastwave.app.widget

import com.lastwave.app.data.local.ExtraUiConfig
import com.lastwave.app.data.local.WidgetFontStyle
import com.lastwave.app.data.local.WidgetIconStyle
import com.lastwave.app.data.local.WidgetLayoutPreset
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val studioJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    coerceInputValues = true
}

/**
 * Portable JSON style profile for Home Screen Widget Studio (Track B.1).
 * Supports clipboard export/import with strict clamping.
 */
@Serializable
data class WidgetStudioStyle(
    val opacity: Float = 0.92f,
    val blurTint: Boolean = true,
    val cornerRadiusDp: Int = 24,
    val fontStyle: WidgetFontStyle = WidgetFontStyle.SYSTEM,
    val fontWeightBold: Boolean = false,
    val shadowDepth: Float = 0.4f,
    val iconStyle: WidgetIconStyle = WidgetIconStyle.FILLED,
    val layoutPreset: WidgetLayoutPreset = WidgetLayoutPreset.DEFAULT_4X2,
) {
    fun clamped(): WidgetStudioStyle = copy(
        opacity = opacity.coerceIn(0.1f, 1.0f),
        cornerRadiusDp = cornerRadiusDp.coerceIn(0, 36),
        shadowDepth = shadowDepth.coerceIn(0.0f, 1.0f),
    )

    fun toClipboardJson(): String = studioJson.encodeToString(clamped())

    fun applyTo(config: ExtraUiConfig): ExtraUiConfig = config.copy(
        widgetOpacity = opacity.coerceIn(0.1f, 1.0f),
        widgetBlurTint = blurTint,
        widgetCornerRadiusDp = cornerRadiusDp.coerceIn(0, 36),
        widgetFontStyle = fontStyle,
        widgetFontWeightBold = fontWeightBold,
        widgetShadowDepth = shadowDepth.coerceIn(0.0f, 1.0f),
        widgetIconStyle = iconStyle,
        widgetLayoutPreset = layoutPreset,
    )

    companion object {
        fun fromConfig(config: ExtraUiConfig): WidgetStudioStyle = WidgetStudioStyle(
            opacity = config.widgetOpacity,
            blurTint = config.widgetBlurTint,
            cornerRadiusDp = config.widgetCornerRadiusDp,
            fontStyle = config.widgetFontStyle,
            fontWeightBold = config.widgetFontWeightBold,
            shadowDepth = config.widgetShadowDepth,
            iconStyle = config.widgetIconStyle,
            layoutPreset = config.widgetLayoutPreset,
        ).clamped()

        fun fromClipboardJson(raw: String?): WidgetStudioStyle? {
            if (raw.isNullOrBlank()) return null
            return runCatching {
                studioJson.decodeFromString<WidgetStudioStyle>(raw.trim()).clamped()
            }.getOrNull()
        }
    }
}
