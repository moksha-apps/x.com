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
        val chosen = app.appearance.look == look
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).selectable(chosen, role = Role.RadioButton) { app.appearance.choose(look) }.padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Label(look.label, Modifier.weight(1f), 16, colors.text)
            Box(Modifier.size(20.dp).then(if (chosen) Modifier.background(colors.accent, CircleShape) else Modifier.border(2.dp, colors.quiet, CircleShape)), Alignment.Center) {
                if (chosen) Icon(Icons.Check, colors.page, size = 14.dp)
            }
        }
    }
}

@Composable
fun RepostSheet(app: App, live: Live, post: Post, from: Place) {
    val mark = live.feeds.mark(post)
    SheetRow(if (mark.reposted) "Undo repost" else "Repost", Icons.Repost, if (mark.reposted) colors.danger else colors.strong) { app.hide(); live.actions.repost(post, from) }
    SheetRow("Quote", Icons.Edit) { app.reveal(Site.post(post.author.handle, post.id), "Quote") }
}

/** The menu of a post. Rows that have no native screen yet open the post on X. */
@Composable
fun PostSheet(app: App, post: Post, from: Place) {
    SheetRow("Add to folder", Icons.Folder) { app.file(post, from) }
    SheetRow("Share post", Icons.Share) { app.hide(); app.share(post) }
    SheetRow("Open on X", Icons.Globe) { app.reveal(Site.post(post.author.handle, post.id), "Post") }
}
