package applet

import androidx.compose.ui.draw.drawWithContent
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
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
import kotlinx.coroutines.launch

/** How far a sheet is up, from 0 to 1. A finger on the sheet, a list inside it and Back all move the same number. */
@Stable
class Lift(private val scope: CoroutineScope, private val close: () -> Unit) : NestedScrollConnection {
    val open = Animatable(0f)
    var height = 1

    fun drag(by: Float) { scope.launch { open.snapTo((open.value - by / height).coerceIn(0f, 1f)) } }

    fun drop(speed: Float) {
        if (speed > 900f || open.value < .6f && speed > -300f) close()
        else scope.launch { open.animateTo(1f, Motion.settle(), -speed / height) }
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (available.y >= 0f || open.value >= 1f || source != NestedScrollSource.UserInput) return Offset.Zero
        drag(available.y)
        return available.copy(x = 0f)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (available.y <= 0f || source != NestedScrollSource.UserInput) return Offset.Zero
        drag(available.y)
        return available.copy(x = 0f)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (open.value >= 1f) return Velocity.Zero
        drop(available.y)
        return available
    }
}

/** The sheet at the bottom for menus and choices. It keeps its content while it slides away. */
@Composable
fun SheetHost(app: App) {
    var last by remember { mutableStateOf<(@Composable ColumnScope.() -> Unit)?>(null) }
    val scope = rememberCoroutineScope()
    val lift = remember { Lift(scope) { app.hide() } }
    val current = app.sheet
    LaunchedEffect(current) {
        if (current != null) { last = current; lift.open.animateTo(1f, Motion.rise()) }
        else { lift.open.animateTo(0f, Motion.fall()); last = null }
    }
    LaunchedEffect(app.pulled) { if (app.sheet != null && app.pulled > 0f) lift.open.snapTo(1f - app.pulled * .25f) else if (app.sheet != null && last != null) lift.open.animateTo(1f, Motion.settle()) }
    val content = last ?: return
    val scrim = colors.scrim
    // On its way out it no longer answers.
    Box(Modifier.fillMaxSize().stops { app.sheet == null }.mine()) {
        Spacer(Modifier.fillMaxSize().drawBehind { drawRect(scrim, alpha = lift.open.value) }.pointerInput(Unit) { detectTapGestures { app.hide() } })
        val sharp = colors.sharp
        val shape = (if (sharp) 8.dp else 20.dp).let { RoundedCornerShape(topStart = it, topEnd = it) }
        val edge = colors.line
        Column(Modifier.align(Alignment.BottomCenter).statusBarsPadding().padding(top = 24.dp).imePadding().widthIn(max = 560.dp).fillMaxWidth()
            .onSizeChanged { lift.height = it.height.coerceAtLeast(1) }.graphicsLayer { translationY = (1f - lift.open.value) * size.height }
            .clip(shape).background(colors.card).border(1.dp, edge, shape).pointerInput(Unit) { detectTapGestures { } }
            .draggable(rememberDraggableState { lift.drag(it) }, Orientation.Vertical, onDragStopped = { lift.drop(it) }).nestedScroll(lift)
            .semantics { paneTitle = "Options"; dismiss { app.hide(); true } }) {
            val grip = colors.edge
            Spacer(Modifier.fillMaxWidth().height(18.dp).drawBehind {
                drawRoundRect(grip, Offset((size.width - 36.dp.toPx()) / 2, 9.dp.toPx()), Size(36.dp.toPx(), 4.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()), alpha = .55f)
            })
            // One menu leading to another changes in place, so the sheet does not leave and come back.
            AnimatedContent(content, transitionSpec = { Motion.swap using SizeTransform(true) { _, _ -> Motion.quick() } }, label = "sheet") { inside ->
                Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 14.dp), content = inside)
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
    LaunchedEffect(current) {
        if (current != null) { last = current; open.animateTo(1f, Motion.quick()) }
        else { open.animateTo(0f, Motion.quick()); last = null }
    }
    val question = last ?: return
    val scrim = colors.scrim
    val shape = corner(20.dp).let { if (colors.sharp) RoundedCornerShape(4.dp) else it }
    // An answer counts once, whatever is pressed while it fades.
    fun answer(then: () -> Unit) { if (app.question === question) { app.answered(); then() } }
    Box(Modifier.fillMaxSize().stops { app.question !== question }.mine().drawBehind { drawRect(scrim, alpha = open.value) }.pointerInput(Unit) { detectTapGestures { app.answered() } }
        .systemBarsPadding().padding(24.dp), Alignment.Center) {
        Column(Modifier.widthIn(max = 380.dp).fillMaxWidth().graphicsLayer { alpha = open.value; scaleX = .95f + .05f * open.value; scaleY = scaleX }
            .shadow(12.dp, shape).clip(shape).background(colors.card).border(1.dp, colors.line, shape).pointerInput(Unit) { detectTapGestures { } }.semantics { paneTitle = question.title }) {
            Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 22.dp)) {
                Label(question.title, Modifier.semantics { heading() }, 19, colors.strong, FontWeight.Bold)
                if (question.text.isNotEmpty()) Label(question.text, Modifier.padding(top = 8.dp), 14.5, colors.calm, height = 21.5f)
            }
            if (question.even) Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 20.dp), Arrangement.spacedBy(10.dp)) {
                if (question.no.isNotEmpty()) Wide(question.no, quiet = true) { answer(question.refuse) }
                Wide(question.yes) { answer(question.run) }
            } else FlowRow(Modifier.align(Alignment.End).padding(start = 12.dp, end = 20.dp, top = 14.dp, bottom = 14.dp), Arrangement.spacedBy(8.dp, Alignment.End), itemVerticalAlignment = Alignment.CenterVertically) {
                if (question.no.isNotEmpty()) Say(question.no, color = colors.strong) { answer(question.refuse) }
                val shape = corner(22.dp)
                // What takes something away is only outlined, so it is never the loudest thing here.
                Box(Modifier.heightIn(min = 44.dp).clip(shape).then(if (question.harm) Modifier.border(1.dp, colors.danger, shape) else Modifier.background(colors.action))
                    .clickable(role = Role.Button) { answer(question.run) }.padding(horizontal = 16.dp, vertical = 8.dp), Alignment.Center) {
                    Label(question.yes, size = 14.5, color = if (question.harm) colors.danger else colors.onAction, weight = FontWeight.Bold)
                }
            }
        }
    }
}

/** The hairline under every row of a sheet or a list of choices. The row draws it, so none is missed or doubled. */
@Composable
fun Modifier.ruled(): Modifier = colors.divider.let { line -> drawWithContent { drawContent(); val wide = 1.dp.toPx(); drawRect(line, Offset(0f, size.height - wide), Size(size.width, wide)) } }

@Composable
fun SheetRow(label: String, glyph: Glyph? = null, tint: Color = colors.strong, detail: String = "", end: (@Composable () -> Unit)? = null, action: () -> Unit) =
    Row(Modifier.fillMaxWidth().ruled().heightIn(min = 52.dp).clickable(role = Role.Button, onClick = action).padding(horizontal = 16.dp, vertical = 9.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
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
