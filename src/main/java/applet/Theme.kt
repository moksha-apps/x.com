package applet

import androidx.compose.foundation.LocalIndication
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Every colour a screen may use. A theme is one of these. */
@Immutable
data class Palette(
    val dark: Boolean,
    /** Moksha's geometry: 3 px corners on controls and a gold square key action. Classic X keeps pills and a round one. */
    val sharp: Boolean,
    val page: Color,
    /** A sheet, menu or dialog that floats above the page. */
    val card: Color,
    /** The bottom bar, a search field, an unchosen chip and a quoted post. */
    val field: Color,
    /** The track of a choice between a few, and the bar of a poll. */
    val soft: Color,
    /** The shapes shown while something loads, and a control that is off. */
    val bones: Color,
    val text: Color,
    val strong: Color,
    /** Longer text beside a stronger title, such as a dialog's or a banner's. */
    val calm: Color,
    val quiet: Color,
    /** Between rows. */
    val divider: Color,
    /** Around fields, cards and buttons. */
    val line: Color,
    /** The edge of a tick box, a round choice or a photo's outline before it is chosen. */
    val edge: Color,
    val accent: Color,
    val link: Color,
    val action: Color,
    val onAction: Color,
    val follow: Color,
    val onFollow: Color,
    val unread: Color,
    val like: Color,
    val repost: Color,
    val danger: Color,
    val warning: Color,
    val toast: Color,
    val onToast: Color,
    val toastAction: Color,
    /** A count on a tab or a conversation. */
    val chip: Color,
    val onChip: Color,
    /** The one key action, such as a new post or message. A gradient from top to bottom, flat where its ends match. */
    val key: List<Color>,
    val keyEdge: Color,
    val onKey: Color,
    val scrim: Color,
)

private val blue = Color(0xff0964a6)

val White = Palette(
    dark = false, sharp = false, page = Color(0xffffffff), card = Color(0xffffffff), field = Color(0xfff2f4f5),
    soft = Color(0xffeceff1), bones = Color(0xffe6eaed),
    text = Color(0xff0f1419), strong = Color(0xff000000), calm = Color(0xff37444d), quiet = Color(0xff536471),
    divider = Color(0xffdbe2e6), line = Color(0xffcfd9de), edge = Color(0xff7b8b96), accent = blue, link = blue,
    action = blue, onAction = Color.White, follow = Color(0xff0f1419), onFollow = Color.White,
    unread = Color(0xffe8f5fd), like = Color(0xffd4116a), repost = Color(0xff007a52),
    danger = Color(0xffcf1c28), warning = Color(0xff9a6700), toast = Color(0xff1d262c), onToast = Color.White, toastAction = Color(0xff8ccfff),
    chip = blue, onChip = Color.White,
    key = listOf(blue, blue), keyEdge = blue, onKey = Color.White, scrim = Color(0x66000000),
)

val Black = Palette(
    dark = true, sharp = false, page = Color(0xff000000), card = Color(0xff141414), field = Color(0xff121314),
    soft = Color(0xff1b1e20), bones = Color(0xff202427),
    text = Color(0xffd9d9d9), strong = Color(0xffffffff), calm = Color(0xffc2c7cb), quiet = Color(0xff8b9299),
    divider = Color(0xff242729), line = Color(0xff33383c), edge = Color(0xff7c838a), accent = Color(0xff8ccfff), link = Color(0xff8ccfff),
    action = blue, onAction = Color.White, follow = Color(0xffeff3f4), onFollow = Color.Black,
    unread = Color(0xff0d2130), like = Color(0xfff91880), repost = Color(0xff00ba7c),
    danger = Color(0xffff6b72), warning = Color(0xffffd400), toast = Color(0xff39434d), onToast = Color.White, toastAction = Color(0xff8ccfff),
    chip = blue, onChip = Color.White,
    key = listOf(blue, blue), keyEdge = blue, onKey = Color.White, scrim = Color(0x99000000),
)

val MokshaLight = Palette(
    dark = false, sharp = true, page = Color.White, card = Color(0xfffbf7ef), field = Color(0xfffbf7ef),
    soft = Color(0xfff1e8da), bones = Color(0xffe9e1d1),
    text = Color(0xff1e1419), strong = Color(0xff22100c), calm = Color(0xff3b2f35), quiet = Color(0xff65585e),
    divider = Color(0x1f3c1828), line = Color(0x3d3c1828), edge = Color(0xffa47f70), accent = Color(0xff5e1a14), link = Color(0xff5e1a14),
    action = Color(0xff5e1a14), onAction = Color(0xfffbf7ef), follow = Color(0xff5e1a14), onFollow = Color(0xfffbf7ef),
    unread = Color(0xfff7f1e6), like = Color(0xffa0322f), repost = Color(0xff5e1a14),
    danger = Color(0xffa0322f), warning = Color(0xff80540f), toast = Color(0xff22100c), onToast = Color(0xfff7f1e6), toastAction = Color(0xffecc6a0),
    chip = Color(0xffa0322f), onChip = Color.White,
    key = listOf(Color(0xfff7d98c), Color(0xffe8ba5c), Color(0xffd29a3c)), keyEdge = Color(0xffc99636), onKey = Color(0xff2a1406), scrim = Color(0x801e1419),
)

/** What a photo or a video is shown in while Moksha's own look is chosen. */
private val MokshaNight = Palette(
    dark = true, sharp = true, page = Color(0xff231a1d), card = Color(0xff2e2427), field = Color(0xff2e2427),
    soft = Color(0xff3a2f32), bones = Color(0xff3a2f32),
    text = Color(0xfff1e8da), strong = Color(0xfff7f1e6), calm = Color(0xffe0d5c8), quiet = Color(0xffb9a9a0),
    divider = Color(0x24f7f1e6), line = Color(0x40f7f1e6), edge = Color(0xffa47f70), accent = Color(0xffecc6a0), link = Color(0xffecc6a0),
    action = Color(0xff5e1a14), onAction = Color(0xfffbf7ef), follow = Color(0xfff7f1e6), onFollow = Color(0xff22100c),
    unread = Color(0xff3a2f32), like = Color(0xffe8705f), repost = Color(0xffecc6a0),
    danger = Color(0xffe8705f), warning = Color(0xffe8ba5c), toast = Color(0xff22100c), onToast = Color(0xfff7f1e6), toastAction = Color(0xffecc6a0),
    chip = Color(0xffa0322f), onChip = Color.White,
    key = MokshaLight.key, keyEdge = MokshaLight.keyEdge, onKey = MokshaLight.onKey, scrim = Color(0x801e1419),
)

/** The dark colours around a photo or a video, in the look the reader chose. */
val night: Palette @Composable get() = if (colors.sharp) MokshaNight else Black

internal val LocalPalette = staticCompositionLocalOf { White }

val colors: Palette @Composable get() = LocalPalette.current

/** The same look with small text, lines and outlines nearer to its strongest colour. */
fun Palette.clearer() = copy(calm = lerp(calm, strong, .45f), quiet = lerp(quiet, strong, .45f), edge = lerp(edge, strong, .45f),
    line = lerp(line, strong, .45f), divider = lerp(divider, strong, .25f))

@Composable
fun Themed(palette: Palette, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalPalette provides palette, LocalIndication provides Press, content = content)

private val Sharp = RoundedCornerShape(3.dp)

/** Moksha squares everything off to the same small corner. Classic X keeps its own rounding. */
@Composable
fun corner(classic: Dp): Shape = if (colors.sharp) Sharp else RoundedCornerShape(classic)
