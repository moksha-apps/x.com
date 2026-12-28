package applet

import androidx.compose.foundation.LocalIndication
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Every colour a screen may use. A theme is one of these. */
@Immutable
class Palette(
    val dark: Boolean,
    /** Moksha's geometry: 3 px corners on controls and a gold square key action. Classic X keeps pills and a round one. */
    val sharp: Boolean,
    val page: Color,
    /** A sheet or menu that floats above the page. */
    val card: Color,
    /** A text field, and the shapes shown while something loads. */
    val field: Color,
    val text: Color,
    val strong: Color,
    val quiet: Color,
    val divider: Color,
    /** Bar edges and the line that joins a conversation. */
    val line: Color,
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
    val chip: Color,
    val onChip: Color,
    /** The one key action, such as a new post or message. A gradient top-to-bottom; flat where the two ends match. */
    val keyTop: Color,
    val keyBottom: Color,
    val onKey: Color,
)

private val blue = Color(0xff0964a6)

val White = Palette(
    dark = false, sharp = false, page = Color(0xffffffff), card = Color(0xffffffff), field = Color(0xfff2f2f2),
    text = Color(0xff0f1419), strong = Color(0xff000000), quiet = Color(0xff536471),
    divider = Color(0xffdbe2e6), line = Color(0xffcfd9de), accent = blue, link = blue,
    action = blue, onAction = Color.White, follow = Color(0xff0f1419), onFollow = Color.White,
    unread = Color(0xffe8f5fd), like = Color(0xfff91880), repost = Color(0xff00ba7c),
    danger = Color(0xfff4212e), warning = Color(0xffffd400), toast = Color(0xff4b5761), onToast = Color.White,
    chip = blue, onChip = Color.White,
    keyTop = blue, keyBottom = blue, onKey = Color.White,
)

val Black = Palette(
    dark = true, sharp = false, page = Color(0xff000000), card = Color(0xff141414), field = Color(0xff121314),
    text = Color(0xffd9d9d9), strong = Color(0xffffffff), quiet = Color(0xff7c838a),
    divider = Color(0xff242729), line = Color(0xff2f3336), accent = Color(0xff8ccfff), link = Color(0xff8ccfff),
    action = blue, onAction = Color.White, follow = Color(0xffeff3f4), onFollow = Color.Black,
    unread = Color(0xff0d2130), like = Color(0xfff91880), repost = Color(0xff00ba7c),
    danger = Color(0xfff4212e), warning = Color(0xffffd400), toast = Color(0xff39434d), onToast = Color.White,
    chip = blue, onChip = Color.White,
    keyTop = blue, keyBottom = blue, onKey = Color.White,
)

val MokshaLight = Palette(
    dark = false, sharp = true, page = Color.White, card = Color(0xfffbf7ef), field = Color(0xfff1e8da),
    text = Color(0xff1e1419), strong = Color(0xff22100c), quiet = Color(0xff65585e),
    divider = Color(0xffe8e3e5), line = Color(0xffd0c7cb), accent = Color(0xff5e1a14), link = Color(0xff963309),
    action = Color(0xff5e1a14), onAction = Color.White, follow = Color(0xff5e1a14), onFollow = Color.White,
    unread = Color(0xfff7f1e6), like = Color(0xffa0322f), repost = Color(0xff007653),
    danger = Color(0xffa0322f), warning = Color(0xffb4491f), toast = Color(0xff231a1d), onToast = Color(0xfff7f1e6),
    chip = Color(0xff5e1a14), onChip = Color.White,
    keyTop = Color(0xffe7c36a), keyBottom = Color(0xffd59a2c), onKey = Color(0xff3a230f),
)

private val current = staticCompositionLocalOf { White }

val colors: Palette @Composable get() = current.current

@Composable
fun Themed(palette: Palette, content: @Composable () -> Unit) =
    CompositionLocalProvider(current provides palette, LocalIndication provides Press, content = content)
