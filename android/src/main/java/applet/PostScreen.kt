package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** One post with the posts above it and its replies. [seed] is the row it was opened from, so it is drawn at once. */
@Stable
class PostScreen(private val id: String, handle: String, private val seed: Post?) : Screen {
    override val key = "post:$id"
    override val place = Site.post(handle, id)
    private val scroll = LazyListState()

    override fun close(live: Live) = live.feeds.forget(place.list)

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = remember(live, live.account.self?.id) { live.feeds.follow(place.list) }
        val rows = listing.rows
        val middle = remember(rows) { rows.indexOfFirst { it.post?.id == id } }
        val main = rows.getOrNull(middle)?.post ?: seed
        val above = if (middle > 0) rows.subList(0, middle) else emptyList()
        val below = if (middle >= 0) rows.subList(middle + 1, rows.size) else emptyList()
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + BarHeight
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + BarHeight
        val rest = (LocalConfiguration.current.screenHeightDp * .7f).dp
        // The reply field waits one frame, so the post itself answers the tap sooner.
        var settled by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { withFrameNanos { }; settled = true }
        Box(Modifier.fillMaxSize().background(colors.page)) {
            val near by remember(listing) { derivedStateOf { listing.rows.size - scroll.firstVisibleItemIndex < 15 } }
            LaunchedEffect(listing, near, rows.size, listing.loading, listing.problem) {
                if (near && middle >= 0 && listing.more && !listing.loading && listing.problem.isEmpty()) live.actions.more(listing, place)
            }
            AutoPlay(app, scroll) { key -> if (key == "main") main else listing.rows.find { it.key == key }?.post }
            LazyColumn(Modifier.fillMaxSize(), scroll, PaddingValues(top = top, bottom = bottom + 64.dp)) {
                posts(app, live, above, place)
                // Its key never changes, so the posts above it arrive without moving what is being read.
                item("main", "main") {
                    if (main != null) Focal(app, live, main, above.isNotEmpty(), place)
                    else if (listing.problem.isEmpty()) Bones(count = 3)
                    else Blank("This post can’t be shown", "It may be deleted, or only some people can see it.", action = "Open on X") { app.reveal(place, "Post") }
                }
                posts(app, live, below, place)
                if (main != null) foot(app, live, listing, place)
                if (above.isNotEmpty()) item("rest", "rest") { Spacer(Modifier.height(rest)) }
            }
            Box(Modifier.fillMaxWidth().background(colors.page).statusBarsPadding()) { TopBar(app, "Post") { } }
            if (main != null && settled) Capsule(app, live, main, bottom)
        }
    }
}

@Composable
private fun Focal(app: App, live: Live, post: Post, joined: Boolean, place: Place) {
    val line = colors.line
    val mark = remember(post.id, live) { live.feeds.mark(post) }
    // Someone who was followed already gets no button, and one that was just pressed stays.
    val offered = remember(post.author.id, live) { post.author.id != live.account.self?.id && !live.feeds.bond(post.author).follows }
    Column(Modifier.fillMaxWidth().drawBehind {
        if (joined) drawRect(line, Offset(31.dp.toPx(), 0f), Size(2.dp.toPx(), 8.dp.toPx()))
    }.padding(top = 12.dp)) {
        Row(Modifier.padding(start = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(post.author.avatar, 48.dp, Modifier.clip(CircleShape).clickable(onClickLabel = "Open profile") { app.person(post.author.handle) }, post.author.square)
            Column(Modifier.padding(start = 8.dp).weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label(post.author.name, Modifier.weight(1f, false), 16, colors.strong, FontWeight.Bold, 1)
                    Seals(post.author)
                }
                Label("@${post.author.handle}", size = 15, color = colors.quiet, lines = 1)
            }
            if (offered) FollowButton(app, live, post.author, place)
            Tap(Icons.More, "Post options", Modifier.width(40.dp), colors.quiet, 18.dp) { app.options(post, place) }
        }
        Column(Modifier.padding(horizontal = 12.dp)) {
            if (post.text.isNotEmpty()) Linked(post.words, 17, 23f, Modifier.padding(top = 10.dp).fillMaxWidth(), open = app::link)
            Extras(app, live, post, Modifier, playing = true)
            Row(Modifier.padding(top = 12.dp, bottom = 10.dp)) {
                Label(moment(post.at), size = 15, color = colors.quiet, lines = 1)
                if (post.counts.view > 0) {
                    Label(" · ", size = 15, color = colors.quiet)
                    Label(short(post.counts.view), size = 15, color = colors.strong, weight = FontWeight.Bold)
                    Label(" Views", size = 15, color = colors.quiet, lines = 1)
                }
            }
            Divider()
            Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                Act(Icons.Reply, "Reply", post.counts.reply, colors.quiet, Modifier.weight(1f), 21.dp) { app.reply(post) }
                Act(Icons.Repost, if (mark.reposted) "Reposted" else "Repost", mark.reposts, if (mark.reposted) colors.repost else colors.quiet, Modifier.weight(1f), 21.dp, "setReposted" in mark.busy) {
                    app.reposting(post, place)
                }
                Heart(mark, Modifier.weight(1f), 21.dp) { live.actions.like(post, place) }
                Save(app, live, post, mark, place, 21.dp, Modifier.weight(1f), count = true)
                Act(Icons.Share, "Share", 0, colors.quiet, Modifier.width(24.dp), 21.dp) { app.share(post) }
            }
        }
        Divider()
        Row(Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Label("Relevant", size = 15, color = colors.strong, weight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            if (post.counts.quote > 0) Row(Modifier.fillMaxHeight().clickable(role = Role.Button) { app.quotes(post) }, verticalAlignment = Alignment.CenterVertically) {
                Label("View quotes", size = 15, color = colors.quiet)
                Icon(Icons.Right, colors.quiet, size = 16.dp)
            }
        }
        Divider()
    }
}

/** The reply field that floats over the bottom bar and drops with it. */
@Composable
private fun BoxScope.Capsule(app: App, live: Live, post: Post, bottom: androidx.compose.ui.unit.Dp) =
    Row(Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = bottom + 8.dp)
        .graphicsLayer { translationY = app.bars.level * BarHeight.toPx() }.shadow(6.dp, CircleShape).clip(CircleShape).background(colors.card)
        .border(1.dp, colors.divider, CircleShape).clickable(role = Role.Button) { app.reply(post) }
        .fillMaxWidth().height(48.dp).padding(start = 8.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(live.account.self?.avatar.orEmpty(), 32.dp)
        Label("Post your reply", Modifier.padding(start = 10.dp).weight(1f), 16, colors.quiet, lines = 1)
        Icon(Icons.Photo, colors.accent, size = 20.dp)
        Spacer(Modifier.width(16.dp))
        Icon(Icons.Gif, colors.accent, size = 20.dp)
    }
