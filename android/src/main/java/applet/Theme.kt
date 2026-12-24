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
)

private val blue = Color(0xff1d9bf0)

val White = Palette(
    dark = false, page = Color(0xffffffff), card = Color(0xffffffff), field = Color(0xfff2f2f2),
    text = Color(0xff0f1419), strong = Color(0xff000000), quiet = Color(0xff536471),
    divider = Color(0xffdbe2e6), line = Color(0xffcfd9de), accent = blue, link = blue,
    action = blue, onAction = Color.White, follow = Color(0xff0f1419), onFollow = Color.White,
    unread = Color(0xffe8f5fd), like = Color(0xfff91880), repost = Color(0xff00ba7c),
    danger = Color(0xfff4212e), warning = Color(0xffffd400), toast = Color(0xff4b5761), onToast = Color.White,
    chip = blue, onChip = Color.White,
)

val Black = Palette(
    dark = true, page = Color(0xff000000), card = Color(0xff141414), field = Color(0xff121314),
    text = Color(0xffd9d9d9), strong = Color(0xffffffff), quiet = Color(0xff7c838a),
    divider = Color(0xff242729), line = Color(0xff2f3336), accent = blue, link = blue,
    action = blue, onAction = Color.White, follow = Color(0xffeff3f4), onFollow = Color.Black,
    unread = Color(0xff0d2130), like = Color(0xfff91880), repost = Color(0xff00ba7c),
    danger = Color(0xfff4212e), warning = Color(0xffffd400), toast = Color(0xff39434d), onToast = Color.White,
    chip = blue, onChip = Color.White,
)

val Dim = Palette(
    dark = true, page = Color(0xff15202b), card = Color(0xff1e2d3d), field = Color(0xff253648),
    text = Color(0xffe7edf3), strong = Color(0xffffffff), quiet = Color(0xffa9bbcb),
    divider = Color(0xff354759), line = Color(0xff415466), accent = blue, link = Color(0xff65befa),
    action = blue, onAction = Color(0xff07131c), follow = Color(0xffeff3f4), onFollow = Color(0xff15202b),
    unread = Color(0xff20384d), like = Color(0xffff72ae), repost = Color(0xff00c889),
    danger = Color(0xffff737c), warning = Color(0xffffd400), toast = Color(0xff344554), onToast = Color.White,
    chip = blue, onChip = Color(0xff07131c),
)

/** Moksha's own light theme: warm paper, maroon headings, orange actions and gold for what is selected. */
val MokshaLight = Palette(
    dark = false, page = Color(0xfffbf7ef), card = Color(0xfffffbf0), field = Color(0xfff0ebe4),
    text = Color(0xff1e1419), strong = Color(0xff5e1a14), quiet = Color(0xff5e5157),
    divider = Color(0xffe0d9c3), line = Color(0xffd8cdb7), accent = Color(0xffb5410f), link = Color(0xff963309),
    action = Color(0xffb5410f), onAction = Color.White, follow = Color(0xff5e1a14), onFollow = Color.White,
    unread = Color(0xfffff0bf), like = Color(0xffb3165c), repost = Color(0xff007653),
    danger = Color(0xffa22224), warning = Color(0xffd9a441), toast = Color(0xff5e1a14), onToast = Color(0xfffffbf0),
    chip = Color(0xffd9a441), onChip = Color(0xff1e1419),
)

private val current = staticCompositionLocalOf { White }

val colors: Palette @Composable get() = current.current

@Composable
fun Themed(palette: Palette, content: @Composable () -> Unit) =
    CompositionLocalProvider(current provides palette, LocalIndication provides Press, content = content)
