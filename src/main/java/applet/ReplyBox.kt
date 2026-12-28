package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** The reply to one post, written on its own page. */
@Stable
class Answer(private val post: Post) {
    var draft by mutableStateOf(Draft(replyTo = post))
        private set

    /** Gives the words away, to be sent or to go on in the full composer. */
    fun take(): Draft = draft.also { draft = Draft(replyTo = post) }

    /** The page is left. Words stay among the drafts. */
    fun close(live: Live) { if (!draft.empty) live.drafts.keep(draft, Stage.KEPT) }
}

/**
 * The reply field that floats over the bottom bar and drops with it. While it is used it grows a second row and stays
 * above the keyboard. Pictures are for the full composer, which goes on with the same words.
 */
@Composable
fun BoxScope.ReplyBox(app: App, live: Live, post: Post, answer: Answer, bottom: Dp) {
    val draft = answer.draft
    val part = draft.parts[0]
    val focus = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    val wide = focused || part.text.isNotEmpty()
    val keys = with(LocalDensity.current) { WindowInsets.ime.getBottom(this).toDp() }
    var typed by remember { mutableStateOf(false) }
    LaunchedEffect(keys > 0.dp) {
        // Back closes the keyboard, and an empty field then has nothing left to do.
        if (keys > 0.dp) typed = true else if (typed) { typed = false; if (part.text.isBlank()) focus.clearFocus() }
    }
    LaunchedEffect(draft) { snapshotFlow { part.text }.collectLatest { delay(400); live.drafts.keep(draft, Stage.OPEN) } }
    val full = { focus.clearFocus(); val words = answer.take(); if (post.noReplies) app.reply(post) else app.open(ComposerScreen(words)) }
    val shape = RoundedCornerShape(24.dp)
    Column(Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = maxOf(bottom, keys) + 8.dp)
        .graphicsLayer { translationY = if (wide) 0f else app.bars.level * BarHeight.toPx() }.shadow(6.dp, shape).clip(shape).background(colors.card)
        .border(1.dp, colors.divider, shape).then(if (post.noReplies) Modifier.clickable(role = Role.Button) { app.reply(post) } else Modifier).fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 8.dp, end = if (wide) 14.dp else 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!wide) Avatar(live.account.self?.avatar.orEmpty(), 32.dp)
            val accent = colors.accent
            val over = colors.danger.copy(alpha = .25f)
            val paint = remember(accent, over) { Paint(accent, over) }
            BasicTextField(part.field, part::edit, Modifier.weight(1f).padding(start = 10.dp).onFocusChanged { focused = it.isFocused }
                .semantics { contentDescription = "Post your reply" }, enabled = !post.noReplies, textStyle = style(16, colors.text), maxLines = 6, cursorBrush = SolidColor(accent),
                visualTransformation = paint, keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences)) { inner ->
                Box(Modifier.padding(vertical = 12.dp), Alignment.CenterStart) {
                    if (part.text.isEmpty()) Label(if (post.noReplies) "Only some people can reply" else "Post your reply", Modifier.clearAndSetSemantics { }, 16, color = colors.quiet, lines = 1)
                    inner()
                }
            }
            if (!wide && !post.noReplies) Tools(full)
        }
        FieldLimit(part)
        if (wide) Label(draft.destination(live.account.self), Modifier.padding(horizontal = 16.dp), 14, colors.quiet)
        if (wide) Row(Modifier.fillMaxWidth().height(48.dp).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Tools(full)
            Spacer(Modifier.weight(1f))
            Counter(part.text)
            Spacer(Modifier.width(10.dp))
            Pill("Reply", fill = colors.action, ink = colors.onAction, enabled = draft.ready) { focus.clearFocus(); app.send(answer.take()) }
        }
    }
}

@Composable
private fun Tools(full: () -> Unit) {
    Tap(Icons.Photo, "Add a photo", Modifier.width(44.dp), colors.accent, 20.dp, full)
    Tap(Icons.Gif, "Add a GIF", Modifier.width(44.dp), colors.accent, 20.dp, full)
}
