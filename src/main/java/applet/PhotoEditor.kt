package applet

import kotlin.math.pow
import kotlin.math.roundToInt

internal enum class Crop(val label: String, val ratio: Float) {
    ORIGINAL("Original", 0f), WIDE("Wide", 16f / 9), SQUARE("Square", 1f), TALL("Tall", 4f / 5)
}

internal data class FrameBounds(val left: Int, val top: Int, val width: Int, val height: Int)

/** What is changed about a photo: quarter [turn]s first, then the [crop], which [offset] and [slide] move from -4 to 4, and the light. */
internal data class Adjustment(val crop: Crop = Crop.ORIGINAL, val offset: Int = 0, val exposure: Int = 0, val turn: Int = 0, val slide: Float = 0f) {
    val sideways get() = turn % 2 != 0

    fun bounds(w: Int, h: Int): FrameBounds {
        val ratio = crop.ratio
        if (ratio == 0f) return FrameBounds(0, 0, w, h)
        val width = (h * ratio).roundToInt().coerceIn(1, w)
        val height = (w / ratio).roundToInt().coerceIn(1, h)
        val fraction = ((offset + slide).coerceIn(-4f, 4f) + 4) / 8f
        return FrameBounds(((w - width) * fraction).roundToInt(), ((h - height) * fraction).roundToInt(), width, height)
    }

    val gain get() = 2f.pow(exposure.coerceIn(-4, 4) / 2f)
}
