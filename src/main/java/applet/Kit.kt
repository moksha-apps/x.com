package applet

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.*
import applet.android.R
import kotlinx.coroutines.delay

// Pieces every screen shares. Colours come from Theme.kt.

/** Zen Maru Gothic (Latin subset), the voice of almost everything. Only the three bundled weights are registered. */
val Sans = FontFamily(
    Font(R.font.zen_maru_regular, FontWeight.Normal),
    Font(R.font.zen_maru_medium, FontWeight.Medium),
    Font(R.font.zen_maru_bold, FontWeight.Bold),
)

/** IBM Plex Mono, kept for small tracked labels, counts in logs and code. Only its regular weight ships. */
val Mono = FontFamily(Font(R.font.ibm_plex_mono, FontWeight.Normal))

/** Zen Maru ships 400, 500 and 700, so snap any asked weight onto one of them. Nothing is ever faked. */
private fun snap(weight: FontWeight): FontWeight = when {
    weight.weight <= 400 -> FontWeight.Normal
    weight.weight < 650 -> FontWeight.Medium
    else -> FontWeight.Bold
}

@Composable
fun Label(text: String, modifier: Modifier = Modifier, size: Number = 15, color: Color = colors.text, weight: FontWeight = FontWeight.Normal,
          lines: Int = Int.MAX_VALUE, align: TextAlign = TextAlign.Unspecified, height: Float = size.toFloat() * 1.4f, family: FontFamily = Sans, tracking: TextUnit = TextUnit.Unspecified) =
    BasicText(text, modifier, maxLines = lines, overflow = TextOverflow.Ellipsis, style = style(size, color, weight, align, height, family, tracking))

@Composable
fun style(size: Number, color: Color, weight: FontWeight = FontWeight.Normal, align: TextAlign = TextAlign.Unspecified, height: Float = size.toFloat() * 1.4f, family: FontFamily = Sans, tracking: TextUnit = TextUnit.Unspecified) =
    remember(size, color, weight, align, height, family, tracking) {
        TextStyle(color, size.toFloat().sp, if (family === Mono) FontWeight.Normal else snap(weight), fontFamily = family, fontSynthesis = FontSynthesis.None, lineHeight = height.sp, textAlign = align, letterSpacing = tracking)
    }

/** Text whose links react. A touch anywhere else belongs to whatever holds the text. The [tail] ends the last line, and [cut] is told whether words were left out. */
@Composable
fun Linked(words: Words, size: Number, height: Float, modifier: Modifier = Modifier, lines: Int = Int.MAX_VALUE, weight: FontWeight = FontWeight.Normal, underline: Boolean = false, tail: String = "", ink: Color = colors.text, link: Color = colors.link, cut: ((Boolean) -> Unit)? = null, open: ((Span) -> Unit)? = null) {
    val laid = remember { arrayOfNulls<TextLayoutResult>(1) }
    val links = open != null && words.spans.any { it.to.isNotEmpty() }
    val text: AnnotatedString = words.styled(link, underline, tail)
    BasicText(text, if (!links) modifier else modifier.pointerInput(words) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val layout = laid[0] ?: return@awaitEachGesture
            val line = layout.getLineForVerticalPosition(down.position.y)
            if (down.position.x > layout.getLineRight(line)) return@awaitEachGesture
            val span = words.linkAt(layout.getOffsetForPosition(down.position)) ?: return@awaitEachGesture
            // The press stays unconsumed, so holding a link still opens the menu of whatever holds the text.
            withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { waitForUpOrCancellation() }?.let { it.consume(); open(span) }
        }
    }, style = style(size, ink, weight, height = height), maxLines = lines, overflow = TextOverflow.Ellipsis, onTextLayout = { laid[0] = it; cut?.invoke(it.hasVisualOverflow) })
}

@Composable
fun Divider(modifier: Modifier = Modifier) {
    val color = colors.divider
    Spacer(modifier.fillMaxWidth().height(1.dp).drawBehind { drawRect(color, Offset(0f, size.height - 1f), Size(size.width, 1f)) })
}

