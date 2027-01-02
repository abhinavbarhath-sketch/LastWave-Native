/*
 * Based on NetherFlow by Volodya.rua - https://github.com/volodya-rua/NetherFlow
 * GNU GPL v3 only, with additional terms (credit, name and logo): see NOTICE.
 */
package com.lastwave.app.ui.player.netherlyrics

import android.content.Context
import android.graphics.Typeface
import android.os.Build
import androidx.annotation.FontRes
import androidx.core.content.res.ResourcesCompat
import com.lastwave.app.R
import com.lastwave.app.data.local.AppFont
import com.lastwave.app.ui.player.hasNonLatinScript
import com.lastwave.app.ui.theme.BOLD_FONT_BOOST
import java.util.concurrent.ConcurrentHashMap

/** Logical font slots matching NetherFlow `raster.rs` (`KF`). */
internal enum class NfFont(
    @FontRes val resId: Int?,
    val style: Int = Typeface.BOLD,
    val skewX: Float = 0f,
    val scaleX: Float = 1f,
    val isScript: Boolean = false,
) {
    PAIR(null, Typeface.BOLD),
    MARKER(R.font.nf_kaushan_script, Typeface.BOLD, skewX = -0.08f, isScript = true),
    TYPE(R.font.space_mono_400_normal, Typeface.NORMAL),
    CRT(R.font.space_mono_700_normal, Typeface.BOLD, scaleX = 0.88f),
    ORBIT(R.font.nf_orbitron, Typeface.BOLD),
    WIDE(R.font.bricolage_grotesque, Typeface.BOLD, scaleX = 1.08f),
    UI(R.font.inter, Typeface.BOLD),
    NEON(R.font.nf_kaushan_script, Typeface.NORMAL, isScript = true),
    SCRIPT(R.font.nf_kaushan_script, Typeface.NORMAL, isScript = true),
    PIXEL(R.font.nf_press_start_2p, Typeface.NORMAL),
    GRAFFITI(R.font.nf_nosifer, Typeface.NORMAL, skewX = -0.10f),
    SERIF(R.font.playfair_display_700_italic, Typeface.ITALIC),
    DISPLAY(R.font.fraunces_800_normal, Typeface.BOLD),
    STENCIL(R.font.nf_limelight, Typeface.NORMAL, scaleX = 0.92f),
    MONO(R.font.spline_sans_mono_700_normal, Typeface.BOLD),
    TECH(R.font.space_grotesk, Typeface.BOLD),
    GARAMOND(R.font.playfair_display_600_normal, Typeface.NORMAL),
    PLAIN(R.font.google_sans_flex, Typeface.BOLD),
    BODONI(R.font.nf_abril_fatface, Typeface.NORMAL),
    ANTON(R.font.bricolage_grotesque, Typeface.BOLD, scaleX = 0.82f),
    ABRIL(R.font.nf_abril_fatface, Typeface.NORMAL),
    PIRATA(R.font.nf_pirata_one, Typeface.NORMAL),
    PLAYFAIR_I(R.font.playfair_display_700_italic, Typeface.ITALIC),
    MONOTON(R.font.nf_monoton, Typeface.NORMAL),
    ;

    companion object {
        /** Collage cut-out letterfaces matching NetherFlow `KF.cut`. */
        val CUT: List<NfFont> = listOf(
            ANTON, ABRIL, PIRATA, TYPE, STENCIL, MARKER, DISPLAY, PLAYFAIR_I, ORBIT,
        )
    }
}

/** Process-wide Typeface cache for NetherFlow looks; safely falls back for non-Latin scripts. */
internal object NetherFonts {
    private val cache = ConcurrentHashMap<Int, Typeface>()
    private val playerCache = ConcurrentHashMap<Int, Typeface>()

