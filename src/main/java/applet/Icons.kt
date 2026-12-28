package applet

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private const val HEART = "M12 19.5C6 15.5 4 12.5 4 9.3A4.2 4.2 0 0 1 12 7.5a4.2 4.2 0 0 1 8 1.8c0 3.2-2 6.2-8 10.2z"
private const val BOOKMARK = "M6.5 4.5h11V20L12 16l-5.5 4z"
private const val BELL = "M6 16.5V11a6 6 0 0 1 12 0v5.5l1.5 1.5h-15zM10 20.5h4"

/**
 * One icon on a 24 by 24 grid, drawn as a line. The shape is parsed the first time it is drawn.
 * A [line] of zero is a filled shape, and a [solid] one is filled inside its line.
 */
class Glyph(private val data: String, val line: Float = 1.8f, val solid: Boolean = false) {
    val path: Path by lazy(LazyThreadSafetyMode.NONE) { PathParser().parsePathString(data).toPath() }
}

/** The icon in one colour. A chosen tab adds a [wash] of the same colour inside the line. */
@Composable
fun Icon(glyph: Glyph, tint: Color, modifier: Modifier = Modifier, size: Dp = 24.dp, label: String? = null, wash: Boolean = false) {
    val named = if (label == null) modifier else modifier.semantics { contentDescription = label }
    Spacer(named.size(size).drawBehind {
        scale(this.size.width / 24f, this.size.height / 24f, Offset.Zero) {
            if (glyph.solid || glyph.line == 0f) drawPath(glyph.path, tint)
            else if (wash) drawPath(glyph.path, tint, alpha = .14f)
            if (glyph.line > 0f) drawPath(glyph.path, tint, style = Stroke(glyph.line, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    })
}

/** Every icon the applet draws, from the Moksha set. */
object Icons {
    val Home = Glyph("M4 11l8-7 8 7v8.5a1 1 0 0 1-1 1h-4.5V14h-5v6.5H5a1 1 0 0 1-1-1z")
    val Search = Glyph("M4.5 11a6.5 6.5 0 1 0 13 0a6.5 6.5 0 1 0 -13 0M20 20l-4.2-4.2")
    val Grok = Glyph("M4.5 12a7.5 7.5 0 1 0 15 0a7.5 7.5 0 1 0 -15 0M7 17 17 7")
    val Bell = Glyph(BELL)
    val BellOff = Glyph("M6 16.5V11c0-1.3.4-2.4 1-3.4M9.5 5.5A6 6 0 0 1 18 11v4M4.5 18H17M10 20.5h4M4 4l16 16")
    val Chat = Glyph("M4 6.5h16v11.5H4zM4 7l8 6 8-6")
    val Reply = Glyph("M4 5h16v11.5h-8L7.5 20v-3.5H4z")
    val Respond = Glyph("M10 7 4.5 12l5.5 5v-3.2c5 0 7.5 1.2 9.5 4.2 0-6-3.5-9-9.5-9z")
    val Forward = Glyph("M14 7l5.5 5-5.5 5v-3.2c-5 0-7.5 1.2-9.5 4.2 0-6 3.5-9 9.5-9z")
    val Repost = Glyph("M5 11V8.5A1.5 1.5 0 0 1 6.5 7H18M15 4l3 3-3 3M19 13v2.5a1.5 1.5 0 0 1-1.5 1.5H6M9 20l-3-3 3-3")
    val Heart = Glyph(HEART)
    val Bookmark = Glyph(BOOKMARK)
    val BookmarkAdd = Glyph("M12.5 4.5h-6V20L12 16l5.5 4v-8.5M18 3.5v6M15 6.5h6")
    val Share = Glyph("M12 15V4M8 8l4-4 4 4M5 12v6.5A1.5 1.5 0 0 0 6.5 20h11a1.5 1.5 0 0 0 1.5-1.5V12")
    val Views = Glyph("M5 19.5V12M10 19.5V7M15 19.5v-5M20 19.5V4.5")
    val Dots = Glyph("M4.9 12a.6 .6 0 1 0 1.2 0a.6 .6 0 1 0 -1.2 0M11.4 12a.6 .6 0 1 0 1.2 0a.6 .6 0 1 0 -1.2 0M17.9 12a.6 .6 0 1 0 1.2 0a.6 .6 0 1 0 -1.2 0")
    val More = Glyph("M11.4 5.5a.6 .6 0 1 0 1.2 0a.6 .6 0 1 0 -1.2 0M11.4 12a.6 .6 0 1 0 1.2 0a.6 .6 0 1 0 -1.2 0M11.4 18.5a.6 .6 0 1 0 1.2 0a.6 .6 0 1 0 -1.2 0")
    val Check = Glyph("m5 12.5 4.5 4.5L19 7.5")
    val Poll = Glyph("M5 5v14M5 7.5h9v3H5zM5 13.5h14v3H5z")
    val Plus = Glyph("M12 5v14M5 12h14")
    val Minus = Glyph("M5 12h14")
    val Person = Glyph("M8.2 8a3.8 3.8 0 1 0 7.6 0a3.8 3.8 0 1 0 -7.6 0M4.5 20c.7-4 3.5-6 7.5-6s6.8 2 7.5 6")
    val PersonAdd = Glyph("M6.4 8a3.6 3.6 0 1 0 7.2 0a3.6 3.6 0 1 0 -7.2 0M3.5 19.5c.6-3.8 3-5.5 6.5-5.5 1.5 0 2.8.3 3.9 1M18 14v6M15 17h6")
    val PersonOff = Glyph("M6.4 8a3.6 3.6 0 1 0 7.2 0a3.6 3.6 0 1 0 -7.2 0M3.5 19.5c.6-3.8 3-5.5 6.5-5.5 1.5 0 2.8.3 3.9 1M16 15l4 4M20 15l-4 4")
    val Phone = Glyph("M5 4.5h4l1.5 4L8.5 10a11 11 0 0 0 5.5 5.5l1.5-2 4 1.5v4c-8 1.5-16-6.5-14.5-14.5z")
    val Camera = Glyph("M4 8h3.5L9 5.5h6L16.5 8H20v11H4zM8.7 13a3.3 3.3 0 1 0 6.6 0a3.3 3.3 0 1 0 -6.6 0")
    val Video = Glyph("M4 6.5h11v11H4zM15 11l5-3v8l-5-3z")
    val Communities = Glyph("M5.7 8.5a3.3 3.3 0 1 0 6.6 0a3.3 3.3 0 1 0 -6.6 0M3 19.5c.5-3.7 2.7-5.5 6-5.5s5.5 1.8 6 5.5M15.5 5.5a3.3 3.3 0 0 1 0 6M17.5 14.3c2 .7 3.2 2.5 3.5 5.2")
    val Lists = Glyph("M8.5 6H20M8.5 12H20M8.5 18H20M4 6h.01M4 12h.01M4 18h.01")
    val Mic = Glyph("M12 4a2.5 2.5 0 0 1 2.5 2.5v5a2.5 2.5 0 0 1-5 0v-5A2.5 2.5 0 0 1 12 4zM6.5 11.5a5.5 5.5 0 0 0 11 0M12 17v3.5")
    val Clock = Glyph("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M12 7.5V12l3 2")
    val Settings = Glyph("M9 12a3 3 0 1 0 6 0a3 3 0 1 0 -6 0M12 3.5v3M12 17.5v3M3.5 12h3M17.5 12h3M6 6l2.1 2.1M15.9 15.9 18 18M6 18l2.1-2.1M15.9 8.1 18 6")
    val Help = Glyph("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M9.7 9.7a2.3 2.3 0 1 1 3.3 2.2c-.7.4-1 .8-1 1.6M12 16v.01")
    val Lock = Glyph("M6 11h12v9H6zM8.5 11V8a3.5 3.5 0 0 1 7 0v3")
    val Key = Glyph("M4.5 15a3.5 3.5 0 1 0 7 0a3.5 3.5 0 1 0 -7 0M10.5 12.5 19 4M15 8l3 3")
    val Close = Glyph("M6 6l12 12M18 6 6 18")
    val Down = Glyph("m6 9 6 6 6-6")
    val Up = Glyph("m6 15 6-6 6 6")
    val Left = Glyph("m15 6-6 6 6 6")
    val Right = Glyph("m9 6 6 6-6 6")
    val Play = Glyph("M8 5.5v13l11-6.5z")
    val Pause = Glyph("M8.5 5.5v13M15.5 5.5v13")
    val Full = Glyph("M4 9V4h5M15 4h5v5M20 15v5h-5M9 20H4v-5")
    val Pin = Glyph("M9 4h6l-1 6 3 3H7l3-3zM12 13v7")
    val Edit = Glyph("M4 20l1-4L16.5 4.5l3 3L8 19zM14 7l3 3")
    val Trash = Glyph("M5 7h14M9.5 7V4.5h5V7M7 7l.8 13h8.4L17 7M10.5 10.5v6M13.5 10.5v6")
    val Quote = Glyph("M5 7h5v5c0 2.5-1.5 4-4 5M14 7h5v5c0 2.5-1.5 4-4 5")
    val Expand = Glyph("M13 4h7v7M20 4l-9 9M18 14v6H4V6h6")
    val Link = Glyph("M10 14a4 4 0 0 0 5.7 0l3-3A4 4 0 0 0 13 5.3l-1 1M14 10a4 4 0 0 0-5.7 0l-3 3A4 4 0 0 0 11 18.7l1-1")
    val Reload = Glyph("M19 9a7.5 7.5 0 1 0 .5 5M19.5 4.5V9H15")
    val SoundOff = Glyph("M4 10v4h3.5L12 18V6L7.5 10zM15.5 10l4 4M19.5 10l-4 4")
    val SoundOn = Glyph("M4 10v4h3.5L12 18V6L7.5 10zM15 9.5a4 4 0 0 1 0 5M17.5 7a7.5 7.5 0 0 1 0 10")
    val Captions = Glyph("M4 6h16v12H4zM10.5 10.5a2 2 0 1 0 0 3M17 10.5a2 2 0 1 0 0 3")
    val Globe = Glyph("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M4 12h16M12 4c-5 5-5 11 0 16M12 4c5 5 5 11 0 16")
    val Info = Glyph("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M12 11v5M12 8v.01")
    val Warning = Glyph("M12 4.5 21 19.5H3zM12 10v4.5M12 17v.01")
    val Location = Glyph("M12 20.5c-4-4.5-6-7.5-6-10a6 6 0 0 1 12 0c0 2.5-2 5.5-6 10zM9.8 10.5a2.2 2.2 0 1 0 4.4 0a2.2 2.2 0 1 0 -4.4 0")
    val Calendar = Glyph("M4 6h16v14H4zM4 10.5h16M8.5 3.5V8M15.5 3.5V8")
    val Block = Glyph("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M6.5 6.5l11 11")
    val Flag = Glyph("M6 21V4.5h11l-2 4 2 4H6")
    val Hidden = Glyph("M9.5 5.9A9 9 0 0 1 12 5.5c3.5 0 6.5 2 9 6.5a17 17 0 0 1-2.6 3.5M6 7.5A16 16 0 0 0 3 12c2.5 4.5 5.5 6.5 9 6.5 1.5 0 2.9-.4 4.2-1.1M4 4l16 16")
    val Gif = Glyph("M4 6h16v12H4zM10 10.5a2 2 0 1 0 0 3v-1.5H9M13 10v4M16 14v-4h2M16 12h1.5")
    val Photo = Glyph("M4 5h16v14H4zM4 16l5-5 4 4 2-2 5 4M14.3 9a1.2 1.2 0 1 0 2.4 0a1.2 1.2 0 1 0 -2.4 0")
    val Filters = Glyph("M4 7h9M17 7h3M4 17h3M11 17h9M13 7a2 2 0 1 0 4 0a2 2 0 1 0 -4 0M7 17a2 2 0 1 0 4 0a2 2 0 1 0 -4 0")
    val Sort = Glyph("M7 5v14M4 16l3 3 3-3M13 7h7M13 12h5M13 17h3")
    val Back = Glyph("M19 12H5M11 6l-6 6 6 6")
    val Folder = Glyph("M3.5 7.5A1.5 1.5 0 0 1 5 6h4l2 2h8a1.5 1.5 0 0 1 1.5 1.5v8A1.5 1.5 0 0 1 19 19H5a1.5 1.5 0 0 1-1.5-1.5z")
    val Copy = Glyph("M9.5 8h9A1.5 1.5 0 0 1 20 9.5v9a1.5 1.5 0 0 1-1.5 1.5h-9A1.5 1.5 0 0 1 8 18.5v-9A1.5 1.5 0 0 1 9.5 8zM16 8V5.5A1.5 1.5 0 0 0 14.5 4h-9A1.5 1.5 0 0 0 4 5.5v9A1.5 1.5 0 0 0 5.5 16H8")
    val File = Glyph("M6 3.5h8l4 4v13H6zM14 3.5v4h4M9 12h6M9 15.5h4")
    val Attach = Glyph("M19 11.5 12 18.5a4.5 4.5 0 0 1-6.4-6.4l7.5-7.5a3 3 0 0 1 4.3 4.3L10 16.3a1.5 1.5 0 0 1-2.1-2.1L14 8")
    val Phonebook = Glyph("M6 4h12v16H6zM9.2 14.5a2.8 2.8 0 1 0 5.6 0a2.8 2.8 0 1 0 -5.6 0M12 8v.01")
    val Shield = Glyph("M12 3.5l7 2.5v5.5c0 4.5-3 7.5-7 9-4-1.5-7-4.5-7-9V6z")
    val Reach = Glyph("M10.6 5a1.4 1.4 0 1 0 2.8 0a1.4 1.4 0 1 0 -2.8 0M5 9l7 1 7-1M12 10v4l-3 6M12 14l3 6")
    val Storage = Glyph("M8 4v16M5 7l3-3 3 3M16 20V4M13 17l3 3 3-3")
    val Code = Glyph("M9 7l-5 5 5 5M15 7l5 5-5 5")
    val Tray = Glyph("M4 13l2.5-8h11L20 13v5.5a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1zM4 13h4.5a3.5 3.5 0 0 0 7 0H20")
    val Archive = Glyph("M4 5h16v4H4zM5.5 9v10.5h13V9M10 13h4")
    val Merge = Glyph("M6 4v5c0 3 6 3 6 6v5M18 4v5c0 3-6 3-6 6")
    val Colour = Glyph("M12 4a8 8 0 1 0 0 16c1.5 0 1.5-1.5 1-2.5s0-2 1.5-2H17a3 3 0 0 0 3-3C20 7.5 16.5 4 12 4zM8 11v.01M11 8v.01M15 8.5v.01")
    val Switch = Glyph("M4 9h14M15 5.5 18.5 9 15 12.5M20 16H6M9 12.5 5.5 16 9 19.5")
    val Less = Glyph("M12 20l7-8h-4V4.5H9V12H5z")
    val ArrowUp = Glyph("M12 4l7 8h-4v7.5H9V12H5z")
    val Download = Glyph("M12 4v11M8 11l4 4 4-4M5 19.5h14")
    val Upload = Glyph("M12 20V9M8 13l4-4 4 4M5 4.5h14")
    val Send = Glyph("M4 12 20 4.5 15 20l-3.5-6.5zM11.5 13.5 20 4.5")
    val SignOut = Glyph("M14 5H5v14h9M10 12h10M17 9l3 3-3 3")
    val Topic = Glyph("M9 4 7 20M17 4l-2 16M4.5 9H20M4 15h15.5")
    val Rows = Glyph("M5 9.5h14M5 14.5h14")
    val Menu = Glyph("M4 7h16M4 12h16M4 17h16")
    val Text = Glyph("M5 6h14M12 6v13M9 19h6")
    val Translate = Glyph("M4 6h9M8.5 4v2M11 6c-.8 4-3.5 7-6.5 8.5M6 9c1 2.5 3 4.5 5.5 5.5M12 20l4-10 4 10M13.5 17h5")
    val Premium = Glyph("M4 8l4 4 4-6 4 6 4-4-1.5 10.5h-13z")
    val Good = Glyph("M8 11l3.5-7c1.6 0 2.5 1 2.2 2.6L13 10h5.5a1.5 1.5 0 0 1 1.5 1.8l-1.3 6.5a1.5 1.5 0 0 1-1.5 1.2H8M4 11h4v8.5H4z")
    val Bad = Glyph("M16 13l-3.5 7c-1.6 0-2.5-1-2.2-2.6L11 14H5.5A1.5 1.5 0 0 1 4 12.2l1.3-6.5a1.5 1.5 0 0 1 1.5-1.2H16M20 13h-4V4.5h4z")
    val QrCode = Glyph("M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h2.5v2.5H14zM18 18h2v2h-2zM18 14h2M14 20h1")
    val Tag = Glyph("M4 4.5h7.5L20 13l-7 7-8.5-8.5zM8 8h.01")
    val Boost = Glyph("M4 16l5-5 4 4 7-8M15 7h5v5")
    val Crop = Glyph("M7 3v14h14M3 7h14v14")
    val Offline = Glyph("M4 4l16 16M7.5 12.5a6.5 6.5 0 0 1 3-1.7M4.5 9.5a11 11 0 0 1 3.8-2.3M12 7a11 11 0 0 1 7.5 2.5M15.5 11.8l1 .7M12 17.5v.01")
    val Wand = Glyph("M5 19 15 9M17 7l2-2M14 4v2.5M20 10h-2.5M19 14v2M10 4v2")
    val Sticker = Glyph("M5 4.5h14v9L13.5 19H5zM19 13.5h-5.5V19")
    val Report = Glyph("M4 5h12v9H9l-3 3v-3H4zM18.5 9H20v9h-2v2.5L15 18h-4.5")
    val HeartFill = Glyph(HEART, solid = true)
    val BookmarkFill = Glyph(BOOKMARK, solid = true)
    val BellFill = Glyph(BELL, solid = true)
    val XLogo = Glyph("m21.62 21.5-7.47-10.9 6.97-8.1H18.7l-5.62 6.54L8.6 2.5H2.48L9.68 13l-7.3 8.5H4.8l5.96-6.93 4.76 6.93zM7.8 4.03l10.93 15.94H16.3L5.38 4.03z", 0f)
    val Shrink = Glyph("M9 4v5H4M15 4v5h5M9 20v-5H4M15 20v-5h5")
    val Sun = Glyph("M8 12a4 4 0 1 0 8 0 4 4 0 1 0-8 0M12 2.5v2M12 19.5v2M2.5 12h2M19.5 12h2M5.3 5.3l1.4 1.4M17.3 17.3l1.4 1.4M5.3 18.7l1.4-1.4M17.3 6.7l1.4-1.4")
    val Moon = Glyph("M20.3 14.6A8.5 8.5 0 1 1 9.4 3.7a7 7 0 0 0 10.9 10.9z")
    val Spark = Glyph("M12 4c.7 4.8 3.2 7.3 8 8-4.8.7-7.3 3.2-8 8-.7-4.8-3.2-7.3-8-8 4.8-.7 7.3-3.2 8-8z")
    val Balloon = Glyph("M12 3.5a5.5 5.5 0 0 1 5.5 5.5c0 3.5-3 6.5-5.5 6.5S6.5 12.5 6.5 9A5.5 5.5 0 0 1 12 3.5M12 15.5c0 2.5-1.5 2.5-1.5 5")
    val Work = Glyph("M4 8h16v11H4zM9 8V5h6v3M4 13h16")
    val Note = Glyph("M5 4.5h14v15H5zM8.5 9h7M8.5 12.5h7M8.5 16h4")
    /** Puts a search into the field. */
    val Fill = Glyph("M7 17V7h10M7 7l11 11")
}
