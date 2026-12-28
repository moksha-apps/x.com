package applet

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * Home from the last time, while nobody knows yet who is signed in. It can be read and scrolled, and a like waits for the
 * proof. Everything else needs the account. The rows are laid out as in [PostRow], so nothing moves when that takes over.
 */
@Composable
fun Early(app: App, saved: Lately) {
    val stuck = app.live?.account?.phase == Phase.STUCK
    LaunchedEffect(stuck) { if (stuck) saved.liked.ifEmpty { null }?.let { posts -> posts.forEach(saved::like); app.tell(if (posts.size == 1) "Like wasn’t sent" else "Likes weren’t sent") } }
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + NavHeight
    val online by connected(app.context)
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            MainBar("Home", start = { Box(Modifier.size(48.dp), Alignment.Center) { Box(Modifier.size(32.dp).background(colors.bones, CircleShape)) } })
            Row(Modifier.fillMaxWidth().height(TabsHeight).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Label(if (saved.list == Site.following.list) "Following" else "For you", size = 14.5, color = colors.accent, weight = FontWeight.Bold)
                if (!stuck) Label("Checking your account", Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, 13, colors.quiet, lines = 1, align = TextAlign.End)
            }
            Divider()
            AnimatedVisibility(stuck, enter = Motion.unfold, exit = Motion.fold) {
                Column {
                    Banner(if (online) "X didn’t answer. These are the posts you last had." else offline(saved.at), if (online) Icons.Warning else Icons.Offline, action = "Try again") { app.reconnect() }
                    Divider()
                }
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), app.visits.home.reading(saved.list), PaddingValues(bottom = bottom)) {
                itemsIndexed(saved.rows, { _, row -> row.key }) { _, row -> EarlyRow(app, saved, row, stuck) }
                item("foot") { if (stuck) Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) { Pill("Open original page", quiet = true) { app.signIn() } } else Bones(count = 2) }
            }
        }
        BottomBar(app, null, Modifier.align(Alignment.BottomCenter).still())
    }
}

@Composable
private fun EarlyRow(app: App, saved: Lately, entry: Entry, stuck: Boolean) {
    val post = entry.post ?: return
    val mark = saved.mark(post)
    val words = post.translation?.words ?: post.words
    val place = if (saved.list == Site.following.list) Site.following else Site.forYou
    RowFrame(entry) { start ->
        Column(Modifier.semantics(mergeDescendants = true) { contentDescription = "${post.author.name}, @${post.author.handle}. ${words.text}" }.still()) {
            Byline(null, post) { }
            Column(Modifier.padding(start = start)) { Body(app, null, entry, post, place) }
        }
        Buttons(Modifier.padding(start = start)) {
            Act(Icons.Reply, "Reply", post.counts.reply, colors.quiet, Modifier.still()) { }
            Act(Icons.Repost, "Repost", mark.reposts, colors.quiet, Modifier.still()) { }
            Heart(mark, if (stuck) Modifier.still() else Modifier) { saved.like(post) }
            if (post.explained) Act(Icons.Grok, "Ask Grok about this", 0, colors.quiet, Modifier.still()) { }
            Act(Icons.Bookmark, "Save", 0, colors.quiet, Modifier.still()) { }
            Act(Icons.Share, "Share", 0, colors.quiet, Modifier.still()) { }
        }
    }
}

/** Nothing in here can be pressed or reached. A finger on it still moves the list around it. */
private fun Modifier.still() = unreachable(true).focusGroup().pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) for (change in awaitPointerEvent(PointerEventPass.Initial).changes)
            if (change.changedToDownIgnoreConsumed() || change.changedToUpIgnoreConsumed()) change.consume()
    }
}
