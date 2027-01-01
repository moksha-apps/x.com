package applet

import androidx.compose.ui.draw.drawWithContent
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * How far a sheet is up, from 0 to 1. A finger on the sheet, a list inside it and Back all move the same number, one at a
 * time. Once it is on its way out nothing but another sheet stops it.
 */
@Stable
class Lift(private val scope: CoroutineScope, private val holds: () -> Boolean, private val close: () -> Unit) : NestedScrollConnection {
    var open by mutableFloatStateOf(0f)
        private set
    var height = 1
    private var up = false
    private var motion: Job? = null

    fun rise() { up = true; glide(1f, Motion.rise()) }
    /** [gone] runs when nothing of it is to be seen any more. */
    fun fall(gone: () -> Unit) { up = false; glide(0f, Motion.fall(), then = gone) }
    fun settle() { if (up) glide(1f, Motion.settle()) }

    /** Puts it where a finger is. */
    fun hold(at: Float) { if (up) { motion?.cancel(); open = at.coerceIn(0f, 1f) } }
    fun drag(by: Float) = hold(open - by / height)

    fun drop(speed: Float) {
        if (!up) return
        if (!holds()) glide(1f, Motion.settle())
        else if (speed > 900f || open < .6f && speed > -300f) close()
        else glide(1f, Motion.settle(), -speed / height)
    }

    private fun glide(to: Float, how: AnimationSpec<Float>, speed: Float = 0f, then: () -> Unit = {}) {
        motion?.cancel()
        motion = scope.launch { animate(open, to, speed, how) { at, _ -> open = at }; then() }
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (available.y >= 0f || open >= 1f || source != NestedScrollSource.UserInput) return Offset.Zero
        drag(available.y)
        return available.copy(x = 0f)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (available.y <= 0f || source != NestedScrollSource.UserInput) return Offset.Zero
        drag(available.y)
        return available.copy(x = 0f)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (open >= 1f) return Velocity.Zero
        drop(available.y)
        return available
    }
}

/**
 * Whether something that waits for an answer has been there to read. That is so from the frame after the one it was first
 * drawn in, and only for the proof it was drawn with. Until then no touch, key or TalkBack action answers it.
 */
@Stable
class Faced(private val what: () -> Any?, private val proof: () -> Long) {
    private class Look(val what: Any, val proof: Long)
    private var seen by mutableStateOf<Look?>(null)
    private var coming: Look? = null
    private var turn by mutableIntStateOf(0)
    /** Whether anything is there that draws it. */
    private var hosted by mutableStateOf(false)

    val ready get() = seen?.let { it.what === what() && it.proof == proof() } == true
    val waits get() = hosted && what() != null && !ready

    /** Something is asked now, even if the very same was asked before. */
    fun anew() { turn++; seen = null; coming = null }

    @Composable
    fun Hosted() = DisposableEffect(this) { hosted = true; onDispose { hosted = false; seen = null; coming = null } }

    /** It has been drawn. All that is read here makes it be drawn again. */
    private fun drew(which: Any, scope: CoroutineScope) {
        val look = Look(which, proof())
        if (turn < 0 || which !== what() || ready || coming?.let { it.what === which && it.proof == look.proof } == true) return
        coming = look
        scope.launch { withFrameNanos { }; if (coming === look) { coming = null; seen = look } }
    }

    /** Goes after [which] and is drawn with it. [shows] is how much of that can be seen, from 0 to 1. */
    @Composable
    fun Mark(which: Any, shows: () -> Float) {
        val guard = LocalGuard.current
        val scope = rememberCoroutineScope()
        Spacer(Modifier.graphicsLayer().drawBehind { if (shows() * (guard?.seen ?: 1f) >= .9f) drew(which, scope) })
    }
}

