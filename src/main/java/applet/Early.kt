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
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + BarHeight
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
    RowFrame(entry) {
        Avatar(post.author.avatar, 48.dp, square = post.author.square)
        Column(Modifier.padding(start = 8.dp).weight(1f)) {
            Column(Modifier.semantics(mergeDescendants = true) { contentDescription = "${post.author.name}, @${post.author.handle}. ${words.text}" }) {
                Column(Modifier.still()) {
                    Byline(post, Modifier.fillMaxWidth())
                    Body(app, null, entry, post, place)
                }
            }
            Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(4f).still()) {
                    Act(Icons.Reply, "Reply", post.counts.reply, colors.quiet, Modifier.weight(1f)) { }
                    Act(Icons.Repost, "Repost", mark.reposts, colors.quiet, Modifier.weight(1f)) { }
                }
                Heart(mark, Modifier.weight(2f).then(if (stuck) Modifier.still() else Modifier)) { saved.like(post) }
                Row(Modifier.weight(2f).still()) {
                    Spacer(Modifier.weight(1f))
                    Act(Icons.Bookmark, "Bookmark", 0, colors.quiet, Modifier.weight(1f)) { }
                }
                Act(Icons.Share, "Share", 0, colors.quiet, Modifier.width(30.dp).still()) { }
            }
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
