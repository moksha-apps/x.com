package applet

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.node.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import applet.android.R
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Pieces every screen shares. Colours come from Theme.kt.

object Motion {
    val ease = CubicBezierEasing(.2f, 0f, 0f, 1f)
    /** The reader wants less of it, so everything here arrives at once. */
    var calm by mutableStateOf(false)
    fun <T> page(): TweenSpec<T> = lasting(220)
    fun <T> rise(): TweenSpec<T> = lasting(240)
    fun <T> fall(): TweenSpec<T> = lasting(180)
    fun <T> quick(): TweenSpec<T> = lasting(160)
    fun <T> lasting(ms: Int): TweenSpec<T> = tween(if (calm) 0 else ms, easing = ease)
}

/** A soft tint on press and focus. Clip the target before making it clickable. */
object Press : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = PressNode(interactionSource)
    override fun equals(other: Any?) = other === this
    override fun hashCode() = 1
}

private class PressNode(private val source: InteractionSource) : Modifier.Node(), DrawModifierNode {
    private val level = Animatable(0f)
    override fun onAttach() {
        coroutineScope.launch {
            val held = mutableSetOf<Interaction>()
            source.interactions.collect { event ->
                when (event) {
                    is PressInteraction.Press -> held.add(event)
                    is PressInteraction.Release -> held.remove(event.press)
                    is PressInteraction.Cancel -> held.remove(event.press)
                    is FocusInteraction.Focus -> held.add(event)
                    is FocusInteraction.Unfocus -> held.remove(event.focus)
                }
                val target = if (held.isEmpty()) 0f else 1f
                launch { level.animateTo(target, tween(if (target > 0) 60 else 200)) }
            }
        }
    }
    override fun ContentDrawScope.draw() {
        drawContent()
        if (level.value > 0f) drawRect(Color.Gray, alpha = .14f * level.value)
    }
}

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
fun Label(text: String, modifier: Modifier = Modifier, size: Int = 16, color: Color = colors.text, weight: FontWeight = FontWeight.Normal,
          lines: Int = Int.MAX_VALUE, align: TextAlign = TextAlign.Unspecified, height: Float = size * 1.3f, family: FontFamily = Sans, tracking: TextUnit = TextUnit.Unspecified) =
    BasicText(text, modifier, maxLines = lines, overflow = TextOverflow.Ellipsis, style = style(size, color, weight, align, height, family, tracking))

@Composable
fun style(size: Int, color: Color, weight: FontWeight = FontWeight.Normal, align: TextAlign = TextAlign.Unspecified, height: Float = size * 1.3f, family: FontFamily = Sans, tracking: TextUnit = TextUnit.Unspecified) =
    remember(size, color, weight, align, height, family, tracking) {
        TextStyle(color, size.sp, if (family === Mono) FontWeight.Normal else snap(weight), fontFamily = family, fontSynthesis = FontSynthesis.None, lineHeight = height.sp, textAlign = align, letterSpacing = tracking)
    }

/** Text whose links react. A touch anywhere else belongs to whatever holds the text. The [tail] ends the last line. */
@Composable
fun Linked(words: Words, size: Int, height: Float, modifier: Modifier = Modifier, lines: Int = Int.MAX_VALUE, weight: FontWeight = FontWeight.Normal, underline: Boolean = false, tail: String = "", ink: Color = colors.text, link: Color = colors.link, open: ((Span) -> Unit)? = null) {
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
    }, style = style(size, ink, weight, height = height), maxLines = lines, overflow = TextOverflow.Ellipsis, onTextLayout = { laid[0] = it })
}

@Composable
fun Divider(modifier: Modifier = Modifier) {
    val color = colors.divider
    Spacer(modifier.fillMaxWidth().height(1.dp).drawBehind { drawRect(color, Offset(0f, size.height - 1f), Size(size.width, 1f)) })
}

/** A round icon button with a full 48 dp touch target. */
@Composable
fun Tap(glyph: Glyph, label: String, modifier: Modifier = Modifier, tint: Color = colors.strong, size: Dp = 24.dp, action: () -> Unit) =
    Box(modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = action), Alignment.Center) { Icon(glyph, tint, size = size, label = label) }

/** A button with words. A [quiet] one has only an outline, and a [wide] one fills its place. */
@Composable
fun Pill(text: String, modifier: Modifier = Modifier, quiet: Boolean = false, fill: Color = colors.follow, ink: Color = colors.onFollow,
         enabled: Boolean = true, height: Dp = 34.dp, wide: Boolean = false, action: () -> Unit) =
    Box(modifier.heightIn(min = 48.dp).clickable(remember { MutableInteractionSource() }, null, enabled, role = Role.Button, onClick = action), Alignment.Center) {
        val shape = if (colors.sharp) RoundedCornerShape(3.dp) else RoundedCornerShape(50)
        Box(Modifier.then(if (wide) Modifier.fillMaxWidth() else Modifier).alpha(if (enabled) 1f else .5f).heightIn(min = height).clip(shape)
            .then(if (quiet) Modifier.border(1.dp, colors.line, shape) else Modifier.background(fill)).padding(horizontal = 18.dp, vertical = 6.dp), Alignment.Center) {
            Label(text, size = 15, color = if (quiet) colors.strong else ink, weight = FontWeight.Bold, lines = 1)
        }
    }