/** The sheet at the bottom for menus and choices. It keeps its content while it slides away. */
@Composable
fun SheetHost(app: App) {
    var last by remember { mutableStateOf<(@Composable ColumnScope.() -> Unit)?>(null) }
    val scope = rememberCoroutineScope()
    val lift = remember { Lift(scope, { app.touches.holds }) { app.hide() } }
    val current = app.sheet
    app.sheetSeen.Hosted()
    LaunchedEffect(current) {
        if (current != null) { last = current; lift.rise() }
        else if (last != null) lift.fall { last = null }
    }
    LaunchedEffect(Unit) { snapshotFlow { app.pulled }.drop(1).collect { if (it > 0f) lift.hold(1f - it * .25f) else lift.settle() } }
    val content = last ?: return
    val scrim = colors.scrim
    // It answers from the moment that it can be read until it goes.
    Box(Modifier.fillMaxSize().sealed(false) { !app.sheetSeen.ready }.mine()) {
        Spacer(Modifier.fillMaxSize().drawBehind { drawRect(scrim, alpha = lift.open) }.pointerInput(Unit) { detectTapGestures { app.hide() } })
        val sharp = colors.sharp
        val shape = (if (sharp) 8.dp else 20.dp).let { RoundedCornerShape(topStart = it, topEnd = it) }
        val edge = colors.line
        Column(Modifier.align(Alignment.BottomCenter).statusBarsPadding().padding(top = 24.dp).imePadding().widthIn(max = 560.dp).fillMaxWidth()
            .onSizeChanged { lift.height = it.height.coerceAtLeast(1) }.graphicsLayer { translationY = (1f - lift.open) * size.height }
            .clip(shape).background(colors.card).border(1.dp, edge, shape).pointerInput(Unit) { detectTapGestures { } }
            .draggable(rememberDraggableState { lift.drag(it) }, Orientation.Vertical, onDragStopped = { lift.drop(it) }).nestedScroll(lift)
            .semantics { paneTitle = "Options"; dismiss { app.hide(); true } }) {
            val grip = colors.edge
            Spacer(Modifier.fillMaxWidth().height(18.dp).drawBehind {
                drawRoundRect(grip, Offset((size.width - 36.dp.toPx()) / 2, 9.dp.toPx()), Size(36.dp.toPx(), 4.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()), alpha = .55f)
            })
            // One menu leading to another changes in place, so the sheet does not leave and come back. The old one fades and
            // answers no more.
            AnimatedContent(content, transitionSpec = { Motion.swap using SizeTransform(true) { _, _ -> Motion.quick() } }, label = "sheet") { inside ->
                Column(Modifier.sealed(false) { app.sheet !== inside }.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 14.dp), content = inside)
                app.sheetSeen.Mark(inside) { if (transition.currentState == EnterExitState.Visible) lift.open else 0f }
            }
        }
    }
}

/** The box in the middle of the screen that asks before something that is not easily undone. */
@Composable
fun AskHost(app: App) {
    var last by remember { mutableStateOf<Question?>(null) }
    val open = remember { Animatable(0f) }
    val current = app.question
    app.questionSeen.Hosted()
    LaunchedEffect(current) {
        if (current != null) { last = current; open.animateTo(1f, Motion.quick()) }
        else { open.animateTo(0f, Motion.quick()); last = null }
    }
    val question = last ?: return
    val scrim = colors.scrim
    val shape = corner(20.dp).let { if (colors.sharp) RoundedCornerShape(4.dp) else it }
    // An answer counts once, whatever is pressed while it fades.
    fun answer(then: () -> Unit) { if (app.question === question) { app.answered(); then() } }
    // Going on with something waits for the account, and the question waits with it. A mere notice needs nobody.
    fun yes() { if (question.no.isEmpty()) answer(question.run) else app.sure { answer(question.run) } }
    Box(Modifier.fillMaxSize().sealed(false) { !app.questionSeen.ready }.mine().drawBehind { drawRect(scrim, alpha = open.value) }.pointerInput(Unit) { detectTapGestures { app.answered() } }
        .systemBarsPadding().padding(24.dp), Alignment.Center) {
        Column(Modifier.widthIn(max = 380.dp).fillMaxWidth().graphicsLayer { alpha = open.value; scaleX = .95f + .05f * open.value; scaleY = scaleX }
            .shadow(12.dp, shape).clip(shape).background(colors.card).border(1.dp, colors.line, shape).pointerInput(Unit) { detectTapGestures { } }.semantics { paneTitle = question.title }) {
            Column(Modifier.weight(1f, false).verticalScroll(key(question) { rememberScrollState() }).padding(start = 20.dp, end = 20.dp, top = 22.dp)) {
                Label(question.title, Modifier.semantics { heading() }, 19, colors.strong, FontWeight.Bold)
                if (question.text.isNotEmpty()) Label(question.text, Modifier.padding(top = 8.dp), 14.5, colors.calm, height = 21.5f)
            }
            if (question.even) Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 20.dp), Arrangement.spacedBy(10.dp)) {
                if (question.no.isNotEmpty()) Wide(question.no, quiet = true) { answer(question.refuse) }
                Wide(question.yes) { yes() }
            } else FlowRow(Modifier.align(Alignment.End).padding(start = 12.dp, end = 20.dp, top = 14.dp, bottom = 14.dp), Arrangement.spacedBy(8.dp, Alignment.End), itemVerticalAlignment = Alignment.CenterVertically) {
                if (question.no.isNotEmpty()) Say(question.no, color = colors.strong) { answer(question.refuse) }
                val shape = corner(22.dp)
                // What takes something away is only outlined, so it is never the loudest thing here.
                Box(Modifier.heightIn(min = 44.dp).clip(shape).then(if (question.harm) Modifier.border(1.dp, colors.danger, shape) else Modifier.background(colors.action))
                    .clickable(role = Role.Button) { yes() }.padding(horizontal = 16.dp, vertical = 8.dp), Alignment.Center) {
                    Label(question.yes, size = 14.5, color = if (question.harm) colors.danger else colors.onAction, weight = FontWeight.Bold)
                }
            }
        }
        app.questionSeen.Mark(question) { open.value }
    }
}

