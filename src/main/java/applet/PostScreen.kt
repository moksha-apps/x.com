package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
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
import kotlinx.coroutines.delay

/** One post with the posts above it and its replies. [seed] is the row it was opened from, so it is drawn at once. */
@Stable
class PostScreen(private val id: String, handle: String, private val seed: Post?) : Screen {
    override val key = "post:$id"
    private val places = Order.entries.associateWith { Site.post(handle, id, it) }
    private var order by mutableStateOf(Order.RELEVANT)
    override val place get() = places.getValue(order)
    private val scroll = LazyListState()

    private var answer: Answer? = null

    override fun close(live: Live) { for (place in places.values) live.feeds.forget(place.list); answer?.close(live) }

    /** X keeps the place of a post that is gone, under the same key. */
    private fun reads(row: Entry) = row.post?.id == id || row.kind == "gone" && row.key.endsWith("tweet-$id")

    @Composable
    override fun Draw(app: App, live: Live) {
        val place = place
        val listing = remember(live, live.account.self?.id, place) { live.feeds.follow(place.list) }
        val first = remember(live, live.account.self?.id) { live.feeds.follow(places.getValue(Order.RELEVANT).list) }
        val choose = remember(live) { { next: Order -> order = next } }
        // The post itself stays while its replies are read in another order.
        val rows = listing.rows.ifEmpty { first.rows.take(first.rows.indexOfFirst(::reads) + 1) }
        val middle = remember(rows) { rows.indexOfFirst(::reads) }
        // Once X has answered, its word counts and not the row this was opened from.
        val main = if (middle >= 0) rows[middle].post else seed
        val above = if (middle > 0) rows.subList(0, middle) else emptyList()
        val below = if (middle >= 0) rows.subList(middle + 1, rows.size) else emptyList()
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + BarHeight
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + BarHeight
        val rest = (LocalConfiguration.current.screenHeightDp * .7f).dp
        // The reply field waits one frame, so the post itself answers the tap sooner.
        var settled by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { withFrameNanos { }; settled = true }
        Box(Modifier.fillMaxSize()) {
            val near by remember(listing) { derivedStateOf { listing.rows.size - scroll.firstVisibleItemIndex < 15 } }
            LaunchedEffect(listing, near, listing.rows.size, listing.loading, listing.problem) {
                if (near && listing.rows.isNotEmpty() && middle >= 0 && listing.more && !listing.loading && listing.problem.isEmpty()) live.actions.more(listing, place)
            }
            // Without a connection the website never answers at all.
            LaunchedEffect(listing, listing.known) { if (!listing.known) { delay(20_000); if (listing.problem.isEmpty()) listing.problem = "failed" } }
            AutoPlay(app, scroll) { key -> if (key == "main") main else listing.rows.find { it.key == key }?.post }
            LazyColumn(Modifier.fillMaxSize(), scroll, PaddingValues(top = top, bottom = bottom + 64.dp)) {
                posts(app, live, listing, above, place)
                // Its key never changes, so the posts above it arrive without moving what is being read.
                item("main", "main") {
                    if (main != null) Focal(app, live, main, above.isNotEmpty(), place, order, choose)
                    else if (middle < 0 && listing.problem.isEmpty()) Bones(count = 3)
                    else Blank("This post can’t be shown", "It may be deleted, or only some people can see it.", action = "Open on X") { app.reveal(place, "Post") }
                }
                posts(app, live, listing, below, place)
                if (main != null) foot(app, live, listing, place)
                // Room below keeps the post where it is while the posts above it, or another order, arrive.
                if (above.isNotEmpty() || listing.rows.isEmpty()) item("rest", "rest") { Spacer(Modifier.height(rest)) }
            }
            Box(Modifier.fillMaxWidth().background(colors.page).statusBarsPadding()) { TopBar(app, "Post") { } }
            if (main != null && settled) ReplyBox(app, live, main, answer ?: Answer(main).also { answer = it }, bottom)
        }
    }
}

@Composable
private fun Focal(app: App, live: Live, post: Post, joined: Boolean, place: Place, order: Order, choose: (Order) -> Unit) {
    val line = colors.line
    val mark = remember(post.id, live) { live.feeds.mark(post) }
    // Someone who was followed already gets no button, and one that was just pressed stays.
    val offered = remember(post.author.id, live) { post.author.id != live.account.self?.id && !live.feeds.bond(post.author).follows }
    Column(Modifier.fillMaxWidth().drawBehind {
        if (joined) drawRect(line, Offset(31.dp.toPx(), 0f), Size(2.dp.toPx(), 8.dp.toPx()))
    }.padding(top = 12.dp)) {
        Row(Modifier.padding(start = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(post.author.avatar, 48.dp, Modifier.clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Open profile") { app.person(post.author.handle) }, post.author.square)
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
            Spacer(Modifier.height(10.dp))
            if (post.translation != null) Translated(mark, post.translation)
            val words = spoken(mark, post)
            if (words.text.isNotEmpty()) Linked(words, 17, 23f, Modifier.fillMaxWidth(), open = app::link)
            Extras(app, live, post, place, Modifier, 12.dp, whole = true)
            if (post.edited) Pill("Edited · View history", quiet = true) { app.history(post) }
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
                Act(Icons.Repost, if (mark.reposted) "Reposted" else "Repost", mark.reposts, if (mark.reposted) colors.repost else colors.quiet, Modifier.weight(1f), 21.dp, "setReposted" in mark.busy, { app.engagements(post) }) {
                    app.reposting(post, place)
                }
                Heart(mark, Modifier.weight(1f), 21.dp) { live.actions.like(post, place) }
                Save(app, live, post, mark, place, 21.dp, Modifier.weight(1f), count = true)
                Act(Icons.Share, "Share", 0, colors.quiet, Modifier.width(24.dp), 21.dp) { app.share(post) }
            }
        }
        Divider()
        Row(Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.fillMaxHeight().clickable(onClickLabel = "Sort replies", role = Role.DropdownList) { app.show { SortSheet(app, order, choose) } }, verticalAlignment = Alignment.CenterVertically) {
                Label(order.short, size = 15, color = colors.strong, weight = FontWeight.Bold)
                Icon(Icons.Down, colors.strong, Modifier.padding(start = 4.dp), 14.dp)
            }
            Spacer(Modifier.weight(1f))
            if (post.counts.quote > 0) Row(Modifier.fillMaxHeight().clickable(role = Role.Button) { app.engagements(post, reposts = false) }, verticalAlignment = Alignment.CenterVertically) {
                Label("View quotes", size = 15, color = colors.quiet)
                Icon(Icons.Right, colors.quiet, size = 16.dp)
            }
        }
        Divider()
    }
}

@Composable
private fun SortSheet(app: App, order: Order, choose: (Order) -> Unit) {
    SheetTitle("Sort replies")
    for (one in Order.entries) Option(one.label, one == order) { app.hide(); choose(one) }
}
