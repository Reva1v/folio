package app.folio.exact.preview

import kotlin.math.abs
import kotlin.math.roundToInt

internal object Colors {
    /** [rgb] made lighter or darker by Excel's tint, -1 to 1, as an opaque colour. */
    fun tinted(rgb: Int, tint: Double): Int {
        val opaque = 0xFF000000.toInt()
        if (tint == 0.0) return opaque or rgb
        val r = (rgb shr 16 and 0xFF) / 255.0
        val g = (rgb shr 8 and 0xFF) / 255.0
        val b = (rgb and 0xFF) / 255.0
        val high = maxOf(r, g, b)
        val low = minOf(r, g, b)
        val spread = high - low
        var light = (high + low) / 2
        val saturation = if (spread == 0.0) 0.0 else spread / (1 - abs(2 * light - 1))
        val hue = when {
            spread == 0.0 -> 0.0
            high == r -> ((g - b) / spread).mod(6.0)
            high == g -> (b - r) / spread + 2
            else -> (r - g) / spread + 4
        }
        light = (if (tint < 0) light * (1 + tint) else light * (1 - tint) + tint).coerceIn(0.0, 1.0)
        val chroma = (1 - abs(2 * light - 1)) * saturation
        val second = chroma * (1 - abs(hue.mod(2.0) - 1))
        val (x, y, z) = when (hue.toInt()) {
            0 -> Triple(chroma, second, 0.0)
            1 -> Triple(second, chroma, 0.0)
            2 -> Triple(0.0, chroma, second)
            3 -> Triple(0.0, second, chroma)
            4 -> Triple(second, 0.0, chroma)
            else -> Triple(chroma, 0.0, second)
        }
        val base = light - chroma / 2
        fun byte(value: Double) = ((value + base) * 255).roundToInt().coerceIn(0, 255)
        return opaque or (byte(x) shl 16) or (byte(y) shl 8) or byte(z)
    }
}
