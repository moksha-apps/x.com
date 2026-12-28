package applet

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** The small pictures an empty or failed page opens with. They are drawn, so none is loaded. */
enum class Art {
    ARCHES, FLOWER, STILL, RINGS, BANDS, HILLS, DUSK,
    /** The arches of a page that is closed for now. */
    SHUT,
    /** The two large ones, for the welcome page before and after somebody has signed in here. */
    WAVES, SHELF,
}

private class Ink(val top: Color, val foot: Color, val shapes: List<Color>)

private val Warm = Ink(Color(0xfff6ebe0), Color(0xffeba985), listOf(Color(0xffd8673f), Color(0xffa0322f), Color(0xff4e1430), Color(0xfff6ebe0), Color(0xffeba985)))
private val Pale = Ink(Color(0xfffbf7ef), Color(0xffe4d9c7), listOf(Color(0xffa47f70), Color(0xff5e1a14), Color(0xff231a1d), Color(0xfffbf7ef), Color(0xffe4d9c7)))
private val Gold = Ink(Color(0xfff7f1e6), Color(0xffecc6a0), listOf(Color(0xffecc6a0), Color(0xffd9a443), Color(0xff8a3a22), Color(0xff8a3a22), Color(0xff3b2116)))
private val Sand = Ink(Color(0xffe9e1d1), Color(0xffc9b79a), listOf(Color(0xff80540f), Color(0xff231a1d), Color(0xff4a1a16)))

private val Clay = Ink(Color(0xfff7f1e6), Color(0xffecc6a0), listOf(Color(0xffd9a443), Color(0xff3b2116), Color(0xff8a3a22)))
private val Dusk = Ink(Color(0xff6e1b3f), Color(0xffb0372f), listOf(Color(0xffb0372f), Color(0xffe8743a), Color(0xfff6b27a), Color(0xff3d1033)))

private val Tall = Size(200f, 200f)

@Composable
fun Artwork(art: Art, modifier: Modifier = Modifier, shape: Shape = corner(12.dp)) {
    val ink = when (art) { Art.HILLS, Art.SHUT -> Pale; Art.SHELF -> Clay; Art.WAVES -> Dusk; Art.RINGS -> Gold; Art.DUSK -> Sand; else -> Warm }
    val paths = remember(art) { outlines(art).map { PathParser().parsePathString(it).toPath() } }
    Canvas(modifier.clip(shape)) {
        // Drawn on a square of 200 that covers whatever room it has.
        val scale = maxOf(size.width, size.height) / 200f
        withTransform({ translate((size.width - 200f * scale) / 2, (size.height - 200f * scale) / 2); scale(scale, scale, Offset.Zero) }) {
            drawRect(Brush.verticalGradient(listOf(ink.top, ink.foot), 0f, 200f), size = Tall)
            when (art) {
                Art.ARCHES, Art.SHUT -> paths.forEachIndexed { index, path -> drawPath(path, ink.shapes[index]) }
                Art.HILLS -> { drawCircle(ink.shapes[0], 18f, Offset(55f, 55f)); drawPath(paths[0], ink.shapes[1]); drawPath(paths[1], ink.shapes[2]) }
                Art.FLOWER -> {
                    val petals = listOf(ink.shapes[4], ink.shapes[0], ink.shapes[1])
                    repeat(10) { turn -> rotate(turn * 36f, Offset(100f, 100f)) { drawOval(petals[turn % 3], Offset(85f, 14f), Size(30f, 88f), .85f) } }
                    drawCircle(ink.shapes[2], 16f, Offset(100f, 100f))
                }
                Art.STILL, Art.DUSK, Art.SHELF -> {
                    val (table, bottle, ball) = if (art == Art.STILL) Triple(ink.shapes[0], ink.shapes[2], ink.shapes[1]) else Triple(ink.shapes[0], ink.shapes[1], ink.shapes[2])
                    drawRect(table, Offset(0f, 135f), Size(200f, 65f))
                    drawPath(paths[0], bottle)
                    drawCircle(ball, 18f, Offset(148f, 124f))
                }
                Art.RINGS -> {
                    listOf(95f to 3f, 72f to 2.5f, 50f to 2f).forEachIndexed { index, (radius, width) -> drawCircle(ink.shapes[index], radius, Offset(126f, 95f), style = Stroke(width)) }
                    drawCircle(ink.shapes[3], 26f, Offset(126f, 95f)); drawCircle(ink.shapes[4], 9f, Offset(176f, 45f))
                }
                Art.WAVES -> paths.forEachIndexed { index, path -> drawPath(path, ink.shapes[index % 4], style = Stroke(Broad[index])) }
                Art.BANDS -> {
                    val order = listOf(ink.shapes[4], ink.shapes[0], ink.shapes[1], ink.shapes[2])
                    paths.forEachIndexed { index, path -> drawPath(path, order[index % 4], style = Stroke(Widths[index])) }
                }
            }
        }
    }
}

private val Widths = floatArrayOf(6f, 11f, 11f, 6f, 9f, 10f, 8f, 10f, 5f)

private val Broad = floatArrayOf(5f, 9f, 8f, 9f, 7f, 12f, 13f, 12f, 12f)

private fun outlines(art: Art): List<String> = when (art) {
    Art.ARCHES, Art.SHUT -> listOf(
        "M20 200V100a80 80 0 0 1 160 0V200z", "M36 200V106a64 64 0 0 1 128 0V200z", "M52 200V112a48 48 0 0 1 96 0V200z",
        "M68 200V118a32 32 0 0 1 64 0V200z", "M84 200V124a16 16 0 0 1 32 0V200z")
    Art.HILLS -> listOf("M0 200L60 90 95 140 140 65 200 170V200z", "M0 200L40 150 90 185 150 130 200 200z")
    Art.STILL, Art.DUSK, Art.SHELF -> listOf("M75 140V95q0-22 14-28V48h22v19q14 6 14 28v45z")
    Art.BANDS -> ribbons(-17, -9, 21, 49, 72, 98, 119, 140, 159)
    Art.WAVES -> ribbons(-34, 10, 30, 57, 78, 96, 120, 142, 162)
    else -> emptyList()
}

/** Bands from side to side, each 24 below the last and bent through one of [bends]. */
private fun ribbons(vararg bends: Int) = bends.mapIndexed { index, bend -> val start = 4 + index * 24; "M0 ${start}Q50 $bend 100 ${start - 4}T200 ${start - 4}" }