/** An icon button. The drawing sits in the middle of a full touch target. */
@Composable
fun Tap(glyph: Glyph, label: String, modifier: Modifier = Modifier, tint: Color = colors.strong, size: Dp = 22.dp, enabled: Boolean = true, action: () -> Unit) =
    Box(modifier.size(46.dp).clip(corner(24.dp)).clickable(enabled = enabled, role = Role.Button, onClick = action), Alignment.Center) { Icon(glyph, if (enabled) tint else tint.copy(alpha = .4f), size = size, label = label) }

/** The text is so large that a button beside words would leave them no room. It goes below them then. */
val stacked: Boolean @Composable get() = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.4f

/** A button with words. A [quiet] one has only an outline, whose colour can be a [tint], and a [wide] one fills its place. */
@Composable
fun Pill(text: String, modifier: Modifier = Modifier, quiet: Boolean = false, fill: Color = colors.follow, ink: Color = colors.onFollow,
         enabled: Boolean = true, height: Dp = 36.dp, wide: Boolean = false, glyph: Glyph? = null, tint: Color = Color.Unspecified, action: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Box(modifier.heightIn(min = 48.dp).clickable(source, null, enabled, role = Role.Button, onClick = action), Alignment.Center) {
        val shape = corner(24.dp)
        val back by animateColorAsState(if (quiet) Color.Transparent else if (enabled) fill else colors.bones, Motion.quick(), label = "fill")
        val front = if (!enabled) colors.quiet else if (quiet) tint.takeOrElse { colors.strong } else ink
        Row(Modifier.then(if (wide) Modifier.fillMaxWidth() else Modifier).heightIn(min = height).clip(shape).background(back).indication(source, Press)
            .then(if (quiet) Modifier.border(1.dp, if (enabled) tint.takeOrElse { colors.strong.copy(alpha = .55f) } else colors.line, shape) else Modifier)
            .padding(horizontal = if (height > 40.dp) 20.dp else 14.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            if (glyph != null) Icon(glyph, front, size = 18.dp)
            Label(text, size = if (height > 40.dp) 15 else 14, color = front, weight = FontWeight.Bold, lines = 1)
        }
    }
}

/** A button as wide and as tall as a page's or a sheet's main step. */
@Composable
fun Wide(text: String, modifier: Modifier = Modifier, quiet: Boolean = false, enabled: Boolean = true, glyph: Glyph? = null, action: () -> Unit) =
    Pill(text, modifier.fillMaxWidth(), quiet, colors.action, colors.onAction, enabled, 46.dp, true, glyph, action = action)

/** The wide button of a step that takes something away for good. */
@Composable
fun Harm(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, action: () -> Unit) = corner(24.dp).let { shape ->
    Box(modifier.fillMaxWidth().padding(vertical = 1.dp).heightIn(min = 46.dp).clip(shape).border(1.dp, if (enabled) colors.danger else colors.line, shape)
        .clickable(enabled = enabled, role = Role.Button, onClick = action).padding(horizontal = 14.dp, vertical = 6.dp), Alignment.Center) {
        Label(text, size = 15, color = if (enabled) colors.danger else colors.quiet, weight = FontWeight.Bold, lines = 1)
    }
}

/** Words that act, such as See all, Retry or Edit. */
@Composable
fun Say(text: String, modifier: Modifier = Modifier, color: Color = colors.accent, enabled: Boolean = true, action: () -> Unit) =
    Box(modifier.heightIn(min = 44.dp).clip(corner(22.dp)).clickable(enabled = enabled, role = Role.Button, onClick = action).padding(horizontal = 8.dp), Alignment.Center) {
        Label(text, size = 14, color = if (enabled) color else colors.quiet, weight = FontWeight.Bold, lines = 1)
    }

/** A choice in a row of them. With [opens] it leads to a list of others. */
@Composable
fun Chip(text: String, chosen: Boolean, modifier: Modifier = Modifier, glyph: Glyph? = null, opens: Boolean = false, choose: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val back by animateColorAsState(if (chosen) colors.action else colors.field, Motion.quick(), label = "chip")
    val edge by animateColorAsState(if (chosen) colors.action else colors.line, Motion.quick(), label = "edge")
    val front by animateColorAsState(if (chosen) colors.onAction else colors.calm, Motion.quick(), label = "ink")
    val shape = corner(18.dp)
    Box(modifier.heightIn(min = 44.dp).clickable(source, null, role = Role.Button, onClick = choose).semantics { selected = chosen }, Alignment.Center) {
        Row(Modifier.heightIn(min = 36.dp).clip(shape).background(back).border(1.dp, edge, shape).indication(source, Press).padding(horizontal = 12.dp, vertical = 5.dp),
            Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            if (glyph != null) Icon(glyph, front, size = 16.dp)
            Label(text, size = 14, color = front, weight = if (chosen) FontWeight.Bold else FontWeight.Medium, lines = 1)
            if (opens) Icon(Icons.Down, front, size = 15.dp)
        }
    }
}

/** Chips that slide sideways when they do not fit. */
@Composable
fun Chips(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) =
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically, content)

