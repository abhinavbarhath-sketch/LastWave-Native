/*
 * Based on NetherFlow by Volodya.rua - https://github.com/volodya-rua/NetherFlow
 * GNU GPL v3 only, with additional terms (credit, name and logo): see NOTICE.
 */
package com.lastwave.app.ui.player.netherlyrics

import android.content.Context
import android.graphics.Typeface
import androidx.annotation.FontRes
import androidx.core.content.res.ResourcesCompat
import com.lastwave.app.R
import com.lastwave.app.ui.player.hasNonLatinScript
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