    /**
     * Resolves LastWave's real variable lyric typeface (Google Sans Flex display cut or the
     * user's chosen [AppFont]) for Canvas-based NetherFlow styles so Easy/2D/3D/Scroll match
     * LastWave's native Wave/Flow/Halo typography instead of falling back to system Roboto.
     */
    fun resolvePlayerTypeface(
        context: Context,
        appFont: AppFont = AppFont.GOOGLE_SANS_FLEX,
        bold: Boolean = false,
    ): Typeface {
        if (appFont == AppFont.SYSTEM) return Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        val cacheKey = (appFont.ordinal shl 1) or if (bold) 1 else 0
        return playerCache.getOrPut(cacheKey) {
            val resId = when (appFont) {
                AppFont.GOOGLE_SANS_FLEX, AppFont.LOCAL -> R.font.google_sans_flex
                AppFont.INTER -> R.font.inter
                AppFont.PLUS_JAKARTA_SANS -> R.font.plus_jakarta_sans
                AppFont.DM_SANS -> R.font.dm_sans
                AppFont.MANROPE -> R.font.manrope
                AppFont.OUTFIT -> R.font.outfit
                AppFont.SPACE_GROTESK -> R.font.space_grotesk
                AppFont.RED_HAT_DISPLAY -> R.font.red_hat_display
                AppFont.RUBIK -> R.font.rubik
                AppFont.WORK_SANS -> R.font.work_sans
                AppFont.IBM_PLEX_SANS -> R.font.ibm_plex_sans
                AppFont.MONTSERRAT -> R.font.montserrat
                AppFont.NUNITO -> R.font.nunito
                AppFont.QUICKSAND -> R.font.quicksand
                AppFont.RALEWAY -> R.font.raleway_700_normal
                AppFont.BRICOLAGE_GROTESQUE -> R.font.bricolage_grotesque
                AppFont.FRAUNCES -> R.font.fraunces_soft
                AppFont.PLAYFAIR_DISPLAY -> R.font.playfair_display_700_normal
                AppFont.SPACE_MONO -> R.font.space_mono_700_normal
                AppFont.SYSTEM -> return@getOrPut Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val builtVar = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && appFont == AppFont.GOOGLE_SANS_FLEX) {
                runCatching {
                    val weight = (760f + if (bold) BOLD_FONT_BOOST else 0f).toInt().coerceIn(400, 1000)
                    val font = android.graphics.fonts.Font.Builder(context.resources, resId)
                        .setFontVariationSettings("'wght' $weight, 'wdth' 100, 'ROND' 0, 'opsz' 40")
                        .build()
                    val family = android.graphics.fonts.FontFamily.Builder(font).build()
                    Typeface.CustomFallbackBuilder(family)
                        .setSystemFallback("sans-serif")
                        .build()
                }.getOrNull()
            } else null
            // Prefer Android resource variable-font loading so compressed/packaged resources always work.
            val loaded = builtVar ?: runCatching {
                ResourcesCompat.getFont(context, resId)?.let { Typeface.create(it, Typeface.BOLD) }
            }.getOrNull()
            loaded ?: Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
    }

    fun resolve(
        context: Context,
        slot: NfFont,
        text: String,
        usePlayerFont: Boolean = false,
        playerFallback: Typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD),
    ): Typeface {
        // Bundled Latin display fonts lack Devanagari/CJK/Arabic bold glyphs.
        if (text.hasNonLatinScript()) {
            val base = Typeface.DEFAULT
            return Typeface.create(base, if (slot.style == Typeface.ITALIC) Typeface.BOLD_ITALIC else Typeface.BOLD)
        }
        if (usePlayerFont || slot == NfFont.PAIR || slot.resId == null) {
            return playerFallback
        }
        val resId = slot.resId
        val raw = cache.getOrPut(resId) {
            runCatching { ResourcesCompat.getFont(context, resId) }.getOrNull()
                ?: Typeface.create(Typeface.DEFAULT, slot.style)
        }
        return if (slot.style == Typeface.BOLD || slot.style == Typeface.ITALIC) {
            Typeface.create(raw, slot.style)
        } else raw
    }

    fun applyToPaint(
        paint: android.graphics.Paint,
        context: Context,
        slot: NfFont,
        text: String,
        usePlayerFont: Boolean,
        playerFallback: Typeface,
    ) {
        paint.typeface = resolve(context, slot, text, usePlayerFont, playerFallback)
        if (!usePlayerFont && !text.hasNonLatinScript() && slot != NfFont.PAIR) {
            paint.textSkewX = slot.skewX
            paint.textScaleX = slot.scaleX
        } else {
            paint.textSkewX = 0f
            paint.textScaleX = 1f
        }
    }
}