/** One of a few, side by side. The white mark glides to the chosen one. */
@Composable
fun Segments(labels: List<String>, chosen: Int, modifier: Modifier = Modifier, choose: (Int) -> Unit) {
    val at = animateFloatAsState(chosen.toFloat(), Motion.quick(), label = "segment")
    val (page, line) = colors.page to colors.line
    val round = if (colors.sharp) 2.dp else 17.dp
    Row(modifier.fillMaxWidth().clip(corner(20.dp)).background(colors.soft).padding(3.dp).drawBehind {
        val width = size.width / labels.size
        val radius = androidx.compose.ui.geometry.CornerRadius(round.toPx())
        drawRoundRect(page, Offset(at.value * width, 0f), Size(width, size.height), radius)
        drawRoundRect(line, Offset(at.value * width, 0f), Size(width, size.height), radius, Stroke(1.dp.toPx()))
    }.selectableGroup()) {
        labels.forEachIndexed { index, label ->
            Box(Modifier.weight(1f).heightIn(min = 40.dp).selectable(index == chosen, remember { MutableInteractionSource() }, null, role = Role.Tab) { choose(index) }.padding(horizontal = 4.dp, vertical = 6.dp), Alignment.Center) {
                Label(label, size = 14, color = if (index == chosen) colors.accent else colors.calm, weight = if (index == chosen) FontWeight.Bold else FontWeight.Medium, lines = 1)
            }
        }
    }
}

/** The small tracked words above a group. */
@Composable
fun Eyebrow(text: String, modifier: Modifier = Modifier, color: Color = colors.danger) =
    Label(text.uppercase(), modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 8.dp).semantics { heading() }, 11, color, family = Mono, tracking = .08.em, height = 15f)

/** A part of a page with a name, and sometimes a way to see the rest. */
@Composable
fun Heading(text: String, modifier: Modifier = Modifier, action: String = "", run: () -> Unit = {}) =
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(text, Modifier.weight(1f).semantics { heading() }, 18, colors.strong, FontWeight.Bold)
        if (action.isNotEmpty()) Say(action, action = run)
    }

