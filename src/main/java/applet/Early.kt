package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

/**
 * Home from the last time, while nobody knows yet who is signed in. It can be read and scrolled, and a like waits for the
 * proof. Everything else needs the account. The rows are laid out as in [PostRow], so nothing moves when that takes over.
 */
@Composable
fun Early(app: App, saved: Lately) {
    val stuck = app.live?.account?.phase == Phase.STUCK
    LaunchedEffect(stuck) { if (stuck) saved.liked.ifEmpty { null }?.let { posts -> posts.forEach(saved::like); app.tell(if (posts.size == 1) "Like wasn’t sent" else "Likes weren’t sent") } }
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + BarHeight + TabsHeight
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + NavHeight
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), app.visits.home.reading(saved.list), PaddingValues(top = top, bottom = bottom)) {
            itemsIndexed(saved.rows, { _, row -> row.key }) { _, row -> EarlyRow(app, saved, row, stuck) }
            item("foot") { Box(Modifier.fillMaxWidth().height(96.dp), Alignment.Center) { if (!stuck) Ring() } }
        }
        Column(Modifier.background(colors.page).statusBarsPadding()) {
            Box(Modifier.fillMaxWidth().height(BarHeight), Alignment.Center) { Icon(Icons.XLogo, colors.strong, size = 27.dp, label = "X") }
            val edge = colors.divider
            Row(Modifier.fillMaxWidth().height(TabsHeight).drawBehind { drawRect(edge, Offset(0f, size.height - 1f), Size(size.width, 1f)) }.padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Label(if (stuck) "Still can’t reach X" else "Saved posts · Checking account", Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, 15, colors.quiet, lines = 2)
                if (stuck) {
                    Pill("Open X", Modifier.padding(end = 8.dp), quiet = true) { app.signIn() }
                    Pill("Try again", fill = colors.action, ink = colors.onAction) { app.reconnect() }
                }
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
