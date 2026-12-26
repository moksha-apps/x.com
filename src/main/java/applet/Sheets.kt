package applet

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** The floating card at the bottom for menus and choices. It keeps its content while it slides away. */
@Composable
fun SheetHost(app: App) {
    var last by remember { mutableStateOf<(@Composable ColumnScope.() -> Unit)?>(null) }
    val open = remember { Animatable(0f) }
    val current = app.sheet
    LaunchedEffect(current) {
        if (current != null) { last = current; open.animateTo(1f, Motion.rise()) }
        else { open.animateTo(0f, Motion.fall()); last = null }
    }
    val content = last ?: return
    val scope = rememberCoroutineScope()
    var height by remember { mutableIntStateOf(1) }
    Box(Modifier.fillMaxSize()) {
        Spacer(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = .4f * open.value) }.pointerInput(Unit) { detectTapGestures { app.hide() } })
        Column(Modifier.align(Alignment.BottomCenter).statusBarsPadding().navigationBarsPadding().imePadding().padding(8.dp).widthIn(max = 560.dp).fillMaxWidth()
            .onSizeChanged { height = it.height.coerceAtLeast(1) }.graphicsLayer { translationY = (1f - open.value) * (size.height + 60.dp.toPx()) }
            .clip(RoundedCornerShape(28.dp)).background(colors.card).pointerInput(Unit) { detectTapGestures { } }
            .draggable(rememberDraggableState { delta -> scope.launch { open.snapTo((open.value - delta / height).coerceIn(0f, 1f)) } }, Orientation.Vertical,
                onDragStopped = { speed -> if (speed > 900f || open.value < .7f) app.hide() else open.animateTo(1f, Motion.quick()) })
            .semantics { paneTitle = "Options" }.verticalScroll(rememberScrollState()).padding(vertical = 16.dp), content = content)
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
    Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = .6f * open.value) }.pointerInput(Unit) { detectTapGestures { app.answered() } }
        .systemBarsPadding().padding(24.dp), Alignment.Center) {
        Column(Modifier.widthIn(max = 315.dp).graphicsLayer { alpha = open.value; scaleX = .94f + .06f * open.value; scaleY = scaleX }
            .clip(RoundedCornerShape(32.dp)).background(colors.card).pointerInput(Unit) { detectTapGestures { } }.semantics { paneTitle = question.title }) {
            Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, top = 24.dp)) {
                Label(question.title, Modifier.semantics { heading() }, 19, colors.strong, FontWeight.Bold)
                Label(question.text, Modifier.padding(top = 12.dp), 15, colors.quiet)
            }
            Row(Modifier.align(Alignment.End).padding(12.dp)) {
                Choice(question.no) { app.answered(); question.refuse() }
                Choice(question.yes) { app.answered(); question.run() }
            }
        }
    }
}

@Composable
private fun Choice(text: String, choose: () -> Unit) =
    Box(Modifier.heightIn(min = 48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = choose).padding(horizontal = 14.dp), Alignment.Center) {
        Label(text, size = 15, color = colors.strong, weight = FontWeight.Bold)
    }

@Composable
fun SheetRow(label: String, glyph: Glyph? = null, tint: Color = colors.strong, action: () -> Unit) =
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClick = action).padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (glyph != null) { Icon(glyph, tint); Spacer(Modifier.width(16.dp)) }
        Label(label, size = 16, color = tint, weight = FontWeight.Medium)
    }

@Composable
fun SheetTitle(text: String, modifier: Modifier = Modifier) = Label(text, modifier.padding(horizontal = 24.dp, vertical = 10.dp).semantics { heading() }, 20, colors.strong, FontWeight.Bold)

@Composable
fun LookSheet(app: App) {
    SheetTitle("Display")
    for (look in Look.entries) {
        Option(look.label, app.appearance.look == look) { app.appearance.choose(look) }
    }
}

/** One of several choices, of which one holds. */
@Composable
fun Option(label: String, chosen: Boolean, choose: () -> Unit) =
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).selectable(chosen, role = Role.RadioButton, onClick = choose).padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(label, Modifier.weight(1f), 16, colors.text)
        Box(Modifier.size(20.dp).then(if (chosen) Modifier.background(colors.accent, CircleShape) else Modifier.border(2.dp, colors.quiet, CircleShape)), Alignment.Center) {
            if (chosen) Icon(Icons.Check, colors.page, size = 14.dp)
        }
    }
