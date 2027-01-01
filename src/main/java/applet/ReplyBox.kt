package applet

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The reply to one post, written on its own page. */
@Stable
class Answer(private val post: Post) {
    var draft by mutableStateOf(Draft(replyTo = post))
        private set

    /** Gives the words away, to be sent or to go on in the full composer. */
    fun take(): Draft = draft.also { draft = Draft(replyTo = post) }

    /** A later reply may already be in the field when X gives the first one back. */
    fun finish(original: Draft) { if (draft === original) take() }

    /** The words so far are stored. */
    fun hold(live: Live) { live.drafts.keep(draft, Stage.OPEN) }

    /** The page is left. Words stay among the drafts. */
    fun close(live: Live) { if (!draft.empty) live.drafts.keep(draft, Stage.KEPT) else if (draft.saved) live.drafts.revert(draft) }
}

/**
 * The reply field at the foot of a post. While it is used it opens in place above the keyboard, with the same words the full composer goes on with.
 * A field takes long to make, so until it may be [made] only its picture is there. A tap on that makes it at once and puts the cursor in it.
 */
@Composable
fun BoxScope.ReplyBox(app: App, live: Live, post: Post, answer: Answer, bottom: Dp, made: Boolean) {
    val draft = answer.draft
    val part = draft.parts[0]
    val focus = LocalFocusManager.current
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    var pressed by remember { mutableStateOf(false) }
    val wide = !post.noReplies && (focused || part.text.isNotEmpty())
    val keys = with(LocalDensity.current) { WindowInsets.ime.getBottom(this).toDp() }
    var typed by remember { mutableStateOf(false) }
    LaunchedEffect(keys > 0.dp) {
        // Back closes the keyboard, and an empty field then has nothing left to do.
        if (keys > 0.dp) typed = true else if (typed) { typed = false; if (part.text.isBlank()) focus.clearFocus() }
    }
    LaunchedEffect(draft) {
        snapshotFlow { draft.content() }.collect {
            if (draft.hold.isEmpty() && !draft.going && !draft.fixed) live.drafts.keep(draft, Stage.OPEN)
        }
    }
    val full = { focus.clearFocus(); val words = answer.take(); app.open(ComposerScreen(words)) }
    val edge = colors.divider
    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(colors.field).drawBehind { drawRect(edge, size = size.copy(height = 1.dp.toPx())) }
        .pointerInput(Unit) { detectTapGestures { } }.mine().padding(bottom = maxOf(bottom, keys))) {
        if (post.noReplies) Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(role = Role.Button) { app.reply(post) }.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) {
            Icon(Icons.Reply, colors.quiet, size = 20.dp)
            Label(limited(post), size = 14, color = colors.calm)
        } else {
            Coming(wide) {
                FlowRow(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), Arrangement.spacedBy(8.dp)) {
                    Row { Label("Replying to ", size = 13.5, color = colors.quiet); Label("@${post.author.handle}", size = 13.5, color = colors.link, weight = FontWeight.Medium, lines = 1) }
                    Label(draft.destination(live.feeds.self()), size = 13.5, color = colors.quiet)
                }
            }
            val accent = colors.accent
            val over = colors.danger.copy(alpha = .25f)
            val paint = remember(accent, over) { Paint(accent, over) }
            val rim by animateColorAsState(if (focused) colors.danger else colors.line, Motion.quick(), label = "edge")
            val shape: @Composable (@Composable () -> Unit) -> Unit = { inner ->
                Row(Modifier.background(colors.page, corner(22.dp)).border(1.dp, rim, corner(22.dp)).animateContentSize(Motion.quick()).heightIn(min = 44.dp).padding(horizontal = 11.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    if (!wide) Avatar(live.account.self?.avatar.orEmpty(), 26.dp)
                    Box(Modifier.weight(1f).padding(vertical = 10.dp), Alignment.CenterStart) {
                        if (part.text.isEmpty()) Label("Post your reply", Modifier.clearAndSetSemantics { }, 15, colors.quiet, lines = 1)
                        inner()
                    }
                }
            }
            val room = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).semantics { contentDescription = "Post your reply" }
            if (!made && !pressed) Box(room.clickable(null, null) { pressed = true }) { shape { Label("", size = 15.5, height = 22f, lines = 1) } }
            else Typing(app.touches, { if (draft.going || draft.fixed || draft.hold.isNotEmpty()) null else draft to draft.edition }) { BasicTextField(part.field, part::edit, room.eager(app, pressed), readOnly = draft.going || draft.fixed || draft.hold.isNotEmpty(), textStyle = style(15.5, colors.text, height = 22f),
                maxLines = 6, cursorBrush = SolidColor(accent), interactionSource = source, visualTransformation = paint, keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences), decorationBox = shape) }
            Coming(wide) {
                Column {
                    FieldLimit(part)
                    if (draft.hold.isNotEmpty()) Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp).heightIn(min = 46.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Label(draft.hold, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, 14, colors.quiet)
                        Ring(size = 20.dp)
                    } else Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 16.dp, bottom = 6.dp).heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically) {
                        Tap(Icons.Photo, "Add a photo or video", tint = colors.accent) { focus.clearFocus(); app.addFiles(draft) { answer.finish(draft) } }
                        Tap(Icons.Gif, "Add a GIF, on X", tint = colors.accent) { focus.clearFocus(); app.postOnX(draft, "Pick your GIF there.") { answer.finish(draft) } }
                        Tap(Icons.Expand, "Open the full composer", tint = colors.accent, action = full)
                        Spacer(Modifier.weight(1f))
                        Counter(part.text)
                        Spacer(Modifier.width(10.dp))
                        Pill("Reply", fill = colors.action, ink = colors.onAction, enabled = draft.ready && !draft.going && draft.hold.isEmpty()) { focus.clearFocus(); app.postOnX(draft) { answer.finish(draft) } }
                    }
                }
            }
        }
    }
}
