package com.lastwave.app.ui.carpelines.lyrics

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.Color
import androidx.core.net.toUri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.palette.graphics.Palette

/** Isolated DataStore for ported CarpeLines (GPL-3.0) lyrics display & offset preferences. */
internal val Context.carpeLinesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "carpelines_lyrics_prefs",
)

internal const val DEFAULT_LYRICS_FONT_SIZE_SP = 24f
internal const val DEFAULT_LYRICS_DUET_LAYOUT_ENABLED = true
internal const val DEFAULT_SHOW_LYRICS_BACKGROUND_VOCALS = true

internal val LYRICS_FONT_SIZE_SP_KEY = floatPreferencesKey("lyrics_font_size_sp")
internal val LYRICS_DUET_LAYOUT_KEY = booleanPreferencesKey("lyrics_duet_layout_enabled")
internal val SHOW_LYRICS_BACKGROUND_VOCALS_KEY = booleanPreferencesKey("show_lyrics_background_vocals")

internal fun sanitizeLyricsFontSize(value: Float): Float = value.coerceIn(14f, 44f)

internal fun decodeArtworkBitmap(context: Context, rawUri: String): Bitmap? = runCatching {
    val uri = rawUri.toUri()
    if (uri.scheme != "content" && uri.scheme != "file") return@runCatching null
    context.contentResolver.openInputStream(uri)?.use(BitmapFactory::decodeStream)
}.getOrNull()

internal fun extractSeedColor(bitmap: Bitmap): Color = runCatching {
    val palette = Palette.from(bitmap).clearFilters().maximumColorCount(16).generate()
    val rgb = palette.vibrantSwatch?.rgb
        ?: palette.dominantSwatch?.rgb
        ?: palette.mutedSwatch?.rgb
        ?: 0xFF6C4FF5.toInt()
    Color(rgb)
}.getOrElse { Color(0xFF6C4FF5) }