/** A line of a page that leads somewhere, or shows what is chosen there. One that leads [out] opens X's own page. */
@Composable
fun Line(title: String, modifier: Modifier = Modifier, detail: String = "", value: String = "", glyph: Glyph? = null, tint: Color = colors.strong, leads: Boolean = true, out: Boolean = false, open: (() -> Unit)?) =
    Row(modifier.fillMaxWidth().heightIn(min = 52.dp).then(if (open != null) Modifier.clickable(role = Role.Button, onClick = open) else Modifier).padding(horizontal = 16.dp, vertical = 11.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        if (glyph != null) Icon(glyph, if (tint == colors.strong) colors.quiet else tint, size = 21.dp)
        Column(Modifier.weight(1f)) {
            Label(title, size = 15, color = tint, weight = FontWeight.Medium)
            if (detail.isNotEmpty()) Label(detail, Modifier.padding(top = 1.dp), 13, colors.quiet)
        }
        if (value.isNotEmpty()) Label(value, Modifier.widthIn(max = 150.dp), 13.5, colors.quiet, align = TextAlign.End, lines = 2)
        if (open != null && (leads || out)) Icon(if (out) Icons.Expand else Icons.Right, colors.quiet, size = if (out) 17.dp else 18.dp)
    }

/** The box of a choice that can be on or off beside others. */
@Composable
fun Tick(on: Boolean, glyph: Glyph = Icons.Check) = corner(5.dp).let { shape ->
    val level = animateFloatAsState(if (on) 1f else 0f, Motion.quick(), label = "tick")
    val back by animateColorAsState(if (on) colors.accent else colors.page, Motion.quick(), label = "tick")
    Box(Modifier.size(22.dp).clip(shape).background(back).border(1.5.dp, if (on) colors.accent else colors.edge, shape), Alignment.Center) {
        Icon(glyph, colors.onAction.takeIf { !colors.dark } ?: colors.page, Modifier.graphicsLayer { alpha = level.value; scaleX = .6f + .4f * level.value; scaleY = scaleX }, size = 16.dp)
    }
}

/** The ring of a choice of which only one holds. */
@Composable
fun Dot(on: Boolean) {
    val level = animateFloatAsState(if (on) 1f else 0f, Motion.quick(), label = "dot")
    val (full, edge) = colors.accent to colors.edge
    Spacer(Modifier.size(22.dp).drawBehind {
        val width = 1.5.dp.toPx() + 5.5.dp.toPx() * level.value
        drawCircle(androidx.compose.ui.graphics.lerp(edge, full, level.value), (size.minDimension - width) / 2, style = Stroke(width))
    })
}

/** The switch of a setting. The row around it takes the tap. */
@Composable
fun Knob(on: Boolean) {
    val at = animateFloatAsState(if (on) 1f else 0f, Motion.quick(), label = "knob")
    val sharp = colors.sharp
    val (off, full) = (if (sharp) colors.bones else colors.edge) to colors.accent
    val edge = colors.line
    Spacer(Modifier.size(46.dp, 26.dp).drawBehind {
        val outer = androidx.compose.ui.geometry.CornerRadius(if (sharp) 4.dp.toPx() else size.height / 2)
        drawRoundRect(androidx.compose.ui.graphics.lerp(off, full, at.value), cornerRadius = outer)
        if (sharp && at.value < 1f) drawRoundRect(edge, cornerRadius = outer, alpha = edge.alpha * (1f - at.value), style = Stroke(1.dp.toPx()))
        val gap = 3.dp.toPx()
        val side = size.height - gap * 2
        drawRoundRect(Color.White, Offset(gap + (size.width - gap * 2 - side) * at.value, gap), Size(side, side), androidx.compose.ui.geometry.CornerRadius(if (sharp) 3.dp.toPx() else side / 2))
    })
}

/** What a screen says when it has nothing to list, with the next step when there is one. */
@Composable
fun Blank(title: String, detail: String = "", modifier: Modifier = Modifier, action: String = "", art: Art? = Art.ARCHES, glyph: Glyph? = null, more: (@Composable () -> Unit)? = null, run: () -> Unit = {}) =
    Column(modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, top = 44.dp, bottom = 60.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
        if (art != null) Artwork(art, Modifier.padding(bottom = 22.dp).size(120.dp))
        Label(title, Modifier.semantics { heading() }, 23, colors.strong, FontWeight.Bold, height = 28f)
        if (detail.isNotEmpty()) Label(detail, Modifier.padding(top = 8.dp), 15, colors.quiet, height = 22.5f)
        if (action.isNotEmpty() || more != null) FlowRow(Modifier.padding(top = 18.dp), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(2.dp)) {
            if (action.isNotEmpty()) Pill(action, fill = colors.action, ink = colors.onAction, height = 46.dp, glyph = glyph, action = run)
            more?.invoke()
        }
    }

/** A line under the page's bar about something that is not right now, such as no connection. */
@Composable
fun Banner(text: String, glyph: Glyph = Icons.Info, modifier: Modifier = Modifier, action: String = "", bold: Boolean = false, run: () -> Unit = {}) =
    Row(modifier.fillMaxWidth().background(colors.unread).padding(start = 16.dp, end = 8.dp).heightIn(min = 46.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(11.dp), Alignment.CenterVertically) {
        Icon(glyph, colors.danger, size = 19.dp)
        Label(text, Modifier.weight(1f).padding(vertical = 10.dp), 13.5, if (bold) colors.strong else colors.calm, if (bold) FontWeight.Medium else FontWeight.Normal)
        if (action.isNotEmpty()) Say(action, action = run)
    }

/** Whether something under way has taken long enough to say so. */
@Composable
fun Bar(progress: () -> Float, modifier: Modifier = Modifier) {
    val (track, fill) = colors.bones to colors.accent
    Spacer(modifier.fillMaxWidth().height(4.dp).drawBehind { drawRect(track); drawRect(fill, size = size.copy(width = size.width * progress().coerceIn(0f, 1f))) })
}

/** The turning ring, about 26 dp wide. It turns while drawing only, so nothing is laid out again. */
@Composable
fun Ring(modifier: Modifier = Modifier, size: Dp = 26.dp) {
    val turn = rememberInfiniteTransition(label = "ring").animateFloat(0f, 360f, Motion.turn, label = "ring")
    val color = colors.accent
    Spacer(modifier.size(size).semantics { contentDescription = "Loading" }.drawBehind {
        val stroke = Stroke(3.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(color, this.size.minDimension / 2 - stroke.width, alpha = .2f, style = stroke)
        val inset = stroke.width
        drawArc(color, turn.value, 90f, false, Offset(inset, inset), Size(this.size.width - inset * 2, this.size.height - inset * 2), style = stroke)
    })
}

/** Something goes on for as long as it takes. It rests while [on] is false or the reader wants no motion. */
@Composable
fun Working(modifier: Modifier = Modifier, on: Boolean = true) {
    val (track, fill) = colors.divider to colors.accent
    val run = on && !Motion.reduced
    val at = if (run) rememberInfiniteTransition(label = "working").animateFloat(0f, 1f, Motion.lap, "at") else null
    Spacer(modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).drawBehind {
        drawRect(track)
        val wide = size.width * .35f
        drawRect(fill, Offset(if (at == null) 0f else (size.width + wide) * at.value - wide, 0f), Size(wide, size.height), alpha = if (on) 1f else .45f)
    })
}

/** The shapes of a few posts, or of [people] with a picture that wide. They appear after a moment, so a fast answer never flashes them. */
@Composable
fun Bones(modifier: Modifier = Modifier, count: Int = 6, pictures: Boolean = true, people: Dp = 0.dp, square: Boolean = false) {
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(120); shown.animateTo(1f, Motion.quick()) }
    val fill = colors.bones
    val round = corner(4.dp)
    @Composable fun bar(width: Float, height: Dp) = Spacer(Modifier.fillMaxWidth(width).height(height).background(fill, RoundedCornerShape(2.dp)))
    Column(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "Loading" }.graphicsLayer { alpha = shown.value }) {
        repeat(count) { index ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), Arrangement.spacedBy(12.dp)) {
                Spacer(Modifier.size(if (people > 0.dp) people else 40.dp).background(fill, if (square) round else CircleShape))
                Column(Modifier.weight(1f).padding(top = 2.dp), Arrangement.spacedBy(9.dp)) {
                    bar(Widths[index % 3], 12.dp)
                    bar(Widths[3 + index % 3], 10.dp)
                    if (people == 0.dp) bar(Widths[6 + index % 3], 10.dp)
                    if (people == 0.dp && pictures && index % 3 == 1) Spacer(Modifier.fillMaxWidth().height(150.dp).background(fill, round))
                }
            }
            Divider()
        }
    }
}

private val Widths = floatArrayOf(.52f, .38f, .61f, .92f, .8f, .96f, .64f, .71f, .5f)

/** A number that rolls when the reader changes it, and simply shows otherwise. */
@Composable
fun Count(value: Long, color: Color, touched: Boolean, modifier: Modifier = Modifier, size: Number = 13.5, weight: FontWeight = FontWeight.Medium) {
    val text = if (value > 0) short(value) else ""
    if (!touched) Label(text, modifier, size, color, weight, 1)
    else AnimatedContent(value, modifier, transitionSpec = {
        val up = if (targetState > initialState) 1 else -1
        (slideInVertically(Motion.quick()) { it * up / 2 } + fadeIn(Motion.quick())) togetherWith (slideOutVertically(Motion.quick()) { -it * up / 2 } + fadeOut(Motion.press())) using SizeTransform(false)
    }, label = "count") { Label(if (it > 0) short(it) else "", size = size, color = color, weight = weight, lines = 1) }
}