/** The box of a choice that can be on or off beside others. */
@Composable
fun Tick(on: Boolean) = RoundedCornerShape(5.dp).let { shape ->
    Box(Modifier.size(22.dp).then(if (on) Modifier.background(colors.accent, shape) else Modifier.border(2.dp, colors.quiet, shape)), Alignment.Center) {
        if (on) Icon(Icons.Check, colors.page, size = 16.dp)
    }
}

/** The switch of a setting. The row around it takes the tap. */
@Composable
fun Knob(on: Boolean) {
    val at = androidx.compose.animation.core.animateFloatAsState(if (on) 1f else 0f, Motion.quick(), label = "knob")
    val (off, full) = colors.quiet to colors.accent
    Spacer(Modifier.size(50.dp, 30.dp).drawBehind {
        val half = size.height / 2
        drawRoundRect(androidx.compose.ui.graphics.lerp(off.copy(alpha = .55f), full, at.value), cornerRadius = androidx.compose.ui.geometry.CornerRadius(half))
        drawCircle(Color.White, half - 3.dp.toPx(), Offset(half + (size.width - size.height) * at.value, half))
    })
}

/** What a screen says when it has nothing to list, with the next step when there is one. */
@Composable
fun Blank(title: String, detail: String = "", modifier: Modifier = Modifier, action: String = "", run: () -> Unit = {}) =
    Column(modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
        Label(title, size = 28, color = colors.strong, weight = FontWeight.ExtraBold, height = 34f)
        if (detail.isNotEmpty()) Label(detail, Modifier.padding(top = 8.dp), 15, colors.quiet)
        if (action.isNotEmpty()) Pill(action, Modifier.padding(top = 16.dp), fill = colors.action, ink = colors.onAction, height = 44.dp, action = run)
    }

/** The turning ring, about 26 dp wide. It turns while drawing only, so nothing is laid out again. */
@Composable
fun Ring(modifier: Modifier = Modifier, size: Dp = 26.dp) {
    val turn = rememberInfiniteTransition(label = "ring").animateFloat(0f, 360f, infiniteRepeatable(tween(750, easing = LinearEasing)), label = "ring")
    val color = colors.accent
    Spacer(modifier.size(size).semantics { contentDescription = "Loading" }.drawBehind {
        val stroke = Stroke(3.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(color, this.size.minDimension / 2 - stroke.width, alpha = .2f, style = stroke)
        val inset = stroke.width
        drawArc(color, turn.value, 90f, false, Offset(inset, inset), Size(this.size.width - inset * 2, this.size.height - inset * 2), style = stroke)
    })
}

/** The shapes of a few posts, or of [people] with a picture that wide. They appear after a moment, so a fast answer never flashes them. */
@Composable
fun Bones(modifier: Modifier = Modifier, count: Int = 6, pictures: Boolean = true, people: Dp = 0.dp) {
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(120); shown.animateTo(1f, tween(200)) }
    val pulse = rememberInfiniteTransition(label = "bones").animateFloat(1f, .55f, infiniteRepeatable(tween(850), RepeatMode.Reverse), label = "bones")
    val fill = colors.field
    @Composable fun bar(width: Float, height: Dp, top: Dp) =
        Spacer(Modifier.padding(top = top).fillMaxWidth(width).height(height).background(fill, RoundedCornerShape(4.dp)))
    Column(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "Loading" }.graphicsLayer { alpha = shown.value * if (Motion.calm) 1f else pulse.value }) {
        if (people > 0.dp) repeat(count) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.size(people).background(fill, CircleShape))
                Column(Modifier.padding(start = 16.dp).weight(1f)) { bar(.4f, 13.dp, 0.dp); bar(.75f, 13.dp, 9.dp) }
            }
        } else repeat(count) { index ->
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = 12.dp)) {
                Spacer(Modifier.size(48.dp).background(fill, CircleShape))
                Column(Modifier.padding(start = 8.dp).weight(1f)) {
                    bar(.45f, 13.dp, 4.dp)
                    bar(.95f, 13.dp, 9.dp)
                    bar(.7f, 13.dp, 9.dp)
                    if (pictures && index % 2 == 1) Spacer(Modifier.padding(top = 10.dp).fillMaxWidth().height(150.dp).background(fill, RoundedCornerShape(14.dp)))
                    Spacer(Modifier.height(34.dp))
                }
            }
            Divider()
        }
    }
}

/** A number that rolls when the reader changes it, and simply shows otherwise. */
@Composable
fun Count(value: Long, color: Color, touched: Boolean, modifier: Modifier = Modifier, size: Int = 13) {
    val text = if (value > 0) short(value) else ""
    if (!touched) Label(text, modifier, size, color, lines = 1)
    else AnimatedContent(text, modifier, transitionSpec = {
        (slideInVertically(Motion.quick()) { it } + fadeIn(Motion.quick())) togetherWith (slideOutVertically(Motion.quick()) { -it } + fadeOut(Motion.quick()))
    }, label = "count") { Label(it, size = size, color = color, lines = 1) }
}