/** The hairline under every row of a sheet or a list of choices. The row draws it, so none is missed or doubled. */
@Composable
fun Modifier.ruled(): Modifier = colors.divider.let { line -> drawWithContent { drawContent(); val wide = 1.dp.toPx(); drawRect(line, Offset(0f, size.height - wide), Size(size.width, wide)) } }

@Composable
fun SheetRow(label: String, glyph: Glyph? = null, tint: Color = colors.strong, detail: String = "",
             end: (@Composable () -> Unit)? = null, enabled: Boolean = true, action: () -> Unit) =
    Row(Modifier.fillMaxWidth().ruled().heightIn(min = 52.dp).clickable(enabled = enabled, role = Role.Button, onClick = action)
        .padding(horizontal = 16.dp, vertical = 9.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        if (glyph != null) Icon(glyph, if (tint == colors.strong) colors.quiet else tint, size = 21.dp)
        Column(Modifier.weight(1f)) {
            Label(label, size = 15, color = tint, weight = FontWeight.Medium)
            if (detail.isNotEmpty()) Label(detail, size = 13, color = colors.quiet)
        }
        end?.invoke()
    }

@Composable
fun SheetTitle(text: String, modifier: Modifier = Modifier) = Column(modifier) {
    Label(text, Modifier.padding(start = 16.dp, end = 16.dp, top = 5.dp, bottom = 12.dp).semantics { heading() }, 17, colors.strong, FontWeight.Bold, 2)
    Divider()
}

/** Leaves the sheet as it is. */
@Composable
fun SheetDone(app: App, text: String = "Done", enabled: Boolean = true, run: () -> Unit = { app.hide() }) = Wide(text, Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), enabled = enabled, action = run)

/** One of several choices, of which one holds. */
@Composable
fun Option(label: String, chosen: Boolean, modifier: Modifier = Modifier, detail: String = "", glyph: Glyph? = null, choose: () -> Unit) =
    Row(modifier.fillMaxWidth().ruled().heightIn(min = 52.dp).selectable(chosen, role = Role.RadioButton, onClick = choose).padding(horizontal = 16.dp, vertical = 9.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        if (glyph != null) Icon(glyph, colors.quiet, size = 21.dp)
        Column(Modifier.weight(1f)) {
            Label(label, size = 15, color = colors.strong, weight = FontWeight.Medium)
            if (detail.isNotEmpty()) Label(detail, size = 13, color = colors.quiet)
        }
        Dot(chosen)
    }

/** One of several choices that can each be on or off. */
@Composable
fun Ticked(label: String, on: Boolean, modifier: Modifier = Modifier, detail: String = "", enabled: Boolean = true, start: (@Composable () -> Unit)? = null, change: (Boolean) -> Unit) =
    Row(modifier.fillMaxWidth().ruled().heightIn(min = 52.dp).toggleable(on, enabled, Role.Checkbox, onValueChange = change).padding(horizontal = 16.dp, vertical = 9.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        start?.invoke()
        Column(Modifier.weight(1f)) {
            Label(label, size = 15, color = colors.strong, weight = FontWeight.Medium)
            if (detail.isNotEmpty()) Label(detail, size = 13, color = colors.quiet)
        }
        Tick(on)
    }

/** A setting that is on or off at once. */
@Composable
fun Switched(label: String, detail: String, on: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().ruled().heightIn(min = 52.dp).toggleable(on, enabled, Role.Switch, onValueChange = change).padding(horizontal = 16.dp, vertical = 11.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Label(label, size = 15, color = colors.strong, weight = FontWeight.Medium)
            if (detail.isNotEmpty()) Label(detail, Modifier.padding(top = 1.dp), 13, colors.quiet)
        }
        Knob(on)
    }
