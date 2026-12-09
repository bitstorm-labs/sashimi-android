package dev.bitstorm.sashimi.core.wrapped

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

data class CardArgb(
    val background: Int,
    val text: Int,
    val secondary: Int,
)

/** Derives a dark card palette from a poster swatch (ARGB ints, no Android types). */
object WrappedPosterColors {
    private const val BG_LIGHTNESS = 0.2f
    private const val BG_SATURATION = 0.7f
    private const val FG_SATURATION = 0.6f
    private const val STEP = 0.02f
    private const val FLOOR = 0.04f
    private const val TEXT_MIN = 4.5
    private const val SECONDARY_MIN = 3.0

    fun fromSwatch(argb: Int): CardArgb {
        val (h, s, l) = toHsl(argb)
        val text = fromHsl(h, min(s, FG_SATURATION), 0.95f)
        val secondary = fromHsl(h, min(s, FG_SATURATION), 0.8f)
        var bgL = min(l, BG_LIGHTNESS)
        val bgS = min(s, BG_SATURATION)
        var bg = fromHsl(h, bgS, bgL)
        while (bgL > FLOOR && (contrast(text, bg) < TEXT_MIN || contrast(secondary, bg) < SECONDARY_MIN)) {
            bgL = max(FLOOR, bgL - STEP)
            bg = fromHsl(h, bgS, bgL)
        }
        return CardArgb(bg, text, secondary)
    }

    fun contrast(
        a: Int,
        b: Int,
    ): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    private fun luminance(argb: Int): Double {
        fun ch(v: Int): Double {
            val c = v / 255.0
            return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * ch((argb shr 16) and 0xFF) + 0.7152 * ch((argb shr 8) and 0xFF) + 0.0722 * ch(argb and 0xFF)
    }

    private fun toHsl(argb: Int): Triple<Float, Float, Float> {
        val r = ((argb shr 16) and 0xFF) / 255f
        val g = ((argb shr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val l = (mx + mn) / 2f
        val d = mx - mn
        if (d == 0f) return Triple(0f, 0f, l)
        val s = d / (1f - abs(2f * l - 1f))
        val h =
            when (mx) {
                r -> ((g - b) / d).mod(6f)
                g -> (b - r) / d + 2f
                else -> (r - g) / d + 4f
            } * 60f
        return Triple(h, s, l)
    }

    private fun fromHsl(
        h: Float,
        s: Float,
        l: Float,
    ): Int {
        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs((h / 60f).mod(2f) - 1f))
        val m = l - c / 2f
        val (r, g, b) =
            when ((h / 60f).toInt() % 6) {
                0 -> Triple(c, x, 0f)
                1 -> Triple(x, c, 0f)
                2 -> Triple(0f, c, x)
                3 -> Triple(0f, x, c)
                4 -> Triple(x, 0f, c)
                else -> Triple(c, 0f, x)
            }

        fun q(v: Float) = (((v + m) * 255f) + 0.5f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (q(r) shl 16) or (q(g) shl 8) or q(b)
    }
}
